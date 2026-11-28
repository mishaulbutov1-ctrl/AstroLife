package com.astrolife.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

/** Only public release metadata and APKs are fetched; no account or birth data is transmitted. */
internal class AppUpdater(private val activity: Activity) {
    private data class Release(val code: Long, val size: Long, val hash: String, val notes: String)
    private val executor = Executors.newSingleThreadExecutor()
    private val dir = File(activity.cacheDir, "updates")
    private val prefs = activity.getSharedPreferences("updates", android.content.Context.MODE_PRIVATE)
    private var busy = false // accessed on UI thread only
    private var closed = false
    private var ready: Pair<Release, File>? = null
    private var dialog: AlertDialog? = null
    private val installed: Long get() = code(activity.packageManager.getPackageInfo(activity.packageName, 0))
    @Suppress("DEPRECATION")
    private fun code(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    private fun ui(action: () -> Unit) = activity.runOnUiThread { if (!closed && !activity.isFinishing && !activity.isDestroyed) action() }
    private fun message(title: String, text: String) {
        dialog?.dismiss()
        dialog = AlertDialog.Builder(activity).setTitle(title).setMessage(text).setPositiveButton("OK", null).show()
    }
    fun check(manual: Boolean) {
        if (closed) return
        if (busy) { if (manual) message("Обновление", "Проверка или загрузка уже выполняется."); return }
        if (manual && ready != null) { offerInstall(); return }
        val now = System.currentTimeMillis()
        if (!manual && now - prefs.getLong("lastCheck", 0) in 0 until 86400000L) return
        busy = true
        executor.execute {
            try {
                val release = getRelease()
                val current = installed
                ui {
                    busy = false
                    prefs.edit().putLong("lastCheck", now).apply()
                    if (UpdatePolicy.newer(release.code, current)) offer(release, current)
                    else if (manual) message("AstroLife 0.3.5", "Обновлений нет. Установленная сборка: $current.")
                }
            } catch (e: Exception) { ui { busy = false; if (manual) message("Проверка обновлений", "Не удалось проверить: ${e.message ?: "ошибка сети"}. Приложение работает как обычно.") } }
        }
    }
    private fun offer(release: Release, current: Long) {
        dialog?.dismiss()
        dialog = AlertDialog.Builder(activity).setTitle("Доступно обновление AstroLife 0.3.5")
            .setMessage("Установленная сборка: $current\nНовая сборка: ${release.code}\nРазмер: ${(release.size + 1048575) / 1048576} МБ\n\n${release.notes}\n\nСкачивание только с вашего согласия.")
            .setNegativeButton("Позже", null).setPositiveButton("Скачать") { _, _ -> download(release) }.show()
    }
    private fun connection(start: String): HttpsURLConnection {
        var next = start
        repeat(7) {
            require(UpdatePolicy.permittedUrl(next)) { "Недоверенный адрес загрузки" }
            val c = URL(next).openConnection() as HttpsURLConnection
            try {
                c.instanceFollowRedirects = false; c.connectTimeout = 10000; c.readTimeout = 20000
                c.setRequestProperty("Accept-Encoding", "identity")
                val status = c.responseCode
                if (status in listOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location") ?: error("Нет адреса перенаправления")
                    next = URL(URL(next), loc).toString(); c.disconnect()
                } else {
                    require(status == 200) { if (status == 404) "Публичный выпуск ещё не опубликован" else "HTTP $status" }
                    return c
                }
            } catch (e: Exception) { c.disconnect(); throw e }
        }
        error("Слишком много перенаправлений")
    }
    private fun getRelease(): Release {
        val c = connection("${UpdatePolicy.REPO}/latest/download/update.json")
        try {
            val data = c.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(4096)
                while (true) { val n = input.read(buf); if (n < 0) break; require(out.size() + n <= 16384) { "Некорректный манифест" }; out.write(buf, 0, n) }
                out.toString("UTF-8")
            }
            val j = JSONObject(data)
            require(j.opt("package") == activity.packageName && j.opt("versionName") == "0.3.5") { "Несовместимый выпуск" }
            fun exactInt(name: String): Long = UpdatePolicy.exactInteger(j.get(name)) ?: error("Некорректное целое число в манифесте: $name")
            require(exactInt("schema") == 1L)
            val hash = j.get("sha256") as? String ?: error("Некорректная контрольная сумма")
            val r = Release(exactInt("versionCode"), exactInt("size"), hash, (j.opt("notes") as? String ?: "").take(1000))
            require(UpdatePolicy.valid(r.code, r.size, r.hash)) { "Некорректные данные выпуска" }
            return r
        } finally { c.disconnect() }
    }
    private fun download(r: Release) {
        if (busy || closed) return
        busy = true
        ready = null
        dialog?.dismiss()
        dialog = AlertDialog.Builder(activity).setTitle("Загрузка обновления").setMessage("Скачиваем и проверяем APK. Можно продолжить пользоваться приложением.").setPositiveButton("Скрыть", null).show()
        executor.execute {
            var file: File? = null
            try {
                require(UpdatePolicy.newer(r.code, installed)) { "Уже установлена эта или более новая сборка" }
                kotlin.check(dir.exists() || dir.mkdirs()) { "Не удалось создать каталог" }
                dir.listFiles()?.forEach { it.delete() }
                val target = File(dir, "AstroLife-${r.code}.apk"); file = target
                val digest = MessageDigest.getInstance("SHA-256")
                val c = connection(UpdatePolicy.apkUrl(r.code))
                try {
                    if (c.contentLengthLong >= 0) require(c.contentLengthLong == r.size) { "Неверный размер файла" }
                    var total = 0L
                    c.inputStream.use { input -> target.outputStream().use { out ->
                        val buf = ByteArray(32768)
                        while (true) { if (Thread.currentThread().isInterrupted) error("Загрузка прервана"); val n = input.read(buf); if (n < 0) break; total += n; require(total <= r.size) { "Файл превышает заявленный размер" }; digest.update(buf, 0, n); out.write(buf, 0, n) }
                    } }
                    require(total == r.size && hex(digest.digest()) == r.hash) { "Файл повреждён или контрольная сумма не совпадает" }
                } finally { c.disconnect() }
                verify(target, r)
                ui { busy = false; ready = r to target; offerInstall() }
            } catch (e: Exception) { file?.delete(); ui { busy = false; message("Обновление не установлено", e.message ?: "Ошибка загрузки") } }
        }
    }
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return signatures?.map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }?.toSet() ?: emptySet()
    }
    @Suppress("DEPRECATION")
    private fun verify(file: File, r: Release) {
        val pm = activity.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: error("APK не распознан")
        require(archive.packageName == activity.packageName && code(archive) == r.code && UpdatePolicy.newer(r.code, installed)) { "APK не соответствует выпуску" }
        require(UpdatePolicy.sameSigners(signers(pm.getPackageInfo(activity.packageName, flags)), signers(archive))) { "Подпись APK отличается. Не удаляйте приложение без резервной копии профиля." }
    }
    private fun offerInstall() {
        val (r, f) = ready ?: return
        if (!f.isFile || f.length() != r.size) { ready = null; message("Обновление", "Файл удалён системой. Проверьте обновления снова."); return }
        dialog?.dismiss()
        dialog = AlertDialog.Builder(activity).setTitle("Обновление проверено").setMessage("Сборка ${r.code}. Android попросит подтвердить установку. Ваши профили не удаляются при совместимом обновлении.")
            .setNegativeButton("Позже", null).setPositiveButton("Установить") { _, _ ->
                try {
                    if (!activity.packageManager.canRequestPackageInstalls()) {
                        activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
                        message("Разрешение Android", "Разрешите установку из AstroLife, вернитесь в приложение и снова откройте «Обновления».")
                    } else {
                        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", f)
                        activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    }
                } catch (e: Exception) { message("Не удалось открыть установщик", e.message ?: "Ошибка Android") }
            }.show()
    }
    fun close() { closed = true; dialog?.dismiss(); executor.shutdownNow() }
}
