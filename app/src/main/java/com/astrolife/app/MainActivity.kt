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
import android.content.pm.PackageManager
import android.webkit.*
import android.speech.tts.TextToSpeech
import android.media.AudioAttributes
import java.util.Locale
import org.json.JSONArray
import androidx.webkit.WebViewAssetLoader
import androidx.work.*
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
    private lateinit var updater: AppUpdater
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
        tts = TextToSpeech(this) { status -> speechReady = status == TextToSpeech.SUCCESS }
        window.statusBarColor = 0xff10132a.toInt(); window.navigationBarColor = 0xff10132a.toInt()
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.setSystemBarsAppearance(0,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        }
        web = WebView(this)
        val root = android.widget.FrameLayout(this)
        root.addView(web, android.widget.FrameLayout.LayoutParams(-1, -1))
        root.setBackgroundColor(0xff10132a.toInt())
        setContentView(root)
        // Android 15+ edge-to-edge: keep controls outside system bars.
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                android.view.WindowInsets.CONSUMED
            }
            root.requestApplyInsets()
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
        updater = AppUpdater(this)
        web.loadUrl("$ORIGIN/assets/index.html")
        web.postDelayed({ if (!isDestroyed && !isFinishing && hasNetwork()) updater.check(false) }, 2500)
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("sky", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<SkyWorker>(6, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }
    override fun onDestroy() {
        synchronized(requestLock) { destroyed = true; requests.clear() }
        networkExecutor.shutdownNow()
        if (::updater.isInitialized) updater.close()
        tts?.stop(); tts?.shutdown()
        web.removeJavascriptInterface("Native")
        (web.parent as? android.view.ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }
    inner class Bridge {
        @JavascriptInterface fun checkUpdates() { runOnUiThread { if (!isDestroyed && !isFinishing) updater.check(true) } }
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
        @JavascriptInterface fun notifications(enabled: Boolean) { prefs(this@MainActivity).edit().putBoolean("notify", enabled).apply(); if(enabled && android.os.Build.VERSION.SDK_INT >= 33) runOnUiThread { requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1) } }
        @JavascriptInterface fun share(value: String) { runOnUiThread { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, value), "Поделиться")) } }
        @JavascriptInterface fun clear() { prefs(this@MainActivity).edit().clear().apply() }
    }
}
class SkyWorker(context: Context, params: WorkerParameters): Worker(context, params) {
    override fun doWork(): Result {
        val p = prefs(applicationContext); val base = p.getString("base", DEFAULT_API) ?: DEFAULT_API; if(base.isBlank()) return Result.success()
        return try {
            p.edit().putString("sky", request(base, "/sky")).apply()
            val day = java.time.LocalDate.now().toString()
            if(p.getBoolean("notify", false) && p.getString("notified", "") != day && (android.os.Build.VERSION.SDK_INT < 33 || applicationContext.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED)) {
                val nm = applicationContext.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(NotificationChannel("daily", "Гороскоп", NotificationManager.IMPORTANCE_DEFAULT))
                val pi = PendingIntent.getActivity(applicationContext, 0, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                nm.notify(1, Notification.Builder(applicationContext, "daily").setSmallIcon(android.R.drawable.ic_menu_today).setContentTitle("AstroLife").setContentText("Астрономические данные обновлены. Откройте гороскоп.").setContentIntent(pi).setAutoCancel(true).build()); p.edit().putString("notified", day).apply()
            }; Result.success()
        } catch(e: Exception) { Result.retry() }
    }
}
