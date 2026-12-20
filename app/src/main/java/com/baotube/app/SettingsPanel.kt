package com.baotube.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Ngăn kéo cài đặt trượt từ cạnh trái, mở bằng nút nổi. */
@SuppressLint("ViewConstructor")
class SettingsPanel(
    private val activity: Activity,
    private val onChange: (String) -> Unit,
    private val onHome: () -> Unit,
    private val onReload: () -> Unit
) : FrameLayout(activity) {

    private val orange = Color.parseColor("#FF8A00")
    private val red = Color.parseColor("#FF3D2E")

    var isOpen = false
        private set

    private val scrim: View
    private val drawer: LinearLayout
    private val drawerWidth: Int

    init {
        visibility = GONE
        drawerWidth = minOf(dp(340), (resources.displayMetrics.widthPixels * 0.86f).toInt())

        scrim = View(activity).apply {
            setBackgroundColor(Color.argb(153, 0, 0, 0))
            setOnClickListener { hide() }
        }
        addView(scrim, LayoutParams(MATCH, MATCH))

        drawer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true // chặn chạm xuyên xuống scrim
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#1D1238"), Color.parseColor("#0E0E18"))
            ).apply {
                val r = dp(24).toFloat()
                cornerRadii = floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            }
            setPadding(dp(20), dp(20), dp(20), dp(16))
        }
        addView(drawer, LayoutParams(drawerWidth, MATCH))

        drawer.addView(buildTitle(), LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })

        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addRow(list, R.string.set_block_ads, "blockAds", { Prefs.blockAds }) { Prefs.blockAds = it }
        addRow(list, R.string.set_bg_play, "backgroundPlay", { Prefs.backgroundPlay }) { Prefs.backgroundPlay = it }
        addRow(list, R.string.set_shorts, "showShorts", { Prefs.showShorts }) { Prefs.showShorts = it }
        addRow(list, R.string.set_comments, "showComments", { Prefs.showComments }) { Prefs.showComments = it }
        addRow(list, R.string.set_you_tab, "showYou", { Prefs.showYou }) { Prefs.showYou = it }
        addRow(list, R.string.set_list_layout, "listLayout", { Prefs.listLayout }) { Prefs.listLayout = it }

        val scroll = ScrollView(activity).apply { addView(list) }
        drawer.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pill(activity.getString(R.string.btn_home)) { hide(); onHome() },
                LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(6) })
            addView(pill(activity.getString(R.string.btn_reload)) { hide(); onReload() },
                LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(6) })
        }
        drawer.addView(buttons, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })

        val privacyTitle = TextView(activity).apply {
            setText(R.string.privacy_title)
            setTextColor(orange)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        }
        drawer.addView(privacyTitle, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) })

        val privacy = TextView(activity).apply {
            setText(R.string.privacy_note)
            setTextColor(Color.parseColor("#99FFFFFF"))
            textSize = 11.5f
        }
        drawer.addView(privacy, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })

        val footer = TextView(activity).apply {
            text = "BaoTube · v" + versionName()
            setTextColor(Color.parseColor("#66FFFFFF"))
            textSize = 11f
            gravity = Gravity.CENTER
        }
        drawer.addView(footer, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
    }

    fun show() {
        if (isOpen) return
        isOpen = true
        visibility = VISIBLE
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(180).start()
        drawer.translationX = -drawerWidth.toFloat()
        drawer.animate().translationX(0f).setDuration(220).start()
    }

    fun hide() {
        if (!isOpen) return
        isOpen = false
        scrim.animate().alpha(0f).setDuration(160).start()
        drawer.animate().translationX(-drawerWidth.toFloat()).setDuration(200)
            .withEndAction { if (!isOpen) visibility = GONE }
            .start()
    }

    private fun buildTitle(): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val icon = ImageView(activity).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(orange)
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(28), dp(28)))

        val s = SpannableString("BaoTube")
        s.setSpan(ForegroundColorSpan(Color.WHITE), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(ForegroundColorSpan(red), 3, 7, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val name = TextView(activity).apply {
            text = s
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
        }
        row.addView(name, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(6) })
        return row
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
            trackTintList = ColorStateList(states, intArrayOf(Color.parseColor("#66FF8A00"), Color.parseColor("#44FFFFFF")))
            setOnCheckedChangeListener { _, checked ->
                set(checked)
                onChange(key)
            }
        }
        row.addView(sw)
        parent.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))

        val line = View(activity).apply { setBackgroundColor(Color.parseColor("#26FFFFFF")) }
        parent.addView(line, LinearLayout.LayoutParams(MATCH, 1))
    }

    private fun pill(label: String, onClick: () -> Unit): TextView = TextView(activity).apply {
        text = label
        setTextColor(orange)
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(10), dp(8), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), orange)
            setColor(Color.parseColor("#14FF8A00"))
        }
        setOnClickListener { onClick() }
    }

    @Suppress("DEPRECATION")
    private fun versionName(): String = try {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }
}
