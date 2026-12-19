package com.micmax.cibo

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Progressi (1.11.0): una sola schermata che mette insieme i dati che l'app ha già —
 * peso e misure, passi, allenamenti, sonno, calorie e acqua, obiettivi, record e coach.
 * Nessuna raccolta nuova e nessun formato nuovo: si legge dagli archivi esistenti e
 * ogni sezione porta alla schermata dove quel dato si registra o si modifica.
 */

/** Conti dei Progressi, puri e provati con i test (niente Android qui dentro). */
object ProgressCalc {

    /** Le chiavi giorno («2026-12-19») degli ultimi [n] giorni, dal più vecchio a oggi. */
    fun lastDayKeys(now: Long, n: Int): List<String> {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        return (n - 1 downTo 0).map { back ->
            val c = cal.clone() as Calendar
            c.add(Calendar.DAY_OF_YEAR, -back)
            Food.dayKey(c.timeInMillis)
        }
    }

    /** Calorie per giorno negli ultimi [n] giorni (0 = niente registrato quel giorno). */
    fun kcalPerDay(entries: List<FoodEntry>, now: Long, n: Int = 7): List<Double> {
        val byDay = entries.groupBy { Food.dayKey(it.time) }
        return lastDayKeys(now, n).map { k -> byDay[k]?.sumOf { it.kcal } ?: 0.0 }
    }

    /** Media calorie dei soli giorni registrati negli ultimi [n]; null se non c'è niente. Restituisce (media, giorni). */
    fun kcalAverage(entries: List<FoodEntry>, now: Long, n: Int = 7): Pair<Double, Int>? {
        val days = kcalPerDay(entries, now, n).filter { it > 0 }
        return if (days.isEmpty()) null else days.average() to days.size
    }

    /** Media acqua (ml) dei soli giorni registrati negli ultimi [n]; null se non c'è niente. Restituisce (media, giorni). */
    fun waterAverage(waterDays: Map<String, Int>, now: Long, n: Int = 7): Pair<Double, Int>? {
        val days = lastDayKeys(now, n).mapNotNull { waterDays[it] }.filter { it > 0 }
        return if (days.isEmpty()) null else days.average() to days.size
    }

    /**
     * Peso: ultimo valore, variazione rispetto alla misura più vecchia degli ultimi [windowDays]
     * giorni (o alla più vecchia in assoluto se nella finestra c'è solo l'ultima) e quante misure ci sono.
     * Null se non c'è nessuna misura di peso.
     */
    fun weightSummary(measures: List<Measure>, windowDays: Int = 30): Triple<Double, Double, Int>? {
        val w = measures.filter { it.type == "peso" }.sortedBy { it.time }
        if (w.isEmpty()) return null
        val last = w.last()
        val from = last.time - windowDays * 86_400_000L
        val ref = w.firstOrNull { it.time >= from && it !== last } ?: last
        return Triple(last.v1, last.v1 - ref.v1, w.size)
    }

    /** Media passi degli ultimi [n] giorni di calendario con dati; null se non ce ne sono (niente settimane vecchie spacciate per recenti). */
    fun stepsAverage(days: List<Hc.Day>, n: Int = 7, now: Long = System.currentTimeMillis()): Double? {
        val keys = lastDayKeys(now, n).toSet()
        val v = days.filter { it.date in keys }.map { it.steps }.filter { it > 0 }
        return if (v.isEmpty()) null else v.average()
    }

    /**
     * Ore di sonno per notte, dal più vecchio: prima l'orologio (ultime [n] notti con dati),
     * altrimenti le ore inserite a mano. Vuoto se non c'è niente.
     */
    fun sleepHours(days: List<Hc.Day>, manual: List<Measure>, n: Int = 14, now: Long = System.currentTimeMillis()): List<Double> {
        val keys = lastDayKeys(now, n).toSet()
        val watch = days.filter { it.date in keys && it.sleepMin in 30..960 }.sortedBy { it.date }.map { it.sleepMin / 60.0 }
        if (watch.isNotEmpty()) return watch
        val from = now - n * 86_400_000L
        return manual.filter { it.type == "sonno" && it.v1 in 0.5..16.0 && it.time in from..now }.sortedBy { it.time }.map { it.v1 }
    }

    /** Allenamenti negli ultimi [days] giorni (app + orologio, già uniti in [times]). */
    fun workoutsIn(times: List<Long>, now: Long, days: Int = 30): Int =
        times.count { it in (now - days * 86_400_000L)..now }

    /** Minuti di allenamento negli ultimi [days] giorni: attività dell'app più sessioni dell'orologio. */
    fun workoutMinutes(acts: List<Act>, exercises: List<Hc.Exercise>, now: Long, days: Int = 30): Int {
        val from = now - days * 86_400_000L
        val appActs = acts.filter { it.start in from..now }
        val app = appActs.sumOf { it.durationMin }
        // stessa sessione registrata da app e orologio (entro 90 minuti): conta una volta, come nel conteggio
        val watch = exercises.filter { it.start in from..now }
            .filter { ex -> appActs.none { kotlin.math.abs(it.start - ex.start) <= 90 * 60_000L } }
            .sumOf { ((it.end - it.start) / 60_000L).toInt().coerceAtLeast(0).coerceAtMost(1440) }
        return app + watch
    }

    /** Vero se non c'è ancora nessun dato da mostrare (stato vuoto unico con invito all'azione). */
    fun isEmpty(entries: List<FoodEntry>, waterDays: Map<String, Int>, measures: List<Measure>,
                times: List<Long>, days: List<Hc.Day>): Boolean =
        entries.isEmpty() && waterDays.values.none { it > 0 } && measures.isEmpty() &&
            times.isEmpty() && days.none { it.steps > 0 || it.sleepMin > 0 }
}

fun MainActivity.openProgress() {
    openScreen("Progressi") { body, scr ->
        fun render() {
            body.removeAllViews()
            val now = System.currentTimeMillis()
            val entries = Food.load(this)
            val water = Food.waterDays(this)
            val measures = Health.load(this)
            val times = Fitness.allTimes(this)
            val snap = Hc.cached(this)
            val hcDays = snap?.days.orEmpty()

            if (ProgressCalc.isEmpty(entries, water, measures, times, hcDays)) {
                emptyState(body, "📈", "Ancora nessun progresso",
                    "Qui vedrai insieme peso, passi, allenamenti, sonno, calorie e acqua. Comincia registrando un allenamento, un pasto o il peso: i grafici nascono da soli.",
                    "Registra un allenamento") { addActDialog { render() } }
                listRow(body, "🍽", "Aggiungi un pasto", "Diario di oggi: calorie e macro") { addMealMenu() }
                listRow(body, "⚖️", "Registra il peso", "Peso e misure con il grafico") { openBody() }
                return
            }

            // ---------- questa settimana ----------
            val wGoal = Fitness.weeklyGoal(this).coerceAtLeast(1)
            val weekN = Fitness.weekCount(times)
            val streak = Fitness.streakWeeks(times, wGoal)
            val stepsAvg = ProgressCalc.stepsAverage(hcDays, 7)
            sectionLabel(body, "QUESTA SETTIMANA")
            body.addView(statRow(
                Triple("Allenamenti", "$weekN / $wGoal", "obiettivo della settimana"),
                Triple("Serie", if (streak > 0) "$streak" else "—", if (streak == 1) "settimana di fila" else "settimane di fila"),
                Triple("Passi", stepsAvg?.let { String.format(Locale.ITALIAN, "%,d", it.toLong()) } ?: "—", "media 7 giorni")))
            body.addView(progressBar(weekN.toDouble() / wGoal, if (weekN >= wGoal) col(R.color.success) else col(R.color.accent)))
            hintLabel(body, when {
                weekN >= wGoal -> "Obiettivo della settimana raggiunto. Continua così."
                weekN == 0 -> "Nessun allenamento questa settimana: anche 10 minuti contano."
                else -> "Ancora ${wGoal - weekN} ${if (wGoal - weekN == 1) "allenamento" else "allenamenti"} per l'obiettivo della settimana."
            })

            // ---------- peso e misure ----------
            sectionLabel(body, "PESO E MISURE")
            val weight = ProgressCalc.weightSummary(measures)
            if (weight == null) {
                listRow(body, "⚖️", "Registra il peso", "Nessuna misura ancora: tocca per aggiungerla e vedere l'andamento") { openBody() }
            } else {
                val (lastKg, delta, count) = weight
                body.addView(statRow(
                    Triple("Peso", String.format(Locale.ITALIAN, "%.1f kg", lastKg), "ultima misura"),
                    Triple("Variazione", if (count < 2) "—" else String.format(Locale.ITALIAN, "%+.1f kg", delta), "ultimi 30 giorni"),
                    Triple("Misure", "$count", "di peso registrate")))
                val series = measures.filter { it.type == "peso" }.sortedBy { it.time }.takeLast(30)
                if (series.size >= 2) body.addView(LineChartView(this).apply {
                    series1 = series.map { it.v1 }
                    labels = series.map { SimpleDateFormat("d MMM", Locale.ITALIAN).format(Date(it.time)) }
                    unit = "kg"; color1 = col(R.color.accent); gridColor = col(R.color.stroke); textColor = col(R.color.muted)
                    contentDescription = "Grafico del peso: ultima misura ${String.format(Locale.ITALIAN, "%.1f", lastKg)} kg, variazione ${String.format(Locale.ITALIAN, "%+.1f", delta)} kg"
                    layoutParams = LinearLayout.LayoutParams(-1, dp(160)).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) }
                })
                listRow(body, "⚖️", "Peso e misure", "Aggiungi una misura o guarda lo storico") { openBody() }
            }
            // ultime misure diverse dal peso, se ci sono (pressione, glicemia…)
            Health.TYPES.keys.filter { it != "peso" }.mapNotNull { t -> Health.last(this, t)?.let { t to it } }
                .sortedByDescending { it.second.time }.take(3).forEach { (t, m) ->
                    val label = Health.TYPES[t]?.first?.substringAfter(' ') ?: t
                    listRow(body, Health.TYPES[t]?.first?.substringBefore(' ') ?: "📏", "$label: ${Health.fmt(m)}",
                        SimpleDateFormat("EEE d MMM", Locale.ITALIAN).format(Date(m.time))) { openBody(t) }
                }

            // ---------- passi e sonno ----------
            sectionLabel(body, "PASSI E SONNO")
            val stepGoal = Food.stepsGoal(this)
            val sleepGoal = Food.sleepGoalMin(this)
            val sleep = ProgressCalc.sleepHours(hcDays, measures)
            body.addView(statRow(
                Triple("Passi", stepsAvg?.let { String.format(Locale.ITALIAN, "%,d", it.toLong()) } ?: "—", "media · obiettivo ${String.format(Locale.ITALIAN, "%,d", stepGoal)}"),
                Triple("Sonno", if (sleep.isEmpty()) "—" else Hc.duration((sleep.average() * 60).toLong()), "media · obiettivo ${Food.sleepGoalLabel(sleepGoal)}"),
                Triple("Notti", if (sleep.isEmpty()) "—" else "${sleep.size}", "con dati di sonno")))
            val last7 = Hc.last(hcDays, 7)
            if (last7.any { it.steps > 0 }) {
                val max = maxOf(stepGoal.toDouble(), last7.maxOf { it.steps }.toDouble())
                last7.forEach { d ->
                    val label = SimpleDateFormat("EEE d", Locale.ITALIAN)
                        .format(SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(d.date) ?: Date())
                    val line = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        contentDescription = "$label: ${String.format(Locale.ITALIAN, "%,d", d.steps)} passi"
                    }
                    line.addView(TextView(this).apply { text = label; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)) },
                        LinearLayout.LayoutParams(dp(64), -2))
                    line.addView(progressBar(d.steps / max, if (d.steps >= stepGoal) col(R.color.success) else col(R.color.accent)),
                        LinearLayout.LayoutParams(0, dp(10), 1f))
                    line.addView(TextView(this).apply {
                        text = String.format(Locale.ITALIAN, "%,d", d.steps); textSize = Design.TEXT_CAPTION
                        setTextColor(col(R.color.text)); gravity = Gravity.END
                    }, LinearLayout.LayoutParams(dp(64), -2))
                    body.addView(line)
                }
                listRow(body, "👟", "Passi", "Oggi, ultimi 7 giorni e obiettivo") { openSteps() }
            } else {
                listRow(body, "👟", "Collega l'orologio per i passi", "Con Health Connect i passi arrivano da soli") { openHcConnect() }
            }
            if (sleep.size >= 2) body.addView(LineChartView(this).apply {
                series1 = sleep; unit = "h"
                color1 = col(R.color.ai); gridColor = col(R.color.stroke); textColor = col(R.color.muted)
                bandLo = 7.0; bandHi = 9.0; bandLabel = "consigliate 7–9 h"
                contentDescription = "Grafico del sonno: media ${Hc.duration((sleep.average() * 60).toLong())} a notte"
                layoutParams = LinearLayout.LayoutParams(-1, dp(140)).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) }
            })
            if (sleep.isEmpty()) listRow(body, "🌙", "Registra il sonno", "Collega l'orologio oppure scrivi le ore a mano") { openSleep() }
            else listRow(body, "🌙", "Sonno", "Ultime notti, fasi e promemoria per andare a letto") { openSleep() }

            // ---------- allenamenti, record e coach ----------
            sectionLabel(body, "ALLENAMENTI")
            val acts = Fitness.acts(this)
            body.addView(statRow(
                Triple("Ultimi 30 giorni", "${ProgressCalc.workoutsIn(times, now)}", "allenamenti"),
                Triple("Minuti", "${ProgressCalc.workoutMinutes(acts, snap?.exercises.orEmpty(), now)}", "negli ultimi 30 giorni"),
                Triple("In tutto", "${times.size}", "allenamenti registrati")))
            if (times.isEmpty()) {
                listRow(body, "🏋️", "Inizia il primo allenamento", "Scheda del coach, Tabata o a mano: qui vedrai la serie crescere") { startWorkout() }
            } else {
                listRow(body, "📅", "Allenamenti fatti", "Storico completo, anche quelli dell'orologio") { openActs() }
            }
            val records = Challenges.ALL.mapNotNull { ch -> CoachStore.best(this, ch.id).takeIf { it > 0 }?.let { ch to it } }
            if (records.isNotEmpty()) {
                sectionLabel(body, "RECORD «CONTRO IL TEMPO»")
                records.forEach { (ch, best) ->
                    listRow(body, "🏅", ch.name, "record ${Challenges.clock(best)} · ${CoachStore.tries(this, ch.id)} ${if (CoachStore.tries(this, ch.id) == 1) "tentativo" else "tentativi"}") { openChallenges() }
                }
            }
            val plan = CoachStore.plan(this)
            val fit = CoachStore.fitResults(this).lastOrNull()
            if (plan != null || fit != null) {
                sectionLabel(body, "COACH")
                if (plan != null) listRow(body, "👤", "Livello ${Moves.LEVELS[Coach.level(plan)].lowercase()}",
                    "${Coach.GOALS[plan.goal]?.first ?: "Programma"} · ${plan.days} allenamenti a settimana da circa ${plan.minutes} minuti") { openCoach() }
                if (fit != null) {
                    val lv = FitTest.levels(fit, CoachStore.body(this))
                    listRow(body, "📋", "Test di forma: livello ${Moves.LEVELS[lv["overall"] ?: 0].lowercase()}",
                        "${fit.pushups} flessioni · ${fit.squats} squat · plank ${fit.plankSec} s · " +
                            SimpleDateFormat("d MMM", Locale.ITALIAN).format(Date(fit.date))) { openFitTest() }
                }
            } else {
                listRow(body, "👤", "Imposta il coach", "Un programma su misura: qui vedrai livello e test di forma") { openCoach() }
            }

            // ---------- calorie e acqua ----------
            sectionLabel(body, "CALORIE E ACQUA")
            val kcalAvg = ProgressCalc.kcalAverage(entries, now)
            val waterAvg = ProgressCalc.waterAverage(water, now)
            val target = Food.targets(this)
            val waterGoal = Food.waterGoal(this)
            body.addView(statRow(
                Triple("Calorie", kcalAvg?.let { "${it.first.toInt()} kcal" } ?: "—",
                    target?.let { "media · obiettivo ${it.kcal}" } ?: "media 7 giorni"),
                Triple("Acqua", waterAvg?.let { "${it.first.toInt()} ml" } ?: "—", "media · obiettivo $waterGoal ml"),
                Triple("Giorni", "${maxOf(kcalAvg?.second ?: 0, waterAvg?.second ?: 0)}", "registrati su 7")))
            val kcalDays = ProgressCalc.kcalPerDay(entries, now)
            if (kcalDays.count { it > 0 } >= 2) body.addView(LineChartView(this).apply {
                series1 = kcalDays; unit = "kcal"
                labels = ProgressCalc.lastDayKeys(now, 7).map { k ->
                    SimpleDateFormat("EEE", Locale.ITALIAN).format(SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(k) ?: Date())
                }
                color1 = col(R.color.accent); gridColor = col(R.color.stroke); textColor = col(R.color.muted)
                target?.let { bandLo = it.kcal * 0.9; bandHi = it.kcal * 1.1; bandLabel = "obiettivo ${it.kcal} kcal" }
                contentDescription = "Grafico delle calorie degli ultimi 7 giorni" +
                    (kcalAvg?.let { ": media ${it.first.toInt()} kcal" } ?: "")
                layoutParams = LinearLayout.LayoutParams(-1, dp(140)).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) }
            })
            if (kcalAvg == null) listRow(body, "🍽", "Aggiungi un pasto", "Nessuna caloria registrata negli ultimi 7 giorni") { addMealMenu() }
            else listRow(body, "📒", "Diario", "Pasti e calorie giorno per giorno") { openDiary() }
            if (waterAvg == null) listRow(body, "💧", "Registra l'acqua", "Nessun bicchiere negli ultimi 7 giorni") { openWater() }
            else listRow(body, "💧", "Acqua", "Bicchieri, obiettivo e promemoria per bere") { openWater() }

            hintLabel(body, "I Progressi leggono solo i dati già nell'app e nell'orologio: niente viene raccolto in più.")
        }
        scr.refresh = { render() }
        render()
        syncHealthConnect { render() }
    }
}
