package com.facebeauty.sample

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.SystemClock
import android.util.Log
import com.facebeauty.BeautyCatalog
import com.facebeauty.BeautyConfig
import com.facebeauty.BeautyParams
import com.facebeauty.BeautyRenderer
import com.facebeauty.FaceFrame
import com.facebeauty.FaceTracker
import com.facebeauty.GpuPassTimer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * GPU cost of one frame per look, on a real face (landmarks found once, then fixed).
 * adb shell am start -n com.facebeauty.sample/.DemoRenderActivity --es bench files/demo/bd_f/060.png
 * Results: adb logcat -s FaceBeautyBench
 */
object GpuBench {

    private const val TAG = "FaceBeautyBench"

    /** @param extra more looks by [TestLooks] name (e.g. makeup_party, acne, brows, sticker_cat) */
    fun run(context: Context, image: String, extra: List<String> = emptyList()): String {
        val bmp = BitmapFactory.decodeFile(context.filesDir.resolve(image).path)
            ?: return "no image $image"
        val config = BeautyConfig.forDevice(context)
        val faces = landmarks(context, config, bmp) ?: return "no face in $image"

        val looks = linkedMapOf<String, () -> BeautyParams>(
            "none" to { BeautyParams.none() },
            "simple default (1.2.0)" to { BeautyCatalog.beautyLevel(BeautyCatalog.DEFAULT_BEAUTY_LEVEL) },
            "natural" to { BeautyParams.natural() },
            "live default" to { BeautyCatalog.liveDefaults() },
            "live, no filter" to { BeautyCatalog.liveDefaults().apply { grade = null } },
            "live, whiten skin only" to { BeautyCatalog.liveDefaults().apply { whiteningOverall = 0f } },
            "live, no whiten" to { BeautyCatalog.liveDefaults().apply { whitening = 0f } },
            "live, no smooth" to { BeautyCatalog.liveDefaults().apply { smoothing = 0f } },
            "live, no ruddy" to { BeautyCatalog.liveDefaults().apply { rosy = 0f } },
            "filter only" to {
                BeautyParams.none().apply { BeautyCatalog.find(BeautyCatalog.LIVE_DEFAULT_FILTER)!!.set(this, 0.4f) }
            },
        )

        for (name in TestLooks.expand(extra)) looks[name] = { TestLooks.make(name)!! }

        val gl = Gl(bmp.width, bmp.height)
        val out = StringBuilder("${bmp.width}x${bmp.height} tier ${config.tier}\n")
        try {
            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            val flipV = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f) // bitmap rows are top-down
            val target = BeautyRenderer.Target().apply { framebuffer = 0; width = bmp.width; height = bmp.height }

            // Two rounds, so clock ramp-up and thermal drift show up as round-to-round differences.
            for (round in 1..2) {
                for ((name, make) in looks) {
                    val renderer = BeautyRenderer(config, null)
                    renderer.init()
                    renderer.setFaces(FaceFrame(faces, 0L))
                    renderer.setParams(make())
                    repeat(15) { renderer.render(tex[0], false, flipV, bmp.width, bmp.height, target) }
                    GLES20.glFinish()
                    val n = 60
                    val times = LongArray(n)
                    for (i in 0 until n) {
                        val t0 = SystemClock.elapsedRealtimeNanos()
                        renderer.render(tex[0], false, flipV, bmp.width, bmp.height, target)
                        GLES20.glFinish()
                        times[i] = SystemClock.elapsedRealtimeNanos() - t0
                    }
                    // Per pass (GPU timer queries), on separate frames so the queries don't skew the above.
                    val timer = GpuPassTimer()
                    renderer.setPassTimer(timer)
                    repeat(20) {
                        renderer.render(tex[0], false, flipV, bmp.width, bmp.height, target)
                        timer.collect()
                    }
                    renderer.setPassTimer(null)
                    timer.release()
                    renderer.release()
                    times.sort()
                    val line = String.format(Locale.US, "r%d %-24s p50 %5.2f ms  p90 %5.2f ms  | %s",
                        round, name, times[n / 2] / 1e6, times[n * 9 / 10] / 1e6, timer.summary())
                    Log.i(TAG, line)
                    out.append(line).append('\n')
                }
            }
            GLES20.glDeleteTextures(1, tex, 0)
        } finally {
            gl.release()
        }
        return out.toString()
    }

    private fun landmarks(context: Context, config: BeautyConfig, bmp: Bitmap): Array<FloatArray>? {
        val tracker = FaceTracker(context, config)
        try {
            val rgba = ByteBuffer.allocateDirect(bmp.width * bmp.height * 4).order(ByteOrder.nativeOrder())
            bmp.copyPixelsToBuffer(rgba)
            val deadline = SystemClock.uptimeMillis() + 10_000
            var t = 1L
            while (SystemClock.uptimeMillis() < deadline) {
                rgba.rewind()
                if (tracker.isIdle()) tracker.submit(rgba, bmp.width, bmp.height, t++ * 33_000_000L)
                val f = tracker.latest
                if (f != null && f.faces.isNotEmpty() && t > 10) return f.faces
                Thread.sleep(30)
            }
            return null
        } finally {
            tracker.close()
        }
    }

    /** Offscreen GLES context with a window-sized pbuffer as framebuffer 0. */
    private class Gl(w: Int, h: Int) {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val context: android.opengl.EGLContext
        val surface: android.opengl.EGLSurface

        init {
            val v = IntArray(2)
            EGL14.eglInitialize(display, v, 0, v, 1)
            val configs = arrayOfNulls<EGLConfig>(1)
            val n = IntArray(1)
            val attrs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, 0x40 /* EGL_OPENGL_ES3_BIT */, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE,
            )
            EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, n, 0)
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
            surface = EGL14.eglCreatePbufferSurface(display, configs[0],
                intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE), 0)
            EGL14.eglMakeCurrent(display, surface, surface, context)
        }

        fun release() {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
        }
    }
}
