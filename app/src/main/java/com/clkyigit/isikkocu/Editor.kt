package com.clkyigit.isikkocu

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private enum class Aspect(val label: String, val w: Int, val h: Int) {
    FREE("", 0, 0), ORIGINAL("", -1, -1),
    SQ("1:1", 1, 1), P45("4:5", 4, 5), P34("3:4", 3, 4), P916("9:16", 9, 16), L169("16:9", 16, 9), L32("3:2", 3, 2)
}

private data class Adjust(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f
) {
    val isZero get() = brightness == 0f && contrast == 0f && saturation == 0f && warmth == 0f
}

private fun colorMatrix(a: Adjust): android.graphics.ColorMatrix {
    val m = android.graphics.ColorMatrix()
    m.setSaturation(1f + a.saturation)
    val c = 1f + a.contrast * 0.6f
    val t = (1f - c) * 128f + a.brightness * 70f
    m.postConcat(
        android.graphics.ColorMatrix(
            floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)
        )
    )
    m.postConcat(
        android.graphics.ColorMatrix(
            floatArrayOf(
                1f + a.warmth * 0.12f, 0f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f, 0f,
                0f, 0f, 1f - a.warmth * 0.12f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    return m
}

private fun orient(src: Bitmap, quarter: Int, flip: Boolean): Bitmap {
    if (quarter % 4 == 0 && !flip) return src
    val m = Matrix()
    if (flip) m.postScale(-1f, 1f)
    m.postRotate(quarter * 90f)
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
}

private fun cropOf(src: Bitmap, c: NRect): Bitmap {
    val x = (c.l * src.width).roundToInt().coerceIn(0, src.width - 1)
    val y = (c.t * src.height).roundToInt().coerceIn(0, src.height - 1)
    val w = (c.w * src.width).roundToInt().coerceIn(1, src.width - x)
    val h = (c.h * src.height).roundToInt().coerceIn(1, src.height - y)
    if (x == 0 && y == 0 && w == src.width && h == src.height) return src
    return Bitmap.createBitmap(src, x, y, w, h)
}

private fun applyColor(src: Bitmap, a: Adjust): Bitmap {
    if (a.isZero) return src
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    Canvas(out).drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(colorMatrix(a))
    })
    return out
}

/** Seçilen orana göre ortalanmış en büyük kırpma (normalize, piksel oranı dikkate alınır). */
private fun maxRect(aspect: Aspect, pw: Int, ph: Int, origRatio: Float): NRect {
    val a = when {
        aspect.w == 0 -> return NRect(0f, 0f, 1f, 1f)
        aspect.w < 0 -> origRatio
        else -> aspect.w.toFloat() / aspect.h
    }
    val img = pw.toFloat() / ph
    return if (img > a) {
        val w = a / img
        NRect((1 - w) / 2, 0f, (1 + w) / 2, 1f)
    } else {
        val h = img / a
        NRect(0f, (1 - h) / 2, 1f, (1 + h) / 2)
    }
}

@Composable
fun EditorScreen(uri: Uri, onCancel: () -> Unit, onSaved: () -> Unit, onPro: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val base by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { decodeScaled(context, uri, 1600) }
    }
    var quarter by remember { mutableIntStateOf(0) }
    var flip by remember { mutableStateOf(false) }
    var aspect by remember { mutableStateOf(Aspect.FREE) }
    var crop by remember { mutableStateOf(NRect(0f, 0f, 1f, 1f)) }
    var adjust by remember { mutableStateOf(Adjust()) }
    var autoFix by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var shape by remember { mutableStateOf(ShapeParams()) }
    var aiOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    val b0 = base
    val preview = remember(b0, quarter, flip) { b0?.let { orient(it, quarter, flip) } }
    val origRatio = remember(b0, quarter) {
        if (b0 == null) 1f else if (quarter % 2 == 0) b0.width.toFloat() / b0.height else b0.height.toFloat() / b0.width
    }
    val croppedPrev = remember(preview, crop) { preview?.let { cropOf(it, crop) } }
    var shaped by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(croppedPrev, shape) {
        val c = croppedPrev ?: return@LaunchedEffect
        if (shape.isZero) { shaped = null; return@LaunchedEffect }
        delay(120)
        shaped = withContext(Dispatchers.Default) { Shape.apply(c, shape) }
    }
    val filter = remember(adjust) { if (adjust.isZero) null else ColorFilter.colorMatrix(ColorMatrix(colorMatrix(adjust).array)) }

    fun resetCrop(a: Aspect = aspect) {
        val p = preview ?: return
        crop = maxRect(a, p.width, p.height, origRatio)
    }

    fun save() {
        if (saving) return
        saving = true
        scope.launch {
            val out = withContext(Dispatchers.IO) {
                runCatching {
                    val full = decodeScaled(context, uri, 4000) ?: return@runCatching null
                    val o = orient(full, quarter, flip)
                    if (o !== full) full.recycle()
                    var c = cropOf(o, crop)
                    if (c !== o) o.recycle()
                    if (!shape.isZero && Pro.isPro) {
                        val sh = Shape.apply(c, shape)
                        if (sh !== c) c.recycle()
                        c = sh
                    }
                    var col = applyColor(c, adjust)
                    if (col !== c) c.recycle()
                    if (autoFix && Pro.isPro) col = Enhance.apply(col, null)
                    saveJpeg(context, col, "NaysPic_edit_")
                }.getOrNull()
            }
            saving = false
            Toast.makeText(context, context.getString(if (out != null) R.string.saved else R.string.save_failed), Toast.LENGTH_SHORT).show()
            if (out != null) onSaved()
        }
    }

    if (aiOpen) {
        AiScreen(
            prepare = {
                val full = decodeScaled(context, uri, 4000) ?: return@AiScreen null
                val o = orient(full, quarter, flip)
                if (o !== full) full.recycle()
                val c = cropOf(o, crop)
                if (c !== o) o.recycle()
                c
            },
            onClose = { aiOpen = false },
            onSaved = onSaved
        )
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel), color = Color.White) }
            Spacer(Modifier.weight(1f))
            Text(stringResource(R.string.gal_edit), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.weight(1f))
            Button(onClick = { save() }, enabled = preview != null && !saving) {
                Text(stringResource(R.string.ed_save))
            }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(18.dp),
            contentAlignment = Alignment.Center
        ) {
            val p = preview
            if (p == null || saving) {
                CircularProgressIndicator(color = Gold)
            } else if (tab == 0) {
                CropArea(p, filter, crop, aspect, origRatio) { crop = it }
            } else {
                val cp = croppedPrev ?: p
                val disp = (if (!shape.isZero) shaped else null) ?: cp
                ShapePreview(disp, cp.height, filter, shape, showGuides = tab == 2)
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            Chip("✂ " + stringResource(R.string.ed_crop), active = tab == 0) { tab = 0 }
            Chip("🎚 " + stringResource(R.string.ed_adjust), active = tab == 1) { tab = 1 }
            Chip("✨ " + stringResource(R.string.ai_short), active = false) { aiOpen = true }
            Chip("🧍 " + stringResource(R.string.ed_shape) + if (!Pro.isPro) " 🔒" else "", active = tab == 2) {
                if (Pro.isPro) tab = 2 else onPro()
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .heightIn(max = 260.dp)
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            if (tab == 0) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Chip("⟲", active = false) { quarter = (quarter + 3) % 4; aspect = Aspect.FREE; crop = NRect(0f, 0f, 1f, 1f) }
                    Chip("⟳", active = false) { quarter = (quarter + 1) % 4; aspect = Aspect.FREE; crop = NRect(0f, 0f, 1f, 1f) }
                    Chip("⇋", active = flip) { flip = !flip }
                    Aspect.entries.forEach { a ->
                        val label = when (a) {
                            Aspect.FREE -> stringResource(R.string.ed_free)
                            Aspect.ORIGINAL -> stringResource(R.string.ed_original)
                            else -> a.label
                        }
                        Chip(label, active = a == aspect) { aspect = a; resetCrop(a) }
                    }
                    Chip("↺ " + stringResource(R.string.ed_reset), active = false) {
                        quarter = 0; flip = false; aspect = Aspect.FREE; crop = NRect(0f, 0f, 1f, 1f)
                    }
                }
            } else if (tab == 2) {
                AdjustSlider(stringResource(R.string.ed_width), shape.width) { shape = shape.copy(width = it) }
                Text(stringResource(R.string.ed_width_hint), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                RangeSlider(stringResource(R.string.ed_center), shape.centerX, 0.2f..0.8f) { shape = shape.copy(centerX = it) }
                AdjustSlider(stringResource(R.string.ed_height), shape.height) { shape = shape.copy(height = it) }
                Text(stringResource(R.string.ed_height_hint), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                RangeSlider(stringResource(R.string.ed_line), shape.lineY, 0.3f..0.85f) { shape = shape.copy(lineY = it) }
                TextButton(onClick = { shape = ShapeParams() }) {
                    Text("↺ " + stringResource(R.string.ed_reset), color = Gold)
                }
            } else {
                AdjustSlider(stringResource(R.string.ed_brightness), adjust.brightness) { adjust = adjust.copy(brightness = it) }
                AdjustSlider(stringResource(R.string.ed_contrast), adjust.contrast) { adjust = adjust.copy(contrast = it) }
                AdjustSlider(stringResource(R.string.ed_saturation), adjust.saturation) { adjust = adjust.copy(saturation = it) }
                AdjustSlider(stringResource(R.string.ed_warmth), adjust.warmth) { adjust = adjust.copy(warmth = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "✨ " + stringResource(R.string.cam_fix) + if (!Pro.isPro) " 🔒" else "",
                        color = Color.White, modifier = Modifier.weight(1f)
                    )
                    Switch(checked = autoFix, onCheckedChange = { if (Pro.isPro) autoFix = it else onPro() })
                }
                TextButton(onClick = { adjust = Adjust(); autoFix = false }) {
                    Text("↺ " + stringResource(R.string.ed_reset), color = Gold)
                }
            }
        }
    }
}

@Composable
private fun AdjustSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.width(96.dp))
        Slider(
            value = value,
            onValueChange = { onChange(if (abs(it) < 0.04f) 0f else it) },
            valueRange = -1f..1f,
            modifier = Modifier.weight(1f)
        )
        Text("${(value * 100).roundToInt()}", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, modifier = Modifier.width(40.dp))
    }
}

@Composable
private fun RangeSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.width(96.dp))
        Slider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(40.dp))
    }
}

/** Şekillendirilmiş önizleme + merkez ve uzatma çizgisi kılavuzları. */
@Composable
private fun ShapePreview(bmp: Bitmap, srcH: Int, filter: ColorFilter?, shape: ShapeParams, showGuides: Boolean) {
    val img = remember(bmp) { bmp.asImageBitmap() }
    Box(Modifier.fillMaxSize()) {
        Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = filter)
        if (showGuides) {
            ComposeCanvas(Modifier.fillMaxSize()) {
                val sc = min(size.width / bmp.width, size.height / bmp.height)
                val dw = bmp.width * sc
                val dh = bmp.height * sc
                val ox = (size.width - dw) / 2f
                val oy = (size.height - dh) / 2f
                val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(18f, 12f))
                val x = ox + shape.centerX * dw
                drawLine(Gold, Offset(x, oy), Offset(x, oy + dh), 2.dp.toPx(), pathEffect = dash)
                val y = oy + shape.lineY * srcH * sc
                drawLine(Color.White, Offset(ox, y), Offset(ox + dw, y), 2.dp.toPx(), pathEffect = dash)
            }
        }
    }
}

/** Görüntü + sürüklenebilir kırpma çerçevesi (köşeler boyut, iç kısım taşıma). */
@Composable
private fun CropArea(
    bmp: Bitmap,
    filter: ColorFilter?,
    crop: NRect,
    aspect: Aspect,
    origRatio: Float,
    onCrop: (NRect) -> Unit
) {
    var box by remember { mutableStateOf(IntSize.Zero) }
    val img = remember(bmp) { bmp.asImageBitmap() }
    val density = LocalDensity.current
    val touch = with(density) { 36.dp.toPx() }
    var current by remember { mutableStateOf(crop) }
    current = crop

    val pw = bmp.width.toFloat()
    val ph = bmp.height.toFloat()
    val scale = if (box.width == 0) 1f else min(box.width / pw, box.height / ph)
    val dw = pw * scale
    val dh = ph * scale
    val ox = (box.width - dw) / 2f
    val oy = (box.height - dh) / 2f
    // normalize birimde h/w oranı (oran kilidi için)
    val ratio = when {
        aspect.w == 0 -> 0f
        aspect.w < 0 -> (pw / ph) / origRatio
        else -> (pw / ph) / (aspect.w.toFloat() / aspect.h)
    }
    val minS = 0.08f

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(bmp, aspect, box) {
                var mode = -1 // 0..3 köşe, 4 taşı
                detectDragGestures(
                    onDragStart = { p ->
                        val c = current
                        val corners = listOf(
                            Offset(ox + c.l * dw, oy + c.t * dh), Offset(ox + c.r * dw, oy + c.t * dh),
                            Offset(ox + c.l * dw, oy + c.b * dh), Offset(ox + c.r * dw, oy + c.b * dh)
                        )
                        val near = corners.withIndex().minBy { hypot(it.value.x - p.x, it.value.y - p.y) }
                        mode = when {
                            hypot(near.value.x - p.x, near.value.y - p.y) < touch -> near.index
                            p.x in corners[0].x..corners[3].x && p.y in corners[0].y..corners[3].y -> 4
                            else -> -1
                        }
                    },
                    onDrag = { change, d ->
                        change.consume()
                        val c = current
                        val dx = d.x / dw
                        val dy = d.y / dh
                        val n = when (mode) {
                            4 -> {
                                val mx = dx.coerceIn(-c.l, 1f - c.r)
                                val my = dy.coerceIn(-c.t, 1f - c.b)
                                NRect(c.l + mx, c.t + my, c.r + mx, c.b + my)
                            }
                            in 0..3 -> {
                                val sx = if (mode == 1 || mode == 3) 1f else -1f
                                val sy = if (mode >= 2) 1f else -1f
                                val ax = if (sx > 0) c.l else c.r
                                val ay = if (sy > 0) c.t else c.b
                                val cx = if (sx > 0) c.r else c.l
                                val cy = if (sy > 0) c.b else c.t
                                val roomX = if (sx > 0) 1f - ax else ax
                                val roomY = if (sy > 0) 1f - ay else ay
                                var w = ((cx + dx - ax) * sx).coerceIn(minS, roomX)
                                var h = ((cy + dy - ay) * sy).coerceIn(minS, roomY)
                                if (ratio > 0f) {
                                    h = w * ratio
                                    if (h > roomY) { h = roomY; w = h / ratio }
                                    if (h < minS) { h = minS; w = h / ratio }
                                }
                                val l = if (sx > 0) ax else ax - w
                                val t = if (sy > 0) ay else ay - h
                                NRect(l, t, l + w, t + h)
                            }
                            else -> c
                        }
                        current = n
                        onCrop(n)
                    }
                )
            }
    ) {
        Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = filter)
        ComposeCanvas(Modifier.fillMaxSize()) {
            val l = ox + crop.l * dw
            val t = oy + crop.t * dh
            val r = ox + crop.r * dw
            val b = oy + crop.b * dh
            val dim = Color.Black.copy(alpha = 0.6f)
            drawRect(dim, Offset(ox, oy), GSize(dw, t - oy))
            drawRect(dim, Offset(ox, b), GSize(dw, oy + dh - b))
            drawRect(dim, Offset(ox, t), GSize(l - ox, b - t))
            drawRect(dim, Offset(r, t), GSize(ox + dw - r, b - t))
            val grid = Color.White.copy(alpha = 0.35f)
            for (i in 1..2) {
                val x = l + (r - l) * i / 3f
                val y = t + (b - t) * i / 3f
                drawLine(grid, Offset(x, t), Offset(x, b), 1.dp.toPx())
                drawLine(grid, Offset(l, y), Offset(r, y), 1.dp.toPx())
            }
            drawRect(Gold, Offset(l, t), GSize(r - l, b - t), style = Stroke(2.dp.toPx()))
            val k = 18.dp.toPx()
            val sw = 4.dp.toPx()
            listOf(Triple(l, t, 1f to 1f), Triple(r, t, -1f to 1f), Triple(l, b, 1f to -1f), Triple(r, b, -1f to -1f))
                .forEach { (x, y, s) ->
                    drawLine(Gold, Offset(x, y), Offset(x + k * s.first, y), sw)
                    drawLine(Gold, Offset(x, y), Offset(x, y + k * s.second), sw)
                }
        }
    }
}
