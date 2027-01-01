package protect.card_locker.cardview

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.Surface
import android.view.View.MeasureSpec
import androidx.preference.PreferenceManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import protect.card_locker.R
import protect.card_locker.databinding.LoyaltyCardViewLayoutBinding
import protect.card_locker.preferences.Settings
import protect.card_locker.preferences.Settings.BarcodePosition

@RunWith(RobolectricTestRunner::class)
class FullscreenBarcodeLayoutTest {
    private val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme_NoActionBar)
    private val binding by lazy { LoyaltyCardViewLayoutBinding.inflate(LayoutInflater.from(context)) }

    @Test
    fun naturalEdgesFollowDisplayRotationWhileAutomaticStaysAtWindowTop() {
        val rotations = listOf(Surface.ROTATION_0, Surface.ROTATION_90, Surface.ROTATION_180, Surface.ROTATION_270)
        val expected = mapOf(
            BarcodePosition.TOP to listOf(0, 3, 2, 1),
            BarcodePosition.RIGHT to listOf(1, 0, 3, 2),
            BarcodePosition.BOTTOM to listOf(2, 1, 0, 3),
            BarcodePosition.LEFT to listOf(3, 2, 1, 0),
            BarcodePosition.AUTOMATIC to listOf(0, 0, 0, 0),
        )
        for ((position, turns) in expected) {
            assertEquals(position.name, turns, rotations.map { FullscreenBarcodeLayout.resolveTurns(position, it) })
        }
    }

    private fun resize(width: Int, height: Int) {
        binding.fullscreenLayout.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        binding.fullscreenLayout.layout(0, 0, width, height)
    }

    @Test
    fun quarterTurnsSwapDimensionsAndKeepControlsOutsideWhiteStrip() = with(binding) {
        scalerStartwidthguideline.setGuidelinePercent(0f)
        fullscreenLayout.setPosition(BarcodePosition.TOP, Surface.ROTATION_90)
        resize(800, 400)
        assertEquals(400, fullscreenContent.measuredWidth)
        assertEquals(800, fullscreenContent.measuredHeight)
        assertEquals(400, fullscreenImage.width)
        assertEquals(400, fullscreenImage.height)
        assertEquals(270f, fullscreenContent.rotation)
        assertEquals(400f, fullscreenContent.translationY)
        assertEquals(400, fullscreenControls.left)

        resize(1000, 600)
        assertEquals(600, fullscreenImage.width)
        assertEquals(500, fullscreenImage.height)
        assertEquals(600f, fullscreenContent.translationY)
        assertEquals(500, fullscreenControls.left)

        fullscreenLayout.setPosition(BarcodePosition.TOP, Surface.ROTATION_270)
        resize(1000, 600)
        assertEquals(90f, fullscreenContent.rotation)
        assertEquals(1000f, fullscreenContent.translationX)
        assertEquals(0f, fullscreenContent.translationY)
        assertEquals(500, fullscreenControls.right)
        assertEquals(0f, fullscreenControls.rotation)
    }

    @Test
    fun automaticClearsBottomPlacementAndRestoresControlsBelowBarcode() = with(binding) {
        scalerGuideline.setGuidelinePercent(0.75f)
        fullscreenLayout.setPosition(BarcodePosition.TOP, Surface.ROTATION_180)
        resize(400, 800)
        assertEquals(180f, fullscreenContent.rotation)
        assertEquals(200, fullscreenControls.bottom)

        fullscreenLayout.setPosition(BarcodePosition.AUTOMATIC, Surface.ROTATION_180)
        resize(400, 800)
        assertEquals(0f, fullscreenContent.rotation)
        assertEquals(0f, fullscreenContent.translationX)
        assertEquals(0f, fullscreenContent.translationY)
        assertEquals(600, fullscreenControls.top)
        assertEquals(800, fullscreenControls.bottom)
    }

    @Test
    fun positionDefaultsToAutomaticForMissingAndUnknownValues() {
        val settings = Settings(context)
        assertEquals(BarcodePosition.AUTOMATIC, settings.fullscreenBarcodePosition)
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val key = context.getString(R.string.settings_key_fullscreen_barcode_position)
        preferences.edit().putString(key, "left").apply()
        assertEquals(BarcodePosition.LEFT, settings.fullscreenBarcodePosition)
        preferences.edit().putString(key, "unknown").apply()
        assertEquals(BarcodePosition.AUTOMATIC, settings.fullscreenBarcodePosition)
    }
}
