package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.content.res.TypedArray;
import android.graphics.Color;

import androidx.test.core.app.ActivityScenario;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.math.BigDecimal;
import java.text.ParseException;
import java.util.Currency;
import java.util.Locale;

import protect.card_locker.shared.ForegroundColorHelper;


@RunWith(RobolectricTestRunner.class)
public class UtilsTest {
    /**
     * Ensure all the default card colours (used when a user has not chosen a card colour) use white foreground text
     */
    @Test
    public void allDefaultCardColoursHaveWhiteForegroundTest() {
        try(ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                TypedArray colors = activity.getApplicationContext().getResources().obtainTypedArray(R.array.letter_tile_colors);

                for (int i = 0; i < colors.length(); i++) {
                    // Grab white as fallback so that if the retrieval somehow fails the test is guaranteed to fail because a white background will have black foreground
                    int color = colors.getColor(i, Color.WHITE);
                    assertFalse(ForegroundColorHelper.Companion.needsDarkForeground(color));
                }
            });
        }
    }

    @Test
    public void parseBalanceRoundsToCurrencyDecimals() throws ParseException {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.US);
            Currency usd = Currency.getInstance("USD");

            assertEquals(new BigDecimal("0.00"), Utils.parseBalance("0.004", usd));
            assertEquals(new BigDecimal("1.01"), Utils.parseBalance("1.005", usd));
            assertEquals(new BigDecimal("1.25"), Utils.parseBalance("1.25", usd));
        } finally {
            Locale.setDefault(previous);
        }
    }


    @Test
    public void parseBalanceRoundsPointsToWholeNumbers() throws ParseException {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.US);

            assertEquals(new BigDecimal("1"), Utils.parseBalance("0.5", null));
            assertEquals(new BigDecimal("0"), Utils.parseBalance("0.4", null));
            assertEquals(new BigDecimal("12"), Utils.parseBalance("12", null));
        } finally {
            Locale.setDefault(previous);
        }
    }
}
