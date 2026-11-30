package com.astrolife.app

import android.app.*
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.ArrayBlockingQueue
import java.util.UUID
import android.content.Intent
import android.webkit.*
import android.speech.tts.TextToSpeech
import android.media.AudioAttributes
import java.util.Locale
import org.json.JSONArray
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

private const val DEFAULT_API = "https://72.56.117.129"
private const val ORIGIN = "https://appassets.androidplatform.net"
private fun prefs(c: Context) = c.getSharedPreferences("astro", Context.MODE_PRIVATE)
private fun sessionKey(): SecretKey {
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (ks.getKey("astrolife_session_v1", null) as? SecretKey)?.let { return it }
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
        init(KeyGenParameterSpec.Builder("astrolife_session_v1", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
    }.generateKey()
}
private fun readBounded(stream: java.io.InputStream, limit: Int): String = stream.bufferedReader(Charsets.UTF_8).use { reader ->
    val out = StringBuilder(); val buf = CharArray(4096)
    while (true) {
        val count = reader.read(buf)
        if (count < 0) break
        if (out.length + count > limit) throw IllegalStateException("Ответ сервера слишком большой")
        out.append(buf, 0, count)
    }
    out.toString()
}
// Fixed provider; no account, token, birth date or profile coordinates are sent.
private fun searchPlaces(body: String?): String {
    val query = JSONObject(body ?: "{}").getString("q").trim()
    require(query.length in 2..200 && query.none { it.isISOControl() }) { "Введите название города" }
    val name = query.substringBefore(',').trim()
    require(name.length >= 2) { "Введите название города" }
    val encoded = java.net.URLEncoder.encode(name, "UTF-8")
    val conn = URL("https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=20&language=ru&format=json").openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 7000; conn.readTimeout = 10000
        val status = conn.responseCode
        if (status !in 200..299) throw IllegalStateException(if (status == 429) "Слишком много запросов поиска. Повторите позже." else "Сервис поиска городов недоступен (HTTP $status)")
        val response = JSONObject(readBounded(conn.inputStream, 250000))
        if (response.optBoolean("error")) throw IllegalStateException("Сервис поиска городов отклонил запрос")
        val results = response.optJSONArray("results")
        val places = JSONArray()
        if (results != null) for (i in 0 until minOf(results.length(), 20)) {
            val item = results.optJSONObject(i) ?: continue
            val city = item.optString("name").trim()
            val lat = item.optDouble("latitude"); val lon = item.optDouble("longitude")
            val zone = item.optString("timezone").trim()
            if (city.isBlank() || !lat.isFinite() || !lon.isFinite() || kotlin.math.abs(lat) >= 89 || kotlin.math.abs(lon) > 180 || zone.isBlank()) continue
            try { java.time.ZoneId.of(zone) } catch (_: Exception) { continue }
            val label = listOf(city, item.optString("admin1"), item.optString("country")).map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString(", ")
            if (label.length > 200) continue
            places.put(JSONObject().put("name", label).put("lat", lat).put("lon", lon).put("zone", zone))
        }
        return JSONObject().put("places", places).toString()
    } finally { conn.disconnect() }
}
private fun request(base: String, path: String, body: String? = null): String {
    if (path == "/places") return searchPlaces(body)
    require(path in listOf("/health", "/sky", "/chart", "/ai", "/places", "/rectify", "/auth/register", "/auth/login", "/auth/me", "/auth/logout", "/auth/delete"))
    val origin = URL(base)
    require(origin.protocol == "https" && origin.userInfo == null && origin.host.isNotBlank() && origin.path in listOf("", "/") && origin.query == null && origin.ref == null)
    val url = URL(base.trimEnd('/') + path)
    val conn = url.openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false; conn.connectTimeout = if (path == "/health") 5000 else 15000; conn.readTimeout = if (path == "/health") 8000 else 45000
        if (body != null) { conn.requestMethod = "POST"; conn.doOutput = true; conn.setRequestProperty("Content-Type", "application/json"); conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
        val status = conn.responseCode
        if (status !in 200..299) {
            val raw = conn.errorStream?.let { readBounded(it, 8192) }
            val detail = try { JSONObject(raw ?: "{}").optString("error") } catch (_: Exception) { "" }
            throw IllegalStateException(if (detail.isNotBlank()) detail.take(300) else when(status) {
                404 -> "Функция пока недоступна на сервере (404)"
                429 -> "Слишком много запросов. Повторите позже."
                else -> "Ошибка сервера (HTTP $status)"
            })
        }
        return readBounded(conn.inputStream, 2000000).also { JSONObject(it) }
    } finally { conn.disconnect() }
}
class MainActivity : Activity() {
    private lateinit var web: WebView
    private var startupReady = false
    private var updateChecking = false
    private var updateForeground = false
    private var updateRelease: UpdatePolicy.Release? = null
    private val updateSchedule = AutoUpdateSchedule()
    private val updateHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val updateExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val updateTick = object : Runnable {
        override fun run() {
            if (!updateForeground || isFinishing || isDestroyed || !autoUpdateEnabled()) return
            if (updateSchedule.due(android.os.SystemClock.elapsedRealtime(), startupReady,
                    updateForeground, autoUpdateEnabled(), onlineForUpdates(), updateChecking)) {
                checkForUpdates(false)
            }
            updateHandler.postDelayed(this, 60_000L)
        }
    }
    private fun autoUpdateEnabled() = prefs(this).getBoolean("auto_update_check", true)
    private fun onlineForUpdates() = try { hasNetwork() } catch (_: Exception) { false }
    private fun scheduleUpdateCheck() {
        updateHandler.removeCallbacks(updateTick)
        if (startupReady && updateForeground && autoUpdateEnabled() && !isFinishing && !isDestroyed)
            updateHandler.postDelayed(updateTick, 4_000L)
    }
    private fun installedBuild(): Long = packageManager.getPackageInfo(packageName, 0).let {
        if (android.os.Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()
    }
    private fun showUpdateNotice() {
        if (!startupReady || !updateForeground || isFinishing || isDestroyed || !::web.isInitialized) return
        val code = if (autoUpdateEnabled()) updateRelease?.code ?: 0L else 0L
        // Only a validated numeric value crosses the JS bridge; no remote strings or URLs.
        web.evaluateJavascript("if(window.astroUpdateNotice)window.astroUpdateNotice($code)", null)
    }
    override fun onResume() {
        super.onResume()
        updateForeground = true
        showUpdateNotice()
        scheduleUpdateCheck()
    }
    override fun onPause() {
        updateForeground = false
        updateHandler.removeCallbacks(updateTick)
        super.onPause()
    }
    private var tts: TextToSpeech? = null
    private val networkExecutor = ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue<Runnable>(2))
    private val requestLock = Any()
    private val requests = mutableMapOf<String, String?>()
    private var destroyed = false
    private fun hasNetwork(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
    @Volatile private var speechReady = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setupScreen()
        } catch (e: Exception) { showStartupFailure(e) }
    }
    private fun showStartupFailure(e: Exception) {
        android.util.Log.e("AstroLifeStartup", "Startup failed: " + e.javaClass.name, e)
        val text = android.widget.TextView(this).apply {
            setTextColor(android.graphics.Color.WHITE); setBackgroundColor(0xff10132a.toInt())
            setPadding(32, 96, 32, 32); textSize = 18f
            this.text = "AstroLife: не удалось запустить интерфейс. Не удаляйте данные. Передайте разработчику тип ошибки: " + e.javaClass.simpleName
        }
        setContentView(text)
    }
    private fun setupScreen() {
        web = WebView(this)
        val root = android.widget.FrameLayout(this)
        root.addView(web, android.widget.FrameLayout.LayoutParams(-1, -1))
        root.setBackgroundColor(0xff10132a.toInt())
        // Install the decor before touching system bars. PhoneWindow.getInsetsController()
        // can throw before setContentView, even with a Kotlin safe-call on its result.
        setContentView(root)
        window.statusBarColor = 0xff10132a.toInt(); window.navigationBarColor = 0xff10132a.toInt()
        // Apply insets when the view is attached; no direct access to an uncreated decor.
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                view.windowInsetsController?.setSystemBarsAppearance(0,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
                android.view.WindowInsets.CONSUMED
            }
            window.setDecorFitsSystemWindows(false)
            root.post { if (root.isAttachedToWindow) root.requestApplyInsets() }
        }
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        web.settings.javaScriptEnabled = true; web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false; web.settings.allowContentAccess = false
        web.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        web.webViewClient = object: WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse =
                loader.shouldInterceptRequest(r.url) ?: WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean = r.url.host != "appassets.androidplatform.net" || r.url.scheme != "https"
        }
        web.addJavascriptInterface(Bridge(), "Native")
        web.loadUrl("$ORIGIN/assets/index.html")
    }
    override fun onDestroy() {
        synchronized(requestLock) { destroyed = true; requests.clear() }
        updateHandler.removeCallbacks(updateTick)
        updateExecutor.shutdownNow()
        networkExecutor.shutdownNow()
        tts?.stop(); tts?.shutdown()
        if (::web.isInitialized) {
            web.removeJavascriptInterface("Native")
            (web.parent as? android.view.ViewGroup)?.removeView(web)
            web.destroy()
        }
        super.onDestroy()
    }
    private fun checkForUpdates(manual: Boolean) {
        if (!startupReady || !updateForeground || isDestroyed || isFinishing) return
        fun inform(text: String) {
            if (manual) AlertDialog.Builder(this).setTitle("Обновления").setMessage(text).setPositiveButton("OK", null).show()
        }
        if (updateChecking) { inform("Проверка уже выполняется. Повторите позже."); return }
        if (!onlineForUpdates()) { inform("Нет интернета. Локальные функции доступны."); return }
        val installed = try { installedBuild() } catch (_: Exception) { inform("Не удалось определить номер сборки."); return }
        updateChecking = true
        val progress = if (manual) AlertDialog.Builder(this).setTitle("Обновления")
            .setMessage("Проверяем опубликованные выпуски… Установленная сборка: $installed")
            .setPositiveButton("Закрыть", null).create().also { it.show() } else null
        try {
            updateExecutor.execute {
                val result = runCatching { AppUpdater.check() }
                runOnUiThread finish@{
                    updateChecking = false
                    if (isDestroyed || isFinishing) return@finish
                    updateSchedule.record(android.os.SystemClock.elapsedRealtime(), result.isSuccess)
                    val release = result.getOrNull()
                    updateRelease = release?.takeIf { UpdatePolicy.newer(it.code, installed) }
                    showUpdateNotice()
                    if (!manual || progress?.isShowing != true) return@finish
                    progress.dismiss()
                    if (!updateForeground) return@finish
                    val dialog = AlertDialog.Builder(this).setTitle("Обновления AstroLife")
                    when {
                        result.isFailure -> dialog.setMessage("Не удалось проверить обновления. Попробуйте позже. Установленная сборка: $installed")
                        release == null -> dialog.setMessage("Опубликованных обновлений пока нет. Установленная сборка: $installed")
                        !UpdatePolicy.newer(release.code, installed) -> dialog.setMessage("Более новой сборки нет. Установленная сборка: $installed")
                        else -> dialog.setMessage("Доступна сборка ${release.code} (0.3.5). Размер: ${release.size} байт. Откроется официальный выпуск GitHub. Скачивание и установка — с вашего согласия. Не отключайте Play Защиту.")
                            .setNeutralButton("Открыть выпуск") { _, _ -> openRelease(release.code) }
                    }
                    dialog.setPositiveButton("OK", null).show()
                }
            }
        } catch (_: Exception) {
            updateChecking = false
            updateSchedule.record(android.os.SystemClock.elapsedRealtime(), false)
            progress?.dismiss()
            inform("Сеть занята. Повторите проверку позже.")
        }
    }
    private fun openRelease(code: Long) {
        if (!updateForeground || isFinishing || isDestroyed) return
        try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(UpdatePolicy.releasePage(code))).addCategory(Intent.CATEGORY_BROWSABLE)) }
        catch (_: Exception) { AlertDialog.Builder(this).setMessage("Не найден браузер для открытия GitHub.").setPositiveButton("OK", null).show() }
    }
    inner class Bridge {
        @JavascriptInterface fun donationAvailable(): Boolean = DonationPolicy.confirmationReady() && DonationPolicy.configuredUrl() != null
        @JavascriptInterface fun donationConfirmed(): Boolean = DonationPolicy.confirmedForCurrentUser()
        @JavascriptInterface fun openDonation() { runOnUiThread {
            if (!updateForeground || isFinishing || isDestroyed) return@runOnUiThread
            if (!DonationPolicy.confirmationReady()) return@runOnUiThread
            val url = DonationPolicy.configuredUrl() ?: return@runOnUiThread
            AlertDialog.Builder(this@MainActivity).setTitle("Добровольная поддержка")
                .setMessage("Откроется внешняя платёжная страница. Проверьте получателя и сумму перед оплатой. Донат добровольный. После подтверждения платежа станет доступна форма пожеланий и предложений. Астрологические функции остаются бесплатными.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Открыть страницу") { _, _ ->
                    if (!isFinishing && !isDestroyed && updateForeground) {
                        try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }
                        catch (_: Exception) { AlertDialog.Builder(this@MainActivity).setMessage("Не найдено приложение для открытия платёжной страницы.").setPositiveButton("OK", null).show() }
                    }
                }.show()
        } }
        @JavascriptInterface fun feedbackAvailable(): Boolean = FeedbackPolicy.configuredEmail() != null
        @JavascriptInterface fun openFeedback(topic: String, name: String, email: String, contact: String, text: String) { runOnUiThread {
            if (!updateForeground || isFinishing || isDestroyed) return@runOnUiThread
            if (!DonationPolicy.confirmedForCurrentUser()) return@runOnUiThread
            val recipient = FeedbackPolicy.configuredEmail() ?: return@runOnUiThread
            val draft = FeedbackPolicy.draft(topic, name, email, contact, text)
            if (draft == null) {
                AlertDialog.Builder(this@MainActivity).setMessage("Проверьте текст обращения и контактные данные.").setPositiveButton("OK", null).show()
                return@runOnUiThread
            }
            val uri = android.net.Uri.parse("mailto:" + recipient + "?subject=" + android.net.Uri.encode(draft.subject) + "&body=" + android.net.Uri.encode(draft.body))
            try { startActivity(Intent(Intent.ACTION_SENDTO, uri)) }
            catch (_: Exception) { AlertDialog.Builder(this@MainActivity).setMessage("Не найдена почтовая программа. Установите или настройте её, затем повторите попытку.").setPositiveButton("OK", null).show() }
        } }
        @JavascriptInterface fun checkUpdates() { runOnUiThread { checkForUpdates(true) } }
        @JavascriptInterface fun openAvailableUpdate() { runOnUiThread {
            // Revalidate using the fixed manifest before opening a release that may have been withdrawn.
            checkForUpdates(true)
        } }
        @JavascriptInterface fun updateSettings() { runOnUiThread {
            if (!updateForeground || isDestroyed || isFinishing) return@runOnUiThread
            AlertDialog.Builder(this@MainActivity).setTitle("Автоматическая проверка обновлений")
                .setMessage(if (autoUpdateEnabled()) "Включена. Проверка только при открытом приложении, без фоновой установки." else "Выключена. Ручная проверка остаётся доступной.")
                .setPositiveButton(if (autoUpdateEnabled()) "Выключить" else "Включить") { _, _ ->
                    val enabled = !autoUpdateEnabled()
                    prefs(this@MainActivity).edit().putBoolean("auto_update_check", enabled).apply()
                    updateSchedule.reset()
                    if (!enabled) updateRelease = null
                    showUpdateNotice()
                    scheduleUpdateCheck()
                }.setNegativeButton("Закрыть", null).show()
        } }
        @JavascriptInterface fun markReady() { runOnUiThread {
            if (!startupReady && !isDestroyed && !isFinishing) {
                startupReady = true
                android.util.Log.i("AstroLifeStartup", "UI_READY")
                try { tts = TextToSpeech(this@MainActivity) { status -> speechReady = status == TextToSpeech.SUCCESS } }
                catch (e: Exception) { android.util.Log.w("AstroLifeStartup", "TTS unavailable", e) }
                scheduleUpdateCheck()
            }
        } }
        @JavascriptInterface fun voices(): String {
            val result = JSONArray()
            if (speechReady) tts?.voices?.filter { !it.isNetworkConnectionRequired }?.sortedBy { it.name }?.forEach { v -> result.put(JSONObject().put("id",v.name).put("name",v.name).put("lang",v.locale.language)) }
            return result.toString()
        }
        @JavascriptInterface fun speak(text: String, voiceId: String, speed: Double): String {
            if (!speechReady || tts == null) return JSONObject().put("error", "Голосовой движок не готов").toString()
            runOnUiThread {
                val engine = tts ?: return@runOnUiThread
                engine.setLanguage(Locale.forLanguageTag("ru-RU"))
                engine.voices?.firstOrNull { it.name == voiceId && it.locale.language == "ru" && !it.isNetworkConnectionRequired }?.let { engine.voice = it }
                engine.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                engine.setSpeechRate(speed.coerceIn(0.5, 2.0).toFloat())
                engine.speak(text.take(3500), TextToSpeech.QUEUE_FLUSH, null, "daily")
            }
            return "{}"
        }
        @JavascriptInterface fun stopSpeech() { runOnUiThread { tts?.stop() } }

        @JavascriptInterface fun saveSession(raw: String): Boolean = try {
            val value = JSONObject(raw)
            require(value.optString("token").matches(Regex("[a-f0-9]{64}")))
            val user = value.getJSONObject("user")
            require(user.getString("email").length in 1..254 && user.getString("role") in listOf("owner", "user"))
            val plain = JSONObject().put("base", settings()).put("expires", System.currentTimeMillis() + 86400000L).put("session", value).toString()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, sessionKey())
            val packed = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
            prefs(this@MainActivity).edit().putString("session_v1", packed).commit()
        } catch (_: Exception) { false }
        @JavascriptInterface fun clearSession() { prefs(this@MainActivity).edit().remove("session_v1").commit() }
        @JavascriptInterface fun loadSession(): String = try {
            val packed = prefs(this@MainActivity).getString("session_v1", null)
            if (packed == null) "" else {
                val parts = packed.split(":")
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, sessionKey(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
                val value = JSONObject(String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8))
                if (value.getString("base") != settings() || value.getLong("expires") <= System.currentTimeMillis()) { clearSession(); "" }
                else value.getJSONObject("session").toString()
            }
        } catch (_: Exception) { clearSession(); "" }
        @JavascriptInterface fun settings(): String = prefs(this@MainActivity).getString("base", DEFAULT_API) ?: DEFAULT_API
        @JavascriptInterface fun configure(base: String) { if (settings() != base.trim()) prefs(this@MainActivity).edit().putString("base", base.trim()).remove("sky").remove("session_v1").commit() }
        @JavascriptInterface fun cached(): String = prefs(this@MainActivity).getString("sky", "") ?: ""
        @JavascriptInterface fun isOnline(): Boolean = try { hasNetwork() } catch (_: Exception) { false }
        // Do not block the JavaScript bridge while DNS, TLS or HTTP are waiting.
        @JavascriptInterface fun startRequest(path: String, body: String): String {
            if (!isOnline()) return ""
            val id = UUID.randomUUID().toString()
            val base = settings()
            synchronized(requestLock) {
                if (destroyed || requests.size >= 4) return ""
                requests[id] = null
                try {
                    networkExecutor.execute {
                        val result = try { request(base, path, body.ifEmpty { null }) }
                            catch (e: Exception) { JSONObject().put("error", e.message ?: "Ошибка сети").toString() }
                        synchronized(requestLock) { if (requests.containsKey(id)) requests[id] = result }
                    }
                } catch (_: Exception) { requests.remove(id); return "" }
            }
            return id
        }
        @JavascriptInterface fun takeResponse(id: String): String = synchronized(requestLock) {
            val result = requests[id] ?: return@synchronized ""
            requests.remove(id)
            result
        }
        @JavascriptInterface fun discardRequest(id: String) { synchronized(requestLock) { requests.remove(id) } }
        @JavascriptInterface fun notifications(enabled: Boolean) {
            prefs(this@MainActivity).edit().putBoolean("notify", false).apply()
            if (enabled) runOnUiThread { if (!isDestroyed && !isFinishing) AlertDialog.Builder(this@MainActivity).setTitle("Уведомления").setMessage("Фоновые уведомления временно отключены в диагностической сборке.").setPositiveButton("OK", null).show() }
        }
        @JavascriptInterface fun share(value: String) { runOnUiThread { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, value), "Поделиться")) } }
        @JavascriptInterface fun clear() { prefs(this@MainActivity).edit().clear().apply() }
    }
}
