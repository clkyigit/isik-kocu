package com.clkyigit.isikkocu

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

val Gold = Color(0xFFE8B84A)
private val Green = Color(0xFF34C759)
private val Amber = Color(0xFFFFB020)
private val Red = Color(0xFFFF453A)

@Composable
fun CoachApp() {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    // Sekmeler arasında ortak: ses ve lambalar
    val voice = remember { Voice(context) }
    DisposableEffect(Unit) { onDispose { voice.shutdown() } }
    val prefs = remember { LightPrefs(context) }
    val autoLight = remember { AutoLight(prefs) }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var mode by rememberSaveable { mutableStateOf(CoachMode.PORTRE) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        if (!granted) {
            PermissionScreen { launcher.launch(Manifest.permission.CAMERA) }
        } else if (landscape) {
            // Yatayda sekmeler solda dikey liste: hep görünür kalsın
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .width(124.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center
                ) {
                    CoachMode.entries.forEach { m ->
                        RailItem(stringResource(m.title), m == mode) { mode = m }
                    }
                    Spacer(Modifier.height(8.dp))
                    LanguageSwitch(Modifier.align(Alignment.CenterHorizontally))
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    key(mode) { CoachCamera(mode, voice, prefs, autoLight) }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScrollableTabRow(
                        selectedTabIndex = mode.ordinal,
                        containerColor = Color.Black,
                        contentColor = Gold,
                        edgePadding = 0.dp,
                        modifier = Modifier.weight(1f),
                        indicator = { positions ->
                            TabRowDefaults.SecondaryIndicator(
                                Modifier.tabIndicatorOffset(positions[mode.ordinal]),
                                color = Gold
                            )
                        }
                    ) {
                        CoachMode.entries.forEach { m ->
                            Tab(
                                selected = m == mode,
                                onClick = { mode = m },
                                selectedContentColor = Gold,
                                unselectedContentColor = Color.White.copy(alpha = 0.6f),
                                text = { Text(stringResource(m.title), maxLines = 1) }
                            )
                        }
                    }
                    LanguageSwitch(Modifier.padding(horizontal = 8.dp))
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    key(mode) { CoachCamera(mode, voice, prefs, autoLight) }
                }
            }
        }
    }
}

@Composable
private fun RailItem(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(24.dp)
                .background(if (selected) Gold else Color.Transparent)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            color = if (selected) Gold else Color.White.copy(alpha = 0.6f),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

/** TR | EN — seçilen dil kaydedilir, ekran yeniden açılır. */
@Composable
private fun LanguageSwitch(modifier: Modifier = Modifier) {
    val activity = LocalContext.current as? android.app.Activity
    val current = LocalConfiguration.current.locales[0].language
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        listOf("tr" to "TR", "en" to "EN").forEachIndexed { i, (tag, label) ->
            if (i > 0) Text(" | ", color = Color.White.copy(alpha = 0.4f), fontSize = 13.sp)
            val on = if (tag == "tr") current == "tr" else current != "tr"
            Text(
                label,
                color = if (on) Gold else Color.White.copy(alpha = 0.6f),
                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                fontSize = 14.sp,
                modifier = Modifier
                    .clickable(enabled = !on && activity != null) { activity?.let { LocaleHelper.set(it, tag) } }
                    .padding(4.dp)
            )
        }
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(stringResource(R.string.perm_text), color = Color.White, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRequest) { Text(stringResource(R.string.perm_btn)) }
    }
}

@Composable
private fun CoachCamera(mode: CoachMode, voice: Voice, prefs: LightPrefs, autoLight: AutoLight) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // TextureView: yan çevirmede diğer düğmelerin üstüne çizmesin
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val ratio43 = remember {
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(ratio43)
            .build()
    }
    val tilt by rememberTilt()
    val currentTilt by rememberUpdatedState(tilt)
    val stabilizer = remember { TipStabilizer() }
    var guidance by remember { mutableStateOf(Guidance(0, emptyList())) }
    var stats by remember { mutableStateOf<FrameStats?>(null) }
    var rawReady by remember { mutableStateOf(false) }

    // Görüşme sekmesindeki 5 saniyelik kontrol
    val samples = remember { mutableListOf<Guidance>() }
    var checking by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<CheckResult?>(null) }

    var autoShoot by rememberSaveable { mutableStateOf(false) }
    var framing by rememberSaveable { mutableStateOf(Framing.YAKIN) }
    val currentFraming by rememberUpdatedState(framing)
    var voiceOn by rememberSaveable { mutableStateOf(false) }
    var autoLightOn by remember { mutableStateOf(prefs.auto) }
    var showLights by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val analyzer = FrameAnalyzer(mode.needsFace, mode.classify) { s ->
            mainExecutor.execute {
                val raw = Coach.evaluate(mode, s, currentTilt, currentFraming)
                rawReady = raw.ready
                val g = stabilizer.push(raw)
                guidance = g
                stats = s
                if (checking) samples += g
            }
        }

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder()
                .setResolutionSelector(ratio43)
                .build()
                .also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(640, 480),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(analysisExecutor, analyzer) }
            val selector = if (mode.frontCamera) CameraSelector.DEFAULT_FRONT_CAMERA
            else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis, imageCapture)
            } catch (e: Exception) {
                Log.e("NaysPic", "Kamera bağlanamadı", e)
            }
        }, mainExecutor)

        onDispose {
            if (providerFuture.isDone) runCatching { providerFuture.get().unbindAll() }
            analyzer.close()
            analysisExecutor.shutdown()
            voice.stop()
        }
    }

    fun capture() {
        takePhoto(context, imageCapture, mirror = mode.frontCamera) { ok ->
            Toast.makeText(
                context,
                context.getString(if (ok) R.string.saved else R.string.save_failed),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // Otomatik çekim: koşullar 1,2 sn uygun kalınca, o anki kare de uygunsa çeker
    // (grup modunda göz kırpma anına denk gelmemek için)
    val rawReadyNow by rememberUpdatedState(rawReady)
    LaunchedEffect(guidance.ready, autoShoot) {
        if (autoShoot && guidance.ready && mode != CoachMode.GORUSME) {
            delay(1200)
            repeat(20) {
                if (rawReadyNow) { capture(); return@LaunchedEffect }
                delay(100)
            }
        }
    }

    // Sesli yönlendirme
    val topTip = guidance.tips.firstOrNull()
    LaunchedEffect(voiceOn, topTip?.id, guidance.ready) {
        if (!voiceOn) return@LaunchedEffect
        if (guidance.ready) {
            val shooting = autoShoot && mode != CoachMode.GORUSME
            voice.say(context.getString(if (shooting) R.string.say_shooting else R.string.say_ready))
            return@LaunchedEffect
        }
        if (topTip == null) return@LaunchedEffect
        while (true) {
            voice.say(topTip.text(context))
            delay(7000)
        }
    }

    // Akıllı lambalar
    LaunchedEffect(autoLightOn) {
        if (!autoLightOn) return@LaunchedEffect
        while (true) {
            stats?.let { autoLight.step(it, mode) }
            delay(400)
        }
    }

    LaunchedEffect(checking) {
        if (checking) {
            samples.clear()
            delay(5000)
            checkResult = summarize(samples.toList())
            checking = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        CoachOverlay(mode, stats, guidance, tilt, framing)

        // Üst satır: ses — skor — lambalar
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Chip(
                text = (if (voiceOn) "🔊 " else "🔈 ") + stringResource(R.string.voice),
                active = voiceOn
            ) { voiceOn = !voiceOn; if (!voiceOn) voice.stop() }

            Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(50)) {
                val c = when {
                    guidance.ready -> Green
                    guidance.score >= 60 -> Amber
                    else -> Red
                }
                val count = stats?.faces?.size ?: 0
                val label = stringResource(R.string.score, guidance.score) +
                    if (mode == CoachMode.GRUP && count > 0) " · " + stringResource(R.string.group_count, count) else ""
                Text(
                    label,
                    color = c,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            Chip(text = "💡 " + stringResource(R.string.lights), active = autoLightOn) { showLights = true }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            if (mode == CoachMode.KISI) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    Framing.entries.forEach { f ->
                        Chip(stringResource(f.label), active = f == framing) { framing = f }
                    }
                }
            }
            Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(16.dp)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    if (guidance.tips.isEmpty()) {
                        Text(stringResource(R.string.ideal), color = Green, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    } else {
                        guidance.tips.take(3).forEach {
                            Text("• ${it.text(context)}", color = Color.White, fontSize = 15.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (mode == CoachMode.GORUSME) {
                    Button(onClick = { checking = true }, enabled = !checking) {
                        Text(stringResource(if (checking) R.string.checking else R.string.check_btn))
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = autoShoot, onCheckedChange = { autoShoot = it })
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.auto_shoot), color = Color.White)
                    }
                    Box(
                        Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .border(4.dp, Gold, CircleShape)
                            .clickable { capture() }
                    )
                }
            }
        }
    }

    checkResult?.let { r ->
        AlertDialog(
            onDismissRequest = { checkResult = null },
            confirmButton = { TextButton(onClick = { checkResult = null }) { Text(stringResource(R.string.ok)) } },
            title = { Text(stringResource(R.string.check_title, r.score)) },
            text = {
                Column {
                    if (r.tips.isEmpty()) Text(stringResource(R.string.check_ok))
                    else r.tips.forEach { Text("• ${it.text(context)}") }
                }
            }
        )
    }

    if (showLights) {
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        LightsDialog(
            prefs = prefs,
            autoOn = autoLightOn,
            onAutoChange = { autoLightOn = it; prefs.auto = it },
            onTest = {
                scope.launch {
                    runCatching {
                        stats?.let { autoLight.step(it, mode) }
                        autoLight.push(force = true)
                    }
                }
            },
            onDismiss = { showLights = false }
        )
    }
}

@Composable
private fun Chip(text: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (active) Gold.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.6f),
        shape = RoundedCornerShape(50),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text,
            color = if (active) Color.Black else Color.White,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

// ---------------- Çizimler ----------------

/** Analiz görüntüsü koordinatlarını (0..1) ekran koordinatlarına çevirir (FILL_CENTER, ön kamerada ayna). */
private class Mapper(w: Float, h: Float, private val imgW: Int, private val imgH: Int, private val mirror: Boolean) {
    private val scale = max(w / imgW, h / imgH)
    private val ox = (w - imgW * scale) / 2f
    private val oy = (h - imgH * scale) / 2f
    private val width = w
    fun map(nx: Float, ny: Float): Offset {
        val x = nx * imgW * scale + ox
        return Offset(if (mirror) width - x else x, ny * imgH * scale + oy)
    }
}

@Composable
private fun CoachOverlay(mode: CoachMode, stats: FrameStats?, guidance: Guidance, tilt: Tilt, framing: Framing) {
    Canvas(Modifier.fillMaxSize()) {
        // Üçler kuralı ızgarası
        val grid = Color.White.copy(alpha = 0.30f)
        val thin = 1.dp.toPx()
        for (i in 1..2) {
            val x = size.width * i / 3f
            val y = size.height * i / 3f
            drawLine(grid, Offset(x, 0f), Offset(x, size.height), thin)
            drawLine(grid, Offset(0f, y), Offset(size.width, y), thin)
        }

        // Su terazisi
        if (abs(tilt.fromVertical) < 70f) {
            val ok = abs(tilt.roll) < 2f
            rotate(tilt.roll, pivot = center) {
                drawLine(
                    if (ok) Green else Amber,
                    Offset(center.x - size.width * 0.25f, center.y),
                    Offset(center.x + size.width * 0.25f, center.y),
                    2.5f.dp.toPx()
                )
            }
        }

        if (stats != null) {
            val mp = Mapper(size.width, size.height, stats.imageW, stats.imageH, mode.frontCamera)
            val short = min(stats.imageW, stats.imageH).toFloat()

            // Hedef bölge
            val zone = Coach.target(mode, framing)
            var zoneCenter: Offset? = null
            if (zone != null) {
                val wN = zone.widthShort * short / stats.imageW
                val hN = zone.widthShort * short * 1.3f / stats.imageH
                val a = mp.map(zone.cx - wN / 2, zone.cy - hN / 2)
                val b = mp.map(zone.cx + wN / 2, zone.cy + hN / 2)
                val tl = Offset(min(a.x, b.x), min(a.y, b.y))
                val sz = GSize(abs(b.x - a.x), abs(b.y - a.y))
                drawRoundRect(
                    Gold.copy(alpha = 0.8f), tl, sz,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(sz.width * 0.35f),
                    style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f)))
                )
                zoneCenter = Offset(tl.x + sz.width / 2, tl.y + sz.height / 2)
            }

            // Yüz kutuları
            val placed = guidance.tips.none { it.id in Coach.placementIds }
            stats.faces.forEach { f ->
                val a = mp.map(f.left, f.top)
                val b = mp.map(f.right, f.bottom)
                val tl = Offset(min(a.x, b.x), min(a.y, b.y))
                val br = Offset(max(a.x, b.x), max(a.y, b.y))
                val color = when (mode) {
                    CoachMode.GRUP -> if ((f.eyesOpen ?: 1f) < 0.4f) Red else Green
                    else -> if (placed) Green else Color.White
                }
                drawCorners(tl, br, color)
            }

            val f = stats.face
            if (f != null && mode != CoachMode.GRUP) {
                val faceC = mp.map(f.cx, f.cy)

                // Yönlendirme oku: ön kamerada "yüzünü buraya getir", arka kamerada "telefonu bu yöne çevir"
                if (zoneCenter != null && hypot(zoneCenter.x - faceC.x, zoneCenter.y - faceC.y) > size.minDimension * 0.08f) {
                    if (mode.frontCamera) drawArrow(faceC, zoneCenter, Gold)
                    else drawArrow(zoneCenter, zoneCenter + (faceC - zoneCenter) * 0.8f, Gold)
                }

                // Işık yönü: parlak taraftan yüze doğru ok
                val hi = max(max(f.leftLuma, f.rightLuma), 1f)
                val vx = (f.rightLuma - f.leftLuma) / hi
                val vy = (f.bottomLuma - f.topLuma) / hi
                val mag = hypot(vx, vy)
                if (mag > 0.10f) {
                    val wN = f.right - f.left
                    val src = mp.map(f.cx + vx / mag * wN * 0.95f, f.cy + vy / mag * wN * 0.95f * stats.imageW / stats.imageH)
                    val edge = mp.map(f.cx + vx / mag * wN * 0.58f, f.cy + vy / mag * wN * 0.58f * stats.imageW / stats.imageH)
                    drawCircle(Amber, radius = 9.dp.toPx(), center = src)
                    drawArrow(src, edge, Amber)
                }
            }
        }

        // Her şey uygunsa yeşil çerçeve
        if (guidance.ready) drawRect(Green, style = Stroke(6.dp.toPx()))
    }
}

private fun DrawScope.drawCorners(tl: Offset, br: Offset, color: Color) {
    val len = min(br.x - tl.x, br.y - tl.y) * 0.22f
    val w = 3.dp.toPx()
    val cs = listOf(
        Triple(tl, 1f, 1f), Triple(Offset(br.x, tl.y), -1f, 1f),
        Triple(Offset(tl.x, br.y), 1f, -1f), Triple(br, -1f, -1f)
    )
    cs.forEach { (p, sx, sy) ->
        drawLine(color, p, Offset(p.x + len * sx, p.y), w, StrokeCap.Round)
        drawLine(color, p, Offset(p.x, p.y + len * sy), w, StrokeCap.Round)
    }
}

private fun DrawScope.drawArrow(from: Offset, to: Offset, color: Color) {
    val w = 4.dp.toPx()
    drawLine(color, from, to, w, StrokeCap.Round)
    val ang = atan2(to.y - from.y, to.x - from.x)
    val head = 16.dp.toPx()
    val path = Path().apply {
        moveTo(to.x, to.y)
        lineTo(to.x - head * cos(ang - 0.45f), to.y - head * sin(ang - 0.45f))
        lineTo(to.x - head * cos(ang + 0.45f), to.y - head * sin(ang + 0.45f))
        close()
    }
    drawPath(path, color)
}

private fun takePhoto(context: Context, capture: ImageCapture, mirror: Boolean, onResult: (Boolean) -> Unit) {
    val name = "NaysPic_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Camera") // galerinin ana Kamera klasörü
    }
    val meta = ImageCapture.Metadata().apply { isReversedHorizontal = mirror }
    val options = ImageCapture.OutputFileOptions
        .Builder(context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        .setMetadata(meta)
        .build()
    capture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(output: ImageCapture.OutputFileResults) = onResult(true)
        override fun onError(exc: ImageCaptureException) = onResult(false)
    })
}
