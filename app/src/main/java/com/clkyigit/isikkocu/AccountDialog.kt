package com.clkyigit.isikkocu

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Uygulama hesabı: e-posta + şifre ile hesap oluştur / giriş yap. Google isteğe bağlı.
 * Misafir hesaptaki krediler korunur.
 */
@Composable
fun AccountDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val scope = rememberCoroutineScope()
    var create by remember { mutableStateOf(true) }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val googleOk = remember {
        context.resources.getIdentifier("default_web_client_id", "string", context.packageName) != 0
    }

    fun errorText(code: String) = context.getString(
        when {
            "email-in-use" in code -> R.string.acc_err_in_use
            "weak-password" in code -> R.string.acc_err_weak
            "bad-email" in code -> R.string.acc_err_email
            "wrong-password" in code || "no-user" in code -> R.string.acc_err_login
            else -> R.string.ai_login_failed
        }
    )

    fun submit() {
        error = null
        if (!email.contains("@")) { error = context.getString(R.string.acc_err_email); return }
        if (pass.length < 6) { error = context.getString(R.string.acc_err_weak); return }
        busy = true
        scope.launch {
            runCatching { Cloud.emailAccount(email, pass, create) }
                .onSuccess {
                    Toast.makeText(context, context.getString(if (create) R.string.acc_created else R.string.acc_logged_in), Toast.LENGTH_SHORT).show()
                    onDone()
                }
                .onFailure { error = errorText((it as? CloudError)?.code ?: "") }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.ai_link_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.ai_link_text), fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip(stringResource(R.string.acc_create), active = create) { create = true; error = null }
                    Chip(stringResource(R.string.acc_login), active = !create) { create = false; error = null }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = email, onValueChange = { email = it }, singleLine = true,
                    label = { Text(stringResource(R.string.acc_email)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pass, onValueChange = { pass = it }, singleLine = true,
                    label = { Text(stringResource(R.string.acc_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = Color(0xFFFF453A), fontSize = 13.sp)
                }
                Spacer(Modifier.height(8.dp))
                Button(enabled = !busy, onClick = { submit() }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (create) R.string.acc_create else R.string.acc_login))
                }
                if (!create) {
                    TextButton(enabled = !busy && email.contains("@"), onClick = {
                        scope.launch {
                            runCatching { Cloud.resetPassword(email) }
                            Toast.makeText(context, context.getString(R.string.acc_reset_sent), Toast.LENGTH_LONG).show()
                        }
                    }) { Text(stringResource(R.string.acc_forgot)) }
                }
                if (googleOk && activity != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.acc_or), fontSize = 12.sp, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            runCatching { Cloud.linkGoogle(activity) }
                                .onSuccess { onDone() }
                                .onFailure { error = context.getString(R.string.ai_login_failed) }
                            busy = false
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.acc_google), color = Gold) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
