package com.micmax.cibo

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Sonno, una sola regola per home, schermata Sonno, Progressi e coach (fix 1.12.1).
 *
 * Prima ogni schermata decideva da sé e l'orologio vinceva sempre: l'ultima notte
 * Health Connect, anche vecchia di settimane, nascondeva le ore inserite a mano e
 * il coach leggeva solo quella, quindi «sei stanco» restava per sempre.
 *
 * Ora le notti si uniscono per data (la notte appartiene al giorno in cui finisce;
 * per il manuale conta il giorno in cui lo scrivi): nella stessa data vince il
 * manuale, perché è la correzione dell'utente. Niente doppi conteggi.
 */
object SleepCalc {
    data class Night(val date: LocalDate, val hours: Double, val manual: Boolean)

    /** Sotto questa soglia il coach alleggerisce la scheda. */
    const val TIRED_HOURS = 6.0

    fun dateOf(time: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

    /** Tutte le notti note, dalla più vecchia: orologio + manuale uniti per data. */
    fun nights(days: List<Hc.Day>, manual: List<Measure>, zone: ZoneId = ZoneId.systemDefault()): List<Night> {
        val byDate = sortedMapOf<LocalDate, Night>()
        days.forEach { d ->
            if (d.sleepMin in 30..960) {
                val date = runCatching { LocalDate.parse(d.date) }.getOrNull() ?: return@forEach
                byDate[date] = Night(date, d.sleepMin / 60.0, manual = false)
            }
        }
        // Manuale per ultimo, in ordine di inserimento: stessa data = vince il manuale,
        // e tra due inserimenti manuali dello stesso giorno vince l'ultimo.
        manual.filter { it.type == "sonno" && it.v1 in 0.5..16.0 }.sortedBy { it.time }.forEach { m ->
            val date = dateOf(m.time, zone)
            byDate[date] = Night(date, m.v1, manual = true)
        }
        return byDate.values.toList()
    }

    /** Ore per notte degli ultimi [n] giorni di calendario, dalla più vecchia. */
    fun recentHours(days: List<Hc.Day>, manual: List<Measure>, n: Int = 14, now: Long = System.currentTimeMillis()): List<Double> {
        val today = dateOf(now)
        val from = today.minusDays((n - 1).toLong())
        return nights(days, manual).filter { it.date in from..today }.map { it.hours }
    }

    /**
     * La notte scorsa: solo se è di oggi o di ieri. Una notte più vecchia non è
     * «stanotte»: restituisce null, così niente stanchezza inventata e l'app
     * invita a registrarla invece di dare per scontato che sei stanco.
     */
    fun lastNight(days: List<Hc.Day>, manual: List<Measure>, now: Long = System.currentTimeMillis()): Night? {
        val today = dateOf(now)
        return nights(days, manual).lastOrNull { it.date == today || it.date == today.minusDays(1) }
    }

    fun lastNightHours(days: List<Hc.Day>, manual: List<Measure>, now: Long = System.currentTimeMillis()): Double? =
        lastNight(days, manual, now)?.hours

    /** Stanco solo con un dato vero e recente sotto soglia; senza dato, mai. */
    fun isTired(hours: Double?): Boolean = hours != null && hours < TIRED_HOURS

    /** «7,5», «7.5» e «7» sono ore valide tra 0,5 e 16; altro = null. */
    fun parseHours(text: String?): Double? = Calc.num(text)?.takeIf { it in 0.5..16.0 }
}
