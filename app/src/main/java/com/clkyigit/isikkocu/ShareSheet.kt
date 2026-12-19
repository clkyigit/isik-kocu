package com.clkyigit.isikkocu

import android.graphics.Bitmap
import android.graphics.PointF
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Paylaşım: Pro'da platforma özel boyut ve doğrudan uygulamaya gönderme. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShareSheet(shot: Shot, onPro: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var platform by remember { mutableStateOf(if (Pro.isPro) Platform.IG_POST else Platform.OTHER) }
    var crop by remember { mutableStateOf(true) }
    var style by remember { mutableStateOf(Style.recommended(platform)) }
    var busy by remember { mutableStateOf(false) }

    val src by produceState<Bitmap?>(null, shot.uri) {
        value = withContext(Dispatchers.IO) { decodeScaled(context, shot.uri, 2400) }
    }
    val focus by produceState<PointF?>(null, src) {
        val s = src ?: return@produceState
        value = SocialShare.focusOf(s)
    }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(src, focus, platform, crop, style) {
        val s = src ?: return@LaunchedEffect
        preview = withContext(Dispatchers.Default) {
            val f = SocialShare.format(s, platform, crop, focus)
            val small = Person.scaled(f, 600).also { if (it !== f && f !== s) f.recycle() }
            style.apply(small)
        }
    }

    fun go() {
        val s = src ?: return
        busy = true
        scope.launch {
            val bmp = withContext(Dispatchers.Default) {
                val f = SocialShare.format(s, platform, crop, focus)
                style.apply(f).also { if (it !== f && f !== s) f.recycle() }
            }
            if (platform.saveOnly) {
                val copy = if (bmp === s) s.copy(Bitmap.Config.ARGB_8888, false) else bmp
                val ok = withContext(Dispatchers.IO) {
                    saveJpeg(context, copy, if (shot.isAi) "NaysPic_ai_yt_" else "NaysPic_yt_") != null
                }
                Toast.makeText(context, context.getString(if (ok) R.string.sh_saved_yt else R.string.save_failed), Toast.LENGTH_LONG).show()
            } else {
                val uri = withContext(Dispatchers.IO) { SocialShare.toCache(context, bmp, shot.isAi) }
                val direct = SocialShare.send(context, uri, platform)
                if (!direct && platform.packages.isNotEmpty()) {
                    Toast.makeText(context, context.getString(R.string.sh_not_installed), Toast.LENGTH_SHORT).show()
                }
            }
            busy = false
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sh_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Platform.entries.forEach { p ->
                        val locked = p != Platform.OTHER && !Pro.isPro
                        Chip(stringResource(p.label) + if (locked) " 🔒" else "", active = p == platform) {
                            if (locked) { onDismiss(); onPro() } else { platform = p; style = Style.recommended(p) }
                        }
                    }
                }
                if (!platform.keepsOriginal) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip(stringResource(R.string.sh_crop), active = crop) { crop = true }
                        Chip(stringResource(R.string.sh_fit), active = !crop) { crop = false }
                    }
                    Text(
                        "${platform.w}×${platform.h}",
                        fontSize = 12.sp, modifier = Modifier.fillMaxWidth()
                    )
                }
                if (Pro.isPro) {
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.st_title), fontSize = 13.sp)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val rec = Style.recommended(platform)
                        Style.entries.forEach { st ->
                            Chip(stringResource(st.label) + if (st == rec && st != Style.ORIGINAL) " ★" else "", active = st == style) { style = st }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val pv = preview
                    if (pv == null) CircularProgressIndicator(color = Gold)
                    else Image(pv.asImageBitmap(), null, Modifier.fillMaxWidth().height(240.dp), contentScale = ContentScale.Fit)
                }
                if (!Pro.isPro) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.sh_pro_note), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(onClick = { go() }, enabled = src != null && !busy) {
                Text(stringResource(if (platform.saveOnly) R.string.ed_save else R.string.gal_share))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
