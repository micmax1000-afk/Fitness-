package com.micmax.cibo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** L'omino che fa l'esercizio, animato. Disegnato dall'app: niente immagini da scaricare. */
class MoveView(c: Context, var move: Move?, private val animate: Boolean = true, var muscles: Set<String> = emptySet(), var cue: Boolean = false) : View(c) {
    private val accent = c.col(R.color.accent)
    private val near = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = accent }
    private val far = Paint(near).apply { color = (accent and 0x00FFFFFF) or 0x66000000 }
    private val body = Paint(near).apply { color = c.col(R.color.text) }
    private val dim = Paint(near).apply { color = (c.col(R.color.text) and 0x00FFFFFF) or 0x55000000 }
    private val dimFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = (c.col(R.color.text) and 0x00FFFFFF) or 0x55000000 }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = c.col(R.color.text) }
    private val joint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = c.col(R.color.text) }
    private val nose = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = accent }
    private val floor = Paint(near).apply { color = c.col(R.color.stroke) }
    private val wall = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = c.col(R.color.stroke) }
    private val gear = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; color = 0xFF54637E.toInt() }
    private val band = Paint(near).apply { color = accent }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xCCFFFFFF.toInt() }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0x55000000 }
    private val arrow = Paint(near).apply { color = accent }
    private val rope = Path()
    private val spine = Path()
    private var start = System.currentTimeMillis()
    private var previewFor: Move? = null
    private var previewT = 0f
    /** Durata di un fotogramma: con il conteggio automatico va a tempo con le ripetizioni (una ripetizione = due fotogrammi). */
    var frameMs = 1300f
    /** Riparte dalla prima posa (all'inizio di una serie, per andare a tempo con il conteggio). */
    fun restart() { start = System.currentTimeMillis(); invalidate() }

    private fun stillOf(m: Move): Float {
        if (previewFor !== m) { previewFor = m; previewT = Moves.previewT(m) }
        return previewT
    }

    /** Braccia, gambe o busto da colorare, in base ai muscoli della scheda. Vuoto = disegno normale. */
    private fun hotRegions(): Set<String> {
        if (muscles.isEmpty()) return emptySet()
        val arms = setOf("petto", "spalle", "bicipiti", "tricipiti", "avambracci", "trapezi", "dorsali")
        val legs = setOf("quadricipiti", "glutei", "femorali", "adduttori", "flessori", "polpacci")
        val core = setOf("addome", "obliqui", "lombari", "dorsali", "petto")
        val h = HashSet<String>()
        if (muscles.any { it in arms }) h += "arms"
        if (muscles.any { it in legs }) h += "legs"
        if (muscles.any { it in core }) h += "torso"
        return h
    }

    private class Seg(val a: Int, val b: Int, val region: String, val farSide: Boolean)

    private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** Disegna i 3 fotogrammi 3D se ci sono: miniatura ferma sulla massima escursione,
     *  altrimenti andata e ritorno con dissolvenza (ritmo normale del campione approvato:
     *  estremi 650 ms, metà 450 ms, dissolvenza 280 ms; [frameMs] diverso scala il ritmo,
     *  così il conteggio automatico delle ripetizioni resta a tempo). */
    private fun draw3d(cv: Canvas, frames: List<Bitmap>): Boolean {
        val size = minOf(width, height).toFloat(); if (size <= 0) return true
        val left = (width - size) / 2; val top = (height - size) / 2
        val dst = RectF(left, top, left + size, top + size)
        val density = resources.displayMetrics.density
        val radius = (if (width / density <= 70f) 12f else 18f) * density
        val clip = Path().apply { addRoundRect(dst, radius, radius, Path.Direction.CW) }
        fun drawFrame(bmp: Bitmap, alpha: Int) {
            imgPaint.alpha = alpha
            cv.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), dst, imgPaint)
        }
        cv.save(); cv.clipPath(clip)
        if (!animate) {
            drawFrame(frames[2], 255)
        } else {
            val seq = intArrayOf(0, 1, 2, 1)
            val holds = floatArrayOf(650f, 450f, 650f, 450f)
            val scale = frameMs / 1300f
            val cycle = holds.sum() * scale
            var t = (System.currentTimeMillis() - start) % cycle.toLong()
            var i = 0
            while (t >= holds[i] * scale) { t -= (holds[i] * scale).toLong(); i = (i + 1) % seq.size }
            val fade = 280f * scale
            drawFrame(frames[seq[(i + seq.size - 1) % seq.size]], 255)
            drawFrame(frames[seq[i]], if (t >= fade) 255 else (255f * t / fade).toInt().coerceIn(0, 255))
            if (isShown) postInvalidateOnAnimation()
        }
        cv.restore()
        return true
    }

    override fun onDraw(cv: Canvas) {
        val m = move ?: return
        Exercise3d.frames(context, m.id)?.let { if (draw3d(cv, it)) return }
        val size = minOf(width, height).toFloat(); if (size <= 0) return
        val k = size / 100f
        cv.save(); cv.translate((width - size) / 2, (height - size) / 2); cv.scale(k, k)
        val t = if (animate) (System.currentTimeMillis() - start) / frameMs else stillOf(m)
        val o = Moves.figure(m, t)
        fun x(i: Int) = o[i * 2]
        fun y(i: Int) = o[i * 2 + 1]
        val w = 5.2f * Moves.scale(m)
        near.strokeWidth = w; far.strokeWidth = w; body.strokeWidth = w * 2.05f; dim.strokeWidth = w; floor.strokeWidth = 1.6f; arrow.strokeWidth = 1.7f
        val props = Moves.propShapes(m, t, o)
        var minX = 4f; var maxX = 96f; var minY = 6f; var maxY = Moves.FLOOR + 2f
        fun grow(px: Float, py: Float, pad: Float) { minX = minOf(minX, px - pad); maxX = maxOf(maxX, px + pad); minY = minOf(minY, py - pad); maxY = maxOf(maxY, py + pad) }
        props.forEach { sh ->
            when (sh) {
                is Moves.Shape.Box -> { grow(sh.l, sh.t, 0f); grow(sh.r, sh.b, 0f) }
                is Moves.Shape.Dot -> grow(sh.x, sh.y, sh.r)
                is Moves.Shape.Line -> { grow(sh.x1, sh.y1, sh.w); grow(sh.x2, sh.y2, sh.w) }
                is Moves.Shape.Curve -> { grow(sh.x1, sh.y1, sh.w); grow(sh.x2, sh.y2, sh.w); grow(sh.cx, sh.cy, sh.w) }
            }
        }
        val bw = (maxX - minX).coerceAtLeast(1f); val bh = (maxY - minY).coerceAtLeast(1f)
        val fit = minOf(92f / bw, 86f / bh).coerceAtMost(1f)
        if (fit < 0.99f) { cv.translate(50f, 50f); cv.scale(fit, fit); cv.translate(-50f, -50f) }
        val lift = (Moves.FLOOR - maxOf(y(Moves.R_FOOT), y(Moves.L_FOOT))).coerceIn(0f, 40f)
        val alpha = ((1f - lift / 36f) * 72).toInt()
        if (alpha > 10) {
            shadow.alpha = alpha
            val cx = (x(Moves.R_FOOT) + x(Moves.L_FOOT)) / 2
            val hw = (kotlin.math.abs(x(Moves.R_FOOT) - x(Moves.L_FOOT)) / 2 + 8f).coerceIn(7f, 18f)
            cv.drawOval(cx - hw, Moves.FLOOR - 2.2f, cx + hw, Moves.FLOOR + 2.6f, shadow)
        }
        cv.drawLine(3f, Moves.FLOOR + w / 2 + 1f, 97f, Moves.FLOOR + w / 2 + 1f, floor)
        fun paintOf(ink: Moves.Ink) = when (ink) {
            Moves.Ink.BAND -> band
            Moves.Ink.LIGHT -> shine
            Moves.Ink.WALL -> wall
            Moves.Ink.GEAR -> gear
        }
        fun drawProp(sh: Moves.Shape) {
            when (sh) {
                is Moves.Shape.Box -> cv.drawRoundRect(sh.l, sh.t, sh.r, sh.b, 1.8f, 1.8f, wall)
                is Moves.Shape.Dot -> { val p = paintOf(sh.ink); p.style = Paint.Style.FILL; cv.drawCircle(sh.x, sh.y, sh.r, p) }
                is Moves.Shape.Line -> { val p = paintOf(sh.ink); p.style = Paint.Style.STROKE; p.strokeWidth = sh.w; cv.drawLine(sh.x1, sh.y1, sh.x2, sh.y2, p) }
                is Moves.Shape.Curve -> {
                    val p = paintOf(sh.ink); p.style = Paint.Style.STROKE; p.strokeWidth = sh.w
                    rope.reset(); rope.moveTo(sh.x1, sh.y1); rope.quadTo(2 * sh.cx - (sh.x1 + sh.x2) / 2, 2 * sh.cy - (sh.y1 + sh.y2) / 2, sh.x2, sh.y2); cv.drawPath(rope, p)
                }
            }
        }
        props.filterIsInstance<Moves.Shape.Box>().forEach { drawProp(it) }
        val hot = hotRegions()
        fun limbPaint(region: String, farSide: Boolean): Paint = when {
            hot.isEmpty() -> if (farSide) far else near
            region in hot -> if (farSide) far else near
            farSide -> dim
            else -> body
        }
        val segs = ArrayList<Seg>()
        val farSide = !m.front
        segs += Seg(Moves.L_HIP, Moves.L_KNEE, "legs", farSide); segs += Seg(Moves.L_KNEE, Moves.L_FOOT, "legs", farSide)
        segs += Seg(Moves.L_SHO, Moves.L_ELB, "arms", farSide); segs += Seg(Moves.L_ELB, Moves.L_HAND, "arms", farSide)
        if (m.front) segs.sortBy { (x(it.a) + x(it.b)) / 2 }
        segs.forEach {
            val p = limbPaint(it.region, it.farSide); p.strokeWidth = w
            cv.drawLine(x(it.a), y(it.a), x(it.b), y(it.b), p)
        }
        spine.reset(); spine.moveTo(x(Moves.HIP), y(Moves.HIP)); spine.quadTo(x(Moves.SPINE), y(Moves.SPINE), x(Moves.NECK), y(Moves.NECK))
        val torsoPaint = if (hot.isEmpty() || "torso" in hot) body else dim
        torsoPaint.strokeWidth = w * 2.05f
        cv.drawPath(spine, torsoPaint)
        if (m.front) {
            val shoulder = if (hot.isEmpty() || "arms" in hot || "torso" in hot) body else dim
            shoulder.strokeWidth = w
            cv.drawLine(x(Moves.L_SHO), y(Moves.L_SHO), x(Moves.R_SHO), y(Moves.R_SHO), shoulder)
            cv.drawLine(x(Moves.L_HIP), y(Moves.L_HIP), x(Moves.R_HIP), y(Moves.R_HIP), shoulder)
        }
        val nearSegs = listOf(
            Seg(Moves.R_HIP, Moves.R_KNEE, "legs", false), Seg(Moves.R_KNEE, Moves.R_FOOT, "legs", false),
            Seg(Moves.R_SHO, Moves.R_ELB, "arms", false), Seg(Moves.R_ELB, Moves.R_HAND, "arms", false)
        ).let { if (m.front) it.sortedBy { s -> (x(s.a) + x(s.b)) / 2 } else it }
        nearSegs.forEach {
            val p = limbPaint(it.region, false); p.strokeWidth = w
            cv.drawLine(x(it.a), y(it.a), x(it.b), y(it.b), p)
        }
        val jr = w * 0.46f
        fun dot(i: Int, r: Float, p: Paint) = cv.drawCircle(x(i), y(i), r, p)
        listOf(Moves.L_SHO, Moves.L_ELB, Moves.L_HIP, Moves.L_KNEE).forEach { dot(it, jr, if (farSide) dimFill else joint) }
        listOf(Moves.R_SHO, Moves.R_ELB, Moves.R_HIP, Moves.R_KNEE).forEach { dot(it, jr, joint) }
        dot(Moves.L_HAND, w * 0.36f, if (farSide) dimFill else joint); dot(Moves.R_HAND, w * 0.36f, joint)
        fun foot(i: Int, p: Paint) {
            cv.save(); cv.translate(x(i), y(i)); cv.drawOval(-w * 0.95f, -w * 0.32f, w * 0.85f, w * 0.34f, p); cv.restore()
        }
        foot(Moves.L_FOOT, if (farSide) dimFill else joint); foot(Moves.R_FOOT, joint)
        val hr = Moves.HEAD_R * Moves.scale(m)
        cv.drawCircle(x(Moves.HEAD), y(Moves.HEAD), hr, head)
        val ndx = x(Moves.HEAD) - x(Moves.NECK); val ndy = y(Moves.HEAD) - y(Moves.NECK)
        val nlen = kotlin.math.hypot(ndx.toDouble(), ndy.toDouble()).toFloat().coerceAtLeast(0.01f)
        cv.drawCircle(x(Moves.HEAD) + ndx / nlen * hr * 0.62f, y(Moves.HEAD) + ndy / nlen * hr * 0.5f, hr * 0.22f, nose)
        props.filter { it !is Moves.Shape.Box }.forEach { drawProp(it) }
        if (cue && m.frames.size > 1) {
            val o2 = Moves.figure(m, t + 0.35f)
            var bi = Moves.R_HAND; var bd = 0f
            for (p in intArrayOf(Moves.R_HAND, Moves.L_HAND, Moves.R_FOOT, Moves.L_FOOT)) {
                val dx = o2[p * 2] - o[p * 2]; val dy = o2[p * 2 + 1] - o[p * 2 + 1]
                val d = dx * dx + dy * dy
                if (d > bd) { bd = d; bi = p }
            }
            if (bd > 16f) {
                val x1 = o[bi * 2]; val y1 = o[bi * 2 + 1]; val x2 = o2[bi * 2]; val y2 = o2[bi * 2 + 1]
                val dx = x2 - x1; val dy = y2 - y1
                val len = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(0.01f)
                val ux = dx / len; val uy = dy / len; val ah = 3.4f
                cv.drawLine(x1, y1, x2, y2, arrow)
                cv.drawLine(x2, y2, x2 - ux * ah - uy * ah * 0.55f, y2 - uy * ah + ux * ah * 0.55f, arrow)
                cv.drawLine(x2, y2, x2 - ux * ah + uy * ah * 0.55f, y2 - uy * ah - ux * ah * 0.55f, arrow)
            }
        }
        cv.restore()
        if (animate && m.frames.size > 1 && isShown) postInvalidateOnAnimation()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); invalidate() }
}

fun Context.moveView(m: Move?, sizeDp: Int, animate: Boolean = true, muscles: Set<String> = emptySet(), cue: Boolean = false) = MoveView(this, m, animate, muscles, cue).apply {
    background = roundBg(col(R.color.icbg), 18)
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply { gravity = Gravity.CENTER_HORIZONTAL }
    contentDescription = m?.name
}

/** Una riga con il disegno dell'esercizio, il nome e una riga piccola. [onMenu] aggiunge il ⋯ visibile (1.10.0). */
fun Context.moveRow(parent: LinearLayout, m: Move?, title: String, sub: String?, onMenu: (() -> Unit)? = null, onClick: (() -> Unit)?) {
    val r = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke)); setPadding(dp(10), dp(8), dp(12), dp(8))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        minimumHeight = dp(Design.TOUCH_MIN)
        if (onClick != null) { contentDescription = if (sub.isNullOrBlank()) title else "$title. $sub"; pressable(); setOnClickListener { onClick() } }
    }
    if (m != null) r.addView(MoveView(this, m, animate = false).apply { background = roundBg(col(R.color.icbg), 12) }, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(12) })
    else r.addView(TextView(this).apply { text = "🏋️"; textSize = Design.TEXT_HEADING; gravity = Gravity.CENTER; background = roundBg(col(R.color.icbg), 12) }, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(12) })
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    col.addView(TextView(this).apply { text = title; textSize = Design.TEXT_TITLE; setTextColor(col(R.color.text)); setTypeface(typeface, android.graphics.Typeface.BOLD) })
    if (!sub.isNullOrBlank()) col.addView(TextView(this).apply { text = sub; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)) })
    r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
    if (onMenu != null) r.addView(TextView(this).apply {
        text = "⋯"; textSize = Design.TEXT_HEADING; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)); contentDescription = "Altre azioni: $title"
        pressable(Design.RADIUS_PILL); setOnClickListener { onMenu() }
    }, LinearLayout.LayoutParams(dp(Design.TOUCH_MIN), dp(Design.TOUCH_MIN)))
    parent.addView(r)
}

fun exLine(e: Ex) = "${e.sets} × " + (if (e.seconds > 0) "${e.seconds} s" else "${e.reps}") + (if (e.restSec > 0) " · riposo ${e.restSec} s" else "") + (if (e.kg > 0) " · ${if (e.kg % 1.0 == 0.0) e.kg.toInt() else e.kg} kg" else "")

/** La scheda completa dell'esercizio: disegno, muscoli, come si fa, errori, respirazione, varianti, foto e video. */
fun MainActivity.showMove(m: Move) {
    val info = MoveInfos.of(m.id)
    openScreen(m.name) { body, _ ->
        body.addView(moveView(m, 220, muscles = info.primary, cue = true).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(4) })
        // etichette: livello, attrezzi, spazio, per lato
        val tags = buildList {
            add(Moves.LEVELS[m.minLevel - 1] + if (m.minLevel > 1) " in su" else "")
            if (m.equip.isEmpty()) add("Corpo libero") else m.equip.forEach { add(MoveInfos.EQUIPMENT[it]?.substringBefore(" (") ?: it) }
            add(when (info.space) { 0 -> "Basta 1 metro"; 1 -> "Spazio di un tappetino"; else -> "Serve spazio" })
            if (m.perSide) add("Per lato")
            if ("jump" in m.tags) add("Con salti")
        }
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(2))
            tags.take(4).forEach { t -> addView(TextView(this@showMove).apply { text = t; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.text)); setPadding(dp(9), dp(4), dp(9), dp(4)); background = roundBg(col(R.color.card), 12, col(R.color.stroke)) },
                LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(3), 0, dp(3), 0) }) }
        })
        body.addView(TextView(this).apply { text = m.how; textSize = Design.TEXT_BODY; setTextColor(col(R.color.text)); setPadding(dp(6), dp(10), dp(6), dp(4)) })
        if (info.primary.isNotEmpty()) {
            sectionLabel(body, "MUSCOLI")
            body.addView(MuscleMapView(this, info.primary, info.secondary), LinearLayout.LayoutParams(-1, dp(190)))
            body.addView(TextView(this).apply {
                text = "Lavorano: " + info.primary.joinToString(", ") { MoveInfos.MUSCLES[it] ?: it } + if (info.secondary.isNotEmpty()) "\nAiutano: " + info.secondary.joinToString(", ") { MoveInfos.MUSCLES[it] ?: it } else ""
                textSize = 13.5f; setTextColor(col(R.color.muted)); setPadding(dp(6), dp(6), dp(6), 0)
            })
        }
        fun list(title: String, items: List<String>, numbered: Boolean) {
            if (items.isEmpty()) return
            sectionLabel(body, title)
            items.forEachIndexed { k, t -> body.addView(TextView(this).apply { text = (if (numbered) "${k + 1}. " else "✕  ") + t; textSize = Design.TEXT_BODY; setTextColor(col(R.color.text)); setPadding(dp(6), dp(3), dp(6), dp(3)) }) }
        }
        list("COME SI FA", info.steps, true)
        list("ERRORI DA EVITARE", info.mistakes, false)
        if (info.cue.isNotBlank() || info.breath.isNotBlank()) {
            sectionLabel(body, "RESPIRO E CONSIGLIO")
            body.addView(TextView(this).apply { text = "🫁 ${info.breath}" + if (info.cue.isNotBlank()) "\n💡 ${info.cue}" else ""; textSize = Design.TEXT_BODY; setTextColor(col(R.color.text)); setPadding(dp(6), dp(3), dp(6), dp(3)) })
        }
        if (info.easier != null || info.harder != null) {
            sectionLabel(body, "VARIANTI")
            info.easier?.let { Moves.byId(it) }?.let { e -> moveRow(body, e, "Più facile: ${e.name}", "Tocca per vederlo") { showMove(e) } }
            info.harder?.let { Moves.byId(it) }?.let { h -> moveRow(body, h, "Più difficile: ${h.name}", "Tocca per vederlo") { showMove(h) } }
        }
        if (info.caution.isNotBlank()) {
            sectionLabel(body, "ATTENZIONE")
            body.addView(TextView(this).apply { text = "⚠️ ${info.caution}\nSe senti dolore fermati."; textSize = 14.5f; setTextColor(col(R.color.text)); setPadding(dp(12), dp(10), dp(12), dp(10)); background = roundBg(0x22F59E0B, 12) })
        }
        info.photo?.let { ph ->
            sectionLabel(body, "FOTO")
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val note = TextView(this).apply { text = "Foto: free-exercise-db (pubblico dominio). Si scaricano la prima volta, poi restano sul telefono."; textSize = 11.5f; setTextColor(col(R.color.muted)); setPadding(dp(6), dp(4), dp(6), 0) }
            (0..1).forEach { n ->
                row.addView(android.widget.ImageView(this).apply {
                    scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; background = roundBg(col(R.color.track), 12); clipToOutline = true
                    contentDescription = if (n == 0) "Posizione di partenza" else "Posizione di arrivo"
                    Img.load(MoveInfos.photoUrl(ph, n), this) { note.text = "Le foto non si sono scaricate (serve internet la prima volta)." }
                }, LinearLayout.LayoutParams(0, dp(150), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
            }
            body.addView(row); body.addView(note)
        }
        body.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "▶ Cerca il video su MuscleWiki"; isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) }
            setOnClickListener { runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(MoveInfos.muscleWikiUrl(info.en)))) }.onFailure { toast("Non trovo un browser") } }
        })
        hintLabel(body, "Il video si apre nel browser, sul sito di MuscleWiki.")
    }
}

/** Tutti gli esercizi con il disegno, divisi per tipo. Con ricerca, preferiti e filtri. */
fun MainActivity.openMoves() {
    val prefs = getSharedPreferences("allenamento", Context.MODE_PRIVATE)
    var query = ""
    var filterLevel = -1   // -1 = tutti
    var filterEquip = ""   // "" = tutti, "none" = corpo libero, altrimenti id attrezzo
    openScreen("Esercizi") { body, scr ->
        fun favorites() = prefs.getStringSet("fav_moves", emptySet()) ?: emptySet()
        fun toggleFav(id: String) {
            val s = favorites().toMutableSet()
            if (id in s) s.remove(id) else s.add(id)
            prefs.edit().putStringSet("fav_moves", s).apply()
        }
        fun render() {
            body.removeAllViews()
            hintLabel(body, "Tocca per vedere come si fa. Con ⋯ (o tenendo premuto) lo metti tra i preferiti. Nelle schede il disegno compare se il nome somiglia.")
            fun moveMenu(m: Move) {
                val fav = m.id in favorites()
                val custom = Moves.custom.any { it.id == m.id }
                val items = mutableListOf("Apri la scheda", if (fav) "Togli dai preferiti" else "Aggiungi ai preferiti")
                if (custom) { items += "Adatta con AI"; items += "Elimina" }
                MaterialAlertDialogBuilder(this).setTitle(m.name).setItems(items.toTypedArray()) { _, w ->
                    when {
                        w == 0 -> showMove(m)
                        w == 1 -> { toggleFav(m.id); toast(if (fav) "Tolto dai preferiti: ${m.name}" else "★ Preferito: ${m.name}"); render() }
                        items[w] == "Adatta con AI" -> adaptMoveWithAI(m)
                        else -> MaterialAlertDialogBuilder(this).setTitle("Togliere «${m.name}»?").setPositiveButton("Togli") { _, _ ->
                            val entry = CustomMoves.entries(this).firstOrNull { it.move.id == m.id }
                            CustomMoves.remove(this, m.id); render()
                            if (entry != null) undoBar("Esercizio eliminato: ${m.name}") { CustomMoves.add(this, entry); render() }
                        }.setNegativeButton("No", null).show()
                    }
                }.show()
            }
            listRow(body, "✨", "Crea un esercizio con l'AI", if (AiKeys.ready(this).isEmpty()) "Serve chiave Groq, Gemini o NVIDIA" else "Con zona, livello e attrezzi: l'AI scrive la scheda e disegna l'omino") { createMoveDialog() }
            listRow(body, "🔍", "Cerca e filtra", if (query.isBlank() && filterLevel < 0 && filterEquip.isBlank()) "Per nome, livello o attrezzo" else "Filtri attivi: tocca per cambiare") {
                val et = field("Cerca nome o muscolo", query)
                val levels = arrayOf("Tutti i livelli", "Principiante", "Intermedio", "Avanzato")
                val equips = arrayOf("Tutti gli attrezzi", "Solo corpo libero", "Manubri", "Kettlebell", "Elastico", "Sedia", "Sbarra")
                val equipIds = arrayOf("", "none", "manubri", "kettlebell", "elastico", "sedia", "sbarra")
                var lv = filterLevel + 1
                var eq = equipIds.indexOf(filterEquip).coerceAtLeast(0)
                val box = form(et)
                box.addView(TextView(this).apply { text = "Livello"; textSize = Design.TEXT_BODY; setTextColor(col(R.color.muted)); setPadding(0, dp(8), 0, dp(4)) })
                levels.forEachIndexed { i, t -> box.addView(TextView(this).apply { text = (if (i == lv) "● " else "○ ") + t; textSize = Design.TEXT_BODY; setPadding(dp(4), dp(6), 0, dp(6)); setOnClickListener { lv = i; (it as TextView).text = "● $t" } }) }
                box.addView(TextView(this).apply { text = "Attrezzo"; textSize = Design.TEXT_BODY; setTextColor(col(R.color.muted)); setPadding(0, dp(8), 0, dp(4)) })
                equips.forEachIndexed { i, t -> box.addView(TextView(this).apply { text = (if (i == eq) "● " else "○ ") + t; textSize = Design.TEXT_BODY; setPadding(dp(4), dp(6), 0, dp(6)); setOnClickListener { eq = i } }) }
                MaterialAlertDialogBuilder(this).setTitle("Cerca e filtra").setView(box)
                    .setPositiveButton("Applica") { _, _ -> query = et.text.toString().trim().lowercase(); filterLevel = lv - 1; filterEquip = equipIds.getOrElse(eq) { "" }; render() }
                    .setNeutralButton("Azzera") { _, _ -> query = ""; filterLevel = -1; filterEquip = ""; render() }
                    .setNegativeButton("Annulla", null).show()
            }

            val all = Moves.ALL + Moves.custom
            val favs = favorites()
            val filtered = all.filter { m ->
                (query.isBlank() || query in m.name.lowercase() || query in m.how.lowercase() || m.keys.any { query in it.lowercase() }) &&
                (filterLevel < 0 || m.minLevel <= filterLevel + 1 && m.maxLevel >= filterLevel + 1) &&
                (filterEquip.isBlank() || (filterEquip == "none" && m.equip.isEmpty()) || filterEquip in m.equip)
            }

            val favList = filtered.filter { it.id in favs }
            if (favList.isNotEmpty()) {
                sectionLabel(body, "PREFERITI · ${favList.size}")
                favList.forEach { m ->
                    moveRow(body, m, "★ " + m.name, Moves.LEVELS[m.minLevel - 1] + if (m.equip.isNotEmpty()) " · " + m.equip.joinToString() else "", onMenu = { moveMenu(m) }) { showMove(m) }
                }
                (0 until body.childCount).map { body.getChildAt(it) }.takeLast(favList.size).zip(favList).forEach { (v, m) ->
                    v.setOnLongClickListener { toggleFav(m.id); render(); true }
                }
            }

            if (Moves.custom.isNotEmpty()) {
                val custom = Moves.custom.filter { it in filtered }
                if (custom.isNotEmpty()) {
                    sectionLabel(body, "CREATI CON L'AI · ${custom.size}")
                    custom.forEach { m -> moveRow(body, m, m.name, "Tocca per aprirlo · ⋯ per preferito, adatta o elimina", onMenu = { moveMenu(m) }) { showMove(m) } }
                    (0 until body.childCount).map { body.getChildAt(it) }.takeLast(custom.size).zip(custom).forEach { (v, m) ->
                        v.setOnLongClickListener { moveMenu(m); true }
                    }
                }
            }

            listOf("attrezzi" to "CON GLI ATTREZZI", "balance" to "EQUILIBRIO", "stretch" to "STRETCHING", "mobility" to "MOBILITÀ E RISCALDAMENTO", "legs" to "GAMBE E GLUTEI", "upper" to "PARTE ALTA", "core" to "ADDOMINALI E SCHIENA", "cardio" to "CARDIO").forEach { (tag, label) ->
                val shown = HashSet<String>()
                val l = Moves.ALL.filter { (if (tag == "attrezzi") it.equip.isNotEmpty() else tag in it.tags) && it.id !in shown && it in filtered }
                if (l.isEmpty()) return@forEach
                sectionLabel(body, label)
                l.forEach { m ->
                    shown += m.id
                    val star = if (m.id in favs) "★ " else ""
                    moveRow(body, m, star + m.name, Moves.LEVELS[m.minLevel - 1] + (if (m.maxLevel < 3) " (solo per iniziare)" else if (m.minLevel > 1) " in su" else "") + if (m.perSide) " · per lato" else "", onMenu = { moveMenu(m) }) { showMove(m) }
                }
                (0 until body.childCount).map { body.getChildAt(it) }.takeLast(l.size).zip(l).forEach { (v, m) ->
                    v.setOnLongClickListener { toggleFav(m.id); render(); true }
                }
            }
            if (filtered.isEmpty()) hintLabel(body, "Nessun esercizio con questi filtri.")
        }
        scr.refresh = { render() }
        render()
    }
}

/** «Crea una scheda»: scegli tipo, durata e livello; l'app compone la scheda dal catalogo, e si può rifare finché piace. */
fun MainActivity.openGenerator(start: Moves.Goal? = null) {
    val prefs = getSharedPreferences("allenamento", Context.MODE_PRIVATE)
    var goal = start ?: runCatching { Moves.Goal.valueOf(prefs.getString("gen_goal", "STRETCH")!!) }.getOrDefault(Moves.Goal.STRETCH)
    var minutes = prefs.getInt("gen_min", 15)
    var level = prefs.getInt("gen_level", 0)
    var seed = System.currentTimeMillis()
    openScreen("Crea una scheda") { body, _ ->
        fun save() = prefs.edit().putString("gen_goal", goal.name).putInt("gen_min", minutes).putInt("gen_level", level).apply()
        lateinit var render: () -> Unit
        fun choiceRow(items: List<String>, sel: Int, onPick: (Int) -> Unit): View {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(2), dp(2), dp(2), dp(6)) }
            items.forEachIndexed { i, t ->
                row.addView(TextView(this).apply {
                    text = t; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setPadding(dp(14), dp(12), dp(14), dp(12))
                    setTextColor(if (i == sel) col(R.color.onaccent) else col(R.color.text))
                    background = roundBg(if (i == sel) col(R.color.accent) else col(R.color.card), Design.RADIUS_PILL, if (i == sel) null else col(R.color.stroke))
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
                    minimumHeight = dp(Design.TOUCH_MIN); contentDescription = t
                    pressable(Design.RADIUS_PILL); setOnClickListener { onPick(i) }
                })
            }
            return android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
        }
        val durations = listOf(5, 10, 15, 20, 30, 45)
        render = {
            body.removeAllViews()
            sectionLabel(body, "COSA VUOI FARE")
            Moves.Goal.values().forEach { g ->
                val sel = g == goal
                body.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(9), dp(12), dp(9))
                    background = roundBg(if (sel) col(R.color.icbg) else col(R.color.card), Design.RADIUS_CARD, if (sel) col(R.color.accent) else col(R.color.stroke))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
                    addView(plainIcon(g.emoji, 28, if (sel) col(R.color.primary) else col(R.color.muted)).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8) })
                    addView(LinearLayout(this@openGenerator).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(TextView(this@openGenerator).apply { text = g.label; textSize = Design.TEXT_BODY; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)) })
                        addView(TextView(this@openGenerator).apply { text = g.sub; textSize = 12.5f; setTextColor(col(R.color.muted)) })
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    if (sel) addView(TextView(this@openGenerator).apply { text = "✓"; textSize = Design.TEXT_TITLE; setTextColor(col(R.color.accent)) })
                    minimumHeight = dp(Design.TOUCH_MIN); contentDescription = "${g.label}. ${g.sub}"; pressable(); setOnClickListener { goal = g; seed = System.currentTimeMillis(); save(); render() }
                })
            }
            sectionLabel(body, "QUANTO TEMPO")
            body.addView(choiceRow(durations.map { "$it min" }, durations.indexOf(minutes)) { minutes = durations[it]; save(); render() })
            sectionLabel(body, "LIVELLO")
            body.addView(choiceRow(Moves.LEVELS, level) { level = it; save(); render() })

            val cp = CoachStore.plan(this)
            val plan = Moves.generate(goal, minutes, level, seed, opts = cp?.let { Coach.opts(it, Coach.personal(CoachStore.body(this))) } ?: Moves.Opts())
            listRow(body, "⚙️", "Attrezzi, spazio e limiti", cp?.let { p -> (p.equip.orEmpty().takeIf { it.isNotEmpty() }?.joinToString(", ") { MoveInfos.EQUIPMENT[it]?.substringBefore(" (")?.lowercase() ?: it } ?: "corpo libero") + " · " + MoveInfos.SPACES[p.space.coerceIn(0, 2)].lowercase() + if (p.quiet) " · silenzioso" else "" }
                ?: "Corpo libero, una stanza: tocca per cambiare") { coachSetup(CoachStore.plan(this)) { seed = System.currentTimeMillis(); render() } }
            sectionLabel(body, "LA TUA SCHEDA · ${plan.exercises.size} ESERCIZI · CIRCA ${Fitness.planMinutes(plan)} MIN")
            plan.exercises.forEach { e -> val m = Moves.find(e.name); moveRow(body, m, e.name, exLine(e), onClick = if (m != null) ({ showMove(m) }) else null) }
            body.addView(primaryButton("▶ Inizia adesso") { runPlan(plan) })
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0)
                fun b(t: String, f: () -> Unit) = MaterialButton(this@openGenerator, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply { text = t; isAllCaps = false; setOnClickListener { f() } }
                addView(b("🔀 Un'altra") { seed = System.currentTimeMillis(); render() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
                addView(b("💾 Salva tra le schede") {
                    if (Fitness.plans(this@openGenerator).none { it.id == plan.id }) {
                        Fitness.savePlans(this@openGenerator, Fitness.plans(this@openGenerator) + plan)
                        toast("✓ Scheda salvata in «Schede»: ${plan.name}")
                    } else toast("Scheda già salvata")
                    seed = System.currentTimeMillis(); render()
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            hintLabel(body, "La scheda la compone l'app, sul telefono, dal suo catalogo di esercizi: niente internet. Con «Un'altra» cambia gli esercizi. Se senti dolore, fermati.")
        }
        render()
    }
}

// ======================= esercizi creati con l'AI =======================

/** Gli esercizi creati con l'AI e salvati: restano sul telefono e si aggiungono al catalogo. */
object CustomMoves {
    data class Entry(val move: Move, val info: MoveInfo)
    private fun prefs(c: Context) = c.getSharedPreferences("allenamento", Context.MODE_PRIVATE)
    fun entries(c: Context): List<Entry> = runCatching {
        com.google.gson.Gson().fromJson<List<Entry>>(prefs(c).getString("custom_moves", null), object : com.google.gson.reflect.TypeToken<List<Entry>>() {}.type)
    }.getOrNull().orEmpty().filterNotNull().filter { e ->
        val m = e.move as Move?; val i = e.info as MoveInfo?
        m != null && i != null && (m.id as String?)?.isNotBlank() == true && (m.name as String?)?.isNotBlank() == true &&
            (m.keys as List<String?>?)?.all { it != null } == true && (m.frames as List<*>?)?.let { it.size >= 2 && it.all { f -> f != null } } == true
    }
    fun load(c: Context) { val l = entries(c); Moves.setCustom(l.map { it.move }); MoveInfos.setCustom(l.associate { it.move.id to it.info }) }
    fun add(c: Context, e: Entry) { prefs(c).edit().putString("custom_moves", com.google.gson.Gson().toJson(entries(c).filter { it.move.id != e.move.id } + e)).apply(); load(c) }
    fun remove(c: Context, id: String) { prefs(c).edit().putString("custom_moves", com.google.gson.Gson().toJson(entries(c).filter { it.move.id != id })).apply(); load(c) }
}

/** Descrivi un esercizio: l'AI scrive la scheda e le pose; vedi l'anteprima animata e decidi se tenerlo. */
fun MainActivity.createMoveDialog(prefill: String = "") {
    if (AiKeys.ready(this).isEmpty()) { aiSettings { }; return }
    val desc = field("Es. «esercizio per le spalle con l'elastico» o «addominali da seduto»", prefill, multiline = true).apply { minLines = 2 }
    val draft = DraftForm(this, "esercizio_ai", listOf("descrizione" to desc))
    val box = form(desc, TextView(this).apply {
        text = "Descrivi zona, livello, attrezzo e se vuoi senza salti. L'AI usa gli attrezzi che hai nel coach. Prima di salvare vedi disegno e scheda. Con ⋯ su un esercizio creato lo adatti o lo elimini."; textSize = 12.5f; setTextColor(col(R.color.muted)); setPadding(0, dp(8), 0, 0)
    }); draftHint(box, draft.restored)
    MaterialAlertDialogBuilder(this).setIcon(dialogIcon("✨")).setTitle("Crea un esercizio").setView(box).setPositiveButton("Crea") { _, _ ->
        val d = desc.text.toString().trim()
        if (d.length < 3) { toast("Scrivi che esercizio vuoi"); return@setPositiveButton }
        val wait = MaterialAlertDialogBuilder(this).setTitle("L'AI sta creando l'esercizio…").setMessage("Qualche secondo.").setCancelable(false).show()
        val equip = CoachStore.plan(this)?.equip.orEmpty()
        io.execute {
            val r = CoachAi.ask(this, listOf("user" to Coach.exerciseRequest(d, equip)), maxTokens = 2500)
            runOnUiThread {
                wait.dismiss()
                r.onSuccess { text ->
                    val parsed = Coach.parseExercise(text, "ai-" + java.util.UUID.randomUUID().toString().take(8))
                    if (parsed == null) errorDialog("Non sono riuscito a leggere l'esercizio", "L'AI non ha risposto nel formato giusto. Spesso basta una seconda volta.") { createMoveDialog(d) }
                    else previewCustomMove(parsed.first, parsed.second, d)
                }.onFailure { e -> errorDialog("Non sono riuscito a chiedere all'AI", e.message) { createMoveDialog(d) } }
            }
        }
    }.setNegativeButton("Annulla", null).show()
}

private fun MainActivity.previewCustomMove(m: Move, info: MoveInfo, desc: String) {
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(6), dp(20), dp(4)) }
    box.addView(moveView(m, 200))
    box.addView(TextView(this).apply { text = m.how; textSize = 14.5f; setTextColor(col(R.color.text)); setPadding(0, dp(10), 0, dp(4)) })
    box.addView(TextView(this).apply {
        text = info.steps.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString("\n") +
            "\n\nMuscoli: " + info.primary.joinToString(", ") { MoveInfos.MUSCLES[it] ?: it } +
            (if (m.equip.isNotEmpty()) "\nAttrezzi: " + m.equip.joinToString(", ") { MoveInfos.EQUIPMENT[it] ?: it } else "") +
            "\n" + (if (m.secs > 0 && m.reps == 0) "${m.secs} secondi" else "${m.reps} ripetizioni") + if (m.perSide) " per lato" else ""
        textSize = 13.5f; setTextColor(col(R.color.muted))
    })
    box.addView(TextView(this).apply { text = "Il disegno lo fa l'AI: se non ti convince, tocca «Rifai»."; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); setPadding(0, dp(8), 0, 0) })
    MaterialAlertDialogBuilder(this).setIcon(dialogIcon("✨")).setTitle(m.name).setView(android.widget.ScrollView(this).apply { addView(box) })
        .setPositiveButton("Salva") { _, _ -> CustomMoves.add(this, CustomMoves.Entry(m, info)); Drafts.clear(this, "esercizio_ai"); toast("✓ Esercizio salvato: «${m.name}» è nel catalogo"); pop(); openMoves() }
        .setNeutralButton("Rifai") { _, _ -> createMoveDialog(desc) }
        .setNegativeButton("Annulla", null).show()
}

/** Adatta un esercizio già creato con l'AI (più facile, più difficile, senza attrezzi, ecc.). */
fun MainActivity.adaptMoveWithAI(m: Move) {
    if (AiKeys.ready(this).isEmpty()) { toast("Serve chiave Groq, Gemini o NVIDIA"); return }
    val opts = arrayOf("Più facile", "Più difficile", "Senza attrezzi", "Versione seduta", "Più corto / meno tempo")
    MaterialAlertDialogBuilder(this).setTitle("Adatta «${m.name}»")
        .setItems(opts) { _, w ->
            fun run() {
                val wait = MaterialAlertDialogBuilder(this).setTitle("Adatto…").setMessage("L'AI sta riscrivendo l'esercizio.").setCancelable(false).show()
                io.execute {
                    val prompt = "Adatta questo esercizio: ${m.name}. Come si fa: ${m.how}. Richiesta: ${opts[w]}. Mantieni sicurezza e semplicità. Rispondi nel formato che usi per creare esercizi."
                    val r = CoachAi.ask(this, listOf("user" to Coach.exerciseRequest(prompt, m.equip.toList())), maxTokens = 2000)
                    runOnUiThread {
                        wait.dismiss()
                        r.onSuccess { text ->
                            val parsed = Coach.parseExercise(text, "ai-" + java.util.UUID.randomUUID().toString().take(8))
                            if (parsed == null) errorDialog("Non sono riuscito a leggere l'esercizio", "L'AI non ha risposto nel formato giusto. Spesso basta una seconda volta.") { run() }
                            else previewCustomMove(parsed.first, parsed.second, prompt)
                        }.onFailure { e -> errorDialog("Non riesco ad adattare l'esercizio", e.message) { run() } }
                    }
                }
            }
            run()
        }.show()
}
