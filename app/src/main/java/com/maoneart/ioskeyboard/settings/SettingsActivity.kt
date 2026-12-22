package com.maoneart.ioskeyboard.settings

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.switchmaterial.SwitchMaterial
import com.maoneart.ioskeyboard.R
import com.maoneart.ioskeyboard.ai.AiAssistantManager
import com.maoneart.ioskeyboard.audio.AudioHapticManager
import com.maoneart.ioskeyboard.preferences.KeyboardPreferences
import com.maoneart.ioskeyboard.theme.CustomThemeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: KeyboardPreferences
    private lateinit var audioPreview: AudioHapticManager
    private val settingsScope = CoroutineScope(Dispatchers.Main + Job())
    private var onCustomPhotoUpdated: (() -> Unit)? = null

    private val pickCustomPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        Toast.makeText(this, "Memproses foto...", Toast.LENGTH_SHORT).show()
        Thread {
            val saved = CustomThemeManager.savePhotoFromUri(this, uri)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (saved) {
                    prefs.customPhotoUpdatedAt = System.currentTimeMillis()
                    prefs.themeMode = "photo"
                    updateThemeLabel()
                    onCustomPhotoUpdated?.invoke()
                    Toast.makeText(this, "Tema Foto Kustom aktif! 🖼️", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Gagal membaca gambar. Coba foto lain.", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private lateinit var cardEnableIme: LinearLayout
    private lateinit var ivEnableStatus: ImageView
    private lateinit var tvEnableTitle: TextView
    private lateinit var tvEnableDesc: TextView
    private lateinit var tvEnableBadge: TextView

    private lateinit var cardSelectIme: LinearLayout
    private lateinit var ivSelectStatus: ImageView
    private lateinit var tvSelectTitle: TextView
    private lateinit var tvSelectDesc: TextView
    private lateinit var tvSelectBadge: TextView

    private lateinit var tvCurrentTheme: TextView
    private lateinit var tvOneHandedMode: TextView
    private lateinit var tvKeyboardHeight: TextView
    private lateinit var seekBarKeyboardHeight: SeekBar
    private lateinit var tvSoundProfile: TextView
    private lateinit var tvSoundVolume: TextView
    private lateinit var seekBarSoundVolume: SeekBar
    private lateinit var tvHapticStrength: TextView
    private lateinit var seekBarHapticStrength: SeekBar
    private lateinit var tvActiveLanguage: TextView
    private lateinit var tvTranslatePair: TextView
    private lateinit var etTestInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        prefs = KeyboardPreferences(this)
        audioPreview = AudioHapticManager(this, prefs)

        initViews()
        bindData()

        if (intent?.getBooleanExtra("open_snippets", false) == true) {
            window.decorView.post { showQuickSnippetsDialog() }
        }
        if (intent?.getBooleanExtra("open_ai_settings", false) == true) {
            window.decorView.post { showAiSettingsDialog() }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        settingsScope.cancel()
        if (::audioPreview.isInitialized) {
            audioPreview.destroy()
        }
    }

    override fun onResume() {
        super.onResume()
        updateSetupCards()
    }

    private fun initViews() {
        cardEnableIme = findViewById(R.id.cardEnableIme)
        ivEnableStatus = findViewById(R.id.ivEnableStatus)
        tvEnableTitle = findViewById(R.id.tvEnableTitle)
        tvEnableDesc = findViewById(R.id.tvEnableDesc)
        tvEnableBadge = findViewById(R.id.tvEnableBadge)

        cardSelectIme = findViewById(R.id.cardSelectIme)
        ivSelectStatus = findViewById(R.id.ivSelectStatus)
        tvSelectTitle = findViewById(R.id.tvSelectTitle)
        tvSelectDesc = findViewById(R.id.tvSelectDesc)
        tvSelectBadge = findViewById(R.id.tvSelectBadge)

        val rowTheme = findViewById<LinearLayout>(R.id.rowTheme)
        tvCurrentTheme = findViewById(R.id.tvCurrentTheme)
        val switchKeyPopup = findViewById<SwitchMaterial>(R.id.switchKeyPopup)
        val switchNumberRow = findViewById<SwitchMaterial>(R.id.switchNumberRow)
        val switchLongPressSymbol = findViewById<SwitchMaterial>(R.id.switchLongPressSymbol)
        val rowOneHandedMode = findViewById<LinearLayout>(R.id.rowOneHandedMode)
        tvOneHandedMode = findViewById(R.id.tvOneHandedMode)
        tvKeyboardHeight = findViewById(R.id.tvKeyboardHeight)
        seekBarKeyboardHeight = findViewById(R.id.seekBarKeyboardHeight)

        val switchSound = findViewById<SwitchMaterial>(R.id.switchSound)
        val rowSoundProfile = findViewById<LinearLayout>(R.id.rowSoundProfile)
        tvSoundProfile = findViewById(R.id.tvSoundProfile)
        tvSoundVolume = findViewById(R.id.tvSoundVolume)
        seekBarSoundVolume = findViewById(R.id.seekBarSoundVolume)

        val switchHaptic = findViewById<SwitchMaterial>(R.id.switchHaptic)
        tvHapticStrength = findViewById(R.id.tvHapticStrength)
        seekBarHapticStrength = findViewById(R.id.seekBarHapticStrength)

        val rowLanguage = findViewById<LinearLayout>(R.id.rowLanguage)
        tvActiveLanguage = findViewById(R.id.tvActiveLanguage)
        val switchAutoCorrect = findViewById<SwitchMaterial>(R.id.switchAutoCorrect)
        val switchDoubleSpace = findViewById<SwitchMaterial>(R.id.switchDoubleSpace)
        val rowDownloadLanguages = findViewById<LinearLayout>(R.id.rowDownloadLanguages)

        val switchLiveTranslate = findViewById<SwitchMaterial>(R.id.switchLiveTranslate)
        val switchCalculator = findViewById<SwitchMaterial>(R.id.switchCalculator)
        val rowTranslatePair = findViewById<LinearLayout>(R.id.rowTranslatePair)
        tvTranslatePair = findViewById(R.id.tvTranslatePair)

        etTestInput = findViewById(R.id.etTestInput)
        val btnClearTest = findViewById<TextView>(R.id.btnClearTest)

        // Setup Card Actions
        cardEnableIme.setOnClickListener {
            val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
            startActivity(intent)
        }

        cardSelectIme.setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }

        rowTheme.setOnClickListener {
            showThemeDialog()
        }

        findViewById<LinearLayout>(R.id.rowCustomPhotoTheme)?.setOnClickListener {
            showCustomPhotoThemeDialog()
        }

        findViewById<LinearLayout>(R.id.rowAiSettings)?.setOnClickListener {
            showAiSettingsDialog()
        }

        switchKeyPopup.setOnCheckedChangeListener { _, isChecked ->
            prefs.isKeyPopupEnabled = isChecked
        }

        switchNumberRow?.setOnCheckedChangeListener { _, isChecked ->
            prefs.isNumberRowEnabled = isChecked
        }

        switchLongPressSymbol?.setOnCheckedChangeListener { _, isChecked ->
            prefs.isLongPressSymbolEnabled = isChecked
        }

        rowOneHandedMode?.setOnClickListener {
            showOneHandedModeDialog()
        }

        seekBarKeyboardHeight.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val pct = (85 + progress).coerceIn(85, 125)
                    prefs.keyboardHeightScale = pct
                    updateKeyboardHeightLabel()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                try { audioPreview.previewHapticFeedback(seekBar) } catch (_: Throwable) {}
            }
        })

        switchSound.setOnCheckedChangeListener { _, isChecked ->
            prefs.isSoundEnabled = isChecked
        }

        rowSoundProfile.setOnClickListener {
            showSoundProfileDialog()
        }

        seekBarSoundVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    prefs.soundVolume = progress / 100f
                    tvSoundVolume.text = "$progress%"
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                try {
                    audioPreview.previewSoundProfile(prefs.soundProfile)
                } catch (_: Throwable) {}
            }
        })

        switchHaptic.setOnCheckedChangeListener { _, isChecked ->
            prefs.isHapticEnabled = isChecked
        }

        seekBarHapticStrength.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val ms = progress.coerceAtLeast(5)
                    prefs.hapticStrength = ms
                    tvHapticStrength.text = "$ms ms"
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                try {
                    audioPreview.previewHapticFeedback(seekBar)
                } catch (_: Throwable) {}
            }
        })

        rowLanguage.setOnClickListener {
            showLanguageDialog()
        }

        findViewById<SwitchMaterial>(R.id.switchAutoCapitalization)?.setOnCheckedChangeListener { _, isChecked ->
            prefs.isAutoCapitalizationEnabled = isChecked
        }

        switchAutoCorrect.setOnCheckedChangeListener { _, isChecked ->
            prefs.isAutoCorrectEnabled = isChecked
        }

        switchDoubleSpace.setOnCheckedChangeListener { _, isChecked ->
            prefs.isDoubleSpacePeriodEnabled = isChecked
        }

        findViewById<SwitchMaterial>(R.id.switchSmartPunctuation)?.setOnCheckedChangeListener { _, isChecked ->
            prefs.isSmartPunctuationEnabled = isChecked
        }

        findViewById<View>(R.id.rowSmartPunctuation)?.setOnClickListener {
            showSmartPunctuationGuideDialog()
        }

        rowDownloadLanguages.setOnClickListener {
            startActivity(Intent(this, LanguageDownloadActivity::class.java))
        }

        findViewById<SwitchMaterial>(R.id.switchPredictiveText)?.setOnCheckedChangeListener { _, isChecked ->
            prefs.isPredictiveTextEnabled = isChecked
        }

        findViewById<LinearLayout>(R.id.rowTextReplacement)?.setOnClickListener {
            showTextReplacementDialog()
        }

        findViewById<LinearLayout>(R.id.rowQuickSnippets)?.setOnClickListener {
            showQuickSnippetsDialog()
        }

        findViewById<SwitchMaterial>(R.id.switchSwipeTyping)?.setOnCheckedChangeListener { _, isChecked ->
            prefs.isSwipeTypingEnabled = isChecked
        }

        findViewById<SwitchMaterial>(R.id.switchSpaceTrackpad)?.setOnCheckedChangeListener { _, isChecked ->
            prefs.isSpaceTrackpadEnabled = isChecked
        }

        findViewById<SwitchMaterial>(R.id.switchDictation)?.setOnCheckedChangeListener { _, isChecked ->
            prefs.isDictationEnabled = isChecked
        }

        switchLiveTranslate.setOnCheckedChangeListener { _, isChecked ->
            prefs.isLiveTranslateEnabled = isChecked
        }

        switchCalculator?.setOnCheckedChangeListener { _, isChecked ->
            prefs.isCalculatorEnabled = isChecked
        }

        rowTranslatePair.setOnClickListener {
            showTranslatePairDialog()
        }

        findViewById<LinearLayout>(R.id.rowAddSticker)?.setOnClickListener {
            startActivity(Intent(this, com.maoneart.ioskeyboard.sticker.StickerUploadActivity::class.java))
        }

        btnClearTest.setOnClickListener {
            etTestInput.setText("")
        }
    }

    private fun bindData() {
        updateThemeLabel()
        updateOneHandedLabel()
        updateKeyboardHeightLabel()
        updateSoundProfileLabel()
        updateSoundVolumeLabel()
        updateHapticStrengthLabel()
        updateLanguageLabel()
        updateTranslatePairLabel()
        updateSetupCards()

        findViewById<SwitchMaterial>(R.id.switchKeyPopup).isChecked = prefs.isKeyPopupEnabled
        findViewById<SwitchMaterial>(R.id.switchNumberRow)?.isChecked = prefs.isNumberRowEnabled
        findViewById<SwitchMaterial>(R.id.switchLongPressSymbol)?.isChecked = prefs.isLongPressSymbolEnabled
        findViewById<SwitchMaterial>(R.id.switchSound).isChecked = prefs.isSoundEnabled
        findViewById<SwitchMaterial>(R.id.switchHaptic).isChecked = prefs.isHapticEnabled
        findViewById<SwitchMaterial>(R.id.switchAutoCapitalization)?.isChecked = prefs.isAutoCapitalizationEnabled
        findViewById<SwitchMaterial>(R.id.switchAutoCorrect).isChecked = prefs.isAutoCorrectEnabled
        findViewById<SwitchMaterial>(R.id.switchDoubleSpace).isChecked = prefs.isDoubleSpacePeriodEnabled
        findViewById<SwitchMaterial>(R.id.switchSmartPunctuation)?.isChecked = prefs.isSmartPunctuationEnabled
        findViewById<SwitchMaterial>(R.id.switchPredictiveText)?.isChecked = prefs.isPredictiveTextEnabled
        findViewById<SwitchMaterial>(R.id.switchSwipeTyping)?.isChecked = prefs.isSwipeTypingEnabled
        findViewById<SwitchMaterial>(R.id.switchSpaceTrackpad)?.isChecked = prefs.isSpaceTrackpadEnabled
        findViewById<SwitchMaterial>(R.id.switchDictation)?.isChecked = prefs.isDictationEnabled
        findViewById<SwitchMaterial>(R.id.switchLiveTranslate).isChecked = prefs.isLiveTranslateEnabled
        findViewById<SwitchMaterial>(R.id.switchCalculator)?.isChecked = prefs.isCalculatorEnabled
    }

    private fun isImeEnabled(): Boolean {
        return try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return false
            val enabledMethods = imm.enabledInputMethodList
            val myPackageName = packageName
            for (method in enabledMethods) {
                if (method.packageName == myPackageName) {
                    return true
                }
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun isImeSelected(): Boolean {
        return try {
            val currentIme = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            currentIme != null && currentIme.contains(packageName)
        } catch (_: Throwable) {
            false
        }
    }

    private fun updateSetupCards() {
        val enabled = isImeEnabled()
        val selected = isImeSelected()

        if (enabled) {
            cardEnableIme.background = ContextCompat.getDrawable(this, R.drawable.card_bg_setup_active)
            ivEnableStatus.setImageResource(R.drawable.ic_settings_check_circle)
            tvEnableTitle.text = "1. Keyboard Telah Aktif"
            tvEnableDesc.text = "Telah diizinkan di pengaturan input Android"
            tvEnableBadge.text = "Aktif ✓"
            tvEnableBadge.setTextColor(ContextCompat.getColor(this, R.color.ios_green))
        } else {
            cardEnableIme.background = ContextCompat.getDrawable(this, R.drawable.card_bg_ios)
            ivEnableStatus.setImageResource(R.drawable.ic_chevron_right)
            tvEnableTitle.text = "1. Aktifkan di Pengaturan Sistem"
            tvEnableDesc.text = "Ketuk untuk mengaktifkan IME di sistem Android"
            tvEnableBadge.text = "Ketuk"
            tvEnableBadge.setTextColor(ContextCompat.getColor(this, R.color.ios_blue))
        }

        if (selected) {
            cardSelectIme.background = ContextCompat.getDrawable(this, R.drawable.card_bg_setup_active)
            ivSelectStatus.setImageResource(R.drawable.ic_settings_check_circle)
            tvSelectTitle.text = "2. Keyboard Utama Terpilih"
            tvSelectDesc.text = "Sedang aktif sebagai keyboard default saat ini"
            tvSelectBadge.text = "Default ✓"
            tvSelectBadge.setTextColor(ContextCompat.getColor(this, R.color.ios_green))
        } else {
            cardSelectIme.background = ContextCompat.getDrawable(this, R.drawable.card_bg_ios)
            ivSelectStatus.setImageResource(R.drawable.ic_chevron_right)
            tvSelectTitle.text = "2. Pilih sebagai Keyboard Utama"
            tvSelectDesc.text = "Ketuk untuk menjadikan default keyboard Anda"
            tvSelectBadge.text = "Pilih"
            tvSelectBadge.setTextColor(ContextCompat.getColor(this, R.color.ios_blue))
        }
    }

    private fun updateThemeLabel() {
        tvCurrentTheme.text = when (prefs.themeMode) {
            "dark" -> "iOS Dark"
            "light" -> "iOS Light"
            "woody" -> "Woody (Sony Xperia) 🪵"
            "onepiece" -> "One Piece (Bajak Laut) 🏴‍☠️"
            "avengers" -> "Avengers: Doomsday 🛡️"
            "photo" -> "Foto Kustom 🖼️"
            else -> "Otomatis"
        }
    }

    private fun updateSoundProfileLabel() {
        tvSoundProfile.text = when (prefs.soundProfile) {
            "samsung" -> "Samsung One UI"
            "system" -> "Suara Sistem HP"
            "mechanical" -> "Mechanical Click"
            "soft" -> "Soft Thock"
            else -> "iOS Tock"
        }
    }

    private fun showIosOptionPickerDialog(
        title: String,
        subtitle: String? = null,
        options: List<String>,
        selectedIndex: Int,
        dismissOnSelect: Boolean = true,
        closeButtonText: String = if (dismissOnSelect) "Batal" else "Selesai",
        onSelect: (Int) -> Unit
    ) {
        if (isFinishing || isDestroyed) return
        val dialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            window?.setDimAmount(0.38f)
        }

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_modal)
            setPadding(dp(18), dp(18), dp(18), dp(16))
        }

        rootCard.addView(TextView(this).apply {
            text = title
            textSize = 17.5f
            setTextColor(Color.parseColor("#1C1C1E"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            setPadding(dp(2), 0, dp(2), if (subtitle.isNullOrBlank()) dp(12) else dp(3))
        })

        if (!subtitle.isNullOrBlank()) {
            rootCard.addView(TextView(this).apply {
                text = subtitle
                textSize = 12.5f
                setTextColor(Color.parseColor("#8E8E93"))
                setPadding(dp(2), 0, dp(2), dp(12))
            })
        }

        val listWrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#F5F5F7"))
                setStroke(dp(1).coerceAtLeast(1), Color.parseColor("#E5E5EA"))
            }
        }

        var currentIdx = selectedIndex
        val rowRefs = mutableListOf<Triple<LinearLayout, TextView, TextView>>()

        fun updateRowVisuals() {
            for ((idx, triple) in rowRefs.withIndex()) {
                val (row, labelTv, checkCircle) = triple
                val isActive = (idx == currentIdx)
                labelTv.setTextColor(Color.parseColor(if (isActive) "#007AFF" else "#1C1C1E"))
                labelTv.typeface = android.graphics.Typeface.create(
                    "sans-serif-medium",
                    if (isActive) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
                )
                row.setBackgroundColor(if (isActive) Color.parseColor("#F0F7FF") else Color.TRANSPARENT)

                checkCircle.background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    if (isActive) {
                        setColor(Color.parseColor("#007AFF"))
                    } else {
                        setColor(Color.TRANSPARENT)
                        setStroke((1.6f * resources.displayMetrics.density).toInt().coerceAtLeast(1), Color.parseColor("#C7C7CC"))
                    }
                }
                checkCircle.text = if (isActive) "✓" else ""
            }
        }

        for ((idx, optionText) in options.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(13), dp(14), dp(13))
                isClickable = true
                isFocusable = true
            }

            val labelTv = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(0, 0, dp(10), 0)
                }
                text = optionText
                textSize = 15f
            }

            val checkCircle = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
                gravity = android.view.Gravity.CENTER
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }

            row.addView(labelTv)
            row.addView(checkCircle)
            rowRefs.add(Triple(row, labelTv, checkCircle))

            row.setOnClickListener {
                currentIdx = idx
                updateRowVisuals()
                onSelect(idx)
                if (dismissOnSelect) {
                    dialog.dismiss()
                }
            }
            listWrapper.addView(row)

            if (idx < options.lastIndex) {
                listWrapper.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (0.6f * resources.displayMetrics.density).toInt().coerceAtLeast(1)
                    ).apply { setMargins(dp(14), 0, 0, 0) }
                    setBackgroundColor(Color.parseColor("#E5E5EA"))
                })
            }
        }
        updateRowVisuals()

        val maxScrollH = (resources.displayMetrics.heightPixels * 0.50f).toInt()
        val scroll = object : android.widget.ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val capped = View.MeasureSpec.makeMeasureSpec(maxScrollH, View.MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, capped)
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            addView(listWrapper)
        }
        rootCard.addView(scroll)

        val btnClose = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply { setMargins(0, dp(14), 0, 0) }
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_gray)
            text = closeButtonText
            setTextColor(Color.parseColor("#007AFF"))
            textSize = 15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        rootCard.addView(btnClose)

        dialog.setContentView(rootCard)
        val dialogWidth = (resources.displayMetrics.widthPixels * 0.90f).toInt()
        dialog.window?.setLayout(dialogWidth, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        try {
            dialog.show()
        } catch (_: Throwable) {}
    }

    private fun showSoundProfileDialog() {
        val profiles = arrayOf("ios", "samsung", "system", "mechanical", "soft")
        val options = listOf(
            "iOS Tock (Default Apple)",
            "Samsung One UI (Crisp Pop)",
            "Suara Sistem HP (Bawaan Android)",
            "Mechanical Click (Tactile Switch)",
            "Soft Thock (Lembut & Halus)"
        )
        val currentSelection = profiles.indexOf(prefs.soundProfile).let { if (it >= 0) it else 0 }

        showIosOptionPickerDialog(
            title = "Gaya Suara Ketikan",
            subtitle = "Ketuk untuk mencoba pratinjau suara secara langsung.",
            options = options,
            selectedIndex = currentSelection,
            dismissOnSelect = false,
            closeButtonText = "Selesai"
        ) { which ->
            val chosen = profiles[which]
            prefs.soundProfile = chosen
            updateSoundProfileLabel()
            audioPreview.previewSoundProfile(chosen)
        }
    }

    private fun updateSoundVolumeLabel() {
        val pct = (prefs.soundVolume * 100).toInt().coerceIn(0, 100)
        tvSoundVolume.text = "$pct%"
        seekBarSoundVolume.progress = pct
    }

    private fun updateHapticStrengthLabel() {
        val ms = prefs.hapticStrength.coerceIn(5, 100)
        tvHapticStrength.text = "$ms ms"
        seekBarHapticStrength.progress = ms
    }

    private fun updateLanguageLabel() {
        tvActiveLanguage.text = when (prefs.activeLanguage) {
            "en" -> "English"
            else -> "Indonesia"
        }
    }

    private fun updateTranslatePairLabel() {
        val src = prefs.translateSourceLang.uppercase()
        val tgt = prefs.translateTargetLang.uppercase()
        tvTranslatePair.text = "$src ➔ $tgt"
    }

    private fun showThemeDialog() {
        val options = listOf(
            "Otomatis (Ikuti Sistem)",
            "iOS Light (Terang)",
            "iOS Dark (Gelap)",
            "Woody (Sony Xperia Edition)",
            "One Piece (Bajak Laut)",
            "Avengers: Doomsday",
            "Foto Kustom (Pilih dari Galeri)"
        )
        val currentSelection = when (prefs.themeMode) {
            "light" -> 1
            "dark" -> 2
            "woody" -> 3
            "onepiece" -> 4
            "avengers" -> 5
            "photo" -> 6
            else -> 0
        }

        showIosOptionPickerDialog(
            title = "Tema Tampilan",
            subtitle = "Pilih gaya visual keyboard yang aktif.",
            options = options,
            selectedIndex = currentSelection,
            dismissOnSelect = true,
            closeButtonText = "Batal"
        ) { which ->
            if (which == 6) {
                if (CustomThemeManager.hasCustomPhoto(this)) {
                    prefs.themeMode = "photo"
                    updateThemeLabel()
                    Toast.makeText(this, "Tema Foto Kustom diaktifkan", Toast.LENGTH_SHORT).show()
                } else {
                    showCustomPhotoThemeDialog()
                }
                return@showIosOptionPickerDialog
            }
            prefs.themeMode = when (which) {
                1 -> "light"
                2 -> "dark"
                3 -> "woody"
                4 -> "onepiece"
                5 -> "avengers"
                else -> "auto"
            }
            updateThemeLabel()
            Toast.makeText(this, "Tema berhasil diperbarui", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showLanguageDialog() {
        val options = listOf("Bahasa Indonesia", "English")
        val currentSelection = if (prefs.activeLanguage == "en") 1 else 0

        showIosOptionPickerDialog(
            title = "Bahasa Utama",
            subtitle = "Digunakan untuk kamus koreksi & prediksi kata.",
            options = options,
            selectedIndex = currentSelection,
            dismissOnSelect = true,
            closeButtonText = "Batal"
        ) { which ->
            prefs.activeLanguage = if (which == 1) "en" else "id"
            updateLanguageLabel()
        }
    }

    private fun showTranslatePairDialog() {
        val pairs = listOf(
            "Indonesia ➔ English" to Pair("id", "en"),
            "English ➔ Indonesia" to Pair("en", "id"),
            "Indonesia ➔ Arab (العربية)" to Pair("id", "ar"),
            "Indonesia ➔ Jepang (日本語)" to Pair("id", "ja"),
            "Indonesia ➔ Korea (한국어)" to Pair("id", "ko"),
            "Indonesia ➔ Mandarin (中文)" to Pair("id", "zh")
        )
        val curPair = Pair(prefs.translateSourceLang.lowercase(), prefs.translateTargetLang.lowercase())
        val currentSelection = pairs.indexOfFirst { it.second == curPair }.let { if (it >= 0) it else -1 }

        showIosOptionPickerDialog(
            title = "Arah Terjemahan",
            subtitle = "Pasangan bahasa default saat panel terjemahan dibuka.",
            options = pairs.map { it.first },
            selectedIndex = currentSelection,
            dismissOnSelect = true,
            closeButtonText = "Batal"
        ) { which ->
            val selected = pairs[which].second
            prefs.translateSourceLang = selected.first
            prefs.translateTargetLang = selected.second
            updateTranslatePairLabel()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun showTextReplacementDialog() {
        if (isFinishing || isDestroyed) return
        val manager = com.maoneart.ioskeyboard.shortcut.TextReplacementManager(this)

        val dialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            window?.setDimAmount(0.45f)
        }

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_modal)
            val pad = dp(20)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // 1. iOS Top Header with Pill Button
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f)
        }

        val tvBadge = TextView(this).apply {
            text = "PINTASAN TEKS"
            textSize = 11f
            setTextColor(Color.parseColor("#8E8E93"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            letterSpacing = 0.06f
        }
        titleCol.addView(tvBadge)

        val tvTitle = TextView(this).apply {
            text = "Penggantian Teks"
            textSize = 19f
            setTextColor(Color.parseColor("#1C1C1E"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        }
        titleCol.addView(tvTitle)
        headerRow.addView(titleCol)

        // Apple Pill Button: "+ Tambah"
        val btnAdd = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(34)
            )
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_blue)
            setPadding(dp(14), 0, dp(14), 0)
            text = "+ Tambah"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            gravity = android.view.Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            isClickable = true
            setOnClickListener {
                dialog.dismiss()
                showAddShortcutDialog(manager)
            }
        }
        headerRow.addView(btnAdd)
        rootCard.addView(headerRow)

        val tvSubtitle = TextView(this).apply {
            text = "Ketik singkatan lalu spasi untuk menggantinya dengan frasa lengkap."
            textSize = 12.5f
            setTextColor(Color.parseColor("#8E8E93"))
            setPadding(0, dp(4), 0, dp(12))
        }
        rootCard.addView(tvSubtitle)

        // 2. iOS Cupertino Search Bar (vector magnifier icon, zero emoji!)
        val searchBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(38)
            ).apply { setMargins(0, 0, 0, dp(10)) }
            setPadding(dp(12), 0, dp(12), 0)
        }

        val ivSearch = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply {
                setMargins(0, 0, dp(8), 0)
            }
            setImageResource(R.drawable.ic_search_white)
            setColorFilter(Color.parseColor("#8E8E93"))
        }
        searchBar.addView(ivSearch)

        val etSearch = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f)
            background = null
            hint = "Cari singkatan atau frasa..."
            setHintTextColor(Color.parseColor("#8E8E93"))
            setTextColor(Color.parseColor("#1C1C1E"))
            textSize = 14f
            setSingleLine(true)
        }
        searchBar.addView(etSearch)
        rootCard.addView(searchBar)

        // 3. Single Clean Inset-Grouped White Card with Hairline Dividers (No double nested borders!)
        val outerListCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#F5F5F7"))
                setStroke(1, Color.parseColor("#E5E5EA"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val scrollView = android.widget.ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(260)
            )
            isFillViewport = true
        }

        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        fun populateList(query: String = "") {
            listContainer.removeAllViews()
            val shortcuts = manager.getAllReplacements().toSortedMap()
            val filtered = if (query.isBlank()) {
                shortcuts.entries.toList()
            } else {
                val q = query.trim().lowercase()
                shortcuts.entries.filter { (s, p) ->
                    s.lowercase().contains(q) || p.lowercase().contains(q)
                }
            }

            if (filtered.isEmpty()) {
                val emptyLayout = LinearLayout(this@SettingsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = android.view.Gravity.CENTER
                    setPadding(0, dp(32), 0, dp(32))
                }
                val emptyIcon = ImageView(this@SettingsActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                        gravity = android.view.Gravity.CENTER_HORIZONTAL
                    }
                    setImageResource(R.drawable.ic_sf_shortcut)
                    setColorFilter(Color.parseColor("#C7C7CC"))
                }
                emptyLayout.addView(emptyIcon)

                val emptyTitle = TextView(this@SettingsActivity).apply {
                    text = if (query.isBlank()) "Belum Ada Pintasan" else "Pintasan Tidak Ditemukan"
                    textSize = 15f
                    setTextColor(Color.parseColor("#1C1C1E"))
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    gravity = android.view.Gravity.CENTER
                    setPadding(0, dp(8), 0, dp(3))
                }
                emptyLayout.addView(emptyTitle)

                val emptyDesc = TextView(this@SettingsActivity).apply {
                    text = if (query.isBlank()) {
                        "Ketuk + Tambah untuk membuat singkatan seperti 'otw' → 'On the way'."
                    } else {
                        "Tidak ada singkatan yang cocok dengan '$query'."
                    }
                    textSize = 12.5f
                    setTextColor(Color.parseColor("#8E8E93"))
                    gravity = android.view.Gravity.CENTER
                    setPadding(dp(16), 0, dp(16), 0)
                }
                emptyLayout.addView(emptyDesc)
                listContainer.addView(emptyLayout)
            } else {
                for ((idx, entry) in filtered.withIndex()) {
                    val sKey = entry.key
                    val sPhrase = entry.value

                    val row = LinearLayout(this@SettingsActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setPadding(dp(14), dp(12), dp(12), dp(12))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                        isClickable = true
                        setOnClickListener {
                            dialog.dismiss()
                            showManageShortcutDialog(manager, sKey, sPhrase)
                        }
                    }

                    // Phrase on Left (Apple iOS Settings order: Phrase -> Shortcut!)
                    val tvPhrase = TextView(this@SettingsActivity).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f).apply {
                            setMargins(0, 0, dp(10), 0)
                        }
                        text = sPhrase
                        textSize = 14.5f
                        setTextColor(Color.parseColor("#1C1C1E"))
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }
                    row.addView(tvPhrase)

                    // Shortcut Pill Badge on Right
                    val badge = TextView(this@SettingsActivity).apply {
                        text = sKey
                        textSize = 12.5f
                        setTextColor(Color.parseColor("#007AFF"))
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.badge_bg_shortcut)
                        setPadding(dp(9), dp(3), dp(9), dp(3))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { setMargins(0, 0, dp(8), 0) }
                    }
                    row.addView(badge)

                    // Compact Circular Delete Button
                    val btnQuickDel = TextView(this@SettingsActivity).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
                        background = android.graphics.drawable.GradientDrawable().apply {
                            shape = android.graphics.drawable.GradientDrawable.OVAL
                            setColor(Color.parseColor("#1AFF3B30"))
                        }
                        text = "✕"
                        textSize = 11f
                        setTextColor(Color.parseColor("#FF3B30"))
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        gravity = android.view.Gravity.CENTER
                        isClickable = true
                        setOnClickListener {
                            showDeleteConfirmModal(manager, sKey, sPhrase) {
                                populateList(etSearch.text.toString())
                            }
                        }
                    }
                    row.addView(btnQuickDel)
                    listContainer.addView(row)

                    if (idx < filtered.lastIndex) {
                        listContainer.addView(View(this@SettingsActivity).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                (0.6f * resources.displayMetrics.density).toInt().coerceAtLeast(1)
                            ).apply { setMargins(dp(14), 0, 0, 0) }
                            setBackgroundColor(Color.parseColor("#E5E5EA"))
                        })
                    }
                }
            }
        }

        populateList()

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                populateList(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        scrollView.addView(listContainer)
        outerListCard.addView(scrollView)
        rootCard.addView(outerListCard)

        // 4. iOS Selesai Bottom Action Button
        val btnClose = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply { setMargins(0, dp(14), 0, 0) }
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_gray)
            text = "Selesai"
            setTextColor(Color.parseColor("#007AFF"))
            textSize = 15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        rootCard.addView(btnClose)

        dialog.setContentView(rootCard)
        val dialogWidth = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(dialogWidth, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        try {
            dialog.show()
        } catch (_: Throwable) {}
    }

    private fun showAddShortcutDialog(manager: com.maoneart.ioskeyboard.shortcut.TextReplacementManager) {
        if (isFinishing || isDestroyed) return
        val dialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            window?.setDimAmount(0.45f)
        }

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_modal)
            val pad = dp(20)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val tvTitle = TextView(this).apply {
            text = "✏️ Tambah Pintasan Baru"
            textSize = 18f
            setTextColor(Color.BLACK)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER_HORIZONTAL
        }
        rootCard.addView(tvTitle)

        val tvSubtitle = TextView(this).apply {
            text = "Masukkan frasa lengkap dan singkatan pemicu"
            textSize = 12f
            setTextColor(Color.parseColor("#8E8E93"))
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(4), 0, dp(16))
        }
        rootCard.addView(tvSubtitle)

        // Grouped Input Fields (Apple Settings Style)
        val inputGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
            setPadding(dp(14), dp(4), dp(14), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Row 1: FRASA
        val rowPhrase = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        val lblPhrase = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(85), LinearLayout.LayoutParams.WRAP_CONTENT)
            text = "FRASA"
            textSize = 11.5f
            setTextColor(Color.parseColor("#8E8E93"))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        rowPhrase.addView(lblPhrase)

        val etPhrase = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f)
            background = null
            hint = "Contoh: On the way"
            setHintTextColor(Color.parseColor("#8E8E93"))
            setTextColor(Color.BLACK)
            textSize = 14f
            setSingleLine(true)
        }
        rowPhrase.addView(etPhrase)
        inputGroup.addView(rowPhrase)

        // Hairline Divider
        val divider = android.view.View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                height = 1
            }
            setBackgroundColor(Color.parseColor("#E5E5EA"))
        }
        inputGroup.addView(divider)

        // Row 2: SINGKATAN
        val rowShortcut = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        val lblShortcut = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(85), LinearLayout.LayoutParams.WRAP_CONTENT)
            text = "SINGKATAN"
            textSize = 11.5f
            setTextColor(Color.parseColor("#8E8E93"))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        rowShortcut.addView(lblShortcut)

        val etShortcut = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f)
            background = null
            hint = "Contoh: otw, gpp, slm"
            setHintTextColor(Color.parseColor("#8E8E93"))
            setTextColor(Color.BLACK)
            textSize = 14f
            setSingleLine(true)
        }
        rowShortcut.addView(etShortcut)
        inputGroup.addView(rowShortcut)
        rootCard.addView(inputGroup)

        val tvTip = TextView(this).apply {
            text = "💡 Tekan spasi setelah mengetik singkatan untuk otomatis menggantikannya dengan frasa."
            textSize = 11.5f
            setTextColor(Color.parseColor("#8E8E93"))
            setPadding(dp(2), dp(8), dp(2), dp(18))
        }
        rootCard.addView(tvTip)

        // Symmetrical 2-Column Action Grid (MaoneArt Glassmorphism Standard)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }

        val btnCancel = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                setMargins(0, 0, dp(6), 0)
            }
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_gray)
            text = "Batal"
            setTextColor(Color.parseColor("#007AFF"))
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            isClickable = true
            setOnClickListener {
                dialog.dismiss()
                showTextReplacementDialog()
            }
        }
        btnRow.addView(btnCancel)

        val btnSave = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                setMargins(dp(6), 0, 0, 0)
            }
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_blue)
            text = "Simpan"
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            isClickable = true
            setOnClickListener {
                val s = etShortcut.text.toString().trim()
                val p = etPhrase.text.toString().trim()
                if (s.isNotEmpty() && p.isNotEmpty()) {
                    manager.addOrUpdate(s, p)
                    Toast.makeText(this@SettingsActivity, "Pintasan '$s' tersimpan", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    showTextReplacementDialog()
                } else {
                    Toast.makeText(this@SettingsActivity, "Harap isi singkatan dan frasa", Toast.LENGTH_SHORT).show()
                }
            }
        }
        btnRow.addView(btnSave)
        rootCard.addView(btnRow)

        dialog.setContentView(rootCard)
        val dialogWidth = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(dialogWidth, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        try {
            dialog.show()
        } catch (_: Throwable) {}
    }

    private fun showManageShortcutDialog(
        manager: com.maoneart.ioskeyboard.shortcut.TextReplacementManager,
        shortcut: String,
        phrase: String
    ) {
        if (isFinishing || isDestroyed) return
        val dialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            window?.setDimAmount(0.45f)
        }

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_modal)
            val pad = dp(20)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val tvTitle = TextView(this).apply {
            text = "Kelola Pintasan Teks"
            textSize = 18f
            setTextColor(Color.BLACK)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER_HORIZONTAL
        }
        rootCard.addView(tvTitle)

        val tvSubtitle = TextView(this).apply {
            text = "Detail singkatan dan frasa pengganti"
            textSize = 12f
            setTextColor(Color.parseColor("#8E8E93"))
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(4), 0, dp(16))
        }
        rootCard.addView(tvSubtitle)

        // Detail Card Box
        val detailBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, dp(18)) }
        }

        val shortcutRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val lblS = TextView(this).apply {
            text = "Singkatan: "
            textSize = 12.5f
            setTextColor(Color.parseColor("#8E8E93"))
        }
        shortcutRow.addView(lblS)

        val badgeS = TextView(this).apply {
            text = shortcut
            textSize = 13.5f
            setTextColor(Color.parseColor("#007AFF"))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.badge_bg_shortcut)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        shortcutRow.addView(badgeS)
        detailBox.addView(shortcutRow)

        val lblP = TextView(this).apply {
            text = "Frasa Lengkap:"
            textSize = 12f
            setTextColor(Color.parseColor("#8E8E93"))
            setPadding(0, dp(10), 0, dp(2))
        }
        detailBox.addView(lblP)

        val tvP = TextView(this).apply {
            text = "\"$phrase\""
            textSize = 15f
            setTextColor(Color.BLACK)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        detailBox.addView(tvP)
        rootCard.addView(detailBox)

        // Symmetrical 2-Column Action Grid (MaoneArt Glassmorphism Standard)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }

        val btnDelete = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                setMargins(0, 0, dp(6), 0)
            }
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_red_subtle)
            text = "🗑️ Hapus"
            setTextColor(Color.parseColor("#FF3B30"))
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            isClickable = true
            setOnClickListener {
                dialog.dismiss()
                showDeleteConfirmModal(manager, shortcut, phrase) {
                    showTextReplacementDialog()
                }
            }
        }
        btnRow.addView(btnDelete)

        val btnClose = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                setMargins(dp(6), 0, 0, 0)
            }
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_gray)
            text = "Tutup"
            setTextColor(Color.parseColor("#007AFF"))
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            isClickable = true
            setOnClickListener {
                dialog.dismiss()
                showTextReplacementDialog()
            }
        }
        btnRow.addView(btnClose)
        rootCard.addView(btnRow)

        dialog.setContentView(rootCard)
        val dialogWidth = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(dialogWidth, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        try {
            dialog.show()
        } catch (_: Throwable) {}
    }

    private fun showDeleteConfirmModal(
        manager: com.maoneart.ioskeyboard.shortcut.TextReplacementManager,
        shortcut: String,
        phrase: String,
        onDeleted: () -> Unit
    ) {
        if (isFinishing || isDestroyed) return
        val dialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            window?.setDimAmount(0.45f)
        }

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_modal)
            val pad = dp(20)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val iconTv = TextView(this).apply {
            text = "🗑️"
            textSize = 30f
            gravity = android.view.Gravity.CENTER_HORIZONTAL
        }
        rootCard.addView(iconTv)

        val tvTitle = TextView(this).apply {
            text = "Hapus Pintasan Teks?"
            textSize = 17f
            setTextColor(Color.BLACK)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8), 0, dp(4))
        }
        rootCard.addView(tvTitle)

        val tvMsg = TextView(this).apply {
            text = "Apakah Anda yakin ingin menghapus pintasan '$shortcut' ➔ '$phrase'?"
            textSize = 12.5f
            setTextColor(Color.parseColor("#8E8E93"))
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(18))
        }
        rootCard.addView(tvMsg)

        // Symmetrical 2-Column Action Grid (MaoneArt Glassmorphism Standard)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }

        val btnCancel = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                setMargins(0, 0, dp(6), 0)
            }
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_gray)
            text = "Batal"
            setTextColor(Color.parseColor("#1C1C1E"))
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        btnRow.addView(btnCancel)

        val btnConfirm = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                setMargins(dp(6), 0, 0, 0)
            }
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_red)
            text = "🗑️ Hapus"
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            isClickable = true
            setOnClickListener {
                manager.remove(shortcut)
                Toast.makeText(this@SettingsActivity, "Pintasan '$shortcut' berhasil dihapus", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                onDeleted()
            }
        }
        btnRow.addView(btnConfirm)
        rootCard.addView(btnRow)

        dialog.setContentView(rootCard)
        val dialogWidth = (resources.displayMetrics.widthPixels * 0.90f).toInt()
        dialog.window?.setLayout(dialogWidth, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        try {
            dialog.show()
        } catch (_: Throwable) {}
    }

    private fun showSmartPunctuationGuideDialog() {
        if (isFinishing || isDestroyed) return
        val dialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            window?.setDimAmount(0.45f)
        }

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_modal)
            val pad = dp(20)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val iconTv = TextView(this).apply {
            text = "✨"
            textSize = 28f
            gravity = android.view.Gravity.CENTER_HORIZONTAL
        }
        rootCard.addView(iconTv)

        val tvTitle = TextView(this).apply {
            text = "Daftar Tanda Baca Pintar"
            textSize = 17f
            setTextColor(Color.BLACK)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(6), 0, dp(2))
        }
        rootCard.addView(tvTitle)

        val tvDesc = TextView(this).apply {
            text = "Ketik simbol di kiri, otomatis berubah jadi simbol di kanan saat diketik atau ditekan spasi:"
            textSize = 12.5f
            setTextColor(Color.parseColor("#8E8E93"))
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(12))
        }
        rootCard.addView(tvDesc)

        val scroll = android.widget.ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(280)
            )
        }

        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val items = listOf(
            Triple("Panah Kanan", "->", "⟶"),
            Triple("Panah Kiri", "<-", "⟵"),
            Triple("Panah Bolak-Balik", "<->", "⟷"),
            Triple("Panah Ganda Kanan", "=>", "⇒"),
            Triple("Panah Ganda Kiri", "<==", "⇐"),
            Triple("Panah Ganda 2 Arah", "<=>", "⇔"),
            Triple("Bullet / Dot Besar", "(.)", "•"),
            Triple("Strip Panjang Em-Dash", "--", "—"),
            Triple("Titik Tiga Ellipsis", "...", "…"),
            Triple("Hak Cipta (Copyright)", "(c)", "©"),
            Triple("Merek Terdaftar (Reg)", "(r)", "®"),
            Triple("Merek Dagang (Trade)", "(tm)", "™"),
            Triple("Sound Recording", "(p)", "℗"),
            Triple("Pecahan Setengah", "1/2", "½"),
            Triple("Pecahan Seperempat", "1/4", "¼"),
            Triple("Pecahan Tiga Perempat", "3/4", "¾"),
            Triple("Pecahan Sepertiga", "1/3", "⅓"),
            Triple("Pecahan Dua Pertiga", "2/3", "⅔"),
            Triple("Tidak Sama Dengan", "!=", "≠"),
            Triple("Lebih Besar Sama Dengan", ">=", "≥"),
            Triple("Lebih Kecil Sama Dengan", "<=", "≤"),
            Triple("Plus Minus", "+-", "±"),
            Triple("Derajat", "^o", "°")
        )

        for ((name, shortcut, result) in items) {
            val itemRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                val pV = dp(8)
                val pH = dp(12)
                setPadding(pH, pV, pH, pV)
                background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 0, dp(6))
                layoutParams = lp
            }

            val tvName = TextView(this).apply {
                text = name
                textSize = 13.5f
                setTextColor(Color.parseColor("#3C3C43"))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f)
            }

            val tvShortcut = TextView(this).apply {
                text = shortcut
                textSize = 13.5f
                typeface = android.graphics.Typeface.MONOSPACE
                setTextColor(Color.parseColor("#007AFF"))
                setBackgroundColor(Color.parseColor("#E5F0FF"))
                setPadding(dp(6), dp(2), dp(6), dp(2))
            }

            val tvArrow = TextView(this).apply {
                text = " ➔ "
                textSize = 12f
                setTextColor(Color.parseColor("#8E8E93"))
            }

            val tvResult = TextView(this).apply {
                text = result
                textSize = 16f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#000000"))
                setPadding(dp(4), dp(2), dp(4), dp(2))
            }

            itemRow.addView(tvName)
            itemRow.addView(tvShortcut)
            itemRow.addView(tvArrow)
            itemRow.addView(tvResult)
            listContainer.addView(itemRow)
        }

        scroll.addView(listContainer)
        rootCard.addView(scroll)

        val btnClose = TextView(this).apply {
            text = "Oke, Paham"
            textSize = 15.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_apple_action)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)).apply {
                setMargins(0, dp(14), 0, 0)
            }
            layoutParams = lp
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        rootCard.addView(btnClose)

        dialog.setContentView(rootCard)
        val dialogWidth = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(dialogWidth, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        try {
            dialog.show()
        } catch (_: Throwable) {}
    }

    private fun updateOneHandedLabel() {
        tvOneHandedMode.text = when (prefs.oneHandedMode) {
            "right" -> "Tangan Kanan"
            "left" -> "Tangan Kiri"
            else -> "Nonaktif"
        }
    }

    private fun updateKeyboardHeightLabel() {
        val pct = prefs.keyboardHeightScale.coerceIn(85, 125)
        val tag = when {
            pct <= 92 -> "Ringkas"
            pct >= 115 -> "Ekstra Lega"
            pct >= 106 -> "Lega"
            else -> "Normal"
        }
        tvKeyboardHeight.text = "$tag ($pct%)"
        seekBarKeyboardHeight.progress = (pct - 85).coerceIn(0, 40)
    }

    private fun showOneHandedModeDialog() {
        val values = arrayOf("off", "right", "left")
        val labels = listOf("Nonaktif (Lebar Penuh)", "Tangan Kanan (Geser Kanan)", "Tangan Kiri (Geser Kiri)")
        val curIdx = values.indexOf(prefs.oneHandedMode).let { if (it >= 0) it else 0 }

        showIosOptionPickerDialog(
            title = "Mode Satu Tangan",
            subtitle = "Sesuaikan posisi keyboard agar nyaman dijangkau satu jempol.",
            options = labels,
            selectedIndex = curIdx,
            dismissOnSelect = true,
            closeButtonText = "Batal"
        ) { which ->
            prefs.oneHandedMode = values[which]
            updateOneHandedLabel()
        }
    }

    private fun showQuickSnippetsDialog() {
        if (isFinishing || isDestroyed) return
        val snippetMgr = com.maoneart.ioskeyboard.shortcut.QuickSnippetManager(prefs)
        val dp = { v: Int -> (v * resources.displayMetrics.density).toInt() }

        val dialog = android.app.Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_modal)
            setPadding(dp(18), dp(18), dp(18), dp(16))
        }

        rootCard.addView(TextView(this).apply {
            text = "💬 Template Balasan Cepat"
            textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#111827"))
        })
        rootCard.addView(TextView(this).apply {
            text = "Simpan alamat, rekening, atau teks balasan chat favorit agar bisa dikirim 1-tap langsung dari keyboard."
            textSize = 12f
            setTextColor(Color.parseColor("#6B7280"))
            setPadding(0, dp(3), 0, dp(10))
        })

        val etTitle = EditText(this).apply {
            hint = "Judul singkat (mis. 💳 BCA / 🏠 Alamat)"
            textSize = 13.5f
            setTextColor(Color.BLACK)
            setHintTextColor(Color.parseColor("#9CA3AF"))
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, 0, 0, dp(6))
            }
        }
        rootCard.addView(etTitle)

        val etContent = EditText(this).apply {
            hint = "Isi template balasan..."
            textSize = 13.5f
            minLines = 2
            maxLines = 4
            setTextColor(Color.BLACK)
            setHintTextColor(Color.parseColor("#9CA3AF"))
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, 0, 0, dp(8))
            }
        }
        rootCard.addView(etContent)

        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun refreshList() {
            listContainer.removeAllViews()
            val items = snippetMgr.getSnippets()
            for (snip in items) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
                    setPadding(dp(12), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(0, 0, 0, dp(6))
                    }
                }
                val textCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                textCol.addView(TextView(this).apply {
                    text = snip.title
                    textSize = 13.5f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setTextColor(Color.parseColor("#111827"))
                })
                textCol.addView(TextView(this).apply {
                    text = snip.content
                    textSize = 12f
                    maxLines = 2
                    setTextColor(Color.parseColor("#4B5563"))
                })
                row.addView(textCol)

                val btnDel = TextView(this).apply {
                    text = "🗑️"
                    textSize = 15f
                    setPadding(dp(8), dp(4), dp(4), dp(4))
                    isClickable = true
                    setOnClickListener {
                        snippetMgr.deleteSnippet(snip.id)
                        refreshList()
                    }
                }
                row.addView(btnDel)
                listContainer.addView(row)
            }
        }
        refreshList()

        // Symmetrical 2-column action buttons (Simpan | Tutup)
        val btnActionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)).apply {
                setMargins(0, 0, 0, dp(10))
            }
        }
        btnActionRow.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(0, 0, dp(5), 0) }
            text = "Tutup"
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#111827"))
            gravity = android.view.Gravity.CENTER
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.key_bg_special_light)
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        })
        btnActionRow.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(5), 0, 0, 0) }
            text = "+ Simpan"
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_apple_action)
            isClickable = true
            setOnClickListener {
                val titleStr = etTitle.text.toString().trim()
                val contentStr = etContent.text.toString().trim()
                if (contentStr.isEmpty()) {
                    Toast.makeText(this@SettingsActivity, "Isi template tidak boleh kosong", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                snippetMgr.addSnippet(titleStr, contentStr)
                etTitle.setText("")
                etContent.setText("")
                refreshList()
                Toast.makeText(this@SettingsActivity, "Template tersimpan!", Toast.LENGTH_SHORT).show()
            }
        })
        rootCard.addView(btnActionRow)

        val scroll = android.widget.ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(220))
        }
        scroll.addView(listContainer)
        rootCard.addView(scroll)

        dialog.setContentView(rootCard)
        val dialogWidth = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(dialogWidth, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        try {
            dialog.show()
        } catch (_: Throwable) {}
    }

    private fun showCustomPhotoThemeDialog() {
        if (isFinishing || isDestroyed) return
        val dp = { v: Int -> (v * resources.displayMetrics.density).toInt() }

        val dialog = android.app.Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_modal)
            setPadding(dp(18), dp(18), dp(18), dp(16))
        }

        rootCard.addView(TextView(this).apply {
            text = "🖼️ Tema Foto Kustom"
            textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#111827"))
        })
        rootCard.addView(TextView(this).apply {
            text = "Pilih foto dari galeri lalu atur kegelapan latar & transparansi tuts kaca agar teks tetap tajam."
            textSize = 12f
            setTextColor(Color.parseColor("#6B7280"))
            setPadding(0, dp(3), 0, dp(10))
        })

        val previewFrame = android.widget.FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(132)).apply {
                setMargins(0, 0, 0, dp(10))
            }
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
        }
        val ivPreview = ImageView(this).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val sampleKeysRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                dp(38),
                android.view.Gravity.BOTTOM
            ).apply { setMargins(dp(10), 0, dp(10), dp(12)) }
        }
        val sampleKeys = listOf("Q", "W", "E", "R", "T", "Y").map { ch ->
            TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(dp(2), 0, dp(2), 0)
                }
                text = ch
                setTextColor(Color.WHITE)
                textSize = 14f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = android.view.Gravity.CENTER
            }
        }
        sampleKeys.forEach { sampleKeysRow.addView(it) }

        val tvEmptyPreview = TextView(this).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER
            )
            text = "Belum ada foto dipilih"
            textSize = 12.5f
            setTextColor(Color.parseColor("#6B7280"))
        }
        previewFrame.addView(ivPreview)
        previewFrame.addView(tvEmptyPreview)
        previewFrame.addView(sampleKeysRow)
        rootCard.addView(previewFrame)

        val tvDarknessLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#111827"))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val seekDarkness = SeekBar(this).apply {
            max = 75
            progress = prefs.customPhotoDarkness
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, dp(2), 0, dp(8))
            }
        }
        val tvOpacityLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#111827"))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val seekOpacity = SeekBar(this).apply {
            max = 75 // 20..95 mapped as 0..75
            progress = (prefs.customKeyOpacity - 20).coerceIn(0, 75)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, dp(2), 0, dp(12))
            }
        }

        val btnRemovePhoto = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)).apply {
                setMargins(0, dp(8), 0, 0)
            }
            text = "🗑️ Hapus Foto & Kembali ke iOS Dark"
            textSize = 12.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FF3B30"))
            gravity = android.view.Gravity.CENTER
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
            isClickable = true
        }

        fun refreshPreview() {
            val hasPhoto = CustomThemeManager.hasCustomPhoto(this)
            tvDarknessLabel.text = "Kegelapan Latar Foto: ${prefs.customPhotoDarkness}%"
            tvOpacityLabel.text = "Transparansi Tuts Kaca: ${prefs.customKeyOpacity}%"
            if (hasPhoto) {
                val bg = CustomThemeManager.getBackgroundDrawable(this, prefs.customPhotoUpdatedAt, prefs.customPhotoDarkness)
                ivPreview.setImageDrawable(bg)
                tvEmptyPreview.visibility = View.GONE
                btnRemovePhoto.visibility = View.VISIBLE
            } else {
                ivPreview.setImageDrawable(null)
                previewFrame.setBackgroundColor(Color.parseColor("#1C1C1E"))
                tvEmptyPreview.setTextColor(Color.parseColor("#AEAEB2"))
                tvEmptyPreview.visibility = View.VISIBLE
                btnRemovePhoto.visibility = View.GONE
            }
            sampleKeys.forEach { tv ->
                tv.background = CustomThemeManager.createGlassKeyDrawable(this, prefs.customKeyOpacity, isSpecial = false)
            }
        }

        seekDarkness.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    prefs.customPhotoDarkness = p
                    refreshPreview()
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        seekOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    prefs.customKeyOpacity = (p + 20).coerceIn(20, 95)
                    refreshPreview()
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        btnRemovePhoto.setOnClickListener {
            try {
                CustomThemeManager.getPhotoFile(this).delete()
                CustomThemeManager.clearCache()
            } catch (_: Throwable) {}
            prefs.customPhotoUpdatedAt = 0L
            if (prefs.themeMode == "photo") {
                prefs.themeMode = "dark"
                updateThemeLabel()
            }
            refreshPreview()
            Toast.makeText(this, "Foto dihapus", Toast.LENGTH_SHORT).show()
        }

        rootCard.addView(tvDarknessLabel)
        rootCard.addView(seekDarkness)
        rootCard.addView(tvOpacityLabel)
        rootCard.addView(seekOpacity)

        // Symmetrical 2-column action buttons (Tutup | Pilih Foto)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42))
        }
        btnRow.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(0, 0, dp(5), 0) }
            text = "Selesai"
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#111827"))
            gravity = android.view.Gravity.CENTER
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.key_bg_special_light)
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        })
        btnRow.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(5), 0, 0, 0) }
            text = "📁 Pilih Foto"
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_apple_action)
            isClickable = true
            setOnClickListener {
                try {
                    pickCustomPhotoLauncher.launch("image/*")
                } catch (_: Throwable) {
                    Toast.makeText(this@SettingsActivity, "Tidak dapat membuka galeri", Toast.LENGTH_SHORT).show()
                }
            }
        })
        rootCard.addView(btnRow)
        rootCard.addView(btnRemovePhoto)

        onCustomPhotoUpdated = {
            if (!isFinishing && !isDestroyed && dialog.isShowing) {
                refreshPreview()
            }
        }
        dialog.setOnDismissListener { onCustomPhotoUpdated = null }

        refreshPreview()
        dialog.setContentView(rootCard)
        val dialogWidth = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(dialogWidth, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        try {
            dialog.show()
        } catch (_: Throwable) {}
    }

    private fun showAiSettingsDialog() {
        if (isFinishing || isDestroyed) return
        val providers = AiAssistantManager.Provider.values().toList()
        var selectedProvider = AiAssistantManager.Provider.fromId(prefs.aiProvider)

        val dialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            window?.setDimAmount(0.40f)
        }

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_modal)
            setPadding(dp(18), dp(18), dp(18), dp(16))
        }

        rootCard.addView(TextView(this).apply {
            text = "AI Writing Assistant"
            textSize = 18f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            setTextColor(Color.parseColor("#1C1C1E"))
        })
        rootCard.addView(TextView(this).apply {
            text = "Pilih provider AI lalu masukkan API Key. Tahan tombol Translate di keyboard untuk membuka AI Tulis."
            textSize = 12f
            setTextColor(Color.parseColor("#8E8E93"))
            setPadding(0, dp(3), 0, dp(12))
        })

        fun makeLabel(textStr: String) = TextView(this).apply {
            text = textStr
            textSize = 11f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            letterSpacing = 0.04f
            setTextColor(Color.parseColor("#6C6C70"))
            setPadding(dp(2), dp(8), 0, dp(3))
        }

        // Provider Picker Row (opens clean white iOS 18 option picker with blue checkmark!)
        val providerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#F5F5F7"))
                setStroke(1, Color.parseColor("#E5E5EA"))
            }
            setPadding(dp(12), dp(11), dp(12), dp(11))
            isClickable = true
        }
        val tvProviderValue = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            textSize = 14.5f
            setTextColor(Color.parseColor("#007AFF"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        }
        val ivChevron = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(13), dp(13))
            setImageResource(R.drawable.ic_chevron_right)
            setColorFilter(Color.parseColor("#C7C7CC"))
        }
        providerRow.addView(tvProviderValue)
        providerRow.addView(ivChevron)

        val apiKeyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
            setPadding(dp(12), dp(2), dp(10), dp(2))
        }
        var showKey = false
        val etApiKey = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            background = null
            textSize = 13.5f
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Color.parseColor("#1C1C1E"))
            setHintTextColor(Color.parseColor("#AEAEB2"))
            setPadding(0, dp(9), dp(8), dp(9))
        }
        val btnToggleKey = TextView(this).apply {
            text = "Lihat"
            textSize = 12f
            setTextColor(Color.parseColor("#007AFF"))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(6), dp(6), dp(4), dp(6))
            isClickable = true
            setOnClickListener {
                showKey = !showKey
                etApiKey.inputType = if (showKey) {
                    android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                } else {
                    android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                etApiKey.setSelection(etApiKey.text?.length ?: 0)
                text = if (showKey) "Tutup" else "Lihat"
            }
        }
        apiKeyRow.addView(etApiKey)
        apiKeyRow.addView(btnToggleKey)

        val tvKeyHintNote = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#6C6C70"))
            setPadding(dp(2), dp(4), dp(2), 0)
            visibility = View.GONE
        }

        // Model Dropdown Row (iOS 18 Picker matching providerRow)
        var selectedModel = prefs.getAiModelFor(selectedProvider.id, selectedProvider.defaultModel)
        val modelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#F5F5F7"))
                setStroke(1, Color.parseColor("#E5E5EA"))
            }
            setPadding(dp(12), dp(11), dp(12), dp(11))
            isClickable = true
        }
        val tvModelValue = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            textSize = 13.5f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#007AFF"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        }
        val ivModelChevron = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(13), dp(13))
            setImageResource(R.drawable.ic_chevron_right)
            setColorFilter(Color.parseColor("#C7C7CC"))
        }
        modelRow.addView(tvModelValue)
        modelRow.addView(ivModelChevron)

        val lblEndpoint = makeLabel("ENDPOINT URL")
        val etEndpoint = EditText(this).apply {
            textSize = 13f
            isSingleLine = true
            setTextColor(Color.parseColor("#1C1C1E"))
            setHintTextColor(Color.parseColor("#AEAEB2"))
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }

        fun saveCurrentFieldsToProvider(p: AiAssistantManager.Provider) {
            val cleanKey = AiAssistantManager.sanitizeApiKey(etApiKey.text.toString())
            val cleanModel = selectedModel.trim().ifBlank { p.defaultModel }
            val cleanEndpoint = AiAssistantManager.normalizeBaseUrl(etEndpoint.text.toString(), p.defaultEndpoint)
            prefs.setAiApiKeyFor(p.id, cleanKey)
            prefs.setAiModelFor(p.id, cleanModel)
            prefs.setAiEndpointFor(p.id, cleanEndpoint)
            prefs.aiProvider = p.id
            prefs.aiApiKey = cleanKey
            prefs.aiModelName = cleanModel
            prefs.aiEndpointUrl = cleanEndpoint
        }

        fun bindProviderFields(p: AiAssistantManager.Provider) {
            tvProviderValue.text = p.displayName
            etApiKey.hint = p.keyHint
            etApiKey.setText(prefs.getAiApiKeyFor(p.id))
            val storedModel = prefs.getAiModelFor(p.id, p.defaultModel)
            selectedModel = if (p == AiAssistantManager.Provider.ANTIGRAVITY) {
                AiAssistantManager.normalizeGoogleModel(storedModel)
            } else {
                storedModel
            }
            tvModelValue.text = selectedModel
            etEndpoint.hint = p.defaultEndpoint
            etEndpoint.setText(
                if (p == AiAssistantManager.Provider.ANTIGRAVITY) p.defaultEndpoint
                else prefs.getAiEndpointFor(p.id, p.defaultEndpoint)
            )
            // Only Custom OpenAI-Compatible needs a custom Endpoint URL field
            val showEndpoint = (p == AiAssistantManager.Provider.CUSTOM)
            lblEndpoint.visibility = if (showEndpoint) View.VISIBLE else View.GONE
            etEndpoint.visibility = if (showEndpoint) View.VISIBLE else View.GONE
            when (p) {
                AiAssistantManager.Provider.ANTIGRAVITY, AiAssistantManager.Provider.GEMINI -> {
                    tvKeyHintNote.text = "Langsung pakai API Key Google (awalan AQ.… atau AIza…) — tanpa gateway lokal."
                    tvKeyHintNote.visibility = View.VISIBLE
                }
                else -> tvKeyHintNote.visibility = View.GONE
            }
        }

        fun showManualModelInputDialog() {
            val mDialog = android.app.Dialog(this).apply {
                requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
                window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                window?.setDimAmount(0.40f)
            }
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_modal)
                setPadding(dp(18), dp(18), dp(18), dp(16))
            }
            card.addView(TextView(this).apply {
                text = "Nama Model Manual"
                textSize = 17f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                setTextColor(Color.parseColor("#1C1C1E"))
            })
            card.addView(TextView(this).apply {
                text = "Masukkan ID model sesuai dokumentasi ${selectedProvider.displayName}."
                textSize = 12f
                setTextColor(Color.parseColor("#8E8E93"))
                setPadding(0, dp(3), 0, dp(10))
            })
            val etManual = EditText(this).apply {
                setText(selectedModel)
                hint = selectedProvider.defaultModel
                textSize = 14f
                isSingleLine = true
                setTextColor(Color.parseColor("#1C1C1E"))
                setHintTextColor(Color.parseColor("#AEAEB2"))
                background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.card_bg_ios_inner)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            card.addView(etManual)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)).apply {
                    setMargins(0, dp(14), 0, 0)
                }
            }
            row.addView(TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(0, 0, dp(5), 0) }
                text = "Batal"
                textSize = 14f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#1C1C1E"))
                gravity = android.view.Gravity.CENTER
                background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_gray)
                isClickable = true
                setOnClickListener { mDialog.dismiss() }
            })
            row.addView(TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(5), 0, 0, 0) }
                text = "Gunakan"
                textSize = 14f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = android.view.Gravity.CENTER
                background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_blue)
                isClickable = true
                setOnClickListener {
                    val m = etManual.text.toString().trim()
                    if (m.isNotEmpty()) {
                        selectedModel = m
                        tvModelValue.text = m
                        prefs.setAiModelFor(selectedProvider.id, m)
                        prefs.aiModelName = m
                    }
                    mDialog.dismiss()
                }
            })
            card.addView(row)
            mDialog.setContentView(card)
            mDialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.88f).toInt(), android.view.WindowManager.LayoutParams.WRAP_CONTENT)
            try { mDialog.show() } catch (_: Throwable) {}
        }

        val tvStatus = TextView(this).apply {
            text = "Status: Belum dites"
            textSize = 12f
            setTextColor(Color.parseColor("#6C6C70"))
            setPadding(dp(2), dp(10), dp(2), dp(6))
        }

        modelRow.setOnClickListener {
            saveCurrentFieldsToProvider(selectedProvider)
            val presets = AiAssistantManager.presetModelsFor(selectedProvider).toMutableList()
            if (selectedModel.isNotBlank() && presets.none { it.first.equals(selectedModel, ignoreCase = true) }) {
                presets.add(0, selectedModel to "$selectedModel  •  Aktif")
            }
            val ids = presets.map { it.first }
            val labels = presets.map { it.second } + listOf(
                "↻ Muat daftar model dari API",
                "✎ Ketik nama model manual..."
            )
            val activeIdx = ids.indexOfFirst { it.equals(selectedModel, ignoreCase = true) }
            showIosOptionPickerDialog(
                title = "Pilih Model AI",
                subtitle = selectedProvider.displayName,
                options = labels,
                selectedIndex = activeIdx,
                dismissOnSelect = true,
                closeButtonText = "Batal"
            ) { idx ->
                when (idx) {
                    in ids.indices -> {
                        selectedModel = ids[idx]
                        tvModelValue.text = selectedModel
                        prefs.setAiModelFor(selectedProvider.id, selectedModel)
                        prefs.aiModelName = selectedModel
                        tvStatus.text = "Status: Belum dites"
                        tvStatus.setTextColor(Color.parseColor("#6C6C70"))
                    }
                    ids.size -> {
                        tvStatus.text = "Memuat daftar model dari ${selectedProvider.displayName}..."
                        tvStatus.setTextColor(Color.parseColor("#6C6C70"))
                        settingsScope.launch {
                            val (ok, liveIds, err) = AiAssistantManager(prefs).fetchModelsForPicker(selectedProvider)
                            if (isFinishing || isDestroyed || !dialog.isShowing) return@launch
                            if (!ok || liveIds.isEmpty()) {
                                tvStatus.text = "✕ ${err.ifBlank { "Gagal memuat daftar model." }}"
                                tvStatus.setTextColor(Color.parseColor("#DC2626"))
                                return@launch
                            }
                            tvStatus.text = "✓ ${liveIds.size} model dimuat"
                            tvStatus.setTextColor(Color.parseColor("#16A34A"))
                            val liveActive = liveIds.indexOfFirst { it.equals(selectedModel, ignoreCase = true) }
                            showIosOptionPickerDialog(
                                title = "Model dari Server",
                                subtitle = "${selectedProvider.displayName} • ${liveIds.size} model",
                                options = liveIds,
                                selectedIndex = liveActive,
                                dismissOnSelect = true,
                                closeButtonText = "Batal"
                            ) { lIdx ->
                                selectedModel = liveIds[lIdx]
                                tvModelValue.text = selectedModel
                                prefs.setAiModelFor(selectedProvider.id, selectedModel)
                                prefs.aiModelName = selectedModel
                                tvStatus.text = "Status: Belum dites"
                                tvStatus.setTextColor(Color.parseColor("#6C6C70"))
                            }
                        }
                    }
                    else -> showManualModelInputDialog()
                }
            }
        }

        providerRow.setOnClickListener {
            saveCurrentFieldsToProvider(selectedProvider)
            showIosOptionPickerDialog(
                title = "Pilih Provider AI",
                subtitle = "API Key disimpan terpisah untuk masing-masing provider.",
                options = providers.map { it.displayName },
                selectedIndex = providers.indexOf(selectedProvider).coerceAtLeast(0),
                dismissOnSelect = true,
                closeButtonText = "Batal"
            ) { idx ->
                selectedProvider = providers[idx]
                // Bind new provider's own stored fields BEFORE updating prefs.aiProvider so legacy aiApiKey never leaks across providers
                bindProviderFields(selectedProvider)
                prefs.aiProvider = selectedProvider.id
                prefs.aiApiKey = prefs.getAiApiKeyFor(selectedProvider.id)
                prefs.aiModelName = prefs.getAiModelFor(selectedProvider.id, selectedProvider.defaultModel)
                prefs.aiEndpointUrl = prefs.getAiEndpointFor(selectedProvider.id, selectedProvider.defaultEndpoint)
                tvStatus.text = "Status: Belum dites"
                tvStatus.setTextColor(Color.parseColor("#6C6C70"))
            }
        }

        rootCard.addView(makeLabel("PROVIDER AI"))
        rootCard.addView(providerRow)
        rootCard.addView(makeLabel("API KEY"))
        rootCard.addView(apiKeyRow)
        rootCard.addView(tvKeyHintNote)
        rootCard.addView(makeLabel("MODEL"))
        rootCard.addView(modelRow)
        rootCard.addView(lblEndpoint)
        rootCard.addView(etEndpoint)

        rootCard.addView(tvStatus)

        val btnTest = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)).apply {
                setMargins(0, 0, 0, dp(10))
            }
            text = "Tes Koneksi & API Key"
            textSize = 13.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#007AFF"))
            gravity = android.view.Gravity.CENTER
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.badge_bg_shortcut)
            isClickable = true
            setOnClickListener {
                saveCurrentFieldsToProvider(selectedProvider)
                tvStatus.text = "Menghubungi ${selectedProvider.displayName}..."
                tvStatus.setTextColor(Color.parseColor("#6C6C70"))
                settingsScope.launch {
                    val (ok, msg) = AiAssistantManager(prefs).testConnection(selectedProvider)
                    if (!isFinishing && !isDestroyed && dialog.isShowing) {
                        tvStatus.text = if (ok) "✓ $msg" else "✕ $msg"
                        tvStatus.setTextColor(Color.parseColor(if (ok) "#16A34A" else "#DC2626"))
                    }
                }
            }
        }
        rootCard.addView(btnTest)

        // Symmetrical 2-column action buttons (Tutup | Simpan)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42))
        }
        btnRow.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(0, 0, dp(5), 0) }
            text = "Tutup"
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#1C1C1E"))
            gravity = android.view.Gravity.CENTER
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_gray)
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        })
        btnRow.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(5), 0, 0, 0) }
            text = "Simpan"
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
            background = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.btn_bg_pill_blue)
            isClickable = true
            setOnClickListener {
                saveCurrentFieldsToProvider(selectedProvider)
                Toast.makeText(this@SettingsActivity, "Pengaturan ${selectedProvider.displayName} tersimpan", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        })
        rootCard.addView(btnRow)

        bindProviderFields(selectedProvider)
        dialog.setContentView(rootCard)
        val dialogWidth = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(dialogWidth, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        try {
            dialog.show()
        } catch (_: Throwable) {}
    }
}
