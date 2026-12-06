package com.example.iphonecam

import android.Manifest
import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Rational
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : ComponentActivity() {

    private val yellow = 0xFFFFD60A.toInt()
    private val maxZoom = 50f
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var root: FrameLayout
    private lateinit var previewView: PreviewView
    private lateinit var gridOverlay: GridOverlay
    private lateinit var focusBox: View
    private lateinit var expView: ExposureView
    private lateinit var zoomDial: ZoomDialView
    private lateinit var bottomPanel: LinearLayout
    private lateinit var chipRow: LinearLayout
    private lateinit var countdownText: TextView
    private lateinit var recTimer: TextView
    private lateinit var shutter: ShutterView
    private lateinit var thumb: ImageView
    private lateinit var flashBtn: TextView
    private lateinit var timerBtn: TextView
    private lateinit var ratioBtn: TextView
    private lateinit var gridBtn: TextView
    private lateinit var photoLabel: TextView
    private lateinit var videoLabel: TextView
    private val chips = ArrayList<Pair<TextView, Float>>()

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var videoMode = false
    private var flashMode = 0
    private var timerSecs = 0
    private var aspectMode = 0
    private var totalZoom = 1f
    private var lastUri: Uri? = null
    private var countToken = 0
    private var dialTouching = false
    private var zoomAnim: ValueAnimator? = null

    private val hideDial = Runnable {
        if (!dialTouching) zoomDial.visibility = View.GONE
    }
    private val hideExposure = Runnable {
        expView.visibility = View.GONE
    }

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasCameraPermission()) {
            startCamera()
        } else {
            Toast.makeText(this, "Camera permission chahiye", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        buildUi()
        setContentView(root)
        if (hasCameraPermission()) {
            startCamera()
        } else {
            val perms = ArrayList<String>()
            perms.add(Manifest.permission.CAMERA)
            perms.add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT <= 28) perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            permLauncher.launch(perms.toTypedArray())
        }
    }

    override fun onStop() {
        super.onStop()
        recording?.stop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event == null || event.repeatCount == 0) onShutter()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---------- helpers ----------

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun label(text: String, sp: Float, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = sp
        t.setTextColor(Color.WHITE)
        t.gravity = Gravity.CENTER
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun circleBg(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        return g
    }

    private fun fmtZoom(v: Float) = v.toInt().toString() + "x"

    private fun fmtCur(z: Float) =
        if (z < 10f) String.format(Locale.US, "%.1fx", z)
        else String.format(Locale.US, "%.0fx", z)

    // ---------- UI ----------

    private fun buildUi() {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)

        previewView = PreviewView(this)
        previewView.scaleType = PreviewView.ScaleType.FIT_CENTER
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        root.addView(previewView, FrameLayout.LayoutParams(match, match))

        val scaleDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    zoomAnim?.cancel()
                    setZoom(totalZoom * detector.scaleFactor)
                    return true
                }
            }
        )
        val tapDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    focusAt(e.x, e.y, e.rawX, e.rawY)
                    return true
                }
            }
        )
        previewView.setOnTouchListener { _, ev ->
            scaleDetector.onTouchEvent(ev)
            tapDetector.onTouchEvent(ev)
            true
        }

        gridOverlay = GridOverlay(this)
        gridOverlay.visibility = View.GONE
        root.addView(gridOverlay, FrameLayout.LayoutParams(match, match))

        focusBox = View(this)
        val fb = GradientDrawable()
        fb.setStroke(dp(2), yellow)
        fb.setColor(Color.TRANSPARENT)
        focusBox.background = fb
        focusBox.visibility = View.GONE
        root.addView(focusBox, FrameLayout.LayoutParams(dp(72), dp(72)))

        expView = ExposureView(this)
        expView.visibility = View.GONE
        expView.onChange = { f -> onExposureFrac(f) }
        expView.onTouching = { t ->
            handler.removeCallbacks(hideExposure)
            if (!t) handler.postDelayed(hideExposure, 3000)
        }
        root.addView(expView, FrameLayout.LayoutParams(dp(40), dp(150)))

        // top bar
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setBackgroundColor(0x99000000.toInt())
        flashBtn = label("", 14f, true)
        timerBtn = label("", 14f, true)
        ratioBtn = label("", 14f, true)
        gridBtn = label("GRID", 14f, true)
        top.addView(flashBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(timerBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(ratioBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(gridBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(top, FrameLayout.LayoutParams(match, wrap, Gravity.TOP))

        flashBtn.setOnClickListener {
            flashMode = (flashMode + 1) % 3
            imageCapture?.flashMode = flashConst()
            camera?.cameraControl?.enableTorch(videoMode && flashMode == 2)
            updateTopLabels()
        }
        timerBtn.setOnClickListener {
            timerSecs = when (timerSecs) {
                0 -> 3
                3 -> 10
                else -> 0
            }
            updateTopLabels()
        }
        ratioBtn.setOnClickListener {
            if (videoMode || recording != null) return@setOnClickListener
            aspectMode = (aspectMode + 1) % 3
            updateTopLabels()
            bindCamera()
        }
        gridBtn.setOnClickListener {
            gridOverlay.visibility =
                if (gridOverlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            updateTopLabels()
        }

        // recording timer
        recTimer = label("● 00:00", 14f, true)
        recTimer.setBackgroundColor(0xCCFF3B30.toInt())
        recTimer.setPadding(dp(12), dp(4), dp(12), dp(4))
        recTimer.visibility = View.GONE
        val rtLp = FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        rtLp.topMargin = dp(60)
        root.addView(recTimer, rtLp)

        // zoom chips (1x, 3x, 5x)
        chipRow = LinearLayout(this)
        chipRow.orientation = LinearLayout.HORIZONTAL
        chipRow.gravity = Gravity.CENTER
        for (v in listOf(1f, 3f, 5f)) {
            val c = label(fmtZoom(v), 12f, true)
            c.background = circleBg(0x66333333)
            c.setOnTouchListener(chipTouch(v))
            val lp = LinearLayout.LayoutParams(dp(46), dp(46))
            lp.setMargins(dp(8), dp(4), dp(8), dp(4))
            chipRow.addView(c, lp)
            chips.add(Pair(c, v))
        }

        // mode row
        val modeRow = LinearLayout(this)
        modeRow.orientation = LinearLayout.HORIZONTAL
        modeRow.gravity = Gravity.CENTER
        photoLabel = label("PHOTO", 13f, true)
        videoLabel = label("VIDEO", 13f, true)
        photoLabel.setPadding(dp(18), dp(8), dp(18), dp(8))
        videoLabel.setPadding(dp(18), dp(8), dp(18), dp(8))
        photoLabel.setOnClickListener { setMode(false) }
        videoLabel.setOnClickListener { setMode(true) }
        modeRow.addView(photoLabel)
        modeRow.addView(videoLabel)

        // shutter row
        val shutterRow = LinearLayout(this)
        shutterRow.orientation = LinearLayout.HORIZONTAL
        shutterRow.gravity = Gravity.CENTER_VERTICAL

        val leftBox = FrameLayout(this)
        thumb = ImageView(this)
        thumb.scaleType = ImageView.ScaleType.CENTER_CROP
        val tbg = GradientDrawable()
        tbg.cornerRadius = dp(10).toFloat()
        tbg.setColor(0xFF222222.toInt())
        thumb.background = tbg
        thumb.outlineProvider = ViewOutlineProvider.BACKGROUND
        thumb.clipToOutline = true
        thumb.setOnClickListener { openGallery() }
        leftBox.addView(
            thumb,
            FrameLayout.LayoutParams(dp(52), dp(52), Gravity.START or Gravity.CENTER_VERTICAL)
        )

        shutter = ShutterView(this)
        shutter.setOnClickListener { onShutter() }

        val rightBox = FrameLayout(this)
        val flip = label("↻", 24f)
        flip.background = circleBg(0x66333333)
        flip.setOnClickListener { flipCamera() }
        rightBox.addView(
            flip,
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END or Gravity.CENTER_VERTICAL)
        )

        shutterRow.addView(leftBox, LinearLayout.LayoutParams(0, dp(84), 1f))
        shutterRow.addView(shutter, LinearLayout.LayoutParams(dp(78), dp(78)))
        shutterRow.addView(rightBox, LinearLayout.LayoutParams(0, dp(84), 1f))

        bottomPanel = LinearLayout(this)
        bottomPanel.orientation = LinearLayout.VERTICAL
        bottomPanel.gravity = Gravity.CENTER_HORIZONTAL
        bottomPanel.setBackgroundColor(0x99000000.toInt())
        bottomPanel.setPadding(dp(16), dp(6), dp(16), dp(14))
        bottomPanel.addView(chipRow)
        bottomPanel.addView(modeRow)
        bottomPanel.addView(shutterRow, LinearLayout.LayoutParams(match, wrap))
        root.addView(bottomPanel, FrameLayout.LayoutParams(match, wrap, Gravity.BOTTOM))

        // iPhone-style zoom dial (hold a zoom button to open)
        zoomDial = ZoomDialView(this)
        zoomDial.visibility = View.GONE
        zoomDial.onDrag = { dx -> dialDrag(dx) }
        zoomDial.onTouching = { t ->
            dialTouching = t
            handler.removeCallbacks(hideDial)
            if (!t) scheduleHideDial()
        }
        root.addView(zoomDial, FrameLayout.LayoutParams(match, dp(100), Gravity.BOTTOM))
        bottomPanel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionDial() }

        countdownText = label("", 96f, true)
        countdownText.visibility = View.GONE
        root.addView(countdownText, FrameLayout.LayoutParams(wrap, wrap, Gravity.CENTER))

        photoLabel.setTextColor(yellow)
        updateTopLabels()
        updateChips()
    }

    private fun positionDial() {
        val lp = zoomDial.layoutParams as FrameLayout.LayoutParams
        val m = bottomPanel.height - chipRow.bottom
        if (lp.bottomMargin != m) {
            lp.bottomMargin = m
            zoomDial.layoutParams = lp
        }
    }

    private fun updateTopLabels() {
        flashBtn.text = when (flashMode) {
            1 -> "⚡ AUTO"
            2 -> "⚡ ON"
            else -> "⚡ OFF"
        }
        flashBtn.setTextColor(if (flashMode == 0) Color.WHITE else yellow)
        timerBtn.text = if (timerSecs == 0) "⏱ OFF" else "⏱ ${timerSecs}s"
        timerBtn.setTextColor(if (timerSecs == 0) Color.WHITE else yellow)
        ratioBtn.text = if (videoMode) "16:9" else when (aspectMode) {
            1 -> "16:9"
            2 -> "1:1"
            else -> "4:3"
        }
        ratioBtn.alpha = if (videoMode) 0.4f else 1f
        ratioBtn.setTextColor(if (!videoMode && aspectMode != 0) yellow else Color.WHITE)
        gridBtn.setTextColor(if (gridOverlay.visibility == View.VISIBLE) yellow else Color.WHITE)
    }

    private fun flashConst() = when (flashMode) {
        1 -> ImageCapture.FLASH_MODE_AUTO
        2 -> ImageCapture.FLASH_MODE_ON
        else -> ImageCapture.FLASH_MODE_OFF
    }

    private fun setMode(video: Boolean) {
        if (recording != null || video == videoMode) return
        videoMode = video
        photoLabel.setTextColor(if (video) Color.WHITE else yellow)
        videoLabel.setTextColor(if (video) yellow else Color.WHITE)
        shutter.update(video, false)
        updateTopLabels()
        bindCamera()
    }

    // ---------- camera ----------

    private fun startCamera() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            provider = f.get()
            bindCamera()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera(): Boolean {
        val p = provider ?: return false
        return try {
            p.unbindAll()
            val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
            val rot = previewView.display?.rotation ?: Surface.ROTATION_0
            if (!videoMode) {
                val ar = if (aspectMode == 1) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3
                val preview = Preview.Builder().setTargetAspectRatio(ar).build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                val ic = ImageCapture.Builder()
                    .setTargetAspectRatio(ar)
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setFlashMode(flashConst())
                    .build()
                val ratio = when (aspectMode) {
                    1 -> Rational(9, 16)
                    2 -> Rational(1, 1)
                    else -> Rational(3, 4)
                }
                val group = UseCaseGroup.Builder()
                    .setViewPort(ViewPort.Builder(ratio, rot).build())
                    .addUseCase(preview)
                    .addUseCase(ic)
                    .build()
                imageCapture = ic
                videoCapture = null
                camera = p.bindToLifecycle(this, selector, group)
            } else {
                val preview = Preview.Builder()
                    .setTargetAspectRatio(AspectRatio.RATIO_16_9)
                    .build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            Quality.FHD,
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                        )
                    )
                    .build()
                val vc = VideoCapture.withOutput(recorder)
                videoCapture = vc
                imageCapture = null
                camera = p.bindToLifecycle(this, selector, preview, vc)
            }
            camera?.cameraControl?.enableTorch(videoMode && flashMode == 2)
            expView.visibility = View.GONE
            setZoom(totalZoom)
            true
        } catch (e: Exception) {
            toast("Camera start nahi hua")
            false
        }
    }

    private fun flipCamera() {
        if (recording != null) return
        val old = lensFacing
        lensFacing = if (old == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        totalZoom = 1f
        previewView.scaleX = 1f
        previewView.scaleY = 1f
        if (!bindCamera()) {
            lensFacing = old
            bindCamera()
        }
    }

    // ---------- zoom ----------

    private fun setZoom(z: Float) {
        val zs = camera?.cameraInfo?.zoomState?.value
        val hwMin = zs?.minZoomRatio ?: 1f
        val hwMax = zs?.maxZoomRatio ?: 1f
        val upper = if (videoMode) hwMax else maxZoom
        val lower = min(hwMin, 1f)
        totalZoom = z.coerceIn(lower, maxOf(upper, lower))
        val hw = totalZoom.coerceIn(hwMin, hwMax)
        camera?.cameraControl?.setZoomRatio(hw)
        val extra = totalZoom / hw
        previewView.scaleX = extra
        previewView.scaleY = extra
        zoomDial.zoom = totalZoom
        updateChips()
    }

    private fun updateChips() {
        var best = 0
        var bd = Float.MAX_VALUE
        for (i in chips.indices) {
            val dd = abs(ln(totalZoom / chips[i].second))
            if (dd < bd) {
                bd = dd
                best = i
            }
        }
        for (i in chips.indices) {
            val tv = chips[i].first
            val v = chips[i].second
            if (i == best) {
                tv.setTextColor(yellow)
                tv.text = if (abs(totalZoom - v) / v < 0.02f) fmtZoom(v) else fmtCur(totalZoom)
            } else {
                tv.setTextColor(Color.WHITE)
                tv.text = fmtZoom(v)
            }
        }
    }

    private fun animateZoom(target: Float) {
        zoomAnim?.cancel()
        val a = ValueAnimator.ofFloat(totalZoom, target)
        a.duration = 300
        a.addUpdateListener { setZoom(it.animatedValue as Float) }
        zoomAnim = a
        a.start()
    }

    private fun dialDrag(dx: Float) {
        zoomAnim?.cancel()
        setZoom(totalZoom * exp(-dx / zoomDial.pxPerLog()))
    }

    private fun showDial() {
        handler.removeCallbacks(hideDial)
        zoomDial.zoom = totalZoom
        zoomDial.visibility = View.VISIBLE
        zoomDial.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun scheduleHideDial() {
        handler.removeCallbacks(hideDial)
        handler.postDelayed(hideDial, 2500)
    }

    private fun chipTouch(value: Float): View.OnTouchListener {
        return object : View.OnTouchListener {
            var lastX = 0f
            var held = false
            val longRun = Runnable {
                held = true
                showDial()
            }

            override fun onTouch(v: View, ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        lastX = ev.rawX
                        held = false
                        handler.postDelayed(longRun, 350)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (held) {
                            dialDrag(ev.rawX - lastX)
                            lastX = ev.rawX
                        } else if (abs(ev.rawX - lastX) > dp(12)) {
                            handler.removeCallbacks(longRun)
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        handler.removeCallbacks(longRun)
                        if (held) scheduleHideDial() else animateZoom(value)
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        handler.removeCallbacks(longRun)
                        if (held) scheduleHideDial()
                    }
                }
                return true
            }
        }
    }

    // ---------- focus + exposure ----------

    private fun focusAt(x: Float, y: Float, rawX: Float, rawY: Float) {
        val cam = camera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
        val loc = IntArray(2)
        root.getLocationOnScreen(loc)
        val bx = rawX - loc[0]
        val by = rawY - loc[1]
        focusBox.translationX = bx - dp(36)
        focusBox.translationY = by - dp(36)
        focusBox.animate().cancel()
        focusBox.alpha = 1f
        focusBox.scaleX = 1.3f
        focusBox.scaleY = 1.3f
        focusBox.visibility = View.VISIBLE
        focusBox.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(200)
            .withEndAction {
                focusBox.animate().alpha(0f).setStartDelay(900).setDuration(300).start()
            }.start()

        val es = cam.cameraInfo.exposureState
        if (es.isExposureCompensationSupported) {
            val r = es.exposureCompensationRange
            if (r.upper > r.lower) {
                cam.cameraControl.setExposureCompensationIndex(0)
                expView.frac = (0 - r.lower).toFloat() / (r.upper - r.lower).toFloat()
                val ew = dp(40)
                val eh = dp(150)
                var ex = bx + dp(36) + dp(8)
                if (ex + ew > root.width) ex = bx - dp(36) - dp(8) - ew
                expView.translationX = ex
                expView.translationY = (by - eh / 2f).coerceIn(0f, (root.height - eh).toFloat())
                expView.visibility = View.VISIBLE
                handler.removeCallbacks(hideExposure)
                handler.postDelayed(hideExposure, 3500)
            }
        }
    }

    private fun onExposureFrac(f: Float) {
        val cam = camera ?: return
        val r = cam.cameraInfo.exposureState.exposureCompensationRange
        val idx = (r.lower + f * (r.upper - r.lower)).roundToInt()
        cam.cameraControl.setExposureCompensationIndex(idx)
    }

    // ---------- shutter / photo / video ----------

    private fun onShutter() {
        shutter.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        if (videoMode) {
            toggleRecording()
            return
        }
        if (countdownText.visibility == View.VISIBLE) {
            countToken++
            countdownText.visibility = View.GONE
            return
        }
        if (timerSecs > 0) {
            countToken++
            countdown(timerSecs, countToken)
        } else {
            takePhoto()
        }
    }

    private fun countdown(n: Int, token: Int) {
        if (token != countToken) return
        if (n <= 0) {
            countdownText.visibility = View.GONE
            takePhoto()
            return
        }
        countdownText.text = n.toString()
        countdownText.visibility = View.VISIBLE
        handler.postDelayed({ countdown(n - 1, token) }, 1000)
    }

    private fun stamp() =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())

    private fun takePhoto() {
        val ic = imageCapture ?: return
        val cv = ContentValues()
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_" + stamp())
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= 29) {
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/IPhoneCam")
        }
        val opts = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv
        ).build()
        val extra = previewView.scaleX
        ic.takePicture(
            opts,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                    val uri = r.savedUri ?: return
                    lastUri = uri
                    Thread {
                        if (extra > 1.01f) cropSaved(uri, extra)
                        runOnUiThread { showThumb(uri) }
                    }.start()
                }

                override fun onError(exception: ImageCaptureException) {
                    toast("Photo save nahi hui")
                }
            }
        )
    }

    private fun cropSaved(uri: Uri, extra: Float) {
        try {
            var orient = ExifInterface.ORIENTATION_NORMAL
            contentResolver.openInputStream(uri)?.use {
                orient = ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            }
            val pfd = contentResolver.openFileDescriptor(uri, "r") ?: return
            val dec = BitmapRegionDecoder.newInstance(pfd.fileDescriptor, false) ?: return
            val w = dec.width
            val h = dec.height
            val cw = (w / extra).toInt().coerceAtLeast(16)
            val ch = (h / extra).toInt().coerceAtLeast(16)
            val l = (w - cw) / 2
            val t = (h - ch) / 2
            val region = dec.decodeRegion(Rect(l, t, l + cw, t + ch), null)
            dec.recycle()
            pfd.close()
            if (region == null) return
            val deg = when (orient) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            val out = if (deg != 0f) {
                val m = Matrix()
                m.postRotate(deg)
                Bitmap.createBitmap(region, 0, 0, region.width, region.height, m, true)
            } else {
                region
            }
            contentResolver.openOutputStream(uri, "wt")?.use {
                out.compress(Bitmap.CompressFormat.JPEG, 95, it)
            }
        } catch (e: Exception) {
            // original photo already saved, so ignore
        }
    }

    private fun showThumb(uri: Uri) {
        try {
            val o = BitmapFactory.Options()
            o.inSampleSize = 8
            val bmp = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, o)
            }
            if (bmp != null) thumb.setImageBitmap(bmp)
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun openGallery() {
        val u = lastUri
        if (u == null) {
            toast("Abhi koi photo nahi hai")
            return
        }
        try {
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(u, contentResolver.getType(u))
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            toast("Gallery nahi khuli")
        }
    }

    private fun toggleRecording() {
        val vc = videoCapture ?: return
        val cur = recording
        if (cur != null) {
            cur.stop()
            return
        }
        val cv = ContentValues()
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, "VID_" + stamp())
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= 29) {
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/IPhoneCam")
        }
        val out = MediaStoreOutputOptions.Builder(
            contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(cv).build()
        var pending = vc.output.prepareRecording(this, out)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            pending = pending.withAudioEnabled()
        }
        recording = pending.start(ContextCompat.getMainExecutor(this)) { ev ->
            when (ev) {
                is VideoRecordEvent.Start -> {
                    shutter.update(true, true)
                    recTimer.text = "● 00:00"
                    recTimer.visibility = View.VISIBLE
                }
                is VideoRecordEvent.Status -> {
                    val s = (ev.recordingStats.recordedDurationNanos / 1_000_000_000L).toInt()
                    recTimer.text = String.format(Locale.US, "● %02d:%02d", s / 60, s % 60)
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    recTimer.visibility = View.GONE
                    shutter.update(true, false)
                    if (ev.hasError()) {
                        toast("Video save nahi hui")
                    } else {
                        lastUri = ev.outputResults.outputUri
                    }
                }
                else -> {}
            }
        }
    }
}

class GridOverlay(context: Context) : View(context) {
    private val p = Paint()

    init {
        p.color = 0x66FFFFFF
        p.strokeWidth = 2f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        for (i in 1..2) {
            canvas.drawLine(w * i / 3f, 0f, w * i / 3f, h, p)
            canvas.drawLine(0f, h * i / 3f, w, h * i / 3f, p)
        }
    }
}

class ShutterView(context: Context) : View(context) {
    private var video = false
    private var rec = false
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        ring.style = Paint.Style.STROKE
        ring.color = Color.WHITE
    }

    fun update(video: Boolean, rec: Boolean) {
        this.video = video
        this.rec = rec
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        ring.strokeWidth = r * 0.08f
        canvas.drawCircle(cx, cy, r - ring.strokeWidth / 2f, ring)
        fill.color = if (video) Color.rgb(255, 59, 48) else Color.WHITE
        if (rec) {
            val s = r * 0.38f
            canvas.drawRoundRect(cx - s, cy - s, cx + s, cy + s, r * 0.1f, r * 0.1f, fill)
        } else {
            canvas.drawCircle(cx, cy, r * 0.78f, fill)
        }
    }
}

class ZoomDialView(context: Context) : View(context) {
    var zoom = 1f
        set(v) {
            field = v
            invalidate()
        }
    var onDrag: ((Float) -> Unit)? = null
    var onTouching: ((Boolean) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val bgP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tickP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val valP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ticks = floatArrayOf(
        0.5f, 0.6f, 0.7f, 0.8f, 0.9f, 1f, 1.2f, 1.4f, 1.6f, 1.8f, 2f, 2.5f, 3f, 3.5f,
        4f, 4.5f, 5f, 6f, 7f, 8f, 9f, 10f, 12f, 15f, 20f, 25f, 30f, 40f, 50f
    )
    private val labeled = floatArrayOf(0.5f, 1f, 2f, 3f, 5f, 10f, 20f, 50f)
    private var lastX = 0f

    init {
        bgP.color = 0xB3202020.toInt()
        tickP.strokeWidth = 1.5f * d
        tickP.strokeCap = Paint.Cap.ROUND
        textP.textAlign = Paint.Align.CENTER
        textP.textSize = 12f * d
        textP.color = Color.WHITE
        textP.typeface = Typeface.DEFAULT_BOLD
        valP.textAlign = Paint.Align.CENTER
        valP.textSize = 16f * d
        valP.color = 0xFFFFD60A.toInt()
        valP.typeface = Typeface.DEFAULT_BOLD
    }

    fun pxPerLog(): Float = if (width > 0) width / 3.2f else 300f

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val r = w * 1.1f
        val cx = w / 2f
        val topY = 44f * d
        val cy = topY + r
        canvas.drawCircle(cx, cy, r + 30f * d, bgP)
        val ppl = pxPerLog()
        for (v in ticks) {
            val th = ln(v / zoom) * ppl / r
            if (abs(th) > 0.62f) continue
            val px = cx + r * sin(th)
            val py = cy - r * cos(th)
            val major = labeled.any { it == v }
            canvas.save()
            canvas.rotate(Math.toDegrees(th.toDouble()).toFloat(), px, py)
            tickP.color = if (major) Color.WHITE else 0x99FFFFFF.toInt()
            canvas.drawLine(px, py, px, py + (if (major) 12f else 6f) * d, tickP)
            if (major) {
                val t = if (v < 1f) ".5" else v.toInt().toString()
                canvas.drawText(t, px, py - 6f * d, textP)
            }
            canvas.restore()
        }
        tickP.color = valP.color
        canvas.drawLine(cx, topY - 6f * d, cx, topY + 18f * d, tickP)
        canvas.drawText(String.format(Locale.US, "%.1fx", zoom), cx, topY + 42f * d, valP)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.rawX
                onTouching?.invoke(true)
            }
            MotionEvent.ACTION_MOVE -> {
                onDrag?.invoke(e.rawX - lastX)
                lastX = e.rawX
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                onTouching?.invoke(false)
            }
        }
        return true
    }
}

class ExposureView(context: Context) : View(context) {
    var frac = 0.5f
        set(v) {
            field = v.coerceIn(0f, 1f)
            invalidate()
        }
    var onChange: ((Float) -> Unit)? = null
    var onTouching: ((Boolean) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        p.color = 0xFFFFD60A.toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.5f * d
        p.strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val pad = 14f * d
        val ky = pad + (1f - frac) * (height - 2f * pad)
        canvas.drawLine(cx, 0f, cx, ky - 15f * d, p)
        canvas.drawLine(cx, ky + 15f * d, cx, height.toFloat(), p)
        canvas.drawCircle(cx, ky, 6f * d, p)
        for (i in 0 until 8) {
            val a = (i * Math.PI / 4.0).toFloat()
            val c = cos(a)
            val s = sin(a)
            canvas.drawLine(
                cx + c * 9f * d, ky + s * 9f * d,
                cx + c * 12f * d, ky + s * 12f * d, p
            )
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val pad = 14f * d
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) onTouching?.invoke(true)
                val f = 1f - ((e.y - pad) / (height - 2f * pad)).coerceIn(0f, 1f)
                frac = f
                onChange?.invoke(f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                onTouching?.invoke(false)
            }
        }
        return true
    }
}
