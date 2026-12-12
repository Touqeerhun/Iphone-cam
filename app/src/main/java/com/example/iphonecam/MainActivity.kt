package com.example.iphonecam

import android.Manifest
import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaActionSound
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.Rational
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.OrientationEventListener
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
import androidx.activity.result.IntentSenderRequest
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
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter

class MediaItem(val uri: Uri, val video: Boolean)

class MainActivity : ComponentActivity() {

    private val yellow = 0xFFFFD60A.toInt()
    private val maxZoom = 50f
    private val handler = Handler(Looper.getMainLooper())
    private val sound = MediaActionSound()
    private val ioExec = Executors.newSingleThreadExecutor()
    private val aiExec = Executors.newSingleThreadExecutor()
    private val dialTicks = floatArrayOf(
        0.5f, 0.6f, 0.7f, 0.8f, 0.9f, 1f, 1.2f, 1.4f, 1.6f, 1.8f, 2f, 2.5f, 3f, 3.5f,
        4f, 4.5f, 5f, 6f, 7f, 8f, 9f, 10f, 12f, 15f, 20f, 25f, 30f, 40f, 50f
    )

    private lateinit var root: FrameLayout
    private lateinit var previewFrame: FrameLayout
    private lateinit var previewView: PreviewView
    private lateinit var gridOverlay: GridOverlay
    private lateinit var focusBox: View
    private lateinit var expView: ExposureView
    private lateinit var zoomDial: ZoomDialView
    private lateinit var bottomPanel: LinearLayout
    private lateinit var chipRow: LinearLayout
    private lateinit var countdownText: TextView
    private lateinit var recTimer: TextView
    private lateinit var lockLabel: TextView
    private lateinit var flashOverlay: View
    private lateinit var shutter: ShutterView
    private lateinit var thumb: ImageView
    private lateinit var flipBtn: TextView
    private lateinit var flashBtn: TextView
    private lateinit var timerBtn: TextView
    private lateinit var ratioBtn: TextView
    private lateinit var gridBtn: TextView
    private lateinit var filterBtn: TextView
    private lateinit var setBtn: TextView
    private lateinit var videoLabel: TextView
    private lateinit var photoLabel: TextView
    private lateinit var squareLabel: TextView
    private lateinit var aiLabel: TextView
    private lateinit var viewer: FrameLayout
    private lateinit var viewImg: ImageView
    private lateinit var viewPlay: TextView
    private lateinit var viewCount: TextView
    private lateinit var settingsPanel: FrameLayout
    private lateinit var sndRow: TextView
    private lateinit var mirRow: TextView
    private lateinit var jpgRow: TextView
    private lateinit var stabRow: TextView
    private lateinit var aiRow: TextView
    private val chips = ArrayList<Pair<TextView, Float>>()
    private val items = ArrayList<MediaItem>()

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var sensorManager: SensorManager? = null
    private var orientationListener: OrientationEventListener? = null
    private var sr: SuperRes? = null
    private var aiWarned = false
    private var devRotation = -1
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var videoMode = false
    private var squareMode = false
    private var aiMode = false
    private var enhancing = false
    private var videoQuality = 1
    private var flashMode = 0
    private var timerSecs = 0
    private var aspectMode = 0
    private var filterMode = 0
    private var gridOn = false
    private var soundOn = true
    private var mirrorFront = true
    private var jpegQ = 0
    private var videoStab = false
    private var totalZoom = 1f
    private var lastUri: Uri? = null
    private var countToken = 0
    private var dialTouching = false
    private var paused = false
    private var bursting = false
    private var burstCount = 0
    private var pendingSaves = 0
    private var viewIndex = 0
    private var viewToken = 0
    private var lastTickIdx = -1
    private var lastTickTime = 0L
    private var zoomAnim: ValueAnimator? = null

    private val hideDial = Runnable {
        if (!dialTouching) zoomDial.visibility = View.GONE
    }
    private val hideExposure = Runnable {
        expView.visibility = View.GONE
    }

    private val burstTick: Runnable = object : Runnable {
        override fun run() {
            if (!bursting) return
            val ic = imageCapture
            if (ic == null || burstCount >= 60) {
                stopBurst()
                return
            }
            if (pendingSaves < 3) {
                burstCount++
                recTimer.text = "● BURST $burstCount"
                recTimer.visibility = View.VISIBLE
                capture(ic, false, true)
            }
            handler.postDelayed(this, 70)
        }
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            gx = 0.8f * gx + 0.2f * e.values[0]
            gy = 0.8f * gy + 0.2f * e.values[1]
            gz = 0.8f * gz + 0.2f * e.values[2]
            updateTilt()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private val deleteLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { r ->
        if (r.resultCode == RESULT_OK) afterDelete()
    }

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasCameraPermission()) {
            startCamera()
        } else {
            Toast.makeText(this, "Settings mein Camera permission allow karo", Toast.LENGTH_LONG).show()
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null)
                    )
                )
            } catch (e: Exception) {
                // ignore
            }
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        sound.load(MediaActionSound.SHUTTER_CLICK)
        sound.load(MediaActionSound.START_VIDEO_RECORDING)
        sound.load(MediaActionSound.STOP_VIDEO_RECORDING)
        loadPrefs()
        applyLaunchIntent()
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

    override fun onResume() {
        super.onResume()
        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensorManager = sm
        val s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (s != null) sm.registerListener(sensorListener, s, SensorManager.SENSOR_DELAY_UI)
        if (orientationListener == null) {
            orientationListener = object : OrientationEventListener(this) {
                override fun onOrientationChanged(orientation: Int) {
                    onDeviceOrientation(orientation)
                }
            }
        }
        orientationListener?.enable()
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(sensorListener)
        orientationListener?.disable()
    }

    override fun onStop() {
        super.onStop()
        stopBurst()
        recording?.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        sound.release()
        ioExec.shutdown()
        aiExec.shutdown()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (settingsPanel.visibility == View.VISIBLE) {
            closeSettings()
        } else if (viewer.visibility == View.VISIBLE) {
            closeViewer()
        } else {
            super.onBackPressed()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (viewer.visibility != View.VISIBLE && settingsPanel.visibility != View.VISIBLE &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            if (event == null || event.repeatCount == 0) onShutter()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---------- device rotation (keeps photos and videos upright) ----------

    private fun onDeviceOrientation(o: Int) {
        if (o == OrientationEventListener.ORIENTATION_UNKNOWN) return
        val r = when {
            o >= 315 || o < 45 -> Surface.ROTATION_0
            o < 135 -> Surface.ROTATION_270
            o < 225 -> Surface.ROTATION_180
            else -> Surface.ROTATION_90
        }
        if (r != devRotation) {
            devRotation = r
            imageCapture?.targetRotation = r
            if (recording == null) videoCapture?.targetRotation = r
        }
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

    private fun effectiveAspect() = if (squareMode) 2 else aspectMode

    private fun jpegValue() = when (jpegQ) {
        1 -> 85
        2 -> 70
        else -> 95
    }

    private fun qualityName() = when (videoQuality) {
        0 -> "HD"
        2 -> "4K"
        else -> "FHD"
    }

    private fun filterName() = when (filterMode) {
        1 -> "MONO"
        2 -> "WARM"
        3 -> "COOL"
        4 -> "VIVID"
        else -> "FX"
    }

    private fun filterMatrix(f: Int): FloatArray? = when (f) {
        1 -> floatArrayOf(
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
        2 -> floatArrayOf(
            1.08f, 0f, 0f, 0f, 6f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 0.9f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
        3 -> floatArrayOf(
            0.92f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1.1f, 0f, 6f,
            0f, 0f, 0f, 1f, 0f
        )
        4 -> floatArrayOf(
            1.27545f, -0.25025f, -0.0252f, 0f, 0f,
            -0.07455f, 1.09975f, -0.0252f, 0f, 0f,
            -0.07455f, -0.25025f, 1.3248f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
        else -> null
    }

    private fun applyPreviewFilter() {
        val m = filterMatrix(if (videoMode) 0 else filterMode)
        if (m == null) {
            previewView.setLayerType(View.LAYER_TYPE_NONE, null)
        } else {
            val p = Paint()
            p.colorFilter = ColorMatrixColorFilter(ColorMatrix(m))
            previewView.setLayerType(View.LAYER_TYPE_HARDWARE, p)
        }
    }

    // ---------- saved settings / launch ----------

    private fun loadPrefs() {
        val sp = getSharedPreferences("cam", Context.MODE_PRIVATE)
        flashMode = sp.getInt("flash", 0).coerceIn(0, 2)
        val t = sp.getInt("timer", 0)
        timerSecs = if (t == 3 || t == 10) t else 0
        aspectMode = sp.getInt("aspect", 0).coerceIn(0, 2)
        videoQuality = sp.getInt("quality", 1).coerceIn(0, 2)
        filterMode = sp.getInt("filter", 0).coerceIn(0, 4)
        gridOn = sp.getBoolean("grid", false)
        soundOn = sp.getBoolean("sound", true)
        mirrorFront = sp.getBoolean("mirror", true)
        jpegQ = sp.getInt("jpegq", 0).coerceIn(0, 2)
        videoStab = sp.getBoolean("stab", false)
        val m = sp.getInt("mode", 1)
        videoMode = m == 0
        squareMode = m == 2
        aiMode = m == 3
    }

    private fun savePrefs() {
        val m = if (videoMode) 0 else if (squareMode) 2 else if (aiMode) 3 else 1
        getSharedPreferences("cam", Context.MODE_PRIVATE).edit()
            .putInt("flash", flashMode)
            .putInt("timer", timerSecs)
            .putInt("aspect", aspectMode)
            .putInt("quality", videoQuality)
            .putInt("filter", filterMode)
            .putBoolean("grid", gridOverlay.visibility == View.VISIBLE)
            .putBoolean("sound", soundOn)
            .putBoolean("mirror", mirrorFront)
            .putInt("jpegq", jpegQ)
            .putBoolean("stab", videoStab)
            .putInt("mode", m)
            .apply()
    }

    private fun applyLaunchIntent() {
        when (intent?.action) {
            "com.example.iphonecam.PHOTO" -> {
                videoMode = false
                squareMode = false
                aiMode = false
                lensFacing = CameraSelector.LENS_FACING_BACK
            }
            "com.example.iphonecam.VIDEO" -> {
                videoMode = true
                squareMode = false
                aiMode = false
                lensFacing = CameraSelector.LENS_FACING_BACK
            }
            "com.example.iphonecam.SELFIE" -> {
                videoMode = false
                squareMode = false
                aiMode = false
                lensFacing = CameraSelector.LENS_FACING_FRONT
            }
        }
    }

    // ---------- UI ----------

    private fun buildUi() {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)

        previewFrame = FrameLayout(this)
        previewFrame.clipChildren = true
        previewView = PreviewView(this)
        previewView.scaleType = PreviewView.ScaleType.FILL_CENTER
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        previewFrame.addView(previewView, FrameLayout.LayoutParams(match, match))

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
                    focusAt(e.x, e.y, e.rawX, e.rawY, false)
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    previewView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    focusAt(e.x, e.y, e.rawX, e.rawY, true)
                }
            }
        )
        previewView.setOnTouchListener { _, ev ->
            scaleDetector.onTouchEvent(ev)
            tapDetector.onTouchEvent(ev)
            true
        }

        gridOverlay = GridOverlay(this)
        gridOverlay.visibility = if (gridOn) View.VISIBLE else View.GONE
        previewFrame.addView(gridOverlay, FrameLayout.LayoutParams(match, match))

        root.addView(previewFrame, FrameLayout.LayoutParams(match, match, Gravity.CENTER))
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyFrame() }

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
        flashBtn = label("", 12f, true)
        timerBtn = label("", 12f, true)
        ratioBtn = label("", 12f, true)
        filterBtn = label("", 12f, true)
        gridBtn = label("GRID", 12f, true)
        setBtn = label("⚙", 18f)
        top.addView(flashBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(timerBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(ratioBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(filterBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(gridBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(setBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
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
            if (recording != null) return@setOnClickListener
            if (videoMode) {
                videoQuality = (videoQuality + 1) % 3
                updateTopLabels()
                bindCamera()
            } else if (squareMode) {
                toast("Square mode mein ratio fixed hai")
            } else {
                aspectMode = (aspectMode + 1) % 3
                updateTopLabels()
                applyFrame()
                bindCamera()
            }
        }
        filterBtn.setOnClickListener {
            if (videoMode) {
                toast("Video mein filter nahi chalta")
                return@setOnClickListener
            }
            filterMode = (filterMode + 1) % 5
            applyPreviewFilter()
            updateTopLabels()
        }
        gridBtn.setOnClickListener {
            gridOverlay.visibility =
                if (gridOverlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            updateTopLabels()
        }
        setBtn.setOnClickListener { openSettings() }

        // recording / burst / AI badge
        recTimer = label("● 00:00", 14f, true)
        recTimer.setBackgroundColor(0xCCFF3B30.toInt())
        recTimer.setPadding(dp(12), dp(4), dp(12), dp(4))
        recTimer.visibility = View.GONE
        val rtLp = FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        rtLp.topMargin = dp(60)
        root.addView(recTimer, rtLp)

        // AE/AF lock label
        lockLabel = label("AE/AF LOCK", 12f, true)
        lockLabel.setTextColor(Color.BLACK)
        lockLabel.setBackgroundColor(yellow)
        lockLabel.setPadding(dp(10), dp(4), dp(10), dp(4))
        lockLabel.visibility = View.GONE
        val llLp = FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        llLp.topMargin = dp(96)
        root.addView(lockLabel, llLp)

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
        videoLabel = label("VIDEO", 13f, true)
        photoLabel = label("PHOTO", 13f, true)
        squareLabel = label("SQUARE", 13f, true)
        aiLabel = label("AI", 13f, true)
        videoLabel.setPadding(dp(10), dp(8), dp(10), dp(8))
        photoLabel.setPadding(dp(10), dp(8), dp(10), dp(8))
        squareLabel.setPadding(dp(10), dp(8), dp(10), dp(8))
        aiLabel.setPadding(dp(10), dp(8), dp(10), dp(8))
        videoLabel.setOnClickListener { setMode(0) }
        photoLabel.setOnClickListener { setMode(1) }
        squareLabel.setOnClickListener { setMode(2) }
        aiLabel.setOnClickListener { setMode(3) }
        modeRow.addView(videoLabel)
        modeRow.addView(photoLabel)
        modeRow.addView(squareLabel)
        modeRow.addView(aiLabel)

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
        thumb.setOnClickListener { openViewer() }
        leftBox.addView(
            thumb,
            FrameLayout.LayoutParams(dp(52), dp(52), Gravity.START or Gravity.CENTER_VERTICAL)
        )

        shutter = ShutterView(this)
        shutter.setOnTouchListener(object : View.OnTouchListener {
            var burstFired = false
            val longRun = Runnable {
                burstFired = true
                startBurst()
            }

            override fun onTouch(v: View, ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        burstFired = false
                        // Instant press feedback: the user should feel the shutter respond
                        // before the camera finishes saving the JPEG.
                        shutter.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        shutter.animate().cancel()
                        shutter.animate()
                            .scaleX(0.88f).scaleY(0.88f)
                            .setDuration(65)
                            .withEndAction {
                                shutter.animate().scaleX(1f).scaleY(1f).setDuration(85).start()
                            }
                            .start()
                        if (!videoMode && !aiMode && timerSecs == 0 &&
                            countdownText.visibility != View.VISIBLE
                        ) {
                            handler.postDelayed(longRun, 450)
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        handler.removeCallbacks(longRun)
                        if (burstFired) stopBurst() else onShutter()
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        handler.removeCallbacks(longRun)
                        if (burstFired) stopBurst()
                    }
                }
                return true
            }
        })

        val rightBox = FrameLayout(this)
        flipBtn = label("↻", 24f)
        flipBtn.background = circleBg(0x66333333)
        flipBtn.setOnClickListener {
            if (recording != null) togglePause() else flipCamera()
        }
        rightBox.addView(
            flipBtn,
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
        root.addView(zoomDial, FrameLayout.LayoutParams(match, dp(150), Gravity.BOTTOM))
        bottomPanel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionDial() }

        countdownText = label("", 96f, true)
        countdownText.visibility = View.GONE
        root.addView(countdownText, FrameLayout.LayoutParams(wrap, wrap, Gravity.CENTER))

        // white screen used as flash for the front camera
        flashOverlay = View(this)
        flashOverlay.setBackgroundColor(0xF2FFFFFF.toInt())
        flashOverlay.visibility = View.GONE
        root.addView(flashOverlay, FrameLayout.LayoutParams(match, match))

        buildViewer()
        buildSettings()

        updateModeLabels()
        shutter.update(videoMode, false)
        updateTopLabels()
        updateChips()
        applyPreviewFilter()
    }

    private fun buildViewer() {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

        viewer = FrameLayout(this)
        viewer.setBackgroundColor(Color.BLACK)
        viewer.visibility = View.GONE

        viewImg = ImageView(this)
        viewImg.scaleType = ImageView.ScaleType.FIT_CENTER
        viewer.addView(viewImg, FrameLayout.LayoutParams(match, match))

        viewPlay = label("▶", 40f)
        viewPlay.background = circleBg(0x99000000.toInt())
        viewPlay.visibility = View.GONE
        viewPlay.setOnClickListener { playCurrent() }
        viewer.addView(viewPlay, FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))

        val closeBtn = label("✕", 22f, true)
        closeBtn.setOnClickListener { closeViewer() }
        viewer.addView(
            closeBtn,
            FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP or Gravity.START)
        )

        viewCount = label("", 14f, true)
        viewer.addView(
            viewCount,
            FrameLayout.LayoutParams(wrap, dp(56), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        )

        val vbar = LinearLayout(this)
        vbar.orientation = LinearLayout.HORIZONTAL
        vbar.setBackgroundColor(0x99000000.toInt())
        val shareB = label("SHARE", 12f, true)
        val editB = label("EDIT", 12f, true)
        val enhB = label("ENHANCE", 12f, true)
        val delB = label("DELETE", 12f, true)
        enhB.setTextColor(yellow)
        delB.setTextColor(0xFFFF453A.toInt())
        shareB.setOnClickListener { shareCurrent() }
        editB.setOnClickListener { editCurrent() }
        enhB.setOnClickListener { enhanceCurrent() }
        delB.setOnClickListener { deleteCurrent() }
        vbar.addView(shareB, LinearLayout.LayoutParams(0, dp(56), 1f))
        vbar.addView(editB, LinearLayout.LayoutParams(0, dp(56), 1f))
        vbar.addView(enhB, LinearLayout.LayoutParams(0, dp(56), 1.2f))
        vbar.addView(delB, LinearLayout.LayoutParams(0, dp(56), 1f))
        viewer.addView(vbar, FrameLayout.LayoutParams(match, wrap, Gravity.BOTTOM))

        val swipe = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float
                ): Boolean {
                    if (abs(velocityX) > abs(velocityY) && abs(velocityX) > 800f) {
                        if (velocityX < 0) showItem(viewIndex + 1) else showItem(viewIndex - 1)
                        return true
                    }
                    return false
                }
            }
        )
        viewer.setOnTouchListener { _, ev ->
            swipe.onTouchEvent(ev)
            true
        }

        root.addView(viewer, FrameLayout.LayoutParams(match, match))
    }

    private fun settingRow(): TextView {
        val t = label("", 15f)
        t.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        t.setPadding(dp(8), 0, dp(8), 0)
        return t
    }

    private fun buildSettings() {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

        settingsPanel = FrameLayout(this)
        settingsPanel.setBackgroundColor(0xE6000000.toInt())
        settingsPanel.visibility = View.GONE
        settingsPanel.setOnClickListener { }

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(20), dp(20), dp(20))

        val title = label("SETTINGS", 16f, true)
        box.addView(title, LinearLayout.LayoutParams(match, dp(48)))

        sndRow = settingRow()
        mirRow = settingRow()
        jpgRow = settingRow()
        stabRow = settingRow()
        aiRow = settingRow()

        sndRow.setOnClickListener {
            soundOn = !soundOn
            refreshSettings()
            savePrefs()
        }
        mirRow.setOnClickListener {
            mirrorFront = !mirrorFront
            refreshSettings()
            savePrefs()
        }
        jpgRow.setOnClickListener {
            jpegQ = (jpegQ + 1) % 3
            refreshSettings()
            savePrefs()
            if (recording == null && !videoMode) bindCamera()
        }
        stabRow.setOnClickListener {
            videoStab = !videoStab
            refreshSettings()
            savePrefs()
            if (recording == null && videoMode) bindCamera()
        }
        aiRow.setOnClickListener {
            toast("AI model check ho raha hai...")
            aiExec.execute {
                var s = sr
                if (s == null) {
                    s = SuperRes(this)
                    sr = s
                }
                s.failed = false
                val ok = s.load()
                val msg = if (ok) "AI model OK: " + s.describe()
                else "AI model nahi chala: " + s.failMsg
                runOnUiThread {
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }

        box.addView(sndRow, LinearLayout.LayoutParams(match, dp(52)))
        box.addView(mirRow, LinearLayout.LayoutParams(match, dp(52)))
        box.addView(jpgRow, LinearLayout.LayoutParams(match, dp(52)))
        box.addView(stabRow, LinearLayout.LayoutParams(match, dp(52)))
        box.addView(aiRow, LinearLayout.LayoutParams(match, dp(52)))

        val close = label("CLOSE", 15f, true)
        close.setTextColor(yellow)
        close.setOnClickListener { closeSettings() }
        box.addView(close, LinearLayout.LayoutParams(match, dp(56)))

        settingsPanel.addView(box, FrameLayout.LayoutParams(match, wrap, Gravity.CENTER))
        root.addView(settingsPanel, FrameLayout.LayoutParams(match, match))
        refreshSettings()
    }

    private fun refreshSettings() {
        sndRow.text = "Shutter sound: " + (if (soundOn) "ON" else "OFF")
        mirRow.text = "Selfie mirror: " + (if (mirrorFront) "ON" else "OFF")
        jpgRow.text = "Photo quality: " + when (jpegQ) {
            1 -> "MEDIUM"
            2 -> "LOW (chhoti files)"
            else -> "HIGH"
        }
        stabRow.text = "Video stabilization: " + (if (videoStab) "ON" else "OFF")
        aiRow.text = "AI model: tap karke check karo"
    }

    private fun openSettings() {
        refreshSettings()
        settingsPanel.visibility = View.VISIBLE
    }

    private fun closeSettings() {
        settingsPanel.visibility = View.GONE
    }

    private fun frameRatio(): Float {
        if (videoMode) return 9f / 16f
        return when (effectiveAspect()) {
            1 -> 9f / 16f
            2 -> 1f
            else -> 3f / 4f
        }
    }

    private fun applyFrame() {
        val rw = root.width
        val rh = root.height
        if (rw == 0 || rh == 0) return
        val ratio = frameRatio()
        val full = ratio < 0.6f
        val topM = if (full) 0 else dp(48)
        val availH = rh - topM
        var w = rw
        var h = (w / ratio).toInt()
        if (h > availH) {
            h = availH
            w = (h * ratio).toInt()
        }
        val lp = previewFrame.layoutParams as FrameLayout.LayoutParams
        val g = if (full) Gravity.CENTER else (Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        if (lp.width != w || lp.height != h || lp.topMargin != topM || lp.gravity != g) {
            lp.width = w
            lp.height = h
            lp.topMargin = topM
            lp.gravity = g
            previewFrame.layoutParams = lp
        }
    }

    private fun positionDial() {
        val lp = zoomDial.layoutParams as FrameLayout.LayoutParams
        val m = bottomPanel.height - chipRow.bottom
        if (lp.bottomMargin != m) {
            lp.bottomMargin = m
            zoomDial.layoutParams = lp
        }
    }

    private fun updateTilt() {
        if (gridOverlay.visibility != View.VISIBLE) return
        val rot = previewView.display?.rotation ?: Surface.ROTATION_0
        val sx: Float
        val sy: Float
        when (rot) {
            Surface.ROTATION_90 -> {
                sx = -gy
                sy = gx
            }
            Surface.ROTATION_180 -> {
                sx = -gx
                sy = -gy
            }
            Surface.ROTATION_270 -> {
                sx = gy
                sy = -gx
            }
            else -> {
                sx = gx
                sy = gy
            }
        }
        if (abs(gz) > 8.5f) {
            gridOverlay.tilt = Float.NaN
            return
        }
        gridOverlay.tilt = Math.toDegrees(atan2(sx, sy).toDouble()).toFloat()
    }

    private fun updateModeLabels() {
        videoLabel.setTextColor(if (videoMode) yellow else Color.WHITE)
        photoLabel.setTextColor(
            if (!videoMode && !squareMode && !aiMode) yellow else Color.WHITE
        )
        squareLabel.setTextColor(if (squareMode) yellow else Color.WHITE)
        aiLabel.setTextColor(if (aiMode) yellow else Color.WHITE)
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
        if (videoMode) {
            ratioBtn.text = qualityName()
            ratioBtn.alpha = 1f
            ratioBtn.setTextColor(Color.WHITE)
        } else {
            ratioBtn.text = when (effectiveAspect()) {
                1 -> "16:9"
                2 -> "1:1"
                else -> "4:3"
            }
            ratioBtn.alpha = if (squareMode) 0.4f else 1f
            ratioBtn.setTextColor(if (!squareMode && aspectMode != 0) yellow else Color.WHITE)
        }
        filterBtn.text = if (videoMode) "FX" else filterName()
        filterBtn.alpha = if (videoMode) 0.4f else 1f
        filterBtn.setTextColor(if (!videoMode && filterMode != 0) yellow else Color.WHITE)
        gridBtn.setTextColor(if (gridOverlay.visibility == View.VISIBLE) yellow else Color.WHITE)
        savePrefs()
    }

    private fun flashConst() = when (flashMode) {
        1 -> ImageCapture.FLASH_MODE_AUTO
        2 -> ImageCapture.FLASH_MODE_ON
        else -> ImageCapture.FLASH_MODE_OFF
    }

    private fun setMode(m: Int) {
        if (recording != null || bursting) return
        val v = m == 0
        val s = m == 2
        val a = m == 3
        if (v == videoMode && s == squareMode && a == aiMode) return
        videoMode = v
        squareMode = s
        aiMode = a
        updateModeLabels()
        shutter.update(v, false)
        updateTopLabels()
        applyPreviewFilter()
        applyFrame()
        bindCamera()
        if (a) toast("AI mode: photo apne aap enhance hogi")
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
                val ea = effectiveAspect()
                val ar = if (ea == 1) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3
                val preview = Preview.Builder().setTargetAspectRatio(ar).build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                val ic = ImageCapture.Builder()
                    .setTargetAspectRatio(ar)
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setFlashMode(flashConst())
                    .setJpegQuality(jpegValue())
                    .build()
                if (devRotation >= 0) ic.targetRotation = devRotation
                val ratio = when (ea) {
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
                val q = when (videoQuality) {
                    0 -> Quality.HD
                    2 -> Quality.UHD
                    else -> Quality.FHD
                }
                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            q,
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                        )
                    )
                    .build()
                val vb = VideoCapture.Builder(recorder)
                if (videoStab) {
                    try {
                        vb.javaClass
                            .getMethod("setVideoStabilizationEnabled", java.lang.Boolean.TYPE)
                            .invoke(vb, true)
                    } catch (t: Throwable) {
                        // this CameraX version has no stabilization switch
                    }
                }
                val vc = vb.build()
                if (devRotation >= 0) vc.targetRotation = devRotation
                videoCapture = vc
                imageCapture = null
                camera = p.bindToLifecycle(this, selector, preview, vc)
            }
            camera?.cameraControl?.enableTorch(videoMode && flashMode == 2)
            expView.visibility = View.GONE
            lockLabel.visibility = View.GONE
            focusBox.visibility = View.GONE
            setZoom(totalZoom)
            true
        } catch (e: Exception) {
            if (videoMode && videoStab) {
                videoStab = false
                savePrefs()
                refreshSettings()
                toast("Is phone par stabilization nahi chala, band kar di")
                bindCamera()
            } else {
                toast("Camera start nahi hua")
                false
            }
        }
    }

    private fun flipCamera() {
        if (recording != null || bursting) return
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

    private fun togglePause() {
        val r = recording ?: return
        if (paused) r.resume() else r.pause()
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

    private fun tickIndex(z: Float): Int {
        var n = 0
        for (t in dialTicks) if (z >= t) n++
        return n
    }

    private fun tickHaptic() {
        val idx = tickIndex(totalZoom)
        if (lastTickIdx == -1) {
            lastTickIdx = idx
            return
        }
        if (idx != lastTickIdx) {
            lastTickIdx = idx
            val now = System.currentTimeMillis()
            if (now - lastTickTime > 35) {
                lastTickTime = now
                zoomDial.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }

    private fun dialDrag(dx: Float) {
        zoomAnim?.cancel()
        setZoom(totalZoom * exp(-dx / zoomDial.pxPerLog()))
        tickHaptic()
    }

    private fun showDial() {
        handler.removeCallbacks(hideDial)
        zoomDial.zoom = totalZoom
        zoomDial.visibility = View.VISIBLE
        lastTickIdx = tickIndex(totalZoom)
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

    private fun focusAt(x: Float, y: Float, rawX: Float, rawY: Float, lock: Boolean) {
        val cam = camera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val builder = FocusMeteringAction.Builder(point)
        if (lock) builder.disableAutoCancel()
        cam.cameraControl.startFocusAndMetering(builder.build())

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
        if (lock) {
            lockLabel.visibility = View.VISIBLE
            focusBox.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setStartDelay(0).setDuration(200)
                .withEndAction { }
                .start()
        } else {
            lockLabel.visibility = View.GONE
            focusBox.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(200)
                .withEndAction {
                    focusBox.animate().alpha(0f).setStartDelay(900).setDuration(300).start()
                }.start()
        }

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

    // ---------- shutter / photo / burst / video ----------

    private fun onShutter() {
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

    private fun screenFlash(on: Boolean) {
        flashOverlay.animate().cancel()
        flashOverlay.alpha = 1f
        flashOverlay.visibility = if (on) View.VISIBLE else View.GONE
        val lp = window.attributes
        lp.screenBrightness = if (on) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
    }

    // Brief visual confirmation when the camera receives a photo-capture request.
    // This is silent and does not wait for JPEG saving or thumbnail processing.
    private fun showCaptureFeedback() {
        flashOverlay.animate().cancel()
        flashOverlay.alpha = 0.78f
        flashOverlay.visibility = View.VISIBLE
        flashOverlay.animate()
            .alpha(0f)
            .setDuration(105)
            .withEndAction {
                flashOverlay.visibility = View.GONE
                flashOverlay.alpha = 1f
            }
            .start()
    }

    private fun takePhoto() {
        val ic = imageCapture ?: return
        if (lensFacing == CameraSelector.LENS_FACING_FRONT && flashMode != 0) {
            screenFlash(true)
            handler.postDelayed({ capture(ic, true, false) }, 350)
        } else {
            capture(ic, false, false)
        }
    }

    private fun startBurst() {
        if (videoMode || aiMode || imageCapture == null || bursting) return
        bursting = true
        burstCount = 0
        shutter.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        handler.post(burstTick)
    }

    private fun stopBurst() {
        if (!bursting) return
        bursting = false
        handler.removeCallbacks(burstTick)
        recTimer.visibility = View.GONE
        toast("$burstCount photos")
        val u = lastUri
        if (pendingSaves <= 0 && u != null) showThumb(u)
    }

    private fun capture(ic: ImageCapture, flashed: Boolean, burst: Boolean) {
        // The front-camera screen flash is already the visual confirmation in that mode.
        if (!flashed) showCaptureFeedback()
        if (soundOn) sound.play(MediaActionSound.SHUTTER_CLICK)
        val cv = ContentValues()
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_" + stamp() + "_" + burstCount)
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= 29) {
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/IPhoneCam")
        }
        val md = ImageCapture.Metadata()
        md.isReversedHorizontal = lensFacing == CameraSelector.LENS_FACING_FRONT && mirrorFront
        val opts = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv
        ).setMetadata(md).build()
        val extra = previewView.scaleX
        val filt = if (videoMode) 0 else filterMode
        val enh = aiMode && !videoMode && !burst
        pendingSaves++
        try {
            ic.takePicture(
                opts,
                ContextCompat.getMainExecutor(this),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                        pendingSaves--
                        if (flashed) screenFlash(false)
                        if (enh) toast("AI enhance ho raha hai, thoda ruko...")
                        val uri = r.savedUri
                        if (uri != null) {
                            lastUri = uri
                            val exec = if (enh) aiExec else ioExec
                            exec.execute {
                                postProcess(uri, extra, filt, enh)
                                runOnUiThread {
                                    if (enh && recording == null && !bursting) {
                                        recTimer.visibility = View.GONE
                                    }
                                    if (!burst) showThumb(uri)
                                }
                            }
                        }
                        if (burst && !bursting && pendingSaves <= 0) {
                            val u = lastUri
                            if (u != null) {
                                ioExec.execute { runOnUiThread { showThumb(u) } }
                            }
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        pendingSaves--
                        if (flashed) screenFlash(false)
                        if (burst) stopBurst()
                        toast("Photo save nahi hui")
                    }
                }
            )
        } catch (e: Exception) {
            pendingSaves--
            if (flashed) screenFlash(false)
            if (burst) stopBurst()
        }
    }

    private fun matrixFor(o: Int): Matrix? {
        val m = Matrix()
        when (o) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                m.setRotate(180f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.setRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.setRotate(-90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
            else -> return null
        }
        return m
    }

    private fun clamp255(v: Float): Int =
        if (v < 0f) 0 else if (v > 255f) 255 else v.toInt()

    private fun applyFilterPixels(bmp: Bitmap, m: FloatArray) {
        val w = bmp.width
        val h = bmp.height
        val row = IntArray(w)
        for (y in 0 until h) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val c = row[x]
                val a = (c shr 24) and 0xFF
                val r = ((c shr 16) and 0xFF).toFloat()
                val g = ((c shr 8) and 0xFF).toFloat()
                val b = (c and 0xFF).toFloat()
                val nr = clamp255(m[0] * r + m[1] * g + m[2] * b + m[4])
                val ng = clamp255(m[5] * r + m[6] * g + m[7] * b + m[9])
                val nb = clamp255(m[10] * r + m[11] * g + m[12] * b + m[14])
                row[x] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
            bmp.setPixels(row, 0, w, 0, y, w, 1)
        }
    }

    // ---------- Smart Enhance (classic) + AI model enhance ----------

    private fun lumOf(src: IntArray, dst: IntArray) {
        for (i in src.indices) {
            val c = src[i]
            dst[i] = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
        }
    }

    // auto levels + shadow lift + a little contrast + colour boost + sharpening
    private fun enhanceBitmap(
        input: Bitmap,
        allowUpscale: Boolean = true,
        amount: Float = 1.0f
    ): Bitmap {
        var bmp = input
        val longest = maxOf(bmp.width, bmp.height)
        if (allowUpscale && longest < 2800) {
            val f = min(2f, 3200f / longest)
            if (f > 1.05f) {
                try {
                    bmp = Bitmap.createScaledBitmap(
                        bmp, (bmp.width * f).toInt(), (bmp.height * f).toInt(), true
                    )
                } catch (e: Throwable) {
                    bmp = input
                }
            }
        }
        if (!bmp.isMutable || bmp.config != Bitmap.Config.ARGB_8888) {
            bmp = bmp.copy(Bitmap.Config.ARGB_8888, true) ?: return input
        }
        val w = bmp.width
        val h = bmp.height

        // histogram (sampled)
        val hist = IntArray(256)
        var count = 0
        var sum = 0L
        val srow = IntArray(w)
        var y0 = 0
        while (y0 < h) {
            bmp.getPixels(srow, 0, w, 0, y0, w, 1)
            var x0 = 0
            while (x0 < w) {
                val c = srow[x0]
                val yv = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
                hist[yv]++
                count++
                sum += yv
                x0 += 3
            }
            y0 += 5
        }
        if (count == 0) return bmp
        val mean = sum.toFloat() / count
        val lowCut = (count * 0.005f).toInt()
        val highCut = (count * 0.995f).toInt()
        var lo = 0
        var acc = 0
        for (i in 0..255) {
            acc += hist[i]
            if (acc > lowCut) {
                lo = i
                break
            }
        }
        var hi = 255
        acc = 0
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= highCut) {
                hi = i
                break
            }
        }

        // tone curve
        val range = (hi - lo).coerceAtLeast(1)
        val stretch = range >= 40
        val gamma = if (mean < 100f) 0.78f else if (mean < 125f) 0.9f else 1f
        val lut = IntArray(256)
        for (v in 0..255) {
            var x = if (stretch) (v - lo).toFloat() / range else v / 255f
            x = x.coerceIn(0f, 1f)
            x = x.pow(gamma)
            val s = x * x * (3f - 2f * x)
            x = x * 0.85f + s * 0.15f
            lut[v] = (x * 255f + 0.5f).toInt().coerceIn(0, 255)
        }

        val sat = 1.18f
        val rowCur = IntArray(w)
        val rowNext = IntArray(w)
        var lumPrev = IntArray(w)
        var lumCur = IntArray(w)
        var lumNext = IntArray(w)
        val out = IntArray(w)
        bmp.getPixels(rowCur, 0, w, 0, 0, w, 1)
        lumOf(rowCur, lumCur)
        System.arraycopy(lumCur, 0, lumPrev, 0, w)
        for (y in 0 until h) {
            if (y + 1 < h) {
                bmp.getPixels(rowNext, 0, w, 0, y + 1, w, 1)
            } else {
                System.arraycopy(rowCur, 0, rowNext, 0, w)
            }
            lumOf(rowNext, lumNext)
            for (x in 0 until w) {
                val c = rowCur[x]
                val xl = if (x > 0) x - 1 else x
                val xr = if (x < w - 1) x + 1 else x
                val s9 = lumPrev[xl] + lumPrev[x] + lumPrev[xr] +
                    lumCur[xl] + lumCur[x] + lumCur[xr] +
                    lumNext[xl] + lumNext[x] + lumNext[xr]
                var detail = (lumCur[x] - s9 / 9f) * amount
                if (detail > 24f) detail = 24f else if (detail < -24f) detail = -24f
                var r = lut[(c shr 16) and 0xFF].toFloat()
                var g = lut[(c shr 8) and 0xFF].toFloat()
                var b = lut[c and 0xFF].toFloat()
                val yl = 0.299f * r + 0.587f * g + 0.114f * b
                r = yl + (r - yl) * sat + detail
                g = yl + (g - yl) * sat + detail
                b = yl + (b - yl) * sat + detail
                out[x] = (c and -16777216) or (clamp255(r) shl 16) or (clamp255(g) shl 8) or clamp255(b)
            }
            bmp.setPixels(out, 0, w, 0, y, w, 1)
            val t = lumPrev
            lumPrev = lumCur
            lumCur = lumNext
            lumNext = t
            System.arraycopy(rowNext, 0, rowCur, 0, w)
        }
        return bmp
    }

    private fun maxWork(): Int {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mc = am.memoryClass
        return if (mc >= 256) 1024 else if (mc >= 192) 896 else 640
    }

    private fun aiProgress(pct: Int) {
        runOnUiThread {
            recTimer.text = "● AI $pct%"
            recTimer.visibility = View.VISIBLE
            if (viewer.visibility == View.VISIBLE) viewCount.text = "AI $pct%"
        }
    }

    // real AI (Real-ESRGAN model in assets); falls back to Smart Enhance if the model fails
    private fun aiEnhance(input: Bitmap, progress: (Int) -> Unit): Bitmap {
        try {
            var s = sr
            if (s == null) {
                s = SuperRes(this)
                sr = s
            }
            if (s.load()) {
                val mw = maxWork()
                var small = input
                val longest = maxOf(input.width, input.height)
                if (longest > mw) {
                    val f = mw.toFloat() / longest
                    small = Bitmap.createScaledBitmap(
                        input,
                        (input.width * f).roundToInt().coerceAtLeast(16),
                        (input.height * f).roundToInt().coerceAtLeast(16),
                        true
                    )
                }
                val big = s.upscale(small, progress)
                if (big != null) return enhanceBitmap(big, false, 0.5f)
            } else if (!aiWarned) {
                aiWarned = true
                val why = s.failMsg
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "AI model nahi chala (" + why + "), Smart Enhance chala",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        } catch (t: Throwable) {
            // fall through to Smart Enhance
        }
        return enhanceBitmap(input)
    }

    // digital-zoom crop + enhance + filter, done after the photo is saved
    private fun postProcess(uri: Uri, extra: Float, filter: Int, enhance: Boolean) {
        val fm = filterMatrix(filter)
        if (extra <= 1.01f && fm == null && !enhance) return
        try {
            var orient = ExifInterface.ORIENTATION_NORMAL
            contentResolver.openInputStream(uri)?.use {
                orient = ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            }
            val pfd = contentResolver.openFileDescriptor(uri, "r") ?: return
            val dec = BitmapRegionDecoder.newInstance(pfd.fileDescriptor, false)
            if (dec == null) {
                pfd.close()
                return
            }
            val w = dec.width
            val h = dec.height
            val ex = if (extra > 1.01f) extra else 1f
            val cw = (w / ex).toInt().coerceAtLeast(16)
            val ch = (h / ex).toInt().coerceAtLeast(16)
            val l = (w - cw) / 2
            val t = (h - ch) / 2
            val opts = BitmapFactory.Options()
            opts.inMutable = true
            var s = 1
            if (enhance) {
                val mw = maxWork()
                while (maxOf(cw, ch) / (s * 2) >= mw) s *= 2
            } else if (fm != null) {
                while (maxOf(cw, ch) / s > 4200) s *= 2
            }
            opts.inSampleSize = s
            val region = dec.decodeRegion(Rect(l, t, l + cw, t + ch), opts)
            dec.recycle()
            pfd.close()
            if (region == null) return
            var bmp: Bitmap = region
            val m = matrixFor(orient)
            if (m != null) {
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
            if (enhance) bmp = aiEnhance(bmp) { pct -> aiProgress(pct) }
            if (fm != null) {
                if (!bmp.isMutable) bmp = bmp.copy(Bitmap.Config.ARGB_8888, true)
                applyFilterPixels(bmp, fm)
            }
            val bos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, jpegValue(), bos)
            val bytes = bos.toByteArray()
            contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
        } catch (e: Throwable) {
            // original photo is already saved, so ignore
        }
    }

    private fun showThumb(uri: Uri) {
        try {
            ioExec.execute {
                val b = decodeForView(uri, 256)
                runOnUiThread {
                    if (b != null) thumb.setImageBitmap(b)
                }
            }
        } catch (e: Throwable) {
            // ignore
        }
    }

    // ---------- in-app gallery viewer ----------

    private fun queryInto(out: ArrayList<Triple<Long, Uri, Boolean>>, base: Uri, video: Boolean) {
        val proj = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED)
        val sel: String
        val args: Array<String>
        if (Build.VERSION.SDK_INT >= 29) {
            sel = MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?"
            args = arrayOf((if (video) "Movies" else "Pictures") + "/IPhoneCam%")
        } else {
            sel = MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?"
            args = arrayOf(if (video) "VID_%" else "IMG_%")
        }
        try {
            contentResolver.query(
                base, proj, sel, args, MediaStore.MediaColumns.DATE_ADDED + " DESC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val dCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                var n = 0
                while (c.moveToNext() && n < 200) {
                    out.add(
                        Triple(
                            c.getLong(dCol),
                            ContentUris.withAppendedId(base, c.getLong(idCol)),
                            video
                        )
                    )
                    n++
                }
            }
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun loadItems() {
        val list = ArrayList<Triple<Long, Uri, Boolean>>()
        queryInto(list, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false)
        queryInto(list, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
        list.sortByDescending { it.first }
        items.clear()
        for (t in list.take(200)) items.add(MediaItem(t.second, t.third))
    }

    private fun openViewer() {
        ioExec.execute {
            loadItems()
            runOnUiThread {
                if (items.isEmpty()) {
                    toast("Abhi koi photo ya video nahi hai")
                } else {
                    viewer.visibility = View.VISIBLE
                    showItem(0)
                }
            }
        }
    }

    private fun closeViewer() {
        viewToken++
        viewer.visibility = View.GONE
        viewImg.setImageDrawable(null)
    }

    private fun showItem(i: Int) {
        if (i < 0 || i >= items.size) return
        viewIndex = i
        val cur = items[i]
        viewCount.text = "${i + 1} / ${items.size}"
        viewPlay.visibility = if (cur.video) View.VISIBLE else View.GONE
        viewImg.setImageDrawable(null)
        viewToken++
        val token = viewToken
        val maxDim = min(maxOf(root.width, root.height), 2200).coerceAtLeast(800)
        ioExec.execute {
            val bmp = if (cur.video) videoFrame(cur.uri) else decodeForView(cur.uri, maxDim)
            runOnUiThread {
                if (token == viewToken && bmp != null) viewImg.setImageBitmap(bmp)
            }
        }
    }

    private fun decodeForView(uri: Uri, maxDim: Int): Bitmap? {
        return try {
            val b = BitmapFactory.Options()
            b.inJustDecodeBounds = true
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, b) }
            var s = 1
            val longest = maxOf(b.outWidth, b.outHeight)
            while (longest / s > maxDim) s *= 2
            val o = BitmapFactory.Options()
            o.inSampleSize = s
            val bmp = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, o)
            }
            if (bmp == null) {
                null
            } else {
                var orient = ExifInterface.ORIENTATION_NORMAL
                contentResolver.openInputStream(uri)?.use {
                    orient = ExifInterface(it).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                    )
                }
                val m = matrixFor(orient)
                if (m != null) {
                    Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                } else {
                    bmp
                }
            }
        } catch (e: Throwable) {
            null
        }
    }

    private fun videoFrame(uri: Uri): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(this, uri)
            val f = r.getFrameAtTime(0)
            val rot = r.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
            )?.toIntOrNull() ?: 0
            if (f != null && rot != 0) {
                val m = Matrix()
                m.postRotate(rot.toFloat())
                Bitmap.createBitmap(f, 0, 0, f.width, f.height, m, true)
            } else {
                f
            }
        } catch (e: Throwable) {
            null
        } finally {
            try {
                r.release()
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    private fun playCurrent() {
        if (viewIndex < 0 || viewIndex >= items.size) return
        val cur = items[viewIndex]
        try {
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(cur.uri, contentResolver.getType(cur.uri) ?: "video/*")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            toast("Video player nahi mila")
        }
    }

    private fun shareCurrent() {
        if (viewIndex < 0 || viewIndex >= items.size) return
        val cur = items[viewIndex]
        try {
            val i = Intent(Intent.ACTION_SEND)
            i.type = contentResolver.getType(cur.uri) ?: (if (cur.video) "video/*" else "image/*")
            i.putExtra(Intent.EXTRA_STREAM, cur.uri)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "Share"))
        } catch (e: Exception) {
            toast("Share nahi ho paya")
        }
    }

    private fun editCurrent() {
        if (viewIndex < 0 || viewIndex >= items.size) return
        val cur = items[viewIndex]
        try {
            val i = Intent(Intent.ACTION_EDIT)
            i.setDataAndType(
                cur.uri,
                contentResolver.getType(cur.uri) ?: (if (cur.video) "video/*" else "image/*")
            )
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "Edit"))
        } catch (e: Exception) {
            toast("Is phone mein edit app nahi mili")
        }
    }

    private fun enhanceToGallery(src: Uri): Uri? {
        return try {
            val bmp0 = decodeForView(src, 1200) ?: return null
            val bmp = aiEnhance(bmp0) { pct -> aiProgress(pct) }
            val cv = ContentValues()
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_" + stamp() + "_AI")
            cv.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) {
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/IPhoneCam")
            }
            val out = contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv
            ) ?: return null
            contentResolver.openOutputStream(out)?.use {
                bmp.compress(Bitmap.CompressFormat.JPEG, jpegValue(), it)
            }
            out
        } catch (e: Throwable) {
            null
        }
    }

    private fun enhanceCurrent() {
        if (viewIndex < 0 || viewIndex >= items.size) return
        val cur = items[viewIndex]
        if (cur.video) {
            toast("Video par enhance nahi chalta")
            return
        }
        if (enhancing) {
            toast("Ek photo enhance ho rahi hai, thoda ruko")
            return
        }
        enhancing = true
        toast("AI enhance ho raha hai, thoda ruko...")
        val src = cur.uri
        aiExec.execute {
            val saved = enhanceToGallery(src)
            if (saved != null) loadItems()
            runOnUiThread {
                enhancing = false
                if (recording == null && !bursting) recTimer.visibility = View.GONE
                if (saved == null) {
                    toast("Enhance nahi ho paya")
                    if (viewer.visibility == View.VISIBLE && items.isNotEmpty()) {
                        showItem(viewIndex.coerceIn(0, items.size - 1))
                    }
                } else {
                    toast("Enhanced photo gallery mein save ho gayi")
                    lastUri = saved
                    showThumb(saved)
                    var idx = 0
                    for (i in items.indices) {
                        if (items[i].uri == saved) {
                            idx = i
                            break
                        }
                    }
                    if (viewer.visibility == View.VISIBLE && items.isNotEmpty()) showItem(idx)
                }
            }
        }
    }

    private fun deleteCurrent() {
        if (viewIndex < 0 || viewIndex >= items.size) return
        val cur = items[viewIndex]
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val pi = MediaStore.createDeleteRequest(contentResolver, listOf(cur.uri))
                deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } catch (e: Exception) {
                toast("Delete nahi ho paya, gallery se karo")
            }
        } else {
            try {
                contentResolver.delete(cur.uri, null, null)
                afterDelete()
            } catch (e: Exception) {
                toast("Delete nahi ho paya, gallery se karo")
            }
        }
    }

    private fun afterDelete() {
        if (viewIndex < 0 || viewIndex >= items.size) return
        val gone = items.removeAt(viewIndex)
        if (gone.uri == lastUri) {
            lastUri = null
            thumb.setImageDrawable(null)
        }
        if (items.isEmpty()) {
            closeViewer()
        } else {
            if (viewIndex >= items.size) viewIndex = items.size - 1
            showItem(viewIndex)
        }
    }

    // ---------- video ----------

    private fun toggleRecording() {
        val vc = videoCapture ?: return
        val cur = recording
        if (cur != null) {
            cur.stop()
            return
        }
        if (devRotation >= 0) vc.targetRotation = devRotation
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
                    if (soundOn) sound.play(MediaActionSound.START_VIDEO_RECORDING)
                    paused = false
                    shutter.update(true, true)
                    flipBtn.text = "⏸"
                    recTimer.text = "● 00:00"
                    recTimer.visibility = View.VISIBLE
                }
                is VideoRecordEvent.Pause -> {
                    paused = true
                    flipBtn.text = "▶"
                }
                is VideoRecordEvent.Resume -> {
                    paused = false
                    flipBtn.text = "⏸"
                }
                is VideoRecordEvent.Status -> {
                    val s = (ev.recordingStats.recordedDurationNanos / 1_000_000_000L).toInt()
                    recTimer.text = String.format(Locale.US, "● %02d:%02d", s / 60, s % 60)
                }
                is VideoRecordEvent.Finalize -> {
                    if (soundOn) sound.play(MediaActionSound.STOP_VIDEO_RECORDING)
                    recording = null
                    paused = false
                    flipBtn.text = "↻"
                    recTimer.visibility = View.GONE
                    shutter.update(true, false)
                    if (ev.hasError()) {
                        toast("Video save nahi hui")
                    } else {
                        val vu = ev.outputResults.outputUri
                        lastUri = vu
                        try {
                            ioExec.execute {
                                val b = videoFrame(vu)
                                runOnUiThread {
                                    if (b != null) thumb.setImageBitmap(b)
                                }
                            }
                        } catch (e: Throwable) {
                            // ignore
                        }
                    }
                }
                else -> {}
            }
        }
    }
}

// Runs the Real-ESRGAN TFLite model from assets/esrgan.tflite, tile by tile
class SuperRes(private val ctx: Context) {
    private var interp: Interpreter? = null
    private var tileW = 128
    private var tileH = 128
    private var outW = 512
    private var outH = 512
    private var scale = 4
    private var nchwIn = false
    private var nchwOut = false
    private var inBuf: ByteBuffer? = null
    private var outBuf: ByteBuffer? = null
    private var inFloats = FloatArray(0)
    private var outFloats = FloatArray(0)
    private var outMul = 255f
    var failed = false
    var failMsg = ""

    fun describe(): String =
        "in " + tileW + "x" + tileH + (if (nchwIn) " NCHW" else " NHWC") +
            ", out " + outW + "x" + outH + " (x" + scale + ")"

    fun load(): Boolean {
        if (interp != null) return true
        if (failed) return false
        try {
            val bytes = ctx.assets.open("esrgan.tflite").use { it.readBytes() }
            val mb = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            mb.put(bytes)
            mb.rewind()
            val o = Interpreter.Options()
            o.setNumThreads(minOf(4, maxOf(1, Runtime.getRuntime().availableProcessors())))
            val ip = Interpreter(mb, o)
            val ish = ip.getInputTensor(0).shape()
            val osh = ip.getOutputTensor(0).shape()
            if (ish.size != 4 || osh.size != 4) {
                throw IllegalStateException("shape " + ish.size + "/" + osh.size)
            }
            if (ip.getInputTensor(0).dataType() != DataType.FLOAT32 ||
                ip.getOutputTensor(0).dataType() != DataType.FLOAT32
            ) {
                throw IllegalStateException("model float nahi hai")
            }
            nchwIn = ish[1] == 3 && ish[3] != 3
            nchwOut = osh[1] == 3 && osh[3] != 3
            tileH = if (nchwIn) ish[2] else ish[1]
            tileW = if (nchwIn) ish[3] else ish[2]
            outH = if (nchwOut) osh[2] else osh[1]
            outW = if (nchwOut) osh[3] else osh[2]
            scale = outW / tileW
            if (scale < 1 || outH != tileH * scale || tileW <= 20) {
                throw IllegalStateException("size " + tileW + "->" + outW)
            }
            inBuf = ByteBuffer.allocateDirect(tileW * tileH * 3 * 4).order(ByteOrder.nativeOrder())
            outBuf = ByteBuffer.allocateDirect(outW * outH * 3 * 4).order(ByteOrder.nativeOrder())
            inFloats = FloatArray(tileW * tileH * 3)
            outFloats = FloatArray(outW * outH * 3)
            interp = ip
            return true
        } catch (t: Throwable) {
            failed = true
            failMsg = t.javaClass.simpleName + ": " + (t.message ?: "")
            return false
        }
    }

    private fun cl(v: Float): Int =
        if (v < 0f) 0 else if (v > 255f) 255 else (v + 0.5f).toInt()

    fun upscale(src: Bitmap, progress: (Int) -> Unit): Bitmap? {
        val ip = interp ?: return null
        val ib = inBuf ?: return null
        val ob = outBuf ?: return null
        val of = outFloats
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val out = Bitmap.createBitmap(w * scale, h * scale, Bitmap.Config.ARGB_8888)
        val pad = 8
        val vw = tileW - 2 * pad
        val vh = tileH - 2 * pad
        val nx = (w + vw - 1) / vw
        val ny = (h + vh - 1) / vh
        val total = nx * ny
        val plane = tileW * tileH
        val oplane = outW * outH
        var done = 0
        var rangeChecked = false
        for (ty in 0 until ny) {
            for (tx in 0 until nx) {
                val x0 = tx * vw
                val y0 = ty * vh
                for (yy in 0 until tileH) {
                    var sy = y0 - pad + yy
                    if (sy < 0) sy = 0 else if (sy >= h) sy = h - 1
                    for (xx in 0 until tileW) {
                        var sx = x0 - pad + xx
                        if (sx < 0) sx = 0 else if (sx >= w) sx = w - 1
                        val c = px[sy * w + sx]
                        val r = ((c shr 16) and 0xFF) / 255f
                        val g = ((c shr 8) and 0xFF) / 255f
                        val b = (c and 0xFF) / 255f
                        if (nchwIn) {
                            val p = yy * tileW + xx
                            inFloats[p] = r
                            inFloats[plane + p] = g
                            inFloats[2 * plane + p] = b
                        } else {
                            val p = (yy * tileW + xx) * 3
                            inFloats[p] = r
                            inFloats[p + 1] = g
                            inFloats[p + 2] = b
                        }
                    }
                }
                ib.rewind()
                ib.asFloatBuffer().put(inFloats)
                ob.rewind()
                ip.run(ib, ob)
                ob.rewind()
                ob.asFloatBuffer().get(of)
                if (!rangeChecked) {
                    rangeChecked = true
                    var mx = 0f
                    var i = 0
                    while (i < of.size) {
                        if (of[i] > mx) mx = of[i]
                        i += 7
                    }
                    outMul = if (mx > 2f) 1f else 255f
                }
                val rw = minOf(vw, w - x0) * scale
                val rh = minOf(vh, h - y0) * scale
                val line = IntArray(rw * rh)
                val ox0 = pad * scale
                val oy0 = pad * scale
                var k = 0
                for (oy in 0 until rh) {
                    for (ox in 0 until rw) {
                        val tx2 = ox0 + ox
                        val ty2 = oy0 + oy
                        val r: Float
                        val g: Float
                        val b: Float
                        if (nchwOut) {
                            val i2 = ty2 * outW + tx2
                            r = of[i2]
                            g = of[oplane + i2]
                            b = of[2 * oplane + i2]
                        } else {
                            val i2 = (ty2 * outW + tx2) * 3
                            r = of[i2]
                            g = of[i2 + 1]
                            b = of[i2 + 2]
                        }
                        line[k++] = -16777216 or
                            (cl(r * outMul) shl 16) or
                            (cl(g * outMul) shl 8) or
                            cl(b * outMul)
                    }
                }
                out.setPixels(line, 0, rw, x0 * scale, y0 * scale, rw, rh)
                done++
                progress(done * 100 / total)
            }
        }
        return out
    }

    fun close() {
        try {
            interp?.close()
        } catch (t: Throwable) {
            // ignore
        }
        interp = null
    }
}

class GridOverlay(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lineP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val refP = Paint(Paint.ANTI_ALIAS_FLAG)

    var tilt = Float.NaN
        set(v) {
            field = v
            invalidate()
        }

    init {
        p.color = 0x66FFFFFF
        p.strokeWidth = 2f
        lineP.strokeWidth = 3f * d
        lineP.strokeCap = Paint.Cap.ROUND
        refP.strokeWidth = 2f * d
        refP.strokeCap = Paint.Cap.ROUND
        refP.color = 0x99FFFFFF.toInt()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        for (i in 1..2) {
            canvas.drawLine(w * i / 3f, 0f, w * i / 3f, h, p)
            canvas.drawLine(0f, h * i / 3f, w, h * i / 3f, p)
        }
        val t = tilt
        if (!t.isNaN() && abs(t) < 35f) {
            val cx = w / 2f
            val cy = h / 2f
            val half = w * 0.14f
            val level = abs(t) < 2f
            canvas.drawLine(cx - half - 28f * d, cy, cx - half - 10f * d, cy, refP)
            canvas.drawLine(cx + half + 10f * d, cy, cx + half + 28f * d, cy, refP)
            lineP.color = if (level) 0xFFFFD60A.toInt() else 0xEEFFFFFF.toInt()
            canvas.save()
            canvas.rotate(if (level) 0f else t, cx, cy)
            canvas.drawLine(cx - half, cy, cx + half, cy, lineP)
            canvas.restore()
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
    private val dotP = Paint(Paint.ANTI_ALIAS_FLAG)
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
        dotP.color = 0xCCFFFFFF.toInt()
        textP.textAlign = Paint.Align.CENTER
        textP.textSize = 12f * d
        textP.color = Color.WHITE
        textP.typeface = Typeface.DEFAULT_BOLD
        valP.textAlign = Paint.Align.CENTER
        valP.textSize = 16f * d
        valP.color = 0xFFFFD60A.toInt()
        valP.typeface = Typeface.DEFAULT_BOLD
    }

    fun pxPerLog(): Float = if (width > 0) width * 0.36f else 400f

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val r = w * 0.55f
        val cx = w / 2f
        val topY = 38f * d
        val cy = topY + r
        canvas.drawCircle(cx, cy, r + 26f * d, bgP)
        val ppl = pxPerLog()
        for (v in ticks) {
            val th = ln(v / zoom) * ppl / r
            if (abs(th) > 1.15f) continue
            val px = cx + r * sin(th)
            val py = cy - r * cos(th)
            val major = labeled.any { it == v }
            canvas.save()
            canvas.rotate(Math.toDegrees(th.toDouble()).toFloat(), px, py)
            if (major) {
                tickP.color = Color.WHITE
                canvas.drawLine(px, py, px, py + 10f * d, tickP)
                val t = if (v < 1f) ".5" else v.toInt().toString()
                canvas.drawText(t, px, py - 8f * d, textP)
            } else {
                canvas.drawCircle(px, py + 4f * d, 1.7f * d, dotP)
            }
            canvas.restore()
        }
        tickP.color = valP.color
        tickP.strokeWidth = 2.5f * d
        canvas.drawLine(cx, topY - 6f * d, cx, topY + 14f * d, tickP)
        tickP.strokeWidth = 1.5f * d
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
