package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.QayyidApp
import app.qayyid.R
import app.qayyid.S
import app.qayyid.data.Entitlement
import app.qayyid.domain.LicenseState
import app.qayyid.domain.LicenseStatus
import java.time.Instant
import java.time.ZoneId

/** Plan status, this phone's code, and a field for the activation token the merchant receives. Offline: nothing is sent anywhere. */
@Composable
fun LicenseScreen(app: QayyidApp, note: String?, onBack: () -> Unit) {
    val t = LocalTokens.current
    var state by remember { mutableStateOf<LicenseState>(Entitlement.state) }
    var token by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    val did = remember { app.license.deviceId() }
    val ctx = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    fun date(sec: Long?) = sec?.let { Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).toLocalDate().toString() } ?: ""
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.licenseTitle, onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // The wordmark has navy letters, so it always sits on white (also in the dark theme).
            Row(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color.White, RoundedCornerShape(20.dp)).border(1.dp, t.border, RoundedCornerShape(20.dp)).padding(12.dp), horizontalArrangement = Arrangement.Center) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.logo_wordmark), contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.height(96.dp))
            }
            note?.let { Text(it, color = t.rust, fontSize = 14.sp, modifier = Modifier.testTag("license_note")) }
            HeroCard(positive = state.pro) {
                val label = when (state.status) {
                    LicenseStatus.FREE -> S.planFree
                    LicenseStatus.ACTIVE -> S.planActive + " " + S.until + " " + date(state.expiresAt)
                    LicenseStatus.GRACE -> S.planGrace
                    LicenseStatus.EXPIRED -> S.planExpired
                    LicenseStatus.INVALID -> S.planInvalid
                }
                Text(label, color = t.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.testTag("license_status"))
                if (!state.pro) { Spacer(Modifier.height(6.dp)); Text(S.freeNote, color = heroMuted(), fontSize = 13.sp) }
            }
            GroupCard {
                Text(S.deviceCode, color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Text(isolate(did), color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("device_code"))
                Spacer(Modifier.height(4.dp))
                Text(S.deviceCodeHelp, color = t.textSecondary, fontSize = 12.sp)
                // User-initiated copy of the device code only (not a financial value, SR-5 does not apply). Nothing is sent anywhere.
                TextButton(onClick = {
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("device_code", did))
                    copied = true
                }, modifier = Modifier.testTag("device_code_copy")) { Text(S.copyCode) }
                if (copied) Text(S.codeCopied, color = t.teal, fontSize = 12.sp, modifier = Modifier.testTag("device_code_copied"))
            }
            OutlinedTextField(token, { token = it; msg = null }, label = { Text(S.tokenField) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("license_token"))
            msg?.let { Text(it, color = if (it == S.activated) t.teal else t.rust, fontSize = 13.sp, modifier = Modifier.testTag("license_msg")) }
            BigButton(S.activate, "license_activate", enabled = token.isNotBlank()) {
                val r = app.license.activate(token)
                if (r.status == LicenseStatus.ACTIVE || r.status == LicenseStatus.GRACE) { state = r; msg = S.activated; token = "" } else msg = S.planInvalid
            }
        }
    }
}
