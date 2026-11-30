package com.arborealbio.leads

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

class AiException(message: String) : Exception(message)

private const val SEND_SIDE = 1600

/** Sends the card photo to the Google script, which calls the AI. The AI key is never on the phone. */
object AiReader {
    private val FIELDS = listOf("name", "company", "designation", "phone", "email", "other_phones")

    /** A smaller copy uploads faster on a weak network. */
    private fun encode(photo: File): String {
        val full = BitmapFactory.decodeFile(photo.path) ?: throw IOException("Photo could not be opened")
        val scale = minOf(1f, SEND_SIDE.toFloat() / maxOf(full.width, full.height))
        val small = Bitmap.createScaledBitmap(full, (full.width * scale).toInt(), (full.height * scale).toInt(), true)
        val bytes = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 75, bytes)
        return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    }

    /** Blocking: call from a background thread. */
    fun read(photo: File, url: String, key: String, limitMs: Int): Map<String, String> {
        val request = JSONObject().put("key", key).put("action", "scan").put("image", encode(photo)).toString()
        val text = Http.postJson(url, request, minOf(5000, limitMs), limitMs)
        try {
            val reply = JSONObject(text)
            if (!reply.optBoolean("ok")) {
                throw AiException(
                    when (val error = reply.optString("error")) {
                        "unauthorised" -> "wrong sync key"
                        "bad_batch" -> "update and redeploy the Google script"
                        "ai_not_configured" -> "OpenRouter key missing in the Google script"
                        "ai_http_401" -> "OpenRouter key rejected"
                        "ai_http_402" -> "OpenRouter credit or key limit used up"
                        "ai_http_429" -> "AI is busy"
                        else -> "AI error: $error"
                    }
                )
            }
            val card = reply.getJSONObject("card")
            return FIELDS.associateWith { card.optString(it).trim() }
        } catch (e: JSONException) {
            throw AiException("unexpected reply: check the script link and access")
        }
    }
}
