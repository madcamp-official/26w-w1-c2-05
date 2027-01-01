package kr.secretqr.prototype

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle

internal enum class TemporaryTabResult { OPENED, UNSUPPORTED, LAUNCH_FAILED }

internal class Browsers(private val activity: Activity) {
    private val pm = activity.packageManager
    private val probeUri = Uri.parse("https://example.invalid/")

    @Suppress("DEPRECATION")
    private fun installed(): List<Pair<String, String>> {
        val generic = Intent(Intent.ACTION_VIEW, probeUri).addCategory(Intent.CATEGORY_BROWSABLE)
        val preferred = pm.resolveActivity(generic, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        return pm.queryIntentActivities(generic, PackageManager.MATCH_DEFAULT_ONLY)
            .filter { it.activityInfo.exported && it.activityInfo.packageName != activity.packageName }
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .sortedWith(compareBy({ it.first != preferred }, { it.second }))
    }

    fun normal(url: String, done: (Boolean) -> Unit) {
        val browsers = installed()
        when (browsers.size) {
            0 -> done(false)
            1 -> done(launch(linkIntent(url).setPackage(browsers.first().first)))
            else -> AlertDialog.Builder(activity).setTitle("일반 브라우저 선택")
                .setItems(browsers.map { it.second }.toTypedArray()) { _, index ->
                    done(launch(linkIntent(url).setPackage(browsers[index].first)))
                }
                .setNegativeButton("취소", null).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun ephemeralProviders(): List<String> = chromePackages.filter { name ->
        val service = Intent(CUSTOM_TABS_SERVICE).setPackage(name).addCategory(EPHEMERAL_CATEGORY)
        pm.queryIntentServices(service, 0).any {
            val provider = it.serviceInfo
            provider?.packageName == name && provider.exported && provider.enabled
        }
    }

    fun supportsTemporaryTab(): Boolean = ephemeralProviders().isNotEmpty()

    fun temporary(url: String): TemporaryTabResult {
        val providers = ephemeralProviders()
        if (providers.isEmpty()) return TemporaryTabResult.UNSUPPORTED
        val params = Bundle().apply {
            putBinder("android.support.customtabs.extra.SESSION", null)
            putBoolean("androidx.browser.customtabs.extra.ENABLE_EPHEMERAL_BROWSING", true)
            putInt("androidx.browser.customtabs.extra.SHARE_STATE", 2)
        }
        return if (providers.any { launch(linkIntent(url).setPackage(it).putExtras(params)) }) TemporaryTabResult.OPENED
        else TemporaryTabResult.LAUNCH_FAILED
    }

    private fun linkIntent(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addCategory(Intent.CATEGORY_BROWSABLE)

    private fun launch(intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private companion object {
        const val CUSTOM_TABS_SERVICE = "android.support.customtabs.action.CustomTabsService"
        const val EPHEMERAL_CATEGORY = "androidx.browser.customtabs.category.EphemeralBrowsing"
        val chromePackages = listOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary")
    }
}
