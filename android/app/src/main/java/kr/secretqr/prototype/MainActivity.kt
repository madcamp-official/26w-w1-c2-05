package kr.secretqr.prototype

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val imageWorker = Executors.newSingleThreadExecutor()
    private lateinit var browsers: Browsers
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private var screen = Screen.HOME
    private var launchGeneration = 0
    private var demoDeadline = 0L
    private var backToCaller = false
    private val checkDemo = Runnable { checkDemoTime() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        browsers = Browsers(this)
        val initial = intent
        setIntent(Intent())
        if (savedInstanceState == null && accept(initial)) return
        home()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(Intent())
        if (!accept(intent)) home()
    }

    private fun accept(intent: Intent): Boolean {
        if (intent.action != Intent.ACTION_VIEW && intent.action != Intent.ACTION_SEND) return false
        backToCaller = true
        val shared = intent.action == Intent.ACTION_SEND
        val input = if (shared) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ?.let(Links::fromSharedText) else intent.dataString
        if (input == null) message("확인할 주소 없음", "웹 주소 하나를 복사해 Secret QR에 붙여넣어 보세요.")
        else inspect(input, if (shared) "Android 공유" else "Android 웹 링크")
        return true
    }

    private fun home(note: String? = null) {
        page(Screen.HOME)
        heading("Secret QR", "QR 링크를 열기 전에 목적지를 확인하세요.")
        note?.let { panel().label(it, 15, GREEN_DARK) }
        action(body, "카메라로 스캔", primary = true) {
            startActivityForResult(Intent(this, ScannerActivity::class.java), SCAN_REQUEST)
        }
        action(body, "QR 이미지에서 읽기") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }, IMAGE_REQUEST)
        }
        val link = panel()
        link.label("링크로 검사", 18, INK, bold = true)
        val input = EditText(this).apply {
            hint = "https://…"
            contentDescription = "검사할 웹 주소"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setTextSize(15f)
            setTextColor(INK)
            setHintTextColor(MUTED)
            isSaveEnabled = false
        }
        link.addView(input, margins(top = 8))
        action(link, "붙여넣고 검사") {
            val text = input.text.toString().ifBlank {
                val clipboard = getSystemService(ClipboardManager::class.java)
                clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
            }
            val extracted = Links.fromSharedText(text)
            if (extracted != null) inspect(extracted, "직접 입력")
            else if (text.isBlank()) toast("클립보드에 주소가 없어요.")
            else message("지원하지 않는 내용", "http 또는 https 웹 주소 한 개를 넣어 주세요.")
        }

        val lab = panel()
        lab.label("공기계에서 테스트", 18, INK, bold = true)
        lab.label("기본 브라우저 지정은 QR 외의 일반 링크에도 적용돼요.", 14, MUTED, top = 6)
        action(lab, "기본 브라우저 설정") { defaultBrowser() }
        action(lab, "테스트 설문 열기") { demo() }
        action(lab, "경고 예시 보기") { inspect("https://warning.secretqr.example/", "테스트 데이터") }
    }

    private fun inspect(input: String, source: String) {
        val link = Links.parse(input)
        if (link == null) {
            message("열 수 없는 QR", "http 또는 https 웹 주소만 열 수 있어요. Wi-Fi, 연락처, 형식이 올바르지 않은 주소는 실행하지 않아요.")
            return
        }
        page(Screen.PREVIEW)
        heading("목적지 확인", "$source · 아직 목적지에 접속하지 않았어요.")
        val destination = panel()
        destination.label("도메인", 13, MUTED)
        destination.label(link.host, 23, INK, bold = true, top = 4).apply { textDirection = View.TEXT_DIRECTION_LTR }
        destination.label(link.url, 14, MUTED, top = 8).apply {
            textDirection = View.TEXT_DIRECTION_LTR
            setTextIsSelectable(true)
        }
        val risk = panel(if (link.risk == LinkRisk.UNVERIFIED) WHITE else AMBER_BG)
        val riskHeader = when (link.risk) {
            LinkRisk.UNVERIFIED -> "안전 여부 미확인"
            LinkRisk.CAUTION -> "열기 전에 한 번 더 확인"
            LinkRisk.DEMO_BLOCK -> "위험 경고 · 테스트"
        }
        risk.label(riskHeader, 17, if (link.risk == LinkRisk.UNVERIFIED) INK else AMBER_INK, bold = true)
        link.findings.forEach { risk.label("• $it", 14, INK, top = 5) }
        risk.label("주소 형식만 검사해요. 위협 목록 조회와 최종 목적지 확인은 하지 않아요.", 14, MUTED, top = 8)

        if (link.risk != LinkRisk.DEMO_BLOCK) {
            val info = panel()
            info.label(link.kind, 16, INK, bold = true)
            info.label(link.guidance, 15, INK, top = 5)
            val available = browsers.supportsTemporaryTab()
            action(body, "임시 탭으로 열기", primary = available && link.mode == OpenMode.TEMPORARY) {
                when (browsers.temporary(link.url)) {
                    TemporaryTabResult.OPENED -> Unit
                    TemporaryTabResult.UNSUPPORTED -> temporaryHelp(link.url, "이 기기에서 임시 탭을 지원하는 Chrome을 찾지 못했어요. Chrome을 활성화하거나 업데이트한 뒤 다시 시도해 보세요.")
                    TemporaryTabResult.LAUNCH_FAILED -> temporaryHelp(link.url, "임시 탭을 지원하는 Chrome은 찾았지만 Android에서 열지 못했어요. Chrome을 직접 한 번 연 뒤 다시 시도해 보세요.")
                }
            }
            action(body, "일반 브라우저로 열기", primary = link.mode == OpenMode.NORMAL) {
                browsers.normal(link.url) { launched ->
                    if (!launched) toast("설치된 외부 브라우저를 찾지 못했어요.")
                }
            }
            if (!available) body.label("지원되는 Chrome 임시 탭이 없으면 직접 여는 방법을 안내해요.", 13, MUTED, top = 5)
        }
        action(body, "취소") { leave() }
    }

    private fun temporaryHelp(url: String, reason: String) {
        AlertDialog.Builder(this).setTitle("임시 탭을 직접 열어 주세요")
            .setMessage("$reason\n\n링크를 복사한 뒤 Chrome 새 시크릿 탭 또는 삼성 인터넷 비밀 모드에 붙여넣으세요.")
            .setPositiveButton("링크 복사") { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Secret QR 웹 주소", url))
                toast("링크를 복사했어요.")
            }.setNegativeButton("취소", null).show()
    }

    private fun defaultBrowser() {
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles.isRoleAvailable(RoleManager.ROLE_BROWSER) && !roles.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                try {
                    startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER), BROWSER_REQUEST)
                    return
                } catch (_: ActivityNotFoundException) { /* Use Android settings. */ }
            }
        }
        try { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
        catch (_: ActivityNotFoundException) { toast("설정에서 기본 브라우저 앱을 선택해 주세요.") }
    }

    private fun demo() {
        page(Screen.DEMO)
        heading("테스트 설문", "완료와 세션 만료를 실험해요. 응답을 저장하거나 전송하지 않아요.")
        val form = panel()
        form.label("어떤 방식으로 링크를 열고 싶나요?", 18, INK, bold = true)
        val group = RadioGroup(this)
        listOf("일회성이라 임시 탭", "로그인이 필요해 일반 브라우저").forEach { option ->
            group.addView(RadioButton(this).apply { id = View.generateViewId(); text = option; setTextColor(INK) })
        }
        form.addView(group, margins(top = 8))
        form.label("60초 동안 선택이 없으면 이 화면이 닫혀요.", 14, MUTED, top = 8)
        group.setOnCheckedChangeListener { _, _ -> extendDemo() }
        action(body, "제출하고 돌아가기", primary = true) {
            if (group.checkedRadioButtonId == View.NO_ID) toast("보기 하나를 골라 주세요.")
            else home("제출을 완료하고 테스트 설문을 닫았어요.")
        }
        action(body, "취소") { home() }
        extendDemo()
    }

    private fun extendDemo() {
        demoDeadline = SystemClock.elapsedRealtime() + DEMO_IDLE_MS
        handler.removeCallbacks(checkDemo)
        handler.postDelayed(checkDemo, DEMO_IDLE_MS)
    }

    private fun checkDemoTime() {
        if (screen == Screen.DEMO && SystemClock.elapsedRealtime() >= demoDeadline) {
            home("60초 동안 응답이 없어 테스트 설문을 닫았어요.")
        }
    }

    override fun onResume() { super.onResume(); checkDemoTime() }

    @Deprecated("Android activity result API used for a dependency-free prototype")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            SCAN_REQUEST -> data?.getStringExtra(ScannerActivity.RESULT_TEXT)?.let { inspect(it, "카메라 스캔") }
            IMAGE_REQUEST -> data?.data?.let { uri ->
                page(Screen.MESSAGE)
                heading("QR 이미지 확인 중", "이미지를 기기 안에서 읽고 있어요.")
                action(body, "취소") { leave() }
                val request = launchGeneration
                imageWorker.execute {
                    val result = runCatching {
                        val bitmap = ImageDecoderCompat.load(this, uri)
                        try { QrDecoder.decodeBitmap(bitmap) } finally { bitmap.recycle() }
                    }.getOrNull()
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed && launchGeneration == request) {
                            if (result == null) message("QR을 읽지 못했어요", "QR 주변 여백이 포함된 선명한 이미지를 선택하거나 링크를 붙여넣어 주세요.")
                            else inspect(result, "선택한 QR 이미지")
                        }
                    }
                }
            }
            BROWSER_REQUEST -> toast("기본 카메라로 웹 QR을 찍고 결과 링크를 눌러 보세요.")
        }
    }

    private fun message(title: String, detail: String) {
        page(Screen.MESSAGE)
        heading(title, detail)
        action(body, "돌아가기", primary = true) { leave() }
    }

    private fun leave() {
        if (backToCaller) finish() else home()
    }

    @Deprecated("Activity back handling for the preview flow")
    override fun onBackPressed() {
        if (screen == Screen.HOME || backToCaller) finish() else home()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        imageWorker.shutdownNow()
        super.onDestroy()
    }

    private fun page(next: Screen) {
        screen = next
        launchGeneration++
        handler.removeCallbacks(checkDemo)
        if (next != Screen.DEMO) demoDeadline = 0L
        scroll = ScrollView(this).apply {
            setBackgroundColor(BG)
            isFillViewport = true
            clipToPadding = false
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(25), dp(20), dp(22))
        }
        scroll.addView(body)
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val system = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
                if (Build.VERSION.SDK_INT >= 35) view.setPadding(system.left, system.top, system.right, maxOf(system.bottom, ime))
            }
            insets
        }
        setContentView(scroll)
    }

    private fun heading(title: String, subtitle: String) {
        body.label(title, 33, INK, bold = true)
        body.label(subtitle, 16, MUTED, top = 6).apply { setPadding(0, 0, 0, dp(12)) }
    }

    private fun panel(color: Int = WHITE) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(color, 20)
        setPadding(dp(17), dp(16), dp(17), dp(16))
        body.addView(this, margins(top = 12))
    }

    private fun action(parent: LinearLayout, title: String, primary: Boolean = false, click: () -> Unit) {
        val action = android.widget.Button(this).apply {
            text = title
            isAllCaps = false
            setTextColor(if (primary) WHITE else GREEN_DARK)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            minimumHeight = dp(53)
            val fill = rounded(if (primary) GREEN else BUTTON_BG, 15)
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x19005B40), fill, null)
            stateListAnimator = null
            setOnClickListener { click() }
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        parent.addView(action, margins(top = 8))
    }

    private fun LinearLayout.label(copy: String, size: Int, color: Int, bold: Boolean = false, top: Int = 0) =
        TextView(this@MainActivity).apply {
            text = copy
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(dp(3).toFloat(), 1f)
            this@label.addView(this, margins(top))
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun margins(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private enum class Screen { HOME, PREVIEW, DEMO, MESSAGE }

    companion object {
        private const val SCAN_REQUEST = 101
        private const val IMAGE_REQUEST = 102
        private const val BROWSER_REQUEST = 103
        private const val DEMO_IDLE_MS = 60_000L
        private val BG = Color.rgb(242, 245, 243)
        private val WHITE = Color.WHITE
        private val INK = Color.rgb(22, 43, 34)
        private val MUTED = Color.rgb(74, 96, 85)
        private val GREEN = Color.rgb(18, 101, 77)
        private val GREEN_DARK = Color.rgb(16, 77, 61)
        private val BUTTON_BG = Color.rgb(224, 237, 230)
        private val AMBER_BG = Color.rgb(255, 239, 211)
        private val AMBER_INK = Color.rgb(109, 58, 5)
    }
}

private object ImageDecoderCompat {
    fun load(activity: Activity, uri: android.net.Uri): android.graphics.Bitmap {
        val resolver = activity.contentResolver
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val maxEdge = maxOf(info.size.width, info.size.height)
                if (maxEdge > 1600) decoder.setTargetSampleSize((maxEdge + 1599) / 1600)
            }
        }
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, options) }
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1600) options.inSampleSize *= 2
        return resolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, options) }
            ?: throw IllegalArgumentException("Unsupported image")
    }
}
