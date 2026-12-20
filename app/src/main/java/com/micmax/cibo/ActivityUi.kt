package com.micmax.cibo

import android.app.TimePickerDialog
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.CountDownTimer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.health.connect.client.HealthConnectClient
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import java.util.UUID

// ======================= Health Connect: orologio e app fitness =======================

/** Legge Health Connect in background (al massimo ogni 5 minuti, salvo [force]) e poi esegue [then] sul thread principale. */
fun MainActivity.syncHealthConnect(force: Boolean = false, then: (() -> Unit)? = null) {
    if (Hc.status(this) != Hc.SDK_AVAILABLE) { then?.invoke(); return }
    val last = Hc.cached(this)?.time ?: 0L
    if (!force && System.currentTimeMillis() - last < 5 * 60_000L) { then?.invoke(); return }
    io.execute {
        Hc.refreshBlocking(this)
        runOnUiThread { then?.invoke() }
    }
}

fun MainActivity.openHcConnect() {
    openScreen("Orologio e passi") { body, scr ->
        fun render() {
            body.removeAllViews()
            when (Hc.status(this)) {
                Hc.SDK_AVAILABLE -> {}
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                    hintLabel(body, "Health Connect va installato o aggiornato dal Play Store per poter leggere i dati.")
                    listRow(body, "⬇️", "Installa o aggiorna Health Connect", null) {
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=${Hc.PACKAGE}&url=healthconnect%3A%2F%2Fonboarding"))) }
                            .onFailure { runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=${Hc.PACKAGE}"))) } }
                    }
                    return
                }
                else -> { hintLabel(body, "Questo telefono non supporta Health Connect, quindi i dati dell'orologio non si possono leggere da qui."); return }
            }
            val snap = Hc.cached(this)
            sectionLabel(body, "COLLEGAMENTO")
            listRow(body, "1️⃣", "Consenti la lettura", "Passi, battito, sonno, peso, allenamenti") { hcPermission.launch(Hc.PERMISSIONS) }
            listRow(body, "2️⃣", "Aggiorna ora", if (snap != null) "Ultima lettura ${Store.ago(snap.time)}" else "Mai letto") {
                toast("Leggo i dati…"); syncHealthConnect(true) { render(); toast("Dati aggiornati") }
            }
            listRow(body, "⚙️", "Apri Health Connect", "Qui vedi quali app scrivono i dati e puoi revocare i permessi") {
                runCatching { startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) }.onFailure { toast("Non riesco ad aprire Health Connect") }
            }
            openWatchApp(body)
            if (snap != null) {
                sectionLabel(body, "ULTIMA LETTURA")
                val today = Hc.today(snap); val night = Hc.lastNight(snap)
                val rows = buildList {
                    today?.takeIf { it.steps > 0 }?.let { add("👟 Passi oggi" to String.format(Locale.ITALIAN, "%,d", it.steps)) }
                    today?.takeIf { it.distanceM > 0 }?.let { add("📍 Distanza oggi" to "%.2f km".format(Locale.ITALIAN, it.distanceM / 1000)) }
                    today?.takeIf { it.activeKcal > 0 }?.let { add("🔥 Calorie attive oggi" to "${it.activeKcal.toInt()} kcal") }
                    night?.let { add("😴 Sonno (${it.date})" to Hc.duration(it.sleepMin)) }
                    Hc.last(snap.days, 7).lastOrNull { it.restHr > 0 }?.let { add("💓 Battito a riposo" to "${it.restHr} bpm") }
                    snap.exercises.firstOrNull()?.let { add("🏅 Ultimo allenamento" to "${it.type} · ${SimpleDateFormat("EEE d MMM HH:mm", Locale.ITALIAN).format(Date(it.start))} · ${(it.end - it.start) / 60000} min") }
                }
                if (rows.isEmpty()) hintLabel(body, "Ancora nessun dato: tocca «Consenti la lettura» e poi «Aggiorna ora». Se non arriva niente, controlla che nell'app del tuo orologio la condivisione con Health Connect sia attiva.")
                rows.forEach { (l, v) -> listRow(body, "", l, v) {}.also { r -> ((r as LinearLayout).getChildAt(0) as View).visibility = View.GONE } }
            }
            sectionLabel(body, "L'OROLOGIO")
            hintLabel(body, "L'app non si accoppia all'orologio: lo fa la sua app. Apri quella app, cerca «Health Connect» o «Condividi i dati» e attiva passi, battito, sonno e allenamenti. Poi torna qui e tocca «Aggiorna ora». I dati restano sul telefono: l'app li legge soltanto.")
        }
        scr.refresh = { render() }
        render()
        syncHealthConnect { render() }
    }
}

private fun MainActivity.openWatchApp(body: LinearLayout) {
    val apps = listOf("com.sec.android.app.shealth" to "Samsung Health", "com.google.android.apps.fitness" to "Fitbit", "com.garmin.android.apps.connectmobile" to "Garmin Connect",
        "com.huami.watch.hmwatchmanager" to "Zepp", "com.xiaomi.wearable" to "Mi Fitness", "com.huawei.health" to "Huawei Salute", "fi.polar.polarflow" to "Polar Flow")
    val installed = apps.mapNotNull { (pkg, name) -> packageManager.getLaunchIntentForPackage(pkg)?.let { name to it } }
    when (installed.size) {
        0 -> {}
        1 -> listRow(body, "⌚", "Apri ${installed[0].first}", "Qui si attiva la condivisione con Health Connect") { runCatching { startActivity(installed[0].second) } }
        else -> listRow(body, "⌚", "Apri l'app dell'orologio", installed.joinToString { it.first }) {
            MaterialAlertDialogBuilder(this).setTitle("Quale orologio?").setItems(installed.map { it.first }.toTypedArray()) { _, w -> runCatching { startActivity(installed[w].second) } }.show()
        }
    }
}

// ======================= Passi =======================

fun MainActivity.openSteps() {
    openScreen("Passi") { body, scr ->
        fun render() {
            body.removeAllViews()
            val snap = Hc.cached(this)
            val goal = Food.stepsGoal(this)
            val days = Hc.last(snap?.days.orEmpty(), 7)
            val today = Hc.today(snap)
            if (snap == null || days.none { it.steps > 0 }) {
                emptyState(body, "👟", "Ancora nessun passo", "Se hai un orologio o un'app che conta i passi, collegala tramite Health Connect: i passi arrivano qui da soli.", "Collega l'orologio") { openHcConnect() }
                return
            }
            val steps = today?.steps ?: 0L
            body.addView(TextView(this).apply { text = String.format(Locale.ITALIAN, "%,d", steps); textSize = 40f; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; setTextColor(if (steps >= goal) GREEN else col(R.color.text)); setPadding(0, dp(10), 0, 0) })
            body.addView(TextView(this).apply { text = "passi oggi · obiettivo ${String.format(Locale.ITALIAN, "%,d", goal)}"; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)) })
            body.addView(progressBar(steps.toDouble() / goal, if (steps >= goal) GREEN else col(R.color.accent)))
            body.addView(statRow(
                Triple("Distanza", today?.distanceM?.takeIf { it > 0 }?.let { "%.1f km".format(Locale.ITALIAN, it / 1000) } ?: "—", null),
                Triple("Calorie attive", today?.activeKcal?.takeIf { it > 0 }?.let { "${it.toInt()}" } ?: "—", "kcal"),
                Triple("Media 7 giorni", String.format(Locale.ITALIAN, "%,d", Hc.avg(days) { it.steps.toDouble() }.toLong()), "passi")))
            sectionLabel(body, "ULTIMI 7 GIORNI")
            val max = maxOf(goal.toDouble(), days.maxOf { it.steps }.toDouble())
            days.forEach { d ->
                val label = SimpleDateFormat("EEE d", Locale.ITALIAN).format(SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(d.date)!!)
                val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                line.addView(TextView(this).apply { text = label; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)) }, LinearLayout.LayoutParams(dp(64), -2))
                line.addView(progressBar(d.steps / max, if (d.steps >= goal) GREEN else col(R.color.accent)), LinearLayout.LayoutParams(0, dp(10), 1f))
                line.addView(TextView(this).apply { text = String.format(Locale.ITALIAN, "%,d", d.steps); textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.text)); gravity = Gravity.END }, LinearLayout.LayoutParams(dp(64), -2))
                body.addView(line)
            }
            sectionLabel(body, "IMPOSTAZIONI")
            listRow(body, "🎯", "Obiettivo giornaliero", "${String.format(Locale.ITALIAN, "%,d", goal)} passi") {
                val et = field("Passi al giorno", goal.toString(), number = true)
                MaterialAlertDialogBuilder(this).setTitle("Obiettivo").setView(form(et)).setPositiveButton("Salva") { _, _ ->
                    Food.setStepsGoal(this, et.text.toString().toIntOrNull() ?: goal); render()
                }.setNegativeButton("Annulla", null).show()
            }
            listRow(body, "⌚", "Orologio e passi", "Ultima lettura ${Store.ago(snap.time)}") { openHcConnect() }
            hintLabel(body, "Per un adulto si consiglia di muoversi ogni giorno: 7.000–10.000 passi sono un buon obiettivo.")
        }
        scr.refresh = { render() }
        render()
        syncHealthConnect { render() }
    }
}

// ======================= Sonno =======================

fun MainActivity.openSleep() {
    val sp = getSharedPreferences("cibo", android.content.Context.MODE_PRIVATE)
    openScreen("Sonno", "Aggiungi", {
        val et = field("Ore dormite (es. 7,5)", null, number = true)
        MaterialAlertDialogBuilder(this).setTitle("Com'è andata stanotte?").setView(form(et)).setPositiveButton("Salva") { _, _ ->
            val h = SleepCalc.parseHours(et.text.toString())
            if (h == null) toast("Scrivi le ore, per esempio 7,5")
            else {
                // Un solo valore manuale per giorno: riscriverlo lo aggiorna, non lo duplica.
                val today = SleepCalc.dateOf(System.currentTimeMillis())
                val rest = Health.load(this).filterNot { it.type == "sonno" && SleepCalc.dateOf(it.time) == today }
                val updated = rest.size != Health.load(this).size
                Health.save(this, rest + Measure(UUID.randomUUID().toString(), "sonno", h, null, System.currentTimeMillis()))
                toast(if (updated) "Sonno aggiornato: ${Hc.duration((h * 60).toLong())}. Home, Progressi e coach sono aggiornati."
                      else "Sonno registrato: ${Hc.duration((h * 60).toLong())}. Home, Progressi e coach sono aggiornati.")
                refreshTop()
            }
        }.setNegativeButton("Annulla", null).show()
    }) { body, scr ->
        fun render() {
            body.removeAllViews()
            val snap = Hc.cached(this)
            val nights = snap?.days?.filter { it.sleepMin > 0 }.orEmpty().takeLast(14)
            val manual = Health.load(this).filter { it.type == "sonno" }.sortedBy { it.time }
            // Statistiche unite per data: il manuale conta anche se l'orologio ha notti vecchie.
            val hours = SleepCalc.recentHours(snap?.days.orEmpty(), Health.load(this))
            if (hours.isEmpty()) emptyState(body, "😴", "Ancora nessuna notte", "Collega l'orologio e il sonno arriva da solo, con le fasi. Oppure scrivi le ore con «Aggiungi» in alto.", "Collega l'orologio") { openHcConnect() }
            else {
                val avg = hours.average()
                body.addView(statRow(
                    Triple("Media", Hc.duration((avg * 60).toLong()), "ultime ${hours.size} notti"),
                    Triple("Ultima notte", Hc.duration((hours.last() * 60).toLong()), null),
                    Triple("Migliore", Hc.duration((hours.max() * 60).toLong()), null)))
                if (hours.size >= 2) body.addView(LineChartView(this).apply {
                    series1 = hours; color1 = col(R.color.ai); gridColor = col(R.color.stroke); textColor = col(R.color.muted)
                    layoutParams = LinearLayout.LayoutParams(-1, dp(160)).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) }
                })
                hintLabel(body, "Per gli adulti si consigliano 7–9 ore a notte. Se scrivi le ore a mano, per quel giorno valgono quelle, anche se l'orologio dice altro.")
            }
            if (nights.isNotEmpty()) {
                sectionLabel(body, "DALL'OROLOGIO")
                nights.reversed().take(7).forEach { n ->
                    listRow(body, "😴", "${n.date}: ${Hc.duration(n.sleepMin)}", if (n.deepMin > 0 || n.remMin > 0) "profondo ${Hc.duration(n.deepMin)} · REM ${Hc.duration(n.remMin)}" else null) {}
                }
            }
            sectionLabel(body, "PROMEMORIA PER ANDARE A LETTO")
            val rid = sp.getInt("sleep_rem", 0); val time = sp.getString("sleep_time", "22:30") ?: "22:30"
            listRow(body, if (rid != 0) "🔔" else "🔕", if (rid != 0) "Ogni sera alle $time" else "Non attivo", if (rid != 0) "Tocca per cambiare o spegnere" else "Una notifica per ricordarti di prepararti a dormire") {
                MaterialAlertDialogBuilder(this).setItems(arrayOf("Scegli l'orario", if (rid != 0) "Spegni" else "Annulla")) { _, w ->
                    if (w == 1) { if (rid != 0) { Reminders.remove(this, rid); sp.edit().remove("sleep_rem").apply() }; render() }
                    else {
                        val (h, m) = time.split(':').map { it.toInt() }
                        TimePickerDialog(this, { _, hh, mm ->
                            if (rid != 0) Reminders.remove(this, rid)
                            ensureNotificationPermission()
                            val t = "%02d:%02d".format(hh, mm)
                            val r = Reminders.add(this, "😴 È ora di prepararsi per dormire", Meds.nextAt(t), "day", "sleep")
                            sp.edit().putInt("sleep_rem", r.id).putString("sleep_time", t).apply(); render()
                        }, h, m, true).show()
                    }
                }.show()
            }
            if (manual.isNotEmpty()) {
                sectionLabel(body, "INSERITO A MANO")
                manual.reversed().take(7).forEach { m -> listRow(body, "😴", Health.fmt(m),
                    SimpleDateFormat("EEE d MMM", Locale.ITALIAN).format(Date(m.time)) + " · tocca per modificare",
                    onRemove = { Health.save(this, Health.load(this).filter { it.id != m.id }); render()
                        undoBar("Sonno tolto: ${Health.fmt(m)}") { Health.save(this, Health.load(this) + m); render() } }) {
                    val et = field("Ore dormite (es. 7,5)", m.v1.toString().replace('.', ','), number = true)
                    MaterialAlertDialogBuilder(this).setTitle("Modifica il sonno").setView(form(et)).setPositiveButton("Salva") { _, _ ->
                        val h = SleepCalc.parseHours(et.text.toString())
                        if (h == null) toast("Scrivi le ore, per esempio 7,5")
                        else {
                            Health.save(this, Health.load(this).map { if (it.id == m.id) it.copy(v1 = h) else it })
                            toast("Sonno aggiornato: ${Hc.duration((h * 60).toLong())}. Home, Progressi e coach sono aggiornati.")
                            render()
                        }
                    }.setNegativeButton("Annulla", null).show()
                } }
            }
        }
        scr.refresh = { render() }
        render()
        syncHealthConnect { render() }
    }
}

// ======================= Allenamento =======================

fun MainActivity.openTrain() {
    openScreen("Tutto l'allenamento") { body, scr ->
        fun render() {
            body.removeAllViews()
            val times = Fitness.allTimes(this); val goal = Fitness.weeklyGoal(this)
            val n = Fitness.weekCount(times); val streak = Fitness.streakWeeks(times, goal)
            sectionLabel(body, "QUESTA SETTIMANA")
            body.addView(TextView(this).apply { text = "$n / $goal"; textSize = Design.TEXT_HERO; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; setTextColor(if (n >= goal) GREEN else col(R.color.text)); setPadding(0, dp(4), 0, 0) })
            body.addView(progressBar(n.toDouble() / goal, if (n >= goal) GREEN else col(R.color.accent)))
            body.addView(TextView(this).apply {
                text = (if (n >= goal) "🎉 Obiettivo raggiunto! " else "Ancora ${goal - n} allenamenti. ") + if (streak > 0) "🔥 $streak ${if (streak == 1) "settimana" else "settimane"} di fila" else ""
                textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
            })
            // 1.12.0: home Fitness essenziale (riepilogo, INIZIA, schede/esercizi/Tabata/Progressi).
            // Coach e Coach AI vivono qui nell'hub (e in Progressi / scelta di Inizia), Passi e
            // Sonno si aprono dagli anelli del riepilogo e da Progressi: niente è stato tolto.
            body.addView(primaryButton("▶ Inizia allenamento") { startWorkout() })
            hintLabel(body, coachToday().label)
            sectionLabel(body, "COACH")
            listRow(body, "👤", "Coach", "Il tuo personal trainer: programma su misura") { openCoach() }
            listRow(body, "🤖", "Coach AI", if (AiKeys.ready(this).isEmpty()) "Attivala con la tua chiave gratuita per i consigli" else "Scrivi al coach e chiedi consigli") {
                if (AiKeys.ready(this).isEmpty()) aiSettings { refreshTop() } else openCoachChat()
            }
            sectionLabel(body, "ALLENATI")
            listRow(body, "⏱", "Contro il tempo", "Giri da finire il prima possibile, con il tuo record") { openChallenges() }
            listRow(body, "✨", "Crea una scheda", "Stretching, mobilità, gambe, addominali, cardio…: scegli tempo e livello") { openGenerator() }
            listRow(body, "😌", "Respirazione guidata", "2 minuti per calmarti: inspira 4 secondi, espira 6") { Moves.byId("respiro")?.let { m -> runPlan(WorkoutPlan(Fitness.newPlanId(), "Respirazione", listOf(Ex(m.name, 1, 0, 0, seconds = 120)))) } }
            listRow(body, "📝", "Ho fatto un allenamento", "Aggiungilo a mano: corsa, nuoto, palestra…") { addActDialog { render() } }
            sectionLabel(body, "STORICO")
            listRow(body, "📅", "Allenamenti fatti", "${Fitness.acts(this).size} registrati · anche quelli dell'orologio") { openActs() }
            sectionLabel(body, "IMPOSTAZIONI")
            listRow(body, "🎯", "Obiettivo settimanale", "$goal allenamenti a settimana") {
                MaterialAlertDialogBuilder(this).setTitle("Allenamenti a settimana").setItems((1..7).map { "$it" }.toTypedArray()) { _, i -> Fitness.setWeeklyGoal(this, i + 1); render() }.show()
            }
        }
        scr.refresh = { render() }
        render()
        syncHealthConnect { render() }
    }
}

fun MainActivity.addActDialog(done: () -> Unit) {
    val kinds = listOf("🏃 Corsa", "🚶 Camminata", "🚴 Bici", "🏊 Nuoto", "🏋️ Palestra", "🧘 Yoga", "⚽ Sport di squadra", "Altro")
    var kind = kinds[0]
    val kindBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply { isAllCaps = false; text = "$kind ▾" }
    kindBtn.setOnClickListener { MaterialAlertDialogBuilder(this).setItems(kinds.toTypedArray()) { _, w -> kind = kinds[w]; kindBtn.text = "$kind ▾" }.show() }
    val min = field("Quanti minuti", "30", number = true)
    val km = field("Distanza in km (facoltativa)", null, number = true)
    val draft = DraftForm(this, "allenamento_manuale", listOf("minuti" to min, "km" to km))
    val box = form(kindBtn, min, km); draftHint(box, draft.restored)
    MaterialAlertDialogBuilder(this).setTitle("Allenamento fatto").setView(box).setPositiveButton("Salva") { _, _ ->
        val m = min.text.toString().toIntOrNull()
        if (m == null || m !in 1..600) { toast("Scrivi i minuti"); return@setPositiveButton }
        val w = Food.profile(this).weightKg
        Fitness.addAct(this, Act(UUID.randomUUID().toString(), "manual", kind, System.currentTimeMillis(), m, ((Calc.num(km.text.toString()) ?: 0.0) * 1000), Fitness.kcalForSession(w, m)))
        draft.done(); toast("Allenamento registrato: $kind · $m min"); done()
    }.setNegativeButton("Annulla", null).show()
}

fun MainActivity.openActs() {
    openScreen("Allenamenti fatti", "Aggiungi", { addActDialog { refreshTop() } }) { body, scr ->
        fun render() {
            body.removeAllViews()
            val acts = Fitness.acts(this)
            val watch = Hc.cached(this)?.exercises.orEmpty()
            val f = SimpleDateFormat("EEE d MMM, HH:mm", Locale.ITALIAN)
            if (acts.isEmpty() && watch.isEmpty()) { emptyState(body, "🏅", "Ancora nessun allenamento", "Fai una scheda o un Tabata: si registrano da soli. Per corsa, nuoto o palestra tocca «Aggiungi».", "Crea una scheda") { openGenerator() }; return }
            if (acts.isNotEmpty()) sectionLabel(body, "REGISTRATI QUI · ${acts.size}")
            acts.take(40).forEach { a ->
                listRow(body, "🏅", a.title, f.format(Date(a.start)).replaceFirstChar { it.uppercase() } + " · ${a.durationMin} min" + (if (a.distanceM > 0) " · %.1f km".format(Locale.ITALIAN, a.distanceM / 1000) else "") + (if (a.kcal > 0) " · ~${a.kcal.toInt()} kcal" else ""),
                    onRemove = { Fitness.removeAct(this, a.id); render()
                        undoBar("Allenamento tolto: ${a.title}") { Fitness.addAct(this, a); render() } }) {}
            }
            if (watch.isNotEmpty()) {
                sectionLabel(body, "DALL'OROLOGIO · ${watch.size}")
                watch.take(20).forEach { e -> listRow(body, "⌚", e.type + if (e.title.isNotBlank()) " · ${e.title}" else "", f.format(Date(e.start)).replaceFirstChar { it.uppercase() } + " · ${(e.end - e.start) / 60000} min") {} }
            }
        }
        scr.refresh = { render() }
        render()
    }
}

// ---------- schede ----------

fun MainActivity.openPlans() {
    openScreen("Schede di allenamento", "Nuova", { editPlan(null) { refreshTop() } }) { body, scr ->
        fun render() {
            body.removeAllViews()
            Fitness.plans(this).forEach { p ->
                listRow(body, "🏋️", p.name, "${p.exercises.size} esercizi · circa ${Fitness.planMinutes(p)} min",
                    onLong = { editPlan(p) { render() } },
                    onMenu = {
                        MaterialAlertDialogBuilder(this).setTitle(p.name).setItems(arrayOf("Inizia", "Modifica", "Elimina")) { _, w ->
                            when (w) {
                                0 -> runPlan(p)
                                1 -> editPlan(p) { render() }
                                2 -> MaterialAlertDialogBuilder(this).setTitle("Eliminare «${p.name}»?").setPositiveButton("Elimina") { _, _ ->
                                    val before = Fitness.plans(this)
                                    Fitness.savePlans(this, before.filter { it.id != p.id }); render()
                                    undoBar("Scheda eliminata: ${p.name}") { Fitness.savePlans(this, before); render() }
                                }.setNegativeButton("Annulla", null).show()
                            }
                        }.show()
                    }) { runPlan(p) }
            }
            listRow(body, "✨", "Crea una scheda nuova", "L'app la compone per te: scegli tipo, tempo e livello") { openGenerator() }
            hintLabel(body, "Tocca una scheda per iniziare. Con ⋯ (o tenendo premuto) la modifichi o la elimini. Il riposo ha il cronometro, con bip e voce.")
        }
        scr.refresh = { render() }
        render()
    }
}

private fun MainActivity.editPlan(p: WorkoutPlan?, done: () -> Unit) {
    val name = field("Nome della scheda", p?.name)
    val ex = field("Un esercizio per riga", p?.exercises?.joinToString("\n") { Fitness.exerciseText(it) } ?: "Squat 3x12 riposo 45\nPlank 3x30s riposo 30", multiline = true).apply { minLines = 6 }
    val draft = DraftForm(this, if (p == null) "scheda_nuova" else "scheda_${p.id}", listOf("nome" to name, "esercizi" to ex))
    val box = form(name, ex); draftHint(box, draft.restored)
    box.addView(TextView(this).apply { text = "Scrivi: nome, serie x ripetizioni, riposo in secondi.\nEsempi: «Squat 3x12 riposo 45» · «Plank 3x30s riposo 30» (la s indica secondi) · «Panca 4x8 riposo 90 40kg»"; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); setPadding(0, dp(12), 0, 0) })
    val b = MaterialAlertDialogBuilder(this).setTitle(if (p == null) "Nuova scheda" else "Modifica scheda").setView(android.widget.ScrollView(this).apply { addView(box) })
        .setPositiveButton("Salva") { _, _ ->
            val list = Fitness.parseExercises(ex.text.toString())
            if (name.text.toString().isBlank() || list.isEmpty()) return@setPositiveButton toast("Serve un nome e almeno un esercizio, per esempio «Squat 3x12 riposo 45»")
            val cur = Fitness.plans(this).filter { it.id != p?.id }
            Fitness.savePlans(this, cur + WorkoutPlan(p?.id ?: Fitness.newPlanId(), name.text.toString().trim(), list))
            draft.done(); toast("Scheda salvata: ${name.text.toString().trim()} (${list.size} esercizi)"); done()
        }.setNegativeButton("Annulla", null)
    if (p != null) b.setNeutralButton("Elimina") { _, _ ->
        MaterialAlertDialogBuilder(this).setTitle("Eliminare «${p.name}»?").setPositiveButton("Elimina") { _, _ ->
            val before = Fitness.plans(this)
            Fitness.savePlans(this, before.filter { it.id != p.id }); draft.done(); done()
            undoBar("Scheda eliminata: ${p.name}") { Fitness.savePlans(this, before); done() }
        }.setNegativeButton("Annulla", null).show()
    }
    b.show()
}

private fun MainActivity.beepTone(): ToneGenerator? = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 80) }.getOrNull()

/** Fa la scheda serie per serie: ripetizioni da toccare o conto alla rovescia, riposo a tempo, bip e (a scelta) voce. */
/** [coach]: scheda del coach, alla fine chiede com'è andata per regolare il livello. */
fun MainActivity.runPlan(plan: WorkoutPlan, coach: Boolean = false) {
    // si possono cambiare esercizi durante la scheda (più facile / più difficile)
    val exs = plan.exercises.toMutableList()
    var exI = 0; var setI = 0; var reps = 0
    var timer: CountDownTimer? = null
    val tone = beepTone()
    var voice = Fitness.voice(this)
    var auto = Fitness.auto(this); var tempo = Fitness.tempo(this)
    val started = System.currentTimeMillis()
    var finished = false
    // 1.12.0: pausa unica per tutti i timer della scheda (automatico, a tempo, riposo, respiro)
    var paused = false
    var tOnTick: ((Long) -> Unit)? = null
    var tOnFinish: (() -> Unit)? = null
    var tInterval = 250L
    var tEndsAt = 0L
    var tRemaining = 0L
    var inRest = false; var saved = false; var doneCount = 0
    var pausedTotal = 0L; var pauseStarted = 0L; var resumeOnReturn = false
    fun activeMin() = (((System.currentTimeMillis() - started - pausedTotal -
        if (paused) System.currentTimeMillis() - pauseStarted else 0L) / 60000).toInt()).coerceAtLeast(1)
    fun beep(long: Boolean = false) { runCatching { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, if (long) 500 else 150) } }
    fun say(t: String) { if (voice) speak(t) }
    var scr: Scr? = null
    scr = openScreen(plan.name.take(24)) { body, s ->
        lateinit var render: () -> Unit
        fun big(text: String, size: Float = 40f, color: Int = col(R.color.text)) = TextView(this).apply {
            this.text = text; textSize = size; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; setTextColor(color); setPadding(dp(8), dp(8), dp(8), dp(4))
        }
        fun note(t: String) = TextView(this).apply { text = t; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)); setPadding(8, 8, 8, 16) }
        /** [secondary]: pulsante chiaro e bordato, più basso, per le cose da non toccare per sbaglio. */
        fun btn(label: String, secondary: Boolean = false, onClick: () -> Unit) =
            (if (secondary) MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle) else MaterialButton(this)).apply {
                text = label; isAllCaps = false; textSize = if (secondary) 15f else 17f
                layoutParams = LinearLayout.LayoutParams(-1, dp(if (secondary) Design.BUTTON_H_SECONDARY else Design.BUTTON_H_BIG)).apply { setMargins(dp(12), dp(if (secondary) 10 else 6), dp(12), dp(6)) }
                if (secondary) setTextColor(col(R.color.muted))
                setOnClickListener { onClick() }
            }
        /** A che punto sei: serie fatte su tutte le serie della scheda. */
        fun progressHeader() {
            val total = exs.sumOf { it.sets }.coerceAtLeast(1)
            val done = exs.take(exI).sumOf { it.sets } + setI + if (inRest) 1 else 0
            body.addView(progressBar(done.toDouble() / total, col(R.color.accent), 6))
            body.addView(TextView(this).apply { text = "${(done * 100 / total)}% della scheda"; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); gravity = Gravity.END; setPadding(0, 0, dp(6), 0) })
        }
        fun voiceBtn() = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            isAllCaps = false; textSize = Design.TEXT_BODY
            fun lbl() { text = if (voice) "Voce: sì" else "Voce: no"; contentDescription = if (voice) "Voce attiva, tocca per spegnerla" else "Voce spenta, tocca per accenderla" }; lbl()
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(10) }
            setOnClickListener { voice = !voice; Fitness.setVoice(this@runPlan, voice); if (!voice) stopSpeaking(); lbl() }
        }
        fun nextSet(counted: Boolean = false) {
            timer?.cancel(); inRest = false
            if (counted) doneCount++
            val e = exs.getOrNull(exI) ?: run { render(); return }
            if (setI + 1 < e.sets) setI++ else { exI++; setI = 0 }
            reps = 0; render()
        }
        fun needsRest(e: Ex) = e.restSec > 0 && (setI + 1 < e.sets || exI + 1 < exs.size)
        var pauseBtn: MaterialButton? = null
        /** Avvia un timer della scheda registrandolo per la pausa unica. */
        fun startT(ms: Long, interval: Long, onTick: (Long) -> Unit, onFinish: () -> Unit) {
            timer?.cancel(); tOnTick = onTick; tOnFinish = onFinish; tInterval = interval
            tEndsAt = System.currentTimeMillis() + ms; paused = false
            pauseBtn?.text = "⏸ Pausa"
            timer = object : CountDownTimer(ms, interval) {
                override fun onTick(left: Long) = onTick(left)
                override fun onFinish() { tOnTick = null; tOnFinish = null; onFinish() }
            }.start()
        }
        /** Mette in pausa il timer vero in corso; false se non c'è nessun timer (serie a mano). */
        fun pauseTimer(): Boolean {
            if (paused || tOnTick == null || tEndsAt <= System.currentTimeMillis()) return false
            tRemaining = (tEndsAt - System.currentTimeMillis()).coerceAtLeast(0)
            timer?.cancel(); stopSpeaking(); paused = true; pauseStarted = System.currentTimeMillis()
            pauseBtn?.text = "▶ Riprendi"; return true
        }
        fun resumeTimer() {
            if (!paused) return
            pausedTotal += System.currentTimeMillis() - pauseStarted
            paused = false; pauseBtn?.text = "⏸ Pausa"
            val tick = tOnTick; val fin = tOnFinish
            if (tick != null && fin != null) { if (tRemaining > 0) startT(tRemaining, tInterval, tick, fin) else fin() }
        }
        fun clearTimer() { timer?.cancel(); stopSpeaking(); paused = false; tOnTick = null; tOnFinish = null; tRemaining = 0; tEndsAt = 0 }
        fun togglePause() {
            if (paused) resumeTimer()
            else if (!pauseTimer()) toast("Nessun timer in corso: la serie è a mano")
        }
        fun doneSets() = doneCount
        /** Interrompi visibile (1.12.0): se hai fatto serie, puoi salvare l'allenamento parziale. */
        fun interrupt() {
            val wasRunning = pauseTimer()   // il timer non avanza dietro il dialogo: niente doppio salvataggio
            val done = doneSets()
            val b = MaterialAlertDialogBuilder(this).setTitle("Interrompere l'allenamento?")
            if (done > 0) {
                b.setMessage("Hai completato $done ${if (done == 1) "serie" else "serie"}. Vuoi registrarle nello storico?")
                b.setPositiveButton("Salva e chiudi") { _, _ ->
                    val min = activeMin()
                    val registrable = exs.any { Moves.find(it.name)?.id != "respiro" }
                    if (!saved && !finished && registrable) {
                        saved = true
                        Fitness.addAct(this, Act(UUID.randomUUID().toString(), "plan", "🏋️ ${plan.name} (parziale)", started, min, 0.0, Fitness.kcalForSession(Food.profile(this).weightKg, min)))
                    }
                    toast(if (registrable) "Allenamento parziale registrato: $done serie · $min min" else "Allenamento chiuso: $done serie · $min min"); pop()
                }
                b.setNeutralButton("Chiudi senza salvare") { _, _ -> pop() }
            } else b.setPositiveButton("Interrompi") { _, _ -> pop() }
            b.setNegativeButton("Continua") { _, _ -> if (wasRunning) resumeTimer() }.show()
        }
        /** Controlli uguali in esercizio e riposo (1.12.0): INDIETRO / AVANTI, Pausa, Interrompi. */
        fun controls(onPrev: (() -> Unit)?, onNext: () -> Unit) {
            fun ctl(label: String, primary: Boolean = false, enabled: Boolean = true, f: () -> Unit) =
                (if (primary) MaterialButton(this) else MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)).apply {
                    text = label; isAllCaps = false; textSize = Design.TEXT_BODY
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    isEnabled = enabled; alpha = if (enabled) 1f else 0.4f
                    contentDescription = label
                    layoutParams = LinearLayout.LayoutParams(0, dp(Design.BUTTON_H_SECONDARY), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
                    setOnClickListener { f() }
                }
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(10), dp(8), 0)
                addView(ctl("◀ INDIETRO", enabled = onPrev != null) { clearTimer(); onPrev?.invoke() })
                addView(ctl("AVANTI ▶", primary = true) { clearTimer(); onNext() })
            })
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), 0)
                pauseBtn = ctl(if (paused) "▶ Riprendi" else "⏸ Pausa") { togglePause() }
                addView(pauseBtn)
                addView(ctl("⏹ Interrompi") { interrupt() })
            })
        }
        fun rest(sec: Int) {
            inRest = true; doneCount++   // la serie appena finita conta subito
            body.removeAllViews()
            val e = exs.getOrNull(exI)
            val upNext = if (setI + 1 < (e?.sets ?: 0)) "${e!!.name}, serie ${setI + 2} di ${e.sets}" else exs.getOrNull(exI + 1)?.name?.let { "Prossimo: $it" } ?: "Ultimo esercizio completato"
            progressHeader()
            body.addView(big("Riposo", 22f, col(R.color.muted)))
            // conto alla rovescia dentro un anello che si svuota
            val ring = RingView(this).apply { progress = 1.0; color = col(R.color.info); thicknessDp = 12f }
            val t = big("$sec", 64f, col(R.color.text)).apply { setPadding(0, 0, 0, 0) }
            body.addView(android.widget.FrameLayout(this).apply {
                addView(ring, android.widget.FrameLayout.LayoutParams(-1, -1))
                addView(t, android.widget.FrameLayout.LayoutParams(-1, -1).apply { gravity = Gravity.CENTER }); t.gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(190), dp(190)).apply { gravity = Gravity.CENTER_HORIZONTAL; setMargins(0, dp(6), 0, dp(6)) })
            body.addView(note(upNext))
            val nextEx = if (setI + 1 < (e?.sets ?: 0)) e else exs.getOrNull(exI + 1)
            Moves.find(nextEx?.name ?: "")?.let { m -> body.addView(moveView(m, 120).apply { contentDescription = "Come si fa: ${m.name}"; setOnClickListener { resumeOnReturn = pauseTimer(); showMove(m) } }) }
            body.addView(btn("Salta il riposo", secondary = true) { nextSet() }); body.addView(voiceBtn())
            controls(onPrev = when {
                    setI > 0 -> ({ setI--; doneCount = (doneCount - 1).coerceAtLeast(0); render() })
                    exI > 0 -> ({ exI--; setI = (exs[exI].sets - 1).coerceAtLeast(0); doneCount = (doneCount - 1).coerceAtLeast(0); render() })
                    else -> null
                }, onNext = { nextSet() })
            say("Riposo. $sec secondi. $upNext.")
            startT(sec * 1000L, 250, { ms ->
                val left = (ms + 999) / 1000
                if (left != t.tag) { t.tag = left; if (left in 1..3) { if (voice) say("$left") else beep() } }
                t.text = left.toString(); ring.progress = ms / (sec * 1000.0)
            }, { beep(true); say("Via!"); nextSet() })
        }
        render = {
            inRest = false
            body.removeAllViews()
            val e = exs.getOrNull(exI)
            if (e == null) {
                timer?.cancel(); finished = true
                val min = activeMin()
                val kcal = Fitness.kcalForSession(Food.profile(this).weightKg, min)
                // la sola respirazione e le serie tutte saltate non contano come allenamento; mai due volte
                val registrable = doneCount > 0 && exs.any { Moves.find(it.name)?.id != "respiro" }
                if (registrable && !saved) { saved = true; Fitness.addAct(this, Act(UUID.randomUUID().toString(), "plan", "🏋️ ${plan.name}", started, min, 0.0, kcal)) }
                body.addView(iconBox("🏅", 110).apply { (layoutParams as LinearLayout.LayoutParams).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(28) } })
                body.addView(big(if (doneCount > 0) "Scheda completata!" else "Scheda chiusa", 26f)); body.addView(note(if (registrable) "Ottimo lavoro: registrato negli allenamenti della settimana." else if (doneCount > 0) "Ottimo lavoro." else "Nessuna serie completata: niente da registrare."))
                confetti()
                body.addView(statRow(Triple("Durata", "$min min", null), Triple("Esercizi", "${exs.size}", "${exs.sumOf { it.sets }} serie"), Triple("Calorie", "~${kcal.toInt()}", "stima")))
                if (coach) coachFeedbackRow(body)
                body.addView(btn("Chiudi") { pop() })
                beep(true); say("Scheda completata. Bravo! $min minuti.")
            } else {
                progressHeader()
                body.addView(big("Esercizio ${exI + 1} di ${exs.size}", 14f, col(R.color.muted)))
                body.addView(big(e.name, 26f))
                val move = Moves.find(e.name)
                val repMs = (Moves.repSeconds(move, tempo) * 1000).toLong()
                val mv = move?.takeIf { it.id != "respiro" }?.let { m -> moveView(m, 170).apply { contentDescription = "Come si fa: ${m.name}"; setOnClickListener { resumeOnReturn = pauseTimer(); showMove(m) }; if (auto && e.seconds == 0) frameMs = repMs / 2f } }
                mv?.let { body.addView(it) }
                body.addView(big("Serie ${setI + 1} di ${e.sets}", 18f, col(R.color.muted)))
                if (e.kg > 0) body.addView(big("${if (e.kg % 1.0 == 0.0) e.kg.toInt() else e.kg} kg", 16f, col(R.color.muted)))
                val cue = move?.let { MoveInfos.of(it.id).cue }.orEmpty()
                say("${e.name}. Serie ${setI + 1} di ${e.sets}. " + (if (e.seconds > 0) "${e.seconds} secondi." else "${e.reps} ripetizioni.") + if (setI == 0 && cue.isNotBlank()) " $cue." else "")
                if (cue.isNotBlank()) body.addView(TextView(this).apply { text = "💡 $cue"; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)); setPadding(dp(8), 0, dp(8), dp(4)) })
                // il modo (automatico o a mano) e il ritmo si cambiano qui, anche a metà scheda
                fun modeRow() = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0)
                    fun chip(t: String, f: () -> Unit) = addView(MaterialButton(this@runPlan, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                        text = t; isAllCaps = false; textSize = Design.TEXT_BODY; setOnClickListener { f() }
                    }, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(4), 0, dp(4), 0) })
                    chip(if (auto) "🔁 Conto automatico" else "👆 Conto a mano") {
                        auto = !auto; Fitness.setAuto(this@runPlan, auto); clearTimer(); reps = 0; render()
                        toast(if (auto) "L'app conta da sola, a ritmo" else "Tocca a ogni ripetizione")
                    }
                }
                /** Ritmo: − più veloce, + più lento; si vede quanti secondi dura una ripetizione di questo esercizio. */
                fun tempoRow() = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0)
                    fun step(t: String, d: Double) = addView(MaterialButton(this@runPlan, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                        text = t; textSize = Design.TEXT_TITLE; contentDescription = if (d < 0) "Più veloce" else "Più lento"
                        val next = Math.round((tempo + d) * 10) / 10.0
                        isEnabled = next in Moves.TEMPO_MIN..Moves.TEMPO_MAX
                        setOnClickListener { tempo = next; Fitness.setTempo(this@runPlan, tempo); clearTimer(); reps = 0; render() }
                    }, LinearLayout.LayoutParams(dp(56), dp(48)))
                    step("−", -0.1)
                    addView(TextView(this@runPlan).apply {
                        text = "Ritmo: ${String.format(Locale.ITALIAN, "%.1f", repMs / 1000.0)} s\na ripetizione"; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.text))
                    }, LinearLayout.LayoutParams(dp(130), -2))
                    step("+", 0.1)
                }
                if (move?.id == "respiro" && e.seconds > 0) {
                    // respirazione guidata: il cerchio si allarga e si stringe, la voce dice inspira / espira
                    val clock = big(Fitness.clock(e.seconds), 18f, col(R.color.muted))
                    body.addView(BreathView(this) { inhale -> if (voice) say(if (inhale) "Inspira" else "Espira") }, LinearLayout.LayoutParams(-1, dp(240)).apply { setMargins(0, dp(6), 0, dp(6)) })
                    body.addView(clock)
                    startT(e.seconds * 1000L, 500, { ms -> clock.text = Fitness.clock(((ms + 999) / 1000).toInt()) }, { beep(true); nextSet(counted = true) })
                    body.addView(btn("Fatto ✓", secondary = true) { timer?.cancel(); nextSet(counted = true) })
                } else if (auto) {
                    // conto automatico: «pronti», 3-2-1, poi una ripetizione ogni [repMs] (o il cronometro); alla fine riposo da solo
                    val counter = big(if (e.seconds > 0) "${e.seconds}" else "0 / ${e.reps}", if (e.seconds > 0) 80f else 72f, col(R.color.accent)); body.addView(counter)
                    val status = note("Pronti…"); body.addView(status)
                    var elapsed = 0L
                    fun finishSet() { timer?.cancel(); beep(true); say(if (e.seconds > 0) "Finito." else "Serie fatta."); if (needsRest(e)) rest(e.restSec) else nextSet(counted = true) }
                    fun countAloud(n: Int) {
                        val fast = repMs < 1600
                        if (!voice) beep() else if (!fast || n % 5 == 0 || n >= e.reps - 2) say("$n")
                    }
                    fun runAuto(from: Long) {
                        val total = Moves.GET_READY_MS + if (e.seconds > 0) e.seconds * 1000L else e.reps * repMs
                        var lastRep = -1; var lastWait = -1; var lastLeft = -1L
                        startT(total - from, 100, { ms ->
                                elapsed = total - ms
                                val (done, wait) = Moves.autoState(elapsed, e.reps, repMs)
                                if (wait > 0) {
                                    if (wait != lastWait) {
                                        lastWait = wait
                                        if (wait <= 3) { counter.text = "$wait"; status.text = "Si parte tra…"; if (voice) say("$wait") else beep() }
                                    }
                                } else {
                                if (lastWait != 0) { lastWait = 0; status.text = if (e.seconds > 0) "Tieni la posizione" else "Segui il ritmo dell'omino"; say("Via!"); mv?.restart() }
                                if (e.seconds > 0) {
                                    val left = (total - elapsed + 999) / 1000
                                    if (left != lastLeft) { lastLeft = left; counter.text = "$left"; if (left in 1..3) { if (voice) say("$left") else beep() } }
                                } else if (done != lastRep) {
                                    lastRep = done; reps = done; counter.text = "$done / ${e.reps}"; if (done > 0) countAloud(done)
                                }
                                }
                        }, { reps = e.reps; finishSet() })
                    }
                    body.addView(btn("Serie fatta ✓", secondary = true) { finishSet() })
                    runAuto(0)
                } else if (e.seconds > 0) {
                    val t = big("${e.seconds}", 80f, col(R.color.accent)); body.addView(t)
                    lateinit var startBtn: MaterialButton
                    startBtn = btn("▶ Avvia il cronometro") {
                        startBtn.isEnabled = false; startBtn.text = "⏱ Cronometro in corso"
                        say("Via!")
                        startT(e.seconds * 1000L, 250, { ms -> val left = (ms + 999) / 1000; if (left != t.tag) { t.tag = left; if (left in 1..3) { if (voice) say("$left") else beep() } }; t.text = left.toString() },
                            { beep(true); say("Finito."); if (needsRest(e)) rest(e.restSec) else nextSet(counted = true) })
                    }
                    body.addView(startBtn)
                } else {
                    val counter = big("$reps / ${e.reps}", 72f, col(R.color.accent)); body.addView(counter)
                    body.addView(btn("＋1 ripetizione (tocca)") {
                        reps++; counter.text = "$reps / ${e.reps}"
                        if (voice) say("$reps") else beep()
                        if (reps >= e.reps) { beep(true); say("Serie fatta."); if (needsRest(e)) rest(e.restSec) else nextSet(counted = true) }
                    })
                    body.addView(btn("Serie fatta ✓", secondary = true) { if (needsRest(e)) rest(e.restSec) else nextSet(counted = true) })
                }
                body.addView(btn("Salta esercizio", secondary = true) { clearTimer(); exI++; setI = 0; reps = 0; render() })
                // cambia esercizio: la variante più facile o più difficile, con le stesse serie
                val info = move?.let { MoveInfos.of(it.id) }
                if (info?.easier != null || info?.harder != null) body.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(4), dp(8), 0)
                    fun swap(label: String, id: String?) {
                        val to = id?.let { Moves.byId(it) } ?: return
                        addView(MaterialButton(this@runPlan, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                            text = label; isAllCaps = false; textSize = Design.TEXT_BODY
                            setOnClickListener {
                                timer?.cancel(); stopSpeaking()
                                val nm = to.name + if (to.perSide) " (per lato)" else ""
                                exs[exI] = if (to.timed && to.reps == 0 && e.seconds == 0) e.copy(name = nm, reps = 0, seconds = to.secs)
                                    else if (!to.timed && e.seconds > 0) e.copy(name = nm, reps = to.reps.coerceAtLeast(8), seconds = 0) else e.copy(name = nm)
                                reps = 0; toast("Ora: ${to.name}"); render()
                            }
                        }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
                    }
                    swap("Più facile", info!!.easier); swap("Più difficile", info.harder)
                })
                body.addView(modeRow())
                if (auto && e.seconds == 0) body.addView(tempoRow())
                body.addView(voiceBtn())
                controls(
                    onPrev = Fitness.prevPos(exs.map { it.sets }, exI, setI)?.let { (pe, ps) -> { exI = pe; setI = ps; reps = 0; render() } },
                    onNext = {
                        val n = Fitness.nextPos(exs.map { it.sets }, exI, setI)
                        if (n == null) { exI = exs.size; setI = 0 } else { exI = n.first; setI = n.second }
                        reps = 0; render()
                    })
            }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        s.onClose = { timer?.cancel(); tone?.release(); stopSpeaking(); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        s.refresh = { if (resumeOnReturn) { resumeOnReturn = false; resumeTimer() } }
        s.back = {
            if (finished) false
            else { interrupt(); true }
        }
        render()
    }
}

// ---------- Tabata ----------

fun MainActivity.openTabata() {
    var timer: CountDownTimer? = null
    val tone = beepTone()
    var running = false
    var paused = false
    var tEndsAt = 0L; var tRemaining = 0L
    var curList: List<Fitness.Phase> = emptyList(); var curI = 0
    openScreen("Tabata e intervalli") { body, s ->
        var work = Fitness.tabataSetting(this, "work", 20); var rest = Fitness.tabataSetting(this, "rest", 10)
        var rounds = Fitness.tabataSetting(this, "rounds", 8); var prep = Fitness.tabataSetting(this, "prep", 10)
        var voice = Fitness.voice(this)
        fun big(size: Float) = TextView(this).apply { textSize = size; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; setTextColor(col(R.color.text)); setPadding(0, dp(6), 0, dp(2)) }
        val phase = big(30f); val clock = big(96f)
        val round = TextView(this).apply { textSize = Design.TEXT_TITLE; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)) }
        body.addView(phase); body.addView(clock); body.addView(round)
        val setup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(setup)
        var startBtn: MaterialButton? = null
        fun idle() {
            running = false; paused = false; timer?.cancel()
            phase.text = "Pronto"; phase.setTextColor(col(R.color.text)); clock.setTextColor(col(R.color.text))
            clock.text = Fitness.clock(Fitness.tabata(prep, work, rest, rounds).sumOf { it.seconds }); round.text = "$rounds round · lavoro ${work}s · riposo ${rest}s"
            setup.visibility = View.VISIBLE; startBtn?.text = "▶ Inizia"
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        fun stepper(label: String, get: () -> Int, set: (Int) -> Unit, step: Int, min: Int, max: Int) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(6)) }
            val tv = TextView(this).apply { textSize = Design.TEXT_TITLE; setTextColor(col(R.color.text)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
            fun upd() { tv.text = "$label: ${get()}"; idle() }
            fun b(t: String, d: Int) = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = t; textSize = Design.TEXT_TITLE; minWidth = 0; minimumWidth = 0; layoutParams = LinearLayout.LayoutParams(dp(56), -2).apply { marginStart = dp(12) }
                setOnClickListener { set((get() + d).coerceIn(min, max)); upd() }
            }
            row.addView(tv); row.addView(b("−", -step)); row.addView(b("+", step)); setup.addView(row); upd()
        }
        stepper("Lavoro (s)", { work }, { work = it; Fitness.setTabataSetting(this, "work", it) }, 5, 5, 600)
        stepper("Riposo (s)", { rest }, { rest = it; Fitness.setTabataSetting(this, "rest", it) }, 5, 0, 600)
        stepper("Round", { rounds }, { rounds = it; Fitness.setTabataSetting(this, "rounds", it) }, 1, 1, 50)
        stepper("Preparazione (s)", { prep }, { prep = it; Fitness.setTabataSetting(this, "prep", it) }, 5, 0, 60)
        fun beep(long: Boolean) = runCatching { tone?.startTone(if (long) ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD else ToneGenerator.TONE_PROP_BEEP, if (long) 600 else 150) }
        fun say(t: String) { if (voice) speak(t) }
        var startedAt = 0L
        var pauseBtn: MaterialButton? = null
        lateinit var startPhase: (Long) -> Unit
        fun runPhase(list: List<Fitness.Phase>, i: Int) {
            if (i >= list.size) {
                beep(true); say("Finito! Bravo, allenamento completato."); idle(); phase.text = "✅ Finito!"
                val min = ((System.currentTimeMillis() - startedAt) / 60000).toInt().coerceAtLeast(1)
                Fitness.addAct(this, Act(UUID.randomUUID().toString(), "tabata", "⏱ Tabata $rounds×${work}s", startedAt, min, 0.0, Fitness.kcalForSession(Food.profile(this).weightKg, min) * 1.6))
                return
            }
            val ph = list[i]
            val color = when (ph.kind) { "lavoro" -> col(R.color.danger); "riposo" -> col(R.color.success); else -> col(R.color.warning) }
            phase.text = when (ph.kind) { "lavoro" -> "🔥 LAVORO"; "riposo" -> "😮‍💨 RIPOSO"; else -> "Preparati" }
            phase.setTextColor(color); clock.setTextColor(color)
            round.text = if (ph.round > 0) "Round ${ph.round} di $rounds" else "Si parte tra poco"
            beep(true)
            say(when (ph.kind) {
                "lavoro" -> "Lavoro! " + (if (ph.round == rounds) "Ultimo round." else "Round ${ph.round}.")
                "riposo" -> "Riposo. ${ph.seconds} secondi."
                else -> "Preparati. Si parte tra ${ph.seconds} secondi."
            })
            curList = list; curI = i
            startPhase(ph.seconds * 1000L)
        }
        /** Timer di fase registrabile per la pausa (1.12.0): riprende da dove si era fermato. */
        startPhase = { ms ->
            timer?.cancel(); paused = false; pauseBtn?.text = "⏸ Pausa"
            tEndsAt = System.currentTimeMillis() + ms
            var lastShown = -1
            timer = object : CountDownTimer(ms, 200) {
                override fun onTick(left: Long) {
                    val sec = ((left + 999) / 1000).toInt()
                    if (sec != lastShown) { lastShown = sec; clock.text = Fitness.clock(sec); if (sec in 1..3) { if (voice) say("$sec") else beep(false) } }
                }
                override fun onFinish() { runPhase(curList, curI + 1) }
            }.start()
        }
        startBtn = MaterialButton(this).apply {
            text = "▶ Inizia"; isAllCaps = false; textSize = Design.TEXT_TITLE; layoutParams = LinearLayout.LayoutParams(-1, dp(Design.BUTTON_H_BIG)).apply { setMargins(dp(12), dp(14), dp(12), dp(6)) }
            setOnClickListener {
                if (running) { idle(); return@setOnClickListener }
                running = true; setup.visibility = View.GONE; text = "⏹ Ferma"; startedAt = System.currentTimeMillis()
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                runPhase(Fitness.tabata(prep, work, rest, rounds), 0)
            }
        }
        body.addView(startBtn)
        pauseBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "⏸ Pausa"; isAllCaps = false; textSize = Design.TEXT_BODY
            layoutParams = LinearLayout.LayoutParams(-1, dp(Design.BUTTON_H_SECONDARY)).apply { setMargins(dp(12), dp(4), dp(12), dp(6)) }
            setOnClickListener {
                if (!running) { toast("Avvia prima il Tabata"); return@setOnClickListener }
                if (!paused) {
                    tRemaining = (tEndsAt - System.currentTimeMillis()).coerceAtLeast(0)
                    timer?.cancel(); stopSpeaking(); paused = true; text = "▶ Riprendi"
                } else if (tRemaining > 0) startPhase(tRemaining)
            }
        }
        body.addView(pauseBtn)
        body.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            isAllCaps = false; text = if (voice) "Voce: sì" else "Voce: no"
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8) }
            setOnClickListener { voice = !voice; Fitness.setVoice(this@openTabata, voice); if (!voice) stopSpeaking(); text = if (voice) "Voce: sì" else "Voce: no" }
        })
        body.addView(TextView(this).apply { text = "Lo schermo resta acceso durante l'allenamento. Tre bip brevi prima di ogni cambio, uno lungo al cambio."; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)); setPadding(dp(8), dp(12), dp(8), 0) })
        s.onClose = { timer?.cancel(); tone?.release(); stopSpeaking(); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        s.back = {
            if (!running) false else {
                val wasPaused = paused
                if (!paused) { tRemaining = (tEndsAt - System.currentTimeMillis()).coerceAtLeast(0); timer?.cancel(); paused = true; pauseBtn?.text = "▶ Riprendi" }
                MaterialAlertDialogBuilder(this).setTitle("Interrompere il Tabata?")
                    .setMessage("Sei al round ${curList.getOrNull(curI)?.round ?: 0} di $rounds.")
                    .setPositiveButton("Interrompi") { _, _ -> idle(); pop() }
                    .setNegativeButton("Continua") { _, _ -> if (!wasPaused && tRemaining > 0) startPhase(tRemaining) }
                    .show()
                true
            }
        }
        idle()
    }
}
