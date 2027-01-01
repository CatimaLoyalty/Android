package protect.card_locker

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import protect.card_locker.cardview.LoyaltyCardViewActivity

@RunWith(RobolectricTestRunner::class)
class ListWidgetViewMoreTest {
    @Test
    fun viewMoreOpensCardList() {
        // The widget's "View more" item opens the card screen with no card ID
        val intent = Intent(RuntimeEnvironment.getApplication(), LoyaltyCardViewActivity::class.java)
            .putExtra(LoyaltyCardViewActivity.BUNDLE_SHOW_CARD_LIST, true)

        val activity = Robolectric.buildActivity(LoyaltyCardViewActivity::class.java, intent)
            .create()
            .get()

        assertTrue(activity.isFinishing)
        val next = shadowOf(activity).nextStartedActivity
        assertEquals(MainActivity::class.java.name, next.component?.className)
    }
}
