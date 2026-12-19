package com.clkyigit.isikkocu

import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

data class Shot(val uri: Uri, val name: String) {
    /** YZ ile düzenlenmiş fotoğraf */
    val isAi get() = name.startsWith("NaysPic_ai_")
}

/** NaysPic ile çekilen/düzenlenen fotoğraflar (uygulamanın kendi dosyaları; izin gerekmez). */
fun loadShots(context: Context): List<Shot> {
    val out = mutableListOf<Shot>()
    val col = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    runCatching {
        context.contentResolver.query(
            col,
            arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME),
            "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?",
            arrayOf("NaysPic%"),
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { c ->
            val idI = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nI = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            while (c.moveToNext()) {
                out += Shot(ContentUris.withAppendedId(col, c.getLong(idI)), c.getString(nI) ?: "")
            }
        }
    }
    return out
}

/** Uzun kenarı en fazla maxSide olacak şekilde, yönü düzeltilmiş olarak çözer. */
fun decodeScaled(context: Context, uri: Uri, maxSide: Int): Bitmap? = runCatching {
    val src = ImageDecoder.createSource(context.contentResolver, uri)
    ImageDecoder.decodeBitmap(src) { d, info, _ ->
        val w = info.size.width
        val h = info.size.height
        val m = max(w, h)
        if (m > maxSide) {
            val k = maxSide.toFloat() / m
            d.setTargetSize((w * k).roundToInt().coerceAtLeast(1), (h * k).roundToInt().coerceAtLeast(1))
        }
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
}.getOrNull()

@Composable
fun Thumb(uri: Uri, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val context = LocalContext.current
    val img by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(uri, Size(320, 320), null).asImageBitmap() }.getOrNull()
        }
    }
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF222222))
            .clickable(onClick = onClick)
    ) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "←", color = Color.White, fontSize = 22.sp,
            modifier = Modifier
                .clickable(onClick = onBack)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
        Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun GalleryScreen(
    shots: List<Shot>,
    onBack: () -> Unit,
    onCamera: () -> Unit,
    onOpen: (Int) -> Unit,
    onEditOther: (Uri) -> Unit
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onEditOther(uri)
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        TopBar(stringResource(R.string.home_gallery), onBack) {
            Chip(stringResource(R.string.gal_other), active = false) {
                Leave.expected = true
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            Spacer(Modifier.padding(4.dp))
            Chip("📷", active = true, onClick = onCamera)
            Spacer(Modifier.padding(4.dp))
        }
        if (shots.isEmpty()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.gal_empty), color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onCamera) { Text(stringResource(R.string.home_camera)) }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(shots, key = { _, s -> s.uri.toString() }) { i, s ->
                    Box {
                        Thumb(s.uri, Modifier.aspectRatio(1f)) { onOpen(i) }
                        if (s.isAi) Text("✨", fontSize = 16.sp, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun ViewerScreen(
    shots: List<Shot>,
    start: Int,
    onBack: () -> Unit,
    onEdit: (Uri, Int) -> Unit,
    onChanged: () -> Unit,
    onEmpty: () -> Unit,
    onPro: () -> Unit = {}
) {
    var shareShot by remember { mutableStateOf<Shot?>(null) }
    shareShot?.let { sh -> ShareSheet(sh, onPro = onPro, onDismiss = { shareShot = null }) }
    if (shots.isEmpty()) {
        LaunchedEffect(Unit) { onEmpty() }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = start) { shots.size }
    var confirmDelete by remember { mutableStateOf(false) }
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) onChanged()
    }
    val current = shots.getOrNull(pager.currentPage)

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        TopBar("${pager.currentPage + 1} / ${shots.size}", onBack)
        HorizontalPager(
            state = pager,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            key = { shots[it].uri.toString() }
        ) { page ->
            val uri = shots[page].uri
            val img by produceState<ImageBitmap?>(null, uri) {
                value = withContext(Dispatchers.IO) { decodeScaled(context, uri, 2048)?.asImageBitmap() }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val i = img
                if (i == null) CircularProgressIndicator(color = Gold)
                else Image(i, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Button(onClick = { current?.let { onEdit(it.uri, pager.currentPage) } }) {
                Text("✏ " + stringResource(R.string.gal_edit))
            }
            OutlinedButton(onClick = { shareShot = current }) { Text(stringResource(R.string.gal_share), color = Gold) }
            OutlinedButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.gal_delete), color = Color(0xFFFF453A)) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.gal_delete_q)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    val s = current ?: return@TextButton
                    scope.launch {
                        val sender = withContext(Dispatchers.IO) {
                            try {
                                context.contentResolver.delete(s.uri, null, null)
                                null
                            } catch (e: SecurityException) {
                                when {
                                    Build.VERSION.SDK_INT >= 30 ->
                                        MediaStore.createDeleteRequest(context.contentResolver, listOf(s.uri)).intentSender
                                    e is RecoverableSecurityException -> e.userAction.actionIntent.intentSender
                                    else -> null
                                }
                            }
                        }
                        if (sender != null) {
                            Leave.expected = true
                            deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                        } else onChanged()
                    }
                }) { Text(stringResource(R.string.gal_delete), color = Color(0xFFFF453A)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
