package app.qayyid.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.R
import app.qayyid.S

/** About screen: logo, name, tagline and the app version (read from the installed package, Western digits). */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val version = androidx.compose.runtime.remember { try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Throwable) { "" } }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.aboutTitle, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HeroCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(painterResource(R.drawable.logo_icon), contentDescription = null, modifier = Modifier.size(84.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(S.appName, color = t.text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(4.dp))
                    Text(S.aboutTagline, color = heroMuted(), fontSize = 15.sp, modifier = Modifier.testTag("about_tagline"))
                }
            }
            GroupCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(S.versionLabel, color = t.text, fontWeight = FontWeight.SemiBold)
                    Text(version, color = t.textSecondary, modifier = Modifier.testTag("about_version"))
                }
            }
            GroupCard {
                Text(S.supportLine(isolate("+201150635538"), isolate("+967770428433"), isolate("cairoyemen@gmail.com")), color = t.text, fontSize = 14.sp, modifier = Modifier.testTag("about_support"))
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

