package com.astrolife.app

import android.app.*
import android.os.Bundle
import android.content.Context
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
private fun request(base: String, path: String, body: String? = null): String {
    require(path in listOf("/sky", "/chart", "/ai", "/places", "/rectify", "/auth/register", "/auth/login", "/auth/me", "/auth/logout", "/auth/delete"))
    val url = URL(base.trimEnd('/') + path)
    require(url.protocol == "https" && url.userInfo == null)
    val conn = url.openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false; conn.connectTimeout = 15000; conn.readTimeout = 45000
        if (body != null) { conn.requestMethod = "POST"; conn.doOutput = true; conn.setRequestProperty("Content-Type", "application/json"); conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
        require(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
        return conn.inputStream.bufferedReader().use { it.readText() }.also { require(it.length < 2000000); JSONObject(it) }
    } finally { conn.disconnect() }
}
class MainActivity : Activity() {
    private lateinit var web: WebView
    private var tts: TextToSpeech? = null
    @Volatile private var speechReady = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this) { status -> speechReady = status == TextToSpeech.SUCCESS }
        window.statusBarColor = 0xff10132a.toInt(); window.navigationBarColor = 0xff10132a.toInt()
        web = WebView(this); setContentView(web)
        // Android 15+ edge-to-edge: keep controls outside system bars.
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            web.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            web.requestApplyInsets()
        }
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        web.settings.javaScriptEnabled = true; web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false; web.settings.allowContentAccess = false
        web.webViewClient = object: WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? = loader.shouldInterceptRequest(r.url)
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean = r.url.host != "appassets.androidplatform.net" || r.url.scheme != "https"
        }
        web.addJavascriptInterface(Bridge(), "Native")
        web.loadUrl("$ORIGIN/assets/index.html")
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("sky", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<SkyWorker>(6, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }
    override fun onDestroy() { tts?.stop(); tts?.shutdown(); super.onDestroy() }
    inner class Bridge {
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

        @JavascriptInterface fun settings(): String = prefs(this@MainActivity).getString("base", DEFAULT_API) ?: DEFAULT_API
        @JavascriptInterface fun configure(base: String) { prefs(this@MainActivity).edit().putString("base", base.trim()).remove("sky").apply() }
        @JavascriptInterface fun cached(): String = prefs(this@MainActivity).getString("sky", "") ?: ""
        @JavascriptInterface fun call(path: String, body: String): String = try {
            val result = request(settings(), path, body.ifEmpty { null }); if(path == "/sky") prefs(this@MainActivity).edit().putString("sky", result).apply(); result
        } catch(e: Exception) { JSONObject().put("error", e.message ?: "Ошибка сети").toString() }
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
