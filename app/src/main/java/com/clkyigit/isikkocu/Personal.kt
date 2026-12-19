package com.clkyigit.isikkocu

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Kişisel mod (yalnızca test APK'sı): kendi Gemini API anahtarınla, kredi ve sunucu olmadan YZ düzenleme.
 * Anahtar yalnızca bu telefonda saklanır.
 */
object Personal {
    const val DEFAULT_MODEL = "gemini-3.1-flash-image"

    /** Denenebilecek görüntü modelleri (kota sorunu olursa birini seç). */
    val models = listOf(
        "gemini-3.1-flash-image",
        "gemini-3.1-flash-image-preview",
        "gemini-3.1-flash-lite-image",
        "gemini-3-pro-image-preview"
    )

    val enabled get() = BuildConfig.DEBUG
    val ready get() = enabled && Prefs.geminiKey.isNotBlank()

    fun prompt(effect: AiEffect, strong: Boolean): String {
        val what = when (effect) {
            AiEffect.SLIM -> "Make this person look slimmer, with less body fat"
            AiEffect.FULL -> "Make this person look heavier and fuller-bodied"
            AiEffect.MUSCULAR -> "Make this person look more muscular and athletic, with defined muscles"
            AiEffect.TALL -> "Make this person look taller, with longer legs"
            AiEffect.SHORT -> "Make this person look shorter"
        }
        val how = if (strong) "clearly and boldly (about 20-25 percent), an exaggerated but still photorealistic and anatomically plausible change" else "very subtly (about 3-5 percent), so the change looks natural and is not obvious"
        return "Edit this photo. $what, $how. " +
            "Only change the body shape of the main person in the center of the image. " +
            "Keep their face, identity, skin tone, hair, clothing, pose and expression the same. " +
            "Keep the exact same framing, camera distance, zoom and crop: do not zoom out, do not extend the canvas and do not add body parts that are not already visible. The person must stay in the same position and size in the frame so the result lines up with the input. " +
            "Do not change any other person. Keep the background, lighting, colors, framing, " +
            "image size and aspect ratio exactly the same. Photorealistic result."
    }

    suspend fun edit(region: Bitmap, effect: AiEffect, strong: Boolean): Bitmap = withContext(Dispatchers.IO) {
        val jpeg = ByteArrayOutputStream().also { region.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray()
                    .put(JSONObject().put("inline_data", JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))))
                    .put(JSONObject().put("text", prompt(effect, strong))))
            }))
            put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("IMAGE")))
        }
        val model = Prefs.geminiModel.ifBlank { DEFAULT_MODEL }
        val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20_000
            conn.readTimeout = 120_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-goog-api-key", Prefs.geminiKey.trim())
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrDefault("HTTP $code")
                throw CloudError("api: $msg")
            }
            val parts = JSONObject(text).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            for (i in 0 until parts.length()) {
                val p = parts.getJSONObject(i)
                val d = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                val bytes = Base64.decode(d.getString("data"), Base64.DEFAULT)
                return@withContext BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?.copy(Bitmap.Config.ARGB_8888, false) ?: throw CloudError("bad-image")
            }
            throw CloudError("no-image")
        } finally {
            conn.disconnect()
        }
    }
}
