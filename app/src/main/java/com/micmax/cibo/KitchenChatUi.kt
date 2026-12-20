package com.micmax.cibo

import android.content.Context
import android.graphics.BitmapFactory
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.UUID

/**
 * Chat «AI per la cucina» (1.13.0): domande di cucina, foto del piatto con stima
 * correggibile e aggiunta al diario solo dopo conferma.
 *
 * Riusa quello che c'è già: servizi e chiavi BYOK ([AiKeys], cifrate con Keystore),
 * fallback tra servizi ([CoachAi.askKitchen]), fotocamera e compressione foto del
 * pasto ([MainActivity.takeMealPhoto], [mealPhotoBase64]), diario ([Food]) e
 * impostazioni AI ([openAiSettings]).
 *
 * Cronologia: solo testo (e stima) nelle preferenze «cucina_chat» più miniature
 * piccole in file privati dell'app (filesDir/kitchen_chat). La foto originale non
 * resta salvata, niente va in backup Android (vedi backup_rules) né nell'esportazione,
 * e le chiavi non entrano mai nella cronologia.
 */
object KitchenChatStore {
    private fun prefs(c: Context) = c.getSharedPreferences("cucina_chat", Context.MODE_PRIVATE)
    fun load(c: Context): MutableList<KitchenChat.Msg> =
        KitchenChat.parseHistory(prefs(c).getString("history", null)).toMutableList()

    fun save(c: Context, messages: List<KitchenChat.Msg>) =
        prefs(c).edit().putString("history", KitchenChat.historyJson(messages)).apply()

    fun thumbDir(c: Context) = File(c.filesDir, "kitchen_chat").apply { mkdirs() }
    fun thumbFile(c: Context, name: String) = File(thumbDir(c), name)

    /** Miniatura piccola (max 320 px) per ricordare la foto in cronologia. null se non si legge. */
    fun saveThumb(c: Context, photo: File): String? = runCatching {
        val bmp = decodeSampled(photo, 320) ?: return null
        val name = "thumb_${System.currentTimeMillis()}.jpg"
        thumbFile(c, name).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, it) }
        bmp.recycle()
        name
    }.getOrNull()

    fun clear(c: Context) {
        prefs(c).edit().remove("history").apply()
        runCatching { thumbDir(c).listFiles()?.forEach { it.delete() } }
    }
}

/** Legge una foto riducendola: anteprime e miniature non hanno bisogno dell'originale. */
fun decodeSampled(file: File, maxPx: Int): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > maxPx || bounds.outHeight / sample > maxPx) sample *= 2
    return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
}

fun MainActivity.openKitchenChat() {
    val messages = KitchenChatStore.load(this)
    var attachment: File? = null
    var visionConsent = false
    var visionWarn = false
    var busy = false
    var errorText: String? = null
    // porzione scelta per ogni scheda di stima (indice messaggio -> fattore)
    val portions = mutableMapOf<Int, Double>()

    openScreen("AI per la cucina", "⚙️", { aiSettings { refreshTop() } }, actionDesc = "Impostazioni AI") { body, scr ->
        val root = scr.view as LinearLayout
        val input = EditText(this).apply {
            hint = "Chiedi una ricetta, un menu, una sostituzione…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4; background = roundBg(col(R.color.card), 20, col(R.color.stroke))
            setPadding(dp(14), dp(10), dp(14), dp(10)); setTextColor(col(R.color.text))
            contentDescription = "Messaggio per l'AI di cucina"
        }
        // bozza automatica: il messaggio scritto a metà non si perde chiudendo la chat
        DraftForm(this, "chat_cucina", listOf("testo" to input))
        val footer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }

        fun scrollDown() { (body.parent as? android.widget.ScrollView)?.let { sv -> sv.post { sv.fullScroll(View.FOCUS_DOWN) } } }
        fun firstProvider() = AiKeys.ready(this).firstOrNull()

        lateinit var renderAll: () -> Unit
        lateinit var doSend: (String, File?, Boolean) -> Unit

        fun estimateCard(index: Int, msg: KitchenChat.Msg) {
            val est = msg.estimate ?: return
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundBg(col(R.color.ai_bg), Design.RADIUS_CARD)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(2), 0, dp(10)) }
            }
            card.addView(TextView(this).apply {
                text = "Stima dalla foto — controllala prima di salvarla"
                textSize = Design.TEXT_TITLE; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
            })
            card.addView(TextView(this).apply {
                text = KitchenChat.uncertaintyLabel(est) + if (est.note.isNotBlank()) "\n${est.note}" else ""
                textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); setPadding(0, dp(4), 0, dp(6))
            })
            if (est.kcal < 1) {
                card.addView(TextView(this).apply {
                    text = "Non ho riconosciuto cibo in questa foto, quindi non aggiungo niente al diario. Puoi riprovare con un'altra foto o scrivere il pasto a mano."
                    textSize = Design.TEXT_BODY; setTextColor(col(R.color.text))
                })
                card.addView(secondaryButton("Scrivi il pasto a mano") { addFoodDialog(null) })
                body.addView(card); return
            }
            if (msg.addedToDiary) {
                card.addView(TextView(this).apply {
                    text = "✓ " + KitchenChat.summary(est) + "\nAggiunto al diario."
                    textSize = Design.TEXT_BODY; setTextColor(col(R.color.text))
                })
                body.addView(card); return
            }
            var factor = portions[index] ?: 1.0
            val nameF = field("Piatto", est.name)
            val kcalF = field("Calorie (kcal)", "", number = true)
            val gramsF = field("Porzione (g) — facoltativo", "", number = true)
            val protF = field("Proteine (g)", "", number = true)
            val carbF = field("Carboidrati (g)", "", number = true)
            val fatF = field("Grassi (g)", "", number = true)
            fun fmt(v: Double) = if (v == v.toInt().toDouble()) "${v.toInt()}" else "%.1f".format(java.util.Locale.ITALIAN, v)
            fun fill() {
                val s = KitchenChat.scaled(est, factor)
                kcalF.setText(fmt(s.kcal)); gramsF.setText(if (s.grams > 0) fmt(s.grams) else "")
                protF.setText(fmt(s.protein)); carbF.setText(fmt(s.carbs)); fatF.setText(fmt(s.fat))
            }
            fill()
            if (est.ingredients.isNotEmpty()) card.addView(TextView(this).apply {
                text = "Ingredienti probabili: " + est.ingredients.joinToString(", ")
                textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted))
            })
            card.addView(TextView(this).apply {
                text = "Porzione:"; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); setPadding(0, dp(8), 0, dp(2))
            })
            val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val chipViews = ArrayList<TextView>()
            listOf(0.5 to "½", 1.0 to "1×", 1.5 to "1½", 2.0 to "2×").forEach { (f, label) ->
                val chip = TextView(this).apply {
                    text = label; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER
                    setPadding(dp(8), dp(12), dp(8), dp(12)); minimumHeight = dp(Design.TOUCH_MIN)
                    contentDescription = "Porzione $label"; pressable(Design.RADIUS_PILL)
                    setOnClickListener { factor = f; portions[index] = f; fill(); renderAll() }
                }
                chipViews += chip
                chips.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
            }
            chipViews.forEachIndexed { i, chip ->
                val on = listOf(0.5, 1.0, 1.5, 2.0)[i] == factor
                chip.setTextColor(if (on) col(R.color.onaccent) else col(R.color.text))
                chip.background = roundBg(if (on) col(R.color.ai) else col(R.color.card), Design.RADIUS_PILL, if (on) null else col(R.color.stroke))
            }
            card.addView(chips)
            listOf(nameF, kcalF, gramsF, protF, carbF, fatF).forEach { card.addView(it) }
            var meal = Food.mealNow()
            val mealBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                isAllCaps = false; minimumHeight = dp(Design.TOUCH_MIN)
                text = "Pasto: " + (Food.MEALS.firstOrNull { it.first == meal }?.second ?: meal) + " ▾"
                contentDescription = "Scegli il pasto per il diario"
                setOnClickListener {
                    MaterialAlertDialogBuilder(this@openKitchenChat).setTitle("Pasto")
                        .setItems(Food.MEALS.map { it.second }.toTypedArray()) { _, w ->
                            meal = Food.MEALS[w].first
                            text = "Pasto: " + Food.MEALS[w].second + " ▾"
                        }.show()
                }
            }
            card.addView(mealBtn)
            card.addView(primaryButton("Aggiungi al diario") {
                val edited = est.copy(
                    name = nameF.text.toString().trim(),
                    kcal = Calc.num(kcalF.text.toString()) ?: 0.0,
                    grams = Calc.num(gramsF.text.toString()) ?: 0.0,
                    protein = Calc.num(protF.text.toString()) ?: 0.0,
                    carbs = Calc.num(carbF.text.toString()) ?: 0.0,
                    fat = Calc.num(fatF.text.toString()) ?: 0.0,
                )
                val problem = KitchenChat.validate(edited)
                if (problem != null) { toast(problem); return@primaryButton }
                val mealLabel = Food.MEALS.firstOrNull { it.first == meal }?.second ?: meal
                MaterialAlertDialogBuilder(this)
                    .setTitle("Aggiungere al diario?")
                    .setMessage(KitchenChat.summary(edited) + "\nPasto: $mealLabel (oggi)\n\nÈ una stima dalla foto: nel diario finiscono questi valori, che hai controllato tu.")
                    .setPositiveButton("Sì, aggiungi") { _, _ ->
                        val entry = KitchenChat.diaryEntry(edited, meal, System.currentTimeMillis(), UUID.randomUUID().toString())
                        if (entry == null) { toast("Valori non validi: controllali e riprova"); return@setPositiveButton }
                        Food.add(this, entry)
                        messages[index] = msg.copy(estimate = edited, addedToDiary = true)
                        KitchenChatStore.save(this, messages)
                        toast("Pasto aggiunto: ${entry.name} · ${entry.kcal.toInt()} kcal")
                        renderAll()
                    }
                    .setNegativeButton("Annulla", null).show()
            })
            body.addView(card)
        }

        fun bubble(index: Int, msg: KitchenChat.Msg) {
            val mine = msg.role == "user"
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                    gravity = if (mine) Gravity.END else Gravity.START
                    setMargins(if (mine) dp(48) else 0, dp(4), if (mine) 0 else dp(48), dp(4))
                }
            }
            msg.thumb?.let { name ->
                val f = KitchenChatStore.thumbFile(this, name)
                decodeSampled(f, 480)?.let { bmp ->
                    col.addView(ImageView(this).apply {
                        setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP
                        contentDescription = "Foto del piatto allegata"
                        layoutParams = LinearLayout.LayoutParams(dp(180), dp(140)).apply {
                            gravity = Gravity.END; bottomMargin = dp(4)
                        }
                    })
                }
            }
            if (msg.text.isNotBlank()) col.addView(TextView(this).apply {
                text = msg.text; textSize = Design.TEXT_BODY; setTextIsSelectable(true)
                setTextColor(if (mine) col(R.color.onaccent) else col(R.color.text))
                background = roundBg(if (mine) col(R.color.ai) else col(R.color.card), 16, if (mine) null else col(R.color.stroke))
                setPadding(dp(14), dp(10), dp(14), dp(10))
            })
            if (!mine && !msg.provider.isNullOrBlank()) col.addView(TextView(this).apply {
                text = "Risposta di ${msg.provider}"; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted))
                setPadding(dp(6), dp(2), dp(6), 0)
            })
            body.addView(col)
            if (!mine) estimateCard(index, msg)
        }

        fun renderFooter() {
            footer.removeAllViews()
            val ready = AiKeys.ready(this)
            val first = ready.firstOrNull()
            // errore con Riprova: messaggio e allegato sono già tornati al loro posto
            errorText?.let { err ->
                footer.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.danger))
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(10), dp(6), dp(10), 0) }
                    addView(TextView(this@openKitchenChat).apply {
                        text = "Non sono riuscito a chiedere all'AI.\n$err\nIl messaggio e la foto sono ancora qui sotto: puoi riprovare."
                        textSize = Design.TEXT_BODY; setTextColor(col(R.color.danger))
                    })
                    addView(MaterialButton(this@openKitchenChat, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                        text = "Riprova"; isAllCaps = false; minimumHeight = dp(Design.TOUCH_MIN)
                        contentDescription = "Riprova a inviare lo stesso messaggio"
                        setOnClickListener { if (!busy) doSend(input.text.toString(), attachment, visionConsent) }
                    })
                })
            }
            // modello senza visione: niente invio a vuoto, si sceglie come procedere
            val savedModel = first?.let { AiKeys.model(this, it) }
            if (visionWarn && attachment != null && first != null && savedModel != null && !Coach.visionCapable(savedModel)) {
                val vision = Coach.visionModel(first, savedModel)
                footer.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = roundBg(col(R.color.ai_bg), Design.RADIUS_CARD)
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(10), dp(6), dp(10), 0) }
                    addView(TextView(this@openKitchenChat).apply {
                        text = "Il modello scelto ($savedModel su ${first.label}) non legge le foto, quindi la foto non è stata inviata.\n" +
                            "Puoi usare per questa foto il modello con visione $vision dello stesso servizio, oppure scegliere un modello con visione nelle impostazioni AI."
                        textSize = Design.TEXT_BODY; setTextColor(col(R.color.text))
                    })
                    addView(primaryButton("Usa $vision per questa foto") {
                        visionConsent = true; visionWarn = false
                        doSend(input.text.toString(), attachment, true)
                    })
                    addView(secondaryButton("Impostazioni AI") { aiSettings { refreshTop() } })
                })
            }
            // anteprima allegato, rimovibile prima dell'invio
            attachment?.let { file ->
                footer.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke))
                    setPadding(dp(10), dp(8), dp(6), dp(8))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(10), dp(6), dp(10), 0) }
                    decodeSampled(file, 160)?.let { bmp ->
                        addView(ImageView(this@openKitchenChat).apply {
                            setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP
                            contentDescription = "Anteprima della foto da inviare"
                        }, LinearLayout.LayoutParams(dp(56), dp(56)))
                    }
                    addView(TextView(this@openKitchenChat).apply {
                        text = "Foto allegata. Verrà compressa prima dell'invio e parte solo quando tocchi Invia."
                        textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); setPadding(dp(10), 0, dp(6), 0)
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(TextView(this@openKitchenChat).apply {
                        text = "✕"; textSize = Design.TEXT_HEADING; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
                        minimumWidth = dp(Design.TOUCH_MIN); minimumHeight = dp(Design.TOUCH_MIN)
                        contentDescription = "Togli la foto allegata"; pressable(Design.RADIUS_PILL)
                        setOnClickListener { attachment = null; visionConsent = false; visionWarn = false; renderFooter() }
                    })
                })
            }
            // chi riceve cosa, prima di inviare
            footer.addView(TextView(this).apply {
                text = when {
                    first == null -> "AI non attiva: per la chat serve la chiave di Groq, Google Gemini, NVIDIA o OpenRouter (piano gratuito). Tocca ⚙️ o il pulsante qui sopra."
                    busy -> "L'AI sta scrivendo…"
                    else -> {
                        val model = if (attachment != null) Coach.visionModel(first, AiKeys.model(this@openKitchenChat, first))
                        else AiKeys.model(this@openKitchenChat, first)
                        val what = if (attachment != null) "testo e foto vanno" else "il testo va"
                        "Tocca Invia: $what a ${first.label} (modello $model)" +
                            (if (ready.size > 1) "; se non risponde si prova il servizio successivo con la chiave" else "") +
                            ". Niente parte prima."
                    }
                }
                textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted))
                setPadding(dp(14), dp(6), dp(14), dp(2))
            })
        }

        renderAll = {
            body.removeAllViews()
            val ready = AiKeys.ready(this)
            if (ready.isEmpty()) {
                emptyState(body, "🤖", "AI per la cucina",
                    "Chat per ricette, menu e sostituzioni, e foto del piatto con stima delle calorie da controllare prima di salvarla nel diario.\n\n" +
                        "Per usarla serve la chiave di un servizio AI (Groq o Google Gemini hanno un piano gratuito). La chiave resta solo su questo telefono, cifrata. Senza chiave la chat non finge risposte: il resto dell'app funziona come sempre.",
                    "Apri le impostazioni AI") { aiSettings { refreshTop() } }
            } else if (messages.isEmpty()) {
                emptyState(body, "🍳", "Chiedi all'AI di cucina",
                    "Ricette con quello che hai in casa, menu della settimana, sostituzioni di ingredienti. Oppure allega una foto del piatto (📸 qui sotto): ti stima ingredienti, porzione e calorie, con l'incertezza dichiarata, e tu decidi se aggiungerla al diario.")
                sectionLabel(body, "PER ESEMPIO")
                listOf(
                    "Ho uova, zucchine e feta: cosa cucino stasera?",
                    "Menu leggero per 3 giorni, senza glutine",
                    "Con cosa sostituisco la panna in una pasta cremosa?",
                    "Ricetta veloce con pollo e riso, massimo 25 minuti",
                ).forEach { q -> listRow(body, "💬", q, null) { if (!busy) doSend(q, null, false) } }
                hintLabel(body, "La conversazione resta salvata solo su questo telefono (testo e miniature piccole delle foto). Puoi cancellarla quando vuoi.")
            }
            if (messages.isNotEmpty()) {
                body.addView(TextView(this).apply {
                    text = "Cancella conversazione"; textSize = Design.TEXT_BODY; setTextColor(col(R.color.danger))
                    gravity = Gravity.CENTER_VERTICAL or Gravity.END; setPadding(dp(6), dp(4), dp(6), dp(4))
                    minimumHeight = dp(Design.TOUCH_MIN); contentDescription = "Cancella conversazione"
                    pressable()
                    setOnClickListener {
                        MaterialAlertDialogBuilder(this@openKitchenChat)
                            .setTitle("Cancellare la conversazione?")
                            .setMessage("Messaggi e miniature delle foto vengono tolti da questo telefono. Il diario non viene toccato.")
                            .setPositiveButton("Cancella") { _, _ ->
                                messages.clear(); portions.clear()
                                attachment = null; visionConsent = false; visionWarn = false; errorText = null
                                KitchenChatStore.clear(this@openKitchenChat)
                                renderAll(); renderFooter()
                            }
                            .setNegativeButton("Annulla", null).show()
                    }
                })
                messages.forEachIndexed { i, m -> bubble(i, m) }
            }
            if (busy) body.addView(loadingView("L'AI sta scrivendo…"))
            renderFooter()
            scrollDown()
        }

        doSend = { rawText, file, consent ->
            val q = rawText.trim()
            when {
                busy -> Unit
                q.isEmpty() && file == null -> toast("Scrivi una domanda o allega una foto")
                AiKeys.ready(this).isEmpty() -> aiSettings { refreshTop() }
                file != null && !consent && firstProvider()?.let { !Coach.visionCapable(AiKeys.model(this, it)) } == true -> {
                    visionWarn = true; renderFooter(); scrollDown()
                }
                else -> {
                    busy = true; errorText = null; visionWarn = false
                    val shown = q.ifBlank { KitchenChat.DEFAULT_PHOTO_QUESTION }
                    val thumb = file?.let { KitchenChatStore.saveThumb(this, it) }
                    val userMsg = KitchenChat.Msg("user", shown, thumb = thumb)
                    messages += userMsg
                    KitchenChatStore.save(this, messages)
                    // al servizio va la richiesta completa (con le istruzioni per la stima), in cronologia resta la domanda vera
                    val apiHistory = messages.dropLast(1) + userMsg.copy(
                        text = if (file != null) KitchenChat.photoPrompt(q) else q)
                    input.setText(""); attachment = null
                    renderAll()
                    io.execute {
                        val result = runCatching {
                            val b64 = file?.let { mealPhotoBase64(it) }
                            CoachAi.askKitchen(this, apiHistory, b64, consent).getOrThrow()
                        }
                        runOnUiThread {
                            busy = false
                            result.onSuccess { reply ->
                                val estimate = if (file != null) KitchenChat.parseEstimate(reply.text) else null
                                val text = if (file != null) KitchenChat.withoutEstimate(reply.text)
                                    .ifBlank { "Ecco la stima dalla foto:" } else reply.text.trim()
                                messages += KitchenChat.Msg("assistant", text, estimate = estimate, provider = reply.provider)
                                KitchenChatStore.save(this, messages)
                                visionConsent = false
                            }.onFailure { e ->
                                // niente si perde: messaggio e allegato tornano al loro posto, con Riprova
                                messages.remove(userMsg)
                                thumb?.let { runCatching { KitchenChatStore.thumbFile(this, it).delete() } }
                                KitchenChatStore.save(this, messages)
                                input.setText(q); input.setSelection(input.text.length)
                                attachment = file; visionConsent = consent
                                errorText = e.message ?: "Controlla la connessione e riprova."
                            }
                            renderAll()
                        }
                    }
                }
            }
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(10)); setBackgroundColor(col(R.color.bg))
            addView(iconBox("📸", Design.TOUCH_MIN).apply {
                background = roundBg(col(R.color.card), Design.RADIUS_PILL, col(R.color.stroke))
                contentDescription = "Allega una foto"
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                pressable(Design.RADIUS_PILL)
                setOnClickListener {
                    if (busy) return@setOnClickListener
                    MaterialAlertDialogBuilder(this@openKitchenChat).setTitle("Allega una foto")
                        .setItems(arrayOf("Scegli dalla galleria", "Scatta una foto")) { _, w ->
                            val cb: (File) -> Unit = { f ->
                                attachment = f; visionConsent = false; visionWarn = false; errorText = null
                                renderFooter(); scrollDown()
                            }
                            if (w == 0) pickKitchenPhoto(cb) else takeMealPhoto(cb)
                        }.show()
                }
            })
            addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            addView(iconBox("📤", Design.TOUCH_MIN).apply {
                background = roundBg(col(R.color.ai), Design.RADIUS_PILL)
                (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
                contentDescription = "Invia"
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                pressable(Design.RADIUS_PILL)
                setOnClickListener { doSend(input.text.toString(), attachment, visionConsent) }
                ((this as android.widget.FrameLayout).getChildAt(0) as? IconView)?.color = col(R.color.onaccent)
            })
        }
        root.addView(footer)
        root.addView(bar)
        scr.refresh = { renderAll() }
        renderAll()
    }
}
