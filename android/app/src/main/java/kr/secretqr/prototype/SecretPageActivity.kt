package kr.secretqr.prototype

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.util.UUID

class SecretPageActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var page: WebView? = null
    private lateinit var countdown: TextView
    private lateinit var site: TextView
    private var deadline = 0L
    private var closing = false
    private var ownsProfile = false
    private val timer = Runnable { updateTime() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        deadline = intent.getLongExtra(EXTRA_DEADLINE, 0L)
        val url = intent.getStringExtra(EXTRA_URL)
        setIntent(Intent())
        if (savedInstanceState != null || url == null || secondsRemaining(deadline, SystemClock.elapsedRealtime()) == 0L) {
            closePage(expired = deadline > 0L && deadline <= SystemClock.elapsedRealtime())
            return
        }
        if (profileConfigured) {
            Toast.makeText(this, "이전 페이지를 닫는 중이에요. 다시 스캔해 주세요.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        try {
            WebView.setDataDirectorySuffix(SecretPageStorage.PROFILE_PREFIX + UUID.randomUUID().toString().replace("-", ""))
            profileConfigured = true
            ownsProfile = true
            val browser = createBrowser()
            page = browser
            render(browser, url)
            browser.loadUrl(url)
        } catch (_: RuntimeException) {
            Toast.makeText(this, "페이지를 열지 못했어요. Android System WebView를 확인해 주세요.", Toast.LENGTH_LONG).show()
            closePage(expired = false)
        }
    }

    private fun createBrowser(): WebView = WebView(this).apply {
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.setGeolocationEnabled(false)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame && request.url.scheme !in listOf("http", "https")

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                site.text = Uri.parse(url).host.orEmpty()
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (page === view) {
                    page = null
                    (view.parent as? ViewGroup)?.removeView(view)
                    view.destroy()
                    closePage(expired = false)
                }
                return true
            }
        }
    }

    private fun render(browser: WebView, url: String) {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }
        val toolbar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(10), dp(6))
            setBackgroundColor(0xFFE5F1E9.toInt())
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply {
            text = "Secret Page"
            textSize = 17f
            setTextColor(0xFF153D2C.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        site = TextView(this).apply {
            text = Uri.parse(url).host.orEmpty()
            textSize = 12f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(0xFF41584D.toInt())
        }
        titles.addView(site)
        toolbar.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        countdown = TextView(this).apply {
            textSize = 16f
            setTextColor(0xFF153D2C.toInt())
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(dp(8), 0, dp(8), 0)
        }
        toolbar.addView(countdown)
        toolbar.addView(Button(this).apply {
            text = "닫기"
            isAllCaps = false
            setOnClickListener { closePage(expired = false) }
        })
        layout.addView(toolbar, LinearLayout.LayoutParams(-1, -2))
        layout.addView(browser, LinearLayout.LayoutParams(-1, 0, 1f))
        layout.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 35) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
                view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard))
            }
            insets
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(layout)
    }

    override fun onResume() {
        super.onResume()
        if (page != null) updateTime()
        if (!closing) page?.onResume()
    }

    override fun onPause() {
        page?.onPause()
        super.onPause()
    }

    private fun updateTime() {
        handler.removeCallbacks(timer)
        if (closing || page == null) return
        val remain = secondsRemaining(deadline, SystemClock.elapsedRealtime())
        if (remain == 0L) {
            closePage(expired = true)
            return
        }
        countdown.text = String.format(Locale.ROOT, "%02d:%02d", remain / 60, remain % 60)
        countdown.contentDescription = "남은 시간 " + remain + "초"
        handler.postDelayed(timer, 250)
    }

    @Deprecated("Web history is held only for the duration of a Secret Page")
    override fun onBackPressed() {
        val active = page
        if (active?.canGoBack() == true) active.goBack() else closePage(expired = false)
    }

    private fun closePage(expired: Boolean) {
        if (closing) return
        closing = true
        handler.removeCallbacks(timer)
        disposeWebView()
        setResult(RESULT_OK, Intent().putExtra(EXTRA_EXPIRED, expired))
        finish()
    }

    private fun disposeWebView() {
        val active = page ?: return
        page = null
        (active.parent as? ViewGroup)?.removeView(active)
        runCatching { active.stopLoading(); active.clearHistory(); active.clearCache(true) }
        runCatching { CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData() }
        active.destroy()
    }

    override fun onDestroy() {
        handler.removeCallbacks(timer)
        disposeWebView()
        super.onDestroy()
        if (ownsProfile && Application.getProcessName().endsWith(SecretPageStorage.PROCESS_SUFFIX)) {
            handler.post { Process.killProcess(Process.myPid()) }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    companion object {
        internal const val EXTRA_EXPIRED = "kr.secretqr.prototype.PAGE_EXPIRED"
        private const val EXTRA_DEADLINE = "deadline"
        private const val EXTRA_URL = "url"
        internal const val SESSION_DURATION_MS = 30_000L
        private var profileConfigured = false

        internal fun intent(context: Context, url: String) = Intent(context, SecretPageActivity::class.java)
            .putExtra(EXTRA_URL, url)
            .putExtra(EXTRA_DEADLINE, SystemClock.elapsedRealtime() + SESSION_DURATION_MS)

        internal fun secondsRemaining(deadline: Long, now: Long): Long =
            ((deadline - now).coerceAtLeast(0L) + 999L) / 1000L
    }
}
