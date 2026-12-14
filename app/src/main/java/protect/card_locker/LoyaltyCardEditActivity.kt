package protect.card_locker

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Bitmap.CompressFormat
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.util.Log
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver.OnGlobalLayoutListener
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.core.view.isEmpty
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.core.widget.doBeforeTextChanged
import androidx.core.widget.doOnTextChanged
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.CalendarConstraints.DateValidator
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.datepicker.MaterialPickerOnPositiveButtonClickListener
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayout.OnTabSelectedListener
import com.jaredrummler.android.colorpicker.ColorPickerDialog
import com.jaredrummler.android.colorpicker.ColorPickerDialogListener
import com.yalantis.ucrop.UCrop
import com.yalantis.ucrop.model.AspectRatio
import protect.card_locker.async.TaskHandler
import protect.card_locker.databinding.LayoutChipChoiceBinding
import protect.card_locker.databinding.LoyaltyCardEditActivityBinding
import protect.card_locker.shared.ForegroundColorHelper.Companion.needsDarkForeground
import protect.card_locker.viewmodels.LoyaltyCardEditActivityViewModel
import java.io.IOException
import java.math.BigDecimal
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.text.DateFormat
import java.text.ParseException
import java.util.Calendar
import java.util.Currency
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class LoyaltyCardEditActivity : CatimaAppCompatActivity(),
    BarcodeImageWriterResultCallback,
    ColorPickerDialogListener {

    //TODO this should be lateinit var. Deferring until tests are migrated to Kotlin
    @JvmField var viewModel: LoyaltyCardEditActivityViewModel? = null
    private lateinit var binding: LoyaltyCardEditActivityBinding

    private lateinit var database: SQLiteDatabase

    private var tempStoredOldBarcodeValue: String? = null
    private var initDone = false
    private var onResuming = false
    private var onRestoring = false

    @JvmField var confirmExitDialog: AlertDialog? = null

    private val currencies = mutableMapOf<String, Currency>()
    private val currencySymbols = mutableMapOf<String, String>()
    private var validBalance = true

    // store system locale for Build.VERSION.SDK_INT < Build.VERSION_CODES.N
    private var systemLocale: Locale = Locale.getDefault()

    override fun attachBaseContext(base: Context?) { // store system locale
        systemLocale = Locale.getDefault()
        super.attachBaseContext(base)
    }

    private fun setLoyaltyCardStore(store: String) {
        viewModel!!.loyaltyCard.setStore(store)

        viewModel!!.hasChanged = true
    }

    private fun setLoyaltyCardNote(note: String) {
        viewModel!!.loyaltyCard.setNote(note)

        viewModel!!.hasChanged = true
    }

    fun setLoyaltyCardValidFrom(validFrom: Date?) {
        viewModel!!.loyaltyCard.setValidFrom(validFrom)

        viewModel!!.hasChanged = true
    }

    fun setLoyaltyCardExpiry(expiry: Date?) {
        viewModel!!.loyaltyCard.setExpiry(expiry)

        viewModel!!.hasChanged = true
    }

    private fun setLoyaltyCardBalanceType(balanceType: Currency?) {
        viewModel!!.loyaltyCard.setBalanceType(balanceType)

        viewModel!!.hasChanged = true
    }

    private fun setLoyaltyCardBalance(balance: BigDecimal) {
        viewModel!!.loyaltyCard.setBalance(balance)

        viewModel!!.hasChanged = true
    }

    private fun setLoyaltyCardCardId(cardId: String) {
        viewModel!!.loyaltyCard.setCardId(cardId)

        generateBarcode()

        viewModel!!.hasChanged = true
    }

    private fun setLoyaltyCardBarcodeId(barcodeId: String?) {
        viewModel!!.loyaltyCard.setBarcodeId(barcodeId)

        generateBarcode()

        viewModel!!.hasChanged = true
    }

    private fun setLoyaltyCardBarcodeType(barcodeType: CatimaBarcode?) {
        viewModel!!.loyaltyCard.setBarcodeType(barcodeType)

        generateBarcode()

        viewModel!!.hasChanged = true
    }

    private fun setLoyaltyCardBarcodeEncoding(barcodeEncoding: Charset) {
        viewModel!!.loyaltyCard.setBarcodeEncoding(barcodeEncoding)

        generateBarcode()

        viewModel!!.hasChanged = true
    }

    private fun setLoyaltyCardHeaderColor(headerColor: Int?) {
        viewModel!!.loyaltyCard.setHeaderColor(headerColor)

        viewModel!!.hasChanged = true
    }

    /* Extract intent fields and return if code should keep running */
    private fun extractIntentFields(intent: Intent): Boolean {
        val b = intent.extras

        viewModel!!.addGroup = b?.getString(BUNDLE_ADDGROUP)
        viewModel!!.openSetIconMenu = b?.getBoolean(BUNDLE_OPEN_SET_ICON_MENU, false) ?: false

        viewModel!!.loyaltyCardId = b?.getInt(BUNDLE_ID) ?: 0
        viewModel!!.updateLoyaltyCard = b?.getBoolean(BUNDLE_UPDATE, false) ?: false
        viewModel!!.duplicateFromLoyaltyCardId = b?.getBoolean(BUNDLE_DUPLICATE_ID, false) ?: false
        viewModel!!.importLoyaltyCardUri = intent.data

        val importLoyaltyCardUri = viewModel!!.importLoyaltyCardUri

        // If we have to import a loyalty card, do so
        if (viewModel!!.updateLoyaltyCard || viewModel!!.duplicateFromLoyaltyCardId) { // Retrieve from database
            val loyaltyCard = DBHelper.getLoyaltyCard(this, database, viewModel!!.loyaltyCardId)
            if (loyaltyCard == null) {
                Log.w(TAG, "Could not lookup loyalty card ${viewModel!!.loyaltyCardId}")
                Toast.makeText(this, R.string.noCardExistsError, Toast.LENGTH_LONG).show()
                finish()
                return false
            }
            viewModel!!.loyaltyCard = loyaltyCard
        } else if (importLoyaltyCardUri != null) { // Load from URI
            try {
                viewModel!!.loyaltyCard = ImportURIHelper(this).parse(importLoyaltyCardUri)
            } catch (e: Exception) {
                Log.e(TAG, "Failed parsing import URI $importLoyaltyCardUri", e)
                Toast.makeText(this, R.string.failedParsingImportUriError, Toast.LENGTH_LONG).show()
                finish()
                return false
            }
        }

        // If the intent contains any loyalty card fields, override those fields in our current temp card
        if (b != null) {
            viewModel!!.loyaltyCard.updateFromBundle(b, false)
        }

        Log.d(
            TAG,
            "Edit activity: id=${viewModel!!.loyaltyCardId}, updateLoyaltyCard=${viewModel!!.updateLoyaltyCard}"
        )

        return true
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        onRestoring = true
        super.onRestoreInstanceState(savedInstanceState)
    }

    // android 11: wanted to swap it to ActivityResultContracts.GetContent but then it shows a file browsers that shows image mime types, offering gallery in the file browser
    private val photoTakerLauncher = registerForActivityResult(TakePicture()) { success ->
        if (success) {
            startCropper("$cacheDir/$tempCameraImageName")
        }
    }

    private val photoPickerLauncher = registerForActivityResult(
        contract = StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val intent = result.data
            if (intent == null) {
                Log.d("photo picker", "photo picker returned without an intent")
                return@registerForActivityResult
            }
            startCropperUri(intent.data!!)
        }
    }

    private val cardIdAndBarCodeEditorLauncher = registerForActivityResult(
        contract = StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val resultIntent = result.data
            if (resultIntent == null) {
                Log.d(
                    TAG, "barcode and card id editor picker returned without an intent"
                )
                return@registerForActivityResult
            }

            val resultIntentBundle = resultIntent.extras
            if (resultIntentBundle == null) {
                Log.d(
                    TAG, "barcode and card id editor picker returned without a bundle"
                )
                return@registerForActivityResult
            }

            viewModel!!.loyaltyCard.updateFromBundle(resultIntentBundle, false)
            generateBarcode()
            viewModel!!.hasChanged = true
        }
    }

    private val cropperLauncher = registerForActivityResult(
        contract = StartActivityForResult()
    ) { result ->
        val intent = result.data
        if (intent == null) {
            Log.d("cropper", "ucrop returned a null intent")
            return@registerForActivityResult
        }
        when (result.resultCode) {
            RESULT_OK -> {
                val debugUri =
                    UCrop.getOutput(intent)
                        ?: throw RuntimeException("ucrop returned success but not destination uri!")

                Log.d("cropper", "ucrop produced image at $debugUri")
                val bitmap = BitmapFactory.decodeFile("$cacheDir/$tempCropImageName")

                if (bitmap == null) {
                    Toast.makeText(
                        this@LoyaltyCardEditActivity, R.string.errorReadingImage, Toast.LENGTH_LONG
                    ).show()
                    return@registerForActivityResult
                }

                when {
                    requestedFrontImage() -> setCardImage(
                        imageLocationType = ImageLocationType.front,
                        imageView = binding.frontImage,
                        bitmap = Utils.resizeBitmap(bitmap, Utils.BITMAP_SIZE_BIG.toDouble()),
                        applyFallback = true
                    )

                    requestedBackImage() -> setCardImage(
                        imageLocationType = ImageLocationType.back,
                        imageView = binding.backImage,
                        bitmap = Utils.resizeBitmap(bitmap, Utils.BITMAP_SIZE_BIG.toDouble()),
                        applyFallback = true
                    )

                    requestedIcon() -> setThumbnailImage(
                        Utils.resizeBitmap(bitmap, Utils.BITMAP_SIZE_SMALL.toDouble())
                    )

                    else -> {
                        Toast.makeText(
                            this, R.string.generic_error_please_retry, Toast.LENGTH_LONG
                        ).show()
                        return@registerForActivityResult
                    }
                }
                Log.d(
                    "cropper", "requestedImageType: ${viewModel!!.requestedImageType}"
                )
                viewModel!!.hasChanged = true
            }

            UCrop.RESULT_ERROR -> {
                val e =
                    UCrop.getError(intent)
                        ?: throw RuntimeException("ucrop returned error state but not an error!")

                Log.e("cropper error", e.toString())
            }

            RESULT_CANCELED -> {
                Log.d(TAG, "UCrop cancelled by user")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = LoyaltyCardEditActivityBinding.inflate(layoutInflater)
        setContentView(binding.getRoot())
        Utils.applyWindowInsetsAndFabOffset(binding.getRoot(), binding.fabSave)

        viewModel = ViewModelProvider(this)[LoyaltyCardEditActivityViewModel::class.java]

        setSupportActionBar(binding.toolbar)
        enableToolbarBackButton()

        database = DBHelper(this).writableDatabase

        if (!viewModel!!.initialized) {
            if (!extractIntentFields(intent)) return

            viewModel!!.initialized = true
        }

        for (currency in Currency.getAvailableCurrencies()) {
            currencies[currency.symbol] = currency
            currencySymbols[currency.currencyCode] = currency.symbol
        }

        binding.barcode.setClipToOutline(true)

        binding.storeNameEdit.doOnTextChanged { text, _, _, _ ->
            val storeName = text.toString().trim()
            setLoyaltyCardStore(storeName)
            generateIcon(storeName)

            binding.storeNameEdit.error = if (storeName.isEmpty()) {
                getString(R.string.field_must_not_be_empty)
            } else null
        }

        binding.noteEdit.doOnTextChanged { text, _, _, _ ->
            setLoyaltyCardNote(text.toString())
        }

        addDateFieldTextChangedListener(
            dateField = binding.validFromField,
            defaultOptionStringId = R.string.anyDate,
            chooseDateOptionStringId = R.string.chooseValidFromDate,
            loyaltyCardField = LoyaltyCardField.validFrom
        )

        addDateFieldTextChangedListener(
            dateField = binding.expiryField,
            defaultOptionStringId = R.string.never,
            chooseDateOptionStringId = R.string.chooseExpiryDate,
            loyaltyCardField = LoyaltyCardField.expiry
        )

        setMaterialDatePickerResultListener()

        binding.balanceCurrencyField.doOnTextChanged { text, _, _, _ ->
            val currency: Currency? = if (text.toString() == getString(R.string.points)) {
                null
            } else {
                currencies[text.toString()]
            }

            setLoyaltyCardBalanceType(currency)

            if (viewModel!!.loyaltyCard.balance != null && !onResuming && !onRestoring) {
                binding.balanceField.setText(
                    Utils.formatBalanceWithoutCurrencySymbol(
                        viewModel!!.loyaltyCard.balance, currency
                    )
                )
            }
        }

        binding.balanceCurrencyField.doAfterTextChanged {
            val currencyList = ArrayList(currencies.keys)
            currencyList.sortWith { o1, o2 ->
                val o1ascii = o1!!.matches("^[^a-zA-Z]*$".toRegex())
                val o2ascii = o2!!.matches("^[^a-zA-Z]*$".toRegex())

                if (!o1ascii && o2ascii) {
                    return@sortWith 1
                } else if (o1ascii && !o2ascii) {
                    return@sortWith -1
                }
                o1.compareTo(o2)
            }

            // Sort locale currencies on top
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val locales = applicationContext.resources.configuration.locales

                for (i in locales.size() - 1 downTo 0) {
                    val locale = locales[i]
                    currencyPrioritizeLocaleSymbols(currencyList, locale)
                }
            } else {
                currencyPrioritizeLocaleSymbols(currencyList, systemLocale)
            }

            currencyList.add(0, getString(R.string.points))
            val currencyAdapter = ArrayAdapter(
                this@LoyaltyCardEditActivity, android.R.layout.select_dialog_item, currencyList
            )
            binding.balanceCurrencyField.setAdapter<ArrayAdapter<String?>?>(currencyAdapter)
        }

        binding.balanceField.onFocusChangeListener = { _, hasFocus ->
            if (!hasFocus && !onResuming && !onRestoring) {
                if (binding.balanceField.text.toString().isEmpty()) {
                    setLoyaltyCardBalance(BigDecimal.valueOf(0))
                }

                binding.balanceField.setText(
                    Utils.formatBalanceWithoutCurrencySymbol(
                        viewModel!!.loyaltyCard.balance, viewModel!!.loyaltyCard.balanceType
                    )
                )
            }
        }

        binding.balanceField.doOnTextChanged { text, _, _, _ ->
            if (onResuming || onRestoring) return@doOnTextChanged
            try {
                val balance =
                    Utils.parseBalance(text.toString(), viewModel!!.loyaltyCard.balanceType)
                setLoyaltyCardBalance(balance)
                binding.balanceField.error = null
                validBalance = true
            } catch (e: ParseException) {
                Log.w(TAG, "Balance parsing failed", e)
                binding.balanceField.error = getString(R.string.balanceParsingFailed)
                validBalance = false
            }
        }

        binding.cardIdView.doBeforeTextChanged { _, _, _, _ ->
            if (initDone && !onResuming) {
                if (tempStoredOldBarcodeValue == null) { // We changed the card ID, save the current barcode ID in a temp
                    // variable and make sure to ask the user later if they also want to
                    // update the barcode ID
                    if (viewModel!!.loyaltyCard.barcodeId != null) { // If it is not set to "same as Card ID", save as tempStoredOldBarcodeValue
                        tempStoredOldBarcodeValue = binding.barcodeIdField.text.toString()
                    }
                }
            }
        }

        binding.cardIdView.doOnTextChanged { text, _, _, _ ->
            setLoyaltyCardCardId(text.toString())

            binding.cardIdView.error = if (text.isNullOrEmpty()) {
                getString(R.string.field_must_not_be_empty)
            } else null
        }


        binding.barcodeIdField.addTextChangedListener(object : SimpleTextWatcher() {
            var lastValue: CharSequence? = null

            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                lastValue = s
            }

            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                when (s.toString()) {
                    getString(R.string.sameAsCardId) -> { // If the user manually changes the barcode again make sure we disable the
                        // request to update it to match the card id (if changed)
                        tempStoredOldBarcodeValue = null

                        setLoyaltyCardBarcodeId(null)
                    }

                    getString(R.string.setBarcodeId) -> {
                        if (lastValue.toString() != getString(R.string.setBarcodeId)) {
                            binding.barcodeIdField.setText(lastValue)
                        }

                        val builder: AlertDialog.Builder =
                            MaterialAlertDialogBuilder(this@LoyaltyCardEditActivity)
                        builder.setTitle(R.string.setBarcodeId)
                        val input = EditText(this@LoyaltyCardEditActivity)
                        input.setInputType(InputType.TYPE_CLASS_TEXT)

                        val container = FrameLayout(this@LoyaltyCardEditActivity)
                        val params = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                        val contentPadding =
                            resources.getDimensionPixelSize(R.dimen.alert_dialog_content_padding)
                        params.leftMargin = contentPadding
                        params.topMargin = contentPadding / 2
                        params.rightMargin = contentPadding

                        input.setLayoutParams(params)
                        container.addView(input)
                        if (viewModel!!.loyaltyCard.barcodeId != null) {
                            input.setText(viewModel!!.loyaltyCard.barcodeId)
                        }

                        //Clicking any dialog button automatically dismisses the dialog right after running its
                        // click listener (which then triggers OnDismissListener automatically)
                        builder.setView(container).setPositiveButton(
                            R.string.ok
                        ) { _, _ -> // If the user manually changes the barcode again make sure we disable the
                            // request to update it to match the card id (if changed)
                            tempStoredOldBarcodeValue = null
                            binding.barcodeIdField.text = input.text
                        }
                        builder.setNegativeButton(R.string.cancel, null)
                        val dialog = builder.create()
                        dialog.show()
                        dialog.window!!.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
                        input.requestFocus()
                    }

                    else -> setLoyaltyCardBarcodeId(s.toString())
                }
            }

            override fun afterTextChanged(s: Editable?) {
                val barcodeIdList = ArrayList<String?>()
                barcodeIdList.add(0, getString(R.string.sameAsCardId))
                barcodeIdList.add(1, getString(R.string.setBarcodeId))
                val barcodeIdAdapter = ArrayAdapter(
                    this@LoyaltyCardEditActivity, android.R.layout.select_dialog_item, barcodeIdList
                )
                binding.barcodeIdField.setAdapter<ArrayAdapter<String?>?>(barcodeIdAdapter)
            }
        })

        binding.barcodeTypeField.doOnTextChanged { text, _, _, _ ->
            val value = text?.toString()
            if (value.isNullOrEmpty()) return@doOnTextChanged

            if (value == getString(R.string.noBarcode)) {
                return@doOnTextChanged setLoyaltyCardBarcodeType(null)
            }

            try {
                val barcodeFormat = CatimaBarcode.fromPrettyName(value)
                setLoyaltyCardBarcodeType(barcodeFormat)

                if (!barcodeFormat.isSupported) {
                    Toast.makeText(
                        this@LoyaltyCardEditActivity,
                        getString(R.string.unsupportedBarcodeType),
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Unrecognized barcode pretty name", e)
            }
        }

        binding.barcodeTypeField.doAfterTextChanged { _ ->
            val barcodeList = ArrayList<String?>(CatimaBarcode.barcodePrettyNames)
            barcodeList.add(0, getString(R.string.noBarcode))
            val barcodeAdapter = ArrayAdapter(
                this@LoyaltyCardEditActivity, android.R.layout.select_dialog_item, barcodeList
            )
            binding.barcodeTypeField.setAdapter<ArrayAdapter<String?>?>(barcodeAdapter)
        }

        binding.barcodeEncodingField.doOnTextChanged { text, _, _, _ ->
            val value = text?.toString()
            if (value.isNullOrEmpty()) return@doOnTextChanged

            Log.d(TAG, "Setting barcode encoding to $value")
            setLoyaltyCardBarcodeEncoding(Charset.forName(value))
        }

        binding.barcodeEncodingField.doAfterTextChanged { _ ->
            val barcodeEncodingList = ArrayList<String?>()
            barcodeEncodingList.add(StandardCharsets.ISO_8859_1.name())
            barcodeEncodingList.add(StandardCharsets.UTF_8.name())
            val barcodeEncodingAdapter = ArrayAdapter(
                this@LoyaltyCardEditActivity,
                android.R.layout.select_dialog_item,
                barcodeEncodingList
            )
            binding.barcodeEncodingField.setAdapter<ArrayAdapter<String?>?>(
                barcodeEncodingAdapter
            )
        }

        binding.tabs.addOnTabSelectedListener(object : OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                viewModel!!.tabIndex = tab.position
                showPart(tab.text.toString())
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) {
            }

            override fun onTabReselected(tab: TabLayout.Tab) {
                viewModel!!.tabIndex = tab.position
                showPart(tab.text.toString())
            }
        })

        selectTab(viewModel!!.tabIndex)

        onBackPressedDispatcher.addCallback {
            askBeforeQuitIfChanged()
        }
    }

    override fun onDestroy() {
        if (::database.isInitialized && database.isOpen) {
            database.close()
        }
        super.onDestroy()
    }

    private fun selectTab(index: Int) {
        binding.tabs.selectTab(binding.tabs.getTabAt(index))
        viewModel!!.tabIndex = index
    }

    // ucrop 2.2.6 initial aspect ratio is glitched when 0x0 is used as the initial ratio option
    // https://github.com/Yalantis/uCrop/blob/281c8e6438d81f464d836fc6b500517144af264a/ucrop/src/main/java/com/yalantis/ucrop/UCropActivity.java#L264
    // so source width height has to be provided for now, depending on whether future versions of ucrop will support 0x0 as the default option
    @SuppressLint("PrivateResource")
    private fun createCropperOptions(
        toolbarTitle: String, cardShapeDefault: Boolean, sourceWidth: Float, sourceHeight: Float
    ): UCrop.Options = UCrop.Options().apply {
        setToolbarTitle(toolbarTitle)
        setCompressionFormat(tempCropImageFormat)
        setFreeStyleCropEnabled(true)
        setHideBottomControls(false) // default aspect ratio workaround
        val selectedByDefault = if (cardShapeDefault) 2 else 1
        setAspectRatioOptions(
            selectedByDefault, AspectRatio(null, 1f, 1f), AspectRatio(
                resources.getString(com.yalantis.ucrop.R.string.ucrop_label_original).uppercase(
                    Locale.getDefault()
                ), sourceWidth, sourceHeight
            ), AspectRatio(
                resources.getString(R.string.card).uppercase(Locale.getDefault()), 85.6f, 53.98f
            )
        )

        // Fix theming
        val colorPrimary = MaterialColors.getColor(
            this@LoyaltyCardEditActivity,
            androidx.appcompat.R.attr.colorPrimary,
            ContextCompat.getColor(this@LoyaltyCardEditActivity, R.color.md_theme_light_primary)
        )
        val colorOnPrimary = MaterialColors.getColor(
            this@LoyaltyCardEditActivity,
            com.google.android.material.R.attr.colorOnPrimary,
            ContextCompat.getColor(this@LoyaltyCardEditActivity, R.color.md_theme_light_onPrimary)
        )
        val colorSurface = MaterialColors.getColor(
            this@LoyaltyCardEditActivity,
            com.google.android.material.R.attr.colorSurface,
            ContextCompat.getColor(this@LoyaltyCardEditActivity, R.color.md_theme_light_surface)
        )
        val colorOnSurface = MaterialColors.getColor(
            this@LoyaltyCardEditActivity,
            com.google.android.material.R.attr.colorOnSurface,
            ContextCompat.getColor(this@LoyaltyCardEditActivity, R.color.md_theme_light_onSurface)
        )
        val colorBackground = MaterialColors.getColor(
            this@LoyaltyCardEditActivity,
            android.R.attr.colorBackground,
            ContextCompat.getColor(this@LoyaltyCardEditActivity, R.color.md_theme_light_onSurface)
        )
        setToolbarColor(colorSurface)
        setToolbarWidgetColor(colorOnSurface)
        setRootViewBackgroundColor(colorBackground) // set tool tip to be the darker of primary color
        if (Utils.isDarkModeEnabled(this@LoyaltyCardEditActivity)) {
            setActiveControlsWidgetColor(colorOnPrimary)
        } else {
            setActiveControlsWidgetColor(colorPrimary)
        }
    }

    private fun requestedFrontImage(): Boolean {
        val requestedImageType = viewModel!!.requestedImageType

        return requestedImageType == Utils.CARD_IMAGE_FROM_CAMERA_FRONT || requestedImageType == Utils.CARD_IMAGE_FROM_FILE_FRONT
    }

    private fun requestedBackImage(): Boolean {
        val requestedImageType = viewModel!!.requestedImageType

        return requestedImageType == Utils.CARD_IMAGE_FROM_CAMERA_BACK || requestedImageType == Utils.CARD_IMAGE_FROM_FILE_BACK
    }

    private fun requestedIcon(): Boolean {
        val requestedImageType = viewModel!!.requestedImageType

        return requestedImageType == Utils.CARD_IMAGE_FROM_CAMERA_ICON || requestedImageType == Utils.CARD_IMAGE_FROM_FILE_ICON
    }

    @SuppressLint("DefaultLocale")
    override fun onResume() {
        super.onResume()

        Log.i(TAG, "To view card: ${viewModel!!.loyaltyCardId}")

        onResuming = true

        setTitle(
            if (viewModel!!.updateLoyaltyCard) R.string.editCardTitle else R.string.addCardTitle
        )

        val hadChanges = viewModel!!.hasChanged

        binding.storeNameEdit.setText(viewModel!!.loyaltyCard.store)
        binding.noteEdit.setText(viewModel!!.loyaltyCard.note)
        formatDateField(
            context = this,
            textField = binding.validFromField,
            date = viewModel!!.loyaltyCard.validFrom
        )
        formatDateField(
            context = this, textField = binding.expiryField, date = viewModel!!.loyaltyCard.expiry
        )
        binding.cardIdView.setText(viewModel!!.loyaltyCard.cardId)
        val barcodeId = viewModel!!.loyaltyCard.barcodeId
        binding.barcodeIdField.setText(
            if (!barcodeId.isNullOrEmpty()) barcodeId else getString(
                R.string.sameAsCardId
            )
        )
        val barcodeType = viewModel!!.loyaltyCard.barcodeType
        binding.barcodeTypeField.setText(
            if (barcodeType != null) barcodeType.prettyName() else getString(
                R.string.noBarcode
            )
        )
        val barcodeEncoding = viewModel!!.loyaltyCard.barcodeEncoding
        binding.barcodeEncodingField.setText(barcodeEncoding.name())

        // We set the balance here (with onResuming/onRestoring == true) to prevent formatBalanceCurrencyField() from setting it (via onTextChanged),
        // which can cause issues when switching locale because it parses the balance and e.g. the decimal separator may have changed.
        formatBalanceCurrencyField(viewModel!!.loyaltyCard.balanceType)
        val balance = viewModel!!.loyaltyCard.balance ?: BigDecimal("0")
        setLoyaltyCardBalance(balance)
        binding.balanceField.setText(
            Utils.formatBalanceWithoutCurrencySymbol(
                viewModel!!.loyaltyCard.balance, viewModel!!.loyaltyCard.balanceType
            )
        )
        validBalance = true
        Log.d(TAG, "Setting balance to $balance")

        if (binding.groupChips.isEmpty()) {
            val existingGroups = DBHelper.getGroups(database)

            val loyaltyCardGroups =
                DBHelper.getLoyaltyCardGroups(database, viewModel!!.loyaltyCardId)

            binding.groupChips.isVisible = existingGroups.isNotEmpty()

            for (group in existingGroups) {
                val chipChoiceBinding = LayoutChipChoiceBinding.inflate(
                    LayoutInflater.from(binding.groupChips.context), binding.groupChips, false
                )
                val chip = chipChoiceBinding.getRoot()
                chip.text = group._id
                chip.tag = group

                chip.isChecked =
                    (group._id == viewModel!!.addGroup) || loyaltyCardGroups.any { it._id == group._id }

                chip.setOnCheckedChangeListener { _, _ ->
                    viewModel!!.hasChanged = true
                }

                binding.groupChips.addView(chip)
            }
        }

        if (viewModel!!.loyaltyCard.headerColor == null) { // If name is set, pick color relevant for name. Otherwise pick randomly
            setLoyaltyCardHeaderColor(
                if (viewModel!!.loyaltyCard.store.isEmpty()) Utils.getRandomHeaderColor(
                    this
                ) else Utils.getHeaderColor(this, viewModel!!.loyaltyCard)
            )
        }

        setThumbnailImage(viewModel!!.loyaltyCard.getImageThumbnail(this))
        setCardImage(
            ImageLocationType.front,
            binding.frontImage,
            viewModel!!.loyaltyCard.getImageFront(this),
            true
        )
        setCardImage(
            ImageLocationType.back,
            binding.backImage,
            viewModel!!.loyaltyCard.getImageBack(this),
            true
        )

        // Initialization has finished
        if (!initDone) {
            initDone = true
            viewModel!!.hasChanged = hadChanges
        }

        generateBarcode()

        binding.enterButton.setOnClickListener {
            editCardIdAndBarcode()
        }
        binding.barcode.setOnClickListener {
            editCardIdAndBarcode()
        }

        binding.frontImageHolder.setOnClickListener(::chooseCardImage)
        binding.backImageHolder.setOnClickListener(::chooseCardImage)

        val saveButton = binding.fabSave
        saveButton.setOnClickListener { doSave() }
        saveButton.bringToFront()

        generateIcon(binding.storeNameEdit.text.toString().trim())

        val headerColor = viewModel!!.loyaltyCard.headerColor
        if (headerColor != null) {
            binding.thumbnail.setOnClickListener(::chooseCardImage)
            binding.thumbnailEditIcon.setBackgroundColor(if (needsDarkForeground(headerColor)) Color.BLACK else Color.WHITE)
            binding.thumbnailEditIcon.setColorFilter(if (needsDarkForeground(headerColor)) Color.WHITE else Color.BLACK)
        }

        onResuming = false
        onRestoring = false

        // Fake click on the edit icon to cause the set icon option to pop up if the icon was
        // long-pressed in the view activity
        if (viewModel!!.openSetIconMenu) {
            viewModel!!.openSetIconMenu = false
            binding.thumbnail.callOnClick()
        }
    }

    private fun setThumbnailImage(bitmap: Bitmap?) {
        setCardImage(ImageLocationType.icon, binding.thumbnail, bitmap, false)

        if (bitmap != null) {
            val headerColor = Utils.getHeaderColorFromImage(
                bitmap, Utils.getHeaderColor(this, viewModel!!.loyaltyCard)
            )

            setLoyaltyCardHeaderColor(headerColor)

            binding.thumbnail.setBackgroundColor(if (needsDarkForeground(headerColor)) Color.BLACK else Color.WHITE)

            binding.thumbnailEditIcon.setBackgroundColor(if (needsDarkForeground(headerColor)) Color.BLACK else Color.WHITE)
            binding.thumbnailEditIcon.setColorFilter(if (needsDarkForeground(headerColor)) Color.WHITE else Color.BLACK)
        } else {
            generateIcon(binding.storeNameEdit.text.toString().trim { it <= ' ' })

            val headerColor = viewModel!!.loyaltyCard.headerColor

            if (headerColor != null) {
                binding.thumbnailEditIcon.setBackgroundColor(if (needsDarkForeground(headerColor)) Color.BLACK else Color.WHITE)
                binding.thumbnailEditIcon.setColorFilter(if (needsDarkForeground(headerColor)) Color.WHITE else Color.BLACK)
            }
        }
    }

    fun setCardImage(
        imageLocationType: ImageLocationType,
        imageView: ImageView,
        bitmap: Bitmap?,
        applyFallback: Boolean
    ) {
        with(viewModel!!.loyaltyCard) {
            when (imageLocationType) {
                ImageLocationType.icon -> setImageThumbnail(bitmap, null)
                ImageLocationType.front -> setImageFront(bitmap, null)
                ImageLocationType.back -> setImageBack(bitmap, null)
            }
        }

        with(imageView) {
            if (bitmap != null) {
                setImageBitmap(bitmap)
            } else if (applyFallback) {
                setImageResource(R.drawable.ic_camera_white)
            }
        }
    }

    private fun addDateFieldTextChangedListener(
        dateField: AutoCompleteTextView,
        @StringRes defaultOptionStringId: Int,
        @StringRes chooseDateOptionStringId: Int,
        loyaltyCardField: LoyaltyCardField
    ) {
        dateField.addTextChangedListener(object : SimpleTextWatcher() {
            var lastValue: CharSequence? = null

            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                lastValue = s
            }

            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                when (s.toString()) {
                    getString(defaultOptionStringId) -> {
                        dateField.setTag(null)
                        when (loyaltyCardField) {
                            LoyaltyCardField.validFrom -> setLoyaltyCardValidFrom(null)
                            LoyaltyCardField.expiry -> setLoyaltyCardExpiry(null)
                            else -> throw AssertionError("Unexpected field: $loyaltyCardField")
                        }
                    }

                    getString(chooseDateOptionStringId) -> {
                        if (lastValue.toString() != getString(chooseDateOptionStringId)) {
                            dateField.setText(lastValue)
                        }
                        showDatePicker(
                            loyaltyCardField,
                            dateField.tag as Date?,  // if the expiry date is being set, set date picker's minDate to the 'valid from' date
                            if (loyaltyCardField == LoyaltyCardField.expiry) binding.validFromField.tag as Date? else null,  // if the 'valid from' date is being set, set date picker's maxDate to the expiry date
                            if (loyaltyCardField == LoyaltyCardField.validFrom) binding.expiryField.tag as Date? else null
                        )
                    }
                }
            }

            override fun afterTextChanged(s: Editable?) {
                val dropdownOptions = ArrayList<String?>()
                dropdownOptions.add(0, getString(defaultOptionStringId))
                dropdownOptions.add(1, getString(chooseDateOptionStringId))
                val dropdownOptionsAdapter = ArrayAdapter(
                    this@LoyaltyCardEditActivity,
                    android.R.layout.select_dialog_item,
                    dropdownOptions
                )
                dateField.setAdapter<ArrayAdapter<String?>?>(dropdownOptionsAdapter)
            }
        })
    }

    private fun formatBalanceCurrencyField(balanceType: Currency?) {
        binding.balanceCurrencyField.setText(
            if (balanceType == null) {
                getString(R.string.points)
            } else {
                getCurrencySymbol(balanceType)
            }
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String?>, grantResults: IntArray, deviceId: Int
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults, deviceId)
        onMockedRequestPermissionsResult(requestCode, grantResults)
    }

    fun onMockedRequestPermissionsResult(
        requestCode: Int, grantResults: IntArray
    ) {
        val granted =
            grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED

        if (granted) {
            when (requestCode) {
                PERMISSION_REQUEST_CAMERA_IMAGE_FRONT -> takePhotoForCard(Utils.CARD_IMAGE_FROM_CAMERA_FRONT)
                PERMISSION_REQUEST_CAMERA_IMAGE_BACK -> takePhotoForCard(Utils.CARD_IMAGE_FROM_CAMERA_BACK)
                PERMISSION_REQUEST_CAMERA_IMAGE_ICON -> takePhotoForCard(Utils.CARD_IMAGE_FROM_CAMERA_ICON)
                PERMISSION_REQUEST_STORAGE_IMAGE_FRONT -> selectImageFromGallery(Utils.CARD_IMAGE_FROM_FILE_FRONT)
                PERMISSION_REQUEST_STORAGE_IMAGE_BACK -> selectImageFromGallery(Utils.CARD_IMAGE_FROM_FILE_BACK)
                PERMISSION_REQUEST_STORAGE_IMAGE_ICON -> selectImageFromGallery(Utils.CARD_IMAGE_FROM_FILE_ICON)
            }
            return
        }
        val failureReason = when (requestCode) {
            PERMISSION_REQUEST_CAMERA_IMAGE_FRONT, PERMISSION_REQUEST_CAMERA_IMAGE_BACK, PERMISSION_REQUEST_CAMERA_IMAGE_ICON -> R.string.cameraPermissionRequired
            PERMISSION_REQUEST_STORAGE_IMAGE_FRONT, PERMISSION_REQUEST_STORAGE_IMAGE_BACK, PERMISSION_REQUEST_STORAGE_IMAGE_ICON -> R.string.storageReadPermissionRequired
            else -> return
        }

        Toast.makeText(this, failureReason, Toast.LENGTH_LONG).show()
    }

    private fun askBarcodeChange(callback: () -> Unit) {
        if (tempStoredOldBarcodeValue == binding.cardIdView.text.toString()) { // They are the same, don't ask
            binding.barcodeIdField.setText(R.string.sameAsCardId)
            tempStoredOldBarcodeValue = null

            callback()

            return
        }

        //Clicking any dialog button automatically dismisses the dialog right after running its
        // click listener (which then triggers OnDismissListener automatically)
        MaterialAlertDialogBuilder(this).setTitle(R.string.updateBarcodeQuestionTitle)
            .setMessage(R.string.updateBarcodeQuestionText)
            .setPositiveButton(R.string.yes) { _, _ ->
                binding.barcodeIdField.setText(R.string.sameAsCardId)
            }
            .setNegativeButton(R.string.no, null)
            .setOnDismissListener {
                if (tempStoredOldBarcodeValue != null) {
                    binding.barcodeIdField.setText(tempStoredOldBarcodeValue)
                    tempStoredOldBarcodeValue = null
                }
                callback()
            }
            .show()
    }

    private fun askBeforeQuitIfChanged() {
        if (tempStoredOldBarcodeValue != null) { // Step 1: Handle barcode dialog first, then proceed to quit
            askBarcodeChange { performQuit() }
        } else { // Step 1: No barcode changes pending, proceed straight to quit
            performQuit()
        }
    }

    private fun performQuit() {
        if (viewModel!!.hasChanged) {
            showConfirmExitDialog()
        } else {
            finish()
        }
    }

    private fun showConfirmExitDialog() {

        //Clicking any dialog button automatically dismisses the dialog right after running its
        // click listener (which then triggers OnDismissListener automatically)
        if (confirmExitDialog == null) {
            confirmExitDialog =
                MaterialAlertDialogBuilder(this).setTitle(R.string.leaveWithoutSaveTitle)
                    .setMessage(R.string.leaveWithoutSaveConfirmation)
                    .setPositiveButton(R.string.confirm) { _, _ -> finish() }
                    .setNegativeButton(R.string.cancel, null)
                    .create()
        }
        confirmExitDialog!!.show()
    }

    private fun takePhotoForCard(type: Int) {
        val photoURI = FileProvider.getUriForFile(
            this@LoyaltyCardEditActivity,
            BuildConfig.APPLICATION_ID,
            Utils.createTempFile(this, tempCameraImageName)
        )
        viewModel!!.requestedImageType = type

        try {
            photoTakerLauncher.launch(photoURI)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(
                applicationContext, R.string.cameraPermissionDeniedTitle, Toast.LENGTH_LONG
            ).show()
            Log.e(TAG, "No activity found to handle intent", e)
        }
    }

    private fun selectImageFromGallery(type: Int) {
        viewModel!!.requestedImageType = type

        val photoPickerIntent = Intent(Intent.ACTION_PICK)
        photoPickerIntent.setType("image/*")
        val contentIntent = Intent(Intent.ACTION_GET_CONTENT)
        contentIntent.setType("image/*")
        val chooserIntent =
            Intent.createChooser(photoPickerIntent, getString(R.string.addFromImage))
        chooserIntent.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(contentIntent))

        try {
            photoPickerLauncher.launch(chooserIntent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(
                applicationContext, R.string.failedLaunchingPhotoPicker, Toast.LENGTH_LONG
            ).show()
            Log.e(TAG, "No activity found to handle intent", e)
        }
    }

    override fun onBarcodeImageWriterResult(success: Boolean) {
        if (!success) {
            binding.barcodeLayout.visibility = View.GONE
            Toast.makeText(
                this@LoyaltyCardEditActivity,
                getString(R.string.wrongValueForBarcodeType),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun editCardIdAndBarcode() {
        val intent = Intent(applicationContext, ScanActivity::class.java).apply {
            putExtra(LoyaltyCard.BUNDLE_LOYALTY_CARD_CARD_ID, binding.cardIdView.text.toString())
        }
        cardIdAndBarCodeEditorLauncher.launch(intent)
    }

    private fun chooseCardImage(v: View) {
        val currentImage: Bitmap?
        val imageLocationType: ImageLocationType
        val targetView: ImageView

        when (v.id) {
            R.id.frontImageHolder -> {
                currentImage = viewModel!!.loyaltyCard.getImageFront(this@LoyaltyCardEditActivity)
                imageLocationType = ImageLocationType.front
                targetView = binding.frontImage
            }

            R.id.backImageHolder -> {
                currentImage = viewModel!!.loyaltyCard.getImageBack(this@LoyaltyCardEditActivity)
                imageLocationType = ImageLocationType.back
                targetView = binding.backImage
            }

            R.id.thumbnail -> {
                currentImage =
                    viewModel!!.loyaltyCard.getImageThumbnail(this@LoyaltyCardEditActivity)
                imageLocationType = ImageLocationType.icon
                targetView = binding.thumbnail
            }

            else -> {
                throw IllegalArgumentException("Invalid IMAGE ID ${v.id}")
            }
        }

        val cardOptions = mutableListOf<Pair<String, () -> Unit>>()
        if (currentImage != null && v.id != R.id.thumbnail) {
            cardOptions.add(getString(R.string.removeImage) to {
                setCardImage(imageLocationType, targetView, null, true)
            })
        }

        if (v.id == R.id.thumbnail) {
            cardOptions.add(getString(R.string.selectColor) to {
                val dialogBuilder = ColorPickerDialog.newBuilder()
                if (viewModel!!.loyaltyCard.headerColor != null) {
                    dialogBuilder.setColor(viewModel!!.loyaltyCard.headerColor!!)
                }

                val dialog = dialogBuilder.create()
                dialog.show(supportFragmentManager, "color-picker-dialog")
            })
        }

        cardOptions.add(getString(R.string.takePhoto) to {
            val permissionRequestType: Int = when (v.id) {
                R.id.frontImageHolder -> PERMISSION_REQUEST_CAMERA_IMAGE_FRONT
                R.id.backImageHolder -> PERMISSION_REQUEST_CAMERA_IMAGE_BACK
                R.id.thumbnail -> PERMISSION_REQUEST_CAMERA_IMAGE_ICON
                else -> throw IllegalArgumentException("Unknown ID type ${v.id}")
            }

            PermissionUtils.requestCameraPermission(
                this@LoyaltyCardEditActivity, permissionRequestType
            )
        })

        cardOptions.add(getString(R.string.addFromImage) to {
            val permissionRequestType: Int = when (v.id) {
                R.id.frontImageHolder -> PERMISSION_REQUEST_STORAGE_IMAGE_FRONT
                R.id.backImageHolder -> PERMISSION_REQUEST_STORAGE_IMAGE_BACK
                R.id.thumbnail -> PERMISSION_REQUEST_STORAGE_IMAGE_ICON
                else -> throw IllegalArgumentException("Unknown ID type ${v.id}")
            }

            PermissionUtils.requestStorageReadPermission(
                this@LoyaltyCardEditActivity, permissionRequestType
            )
        })

        if (v.id == R.id.thumbnail) {
            val imageFront = viewModel!!.loyaltyCard.getImageFront(this@LoyaltyCardEditActivity)
            if (imageFront != null) {
                cardOptions.add(getString(R.string.useFrontImage) to {
                    setThumbnailImage(
                        Utils.resizeBitmap(
                            imageFront, Utils.BITMAP_SIZE_SMALL.toDouble()
                        )
                    )
                })
            }

            val imageBack = viewModel!!.loyaltyCard.getImageBack(this@LoyaltyCardEditActivity)
            if (imageBack != null) {
                cardOptions.add(getString(R.string.useBackImage) to {
                    setThumbnailImage(
                        Utils.resizeBitmap(
                            imageBack, Utils.BITMAP_SIZE_SMALL.toDouble()
                        )
                    )
                })
            }
        }

        val titles = cardOptions.map { it.first }.toTypedArray()

        @StringRes val titleResource: Int = when (v.id) {
            R.id.frontImageHolder -> R.string.setFrontImage
            R.id.backImageHolder -> R.string.setBackImage
            R.id.thumbnail -> R.string.setIcon
            else -> throw IllegalArgumentException("Unknown ID type ${v.id}")
        }

        MaterialAlertDialogBuilder(this@LoyaltyCardEditActivity).setTitle(titleResource)
            .setItems(titles) { _, which -> cardOptions[which].second() }
            .show()
    }

    // ColorPickerDialogListener callback used by the ColorPickerDialog created in ChooseCardImage to set the binding!!.thumbnail color
    // We don't need to set or check the dialogId since it's only used for that single dialog
    override fun onColorSelected(dialogId: Int, color: Int) { // Save new colour
        setLoyaltyCardHeaderColor(color)

        // Unset image if set
        setThumbnailImage(null)
    }

    // ColorPickerDialogListener callback
    override fun onDialogDismissed(dialogId: Int) { // Nothing to do, no change made
    }

    private fun showDatePicker(
        loyaltyCardField: LoyaltyCardField, selectedDate: Date?, minDate: Date?, maxDate: Date?
    ) { // Create a new instance of MaterialDatePicker and return it
        val startDate = minDate?.time ?: this.defaultMinDateOfDatePicker
        val endDate = maxDate?.time ?: this.defaultMaxDateOfDatePicker

        val dateValidator: DateValidator = when (loyaltyCardField) {
            LoyaltyCardField.validFrom -> DateValidatorPointBackward.before(endDate)
            LoyaltyCardField.expiry -> DateValidatorPointForward.from(startDate)
            else -> throw AssertionError("Unexpected field: $loyaltyCardField")
        }

        val calendarConstraints =
            CalendarConstraints.Builder()
                .setValidator(dateValidator)
                .setStart(startDate)
                .setEnd(endDate)
                .build()

        // Use the selected date as the default date in the picker, or today's local date
        // setSelection sets the selection in UTC milliseconds.
        val initialSelectionUtc = localDateToUtcMillis(selectedDate ?: Date())

        val materialDatePicker =
            MaterialDatePicker.Builder.datePicker()
                .setSelection(initialSelectionUtc)
                .setCalendarConstraints(calendarConstraints)
                .build()

        // Required to handle configuration changes
        // See https://github.com/material-components/material-components-android/issues/1688
        viewModel!!.tempLoyaltyCardField = loyaltyCardField
        supportFragmentManager.addFragmentOnAttachListener { _, fragment ->
            if (fragment.tag == PICK_DATE_REQUEST_KEY) {
                @Suppress("UNCHECKED_CAST") (fragment as? MaterialDatePicker<Long?>)?.addOnPositiveButtonClickListener(
                    MaterialPickerOnPositiveButtonClickListener { selection: Long? ->
                        val args = Bundle()
                        args.putLong(NEWLY_PICKED_DATE_ARGUMENT_KEY, selection!!)
                        supportFragmentManager.setFragmentResult(PICK_DATE_REQUEST_KEY, args)
                    })
            }
        }

        materialDatePicker.show(supportFragmentManager, PICK_DATE_REQUEST_KEY)
    }

    // Required to handle configuration changes
    // See https://github.com/material-components/material-components-android/issues/1688
    private fun setMaterialDatePickerResultListener() {
        @Suppress("UNCHECKED_CAST") val fragment =
            supportFragmentManager.findFragmentByTag(PICK_DATE_REQUEST_KEY) as? MaterialDatePicker<Long>

        fragment?.addOnPositiveButtonClickListener(MaterialPickerOnPositiveButtonClickListener { selectionUtc ->
            val args = Bundle()

            //MaterialDatePicker returns selections in UTC milliseconds.
            // The selection represents the UTC timestamp at midnight (00:00:00 UTC) of the selected calendar date
            args.putLong(NEWLY_PICKED_DATE_ARGUMENT_KEY, selectionUtc)
            supportFragmentManager.setFragmentResult(PICK_DATE_REQUEST_KEY, args)
        })

        supportFragmentManager.setFragmentResultListener(
            PICK_DATE_REQUEST_KEY, this
        ) { _, result ->
            val selectionUtc = result.getLong(NEWLY_PICKED_DATE_ARGUMENT_KEY)
            val newDate = utcMillisToLocalDate(selectionUtc)

            val tempLoyaltyCardField =
                viewModel!!.tempLoyaltyCardField
                    ?: throw AssertionError("tempLoyaltyCardField is null unexpectedly!")
            when (tempLoyaltyCardField) {
                LoyaltyCardField.validFrom -> {
                    formatDateField(
                        context = this@LoyaltyCardEditActivity,
                        textField = binding.validFromField,
                        date = newDate
                    )
                    setLoyaltyCardValidFrom(newDate)
                }

                LoyaltyCardField.expiry -> {
                    formatDateField(
                        context = this@LoyaltyCardEditActivity,
                        textField = binding.expiryField,
                        date = newDate
                    )
                    setLoyaltyCardExpiry(newDate)
                }

                else -> throw AssertionError("Unexpected field: $tempLoyaltyCardField")
            }
        }
    }

    private val defaultMinDateOfDatePicker: Long
        get() {
            val minDateCalendar = Calendar.getInstance()
            minDateCalendar.set(1970, 0, 1)
            return minDateCalendar.getTimeInMillis()
        }

    private val defaultMaxDateOfDatePicker: Long
        get() {
            val maxDateCalendar = Calendar.getInstance()
            maxDateCalendar.set(2100, 11, 31)
            return maxDateCalendar.getTimeInMillis()
        }

    private fun doSave() {

        // If we are done saving, ignore any queued up save button presses
        if (isFinishing) return

        if (tempStoredOldBarcodeValue != null) {
            askBarcodeChange { performSave() }
        } else {
            performSave()
        }
    }

    private fun performSave() {
        var hasError = false

        with(viewModel!!.loyaltyCard) {
            if (store.isEmpty()) {
                binding.storeNameEdit.error = getString(R.string.field_must_not_be_empty)

                // Focus element
                selectTab(0)
                binding.storeNameEdit.requestFocus()
                hasError = true
            }

            if (cardId.isEmpty()) {
                binding.cardIdView.error = getString(R.string.field_must_not_be_empty)

                // Focus element if first error element
                if (!hasError) {
                    selectTab(0)
                    binding.cardIdView.requestFocus()
                    hasError = true
                }
            }
        }

        if (!validBalance) {
            binding.balanceField.error = getString(R.string.balanceParsingFailed)

            // Focus element if first error element
            if (!hasError) {
                selectTab(1)
                binding.balanceField.requestFocus()
                hasError = true
            }
        }

        if (hasError) return

        val selectedGroups = binding.groupChips.checkedChipIds.mapNotNull { chipId ->
            binding.groupChips.findViewById<Chip>(chipId)?.tag as? Group
        }

        with(viewModel!!.loyaltyCard) {

            // Both update and new card save with lastUsed set to null
            // This makes the DBHelper set it to the current date
            // So that new and edited card are always on top when sorting by recently used
            if (viewModel!!.updateLoyaltyCard) {
                DBHelper.updateLoyaltyCard(
                    database,
                    this@LoyaltyCardEditActivity,
                    viewModel!!.loyaltyCardId,
                    store,
                    note,
                    validFrom,
                    expiry,
                    balance,
                    balanceType,
                    cardId,
                    barcodeId,
                    barcodeType,
                    barcodeEncoding,
                    headerColor,
                    starStatus,
                    null,
                    archiveStatus
                )
            } else {
                viewModel!!.loyaltyCardId = DBHelper.insertLoyaltyCard(
                    database,
                    this@LoyaltyCardEditActivity,
                    store,
                    note,
                    validFrom,
                    expiry,
                    balance,
                    balanceType,
                    cardId,
                    barcodeId,
                    barcodeType,
                    barcodeEncoding,
                    headerColor,
                    0,
                    null,
                    0
                ).toInt()
            }
        }
        try {
            Utils.saveCardImage(
                this,
                viewModel!!.loyaltyCard.getImageFront(this),
                viewModel!!.loyaltyCardId,
                ImageLocationType.front
            )
            Utils.saveCardImage(
                this,
                viewModel!!.loyaltyCard.getImageBack(this),
                viewModel!!.loyaltyCardId,
                ImageLocationType.back
            )
            Utils.saveCardImage(
                this,
                viewModel!!.loyaltyCard.getImageThumbnail(this),
                viewModel!!.loyaltyCardId,
                ImageLocationType.icon
            )
        } catch (e: IOException) {
            Log.e(TAG, "Failed saving card images", e)
        }

        DBHelper.setLoyaltyCardGroups(
            database, this, viewModel!!.loyaltyCardId, selectedGroups
        )

        ShortcutHelper.updateShortcuts(this)

        if (viewModel!!.duplicateFromLoyaltyCardId) {
            val intent = Intent(applicationContext, MainActivity::class.java)
            startActivity(intent)
        }

        finish()
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.card_add_menu, menu)

        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            askBeforeQuitIfChanged()
            return true
        }

        return super.onOptionsItemSelected(item)
    }

    fun startCropper(sourceImagePath: String) {
        startCropperUri("file://$sourceImagePath".toUri())
    }

    @SuppressLint("UseKtx")
    fun startCropperUri(sourceUri: Uri) {
        Log.d("cropper", "launching cropper with image ${sourceUri.path}")
        val cropOutput = Utils.createTempFile(this, tempCropImageName)
        val destUri = "file://${cropOutput.absolutePath}".toUri()
        Log.d("cropper", "asking cropper to output to $destUri")

        // sniff the input image for width and height to work around a ucrop bug
        val title = when {
            requestedFrontImage() -> resources.getString(R.string.setFrontImage)
            requestedBackImage() -> resources.getString(R.string.setBackImage)
            requestedIcon() -> resources.getString(R.string.setIcon)
            else -> {
                Toast.makeText(this, R.string.generic_error_please_retry, Toast.LENGTH_LONG).show()
                return
            }
        }

        val cardShapeDefault: Boolean
        val sourceWidth: Float
        val sourceHeight: Float
        if (requestedIcon()) {
            cardShapeDefault = true
            sourceWidth = 0f
            sourceHeight = 0f
        } else { // sniff the input image for width and height to work around a ucrop bug
            val image: Bitmap? = try {
                contentResolver.openInputStream(sourceUri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            } catch (e: Exception) {
                Log.w(
                    "cropper",
                    "failed opening bitmap for initial width and height for ucrop $sourceUri",
                    e
                )
                null
            }
            if (image == null) {
                Log.d(
                    "cropper",
                    "failed loading bitmap for initial width and height for ucrop $sourceUri"
                )
                cardShapeDefault = true
                sourceWidth = 0f
                sourceHeight = 0f
            } else {
                val (width, height) = try {
                    contentResolver.openInputStream(sourceUri)!!.use { stream ->
                        val exif = ExifInterface(stream)
                        val rotated = Utils.rotateBitmap(image, exif)
                        rotated.width.toFloat() to rotated.height.toFloat()
                    }
                } catch (e: Exception) {
                    Log.w(
                        "cropper",
                        "failed opening image for exif reading before setting initial width and height for ucrop",
                        e
                    )
                    image.width.toFloat() to image.height.toFloat()
                }

                cardShapeDefault = false
                sourceWidth = width
                sourceHeight = height
            }
        }

        val cropperOptions = createCropperOptions(
            toolbarTitle = title,
            cardShapeDefault = cardShapeDefault,
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight
        )

        val ucropIntent = UCrop.of(sourceUri, destUri).withOptions(cropperOptions).getIntent(this)

        ucropIntent.setClass(this, UCropWrapper::class.java)

        for (i in 0..<binding.toolbar.childCount) { // send toolbar font details to ucrop wrapper
            val child = binding.toolbar.getChildAt(i)
            if (child is AppCompatTextView) {
                ucropIntent.putExtra(
                    UCropWrapper.UCROP_TOOLBAR_TYPEFACE_STYLE, child.typeface!!.style
                )
                break
            }
        }

        cropperLauncher.launch(ucropIntent)
    }

    private fun generateBarcode() {
        viewModel!!.taskHandler.flushTaskList(TaskHandler.TYPE.BARCODE, true, false, false)

        val cardIdString =
            if (viewModel!!.loyaltyCard.barcodeId != null) viewModel!!.loyaltyCard.barcodeId else viewModel!!.loyaltyCard.cardId
        val barcodeFormat = viewModel!!.loyaltyCard.barcodeType
        val barcodeEncoding = viewModel!!.loyaltyCard.barcodeEncoding

        if (cardIdString.isNullOrEmpty() || barcodeFormat == null) {
            binding.barcodeLayout.visibility = View.GONE
            return
        }

        binding.barcodeLayout.visibility = View.VISIBLE

        if (binding.barcode.height == 0) {
            Log.d(
                TAG, "ImageView size is not known known at start, waiting for load"
            ) // The size of the ImageView is not yet available as it has not
            // yet been drawn. Wait for it to be drawn so the size is available.
            binding.barcode.getViewTreeObserver()
                .addOnGlobalLayoutListener(object : OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        binding.barcode.getViewTreeObserver().removeOnGlobalLayoutListener(this)

                        Log.d(TAG, "ImageView size now known")
                        val barcodeWriter = BarcodeImageWriterTask(
                            applicationContext,
                            binding.barcode,
                            cardIdString,
                            barcodeFormat,
                            barcodeEncoding,
                            null,
                            false,
                            this@LoyaltyCardEditActivity,
                            true,
                            false
                        )
                        viewModel!!.taskHandler.executeTask(TaskHandler.TYPE.BARCODE, barcodeWriter)
                    }
                })
        } else {
            Log.d(TAG, "ImageView size known known, creating barcode")
            val barcodeWriter = BarcodeImageWriterTask(
                applicationContext,
                binding.barcode,
                cardIdString,
                barcodeFormat,
                barcodeEncoding,
                null,
                false,
                this,
                true,
                false
            )
            viewModel!!.taskHandler.executeTask(TaskHandler.TYPE.BARCODE, barcodeWriter)
        }
    }

    private fun generateIcon(store: String?) {
        val headerColor = viewModel!!.loyaltyCard.headerColor ?: return

        if (viewModel!!.loyaltyCard.getImageThumbnail(this) == null) {
            binding.thumbnail.setBackgroundColor(headerColor)

            val letterBitmap = Utils.generateIcon(this, store, headerColor)

            if (letterBitmap != null) {
                binding.thumbnail.setImageBitmap(letterBitmap.getLetterTile())
            } else {
                binding.thumbnail.setImageBitmap(null)
            }
        }

        binding.thumbnail.minimumWidth = binding.thumbnail.height
    }

    private fun showPart(part: String) {
        if (tempStoredOldBarcodeValue != null) {
            askBarcodeChange { performShowPart(part) }
        } else {
            performShowPart(part)
        }
    }

    private fun performShowPart(part: String) {
        val isCard = part == getString(R.string.card)
        val isOptions = part == getString(R.string.options)
        val isPhotos = part == getString(R.string.photos)

        if (!isCard && !isOptions && !isPhotos) {
            throw UnsupportedOperationException("Unknown part: $part")
        }

        binding.cardPart.isVisible = isCard
        binding.optionsPart.isVisible = isOptions
        binding.picturesPart.isVisible = isPhotos

        if (isCard) {
            generateBarcode()
        }
    }

    private fun currencyPrioritizeLocaleSymbols(currencyList: ArrayList<String?>, locale: Locale) {
        try {
            val currencySymbol = getCurrencySymbol(Currency.getInstance(locale))
            currencyList.remove(currencySymbol)
            currencyList.add(0, currencySymbol)
        } catch (e: IllegalArgumentException) {
            Log.d(TAG, "Could not get currency data for locale info: $e")
        }
    }

    private fun getCurrencySymbol(currency: Currency): String? { // Workaround for Android bug where the output of Currency.getSymbol() changes.
        return currencySymbols[currency.currencyCode]
    }

    companion object {
        private const val TAG = "Catima"
        private const val PICK_DATE_REQUEST_KEY = "pick_date_request"
        private const val NEWLY_PICKED_DATE_ARGUMENT_KEY = "newly_picked_date"

        private const val PERMISSION_REQUEST_CAMERA_IMAGE_FRONT = 100
        private const val PERMISSION_REQUEST_CAMERA_IMAGE_BACK = 101
        private const val PERMISSION_REQUEST_CAMERA_IMAGE_ICON = 102
        private const val PERMISSION_REQUEST_STORAGE_IMAGE_FRONT = 103
        private const val PERMISSION_REQUEST_STORAGE_IMAGE_BACK = 104
        private const val PERMISSION_REQUEST_STORAGE_IMAGE_ICON = 105

        const val BUNDLE_ID: String = "id"
        const val BUNDLE_DUPLICATE_ID: String = "duplicateId"
        const val BUNDLE_UPDATE: String = "update"
        const val BUNDLE_OPEN_SET_ICON_MENU: String = "openSetIconMenu"
        const val BUNDLE_ADDGROUP: String = "addGroup"

        private val tempCameraImageName =
            LoyaltyCardEditActivity::class.java.getSimpleName() + "_camera_image.jpg"
        private val tempCropImageName =
            LoyaltyCardEditActivity::class.java.getSimpleName() + "_crop_image.png"
        private val tempCropImageFormat = CompressFormat.PNG

        @JvmStatic
        fun formatDateField(context: Context, textField: EditText, date: Date?) {
            textField.setTag(date)

            textField.setText(
                if (date == null) {
                    @StringRes val textRes: Int = when (textField.id) {
                        R.id.validFromField -> R.string.anyDate
                        R.id.expiryField -> R.string.never
                        else -> throw IllegalArgumentException("Unknown textField Id ${textField.id}")
                    }
                    context.getString(textRes)
                } else {
                    DateFormat.getDateInstance(DateFormat.LONG).format(date)
                }
            )
        }

        private fun localDateToUtcMillis(date: Date): Long {
            val localCal = Calendar.getInstance().apply { time = date }
            return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(
                    localCal[Calendar.YEAR],
                    localCal[Calendar.MONTH],
                    localCal[Calendar.DAY_OF_MONTH]
                )
            }.timeInMillis
        }

        private fun utcMillisToLocalDate(utcMillis: Long): Date {
            val utcCalendar = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = utcMillis
            }
            return Calendar.getInstance().apply {
                clear()
                set(
                    utcCalendar[Calendar.YEAR],
                    utcCalendar[Calendar.MONTH],
                    utcCalendar[Calendar.DAY_OF_MONTH]
                )
            }.time
        }
    }
}