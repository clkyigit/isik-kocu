package com.clkyigit.isikkocu

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Screen { HOME, CAMERA, GALLERY, VIEWER, EDITOR }

/** Açılış: önce Kamera / Galeri seçimi; kamera ancak seçilince açılır. */
@Composable
fun AppRoot() {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var viewIndex by rememberSaveable { mutableIntStateOf(0) }
    var editUri by rememberSaveable { mutableStateOf<String?>(null) }
    var editBack by rememberSaveable { mutableStateOf(Screen.GALLERY) }
    var refresh by remember { mutableIntStateOf(0) }
    var shots by remember { mutableStateOf<List<Shot>>(emptyList()) }
    var showPro by remember { mutableStateOf(false) }

    LaunchedEffect(refresh, screen) {
        if (screen != Screen.CAMERA && screen != Screen.EDITOR) {
            shots = withContext(Dispatchers.IO) { loadShots(context) }
        }
    }

    BackHandler(enabled = screen != Screen.HOME) {
        screen = when (screen) {
            Screen.VIEWER -> Screen.GALLERY
            Screen.EDITOR -> editBack
            else -> Screen.HOME
        }
    }

    fun edit(uri: Uri, from: Screen) {
        editUri = uri.toString(); editBack = from; screen = Screen.EDITOR
    }

    when (screen) {
        Screen.HOME -> HomeScreen(
            shots = shots,
            onCamera = { screen = Screen.CAMERA },
            onGallery = { screen = Screen.GALLERY },
            onOpen = { i -> viewIndex = i; screen = Screen.VIEWER },
            onPro = { showPro = true }
        )
        Screen.CAMERA -> CameraScreen(
            onBack = { screen = Screen.HOME },
            onGallery = { screen = Screen.GALLERY }
        )
        Screen.GALLERY -> GalleryScreen(
            shots = shots,
            onBack = { screen = Screen.HOME },
            onCamera = { screen = Screen.CAMERA },
            onOpen = { i -> viewIndex = i; screen = Screen.VIEWER },
            onEditOther = { uri -> edit(uri, Screen.GALLERY) }
        )
        Screen.VIEWER -> ViewerScreen(
            shots = shots,
            start = viewIndex.coerceIn(0, (shots.size - 1).coerceAtLeast(0)),
            onBack = { screen = Screen.GALLERY },
            onEdit = { uri, i -> viewIndex = i; edit(uri, Screen.VIEWER) },
            onChanged = { refresh++ },
            onEmpty = { screen = Screen.GALLERY },
            onPro = { showPro = true }
        )
        Screen.EDITOR -> {
            val u = editUri
            if (u == null) LaunchedEffect(Unit) { screen = Screen.GALLERY }
            else EditorScreen(
                uri = Uri.parse(u),
                onCancel = { screen = editBack },
                onSaved = { refresh++; viewIndex = 0; screen = Screen.GALLERY },
                onPro = { showPro = true }
            )
        }
    }

    if (showPro) ProDialog { showPro = false }
}

@Composable
private fun HomeScreen(
    shots: List<Shot>,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onOpen: (Int) -> Unit,
    onPro: () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        Column(
            Modifier
                .align(Alignment.Center)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painterResource(R.mipmap.ic_launcher_background),
                contentDescription = null,
                modifier = Modifier
                    .size(108.dp)
                    .clip(RoundedCornerShape(28.dp))
            )
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.app_name), color = Gold, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.home_sub),
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 15.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))
            HomeButton("📷", stringResource(R.string.home_camera), stringResource(R.string.home_camera_sub), true, onCamera)
            Spacer(Modifier.height(12.dp))
            HomeButton(
                "🖼", stringResource(R.string.home_gallery),
                stringResource(R.string.home_gallery_sub, shots.size), false, onGallery
            )
            if (shots.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                Text(
                    stringResource(R.string.home_recent),
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    shots.take(10).forEachIndexed { i, s ->
                        Thumb(s.uri, Modifier.size(78.dp)) { onOpen(i) }
                    }
                }
            }
        }
        TopExtras(
            Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            onPro
        )
    }
}

@Composable
private fun HomeButton(icon: String, title: String, sub: String, primary: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (primary) Gold else Color(0xFF1E1E1E),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(icon, fontSize = 32.sp)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    title, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = if (primary) Color.Black else Color.White
                )
                Text(
                    sub, fontSize = 14.sp,
                    color = if (primary) Color.Black.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.6f)
                )
            }
        }
    }
}
