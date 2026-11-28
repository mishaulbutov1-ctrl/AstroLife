package com.astrolife.app

import org.json.JSONObject
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Read-only foreground or user-initiated check. No APK download or installation inside the app. */
internal object AppUpdater {
    private const val MAX_MANIFEST = 16384
    fun check(): UpdatePolicy.Release? {
        var address = UpdatePolicy.MANIFEST
        repeat(6) {
            require(UpdatePolicy.manifestUrlAllowed(address)) { "Недопустимый адрес обновления" }
            val connection = URL(address).openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 5000
                connection.readTimeout = 5000
                connection.useCaches = false
                connection.setRequestProperty("Accept", "application/json, application/octet-stream")
                when (val status = connection.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val next = connection.getHeaderField("Location") ?: error("Нет адреса перенаправления")
                        address = URI(address).resolve(next).toString()
                    }
                    404 -> if (address == UpdatePolicy.MANIFEST) return null else error("Файл обновления недоступен")
                    200 -> {
                        val out = java.io.ByteArrayOutputStream()
                        connection.inputStream.use { input ->
                            val buffer = ByteArray(2048)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                require(out.size() + count <= MAX_MANIFEST) { "Слишком большой манифест" }
                                out.write(buffer, 0, count)
                            }
                        }
                        val json = JSONObject(out.toString("UTF-8"))
                        return UpdatePolicy.release(json.opt("schema"), json.opt("package"), json.opt("versionName"),
                            json.opt("versionCode"), json.opt("size"), json.opt("sha256"))
                            ?: error("Некорректный манифест обновления")
                    }
                    else -> error("Сервис обновлений недоступен (HTTP $status)")
                }
            } finally { connection.disconnect() }
        }
        error("Слишком много перенаправлений")
    }
}
