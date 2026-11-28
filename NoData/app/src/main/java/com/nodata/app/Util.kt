package com.nodata.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID

val uiHandler = Handler(Looper.getMainLooper())

object Colors {
    const val BG = 0xFF0E1726.toInt()
    const val BAR = 0xFF0A111D.toInt()
    const val CARD = 0xFF172338.toInt()
    const val ACCENT = 0xFFF5B83D.toInt()
    const val TEAL = 0xFF2DD4BF.toInt()
    const val TEXT = 0xFFE8EEF8.toInt()
    const val MUTED = 0xFF8FA3C0.toInt()
    const val DANGER = 0xFFFB7185.toInt()
}

/** Small persistent store: player profile, language, people seen on the LAN. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        if (!::sp.isInitialized) sp = c.applicationContext.getSharedPreferences("nodata", Context.MODE_PRIVATE)
    }

    var lang: String
        get() = sp.getString("lang", "ar") ?: "ar"
        set(v) { sp.edit().putString("lang", v).apply() }

    val id: String
        get() {
            var v = sp.getString("id", null)
            if (v == null) { v = UUID.randomUUID().toString(); sp.edit().putString("id", v).apply() }
            return v
        }

    var name: String
        get() {
            var v = sp.getString("name", null)
            if (v == null) { v = "Player" + (1000..9999).random(); sp.edit().putString("name", v).apply() }
            return v
        }
        set(v) { sp.edit().putString("name", v.trim().take(20).ifEmpty { "Player" }).apply() }

    fun people(): JSONObject = try { JSONObject(sp.getString("people", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    fun seen(id: String, name: String) {
        if (id == this.id) return
        val p = people()
        p.put(id, JSONObject().put("name", name).put("seen", System.currentTimeMillis()))
        sp.edit().putString("people", p.toString()).apply()
    }

    fun clearPeople() { sp.edit().remove("people").apply() }
}

/** Dictionary: {"en": {...}, "ar": {...}}. Used by the app and by every game package. */
class Dict(private val data: JSONObject) {
    fun has(key: String, lang: String = Prefs.lang): Boolean =
        !data.optJSONObject(lang)?.optString(key, "").isNullOrEmpty()

    fun t(key: String, lang: String = Prefs.lang): String {
        val a = data.optJSONObject(lang)?.optString(key, "") ?: ""
        if (a.isNotEmpty()) return a
        val b = data.optJSONObject("en")?.optString(key, "") ?: ""
        return if (b.isNotEmpty()) b else key
    }
}

object AppDict {
    private var d: Dict = Dict(JSONObject())
    fun init(c: Context) {
        d = try {
            Dict(JSONObject(c.assets.open("app/dictionary.json").bufferedReader().use { it.readText() }))
        } catch (e: Exception) { Dict(JSONObject()) }
    }
    fun t(key: String): String = d.t(key)
    fun t(key: String, vararg args: Any): String = String.format(d.t(key), *args)
    fun dict(): Dict = d
}

fun localIps(): List<String> = try {
    NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .mapNotNull { it.hostAddress }
} catch (e: Exception) { emptyList() }

// ---- tiny programmatic UI helpers (no XML layouts, no libraries) ----

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.label(s: String, sp: Float = 15f, color: Int = Colors.TEXT, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }

fun Context.roundBg(color: Int, radiusDp: Int = 14): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = dp(radiusDp).toFloat() }

fun Context.button(s: String, primary: Boolean = true, onClick: () -> Unit): Button =
    Button(this).apply {
        text = s
        isAllCaps = false
        setTextColor(if (primary) Color.BLACK else Colors.TEXT)
        background = roundBg(if (primary) Colors.ACCENT else 0xFF24344F.toInt(), 12)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        setOnClickListener { onClick() }
    }

fun Context.card(vararg children: View): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundBg(Colors.CARD)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(0, 0, 0, dp(12)) }
        children.forEach { addView(it) }
    }

fun Context.input(hintText: String, value: String = ""): EditText =
    EditText(this).apply {
        hint = hintText
        setText(value)
        setTextColor(Colors.TEXT)
        setHintTextColor(Colors.MUTED)
        setSingleLine(true)
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        background = roundBg(0xFF0E1726.toInt(), 10)
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

fun Context.spacer(h: Int): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }

fun Context.row(vararg children: View): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        children.forEach { addView(it) }
    }
