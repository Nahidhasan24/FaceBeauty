package com.facebeauty.sample

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.facebeauty.BeautyCatalog
import com.facebeauty.BeautyConfig
import com.facebeauty.BeautyParams
import com.facebeauty.livekit.BeautyVideoProcessor
import livekit.org.webrtc.EglBase
import livekit.org.webrtc.PeerConnectionFactory
import livekit.org.webrtc.TextureBufferImpl
import livekit.org.webrtc.ThreadUtils
import livekit.org.webrtc.VideoFrame
import livekit.org.webrtc.YuvConverter
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * The LiveKit pipeline on a real face: frames from files/<dir> are sent at 30 fps to a
 * BeautyVideoProcessor at 24 fps, as a camera would, with a consumer that holds and converts each
 * output frame like LiveKit's preview and encoder; the delivered frame rate is measured.
 * adb shell am start -n com.facebeauty.sample/.DemoRenderActivity --es pipeline demo/bd_f
 */
object PipelineBench {

    private const val TAG = "FaceBeautyBench"
    private const val FRAMES = 300
    private const val INPUT_FPS = 30
    private const val WARMUP = 60

    fun run(context: Context, dir: String): String {
        val files = File(context.filesDir, dir).listFiles { f -> f.name.endsWith(".png") }
            ?.sortedBy { it.name }?.filterIndexed { i, _ -> i % 2 == 0 }?.take(40).orEmpty()
        if (files.isEmpty()) return "no frames in $dir"
        val looks = linkedMapOf<String, () -> BeautyParams>(
            "none" to { BeautyParams.none() },
            "simple default (1.2.0)" to { BeautyCatalog.beautyLevel(BeautyCatalog.DEFAULT_BEAUTY_LEVEL) },
            "live default" to { BeautyCatalog.liveDefaults() },
        )
        // Native WebRTC (I420 conversion in the consumer below).
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context)
            .createInitializationOptions())
        val root = EglBase.create()
        val thread = HandlerThread("bench-source").apply { start() }
        val handler = Handler(thread.looper)
        lateinit var egl: EglBase
        lateinit var yuv: YuvConverter
        val tex = IntArray(files.size)
        var w = 0
        var h = 0
        ThreadUtils.invokeAtFrontUninterruptibly(handler) {
            egl = EglBase.create(root.eglBaseContext, EglBase.CONFIG_PIXEL_BUFFER)
            egl.createDummyPbufferSurface()
            egl.makeCurrent()
            GLES20.glGenTextures(tex.size, tex, 0)
            files.forEachIndexed { i, f ->
                val bmp = BitmapFactory.decodeFile(f.path)
                w = bmp.width
                h = bmp.height
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[i])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                bmp.recycle()
            }
            GLES20.glFinish()
            yuv = YuvConverter()
        }
        // Bitmap rows are top-down; WebRTC texture coordinates are bottom-up.
        val flip = Matrix().apply { preTranslate(0f, 1f); preScale(1f, -1f) }
        val out = StringBuilder("${w}x$h, ${files.size} frames ping-pong, $INPUT_FPS fps in\n")
        try {
            // Consumer like LiveKit's preview and encoder: converts each frame off-thread and holds
            // it for a while; the processor's output can't take the next frame until it is released.
            val consumerThread = HandlerThread("bench-consumer").apply { start() }
            val consumer = Handler(consumerThread.looper)
            for (moving in listOf(true, false)) {
                for ((name, make) in looks) {
                    val processor = BeautyVideoProcessor(context, root, BeautyConfig.forDevice(context))
                    processor.setParams(make())
                    val delivered = AtomicInteger()
                    processor.setSink { f ->
                        delivered.incrementAndGet()
                        f.retain()
                        consumer.post {
                            f.buffer.toI420()?.release()
                            Thread.sleep(20) // an encoder holding the frame
                            f.release()
                        }
                    }
                    processor.onCapturerStarted(true)
                    var faceSeen = 0
                    var measuredFrom = 0L
                    var deliveredAtStart = 0
                    val start = SystemClock.elapsedRealtime()
                    for (i in 0 until FRAMES) {
                        if (i == WARMUP) {
                            measuredFrom = SystemClock.elapsedRealtime()
                            deliveredAtStart = delivered.get()
                        }
                        val period = 2 * tex.size - 2
                        var k = if (moving) i % period else 0
                        if (k >= tex.size) k = period - k
                        val buffer = TextureBufferImpl(w, h, VideoFrame.TextureBuffer.Type.RGB, tex[k], flip,
                            handler, yuv, null)
                        val frame = VideoFrame(buffer, 0, SystemClock.elapsedRealtimeNanos())
                        processor.onFrameCaptured(frame)
                        frame.release()
                        if (i >= WARMUP && processor.hasFace()) faceSeen++
                        val next = start + (i + 1) * 1000L / INPUT_FPS
                        val sleep = next - SystemClock.elapsedRealtime()
                        if (sleep > 0) Thread.sleep(sleep)
                    }
                    val secs = (SystemClock.elapsedRealtime() - measuredFrom) / 1000f
                    val fps = (delivered.get() - deliveredAtStart) / secs
                    val line = String.format(Locale.US,
                        "%-6s %-24s in %4.1f  out %4.1f fps  gl %5.1f ms  landmarks %5.1f ms  face %3d%%",
                        if (moving) "moving" else "still", name, processor.inputFps, fps, processor.frameMs,
                        processor.detectionMs, faceSeen * 100 / (FRAMES - WARMUP))
                    Log.i(TAG, line)
                    out.append(line).append('\n')
                    processor.onCapturerStopped()
                    processor.setSink(null)
                    processor.dispose()
                }
            }
            consumerThread.quitSafely()
        } finally {
            ThreadUtils.invokeAtFrontUninterruptibly(handler) {
                GLES20.glDeleteTextures(tex.size, tex, 0)
                yuv.release()
                egl.release()
            }
            thread.quitSafely()
            root.release()
        }
        return out.toString()
    }
}
