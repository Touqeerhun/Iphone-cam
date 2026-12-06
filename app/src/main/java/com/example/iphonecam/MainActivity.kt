package com.example.iphonecam

import android.Manifest
import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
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
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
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
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

class MainActivity : ComponentActivity() {

    private val yellow = 0xFFFFD60A.toInt()
    private val maxZoom = 50f
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var root: FrameLayout
    private lateinit var previewView: PreviewView
    private lateinit var gridOverlay: GridOverlay
    private lateinit var focusBox: View
    private lateinit var zoomLabel: TextView
    private lateinit var zoomSeek: SeekBar
    private lateinit var countdownText: TextView
    private lateinit var shutter: ShutterView
    private lateinit var thumb: ImageView
    private lateinit var flashBtn: TextView
    private lateinit var timerBtn: TextView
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
    private var totalZoom = 1f
    private var lastUri: Uri? = null
    private var countToken = 0
    private var updatingSeek = false
    private var seeking = false
    private var zoomAnim: ValueAnimator? = null

    private val hideZoomUi = Runnable {
        zoomSeek.visibility = View.GONE
        zoomLabel.visibility = View.INVISIBLE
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

        // top bar
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setBackgroundColor(0x99000000.toInt())
        flashBtn = label("", 14f, true)
        timerBtn = label("", 14f, true)
        gridBtn = label("GRID", 14f, true)
        top.addView(flashBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(timerBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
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
        gridBtn.setOnClickListener {
            gridOverlay.visibility =
                if (gridOverlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            updateTopLabels()
        }

        // zoom label + slider
        zoomLabel = label("1.0x", 14f, true)
        zoomLabel.setTextColor(yellow)
        zoomLabel.visibility = View.INVISIBLE

        zoomSeek = SeekBar(this)
        zoomSeek.max = 1000
        zoomSeek.visibility = View.GONE
        zoomSeek.progressTintList = ColorStateList.valueOf(yellow)
        zoomSeek.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        zoomSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser && !updatingSeek) {
                    zoomAnim?.cancel()
                    setZoom(0.5f * 100f.pow(p / 1000f))
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                seeking = true
                handler.removeCallbacks(hideZoomUi)
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                seeking = false
                scheduleHide()
            }
        })

        // zoom chips
        val chipRow = LinearLayout(this)
        chipRow.orientation = LinearLayout.HORIZONTAL
        chipRow.gravity = Gravity.CENTER
        val defs = listOf(
            Pair(".5", 0.5f), Pair("1x", 1f), Pair("2", 2f),
            Pair("5", 5f), Pair("10", 10f), Pair("50", 50f)
        )
        for (d in defs) {
            val c = label(d.first, 13f, true)
            c.background = circleBg(0x66333333)
            c.setOnClickListener { animateZoom(d.second) }
            val lp = LinearLayout.LayoutParams(dp(42), dp(42))
            lp.setMargins(dp(5), dp(4), dp(5), dp(4))
            chipRow.addView(c, lp)
            chips.add(Pair(c, d.second))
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

        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.gravity = Gravity.CENTER_HORIZONTAL
        bottom.setBackgroundColor(0x99000000.toInt())
        bottom.setPadding(dp(16), dp(6), dp(16), dp(14))
        bottom.addView(zoomLabel)
        bottom.addView(zoomSeek, LinearLayout.LayoutParams(match, wrap))
        bottom.addView(chipRow)
        bottom.addView(modeRow)
        bottom.addView(shutterRow, LinearLayout.LayoutParams(match, wrap))
        root.addView(bottom, FrameLayout.LayoutParams(match, wrap, Gravity.BOTTOM))

        countdownText = label("", 96f, true)
        countdownText.visibility = View.GONE
        root.addView(countdownText, FrameLayout.LayoutParams(wrap, wrap, Gravity.CENTER))

        photoLabel.setTextColor(yellow)
        updateTopLabels()
        highlightChips()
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
            val preview = Preview.Builder().build()
            preview.setSurfaceProvider(previewView.surfaceProvider)
            if (!videoMode) {
                val ic = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setFlashMode(flashConst())
                    .build()
                imageCapture = ic
                videoCapture = null
                camera = p.bindToLifecycle(this, selector, preview, ic)
            } else {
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
            setZoom(totalZoom, false)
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

    private fun setZoom(z: Float, showUi: Boolean = true) {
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
        highlightChips()
        if (showUi) refreshZoomUi()
    }

    private fun refreshZoomUi() {
        zoomLabel.text = String.format(Locale.US, "%.1fx", totalZoom)
        zoomLabel.visibility = View.VISIBLE
        zoomSeek.visibility = View.VISIBLE
        updatingSeek = true
        val prog = (ln(totalZoom / 0.5f) / ln(100f) * 1000f).toInt().coerceIn(0, 1000)
        zoomSeek.progress = prog
        updatingSeek = false
        if (!seeking) scheduleHide()
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideZoomUi)
        handler.postDelayed(hideZoomUi, 2000)
    }

    private fun highlightChips() {
        var best = 0
        var bd = Float.MAX_VALUE
        for (i in chips.indices) {
            val d = abs(ln(totalZoom / chips[i].second))
            if (d < bd) {
                bd = d
                best = i
            }
        }
        for (i in chips.indices) {
            chips[i].first.setTextColor(if (i == best) yellow else Color.WHITE)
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

    // ---------- focus ----------

    private fun focusAt(x: Float, y: Float, rawX: Float, rawY: Float) {
        val cam = camera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
        val loc = IntArray(2)
        root.getLocationOnScreen(loc)
        focusBox.translationX = rawX - loc[0] - dp(36)
        focusBox.translationY = rawY - loc[1] - dp(36)
        focusBox.animate().cancel()
        focusBox.alpha = 1f
        focusBox.scaleX = 1.3f
        focusBox.scaleY = 1.3f
        focusBox.visibility = View.VISIBLE
        focusBox.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(200)
            .withEndAction {
                focusBox.animate().alpha(0f).setStartDelay(900).setDuration(300).start()
            }.start()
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
                is VideoRecordEvent.Start -> shutter.update(true, true)
                is VideoRecordEvent.Finalize -> {
                    recording = null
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
