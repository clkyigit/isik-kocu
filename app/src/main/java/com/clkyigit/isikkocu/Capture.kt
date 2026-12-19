package com.clkyigit.isikkocu

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

private val captureExecutor = Executors.newSingleThreadExecutor()

/**
 * Fotoğrafı belleğe alır; döndürür, (ön kamerada) aynalar, şablon oranında kırpar,
 * istenirse otomatik düzeltir ve galerinin Kamera klasörüne kaydeder.
 * @param face dik görüntüde (aynalanmamış) yüz kutusu — düzeltme için ölçüm bölgesi
 */
fun takeShot(
    context: Context,
    capture: ImageCapture,
    mirror: Boolean,
    template: Template?,
    enhance: Boolean,
    face: NRect?,
    onResult: (Boolean) -> Unit
) {
    val main = ContextCompat.getMainExecutor(context)
    capture.takePicture(captureExecutor, object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
            val ok = try {
                val rot = image.imageInfo.rotationDegrees
                val raw = image.toBitmap()
                image.close()
                var bmp = transform(raw, rot, mirror)
                if (enhance) {
                    val f = face?.let { if (mirror) NRect(1 - it.r, it.t, 1 - it.l, it.b) else it }
                    bmp = Enhance.apply(bmp, f)
                }
                if (template != null && !template.free) bmp = cropTo(bmp, template)
                save(context, bmp)
            } catch (e: Exception) {
                Log.e("NaysPic", "Çekim işlenemedi", e)
                runCatching { image.close() }
                false
            }
            main.execute { onResult(ok) }
        }

        override fun onError(exc: ImageCaptureException) {
            Log.e("NaysPic", "Çekim hatası", exc)
            main.execute { onResult(false) }
        }
    })
}

private fun transform(src: Bitmap, rotation: Int, mirror: Boolean): Bitmap {
    if (rotation == 0 && !mirror) return src
    val m = Matrix()
    m.postRotate(rotation.toFloat())
    if (mirror) m.postScale(-1f, 1f)
    val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    if (out !== src) src.recycle()
    return out
}

private fun cropTo(src: Bitmap, t: Template): Bitmap {
    val c = centerCrop(src.width, src.height, t.aw, t.ah)
    val x = (c.l * src.width).roundToInt()
    val y = (c.t * src.height).roundToInt()
    val w = (c.w * src.width).roundToInt().coerceAtMost(src.width - x)
    val h = (c.h * src.height).roundToInt().coerceAtMost(src.height - y)
    // LinkedIn yuvarlak kırpmayı platform kendisi yapar; kare kaydedilir.
    val out = Bitmap.createBitmap(src, x, y, w, h)
    if (out !== src) src.recycle()
    return out
}

private fun save(context: Context, bmp: Bitmap): Boolean = saveJpeg(context, bmp, "NaysPic_") != null

/** JPEG olarak DCIM/Camera'ya kaydeder; bitmap'i geri dönüştürür. */
fun saveJpeg(context: Context, bmp: Bitmap, prefix: String): android.net.Uri? {
    val name = prefix + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Camera")
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: run { bmp.recycle(); return null }
    return try {
        val bytes = SocialShare.encodeJpeg(bmp, ai = "_ai_" in prefix)
        val ok = resolver.openOutputStream(uri)?.use { it.write(bytes); true } ?: false
        if (ok) uri else { resolver.delete(uri, null, null); null }
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        null
    } finally {
        bmp.recycle()
    }
}

/** Çekim sonrası hafif, doğal düzeltme: pozlama (yüze göre), beyaz dengesi, kontrast. */
object Enhance {
    fun apply(src: Bitmap, face: NRect?): Bitmap {
        // Küçük kopya üzerinde ölç
        val sw = 256
        val sh = max(1, src.height * sw / src.width)
        val small = Bitmap.createScaledBitmap(src, sw, sh, true)
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        small.recycle()

        var rS = 0.0; var gS = 0.0; var bS = 0.0
        for (p in px) { rS += (p shr 16) and 0xFF; gS += (p shr 8) and 0xFF; bS += p and 0xFF }
        val n = px.size.toDouble()
        val rA = rS / n; val gA = gS / n; val bA = bS / n
        val grey = (rA + gA + bA) / 3.0
        // Gri-dünya beyaz dengesi, yarı şiddetle ve ±%10 sınırla
        fun wb(a: Double) = (1.0 + ((grey / max(a, 1.0)) - 1.0) * 0.5).coerceIn(0.9, 1.1)
        val kr = wb(rA); val kg = wb(gA); val kb = wb(bA)

        // Pozlama: yüz (yoksa tüm kare) parlaklığını ~150'ye çek
        var lS = 0.0; var lN = 0
        val x0 = ((face?.l ?: 0f) * sw).toInt().coerceIn(0, sw - 1)
        val x1 = ((face?.r ?: 1f) * sw).toInt().coerceIn(x0 + 1, sw)
        val y0 = ((face?.t ?: 0f) * sh).toInt().coerceIn(0, sh - 1)
        val y1 = ((face?.b ?: 1f) * sh).toInt().coerceIn(y0 + 1, sh)
        for (y in y0 until y1) for (x in x0 until x1) {
            val p = px[y * sw + x]
            lS += 0.299 * ((p shr 16) and 0xFF) + 0.587 * ((p shr 8) and 0xFF) + 0.114 * (p and 0xFF); lN++
        }
        val mean = (lS / max(lN, 1)).coerceIn(10.0, 245.0)
        val gamma = (ln(150.0 / 255.0) / ln(mean / 255.0)).coerceIn(0.75, 1.35)

        fun lut(k: Double) = IntArray(256) { i ->
            var v = (i * k / 255.0).coerceIn(0.0, 1.0).pow(gamma)
            // hafif S eğrisi
            v += 0.08 * (v - 0.5) * (1 - kotlin.math.abs(2 * v - 1))
            (v * 255).roundToInt().coerceIn(0, 255)
        }
        val lr = lut(kr); val lg = lut(kg); val lb = lut(kb)

        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        if (out !== src) src.recycle()
        val w = out.width
        val row = IntArray(w)
        for (y in 0 until out.height) {
            out.getPixels(row, 0, w, 0, y, w, 1)
            for (i in 0 until w) {
                val p = row[i]
                row[i] = (p and -0x1000000) or (lr[(p shr 16) and 0xFF] shl 16) or
                    (lg[(p shr 8) and 0xFF] shl 8) or lb[p and 0xFF]
            }
            out.setPixels(row, 0, w, 0, y, w, 1)
        }
        return out
    }
}
