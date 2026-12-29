package com.baotube.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Ngăn kéo trượt từ cạnh trái, mở bằng nút nổi. Ba tab: Cài đặt, Đã lưu, Cá nhân.
 * Mọi dữ liệu chỉ lưu trên máy.
 */
@SuppressLint("ViewConstructor")
class SettingsPanel(
    private val activity: Activity,
    private val host: Host
) : FrameLayout(activity) {

    /** MainActivity cài đặt các hàm này để panel điều khiển WebView. */
    interface Host {
        fun onSettingChanged(key: String)
        fun goHome()
        fun reloadPage()
        fun openVideo(id: String)
        fun savedChanged()
        fun profileChanged()
    }

    private val orange = Color.parseColor("#0C9448")
    // Phải khai báo TRƯỚC khối init (init dựng hàng nút và dùng các biến này)
    private val glows = HashMap<ImageView, OrbitDrawable>()
    private var pendingPlayUntil = 0L
    private var shownPlaying: Boolean? = null
    private var playToken = 0
    private val red = Color.parseColor("#0C9448")
    private val dimWhite = Color.parseColor("#99FFFFFF")

    var isOpen = false
        private set

    private val scrim: View
    private val drawer: LinearLayout
    private val drawerWidth: Int

    private val pages = ArrayList<View>()
    private val tabViews = ArrayList<LinearLayout>()
    private var savedTitle: TextView? = null
    private var logoView: ImageView? = null

    private lateinit var headerAvatar: AvatarView
    private lateinit var headerName: TextView

    private lateinit var savedList: LinearLayout
    private lateinit var savedEmpty: View

    private lateinit var previewAvatar: AvatarView
    private lateinit var nickEdit: EditText
    private lateinit var urlEdit: EditText
    private val emojiButtons = ArrayList<TextView>()
    private val colorDots = ArrayList<View>()
    private var selEmoji = 0
    private var selColor = 0

    private var page = 0

    init {
        visibility = View.GONE
        drawerWidth = minOf(dp(340), (resources.displayMetrics.widthPixels * 0.88f).toInt())

        scrim = View(activity).apply {
            setBackgroundColor(Color.argb(153, 0, 0, 0))
            setOnClickListener { hide() }
        }
        addView(scrim, LayoutParams(MATCH, MATCH))

        drawer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true // chặn chạm xuyên xuống scrim
            background = AmbientDrawable(resources.displayMetrics.density, dp(24).toFloat())
            setPadding(dp(20), dp(18), dp(20), dp(14))
        }
        addView(drawer, LayoutParams(drawerWidth, MATCH))

        drawer.addView(buildHeader(), LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })

        val content = FrameLayout(activity)
        pages.add(buildSettingsPage())
        pages.add(buildSavedPage())
        pages.add(buildProfilePage())
        for (p in pages) content.addView(p, LayoutParams(MATCH, MATCH))
        drawer.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))

        buildTabs() // chỉ để giữ chỉ số trang; thanh tab (Cài đặt / Đã lưu / Cá nhân) không hiển thị nữa
        updateSavedCount()

        drawer.addView(buildQueueBar(), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })

        val footer = TextView(activity).apply {
            text = "Zalo : 0905.844.522"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        drawer.addView(footer, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })

        loadProfileIntoFields()
        refreshHeader()
        showPage(1)
    }

    // ------------------------------------------------------------------ mở / đóng

    // Làm nền động chuyển động: vẽ lại ~30 khung/giây, chỉ khi ngăn kéo đang mở
    private val ticker = object : Runnable {
        override fun run() {
            if (!isOpen) return
            drawer.invalidate()
            logoView?.invalidate()
            if (::btnPlay.isInitialized) {
                if (shownPlaying != isPlayingNow()) refreshQueueUi()
                for ((v, g) in glows) if (g.running()) v.invalidate()
            }
            drawer.postDelayed(this, 33)
        }
    }

    fun show() {
        if (isOpen) return
        isOpen = true
        visibility = View.VISIBLE
        drawer.removeCallbacks(ticker)
        drawer.post(ticker)
        if (page == 1) refreshSaved()
        // Mở lại ngăn kéo: các nút đang bật chạy lại hai tia
        if (::btnPlay.isInitialized) for ((v, g) in glows) if (v.tag == true) g.restart()
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(180).start()
        drawer.translationX = -drawerWidth.toFloat()
        drawer.animate().translationX(0f).setDuration(220).start()
    }

    fun hide() {
        if (!isOpen) return
        isOpen = false
        hideKeyboard()
        scrim.animate().alpha(0f).setDuration(160).start()
        drawer.animate().translationX(-drawerWidth.toFloat()).setDuration(200)
            .withEndAction { if (!isOpen) visibility = View.GONE }
            .start()
    }

    private fun showPage(i: Int) {
        page = i
        for (idx in pages.indices) {
            pages[idx].visibility = if (idx == i) View.VISIBLE else View.GONE
        }
        for (idx in tabViews.indices) {
            val t = tabViews[idx]
            val sel = idx == i
            t.background = if (sel) GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#330C9448"))
            } else null
            val c = if (sel) orange else dimWhite
            (t.getChildAt(0) as ImageView).setColorFilter(c)
            (t.getChildAt(1) as TextView).setTextColor(c)
        }
        if (i == 1) refreshSaved()
        if (i != 2) hideKeyboard()
    }

    // ------------------------------------------------------------------ đầu + tab

    private fun buildHeader(): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerAvatar = AvatarView(activity)
        headerAvatar.visibility = View.GONE // thay bằng logo BiEmTube
        row.addView(headerAvatar, LinearLayout.LayoutParams(dp(1), dp(1)))

        val logo = ImageView(activity).apply {
            setImageResource(R.drawable.ic_biem_icon)
            // Phóng to chữ B bên trong khung (ảnh gốc có nhiều viền xanh quanh chữ B)
            scaleType = ImageView.ScaleType.MATRIX
            addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
                val iv = v as ImageView
                val dr = iv.drawable ?: return@addOnLayoutChangeListener
                val w = (r - l).toFloat(); val h = (b - t).toFloat()
                if (w <= 0f || h <= 0f) return@addOnLayoutChangeListener
                val sc = Math.max(w / dr.intrinsicWidth, h / dr.intrinsicHeight) * 1.7f
                val m = android.graphics.Matrix()
                m.postScale(sc, sc)
                m.postTranslate((w - dr.intrinsicWidth * sc) / 2f, (h - dr.intrinsicHeight * sc) / 2f)
                iv.imageMatrix = m
            }
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(12).toFloat())
                }
            }
        }
        logo.foreground = OrbitDrawable(resources.displayMetrics.density, dp(12).toFloat(), 3f)
        logoView = logo
        row.addView(logo, LinearLayout.LayoutParams(dp(56), dp(56)))

        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val s = SpannableString("BiEmTube")
        s.setSpan(ForegroundColorSpan(Color.WHITE), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(ForegroundColorSpan(red), 4, 8, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val title = TextView(activity).apply {
            text = s
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        }
        headerName = TextView(activity).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
        }
        col.addView(title)
        col.addView(headerName)
        row.addView(col, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(12) })
        return row
    }

    private fun refreshHeader() {
        headerAvatar.set(PROFILE_EMOJIS[Prefs.avatarIdx], PROFILE_COLORS[Prefs.colorIdx], Prefs.avatarUrl)
        headerName.text = "NGHE VÀ HÁT VUI VẺ"
    }

    private fun buildTabs(): View {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(Color.parseColor("#22FFFFFF"))
            }
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val icons = intArrayOf(R.drawable.ic_gear, R.drawable.ic_bookmark, R.drawable.ic_person)
        val labels = intArrayOf(R.string.tab_settings, R.string.tab_saved, R.string.tab_profile)
        for (i in icons.indices) {
            val tab = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener { showPage(i) }
            }
            val iv = ImageView(activity).apply { setImageResource(icons[i]) }
            val tv = TextView(activity).apply {
                setText(labels[i])
                textSize = 11f
                gravity = Gravity.CENTER
            }
            tab.addView(iv, LinearLayout.LayoutParams(dp(22), dp(22)))
            tab.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP))
            tabViews.add(tab)
            bar.addView(tab, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        return bar
    }

    // ------------------------------------------------------------------ tab Cài đặt

    private fun buildSettingsPage(): View {
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addRow(list, R.string.set_block_ads, "blockAds", { Prefs.blockAds }) { Prefs.blockAds = it }
        addRow(list, R.string.set_bg_play, "backgroundPlay", { Prefs.backgroundPlay }) { Prefs.backgroundPlay = it }
        addRow(list, R.string.set_shorts, "showShorts", { Prefs.showShorts }) { Prefs.showShorts = it }
        addRow(list, R.string.set_comments, "showComments", { Prefs.showComments }) { Prefs.showComments = it }
        addRow(list, R.string.set_you_tab, "showYou", { Prefs.showYou }) { Prefs.showYou = it }
        addRow(list, R.string.set_list_layout, "listLayout", { Prefs.listLayout }) { Prefs.listLayout = it }

        val buttons = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(
            pill(activity.getString(R.string.btn_home), false) { hide(); host.goHome() },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(6) }
        )
        buttons.addView(
            pill(activity.getString(R.string.btn_reload), false) { hide(); host.reloadPage() },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(6) }
        )
        list.addView(buttons, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) })

        val privacyTitle = TextView(activity).apply {
            setText(R.string.privacy_title)
            setTextColor(orange)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        }
        list.addView(privacyTitle, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) })

        val privacy = TextView(activity).apply {
            setText(R.string.privacy_note)
            setTextColor(Color.parseColor("#99FFFFFF"))
            textSize = 11.5f
        }
        list.addView(privacy, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })

        return ScrollView(activity).apply { addView(list) }
    }

    private fun addRow(
        parent: LinearLayout,
        label: Int,
        key: String,
        get: () -> Boolean,
        set: (Boolean) -> Unit
    ) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(14))
        }
        val tv = TextView(activity).apply {
            setText(label)
            setTextColor(Color.WHITE)
            textSize = 16f
        }
        row.addView(tv, LinearLayout.LayoutParams(0, WRAP, 1f))

        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val sw = Switch(activity).apply {
            isChecked = get()
            thumbTintList = ColorStateList(states, intArrayOf(orange, Color.parseColor("#BBBBBB")))
            trackTintList = ColorStateList(states, intArrayOf(Color.parseColor("#660C9448"), Color.parseColor("#44FFFFFF")))
            setOnCheckedChangeListener { _, checked ->
                set(checked)
                host.onSettingChanged(key)
            }
        }
        row.addView(sw)
        parent.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))

        val line = View(activity).apply { setBackgroundColor(Color.parseColor("#26FFFFFF")) }
        parent.addView(line, LinearLayout.LayoutParams(MATCH, 1))
    }

    // ------------------------------------------------------------------ tab Đã lưu

    private fun buildSavedPage(): View {
        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        savedTitle = TextView(activity).apply {
            text = activity.getString(R.string.tab_saved)
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.END
        }
        col.addView(savedTitle, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })

        col.addView(
            pill(activity.getString(R.string.saved_add_current), true) { saveCurrent() },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) }
        )

        savedEmpty = buildEmptyState()
        col.addView(savedEmpty, LinearLayout.LayoutParams(MATCH, WRAP))

        savedList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(activity).apply { addView(savedList) }
        col.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return col
    }

    private fun buildEmptyState(): View {
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(24), 0, dp(12))
        }
        val icon = ImageView(activity).apply {
            setImageResource(R.drawable.ic_bookmark)
            setColorFilter(orange)
        }
        box.addView(icon, LinearLayout.LayoutParams(dp(44), dp(44)))

        val title = TextView(activity).apply {
            setText(R.string.saved_empty_title)
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        box.addView(title, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10); bottomMargin = dp(12) })
        box.addView(step("1", R.string.saved_step1))
        box.addView(step("2", R.string.saved_step2))
        return box
    }

    private fun step(n: String, textRes: Int): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val badge = TextView(activity).apply {
            text = n
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(orange)
            }
        }
        row.addView(badge, LinearLayout.LayoutParams(dp(22), dp(22)))
        val tv = TextView(activity).apply {
            setText(textRes)
            setTextColor(Color.parseColor("#CCFFFFFF"))
            textSize = 14f
        }
        row.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(10) })
        return row
    }

    /** Ghi số video đã lưu ngay trên tab "Đã lưu". */
    fun updateSavedCount(n: Int = SavedStore.list().size) {
        val base = activity.getString(R.string.tab_saved)
        if (n > 0) {
            val num = n.toString()
            val full = "$base ($num)"
            val sp = SpannableString(full)
            val start = full.length - 1 - num.length
            sp.setSpan(ForegroundColorSpan(Color.parseColor("#FF6D00")), start, start + num.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            savedTitle?.text = sp
        } else {
            savedTitle?.text = base
        }
    }

    /** Dựng lại danh sách video đã lưu. */
    fun refreshSaved() {
        val items = SavedStore.list()
        updateSavedCount(items.size)
        if (::btnPlay.isInitialized) refreshQueueUi()
        savedList.removeAllViews()
        savedEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        for (item in items) savedList.addView(savedRow(item), LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun savedRow(item: SavedStore.Item): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            setOnClickListener {
                hide()
                if (SavedQueue.active) SavedQueue.jumpTo(item.id) else host.openVideo(item.id)
            }
            if (item.id == Media.videoId) {
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.parseColor("#260C9448"))
                }
                setPadding(dp(4), dp(6), dp(0), dp(6))
            }
        }
        val thumb = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#22FFFFFF"))
            }
            clipToOutline = true
        }
        ThumbLoader.load("https://i.ytimg.com/vi/${item.id}/mqdefault.jpg", thumb)
        row.addView(thumb, LinearLayout.LayoutParams(dp(96), dp(54)))

        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(activity).apply {
            text = item.title.ifEmpty { "Video " + item.id }
            setTextColor(Color.WHITE)
            textSize = 13.5f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        col.addView(title)
        if (item.channel.isNotEmpty()) {
            val ch = TextView(activity).apply {
                text = item.channel
                setTextColor(dimWhite)
                textSize = 11.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            col.addView(ch)
        }
        row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(10); rightMargin = dp(4) })

        val del = ImageView(activity).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(dimWhite)
            setPadding(dp(7), dp(7), dp(7), dp(7))
            setOnClickListener {
                SavedStore.remove(item.id)
                refreshSaved()
                host.savedChanged()
            }
        }
        row.addView(del, LinearLayout.LayoutParams(dp(34), dp(34)))
        return row
    }

    private fun saveCurrent() {
        val id = Media.videoId
        if (id.isEmpty()) {
            toast(R.string.saved_none_playing)
            return
        }
        if (SavedStore.isSaved(id)) {
            toast(R.string.saved_already)
            return
        }
        SavedStore.add(SavedStore.Item(id, Media.title, Media.artist))
        refreshSaved()
        host.savedChanged()
        toast(R.string.saved_added)
    }

    // ------------------------------------------------------------------ tab Cá nhân

    private fun buildProfilePage(): View {
        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        previewAvatar = AvatarView(activity)
        col.addView(
            previewAvatar,
            LinearLayout.LayoutParams(dp(64), dp(64)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(4)
            }
        )

        col.addView(label(R.string.profile_nickname))
        nickEdit = edit(R.string.profile_nickname_hint, InputType.TYPE_CLASS_TEXT)
        col.addView(nickEdit, LinearLayout.LayoutParams(MATCH, WRAP))

        col.addView(label(R.string.profile_avatar))
        val emojiRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in PROFILE_EMOJIS.indices) {
            val tv = TextView(activity).apply {
                text = PROFILE_EMOJIS[i]
                textSize = 22f
                gravity = Gravity.CENTER
                setOnClickListener {
                    selEmoji = i
                    updateSelection()
                }
            }
            emojiButtons.add(tv)
            emojiRow.addView(tv, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(6) })
        }
        col.addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(emojiRow)
        })

        col.addView(label(R.string.profile_color))
        val colorRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in PROFILE_COLORS.indices) {
            val dot = View(activity).apply {
                setOnClickListener {
                    selColor = i
                    updateSelection()
                }
            }
            colorDots.add(dot)
            colorRow.addView(dot, LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(10) })
        }
        col.addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(colorRow)
        })

        col.addView(label(R.string.profile_image_link))
        urlEdit = edit(R.string.profile_image_hint, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        col.addView(urlEdit, LinearLayout.LayoutParams(MATCH, WRAP))

        val buttons = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(
            pill(activity.getString(R.string.btn_cancel), false) {
                loadProfileIntoFields()
                hideKeyboard()
            },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(6) }
        )
        buttons.addView(
            pill(activity.getString(R.string.btn_save), true) { saveProfile() },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(6) }
        )
        col.addView(buttons, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) })

        val note = TextView(activity).apply {
            setText(R.string.profile_note)
            setTextColor(Color.parseColor("#80FFFFFF"))
            textSize = 11.5f
        }
        col.addView(note, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { updatePreview() }
        }
        urlEdit.addTextChangedListener(watcher)

        return ScrollView(activity).apply { addView(col) }
    }

    private fun loadProfileIntoFields() {
        nickEdit.setText(Prefs.nickname)
        urlEdit.setText(Prefs.avatarUrl)
        selEmoji = Prefs.avatarIdx
        selColor = Prefs.colorIdx
        updateSelection()
    }

    private fun saveProfile() {
        val url = urlEdit.text.toString().trim()
        Prefs.nickname = nickEdit.text.toString().trim()
        Prefs.avatarIdx = selEmoji
        Prefs.colorIdx = selColor
        Prefs.avatarUrl = if (url.startsWith("https://")) url else ""
        hideKeyboard()
        refreshHeader()
        host.profileChanged()
        toast(if (url.isNotEmpty() && !url.startsWith("https://")) R.string.profile_url_https else R.string.profile_saved)
    }

    private fun updateSelection() {
        for (i in emojiButtons.indices) {
            emojiButtons[i].background = if (i == selEmoji) ring(Color.TRANSPARENT) else null
        }
        for (i in colorDots.indices) {
            colorDots[i].background = if (i == selColor) ring(PROFILE_COLORS[i]) else dot(PROFILE_COLORS[i])
        }
        updatePreview()
    }

    private fun updatePreview() {
        previewAvatar.set(PROFILE_EMOJIS[selEmoji], PROFILE_COLORS[selColor], urlEdit.text.toString().trim())
    }

    private fun dot(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    /** Vòng cam bao quanh mục đang chọn. */
    private fun ring(fill: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
        setStroke(dp(3), Color.WHITE)
    }

    // ------------------------------------------------------------------ tiện ích

    private fun label(res: Int): TextView = TextView(activity).apply {
        setText(res)
        setTextColor(Color.parseColor("#B3FFFFFF"))
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(12), 0, dp(6))
    }

    private fun edit(hintRes: Int, type: Int): EditText = EditText(activity).apply {
        setHint(hintRes)
        setTextColor(Color.WHITE)
        setHintTextColor(Color.parseColor("#66FFFFFF"))
        textSize = 15f
        inputType = type
        setSingleLine(true)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(Color.parseColor("#22FFFFFF"))
            setStroke(dp(1), Color.parseColor("#33FFFFFF"))
        }
    }

    // ------------------------------------------------ Hàng nút phát danh sách Đã lưu

    private lateinit var btnShuffle: ImageView
    private lateinit var btnPlay: ImageView
    private lateinit var btnRepeat: ImageView

    private fun buildQueueBar(): View {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun btn(res: Int): ImageView = ImageView(activity).apply {
            setImageResource(res)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isClickable = true
        }
        btnShuffle = btn(R.drawable.ic_q_shuffle)
        btnPlay = btn(R.drawable.ic_q_play)
        btnRepeat = btn(R.drawable.ic_q_repeat)

        btnShuffle.setOnClickListener {
            SavedQueue.setShuffle(!Prefs.queueShuffle())
            refreshQueueUi()
        }
        btnRepeat.setOnClickListener {
            Prefs.queueRepeat = !Prefs.queueRepeat
            refreshQueueUi()
        }
        btnPlay.setOnClickListener {
            if (isPlayingNow()) {
                playToken++                       // huỷ mọi lần "thử phát lại" đang chờ
                pendingPlayUntil = 0L
                Media.send("pause")
            } else {
                if (SavedQueue.active) {
                    Media.send("play")
                } else if (!SavedQueue.start(Prefs.queueShuffle())) {
                    Toast.makeText(activity, "Chưa có bài nào được lưu", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                pendingPlayUntil = android.os.SystemClock.uptimeMillis() + 7000
                ensurePlaying()
            }
            refreshQueueUi()
        }
        // Mỗi nút 52dp, chia đều 3 phần, căn giữa
        for (v in listOf(btnShuffle, btnPlay, btnRepeat)) {
            val cell = FrameLayout(activity)
            cell.addView(v, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER))
            bar.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        refreshQueueUi()
        return bar
    }

    /**
     * Sau khi bấm Play: nếu sau ~1,3 giây nhạc vẫn chưa chạy (hoặc vừa chạy đã bị dừng) thì gửi lệnh phát lại,
     * tối đa 4 lần, dừng ngay nếu bạn bấm Pause.
     */
    private fun ensurePlaying() {
        val token = ++playToken
        for (i in 1..4) {
            drawer.postDelayed({
                if (token == playToken && !Media.playing) Media.send("play")
            }, 1300L * i)
        }
    }

    private fun isPlayingNow(): Boolean =
        Media.playing || android.os.SystemClock.uptimeMillis() < pendingPlayUntil


    private fun styleBtn(c: ImageView, selected: Boolean) {
        val g = glows.getOrPut(c) {
            OrbitDrawable(resources.displayMetrics.density, dp(18).toFloat(), 1.3f, true).also { c.foreground = it }
        }
        val was = c.tag == true
        c.tag = selected
        if (selected && !was) g.restart()
        c.background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), orange)
            setColor(if (selected) orange else Color.parseColor("#140C9448"))
        }
    }

    private fun refreshQueueUi() {
        val playing = isPlayingNow()
        shownPlaying = playing
        btnPlay.setImageResource(if (playing) R.drawable.ic_q_pause else R.drawable.ic_q_play)
        styleBtn(btnPlay, playing)
        styleBtn(btnShuffle, Prefs.queueShuffle())
        styleBtn(btnRepeat, Prefs.queueRepeat)
    }

    private fun pill(label: String, solid: Boolean, onClick: () -> Unit): TextView = TextView(activity).apply {
        text = label
        setTextColor(if (solid) Color.WHITE else orange)
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(10), dp(8), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            if (solid) {
                setColor(orange)
            } else {
                setStroke(dp(1), orange)
                setColor(Color.parseColor("#140C9448"))
            }
        }
        setOnClickListener { onClick() }
    }

    private fun toast(res: Int) {
        Toast.makeText(activity, res, Toast.LENGTH_SHORT).show()
    }

    private fun hideKeyboard() {
        val imm = activity.getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(windowToken, 0)
        nickEdit.clearFocus()
        urlEdit.clearFocus()
    }

    @Suppress("DEPRECATION")
    private fun versionName(): String = try {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }
}
