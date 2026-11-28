package com.nodata.app

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.PorterDuff
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/** Shell: "NoData" top bar, five tabs at the bottom, content area in the middle. */
class MainActivity : Activity(), Lan.Listener {
    lateinit var content: FrameLayout
    lateinit var discovery: Discovery
    private val tabs = listOf(
        Triple("tab_home", R.drawable.ic_home, HomeTab),
        Triple("tab_games", R.drawable.ic_games, GamesTab),
        Triple("tab_rooms", R.drawable.ic_rooms, RoomsTab),
        Triple("tab_people", R.drawable.ic_people, PeopleTab),
        Triple("tab_settings", R.drawable.ic_settings, SettingsTab)
    )
    private val tabViews = ArrayList<LinearLayout>()
    var current = 0
    var foreground = false

    override fun attachBaseContext(base: Context) {
        Prefs.init(base)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(Locale(Prefs.lang))
        cfg.setLayoutDirection(Locale(Prefs.lang))
        super.attachBaseContext(base.createConfigurationContext(cfg))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppDict.init(this)
        GameStore.installBundled(this)
        discovery = Discovery(this)
        discovery.onChange = { if (current == 2) show(2) }
        current = savedInstanceState?.getInt("tab", 0) ?: 0

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Colors.BG) }
        val top = TextView(this).apply {
            text = "NoData"
            setTextColor(Colors.ACCENT)
            textSize = 22f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            letterSpacing = 0.05f
            setBackgroundColor(Colors.BAR)
            setPadding(0, dp(14), 0, dp(14))
        }
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Colors.BAR) }
        tabs.forEachIndexed { i, t ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { show(i) }
                addView(ImageView(context).apply { setImageResource(t.second); layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)) })
                addView(TextView(context).apply { text = AppDict.t(t.first); textSize = 11f; gravity = Gravity.CENTER; maxLines = 1 })
            }
            tabViews.add(item)
            nav.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(nav, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        show(current)
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putInt("tab", current) }

    override fun onStart() {
        super.onStart(); foreground = true
        Lan.addListener(this)
        discovery.startDiscovery()
        show(current)
    }

    override fun onStop() {
        foreground = false
        Lan.removeListener(this)
        discovery.stopDiscovery()
        super.onStop()
    }

    override fun onDestroy() { discovery.unregister(); super.onDestroy() }

    fun show(i: Int) {
        current = i
        tabViews.forEachIndexed { n, v ->
            val c = if (n == i) Colors.ACCENT else Colors.MUTED
            (v.getChildAt(0) as ImageView).setColorFilter(c, PorterDuff.Mode.SRC_IN)
            (v.getChildAt(1) as TextView).setTextColor(c)
        }
        val body = tabs[i].third.build(this)
        val sv = ScrollView(this).apply {
            isFillViewport = true
            addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        content.removeAllViews()
        content.addView(sv)
    }

    // ---- LAN events ----
    var notice: String? = null

    override fun onPlayers() { if (current == 2 || current == 3) show(current) }
    override fun onGameStart(gameId: String) {
        if (foreground) GameActivity.launch(this, gameId, "lan")
    }
    override fun onClosed(reason: String) {
        discovery.unregister()
        notice = AppDict.t(reason)
        if (current == 2) show(2)
    }
}
