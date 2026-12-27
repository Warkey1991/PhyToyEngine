package com.team.phytoy.camera

import android.content.Context
import android.app.Activity
import android.content.Intent
import android.content.ClipData
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.text.DateFormat
import java.util.Date
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Local, virtualized gallery. Only visible rows request bounded background thumbnails. */
internal class PhotoGalleryOverlay(
    context: Context,
    private val library: PhotoLibrary,
    private val photoStore: PhotoStore,
    private val videoLibrary: VideoLibrary = VideoLibrary(context),
) : FrameLayout(context) {
    // Virtualize complete photo rows so a date heading spans all columns.
    private val grid = ListView(context)
    private val galleryHeader = LinearLayout(context)
    private val mediaTabRow = LinearLayout(context)
    private val photosTab = TextView(context)
    private val videosTab = TextView(context)
    private var showingVideos = false
    private val heading = TextView(context)
    private val select = TextView(context)
    private val selectionCount = TextView(context)
    private val selectionDelete = TextView(context)
    private val selectionShare = TextView(context)
    private val selectionBar = LinearLayout(context)
    private lateinit var navigation: View
    private var selecting = false
    private val selectedUris = linkedSetOf<Uri>()
    private var photoScrollPos = 0
    private var photoScrollTop = 0
    private var videoScrollPos = 0
    private var videoScrollTop = 0
    private var hapticsEnabled = true
    private val content = FrameLayout(context)
    private val stateContainer = ScrollView(context)
    private val statePanel = LinearLayout(context)
    private val stateText = TextView(context)
    private val spinner = ProgressBar(context)
    private val retry = TextView(context)
    private val notice = TextView(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = ThreadPoolExecutor(2, 2, 30L, TimeUnit.SECONDS, LinkedBlockingQueue<Runnable>(24)) { task ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); task.run() }, "PhyToyGallery").apply {
            isDaemon = true
        }
    }
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16).coerceIn(2L * 1024 * 1024, 8L * 1024 * 1024).toInt(),
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
        // Never recycle an evicted bitmap: a visible recycled cell may still draw it.
    }
    private data class ThumbnailJob(val key: String, val generation: Int, var future: Future<*>? = null)
    private val pending = linkedMapOf<String, ThumbnailJob>()
    private val failedThumbnails = mutableSetOf<String>()
    private val backgroundAccessibility = linkedMapOf<View, Int>()
    private val filters = LinearLayout(context)
    private val favoriteFilter = TextView(context)
    private val cameraFilter = TextView(context)
    private val favorites = PhotoFavorites(context)
    private var favoriteIds = favorites.snapshot()
    private var onlyFavorites = false
    private var camera: CameraStyle? = null
    private var allEntries: List<PhotoLibrary.Entry> = emptyList()
    private var entries: List<PhotoLibrary.Entry> = emptyList()
    private var videoEntries: List<VideoLibrary.Entry> = emptyList()
    private sealed class GalleryRow {
        data class Heading(val day: Long) : GalleryRow()
        data class Photos(val entries: List<PhotoLibrary.Entry>) : GalleryRow()
        data class Videos(val entries: List<VideoLibrary.Entry>) : GalleryRow()
    }
    private var rows: List<GalleryRow> = emptyList()
    private var columns = 3
    private var generation = 0
    private var released = false
    private var listing: Future<*>? = null
    private var previousInputFocus: View? = null
    private var previousAccessibilityFocus: View? = null
    private var photoSelectedListener: ((PhotoStore.SavedPhoto) -> Unit)? = null
    private var videoSelectedListener: ((VideoLibrary.Entry) -> Unit)? = null
    private var videoShareListener: ((VideoLibrary.Entry) -> Unit)? = null
    private var videoDeleteListener: ((VideoLibrary.Entry) -> Unit)? = null
    private var batchDeletePhotosListener: ((List<PhotoStore.SavedPhoto>) -> Unit)? = null
    private var batchDeleteVideosListener: ((List<VideoLibrary.Entry>) -> Unit)? = null
    private var batchShareVideosListener: ((List<VideoLibrary.Entry>) -> Unit)? = null
    private var backListener: (() -> Unit)? = null
    private var settingsListener: (() -> Unit)? = null
    private var visibilityListener: ((Boolean) -> Unit)? = null
    private val adapter = GalleryAdapter()
    private val hideNotice = Runnable { notice.visibility = GONE }
    private val bottomSheet = ToviBottomSheet(context)

    init {
        id = R.id.gallery_page
        visibility = GONE
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setBackgroundColor(ToviTheme.SURFACE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            accessibilityPaneTitle = context.getString(R.string.gallery_title)
        }
        val page = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addMediaTabs()
        addHeader()
        page.addView(galleryHeader, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (resources.configuration.fontScale >= 1.3f) {
            (mediaTabRow.parent as? ViewGroup)?.removeView(mediaTabRow)
            page.addView(mediaTabRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(14); marginEnd = dp(14); bottomMargin = dp(4)
            })
        }
        addFilters()
        page.addView(filters, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(14); marginEnd = dp(14); bottomMargin = dp(4)
        })
        page.addView(content, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        grid.apply {
            divider = null
            dividerHeight = dp(8)
            setSelector(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            itemsCanFocus = true
            setPadding(dp(12), 0, dp(12), dp(20))
            clipToPadding = false
            isVerticalScrollBarEnabled = true
            overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
            adapter = this@PhotoGalleryOverlay.adapter
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(view: AbsListView, scrollState: Int) = Unit
                override fun onScroll(view: AbsListView, first: Int, count: Int, total: Int) {
                    val visibleStart = first.coerceIn(0, rows.size)
                    val visibleEnd = (visibleStart + count + 2).coerceAtMost(rows.size)
                    val visibleRows = rows.subList(visibleStart, visibleEnd)
                    val visiblePhotos = visibleRows.filterIsInstance<GalleryRow.Photos>().flatMap { it.entries }
                    val visibleVideos = visibleRows.filterIsInstance<GalleryRow.Videos>().flatMap { it.entries }
                    val visible = visiblePhotos.map { it.photo.uri.toString() }.toSet() +
                        visibleVideos.map { it.uri.toString() }.toSet()
                    val obsolete = pending.values.filter { it.key !in visible }
                    obsolete.forEach { pending.remove(it.key); it.future?.cancel(false) }
                    executor.purge()
                    visiblePhotos.forEach { entry ->
                        if (cache.get(entry.photo.uri.toString()) == null) requestThumbnail(entry.photo)
                    }
                    visibleVideos.forEach { entry ->
                        if (cache.get(entry.uri.toString()) == null) requestVideoThumbnail(entry)
                    }
                }
            })
        }
        content.addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addStatePanel()
        navigation = bottomNavigation()
        page.addView(navigation, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        buildSelectionBar()
        page.addView(selectionBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        notice.apply {
            textSize = 13f
            setTextColor(PageTopBar.ON_SURFACE)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = ToviTheme.card(context, 16)
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = GONE
        }
        addView(notice, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = dp(24); rightMargin = dp(24); bottomMargin = dp(96)
        })
        setupSheet()
        setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val system = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(system.left, system.top, system.right, system.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
    }

    fun setOnPhotoSelectedListener(listener: (PhotoStore.SavedPhoto) -> Unit) { photoSelectedListener = listener }
    fun setOnVideoSelectedListener(listener: (VideoLibrary.Entry) -> Unit) { videoSelectedListener = listener }
    fun setOnVideoShareListener(listener: (VideoLibrary.Entry) -> Unit) { videoShareListener = listener }
    fun setOnVideoDeleteListener(listener: (VideoLibrary.Entry) -> Unit) { videoDeleteListener = listener }
    fun setOnBatchDeletePhotosListener(listener: (List<PhotoStore.SavedPhoto>) -> Unit) { batchDeletePhotosListener = listener }
    fun setOnBatchDeleteVideosListener(listener: (List<VideoLibrary.Entry>) -> Unit) { batchDeleteVideosListener = listener }
    fun setOnBatchShareVideosListener(listener: (List<VideoLibrary.Entry>) -> Unit) { batchShareVideosListener = listener }
    fun setHapticsEnabled(enabled: Boolean) {
        hapticsEnabled = enabled
        bottomSheet.setHapticsEnabled(enabled)
    }
    fun exitSelectionMode() {
        if (!selecting && selectedUris.isEmpty()) return
        selecting = false
        selectedUris.clear()
        updateSelection()
        adapter.notifyDataSetChanged()
    }
    fun setOnBackListener(listener: () -> Unit) { backListener = listener }
    fun setOnSettingsListener(listener: () -> Unit) { settingsListener = listener }
    fun setOnGalleryVisibilityChangedListener(listener: (Boolean) -> Unit) { visibilityListener = listener }
    fun isShowing(): Boolean = visibility == VISIBLE

    /** Stable navigation snapshot in the same newest-first order as the grid. */
    fun photos(): List<PhotoStore.SavedPhoto> = entries.map { it.photo }

    fun removePhoto(uri: Uri) {
        // A scan started before the delete must not publish a stale entry afterward.
        cancelPending()
        val key = uri.toString()
        cache.remove(key)
        failedThumbnails.remove(key)
        allEntries = allEntries.mapNotNull { entry ->
            entry.photo.afterDeletion(uri)?.let { entry.copy(photo = it) }
        }
        applyFilters()
    }

    fun removeVideo(uri: Uri) {
        cancelPending()
        val key = uri.toString()
        cache.remove(key)
        failedThumbnails.remove(key)
        videoEntries = videoEntries.filterNot { it.uri == uri }
        selectedUris.remove(uri)
        updateMediaTabs()
        rebuildRows()
        updateSelection()
        applyEmptyOrGridState()
    }

    var onPhotosLoaded: (() -> Unit)? = null

    fun saveFilters(out: Bundle) {
        out.putBoolean("gallery.open", true)
        out.putBoolean("gallery.videos", showingVideos)
        out.putBoolean("gallery.favorites", onlyFavorites)
        out.putString("gallery.camera", camera?.name)
    }

    fun restoreFilters(state: Bundle) {
        showingVideos = state.getBoolean("gallery.videos")
        onlyFavorites = state.getBoolean("gallery.favorites")
        camera = CameraStyle.entries.firstOrNull { it.name == state.getString("gallery.camera") }
        updateMediaTabs()
    }

    fun show() {
        if (released) return
        val wasShowing = isShowing()
        if (!wasShowing) {
            previousInputFocus = rootView.findFocus()
            previousAccessibilityFocus = findAccessibilityFocus(rootView)
            isolateAccessibility()
        }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = VISIBLE
        requestApplyInsets()
        if (!wasShowing) visibilityListener?.invoke(true)
        if (!wasShowing) {
            select.requestFocus()
            // API 28+ announces the accessibility pane when it appears. Older
            // platforms need a window event, not an app-selected TalkBack focus.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
                event.text.add(context.getString(R.string.gallery_title))
                sendAccessibilityEventUnchecked(event)
            }
        }
        refresh()
    }

    fun refresh() {
        if (released || !isShowing()) return
        cancelPending()
        val token = generation
        failedThumbnails.clear()
        // Retain bounded thumbnails and the visible grid while rescanning the album.
        // Returning to the list should not flash a blank loading screen every time.
        if ((if (showingVideos) videoEntries.isEmpty() else entries.isEmpty())) showState(R.string.gallery_loading, loading = true)
        listing = executor.submit {
            val result = runCatching {
                val found = library.entries()
                val photos = if (library.prune() > 0) library.entries() else found
                val videos = videoLibrary.entries()
                photos to videos
            }
            mainHandler.post {
                if (released || !isShowing() || token != generation) return@post
                listing = null
                result.onSuccess { (photos, videos) ->
                    allEntries = photos
                    videoEntries = videos
                    applyFilters()
                    onPhotosLoaded?.invoke()
                }.onFailure {
                    if (if (showingVideos) videoEntries.isEmpty() else entries.isEmpty()) showState(R.string.gallery_load_failed, loading = false, canRetry = true)
                    else showMessage(context.getString(R.string.gallery_load_failed))
                }
            }
        }
    }

    fun showMessage(text: CharSequence) {
        mainHandler.removeCallbacks(hideNotice)
        notice.text = text
        notice.visibility = VISIBLE
        mainHandler.postDelayed(hideNotice, if (isTouchExplorationEnabled()) 10_000L else 4_000L)
    }

    fun dismiss(): Boolean {
        if (bottomSheet.dismiss()) return true
        if (!isShowing()) return false
        visibility = GONE
        cancelPending()
        mainHandler.removeCallbacks(hideNotice)
        notice.visibility = GONE
        selecting = false
        selectedUris.clear()
        updateSelection()
        restoreBackgroundAccessibility()
        // Restore keyboard/input navigation. The pane-disappeared event lets
        // the accessibility service decide where its own focus should return.
        val candidates = if (isTouchExplorationEnabled()) listOf(previousAccessibilityFocus, previousInputFocus)
            else listOf(previousInputFocus)
        val restored = candidates.firstOrNull { it != null && it.isAttachedToWindow && it.isShown && it.isEnabled && it.isFocusable }
        restored?.requestFocus()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            restored?.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        }
        previousInputFocus = null
        previousAccessibilityFocus = null
        visibilityListener?.invoke(false)
        return true
    }

    fun release() {
        dismiss()
        released = true
        cancelPending()
        executor.shutdownNow()
        cache.evictAll()
        entries = emptyList()
        rows = emptyList()
        adapter.notifyDataSetChanged()
        mainHandler.removeCallbacks(hideNotice)
    }

    private fun cancelPending() {
        generation++
        listing?.cancel(false)
        listing = null
        pending.values.forEach { it.future?.cancel(false) }
        pending.clear()
        executor.purge()
    }

    private fun requestThumbnail(photo: PhotoStore.SavedPhoto) {
        val key = photo.uri.toString()
        if (released || !isShowing() || key in pending || key in failedThumbnails) return
        val job = ThumbnailJob(key, generation)
        pending[key] = job
        try {
            job.future = executor.submit {
                val bitmap = photoStore.loadThumbnail(photo.uri)
                mainHandler.post {
                    if (released || job.generation != generation || pending[key] !== job) {
                        bitmap?.recycle()
                        return@post
                    }
                    pending.remove(key)
                    if (bitmap != null) cache.put(key, bitmap) else failedThumbnails.add(key)
                    adapter.notifyDataSetChanged()
                }
            }
        } catch (_: RejectedExecutionException) {
            pending.remove(key)
        }
    }

    private fun requestVideoThumbnail(video: VideoLibrary.Entry) {
        val key = video.uri.toString()
        if (released || !isShowing() || key in pending || key in failedThumbnails) return
        val job = ThumbnailJob(key, generation)
        pending[key] = job
        try {
            job.future = executor.submit {
                val bitmap = videoLibrary.loadThumbnail(video.uri)
                mainHandler.post {
                    if (released || job.generation != generation || pending[key] !== job) {
                        bitmap?.recycle()
                        return@post
                    }
                    pending.remove(key)
                    if (bitmap != null) cache.put(key, bitmap) else failedThumbnails.add(key)
                    adapter.notifyDataSetChanged()
                }
            }
        } catch (_: RejectedExecutionException) {
            pending.remove(key)
        }
    }

    private fun applyEmptyOrGridState() {
        if (showingVideos) {
            if (videoEntries.isEmpty()) {
                grid.visibility = GONE
                stateContainer.visibility = VISIBLE
                spinner.visibility = GONE
                retry.visibility = VISIBLE
                retry.setText(R.string.gallery_first_photo)
                retry.setOnClickListener { dismiss(); backListener?.invoke() }
                stateText.setText(R.string.gallery_videos_empty)
                updateSelection()
            } else {
                stateContainer.visibility = GONE
                grid.visibility = VISIBLE
            }
        } else {
            if (entries.isEmpty() && (onlyFavorites || camera != null)) {
                showState(if (onlyFavorites && camera == null) R.string.no_favorites else R.string.no_matches, false)
                retry.visibility = VISIBLE
                retry.setText(R.string.reset_filters)
                retry.setOnClickListener {
                    camera = null
                    onlyFavorites = false
                    applyFilters(reset = true)
                }
            } else if (entries.isEmpty()) showState(R.string.gallery_empty, loading = false)
            else {
                stateContainer.visibility = GONE
                grid.visibility = VISIBLE
            }
        }
    }

    fun favoritesChanged() {
        if (isShowing()) applyFilters()
    }

    private fun applyFilters(reset: Boolean = false) {
        favoriteIds = favorites.snapshot()
        entries = allEntries.filter {
            (!onlyFavorites || favorites.contains(it.photo, favoriteIds)) &&
                (camera == null || camera == it.photo.style)
        }
        selectedUris.retainAll(entries.map { it.photo.uri }.toSet())
        if (reset || entries.isEmpty()) {
            selecting = false
            selectedUris.clear()
        }
        favoriteFilter.text = context.getString(R.string.favorite_filter_label,
            if (onlyFavorites) "♥" else "♡", context.getString(R.string.album_favorites))
        cameraFilter.text = context.getString(R.string.camera_filter_label,
            camera?.uiName(context) ?: context.getString(R.string.all_cameras))
        for (button in listOf(favoriteFilter, cameraFilter)) {
            button.isSelected = if (button == favoriteFilter) onlyFavorites else camera != null
            button.setTextColor(if (button.isSelected) ToviTheme.PRIMARY else ToviTheme.TEXT)
            button.background = android.graphics.drawable.InsetDrawable(
                rounded(if (button.isSelected) 0x26FFC629 else 0x14FFFFFF, dp(14).toFloat()).apply {
                    if (button.isSelected) setStroke(maxOf(1, dp(1)), 0x66FFC629)
                },
                0, dp(6), 0, dp(6),
            )
        }
        updateMediaTabs()
        rebuildRows()
        updateSelection()
        applyEmptyOrGridState()
        if (reset && rows.isNotEmpty()) grid.setSelection(0)
    }

    private fun addFilters() {
        favoriteFilter.id = R.id.gallery_favorites
        cameraFilter.id = R.id.gallery_camera_filter
        for (button in listOf(favoriteFilter, cameraFilter)) {
            button.gravity = Gravity.CENTER
            button.textSize = 12.5f
            button.minimumHeight = dp(48)
            button.setPadding(dp(6), dp(4), dp(6), dp(4))
            button.accessibilityDelegate = buttonDelegate()
            filters.addView(button, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                if (button == cameraFilter) marginStart = dp(8)
            })
        }
        favoriteFilter.setOnClickListener {
            onlyFavorites = !onlyFavorites
            applyFilters(reset = true)
        }
        cameraFilter.setOnClickListener {
            val available = allEntries.mapNotNull { it.photo.style }.toSet()
            val options = listOf(null) + CameraStyle.entries.filter { it in available || it == camera }
            bottomSheet.showChoices(
                title = context.getString(R.string.all_cameras),
                items = options.map { style ->
                    val label = style?.uiName(context) ?: context.getString(R.string.all_cameras)
                    ToviBottomSheet.ChoiceItem(label = label, selected = style == camera) {
                        camera = style
                        applyFilters(reset = true)
                    }
                },
                cancelLabel = context.getString(R.string.settings_cancel),
            )
        }
    }

    private fun addMediaTabs() {
        mediaTabRow.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = android.graphics.drawable.InsetDrawable(
                rounded(0xFF141519.toInt(), dp(12).toFloat()).apply { setStroke(1, ToviTheme.BORDER) },
                0, dp(6), 0, dp(6),
            )
        }
        fun styleTab(view: TextView, isVideo: Boolean) {
            view.apply {
                textSize = 12f
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                minimumHeight = dp(48)
                setPadding(dp(8), 0, dp(8), 0)
                isClickable = true
                isFocusable = true
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = Button::class.java.name
                        info.isSelected = host.isSelected
                        if (Build.VERSION.SDK_INT >= 30) {
                            info.stateDescription = context.getString(
                                if (host.isSelected) R.string.gallery_tab_selected else R.string.gallery_tab_unselected,
                            )
                        }
                    }
                }
                setOnClickListener {
                    if (showingVideos == isVideo) return@setOnClickListener
                    // Remember independent scroll offsets for photos vs videos.
                    val first = grid.firstVisiblePosition
                    val top = grid.getChildAt(0)?.top ?: 0
                    if (showingVideos) { videoScrollPos = first; videoScrollTop = top }
                    else { photoScrollPos = first; photoScrollTop = top }
                    showingVideos = isVideo
                    selecting = false
                    selectedUris.clear()
                    updateMediaTabs()
                    rebuildRows()
                    updateSelection()
                    applyEmptyOrGridState()
                    val restorePos = if (showingVideos) videoScrollPos else photoScrollPos
                    val restoreTop = if (showingVideos) videoScrollTop else photoScrollTop
                    if (rows.isNotEmpty()) grid.setSelectionFromTop(restorePos.coerceIn(0, rows.lastIndex), restoreTop)
                }
            }
        }
        styleTab(photosTab, false)
        styleTab(videosTab, true)
        mediaTabRow.addView(photosTab, LinearLayout.LayoutParams(0, dp(48), 1f))
        mediaTabRow.addView(videosTab, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(2) })
        updateMediaTabs()
    }

    private fun updateMediaTabs() {
        val photoCount = if (entries.isNotEmpty()) " (${entries.size})" else ""
        val videoCount = if (videoEntries.isNotEmpty()) " (${videoEntries.size})" else ""
        photosTab.text = context.getString(R.string.gallery_photos_tab) + photoCount
        videosTab.text = context.getString(R.string.gallery_videos_tab) + videoCount
        photosTab.isSelected = !showingVideos
        videosTab.isSelected = showingVideos
        photosTab.typeface = Typeface.create("sans-serif-medium", if (!showingVideos) Typeface.BOLD else Typeface.NORMAL)
        videosTab.typeface = Typeface.create("sans-serif-medium", if (showingVideos) Typeface.BOLD else Typeface.NORMAL)
        photosTab.setTextColor(if (!showingVideos) Color.BLACK else ToviTheme.MUTED)
        videosTab.setTextColor(if (showingVideos) Color.BLACK else ToviTheme.MUTED)
        photosTab.background = if (!showingVideos) android.graphics.drawable.InsetDrawable(rounded(ToviTheme.PRIMARY, dp(9).toFloat()), 0, dp(9), 0, dp(9)) else null
        videosTab.background = if (showingVideos) android.graphics.drawable.InsetDrawable(rounded(ToviTheme.PRIMARY, dp(9).toFloat()), 0, dp(9), 0, dp(9)) else null
    }

    private fun setupSheet() {
        addView(bottomSheet, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun showVideoActions(entry: VideoLibrary.Entry) {
        bottomSheet.showActions(
            title = entry.displayName.ifBlank { context.getString(R.string.gallery_videos_tab) },
            actions = listOf(
                ToviBottomSheet.ActionItem(
                    label = context.getString(R.string.watch_clip),
                    textColor = ToviTheme.PRIMARY,
                    bold = true,
                    onClick = { bottomSheet.dismiss(); videoSelectedListener?.invoke(entry) },
                ),
                ToviBottomSheet.ActionItem(
                    label = context.getString(R.string.photo_share),
                    textColor = ToviTheme.TEXT,
                    onClick = { bottomSheet.dismiss(); videoShareListener?.invoke(entry) },
                ),
                ToviBottomSheet.ActionItem(
                    label = context.getString(R.string.photo_delete),
                    textColor = 0xFFFF6B63.toInt(),
                    fillColor = 0x22FF6B63,
                    strokeColor = 0x55FF6B63,
                    bold = true,
                    onClick = { showDeleteVideoConfirmation(entry) },
                ),
            ),
            cancelLabel = context.getString(R.string.settings_cancel),
        )
    }

    private fun showDeleteVideoConfirmation(entry: VideoLibrary.Entry) {
        bottomSheet.showActions(
            title = context.getString(R.string.photo_delete_title),
            message = context.getString(R.string.gallery_delete_video_confirm),
            actions = listOf(
                ToviBottomSheet.ActionItem(
                    label = context.getString(R.string.photo_delete_confirm),
                    textColor = 0xFFFF6B63.toInt(),
                    fillColor = 0x24FF6B63,
                    strokeColor = 0x55FF6B63,
                    bold = true,
                    onClick = { bottomSheet.dismiss(); videoDeleteListener?.invoke(entry) },
                ),
            ),
            cancelLabel = context.getString(R.string.settings_cancel),
        )
    }

    private fun confirmBatchDelete() {
        val count = selectedUris.size
        if (count == 0) return
        bottomSheet.showActions(
            title = context.getString(R.string.photo_delete_title),
            message = context.getString(R.string.gallery_delete_selected_confirm, count),
            actions = listOf(
                ToviBottomSheet.ActionItem(
                    label = context.getString(R.string.photo_delete_confirm),
                    textColor = 0xFFFF6B63.toInt(),
                    fillColor = 0x24FF6B63,
                    strokeColor = 0x55FF6B63,
                    bold = true,
                    onClick = {
                        bottomSheet.dismiss()
                        if (showingVideos) {
                            val chosen = videoEntries.filter { it.uri in selectedUris }
                            if (chosen.isNotEmpty()) batchDeleteVideosListener?.invoke(chosen)
                        } else {
                            val chosen = entries.filter { it.photo.uri in selectedUris }.map { it.photo }
                            if (chosen.isNotEmpty()) batchDeletePhotosListener?.invoke(chosen)
                        }
                    },
                ),
            ),
            cancelLabel = context.getString(R.string.settings_cancel),
        )
    }

    private inner class GalleryAdapter : BaseAdapter() {
        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): GalleryRow = rows[position]
        override fun getItemId(position: Int): Long = when (val row = rows.getOrNull(position)) {
            null -> android.widget.AdapterView.INVALID_ROW_ID
            is GalleryRow.Heading -> row.day
            is GalleryRow.Photos -> row.entries.first().photo.uri.toString().hashCode().toLong()
            is GalleryRow.Videos -> row.entries.first().uri.toString().hashCode().toLong()
        }
        override fun getViewTypeCount(): Int = 2
        override fun getItemViewType(position: Int): Int = if (rows[position] is GalleryRow.Heading) 0 else 1
        override fun areAllItemsEnabled(): Boolean = false
        override fun isEnabled(position: Int): Boolean = rows[position] !is GalleryRow.Heading
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = getItem(position)
            if (row is GalleryRow.Heading) {
                return (convertView as? TextView ?: TextView(context).apply {
                    textSize = 12f
                    setTextColor(ToviTheme.MUTED)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    letterSpacing = 0.06f
                    includeFontPadding = false
                    setPadding(dp(6), dp(14), dp(4), dp(4))
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
                }).apply { text = if (row.day > 0) DateFormat.getDateInstance(DateFormat.LONG).format(Date(row.day)).uppercase(Locale.getDefault())
                    else context.getString(R.string.gallery_saved_photos) }
            }
            val container = convertView as? LinearLayout ?: LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            if (container.childCount != columns) {
                container.removeAllViews()
                repeat(columns) { index ->
                    container.addView(PhotoCell(context), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (index > 0) marginStart = dp(8)
                    })
                }
            }
            when (row) {
                is GalleryRow.Photos -> repeat(columns) { index ->
                    val cell = container.getChildAt(index) as PhotoCell
                    val entry = row.entries.getOrNull(index)
                    cell.visibility = if (entry == null) INVISIBLE else VISIBLE
                    if (entry != null) bindCell(cell, entry)
                    else { cell.image.setImageDrawable(null); cell.setOnClickListener(null); cell.setOnLongClickListener(null) }
                }
                is GalleryRow.Videos -> repeat(columns) { index ->
                    val cell = container.getChildAt(index) as PhotoCell
                    val entry = row.entries.getOrNull(index)
                    cell.visibility = if (entry == null) INVISIBLE else VISIBLE
                    if (entry != null) bindVideoCell(cell, entry)
                    else { cell.image.setImageDrawable(null); cell.setOnClickListener(null); cell.setOnLongClickListener(null) }
                }
                is GalleryRow.Heading -> Unit
            }
            return container
        }
        private fun bindVideoCell(cell: PhotoCell, entry: VideoLibrary.Entry) {
            val key = entry.uri.toString()
            val bitmap = cache.get(key)
            cell.image.setImageBitmap(bitmap)
            if (bitmap == null) cell.image.setImageResource(R.drawable.ic_gallery_placeholder)
            val dur = String.format(Locale.US, "▶ %d:%02d", entry.durationSeconds / 60, entry.durationSeconds % 60)
            val failed = key in failedThumbnails
            // Never show the still-camera icon on 8mm video clips.
            cell.label.setCompoundDrawables(null, null, null, null)
            cell.label.text = if (failed) context.getString(R.string.gallery_thumbnail_failed) else dur
            cell.label.setTextColor(if (failed) ToviTheme.MUTED else ToviTheme.PRIMARY)
            cell.contentDescription = context.getString(R.string.gallery_video_cell_description, dur)
            val checked = entry.uri in selectedUris
            cell.isSelected = checked
            cell.badge.visibility = if (!selecting) VISIBLE else GONE
            cell.badge.text = "8mm"
            cell.selectionMark.visibility = if (selecting) VISIBLE else GONE
            cell.selectionMark.text = if (checked) "✓" else ""
            cell.selectionMark.background = rounded(if (checked) ToviTheme.PRIMARY else 0xA60B0B0C.toInt(), dp(14).toFloat()).apply {
                setStroke(dp(1), if (checked) ToviTheme.PRIMARY else ToviTheme.TEXT)
            }
            val border = if (checked) rounded(Color.TRANSPARENT, dp(14).toFloat()).apply { setStroke(dp(2), ToviTheme.PRIMARY) } else null
            cell.foreground = RippleDrawable(ColorStateList.valueOf(0x35FFFFFF), border, rounded(Color.WHITE, dp(14).toFloat()))
            cell.setOnClickListener { if (selecting) toggleSelection(entry.uri) else videoSelectedListener?.invoke(entry) }
            cell.setOnLongClickListener {
                if (selecting) toggleSelection(entry.uri) else showVideoActions(entry)
                true
            }
            if (bitmap == null && !failed) requestVideoThumbnail(entry)
        }
        private fun bindCell(cell: PhotoCell, entry: PhotoLibrary.Entry) {
            val photo = entry.photo
            val bitmap = cache.get(photo.uri.toString())
            cell.image.setImageBitmap(bitmap)
            if (bitmap == null) cell.image.setImageResource(R.drawable.ic_gallery_placeholder)
            cell.label.setCompoundDrawables(cell.cameraIcon, null, null, null)
            cell.label.text = if (photo.uri.toString() in failedThumbnails) context.getString(R.string.gallery_thumbnail_failed)
                else if (photo.isOriginal) context.getString(R.string.photo_original)
                else if (photo.styleCode == "S84") "ST84" else photo.styleCode
            cell.label.setTextColor(if (photo.styleCode == "DH2") ToviTheme.PRIMARY else ToviTheme.TEXT)
            cell.cameraIcon?.setTint(if (photo.styleCode == "DH2") ToviTheme.PRIMARY else ToviTheme.TEXT)
            val starred = favorites.contains(photo, favoriteIds)
            val paired = photo.original != null
            cell.badge.visibility = if (!selecting && (starred || paired)) VISIBLE else GONE
            cell.badge.text = listOfNotNull(if (starred) "♥" else null,
                if (paired) context.getString(R.string.has_original) else null).joinToString(" ")
            val name = if (photo.isOriginal) context.getString(R.string.photo_original) else photo.styleName
            val description = listOfNotNull(name, if (starred) context.getString(R.string.album_favorites) else null,
                if (paired) context.getString(R.string.has_original) else null).joinToString(", ")
            cell.contentDescription = context.getString(R.string.gallery_item_description, description,
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.capturedAtMillis)))
            val checked = photo.uri in selectedUris
            cell.isSelected = checked
            cell.selectionMark.visibility = if (selecting) VISIBLE else GONE
            cell.selectionMark.text = if (checked) "✓" else ""
            cell.selectionMark.background = rounded(if (checked) ToviTheme.PRIMARY else 0xA60B0B0C.toInt(), dp(14).toFloat()).apply {
                setStroke(dp(1), if (checked) ToviTheme.PRIMARY else ToviTheme.TEXT)
            }
            val border = if (checked) rounded(Color.TRANSPARENT, dp(14).toFloat()).apply { setStroke(dp(2), ToviTheme.PRIMARY) } else null
            cell.foreground = RippleDrawable(ColorStateList.valueOf(0x35FFFFFF), border, rounded(Color.WHITE, dp(14).toFloat()))
            cell.setOnClickListener { if (selecting) toggleSelection(photo.uri) else photoSelectedListener?.invoke(photo) }
            cell.setOnLongClickListener { if (!selecting) { selecting = true; selectedUris.clear() }; toggleSelection(photo.uri); true }
            if (bitmap == null) requestThumbnail(photo)
        }
    }

    private inner class PhotoCell(context: Context) : FrameLayout(context) {
        val image = ImageView(context)
        val label = TextView(context)
        val badge = TextView(context)
        val selectionMark = TextView(context)
        val cameraIcon = context.getDrawable(R.drawable.ic_gallery_camera)?.mutate()?.apply {
            setBounds(0, 0, dp(14), dp(14))
        }
        init {
            id = R.id.gallery_item
            isClickable = true
            isFocusable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = if (selecting) android.widget.CheckBox::class.java.name else Button::class.java.name
                    info.isCheckable = selecting
                    info.isChecked = isSelected
                }
            }
            background = ToviTheme.card(context, 14)
            clipToOutline = true
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            image.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            label.apply {
                setTextColor(Color.WHITE)
                textSize = 11f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                includeFontPadding = false
                minimumHeight = dp(24)
                setPadding(dp(8), dp(5), dp(8), dp(5))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                // A compact dark badge stays readable without covering the photo edge to edge.
                background = rounded(0xEB0B0B0C.toInt(), dp(16).toFloat())
                setCompoundDrawables(cameraIcon, null, null, null)
                compoundDrawablePadding = dp(4)
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START).apply {
                marginStart = dp(6)
                bottomMargin = dp(6)
            })
            badge.apply {
                textSize = 10.5f
                setTextColor(ToviTheme.PRIMARY)
                background = rounded(0xDF0B0B0C.toInt(), dp(10).toFloat())
                setPadding(dp(6), dp(3), dp(6), dp(3))
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            addView(badge, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                marginStart = dp(6); topMargin = dp(6); marginEnd = dp(6)
            })
            selectionMark.apply {
                textSize = 16f; gravity = Gravity.CENTER; setTextColor(ToviTheme.SURFACE)
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                visibility = GONE
            }
            addView(selectionMark, LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END).apply {
                marginEnd = dp(6); topMargin = dp(6)
            })
            foreground = RippleDrawable(ColorStateList.valueOf(0x35FFFFFF), null, rounded(Color.WHITE, dp(14).toFloat()))
        }
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val size = MeasureSpec.getSize(widthMeasureSpec)
            label.maxWidth = (size - dp(12)).coerceAtLeast(0)
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxOf(dp(48), size), MeasureSpec.EXACTLY))
        }
    }

    private fun addHeader() {
        galleryHeader.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(4), dp(10), dp(4))
            minimumHeight = dp(56)
        }
        heading.apply {
            id = R.id.design_gallery_heading
            text = context.getString(R.string.gallery_title)
            textSize = 20f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(ToviTheme.TEXT)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }
        select.apply {
            id = R.id.design_gallery_select
            setText(R.string.design_gallery_select)
            textSize = 14f; setTextColor(ToviTheme.PRIMARY); gravity = Gravity.CENTER
            minimumHeight = dp(48); minimumWidth = dp(56)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = RippleDrawable(ColorStateList.valueOf(0x24FFC629), null, rounded(Color.WHITE, dp(24).toFloat()))
            isClickable = true; isFocusable = true; accessibilityDelegate = buttonDelegate()
            setOnClickListener { selecting = !selecting; if (!selecting) selectedUris.clear(); updateSelection(); adapter.notifyDataSetChanged() }
        }
        // Single-row compact top bar at standard font scale; wraps tabs cleanly at >=1.3x font scale.
        if (resources.configuration.fontScale >= 1.3f) {
            galleryHeader.addView(heading, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            galleryHeader.addView(select, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        } else {
            galleryHeader.addView(heading, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(10)
            })
            galleryHeader.addView(mediaTabRow, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            })
            galleryHeader.addView(select, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private fun addStatePanel() {
        statePanel.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(16), dp(32), dp(16))
        }
        stateText.apply {
            id = R.id.gallery_empty
            textSize = 16f; setTextColor(PageTopBar.ON_SURFACE_VARIANT); gravity = Gravity.CENTER
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        }
        retry.apply {
            id = R.id.gallery_state_action
            text = context.getString(R.string.gallery_retry)
            textSize = 14f; setTextColor(ACCENT); gravity = Gravity.CENTER
            minimumHeight = dp(48)
            includeFontPadding = false
            setPadding(dp(24), dp(12), dp(24), dp(12))
            background = ToviTheme.actionBackground(context); isClickable = true; isFocusable = true
            accessibilityDelegate = buttonDelegate()
            setOnClickListener { refresh() }
        }
        statePanel.addView(spinner, LinearLayout.LayoutParams(dp(36), dp(36)).apply { bottomMargin = dp(20) })
        statePanel.addView(stateText, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        statePanel.addView(retry, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(20) })
        stateContainer.apply {
            isFillViewport = true
            clipToPadding = false
            addView(statePanel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        content.addView(stateContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun showState(textRes: Int, loading: Boolean, canRetry: Boolean = false) {
        grid.visibility = GONE
        stateContainer.visibility = VISIBLE
        spinner.visibility = if (loading) VISIBLE else GONE
        val empty = textRes == R.string.gallery_empty
        retry.visibility = if (canRetry || empty) VISIBLE else GONE
        retry.setText(if (empty) R.string.gallery_first_photo else R.string.gallery_retry)
        retry.setOnClickListener { if (empty) { dismiss(); backListener?.invoke() } else refresh() }
        stateText.setText(textRes)
        updateSelection()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val available = (w - paddingLeft - paddingRight - dp(24)).coerceAtLeast(0)
        val count = if (w < dp(600)) (if (resources.configuration.fontScale >= 1.5f) 2 else 3)
            else (available / dp(112).coerceAtLeast(1)).coerceIn(3, 6)
        if (columns != count) { columns = count; rebuildRows() }
    }

    private fun rebuildRows() {
        val localDay = Calendar.getInstance()
        if (showingVideos) {
            val grouped = videoEntries.groupBy { entry ->
                if (entry.capturedAtMillis <= 0) 0L else localDay.apply {
                    timeInMillis = entry.capturedAtMillis
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            }
            rows = grouped.flatMap { (day, dayEntries) ->
                listOf<GalleryRow>(GalleryRow.Heading(day)) + dayEntries.chunked(columns).map { GalleryRow.Videos(it) }
            }
            adapter.notifyDataSetChanged()
            return
        }
        val oldRow = rows.getOrNull(grid.firstVisiblePosition)
        // If deletion removed the first cell, retain another surviving cell
        // from that visible row instead of losing the row's scroll anchor.
        val anchorUri = (oldRow as? GalleryRow.Photos)?.entries?.asSequence()?.map { it.photo.uri }
            ?.firstOrNull { candidate -> entries.any { it.photo.uri == candidate } }
        val anchorDay = (oldRow as? GalleryRow.Heading)?.day
        val anchorOffset = grid.getChildAt(0)?.top ?: 0
        val grouped = entries.groupBy { entry ->
            if (entry.capturedAtMillis <= 0) 0L else localDay.apply {
                timeInMillis = entry.capturedAtMillis
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }
        rows = grouped.flatMap { (day, dayEntries) ->
            listOf<GalleryRow>(GalleryRow.Heading(day)) + dayEntries.chunked(columns).map { GalleryRow.Photos(it) }
        }
        adapter.notifyDataSetChanged()
        val anchor = rows.indexOfFirst { row ->
            when (row) {
                is GalleryRow.Heading -> anchorDay != null && row.day == anchorDay
                is GalleryRow.Photos -> anchorUri != null && row.entries.any { it.photo.uri == anchorUri }
                is GalleryRow.Videos -> false
            }
        }
        if (anchor >= 0) grid.setSelectionFromTop(anchor, anchorOffset)
    }

    private fun bottomNavigation(): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(6))
        background = rounded(ToviTheme.SURFACE, dp(22).toFloat()).apply { setStroke(dp(1), ToviTheme.BORDER) }
        val tabs = listOf(
            Triple(R.id.gallery_tab_camera, R.string.gallery_camera, R.drawable.ic_gallery_camera),
            Triple(R.id.gallery_tab_gallery, R.string.gallery_title, R.drawable.ic_gallery_photos),
            Triple(R.id.gallery_tab_settings, R.string.gallery_settings, R.drawable.ic_gallery_settings),
        )
        tabs.forEachIndexed { index, (id, label, icon) ->
            addView(TextView(context).apply {
                this.id = id
                setText(label)
                textSize = 12f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(if (index == 1) ToviTheme.PRIMARY else ToviTheme.MUTED)
                val drawable = context.getDrawable(icon)?.mutate()?.apply {
                    setTint(if (index == 1) ToviTheme.PRIMARY else ToviTheme.MUTED)
                    setBounds(0, 0, dp(28), dp(28))
                }
                val dot = if (index == 1) GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(ToviTheme.PRIMARY); setBounds(0, 0, dp(5), dp(5))
                } else GradientDrawable().apply { setColor(Color.TRANSPARENT); setBounds(0, 0, dp(5), dp(5)) }
                setCompoundDrawables(null, drawable, null, dot)
                compoundDrawablePadding = dp(6)
                minimumHeight = dp(66)
                setPadding(dp(4), dp(2), dp(4), dp(2))
                maxLines = 2
                background = RippleDrawable(ColorStateList.valueOf(0x24FFC629), null, rounded(Color.WHITE, dp(16).toFloat()))
                isClickable = true; isFocusable = true
                accessibilityDelegate = buttonDelegate()
                if (index == 1) isSelected = true
                setOnClickListener {
                    when (index) {
                        0 -> { dismiss(); backListener?.invoke() }
                        2 -> settingsListener?.invoke()
                    }
                }
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun buildSelectionBar() {
        selectionBar.apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(12), dp(10))
            background = rounded(ToviTheme.SURFACE, dp(22).toFloat()).apply { setStroke(dp(1), ToviTheme.BORDER) }
            visibility = GONE
        }
        selectionCount.apply {
            textSize = 14f; setTextColor(ToviTheme.TEXT)
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        }
        selectionDelete.apply {
            setText(R.string.photo_delete)
            textSize = 14f; setTextColor(0xFFFF6B63.toInt()); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            minimumHeight = dp(48); minimumWidth = dp(76)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = RippleDrawable(
                ColorStateList.valueOf(0x28FF6B63),
                rounded(0x20FF6B63, dp(24).toFloat()).apply { setStroke(maxOf(1, dp(1)), 0x55FF6B63) },
                rounded(Color.WHITE, dp(24).toFloat()),
            )
            isClickable = true; isFocusable = true; accessibilityDelegate = buttonDelegate()
            setOnClickListener { if (selectedUris.isNotEmpty()) confirmBatchDelete() }
        }
        selectionShare.apply {
            id = R.id.design_gallery_share_selected
            setText(R.string.photo_share)
            textSize = 14f; setTextColor(ToviTheme.SURFACE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            minimumHeight = dp(48); minimumWidth = dp(86)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = ToviTheme.actionBackground(context, true)
            isClickable = true; isFocusable = true; accessibilityDelegate = buttonDelegate()
            setOnClickListener { shareSelection() }
        }
        selectionBar.addView(selectionCount, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        selectionBar.addView(selectionDelete, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        })
        selectionBar.addView(selectionShare, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        updateSelection()
    }

    private fun toggleSelection(uri: Uri) {
        if (!selectedUris.add(uri)) selectedUris.remove(uri)
        updateSelection()
        adapter.notifyDataSetChanged()
    }

    private fun updateSelection() {
        filters.visibility = if (selecting || showingVideos || (allEntries.isEmpty() && camera == null && !onlyFavorites)) GONE else VISIBLE
        select.visibility = VISIBLE
        select.setText(if (selecting) R.string.design_gallery_done else R.string.design_gallery_select)
        val hasItems = if (showingVideos) videoEntries.isNotEmpty() else entries.isNotEmpty()
        select.isEnabled = selecting || hasItems
        select.alpha = if (select.isEnabled) 1f else 0.4f
        if (::navigation.isInitialized) navigation.visibility = if (selecting) GONE else VISIBLE
        selectionBar.visibility = if (selecting) VISIBLE else GONE
        selectionCount.text = context.getString(R.string.design_gallery_selected_count, selectedUris.size)
        selectionDelete.isEnabled = selectedUris.isNotEmpty()
        selectionDelete.alpha = if (selectionDelete.isEnabled) 1f else 0.4f
        selectionShare.isEnabled = selectedUris.isNotEmpty()
        selectionShare.alpha = if (selectionShare.isEnabled) 1f else 0.4f
    }

    /** Shares only explicitly selected app-photo or 8mm video URIs with the system chooser. */
    private fun shareSelection() {
        if (showingVideos) {
            val chosenVideos = videoEntries.filter { it.uri in selectedUris }
            if (chosenVideos.isNotEmpty()) batchShareVideosListener?.invoke(chosenVideos)
            return
        }
        val chosen = entries.filter { it.photo.uri in selectedUris }.map { it.photo }
        if (chosen.isEmpty()) return
        try {
            // Reuse the existing saved-MediaStore-URI validation for every item.
            val validated = chosen.map(photoStore::createShareIntent)
            val send = if (chosen.size == 1) validated.first() else {
                val uris = ArrayList(chosen.map { it.uri })
                val clip = ClipData.newUri(context.contentResolver, context.getString(R.string.gallery_title), uris.first())
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "image/jpeg"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    clipData = clip
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            val chooser = Intent.createChooser(send, context.getString(R.string.photo_share_title)).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (_: Exception) {
            showMessage(context.getString(R.string.design_gallery_share_failed))
        }
    }

    private fun isolateAccessibility() {
        val container = parent as? ViewGroup ?: return
        for (index in 0 until container.childCount) {
            val sibling = container.getChildAt(index)
            if (sibling === this || sibling.visibility != VISIBLE) continue
            backgroundAccessibility.putIfAbsent(sibling, sibling.importantForAccessibility)
            sibling.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
    }
    private fun restoreBackgroundAccessibility() {
        backgroundAccessibility.forEach { (view, previous) -> view.importantForAccessibility = previous }
        backgroundAccessibility.clear()
    }
    private fun findAccessibilityFocus(view: View): View? {
        if (view.isAccessibilityFocused) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            findAccessibilityFocus(view.getChildAt(index))?.let { return it }
        }
        return null
    }
    private fun isTouchExplorationEnabled(): Boolean =
        (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled == true
    private fun buttonDelegate() = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info); info.className = Button::class.java.name
        }
    }
    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }
    private fun touchBackground() = RippleDrawable(ColorStateList.valueOf(0x30FFFFFF), rounded(0x14FFFFFF, dp(24).toFloat()),
        rounded(Color.WHITE, dp(24).toFloat()))
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    override fun onDetachedFromWindow() { release(); restoreBackgroundAccessibility(); super.onDetachedFromWindow() }

    companion object { private const val ACCENT = PageTopBar.PRIMARY }
}
