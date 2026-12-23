package com.mydialer.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** Draws a dark screen with a clear frame and four white corners. */
class CornerFrameView(ctx: android.content.Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = ctx.resources.displayMetrics.density

    fun frame(): RectF {
        val w = width.toFloat()
        val h = height.toFloat()
        return RectF(w * 0.06f, h * 0.30f, w * 0.94f, h * 0.54f)
    }

    override fun onDraw(canvas: Canvas) {
        val r = frame()
        val w = width.toFloat()
        val h = height.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = 0x99000000.toInt()
        canvas.drawRect(0f, 0f, w, r.top, paint)
        canvas.drawRect(0f, r.bottom, w, h, paint)
        canvas.drawRect(0f, r.top, r.left, r.bottom, paint)
        canvas.drawRect(r.right, r.top, w, r.bottom, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f * d
        paint.color = 0xFFFFFFFF.toInt()
        val len = 30f * d
        canvas.drawLine(r.left, r.top, r.left + len, r.top, paint)
        canvas.drawLine(r.left, r.top, r.left, r.top + len, paint)
        canvas.drawLine(r.right, r.top, r.right - len, r.top, paint)
        canvas.drawLine(r.right, r.top, r.right, r.top + len, paint)
        canvas.drawLine(r.left, r.bottom, r.left + len, r.bottom, paint)
        canvas.drawLine(r.left, r.bottom, r.left, r.bottom - len, paint)
        canvas.drawLine(r.right, r.bottom, r.right - len, r.bottom, paint)
        canvas.drawLine(r.right, r.bottom, r.right, r.bottom - len, paint)
    }
}

/** Point the camera at the scratched PIN. The digits are read on the phone and sent back. */
class ScanCardActivity : Activity(), TextureView.SurfaceTextureListener {

    private lateinit var texture: TextureView
    private lateinit var overlay: CornerFrameView
    private lateinit var hint: TextView
    private lateinit var live: TextView
    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var bg: Handler? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var builder: CaptureRequest.Builder? = null
    private var previewSize = Size(1280, 720)
    private var torch = false
    private var busy = false
    private var lastPin = ""
    private var seen = 0
    private var finished = false

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val loop = object : Runnable {
        override fun run() {
            scanOnce()
            main.postDelayed(this, 700)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this)
        root.setBackgroundColor(0xFF000000.toInt())

        texture = TextureView(this)
        texture.surfaceTextureListener = this
        root.addView(texture, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))

        overlay = CornerFrameView(this)
        root.addView(overlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        hint = Util.text(this, "Put the scratched PIN inside the frame", 16f, 0xFFFFFFFF.toInt(), true)
        hint.gravity = Gravity.CENTER
        val hlp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        hlp.topMargin = Util.dp(this, 60)
        root.addView(hint, hlp)

        live = Util.text(this, "", 20f, 0xFFFFFFFF.toInt(), true)
        live.gravity = Gravity.CENTER
        val llp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL)
        llp.topMargin = Util.dp(this, 170)
        root.addView(live, llp)

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER
        val torchBtn = Util.text(this, "Light", 15f, 0xFFFFFFFF.toInt(), true)
        torchBtn.gravity = Gravity.CENTER
        torchBtn.setPadding(Util.dp(this, 22), Util.dp(this, 12), Util.dp(this, 22), Util.dp(this, 12))
        torchBtn.background = Util.roundBg(this, 0x55FFFFFF, 24)
        torchBtn.setOnClickListener { toggleTorch() }
        val cancel = Util.text(this, "Type it myself", 15f, 0xFFFFFFFF.toInt(), true)
        cancel.gravity = Gravity.CENTER
        cancel.setPadding(Util.dp(this, 22), Util.dp(this, 12), Util.dp(this, 22), Util.dp(this, 12))
        cancel.background = Util.roundBg(this, 0x55FFFFFF, 24)
        cancel.setOnClickListener { finish() }
        val blp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        blp.setMargins(Util.dp(this, 8), 0, Util.dp(this, 8), 0)
        bar.addView(torchBtn, blp)
        bar.addView(cancel, blp)
        val barLp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        barLp.bottomMargin = Util.dp(this, 60)
        root.addView(bar, barLp)

        setContentView(root)

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 7)
        }
    }

    override fun onResume() {
        super.onResume()
        val t = HandlerThread("camera")
        t.start()
        thread = t
        bg = Handler(t.looper)
        if (texture.isAvailable) tryOpen()
    }

    override fun onPause() {
        main.removeCallbacks(loop)
        closeCamera()
        thread?.quitSafely()
        thread = null
        bg = null
        super.onPause()
    }

    override fun onDestroy() {
        recognizer.close()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (texture.isAvailable) tryOpen()
            } else {
                Toast.makeText(this, "Allow the Camera permission to scan, or type the PIN yourself.", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    // ---------- Camera ----------

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        tryOpen()
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}

    @SuppressLint("MissingPermission")
    private fun tryOpen() {
        if (camera != null || bg == null) return
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        try {
            val mgr = getSystemService(CameraManager::class.java)
            var id: String? = null
            for (cid in mgr.cameraIdList) {
                val ch = mgr.getCameraCharacteristics(cid)
                if (ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
                    id = cid
                    break
                }
            }
            if (id == null) id = mgr.cameraIdList.firstOrNull()
            if (id == null) {
                Toast.makeText(this, "No camera found", Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            val map = mgr.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(SurfaceTexture::class.java)
            if (sizes != null && sizes.isNotEmpty()) {
                var best: Size? = null
                for (s in sizes) {
                    if (s.width <= 1920 && s.height <= 1080 && s.width * 9 == s.height * 16) {
                        if (best == null || s.width * s.height > best.width * best.height) best = s
                    }
                }
                if (best == null) {
                    for (s in sizes) {
                        if (s.width <= 1920 && (best == null || s.width * s.height > best.width * best.height)) best = s
                    }
                }
                if (best != null) previewSize = best
            }
            // The phone is held upright, so the picture is turned: width and height swap.
            val vw = resources.displayMetrics.widthPixels
            val vh = vw * previewSize.width / previewSize.height
            texture.layoutParams = FrameLayout.LayoutParams(vw, vh, Gravity.CENTER)

            mgr.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    camera = device
                    startPreview()
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    camera = null
                }

                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    camera = null
                    runOnUiThread { Toast.makeText(this@ScanCardActivity, "The camera could not start", Toast.LENGTH_SHORT).show() }
                }
            }, bg)
        } catch (e: Exception) {
            Toast.makeText(this, "The camera could not start", Toast.LENGTH_SHORT).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun startPreview() {
        val device = camera ?: return
        val st = texture.surfaceTexture ?: return
        try {
            st.setDefaultBufferSize(previewSize.width, previewSize.height)
            val surface = Surface(st)
            val b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            b.addTarget(surface)
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            b.set(CaptureRequest.FLASH_MODE, if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
            builder = b
            device.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    session = s
                    try {
                        s.setRepeatingRequest(b.build(), null, bg)
                    } catch (e: Exception) {
                        // preview stopped
                    }
                    main.post {
                        main.removeCallbacks(loop)
                        main.postDelayed(loop, 900)
                    }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    runOnUiThread { Toast.makeText(this@ScanCardActivity, "The camera could not start", Toast.LENGTH_SHORT).show() }
                }
            }, bg)
        } catch (e: Exception) {
            // camera closed meanwhile
        }
    }

    private fun closeCamera() {
        try {
            session?.close()
        } catch (e: Exception) {
            // ignore
        }
        session = null
        try {
            camera?.close()
        } catch (e: Exception) {
            // ignore
        }
        camera = null
    }

    private fun toggleTorch() {
        torch = !torch
        val b = builder ?: return
        val s = session ?: return
        try {
            b.set(CaptureRequest.FLASH_MODE, if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
            s.setRepeatingRequest(b.build(), null, bg)
        } catch (e: Exception) {
            torch = false
        }
    }

    // ---------- Reading the digits ----------

    private fun scanOnce() {
        if (busy || finished || !texture.isAvailable) return
        val bw = previewSize.height
        val bh = previewSize.width
        val full = texture.getBitmap(bw, bh) ?: return
        val fr = overlay.frame()
        val tw = texture.width.toFloat()
        val th = texture.height.toFloat()
        if (tw <= 0f || th <= 0f) return
        var x = ((fr.left - texture.left) / tw * bw).toInt()
        var y = ((fr.top - texture.top) / th * bh).toInt()
        var w = (fr.width() / tw * bw).toInt()
        var h = (fr.height() / th * bh).toInt()
        x = x.coerceIn(0, bw - 2)
        y = y.coerceIn(0, bh - 2)
        w = w.coerceIn(1, bw - x)
        h = h.coerceIn(1, bh - y)
        val crop: Bitmap = try {
            Bitmap.createBitmap(full, x, y, w, h)
        } catch (e: Exception) {
            return
        }
        busy = true
        recognizer.process(InputImage.fromBitmap(crop, 0))
            .addOnSuccessListener { result ->
                handleText(result.text)
                busy = false
            }
            .addOnFailureListener {
                busy = false
            }
    }

    private fun handleText(text: String) {
        val pins = extractPins(text)
        if (pins.isEmpty()) {
            live.text = ""
            seen = 0
            lastPin = ""
            return
        }
        val best = pins[0]
        live.text = group(best)
        if (best == lastPin) seen++ else {
            lastPin = best
            seen = 1
        }
        if (seen >= 2 && !finished) {
            finished = true
            window.decorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            val data = Intent()
            data.putExtra("pin", best)
            setResult(RESULT_OK, data)
            finish()
        }
    }

    private fun group(digits: String): String = digits.chunked(4).joinToString(" ")

    /** Finds long numbers in the text. A 16-digit number is the most likely PIN. */
    private fun extractPins(text: String): List<String> {
        val flat = text.replace('\n', ' ')
        val found = ArrayList<String>()
        val regex = Regex("[0-9OolI][0-9OolI \\-]{10,28}[0-9OolI]")
        for (m in regex.findAll(flat)) {
            val raw = m.value
            val digits = StringBuilder()
            var real = 0
            for (ch in raw) {
                when {
                    ch.isDigit() -> {
                        digits.append(ch)
                        real++
                    }
                    ch == 'O' || ch == 'o' -> digits.append('0')
                    ch == 'l' || ch == 'I' -> digits.append('1')
                }
            }
            if (real >= 10 && digits.length in 12..17) found.add(digits.toString())
        }
        val order = listOf(16, 15, 14, 17, 13, 12)
        return found.sortedBy { order.indexOf(it.length) }
    }
}
