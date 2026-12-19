package com.micmax.cibo

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bozze automatiche dei moduli (1.10.0): quello che scrivi in un dialogo o in una schermata
 * di modifica si salva da solo in un archivio a parte («bozze», solo chiavi nuove: i dati
 * veri e il backup v1 non cambiano). Se chiudi per sbaglio, alla riapertura ritrovi il testo.
 * La bozza si toglie quando salvi davvero; dopo 30 giorni si butta da sola.
 * Mai chiavi AI qui dentro: quelle restano nel loro archivio escluso dal backup.
 */
object Drafts {
    private fun prefs(c: Context) = c.getSharedPreferences("bozze", Context.MODE_PRIVATE)
    const val MAX_AGE_MS = 30L * 86_400_000L

    data class Draft(val at: Long = 0, val fields: Map<String, String> = emptyMap())

    /** Logica pura (provata dai test): codifica, decodifica, scadenza, «è cambiato qualcosa?». */
    fun encode(fields: Map<String, String>, at: Long): String = Gson().toJson(Draft(at, fields))
    fun decode(json: String?): Draft? = json?.let { runCatching { Gson().fromJson(it, Draft::class.java) }.getOrNull() }
        ?.takeIf { it.fields != null }
    fun fresh(d: Draft?, now: Long): Draft? = d?.takeIf { now - it.at in 0..MAX_AGE_MS && it.fields.values.any { v -> v.isNotBlank() } }
    fun dirty(original: Map<String, String>, current: Map<String, String>): Boolean =
        (original.keys + current.keys).any { (original[it] ?: "") != (current[it] ?: "") }

    fun load(c: Context, key: String): Map<String, String>? {
        val d = fresh(decode(prefs(c).getString(key, null)), System.currentTimeMillis())
        if (d == null) prefs(c).edit().remove(key).apply()
        return d?.fields
    }
    fun save(c: Context, key: String, fields: Map<String, String>) =
        prefs(c).edit().putString(key, encode(fields, System.currentTimeMillis())).apply()
    fun clear(c: Context, key: String) = prefs(c).edit().remove(key).apply()
}

/**
 * Collega i campi di un modulo alla sua bozza: se c'era una bozza diversa dai valori
 * iniziali la rimette nei campi (e avvisa), poi salva a ogni modifica.
 * Restituisce una funzione da chiamare quando il modulo si salva davvero (toglie la bozza)
 * e una per sapere se il contenuto è cambiato rispetto all'inizio.
 */
class DraftForm(private val c: Context, private val key: String, private val fields: List<Pair<String, EditText>>) {
    private val original: Map<String, String> = fields.associate { (k, et) -> k to et.text.toString() }
    var restored = false
        private set

    init {
        val draft = Drafts.load(c, key)
        if (draft != null && Drafts.dirty(original, draft)) {
            fields.forEach { (k, et) -> draft[k]?.let { et.setText(it) } }
            restored = true
        }
        fields.forEach { (_, et) ->
            et.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) {}
                override fun afterTextChanged(s: Editable?) { save() }
            })
        }
    }

    fun current(): Map<String, String> = fields.associate { (k, et) -> k to et.text.toString() }
    fun isDirty(): Boolean = Drafts.dirty(original, current())
    fun save(extra: Map<String, String> = emptyMap()) {
        val cur = current() + extra
        if (Drafts.dirty(original, cur)) Drafts.save(c, key, cur) else Drafts.clear(c, key)
    }
    fun done() = Drafts.clear(c, key)
}

/** Come parte «Inizia allenamento» (logica pura, provata dai test). */
object StartChoice {
    enum class Kind { COACH_PLAN, CHALLENGE, REST_QUICK, QUICK }
    fun decide(hasCoach: Boolean, restDay: Boolean, hasChallenge: Boolean): Kind = when {
        !hasCoach -> Kind.QUICK
        hasChallenge && !restDay -> Kind.CHALLENGE
        restDay -> Kind.REST_QUICK
        else -> Kind.COACH_PLAN
    }
}

/** I promemoria in ordine di prossima scadenza (logica pura, provata dai test); quelli già passati in fondo. */
fun sortedReminders(list: List<Rem>, now: Long): List<Rem> =
    list.sortedWith(compareBy<Rem> { Reminders.nextOccurrence(it.at, it.repeat, now) == null }
        .thenBy { Reminders.nextOccurrence(it.at, it.repeat, now) ?: Long.MAX_VALUE })

/** «Ogni giorno alle 08:00 · prossima domani 08:00» / «Una volta: ven 20 dic, 18:00». */
fun reminderWhen(r: Rem, now: Long = System.currentTimeMillis()): String {
    val time = SimpleDateFormat("HH:mm", Locale.ITALIAN)
    val day = SimpleDateFormat("EEE d MMM", Locale.ITALIAN)
    val next = Reminders.nextOccurrence(r.at, r.repeat, now)
    val nextText = when {
        next == null -> "già passato"
        Food.dayKey(next) == Food.dayKey(now) -> "oggi ${time.format(Date(next))}"
        Food.dayKey(next) == Food.dayKey(now + 86_400_000L) -> "domani ${time.format(Date(next))}"
        else -> "${day.format(Date(next))} ${time.format(Date(next))}"
    }
    return if (r.repeat == "day") "Ogni giorno alle ${time.format(Date(r.at))} · prossima $nextText"
    else "Una volta · $nextText"
}

/** La lista vera dei promemoria attivi (1.10.0): da Impostazioni, invece del solo conteggio. */
fun MainActivity.openReminders() {
    ensureNotificationPermission()
    openScreen("Promemoria attivi") { body, scr ->
        fun iconFor(open: String) = when (open) {
            "meds" -> "💊"; "visits" -> "🩺"; "water" -> "💧"; "sleep" -> "😴"; "body" -> "⚖️"; "emergency" -> "🆘"; else -> "🔔"
        }
        fun sectionFor(open: String): (() -> Unit)? = when (open) {
            "meds" -> ({ openMeds() }); "visits" -> ({ openVisits() }); "water" -> ({ openWater() })
            "sleep" -> ({ openSleep() }); "body" -> ({ openBody() }); "emergency" -> ({ openEmergency() }); else -> null
        }
        fun render() {
            body.removeAllViews()
            val list = sortedReminders(Reminders.load(this), System.currentTimeMillis())
            if (list.isEmpty()) {
                emptyState(body, "🔔", "Nessun promemoria attivo",
                    "I promemoria nascono da soli: farmaci con gli orari, visite, acqua, sonno e misure. Qui li vedi tutti, in ordine di scadenza.",
                    "Vai ai farmaci") { openMeds() }
                return
            }
            hintLabel(body, "${list.size} promemoria, in ordine di scadenza. Tocca per aprire la sua sezione; con ⋯ puoi toglierlo (con Annulla se sbagli).")
            list.forEach { r ->
                fun menu() {
                    val go = sectionFor(r.open)
                    val items = (if (go != null) listOf("Apri la sezione") else emptyList()) + listOf("Togli questo promemoria")
                    MaterialAlertDialogBuilder(this).setTitle(r.text).setItems(items.toTypedArray()) { _, w ->
                        if (go != null && w == 0) go()
                        else {
                            Reminders.remove(this, r.id); render()
                            undoBar("Promemoria tolto: ${r.text}") {
                                Reminders.add(this, r.text, r.at, r.repeat, r.open); render()
                            }
                        }
                    }.show()
                }
                listRow(body, iconFor(r.open), r.text, reminderWhen(r), onMenu = { menu() }) {
                    sectionFor(r.open)?.invoke() ?: menu()
                }
            }
            hintLabel(body, "Se le notifiche non arrivano, controlla in Impostazioni del telefono che per questa app siano permesse.")
        }
        scr.refresh = { render() }
        render()
    }
}

/** Una riga di avviso «bozza ripristinata» da mettere in cima a un modulo, se serve. */
fun Context.draftHint(parent: LinearLayout, restored: Boolean) {
    if (!restored) return
    parent.addView(TextView(this).apply {
        text = "Bozza ripristinata: avevi iniziato a scrivere e non avevi salvato."
        textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); setPadding(dp(2), dp(6), dp(2), dp(2))
        gravity = Gravity.START
    })
}
