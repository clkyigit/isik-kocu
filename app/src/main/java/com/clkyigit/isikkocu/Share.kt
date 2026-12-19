package com.clkyigit.isikkocu

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Pro: sosyal medyaya özel paylaşım hedefleri. w/h = 0 -> fotoğraf olduğu gibi. */
enum class Platform(
    @StringRes val label: Int,
    val w: Int,
    val h: Int,
    val packages: List<String>,
    val saveOnly: Boolean = false
) {
    IG_POST(R.string.sh_ig_post, 1080, 1350, listOf("com.instagram.android")),
    IG_STORY(R.string.sh_ig_story, 1080, 1920, listOf("com.instagram.android")),
    TIKTOK(R.string.sh_tiktok, 1080, 1920, listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")),
    FACEBOOK(R.string.sh_facebook, 1080, 1350, listOf("com.facebook.katana")),
    X(R.string.sh_x, 1600, 900, listOf("com.twitter.android")),
    LINKEDIN(R.string.sh_linkedin, 1200, 1200, listOf("com.linkedin.android")),
    WHATSAPP(R.string.sh_whatsapp, 0, 0, listOf("com.whatsapp", "com.whatsapp.w4b")),
    YOUTUBE(R.string.sh_youtube, 1280, 720, emptyList(), saveOnly = true),
    OTHER(R.string.sh_other, 0, 0, emptyList());

    val keepsOriginal get() = w == 0
}

object SocialShare {
    private val faces by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build()
        )
    }

    /** Kırpmada odak: yüzlerin ortası (yoksa görüntü ortası). Normalize. */
    suspend fun focusOf(src: Bitmap): PointF? = runCatching {
        val small = Person.scaled(src, 720)
        val list = faces.process(InputImage.fromBitmap(small, 0)).await()
        if (list.isEmpty()) null else {
            val cx = list.map { it.boundingBox.exactCenterX() }.average().toFloat() / small.width
            val cy = list.map { it.boundingBox.exactCenterY() }.average().toFloat() / small.height
            PointF(cx, cy)
        }
    }.getOrNull()

    /**
     * crop = true: platform oranına kırpar (yüz üst üçte bire yakın kalır).
     * crop = false: fotoğrafın tamamı görünür, kenarlar fotoğrafın bulanık hâliyle doldurulur.
     */
    fun format(src: Bitmap, p: Platform, crop: Boolean, focus: PointF?): Bitmap {
        if (p.keepsOriginal) return src
        val out = Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val target = p.w.toFloat() / p.h
        val img = src.width.toFloat() / src.height
        if (crop) {
            val (cw, ch) = if (img > target) (src.height * target) to src.height.toFloat() else src.width.toFloat() to (src.width / target)
            val fx = (focus?.x ?: 0.5f) * src.width
            val fy = (focus?.y ?: 0.45f) * src.height
            val left = (fx - cw / 2f).coerceIn(0f, src.width - cw)
            val top = (if (focus != null) fy - ch * 0.38f else fy - ch / 2f).coerceIn(0f, src.height - ch)
            c.drawBitmap(
                src,
                Rect(left.roundToInt(), top.roundToInt(), (left + cw).roundToInt(), (top + ch).roundToInt()),
                RectF(0f, 0f, p.w.toFloat(), p.h.toFloat()),
                paint
            )
        } else {
            // Bulanık arka plan: küçült-büyüt ile ucuz bulanıklık, hafif karartma
            val coverK = max(p.w.toFloat() / src.width, p.h.toFloat() / src.height)
            val tiny = Bitmap.createScaledBitmap(
                src, max(1, (src.width * coverK / 24).roundToInt()), max(1, (src.height * coverK / 24).roundToInt()), true
            )
            val bw = src.width * coverK
            val bh = src.height * coverK
            val dim = Paint(paint).apply {
                colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(0.75f, 0.75f, 0.75f, 1f) })
            }
            c.drawBitmap(tiny, null, RectF((p.w - bw) / 2f, (p.h - bh) / 2f, (p.w + bw) / 2f, (p.h + bh) / 2f), dim)
            tiny.recycle()
            val fitK = min(p.w.toFloat() / src.width, p.h.toFloat() / src.height)
            val fw = src.width * fitK
            val fh = src.height * fitK
            c.drawBitmap(src, null, RectF((p.w - fw) / 2f, (p.h - fh) / 2f, (p.w + fw) / 2f, (p.h + fh) / 2f), paint)
        }
        return out
    }

    /** Paylaşım için önbelleğe JPEG yazar ve içerik adresini döndürür. */
    fun toCache(context: Context, bmp: Bitmap, ai: Boolean): Uri {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "NaysPic_${System.currentTimeMillis()}.jpg")
        f.writeBytes(encodeJpeg(bmp, ai))
        return FileProvider.getUriForFile(context, context.packageName + ".files", f)
    }

    /** true: hedef uygulama açıldı; false: sistem paylaşım menüsü kullanıldı. */
    fun send(context: Context, uri: Uri, p: Platform): Boolean {
        val base = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Leave.expected = true
        for (pkg in p.packages) {
            try {
                context.startActivity(Intent(base).setPackage(pkg))
                return true
            } catch (_: ActivityNotFoundException) {
            }
        }
        context.startActivity(Intent.createChooser(base, null))
        return false
    }

    fun encodeJpeg(bmp: Bitmap, ai: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
        val bytes = out.toByteArray()
        return if (ai) AiLabel.insert(bytes) else bytes
    }
}

/**
 * YZ ile düzenlenen fotoğraflara IPTC "dijital kaynak türü" bilgisini (XMP) yazar.
 * Instagram, Facebook ve TikTok bu bilgiyi okuyup "YZ bilgisi" etiketini gösterebilir.
 */
object AiLabel {
    private const val NS = "http://ns.adobe.com/xap/1.0/\u0000"
    private const val XMP =
        "<?xpacket begin=\"\uFEFF\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>" +
            "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" +
            "<rdf:Description rdf:about=\"\" xmlns:Iptc4xmpExt=\"http://iptc.org/std/Iptc4xmpExt/2008-02-29/\" " +
            "xmlns:xmp=\"http://ns.adobe.com/xap/1.0/\" " +
            "Iptc4xmpExt:DigitalSourceType=\"http://cv.iptc.org/newscodes/digitalsourcetype/compositeWithTrainedAlgorithmicMedia\" " +
            "xmp:CreatorTool=\"NaysPic (AI edit)\"/></rdf:RDF></x:xmpmeta><?xpacket end=\"w\"?>"

    fun insert(jpeg: ByteArray): ByteArray {
        if (jpeg.size < 4 || jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte()) return jpeg
        // JFIF (APP0) varsa ondan sonra ekle
        var pos = 2
        if (jpeg[2] == 0xFF.toByte() && jpeg[3] == 0xE0.toByte()) {
            val len = ((jpeg[4].toInt() and 0xFF) shl 8) or (jpeg[5].toInt() and 0xFF)
            pos = 4 + len
        }
        val payload = (NS + XMP).toByteArray(Charsets.UTF_8)
        val segLen = payload.size + 2
        if (segLen > 0xFFFF) return jpeg
        val seg = ByteArray(4 + payload.size)
        seg[0] = 0xFF.toByte(); seg[1] = 0xE1.toByte()
        seg[2] = (segLen shr 8).toByte(); seg[3] = (segLen and 0xFF).toByte()
        System.arraycopy(payload, 0, seg, 4, payload.size)
        return jpeg.copyOfRange(0, pos) + seg + jpeg.copyOfRange(pos, jpeg.size)
    }
}
