package com.micmax.cibo

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// ======================= Ricette =======================

object GialloZafferano {
    fun searchUrl(q: String) = "https://www.giallozafferano.it/ricerca-ricette/" + java.net.URLEncoder.encode(q.trim(), "UTF-8").replace("+", "%20") + "/"
}

fun MainActivity.openRecipes() {
    openScreen("Ricette") { body, scr ->
        fun render() {
            body.removeAllViews()
            val list = Recipes.load(this)
            sectionLabel(body, "NUOVA RICETTA")
            listRow(body, "🔎", "Cerca su Giallo Zafferano", "Si apre qui: con un tocco la salvi nelle tue ricette") {
                val et = field("Cosa vuoi cucinare? (es. carbonara)", null)
                MaterialAlertDialogBuilder(this).setTitle("Giallo Zafferano").setView(form(et)).setPositiveButton("Cerca") { _, _ ->
                    val q = et.text.toString().trim()
                    openRecipeWeb(if (q.isBlank()) "https://www.giallozafferano.it/" else GialloZafferano.searchUrl(q))
                }.setNegativeButton("Annulla", null).show()
            }
            listRow(body, "🌐", "Salva da un altro sito", "Apri la pagina di una ricetta e tocca «Salva ricetta»") { openRecipeWeb("https://www.google.com/search?q=" + java.net.URLEncoder.encode("ricetta", "UTF-8")) }
            listRow(body, "✏️", "Scrivila tu", "Titolo, ingredienti e passaggi") { editRecipe(null) }
            listRow(body, "✨", "Crea con AI", if (AiKeys.ready(this).isEmpty()) "Serve chiave Groq, Gemini, NVIDIA o OpenRouter" else "Ricette veloci in base a calorie, obiettivo e preferenze") { createRecipeWithAI() }
            listRow(body, "📅", "Menu della settimana con AI", if (AiKeys.ready(this).isEmpty()) "Serve chiave Groq, Gemini, NVIDIA o OpenRouter" else "Genera pranzi e cene bilanciati per i tuoi obiettivi") { generateWeeklyMenuAI() }
            if (list.isEmpty()) { emptyState(body, "🍳", "Ancora nessuna ricetta", "Salvale da Giallo Zafferano o da altri siti, oppure scrivile tu (in alto). Quelle di Web Launcher si portano qui dalle impostazioni → «Importa»."); return }
            sectionLabel(body, "LE MIE RICETTE · ${list.size}")
            list.forEach { r ->
                listRow(body, "🍳", r.title, listOf(r.time, r.servings.takeIf { it.isNotBlank() }?.let { "$it porzioni" }).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "${r.ingredients.size} ingredienti" },
                    onLong = { recipeMenu(r) }, onMenu = { recipeMenu(r) }) { showRecipe(r) }
            }
        }
        scr.refresh = { render() }
        render()
    }
}

private fun MainActivity.recipeMenu(r: Recipe) {
    MaterialAlertDialogBuilder(this).setTitle(r.title).setItems(arrayOf("Apri", "Modifica", "Adatta con AI", "Elimina")) { _, w ->
        when (w) {
            0 -> showRecipe(r)
            1 -> editRecipe(r)
            2 -> adaptRecipeWithAI(r)
            3 -> MaterialAlertDialogBuilder(this).setTitle("Eliminare «${r.title}»?").setPositiveButton("Elimina") { _, _ ->
                Recipes.remove(this, r.id); refreshTop()
                undoBar("Ricetta eliminata: ${r.title}") { Recipes.add(this, r); refreshTop() }
            }.setNegativeButton("Annulla", null).show()
        }
    }.show()
}

/** Scrivere o modificare una ricetta: un ingrediente o un passaggio per riga. */
fun MainActivity.editRecipe(r: Recipe?) {
    var save: () -> Unit = {}
    openScreen(if (r == null) "Nuova ricetta" else "Modifica ricetta", "Salva", { save() }) { body, scr ->
        val title = field("Titolo", r?.title)
        val servings = field("Per quante persone", r?.servings, number = true)
        val time = field("Tempo (es. 30 min)", r?.time)
        val ing = field("Ingredienti: uno per riga", r?.ingredients?.joinToString("\n"), multiline = true)
        val steps = field("Procedimento: un passaggio per riga", r?.steps?.joinToString("\n"), multiline = true)
        // bozza automatica (1.10.0): chiudere per sbaglio non perde il testo
        val draft = DraftForm(this, if (r == null) "ricetta_nuova" else "ricetta_${r.id}",
            listOf("titolo" to title, "porzioni" to servings, "tempo" to time, "ingredienti" to ing, "passaggi" to steps))
        draftHint(body, draft.restored)
        listOf(title, servings, time, ing, steps).forEach { body.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }) }
        hintLabel(body, "La bozza si salva da sola mentre scrivi: se esci senza salvare, la ritrovi qui.")
        save = {
            if (title.text.toString().isBlank()) toast("Scrivi il titolo")
            else {
                val n = Recipes.new(title.text.toString(), servings.text.toString(), time.text.toString(), ing.text.toString().lines(), steps.text.toString().lines(), r?.url.orEmpty(), r?.image)
                Recipes.add(this, if (r != null) n.copy(id = r.id, saved = r.saved) else n)
                draft.done()
                pop(); refreshTop(); toast("✓ Ricetta salvata: ${n.title}")
            }
        }
        scr.back = {
            if (!draft.isDirty()) false
            else {
                MaterialAlertDialogBuilder(this).setTitle("Uscire senza salvare?")
                    .setMessage("La bozza resta salvata: riaprendo questa ricetta ritrovi il testo.")
                    .setPositiveButton("Esci, tieni la bozza") { _, _ -> pop() }
                    .setNeutralButton("Scarta la bozza") { _, _ -> draft.done(); pop() }
                    .setNegativeButton("Continua a scrivere", null).show()
                true
            }
        }
    }
}

fun MainActivity.showRecipe(r: Recipe) {
    openScreen(r.title.take(30)) { body, _ ->
        r.image?.let { img ->
            body.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = roundBg(col(R.color.stroke), 14); clipToOutline = true; Img.load(img, this) },
                LinearLayout.LayoutParams(-1, dp(190)).apply { setMargins(dp(6), 0, dp(6), dp(8)) })
        }
        body.addView(TextView(this).apply { text = r.title; textSize = Design.TEXT_HEADING; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)); setPadding(dp(8), 0, dp(8), dp(4)) })
        body.addView(TextView(this).apply {
            text = listOf(r.time, r.servings.takeIf { it.isNotBlank() }?.let { "$it porzioni" } ?: "").filter { it.isNotBlank() }.joinToString(" · ")
            textSize = Design.TEXT_BODY; setTextColor(col(R.color.muted)); setPadding(dp(8), 0, dp(8), dp(8))
        })
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), 0, dp(6), 0) }
        btns.addView(MaterialButton(this).apply { text = "Modalità cucina"; isAllCaps = false; layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) }; setOnClickListener { cookingMode(r) } })
        btns.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "🛒 Alla lista"; isAllCaps = false; layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnClickListener {
                val checked = BooleanArray(r.ingredients.size) { true }
                MaterialAlertDialogBuilder(this@showRecipe).setTitle("Cosa ti manca?").setMultiChoiceItems(r.ingredients.toTypedArray(), checked) { _, i, c -> checked[i] = c }
                    .setPositiveButton("Aggiungi") { _, _ -> toast("Aggiunte ${Plan.addToShopping(this@showRecipe, r.ingredients.filterIndexed { i, _ -> checked[i] })} voci alla spesa") }.setNegativeButton("Annulla", null).show()
            }
        })
        body.addView(btns)
        sectionLabel(body, "INGREDIENTI · ${r.ingredients.size}")
        r.ingredients.forEach { ing -> body.addView(CheckBox(this).apply { text = ing; textSize = Design.TEXT_TITLE; setTextColor(col(R.color.text)); setPadding(dp(4), dp(2), 0, dp(2)) }) }
        sectionLabel(body, "PROCEDIMENTO")
        r.steps.forEachIndexed { i, st -> body.addView(TextView(this).apply { text = "${i + 1}.  $st"; textSize = Design.TEXT_TITLE; setTextColor(col(R.color.text)); setLineSpacing(0f, 1.2f); setPadding(dp(10), dp(6), dp(8), dp(6)) }) }
        if (r.url.isNotBlank()) body.addView(TextView(this).apply {
            text = "Fonte: ${r.url.substringAfter("://").substringBefore('/')} ›"; textSize = Design.TEXT_BODY; setPadding(dp(10), dp(14), 0, 0); setTextColor(col(R.color.accent))
            setOnClickListener { openRecipeWeb(r.url) }
        })
    }
}

/** Passo dopo passo, con testo grande e lo schermo sempre acceso; il 🔊 legge il passaggio ad alta voce. */
fun MainActivity.cookingMode(r: Recipe) {
    if (r.steps.isEmpty()) { toast("Questa ricetta non ha passaggi"); return }
    var step = 0
    val dialog = androidx.appcompat.app.AppCompatDialog(this, R.style.Theme_Cibo)
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF111317.toInt()); setPadding(dp(22), dp(20), dp(22), dp(20)) }
    val counter = TextView(this).apply { textSize = Design.TEXT_TITLE; setTextColor(0xFF9AA0A8.toInt()) }
    val stepText = TextView(this).apply { textSize = Design.TEXT_HERO; setTextColor(android.graphics.Color.WHITE); setLineSpacing(0f, 1.25f) }
    val scroll = android.widget.ScrollView(this).apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f); addView(stepText) }
    fun show() { counter.text = "Passaggio ${step + 1} di ${r.steps.size} · ${r.title}"; stepText.text = r.steps[step] }
    val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    fun big(label: String, on: () -> Unit) = nav.addView(MaterialButton(this).apply {
        text = label; textSize = Design.TEXT_HEADING; isAllCaps = false; layoutParams = LinearLayout.LayoutParams(0, dp(72), 1f).apply { setMargins(dp(4), 0, dp(4), 0) }; setOnClickListener { on() }
    })
    big("‹ Indietro") { if (step > 0) { step--; show() } }
    big("Leggi") { speak(r.steps[step]) }
    big("Avanti ›") { if (step < r.steps.lastIndex) { step++; show() } else { stopSpeaking(); dialog.dismiss(); toast("Buon appetito!") } }
    root.addView(counter); root.addView(scroll); root.addView(nav)
    dialog.setContentView(root)
    dialog.window?.apply { setLayout(-1, -1); addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    dialog.setOnDismissListener { stopSpeaking() }
    dialog.show()
    show()
}

/** Naviga un sito di ricette; «Salva ricetta» legge la ricetta dalla pagina (formato schema.org, senza AI). */
@SuppressLint("SetJavaScriptEnabled")
fun MainActivity.openRecipeWeb(startUrl: String) {
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
    val scr = Scr(root)
    val web = WebView(this)
    keepChosenTheme()   // la prima pagina web rimette il tema del telefono: si torna a quello scelto
    web.settings.javaScriptEnabled = true; web.settings.domStorageEnabled = true
    web.webViewClient = WebViewClient()
    fun save() {
        val url = web.url.orEmpty()
        web.evaluateJavascript("JSON.stringify(Array.from(document.querySelectorAll('script[type=\"application/ld+json\"]')).map(function(s){return s.textContent}))") { raw ->
            val blocks = runCatching { org.json.JSONArray(org.json.JSONTokener(raw).nextValue() as String) }.getOrNull()?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
            val r = RecipeLd.parse(blocks, url)
            if (r == null) toast("In questa pagina non trovo una ricetta: aprine una e riprova")
            else if (Recipes.load(this).any { it.url == url }) toast("L'hai già salvata")
            else { Recipes.add(this, r); toast("✓ Salvata: ${r.title.take(40)}"); MaterialAlertDialogBuilder(this).setTitle("Ricetta salvata").setMessage(r.title).setPositiveButton("Aprila") { _, _ -> pop(); showRecipe(r) }.setNegativeButton("Continua a cercare", null).show() }
        }
    }
    root.addView(header("Ricette dal web", "💾 Salva ricetta", { save() }, onBack = { if (web.canGoBack()) web.goBack() else pop() }))
    root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
    scr.back = { if (web.canGoBack()) { web.goBack(); true } else false }
    scr.onClose = { runCatching { web.stopLoading(); web.destroy() } }
    push(scr)
    web.loadUrl(startUrl)
}

// ======================= Menu della settimana =======================

fun MainActivity.openMenu() {
    openScreen("Menu della settimana", "Spesa", { menuToShopping() }, actionDesc = "Manda il menu alla lista della spesa") { body, scr ->
        fun render() {
            body.removeAllViews()
            val menu = Plan.menu(this); val recipes = Recipes.load(this)
            hintLabel(body, "Scegli cosa cucinare ogni giorno: il menu resta uguale ogni settimana finché non lo cambi. «Spesa» mette gli ingredienti nella lista.")
            if (recipes.isEmpty()) { hintLabel(body, "Prima servono delle ricette: aggiungile da Ricette."); return }
            Plan.DAYS.forEachIndexed { d, day ->
                sectionLabel(body, day.uppercase() + if (d == Plan.todayIndex()) " · OGGI" else "")
                Plan.MENU_MEALS.forEach { (mk, ml) ->
                    val r = menu[Plan.menuKey(d, mk)]?.let { id -> recipes.firstOrNull { it.id == id } }
                    listRow(body, if (mk == "pranzo") "🍝" else "🍽", ml, r?.title ?: "Scegli una ricetta",
                        onLong = { if (r != null) showRecipe(r) },
                        onMenu = if (r == null) null else ({
                            MaterialAlertDialogBuilder(this).setTitle("$day · $ml").setItems(arrayOf("Apri la ricetta", "Togli dal menu")) { _, w ->
                                if (w == 0) showRecipe(r)
                                else {
                                    val before = Plan.menu(this)
                                    Plan.saveMenu(this, before - Plan.menuKey(d, mk)); render()
                                    undoBar("Tolti dal menu: ${r.title} ($day $ml)") { Plan.saveMenu(this, before); render() }
                                }
                            }.show()
                        })) {
                        val names = listOf("— Niente —") + recipes.map { it.title }
                        MaterialAlertDialogBuilder(this).setTitle("$day · $ml").setItems(names.toTypedArray()) { _, w ->
                            val m = Plan.menu(this).toMutableMap()
                            if (w == 0) m.remove(Plan.menuKey(d, mk)) else m[Plan.menuKey(d, mk)] = recipes[w - 1].id
                            Plan.saveMenu(this, m); render()
                        }.show()
                    }
                }
            }
        }
        scr.refresh = { render() }
        render()
    }
}

private fun MainActivity.menuToShopping() {
    val menu = Plan.menu(this); val recipes = Recipes.load(this)
    val used = menu.values.distinct().mapNotNull { id -> recipes.firstOrNull { it.id == id } }
    if (used.isEmpty()) { toast("Il menu è vuoto"); return }
    val n = Plan.addToShopping(this, used.flatMap { it.ingredients })
    toast("Aggiunte $n voci alla spesa"); openShopping()
}

// ======================= Spesa =======================

fun MainActivity.openShopping() {
    openScreen("Lista della spesa", "Condividi", { shareList() }) { body, scr ->
        fun render() {
            body.removeAllViews()
            val items = Plan.shopping(this)
            val et = field("Aggiungi: latte, pane…", null)
            et.setSingleLine(); et.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            DraftForm(this, "spesa_nuova_voce", listOf("testo" to et))
            fun add() {
                val t = et.text.toString().trim()
                if (t.isNotEmpty()) { Plan.addToShopping(this, listOf(t)); et.setText(""); toast("Aggiunto alla spesa: $t"); render() }
            }
            et.setOnEditorActionListener { _, _, _ -> add(); true }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(MaterialButton(this).apply { text = "＋"; setOnClickListener { add() } })
            body.addView(row)
            if (items.isEmpty()) { hintLabel(body, "La lista è vuota. Dalle ricette con «Alla lista», dal Menu con «Spesa», oppure scrivi qui sopra."); return }
            items.sortedBy { it.done }.forEach { it0 ->
                fun removeItem() {
                    val before = Plan.shopping(this)
                    Plan.saveShopping(this, before.filter { it.id != it0.id }); render()
                    undoBar("Voce tolta dalla spesa: ${it0.text}") { Plan.saveShopping(this, before); render() }
                }
                body.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(CheckBox(this@openShopping).apply {
                        text = it0.text; textSize = Design.TEXT_TITLE; isChecked = it0.done; setTextColor(col(if (it0.done) R.color.muted else R.color.text))
                        paintFlags = if (it0.done) paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG else paintFlags and android.graphics.Paint.STRIKE_THRU_TEXT_FLAG.inv()
                        setPadding(dp(4), dp(8), 0, dp(8)); minimumHeight = dp(Design.TOUCH_MIN)
                        setOnCheckedChangeListener { _, on -> Plan.saveShopping(this@openShopping, Plan.shopping(this@openShopping).map { if (it.id == it0.id) it.copy(done = on) else it }); render() }
                        setOnLongClickListener { removeItem(); true }
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(TextView(this@openShopping).apply {
                        text = "⋯"; textSize = Design.TEXT_HEADING; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
                        contentDescription = "Altre azioni: ${it0.text}"
                        pressable(Design.RADIUS_PILL)
                        setOnClickListener {
                            MaterialAlertDialogBuilder(this@openShopping).setTitle(it0.text)
                                .setItems(arrayOf(if (it0.done) "Segna da prendere" else "Segna preso", "Togli dalla lista")) { _, w ->
                                    if (w == 0) { Plan.saveShopping(this@openShopping, Plan.shopping(this@openShopping).map { if (it.id == it0.id) it.copy(done = !it0.done) else it }); render() }
                                    else removeItem()
                                }.show()
                        }
                    }, LinearLayout.LayoutParams(dp(Design.TOUCH_MIN), dp(Design.TOUCH_MIN)))
                })
            }
            if (items.any { it.done }) body.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Togli quelli presi"; isAllCaps = false
                setOnClickListener {
                    val before = Plan.shopping(this@openShopping); val n = before.count { it.done }
                    Plan.saveShopping(this@openShopping, before.filter { !it.done }); render()
                    undoBar("Tolte $n voci prese dalla spesa") { Plan.saveShopping(this@openShopping, before); render() }
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            hintLabel(body, "Con ⋯ (o tenendo premuta una voce) la togli dalla lista; se sbagli, Annulla la rimette.")
        }
        scr.refresh = { render() }
        render()
    }
}

private fun MainActivity.shareList() {
    val items = Plan.shopping(this).filter { !it.done }
    if (items.isEmpty()) { toast("Non c'è niente da condividere"); return }
    val text = "🛒 Lista della spesa\n" + items.joinToString("\n") { "☐ " + it.text }
    MaterialAlertDialogBuilder(this).setTitle("Condividi la lista").setItems(arrayOf("Con un'altra app (WhatsApp, note…)", "Con Web Launcher")) { _, w ->
        if (w == 0) shareText(text) else shareText(text, "com.weblauncher.app")
    }.show()
}

// ======================= Ricetta creata con AI =======================

fun MainActivity.createRecipeWithAI() {
    if (AiKeys.ready(this).isEmpty()) {
        aiSettings { refreshTop() }
        return
    }
    val target = Food.targets(this)
    val remaining = target?.let { t ->
        val today = Food.totals(Food.day(Food.load(this), Food.dayKey(System.currentTimeMillis())))
        (t.kcal - today.kcal).toInt().coerceAtLeast(200)
    }
    val goalName = Nutrition.GOALS.firstOrNull { it.first == Food.profile(this).goal }?.second ?: "mantenere"
    val avoid = Food.avoid(this).joinToString(", ").ifBlank { "nessuno" }

    val kcalEt = field("Calorie per porzione", remaining?.toString() ?: "500", number = true)
    val prefs = arrayOf("Veloce (max 25 min)", "Poco sporco / pochi piatti", "Vegetariano", "Più proteine", "Budget basso")
    val checked = BooleanArray(prefs.size) { false }
    val box = form(kcalEt)
    box.addView(TextView(this).apply { text = "Preferenze (facoltative)"; textSize = Design.TEXT_BODY; setTextColor(col(R.color.muted)); setPadding(0, dp(12), 0, dp(4)) })
    prefs.forEachIndexed { i, label ->
        box.addView(CheckBox(this).apply { text = label; isChecked = checked[i]; setOnCheckedChangeListener { _, on -> checked[i] = on } })
    }
    box.addView(TextView(this).apply { text = "Allergeni da evitare: $avoid"; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); setPadding(0, dp(8), 0, 0) })

    MaterialAlertDialogBuilder(this).setTitle("Crea ricette con AI")
        .setMessage("Genero 2-3 ricette semplici e veloci per il tuo obiettivo ($goalName).")
        .setView(box)
        .setPositiveButton("Genera") { _, _ ->
            val kcal = Calc.num(kcalEt.text.toString())?.toInt() ?: 500
            val selected = prefs.filterIndexed { i, _ -> checked[i] }
            fun run() {
                toast("Creo le ricette…")
                io.execute {
                    val res = runCatching { generateRecipeOptionsAI(kcal, goalName, selected, avoid) }
                    runOnUiThread {
                        if (isFinishing) return@runOnUiThread
                        val options = res.getOrNull()
                        if (options.isNullOrEmpty()) errorDialog("Non riesco a creare le ricette", res.exceptionOrNull()?.message) { run() }
                        else showRecipeOptions(options, kcal)
                    }
                }
            }
            run()
        }.setNegativeButton("Annulla", null).show()
}

private fun MainActivity.generateRecipeOptionsAI(kcal: Int, goal: String, prefs: List<String>, avoid: String): List<Recipe> {
    val prefText = if (prefs.isEmpty()) "nessuna preferenza speciale" else prefs.joinToString(", ")
    val system = """Sei un nutrizionista italiano. Crea 3 ricette diverse, semplici e veloci (massimo 30 minuti, meglio se sotto i 25), con alimenti facili da trovare e cucinare (uova, pasta, riso, verdure di stagione, pollo, tonno in scatola, legumi, yogurt, formaggio, pane, ecc.).
Obiettivo: $goal. Circa $kcal calorie per porzione.
Preferenze: $prefText.
Evita questi allergeni/ingredienti: $avoid.
Per ogni ricetta indica anche una stima di proteine, carboidrati e grassi in grammi per porzione.
Rispondi SOLO con un array JSON valido di 3 oggetti, niente altro testo:
[{"titolo":"Nome","porzioni":"2","tempo":"20 min","kcal":$kcal,"protein":25,"carbs":40,"fat":15,"ingredienti":["200 g pasta","2 uova"],"passaggi":["Cuoci la pasta","Prepara il condimento"]}]"""
    val history = listOf("user" to system)
    val text = CoachAi.ask(this, history, maxTokens = 1400, area = AiArea.FOOD).getOrThrow()
    val arrText = Regex("""\[[\s\S]*\]""").find(text)?.value ?: error("formato non valido")
    val arr = org.json.JSONArray(arrText)
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val ings = o.optJSONArray("ingredienti")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        val steps = o.optJSONArray("passaggi")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        val extra = buildString {
            val k = o.optInt("kcal", kcal)
            val p = o.optInt("protein", 0)
            val c = o.optInt("carbs", 0)
            val f = o.optInt("fat", 0)
            if (k > 0 || p > 0) append("Stima: $k kcal · P $p g · C $c g · G $f g")
        }
        Recipes.new(
            o.optString("titolo", "Ricetta AI").trim(),
            o.optString("porzioni", "2"),
            o.optString("tempo", "25 min"),
            if (extra.isNotBlank()) listOf(extra) + ings else ings,
            steps
        )
    }
}

private fun MainActivity.showRecipeOptions(options: List<Recipe>, kcal: Int) {
    val titles = options.map { "${it.title} · ${it.time}" }.toTypedArray()
    MaterialAlertDialogBuilder(this).setTitle("Scegli una ricetta")
        .setItems(titles) { _, w ->
            val r = options[w]
            Recipes.add(this, r)
            toast("✓ Salvata: ${r.title}")
            afterRecipeSaved(r)
            showRecipe(r)
            refreshTop()
        }
        .setNegativeButton("Annulla", null)
        .show()
}

private fun MainActivity.afterRecipeSaved(r: Recipe) {
    MaterialAlertDialogBuilder(this).setTitle("Ricetta salvata")
        .setMessage("Vuoi fare altro con «${r.title}»?")
        .setItems(arrayOf("Aggiungi al menu della settimana", "Aggiungi ingredienti alla spesa", "Niente, grazie")) { _, w ->
            when (w) {
                0 -> pickMenuSlotFor(r)
                1 -> {
                    val n = Plan.addToShopping(this, r.ingredients.filter { !it.startsWith("Stima:") })
                    toast("Aggiunte $n voci alla spesa")
                }
            }
        }.show()
}

private fun MainActivity.pickMenuSlotFor(r: Recipe) {
    val slots = mutableListOf<Pair<Int, String>>()
    val labels = mutableListOf<String>()
    Plan.DAYS.forEachIndexed { d, day ->
        Plan.MENU_MEALS.forEach { (mk, ml) ->
            slots += d to mk
            labels += "$day · $ml"
        }
    }
    MaterialAlertDialogBuilder(this).setTitle("Dove metterla nel menu?")
        .setItems(labels.toTypedArray()) { _, w ->
            val (d, mk) = slots[w]
            val m = Plan.menu(this).toMutableMap()
            m[Plan.menuKey(d, mk)] = r.id
            Plan.saveMenu(this, m)
            toast("✓ Aggiunta al menu")
        }.show()
}

fun MainActivity.generateWeeklyMenuAI() {
    if (AiKeys.ready(this).isEmpty()) {
        aiSettings { refreshTop() }
        return
    }
    val target = Food.targets(this)?.kcal ?: 1800
    val goalName = Nutrition.GOALS.firstOrNull { it.first == Food.profile(this).goal }?.second ?: "mantenere"
    MaterialAlertDialogBuilder(this).setTitle("Menu della settimana con AI")
        .setMessage("Genero 14 pasti (pranzo + cena per 7 giorni) semplici, variati e circa ${target / 2} kcal a pasto per l'obiettivo «$goalName». Le ricette vengono salvate e messe nel menu.")
        .setPositiveButton("Genera") { _, _ ->
            fun run() {
                toast("Creo il menu… può richiedere un po'")
                io.execute {
                    val res = runCatching { generateWeeklyAI(target, goalName) }
                    runOnUiThread {
                        if (isFinishing) return@runOnUiThread
                        val count = res.getOrNull()
                        if (count == null) errorDialog("Non riesco a creare il menu", res.exceptionOrNull()?.message) { run() }
                        else {
                            toast("✓ Menu creato con $count ricette")
                            openMenu()
                        }
                    }
                }
            }
            run()
        }.setNegativeButton("Annulla", null).show()
}

private fun MainActivity.generateWeeklyAI(dailyKcal: Int, goal: String): Int {
    val mealKcal = (dailyKcal / 2).coerceIn(350, 900)
    val system = """Sei un nutrizionista. Crea un menu di 7 giorni (pranzo e cena) con ricette italiane semplici e veloci (max 30 min, ingredienti facili).
Obiettivo: $goal. Ogni pasto circa $mealKcal kcal. Varia proteine, verdure e carboidrati. Evita ripetizioni.
Rispondi SOLO con un array JSON di 14 oggetti in ordine: Lun pranzo, Lun cena, Mar pranzo, ... Dom cena.
Ogni oggetto: {"giorno":"Lunedì","pasto":"pranzo","titolo":"Nome","porzioni":"2","tempo":"25 min","ingredienti":["..."],"passaggi":["..."]}
Niente altro testo."""
    val text = CoachAi.ask(this, listOf("user" to system), maxTokens = 2200, area = AiArea.FOOD).getOrThrow()
    val arrText = Regex("""\[[\s\S]*\]""").find(text)?.value ?: error("formato non valido")
    val arr = org.json.JSONArray(arrText)
    val menu = Plan.menu(this).toMutableMap()
    var saved = 0
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val ings = o.optJSONArray("ingredienti")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        val steps = o.optJSONArray("passaggi")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        val r = Recipes.new(o.optString("titolo", "Pasto AI"), o.optString("porzioni", "2"), o.optString("tempo", "30 min"), ings, steps)
        Recipes.add(this, r)
        val dayName = o.optString("giorno", "")
        val meal = o.optString("pasto", "pranzo").lowercase()
        val d = Plan.DAYS.indexOfFirst { it.equals(dayName, true) }
        if (d >= 0 && meal in listOf("pranzo", "cena")) {
            menu[Plan.menuKey(d, meal)] = r.id
            saved++
        }
    }
    Plan.saveMenu(this, menu)
    return saved
}

fun MainActivity.adaptRecipeWithAI(r: Recipe) {
    if (AiKeys.ready(this).isEmpty()) {
        aiSettings { refreshTop() }
        return
    }
    val opts = arrayOf("Meno calorie", "Più proteine", "Versione più veloce", "Vegetariana", "Più semplice / meno ingredienti")
    MaterialAlertDialogBuilder(this).setTitle("Adatta «${r.title}»")
        .setItems(opts) { _, w ->
            fun run() {
                toast("Adatto la ricetta…")
                io.execute {
                    val res = runCatching { adaptRecipeAI(r, opts[w]) }
                    runOnUiThread {
                        if (isFinishing) return@runOnUiThread
                        val nr = res.getOrNull()
                        if (nr == null) errorDialog("Non riesco ad adattare la ricetta", res.exceptionOrNull()?.message) { run() }
                        else {
                            Recipes.add(this, nr)
                            toast("✓ Nuova versione salvata: ${nr.title}")
                            showRecipe(nr)
                            refreshTop()
                        }
                    }
                }
            }
            run()
        }.show()
}

private fun MainActivity.adaptRecipeAI(r: Recipe, change: String): Recipe {
    val system = """Adatta questa ricetta italiana: ${r.title}.
Ingredienti: ${r.ingredients.joinToString("; ")}
Passaggi: ${r.steps.joinToString("; ")}
Richiesta: $change.
Mantieni la ricetta semplice, veloce e con ingredienti facili.
Rispondi SOLO con JSON:
{"titolo":"Nome (adattata)","porzioni":"${r.servings}","tempo":"${r.time}","ingredienti":["..."],"passaggi":["..."]}"""
    val text = CoachAi.ask(this, listOf("user" to system), maxTokens = 800, area = AiArea.FOOD).getOrThrow()
    val json = Regex("""\{[\s\S]*\}""").find(text)?.value ?: error("formato non valido")
    val o = org.json.JSONObject(json)
    val ings = o.optJSONArray("ingredienti")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
    val steps = o.optJSONArray("passaggi")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
    return Recipes.new(o.optString("titolo", r.title + " (AI)"), o.optString("porzioni", r.servings), o.optString("tempo", r.time), ings, steps)
}
