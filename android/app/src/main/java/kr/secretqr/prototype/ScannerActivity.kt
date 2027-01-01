package kr.secretqr.prototype

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

@Suppress("DEPRECATION")
class ScannerActivity : Activity(), TextureView.SurfaceTextureListener {
    private lateinit var texture: TextureView
    private lateinit var hint: TextView
    private lateinit var lightButton: Button
    private val worker = Executors.newSingleThreadExecutor()
    private val decoding = AtomicBoolean(false)
    private var camera: Camera? = null
    private var generation = 0
    private var active = false
    private var finished = false
    private var asked = false
    private var torch = false
    private var lastFrame = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = 0
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        texture = TextureView(this).apply { surfaceTextureListener = this@ScannerActivity }
        root.addView(texture, FrameLayout.LayoutParams(-1, -1))
        root.addView(ScanFrame(), FrameLayout.LayoutParams(-1, -1))
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xE5182721.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(6))
        }
        bar.addView(Button(this).apply { text = "닫기"; setOnClickListener { finish() } })
        bar.addView(TextView(this).apply {
            text = "QR 스캔"
            gravity = Gravity.CENTER
            textSize = 18f
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        lightButton = Button(this).apply { text = "조명"; isEnabled = false; setOnClickListener { switchTorch() } }
        bar.addView(lightButton)
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        hint = TextView(this).apply {
            text = "QR 전체와 주변 여백이 보이도록 맞춰 주세요."
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(18), dp(13), dp(18), dp(13))
            setBackgroundColor(0xE5182721.toInt())
        }
        root.addView(hint, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 35) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                bar.setPadding(dp(12) + bars.left, dp(8) + bars.top, dp(12) + bars.right, dp(6))
                hint.setPadding(dp(18) + bars.left, dp(13), dp(18) + bars.right, dp(13) + bars.bottom)
            }
            insets
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        active = true
        if (allowed()) startCamera()
        else if (!asked) {
            asked = true
            requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_REQUEST)
        }
    }

    override fun onPause() { active = false; releaseCamera(); super.onPause() }
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != CAMERA_REQUEST) return
        if (allowed()) startCamera()
        else hint.text = "카메라 권한이 없어요. 이미지 선택이나 링크 붙여넣기를 사용하세요."
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = startCamera()
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { releaseCamera(); return true }

    private fun startCamera() {
        if (!active || finished || camera != null || !allowed()) return
        val surface = texture.surfaceTexture ?: return
        try {
            val info = Camera.CameraInfo()
            val count = Camera.getNumberOfCameras()
            require(count > 0)
            val cameraId = (0 until count).firstOrNull {
                Camera.getCameraInfo(it, info)
                info.facing == Camera.CameraInfo.CAMERA_FACING_BACK
            } ?: 0
            Camera.getCameraInfo(cameraId, info)
            val opened = Camera.open(cameraId)
            camera = opened
            val params = opened.parameters
            val size = params.supportedPreviewSizes.filter { it.width in 480..1440 && it.height <= 1080 }
                .minByOrNull { abs(it.width - 960) + (abs(it.width.toDouble() / it.height - 1.33) * 240).toInt() }
                ?: params.previewSize
            params.setPreviewSize(size.width, size.height)
            params.previewFormat = ImageFormat.NV21
            val focus = params.supportedFocusModes.orEmpty()
            params.focusMode = listOf(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE,
                Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO, Camera.Parameters.FOCUS_MODE_AUTO)
                .firstOrNull { it in focus } ?: params.focusMode
            opened.parameters = params
            val rotation = when (windowManager.defaultDisplay.rotation) {
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
            val facingFront = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
            opened.setDisplayOrientation(if (facingFront) (720 - info.orientation - rotation) % 360 else (info.orientation - rotation + 360) % 360)
            surface.setDefaultBufferSize(size.width, size.height)
            opened.setPreviewTexture(surface)
            lightButton.isEnabled = Camera.Parameters.FLASH_MODE_TORCH in params.supportedFlashModes.orEmpty()
            val frameSize = size.width * size.height * 3 / 2
            repeat(2) { opened.addCallbackBuffer(ByteArray(frameSize)) }
            val token = ++generation
            opened.setPreviewCallbackWithBuffer { frame, device ->
                if (frame != null) {
                    val now = SystemClock.elapsedRealtime()
                    val valid = active && !finished && token == generation && now - lastFrame >= 240
                    val image = if (valid && decoding.compareAndSet(false, true)) {
                        lastFrame = now
                        frame.copyOf(size.width * size.height)
                    } else null
                    if (device == camera) device.addCallbackBuffer(frame)
                    if (image != null) worker.execute {
                        try {
                            val value = runCatching { QrDecoder.decode(image, size.width, size.height) }.getOrNull()
                            if (value != null) runOnUiThread {
                                if (active && !finished && token == generation) {
                                    finished = true
                                    setResult(RESULT_OK, Intent().putExtra(RESULT_TEXT, value))
                                    finish()
                                }
                            }
                        } finally { decoding.set(false) }
                    }
                }
            }
            opened.startPreview()
            if (params.focusMode == Camera.Parameters.FOCUS_MODE_AUTO) {
                texture.setOnClickListener { runCatching { camera?.autoFocus(null) } }
                runCatching { opened.autoFocus(null) }
            }
        } catch (_: Exception) {
            releaseCamera()
            hint.text = "카메라를 사용할 수 없어요. 이미지 선택이나 링크 붙여넣기를 사용하세요."
        }
    }

    private fun switchTorch() {
        val device = camera ?: return
        try {
            val params = device.parameters
            params.flashMode = if (torch) Camera.Parameters.FLASH_MODE_OFF else Camera.Parameters.FLASH_MODE_TORCH
            device.parameters = params
            torch = !torch
            lightButton.text = if (torch) "조명 끄기" else "조명"
        } catch (_: RuntimeException) { lightButton.isEnabled = false }
    }

    private fun releaseCamera() {
        generation++
        val device = camera
        camera = null
        if (device != null) {
            runCatching { device.setPreviewCallbackWithBuffer(null) }
            runCatching { device.stopPreview() }
            runCatching { device.release() }
        }
        torch = false
        lightButton.isEnabled = false
        lightButton.text = "조명"
    }

    private fun allowed() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    private fun dp(n: Int) = (resources.displayMetrics.density * n + .5f).toInt()

    private inner class ScanFrame : View(this) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            val half = minOf(width, height) * .33f
            val frame = RectF(width / 2f - half, height / 2f - half, width / 2f + half, height / 2f + half)
            paint.style = Paint.Style.FILL
            paint.color = 0x66000000
            canvas.drawRect(0f, 0f, width.toFloat(), frame.top, paint)
            canvas.drawRect(0f, frame.bottom, width.toFloat(), height.toFloat(), paint)
            canvas.drawRect(0f, frame.top, frame.left, frame.bottom, paint)
            canvas.drawRect(frame.right, frame.top, width.toFloat(), frame.bottom, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2).toFloat()
            paint.color = 0xFFBBF4DD.toInt()
            canvas.drawRoundRect(frame, dp(18).toFloat(), dp(18).toFloat(), paint)
        }
    }

    companion object {
        const val RESULT_TEXT = "kr.secretqr.prototype.DECODED_TEXT"
        private const val CAMERA_REQUEST = 41
    }
}
