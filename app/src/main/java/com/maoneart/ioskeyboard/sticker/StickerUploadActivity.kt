package com.maoneart.ioskeyboard.sticker

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.maoneart.ioskeyboard.R
import java.io.File

class StickerUploadActivity : AppCompatActivity() {

    private lateinit var stickerManager: StickerManager
    private var selectedBitmap: Bitmap? = null

    private lateinit var ivPreview: ImageView
    private lateinit var layoutPlaceholder: LinearLayout
    private lateinit var btnPickImage: TextView
    private lateinit var btnSaveSticker: TextView
    private lateinit var btnTopSave: TextView
    private lateinit var tvCollectionTitle: TextView
    private lateinit var tvEmptyCollection: TextView
    private lateinit var rvSavedStickers: RecyclerView

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val imageUri: Uri? = result.data?.data
            if (imageUri != null) {
                loadBitmapFromUri(imageUri)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sticker_upload)

        stickerManager = StickerManager(this)

        ivPreview = findViewById(R.id.ivPreview)
        layoutPlaceholder = findViewById(R.id.layoutPlaceholder)
        btnPickImage = findViewById(R.id.btnPickImage)
        btnSaveSticker = findViewById(R.id.btnSaveSticker)
        btnTopSave = findViewById(R.id.btnTopSave)
        tvCollectionTitle = findViewById(R.id.tvCollectionTitle)
        tvEmptyCollection = findViewById(R.id.tvEmptyCollection)
        rvSavedStickers = findViewById(R.id.rvSavedStickers)

        rvSavedStickers.layoutManager = GridLayoutManager(this, 4)
        setSaveEnabled(false)

        findViewById<TextView>(R.id.btnCancel).setOnClickListener { finish() }
        findViewById<FrameLayout>(R.id.cardPreviewStage).setOnClickListener { openGalleryPicker() }
        btnPickImage.setOnClickListener { openGalleryPicker() }
        btnSaveSticker.setOnClickListener { saveSticker() }
        btnTopSave.setOnClickListener { saveSticker() }

        refreshSavedStickers()

        // Auto-open picker only when explicitly launched from the keyboard "+" button
        if (savedInstanceState == null && intent?.getBooleanExtra("auto_open_picker", false) == true) {
            openGalleryPicker()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun refreshSavedStickers() {
        val stickers = stickerManager.getStickers()
        tvCollectionTitle.text = "KOLEKSI STIKER (${stickers.size})"
        if (stickers.isEmpty()) {
            rvSavedStickers.visibility = View.GONE
            tvEmptyCollection.visibility = View.VISIBLE
            return
        }
        rvSavedStickers.visibility = View.VISIBLE
        tvEmptyCollection.visibility = View.GONE
        rvSavedStickers.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount(): Int = stickers.size

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val frame = FrameLayout(this@StickerUploadActivity).apply {
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(76)
                    ).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(12).toFloat()
                        setColor(Color.parseColor("#F5F5F7"))
                        setStroke(1, Color.parseColor("#E5E5EA"))
                    }
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    isClickable = true
                }
                val iv = ImageView(this@StickerUploadActivity).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                frame.addView(iv)
                return object : RecyclerView.ViewHolder(frame) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val file = stickers[position]
                val frame = holder.itemView as FrameLayout
                val iv = frame.getChildAt(0) as ImageView
                try {
                    val bmp = BitmapFactory.decodeFile(file.absolutePath)
                    iv.setImageBitmap(bmp)
                } catch (_: Throwable) {
                    iv.setImageDrawable(null)
                }
                frame.setOnClickListener {
                    try {
                        val bmp = BitmapFactory.decodeFile(file.absolutePath)
                        if (bmp != null) {
                            ivPreview.setImageBitmap(bmp)
                            layoutPlaceholder.visibility = View.GONE
                        }
                    } catch (_: Throwable) {}
                }
                frame.setOnLongClickListener {
                    showDeleteStickerModal(file)
                    true
                }
            }
        }
    }

    private fun showDeleteStickerModal(file: File) {
        if (isFinishing || isDestroyed) return
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window?.setDimAmount(0.42f)
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@StickerUploadActivity, R.drawable.card_bg_ios_modal)
            setPadding(dp(20), dp(18), dp(20), dp(16))
        }

        val preview = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(92), dp(92)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setMargins(0, 0, 0, dp(10))
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            try {
                setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
            } catch (_: Throwable) {}
        }
        card.addView(preview)

        card.addView(TextView(this).apply {
            text = "Hapus Stiker Ini?"
            textSize = 17f
            setTextColor(Color.parseColor("#1C1C1E"))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        card.addView(TextView(this).apply {
            text = "Stiker akan dihapus permanen dari koleksi keyboard."
            textSize = 12.5f
            setTextColor(Color.parseColor("#8E8E93"))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(14))
        })

        // Symmetrical 2-column action buttons (MaoneArt Glassmorphism Modal rule)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42))
        }
        btnRow.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(0, 0, dp(5), 0) }
            background = ContextCompat.getDrawable(this@StickerUploadActivity, R.drawable.btn_bg_pill_gray)
            text = "Batal"
            setTextColor(Color.parseColor("#1C1C1E"))
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        })
        btnRow.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(5), 0, 0, 0) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#FF3B30"))
            }
            text = "Hapus"
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener {
                stickerManager.deleteSticker(file)
                refreshSavedStickers()
                dialog.dismiss()
                Toast.makeText(this@StickerUploadActivity, "Stiker dihapus", Toast.LENGTH_SHORT).show()
            }
        })
        card.addView(btnRow)

        dialog.setContentView(card)
        val dialogWidth = (resources.displayMetrics.widthPixels * 0.86f).toInt()
        dialog.window?.setLayout(dialogWidth, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        try {
            dialog.show()
        } catch (_: Throwable) {}
    }

    private fun openGalleryPicker() {
        try {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/png", "image/jpeg", "image/webp"))
            }
            pickImageLauncher.launch(Intent.createChooser(intent, "Pilih Gambar Stiker"))
        } catch (_: Throwable) {
            Toast.makeText(this, "Tidak dapat membuka galeri", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setSaveEnabled(enabled: Boolean) {
        btnSaveSticker.isEnabled = enabled
        btnSaveSticker.alpha = if (enabled) 1f else 0.4f
        btnTopSave.isEnabled = enabled
        btnTopSave.alpha = if (enabled) 1f else 0.35f
    }

    private fun loadBitmapFromUri(uri: Uri) {
        try {
            val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.isMutableRequired = true
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(contentResolver, uri)
            }

            selectedBitmap = bitmap
            ivPreview.setImageBitmap(bitmap)
            layoutPlaceholder.visibility = View.GONE
            btnPickImage.text = "Ganti Gambar"
            setSaveEnabled(true)
        } catch (t: Throwable) {
            Toast.makeText(this, "Gagal memuat gambar: ${t.localizedMessage}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveSticker() {
        val bitmap = selectedBitmap ?: run {
            Toast.makeText(this, "Pilih gambar terlebih dahulu", Toast.LENGTH_SHORT).show()
            return
        }
        setSaveEnabled(false)
        Thread {
            val savedFile = stickerManager.convertAndSaveSticker(bitmap)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (savedFile != null && savedFile.exists()) {
                    selectedBitmap = null
                    ivPreview.setImageDrawable(null)
                    layoutPlaceholder.visibility = View.VISIBLE
                    btnPickImage.text = "Pilih Gambar"
                    refreshSavedStickers()
                    Toast.makeText(this, "Stiker WebP berhasil disimpan", Toast.LENGTH_SHORT).show()
                } else {
                    setSaveEnabled(true)
                    Toast.makeText(this, "Gagal mengonversi gambar ke WebP", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            selectedBitmap?.recycle()
            selectedBitmap = null
        } catch (_: Throwable) {}
    }
}
