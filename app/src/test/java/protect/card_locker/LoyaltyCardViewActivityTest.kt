package protect.card_locker

import android.app.Activity
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.View.OnFocusChangeListener
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.bottomappbar.BottomAppBar
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputLayout
import com.google.zxing.BarcodeFormat
import com.google.zxing.client.android.Intents
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLog
import protect.card_locker.cardimageview.LoyaltyCardImageViewActivity
import protect.card_locker.cardview.LoyaltyCardViewActivity
import java.io.IOException
import java.math.BigDecimal
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.text.DateFormat
import java.text.ParseException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Currency
import java.util.Date
import java.util.TimeZone

private const val BARCODE_DATA = "428311627547"
private const val EAN_BARCODE_DATA = "4763705295336"

@RunWith(RobolectricTestRunner::class)
class LoyaltyCardViewActivityTest {
    private val barcodeType: CatimaBarcode = CatimaBarcode.fromBarcode(BarcodeFormat.UPC_A)
    private val activityControllers = mutableListOf<ActivityController<out Activity>>()
    private val dbHelpers = mutableListOf<DBHelper>()

    private val eanBarcodeType: CatimaBarcode = CatimaBarcode.fromBarcode(BarcodeFormat.EAN_13)

    private enum class ViewMode {
        ADD_CARD, VIEW_CARD, UPDATE_CARD,
    }

    private enum class FieldTypeView {
        TextView, TextInputLayout, ImageView
    }

    @Before
    fun setUp() {

        // Output logs emitted during tests so they may be accessed
        ShadowLog.stream = System.out
    }

    @After
    fun tearDown() {
        for (index in activityControllers.indices.reversed()) {
            val activityController = activityControllers[index]
            try {
                activityController.pause().stop().destroy()
            } catch (_: RuntimeException) {
                try {
                    activityController.destroy()
                } catch (_: RuntimeException) {
                }
            }
        }
        activityControllers.clear()

        for (index in dbHelpers.indices.reversed()) {
            try {
                dbHelpers[index].close()
            } catch (_: RuntimeException) {
            }
        }
        dbHelpers.clear()
    }

    /**
     * Register a handler in the package manager for a image capture intent
     */
    private fun registerMediaStoreIntentHandler() {

        // Add something that will 'handle' the media capture intent
        val context = ApplicationProvider.getApplicationContext<Context>()
        val packageManager = context.packageManager

        val info = ResolveInfo()
        info.isDefault = true

        val applicationInfo = ApplicationInfo()
        applicationInfo.packageName = "does.not.matter"
        info.activityInfo = ActivityInfo()
        info.activityInfo.applicationInfo = applicationInfo
        info.activityInfo.name = "DoesNotMatter"

        val intent = Intent(Intents.Scan.ACTION)

        @Suppress("DEPRECATION") Shadows.shadowOf(packageManager)
            .addResolveInfoForIntent(intent, info)
    }

    /**
     * Save a loyalty card and check that the database contains the
     * expected values
     */
    @Throws(ParseException::class)
    private fun saveLoyaltyCardWithArguments(
        activity: Activity,
        validFrom: String,
        expiry: String,
        balance: BigDecimal,
        balanceType: String,
        barcodeId: String,
        barcodeType: String,
        creatingNewCard: Boolean,
    ) {
        val store = "store"
        val note = "note"
        val cardId = BARCODE_DATA
        val barcodeEncoding = "ISO-8859-1"

        DBHelper(activity).use { dbHelper ->
            val database = dbHelper.writableDatabase
            if (creatingNewCard) {
                assertEquals(0, DBHelper.getLoyaltyCardCount(database))
            } else {
                assertEquals(1, DBHelper.getLoyaltyCardCount(database))
            }

            val storeField = activity.findViewById<EditText>(R.id.storeNameEdit)
            val noteField = activity.findViewById<EditText>(R.id.noteEdit)
            val validFromView = activity.findViewById<TextInputLayout>(R.id.validFromView)
            val expiryView = activity.findViewById<TextInputLayout>(R.id.expiryView)
            val balanceView = activity.findViewById<EditText>(R.id.balanceField)
            val balanceCurrencyField = activity.findViewById<EditText>(R.id.balanceCurrencyField)
            val cardIdField = activity.findViewById<TextView>(R.id.cardIdView)
            val barcodeIdField = activity.findViewById<TextView>(R.id.barcodeIdField)
            val barcodeTypeField = activity.findViewById<TextView>(R.id.barcodeTypeField)
            val barcodeEncodingField = activity.findViewById<TextView>(R.id.barcodeEncodingField)

            storeField.setText(store)
            noteField.setText(note)
            validFromView.tag = validFrom
            expiryView.tag = expiry
            balanceView.setText(balance.toPlainString())
            balanceCurrencyField.setText(balanceType)
            cardIdField.text = cardId
            barcodeIdField.text = barcodeId
            barcodeTypeField.text = barcodeType
            barcodeEncodingField.text = barcodeEncoding

            assertFalse(activity.isFinishing)
            activity.findViewById<View>(R.id.fabSave).performClick()
            assertTrue(activity.isFinishing)

            assertEquals(1, DBHelper.getLoyaltyCardCount(database))

            val card = DBHelper.getLoyaltyCard(activity, database, 1)
            assertEquals(store, card.store)
            assertEquals(note, card.note)
            assertEquals(balance, card.balance)

            // The special "Any date" string shouldn't actually be written to the loyalty card
            if (validFrom == activity.getString(R.string.anyDate)) {
                assertNull(card.validFrom)
            } else {
                assertEquals(DateFormat.getDateInstance().parse(validFrom), card.validFrom)
            }

            // The special "Never" string shouldn't actually be written to the loyalty card
            if (expiry == activity.getString(R.string.never)) {
                assertNull(card.expiry)
            } else {
                assertEquals(DateFormat.getDateInstance().parse(expiry), card.expiry)
            }

            // The special "Points" string shouldn't actually be written to the loyalty card
            if (balanceType == activity.getString(R.string.points)) {
                assertNull(card.balanceType)
            } else {
                assertEquals(Currency.getInstance(balanceType), card.balanceType)
            }
            assertEquals(cardId, card.cardId)

            // The special "Same as barcode ID" string shouldn't actually be written to the loyalty card
            if (barcodeId == activity.getString(R.string.sameAsCardId)) {
                assertNull(card.barcodeId)
            } else {
                assertEquals(barcodeId, card.barcodeId)
            }

            // The special "No barcode" string shouldn't actually be written to the loyalty card
            if (barcodeType == activity.getString(R.string.noBarcode)) {
                assertNull(card.barcodeType)
            } else {
                assertEquals(
                    CatimaBarcode.fromName(barcodeType).format(), card.barcodeType!!.format()
                )
            }

            assertEquals(Charset.forName(barcodeEncoding), card.barcodeEncoding)

            assertNotNull(card.headerColor)
        }
    }

    private fun getWritableEmptyDatabase(context: Context): SQLiteDatabase {
        val dbHelper = TestHelpers.getEmptyDb(context)
        dbHelpers.add(dbHelper)
        return dbHelper.writableDatabase
    }

    private fun <T : Activity> trackActivityController(activityController: ActivityController<T>): ActivityController<T> {
        activityControllers.add(activityController)
        return activityController
    }

    /**
     * Initiate and complete a barcode capture, either in success
     * or in failure
     */
    private fun captureBarcodeWithResult(
        activity: Activity, success: Boolean
    ) {

        // Start image capture
        val startButton = activity.findViewById<Button>(R.id.enterButton)
        startButton.performClick()

        val intentForResult = Shadows.shadowOf(activity).peekNextStartedActivityForResult()
        assertNotNull(intentForResult)

        val intent = intentForResult.intent
        assertNotNull(intent)

        val bundle = intent.extras
        assertNotNull(bundle)

        val resultIntent = Intent(intent)

        val loyaltyCard = LoyaltyCard()
        loyaltyCard.setBarcodeId(null)
        loyaltyCard.setBarcodeType(barcodeType)
        loyaltyCard.setCardId(BARCODE_DATA)
        val parseResult = ParseResult(ParseResultType.BARCODE_ONLY, loyaltyCard)

        resultIntent.putExtras(parseResult.toLoyaltyCardBundle(activity))

        // Respond to image capture, success
        Shadows.shadowOf(activity).receiveResult(
            intent, if (success) Activity.RESULT_OK else Activity.RESULT_CANCELED, resultIntent
        )
    }

    /**
     * Initiate and complete a barcode selection, either in success
     * or in failure
     */
    private fun selectBarcodeWithResult(
        activity: Activity,
        barcodeData: String = BARCODE_DATA,
        barcodeType: String? = null,
        success: Boolean = true
    ) {

        // Start barcode selector
        val startButton = activity.findViewById<Button>(R.id.enterButton)
        startButton.performClick()

        var intentForResult = Shadows.shadowOf(activity).peekNextStartedActivityForResult()
        var intent = intentForResult.intent
        assertNotNull(intent)
        assertEquals(
            intent.component!!.className, ScanActivity::class.java.getCanonicalName()
        )

        intentForResult = Shadows.shadowOf(activity).peekNextStartedActivityForResult()
        assertNotNull(intentForResult)

        intent = intentForResult.intent
        assertNotNull(intent)

        val bundle = intent.extras
        assertNotNull(bundle)

        val resultIntent = Intent(intent)

        val loyaltyCard = LoyaltyCard()
        loyaltyCard.setBarcodeId(null)
        loyaltyCard.setBarcodeType(if (barcodeType != null) CatimaBarcode.fromName(barcodeType) else null)
        loyaltyCard.setCardId(barcodeData)
        val parseResult = ParseResult(ParseResultType.BARCODE_ONLY, loyaltyCard)

        resultIntent.putExtras(parseResult.toLoyaltyCardBundle(activity))

        // Respond to barcode selection, success
        Shadows.shadowOf(activity).receiveResult(
            intent, if (success) Activity.RESULT_OK else Activity.RESULT_CANCELED, resultIntent
        )
    }

    private fun checkFieldProperties(
        activity: Activity, id: Int, visibility: Int, contents: Any?, fieldType: FieldTypeView
    ) {
        val view = activity.findViewById<View>(id)
        assertEquals(visibility, view.visibility)

        when (fieldType) {
            FieldTypeView.TextView -> {
                check(view is TextView)
                assertEquals(contents, view.text.toString())
            }

            FieldTypeView.TextInputLayout -> {
                check(view is TextInputLayout)
                assertEquals(contents, view.editText!!.text.toString())
            }

            FieldTypeView.ImageView -> {
                check(view is ImageView)
                var image: Bitmap? = null
                try {
                    image = (view.drawable as BitmapDrawable).bitmap
                } catch (_: ClassCastException) {

                    // This is probably a VectorDrawable, the placeholder image. Aka: No image.
                }

                if (contents == null && image == null) {
                    return
                }

                check(contents is Bitmap)
                assertTrue(image!!.sameAs(contents))
            }
        }
    }

    private fun checkAllFields(
        activity: Activity,
        mode: ViewMode,
        store: String,
        note: String,
        validFromString: String?,
        expiryString: String?,
        balanceString: String,
        balanceTypeString: String,
        cardId: String,
        barcodeId: String?,
        barcodeType: String,
        barcodeEncoding: String,
        frontImage: Bitmap?,
        backImage: Bitmap?
    ) {
        if (mode == ViewMode.VIEW_CARD) {
            checkFieldProperties(
                activity = activity,
                id = R.id.main_image_description,
                visibility = View.VISIBLE,
                contents = cardId,
                fieldType = FieldTypeView.TextView
            )
        } else {
            val editVisibility = View.VISIBLE

            checkFieldProperties(
                activity = activity,
                id = R.id.storeNameEdit,
                visibility = editVisibility,
                contents = store,
                fieldType = FieldTypeView.TextView
            )
            checkFieldProperties(
                activity = activity,
                id = R.id.noteEdit,
                visibility = editVisibility,
                contents = note,
                fieldType = FieldTypeView.TextView
            )
            checkFieldProperties(
                activity = activity,
                id = R.id.validFromView,
                visibility = editVisibility,
                contents = validFromString,
                fieldType = FieldTypeView.TextInputLayout
            )
            checkFieldProperties(
                activity = activity,
                id = R.id.expiryView,
                visibility = editVisibility,
                contents = expiryString,
                fieldType = FieldTypeView.TextInputLayout
            )
            checkFieldProperties(
                activity = activity,
                id = R.id.balanceField,
                visibility = editVisibility,
                contents = balanceString,
                fieldType = FieldTypeView.TextView
            )
            checkFieldProperties(
                activity = activity,
                id = R.id.balanceCurrencyField,
                visibility = editVisibility,
                contents = balanceTypeString,
                fieldType = FieldTypeView.TextView
            )
            checkFieldProperties(
                activity = activity,
                id = R.id.cardIdView,
                visibility = View.VISIBLE,
                contents = cardId,
                fieldType = FieldTypeView.TextView
            )
            checkFieldProperties(
                activity = activity,
                id = R.id.barcodeIdField,
                visibility = View.VISIBLE,
                contents = barcodeId,
                fieldType = FieldTypeView.TextView
            )
            checkFieldProperties(
                activity = activity,
                id = R.id.barcodeTypeField,
                visibility = View.VISIBLE,
                contents = barcodeType,
                fieldType = FieldTypeView.TextView
            )
            checkFieldProperties(
                activity = activity,
                id = R.id.barcodeEncodingField,
                visibility = View.VISIBLE,
                contents = barcodeEncoding,
                fieldType = FieldTypeView.TextView
            )
            /*checkFieldProperties(
                activity = activity,
                id = R.id.barcode,
                visibility = View.VISIBLE,
                contents = null,
                fieldType = FieldTypeView.ImageView
            )*/
            checkFieldProperties(
                activity = activity,
                id = R.id.frontImage,
                visibility = View.VISIBLE,
                contents = frontImage,
                fieldType = FieldTypeView.ImageView
            )
            checkFieldProperties(
                activity = activity,
                id = R.id.backImage,
                visibility = View.VISIBLE,
                contents = backImage,
                fieldType = FieldTypeView.ImageView
            )
        }
    }

    @Test
    @Config(qualifiers = "de")
    fun noCrashOnRegionlessLocale() {
        val activityController: ActivityController<*> = trackActivityController(
            Robolectric.buildActivity(LoyaltyCardEditActivity::class.java).create()
        )

        val activity = activityController.get() as LoyaltyCardEditActivity

        activityController.start().visible().resume()

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Check default settings
        checkAllFields(
            activity = activity,
            mode = ViewMode.ADD_CARD,
            store = "",
            note = "",
            validFromString = activity.getString(R.string.anyDate),
            expiryString = activity.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = activity.getString(R.string.points),
            cardId = "",
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = activity.getString(R.string.noBarcode),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )
    }

    @Test
    fun noDataLossOnResumeOrRotate() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)
        database.use { database ->
            registerMediaStoreIntentHandler()

            var cardId: Int?

            for (newCard in booleanArrayOf(false, true)) {
                println()
                println("=====")
                println("New card? $newCard")
                println("=====")
                println()

                if (!newCard) {
                    cardId = DBHelper.insertLoyaltyCard(
                        database,
                        context,
                        "store",
                        "note",
                        null,
                        null,
                        BigDecimal("0"),
                        null,
                        EAN_BARCODE_DATA,
                        null,
                        eanBarcodeType,
                        StandardCharsets.UTF_8,
                        Color.BLACK,
                        0,
                        null,
                        0
                    ).toInt()
                } else {
                    cardId = null
                }

                val activityController = createActivityWithLoyaltyCard(
                    editMode = true, loyaltyCardId = cardId
                )
                val activity = activityController.get() as LoyaltyCardEditActivity

                activityController.start().visible().resume()

                Shadows.shadowOf(Looper.getMainLooper()).idle()

                // Check default settings
                checkAllFields(
                    activity = activity,
                    mode = if (newCard) ViewMode.ADD_CARD else ViewMode.UPDATE_CARD,
                    store = if (newCard) "" else "store",
                    note = if (newCard) "" else "note",
                    validFromString = context.getString(R.string.anyDate),
                    expiryString = context.getString(R.string.never),
                    balanceString = "0",
                    balanceTypeString = context.getString(R.string.points),
                    cardId = if (newCard) "" else EAN_BARCODE_DATA,
                    barcodeId = context.getString(R.string.sameAsCardId),
                    barcodeType = if (newCard) context.getString(R.string.noBarcode) else eanBarcodeType.prettyName(),
                    barcodeEncoding = if (newCard) "ISO-8859-1" else "UTF-8",
                    frontImage = null,
                    backImage = null
                )

                // Change everything
                val storeField = activity.findViewById<EditText>(R.id.storeNameEdit)
                val noteField = activity.findViewById<EditText>(R.id.noteEdit)
                val validFromField = activity.findViewById<EditText>(R.id.validFromField)
                val expiryField = activity.findViewById<EditText>(R.id.expiryField)
                val balanceField = activity.findViewById<EditText>(R.id.balanceField)
                val balanceTypeField = activity.findViewById<EditText>(R.id.balanceCurrencyField)
                val cardIdField = activity.findViewById<EditText>(R.id.cardIdView)
                val barcodeField = activity.findViewById<EditText>(R.id.barcodeIdField)
                val barcodeTypeField = activity.findViewById<EditText>(R.id.barcodeTypeField)
                val barcodeEncodingField =
                    activity.findViewById<EditText>(R.id.barcodeEncodingField)
                val frontImageView = activity.findViewById<ImageView>(R.id.frontImage)
                val backImageView = activity.findViewById<ImageView>(R.id.backImage)

                val currency = Currency.getInstance("EUR")
                val validFromDate = Date.from(Instant.now().minus(20, ChronoUnit.DAYS))
                val expiryDate = Date()
                val frontBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.circle)
                val backBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.ic_done)

                storeField.setText("correct store")
                noteField.setText("correct note")
                activity.formatDateField(
                    textField = validFromField,
                    date = validFromDate
                )
                activity.setLoyaltyCardValidFrom(validFromDate)
                activity.formatDateField(
                    textField = expiryField,
                    date = expiryDate
                )
                activity.setLoyaltyCardExpiry(expiryDate)
                balanceField.setText("100")
                balanceTypeField.setText(currency.symbol)
                cardIdField.setText("12345678")
                barcodeField.setText("87654321")
                barcodeTypeField.setText(
                    CatimaBarcode.fromBarcode(BarcodeFormat.QR_CODE).prettyName()
                )
                barcodeEncodingField.setText(StandardCharsets.ISO_8859_1.name())
                activity.setCardImage(
                    imageLocationType = ImageLocationType.front,
                    imageView = frontImageView,
                    bitmap = frontBitmap,
                    applyFallback = true
                )
                activity.setCardImage(
                    imageLocationType = ImageLocationType.back,
                    imageView = backImageView,
                    bitmap = backBitmap,
                    applyFallback = true
                )

                Shadows.shadowOf(Looper.getMainLooper()).idle()

                // Check if changed
                checkAllFields(
                    activity = activity,
                    mode = if (newCard) ViewMode.ADD_CARD else ViewMode.UPDATE_CARD,
                    store = "correct store",
                    note = "correct note",
                    validFromString = DateFormat.getDateInstance(DateFormat.LONG)
                        .format(validFromDate),
                    expiryString = DateFormat.getDateInstance(DateFormat.LONG).format(expiryDate),
                    balanceString = "100.00",
                    balanceTypeString = currency.symbol,
                    cardId = "12345678",
                    barcodeId = "87654321",
                    barcodeType = CatimaBarcode.fromBarcode(BarcodeFormat.QR_CODE).prettyName(),
                    barcodeEncoding = StandardCharsets.ISO_8859_1.name(),
                    frontImage = frontBitmap,
                    backImage = backBitmap
                )

                // Resume
                activityController.pause()
                activityController.resume()

                Shadows.shadowOf(Looper.getMainLooper()).idle()

                // Check if no changes lost
                checkAllFields(
                    activity = activity,
                    mode = if (newCard) ViewMode.ADD_CARD else ViewMode.UPDATE_CARD,
                    store = "correct store",
                    note = "correct note",
                    validFromString = DateFormat.getDateInstance(DateFormat.LONG)
                        .format(validFromDate),
                    expiryString = DateFormat.getDateInstance(DateFormat.LONG).format(expiryDate),
                    balanceString = "100.00",
                    balanceTypeString = currency.symbol,
                    cardId = "12345678",
                    barcodeId = "87654321",
                    barcodeType = CatimaBarcode.fromBarcode(BarcodeFormat.QR_CODE).prettyName(),
                    barcodeEncoding = StandardCharsets.ISO_8859_1.name(),
                    frontImage = frontBitmap,
                    backImage = backBitmap
                )

                // Rotate to landscape
                activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
                activity.recreate()
                Shadows.shadowOf(Looper.getMainLooper()).idle()

                // Check if no changes lost
                checkAllFields(
                    activity = activity,
                    mode = if (newCard) ViewMode.ADD_CARD else ViewMode.UPDATE_CARD,
                    store = "correct store",
                    note = "correct note",
                    validFromString = DateFormat.getDateInstance(DateFormat.LONG)
                        .format(validFromDate),
                    expiryString = DateFormat.getDateInstance(DateFormat.LONG).format(expiryDate),
                    balanceString = "100.00",
                    balanceTypeString = currency.symbol,
                    cardId = "12345678",
                    barcodeId = "87654321",
                    barcodeType = CatimaBarcode.fromBarcode(BarcodeFormat.QR_CODE).prettyName(),
                    barcodeEncoding = StandardCharsets.ISO_8859_1.name(),
                    frontImage = frontBitmap,
                    backImage = backBitmap
                )

                // Rotate to portrait
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                activity.recreate()
                activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)

                // Check if no changes lost
                checkAllFields(
                    activity = activity,
                    mode = if (newCard) ViewMode.ADD_CARD else ViewMode.UPDATE_CARD,
                    store = "correct store",
                    note = "correct note",
                    validFromString = DateFormat.getDateInstance(DateFormat.LONG)
                        .format(validFromDate),
                    expiryString = DateFormat.getDateInstance(DateFormat.LONG).format(expiryDate),
                    balanceString = "100.00",
                    balanceTypeString = currency.symbol,
                    cardId = "12345678",
                    barcodeId = "87654321",
                    barcodeType = CatimaBarcode.fromBarcode(BarcodeFormat.QR_CODE).prettyName(),
                    barcodeEncoding = StandardCharsets.ISO_8859_1.name(),
                    frontImage = frontBitmap,
                    backImage = backBitmap
                )
            }
        }
    }

    @Test
    fun startWithoutParametersCheckFieldsAvailable() {
        val activityController: ActivityController<*> = trackActivityController(
            Robolectric.buildActivity(LoyaltyCardEditActivity::class.java).create()
        )
        activityController.start().visible().resume()

        val activity = activityController.get() as Activity

        checkAllFields(
            activity = activity,
            mode = ViewMode.ADD_CARD,
            store = "",
            note = "",
            validFromString = activity.getString(R.string.anyDate),
            expiryString = activity.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = activity.getString(R.string.points),
            cardId = "",
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = activity.getString(R.string.noBarcode),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )
    }

    @Test
    fun startWithoutParametersCannotCreateLoyaltyCard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val activityController: ActivityController<*> = trackActivityController(
            Robolectric.buildActivity(LoyaltyCardEditActivity::class.java).create()
        )
        activityController.start().visible().resume()

        val activity = activityController.get() as Activity

        assertEquals(0, DBHelper.getLoyaltyCardCount(database))

        val storeField = activity.findViewById<EditText>(R.id.storeNameEdit)
        val noteField = activity.findViewById<EditText>(R.id.noteEdit)

        activity.findViewById<View>(R.id.fabSave).performClick()
        assertEquals(0, DBHelper.getLoyaltyCardCount(database))

        storeField.setText("store")
        activity.findViewById<View>(R.id.fabSave).performClick()
        assertEquals(0, DBHelper.getLoyaltyCardCount(database))

        noteField.setText("note")
        activity.findViewById<View>(R.id.fabSave).performClick()
        assertEquals(0, DBHelper.getLoyaltyCardCount(database))

        database.close()
    }

    @Test
    fun startWithoutParametersBack() {
        val activityController: ActivityController<*> = trackActivityController(
            Robolectric.buildActivity(LoyaltyCardEditActivity::class.java).create()
        )
        activityController.start().visible().resume()

        val activity = activityController.get() as Activity

        assertFalse(activity.isFinishing)
        Shadows.shadowOf(activity).clickMenuItem(android.R.id.home)
        assertTrue(activity.isFinishing)
    }

    @Test
    @Throws(IOException::class, ParseException::class)
    fun startWithoutParametersCaptureBarcodeCreateLoyaltyCard() {
        registerMediaStoreIntentHandler()

        val activityController: ActivityController<*> = trackActivityController(
            Robolectric.buildActivity(LoyaltyCardEditActivity::class.java).create()
        )
        activityController.start().visible().resume()

        val activity = activityController.get() as Activity

        checkAllFields(
            activity = activity,
            mode = ViewMode.ADD_CARD,
            store = "",
            note = "",
            validFromString = activity.getString(R.string.anyDate),
            expiryString = activity.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = activity.getString(R.string.points),
            cardId = "",
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = activity.getString(R.string.noBarcode),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Complete barcode capture successfully
        captureBarcodeWithResult(activity = activity, success = true)
        activityController.resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.ADD_CARD,
            store = "",
            note = "",
            validFromString = activity.getString(R.string.anyDate),
            expiryString = activity.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = activity.getString(R.string.points),
            cardId = BARCODE_DATA,
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = barcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Save and check the loyalty card
        saveLoyaltyCardWithArguments(
            activity = activity,
            validFrom = activity.getString(R.string.anyDate),
            expiry = activity.getString(R.string.never),
            balance = BigDecimal("0"),
            balanceType = activity.getString(R.string.points),
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = barcodeType.name(),
            creatingNewCard = true
        )
    }

    @Test
    @Throws(IOException::class)
    fun startWithoutParametersCaptureBarcodeFailure() {
        val activityController: ActivityController<*> = trackActivityController(
            Robolectric.buildActivity(LoyaltyCardEditActivity::class.java).create()
        )
        activityController.start().visible().resume()

        val activity = activityController.get() as Activity

        checkAllFields(
            activity = activity,
            mode = ViewMode.ADD_CARD,
            store = "",
            note = "",
            validFromString = activity.getString(R.string.anyDate),
            expiryString = activity.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = activity.getString(R.string.points),
            cardId = "",
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = activity.getString(R.string.noBarcode),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Complete barcode capture in failure
        captureBarcodeWithResult(activity = activity, success = false)
        activityController.resume()

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        checkAllFields(
            activity = activity,
            mode = ViewMode.ADD_CARD,
            store = "",
            note = "",
            validFromString = activity.getString(R.string.anyDate),
            expiryString = activity.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = activity.getString(R.string.points),
            cardId = "",
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = activity.getString(R.string.noBarcode),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )
    }

    @Test
    @Throws(IOException::class)
    fun startWithoutParametersCaptureBarcodeCancel() {
        val activityController: ActivityController<*> = trackActivityController(
            Robolectric.buildActivity(LoyaltyCardEditActivity::class.java).create()
        )
        activityController.start().visible().resume()

        val activity = activityController.get() as LoyaltyCardEditActivity

        checkAllFields(
            activity = activity,
            mode = ViewMode.ADD_CARD,
            store = "",
            note = "",
            validFromString = activity.getString(R.string.anyDate),
            expiryString = activity.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = activity.getString(R.string.points),
            cardId = "",
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = activity.getString(R.string.noBarcode),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Complete barcode capture successfully
        captureBarcodeWithResult(activity = activity, success = true)
        activityController.resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.ADD_CARD,
            store = "",
            note = "",
            validFromString = activity.getString(R.string.anyDate),
            expiryString = activity.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = activity.getString(R.string.points),
            cardId = BARCODE_DATA,
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = barcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Cancel the loyalty card creation
        assertFalse(activity.isFinishing)

        // A change was made
        Shadows.shadowOf(activity).clickMenuItem(android.R.id.home)
        assertTrue(activity.confirmExitDialog.isShowing)
        assertTrue(activity.viewModel.hasChanged)
        assertFalse(activity.isFinishing)

        // Exit after setting hasChanged to false
        activity.viewModel.hasChanged = false
        Shadows.shadowOf(activity).clickMenuItem(android.R.id.home)
        assertFalse(activity.viewModel.hasChanged)
        assertTrue(activity.isFinishing)
    }

    private fun createActivityWithLoyaltyCard(
        editMode: Boolean, loyaltyCardId: Int?
    ): ActivityController<out Activity> {
        val intent = Intent()
        val bundle = Bundle()

        val clazz: Class<out Activity> = if (editMode) {
            if (loyaltyCardId != null) {
                bundle.putInt(LoyaltyCardEditActivity.BUNDLE_ID, loyaltyCardId)
                bundle.putBoolean(LoyaltyCardEditActivity.BUNDLE_UPDATE, true)
            }
            LoyaltyCardEditActivity::class.java
        } else {
            bundle.putInt(LoyaltyCardViewActivity.BUNDLE_ID, loyaltyCardId!!)
            LoyaltyCardViewActivity::class.java
        }

        intent.putExtras(bundle)

        return trackActivityController(Robolectric.buildActivity(clazz, intent).create())
    }

    @Test
    @Throws(IOException::class)
    fun startWithLoyaltyCardEditModeCheckDisplay() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            barcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = barcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        database.close()
    }

    @Test
    fun startWithLoyaltyCardViewModeCheckDisplay() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            barcodeType,
            StandardCharsets.UTF_8,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = false, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.VIEW_CARD,
            store = "store",
            note = "note",
            validFromString = null,
            expiryString = null,
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = BARCODE_DATA,
            barcodeId = null,
            barcodeType = barcodeType.toString(),
            barcodeEncoding = StandardCharsets.UTF_8.name(),
            frontImage = null,
            backImage = null
        )

        database.close()
    }

    @Test
    @Throws(IOException::class)
    fun startWithLoyaltyCardWithBarcodeUpdateBarcode() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            EAN_BARCODE_DATA,
            null,
            eanBarcodeType,
            StandardCharsets.UTF_8,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = StandardCharsets.UTF_8.name(),
            frontImage = null,
            backImage = null
        )

        // Complete barcode capture successfully
        captureBarcodeWithResult(activity = activity, success = true)
        activityController.resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = barcodeType.prettyName(),
            barcodeEncoding = StandardCharsets.UTF_8.name(),
            frontImage = null,
            backImage = null
        )

        database.close()
    }

    @Test
    @Throws(IOException::class)
    fun startWithLoyaltyCardWithReceiptUpdateReceiptCancel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            EAN_BARCODE_DATA,
            null,
            eanBarcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as LoyaltyCardEditActivity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Complete barcode capture successfully
        captureBarcodeWithResult(activity = activity, success = true)
        activityController.resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = barcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Cancel the loyalty card creation
        assertFalse(activity.isFinishing) // A change was made
        Shadows.shadowOf(activity).clickMenuItem(android.R.id.home)
        assertTrue(activity.confirmExitDialog.isShowing)
        assertTrue(activity.viewModel.hasChanged)
        assertFalse(activity.isFinishing)

        // Exit after setting hasChanged to false
        activity.viewModel.hasChanged = false
        Shadows.shadowOf(activity).clickMenuItem(android.R.id.home)
        assertFalse(activity.viewModel.hasChanged)
        assertTrue(activity.isFinishing)

        database.close()
    }

    @Test
    @Throws(IOException::class)
    fun startWithLoyaltyCardNoExpirySetExpiry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            EAN_BARCODE_DATA,
            null,
            eanBarcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Set date to today
        val expiryField = activity.findViewById<MaterialAutoCompleteTextView>(R.id.expiryField)
        expiryField.setText(expiryField.adapter.getItem(1).toString(), false)

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val datePickerDialog = ShadowDialog.getLatestDialog()
        assertNotNull(datePickerDialog)
        datePickerDialog.findViewById<View>(com.google.android.material.R.id.confirm_button)
            .performClick()

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val tag = expiryField.tag
        check(tag is Date) { "Expected expiryField.tag to be a Date, but was: $tag" }
        val expectedExpiryString = Utils.formatDate(tag, DateFormat.LONG)

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = expectedExpiryString,
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        database.close()
    }

    @Test
    fun startWithLoyaltyCardNoExpirySetExpiryAcrossTimezones() {
        val originalTimeZone = TimeZone.getDefault()
        try {
            // Start in a summer/eastern offset (e.g. CEST, UTC+2)
            TimeZone.setDefault(TimeZone.getTimeZone("GMT+02:00"))

            val context = ApplicationProvider.getApplicationContext<Context>()
            val database = getWritableEmptyDatabase(context)

            val cardId = DBHelper.insertLoyaltyCard(
                database,
                context,
                "store",
                "note",
                null,
                null,
                BigDecimal("0"),
                null,
                EAN_BARCODE_DATA,
                null,
                eanBarcodeType,
                StandardCharsets.ISO_8859_1,
                Color.BLACK,
                0,
                null,
                0
            )

            val activityController = createActivityWithLoyaltyCard(
                editMode = true, loyaltyCardId = cardId.toInt()
            )
            val activity = activityController.get()

            activityController.start().visible().resume()

            val expiryField = activity.findViewById<MaterialAutoCompleteTextView>(R.id.expiryField)
            expiryField.setText(expiryField.adapter.getItem(1).toString(), false)

            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val datePickerDialog = ShadowDialog.getLatestDialog()
            assertNotNull(datePickerDialog)
            datePickerDialog.findViewById<View>(com.google.android.material.R.id.confirm_button)
                .performClick()

            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val tag = expiryField.tag
            check(tag is Date) { "Expected expiryField.tag to be a Date, but was: $tag" }
            val expectedExpiryString = Utils.formatDate(tag, DateFormat.LONG)

            checkAllFields(
                activity = activity,
                mode = ViewMode.UPDATE_CARD,
                store = "store",
                note = "note",
                validFromString = context.getString(R.string.anyDate),
                expiryString = expectedExpiryString,
                balanceString = "0",
                balanceTypeString = context.getString(R.string.points),
                cardId = EAN_BARCODE_DATA,
                barcodeId = context.getString(R.string.sameAsCardId),
                barcodeType = eanBarcodeType.prettyName(),
                barcodeEncoding = "ISO-8859-1",
                frontImage = null,
                backImage = null
            )

            // Save the card to DB as doSave() does
            DBHelper.updateLoyaltyCard(
                database,
                context,
                cardId.toInt(),
                "store",
                "note",
                null,
                tag,
                BigDecimal("0"),
                null,
                EAN_BARCODE_DATA,
                null,
                eanBarcodeType,
                StandardCharsets.ISO_8859_1,
                Color.BLACK,
                0,
                null,
                0
            )
            activityController.pause().stop().destroy()

            // Switch across DST fall-back and global timezone offsets and verify the date never shifts
            for (tzId in listOf("GMT+01:00", "GMT+00:00", "GMT-05:00", "GMT+14:00")) {
                TimeZone.setDefault(TimeZone.getTimeZone(tzId))

                val reloadedController = createActivityWithLoyaltyCard(
                    editMode = true, loyaltyCardId = cardId.toInt()
                )
                val reloadedActivity = reloadedController.get()
                reloadedController.start().visible().resume()

                checkAllFields(
                    activity = reloadedActivity,
                    mode = ViewMode.UPDATE_CARD,
                    store = "store",
                    note = "note",
                    validFromString = context.getString(R.string.anyDate),
                    expiryString = expectedExpiryString,
                    balanceString = "0",
                    balanceTypeString = context.getString(R.string.points),
                    cardId = EAN_BARCODE_DATA,
                    barcodeId = context.getString(R.string.sameAsCardId),
                    barcodeType = eanBarcodeType.prettyName(),
                    barcodeEncoding = "ISO-8859-1",
                    frontImage = null,
                    backImage = null
                )

                reloadedController.pause().stop().destroy()
            }

            database.close()
        } finally {
            TimeZone.setDefault(originalTimeZone)
        }
    }

    @Test
    fun startWithLoyaltyCardExpirySetNoExpiry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            Date(),
            BigDecimal("0"),
            null,
            EAN_BARCODE_DATA,
            null,
            eanBarcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = DateFormat.getDateInstance(DateFormat.LONG).format(Date()),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Set date to never
        val expiryField = activity.findViewById<MaterialAutoCompleteTextView>(R.id.expiryField)
        expiryField.setText(expiryField.adapter.getItem(0).toString(), false)

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        database.close()
    }

    @Test
    @Throws(IOException::class)
    fun startWithLoyaltyCardNoBalanceSetBalance() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            EAN_BARCODE_DATA,
            null,
            eanBarcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Set balance to 10 points
        val balanceField = activity.findViewById<EditText>(R.id.balanceField)
        balanceField.setText("10")

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Change points to EUR
        val balanceTypeField =
            activity.findViewById<MaterialAutoCompleteTextView>(R.id.balanceCurrencyField)
        balanceTypeField.setText("€", false)

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Ensure the balance is reformatted for EUR when focus is cleared
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        balanceField.onFocusChangeListener = OnFocusChangeListener { _, _ ->
            assertEquals("10.00", balanceField.getText().toString())

            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val datePickerDialog = (ShadowDialog.getLatestDialog()) as DatePickerDialog?
            assertNotNull(datePickerDialog)
            datePickerDialog!!.getButton(DatePickerDialog.BUTTON_POSITIVE).performClick()

            Shadows.shadowOf(Looper.getMainLooper()).idle()

            checkAllFields(
                activity = activity,
                mode = ViewMode.UPDATE_CARD,
                store = "store",
                note = "note",
                validFromString = DateFormat.getDateInstance(DateFormat.LONG).format(Date()),
                expiryString = DateFormat.getDateInstance(DateFormat.LONG).format(Date()),
                balanceString = "10.00",
                balanceTypeString = "€",
                cardId = EAN_BARCODE_DATA,
                barcodeId = null,
                barcodeType = eanBarcodeType.toString(),
                barcodeEncoding = "ISO-8859-1",
                frontImage = null,
                backImage = null
            )

            database.close()
        }
        balanceField.clearFocus()
    }

    @Test
    @Throws(IOException::class)
    fun startWithLoyaltyCardBalanceSetNoBalance() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("10.00"),
            Currency.getInstance("USD"),
            EAN_BARCODE_DATA,
            null,
            eanBarcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "10.00",
            balanceTypeString = "$",
            cardId = EAN_BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Change EUR to WON
        val balanceTypeField =
            activity.findViewById<MaterialAutoCompleteTextView>(R.id.balanceCurrencyField)
        balanceTypeField.setText("₩", false)

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Ensure the balance is reformatted for WON when focus is cleared
        val balanceField = activity.findViewById<EditText>(R.id.balanceField)
        balanceField.clearFocus()
        assertEquals("10", balanceField.getText().toString())

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Set the balance to 0
        balanceField.setText("0")

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = "₩",
            cardId = EAN_BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        database.close()
    }

    @Test
    fun startWithLoyaltyCardSameAsCardIDUpdateBarcodeID() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            EAN_BARCODE_DATA,
            null,
            eanBarcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Change barcode ID
        val barcodeField = activity.findViewById<EditText>(R.id.barcodeIdField)
        barcodeField.setText("123456")

        // Switch away from card ID and ensure no dialog appears
        val tabs = activity.findViewById<TabLayout>(R.id.tabs)
        tabs.getTabAt(2)!!.select()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val updateBarcodeIdDialog = (ShadowDialog.getLatestDialog()) as AlertDialog?
        assertNull(updateBarcodeIdDialog)

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = "123456",
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        database.close()
    }

    @Test
    fun startWithLoyaltyCardSameAsCardIDUpdateCardID() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            EAN_BARCODE_DATA,
            null,
            eanBarcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Change card ID
        val cardIdField = activity.findViewById<EditText>(R.id.cardIdView)
        cardIdField.setText("123456")

        // Switch away from card ID and ensure no dialog appears
        val tabs = activity.findViewById<TabLayout>(R.id.tabs)
        tabs.getTabAt(2)!!.select()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val updateBarcodeIdDialog = (ShadowDialog.getLatestDialog()) as AlertDialog?
        assertNull(updateBarcodeIdDialog)

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = "123456",
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        database.close()
    }

    @Test
    fun startWithLoyaltyCardDifferentFromCardIDUpdateCardIDUpdate() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            EAN_BARCODE_DATA,
            "123456",
            eanBarcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = "123456",
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Change card ID
        val cardIdField = activity.findViewById<EditText>(R.id.cardIdView)
        cardIdField.setText("654321")

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Switch away from card ID and ensure the dialog appears
        val tabs = activity.findViewById<TabLayout>(R.id.tabs)
        tabs.getTabAt(2)!!.select()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val updateBarcodeIdDialog = ShadowDialog.getLatestDialog() as AlertDialog?
        assertNotNull(updateBarcodeIdDialog)
        updateBarcodeIdDialog!!.getButton(DatePickerDialog.BUTTON_POSITIVE).performClick()

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = "654321",
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        database.close()
    }

    @Test
    fun startWithLoyaltyCardDifferentFromCardIDUpdateCardIDDoNotUpdate() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            EAN_BARCODE_DATA,
            "123456",
            eanBarcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = EAN_BARCODE_DATA,
            barcodeId = "123456",
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Change card ID
        val cardIdField = activity.findViewById<EditText>(R.id.cardIdView)
        cardIdField.setText("654321")

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Switch away from card ID and ensure the dialog appears
        val tabs = activity.findViewById<TabLayout>(R.id.tabs)
        tabs.getTabAt(2)!!.select()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val updateBarcodeIdDialog = (ShadowDialog.getLatestDialog()) as AlertDialog?
        assertNotNull(updateBarcodeIdDialog)
        updateBarcodeIdDialog!!.getButton(DatePickerDialog.BUTTON_NEGATIVE).performClick()

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = "654321",
            barcodeId = "123456",
            barcodeType = eanBarcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        database.close()
    }

    @Test
    fun checkMenu() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            barcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = false, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get()

        activityController.start().visible().resume()

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val menu = Shadows.shadowOf(activity).optionsMenu
        assertTrue(menu != null)

        // The share, star and overflow options should be present
        assertEquals(3, menu.size())

        assertEquals("Share", menu.findItem(R.id.action_share).title.toString())
        assertEquals(
            "Add to favorites", menu.findItem(R.id.action_star_unstar).title.toString()
        )

        database.close()
    }

    @Test
    @Throws(IOException::class)
    fun startWithMissingLoyaltyCard() {
        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = 1
        )
        val activity = activityController.get() as Activity

        activityController.start().visible()

        // The activity should find that the card is missing and shut down
        assertTrue(activity.isFinishing)

        // Make sure the activity can close down
        activityController.pause()
        activityController.stop()
        activityController.destroy()
    }

    @Test
    fun startWithoutParametersViewBack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            barcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = false, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        assertFalse(activity.isFinishing)
        Shadows.shadowOf(activity).clickMenuItem(android.R.id.home)
        assertTrue(activity.isFinishing)

        database.close()
    }

    @Test
    fun startWithoutColors() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            barcodeType,
            StandardCharsets.ISO_8859_1,
            null,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = false, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        assertFalse(activity.isFinishing)
        Shadows.shadowOf(activity).clickMenuItem(android.R.id.home)
        assertTrue(activity.isFinishing)

        database.close()
    }

    @Test
    @Throws(IOException::class, ParseException::class)
    fun startLoyaltyCardWithoutColorsSave() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            barcodeType,
            StandardCharsets.ISO_8859_1,
            null,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        // Save and check the loyalty card
        saveLoyaltyCardWithArguments(
            activity = activity,
            validFrom = activity.getString(R.string.anyDate),
            expiry = activity.getString(R.string.never),
            balance = BigDecimal("0"),
            balanceType = activity.getString(R.string.points),
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = barcodeType.name(),
            creatingNewCard = false
        )

        database.close()
    }

    @Test
    @Throws(IOException::class, ParseException::class)
    fun startLoyaltyCardWithExplicitNoBarcodeSave() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            null,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        // Save and check the loyalty card
        saveLoyaltyCardWithArguments(
            activity = activity,
            validFrom = activity.getString(R.string.anyDate),
            expiry = activity.getString(R.string.never),
            balance = BigDecimal("0"),
            balanceType = activity.getString(R.string.points),
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = activity.getString(R.string.noBarcode),
            creatingNewCard = false
        )

        database.close()
    }

    @Test
    @Throws(IOException::class, ParseException::class)
    fun removeBarcodeFromLoyaltyCard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            barcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = true, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        // First check if the card is as expected
        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = barcodeType.prettyName(),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )

        // Complete empty barcode selection successfully
        selectBarcodeWithResult(activity)
        activityController.resume()

        // Check if the barcode type is NO_BARCODE as expected
        checkAllFields(
            activity = activity,
            mode = ViewMode.UPDATE_CARD,
            store = "store",
            note = "note",
            validFromString = context.getString(R.string.anyDate),
            expiryString = context.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = context.getString(R.string.points),
            cardId = BARCODE_DATA,
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = context.getString(R.string.noBarcode),
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )
        assertEquals(
            View.GONE, activity.findViewById<View>(R.id.barcodeLayout).visibility
        )

        // Check if the special NO_BARCODE string doesn't get saved
        saveLoyaltyCardWithArguments(
            activity = activity,
            validFrom = context.getString(R.string.anyDate),
            expiry = context.getString(R.string.never),
            balance = BigDecimal("0"),
            balanceType = context.getString(R.string.points),
            barcodeId = context.getString(R.string.sameAsCardId),
            barcodeType = context.getString(R.string.noBarcode),
            creatingNewCard = false
        )

        database.close()
    }

    @Test
    fun checkPushStarIcon() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            barcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = false, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as Activity

        activityController.start().visible().resume()

        assertFalse(activity.isFinishing)

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val menu = Shadows.shadowOf(activity).optionsMenu
        assertNotNull(menu)

        // The share, star and overflow options should be present
        assertEquals(3, menu.size())

        assertEquals(
            "Add to favorites", menu.findItem(R.id.action_star_unstar).title.toString()
        )

        Shadows.shadowOf(activity).clickMenuItem(R.id.action_star_unstar)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(
            "Remove from favorites", menu.findItem(R.id.action_star_unstar).title.toString()
        )

        Shadows.shadowOf(activity).clickMenuItem(R.id.action_star_unstar)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(
            "Add to favorites", menu.findItem(R.id.action_star_unstar).title.toString()
        )

        database.close()
    }

    @Test
    fun checkBarcodeFullscreenWorkflow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            barcodeType,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = false, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as AppCompatActivity

        activityController.start().visible().resume()

        assertFalse(activity.isFinishing)

        val bottomAppBar = activity.findViewById<BottomAppBar>(R.id.bottom_app_bar)
        val mainImage = activity.findViewById<ImageView>(R.id.main_image)
        val container = activity.findViewById<LinearLayout>(R.id.container)
        val fullScreenLayout = activity.findViewById<ConstraintLayout>(R.id.fullscreen_layout)
        val minimizeButton = activity.findViewById<ImageButton>(R.id.fullscreen_button_minimize)
        val editButton = activity.findViewById<FloatingActionButton>(R.id.fabEdit)

        // Android should not be in fullscreen mode
        assertTrue(
            activity.window.decorView.getRootWindowInsets()
                .isVisible(WindowInsets.Type.statusBars())
        )
        assertTrue(
            activity.window.decorView.getRootWindowInsets()
                .isVisible(WindowInsets.Type.navigationBars())
        )
        assertEquals(
            WindowInsetsController.BEHAVIOR_DEFAULT,
            activity.window.insetsController!!.systemBarsBehavior
        )

        // Elements should be visible (except minimize button and scaler)
        assertEquals(View.VISIBLE, bottomAppBar.visibility)
        assertEquals(View.VISIBLE, container.visibility)
        assertEquals(View.GONE, fullScreenLayout.visibility)
        assertEquals(View.VISIBLE, editButton.visibility)

        // Click maximize button to activate fullscreen
        mainImage.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Android should be in fullscreen mode
        assertFalse(
            activity.window.decorView.getRootWindowInsets()
                .isVisible(WindowInsets.Type.statusBars())
        )
        assertFalse(
            activity.window.decorView.getRootWindowInsets()
                .isVisible(WindowInsets.Type.navigationBars())
        )
        assertEquals(
            WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
            activity.window.insetsController!!.systemBarsBehavior
        )

        // Elements should not be visible (except minimize button and scaler)
        assertEquals(View.GONE, bottomAppBar.visibility)
        assertEquals(View.GONE, container.visibility)
        assertEquals(View.VISIBLE, fullScreenLayout.visibility)
        assertEquals(View.GONE, editButton.visibility)

        // Clicking minimize button should deactivate fullscreen mode
        minimizeButton.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(
            activity.window.decorView.getRootWindowInsets()
                .isVisible(WindowInsets.Type.statusBars())
        )
        assertTrue(
            activity.window.decorView.getRootWindowInsets()
                .isVisible(WindowInsets.Type.navigationBars())
        )
        assertEquals(
            WindowInsetsController.BEHAVIOR_DEFAULT,
            activity.window.insetsController!!.systemBarsBehavior
        )

        assertEquals(View.VISIBLE, bottomAppBar.visibility)
        assertEquals(View.VISIBLE, container.visibility)
        assertEquals(View.GONE, fullScreenLayout.visibility)
        assertEquals(View.VISIBLE, editButton.visibility)

        // Another click back to fullscreen
        mainImage.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertFalse(
            activity.window.decorView.getRootWindowInsets()
                .isVisible(WindowInsets.Type.statusBars())
        )
        assertFalse(
            activity.window.decorView.getRootWindowInsets()
                .isVisible(WindowInsets.Type.navigationBars())
        )
        assertEquals(
            WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
            activity.window.insetsController!!.systemBarsBehavior
        )

        assertEquals(View.GONE, bottomAppBar.visibility)
        assertEquals(View.GONE, container.visibility)
        assertEquals(View.VISIBLE, fullScreenLayout.visibility)
        assertEquals(View.GONE, editButton.visibility)

        // In full screen mode, back button should disable fullscreen
        activity.onBackPressedDispatcher.onBackPressed()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(
            activity.window.decorView.getRootWindowInsets()
                .isVisible(WindowInsets.Type.statusBars())
        )
        assertTrue(
            activity.window.decorView.getRootWindowInsets()
                .isVisible(WindowInsets.Type.navigationBars())
        )
        assertEquals(
            WindowInsetsController.BEHAVIOR_DEFAULT,
            activity.window.insetsController!!.systemBarsBehavior
        )

        assertEquals(View.VISIBLE, bottomAppBar.visibility)
        assertEquals(View.VISIBLE, container.visibility)
        assertEquals(View.GONE, fullScreenLayout.visibility)
        assertEquals(View.VISIBLE, editButton.visibility)

        // Pressing back when not in full screen should finish activity
        activity.onBackPressedDispatcher.onBackPressed()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(activity.isFinishing)

        database.close()
    }

    @Test
    @Throws(IOException::class)
    fun checkImageViewerWorkflow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            null,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        ).toInt()
        val frontBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.circle)
        val backBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.ic_done)
        Utils.saveCardImage(context, frontBitmap, cardId, ImageLocationType.front)
        Utils.saveCardImage(context, backBitmap, cardId, ImageLocationType.back)

        try {
            val activityController = createActivityWithLoyaltyCard(
                editMode = false, loyaltyCardId = cardId
            )
            val activity = activityController.get() as AppCompatActivity

            activityController.start().visible().resume()

            val mainImage = activity.findViewById<ImageView>(R.id.main_image)
            val nextButton = activity.findViewById<ImageButton>(R.id.main_right_button)

            assertEquals(
                context.getString(R.string.frontImageDescription), mainImage.contentDescription
            )

            mainImage.performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertStartedImageActivity(activity, cardId, ImageLocationType.front)

            nextButton.performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(
                context.getString(R.string.backImageDescription), mainImage.contentDescription
            )

            mainImage.performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertStartedImageActivity(activity, cardId, ImageLocationType.back)
        } finally {
            Utils.saveCardImage(context, null, cardId, ImageLocationType.front)
            Utils.saveCardImage(context, null, cardId, ImageLocationType.back)
            database.close()
        }
    }

    @Test
    @Throws(IOException::class)
    fun checkThumbnailImageViewerWorkflow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            null,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        ).toInt()
        val thumbnailBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.circle)
        Utils.saveCardImage(context, thumbnailBitmap, cardId, ImageLocationType.icon)

        try {
            val activityController = createActivityWithLoyaltyCard(
                editMode = false, loyaltyCardId = cardId
            )
            val activity = activityController.get() as AppCompatActivity

            activityController.start().visible().resume()

            val iconContainer = activity.findViewById<LinearLayout>(R.id.icon_container)

            iconContainer.performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertStartedImageActivity(activity, cardId, ImageLocationType.icon)
        } finally {
            Utils.saveCardImage(context, null, cardId, ImageLocationType.icon)
            database.close()
        }
    }

    private fun assertStartedImageActivity(
        activity: AppCompatActivity, cardId: Int, imageLocationType: ImageLocationType
    ) {
        val intent = Shadows.shadowOf(activity).nextStartedActivity

        assertNotNull(intent)
        assertEquals(
            LoyaltyCardImageViewActivity::class.java.getName(), intent.component!!.className
        )
        assertEquals(
            cardId, intent.getIntExtra(LoyaltyCardImageViewActivity.BUNDLE_ID, 0)
        )
        assertEquals(
            imageLocationType.name,
            intent.getStringExtra(LoyaltyCardImageViewActivity.BUNDLE_IMAGE_LOCATION_TYPE)
        )
    }

    @Test
    fun checkNoBarcodeFullscreenWorkflow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = getWritableEmptyDatabase(context)

        val cardId = DBHelper.insertLoyaltyCard(
            database,
            context,
            "store",
            "note",
            null,
            null,
            BigDecimal("0"),
            null,
            BARCODE_DATA,
            null,
            null,
            StandardCharsets.ISO_8859_1,
            Color.BLACK,
            0,
            null,
            0
        )

        val activityController = createActivityWithLoyaltyCard(
            editMode = false, loyaltyCardId = cardId.toInt()
        )
        val activity = activityController.get() as AppCompatActivity

        activityController.start().visible().resume()

        assertFalse(activity.isFinishing)

        val bottomAppBar = activity.findViewById<BottomAppBar>(R.id.bottom_app_bar)
        val mainImage = activity.findViewById<ImageView>(R.id.main_image)
        val fullScreenLayout = activity.findViewById<ConstraintLayout>(R.id.fullscreen_layout)
        val editButton = activity.findViewById<FloatingActionButton>(R.id.fabEdit)

        // Android should not be in fullscreen mode
        assertTrue(activity.window.decorView.rootWindowInsets.isVisible(WindowInsets.Type.statusBars()))
        assertTrue(activity.window.decorView.rootWindowInsets.isVisible(WindowInsets.Type.navigationBars()))
        assertEquals(
            WindowInsetsController.BEHAVIOR_DEFAULT,
            activity.window.insetsController!!.systemBarsBehavior
        )

        // Elements should be visible (except minimize/maximize buttons and barcode and scaler)
        assertEquals(View.VISIBLE, bottomAppBar.visibility)
        assertEquals(View.GONE, mainImage.visibility)
        assertEquals(View.GONE, fullScreenLayout.visibility)
        assertEquals(View.VISIBLE, editButton.visibility)

        // Pressing back when not in full screen should finish activity
        activity.onBackPressedDispatcher.onBackPressed()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(activity.isFinishing)

        database.close()
    }

    @Test
    fun importCard() {
        val date = Date()

        val importUri =
            Uri.parse("https://catima.app/share#store%3DExample%2BStore%26note%3D%26validfrom%3D" + date.time + "%26expiry%3D" + date.time + "%26balance%3D10.00%26balancetype%3DUSD%26cardid%3D123456%26barcodetype%3DAZTEC%26barcodeencoding%3D" + StandardCharsets.UTF_8.name() + "%26headercolor%3D-416706")

        val intent = Intent()
        intent.setData(importUri)

        val activityController: ActivityController<*> = trackActivityController(
            Robolectric.buildActivity(
                LoyaltyCardEditActivity::class.java, intent
            ).create()
        )

        activityController.start().visible().resume()

        val activity = activityController.get() as Activity

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        checkAllFields(
            activity = activity,
            mode = ViewMode.ADD_CARD,
            store = "Example Store",
            note = "",
            validFromString = DateFormat.getDateInstance(DateFormat.LONG).format(date),
            expiryString = DateFormat.getDateInstance(DateFormat.LONG).format(date),
            balanceString = "10.00",
            balanceTypeString = "$",
            cardId = "123456",
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = "Aztec",
            barcodeEncoding = StandardCharsets.UTF_8.name(),
            frontImage = null,
            backImage = null
        )
        assertEquals(
            -416706, (activity.findViewById<View>(R.id.thumbnail).background as ColorDrawable).color
        )
    }

    @Test
    fun importCardOldFormat() {
        val importUri =
            Uri.parse("https://brarcher.github.io/loyalty-card-locker/share?store=Example%20Store&note=&cardid=123456&barcodetype=AZTEC&headercolor=-416706&headertextcolor=-1")

        val intent = Intent()
        intent.setData(importUri)

        val activityController: ActivityController<*> = trackActivityController(
            Robolectric.buildActivity(
                LoyaltyCardEditActivity::class.java, intent
            ).create()
        )

        activityController.start().visible().resume()

        val activity = activityController.get() as Activity

        checkAllFields(
            activity = activity,
            mode = ViewMode.ADD_CARD,
            store = "Example Store",
            note = "",
            validFromString = activity.getString(R.string.anyDate),
            expiryString = activity.getString(R.string.never),
            balanceString = "0",
            balanceTypeString = activity.getString(R.string.points),
            cardId = "123456",
            barcodeId = activity.getString(R.string.sameAsCardId),
            barcodeType = "Aztec",
            barcodeEncoding = "ISO-8859-1",
            frontImage = null,
            backImage = null
        )
        assertEquals(
            -416706, (activity.findViewById<View>(R.id.thumbnail).background as ColorDrawable).color
        )
    }
}