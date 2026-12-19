package com.clkyigit.isikkocu

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.remember
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private enum class AiPhase { LOADING, PICK, WORKING, RESULT, FAILED }

/**
 * Kredili YZ düzenleme: kişi seç -> etki seç -> 1 kredi -> sonuç yalnızca kişinin üzerine yerleştirilir.
 * [prepare] düzenleyicideki döndürme/kırpmayı uygulanmış tam çözünürlüklü görüntüyü verir.
 */
@Composable
fun AiScreen(prepare: suspend () -> Bitmap?, onClose: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val scope = rememberCoroutineScope()

    var phase by remember { mutableStateOf(AiPhase.LOADING) }
    var full by remember { mutableStateOf<Bitmap?>(null) }
    var seg by remember { mutableStateOf<Segmented?>(null) }
    var picked by remember { mutableStateOf<Int?>(null) }
    var effect by remember { mutableStateOf(AiEffect.SLIM) }
    var strong by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var resultPreview by remember { mutableStateOf<Bitmap?>(null) }
    var before by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var showConsent by remember { mutableStateOf(false) }
    var showStore by remember { mutableStateOf(false) }
    var showReport by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var sessionFailed by remember { mutableStateOf(false) }
    var showLink by remember { mutableStateOf(false) }
    var pendingPack by remember { mutableStateOf<String?>(null) }

    var personal by remember { mutableStateOf(Personal.ready) }
    var keyEdit by remember { mutableStateOf(false) }
    var keyText by remember { mutableStateOf(Prefs.geminiKey) }

    LaunchedEffect(Unit) {
        val f = withContext(Dispatchers.IO) { prepare() }
        if (f == null) { phase = AiPhase.FAILED; message = context.getString(R.string.save_failed); return@LaunchedEffect }
        full = f
        val small = withContext(Dispatchers.Default) {
            Person.scaled(f, 1024).let { if (it === f) f.copy(Bitmap.Config.ARGB_8888, false) else it }
        }
        // Kişi tanıma modeli ilk kullanımda indirilir; hazır olana kadar birkaç kez dene
        var s: Segmented? = null
        for (attempt in 0 until 6) {
            s = runCatching { Person.segment(small) }.getOrNull()
            if (s != null) break
            delay(2500)
        }
        seg = s
        if (s == null || s.subjects.isEmpty()) {
            phase = AiPhase.FAILED; message = context.getString(R.string.ai_no_person)
        } else {
            picked = if (s.subjects.size == 1) 0 else null
            phase = AiPhase.PICK
        }
        if (!Personal.ready) runCatching { Cloud.ensureSession() }.onFailure { sessionFailed = true }
    }

    LaunchedEffect(Cloud.welcome) {
        if (Cloud.welcome) {
            Toast.makeText(context, context.getString(R.string.ai_welcome), Toast.LENGTH_LONG).show()
            Cloud.welcome = false
        }
    }

    fun run() {
        val f = full ?: return
        val s = seg ?: return
        val idx = picked ?: return
        if (effect.height && !Person.fullBody(s, idx)) { message = context.getString(R.string.ai_need_full); return }
        if (!Prefs.aiConsent) { showConsent = true; return }
        if (!personal && (Cloud.credits ?: 0) < 1) { showStore = true; return }
        phase = AiPhase.WORKING
        scope.launch {
            try {
                val region: Rect = Person.region(s, idx, f.width, f.height)
                val crop = withContext(Dispatchers.Default) {
                    Person.scaled(Bitmap.createBitmap(f, region.left, region.top, region.width(), region.height()), 1536)
                }
                val edited = if (personal) Personal.edit(crop, effect, strong) else Cloud.edit(crop, effect, strong)
                val out = withContext(Dispatchers.Default) { Person.composite(f, region, edited, s, idx) }
                result = out
                resultPreview = withContext(Dispatchers.Default) {
                    val p = Person.scaled(out, 1600)
                    if (p === out) out.copy(Bitmap.Config.ARGB_8888, false) else p
                }
                before = false
                phase = AiPhase.RESULT
            } catch (e: ReframedException) {
                val back = !personal && Cloud.refund()
                message = context.getString(if (back) R.string.ai_reframed_refund else R.string.ai_reframed)
                phase = AiPhase.PICK
            } catch (e: Exception) {
                val code = (e as? CloudError)?.code ?: (e.message ?: "")
                message = if (personal) {
                    if ("quota" in code.lowercase() || "limit: 0" in code || "RESOURCE_EXHAUSTED" in code) context.getString(R.string.ai_personal_quota) + "\n(" + Prefs.geminiModel.ifBlank { Personal.DEFAULT_MODEL } + ")"
                    else context.getString(R.string.ai_personal_failed, code.lineSequence().first().take(160))
                } else context.getString(
                    when {
                        "no-credits" in code -> R.string.ai_no_credits
                        "login" in code -> R.string.ai_login_needed
                        else -> R.string.ai_failed
                    }
                )
                phase = AiPhase.PICK
                if ("no-credits" in code) showStore = true
            }
        }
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
            TextButton(onClick = onClose) { Text(stringResource(R.string.cancel), color = Color.White) }
            Text(
                "✨ " + stringResource(R.string.ai_title),
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center
            )
            if (!personal && Cloud.signedIn) {
                Chip("💎 " + (Cloud.credits?.toString() ?: "…"), active = false) { showStore = true }
                Spacer(Modifier.padding(4.dp))
            }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            when (phase) {
                AiPhase.LOADING, AiPhase.WORKING -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Gold)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(if (phase == AiPhase.WORKING) R.string.ai_working else R.string.ai_finding),
                        color = Color.White
                    )
                }
                AiPhase.FAILED -> Text(message ?: "", color = Color.White, textAlign = TextAlign.Center)
                AiPhase.PICK -> seg?.let { s -> PickView(s, picked) { picked = it } }
                AiPhase.RESULT -> {
                    val show = if (before) full?.let { remember(it) { Person.scaled(it, 1600) } } else resultPreview
                    show?.let {
                        Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .heightIn(max = 300.dp)
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            Cloud.debugToken?.let { tok ->
                val clip = androidx.compose.ui.platform.LocalClipboardManager.current
                Text(stringResource(R.string.ai_debug_token), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tok, color = Gold, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        clip.setText(androidx.compose.ui.text.AnnotatedString(tok))
                        Toast.makeText(context, context.getString(R.string.ai_copied), Toast.LENGTH_SHORT).show()
                    }) { Text(stringResource(R.string.ai_copy), color = Color.White, fontSize = 12.sp) }
                }
                Cloud.lastError?.let { err ->
                    Text("Hata: " + err.take(300), color = Color(0xFFFF6B6B), fontSize = 11.sp)
                    Row {
                        TextButton(onClick = {
                            clip.setText(androidx.compose.ui.text.AnnotatedString(err))
                            Toast.makeText(context, context.getString(R.string.ai_copied), Toast.LENGTH_SHORT).show()
                        }) { Text(stringResource(R.string.ai_copy), color = Color.White, fontSize = 12.sp) }
                        TextButton(onClick = { scope.launch { runCatching { Cloud.ensureSession() }.onFailure { Cloud.lastError = "auth: " + it.message } } }) { Text("↻", color = Color.White, fontSize = 12.sp) }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            if (Personal.enabled) {
                if (keyEdit) {
                    Text(stringResource(R.string.ai_personal_title), color = Gold, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.ai_personal_text), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                    androidx.compose.material3.OutlinedTextField(
                        value = keyText,
                        onValueChange = { keyText = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.ai_personal_key)) },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.ai_personal_model), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                    var model by remember { mutableStateOf(Prefs.geminiModel.ifBlank { Personal.DEFAULT_MODEL }) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Personal.models.forEach { m ->
                            Chip(m.removePrefix("gemini-"), active = m == model) { model = m; Prefs.geminiModel = m }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = keyText.isNotBlank(), onClick = {
                            Prefs.geminiKey = keyText; personal = true; keyEdit = false; message = null
                        }) { Text(stringResource(R.string.ok)) }
                        if (Prefs.geminiKey.isNotBlank()) {
                            OutlinedButton(onClick = { Prefs.geminiKey = ""; keyText = ""; personal = false }) {
                                Text(stringResource(R.string.ai_personal_remove), color = Color(0xFFFF453A))
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                } else if (!personal) {
                    TextButton(onClick = { keyEdit = true }) {
                        Text("🔑 " + stringResource(R.string.ai_personal_title), color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                    }
                } else if (personal) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🔑 " + stringResource(R.string.ai_personal_on) + " · " + Prefs.geminiModel.ifBlank { Personal.DEFAULT_MODEL }.removePrefix("gemini-"), color = Gold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { keyEdit = true }) { Text(stringResource(R.string.ai_personal_change), color = Color.White, fontSize = 12.sp) }
                    }
                }
            }
            when {
                !personal && !Cloud.available -> Text(stringResource(R.string.ai_unavailable), color = Color.White)
                !personal && !Cloud.signedIn -> {
                    if (sessionFailed) {
                        Text(stringResource(R.string.ai_session_failed), color = Color.White, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        Button(enabled = !busy, onClick = {
                            busy = true; sessionFailed = false
                            scope.launch {
                                runCatching { Cloud.ensureSession() }.onFailure { sessionFailed = true }
                                busy = false
                            }
                        }) { Text(stringResource(R.string.ai_again)) }
                    } else {
                        CircularProgressIndicator(color = Gold)
                    }
                }
                phase == AiPhase.PICK -> {
                    Text(
                        stringResource(if (picked == null) R.string.ai_pick else R.string.ai_picked),
                        color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp
                    )
                    TabRow(
                        selectedTabIndex = if (effect.height) 1 else 0,
                        containerColor = Color.Transparent,
                        contentColor = Gold,
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        Tab(selected = !effect.height, onClick = { if (effect.height) effect = AiEffect.SLIM },
                            text = { Text(stringResource(R.string.ai_tab_body)) })
                        Tab(selected = effect.height, onClick = { if (!effect.height) effect = AiEffect.TALL },
                            text = { Text(stringResource(R.string.ai_tab_height)) })
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AiEffect.entries.filter { it.height == effect.height }
                            .forEach { e -> Chip(stringResource(e.label), active = e == effect) { effect = e } }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip(stringResource(R.string.ai_light), active = !strong) { strong = false; message = null }
                        Chip(stringResource(R.string.ai_strong), active = strong) { strong = true; message = null }
                    }
                    Text(stringResource(if (strong) R.string.ai_strong_note else R.string.ai_subtle), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                    val noFull = effect.height && picked != null && seg?.let { !Person.fullBody(it, picked!!) } == true
                    if (noFull) Text(stringResource(R.string.ai_need_full), color = Color(0xFFFFB020), fontSize = 13.sp)
                    message?.takeIf { !noFull }?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, color = Color(0xFFFFB020), fontSize = 14.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { run() }, enabled = picked != null && !(effect.height && seg?.let { s0 -> picked?.let { !Person.fullBody(s0, it) } } == true), modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(if (personal) R.string.ai_apply_personal else R.string.ai_apply))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.ai_note), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                    if (!personal && Pro.isPro && !Cloud.linked) {
                        Spacer(Modifier.height(8.dp))
                        Text("🎁 " + stringResource(R.string.ai_pro_gift_link), color = Gold, fontSize = 13.sp)
                    }
                    if (!personal) AccountRow(onLink = { showLink = true }, onDelete = { showDelete = true })
                }
                phase == AiPhase.RESULT -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Chip(stringResource(R.string.ai_before), active = before) { before = true }
                        Chip(stringResource(R.string.ai_after), active = !before) { before = false }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val r = result ?: return@Button
                            result = null
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { saveJpeg(context, r, "NaysPic_ai_") != null }
                                Toast.makeText(context, context.getString(if (ok) R.string.saved else R.string.save_failed), Toast.LENGTH_SHORT).show()
                                if (ok) onSaved()
                            }
                        }) { Text(stringResource(R.string.ed_save)) }
                        OutlinedButton(onClick = { message = null; phase = AiPhase.PICK }) { Text(stringResource(R.string.ai_change), color = Gold) }
                        OutlinedButton(onClick = { showReport = true }) { Text(stringResource(R.string.ai_report), color = Color(0xFFFF453A)) }
                    }
                }
            }
        }
    }

    if (showConsent) {
        AlertDialog(
            onDismissRequest = { showConsent = false },
            title = { Text(stringResource(R.string.ai_consent_title)) },
            text = { Text(stringResource(R.string.ai_consent_text)) },
            confirmButton = {
                TextButton(onClick = { Prefs.aiConsent = true; showConsent = false; run() }) {
                    Text(stringResource(R.string.ai_consent_ok))
                }
            },
            dismissButton = { TextButton(onClick = { showConsent = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    if (showStore) {
        AlertDialog(
            onDismissRequest = { showStore = false },
            title = { Text(stringResource(R.string.ai_store_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.ai_store_text))
                    Spacer(Modifier.height(10.dp))
                    Credits.packs.forEach { p ->
                        OutlinedButton(
                            onClick = {
                                val a = activity ?: return@OutlinedButton
                                showStore = false
                                if (!Cloud.linked) { pendingPack = p.id; showLink = true }
                                else if (!Credits.buy(a, p.id)) message = context.getString(R.string.pro_unavailable)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (p.badge != 0) {
                                    Text(
                                        stringResource(if (p.badge == 1) R.string.ai_badge_popular else R.string.ai_badge_best),
                                        color = Color(0xFF34C759), fontSize = 11.sp, fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    stringResource(R.string.ai_pack, p.amount) + (Credits.prices[p.id]?.let { " — $it" } ?: ""),
                                    color = Gold
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showStore = false }) { Text(stringResource(R.string.ok)) } }
        )
    }
    if (showLink) {
        AccountDialog(
            onDismiss = { showLink = false; pendingPack = null },
            onDone = {
                showLink = false
                val a = activity
                pendingPack?.let { id -> if (a != null && !Credits.buy(a, id)) message = context.getString(R.string.pro_unavailable) }
                pendingPack = null
            }
        )
    }
    if (showReport) {
        val reasons = listOf(R.string.ai_r_bad, R.string.ai_r_person, R.string.ai_r_bg, R.string.ai_r_other)
        AlertDialog(
            onDismissRequest = { showReport = false },
            title = { Text(stringResource(R.string.ai_report)) },
            text = {
                Column {
                    reasons.forEach { r ->
                        TextButton(onClick = {
                            showReport = false
                            scope.launch {
                                runCatching { Cloud.report(context.getString(r), effect.id) }
                                Toast.makeText(context, context.getString(R.string.ai_reported), Toast.LENGTH_SHORT).show()
                            }
                        }) { Text(stringResource(r)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showReport = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(stringResource(R.string.ai_delete_title)) },
            text = { Text(stringResource(R.string.ai_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    scope.launch {
                        val ok = runCatching { Cloud.deleteAccount() }.isSuccess
                        Toast.makeText(context, context.getString(if (ok) R.string.ai_deleted else R.string.ai_failed), Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.gal_delete), color = Color(0xFFFF453A)) }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun AccountRow(onLink: () -> Unit, onDelete: () -> Unit) {
    if (!Cloud.signedIn) return
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (Cloud.linked) {
            Text(Cloud.user ?: "", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { Cloud.signOut() }) { Text(stringResource(R.string.ai_logout), color = Color.White, fontSize = 12.sp) }
        } else {
            Text(stringResource(R.string.ai_guest), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onLink) { Text(stringResource(R.string.ai_link_short), color = Gold, fontSize = 12.sp) }
        }
        TextButton(onClick = onDelete) { Text(stringResource(R.string.ai_delete), color = Color(0xFFFF453A), fontSize = 12.sp) }
    }
}

/** Kişileri renkli maskeyle gösterir; dokunulan kişi seçilir. */
@Composable
private fun PickView(seg: Segmented, picked: Int?, onPick: (Int) -> Unit) {
    val img = remember(seg) { seg.image.asImageBitmap() }
    val overlay = remember(seg, picked) {
        val w = seg.image.width
        val h = seg.image.height
        val px = IntArray(w * h)
        seg.subjects.forEachIndexed { i, s ->
            val col = if (i == picked) 0x88E8B84A.toInt() else 0x44FFFFFF
            for (y in 0 until s.h) for (x in 0 until s.w) {
                if (s.conf[y * s.w + x] > 0.5f) {
                    val gx = s.x + x
                    val gy = s.y + y
                    if (gx in 0 until w && gy in 0 until h) px[gy * w + gx] = col
                }
            }
        }
        Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    var box by remember { mutableStateOf(IntSize.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(seg, box) {
                detectTapGestures { p: Offset ->
                    val w = seg.image.width.toFloat()
                    val h = seg.image.height.toFloat()
                    val sc = min(box.width / w, box.height / h)
                    val ox = (box.width - w * sc) / 2f
                    val oy = (box.height - h * sc) / 2f
                    val x = ((p.x - ox) / sc).toInt()
                    val y = ((p.y - oy) / sc).toInt()
                    if (x in 0 until seg.image.width && y in 0 until seg.image.height) seg.pick(x, y)?.let(onPick)
                }
            }
    ) {
        Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Image(overlay, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}
