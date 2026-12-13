package com.clkyigit.isikkocu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

@Composable
fun LightsDialog(
    prefs: LightPrefs,
    autoOn: Boolean,
    onAutoChange: (Boolean) -> Unit,
    onTest: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Govee
    var goveeSelected by remember { mutableStateOf(prefs.goveeIps) }
    var goveeFound by remember { mutableStateOf(prefs.goveeIps.map { GoveeDevice(it, "", "") }) }
    var scanning by remember { mutableStateOf(false) }
    var scannedOnce by remember { mutableStateOf(false) }
    var manualIp by remember { mutableStateOf("") }

    // Govee bulut
    var cloudKey by remember { mutableStateOf(prefs.goveeKey ?: "") }
    var cloudList by remember { mutableStateOf<List<GoveeCloudDevice>>(emptyList()) }
    var cloudSelected by remember { mutableStateOf(prefs.goveeCloud) }
    var cloudMsg by remember { mutableStateOf<String?>(null) }
    var cloudBusy by remember { mutableStateOf(false) }

    // Hue
    var hueIp by remember { mutableStateOf(prefs.hueIp ?: "") }
    var hueUser by remember { mutableStateOf(prefs.hueUser) }
    var hueLights by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var hueSelected by remember { mutableStateOf(prefs.hueLights) }
    var hueStatus by remember { mutableStateOf<Int?>(null) }

    // Kayıtlı köprü varsa lamba listesini getir
    DisposableEffect(Unit) {
        val ip = prefs.hueIp
        val user = prefs.hueUser
        if (ip != null && user != null) scope.launch { hueLights = Hue.lights(ip, user) }
        onDispose { }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.lights_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.lights_auto), Modifier.weight(1f))
                    Switch(checked = autoOn, onCheckedChange = onAutoChange)
                }
                OutlinedButton(onClick = onTest, enabled = prefs.hasAny) { Text(stringResource(R.string.test)) }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))

                // ---- Govee ----
                Text(stringResource(R.string.govee_title), fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.govee_hint), fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    enabled = !scanning,
                    onClick = {
                        scanning = true
                        scope.launch {
                            val list = Govee.scan(context)
                            goveeFound = list
                            scannedOnce = true
                            scanning = false
                        }
                    }
                ) { Text(stringResource(if (scanning) R.string.scanning else R.string.scan)) }
                if (scannedOnce && goveeFound.isEmpty()) Text(stringResource(R.string.none_found), fontSize = 13.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it.trim() },
                        label = { Text(stringResource(R.string.govee_ip)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        enabled = manualIp.count { it == '.' } == 3,
                        onClick = {
                            if (goveeFound.none { it.ip == manualIp }) goveeFound = goveeFound + GoveeDevice(manualIp, "", "")
                            goveeSelected = goveeSelected + manualIp
                            prefs.goveeIps = goveeSelected
                            manualIp = ""
                        }
                    ) { Text(stringResource(R.string.add)) }
                }
                goveeFound.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = d.ip in goveeSelected,
                            onCheckedChange = { on ->
                                goveeSelected = if (on) goveeSelected + d.ip else goveeSelected - d.ip
                                prefs.goveeIps = goveeSelected
                            }
                        )
                        Text(listOf(d.sku, d.ip).filter { it.isNotBlank() }.joinToString(" · "))
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))

                // ---- Govee bulut ----
                Text(stringResource(R.string.cloud_title), fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.cloud_hint), fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = cloudKey,
                    onValueChange = { cloudKey = it.trim() },
                    label = { Text(stringResource(R.string.cloud_key)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                val errFmt = stringResource(R.string.cloud_err, "%s")
                val noneTxt = stringResource(R.string.cloud_none)
                OutlinedButton(
                    enabled = cloudKey.length > 10 && !cloudBusy,
                    onClick = {
                        cloudBusy = true
                        cloudMsg = null
                        scope.launch {
                            try {
                                val list = GoveeCloud.devices(cloudKey)
                                prefs.goveeKey = cloudKey
                                cloudList = list
                                if (list.isEmpty()) cloudMsg = noneTxt
                            } catch (e: Exception) {
                                cloudMsg = errFmt.replace("%s", e.message ?: e.javaClass.simpleName)
                            }
                            cloudBusy = false
                        }
                    }
                ) { Text(stringResource(R.string.cloud_fetch)) }
                cloudMsg?.let { Text(it, fontSize = 13.sp) }
                cloudList.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = d.key in cloudSelected,
                            onCheckedChange = { on ->
                                cloudSelected = if (on) cloudSelected + d.key else cloudSelected - d.key
                                prefs.goveeCloud = cloudSelected
                            }
                        )
                        Text("${d.name} · ${d.sku}")
                    }
                }
                if (cloudList.isEmpty() && cloudSelected.isNotEmpty()) {
                    Text(cloudSelected.joinToString { it.substringBefore("|") } + " ✓", fontSize = 13.sp)
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))

                // ---- Hue ----
                Text(stringResource(R.string.hue_title), fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.hue_hint), fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = hueIp,
                    onValueChange = { hueIp = it.trim() },
                    label = { Text(stringResource(R.string.hue_ip)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val main = ContextCompat.getMainExecutor(context)
                        var stop: (() -> Unit)? = null
                        stop = Hue.discover(context) { ip ->
                            main.execute {
                                if (hueIp.isBlank()) hueIp = ip
                                stop?.invoke()
                            }
                        }
                    }) { Text(stringResource(R.string.hue_find)) }
                    OutlinedButton(enabled = hueIp.isNotBlank(), onClick = {
                        scope.launch {
                            when (val r = Hue.pair(hueIp)) {
                                is HuePair.Ok -> {
                                    prefs.hueIp = hueIp
                                    prefs.hueUser = r.user
                                    hueUser = r.user
                                    hueStatus = R.string.hue_paired
                                    hueLights = Hue.lights(hueIp, r.user)
                                }
                                HuePair.PressButton -> hueStatus = R.string.hue_press
                                HuePair.Error -> hueStatus = R.string.hue_error
                            }
                        }
                    }) { Text(stringResource(R.string.hue_pair)) }
                }
                hueStatus?.let { Text(stringResource(it), fontSize = 13.sp) }
                if (hueUser != null) {
                    hueLights.forEach { (id, name) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = id in hueSelected,
                                onCheckedChange = { on ->
                                    hueSelected = if (on) hueSelected + id else hueSelected - id
                                    prefs.hueLights = hueSelected
                                }
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(name)
                        }
                    }
                }
            }
        }
    )
}
