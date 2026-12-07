package com.facebeauty.sample

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import com.facebeauty.BeautyCatalog
import com.facebeauty.BeautyConfig
import com.facebeauty.BeautyImageProcessor
import com.facebeauty.BeautyPanelView
import com.facebeauty.BeautyParams
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * The live panel over a still photo instead of the camera, for screenshots and demos:
 * adb shell am start -n com.facebeauty.sample/.DemoRenderActivity --es panel demo/bd_f/060.png
 * Optional: --es tab FILTER (or LIVE_SKIN, LIVE_RESHAPE, LIVE_MAKEUP, LIVE_IMAGE).
 * Every change re-renders the photo.
 */
object PanelShowcase {

    fun show(activity: Activity, image: String, tab: String?) {
        val photo = BitmapFactory.decodeFile(File(activity.filesDir, image).path) ?: return
        val view = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(photo)
        }
        val panel = BeautyPanelView(activity) // opens in live mode
        panel.setFilterPreview(facePreview(photo))
        tab?.let { panel.selectCategory(BeautyCatalog.Category.valueOf(it)) }
        val root = FrameLayout(activity).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(view, FrameLayout.LayoutParams(-1, -1))
            addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        }
        activity.setContentView(root)

        // Render off the main thread; only the newest params matter.
        val processor = BeautyImageProcessor(activity, BeautyConfig.forPhotos().apply { maxFaces = 1 })
        val worker = Executors.newSingleThreadExecutor()
        val wanted = AtomicReference<BeautyParams>()
        fun render(p: BeautyParams) {
            wanted.set(p.copy())
            worker.execute {
                val next = wanted.getAndSet(null) ?: return@execute
                val out = processor.process(photo, next)
                activity.runOnUiThread { view.setImageBitmap(out) }
            }
        }
        panel.setListener { render(it) }
        render(panel.params)
    }

    /** A square crop around the upper middle of the photo, where the face is, for filter thumbnails. */
    private fun facePreview(photo: Bitmap): Bitmap {
        val side = minOf(photo.width, photo.height) * 6 / 10
        val x = (photo.width - side) / 2
        val y = (photo.height * 0.42f - side / 2f).toInt().coerceIn(0, photo.height - side)
        return Bitmap.createScaledBitmap(Bitmap.createBitmap(photo, x, y, side, side), 96, 96, true)
    }
}
