package kr.secretqr.prototype

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast

@Suppress("DEPRECATION")
class LinkRouterActivity : Activity() {
    private var awaitingSecretPage = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        awaitingSecretPage = savedInstanceState?.getBoolean(AWAITING_SECRET_PAGE) == true
        if (awaitingSecretPage) return
        val request = intent
        val webUrl = request.dataString?.let(QrContents::webUrl)
        if (request.action != Intent.ACTION_VIEW || webUrl == null) {
            finish()
            return
        }
        if (callingPackage != packageName && isRecognizedCamera(request)) {
            awaitingSecretPage = true
            startActivityForResult(SecretPageActivity.intent(this, webUrl, offerAppHandoff = true), PAGE_REQUEST)
            return
        }
        openMainBrowser(webUrl)
    }

    private fun openMainBrowser(webUrl: String) {
        val browsers = BrowserRouting(this)
        val selected = browsers.selected()
        if (selected != null && browsers.open(selected, webUrl)) {
            setResult(RESULT_OK)
            finish()
            return
        }
        browsers.choose(this) { choice ->
            if (choice != null) {
                if (browsers.open(choice, webUrl)) {
                    browsers.save(choice)
                    setResult(RESULT_OK)
                } else Toast.makeText(this, "선택한 브라우저에서 링크를 열지 못했어요.", Toast.LENGTH_LONG).show()
            }
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(AWAITING_SECRET_PAGE, awaitingSecretPage)
        super.onSaveInstanceState(outState)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PAGE_REQUEST) {
            SecretPageStorage.schedule(this)
            finish()
        }
    }

    private fun isRecognizedCamera(request: Intent): Boolean {
        val caller = if (Build.VERSION.SDK_INT >= 34) launchedFromPackage ?: callingPackage else callingPackage
        // Android may supply its own android-app referrer when the caller package is hidden.
        // Values explicitly attached to the intent are assertions from the sender, not provenance.
        val declaredReferrer = runCatching {
            request.hasExtra(Intent.EXTRA_REFERRER) || request.hasExtra(Intent.EXTRA_REFERRER_NAME)
        }.getOrDefault(true)
        val platformReferrer = if (caller == null && !declaredReferrer) {
            runCatching { referrer?.takeIf { it.scheme == "android-app" }?.host }.getOrNull()
        } else null
        return CameraOrigin.isCamera(caller, platformReferrer, declaredReferrer)
    }

    private companion object {
        const val AWAITING_SECRET_PAGE = "awaiting_secret_page"
        const val PAGE_REQUEST = 201
    }
}

internal object CameraOrigin {
    private val stockCameras = setOf("com.sec.android.app.camera", "com.google.android.GoogleCamera", "com.android.camera2", "com.android.camera")

    fun isCamera(caller: String?, platformReferrer: String?, declaredReferrer: Boolean): Boolean {
        val source = caller ?: platformReferrer.takeUnless { declaredReferrer }
        return source in stockCameras
    }
}
