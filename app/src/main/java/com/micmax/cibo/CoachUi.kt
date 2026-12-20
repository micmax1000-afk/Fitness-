package com.micmax.cibo

import android.content.Context
import android.os.CountDownTimer
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.gson.Gson
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

// ======================= archivio del coach =======================

object CoachStore {
    private fun prefs(c: Context) = c.getSharedPreferences("allenamento", Context.MODE_PRIVATE)
    fun plan(c: Context): CoachPlan? = prefs(c).getString("coach", null)?.let { runCatching { Gson().fromJson(it, CoachPlan::class.java) }.getOrNull() }
    fun save(c: Context, p: CoachPlan) = prefs(c).edit().putString("coach", Gson().toJson(p)).apply()
    fun clear(c: Context) = prefs(c).edit().remove("coach").apply()

    fun best(c: Context, id: String): Long = prefs(c).getLong("pb_$id", 0L)
    /** Salva il tempo; true se è un nuovo record. */
    fun recordTime(c: Context, id: String, ms: Long): Boolean {
        val old = best(c, id); val isNew = old == 0L || ms < old
        prefs(c).edit().putLong("pb_$id", if (isNew) ms else old).putInt("tries_$id", prefs(c).getInt("tries_$id", 0) + 1).apply()
        return isNew
    }
    fun tries(c: Context, id: String) = prefs(c).getInt("tries_$id", 0)

    /** Età, sesso, BMI dal profilo (Fabbisogno), passi medi e battito a riposo dall'orologio. */
    fun body(c: Context): Body {
        val p = Food.profile(c); val snap = Hc.cached(c); val days = Hc.last(snap?.days.orEmpty(), 7)
        return Body(
            age = p.birthYear.takeIf { it in 1900..2100 }?.let { LocalDate.now().year - it },
            sex = p.sex.takeIf { it in setOf("m", "f") },
            bmi = if (p.heightCm > 0 && p.weightKg > 0) Nutrition.bmi(p.weightKg, p.heightCm) else null,
            avgSteps = Hc.avg(days) { it.steps.toDouble() }.takeIf { it > 0 },
            restHr = Hc.avg(days) { it.restHr.toDouble() }.takeIf { it > 0 }?.toInt(),
        )
    }

    fun fitResults(c: Context): List<FitResult> = runCatching {
        Gson().fromJson<List<FitResult>>(prefs(c).getString("fit", null), object : com.google.gson.reflect.TypeToken<List<FitResult>>() {}.type)
    }.getOrNull().orEmpty().filterNotNull().sortedBy { it.date }
    fun addFitResult(c: Context, r: FitResult) = prefs(c).edit().putString("fit", Gson().toJson((fitResults(c) + r).takeLast(30))).apply()

    fun program(c: Context): Coach.AiProgram? = prefs(c).getString("ai_program", null)?.let { runCatching { Gson().fromJson(it, Coach.AiProgram::class.java) }.getOrNull() }
        ?.takeIf { it.plans != null && it.plans.isNotEmpty() }
    fun setProgram(c: Context, p: Coach.AiProgram?) = prefs(c).edit().apply { if (p == null) remove("ai_program") else putString("ai_program", Gson().toJson(p)) }.apply()

    /** Ha fatto un allenamento in quel giorno (app o orologio)? */
    fun trainedOn(c: Context, d: LocalDate): Boolean = Fitness.allTimes(c).any { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == d }
}

/**
 * Le chiavi dei servizi AI: stanno in un archivio a parte, escluso dal backup di Android (vedi backup_rules)
 * e dal file «Esporta i miei dati», e dal file delle bozze. Dal 1.11.0 sono cifrate a riposo con
 * Android Keystore (AES/GCM, vedi KeyCrypto): nelle preferenze resta solo il testo cifrato.
 * Le chiavi salvate in chiaro dalle versioni precedenti si migrano da sole alla prima lettura,
 * solo dopo aver verificato che il valore cifrato si rilegge uguale; se Keystore non è disponibile
 * restano in chiaro come prima, senza perdersi. Non escono dal telefono se non verso il servizio scelto.
 */
object AiKeys {
    private fun prefs(c: Context) = c.getSharedPreferences("coach_keys", Context.MODE_PRIVATE)

    fun key(c: Context, id: String): String {
        val stored = prefs(c).getString("key_$id", "").orEmpty()
        return AiKeyStore.decode(stored) { plain ->
            // migrazione automatica dal vecchio formato in chiaro, con verifica prima di sostituire
            synchronized(this) {
                val now = prefs(c).getString("key_$id", "").orEmpty()
                if (now == plain && KeyCrypto.shouldMigrate(now, canEncrypt = true)) {
                    val enc = AiKeyStore.encodeForSave(plain)
                    if (KeyCrypto.kind(enc) == KeyCrypto.Kind.ENCRYPTED) prefs(c).edit().putString("key_$id", enc).apply()
                }
            }
        }
    }

    fun model(c: Context, p: Coach.Provider) = prefs(c).getString("model_${p.id}", null)?.takeIf { it.isNotBlank() } ?: p.model
    /** true se c'è una chiave salvata ma non leggibile (Keystore cambiato): non va cancellata da un Salva. */
    fun unreadable(c: Context, id: String): Boolean {
        val stored = prefs(c).getString("key_$id", "").orEmpty()
        return stored.isNotBlank() && AiKeyStore.decode(stored) { }.isBlank()
    }
    fun save(c: Context, id: String, key: String, model: String) {
        val e = prefs(c).edit().putString("model_$id", model.trim())
        // campo vuoto + chiave salvata non leggibile = tieni quella salvata, non distruggerla in silenzio
        if (!(key.isBlank() && unreadable(c, id))) e.putString("key_$id", AiKeyStore.encodeForSave(key))
        e.apply()
    }
    /** Ordine in cui provarli: prima quello scelto, poi gli altri che hanno una chiave. */
    fun first(c: Context) = prefs(c).getString("first", "groq") ?: "groq"
    fun setFirst(c: Context, id: String) = prefs(c).edit().putString("first", id).apply()
    fun ready(c: Context) = Coach.PROVIDERS.filter { key(c, it.id).isNotBlank() }.sortedBy { if (it.id == first(c)) 0 else 1 }
    fun sendProfile(c: Context) = prefs(c).getBoolean("send_profile", false)
    fun setSendProfile(c: Context, on: Boolean) = prefs(c).edit().putBoolean("send_profile", on).apply()
    /** Lunghezza delle risposte del coach: 0 brevi, 1 normali, 2 dettagliate. */
    fun style(c: Context) = prefs(c).getInt("style", 1).coerceIn(0, Coach.STYLES.lastIndex)
    fun setStyle(c: Context, v: Int) = prefs(c).edit().putInt("style", v).apply()
}

/** A cosa serve la richiesta all'AI: cambiano le istruzioni e quello che si manda. */
enum class AiArea { FITNESS, FOOD }

object CoachAi {
    /** Quello che il coach sa: solo allenamento, passi e sonno; età, peso e altezza solo se l'hai permesso. Mai farmaci, visite o referti. */
    fun context(c: Context): String {
        val lines = mutableListOf<String>()
        CoachStore.plan(c)?.let { p ->
            lines += "Obiettivo: ${Coach.GOALS[p.goal]?.first}; ${p.days} allenamenti a settimana da circa ${p.minutes} minuti; livello ${Moves.LEVELS[Coach.level(p)].lowercase()}" + if (p.noJumps) "; niente salti" else ""
        }
        val acts = Fitness.acts(c).filter { System.currentTimeMillis() - it.start < 14 * 86_400_000L }
        lines += "Allenamenti negli ultimi 14 giorni: ${acts.size}" + if (acts.isNotEmpty()) " (" + acts.take(6).joinToString("; ") { "${it.title.replace(Regex("^\\S+ "), "")}, ${it.durationMin} min" } + ")" else ""
        val snap = Hc.cached(c)
        Hc.today(snap)?.steps?.takeIf { it > 0 }?.let { lines += "Passi oggi: $it" }
        SleepCalc.lastNightHours(snap?.days.orEmpty(), Health.load(c))?.let { lines += "Sonno ultima notte: ${Hc.duration((it * 60).toLong())}" }
        CoachStore.plan(c)?.let { p ->
            lines += "Attrezzi: " + (p.equip.orEmpty().takeIf { it.isNotEmpty() }?.joinToString(", ") { MoveInfos.EQUIPMENT[it] ?: it } ?: "nessuno, solo corpo libero")
            lines += "Spazio in casa: " + MoveInfos.SPACES[p.space.coerceIn(0, 2)].lowercase() + if (p.quiet) "; deve essere silenzioso (niente salti)" else ""
            p.avoid.orEmpty().takeIf { it.isNotEmpty() }?.let { lines += "Da proteggere: " + it.joinToString(", ") + " (niente esercizi pesanti per queste parti)" }
        }
        CoachStore.fitResults(c).lastOrNull()?.let { r -> lines += "Ultimo test di forma: ${r.pushups} flessioni in 1 minuto, ${r.squats} squat in 1 minuto, plank ${r.plankSec} secondi" + (r.restHr?.let { ", battito a riposo $it" } ?: "") }
        if (AiKeys.sendProfile(c)) {
            val p = Food.profile(c)
            if (p.birthYear > 0) lines += "Età: ${LocalDate.now().year - p.birthYear} anni"
            if (p.sex in setOf("m", "f")) lines += "Sesso: ${if (p.sex == "m") "uomo" else "donna"}"
            if (p.heightCm > 0) lines += "Altezza: ${p.heightCm.toInt()} cm"
            if (p.weightKg > 0) lines += "Peso: ${"%.1f".format(Locale.ITALIAN, p.weightKg)} kg"
        }
        return lines.joinToString("\n")
    }

    /** Per la cucina l'AI sa solo gli allergeni da evitare. Il resto (obiettivo, calorie) sta già nella richiesta. Mai allenamenti, salute o dati del corpo. */
    fun foodContext(c: Context): String =
        Food.avoid(c).takeIf { it.isNotEmpty() }?.let { "Allergeni da evitare: " + it.joinToString(", ") } ?: "Nessun allergene indicato."


    /** Prova una chiave con una richiesta minima. Fuori dal thread principale. */
    fun test(p: Coach.Provider, key: String, model: String): Result<Unit> = runCatching {
        val conn = URL(p.url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"; conn.connectTimeout = 15000; conn.readTimeout = 30000; conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Authorization", "Bearer $key")
        conn.providerHeaders(p.id)
        conn.outputStream.use { it.write(Coach.request(model, "Rispondi con una parola.", listOf("user" to "Ciao"), 64).toByteArray()) }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }
        if (code !in 200..299) error(Coach.errorText(code, body))
    }

    /** L'elenco dei modelli del servizio per questa chiave. Fuori dal thread principale. */
    fun models(p: Coach.Provider, key: String): Result<List<String>> = runCatching {
        val conn = URL(p.modelsUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000; conn.readTimeout = 20000
        conn.setRequestProperty("Authorization", "Bearer $key")
        conn.providerHeaders(p.id)
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }
        if (code !in 200..299) error(Coach.errorText(code, body))
        Coach.parseModels(body.orEmpty())
    }

    /** Chiede al primo servizio con la chiave; se non risponde prova il successivo. Da chiamare fuori dal thread principale. */
    fun ask(c: Context, history: List<Pair<String, String>>, maxTokens: Int = 900, area: AiArea = AiArea.FITNESS): Result<String> {
        val providers = AiKeys.ready(c)
        if (providers.isEmpty()) return Result.failure(IllegalStateException("Manca la chiave: aggiungila in Impostazioni → Intelligenza artificiale."))
        val system = if (area == AiArea.FOOD) Coach.foodSystemPrompt(foodContext(c)) else Coach.systemPrompt(context(c), AiKeys.style(c))
        val errors = mutableListOf<String>()
        for (p in providers) {
            val r = runCatching {
                val conn = URL(p.url).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"; conn.connectTimeout = 15000; conn.readTimeout = 60000; conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Authorization", "Bearer " + AiKeys.key(c, p.id))
                conn.providerHeaders(p.id)
                conn.outputStream.use { it.write(Coach.request(AiKeys.model(c, p), system, history, maxTokens).toByteArray()) }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }
                if (code !in 200..299) error(Coach.errorText(code, body))
                Coach.replyText(body.orEmpty()) ?: error("risposta vuota")
            }
            r.onSuccess { return Result.success(it) }
            errors += "${p.label}: ${r.exceptionOrNull()?.message ?: "non risponde"}"
        }
        return Result.failure(IllegalStateException(errors.joinToString("\n")))
    }

    /** Risposta della chat di cucina: testo più chi ha risposto davvero (servizio e modello). */
    data class KitchenReply(val text: String, val provider: String, val model: String)

    /**
     * Chat di cucina (1.13.0), con o senza foto. Stesse regole del resto dell'app:
     * prima il servizio scelto, poi gli altri con la chiave; chiavi mai nei messaggi d'errore.
     * Con la foto: se il modello scelto non legge le immagini si usa il modello con visione
     * dello stesso servizio SOLO con il consenso esplicito dell'utente ([visionConsent],
     * chiesto in schermata prima dell'invio); senza consenso non si invia niente.
     * Da chiamare fuori dal thread principale.
     */
    fun askKitchen(c: Context, history: List<KitchenChat.Msg>, imageBase64: String?, visionConsent: Boolean): Result<KitchenReply> {
        val providers = AiKeys.ready(c)
        if (providers.isEmpty()) return Result.failure(IllegalStateException("Manca la chiave: aggiungila in Impostazioni AI."))
        if (imageBase64 != null && !visionConsent && !Coach.visionCapable(AiKeys.model(c, providers.first())))
            return Result.failure(IllegalStateException("Il modello scelto (${AiKeys.model(c, providers.first())} su ${providers.first().label}) non legge le foto: scegli un modello con visione nelle impostazioni AI."))
        val system = Coach.kitchenSystemPrompt(foodContext(c))
        val errors = mutableListOf<String>()
        for (p in providers) {
            val model = if (imageBase64 != null) Coach.visionModel(p, AiKeys.model(c, p)) else AiKeys.model(c, p)
            val r = runCatching {
                val conn = URL(p.url).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = 60000; conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Authorization", "Bearer " + AiKeys.key(c, p.id))
                conn.providerHeaders(p.id)
                conn.outputStream.use { it.write(KitchenChat.requestJson(model, system, history, imageBase64).toByteArray()) }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }
                if (code !in 200..299) error(Coach.errorText(code, body))
                Coach.replyText(body.orEmpty()) ?: error("risposta vuota")
            }
            r.onSuccess { return Result.success(KitchenReply(it, p.label, model)) }
            errors += "${p.label}: ${r.exceptionOrNull()?.message ?: "non risponde"}"
        }
        return Result.failure(IllegalStateException(errors.joinToString("\n")))
    }
}

/** Intestazioni extra per OpenRouter (la usa anche la foto del pasto in Diary.kt). */
fun HttpURLConnection.providerHeaders(id: String) {
    if (id != "openrouter") return
    setRequestProperty("HTTP-Referer", "https://github.com/micmax1000-afk/Fitness-")
    setRequestProperty("X-Title", "Benessere e cibo")
}

// ======================= schermata del coach =======================

private var coachTweaks = emptySet<Coach.Tweak>()
private var coachSeed = System.currentTimeMillis()

/** Cosa propone il coach oggi: scheda, sfida, riposo o niente (coach non impostato). */
data class CoachToday(val kind: StartChoice.Kind, val plan: WorkoutPlan?, val challenge: ForTime?, val label: String)

/** La stessa decisione della schermata Coach (programma AI, sfida, riposo, richieste del giorno, sonno). */
fun MainActivity.coachToday(): CoachToday {
    val p = CoachStore.plan(this) ?: return CoachToday(StartChoice.Kind.QUICK, null, null,
        "Nessun coach impostato: tocca e scegli in un tocco tra le tue schede, il generatore o il coach.")
    val today = LocalDate.now()
    val day = Coach.weekPlan(p, today).first { it.date == today }
    val prog = CoachStore.program(this)
    val progPlan = prog?.let { Coach.fromProgram(it, today) }
    val restDay = if (prog != null) progPlan == null else day.goal == null
    val ch = if (prog != null) null else day.challenge
    val kind = StartChoice.decide(true, restDay && coachTweaks.isEmpty(), ch != null && coachTweaks.isEmpty())
    val sleepH = SleepCalc.lastNightHours(Hc.cached(this)?.days.orEmpty(), Health.load(this))
    val plan = if (progPlan != null && coachTweaks.isEmpty()) progPlan
        else Coach.todayPlan(p, day, coachTweaks, sleepH, coachSeed, Coach.personal(CoachStore.body(this)))
    val label = when (kind) {
        StartChoice.Kind.CHALLENGE -> "Oggi il coach propone la sfida «${ch!!.name}»: ${ch.rounds} giri contro il tempo."
        StartChoice.Kind.REST_QUICK -> "Oggi per il coach è riposo: tocca per scegliere lo stesso qualcosa di leggero."
        else -> "Oggi il coach: ${plan.name.substringAfter("· ")} · ${plan.exercises.size} esercizi, circa ${Fitness.planMinutes(plan)} min."
    }
    return CoachToday(kind, plan, ch, label)
}

/**
 * «Inizia allenamento» parte davvero (1.10.0): scheda o sfida del coach di oggi subito;
 * se è riposo o il coach non c'è, scelta rapida in un tocco (niente passaggi morti).
 */
fun MainActivity.startWorkout() {
    val t = coachToday()
    when (t.kind) {
        StartChoice.Kind.COACH_PLAN -> runPlan(t.plan!!, coach = true)
        StartChoice.Kind.CHALLENGE -> runChallenge(t.challenge!!)
        else -> quickStartChoice(t)
    }
}

private fun MainActivity.quickStartChoice(t: CoachToday) {
    val plans = Fitness.plans(this)
    val items = ArrayList<Pair<String, () -> Unit>>()
    if (t.kind == StartChoice.Kind.REST_QUICK && t.plan != null)
        items += "Lo stesso, leggero: ${t.plan.name.substringAfter("· ")} (~${Fitness.planMinutes(t.plan)} min)" to { runPlan(t.plan, coach = true) }
    plans.forEach { p -> items += "▶ ${p.name} · circa ${Fitness.planMinutes(p)} min" to { runPlan(p) } }
    items += "Crea una scheda con il generatore" to { openGenerator() }
    items += if (CoachStore.plan(this) == null) "Imposta il coach (programma su misura)" to { openCoach() }
        else "Apri il coach" to { openCoach() }
    items += "Tabata e intervalli" to { openTabata() }
    items += "Contro il tempo" to { openChallenges() }
    items += "Tutto l'allenamento" to { openTrain() }
    MaterialAlertDialogBuilder(this).setIcon(dialogIcon("🏋️"))
        .setTitle(if (t.kind == StartChoice.Kind.REST_QUICK) "Oggi è riposo: cosa vuoi fare?" else "Da dove vuoi iniziare?")
        .setMessage(t.label)
        .setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }
        .setNegativeButton("Annulla", null).show()
}

fun MainActivity.openCoach() {
    val plan = CoachStore.plan(this) ?: return coachSetup(null) { openCoach() }
    openScreen("Il tuo coach", "⚙️", { coachSetup(CoachStore.plan(this)) { refreshTop() } }, actionDesc = "Impostazioni del coach") { body, scr ->
        fun render() {
            body.removeAllViews()
            val p = CoachStore.plan(this) ?: plan
            val today = LocalDate.now()
            val week = Coach.weekPlan(p, today)
            val day = week.first { it.date == today }
            val sleepH = SleepCalc.lastNightHours(Hc.cached(this)?.days.orEmpty(), Health.load(this))
            val bodyInfo = CoachStore.body(this); val pers = Coach.personal(bodyInfo)
            val prog = CoachStore.program(this); val progPlan = prog?.let { Coach.fromProgram(it, today) }
            val restDay = if (prog != null) progPlan == null else day.goal == null
            sectionLabel(body, "OGGI · SETTIMANA ${Coach.week(p, today)} · LIVELLO ${Moves.LEVELS[Coach.level(p)].uppercase()}")
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = roundBg(col(R.color.card), 18, col(R.color.stroke)); setPadding(dp(16), dp(14), dp(16), dp(14))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            }
            // stessa decisione del pulsante «Inizia allenamento» in home (coachToday)
            val todayInfo = coachToday()
            val ch = todayInfo.challenge
            val todayPlan = todayInfo.plan!!
            val title = when {
                ch != null && coachTweaks.isEmpty() -> "⏱ Contro il tempo: ${ch.name}"
                restDay && coachTweaks.isEmpty() -> "Oggi riposo"
                else -> todayPlan.name.substringAfter("· ")
            }
            card.addView(TextView(this).apply { text = title; textSize = Design.TEXT_TITLE; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)) })
            val notes = buildList {
                if (CoachStore.trainedOn(this@openCoach, today)) add("✓ Oggi ti sei già allenato: bravo!")
                if (SleepCalc.isTired(sleepH)) add("Hai dormito ${Hc.duration((sleepH!! * 60).toLong())}: oggi scheda più leggera.")
                else if (sleepH == null) add("Sonno di stanotte non registrato: la scheda non tiene conto della stanchezza. Puoi scriverlo in Sonno o collegare l'orologio.")
                if (day.note.isNotBlank()) add(day.note)
                if (ch != null && coachTweaks.isEmpty()) add("${ch.rounds} giri da finire il prima possibile, circa ${ch.estMinutes()} min. " + (CoachStore.best(this@openCoach, ch.id).takeIf { it > 0 }?.let { "Il tuo record: ${Challenges.clock(it)}." } ?: "Sarà il tuo primo record."))
                else if (!restDay || coachTweaks.isNotEmpty()) add("${todayPlan.exercises.size} esercizi · circa ${Fitness.planMinutes(todayPlan)} min")
            }
            notes.forEach { n -> card.addView(TextView(this).apply { text = n; textSize = 13.5f; setTextColor(col(R.color.muted)); setPadding(0, dp(4), 0, 0) }) }
            if (ch != null && coachTweaks.isEmpty()) card.addView(primaryButton("▶ Inizia la sfida") { runChallenge(ch) })
            else if (!restDay || coachTweaks.isNotEmpty()) {
                todayPlan.exercises.take(4).forEach { e -> card.addView(TextView(this).apply { text = "• ${e.name} — ${exLine(e)}"; textSize = Design.TEXT_BODY; setTextColor(col(R.color.text)) }) }
                if (todayPlan.exercises.size > 4) card.addView(TextView(this).apply { text = "… e altri ${todayPlan.exercises.size - 4}"; textSize = Design.TEXT_BODY; setTextColor(col(R.color.muted)) })
                card.addView(primaryButton("▶ Inizia") { runPlan(todayPlan, coach = true) })
                card.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = "Cambia esercizi"; isAllCaps = false; setOnClickListener { coachSeed = System.currentTimeMillis(); render() }
                })
            } else card.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Voglio allenarmi lo stesso"; isAllCaps = false; setOnClickListener { coachTweaks = setOf(Coach.Tweak.SHORT); render() }
            })
            body.addView(card)
            sectionLabel(body, "COME STAI OGGI?")
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                Coach.Tweak.values().toList().chunked(2).forEach { row ->
                    addView(LinearLayout(this@openCoach).apply {
                        orientation = LinearLayout.HORIZONTAL
                        row.forEach { t ->
                            val on = t in coachTweaks
                            addView(TextView(this@openCoach).apply {
                                text = t.label; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setPadding(dp(8), dp(10), dp(8), dp(10))
                                setTextColor(if (on) col(R.color.onaccent) else col(R.color.text))
                                background = roundBg(if (on) col(R.color.accent) else col(R.color.card), Design.RADIUS_PILL, if (on) null else col(R.color.stroke))
                                minimumHeight = dp(Design.TOUCH_MIN); contentDescription = t.label + if (on) ", attivo" else ""
                                pressable(Design.RADIUS_PILL); setOnClickListener { coachTweaks = if (on) coachTweaks - t else coachTweaks + t; coachSeed = System.currentTimeMillis(); render() }
                            }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
                        }
                        if (row.size == 1) addView(View(this@openCoach), LinearLayout.LayoutParams(0, 0, 1f))
                    })
                }
            })
            sectionLabel(body, "SU MISURA PER TE")
            if (prog != null) listRow(body, "✨", "Stai seguendo il programma dell'AI", "${prog.plans.size} allenamenti in 4 settimane · tocca per tornare a quello dell'app") {
                MaterialAlertDialogBuilder(this).setTitle("Tornare al programma dell'app?").setMessage("Il programma fatto con l'AI verrà tolto.")
                    .setPositiveButton("Sì") { _, _ -> CoachStore.setProgram(this, null); render() }.setNegativeButton("No", null).show()
            }
            val last = CoachStore.fitResults(this).lastOrNull()
            listRow(body, "📋", "Test di forma", last?.let { r -> val lv = FitTest.levels(r, bodyInfo); "Ultimo: ${java.time.Instant.ofEpochMilli(r.date).atZone(java.time.ZoneId.systemDefault()).toLocalDate().let { "${it.dayOfMonth}/${it.monthValue}" }} · livello ${Moves.LEVELS[lv["overall"] ?: 0].lowercase()}" + if (System.currentTimeMillis() - r.date > 28 * 86_400_000L) " · è ora di rifarlo" else "" }
                ?: "5 minuti per capire da dove partire: flessioni, squat e plank") { openFitTest() }
            listRow(body, "✨", "Programma di 4 settimane con l'AI", if (AiKeys.ready(this).isEmpty()) "Serve la chiave di Groq, Gemini, NVIDIA o OpenRouter" else "Su misura con età, peso, test di forma, attrezzi e spazio") { aiProgramDialog { render() } }
            val optsLine = listOfNotNull(
                p.equip.orEmpty().takeIf { it.isNotEmpty() }?.joinToString(", ") { MoveInfos.EQUIPMENT[it]?.substringBefore(" (")?.lowercase() ?: it } ?: "corpo libero",
                MoveInfos.SPACES[p.space.coerceIn(0, 2)].lowercase(),
                if (p.quiet) "silenzioso" else null,
                p.avoid.orEmpty().takeIf { it.isNotEmpty() }?.let { "proteggo " + it.joinToString(", ") },
            ).joinToString(" · ")
            listRow(body, "⚙️", "Attrezzi, spazio e limiti", optsLine) { coachSetup(CoachStore.plan(this)) { render() } }
            if (pers.notes.isNotEmpty()) body.addView(TextView(this).apply {
                text = pers.notes.joinToString("\n") { "• $it" }; textSize = 13.5f; setTextColor(col(R.color.muted)); setPadding(dp(8), dp(2), dp(8), dp(6))
            })
            if (bodyInfo.age == null || bodyInfo.bmi == null) hintLabel(body, "Inserisci età, altezza e peso in «Fabbisogno»: il coach adatta il programma anche a questi.")
            sectionLabel(body, "CHIEDI AL COACH")
            listRow(body, "✨", "Scrivi al coach", if (AiKeys.ready(this).isEmpty()) "Con Gemini, Groq, NVIDIA o OpenRouter: aggiungi la tua chiave" else "«Ho 15 minuti e mi fanno male le ginocchia…»") { openCoachChat() }
            sectionLabel(body, "LA TUA SETTIMANA")
            week.forEach { d ->
                val name = d.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ITALIAN).replaceFirstChar { it.uppercase() }
                val done = CoachStore.trainedOn(this, d.date)
                val pp = prog?.let { Coach.fromProgram(it, d.date) }
                val rest = if (prog != null) pp == null else d.goal == null
                val what = when { prog != null -> pp?.name?.removePrefix("🤖 ")?.let { "$it · ${Fitness.planMinutes(pp)} min" } ?: "Riposo"
                    d.challenge != null -> "Contro il tempo · ${d.challenge.name}"; d.goal != null -> "${d.goal.label} · ${d.minutes} min"; else -> "Riposo" }
                listRow(body, when { done -> "✅"; rest -> "😴"; prog == null && d.challenge != null -> "⏱"; else -> "🏋️" }, name + if (d.date == today) " · oggi" else "", what + if (done) " · fatto" else "") {}
            }
            sectionLabel(body, "ALTRO")
            listRow(body, "⏱", "Contro il tempo", "Allenamenti a giri con il tuo record personale") { openChallenges() }
            hintLabel(body, "Dopo ogni scheda ti chiedo se è stata facile, giusta o difficile: così il livello si regola da solo. Il programma cresce un po' ogni settimana; ogni quarta settimana è più leggera.")
        }
        scr.refresh = { render() }
        render()
        syncHealthConnect { if (scr.view.isAttachedToWindow) render() }
    }
}

/** Le domande per impostare il programma (obiettivo, giorni, minuti, livello, salti). */
fun MainActivity.coachSetup(cur: CoachPlan?, done: () -> Unit) {
    var goal = cur?.goal ?: "forma"; var days = cur?.days ?: 3; var minutes = cur?.minutes ?: 20
    var level = cur?.let { Coach.level(it) } ?: 0; var noJumps = cur?.noJumps ?: false
    val equip = cur?.equip.orEmpty().toMutableSet(); var space = cur?.space ?: 0; var quiet = cur?.quiet ?: false
    val avoid = cur?.avoid.orEmpty().toMutableSet()
    // bozza automatica delle scelte (1.10.0): chiudere il dialogo non perde tutto
    val draftKey = if (cur == null) "coach_setup_nuovo" else "coach_setup_modifica"
    fun draftFields() = mapOf("goal" to goal, "days" to "$days", "minutes" to "$minutes", "level" to "$level",
        "noJumps" to "$noJumps", "quiet" to "$quiet", "space" to "$space",
        "equip" to equip.joinToString(","), "avoid" to avoid.joinToString(","))
    val draftOriginal = draftFields()
    var draftRestored = false
    Drafts.load(this, draftKey)?.takeIf { Drafts.dirty(draftOriginal, it) }?.let { d ->
        goal = d["goal"]?.takeIf { it in Coach.GOALS } ?: goal
        days = d["days"]?.toIntOrNull()?.coerceIn(2, 6) ?: days
        minutes = d["minutes"]?.toIntOrNull()?.takeIf { it in listOf(10, 15, 20, 30, 45) } ?: minutes
        level = d["level"]?.toIntOrNull()?.coerceIn(0, 2) ?: level
        noJumps = d["noJumps"] == "true"; quiet = d["quiet"] == "true"
        space = d["space"]?.toIntOrNull()?.coerceIn(0, 2) ?: space
        equip.clear(); equip += d["equip"].orEmpty().split(',').filter { it.isNotBlank() }
        avoid.clear(); avoid += d["avoid"].orEmpty().split(',').filter { it.isNotBlank() }
        draftRestored = true
    }
    fun saveDraft() { val f = draftFields(); if (Drafts.dirty(draftOriginal, f)) Drafts.save(this, draftKey, f) else Drafts.clear(this, draftKey) }
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(4), dp(20), dp(4)) }
    lateinit var render: () -> Unit
    fun label(t: String) = box.addView(TextView(this).apply { text = t; textSize = Design.TEXT_CAPTION; letterSpacing = 0.06f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.muted)); setPadding(0, dp(12), 0, dp(4)) })
    fun choices(items: List<String>, sel: Int, pick: (Int) -> Unit) = box.addView(android.widget.HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(LinearLayout(this@coachSetup).apply {
            items.forEachIndexed { i, t ->
                addView(TextView(this@coachSetup).apply {
                    text = t; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setPadding(dp(14), dp(12), dp(14), dp(12))
                    setTextColor(if (i == sel) col(R.color.onaccent) else col(R.color.text))
                    background = roundBg(if (i == sel) col(R.color.accent) else col(R.color.card), Design.RADIUS_PILL, if (i == sel) null else col(R.color.stroke))
                    minimumHeight = dp(Design.TOUCH_MIN); contentDescription = t
                    pressable(Design.RADIUS_PILL); setOnClickListener { pick(i); render() }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
            }
        })
    })
    val goals = Coach.GOALS.keys.toList(); val dayOpts = (2..6).toList(); val minOpts = listOf(10, 15, 20, 30, 45)
    render = {
        box.removeAllViews()
        if (draftRestored) box.addView(TextView(this).apply {
            text = "Bozza ripristinata: avevi iniziato a impostare il programma e non avevi salvato."
            textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); setPadding(0, dp(6), 0, 0)
        })
        saveDraft()
        label("IL TUO OBIETTIVO")
        box.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            goals.forEach { g ->
                val sel = g == goal
                addView(TextView(this@coachSetup).apply {
                    text = (if (sel) "● " else "○ ") + Coach.GOALS[g]!!.first; textSize = Design.TEXT_BODY; setPadding(dp(4), dp(12), dp(4), dp(12))
                    setTextColor(if (sel) col(R.color.accent) else col(R.color.text)); minimumHeight = dp(Design.TOUCH_MIN)
                    contentDescription = Coach.GOALS[g]!!.first; pressable(); setOnClickListener { goal = g; render() }
                })
            }
        })
        label("GIORNI A SETTIMANA"); choices(dayOpts.map { "$it" }, dayOpts.indexOf(days)) { days = dayOpts[it] }
        label("MINUTI PER ALLENAMENTO"); choices(minOpts.map { "$it min" }, minOpts.indexOf(minutes).coerceAtLeast(0)) { minutes = minOpts[it] }
        label("COME TI SENTI ALLENATO"); choices(Moves.LEVELS, level) { level = it }
        box.addView(android.widget.CheckBox(this).apply { text = "Niente salti"; isChecked = noJumps; setOnCheckedChangeListener { _, b -> noJumps = b; saveDraft() }; setPadding(0, dp(10), 0, 0) })
        box.addView(android.widget.CheckBox(this).apply { text = "Silenzioso (vicini di sotto, bambini che dormono)"; isChecked = quiet; setOnCheckedChangeListener { _, b -> quiet = b; saveDraft() } })
        label("ATTREZZI CHE HAI")
        MoveInfos.EQUIPMENT.forEach { (k, v) -> box.addView(android.widget.CheckBox(this).apply { text = v; isChecked = k in equip; setOnCheckedChangeListener { _, b -> if (b) equip += k else equip -= k; saveDraft() } }) }
        label("SPAZIO IN CASA"); choices(MoveInfos.SPACES, space) { space = it }
        label("DA PROTEGGERE (niente esercizi pesanti per…)")
        MoveInfos.BODY_PARTS.forEach { (k, v) -> box.addView(android.widget.CheckBox(this).apply { text = v; isChecked = k in avoid; setOnCheckedChangeListener { _, b -> if (b) avoid += k else avoid -= k; saveDraft() } }) }
    }
    render()
    val b = MaterialAlertDialogBuilder(this).setIcon(dialogIcon("🤖")).setTitle(if (cur == null) "Il tuo programma" else "Cambia programma").setView(android.widget.ScrollView(this).apply { addView(box) })
        .setPositiveButton(if (cur == null) "Comincia" else "Salva") { _, _ ->
            // il livello si tiene «fine» se non è cambiato, così non si perdono i Facile/Difficile
            val lv = if (cur != null && Coach.level(cur) == level) cur.level else level.toDouble()
            CoachStore.save(this, CoachPlan(goal, days, minutes, lv, noJumps, cur?.startDay ?: LocalDate.now().toEpochDay(), equip.toList(), space, quiet, avoid.toList()))
            Drafts.clear(this, draftKey); toast("Programma salvato: ${Coach.GOALS[goal]?.first}, $days giorni a settimana da $minutes minuti"); done()
        }.setNegativeButton("Annulla", null)
    if (cur != null) b.setNeutralButton("Ricomincia") { _, _ -> CoachStore.save(this, CoachPlan(goal, days, minutes, level.toDouble(), noJumps, equip = equip.toList(), space = space, quiet = quiet, avoid = avoid.toList())); CoachStore.setProgram(this, null); Drafts.clear(this, draftKey); toast("Programma ricominciato da oggi"); done() }
    b.show()
}

/** A fine scheda: «Com'è andata?» Il coach alza o abbassa il livello. */
fun MainActivity.coachFeedbackRow(parent: LinearLayout) {
    val p = CoachStore.plan(this) ?: return
    parent.addView(TextView(this).apply { text = "Com'è andata?"; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)); setPadding(0, dp(14), 0, dp(4)) })
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), 0) }
    listOf("Facile", "Giusta", "Difficile").forEachIndexed { i, t ->
        row.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = t; isAllCaps = false; textSize = 13.5f
            setOnClickListener {
                val np = Coach.feedback(p, i); CoachStore.save(this@coachFeedbackRow, np)
                row.removeAllViews()
                row.addView(TextView(this@coachFeedbackRow).apply {
                    text = when (i) { 0 -> "Bene! La prossima volta un po' più dura."; 2 -> "Ok, la prossima volta un po' più leggera."; else -> "Perfetto, continuiamo così." } +
                        if (Coach.level(np) != Coach.level(p)) " Nuovo livello: ${Moves.LEVELS[Coach.level(np)].lowercase()}." else ""
                    textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
                }, LinearLayout.LayoutParams(-1, -2))
            }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
    }
    parent.addView(row)
}

// ======================= chat con l'AI =======================

private val chat = mutableListOf<Pair<String, String>>()   // ("user"|"assistant", testo): resta finché l'app è aperta

fun MainActivity.openCoachChat() {
    lateinit var send: (String) -> Unit
    openScreen("Scrivi al coach", "⚙️", { aiSettings { refreshTop() } }, actionDesc = "Impostazioni AI") { body, scr ->
        val root = scr.view as LinearLayout
        val input = EditText(this).apply {
            hint = "Scrivi una domanda…"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4; background = roundBg(col(R.color.card), 20, col(R.color.stroke)); setPadding(dp(14), dp(10), dp(14), dp(10)); setTextColor(col(R.color.text))
        }
        // bozza automatica: il messaggio scritto a metà non si perde chiudendo la chat
        DraftForm(this, "chat_coach", listOf("testo" to input))
        var busy = false
        fun bubble(role: String, text: String) {
            val mine = role == "user"
            val shown = if (mine) text else Coach.withoutPlan(text).ifBlank { "Ecco la scheda:" }
            body.addView(TextView(this).apply {
                this.text = shown; textSize = Design.TEXT_BODY; setTextColor(if (mine) col(R.color.onaccent) else col(R.color.text)); setTextIsSelectable(true)
                background = roundBg(if (mine) col(R.color.accent) else col(R.color.card), 16, if (mine) null else col(R.color.stroke)); setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { gravity = if (mine) Gravity.END else Gravity.START; setMargins(if (mine) dp(48) else 0, dp(4), if (mine) 0 else dp(48), dp(4)) }
            })
            if (!mine) Coach.parsePlan(text)?.let { plan ->
                body.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; background = roundBg(col(R.color.icbg), 16); setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(2), 0, dp(8)) }
                    addView(TextView(this@openCoachChat).apply { this.text = plan.name; textSize = Design.TEXT_BODY; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)) })
                    val inner = LinearLayout(this@openCoachChat).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, 0) }
                    plan.exercises.forEach { e -> val m = Moves.find(e.name); moveRow(inner, m, e.name, exLine(e), onClick = m?.let { mm -> { showMove(mm) } }) }
                    addView(inner)
                    addView(LinearLayout(this@openCoachChat).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(MaterialButton(this@openCoachChat).apply { this.text = "▶ Inizia"; isAllCaps = false; setOnClickListener { runPlan(plan, coach = true) } }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
                        addView(MaterialButton(this@openCoachChat, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                            this.text = "💾 Salva"; isAllCaps = false
                            setOnClickListener {
                                Fitness.savePlans(this@openCoachChat, Fitness.plans(this@openCoachChat) + plan.copy(id = Fitness.newPlanId()))
                                toast("✓ Scheda salvata in «Schede»: ${plan.name}"); isEnabled = false; this.text = "✓ Salvata"
                            }
                        }, LinearLayout.LayoutParams(0, -2, 1f))
                    })
                })
            }
        }
        fun scrollDown() { (body.parent as? android.widget.ScrollView)?.let { sv -> sv.post { sv.fullScroll(View.FOCUS_DOWN) } } }
        fun renderAll() {
            body.removeAllViews()
            if (chat.isEmpty()) {
                emptyState(body, "✨", "Chiedi al tuo coach", if (AiKeys.ready(this).isEmpty())
                    "Per la chat serve la chiave di un servizio AI: Groq o Google Gemini (hanno un piano gratuito). La chiave resta solo su questo telefono."
                else "Scrivi come a un allenatore: cosa vuoi ottenere, quanto tempo hai, se qualcosa ti fa male. Se serve ti preparo una scheda da fare subito.",
                    if (AiKeys.ready(this).isEmpty()) "Aggiungi la chiave" else null, if (AiKeys.ready(this).isEmpty()) ({ aiSettings { refreshTop() } }) else null)
                if (AiKeys.ready(this).isNotEmpty()) {
                    sectionLabel(body, "PER ESEMPIO")
                    listOf("Ho 15 minuti, fammi una scheda per le gambe senza salti", "Mi fa male la parte bassa della schiena: cosa posso fare?", "Come miglioro le flessioni se ne faccio solo 3?", "Domani corro 5 km: cosa faccio oggi?")
                        .forEach { q -> listRow(body, "💬", q, null) { send(q) } }
                }
            } else {
                body.addView(TextView(this).apply { text = "Nuova conversazione"; textSize = Design.TEXT_BODY; setTextColor(col(R.color.accent)); gravity = Gravity.CENTER_VERTICAL or Gravity.END; setPadding(dp(6), dp(4), dp(6), dp(4)); minimumHeight = dp(Design.TOUCH_MIN); contentDescription = "Nuova conversazione"; pressable(); setOnClickListener { chat.clear(); renderAll() } })
                chat.forEach { (r, t) -> bubble(r, t) }
            }
            scrollDown()
        }
        val thinking = TextView(this).apply { text = "Il coach sta scrivendo…"; textSize = Design.TEXT_BODY; setTextColor(col(R.color.muted)); setPadding(dp(6), dp(6), dp(6), dp(6)) }
        send = { text ->
            val q = text.trim()
            if (q.isNotEmpty() && !busy) {
                if (AiKeys.ready(this).isEmpty()) aiSettings { refreshTop() }
                else {
                    busy = true; input.setText("")
                    if (chat.isEmpty()) body.removeAllViews()
                    chat += "user" to q; bubble("user", q); body.addView(thinking); scrollDown()
                    io.execute {
                        val r = CoachAi.ask(this, chat.toList())
                        runOnUiThread {
                            busy = false; body.removeView(thinking)
                            r.onSuccess { a -> chat += "assistant" to a; bubble("assistant", a) }
                                .onFailure { e ->
                                    chat.removeLastOrNull()
                                    body.addView(TextView(this).apply { this.text = "Non sono riuscito a chiedere al coach.\n${e.message}"; textSize = Design.TEXT_BODY; setTextColor(col(R.color.danger)); setPadding(dp(6), dp(6), dp(6), dp(2)) })
                                    body.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                                        this.text = "Riprova"; isAllCaps = false
                                        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(6), 0, 0, dp(8)) }
                                        setOnClickListener { send(q) }
                                    })
                                    input.setText(q)
                                }
                            scrollDown()
                        }
                    }
                }
            }
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(6), dp(10), dp(10)); setBackgroundColor(col(R.color.bg))
            addView(input, LinearLayout.LayoutParams(0, -2, 1f))
            addView(iconBox("📤", Design.TOUCH_MIN).apply {
                background = primaryBg(Design.RADIUS_PILL); (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8); contentDescription = "Invia"
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES; pressable(Design.RADIUS_PILL); setOnClickListener { send(input.text.toString()) }
                ((this as android.widget.FrameLayout).getChildAt(0) as? IconView)?.color = col(R.color.onaccent)
            })
        }
        root.addView(bar)
        scr.refresh = { renderAll() }
        renderAll()
    }
}

/** Apre le impostazioni dell'AI (la schermata sta in AiSettingsUi.kt). Si apre dopo che la schermata corrente è finita, così non finisce sotto. */
fun MainActivity.aiSettings(done: () -> Unit) { window.decorView.post { openAiSettings(done) } }

// ======================= contro il tempo =======================

fun MainActivity.openChallenges() {
    openScreen("Contro il tempo") { body, scr ->
        fun render() {
            body.removeAllViews()
            hintLabel(body, "Fai tutti i giri il prima possibile, con riposi brevi quando servono. Il tempo diventa il tuo record: la volta dopo prova a batterlo.")
            Moves.LEVELS.forEachIndexed { i, lv ->
                val l = Challenges.ALL.filter { it.level == i + 1 }
                if (l.isEmpty()) return@forEachIndexed
                sectionLabel(body, lv.uppercase())
                l.forEach { ch ->
                    val pb = CoachStore.best(this, ch.id)
                    listRow(body, "⏱", ch.name, "${ch.rounds} giri: " + ch.items.joinToString(", ") { it.label() } + " · " + (if (pb > 0) "record ${Challenges.clock(pb)}" else "circa ${ch.estMinutes()} min")) { showChallenge(ch) }
                }
            }
        }
        scr.refresh = { render() }
        render()
    }
}

private fun MainActivity.showChallenge(ch: ForTime) {
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(6), dp(20), dp(4)) }
    box.addView(TextView(this).apply { text = ch.note + "\n${ch.rounds} giri di:"; textSize = Design.TEXT_BODY; setTextColor(col(R.color.text)); setPadding(0, 0, 0, dp(6)) })
    ch.items.forEach { it -> moveRow(box, it.move, it.label(), it.move?.let { m -> m.how.substringBefore('.') + "." }, onClick = it.move?.let { m -> { showMove(m) } }) }
    val pb = CoachStore.best(this, ch.id)
    if (pb > 0) box.addView(TextView(this).apply { text = "Il tuo record: ${Challenges.clock(pb)} (${CoachStore.tries(this@showChallenge, ch.id)} volte)"; textSize = Design.TEXT_BODY; setTextColor(col(R.color.accent)); setPadding(0, dp(8), 0, 0) })
    MaterialAlertDialogBuilder(this).setIcon(dialogIcon("⏱")).setTitle(ch.name).setView(android.widget.ScrollView(this).apply { addView(box) })
        .setPositiveButton("▶ Via!") { _, _ -> runChallenge(ch) }.setNegativeButton("Chiudi", null).show()
}

/** Il cronometro sale; tocchi «Fatto» a ogni esercizio; alla fine il tempo e, se è il caso, il nuovo record. */
fun MainActivity.runChallenge(ch: ForTime) {
    val steps = ch.steps()
    var i = 0; var startedAt = 0L; var pausedAt = 0L; var pausedTotal = 0L
    var ticker: CountDownTimer? = null
    var finished = false
    val tone = runCatching { android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 80) }.getOrNull()
    val voice = Fitness.voice(this)
    fun say(t: String) { if (voice) speak(t) }
    openScreen(ch.name) { body, s ->
        val clock = TextView(this).apply { textSize = 56f; setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; setTextColor(col(R.color.text)) }
        fun elapsed() = if (startedAt == 0L) 0L else (if (pausedAt > 0) pausedAt else System.currentTimeMillis()) - startedAt - pausedTotal
        lateinit var render: () -> Unit
        fun finish() {
            ticker?.cancel(); finished = true
            val ms = elapsed()
            val isNew = CoachStore.recordTime(this, ch.id, ms)
            val min = (ms / 60000).toInt().coerceAtLeast(1)
            Fitness.addAct(this, Act(UUID.randomUUID().toString(), "fortime", "⏱ ${ch.name} · ${Challenges.clock(ms)}", startedAt, min, 0.0, Fitness.kcalForSession(Food.profile(this).weightKg, min) * 1.4))
            body.removeAllViews()
            body.addView(iconBox("🏅", 110).apply { (layoutParams as LinearLayout.LayoutParams).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(24) } })
            body.addView(TextView(this).apply { text = Challenges.clock(ms); textSize = 52f; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; setTextColor(col(R.color.text)) })
            body.addView(TextView(this).apply {
                text = if (isNew) "🎉 Nuovo record personale!" else "Il tuo record resta ${Challenges.clock(CoachStore.best(this@runChallenge, ch.id))}"
                textSize = Design.TEXT_TITLE; gravity = Gravity.CENTER; setTextColor(if (isNew) col(R.color.accent) else col(R.color.muted)); setPadding(0, dp(4), 0, dp(8))
            })
            if (isNew) confetti()
            coachFeedbackRow(body)
            body.addView(primaryButton("Chiudi") { pop() })
            runCatching { tone?.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 500) }
            say(if (isNew) "Finito! Nuovo record: ${ms / 60000} minuti e ${ms / 1000 % 60} secondi." else "Finito! ${ms / 60000} minuti e ${ms / 1000 % 60} secondi.")
        }
        render = {
            body.removeAllViews()
            val (round, item) = steps[i]
            body.addView(progressBar(i.toDouble() / steps.size, col(R.color.accent), 6))
            body.addView(TextView(this).apply { text = "Giro $round di ${ch.rounds} · esercizio ${i % ch.items.size + 1} di ${ch.items.size}"; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)); setPadding(0, dp(4), 0, 0) })
            body.addView(clock); clock.text = Challenges.clock(elapsed())
            body.addView(TextView(this).apply { text = item.label(); textSize = Design.TEXT_HEADING; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; setTextColor(col(R.color.text)); setPadding(dp(8), dp(4), dp(8), dp(4)) })
            item.move?.let { m -> body.addView(moveView(m, 170).apply { setOnClickListener { showMove(m) } }) }
            steps.getOrNull(i + 1)?.let { (r, nx) -> body.addView(TextView(this).apply { text = "Dopo: ${nx.label()}" + if (r != round) " (giro $r)" else ""; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)); setPadding(0, dp(6), 0, 0) }) }
            body.addView(MaterialButton(this).apply {
                text = if (i == steps.lastIndex) "🏁 Fatto: finito!" else "✓ Fatto"; isAllCaps = false; textSize = Design.TEXT_TITLE
                layoutParams = LinearLayout.LayoutParams(-1, dp(72)).apply { setMargins(dp(12), dp(10), dp(12), dp(6)) }
                setOnClickListener {
                    if (pausedAt > 0) return@setOnClickListener
                    runCatching { tone?.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 120) }
                    if (i == steps.lastIndex) finish() else { i++; render(); say(steps[i].second.label().replace(" · ", " ")) }
                }
            })
            body.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = if (pausedAt > 0) "▶ Riprendi" else "⏸ Pausa"; isAllCaps = false; setTextColor(col(R.color.muted))
                layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { setMargins(dp(12), dp(6), dp(12), dp(6)) }
                setOnClickListener {
                    if (pausedAt > 0) { pausedTotal += System.currentTimeMillis() - pausedAt; pausedAt = 0 } else pausedAt = System.currentTimeMillis()
                    render()
                }
            })
            CoachStore.best(this, ch.id).takeIf { it > 0 }?.let { pb -> body.addView(TextView(this).apply { text = "Record da battere: ${Challenges.clock(pb)}"; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)) }) }
        }
        // 3-2-1 e via: il cronometro parte dopo
        body.addView(TextView(this).apply { text = "${ch.rounds} giri di: " + ch.items.joinToString(", ") { it.label() }; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)); setPadding(dp(12), dp(24), dp(12), dp(12)) })
        val count = TextView(this).apply { textSize = 96f; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; setTextColor(col(R.color.accent)); text = "3" }
        body.addView(count)
        say("${ch.name}. ${ch.rounds} giri. Pronti.")
        ticker = object : CountDownTimer(4000, 250) {
            var last = -1L
            override fun onTick(ms: Long) { val n = ms / 1000; if (n != last && n in 1..3) { last = n; count.text = "$n"; say("$n") } }
            override fun onFinish() {
                startedAt = System.currentTimeMillis(); say("Via! " + steps[0].second.label().replace(" · ", " ")); render()
                ticker = object : CountDownTimer(24 * 3_600_000L, 500) {
                    override fun onTick(ms: Long) { if (!finished) clock.text = Challenges.clock(elapsed()) }
                    override fun onFinish() {}
                }.start()
            }
        }.start()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        s.onClose = { ticker?.cancel(); tone?.release(); stopSpeaking(); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        s.back = {
            if (finished || startedAt == 0L) false
            else { MaterialAlertDialogBuilder(this).setTitle("Interrompere la sfida?").setMessage("Il tempo non verrà salvato.").setPositiveButton("Interrompi") { _, _ -> pop() }.setNegativeButton("Continua", null).show(); true }
        }
    }
}


// ======================= programma di 4 settimane con l'AI =======================

fun MainActivity.aiProgramDialog(done: () -> Unit) {
    val p = CoachStore.plan(this) ?: return coachSetup(null) { aiProgramDialog(done) }
    if (AiKeys.ready(this).isEmpty()) { aiSettings { }; return }
    val extra = field("Richieste (facoltativo): es. «niente salti, voglio rinforzare la schiena»", null, multiline = true).apply { minLines = 2 }
    val draft = DraftForm(this, "programma_ai", listOf("richieste" to extra))
    val box = form(TextView(this).apply {
        text = "L'AI prepara ${p.days} allenamenti a settimana per 4 settimane, da circa ${p.minutes} minuti, per «${Coach.GOALS[p.goal]?.first}». Tiene conto di attrezzi, spazio, test di forma" +
            (if (AiKeys.sendProfile(this@aiProgramDialog)) ", età e peso." else " (età e peso solo se li permetti nelle impostazioni della chat).")
        textSize = Design.TEXT_BODY; setTextColor(col(R.color.text)); setPadding(0, 0, 0, dp(10))
    }, extra)
    draftHint(box, draft.restored)
    fun generate() {
        val wait = MaterialAlertDialogBuilder(this).setTitle("Sto preparando il programma…").setView(loadingView("Può volerci fino a un minuto.")).setCancelable(false).show()
        io.execute {
            val r = CoachAi.ask(this, listOf("user" to Coach.programRequest(p, extra.text.toString())), maxTokens = 6000)
            runOnUiThread {
                wait.dismiss()
                r.onSuccess { text ->
                    val plans = Coach.parseProgram(text)
                    if (plans == null) errorDialog("Il programma non si legge",
                        "L'AI non ha risposto nel formato giusto. A volte basta una seconda volta.\n\n" + Coach.withoutPlan(text).take(600)) { generate() }
                    else {
                        draft.done()
                        CoachStore.setProgram(this, Coach.AiProgram(LocalDate.now().toEpochDay(), p.days, plans))
                        MaterialAlertDialogBuilder(this).setTitle("✓ Programma pronto").setMessage("${plans.size} allenamenti. Li trovi giorno per giorno nel coach.\n\n" + Coach.withoutPlan(text).substringBefore("{").trim().take(500))
                            .setPositiveButton("Ok") { _, _ -> done() }.show()
                    }
                }.onFailure { e -> errorDialog("Non sono riuscito a chiedere all'AI", e.message) { generate() } }
            }
        }
    }
    MaterialAlertDialogBuilder(this).setIcon(dialogIcon("✨")).setTitle("Programma con l'AI").setView(box)
        .setPositiveButton("Prepara") { _, _ -> generate() }.setNegativeButton("Annulla", null).show()
}

// ======================= test di forma =======================

/** Flessioni in 1 minuto, squat in 1 minuto, plank più lungo possibile, battito a riposo: da qui il livello. */
fun MainActivity.openFitTest() {
    var step = 0; var pushups = 0; var squats = 0; var plank = 0; var timer: CountDownTimer? = null
    val tone = runCatching { android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 80) }.getOrNull()
    val voice = Fitness.voice(this)
    fun say(t: String) { if (voice) speak(t) }
    fun beep(long: Boolean = false) { runCatching { tone?.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, if (long) 500 else 120) } }
    openScreen("Test di forma") { body, s ->
        lateinit var render: () -> Unit
        fun title(t: String) = body.addView(TextView(this).apply { text = t; textSize = Design.TEXT_HEADING; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; setTextColor(col(R.color.text)); setPadding(dp(8), dp(10), dp(8), dp(4)) })
        fun note(t: String) = body.addView(TextView(this).apply { text = t; textSize = 14.5f; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)); setPadding(dp(10), dp(4), dp(10), dp(8)) })
        fun big(t: String) = TextView(this).apply { text = t; textSize = Design.TEXT_COUNTER; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; setTextColor(col(R.color.accent)) }
        /** Un minuto di ripetizioni: tocchi +1 a ognuna; alla fine si può correggere il numero. */
        fun minuteTest(name: String, moveId: String, hint: String, set: (Int) -> Unit) {
            var count = 0; var running = false
            title("${step}/3 · $name"); note(hint)
            Moves.byId(moveId)?.let { m -> body.addView(moveView(m, 150).apply { setOnClickListener { showMove(m) } }) }
            val clock = TextView(this).apply { text = "1:00"; textSize = Design.TEXT_HEADING; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)) }
            val counter = big("0")
            body.addView(clock); body.addView(counter)
            val main = primaryButton("▶ Via (60 secondi)") {}
            main.setOnClickListener {
                if (!running) {
                    running = true; main.text = "＋1 (tocca a ogni ripetizione)"; say("Via!"); beep()
                    timer = object : CountDownTimer(60_000, 250) {
                        override fun onTick(ms: Long) { val left = (ms + 999) / 1000; clock.text = Fitness.clock(left.toInt()); if (left == 10L && clock.tag != 10) { clock.tag = 10; say("Dieci secondi") } }
                        override fun onFinish() {
                            beep(true); say("Stop! $count."); running = false; main.text = "Avanti ✓"
                            main.setOnClickListener { set(count); step++; render() }
                        }
                    }.start()
                } else { count++; counter.text = "$count"; beep() }
            }
            body.addView(main)
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0)
                fun b(t: String, d: Int) = addView(MaterialButton(this@openFitTest, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply { text = t; setOnClickListener { count = (count + d).coerceAtLeast(0); counter.text = "$count" } })
                b("− 1", -1); addView(TextView(this@openFitTest).apply { text = "  correggi  "; setTextColor(col(R.color.muted)) }); b("+ 1", 1)
            })
        }
        render = {
            timer?.cancel(); body.removeAllViews()
            when (step) {
                0 -> {
                    emptyState(body, "📋", "Il test di forma", "Tre prove, circa 5 minuti: flessioni in un minuto, squat in un minuto e plank finché ce la fai. Fai qualche minuto di riscaldamento prima. Riposa quanto vuoi tra una prova e l'altra.\n\nSe hai problemi di cuore, pressione o dolori, chiedi prima al medico.", "Comincia") { step = 1; render() }
                }
                1 -> minuteTest("Flessioni", "flessioni", "Quante più flessioni puoi in un minuto, fatte bene. Vanno bene anche sulle ginocchia (segnalo nel conteggio come le altre).") { pushups = it }
                2 -> minuteTest("Squat", "squat", "Quanti più squat puoi in un minuto, scendendo con le cosce parallele al pavimento.") { squats = it }
                3 -> {
                    title("3/3 · Plank"); note("Tieni il plank sugli avambracci finché riesci a stare dritto. Tocca «Stop» quando il bacino cade.")
                    Moves.byId("plank")?.let { m -> body.addView(moveView(m, 150)) }
                    val counter = big("0:00"); body.addView(counter)
                    var started = 0L
                    val main = primaryButton("▶ Via") {}
                    main.setOnClickListener {
                        if (started == 0L) {
                            started = System.currentTimeMillis(); main.text = "■ Stop"; say("Via!"); beep()
                            timer = object : CountDownTimer(30 * 60_000L, 250) {
                                override fun onTick(ms: Long) { val sec = ((System.currentTimeMillis() - started) / 1000).toInt(); counter.text = Fitness.clock(sec); if (sec > 0 && sec % 30 == 0 && counter.tag != sec) { counter.tag = sec; say("$sec secondi") } }
                                override fun onFinish() {}
                            }.start()
                        } else { timer?.cancel(); plank = ((System.currentTimeMillis() - started) / 1000).toInt(); beep(true); say("Bravo! $plank secondi."); step = 4; render() }
                    }
                    body.addView(main)
                }
                else -> {
                    val b = CoachStore.body(this)
                    val hr = field("Battito a riposo (facoltativo)", b.restHr?.toString(), number = true)
                    val prev = CoachStore.fitResults(this).lastOrNull()
                    val r = FitResult(System.currentTimeMillis(), pushups, squats, plank, b.restHr)
                    val lv = FitTest.levels(r, b)
                    title("Risultato")
                    body.addView(statRow(Triple("Flessioni", "$pushups", Moves.LEVELS[lv["upper"]!!].lowercase()), Triple("Squat", "$squats", Moves.LEVELS[lv["legs"]!!].lowercase()), Triple("Plank", Fitness.clock(plank), Moves.LEVELS[lv["core"]!!].lowercase())))
                    body.addView(TextView(this).apply { text = "Livello generale: ${Moves.LEVELS[lv["overall"]!!]}"; textSize = Design.TEXT_TITLE; gravity = Gravity.CENTER; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.accent)); setPadding(0, dp(12), 0, dp(4)) })
                    prev?.let { FitTest.progress(it, r) }?.takeIf { it.isNotEmpty() }?.let { note("Rispetto all'ultima volta: " + it.joinToString(", ")) }
                    if (b.age == null) note("Con l'età in «Fabbisogno» il livello tiene conto anche di quella.")
                    body.addView(form(hr))
                    body.addView(primaryButton("Salva e usa nel coach") {
                        val res = r.copy(restHr = hr.text.toString().toIntOrNull()?.takeIf { it in 30..200 })
                        CoachStore.addFitResult(this, res)
                        val cp = CoachStore.plan(this)
                        if (cp != null) CoachStore.save(this, cp.copy(level = lv["overall"]!!.toDouble()))
                        else CoachStore.save(this, CoachPlan(level = lv["overall"]!!.toDouble()))
                        confetti(); toast("✓ Salvato: il coach parte dal livello ${Moves.LEVELS[lv["overall"]!!].lowercase()}"); pop()
                    })
                    hintLabel(body, "Rifai il test ogni 4 settimane per vedere i progressi.")
                }
            }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        s.onClose = { timer?.cancel(); tone?.release(); stopSpeaking(); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        render()
    }
}
