package kr.secretqr.prototype

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors

/** Reaps only Secret Page profiles after their process exits, including after a forced stop. */
internal class SecretPageStorage(context: Context) {
    private val app = context.applicationContext
    private val processes = app.getSystemService(ActivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var attempts = 0
    private val cleanup = Runnable { cleanupOnce() }

    fun schedule() {
        handler.removeCallbacks(cleanup)
        attempts = 20
        handler.postDelayed(cleanup, 250)
    }

    fun stop() {
        handler.removeCallbacks(cleanup)
        worker.shutdown()
    }

    private fun cleanupOnce() {
        worker.execute {
            val candidates = listOf(app.dataDir, app.cacheDir, File(app.cacheDir, "WebView"))
                .flatMap { root -> root.listFiles().orEmpty().filter { profileDirectory.matches(it.name) }.map { root to it } }
            val running = processes.runningAppProcesses.orEmpty().any { it.processName == app.packageName + PROCESS_SUFFIX }
            if (running) {
                handler.post {
                    if (--attempts > 0 && !worker.isShutdown) handler.postDelayed(cleanup, 250)
                }
            } else {
                for ((root, dir) in candidates) runCatching {
                    if (dir.canonicalFile.parentFile == root.canonicalFile && dir.canonicalFile.name == dir.name) dir.deleteRecursively()
                }
            }
        }
    }

    companion object {
        const val PROCESS_SUFFIX = ":secret_page"
        const val PROFILE_PREFIX = "sqr_"
        private val profileDirectory = Regex("(?:app_webview_|WebView_)?sqr_[0-9a-f]{32}")
    }
}
