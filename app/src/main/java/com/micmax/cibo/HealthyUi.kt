package com.micmax.cibo

import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

// ======================= Prodotti sani (1.15.0) =======================
// Cerca prodotti per nome o codice a barre e mostra un punteggio salute 0-100
// (formula nostra: Nutri-Score 60, lavorazione NOVA 20, additivi 20).
// Dati Open Food Facts, gratuiti e inseriti dagli utenti.

private fun MainActivity.scoreColor(score: Int): Int = when {
    score >= 80 -> col(R.color.success)
    score >= 60 -> 0xFF65A30D.toInt()
    score >= 40 -> col(R.color.warning)
    else -> col(R.color.danger)
}

/** Ultimi prodotti guardati, salvati sul telefono: codice|nome|marca|punteggio, uno per riga. */
private object HealthyHistory {
    private const val KEY = "healthy_history"
    fun load(a: MainActivity): List<Array<String>> =
        a.getSharedPreferences("cibo", 0).getString(KEY, "").orEmpty().lines()
            .mapNotNull { it.split("|").takeIf { f -> f.size >= 4 }?.toTypedArray() }
    fun remember(a: MainActivity, p: OpenFoodFacts.Product) {
        val score = HealthScore.score(p)?.toString() ?: ""
        val line = listOf(p.barcode, p.name.replace("|", " "), p.brand.replace("|", " "), score).joinToString("|")
        val rest = load(a).filter { it[0] != p.barcode }.map { it.joinToString("|") }
        a.getSharedPreferences("cibo", 0).edit().putString(KEY, (listOf(line) + rest).take(10).joinToString("\n")).apply()
    }
}

fun MainActivity.openHealthy() {
    openScreen("Prodotti sani") { body, _ ->
        hintLabel(body, "Cerca un prodotto e guarda quanto è sano, da 0 a 100.")
        val input = field("Cerca un prodotto, es. yogurt greco", null)
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH
        input.setSingleLine(true)
        body.addView(input)
        body.addView(primaryButton("🔎  Cerca") {
            val q = input.text.toString().trim()
            if (q.length < 2) toast("Scrivi almeno 2 lettere") else searchHealthy(q)
        })
        body.addView(secondaryButton("▦  Scansiona il codice a barre") { scanFoodBarcode() })
        sectionLabel(body, "CATEGORIE")
        body.addView(chipBar(listOf(
            "🥣 Yogurt" to { searchHealthy("yogurt") },
            "🥣 Cereali" to { searchHealthy("cereali colazione") },
            "🍪 Biscotti" to { searchHealthy("biscotti") },
            "🧀 Formaggi" to { searchHealthy("formaggio") },
            "🥤 Bevande" to { searchHealthy("bevanda") },
            "🍫 Cioccolato" to { searchHealthy("cioccolato") },
            "🍝 Pasta" to { searchHealthy("pasta") },
            "🥫 Sughi" to { searchHealthy("sugo pomodoro") }
        )))
        val history = HealthyHistory.load(this)
        if (history.isNotEmpty()) {
            sectionLabel(body, "ULTIMI GUARDATI")
            history.forEach { f ->
                val score = f[3].toIntOrNull()
                productRow(body, f[1], f[2], "", score) { lookupProduct(f[0]) }
            }
        }
        sectionLabel(body, "COME SI CALCOLA IL PUNTEGGIO")
        hintLabel(body, "Qualità nutrizionale (Nutri-Score) 60 punti · grado di lavorazione (NOVA) 20 punti · additivi 20 punti. " +
            "Se manca uno dei tre dati, l'app scrive «dati insufficienti» invece di inventare un punteggio. " +
            "Dati Open Food Facts, inseriti dagli utenti: controlla sempre l'etichetta.")
    }
}

/** Riga prodotto con foto (se c'è), nome, marca e punteggio a destra, nello stile delle altre liste. */
private fun MainActivity.productRow(
    parent: LinearLayout, name: String, brand: String, imageUrl: String, score: Int?, onClick: () -> Unit
) {
    val r = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke))
        setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        minimumHeight = dp(Design.TOUCH_MIN)
        contentDescription = name + if (score != null) ", punteggio $score su 100, ${HealthScore.band(score)}" else ", dati insufficienti"
        pressable(); setOnClickListener { onClick() }
    }
    if (imageUrl.isNotBlank()) {
        r.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundBg(col(R.color.track), 12); clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54)).apply { marginEnd = dp(12) }
            Img.load(imageUrl, this)
        })
    } else {
        r.addView(iconBox("🥗", 54).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(12) })
    }
    val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
    texts.addView(TextView(this).apply {
        text = name; textSize = Design.TEXT_TITLE; setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(col(R.color.text)); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
    })
    if (brand.isNotBlank()) texts.addView(TextView(this).apply {
        text = brand; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted))
        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
    })
    r.addView(texts)
    val right = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(dp(64), -2)
    }
    if (score != null) {
        right.addView(TextView(this).apply {
            text = score.toString(); textSize = Design.TEXT_HEADING; gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(scoreColor(score))
        })
        right.addView(TextView(this).apply {
            text = HealthScore.band(score).uppercase(); textSize = 11f; gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(scoreColor(score))
        })
        right.addView(progressBar(score / 100.0, scoreColor(score), 6))
    } else {
        right.addView(TextView(this).apply {
            text = "—"; textSize = Design.TEXT_HEADING; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
        })
        right.addView(TextView(this).apply {
            text = "DATI INSUFF."; textSize = 11f; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
        })
    }
    r.addView(right)
    parent.addView(r)
}

fun MainActivity.searchHealthy(query: String, minScore: Int = -1, title: String = "«$query»") {
    openScreen(title.take(30)) { body, _ ->
        body.addView(loadingView("Cerco «$query» su Open Food Facts…"))
        io.execute {
            val res = runCatching { OpenFoodFacts.search(query) }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                body.removeAllViews()
                val all = res.getOrNull().orEmpty()
                if (res.isFailure) {
                    hintLabel(body, "Non riesco a cercare: controlla la connessione e riprova.")
                    body.addView(primaryButton("Riprova") { pop(); searchHealthy(query, minScore, title) })
                    return@runOnUiThread
                }
                if (all.isEmpty()) {
                    hintLabel(body, "Nessun prodotto trovato per «$query». Prova con un nome più semplice, es. «yogurt» invece della marca.")
                    return@runOnUiThread
                }
                hintLabel(body, "Ordinati dal più sano · dati Open Food Facts")
                var onlyHealthy = minScore >= 0
                val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                fun fill() {
                    listBox.removeAllViews()
                    val shown = all.filter {
                        val s = HealthScore.score(it)
                        when {
                            minScore >= 0 -> s != null && s > minScore
                            onlyHealthy -> s != null && s >= 70
                            else -> true
                        }
                    }
                    if (shown.isEmpty()) {
                        hintLabel(listBox, if (minScore >= 0) "Nessuna alternativa più sana trovata con dati completi."
                        else "Nessun prodotto da 70 in su con dati completi. Togli il filtro per vederli tutti.")
                    }
                    shown.forEach { p ->
                        productRow(listBox, p.name, listOf(p.brand, p.quantity).filter { it.isNotBlank() }.joinToString(" · "),
                            p.imageUrl, HealthScore.score(p)) { lookupProduct(p.barcode) }
                    }
                }
                if (minScore < 0) {
                    val toggleRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke))
                        setPadding(dp(14), dp(8), dp(14), dp(8))
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                        minimumHeight = dp(Design.TOUCH_MIN)
                    }
                    toggleRow.addView(TextView(this).apply {
                        text = "Solo prodotti sani (70+)"; textSize = Design.TEXT_BODY
                        setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    })
                    toggleRow.addView(Switch(this).apply {
                        contentDescription = "Solo prodotti sani, punteggio da 70 in su"
                        setOnCheckedChangeListener { _, on -> onlyHealthy = on; fill() }
                    })
                    body.addView(toggleRow)
                }
                body.addView(listBox)
                fill()
            }
        }
    }
}

/** Scheda punteggio dentro la pagina prodotto: anello testuale, fascia, positivi e negativi, alternative. */
fun MainActivity.healthScoreCard(parent: LinearLayout, p: OpenFoodFacts.Product) {
    HealthyHistory.remember(this, p)
    val score = HealthScore.score(p)
    sectionLabel(parent, "PUNTEGGIO SALUTE")
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke))
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    }
    if (score != null) {
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(dp(84), -2)
        }
        left.addView(TextView(this).apply {
            text = score.toString(); textSize = 36f; gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(scoreColor(score))
        })
        left.addView(TextView(this).apply {
            text = "su 100"; textSize = Design.TEXT_CAPTION; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
        })
        card.addView(left)
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) }
        }
        right.addView(TextView(this).apply {
            text = HealthScore.band(score); textSize = Design.TEXT_HEADING
            setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(scoreColor(score))
        })
        right.addView(progressBar(score / 100.0, scoreColor(score), 8))
        right.addView(TextView(this).apply {
            text = "Nutri-Score ${p.nutriScore.uppercase()} · NOVA ${p.nova} · ${maxOf(p.additives.size, p.additivesN)} additivi"
            textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted))
        })
        card.addView(right)
    } else {
        card.addView(TextView(this).apply {
            text = "Dati insufficienti per il punteggio: manca " + listOfNotNull(
                if (p.nutriScore.isEmpty()) "il Nutri-Score" else null,
                if (p.nova !in 1..4) "il grado di lavorazione" else null,
                if (maxOf(p.additives.size, p.additivesN) < 0) "il numero di additivi" else null
            ).joinToString(", ") + "."
            textSize = Design.TEXT_BODY; setTextColor(col(R.color.muted))
        })
    }
    parent.addView(card)

    val pos = HealthScore.positives(p); val neg = HealthScore.negatives(p)
    if (pos.isNotEmpty()) {
        sectionLabel(parent, "POSITIVI")
        pos.forEach { hintLabel(parent, "✓  $it") }
    }
    if (neg.isNotEmpty()) {
        sectionLabel(parent, "NEGATIVI")
        neg.forEach { hintLabel(parent, "✗  $it") }
    }
    if (score != null && score < 80) {
        parent.addView(secondaryButton("🥗  Alternative più sane") {
            val words = p.name.split(Regex("\\s+")).filter { it.length > 2 }.take(3).joinToString(" ")
            searchHealthy(words.ifBlank { p.name }, minScore = score, title = "Alternative più sane")
        })
    }
}
