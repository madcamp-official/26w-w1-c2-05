package kr.secretqr.prototype

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import java.util.Locale

@Suppress("DEPRECATION")
internal class QrWebOpening(private val activity: Activity) {
    private val pm = activity.packageManager

    fun open(url: String, openSecretPage: () -> Unit, done: () -> Unit = {}) {
        val address = Uri.parse(url)
        val request = Intent(Intent.ACTION_VIEW, address).addCategory(Intent.CATEGORY_BROWSABLE)
        val apps = linkedApps(request, address)
        if (apps.isEmpty()) {
            openSecretPage()
            return
        }

        val message = if (apps.size == 1) {
            "${address.host}\n연결된 앱 · ${apps.first().label}"
        } else {
            "${address.host}\n연결된 앱 ${apps.size}개"
        }
        AlertDialog.Builder(activity)
            .setTitle("QR 링크 열기")
            .setMessage(message)
            .setPositiveButton("앱에서 열기") { _, _ ->
                if (apps.size == 1) launch(apps.first(), request, openSecretPage, done)
                else chooseApp(apps, request, openSecretPage, done)
            }
            .setNegativeButton("Secret Page로 열기") { _, _ -> openSecretPage() }
            .setNeutralButton("취소") { _, _ -> done() }
            .setOnCancelListener { done() }
            .show()
    }

    private fun linkedApps(request: Intent, address: Uri): List<LinkedApp> {
        val host = address.host ?: return emptyList()
        val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.GET_RESOLVED_FILTER
        val preferred = pm.resolveActivity(request, flags)?.activityInfo?.packageName
        val allMatches = pm.queryIntentActivities(request, flags or PackageManager.MATCH_ALL)

        return allMatches.asSequence()
            .filter { isSiteHandler(it, address) }
            .filter { approved(it.activityInfo.packageName, host, preferred) }
            .map {
                val target = it.activityInfo
                LinkedApp(ComponentName(target.packageName, target.name), target.applicationInfo.loadLabel(pm).toString())
            }
            .distinctBy { it.component.packageName }
            .sortedWith(compareBy({ it.component.packageName != preferred }, { it.label }))
            .toList()
    }

    private fun isSiteHandler(info: ResolveInfo, address: Uri): Boolean {
        val target = info.activityInfo ?: return false
        return target.packageName != activity.packageName && target.exported && target.enabled &&
            (info.filter?.matchDataAuthority(address) ?: -1) >= 0
    }

    private fun approved(packageName: String, host: String, preferred: String?): Boolean {
        if (Build.VERSION.SDK_INT < 31) return packageName == preferred

        val manager = activity.getSystemService(DomainVerificationManager::class.java)
        val state = try {
            manager?.getDomainVerificationUserState(packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        }
        if (state == null) return packageName == preferred
        if (!state.isLinkHandlingAllowed) return false

        return state.hostToStateMap.any { (domain, approval) ->
            (approval == DomainVerificationUserState.DOMAIN_STATE_VERIFIED ||
                approval == DomainVerificationUserState.DOMAIN_STATE_SELECTED) && AppLinkHosts.matches(host, domain)
        }
    }

    private fun chooseApp(apps: List<LinkedApp>, request: Intent, openSecretPage: () -> Unit, done: () -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle("연결할 앱 선택")
            .setItems(apps.map { it.label }.toTypedArray()) { _, index ->
                launch(apps[index], request, openSecretPage, done)
            }
            .setNegativeButton("Secret Page로 열기") { _, _ -> openSecretPage() }
            .setNeutralButton("취소") { _, _ -> done() }
            .setOnCancelListener { done() }
            .show()
    }

    private fun launch(app: LinkedApp, request: Intent, openSecretPage: () -> Unit, done: () -> Unit) {
        val launched = try {
            activity.startActivity(Intent(request).setComponent(app.component))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (launched) {
            done()
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("앱에서 링크를 열지 못했어요")
            .setPositiveButton("Secret Page로 열기") { _, _ -> openSecretPage() }
            .setNegativeButton("취소") { _, _ -> done() }
            .setOnCancelListener { done() }
            .show()
    }

    private data class LinkedApp(val component: ComponentName, val label: String)
}

internal object AppLinkHosts {
    fun matches(host: String, declared: String): Boolean {
        val normalizedHost = host.trimEnd('.').lowercase(Locale.ROOT)
        val normalizedDomain = declared.trimEnd('.').lowercase(Locale.ROOT)
        if (normalizedHost.isEmpty() || normalizedDomain.isEmpty()) return false
        if (!normalizedDomain.startsWith("*.")) return normalizedHost == normalizedDomain
        val suffix = normalizedDomain.removePrefix("*")
        return suffix.length > 1 && normalizedHost.length > suffix.length && normalizedHost.endsWith(suffix)
    }
}
