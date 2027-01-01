package kr.secretqr.prototype

import android.app.Activity
import android.app.AlertDialog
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
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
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
    private var offerAppHandoff = false
    private var originalQrUrl: String? = null
    private var resumed = false
    private var switchingToMain = false
    private var fallbackOffered = false
    private var appFallbackPending = false
    private val loadStall = PageLoadStall()
    private val qrWebOpening by lazy { QrWebOpening(this) }
    private var handoffDialog: AlertDialog? = null
    private val declinedHandoffs = mutableSetOf<String>()
    private val timer = Runnable { updateTime() }
    private val stallCheck = Runnable { checkBrowserFallback() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        deadline = intent.getLongExtra(EXTRA_DEADLINE, 0L)
        offerAppHandoff = intent.getBooleanExtra(EXTRA_OFFER_APP_HANDOFF, false)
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
            originalQrUrl = url
            WebView.setDataDirectorySuffix(SecretPageStorage.PROFILE_PREFIX + UUID.randomUUID().toString().replace("-", ""))
            profileConfigured = true
            ownsProfile = true
            val browser = createBrowser()
            page = browser
            render(browser, url)
            loadingStarted()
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
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (page !== view || closing) return
                loadStall.progressed(newProgress, SystemClock.elapsedRealtime())
                scheduleStallCheck()
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                handleNavigation(view, request)

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                site.text = Uri.parse(url).host.orEmpty()
                loadingStarted()
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (view.url == url) loadingFinished()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) loadingFinished()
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

    private fun handleNavigation(view: WebView, request: WebResourceRequest): Boolean {
        val address = request.url.normalizeScheme()
        val web = address.scheme == "https" || address.scheme == "http"
        val appRequest = address.scheme?.let { it == "intent" || QrHandoffPolicy.allowsAppScheme(it) } == true
        if (!offerAppHandoff) {
            if (request.isForMainFrame && appRequest) appHandoffUnavailable(view)
            return request.isForMainFrame && !web
        }
        val blockWithoutApp = !web && (request.isForMainFrame || address.scheme !in listOf("about", "blob", "data"))
        if (!QrHandoffPolicy.canOffer(request.isForMainFrame, request.hasGesture(), web)) return blockWithoutApp
        if (!canActOnPage(view)) return true
        if (address.toString() in declinedHandoffs) return blockWithoutApp
        val handoff = qrWebOpening.handoff(address)
        if (handoff == null) {
            if (appRequest) appHandoffUnavailable(view)
            return blockWithoutApp
        }
        loadingFinished()
        if (handoffDialog?.isShowing != true) showAppHandoff(view, address, handoff)
        return true
    }

    private fun showAppHandoff(view: WebView, address: Uri, handoff: AppHandoff) {
        val apps = handoff.apps
        val message = if (apps.size == 1) apps.first().label + "에서 이 링크를 열 수 있어요."
            else "이 링크를 열 수 있는 앱이 " + apps.size + "개 있어요."
        val dialog = AlertDialog.Builder(this)
            .setTitle("외부 앱으로 연결할까요?")
            .setMessage(message)
            .setPositiveButton("앱으로 연결") { _, _ ->
                if (canActOnPage(view)) {
                    if (apps.size == 1) launchHandoff(view, address, handoff, apps.first())
                    else showHandoffTargets(view, address, handoff)
                }
            }
            .setNegativeButton("Secret Page 머무르기") { _, _ -> stayOnPage(view, address) }
            .setOnCancelListener { stayOnPage(view, address) }
            .create()
        showHandoffDialog(dialog)
    }

    private fun showHandoffTargets(view: WebView, address: Uri, handoff: AppHandoff) {
        val dialog = AlertDialog.Builder(this)
            .setTitle("연결할 앱 선택")
            .setItems(handoff.apps.map { it.label }.toTypedArray()) { _, index ->
                launchHandoff(view, address, handoff, handoff.apps[index])
            }
            .setNegativeButton("Secret Page 머무르기") { _, _ -> stayOnPage(view, address) }
            .setOnCancelListener { stayOnPage(view, address) }
            .create()
        showHandoffDialog(dialog)
    }

    private fun showHandoffDialog(dialog: AlertDialog) {
        handoffDialog = dialog
        dialog.setOnDismissListener {
            if (handoffDialog === dialog) {
                handoffDialog = null
                checkBrowserFallback()
            }
        }
        dialog.show()
    }

    private fun launchHandoff(view: WebView, address: Uri, handoff: AppHandoff, app: LinkedApp) {
        if (!canActOnPage(view)) return
        if (qrWebOpening.launchApp(handoff.request, app)) {
            closePage(expired = false)
        } else {
            stayOnPage(view, address)
            if (fallbackOffered) Toast.makeText(this, "앱에서 링크를 열지 못했어요.", Toast.LENGTH_SHORT).show()
            else {
                val previousDialog = handoffDialog
                appHandoffUnavailable(view)
                previousDialog?.dismiss()
            }
        }
    }

    private fun stayOnPage(view: WebView, address: Uri) {
        if (!canActOnPage(view)) return
        declinedHandoffs.add(address.toString())
        if (address.scheme == "https" || address.scheme == "http") view.loadUrl(address.toString())
    }

    private fun canActOnPage(view: WebView): Boolean {
        if (closing || page !== view || isFinishing) return false
        if (secondsRemaining(deadline, SystemClock.elapsedRealtime()) > 0L) return true
        closePage(expired = true)
        return false
    }

    private fun loadingStarted() {
        loadStall.started(SystemClock.elapsedRealtime())
        scheduleStallCheck()
    }

    private fun loadingFinished() {
        loadStall.finished()
        handler.removeCallbacks(stallCheck)
    }

    private fun scheduleStallCheck() {
        handler.removeCallbacks(stallCheck)
        if (!resumed || closing || switchingToMain || fallbackOffered || handoffDialog?.isShowing == true) return
        loadStall.remaining(SystemClock.elapsedRealtime())?.let { handler.postDelayed(stallCheck, it) }
    }

    private fun appHandoffUnavailable(view: WebView) {
        if (!canActOnPage(view)) return
        loadingFinished()
        appFallbackPending = true
        checkBrowserFallback()
    }

    private fun checkBrowserFallback() {
        if (!resumed || closing || switchingToMain || fallbackOffered || handoffDialog?.isShowing == true) return
        val view = page ?: return
        if (!canActOnPage(view)) return
        val unavailable = appFallbackPending
        if (!unavailable && loadStall.remaining(SystemClock.elapsedRealtime()) != 0L) {
            scheduleStallCheck()
            return
        }
        fallbackOffered = true
        appFallbackPending = false
        handler.removeCallbacks(stallCheck)
        val message = if (unavailable) "Secret Page에서 앱 연결을 이어갈 수 없어요."
            else "페이지 로딩이 4초 동안 진행되지 않았어요."
        val dialog = AlertDialog.Builder(this)
            .setTitle("일반 브라우저로 이어서 열까요?")
            .setMessage(message + "\n처음 스캔한 주소를 Main 브라우저에서 다시 열 수 있어요.")
            .setPositiveButton("일반 브라우저로 이어서 열기") { _, _ -> openOriginalInMain(view) }
            .setNegativeButton("Secret Page 머무르기", null)
            .create()
        showHandoffDialog(dialog)
    }

    @Suppress("DEPRECATION")
    private fun openOriginalInMain(view: WebView) {
        val url = originalQrUrl ?: return
        if (switchingToMain || !canActOnPage(view)) return
        switchingToMain = true
        handler.removeCallbacks(stallCheck)
        val request = Intent(Intent.ACTION_VIEW, Uri.parse(url), this, LinkRouterActivity::class.java)
        startActivityForResult(request, MAIN_BROWSER_REQUEST)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != MAIN_BROWSER_REQUEST) return
        switchingToMain = false
        if (resultCode == RESULT_OK) closePage(expired = false) else checkBrowserFallback()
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
        layout.addView(Button(this).apply {
            text = "일반 브라우저로 이어서 열기"
            isAllCaps = false
            setOnClickListener { openOriginalInMain(browser) }
        }, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(10), 0, dp(10), 0)
        })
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
        resumed = true
        if (page != null) updateTime()
        if (!closing) page?.onResume()
        checkBrowserFallback()
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(stallCheck)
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
        loadingFinished()
        handoffDialog?.dismiss()
        handoffDialog = null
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
        closing = true
        handler.removeCallbacks(timer)
        loadingFinished()
        handoffDialog?.dismiss()
        handoffDialog = null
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
        private const val EXTRA_OFFER_APP_HANDOFF = "offer_app_handoff"
        private const val MAIN_BROWSER_REQUEST = 202
        internal const val SESSION_DURATION_MS = 30_000L
        private var profileConfigured = false

        internal fun intent(context: Context, url: String, offerAppHandoff: Boolean = false) = Intent(context, SecretPageActivity::class.java)
            .putExtra(EXTRA_URL, url)
            .putExtra(EXTRA_OFFER_APP_HANDOFF, offerAppHandoff)
            .putExtra(EXTRA_DEADLINE, SystemClock.elapsedRealtime() + SESSION_DURATION_MS)

        internal fun secondsRemaining(deadline: Long, now: Long): Long =
            ((deadline - now).coerceAtLeast(0L) + 999L) / 1000L
    }
}
