package kr.secretqr.prototype

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors

/** Reaps only Secret Page profiles after their process exits, including after a forced stop. */
internal object SecretPageStorage {
    const val PROCESS_SUFFIX = ":secret_page"
    const val PROFILE_PREFIX = "sqr_"
    private val profileDirectory = Regex("(?:app_webview_|WebView_)?sqr_[0-9a-f]{32}")
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var generation = 0

    fun schedule(context: Context) {
        val app = context.applicationContext
        val request = ++generation
        retry(app, request, 20)
    }

    private fun retry(app: Context, request: Int, attempts: Int) {
        handler.postDelayed({
            if (request == generation) cleanupOnce(app, request, attempts)
        }, 250)
    }

    private fun cleanupOnce(app: Context, request: Int, attempts: Int) {
        worker.execute {
            val candidates = listOf(app.dataDir, app.cacheDir, File(app.cacheDir, "WebView"))
                .flatMap { root -> root.listFiles().orEmpty().filter { profileDirectory.matches(it.name) }.map { root to it } }
            val processes = app.getSystemService(ActivityManager::class.java)
            val running = processes.runningAppProcesses.orEmpty().any { it.processName == app.packageName + PROCESS_SUFFIX }
            if (running) {
                if (attempts > 1) retry(app, request, attempts - 1)
            } else {
                for ((root, dir) in candidates) runCatching {
                    if (dir.canonicalFile.parentFile == root.canonicalFile && dir.canonicalFile.name == dir.name) dir.deleteRecursively()
                }
            }
        }
    }

}
