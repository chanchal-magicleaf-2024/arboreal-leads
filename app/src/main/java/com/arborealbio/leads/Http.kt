package com.arborealbio.leads

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Network transfer only (no Android code), so it can be tested on a computer. */
object Http {
    fun validSyncUrl(url: String): Boolean =
        url.startsWith("https://script.google.com/") && url.endsWith("/exec")

    private fun open(url: String, connectMs: Int, readMs: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectMs
            readTimeout = readMs
            instanceFollowRedirects = false
            useCaches = false
        }

    private fun body(c: HttpURLConnection): String {
        if (c.responseCode != 200) throw IOException("Server returned ${c.responseCode}")
        return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /** Apps Script answers a POST with a redirect; the reply is then fetched with a GET. */
    fun postJson(url: String, json: String, connectMs: Int = 20000, readMs: Int = 60000): String {
        val c = open(url, connectMs, readMs)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val bytes = json.toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            if (code != 302 && code != 303) return body(c)
            val next = URL(URL(url), c.getHeaderField("Location") ?: throw IOException("Missing redirect")).toString()
            if (url.startsWith("https:") && !next.startsWith("https:")) throw IOException("Unsafe redirect")
            val g = open(next, connectMs, readMs)
            try { return body(g) } finally { g.disconnect() }
        } finally {
            c.disconnect()
        }
    }
}
