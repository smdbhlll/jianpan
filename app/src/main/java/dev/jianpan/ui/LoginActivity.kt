package dev.jianpan.ui

import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.jianpan.ActionButton
import dev.jianpan.CloudApp
import dev.jianpan.CloudBg
import dev.jianpan.CloudCard
import dev.jianpan.CloudColors
import dev.jianpan.CloudDialog
import dev.jianpan.CloudMuted
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudTheme
import dev.jianpan.CloudType
import dev.jianpan.SmoothProgress
import dev.jianpan.applyCloudWindowTheme
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.PanApi
import dev.jianpan.enableCloudEdgeToEdge
import top.yukonga.miuix.kmp.basic.Text

/** Credentials and all CAPTCHA/SMS prompts remain inside Baidu's own HTTPS page. No JS bridge. */
class LoginActivity : ComponentActivity() {
    private val loginProfile by lazy { (application as CloudApp).profile.id }
    private lateinit var web: WebView
    private var hint by mutableStateOf("在百度官方页面完成登录和安全验证。")
    private var pageProgress by mutableIntStateOf(0)
    private var incomplete by mutableStateOf(false)
    private val loginUrl =
        "https://passport.baidu.com/v2/?login&u=https%3A%2F%2Fpan.baidu.com%2Fdisk%2Fmain&tpl=netdisk"
    private val mobileLoginUrl =
        "https://wappass.baidu.com/passport/?login&tpl=netdisk&u=https%3A%2F%2Fpan.baidu.com%2Fdisk%2Fmain"

    override fun onCreate(savedInstanceState: Bundle?) {
        applyCloudWindowTheme()
        super.onCreate(savedInstanceState)
        loginProfile
        if ((application as CloudApp).is115) {
            finish()
            return
        }
        enableCloudEdgeToEdge()
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.userAgentString = PanApi.WEB_UA
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    this@LoginActivity.pageProgress = newProgress
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    val u = request.url
                    val host = u.host.orEmpty()
                    if (u.scheme == "https" && (host == "baidu.com" || host.endsWith(".baidu.com"))) return false
                    hint = "已停留在百度官方登录页。若页面要求打开官方应用，请切换电脑版登录。"
                    return true
                }

                override fun onPageFinished(view: WebView, url: String) {
                    hint = "${Uri.parse(url).host ?: "百度官方登录"}\n密码登录请点击页面中的“用户名登录”；完成后再点“完成登录”。"
                    CookieManager.getInstance().flush()
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError,
                ) {
                    if (request.isForMainFrame) hint = "登录页加载失败，请检查网络后点击下方重新加载"
                }
            }
            setDownloadListener { _, _, _, _, _ ->
                hint = "请在当前网页完成登录，无需下载其他应用。"
            }
        }
        setContent {
            CloudTheme {
                Box(
                    Modifier.fillMaxSize().background(CloudBg).safeDrawingPadding().imePadding(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        Modifier.widthIn(max = CloudSpacing.contentWidth).fillMaxSize().padding(horizontal = CloudSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconAction("back", "返回", ::finish)
                            ProviderIcon(CloudProvider.BAIDU)
                            Text(
                                "百度网盘",
                                Modifier.weight(1f).padding(start = CloudSpacing.sm),
                                style = CloudType.titleMedium,
                                color = CloudColors.primary,
                            )
                            CloudTextButton({ web.settings.userAgentString = PanApi.WEB_UA; web.loadUrl(mobileLoginUrl) }) {
                                Text("手机页面", style = CloudType.labelMedium)
                            }
                        }
                        CloudCard(Modifier.weight(1f).fillMaxWidth()) {
                            Column {
                                if (pageProgress < 100) SmoothProgress(pageProgress / 100f)
                                AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
                            }
                        }
                        Text(hint, color = CloudMuted, style = CloudType.bodySmall, maxLines = 3)
                        Row(
                            Modifier.padding(bottom = CloudSpacing.sm),
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
                        ) {
                            ActionButton(
                                { web.settings.userAgentString = PanApi.DESKTOP_UA; web.loadUrl(loginUrl) },
                                Modifier.weight(1f),
                                secondary = true,
                            ) { Text("重新打开官方登录页") }
                            ActionButton(::finishLogin, Modifier.weight(1f)) { Text("完成登录") }
                        }
                    }
                }
                if (incomplete) {
                    CloudDialog(
                        onDismissRequest = { incomplete = false },
                        title = { Text("尚未完成登录", style = CloudType.titleLarge, color = CloudColors.primary) },
                        text = {
                            Text(
                                "请先完成账号密码及安全验证，再点击完成登录。若百度要求跳转到网盘页面，请先打开。",
                                style = CloudType.bodyMedium,
                                color = CloudMuted,
                            )
                        },
                        confirmButton = {
                            ActionButton(
                                { incomplete = false; web.loadUrl("https://pan.baidu.com/disk/main") },
                                Modifier.fillMaxWidth(),
                            ) { Text("前往网盘") }
                        },
                        dismissButton = {
                            ActionButton({ incomplete = false }, Modifier.fillMaxWidth(), secondary = true) { Text("继续登录") }
                        },
                    )
                }
            }
        }
        web.settings.userAgentString = PanApi.DESKTOP_UA
        val target = intent.getStringExtra("shareUrl")?.takeIf { it.startsWith("https://pan.baidu.com/") } ?: loginUrl
        val prefs = getSharedPreferences("web_login_profile", 0)
        if (prefs.getString("profile", null) != loginProfile) {
            CookieManager.getInstance().removeAllCookies {
                prefs.edit().putString("profile", loginProfile).apply()
                if (!isFinishing) web.loadUrl(target)
            }
        } else web.loadUrl(target)
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (web.canGoBack()) web.goBack() else finish()
                }
            },
        )
    }

    private fun finishLogin() {
        if ((application as CloudApp).profile.id != loginProfile) {
            finish()
            return
        }
        val manager = CookieManager.getInstance()
        val raw = listOf("https://pan.baidu.com", "https://baidu.com", "https://passport.baidu.com")
            .mapNotNull { manager.getCookie(it) }
            .joinToString("; ")
        runCatching {
            (application as CloudApp).stopAccountWork()
            (application as CloudApp).session.importCookie(raw)
        }.onSuccess {
            dev.jianpan.playback.PlaybackService.endPlayback(this)
            setResult(RESULT_OK)
            finish()
        }.onFailure {
            incomplete = true
        }
    }

    override fun onDestroy() {
        if (!this::web.isInitialized) {
            super.onDestroy()
            return
        }
        web.stopLoading()
        web.destroy()
        super.onDestroy()
    }
}
