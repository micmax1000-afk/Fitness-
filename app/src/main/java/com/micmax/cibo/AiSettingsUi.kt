package com.micmax.cibo

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Dove si prende la chiave gratuita di ogni servizio (per il pulsante «Ottieni la chiave»). */
private fun keyPage(id: String) = when (id) {
    "groq" -> "https://console.groq.com/keys"
    "gemini" -> "https://aistudio.google.com/app/apikey"
    "nvidia" -> "https://build.nvidia.com/settings/api-keys"
    else -> "https://openrouter.ai/keys"
}

/** Cosa fa ogni servizio, in una riga. */
private fun providerNote(id: String) = when (id) {
    "groq" -> "Veloce, piano gratuito. Per coach, ricette, menu ed esercizi."
    "gemini" -> "Piano gratuito. Legge anche la foto del pasto."
    "nvidia" -> "API NVIDIA (integrate.api.nvidia.com). Crediti gratuiti. Per coach, ricette, menu ed esercizi."
    else -> "API OpenRouter: tanti modelli con una sola chiave, anche gratuiti."
}

/**
 * Impostazioni dell'intelligenza artificiale, in una pagina sola: servizi e chiavi, prova della chiave,
 * ordine, lunghezza delle risposte e cosa viene mandato. Vale per il coach (Fitness) e per le ricette (Cibo).
 * Le modifiche si applicano con «Salva»; con la freccia indietro si scartano.
 */
fun MainActivity.openAiSettings(done: () -> Unit = {}) {
    // le chiavi NON vanno in bozza (restano nel loro archivio): se esci con modifiche non salvate, te lo chiedo
    var isDirty: () -> Boolean = { false }
    val scr = openScreen("Intelligenza artificiale") { body, _ ->
        hintLabel(body, "L'AI è facoltativa: tutto il resto dell'app funziona anche senza. Incolla la chiave di uno o più servizi (hanno un piano gratuito). Si prova prima quello scelto; se non risponde o hai finito il limite, si passa al successivo. Le chiavi sono cifrate sul telefono e non vanno in backup né nell'esportazione dei dati.")
        var first = AiKeys.first(this)
        val fields = ArrayList<Triple<Coach.Provider, android.widget.EditText, android.widget.EditText>>()

        sectionLabel(body, "SERVIZI")
        Coach.PROVIDERS.forEach { p ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = roundBg(col(R.color.card), 16, col(R.color.stroke)); setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            }
            val key = field("Chiave (${p.keyHint})", AiKeys.key(this, p.id)).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; typeface = android.graphics.Typeface.MONOSPACE
            }
            val model = field("Modello", AiKeys.model(this, p)).apply { textSize = Design.TEXT_BODY }
            val status = TextView(this).apply { textSize = 12.5f; setPadding(0, dp(2), 0, dp(4)) }
            fun showStatus(text: String? = null, color: Int? = null) {
                val has = key.text.toString().isNotBlank()
                status.text = text ?: if (has) "Chiave inserita" else "Nessuna chiave"
                status.setTextColor(color ?: col(R.color.muted))
            }
            showStatus()
            card.addView(TextView(this).apply { text = p.label; textSize = Design.TEXT_TITLE; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)) })
            card.addView(TextView(this).apply { text = providerNote(p.id); textSize = 12.5f; setTextColor(col(R.color.muted)) })
            card.addView(status)
            card.addView(key)

            fun outlined(label: String, onClick: (MaterialButton) -> Unit) = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = label; isAllCaps = false; setOnClickListener { onClick(this) }
            }
            // modello: si sceglie dall'elenco che il servizio dà per questa chiave
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(model, LinearLayout.LayoutParams(0, -2, 1f))
                addView(outlined("Scegli") { b ->
                    val k = key.text.toString().trim()
                    if (k.isBlank()) { toast("Prima incolla la chiave di ${p.label}"); return@outlined }
                    b.text = "…"; b.isEnabled = false
                    io.execute {
                        val r = CoachAi.models(p, k)
                        runOnUiThread {
                            b.text = "Scegli"; b.isEnabled = true
                            r.onSuccess { list ->
                                if (list.isEmpty()) toast("Nessun modello trovato")
                                else MaterialAlertDialogBuilder(this@openAiSettings).setTitle("Modelli di ${p.label}")
                                    .setSingleChoiceItems(list.toTypedArray(), list.indexOf(model.text.toString().trim())) { d, w -> model.setText(list[w]); d.dismiss() }.show()
                            }.onFailure { e -> errorDialog("Non riesco a leggere i modelli di ${p.label}", e.message) { b.performClick() } }
                        }
                    }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
            })
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(outlined("Prova la chiave") { b ->
                    val k = key.text.toString().trim()
                    if (k.isBlank()) { toast("Prima incolla la chiave di ${p.label}"); return@outlined }
                    b.isEnabled = false; showStatus("Provo…")
                    val m = model.text.toString().trim().ifBlank { p.model }
                    io.execute {
                        val r = CoachAi.test(p, k, m)
                        runOnUiThread {
                            b.isEnabled = true
                            r.onSuccess { showStatus("✓ Funziona", col(R.color.success)) }.onFailure { e -> showStatus("✗ " + (e.message ?: "non risponde"), col(R.color.danger)) }
                        }
                    }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
                addView(outlined("Ottieni la chiave") { _ ->
                    runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(keyPage(p.id)))) }.onFailure { toast("Non riesco ad aprire il browser") }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
            })
            body.addView(card)
            fields += Triple(p, key, model)
            key.addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) { if (status.text.toString().let { !it.startsWith("✓") && !it.startsWith("✗") && !it.startsWith("Provo") }) showStatus() }
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            })
        }

        sectionLabel(body, "QUALE PROVARE PRIMA")
        val radios = android.widget.RadioGroup(this)
        Coach.PROVIDERS.forEach { p ->
            radios.addView(android.widget.RadioButton(this).apply { text = p.label; id = View.generateViewId(); tag = p.id; isChecked = p.id == first; setTextColor(col(R.color.text)) })
        }
        radios.setOnCheckedChangeListener { g, id -> first = g.findViewById<View>(id)?.tag as? String ?: first }
        body.addView(radios)

        sectionLabel(body, "RISPOSTE DEL COACH")
        var style = AiKeys.style(this)
        val styleRadios = android.widget.RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL }
        Coach.STYLES.forEachIndexed { i, (name, _) ->
            styleRadios.addView(android.widget.RadioButton(this).apply { text = name; id = View.generateViewId(); tag = i; isChecked = i == style; setTextColor(col(R.color.text)) })
        }
        styleRadios.setOnCheckedChangeListener { g, id -> style = (g.findViewById<View>(id)?.tag as? Int) ?: style }
        body.addView(styleRadios)
        hintLabel(body, "Vale per la chat del coach. Le ricette e i menu hanno un formato fisso.")

        sectionLabel(body, "COSA SI MANDA")
        val profile = android.widget.CheckBox(this).apply { text = "Fitness: manda anche età, sesso, altezza e peso (risposte più precise)"; isChecked = AiKeys.sendProfile(this@openAiSettings); setTextColor(col(R.color.text)) }
        body.addView(profile)
        hintLabel(body, "Fitness (coach, esercizi, programma): allenamenti, passi e sonno.\nCibo (ricette, menu): allergeni da evitare, obiettivo e calorie del giorno, e le tue preferenze.\nFoto del pasto: la foto va al primo servizio con la chiave che sa leggere le immagini (Gemini, Groq, NVIDIA o OpenRouter). Se non risponde, si prova il successivo.\nMai farmaci, visite, referti o scheda d'emergenza.")

        isDirty = {
            fields.any { (p, k, m) -> k.text.toString().trim() != AiKeys.key(this, p.id) || m.text.toString().trim() != AiKeys.model(this, p) } ||
                first != AiKeys.first(this) || style != AiKeys.style(this) || profile.isChecked != AiKeys.sendProfile(this)
        }
        body.addView(primaryButton("Salva") {
            fields.forEach { (p, k, m) -> AiKeys.save(this, p.id, k.text.toString(), m.text.toString()) }
            AiKeys.setFirst(this, first); AiKeys.setStyle(this, style); AiKeys.setSendProfile(this, profile.isChecked)
            toast(if (AiKeys.ready(this).isEmpty()) "Impostazioni AI salvate (nessuna chiave: l'AI resta spenta)" else "Impostazioni AI salvate: " + AiKeys.ready(this).joinToString(", ") { it.label })
            pop()
        })
    }
    scr.onClose = { done() }
    scr.back = {
        if (!isDirty()) false
        else {
            MaterialAlertDialogBuilder(this).setTitle("Uscire senza salvare?")
                .setMessage("Hai cambiato chiavi o impostazioni AI e non hai toccato «Salva»: uscendo, le modifiche si perdono.")
                .setPositiveButton("Esci senza salvare") { _, _ -> pop() }
                .setNegativeButton("Resta qui", null).show()
            true
        }
    }
}

/** Una riga sola per dire a che punto è l'AI: per Impostazioni e per le schermate Cibo e Fitness. */
fun MainActivity.aiStatusLine(): String {
    val ready = AiKeys.ready(this)
    return if (ready.isEmpty()) "Spenta: aggiungi una chiave gratuita (Groq, Gemini, NVIDIA o OpenRouter)" else "Attiva · " + ready.joinToString(", ") { it.label } + " · prima " + (ready.first().label)
}
