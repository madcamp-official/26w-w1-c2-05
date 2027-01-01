package kr.secretqr.prototype

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.ContactsContract.Intents.Insert
import android.provider.Settings
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

@Suppress("DEPRECATION")
class MainActivity : Activity() {
    private val imageWorker = Executors.newSingleThreadExecutor()
    private lateinit var browserRouting: BrowserRouting
    private lateinit var description: TextView
    private lateinit var scanButton: Button
    private lateinit var imageButton: Button
    private lateinit var mainBrowserButton: Button
    private lateinit var browserRoleState: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        browserRouting = BrowserRouting(this)
        val root = ScrollView(this).apply { setBackgroundColor(0xFFF1F5F2.toInt()) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(42), dp(24), dp(28))
        }
        root.addView(content)
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 35) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            }
            insets
        }
        content.addView(TextView(this).apply {
            text = "Secret QR"
            textSize = 36f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF152B21.toInt())
        })
        description = TextView(this).apply {
            text = READY_MESSAGE
            textSize = 16f
            setTextColor(0xFF41584D.toInt())
        }
        content.addView(description, layout(8))
        scanButton = button("카메라로 스캔", true) {
            startActivityForResult(Intent(this, ScannerActivity::class.java), SCAN_REQUEST)
        }
        content.addView(scanButton, layout(22))
        imageButton = button("사진에서 QR 읽기", false) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }, IMAGE_REQUEST)
        }
        content.addView(imageButton, layout(10))
        content.addView(TextView(this).apply {
            text = "브라우저 설정"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF152B21.toInt())
        }, layout(32))
        mainBrowserButton = button("Main 브라우저 선택", false) {
            browserRouting.choose(this) { choice ->
                if (choice != null) browserRouting.save(choice)
                updateBrowserSettings()
            }
        }
        content.addView(mainBrowserButton, layout(10))
        content.addView(button("기본 브라우저 설정", false) { browserRouting.requestBrowserRole(this) }, layout(8))
        browserRoleState = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFF41584D.toInt())
        }
        content.addView(browserRoleState, layout(8))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        updateBrowserSettings()
        SecretPageStorage.schedule(this)
    }

    private fun updateBrowserSettings() {
        val selected = browserRouting.selected()
        mainBrowserButton.text = if (selected == null) "Main 브라우저 선택" else "Main 브라우저 · " + selected.label
        browserRoleState.text = if (browserRouting.isDefaultBrowser())
            "Secret QR이 기본 브라우저예요. 일반 링크는 Main 브라우저로 열려요."
        else "기본 카메라에서 인식한 QR을 받으려면 Secret QR을 기본 브라우저로 선택하세요."
    }

    override fun onDestroy() {
        imageWorker.shutdownNow()
        super.onDestroy()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PAGE_REQUEST) {
            description.text = if (data?.getBooleanExtra(SecretPageActivity.EXTRA_EXPIRED, false) == true)
                "시간이 지나 Secret Page가 닫혔어요." else READY_MESSAGE
            SecretPageStorage.schedule(this)
            return
        }
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            SCAN_REQUEST -> data?.getStringExtra(ScannerActivity.RESULT_TEXT)?.let(::handleQr)
            IMAGE_REQUEST -> data?.data?.let(::decodeImage)
            WIFI_REQUEST -> {
                val results = data?.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST)
                if (results?.contains(Settings.ADD_WIFI_RESULT_ADD_OR_UPDATE_FAILED) == true)
                    toast("Wi-Fi 네트워크를 저장하지 못했어요.")
            }
        }
    }

    private fun decodeImage(uri: Uri) {
        description.text = "이미지에서 QR을 읽고 있어요."
        scanButton.isEnabled = false
        imageButton.isEnabled = false
        imageWorker.execute {
            val decoded = runCatching {
                val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > 1600) decoder.setTargetSampleSize((longest + 1599) / 1600)
                }
                try { QrDecoder.decodeBitmap(bitmap) } finally { bitmap.recycle() }
            }.getOrNull()
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    scanButton.isEnabled = true
                    imageButton.isEnabled = true
                    description.text = READY_MESSAGE
                    if (decoded == null) toast("QR을 읽지 못했어요. 선명한 이미지를 선택해 주세요.")
                    else handleQr(decoded)
                }
            }
        }
    }

    private fun handleQr(raw: String) {
        when (val qr = QrContents.parse(raw)) {
            is QrContent.Web -> QrWebOpening(this).open(qr.url, openSecretPage = {
                startActivityForResult(SecretPageActivity.intent(this, qr.url), PAGE_REQUEST)
            })
            is QrContent.Wifi -> wifi(qr)
            is QrContent.Contact -> contact(qr)
            is QrContent.Action -> action(qr)
            is QrContent.Text -> text(qr.value)
        }
    }

    private fun wifi(network: QrContent.Wifi) {
        if (Build.VERSION.SDK_INT >= 30) {
            val saved = runCatching {
                val builder = WifiNetworkSuggestion.Builder().setSsid(network.ssid).setIsHiddenSsid(network.hidden)
                when (network.auth.uppercase(java.util.Locale.ROOT)) {
                    "NOPASS" -> Unit
                    "WPA", "WPA2" -> builder.setWpa2Passphrase(network.password)
                    "WPA3", "SAE" -> builder.setWpa3Passphrase(network.password)
                    else -> return@runCatching false
                }
                val intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
                    .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(builder.build()))
                startActivityForResult(intent, WIFI_REQUEST)
                true
            }.getOrDefault(false)
            if (saved) return
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Wi-Fi 네트워크")
            .setMessage(network.ssid + "\n\nWi-Fi 설정에서 네트워크를 선택해 주세요.")
            .setPositiveButton("Wi-Fi 설정") { _, _ -> launch(Intent(Settings.ACTION_WIFI_SETTINGS)) }
            .setNegativeButton("닫기", null)
        if (network.password.isNotEmpty()) dialog.setNeutralButton("비밀번호 복사") { _, _ -> copy(network.password) }
        dialog.show()
    }

    private fun contact(contact: QrContent.Contact) {
        val intent = Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
            .putExtra(Insert.NAME, contact.name)
            .putExtra(Insert.PHONE, contact.phones.getOrNull(0))
            .putExtra(Insert.SECONDARY_PHONE, contact.phones.getOrNull(1))
            .putExtra(Insert.TERTIARY_PHONE, contact.phones.getOrNull(2))
            .putExtra(Insert.EMAIL, contact.emails.getOrNull(0))
            .putExtra(Insert.SECONDARY_EMAIL, contact.emails.getOrNull(1))
            .putExtra(Insert.TERTIARY_EMAIL, contact.emails.getOrNull(2))
            .putExtra(Insert.COMPANY, contact.organization)
            .putExtra(Insert.POSTAL, contact.address)
        if (!launch(intent)) text(contact.raw)
    }

    private fun action(action: QrContent.Action) {
        val uri = Uri.parse(action.uri)
        val intent = when (action.kind) {
            QrAction.PHONE -> Intent(Intent.ACTION_DIAL, uri)
            QrAction.MESSAGE, QrAction.EMAIL -> Intent(Intent.ACTION_SENDTO, uri)
            QrAction.MAP -> Intent(Intent.ACTION_VIEW, uri)
            QrAction.DPP -> if (Build.VERSION.SDK_INT >= 29)
                Intent(Settings.ACTION_PROCESS_WIFI_EASY_CONNECT_URI, uri) else null
        }
        if (intent != null) {
            action.body?.let { intent.putExtra("sms_body", it) }
            if (launch(intent)) return
        }
        text(action.raw)
    }

    private fun launch(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun text(value: String) {
        AlertDialog.Builder(this).setTitle("QR 내용").setMessage(value)
            .setPositiveButton("복사") { _, _ -> copy(value) }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun copy(value: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Secret QR", value))
        toast("복사했어요.")
    }

    private fun button(label: String, primary: Boolean, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        minimumHeight = dp(56)
        setTextColor(if (primary) Color.WHITE else 0xFF175239.toInt())
        val fill = GradientDrawable().apply {
            setColor(if (primary) 0xFF156147.toInt() else 0xFFDEEBE3.toInt())
            cornerRadius = dp(15).toFloat()
        }
        background = RippleDrawable(ColorStateList.valueOf(0x20005136), fill, null)
        stateListAnimator = null
        setOnClickListener { onClick() }
    }

    private fun layout(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun toast(copy: String) = Toast.makeText(this, copy, Toast.LENGTH_SHORT).show()

    private companion object {
        const val SCAN_REQUEST = 101
        const val IMAGE_REQUEST = 102
        const val PAGE_REQUEST = 103
        const val WIFI_REQUEST = 104
        const val READY_MESSAGE = "웹 QR을 스캔하면 Secret Page가 열려요."
    }
}
