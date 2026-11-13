package dev.jianpan.ui

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.webkit.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import dev.jianpan.CloudApp
import dev.jianpan.applyCloudWindowTheme
import dev.jianpan.core.PanApi

/** Credentials and all CAPTCHA/SMS prompts remain inside Baidu's own HTTPS page. No JS bridge. */
class LoginActivity : ComponentActivity() {
    private val loginProfile by lazy { (application as CloudApp).profile.id }
    private lateinit var web: WebView
    private lateinit var hint: TextView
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
        val root =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, 0)
            }
        val toolbar = LinearLayout(this)
        toolbar.addView(
            Button(this).apply {
                text = "返回"
                setOnClickListener { finish() }
            }
        )
        toolbar.addView(
            Button(this).apply {
                text = "完成登录"
                setOnClickListener { finishLogin() }
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        toolbar.addView(
            Button(this).apply {
                text = "手机页面"
                setOnClickListener {
                    web.settings.userAgentString = PanApi.WEB_UA
                    web.loadUrl(mobileLoginUrl)
                }
            }
        )
        root.addView(toolbar)
        hint =
            TextView(this).apply {
                text = "百度官方登录 · 可选择账号密码\n完成密码、验证码或短信验证后，点击“完成登录”。"
                setPadding(24, 16, 24, 16)
            }
        root.addView(hint)
        web =
            WebView(this).apply {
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
                webViewClient =
                    object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean {
                            val u = request.url
                            val host = u.host.orEmpty()
                            if (
                                u.scheme == "https" &&
                                    (host == "baidu.com" || host.endsWith(".baidu.com"))
                            )
                                return false
                            hint.text = "已停留在百度官方登录页。若页面要求打开官方应用，请切换电脑版登录。"
                            return true
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            hint.text =
                                "${Uri.parse(url).host ?: "百度官方登录"}\n密码登录请点击页面中的“用户名登录”；完成后再点“完成登录”。"
                            CookieManager.getInstance().flush()
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            if (request.isForMainFrame) hint.text = "登录页加载失败，请检查网络后点击下方重新加载"
                        }
                    }
                setDownloadListener { _, _, _, _, _ ->
                    Toast.makeText(this@LoginActivity, "请完成网页登录，客户端无需额外下载", Toast.LENGTH_SHORT)
                        .show()
                }
            }
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(
            Button(this).apply {
                text = "重新打开官方登录页"
                setOnClickListener {
                    web.settings.userAgentString = PanApi.DESKTOP_UA
                    web.loadUrl(loginUrl)
                }
            }
        )
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars =
                androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(insets)
                    .getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
        web.settings.userAgentString = PanApi.DESKTOP_UA
        val target =
            intent.getStringExtra("shareUrl")?.takeIf { it.startsWith("https://pan.baidu.com/") }
                ?: loginUrl
        val prefs = getSharedPreferences("web_login_profile", 0)
        if (prefs.getString("profile", null) != loginProfile) {
            // WebView has one process-wide CookieManager; never reuse another profile's login.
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
        val raw =
            listOf("https://pan.baidu.com", "https://baidu.com", "https://passport.baidu.com")
                .mapNotNull { manager.getCookie(it) }
                .joinToString("; ")
        runCatching {
            (application as CloudApp).stopAccountWork()
            (application as CloudApp).session.importCookie(raw)
        }
            .onSuccess {
                dev.jianpan.playback.PlaybackService.endPlayback(this)
                setResult(RESULT_OK)
                finish()
            }
            .onFailure {
                AlertDialog.Builder(this)
                    .setTitle("尚未完成登录")
                    .setMessage("未获取到有效的百度登录 Cookie。请先完成账号密码及安全验证，再点击完成。若百度要求跳转到网盘页面，请先打开。")
                    .setPositiveButton("继续登录", null)
                    .setNeutralButton("前往网盘") { _, _ ->
                        web.loadUrl("https://pan.baidu.com/disk/main")
                    }
                    .show()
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
