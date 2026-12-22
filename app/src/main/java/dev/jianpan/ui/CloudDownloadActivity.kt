package dev.jianpan.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.jianpan.ActionButton
import dev.jianpan.CloudApp
import dev.jianpan.CloudColors
import dev.jianpan.CloudDialog
import dev.jianpan.CloudMuted
import dev.jianpan.CloudTheme
import dev.jianpan.CloudType
import dev.jianpan.CookieDialog
import dev.jianpan.MainActivity
import dev.jianpan.core.CloudDownloadLink
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.ShareLink
import dev.jianpan.enableCloudEdgeToEdge
import top.yukonga.miuix.kmp.basic.Text

/** A separate translucent task for importing magnet and ed2k links. */
class CloudDownloadActivity : ComponentActivity() {
    private val model: CloudModel by viewModels()
    private var incoming by mutableStateOf("")
    private var requestVersion by mutableIntStateOf(0)
    private var validationError by mutableStateOf("")
    private var dismissed by mutableStateOf(false)
    private var hasContent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        if (forwardShare(intent)) return
        (application as CloudApp).ensureProvider(CloudProvider.CLOUD115)
        model.syncSession()
        enableCloudEdgeToEdge()
        if (savedInstanceState == null) accept(intent)
        else {
            incoming = savedInstanceState.getString("magnet").orEmpty()
            requestVersion = savedInstanceState.getInt("requestVersion")
            validationError = savedInstanceState.getString("validationError").orEmpty()
            dismissed = savedInstanceState.getBoolean("dismissed")
        }
        hasContent = true
        setContent {
            CloudTheme(transparentWindow = true) {
                if (dismissed) {
                    LaunchedEffect(Unit) { finishHostTask() }
                    return@CloudTheme
                }
                BackHandler { closeWindow() }
                var login by rememberSaveable { mutableStateOf(false) }
                if (validationError.isNotBlank()) {
                    CloudDialog(
                        onDismissRequest = { closeWindow() },
                        title = { Text("下载链接无效", style = CloudType.titleLarge, color = CloudColors.primary) },
                        text = { Text(validationError, style = CloudType.bodyMedium, color = CloudMuted) },
                        confirmButton = {
                            ActionButton(modifier = Modifier.fillMaxWidth(), onClick = { closeWindow() }) { Text("关闭") }
                        },
                    )
                } else {
                    key(requestVersion) {
                        CloudDownloadDialog(
                            model,
                            incoming,
                            login = { login = true },
                            external = true,
                        ) {
                            closeWindow()
                        }
                    }
                }
                if (login) {
                    CookieDialog({ login = false }, busy = model.busy) { cookie ->
                        model.loginCookie(cookie)
                    }
                }
                if (model.error.isNotBlank()) {
                    CloudDialog(
                        onDismissRequest = { model.error = "" },
                        title = { Text("操作提示", style = CloudType.titleLarge, color = CloudColors.primary) },
                        text = { Text(model.error, style = CloudType.bodyMedium, color = CloudMuted) },
                        confirmButton = {
                            ActionButton(modifier = Modifier.fillMaxWidth(), onClick = { model.error = "" }) { Text("知道了") }
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (forwardShare(intent)) return
        (application as CloudApp).ensureProvider(CloudProvider.CLOUD115)
        model.syncSession()
        accept(intent)
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        (application as CloudApp).ensureProvider(CloudProvider.CLOUD115)
        model.syncSession()
    }

    private fun forwardShare(intent: Intent): Boolean {
        val value = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ?: intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            ?: intent.dataString.orEmpty()
        if (CloudDownloadLink.looksLikeLink(value) || runCatching { ShareLink.parse(value) }.isFailure) return false
        startActivity(
            Intent(intent)
                .setClass(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        closeWindow()
        return true
    }

    private fun closeWindow() {
        if (dismissed) return
        dismissed = true
        if (!hasContent) finishHostTask()
    }

    @Suppress("DEPRECATION")
    private fun finishHostTask() {
        finishAndRemoveTask()
        if (Build.VERSION.SDK_INT < 34) overridePendingTransition(0, 0)
    }

    private fun accept(intent: Intent) {
        if (intent.getBooleanExtra("showTasks", false)) {
            incoming = ""
            validationError = ""
            requestVersion++
            return
        }
        val text = intent.dataString
            ?: intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        validationError = ""
        runCatching {
            if (intent.action == Intent.ACTION_VIEW) CloudDownloadLink.parse(text)
            else CloudDownloadLink.fromText(text)
        }.onSuccess { incoming = it.url }
            .onFailure { validationError = it.message ?: "无法读取下载链接" }
        requestVersion++
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("magnet", incoming)
        outState.putInt("requestVersion", requestVersion)
        outState.putString("validationError", validationError)
        outState.putBoolean("dismissed", dismissed)
        super.onSaveInstanceState(outState)
    }
}
