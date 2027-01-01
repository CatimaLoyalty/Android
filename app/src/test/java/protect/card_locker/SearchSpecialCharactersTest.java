package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;

import com.google.zxing.BarcodeFormat;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

/**
 * Searching must never crash, whatever characters the user types (issue #3484).
 */
@RunWith(RobolectricTestRunner.class)
public class SearchSpecialCharactersTest {
    private SQLiteDatabase mDatabase;

    @Before
    public void setUp() {
        Activity activity = Robolectric.setupActivity(MainActivity.class);
        mDatabase = TestHelpers.getEmptyDb(activity).getWritableDatabase();
        insertCard(activity, "-1 Store");
        insertCard(activity, "Shop");
    }

    private void insertCard(Activity activity, String store) {
        DBHelper.insertLoyaltyCard(mDatabase, activity, store, "note", null, null, new BigDecimal("0"), null, "cardId", null, CatimaBarcode.fromBarcode(BarcodeFormat.UPC_A), StandardCharsets.ISO_8859_1, Color.BLACK, 0, null, 0);
    }

    private int searchCount(String filter) {
        try (Cursor cursor = DBHelper.getLoyaltyCardCursor(mDatabase, filter, DBHelper.LoyaltyCardArchiveFilter.All)) {
            return cursor.getCount();
        }
    }

    @Test
    public void searchStartingWithMinusDoesNotCrash() {
        assertEquals(1, searchCount("-1"));
    }

    @Test
    public void searchWithQueryCharactersDoesNotCrash() {
        String[] filters = {"-", "\"", "a\"b", "*", "(", ")", "OR", "AND", "NOT", "-shop", "shop -", "^", ":"};
        for (String filter : filters) {
            // Only checks that no SQLiteException is thrown
            searchCount(filter);
        }
    }

    @Test
    public void normalSearchStillWorks() {
        assertEquals(1, searchCount("sho"));
        assertEquals(1, searchCount("sto"));
        assertEquals(1, searchCount("1 sto"));
        assertEquals(2, searchCount(""));
        assertEquals(0, searchCount("xyz"));
    }

    @Test
    public void buildFtsMatchQuery() {
        assertEquals("\"-1*\"", DBHelper.buildFtsMatchQuery("-1"));
        assertEquals("\"a*\" \"b*\"", DBHelper.buildFtsMatchQuery("  a   b "));
        assertEquals("\"a*\" \"b*\"", DBHelper.buildFtsMatchQuery("a\"b"));
        assertNull(DBHelper.buildFtsMatchQuery("\""));
        assertNull(DBHelper.buildFtsMatchQuery("   "));
    }
}
