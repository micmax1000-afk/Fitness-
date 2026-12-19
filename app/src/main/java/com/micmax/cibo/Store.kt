package com.micmax.cibo

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.UUID

/** Diario del cibo, acqua e dati personali. I nomi dei campi sono gli stessi di Web Launcher: i dati si passano da un'app all'altra. */
object Food {
    val MEALS = listOf("colazione" to "Colazione", "pranzo" to "Pranzo", "cena" to "Cena", "spuntino" to "Spuntino")
    data class Totals(val kcal: Double, val protein: Double, val carbs: Double, val fat: Double)

    private fun prefs(c: Context) = c.getSharedPreferences("cibo", Context.MODE_PRIVATE)
    fun load(c: Context): MutableList<FoodEntry> = runCatching {
        Gson().fromJson<MutableList<FoodEntry>>(prefs(c).getString("entries", null), object : TypeToken<MutableList<FoodEntry>>() {}.type)
    }.getOrNull()?.filterNotNull()?.toMutableList() ?: mutableListOf()
    fun save(c: Context, l: List<FoodEntry>) {
        val cutoff = System.currentTimeMillis() - 400L * 86_400_000L
        prefs(c).edit().putString("entries", Gson().toJson(l.filter { it.time >= cutoff })).apply()
    }
    fun add(c: Context, e: FoodEntry) = save(c, load(c) + e)
    fun remove(c: Context, id: String) = save(c, load(c).filter { it.id != id })

    fun dayKey(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.let { "%04d-%02d-%02d".format(it.get(Calendar.YEAR), it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH)) }
    fun day(entries: List<FoodEntry>, key: String) = entries.filter { dayKey(it.time) == key }.sortedBy { it.time }
    fun totals(entries: List<FoodEntry>) = Totals(entries.sumOf { it.kcal }, entries.sumOf { it.protein }, entries.sumOf { it.carbs }, entries.sumOf { it.fat })

    /** Colazione fino alle 10:30, pranzo fino alle 15:30, spuntino fino alle 18:30, poi cena. */
    fun mealFor(hour: Int, minute: Int = 0): String { val t = hour * 60 + minute; return when { t < 630 -> "colazione"; t < 930 -> "pranzo"; t < 1110 -> "spuntino"; else -> "cena" } }
    fun mealNow(): String = Calendar.getInstance().let { mealFor(it.get(Calendar.HOUR_OF_DAY), it.get(Calendar.MINUTE)) }

    fun fromProduct(p: OpenFoodFacts.Product, grams: Double, meal: String, time: Long = System.currentTimeMillis()): FoodEntry {
        val k = grams / 100.0
        return FoodEntry(UUID.randomUUID().toString(), time, meal, listOf(p.brand, p.name).filter { it.isNotBlank() }.joinToString(" · "),
            p.kcal100 * k, p.protein100 * k, p.carbs100 * k, p.fat100 * k, grams)
    }

    /** Cibi diversi mangiati di recente, il più nuovo per primo. */
    fun recents(entries: List<FoodEntry>, n: Int = 8) = entries.sortedByDescending { it.time }.distinctBy { it.name.lowercase(Locale.ITALIAN) }.take(n)

    // ----- acqua -----
    fun waterMl(c: Context, key: String = dayKey(System.currentTimeMillis())) = prefs(c).getInt("water_$key", 0)
    fun addWater(c: Context, ml: Int, key: String = dayKey(System.currentTimeMillis())) = prefs(c).edit().putInt("water_$key", (waterMl(c, key).toLong() + ml).coerceIn(0, 20000).toInt()).apply()
    fun setWater(c: Context, ml: Int, key: String) = prefs(c).edit().putInt("water_$key", ml.coerceAtLeast(0)).apply()
    fun waterDays(c: Context): Map<String, Int> = prefs(c).all.filterKeys { it.startsWith("water_2") }.mapKeys { it.key.removePrefix("water_") }.mapNotNull { (k, v) -> (v as? Int)?.let { k to it } }.toMap()
    fun waterGoal(c: Context) = prefs(c).getInt("water_goal", 2000).coerceIn(500, 6000)
    fun setWaterGoal(c: Context, ml: Int) = prefs(c).edit().putInt("water_goal", ml.coerceIn(500, 6000)).apply()
    // ----- obiettivi di passi e sonno (stesse chiavi di sempre; il sonno nasce in 1.11.0 con 8 ore) -----
    fun stepsGoal(c: Context) = prefs(c).getInt("steps_goal", 8000).coerceIn(1000, 50000)
    fun setStepsGoal(c: Context, n: Int) = prefs(c).edit().putInt("steps_goal", n.coerceIn(1000, 50000)).apply()
    fun sleepGoalMin(c: Context) = prefs(c).getInt("sleep_goal_min", 480).coerceIn(360, 600)
    fun setSleepGoalMin(c: Context, min: Int) = prefs(c).edit().putInt("sleep_goal_min", min.coerceIn(360, 600)).apply()
    /** «8h» oppure «7h30»: l'obiettivo del sonno in breve, per pillole e righe. */
    fun sleepGoalLabel(min: Int) = if (min % 60 == 0) "${min / 60}h" else "${min / 60}h${"%02d".format(min % 60)}"

    fun glass(c: Context) = prefs(c).getInt("glass", 250).coerceIn(50, 1000)
    fun setGlass(c: Context, ml: Int) = prefs(c).edit().putInt("glass", ml.coerceIn(50, 1000)).apply()

    // ----- promemoria per bere -----
    val WATER_TIMES = listOf("10:00", "12:30", "15:00", "17:30", "20:00")
    fun waterReminders(c: Context) = prefs(c).getBoolean("water_rem", false)
    /** Accende (5 promemoria al giorno) o spegne i promemoria per bere. */
    fun setWaterReminders(c: Context, on: Boolean) {
        prefs(c).getString("water_rem_ids", "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }.forEach { Reminders.remove(c, it) }
        val ids = if (on) WATER_TIMES.map { Reminders.add(c, "💧 Bevi un bicchiere d'acqua", Meds.nextAt(it), "day", "water").id } else emptyList()
        prefs(c).edit().putBoolean("water_rem", on).putString("water_rem_ids", ids.joinToString(",")).apply()
    }

    // ----- allergeni da evitare e profilo -----
    fun avoid(c: Context): Set<String> = prefs(c).getStringSet("avoid", emptySet()).orEmpty()
    fun setAvoid(c: Context, s: Set<String>) = prefs(c).edit().putStringSet("avoid", s).apply()

    data class Profile(val sex: String = "", val birthYear: Int = 0, val heightCm: Double = 0.0, val activity: Double = 1.375, val goal: String = "keep", val weightKg: Double = 0.0)
    fun profile(c: Context) = Profile(prefs(c).getString("sex", "") ?: "", prefs(c).getInt("birthYear", 0), prefs(c).getFloat("height", 0f).toDouble(),
        prefs(c).getFloat("activity", 1.375f).toDouble(), prefs(c).getString("goal", "keep") ?: "keep", prefs(c).getFloat("weight", 0f).toDouble())
    fun saveProfile(c: Context, p: Profile) = prefs(c).edit().putString("sex", p.sex).putInt("birthYear", p.birthYear).putFloat("height", p.heightCm.toFloat())
        .putFloat("activity", p.activity.toFloat()).putString("goal", p.goal).putFloat("weight", p.weightKg.toFloat()).apply()
    fun profileComplete(p: Profile) = p.sex in setOf("m", "f") && p.birthYear in 1900..2100 && p.heightCm in 100.0..250.0 && p.weightKg in 20.0..400.0
    fun targets(c: Context): Nutrition.Targets? {
        val p = profile(c)
        if (!profileComplete(p)) return null
        return Nutrition.targets(p.sex, p.weightKg, p.heightCm, Nutrition.ageFrom(p.birthYear), p.activity, p.goal)
    }
}

data class Recipe(
    val id: String, val title: String, val url: String, val image: String?, val servings: String,
    val time: String, val ingredients: List<String>, val steps: List<String>, val saved: Long
)

object Recipes {
    private fun file(c: Context) = File(c.filesDir, "recipes.json")
    fun load(c: Context): MutableList<Recipe> = runCatching {
        Gson().fromJson<MutableList<Recipe>>(file(c).readText(), object : TypeToken<MutableList<Recipe>>() {}.type)
    }.getOrNull()?.filterNotNull()?.toMutableList() ?: mutableListOf()
    fun save(c: Context, list: List<Recipe>) { runCatching {
        val tmp = File(c.filesDir, "recipes.json.tmp"); tmp.writeText(Gson().toJson(list))
        if (!tmp.renameTo(file(c))) { file(c).writeText(Gson().toJson(list)); tmp.delete() }
    } }
    fun add(c: Context, r: Recipe) = save(c, listOf(r) + load(c).filter { it.id != r.id })
    fun remove(c: Context, id: String) = save(c, load(c).filter { it.id != id })
    fun new(title: String, servings: String, time: String, ingredients: List<String>, steps: List<String>, url: String = "", image: String? = null) =
        Recipe(UUID.randomUUID().toString(), title.trim(), url, image, servings.trim(), time.trim(), ingredients.map { it.trim() }.filter { it.isNotEmpty() },
            steps.map { it.trim() }.filter { it.isNotEmpty() }, System.currentTimeMillis())
}

data class ShopItem(val id: String, val text: String, val done: Boolean = false)

/** Lista della spesa e menu della settimana. */
object Plan {
    private fun prefs(c: Context) = c.getSharedPreferences("piano", Context.MODE_PRIVATE)
    fun shopping(c: Context): MutableList<ShopItem> = runCatching {
        Gson().fromJson<MutableList<ShopItem>>(prefs(c).getString("shopping", null), object : TypeToken<MutableList<ShopItem>>() {}.type)
    }.getOrNull()?.filterNotNull()?.filter { (it.text as String?) != null }?.toMutableList() ?: mutableListOf()
    fun saveShopping(c: Context, l: List<ShopItem>) = prefs(c).edit().putString("shopping", Gson().toJson(l)).apply()

    /** Aggiunge le voci che non ci sono già (senza badare a maiuscole); restituisce quante ne ha aggiunte. */
    fun addToShopping(c: Context, items: List<String>): Int {
        val cur = shopping(c)
        val have = cur.map { it.text.trim().lowercase(Locale.ITALIAN) }.toMutableSet()
        var n = 0
        items.map { it.trim() }.filter { it.isNotEmpty() }.forEach { t ->
            if (have.add(t.lowercase(Locale.ITALIAN))) { cur += ShopItem(UUID.randomUUID().toString(), t.replaceFirstChar { it.uppercase() }); n++ }
        }
        saveShopping(c, cur)
        return n
    }

    val DAYS = listOf("Lunedì", "Martedì", "Mercoledì", "Giovedì", "Venerdì", "Sabato", "Domenica")
    val MENU_MEALS = listOf("pranzo" to "Pranzo", "cena" to "Cena")
    fun menu(c: Context): Map<String, String> = runCatching {
        Gson().fromJson<Map<String, String>>(prefs(c).getString("menu", null), object : TypeToken<Map<String, String>>() {}.type)
    }.getOrNull() ?: emptyMap()
    fun saveMenu(c: Context, m: Map<String, String>) = prefs(c).edit().putString("menu", Gson().toJson(m)).apply()
    fun menuKey(day: Int, meal: String) = "$day-$meal"
    /** 0 = lunedì … 6 = domenica */
    fun todayIndex(cal: Calendar = Calendar.getInstance()) = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
}

object Store {
    fun ago(time: Long, now: Long = System.currentTimeMillis()): String {
        val m = (now - time) / 60_000
        return when {
            m < 1 -> "adesso"
            m < 60 -> "$m min fa"
            m < 60 * 24 -> "${m / 60} ore fa"
            m < 60 * 24 * 2 -> "ieri"
            m < 60 * 24 * 14 -> "${m / (60 * 24)} giorni fa"
            else -> java.text.SimpleDateFormat("d MMM yyyy", Locale.ITALIAN).format(java.util.Date(time))
        }
    }
}

/** Tutti i dati in un file solo (per passarli da Web Launcher o per fare una copia). */
object Backup {
    data class Data(
        val version: Int = 1,
        val entries: List<FoodEntry> = emptyList(), val water: Map<String, Int> = emptyMap(), val waterGoal: Int = 0, val glass: Int = 0,
        val avoid: List<String> = emptyList(),
        val sex: String = "", val birthYear: Int = 0, val heightCm: Double = 0.0, val activity: Double = 0.0, val goal: String = "", val weightKg: Double = 0.0,
        val recipes: List<Recipe> = emptyList(), val shopping: List<ShopItem> = emptyList(), val menu: Map<String, String> = emptyMap(),
        val measures: List<Measure> = emptyList(), val meds: List<Med> = emptyList(), val visits: List<Visit> = emptyList(), val emergency: EmergencyCard? = null,
        val plans: List<WorkoutPlan> = emptyList(), val acts: List<Act> = emptyList(), val weeklyGoal: Int = 0
    )

    fun export(c: Context): String {
        val p = Food.profile(c)
        return Gson().toJson(Data(1, Food.load(c), Food.waterDays(c), Food.waterGoal(c), Food.glass(c), Food.avoid(c).toList(),
            p.sex, p.birthYear, p.heightCm, p.activity, p.goal, p.weightKg, Recipes.load(c), Plan.shopping(c), Plan.menu(c),
            Health.load(c), Meds.load(c), Visits.load(c), Emergency.load(c).takeIf { !Emergency.isEmpty(it) },
            if (Fitness.hasCustomPlans(c)) Fitness.plans(c) else emptyList(), Fitness.acts(c), Fitness.weeklyGoal(c)))
    }

    data class Result(val entries: Int, val recipes: Int, val days: Int, val measures: Int = 0, val meds: Int = 0, val visits: Int = 0, val acts: Int = 0)

    /** Unisce i dati del file a quelli che ci sono già (niente si cancella). null se il file non è valido.
     *  Tutto viene ripulito PRIMA di scrivere: Gson può produrre null e numeri fuori range
     *  anche in campi Kotlin non-null, e un file scelto dall'utente non deve crashare né avvelenare i dati. */
    fun import(c: Context, json: String): Result? {
        val d = runCatching { Gson().fromJson(json, Data::class.java) }.getOrNull() ?: return null
        fun fin(v: Double, max: Double) = if (v.isFinite()) v.coerceIn(0.0, max) else 0.0
        fun okTime(t: Long) = t in 946_684_800_000L..4_102_444_800_000L   // 2000..2100
        fun str(s: String?) = s.orEmpty()
        val entries = (d.entries as List<FoodEntry?>?).orEmpty().filterNotNull().mapNotNull { e ->
            val id = (e.id as String?)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (!okTime(e.time)) return@mapNotNull null
            FoodEntry(id, e.time, str(e.meal).ifBlank { "spuntino" }, str(e.name).take(200),
                fin(e.kcal, 20000.0), fin(e.protein, 2000.0), fin(e.carbs, 2000.0), fin(e.fat, 2000.0), fin(e.grams, 10000.0))
        }.distinctBy { it.id }
        val recipes = (d.recipes as List<Recipe?>?).orEmpty().filterNotNull().mapNotNull { r ->
            val id = (r.id as String?)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = str(r.title).trim(); if (title.isEmpty()) return@mapNotNull null
            Recipe(id, title.take(200), str(r.url).takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: "",
                (r.image as String?)?.takeIf { it.startsWith("http") }, str(r.servings), str(r.time),
                (r.ingredients as List<String?>?).orEmpty().filterNotNull().map { it.take(300) }.take(100),
                (r.steps as List<String?>?).orEmpty().filterNotNull().map { it.take(1000) }.take(100),
                if (okTime(r.saved)) r.saved else System.currentTimeMillis())
        }.distinctBy { it.id }
        val water = (d.water as Map<String, Int?>?).orEmpty().filterKeys { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
            .mapNotNull { (k, v) -> v?.let { k to it.coerceIn(0, 20000) } }.toMap()
        val shopping = (d.shopping as List<ShopItem?>?).orEmpty().filterNotNull()
            .filter { !it.done && str(it.text).isNotBlank() }.map { str(it.text).take(200) }
        val menu = (d.menu as Map<String, String?>?).orEmpty().mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
        val measures = (d.measures as List<Measure?>?).orEmpty().filterNotNull().mapNotNull { m ->
            val id = (m.id as String?)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val type = str(m.type).trim(); if (type.isEmpty() || !okTime(m.time) || !m.v1.isFinite()) return@mapNotNull null
            if (type == "peso" && m.v1 !in 20.0..400.0) return@mapNotNull null
            if (type == "sonno" && m.v1 !in 0.5..16.0) return@mapNotNull null
            Measure(id, type, m.v1.coerceIn(-100000.0, 100000.0), m.v2?.takeIf { it.isFinite() }, m.time, str(m.note).take(500))
        }.distinctBy { it.id }
        val meds = (d.meds as List<Med?>?).orEmpty().filterNotNull().mapNotNull { m ->
            val id = (m.id as String?)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = str(m.name).trim(); if (name.isEmpty()) return@mapNotNull null
            val times = (m.times as List<String?>?).orEmpty().filterNotNull()
                .flatMap { Meds.parseTimes(it) }.distinct().sorted()
            Med(id, name.take(120), str(m.dose).take(120), times, m.stock.coerceIn(0, 100000), m.perDose.coerceIn(1, 100), emptyList())
        }.distinctBy { it.id }
        val visits = (d.visits as List<Visit?>?).orEmpty().filterNotNull().mapNotNull { v ->
            val id = (v.id as String?)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = str(v.title).trim(); if (title.isEmpty() || !okTime(v.time)) return@mapNotNull null
            Visit(id, title.take(200), v.time, str(v.place).take(200), str(v.note).take(500), emptyList())
        }.distinctBy { it.id }
        val emergency = d.emergency?.let { e -> EmergencyCard(str(e.name), str(e.birth), str(e.blood), str(e.allergies),
            str(e.conditions), str(e.medicines), str(e.contact1), str(e.phone1), str(e.contact2), str(e.phone2), str(e.notes)) }
        val plans = Fitness.sanitizePlans(d.plans as List<WorkoutPlan?>?)
        val acts = (d.acts as List<Act?>?).orEmpty().filterNotNull().mapNotNull { a ->
            val id = (a.id as String?)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (!okTime(a.start)) return@mapNotNull null
            Act(id, str(a.kind).ifBlank { "manual" }, str(a.title).ifBlank { "Allenamento" }.take(200), a.start,
                a.durationMin.coerceIn(0, 1440), fin(a.distanceM, 1_000_000.0), fin(a.kcal, 20000.0))
        }.distinctBy { it.id }
        if (d.version < 1 || (entries.isEmpty() && recipes.isEmpty() && water.isEmpty() && d.birthYear == 0 && shopping.isEmpty() && menu.isEmpty() &&
                measures.isEmpty() && meds.isEmpty() && visits.isEmpty() && emergency == null && plans.isEmpty() && acts.isEmpty())) return null
        val ids = Food.load(c).map { it.id }.toSet()
        val newEntries = entries.filter { it.id !in ids }
        Food.save(c, Food.load(c) + newEntries)
        var days = 0
        water.forEach { (k, v) -> if (v > Food.waterMl(c, k)) { Food.setWater(c, v, k); days++ } }
        val rids = Recipes.load(c).map { it.id }.toSet()
        val newRecipes = recipes.filter { it.id !in rids }
        Recipes.save(c, Recipes.load(c) + newRecipes)
        val cur = Food.profile(c)
        if (!Food.profileComplete(cur) && d.birthYear in 1900..2100) Food.saveProfile(c, Food.Profile(
            str(d.sex).takeIf { it == "m" || it == "f" } ?: "", d.birthYear, fin(d.heightCm, 250.0),
            d.activity.takeIf { it.isFinite() && it in 1.0..2.5 } ?: 1.375, str(d.goal).ifBlank { "keep" }, fin(d.weightKg, 400.0)))
        val avoid = (d.avoid as List<String?>?).orEmpty().filterNotNull().map { it.take(80) }.toSet()
        if (avoid.isNotEmpty()) Food.setAvoid(c, Food.avoid(c) + avoid)
        if (d.waterGoal > 0 && Food.waterGoal(c) == 2000) Food.setWaterGoal(c, d.waterGoal)
        if (d.glass > 0) Food.setGlass(c, d.glass)
        Plan.addToShopping(c, shopping)
        if (Plan.menu(c).isEmpty() && menu.isNotEmpty()) Plan.saveMenu(c, menu)
        val mids = Health.load(c).map { it.id }.toSet()
        val newMeasures = measures.filter { it.id !in mids }
        if (newMeasures.isNotEmpty()) { Health.save(c, Health.load(c) + newMeasures); Health.syncWeight(c) }
        val medIds = Meds.load(c).map { it.id }.toSet()
        val newMeds = meds.filter { it.id !in medIds }
        newMeds.forEach { Meds.upsert(c, it) }
        val visitIds = Visits.load(c).map { it.id }.toSet()
        val newVisits = visits.filter { it.id !in visitIds }
        newVisits.forEach { Visits.upsert(c, it) }
        if (Emergency.isEmpty(Emergency.load(c)) && emergency != null) Emergency.save(c, emergency)
        if (plans.isNotEmpty()) { val have = Fitness.plans(c).map { it.id }.toSet(); Fitness.savePlans(c, Fitness.plans(c) + plans.filter { it.id !in have }) }
        val actIds = Fitness.acts(c).map { it.id }.toSet()
        val newActs = acts.filter { it.id !in actIds }
        if (d.weeklyGoal > 0 && Fitness.acts(c).isEmpty()) Fitness.setWeeklyGoal(c, d.weeklyGoal)
        newActs.forEach { Fitness.addAct(c, it) }
        return Result(newEntries.size, newRecipes.size, days, newMeasures.size, newMeds.size, newVisits.size, newActs.size)
    }
}
