package com.facebeauty.sample

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.content.Intent
import android.media.PlaybackParams
import android.os.Build
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.facebeauty.BeautyConfig
import com.facebeauty.BeautyGLView
import com.facebeauty.BeautyPanelView
import com.facebeauty.BeautyParams
import com.facebeauty.StickerPanelView
import java.io.File
import java.util.Locale

/**
 * The live pipeline on a video instead of the camera: the video plays (looped, muted) into
 * [BeautyGLView]'s input surface exactly like camera frames, so tracking, frame pacing and every
 * effect run as in a live stream. Use it to try effects on a known face, compare looks, or measure
 * the frame rate.
 *
 * From the app: the "Video" button picks a video from the gallery. With the live panel and a
 * "Stickers" button, every effect can be tried by hand.
 *
 * Scripted, for recordings and frame-rate checks (the video can be any path the app can read; the
 * app's external files folder needs no permission):
 * ```
 * adb push face.mp4 /sdcard/Android/data/com.facebeauty.sample/files/video.mp4
 * adb shell am start -n com.facebeauty.sample/.VideoLiveActivity \
 *     --es looks default,makeup,stickers --ei seconds 4 --ei startMs 150000
 * adb logcat -s FaceBeautyLive      # one line per look with its fps, then DONE
 * ```
 * The same lines go to `files/live/report.txt` in the app's external folder; with
 * `--ez capture true` each look's output frame is saved there too (`<look>.jpg`).
 * `looks` takes names and groups from [TestLooks] (skin, image, makeup, brows, stickers, all).
 * Each look runs for `seconds`, from `startMs` into the video, with its name and the frame rate on
 * screen; the panels are hidden.
 *
 * Lab bar (interactive mode, top of the screen), for checking by eye that effects stay on the face:
 * Clip (cycles the .mp4 files in the app's external files folder), Speed (1x, 0.5x, 0.25x, pause),
 * +1 frame (while paused), Dots (the landmarks each frame is drawn with: lips red, eyes cyan, brows
 * yellow), Flow (optical-flow tracking on/off), Det (simulated detection time: the device's own,
 * or 55/80/100 ms like a budget phone), Panel (hide the panels to see the whole face) and Shot
 * (saves the rendered frame to `files/lab/`). Flow and Det restart the activity with the same
 * look, clip and position.
 */
class VideoLiveActivity : ComponentActivity() {

    private lateinit var glView: BeautyGLView
    private lateinit var panel: BeautyPanelView
    private lateinit var stickerPanel: StickerPanelView
    private lateinit var label: TextView
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var inputSurface: Surface? = null
    private var inputTexture: SurfaceTexture? = null
    private var videoW = 0
    private var videoH = 0
    private var resumed = false
    private var sticker: String? = null
    private var lookName = "panel"
    private var scripted = false
    private var dots = false
    private var speed = 1f
    private val speeds = listOf(1f, 0.5f, 0.25f, 0f)
    private lateinit var labBar: View
    private val ticker = object : Runnable {
        override fun run() {
            label.text = if (scripted) status() else status() + "\n" + labStatus()
            main.postDelayed(this, 500)
        }
    }
    /**
     * Pipeline stats once a second (adb logcat -s FacePerf), tagged with the current look; in
     * script mode also appended to files/live/stats.txt (vivo hides release builds' logcat).
     */
    private var statsFile: File? = null
    private var truthFile: File? = null
    private val statsLogger = object : Runnable {
        override fun run() {
            val line = "FacePerf: $lookName | ${glView.stats}"
            Log.i("FacePerf", line.substringAfter(": "))
            statsFile?.appendText(line + "\n")
            // --ez truth true: per-frame landmark error against an independent detection.
            truthFile?.let { f ->
                val rows = glView.takeTruthRows()
                if (rows.isNotEmpty()) f.appendText(rows.lineSequence().filter { it.isNotBlank() }
                    .joinToString("") { "$lookName,$it\n" })
            }
            main.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // --ez sustained true: ask for sustained-performance clocks where the device offers them.
        val pm = getSystemService(android.os.PowerManager::class.java)
        Log.i(TAG, "sustained performance mode supported: ${pm.isSustainedPerformanceModeSupported}")
        if (intent.getBooleanExtra("sustained", false) && pm.isSustainedPerformanceModeSupported) {
            window.setSustainedPerformanceMode(true)
        }

        glView = BeautyGLView(this).apply {
            // Tuning overrides for measurements: --ei previewDelayMs, --ez gpu, --ei detectionSize, --ef stillDriftPx,
            // --ei detectionHintMs, --ei renderHintMs (0 = no performance hint), --ez flow (optical-flow
            // tracking, 1 frame behind; false = the delayed preview), --ei simDetectMs (testing: every
            // detection takes at least this long, e.g. 55-100 on an emulator to act like a budget phone).
            config = BeautyConfig.forDevice(this@VideoLiveActivity).apply {
                maxPreviewDelayMs = intent.getIntExtra("previewDelayMs", maxPreviewDelayMs)
                useGpuDelegate = intent.getBooleanExtra("gpu", useGpuDelegate)
                detectionSize = intent.getIntExtra("detectionSize", detectionSize)
                stillFaceDriftPx = intent.getFloatExtra("stillDriftPx", stillFaceDriftPx)
                detectionHintMs = intent.getIntExtra("detectionHintMs", detectionHintMs)
                renderHintMs = intent.getIntExtra("renderHintMs", renderHintMs)
                flowTracking = intent.getBooleanExtra("flow", flowTracking)
                simulatedDetectionMs = intent.getIntExtra("simDetectMs", simulatedDetectionMs)
            }
            setMirror(false) // a video is not a selfie preview
            if (intent.getBooleanExtra("truth", false)) setTruthProbe(true)
        }
        panel = BeautyPanelView(this) // live mode
        intent.getStringExtra("params")?.let { panel.setParams(BeautyParams.fromJson(it)) }
        sticker = intent.getStringExtra("sticker")
        dots = intent.getBooleanExtra("dots", false)
        speed = intent.getFloatExtra("speed", 1f)
        glView.setDebugLandmarks(dots)
        stickerPanel = StickerPanelView(this).apply { visibility = View.GONE }
        label = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            setBackgroundColor(0x99000000.toInt())
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        panel.setListener { apply(it) }
        stickerPanel.setListener { id ->
            sticker = id
            apply(panel.params)
        }
        val stickers = Button(this).apply {
            text = "Stickers"
            isAllCaps = false
            setOnClickListener {
                val show = stickerPanel.visibility != View.VISIBLE
                stickerPanel.visibility = if (show) View.VISIBLE else View.GONE
                panel.visibility = if (show) View.GONE else View.VISIBLE
            }
        }
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(stickers, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
            addView(panel, LinearLayout.LayoutParams(-1, -2))
            addView(stickerPanel, LinearLayout.LayoutParams(-1, -2))
        }
        labBar = labBar(sheet)
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(glView, FrameLayout.LayoutParams(-1, -1))
            addView(labBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = dp(28) })
            addView(label, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
                topMargin = dp(76); marginStart = dp(8)
            })
            addView(sheet, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        })

        val source = intent.data ?: intent.getStringExtra("video")?.let { Uri.fromFile(resolve(it)) }
            ?: Uri.fromFile(File(getExternalFilesDir(null), "video.mp4"))
        val looks = intent.getStringExtra("looks")?.split(",")?.map { it.trim() }
        scripted = looks != null
        if (scripted) {
            sheet.visibility = View.GONE
            labBar.visibility = View.GONE
        }
        apply(panel.params)
        start(source) { if (looks != null) runScript(TestLooks.expand(looks)) }
        main.post(ticker)
        main.postDelayed(statsLogger, 1000)
    }

    /** Video into the beauty view's input surface, looped and muted. */
    private fun start(source: Uri, onPlaying: () -> Unit) {
        val (w, h) = try {
            MediaMetadataRetriever().run {
                setDataSource(this@VideoLiveActivity, source)
                val size = (extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0) to
                        (extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0)
                release()
                size
            }
        } catch (e: Exception) {
            0 to 0
        }
        if (w <= 0 || h <= 0) {
            label.text = "Cannot read video: $source"
            Log.e(TAG, "cannot read $source")
            return
        }
        videoW = w
        videoH = h
        attachInput { surface ->
            player = MediaPlayer().apply {
                setDataSource(this@VideoLiveActivity, source)
                setSurface(surface)
                isLooping = true
                setVolume(0f, 0f)
                setOnPreparedListener {
                    it.seekTo(intent.getIntExtra("startMs", 0))
                    it.start()
                    if (!scripted) setSpeed(speed)
                    onPlaying()
                }
                prepareAsync()
            }
        }
    }

    /**
     * A fresh input surface from the beauty view, moved to the player if it is already playing.
     * Needed again after onResume: the view's GL context (and with it the input) can be recreated.
     */
    private fun attachInput(then: (Surface) -> Unit = {}) {
        glView.requestInputSurface(videoW, videoH) { st ->
            if (isDestroyed) return@requestInputSurface
            val old = inputSurface
            val oldTexture = inputTexture
            val surface = Surface(st)
            inputSurface = surface
            inputTexture = st
            player?.setSurface(surface)
            old?.release()
            oldTexture?.let { glView.releaseInputSurface(it) }
            then(surface)
        }
    }

    /** Each look for `seconds`, from the same point in the video, logging its frame rate. */
    private fun runScript(names: List<String>) {
        val seconds = intent.getIntExtra("seconds", 4)
        val startMs = intent.getIntExtra("startMs", 0)
        val capture = intent.getBooleanExtra("capture", false)
        val outDir = File(getExternalFilesDir(null), "live").apply { mkdirs() }
        val report = File(outDir, "report.txt").apply { writeText("") }
        statsFile = File(outDir, "stats.txt").apply { writeText("") }
        if (intent.getBooleanExtra("truth", false)) {
            truthFile = File(outDir, "truth.csv").apply { writeText("look," + BeautyGLView.truthHeader() + "\n") }
        }
        fun log(line: String) {
            Log.i(TAG, line)
            report.appendText(line + "\n")
        }
        fun step(i: Int) {
            if (i >= names.size) {
                log("DONE")
                lookName = "DONE"
                return
            }
            val name = names[i]
            lookName = name
            player?.seekTo(startMs)
            glView.setParams(TestLooks.make(name)!!)
            // With --ez capture true: the output frame one second before the look ends, as
            // rendered (camera resolution, no UI), for checking the effect itself.
            if (capture) main.postDelayed({
                glView.capture { bmp ->
                    File(outDir, "$name.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    bmp.recycle()
                }
            }, seconds * 1000L - 1000L)
            // The frame rate is read at the end, after the look (and any sticker art) settled.
            main.postDelayed({
                log(String.format(Locale.US, "%-24s %5.1f fps  det %5.1f ms  face %b",
                    name, glView.fps, glView.detectionMs, glView.hasFace()))
                step(i + 1)
            }, seconds * 1000L)
        }
        log("START ${names.size} looks, ${seconds}s each")
        step(0)
    }

    // ------------------------------------------------------------------ lab bar

    private fun labBar(sheet: View): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        fun button(text: String, onClick: (Button) -> Unit) = Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 12f
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener { onClick(this) }
            row.addView(this, LinearLayout.LayoutParams(-2, dp(40)).apply { marginEnd = dp(4) })
        }
        val clips = clips()
        val current = File(intent.getStringExtra("video") ?: "video.mp4").name
        button("Clip: ${current.removeSuffix(".mp4")}") {
            if (clips.isEmpty()) return@button
            val next = clips[(clips.indexOf(current) + 1) % clips.size]
            restart { putExtra("video", next); putExtra("startMs", 0) }
        }
        button(speedText()) { b ->
            speed = speeds[(speeds.indexOf(speed).coerceAtLeast(0) + 1) % speeds.size]
            setSpeed(speed)
            b.text = speedText()
        }
        button("+1 frame") {
            val p = player ?: return@button
            if (speed != 0f) return@button
            val to = p.currentPosition + 33L
            if (Build.VERSION.SDK_INT >= 26) p.seekTo(to, MediaPlayer.SEEK_CLOSEST) else p.seekTo(to.toInt())
        }
        button(if (dots) "Dots: on" else "Dots: off") { b ->
            dots = !dots
            glView.setDebugLandmarks(dots)
            b.text = if (dots) "Dots: on" else "Dots: off"
        }
        button(if (glView.config.flowTracking) "Flow: on" else "Flow: off") {
            restart { putExtra("flow", !glView.config.flowTracking) }
        }
        val sim = glView.config.simulatedDetectionMs
        button(if (sim > 0) "Det: $sim ms" else "Det: real") {
            val steps = listOf(0, 55, 80, 100)
            val next = steps[(steps.indexOf(sim).coerceAtLeast(0) + 1) % steps.size]
            restart { putExtra("simDetectMs", next) }
        }
        button("Panel") { sheet.visibility = if (sheet.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        var shots = 0
        button("Shot") {
            val dir = File(getExternalFilesDir(null), "lab").apply { mkdirs() }
            val name = String.format(Locale.US, "shot_%03d.jpg", ++shots + (System.currentTimeMillis() / 1000 % 100000) * 1000)
            glView.capture { bmp ->
                File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                bmp.recycle()
                main.post { label.text = "saved lab/$name" }
            }
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(0x66000000)
            addView(row)
        }
    }

    private fun speedText() = if (speed == 0f) "Speed: pause" else "Speed: ${if (speed == 1f) "1" else speed.toString()}x"

    private fun setSpeed(s: Float) {
        val p = player ?: return
        try {
            if (s == 0f) {
                p.pause()
            } else {
                p.playbackParams = (p.playbackParams ?: PlaybackParams()).setSpeed(s)
                if (!p.isPlaying) p.start()
            }
        } catch (e: Exception) {
            Log.w(TAG, "speed $s: $e")
        }
    }

    /** The .mp4 files in the app's external files folder. */
    private fun clips(): List<String> =
        getExternalFilesDir(null)?.listFiles { f -> f.isFile && f.name.endsWith(".mp4") }
            ?.map { it.name }?.sorted() ?: emptyList()

    /** Starts this activity again with changed extras, keeping the look, clip and position. */
    private fun restart(change: Intent.() -> Unit) {
        val i = Intent(intent).apply {
            putExtra("params", panel.params.toJson())
            putExtra("sticker", sticker)
            putExtra("dots", dots)
            putExtra("speed", speed)
            putExtra("startMs", player?.currentPosition ?: 0)
            change()
        }
        finish()
        overridePendingTransition(0, 0)
        startActivity(i)
        overridePendingTransition(0, 0)
    }

    private fun labStatus(): String {
        val c = glView.config
        return String.format(Locale.US, "flow %s  |  det %s  |  behind %d  |  %s",
            if (c.flowTracking) "on" else "off",
            if (c.simulatedDetectionMs > 0) "sim ${c.simulatedDetectionMs} ms" else "real",
            glView.previewDelayFrames, speedText())
    }

    private fun apply(p: BeautyParams) {
        glView.setParams(p.copy().also { it.sticker = sticker })
    }

    private fun status() = String.format(Locale.US, "%s  |  %.1f fps  |  det %.1f ms  |  %s",
        lookName, glView.fps, glView.detectionMs, if (glView.hasFace()) "face" else "no face")

    private fun resolve(path: String): File =
        if (path.startsWith("/")) File(path) else File(getExternalFilesDir(null), path)

    override fun onResume() {
        super.onResume()
        glView.onResume()
        if (resumed && player != null) attachInput()
        resumed = true
        player?.start()
    }

    override fun onPause() {
        player?.pause()
        glView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        inputSurface?.release()
        glView.release()
        super.onDestroy()
    }

    private fun dp(v: Int) = Math.round(v * resources.displayMetrics.density)

    private companion object {
        const val TAG = "FaceBeautyLive"
    }
}
