package protect.card_locker;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.widget.ImageView;

import androidx.annotation.Nullable;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.ResultMetadataType;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;

import java.nio.charset.StandardCharsets;
import java.util.List;

import protect.card_locker.shared.ForegroundColorHelper;


@RunWith(RobolectricTestRunner.class)
public class UtilsTest {
    // Synthetic payload of the same length (178 characters) as the QR code from issue #939
    private static final String QR_PAYLOAD = "https://example.com/loyalty/card?member=0123456789&program=synthetic"
            + "&token=abcdefghijklmnopqrstuvwxyz0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ&check=00112233445566778899aabbccddeeff00";

    private static Bitmap renderBarcode(String value, BarcodeFormat format, @Nullable ErrorCorrectionLevel errorCorrectionLevel) {
        Context context = ApplicationProvider.getApplicationContext();
        ImageView imageView = new ImageView(context);
        imageView.layout(0, 0, 500, 500);

        BarcodeImageWriterTask task = new BarcodeImageWriterTask(context, imageView, value, CatimaBarcode.fromBarcode(format), StandardCharsets.ISO_8859_1, errorCorrectionLevel, null, false, null, false, false);
        Bitmap bitmap = task.call();
        // A failed render returns an empty bitmap, so check the success flag reported to the ImageView
        task.onPostExecute(bitmap);
        assertEquals(format.name(), Boolean.TRUE, imageView.getTag());

        return bitmap;
    }

    private static int[] getPixels(Bitmap bitmap) {
        int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
        bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
        return pixels;
    }

    private static Result decodeQrCode(Bitmap bitmap) throws Exception {
        RGBLuminanceSource source = new RGBLuminanceSource(bitmap.getWidth(), bitmap.getHeight(), getPixels(bitmap));
        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source)));
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void qrCodeIsRenderedWithStoredErrorCorrectionLevel() throws Exception {
        for (ErrorCorrectionLevel errorCorrectionLevel : ErrorCorrectionLevel.values()) {
            Bitmap bitmap = renderBarcode(QR_PAYLOAD, BarcodeFormat.QR_CODE, errorCorrectionLevel);

            Result result = decodeQrCode(bitmap);
            assertEquals(QR_PAYLOAD, result.getText());
            assertEquals(errorCorrectionLevel.name(), result.getResultMetadata().get(ResultMetadataType.ERROR_CORRECTION_LEVEL));

            // Importing the generated image must detect the same level again
            List<ParseResult> parseResults = Utils.getBarcodesFromBitmap(bitmap);
            assertEquals(1, parseResults.size());
            assertTrue(parseResults.get(0).getBarcodeDecoded());
            assertEquals(QR_PAYLOAD, parseResults.get(0).getLoyaltyCard().cardId);
            assertEquals(errorCorrectionLevel, parseResults.get(0).getLoyaltyCard().barcodeErrorCorrectionLevel);
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void qrCodeWithoutStoredErrorCorrectionLevelIsUnchanged() throws Exception {
        Bitmap bitmap = renderBarcode(QR_PAYLOAD, BarcodeFormat.QR_CODE, null);

        Result result = decodeQrCode(bitmap);
        assertEquals(QR_PAYLOAD, result.getText());
        assertEquals(ErrorCorrectionLevel.L.name(), result.getResultMetadata().get(ResultMetadataType.ERROR_CORRECTION_LEVEL));
        assertArrayEquals(getPixels(renderBarcode(QR_PAYLOAD, BarcodeFormat.QR_CODE, ErrorCorrectionLevel.L)), getPixels(bitmap));
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void otherBarcodeFormatsIgnoreErrorCorrectionLevel() {
        BarcodeFormat[] formats = {BarcodeFormat.AZTEC, BarcodeFormat.DATA_MATRIX, BarcodeFormat.PDF_417, BarcodeFormat.CODE_128, BarcodeFormat.EAN_13};
        String[] values = {"CATIMA-TEST-1234", "CATIMA-TEST-1234", "CATIMA-TEST-1234", "CATIMA-TEST-1234", "5901234123457"};

        for (int i = 0; i < formats.length; i++) {
            assertArrayEquals(formats[i].name(), getPixels(renderBarcode(values[i], formats[i], null)), getPixels(renderBarcode(values[i], formats[i], ErrorCorrectionLevel.H)));
        }
    }

    @Test
    public void invalidErrorCorrectionLevelsAreIgnored() {
        CatimaBarcode qrCode = CatimaBarcode.fromBarcode(BarcodeFormat.QR_CODE);
        assertEquals(ErrorCorrectionLevel.Q, Utils.parseErrorCorrectionLevel(qrCode, "Q"));
        assertNull(Utils.parseErrorCorrectionLevel(qrCode, null));
        assertNull(Utils.parseErrorCorrectionLevel(qrCode, ""));
        assertNull(Utils.parseErrorCorrectionLevel(qrCode, "m"));
        assertNull(Utils.parseErrorCorrectionLevel(qrCode, "X"));
        assertNull(Utils.parseErrorCorrectionLevel(null, "H"));
        assertNull(Utils.parseErrorCorrectionLevel(CatimaBarcode.fromBarcode(BarcodeFormat.AZTEC), "H"));

        // Aztec stores its error correction as a percentage
        Result aztecResult = new Result("CATIMA", null, null, BarcodeFormat.AZTEC);
        aztecResult.putMetadata(ResultMetadataType.ERROR_CORRECTION_LEVEL, "23%");
        assertNull(Utils.getQrErrorCorrectionLevel(aztecResult));
        assertNull(Utils.getQrErrorCorrectionLevel(new Result("CATIMA", null, null, BarcodeFormat.QR_CODE)));
    }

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
}
