package com.maoneart.ioskeyboard.clipboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File
import java.util.concurrent.Executors

data class ClipboardItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val text: String,
    var timestamp: Long = System.currentTimeMillis(),
    var isPinned: Boolean = false,
    val isImage: Boolean = false,
    val imagePath: String? = null,
    val mimeType: String? = "image/png",
    val sourceKey: String? = null
)

class ClipboardHistoryManager(private val context: Context) {

    private val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    private val file = File(context.filesDir, "clipboard_history.json")
    private val clipDir = File(context.filesDir, "clipboard").apply { if (!exists()) mkdirs() }
    private val gson = Gson()
    private val items = mutableListOf<ClipboardItem>()
    private val itemsLock = Any()

    // Dedicated single-thread background executor: ZERO disk/MediaStore IPC on UI thread!
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var ignoredClipText: String? = null
    @Volatile private var lastSystemClipTimestamp: Long = -1L

    // Tracks freshly copied text for iOS 18 Smart Paste / OTP Autofill in Candidate Bar
    @Volatile private var freshClipText: String? = null
    @Volatile private var freshClipTimeMs: Long = 0L

    // Tracks freshly taken screenshot for instant quick-send pill in Candidate Bar
    @Volatile private var freshScreenshotItem: ClipboardItem? = null
    @Volatile private var freshScreenshotTimeMs: Long = 0L

    var onNewClipCopied: ((String) -> Unit)? = null
    var onClipboardUpdated: (() -> Unit)? = null

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        ignoredClipText = null
        refreshAsync(fromListener = true, includeScreenshots = false)
    }

    private val mediaScanRunnable = Runnable {
        ioExecutor.execute {
            val added = scanRecentScreenshotsInternal()
            if (added != null) {
                mainHandler.post {
                    onNewClipCopied?.invoke("📸 Screenshot")
                    onClipboardUpdated?.invoke()
                }
            }
        }
    }

    private val mediaObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            // Debounce rapid MediaStore writes while OS finishes flushing screenshot JPEG/PNG
            mainHandler.removeCallbacks(mediaScanRunnable)
            mainHandler.postDelayed(mediaScanRunnable, 400L)
        }
    }

    private var mediaObserverRegistered = false

    init {
        loadFromDisk()
        try {
            clipboard?.addPrimaryClipChangedListener(clipListener)
        } catch (_: Throwable) {}
        registerMediaObserverIfAllowed()
        refreshAsync(fromListener = false, includeScreenshots = true)
    }

    fun hasMediaPermission(): Boolean {
        return try {
            val perm = ScreenshotPermissionActivity.requiredPermission()
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    fun registerMediaObserverIfAllowed() {
        if (mediaObserverRegistered || !hasMediaPermission()) return
        try {
            context.contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                mediaObserver
            )
            mediaObserverRegistered = true
        } catch (_: Throwable) {}
    }

    fun destroy() {
        try {
            clipboard?.removePrimaryClipChangedListener(clipListener)
        } catch (_: Throwable) {}
        try {
            if (mediaObserverRegistered) {
                context.contentResolver.unregisterContentObserver(mediaObserver)
                mediaObserverRegistered = false
            }
        } catch (_: Throwable) {}
        mainHandler.removeCallbacksAndMessages(null)
        try {
            ioExecutor.shutdown()
        } catch (_: Throwable) {}
    }

    private fun loadFromDisk() {
        try {
            if (file.exists()) {
                val json = file.readText(Charsets.UTF_8)
                val type = object : TypeToken<List<ClipboardItem>>() {}.type
                val loaded: List<ClipboardItem>? = gson.fromJson(json, type)
                if (loaded != null) {
                    synchronized(itemsLock) {
                        items.clear()
                        items.addAll(loaded)
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    private fun scheduleSaveToDisk() {
        val snapshot = synchronized(itemsLock) {
            items.map { it.copy() }
        }
        try {
            if (!ioExecutor.isShutdown) {
                ioExecutor.execute {
                    try {
                        val json = gson.toJson(snapshot)
                        file.writeText(json, Charsets.UTF_8)
                    } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
    }

    private fun writeSnapshotDirect() {
        try {
            val snapshot = synchronized(itemsLock) { items.map { it.copy() } }
            val json = gson.toJson(snapshot)
            file.writeText(json, Charsets.UTF_8)
        } catch (_: Throwable) {}
    }

    /**
     * Non-blocking clipboard + screenshot sync on background thread.
     * Safe to call on every keyboard open/focus without dropping a single frame!
     */
    fun refreshAsync(fromListener: Boolean = false, includeScreenshots: Boolean = true) {
        try {
            if (ioExecutor.isShutdown) return
            ioExecutor.execute {
                val changedClip = fetchCurrentClipInternal(fromListener)
                val changedShot = if (includeScreenshots) (scanRecentScreenshotsInternal() != null) else false
                if (changedClip || changedShot) {
                    mainHandler.post {
                        onClipboardUpdated?.invoke()
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    /**
     * Lightweight wrapper kept for compatibility; only checks clipboard synchronously if explicitly needed.
     */
    fun fetchCurrentClip(fromListener: Boolean = false) {
        if (fromListener) {
            refreshAsync(fromListener = true, includeScreenshots = false)
        } else {
            refreshAsync(fromListener = false, includeScreenshots = false)
        }
    }

    /**
     * Fast synchronous read of the current system clipboard text ONLY (zero disk I/O / image decode).
     * Used by AI Writing Assistant so newly copied WhatsApp messages appear instantly instead of stale async cache.
     */
    fun getLatestSystemTextClip(): String {
        return try {
            val cm = clipboard ?: return ""
            if (!cm.hasPrimaryClip()) return ""
            val clip = cm.primaryClip ?: return ""
            if (clip.itemCount <= 0) return ""
            val rawItem = clip.getItemAt(0) ?: return ""
            val isImageOnly = (rawItem.text == null && rawItem.htmlText == null) &&
                (rawItem.uri != null || (clip.description != null && clip.description.hasMimeType("image/*")))
            if (isImageOnly) return ""
            val txt = rawItem.coerceToText(context)?.toString()?.trim().orEmpty()
            if (txt.isEmpty() || txt == ignoredClipText) "" else txt
        } catch (_: Throwable) {
            ""
        }
    }

    private fun fetchCurrentClipInternal(fromListener: Boolean): Boolean {
        return try {
            val cm = clipboard ?: return false
            if (!cm.hasPrimaryClip()) return false
            val clip = cm.primaryClip ?: return false
            if (clip.itemCount <= 0) return false

            val sysTimestamp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                clip.description?.timestamp ?: -1L
            } else {
                -1L
            }

            if (fromListener || (sysTimestamp > 0L && sysTimestamp != lastSystemClipTimestamp)) {
                if (sysTimestamp > 0L && lastSystemClipTimestamp > 0L && sysTimestamp > lastSystemClipTimestamp) {
                    ignoredClipText = null
                }
                if (sysTimestamp > 0L) {
                    lastSystemClipTimestamp = sysTimestamp
                }
            }

            val rawItem = clip.getItemAt(0) ?: return false

            // 1. Check if clipboard contains an image / screenshot URI (Samsung / Chrome / Gallery Copy Image)
            if (rawItem.uri != null || (clip.description != null && clip.description.hasMimeType("image/*"))) {
                val uri = rawItem.uri
                if (uri != null) {
                    val key = "uri:${uri}|$sysTimestamp"
                    val alreadyExists = synchronized(itemsLock) {
                        items.any { it.isImage && it.sourceKey == key }
                    }
                    if (!alreadyExists) {
                        val mime = context.contentResolver.getType(uri) ?: "image/png"
                        if (mime.startsWith("image/")) {
                            val ext = when {
                                mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
                                mime.contains("webp") -> "webp"
                                else -> "png"
                            }
                            if (!clipDir.exists()) clipDir.mkdirs()
                            val targetFile = File(clipDir, "clip_${System.currentTimeMillis()}.$ext")
                            try {
                                context.contentResolver.openInputStream(uri)?.use { input ->
                                    targetFile.outputStream().use { output ->
                                        input.copyTo(output)
                                    }
                                }
                                if (targetFile.exists() && targetFile.length() > 0L) {
                                    val now = System.currentTimeMillis()
                                    val newItem = ClipboardItem(
                                        text = "📸 Gambar",
                                        timestamp = now,
                                        isImage = true,
                                        imagePath = targetFile.absolutePath,
                                        mimeType = mime,
                                        sourceKey = key
                                    )
                                    synchronized(itemsLock) {
                                        val firstUnpinned = items.indexOfFirst { !it.isPinned }
                                        if (firstUnpinned >= 0) items.add(firstUnpinned, newItem) else items.add(0, newItem)
                                        pruneUnpinnedLocked()
                                    }
                                    writeSnapshotDirect()
                                    freshScreenshotItem = newItem
                                    freshScreenshotTimeMs = now
                                    mainHandler.post { onNewClipCopied?.invoke("📸 Gambar") }
                                    return true
                                }
                            } catch (_: Throwable) {
                                try { if (targetFile.exists()) targetFile.delete() } catch (_: Throwable) {}
                            }
                        }
                    }
                    return false
                }
            }

            // 2. Otherwise extract plain text
            val extracted = (rawItem.text?.toString() ?: rawItem.coerceToText(context)?.toString())?.trim()
            if (extracted.isNullOrEmpty()) return false

            if (extracted == ignoredClipText && !fromListener) {
                return false
            }
            ignoredClipText = null

            val now = System.currentTimeMillis()
            var changed = false
            synchronized(itemsLock) {
                val existingIdx = items.indexOfFirst { !it.isImage && it.text == extracted }
                if (existingIdx >= 0) {
                    val existing = items[existingIdx]
                    if (fromListener || existingIdx > 0) {
                        existing.timestamp = now
                        if (!existing.isPinned) {
                            items.removeAt(existingIdx)
                            val firstUnpinned = items.indexOfFirst { !it.isPinned }
                            if (firstUnpinned >= 0) items.add(firstUnpinned, existing) else items.add(0, existing)
                        }
                        changed = true
                    }
                    if (fromListener) {
                        freshClipText = extracted
                        freshClipTimeMs = now
                        mainHandler.post { onNewClipCopied?.invoke(extracted) }
                    }
                    Unit
                } else {
                    val newItem = ClipboardItem(text = extracted, timestamp = now)
                    val firstUnpinned = items.indexOfFirst { !it.isPinned }
                    if (firstUnpinned >= 0) {
                        items.add(firstUnpinned, newItem)
                    } else {
                        val lastPinned = items.indexOfLast { it.isPinned }
                        if (lastPinned >= 0) {
                            items.add(lastPinned + 1, newItem)
                        } else {
                            items.add(0, newItem)
                        }
                    }
                    pruneUnpinnedLocked()
                    changed = true
                    freshClipText = extracted
                    freshClipTimeMs = now
                    mainHandler.post { onNewClipCopied?.invoke(extracted) }
                }
            }
            if (changed) {
                writeSnapshotDirect()
            }
            changed
        } catch (_: Throwable) {
            false
        }
    }

    private fun pruneUnpinnedLocked() {
        var unpinnedCount = items.count { !it.isPinned }
        while (unpinnedCount > 50) {
            val lastUnpinnedIdx = items.indexOfLast { !it.isPinned }
            if (lastUnpinnedIdx < 0) break
            val removed = items.removeAt(lastUnpinnedIdx)
            deleteLocalImageIfOwned(removed)
            unpinnedCount--
        }
    }

    private fun deleteLocalImageIfOwned(item: ClipboardItem) {
        if (item.isImage && item.imagePath != null) {
            try {
                val f = File(item.imagePath)
                if (f.absolutePath.startsWith(clipDir.absolutePath)) {
                    f.delete()
                }
            } catch (_: Throwable) {}
        }
    }

    /**
     * Scans MediaStore (preferred on Android 10–15 Scoped Storage) + Screenshot folders,
     * copies new screenshots into app-private clipboard cache so FileProvider can ALWAYS
     * paste directly into WhatsApp, Telegram, Gmail, etc. (just like Samsung Keyboard!).
     */
    fun scanRecentScreenshots(): ClipboardItem? {
        return try {
            if (!ioExecutor.isShutdown) {
                ioExecutor.execute {
                    val added = scanRecentScreenshotsInternal()
                    if (added != null) {
                        mainHandler.post {
                            onNewClipCopied?.invoke("📸 Screenshot")
                            onClipboardUpdated?.invoke()
                        }
                    }
                }
            }
            freshScreenshotItem
        } catch (_: Throwable) {
            null
        }
    }

    private fun scanRecentScreenshotsInternal(): ClipboardItem? {
        return try {
            val now = System.currentTimeMillis()
            val maxAgeMs = 15 * 60 * 1000L // 15 minutes window
            val cutoffTime = now - maxAgeMs

            var bestSourceKey: String? = null
            var bestDisplayName = "Screenshot"
            var bestMime = "image/png"
            var bestTimestamp = 0L
            var bestUri: Uri? = null
            var bestFile: File? = null

            // 1. MediaStore query (works cleanly with READ_MEDIA_IMAGES on Android 13–15 & Samsung One UI!)
            if (hasMediaPermission()) {
                try {
                    val projection = arrayOf(
                        MediaStore.Images.Media._ID,
                        MediaStore.Images.Media.DISPLAY_NAME,
                        MediaStore.Images.Media.MIME_TYPE,
                        MediaStore.Images.Media.DATE_ADDED,
                        MediaStore.Images.Media.DATE_MODIFIED,
                        MediaStore.Images.Media.RELATIVE_PATH
                    )
                    val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
                    context.contentResolver.query(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        projection,
                        null,
                        null,
                        sortOrder
                    )?.use { c ->
                        val idIdx = c.getColumnIndex(MediaStore.Images.Media._ID)
                        val nameIdx = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                        val mimeIdx = c.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
                        val addedIdx = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                        val modIdx = c.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                        val relIdx = c.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)

                        var checked = 0
                        while (c.moveToNext() && checked < 15) {
                            checked++
                            val id = if (idIdx >= 0) c.getLong(idIdx) else continue
                            val name = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else ""
                            val rel = if (relIdx >= 0) c.getString(relIdx).orEmpty() else ""
                            val mime = if (mimeIdx >= 0) c.getString(mimeIdx) ?: "image/png" else "image/png"
                            val addedMs = if (addedIdx >= 0) c.getLong(addedIdx) * 1000L else 0L
                            val modMs = if (modIdx >= 0) c.getLong(modIdx) * 1000L else 0L
                            val ts = maxOf(addedMs, modMs)

                            val looksLikeScreenshot =
                                rel.contains("screenshot", ignoreCase = true) ||
                                name.contains("screenshot", ignoreCase = true) ||
                                name.startsWith("screen_", ignoreCase = true) ||
                                name.startsWith("ss_", ignoreCase = true)

                            if (looksLikeScreenshot && ts > cutoffTime && ts > bestTimestamp) {
                                bestTimestamp = ts
                                bestSourceKey = "ms:$id"
                                bestDisplayName = name.ifBlank { "Screenshot" }
                                bestMime = if (mime.startsWith("image/")) mime else "image/png"
                                bestUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                                bestFile = null
                                break
                            }
                        }
                    }
                } catch (_: Throwable) {}
            }

            // 2. Direct file scan fallback (Android <= 10 or devices with full storage access)
            if (bestUri == null) {
                val screenshotDirs = listOf(
                    File("/sdcard/DCIM/Screenshots"),
                    File("/sdcard/Pictures/Screenshots"),
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Screenshots"),
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Screenshots")
                )
                for (dir in screenshotDirs) {
                    if (!dir.exists() || !dir.isDirectory) continue
                    val files = dir.listFiles { f ->
                        f.isFile && (f.name.contains("screenshot", ignoreCase = true) ||
                            f.name.startsWith("screen_", ignoreCase = true) ||
                            f.name.startsWith("ss_", ignoreCase = true)) &&
                            (f.extension.equals("jpg", true) || f.extension.equals("jpeg", true) ||
                                f.extension.equals("png", true) || f.extension.equals("webp", true))
                    } ?: continue

                    for (f in files) {
                        val mod = f.lastModified()
                        if (mod > cutoffTime && mod > bestTimestamp && f.length() > 0L) {
                            bestTimestamp = mod
                            bestFile = f
                            bestSourceKey = "file:${f.absolutePath}|$mod"
                            bestDisplayName = f.name
                            bestMime = when {
                                f.extension.equals("jpg", true) || f.extension.equals("jpeg", true) -> "image/jpeg"
                                f.extension.equals("webp", true) -> "image/webp"
                                else -> "image/png"
                            }
                        }
                    }
                }
            }

            val srcKey = bestSourceKey ?: return null
            val existing = synchronized(itemsLock) {
                items.find { it.isImage && (it.sourceKey == srcKey || (bestFile != null && it.imagePath == bestFile?.absolutePath)) }
            }
            if (existing != null) {
                if (now - bestTimestamp < 5 * 60 * 1000L) {
                    freshScreenshotItem = existing
                    freshScreenshotTimeMs = bestTimestamp
                }
                return null
            }

            // Copy safely into app-private filesDir/clipboard so FileProvider ALWAYS grants read access to WhatsApp/any app!
            if (!clipDir.exists()) clipDir.mkdirs()
            val ext = when {
                bestMime.contains("jpeg") || bestMime.contains("jpg") -> "jpg"
                bestMime.contains("webp") -> "webp"
                else -> "png"
            }
            val cachedFile = File(clipDir, "ss_${bestTimestamp}_${srcKey.hashCode().and(0xFFFF)}.$ext")
            val copied = try {
                when {
                    bestUri != null -> {
                        context.contentResolver.openInputStream(bestUri!!)?.use { input ->
                            cachedFile.outputStream().use { output -> input.copyTo(output) }
                        }
                        cachedFile.exists() && cachedFile.length() > 0L
                    }
                    bestFile != null -> {
                        bestFile!!.inputStream().use { input ->
                            cachedFile.outputStream().use { output -> input.copyTo(output) }
                        }
                        cachedFile.exists() && cachedFile.length() > 0L
                    }
                    else -> false
                }
            } catch (_: Throwable) {
                try { if (cachedFile.exists()) cachedFile.delete() } catch (_: Throwable) {}
                false
            }
            if (!copied) return null

            val newItem = ClipboardItem(
                text = "📸 Screenshot",
                timestamp = bestTimestamp,
                isPinned = false,
                isImage = true,
                imagePath = cachedFile.absolutePath,
                mimeType = bestMime,
                sourceKey = srcKey
            )
            synchronized(itemsLock) {
                val firstUnpinned = items.indexOfFirst { !it.isPinned }
                if (firstUnpinned >= 0) items.add(firstUnpinned, newItem) else items.add(0, newItem)
                pruneUnpinnedLocked()
            }
            writeSnapshotDirect()
            freshScreenshotItem = newItem
            freshScreenshotTimeMs = bestTimestamp
            newItem
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Returns recently taken screenshot (within 5 minutes) for instant QuickType chip.
     */
    fun getRecentScreenshot(maxAgeMs: Long = 5 * 60 * 1000L): ClipboardItem? {
        val item = freshScreenshotItem ?: return null
        if (System.currentTimeMillis() - freshScreenshotTimeMs > maxAgeMs) {
            freshScreenshotItem = null
            return null
        }
        val f = item.imagePath?.let { File(it) }
        if (f == null || !f.exists()) {
            freshScreenshotItem = null
            return null
        }
        return item
    }

    fun consumeRecentScreenshot() {
        freshScreenshotItem = null
    }

    /**
     * Returns recently copied text (within 45 seconds) for iOS 18 Smart Paste / OTP pill in Candidate Bar.
     */
    fun getRecentFreshClip(maxAgeMs: Long = 45_000L): String? {
        val text = freshClipText ?: return null
        if (System.currentTimeMillis() - freshClipTimeMs > maxAgeMs) {
            freshClipText = null
            return null
        }
        return text
    }

    fun consumeFreshClip() {
        freshClipText = null
    }

    /**
     * Instant 0.01ms sorted snapshot (ZERO disk I/O, ZERO MediaStore IPC on UI thread!).
     */
    fun getItemsFast(): List<ClipboardItem> {
        return synchronized(itemsLock) {
            items.sortedWith(compareByDescending<ClipboardItem> { it.isPinned }.thenByDescending { it.timestamp })
        }
    }

    fun getItems(): List<ClipboardItem> = getItemsFast()

    fun togglePin(id: String): Boolean {
        val pinned = synchronized(itemsLock) {
            val item = items.find { it.id == id } ?: return false
            item.isPinned = !item.isPinned
            item.isPinned
        }
        scheduleSaveToDisk()
        return pinned
    }

    fun deleteItem(id: String) {
        val itemToDelete = synchronized(itemsLock) {
            items.find { it.id == id }
        }
        if (itemToDelete != null) {
            if (freshClipText == itemToDelete.text) {
                freshClipText = null
            }
            if (freshScreenshotItem?.id == id) {
                freshScreenshotItem = null
            }
            deleteLocalImageIfOwned(itemToDelete)
            if (!itemToDelete.isImage) {
                try {
                    val currentClipText = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                    if (currentClipText == itemToDelete.text) {
                        ignoredClipText = currentClipText
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            clipboard?.clearPrimaryClip()
                        } else {
                            clipboard?.setPrimaryClip(ClipData.newPlainText("", ""))
                        }
                    }
                } catch (_: Throwable) {}
            }
        }
        synchronized(itemsLock) {
            items.removeAll { it.id == id }
        }
        scheduleSaveToDisk()
    }

    fun clearAllUnpinned() {
        freshClipText = null
        freshScreenshotItem = null
        try {
            val currentClipText = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
            if (!currentClipText.isNullOrEmpty()) {
                val isCurrentClipPinned = synchronized(itemsLock) {
                    items.any { it.isPinned && it.text == currentClipText }
                }
                if (!isCurrentClipPinned) {
                    ignoredClipText = currentClipText
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        clipboard?.clearPrimaryClip()
                    } else {
                        clipboard?.setPrimaryClip(ClipData.newPlainText("", ""))
                    }
                }
            }
        } catch (_: Throwable) {}

        synchronized(itemsLock) {
            val toRemove = items.filter { !it.isPinned }
            toRemove.forEach { deleteLocalImageIfOwned(it) }
            items.removeAll { !it.isPinned }
        }
        scheduleSaveToDisk()
    }
}
