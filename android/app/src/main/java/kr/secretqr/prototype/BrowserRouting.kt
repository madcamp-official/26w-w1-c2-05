package kr.secretqr.prototype

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast

internal data class BrowserChoice(val packageName: String, val label: String)

@Suppress("DEPRECATION")
internal class BrowserRouting(private val context: Context) {
    private val pm = context.packageManager
    private val preferences = context.getSharedPreferences("browser_preferences", Context.MODE_PRIVATE)

    fun selected(): BrowserChoice? = preferences.getString(MAIN_BROWSER, null)?.let(::choiceFor)

    fun save(choice: BrowserChoice) {
        preferences.edit().putString(MAIN_BROWSER, choice.packageName).apply()
    }

    fun choose(activity: Activity, onChoice: (BrowserChoice?) -> Unit) {
        val options = choices()
        if (options.isEmpty()) {
            Toast.makeText(activity, "사용할 수 있는 Main 브라우저가 없어요.", Toast.LENGTH_LONG).show()
            onChoice(null)
            return
        }
        val current = selected()?.packageName
        AlertDialog.Builder(activity)
            .setTitle("Main 브라우저 선택")
            .setSingleChoiceItems(options.map { it.label }.toTypedArray(), options.indexOfFirst { it.packageName == current }) { dialog, index ->
                dialog.dismiss()
                onChoice(options[index])
            }
            .setNegativeButton("취소") { _, _ -> onChoice(null) }
            .setOnCancelListener { onChoice(null) }
            .show()
    }

    fun open(choice: BrowserChoice, url: String): Boolean {
        if (choice.packageName == context.packageName) return false
        return launch(context, webIntent(url).setPackage(choice.packageName))
    }

    fun isDefaultBrowser(): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = context.getSystemService(RoleManager::class.java)
            if (roles.isRoleAvailable(RoleManager.ROLE_BROWSER)) return roles.isRoleHeld(RoleManager.ROLE_BROWSER)
        }
        return pm.resolveActivity(webIntent(PROBE_URL), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName == context.packageName
    }

    fun requestBrowserRole(activity: Activity) {
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = activity.getSystemService(RoleManager::class.java)
            if (roles.isRoleAvailable(RoleManager.ROLE_BROWSER) && !roles.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                try {
                    activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER), ROLE_REQUEST)
                    return
                } catch (_: ActivityNotFoundException) {
                    // Fall through to the system defaults panel.
                } catch (_: SecurityException) {
                    // Managed devices may restrict role requests.
                }
            }
        }
        if (!launch(activity, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))) {
            Toast.makeText(activity, "시스템 설정의 기본 브라우저 메뉴를 이용해 주세요.", Toast.LENGTH_LONG).show()
        }
    }

    private fun choices(): List<BrowserChoice> {
        val probe = webIntent(PROBE_URL)
        val matching = pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)
            .mapNotNull(::resolveChoice)
        val common = KNOWN_BROWSERS.mapNotNull(::choiceFor)
        return (matching + common).distinctBy { it.packageName }.sortedBy { it.label }
    }

    private fun choiceFor(name: String): BrowserChoice? {
        if (name == context.packageName) return null
        val probe = webIntent(PROBE_URL).setPackage(name)
        return pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)
            .firstNotNullOfOrNull(::resolveChoice)
    }

    private fun resolveChoice(info: ResolveInfo): BrowserChoice? {
        val activity = info.activityInfo ?: return null
        if (!activity.exported || !activity.enabled || activity.packageName == context.packageName) return null
        return BrowserChoice(activity.packageName, info.loadLabel(pm).toString())
    }

    private fun webIntent(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)

    private fun launch(activity: Context, request: Intent): Boolean = try {
        activity.startActivity(request)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private companion object {
        const val ROLE_REQUEST = 105
        const val MAIN_BROWSER = "main_browser_package"
        const val PROBE_URL = "https://example.invalid/"
        val KNOWN_BROWSERS = listOf("com.android.chrome", "com.sec.android.app.sbrowser", "com.nhn.android.search", "com.naver.whale")
    }
}
