package com.clkyigit.isikkocu

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.camera2.CaptureRequest
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.util.Log
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size as GSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

val Gold = Color(0xFFE8B84A)
private val Green = Color(0xFF34C759)
private val Amber = Color(0xFFFFB020)
private val Red = Color(0xFFFF453A)

@Composable
fun CameraScreen(onBack: () -> Unit, onGallery: () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) { Leave.expected = true; launcher.launch(Manifest.permission.CAMERA) } }

    // Uygulama arka plandayken sensör, ses, lamba ve kamera döngüleri durur
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifeState by lifecycleOwner.lifecycle.currentStateAsState()
    val active = lifeState.isAtLeast(Lifecycle.State.STARTED)

    val voice = remember { Voice(context) }
    DisposableEffect(Unit) { onDispose { voice.shutdown() } }
    LaunchedEffect(active) { if (!active) voice.stop() }
    val prefs = remember { LightPrefs(context) }
    val autoLight = remember { AutoLight(prefs) }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var mode by rememberSaveable { mutableStateOf(CoachMode.PORTRE) }
    var showPro by remember { mutableStateOf(false) }
    val select: (CoachMode) -> Unit = { m -> if (m.pro && !Pro.isPro) showPro = true else mode = m }
    fun title(m: CoachMode) = context.getString(m.title) + if (m.pro && !Pro.isPro) " 🔒" else ""

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        if (!granted) {
            PermissionScreen { Leave.expected = true; launcher.launch(Manifest.permission.CAMERA) }
        } else if (landscape) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .width(132.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center
                ) {
                    RailItem("← " + stringResource(R.string.home), false, onBack)
                    CoachMode.entries.forEach { m -> RailItem(title(m), m == mode) { select(m) } }
                    Spacer(Modifier.height(8.dp))
                    TopExtras(Modifier.align(Alignment.CenterHorizontally)) { showPro = true }
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    key(mode) { CoachCamera(mode, voice, prefs, autoLight, active, onGallery) { showPro = true } }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "←", color = Color.White, fontSize = 22.sp,
                        modifier = Modifier
                            .clickable(onClick = onBack)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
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
                                onClick = { select(m) },
                                selectedContentColor = Gold,
                                unselectedContentColor = Color.White.copy(alpha = 0.6f),
                                text = { Text(title(m), maxLines = 1) }
                            )
                        }
                    }
                    TopExtras(Modifier.padding(horizontal = 6.dp)) { showPro = true }
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    key(mode) { CoachCamera(mode, voice, prefs, autoLight, active, onGallery) { showPro = true } }
                }
            }
        }
    }

    if (showPro) ProDialog { showPro = false }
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

/** ★ Pro ve TR | EN */
@Composable
internal fun TopExtras(modifier: Modifier = Modifier, onPro: () -> Unit) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.pro_chip),
            color = if (Pro.isPro) Gold else Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            modifier = Modifier
                .clickable(onClick = onPro)
                .padding(4.dp)
        )
        LanguageSwitch()
    }
}

@Composable
private fun LanguageSwitch(modifier: Modifier = Modifier) {
    val activity = LocalContext.current.findActivity()
    val current = LocalConfiguration.current.locales[0].language
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        listOf("tr" to "TR", "en" to "EN").forEachIndexed { i, (tag, label) ->
            if (i > 0) Text("|", color = Color.White.copy(alpha = 0.4f), fontSize = 13.sp)
            val on = if (tag == "tr") current == "tr" else current != "tr"
            Text(
                label,
                color = if (on) Gold else Color.White.copy(alpha = 0.6f),
                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                fontSize = 13.sp,
                modifier = Modifier
                    .clickable(enabled = !on && activity != null) { activity?.let { LocaleHelper.set(it, tag) } }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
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

private enum class Wb(val label: Int, val mode: Int) {
    AUTO(R.string.wb_auto, CaptureRequest.CONTROL_AWB_MODE_AUTO),
    DAY(R.string.wb_day, CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT),
    CLOUDY(R.string.wb_cloudy, CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT),
    TUNGSTEN(R.string.wb_tungsten, CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT),
    FLUO(R.string.wb_fluo, CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT)
}

@OptIn(ExperimentalCamera2Interop::class)
private fun setWb(cam: Camera, wb: Wb) {
    runCatching {
        Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(
            CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, wb.mode)
                .build()
        )
    }
}

private data class Rec(val evIndex: Int?, val zoom: Float?, val wb: Wb)

/** Mevcut kareye göre önerilen kamera ayarları. */
private fun recommend(cam: Camera?, s: FrameStats?, mode: CoachMode, framing: Framing, template: Template?): Rec {
    if (cam == null || s == null) return Rec(null, null, Wb.AUTO)
    val st = cam.cameraInfo.exposureState
    var ev: Int? = null
    if (st.isExposureCompensationSupported) {
        val step = st.exposureCompensationStep.toFloat().coerceAtLeast(0.1f)
        val cur = st.exposureCompensationIndex
        val deltaEv = if (mode == CoachMode.MANZARA) {
            val l = s.land
            when {
                l != null && l.skyClip > 0.08f -> -0.7f
                s.meanLuma < 85f && s.highClipPct < 0.02f -> 0.7f
                else -> 0f
            }
        } else {
            val f = s.face
            if (f == null) 0f else (ln(145f / f.luma.coerceAtLeast(5f)) / ln(2f)).coerceIn(-2f, 2f)
        }
        val d = if (abs(deltaEv) < 0.3f) 0 else (deltaEv / step).roundToInt()
        ev = (cur + d).coerceIn(st.exposureCompensationRange.lower, st.exposureCompensationRange.upper)
    }
    var zoom: Float? = null
    val zs = cam.cameraInfo.zoomState.value
    val spec = Coach.spec(mode, framing, template)
    val c = Coach.crop(s, template)
    val face = (if (c != null) s.inCrop(c) else s).face
    if (zs != null && spec != null && face != null && face.widthFrac > 0.01f) {
        val target = (spec.minW + spec.maxW) / 2f
        zoom = (zs.zoomRatio * target / face.widthFrac).coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
    }
    val wb = when {
        s.warmth > 15f -> Wb.TUNGSTEN
        s.warmth < -12f -> Wb.CLOUDY
        else -> Wb.AUTO
    }
    return Rec(ev, zoom, wb)
}

@SuppressLint("MissingPermission")
private fun lastLocation(ctx: Context): Location? {
    val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
    return listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
        .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
}

@SuppressLint("MissingPermission")
private fun requestLocation(ctx: Context, onLoc: (Location) -> Unit) {
    val lm = ctx.getSystemService(LocationManager::class.java) ?: return
    if (Build.VERSION.SDK_INT >= 30) {
        runCatching {
            lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, null, ContextCompat.getMainExecutor(ctx)) { l ->
                if (l != null) onLoc(l)
            }
        }
    }
}

private fun duration(ctx: Context, minutes: Int): String =
    if (minutes >= 60) ctx.getString(R.string.dur_hm, minutes / 60, minutes % 60)
    else ctx.getString(R.string.dur_m, minutes)

@Composable
private fun CoachCamera(
    mode: CoachMode,
    voice: Voice,
    prefs: LightPrefs,
    autoLight: AutoLight,
    active: Boolean,
    onGallery: () -> Unit,
    onPro: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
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
    val tilt by rememberTilt(active)
    val currentTilt by rememberUpdatedState(tilt)
    val stabilizer = remember { TipStabilizer() }
    var guidance by remember { mutableStateOf(Guidance(0, emptyList())) }
    var stats by remember { mutableStateOf<FrameStats?>(null) }
    var rawReady by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var analyzer by remember { mutableStateOf<FrameAnalyzer?>(null) }

    val kind = when (mode) {
        CoachMode.KISI -> TemplateKind.PERSON
        CoachMode.URUN -> TemplateKind.PRODUCT
        else -> null
    }
    var template by rememberSaveable { mutableStateOf<Template?>(null) }
    val currentTemplate by rememberUpdatedState(template?.takeIf { !it.free && Pro.isPro })
    var framing by rememberSaveable { mutableStateOf(Framing.YAKIN) }
    val currentFraming by rememberUpdatedState(framing)

    val samples = remember { mutableListOf<Guidance>() }
    var checking by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<CheckResult?>(null) }

    var autoShoot by rememberSaveable { mutableStateOf(false) }
    var voiceOn by rememberSaveable { mutableStateOf(false) }
    var autoLightOn by remember { mutableStateOf(prefs.auto) }
    var showLights by remember { mutableStateOf(false) }

    val hasCamSettings = mode == CoachMode.KISI || mode == CoachMode.MANZARA
    var showSettings by remember { mutableStateOf(false) }
    var autoCam by rememberSaveable { mutableStateOf(false) }
    var autoFix by rememberSaveable { mutableStateOf(false) }
    var wb by remember { mutableStateOf(Wb.AUTO) }

    // Pro: görünüm koçluğu (zayıf / dolgun / kaslı, uzun / kısa)
    val hasLook = LookCoach.supports(mode)
    var body by rememberSaveable { mutableStateOf(BodyLook.NATURAL) }
    var height by rememberSaveable { mutableStateOf(HeightLook.NATURAL) }
    var showLook by remember { mutableStateOf(false) }
    val lookOn = Pro.isPro && hasLook && (body != BodyLook.NATURAL || height != HeightLook.NATURAL)
    val currentLook by rememberUpdatedState(if (lookOn) Look(body, height) else null)
    val currentCamera by rememberUpdatedState(camera)

    DisposableEffect(lifecycleOwner) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val a = FrameAnalyzer(mode.needsFace, mode.classify, mode.landscape) { s ->
            mainExecutor.execute {
                val look = currentLook?.copy(zoom = currentCamera?.cameraInfo?.zoomState?.value?.zoomRatio)
                val raw = Coach.evaluate(mode, s, currentTilt, currentFraming, currentTemplate, look)
                rawReady = raw.ready
                val g = stabilizer.push(raw)
                guidance = g
                stats = s
                if (checking) samples += g
            }
        }
        analyzer = a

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
                .also { it.setAnalyzer(analysisExecutor, a) }
            val selector = if (mode.frontCamera) CameraSelector.DEFAULT_FRONT_CAMERA
            else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis, imageCapture)
            } catch (e: Exception) {
                Log.e("NaysPic", "Kamera bağlanamadı", e)
            }
        }, mainExecutor)

        onDispose {
            if (providerFuture.isDone) runCatching { providerFuture.get().unbindAll() }
            a.close()
            analysisExecutor.shutdown()
            voice.stop()
            camera = null
        }
    }

    // Şablon oranını analize bildir; şablon değişince önerileri sıfırla
    LaunchedEffect(currentTemplate, analyzer) {
        analyzer?.cropAspect = currentTemplate?.let { it.aw to it.ah }
        stabilizer.reset()
    }

    fun capture() {
        val f = stats?.face?.let { NRect(it.left, it.top, it.right, it.bottom) }
        takeShot(
            context, imageCapture, mirror = mode.frontCamera, template = currentTemplate,
            enhance = autoFix && Pro.isPro, face = f
        ) { ok ->
            Toast.makeText(
                context,
                context.getString(if (ok) R.string.saved else R.string.save_failed),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // Otomatik çekim
    val rawReadyNow by rememberUpdatedState(rawReady)
    LaunchedEffect(guidance.ready, autoShoot, active) {
        if (active && autoShoot && guidance.ready && mode != CoachMode.GORUSME) {
            delay(1200)
            repeat(20) {
                if (rawReadyNow) { capture(); return@LaunchedEffect }
                delay(100)
            }
        }
    }

    // Sesli yönlendirme
    val topTip = guidance.tips.firstOrNull()
    LaunchedEffect(voiceOn, active, topTip?.id, guidance.ready) {
        if (!voiceOn || !active) return@LaunchedEffect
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
    LaunchedEffect(autoLightOn, active) {
        if (!autoLightOn || !active) return@LaunchedEffect
        while (true) {
            stats?.let { autoLight.step(it, mode) }
            delay(400)
        }
    }

    // Otomatik kamera ayarı (Pro): yüze odak/ölçüm, pozlama telafisi
    val latestStats by rememberUpdatedState(stats)
    LaunchedEffect(autoCam, active, camera) {
        val cam = camera
        if (!autoCam || !active || cam == null || !Pro.isPro || !hasCamSettings) return@LaunchedEffect
        var tick = 0
        while (true) {
            delay(1000)
            val s = latestStats ?: continue
            val f = s.face
            if (f != null && tick % 2 == 0 && previewView.width > 0) {
                val mp = Mapper(previewView.width.toFloat(), previewView.height.toFloat(), s.imageW, s.imageH, mode.frontCamera)
                val p = mp.map(f.cx, f.cy)
                val point = previewView.meteringPointFactory.createPoint(p.x, p.y)
                runCatching {
                    cam.cameraControl.startFocusAndMetering(
                        FocusMeteringAction.Builder(
                            point,
                            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB
                        ).setAutoCancelDuration(3, java.util.concurrent.TimeUnit.SECONDS).build()
                    )
                }
            }
            val rec = recommend(cam, s, mode, currentFraming, currentTemplate)
            val cur = cam.cameraInfo.exposureState.exposureCompensationIndex
            rec.evIndex?.let { target ->
                if (target != cur) runCatching {
                    cam.cameraControl.setExposureCompensationIndex(cur + (target - cur).coerceIn(-1, 1))
                }
            }
            tick++
        }
    }

    // Altın saat (Manzara)
    var goldenText by remember { mutableStateOf<String?>(null) }
    var location by remember { mutableStateOf<Location?>(null) }
    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) {
            location = lastLocation(context)
            if (location == null) requestLocation(context) { location = it }
        }
    }
    val hasLocPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    LaunchedEffect(mode) {
        if (mode == CoachMode.MANZARA && hasLocPerm) {
            location = lastLocation(context)
            if (location == null) requestLocation(context) { location = it }
        }
    }
    LaunchedEffect(location, active) {
        val loc = location ?: return@LaunchedEffect
        while (active) {
            val g = Sun.golden(loc.latitude, loc.longitude)
            goldenText = when {
                g == null -> null
                g.now -> context.getString(R.string.golden_now, duration(context, g.minutes))
                else -> context.getString(
                    R.string.golden_next,
                    DateFormat.getTimeInstance(DateFormat.SHORT, Locale.getDefault()).format(Date(g.atMillis)),
                    duration(context, g.minutes)
                )
            }
            delay(60_000)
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
        CoachOverlay(mode, stats, guidance, tilt, framing, currentTemplate)

        // Üst: ses + ayarlar — skor — lambalar
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip(text = if (voiceOn) "🔊" else "🔈", active = voiceOn) {
                        voiceOn = !voiceOn; if (!voiceOn) voice.stop()
                    }
                    if (hasCamSettings) {
                        Chip(text = "🎛", active = showSettings || autoCam) {
                            if (Pro.isPro) showSettings = !showSettings else onPro()
                        }
                    }
                    if (hasLook) {
                        Chip(text = "🧍", active = showLook || lookOn) {
                            if (Pro.isPro) showLook = !showLook else onPro()
                        }
                    }
                }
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
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
                Chip(text = "💡", active = autoLightOn) { showLights = true }
            }
            if (mode == CoachMode.MANZARA) {
                Spacer(Modifier.height(6.dp))
                val txt = when {
                    goldenText != null -> goldenText!!
                    !hasLocPerm -> stringResource(R.string.golden_loc)
                    else -> null
                }
                if (txt != null) {
                    Chip(text = txt, active = false) {
                        if (!hasLocPerm) { Leave.expected = true }
                        if (!hasLocPerm) locLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                }
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            if (showLook && Pro.isPro && hasLook) {
                LookPanel(
                    body = body,
                    height = height,
                    heightEnabled = LookCoach.supportsHeight(mode),
                    onBody = { body = it; stabilizer.reset() },
                    onHeight = { h ->
                        height = h; stabilizer.reset()
                        if (h != HeightLook.NATURAL && mode == CoachMode.KISI && currentTemplate?.faceSpec == null) framing = Framing.UZAK
                    },
                    onClose = { showLook = false }
                )
                Spacer(Modifier.height(8.dp))
            }
            if (showSettings && Pro.isPro && hasCamSettings) {
                CameraPanel(
                    camera = camera,
                    rec = recommend(camera, stats, mode, framing, currentTemplate),
                    autoCam = autoCam, onAutoCam = { autoCam = it },
                    autoFix = autoFix, onAutoFix = { autoFix = it },
                    wb = wb, onWb = { w -> wb = w; camera?.let { setWb(it, w) } },
                    onClose = { showSettings = false }
                )
                Spacer(Modifier.height(8.dp))
            }

            if (kind != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val selected = template ?: Template.of(kind).first()
                    Template.of(kind).forEach { t ->
                        val locked = !t.free && !Pro.isPro
                        Chip(stringResource(t.label) + if (locked) " 🔒" else "", active = t == selected) {
                            if (locked) onPro() else template = t
                        }
                    }
                }
            }
            if (mode == CoachMode.KISI && currentTemplate?.faceSpec == null) {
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
                    if (lookOn) {
                        val poses = listOfNotNull(
                            body.pose,
                            height.pose.takeIf { LookCoach.supportsHeight(mode) }
                        )
                        poses.forEach {
                            Text("🧍 " + stringResource(it), color = Gold, fontSize = 13.sp)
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
                    Chip("🖼", active = false, onClick = onGallery)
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
        val scope = rememberCoroutineScope()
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

/** Pro: görünüm seçimi (vücut ve boy). */
@Composable
private fun LookPanel(
    body: BodyLook,
    height: HeightLook,
    heightEnabled: Boolean,
    onBody: (BodyLook) -> Unit,
    onHeight: (HeightLook) -> Unit,
    onClose: () -> Unit
) {
    Surface(color = Color.Black.copy(alpha = 0.75f), shape = RoundedCornerShape(16.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.lk_title), color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("✕", color = Color.White) }
            }
            Text(stringResource(R.string.lk_body), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BodyLook.entries.forEach { b -> Chip(stringResource(b.label), active = b == body) { onBody(b) } }
            }
            if (heightEnabled) {
                Text(stringResource(R.string.lk_height), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HeightLook.entries.forEach { h -> Chip(stringResource(h.label), active = h == height) { onHeight(h) } }
                }
            }
            Text(stringResource(R.string.lk_note), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
        }
    }
}

/** Pro: kamera ayar paneli — otomatik / elle, önerilen değer işaretli. */
@Composable
private fun CameraPanel(
    camera: Camera?,
    rec: Rec,
    autoCam: Boolean, onAutoCam: (Boolean) -> Unit,
    autoFix: Boolean, onAutoFix: (Boolean) -> Unit,
    wb: Wb, onWb: (Wb) -> Unit,
    onClose: () -> Unit
) {
    val cam = camera
    val st = cam?.cameraInfo?.exposureState
    val zs = cam?.cameraInfo?.zoomState?.value
    var evIdx by remember(cam) { mutableIntStateOf(st?.exposureCompensationIndex ?: 0) }
    var zoom by remember(cam) { mutableFloatStateOf(zs?.zoomRatio ?: 1f) }
    val stepEv = st?.exposureCompensationStep?.toFloat() ?: 0f
    fun evText(i: Int) = String.format(Locale.US, "%+.1f", i * stepEv)
    fun zText(z: Float) = String.format(Locale.US, "%.1f", z)

    Surface(color = Color.Black.copy(alpha = 0.75f), shape = RoundedCornerShape(16.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp)
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.cam_auto), color = Color.White, modifier = Modifier.weight(1f))
                Switch(checked = autoCam, onCheckedChange = onAutoCam)
                TextButton(onClick = onClose) { Text("✕", color = Color.White) }
            }

            if (st != null && st.isExposureCompensationSupported) {
                val r = st.exposureCompensationRange
                Text(
                    stringResource(R.string.cam_ev, evText(evIdx)) +
                        (rec.evIndex?.let { "  ·  " + stringResource(R.string.cam_rec, evText(it)) } ?: ""),
                    color = Color.White, fontSize = 13.sp
                )
                Slider(
                    value = evIdx.toFloat(),
                    onValueChange = { v ->
                        evIdx = v.roundToInt()
                        cam?.cameraControl?.setExposureCompensationIndex(evIdx)
                    },
                    valueRange = r.lower.toFloat()..r.upper.toFloat(),
                    steps = max(0, r.upper - r.lower - 1),
                    enabled = !autoCam
                )
            }

            if (zs != null && zs.maxZoomRatio > zs.minZoomRatio) {
                Text(
                    stringResource(R.string.cam_zoom, zText(zoom)) +
                        (rec.zoom?.let { "  ·  " + stringResource(R.string.cam_rec, zText(it) + "x") } ?: ""),
                    color = Color.White, fontSize = 13.sp
                )
                Slider(
                    value = zoom,
                    onValueChange = { v ->
                        zoom = v
                        cam?.cameraControl?.setZoomRatio(v)
                    },
                    valueRange = zs.minZoomRatio..min(zs.maxZoomRatio, 8f)
                )
            }

            Text(stringResource(R.string.cam_wb), color = Color.White, fontSize = 13.sp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Wb.entries.forEach { w ->
                    val mark = if (w == rec.wb) " ★" else ""
                    Chip(stringResource(w.label) + mark, active = w == wb) { onWb(w) }
                }
            }

            OutlinedButton(onClick = {
                if (cam == null) return@OutlinedButton
                rec.evIndex?.let { evIdx = it; runCatching { cam.cameraControl.setExposureCompensationIndex(it) } }
                rec.zoom?.let { zoom = it; runCatching { cam.cameraControl.setZoomRatio(it) } }
                onWb(rec.wb)
            }) { Text(stringResource(R.string.cam_apply), color = Gold) }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.cam_fix), color = Color.White, modifier = Modifier.weight(1f))
                Switch(checked = autoFix, onCheckedChange = onAutoFix)
            }
        }
    }
}

@Composable
internal fun Chip(text: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (active) Gold.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.6f),
        shape = RoundedCornerShape(50),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text,
            color = if (active) Color.Black else Color.White,
            fontSize = 14.sp,
            maxLines = 1,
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

    fun rect(r: NRect): Rect {
        val a = map(r.l, r.t)
        val b = map(r.r, r.b)
        return Rect(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))
    }
}

@Composable
private fun CoachOverlay(
    mode: CoachMode,
    stats: FrameStats?,
    guidance: Guidance,
    tilt: Tilt,
    framing: Framing,
    template: Template?
) {
    Canvas(Modifier.fillMaxSize()) {
        val mp = stats?.let { Mapper(size.width, size.height, it.imageW, it.imageH, mode.frontCamera) }
        val crop = stats?.let { Coach.crop(it, template) }
        val cropR: Rect = if (mp != null && crop != null) mp.rect(crop) else Rect(0f, 0f, size.width, size.height)

        // Şablon: kırpma dışını karart, güvenli bölgeleri işaretle
        if (crop != null && template != null) {
            val dim = Color.Black.copy(alpha = 0.55f)
            drawRect(dim, Offset.Zero, GSize(size.width, cropR.top))
            drawRect(dim, Offset(0f, cropR.bottom), GSize(size.width, size.height - cropR.bottom))
            drawRect(dim, Offset(0f, cropR.top), GSize(cropR.left, cropR.height))
            drawRect(dim, Offset(cropR.right, cropR.top), GSize(size.width - cropR.right, cropR.height))
            if (template.round) {
                val p = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(cropR)
                    addOval(cropR)
                }
                drawPath(p, Color.Black.copy(alpha = 0.4f))
                drawOval(Gold, cropR.topLeft, cropR.size, style = Stroke(2.dp.toPx()))
            }
            if (template.hasSafeZone) {
                val unsafe = Red.copy(alpha = 0.22f)
                val th = cropR.height * template.safeTop
                val bh = cropR.height * template.safeBottom
                val sw = cropR.width * template.safeSide
                drawRect(unsafe, cropR.topLeft, GSize(cropR.width, th))
                drawRect(unsafe, Offset(cropR.left, cropR.bottom - bh), GSize(cropR.width, bh))
                drawRect(unsafe, Offset(cropR.left, cropR.top + th), GSize(sw, cropR.height - th - bh))
                drawRect(unsafe, Offset(cropR.right - sw, cropR.top + th), GSize(sw, cropR.height - th - bh))
            }
            drawRect(Gold, cropR.topLeft, cropR.size, style = Stroke(2.dp.toPx()))
        }

        // Üçler kuralı ızgarası (kırpma içinde)
        val grid = Color.White.copy(alpha = 0.30f)
        val thin = 1.dp.toPx()
        for (i in 1..2) {
            val x = cropR.left + cropR.width * i / 3f
            val y = cropR.top + cropR.height * i / 3f
            drawLine(grid, Offset(x, cropR.top), Offset(x, cropR.bottom), thin)
            drawLine(grid, Offset(cropR.left, y), Offset(cropR.right, y), thin)
        }

        // Su terazisi
        if (abs(tilt.fromVertical) < 70f) {
            val ok = abs(tilt.roll) < (if (mode == CoachMode.MANZARA) 1.5f else 2f)
            rotate(tilt.roll, pivot = center) {
                drawLine(
                    if (ok) Green else Amber,
                    Offset(center.x - size.width * 0.25f, center.y),
                    Offset(center.x + size.width * 0.25f, center.y),
                    2.5f.dp.toPx()
                )
            }
        }

        if (stats != null && mp != null) {
            // Manzara: bulunan ufuk çizgisi
            stats.land?.horizonY?.let { hy ->
                val y = mp.map(0f, hy).y
                drawLine(
                    Color.White.copy(alpha = 0.8f), Offset(0f, y), Offset(size.width, y), 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(24f, 14f))
                )
            }

            // Ürün kutusu (şablonlu ürün)
            val cs = stats.crop
            if (mode == CoachMode.URUN && crop != null && cs?.box != null) {
                val b = cs.box
                val r = mp.rect(
                    NRect(
                        crop.l + b.l * crop.w, crop.t + b.t * crop.h,
                        crop.l + b.r * crop.w, crop.t + b.b * crop.h
                    )
                )
                drawRect(
                    Color.White, r.topLeft, r.size,
                    style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
                )
            }

            // Hedef bölge
            val spec = Coach.spec(mode, framing, template)
            var zoneCenter: Offset? = null
            if (spec != null) {
                val c = crop ?: NRect(0f, 0f, 1f, 1f)
                val cwPx = c.w * stats.imageW
                val chPx = c.h * stats.imageH
                val wPx = spec.zone.widthShort * min(cwPx, chPx)
                val hPx = wPx * 1.3f
                val cxPx = c.l * stats.imageW + spec.zone.cx * cwPx
                val cyPx = c.t * stats.imageH + spec.zone.cy * chPx
                val zr = mp.rect(
                    NRect(
                        (cxPx - wPx / 2) / stats.imageW, (cyPx - hPx / 2) / stats.imageH,
                        (cxPx + wPx / 2) / stats.imageW, (cyPx + hPx / 2) / stats.imageH
                    )
                )
                drawRoundRect(
                    Gold.copy(alpha = 0.8f), zr.topLeft, zr.size,
                    cornerRadius = CornerRadius(zr.width * 0.35f),
                    style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f)))
                )
                zoneCenter = zr.center
            }

            // Yüz kutuları
            val placed = guidance.tips.none { it.id in Coach.placementIds }
            stats.faces.forEach { f ->
                val r = mp.rect(NRect(f.left, f.top, f.right, f.bottom))
                val color = when (mode) {
                    CoachMode.GRUP -> if ((f.eyesOpen ?: 1f) < 0.4f) Red else Green
                    else -> if (placed) Green else Color.White
                }
                drawCorners(r.topLeft, r.bottomRight, color)
            }

            val f = stats.face
            if (f != null && mode != CoachMode.GRUP) {
                val faceC = mp.map(f.cx, f.cy)
                val zc = zoneCenter
                if (zc != null && hypot(zc.x - faceC.x, zc.y - faceC.y) > size.minDimension * 0.08f) {
                    if (mode.frontCamera) drawArrow(faceC, zc, Gold)
                    else drawArrow(zc, zc + (faceC - zc) * 0.8f, Gold)
                }

                // Işık yönü
                val hi = max(max(f.leftLuma, f.rightLuma), 1f)
                val vx = (f.rightLuma - f.leftLuma) / hi
                val vy = (f.bottomLuma - f.topLuma) / hi
                val mag = hypot(vx, vy)
                if (mag > 0.10f) {
                    val wN = f.right - f.left
                    val k = stats.imageW.toFloat() / stats.imageH
                    val src = mp.map(f.cx + vx / mag * wN * 0.95f, f.cy + vy / mag * wN * 0.95f * k)
                    val edge = mp.map(f.cx + vx / mag * wN * 0.58f, f.cy + vy / mag * wN * 0.58f * k)
                    drawCircle(Amber, radius = 9.dp.toPx(), center = src)
                    drawArrow(src, edge, Amber)
                }
            }
        }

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
