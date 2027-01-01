package protect.card_locker.cardview

import android.content.Context
import android.util.AttributeSet
import android.view.Surface
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import protect.card_locker.R
import protect.card_locker.preferences.Settings.BarcodePosition

class FullscreenBarcodeLayout(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    private val content by lazy { findViewById<View>(R.id.fullscreen_content) }
    private val backgroundStrip by lazy { findViewById<View>(R.id.fullscreen_background) }
    private val controls by lazy { findViewById<View>(R.id.fullscreen_controls) }
    private var turns = 0

    fun setPosition(position: BarcodePosition, displayRotation: Int): Boolean {
        val resolved = resolveTurns(position, displayRotation)
        if (turns == resolved) return false
        // Beside a square barcode only a quarter of the window width may remain.
        val orientation = if (resolved % 2 == 0) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        findViewById<LinearLayout>(R.id.set_height_layout).orientation = orientation
        findViewById<LinearLayout>(R.id.set_width_layout).orientation = orientation
        turns = resolved
        requestLayout()
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)

        val sideways = turns % 2 != 0
        content.measureExactly(if (sideways) height else width, if (sideways) width else height)
        // The white strip follows the height guideline, including square barcode zoom.
        val strip = backgroundStrip.measuredHeight
        controls.measureExactly(if (sideways) width - strip else width, if (sideways) height else height - strip)
    }

    private fun View.measureExactly(width: Int, height: Int) {
        measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        content.layout(0, 0, content.measuredWidth, content.measuredHeight)
        content.pivotX = 0f
        content.pivotY = 0f
        content.rotation = turns * 90f
        content.translationX = if (turns == 1 || turns == 2) width.toFloat() else 0f
        content.translationY = if (turns == 2 || turns == 3) height.toFloat() else 0f

        val x = if (turns == 3) backgroundStrip.height else 0
        val y = if (turns == 0) backgroundStrip.height else 0
        controls.layout(x, y, x + controls.measuredWidth, y + controls.measuredHeight)
    }

    companion object {
        // Clockwise quarter turns from the window's top edge.
        internal fun resolveTurns(position: BarcodePosition, displayRotation: Int): Int {
            val natural = when (position) {
                BarcodePosition.AUTOMATIC -> return 0
                BarcodePosition.TOP -> 0
                BarcodePosition.RIGHT -> 1
                BarcodePosition.BOTTOM -> 2
                BarcodePosition.LEFT -> 3
            }
            val rotation = when (displayRotation) {
                Surface.ROTATION_90 -> 1
                Surface.ROTATION_180 -> 2
                Surface.ROTATION_270 -> 3
                else -> 0
            }
            return (natural - rotation + 4) % 4
        }
    }
}
