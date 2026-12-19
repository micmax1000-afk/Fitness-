package com.micmax.cibo

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Token di design (1.9.0): un solo linguaggio visivo in tutta l'app.
 * Scala testi 12/14/16/20/28, raggi 16 per le schede e 999 per le pillole,
 * blu primario ovunque (colori semantici in values/colors.xml), verde solo per successi.
 */
object Design {
    const val TEXT_CAPTION = 12f
    const val TEXT_BODY = 14f
    const val TEXT_TITLE = 16f
    const val TEXT_HEADING = 20f
    const val TEXT_HERO = 28f
    const val RADIUS_CARD = 16
    const val RADIUS_PILL = 999
    const val PAD_SCREEN = 12
    const val PAD_CARD = 16
    const val TOUCH_MIN = 48   // dp: target tattile minimo
    // 1.12.0: misure uniche per pulsanti e spaziature in tutta l'app
    const val BUTTON_H = 56        // pulsante principale
    const val BUTTON_H_BIG = 64    // azione più importante della schermata (INIZIA ALLENAMENTO)
    const val BUTTON_H_SECONDARY = 50
    const val SPACE_S = 8
    const val SPACE_M = 12
    const val SPACE_L = 16
    const val SPACE_XL = 24
    const val TEXT_COUNTER = 72f   // contatori allenamento/Tabata
    const val RADIUS_DIALOG = 20
}

/** Small helpers: the whole screen is built in code, with the colours of the theme. */
fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
fun Context.col(id: Int) = ContextCompat.getColor(this, id)

fun Context.roundBg(color: Int, radiusDp: Int = Design.RADIUS_CARD, stroke: Int? = null) = GradientDrawable().apply {
    cornerRadius = dp(radiusDp).toFloat(); setColor(color); if (stroke != null) setStroke(dp(1), stroke)
}

/** Sfondo sfumato da sinistra a destra (pulsante primario blu). */
fun Context.gradBg(from: Int, to: Int, radiusDp: Int = Design.RADIUS_CARD) =
    GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(from, to)).apply { cornerRadius = dp(radiusDp).toFloat() }

/** Sfondo del pulsante primario: sfumatura blu dei token, uguale in chiaro e scuro. */
fun Context.primaryBg(radiusDp: Int = Design.RADIUS_CARD): Drawable =
    gradBg(col(R.color.primary_dark), col(R.color.primary_darker), radiusDp)

/**
 * Feedback visibile di pressione: ripple sopra lo sfondo già impostato, ritagliato con lo stesso raggio.
 * Da chiamare dopo aver impostato background (il ripple va in foreground, minSdk 26 lo supporta).
 */
fun View.pressable(radiusDp: Int = Design.RADIUS_CARD) {
    val rippleColor = (context.col(R.color.primary) and 0x00FFFFFF) or 0x33000000
    foreground = RippleDrawable(ColorStateList.valueOf(rippleColor), null, context.roundBg(0xFFFFFFFF.toInt(), radiusDp))
    isClickable = true; isFocusable = true
}

/** Titolo di sezione: stesso linguaggio in tutte le aree (16sp grassetto, come la home Fitness). */
fun Context.sectionLabel(parent: LinearLayout, text: String) {
    parent.addView(TextView(this).apply {
        this.text = text; textSize = Design.TEXT_TITLE; letterSpacing = 0.02f; setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(col(R.color.text)); setPadding(dp(2), dp(18), dp(2), dp(8))
    })
}

fun Context.hintLabel(parent: LinearLayout, text: String) {
    parent.addView(TextView(this).apply { this.text = text; textSize = Design.TEXT_BODY; setTextColor(col(R.color.muted)); setPadding(dp(6), dp(4), dp(6), dp(8)) })
}

/** A white card row: round icon, title, small line, tap. [onMenu] aggiunge il pulsante ⋯ visibile (1.10.0): le azioni non stanno più solo nella pressione lunga. */
fun Context.listRow(parent: LinearLayout, icon: String, title: String, sub: String?, onLong: (() -> Unit)? = null, onRemove: (() -> Unit)? = null, onMenu: (() -> Unit)? = null, onClick: () -> Unit): View {
    val r = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke)); setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        minimumHeight = dp(Design.TOUCH_MIN)
        contentDescription = if (sub.isNullOrBlank()) title else "$title. $sub"
        pressable(); setOnClickListener { onClick() }
        if (onLong != null) setOnLongClickListener { onLong(); true }
    }
    // l'icona c'è sempre come primo elemento (alcune schermate la nascondono); se manca resta invisibile
    r.addView(iconBox(icon.ifBlank { " " }, 42).apply {
        (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(12)
        if (icon.isBlank()) visibility = View.GONE
    })
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
    col.addView(TextView(this).apply { text = title; textSize = Design.TEXT_TITLE; setTextColor(col(R.color.text)); setTypeface(typeface, android.graphics.Typeface.BOLD); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
    if (!sub.isNullOrBlank()) col.addView(TextView(this).apply { text = sub; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)) })
    r.addView(col)
    if (onMenu != null) r.addView(TextView(this).apply {
        text = "⋯"; textSize = Design.TEXT_HEADING; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)); contentDescription = "Altre azioni: $title"
        pressable(Design.RADIUS_PILL); setOnClickListener { onMenu() }
    }, LinearLayout.LayoutParams(dp(Design.TOUCH_MIN), dp(Design.TOUCH_MIN)))
    if (onRemove != null) r.addView(TextView(this).apply {
        text = "✕"; textSize = Design.TEXT_TITLE; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)); contentDescription = "Togli: $title"
        pressable(Design.RADIUS_PILL); setOnClickListener { onRemove() }
    }, LinearLayout.LayoutParams(dp(Design.TOUCH_MIN), dp(Design.TOUCH_MIN)))
    parent.addView(r)
    return r
}

/** The big square buttons (icona sopra, etichetta sotto). */
fun Context.bigButton(emoji: String, label: String, primary: Boolean, onClick: () -> Unit): View = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
    background = if (primary) primaryBg() else roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke))
    setPadding(dp(8), dp(16), dp(8), dp(16)); minimumHeight = dp(Design.TOUCH_MIN); contentDescription = label
    pressable(); setOnClickListener { onClick() }
    addView(iconBox(emoji, 44, onAccent = primary).apply { (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL })
    addView(TextView(this@bigButton).apply {
        text = label; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(if (primary) col(R.color.onprimary) else col(R.color.text))
    })
}

/** A row of rounded chips that scrolls sideways. */
fun Context.chipBar(chips: List<Pair<String, () -> Unit>>): View {
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(6), dp(8), dp(6)) }
    chips.forEach { (t, f) ->
        row.addView(TextView(this).apply {
            text = t; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.text)); setPadding(dp(14), dp(12), dp(14), dp(12))
            background = roundBg(col(R.color.card), Design.RADIUS_PILL, col(R.color.stroke))
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
            minimumHeight = dp(Design.TOUCH_MIN); contentDescription = t
            pressable(Design.RADIUS_PILL); setOnClickListener { f() }
        })
    }
    return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
}

/** Pulsante principale: blu primario ovunque (il verde resta ai successi). */
fun Context.primaryButton(text: String, onClick: () -> Unit) = TextView(this).apply {
    this.text = text; textSize = Design.TEXT_TITLE; gravity = Gravity.CENTER; setTextColor(col(R.color.onprimary)); setTypeface(typeface, android.graphics.Typeface.BOLD)
    background = primaryBg(); setPadding(dp(12), dp(14), dp(12), dp(14))
    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
    minimumHeight = dp(Design.BUTTON_H); contentDescription = text
    pressable(); setOnClickListener { onClick() }
}

object Calc {
    /** «1,5» o «1.5» → 1.5 */
    fun num(s: String?): Double? = s?.trim()?.replace(',', '.')?.toDoubleOrNull()
}

fun Context.field(hint: String, value: String?, number: Boolean = false, multiline: Boolean = false): android.widget.EditText = android.widget.EditText(this).apply {
    this.hint = hint; if (value != null) setText(value)
    inputType = when {
        number -> android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        multiline -> android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        else -> android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
    if (multiline) { minLines = 4; gravity = Gravity.TOP }
}

fun Context.form(vararg views: View): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(4))
    views.forEach { addView(it, LinearLayout.LayoutParams(-1, -2)) }
}

/** Tre riquadri affiancati: titolo, valore, riga piccola. */
fun Context.statRow(vararg tiles: Triple<String, String, String?>): View = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, dp(4))
    tiles.forEach { (label, value, sub) ->
        addView(LinearLayout(this@statRow).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(6), dp(10), dp(6), dp(10))
            background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke))
            addView(TextView(this@statRow).apply { text = label; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); gravity = Gravity.CENTER; maxLines = 2 })
            addView(TextView(this@statRow).apply { text = value; textSize = Design.TEXT_HEADING; setTextColor(col(R.color.text)); setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; maxLines = 2 })
            if (sub != null) addView(TextView(this@statRow).apply { text = sub; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); gravity = Gravity.CENTER; maxLines = 3 })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
    }
}

/** Una barra che si riempie; il fondo è chiaro, così una barra vuota non sembra piena. */
fun Context.progressBar(frac: Double, color: Int, heightDp: Int = 10): View = android.widget.FrameLayout(this).apply {
    background = roundBg(col(R.color.track), Design.RADIUS_PILL)
    val f = frac.coerceIn(0.0, 1.0)
    addView(View(this@progressBar).apply { background = roundBg(color, Design.RADIUS_PILL) }, android.widget.FrameLayout.LayoutParams(0, -1).also { it.width = 1 })
    post { (getChildAt(0).layoutParams as android.widget.FrameLayout.LayoutParams).width = (width * f).toInt().coerceAtLeast(if (f > 0) dp(6) else 0); getChildAt(0).requestLayout() }
    layoutParams = LinearLayout.LayoutParams(-1, dp(heightDp)).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) }
}

/** Una foto da internet (si scarica da sola e resta in memoria). */
object Img {
    private val cache = object : android.util.LruCache<String, android.graphics.Bitmap>(12) {}
    private val exec = java.util.concurrent.Executors.newFixedThreadPool(2)
    /** [onFail]: chiamato (sul thread principale) se la foto non si scarica, per esempio senza internet. */
    fun load(url: String, into: android.widget.ImageView, onFail: (() -> Unit)? = null) {
        into.tag = url
        cache.get(url)?.let { into.setImageBitmap(it); return }
        // le foto scaricate restano sul telefono (cartella della cache): la seconda volta si vedono anche senza internet
        val file = java.io.File(java.io.File(into.context.cacheDir, "img").apply { mkdirs() }, Integer.toHexString(url.hashCode()) + ".img")
        exec.execute {
            val b = runCatching { if (file.exists()) android.graphics.BitmapFactory.decodeFile(file.path) else null }.getOrNull() ?: runCatching {
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 15000
                if (c.responseCode !in 200..299) return@runCatching null
                val bytes = c.inputStream.use { it.readBytes() }
                runCatching { file.writeBytes(bytes) }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
            if (b == null) { if (onFail != null) into.post { if (into.tag == url) onFail() }; return@execute }
            cache.put(url, b)
            into.post { if (into.tag == url) into.setImageBitmap(b) }
        }
    }
}

/** Indicatore di caricamento unico (1.12.0): rotella blu del primario con testo sotto, uguale ovunque. */
fun Context.loadingView(message: String): View = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
    setPadding(dp(Design.SPACE_L), dp(Design.SPACE_XL), dp(Design.SPACE_L), dp(Design.SPACE_XL))
    contentDescription = message
    addView(android.widget.ProgressBar(this@loadingView).apply {
        indeterminateTintList = ColorStateList.valueOf(col(R.color.primary))
    }, LinearLayout.LayoutParams(dp(Design.TOUCH_MIN), dp(Design.TOUCH_MIN)))
    addView(TextView(this@loadingView).apply {
        text = message; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER
        setTextColor(col(R.color.muted)); setPadding(0, dp(Design.SPACE_M), 0, 0)
    })
}

/** Pulsante secondario unico (1.12.0): chiaro, bordato, stessa altezza ovunque. */
fun Context.secondaryButton(text: String, onClick: () -> Unit) = TextView(this).apply {
    this.text = text; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER
    setTextColor(col(R.color.primary_text)); setTypeface(typeface, android.graphics.Typeface.BOLD)
    background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke))
    setPadding(dp(12), dp(12), dp(12), dp(12)); minimumHeight = dp(Design.BUTTON_H_SECONDARY)
    contentDescription = text
    pressable(); setOnClickListener { onClick() }
}
