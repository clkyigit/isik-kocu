package com.clkyigit.isikkocu

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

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

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .systemBarsPadding()
    ) {
        if (!granted) {
            PermissionScreen { launcher.launch(Manifest.permission.CAMERA) }
        } else {
            var mode by rememberSaveable { mutableStateOf(CoachMode.PORTRE) }
            TabRow(
                selectedTabIndex = mode.ordinal,
                containerColor = Color.Black,
                contentColor = Gold,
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
                        text = { Text(m.title, maxLines = 1) }
                    )
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                key(mode) { CoachCamera(mode) }
            }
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
        Text(
            "GüzelFoto, ışığı ve açıyı canlı değerlendirmek için kameraya ihtiyaç duyar. " +
                "Görüntüler cihazdan çıkmaz.",
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRequest) { Text("Kameraya izin ver") }
    }
}

@Composable
private fun CoachCamera(mode: CoachMode) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }
    val tilt by rememberTilt()
    val currentTilt by rememberUpdatedState(tilt)
    val stabilizer = remember { TipStabilizer() }
    var guidance by remember { mutableStateOf(Guidance(0, emptyList())) }

    // Görüşme sekmesindeki 5 saniyelik kontrol
    val samples = remember { mutableListOf<Guidance>() }
    var checking by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<CheckResult?>(null) }

    var autoShoot by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val analyzer = FrameAnalyzer(mode.needsFace) { stats ->
            mainExecutor.execute {
                val g = stabilizer.push(Coach.evaluate(mode, stats, currentTilt))
                guidance = g
                if (checking) samples += g
            }
        }

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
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
                Log.e("GuzelFoto", "Kamera bağlanamadı", e)
            }
        }, mainExecutor)

        onDispose {
            if (providerFuture.isDone) runCatching { providerFuture.get().unbindAll() }
            analyzer.close()
            analysisExecutor.shutdown()
        }
    }

    fun capture() {
        takePhoto(context, imageCapture, mirror = mode.frontCamera) { ok ->
            Toast.makeText(
                context,
                if (ok) "Fotoğraflara kaydedildi" else "Fotoğraf kaydedilemedi",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // Otomatik çekim: her şey 1,2 sn boyunca uygun kalırsa bir kez çeker
    LaunchedEffect(guidance.ready, autoShoot) {
        if (autoShoot && guidance.ready && mode != CoachMode.GORUSME) {
            delay(1200)
            capture()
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
        CoachOverlay(guidance, tilt)

        // Skor
        Surface(
            color = Color.Black.copy(alpha = 0.6f),
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            val c = when {
                guidance.ready -> Green
                guidance.score >= 60 -> Amber
                else -> Red
            }
            Text(
                "Skor ${guidance.score}",
                color = c,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
            )
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(16.dp)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    if (guidance.tips.isEmpty()) {
                        Text("✓ Işık ve açı ideal", color = Green, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    } else {
                        guidance.tips.take(3).forEach {
                            Text("• ${it.text}", color = Color.White, fontSize = 15.sp)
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
                        Text(if (checking) "Kontrol ediliyor…" else "5 sn Kontrol")
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = autoShoot, onCheckedChange = { autoShoot = it })
                        Spacer(Modifier.width(8.dp))
                        Text("Otomatik çek", color = Color.White)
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
            confirmButton = { TextButton(onClick = { checkResult = null }) { Text("Tamam") } },
            title = { Text("Görüşme hazırlık skoru: ${r.score}") },
            text = {
                Column {
                    if (r.tips.isEmpty()) Text("Her şey yolunda, görüşmeye hazırsın.")
                    else r.tips.forEach { Text("• ${it.text}") }
                }
            }
        )
    }
}

@Composable
private fun CoachOverlay(guidance: Guidance, tilt: Tilt) {
    Canvas(Modifier.fillMaxSize()) {
        // Üçler kuralı ızgarası
        val grid = Color.White.copy(alpha = 0.35f)
        val stroke = 1.dp.toPx()
        for (i in 1..2) {
            val x = size.width * i / 3f
            val y = size.height * i / 3f
            drawLine(grid, Offset(x, 0f), Offset(x, size.height), stroke)
            drawLine(grid, Offset(0f, y), Offset(size.width, y), stroke)
        }

        // Su terazisi (telefon yatay yatırılmamışsa)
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

        // Her şey uygunsa yeşil çerçeve
        if (guidance.ready) drawRect(Green, style = Stroke(6.dp.toPx()))
    }
}

private fun takePhoto(context: Context, capture: ImageCapture, mirror: Boolean, onResult: (Boolean) -> Unit) {
    val name = "GuzelFoto_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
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
