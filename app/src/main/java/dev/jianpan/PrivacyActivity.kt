package dev.jianpan

import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text

/** One unlocked session shared by visible windows, never persisted across process death. */
internal class PrivacyLock(app: CloudApp) {
    private val settings = app.getSharedPreferences("settings", 0)
    private val started = mutableSetOf<PrivacyActivity>()
    var enabled by mutableStateOf(settings.getBoolean("privacyLock", false))
        private set
    var locked = enabled
        private set

    fun start(activity: PrivacyActivity) {
        started.add(activity)
        activity.secureWindow(enabled)
    }

    fun stop(activity: PrivacyActivity) {
        started.remove(activity)
        if (started.isEmpty() && !activity.isChangingConfigurations) locked = enabled
    }

    fun unlock() {
        locked = false
        started.toList().forEach { it.reveal() }
    }

    fun configure(value: Boolean) {
        settings.edit().putBoolean("privacyLock", value).apply()
        enabled = value
        started.forEach { it.secureWindow(value) }
        unlock()
    }
}

/** Defer opening files and handling external intents until the device owner authenticates. */
abstract class PrivacyActivity(private val themed: Boolean = true) : ComponentActivity() {
    private val privacy get() = (application as CloudApp).privacyLock
    private var restored: Bundle? = null
    private var initialized = false
    private var pendingIntent: Intent? = null
    private var shield: ComponentDialog? = null
    private var prompt: CancellationSignal? = null
    private var reason by mutableStateOf("")
    private var resumed = false

    protected abstract fun createContent(savedInstanceState: Bundle?)
    protected open fun acceptNewIntent(intent: Intent) {}
    protected open fun resumeContent() {}
    protected open fun saveContent(outState: Bundle) {}

    final override fun onCreate(savedInstanceState: Bundle?) {
        if (themed) applyCloudWindowTheme()
        super.onCreate(savedInstanceState)
        secureWindow(privacy.enabled)
        restored = savedInstanceState?.takeUnless { it.getBoolean("awaitingLaunch") }
        if (!privacy.locked) initialize()
    }

    final override fun onSaveInstanceState(outState: Bundle) {
        // A rotation during the first prompt must keep the original launch intent unconsumed.
        when {
            pendingIntent != null -> outState.putBoolean("awaitingLaunch", true)
            initialized -> saveContent(outState)
            restored != null -> outState.putAll(restored!!)
            else -> outState.putBoolean("awaitingLaunch", true)
        }
        super.onSaveInstanceState(outState)
    }

    private fun initialize() {
        if (initialized) return
        initialized = true
        createContent(restored)
        restored = null
    }

    override fun onStart() {
        super.onStart()
        privacy.start(this)
        if (privacy.locked && shield == null && !isFinishing) {
            reason = ""
            shield = ComponentDialog(this, android.R.style.Theme_Material_NoActionBar).apply {
                window?.addFlags(FLAG_SECURE)
                setCancelable(false)
                setContentView(ComposeView(context).apply { setContent { LockScreen() } })
                show()
            }
        }
    }

    @Composable
    private fun LockScreen() {
        CloudTheme {
            BackHandler { moveTaskToBack(true) }
            Column(
                Modifier.fillMaxSize().background(CloudBg).safeDrawingPadding().padding(CloudSpacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.lg, Alignment.CenterVertically),
            ) {
                CloudIcon("lock", CloudBlue, 48.dp)
                Text("简盘已锁定", style = CloudType.titleLarge, color = CloudColors.primary)
                if (reason.isNotBlank()) Text(reason, style = CloudType.bodyMedium, color = CloudMuted)
                ActionButton(onClick = { requestUnlock() }) { Text("验证身份") }
                CloudTextButton(onClick = { moveTaskToBack(true) }) { Text("退出") }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (isFinishing) return
        if (privacy.locked) {
            if (reason.isBlank()) requestUnlock()
        } else reveal()
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onStop() {
        privacy.stop(this)
        super.onStop()
    }

    override fun onDestroy() {
        prompt?.cancel()
        prompt = null
        shield?.dismiss()
        super.onDestroy()
    }

    final override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!initialized) restored = null
        else if (privacy.locked) pendingIntent = intent
        else acceptNewIntent(intent)
    }

    internal fun secureWindow(secure: Boolean) {
        if (secure) window.addFlags(FLAG_SECURE) else window.clearFlags(FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!secure)
    }

    internal fun reveal() {
        if (isFinishing || isDestroyed || !resumed) return
        initialize()
        shield?.dismiss()
        shield = null
        pendingIntent?.let {
            pendingIntent = null
            acceptNewIntent(it)
        }
        if (!isFinishing) resumeContent()
    }

    private fun requestUnlock() {
        if (!privacy.locked || !resumed) return
        authenticate("解锁简盘", { privacy.unlock() }, { reason = it })
    }

    internal fun changePrivacyLock(enable: Boolean, error: (String) -> Unit) {
        authenticate(if (enable) "开启应用隐私锁" else "关闭应用隐私锁", { privacy.configure(enable) }, error)
    }

    @Suppress("DEPRECATION")
    private fun authenticate(title: String, success: () -> Unit, error: (String) -> Unit) {
        if (prompt != null) return
        if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            error("请先在系统设置中启用锁屏密码")
            return
        }
        val signal = CancellationSignal()
        prompt = signal
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (prompt !== signal || isDestroyed || isFinishing) return
                prompt = null
                success()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (prompt !== signal) return
                prompt = null
                error(errString.toString().ifBlank { "验证已取消" })
            }
        }
        try {
            val builder = BiometricPrompt.Builder(this).setTitle(title)
            if (Build.VERSION.SDK_INT >= 30) {
                builder.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
            } else builder.setDeviceCredentialAllowed(true)
            builder.build().authenticate(signal, mainExecutor, callback)
        } catch (_: RuntimeException) {
            prompt = null
            error("系统验证暂时不可用，请重试")
        }
    }
}
