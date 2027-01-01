package com.micmax.cibo

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CiboTest {
    @Test fun mealByHour() {
        assertEquals("colazione", Food.mealFor(8)); assertEquals("pranzo", Food.mealFor(13)); assertEquals("spuntino", Food.mealFor(17)); assertEquals("cena", Food.mealFor(21))
    }

    @Test fun totals() {
        val t = Food.totals(listOf(FoodEntry("1", 0, "pranzo", "a", 300.0, 10.0, 40.0, 5.0), FoodEntry("2", 0, "cena", "b", 200.5, 2.0, 30.0, 1.0)))
        assertEquals(500.5, t.kcal, 0.01); assertEquals(12.0, t.protein, 0.01)
    }

    @Test fun nutritionTargets() {
        val t = Nutrition.targets("m", 80.0, 180.0, 40, 1.375, "keep")
        assertTrue(t.kcal in 2300..2450)
        val lose = Nutrition.targets("f", 60.0, 160.0, 30, 1.2, "lose")
        assertTrue(lose.kcal >= 1200)
        assertEquals(2650, Nutrition.waterGoalMl(80.0))
        assertEquals("Normopeso", Nutrition.bmiLabel(Nutrition.bmi(70.0, 175.0)))
    }

    @Test fun openFoodFactsParse() {
        val json = """{"status":1,"product":{"product_name":"Biscotti","brands":"Marca, Altra","quantity":"300 g","nutriscore_grade":"c","nova_group":4,
            "nutriments":{"energy-kcal_100g":450,"proteins_100g":7,"carbohydrates_100g":70,"sugars_100g":25,"fat_100g":16,"saturated-fat_100g":6,"fiber_100g":3,"salt_100g":0.8},
            "allergens_tags":["en:gluten","en:milk"],"serving_quantity":30}}"""
        val p = OpenFoodFacts.parse(json, "123")!!
        assertEquals("Biscotti", p.name); assertEquals("Marca", p.brand); assertEquals(450.0, p.kcal100, 0.1); assertEquals(listOf("Glutine", "Latte"), p.allergens)
        assertTrue(OpenFoodFacts.warnings(p, setOf("Latte")).any { it.contains("Latte") })
        assertTrue(OpenFoodFacts.warnings(p, emptySet()).any { it.contains("zucchero") })
        assertNull(OpenFoodFacts.parse("""{"status":0}""", "1"))
        val e = Food.fromProduct(p, 50.0, "spuntino")
        assertEquals(225.0, e.kcal, 0.1)
    }

    @Test fun healthScore() {
        fun prod(nutri: String, nova: Int, addN: Int) = OpenFoodFacts.Product(
            "1", "X", "", "", nutri, nova, 100.0, 9.0, 5.0, 3.0, 2.0, 1.0, 4.0, 0.1,
            emptyList(), emptyList(), "", 100.0, additivesN = addN)
        assertEquals(100, HealthScore.score(prod("a", 1, 0)))
        assertEquals(36, HealthScore.score(prod("c", 4, 0))) // 36 + 0 + 20
        assertEquals(12, HealthScore.score(prod("e", 4, 6)))
        assertNull(HealthScore.score(prod("", 1, 0)))
        assertNull(HealthScore.score(prod("a", 0, 0)))
        assertNull(HealthScore.score(prod("a", 1, -1)))
        assertEquals("Ottimo", HealthScore.band(92)); assertEquals("Buono", HealthScore.band(78))
        assertEquals("Mediocre", HealthScore.band(57)); assertEquals("Scarso", HealthScore.band(38))
        assertTrue(HealthScore.positives(prod("a", 1, 0)).any { it.contains("additivo") })
    }

    @Test fun openFoodFactsSearchParse() {
        val legacy = """{"count":2,"products":[
            {"code":"111","product_name":"Yogurt greco 0%","brands":"Marca A","nutriscore_grade":"a","nova_group":1,"additives_n":0,"additives_tags":[]},
            {"code":"222","product_name":"Yogurt alla fragola","brands":"Marca D","nutriscore_grade":"c","nova_group":4,"additives_n":3,"additives_tags":["en:e330"]}]}"""
        val found = OpenFoodFacts.parseSearch(legacy)
        assertEquals(2, found.size); assertEquals(100, HealthScore.score(found[0])); assertEquals(44, HealthScore.score(found[1]))
        val hits = """{"hits":[{"code":"333","product_name":"Yogurt greco","brands":["xx:milbona"],"nutriscore_grade":"unknown"}]}"""
        val h = OpenFoodFacts.parseSearch(hits)
        assertEquals("Milbona", h[0].brand); assertNull(HealthScore.score(h[0]))
        assertTrue(OpenFoodFacts.parseSearch("<html>pagina di accesso</html>").isEmpty())
    }

    private val ld = """{"@context":"https://schema.org","@graph":[{"@type":"WebSite","name":"Sito"},
        {"@type":["Recipe","Thing"],"name":"Carbonara &amp; co","image":["https://x.it/a.jpg"],"recipeYield":["4","4 porzioni"],"totalTime":"PT1H30M",
         "recipeIngredient":["320 g di spaghetti","<b>4</b> tuorli","100&nbsp;g di guanciale"],
         "recipeInstructions":[{"@type":"HowToSection","itemListElement":[{"@type":"HowToStep","text":"Cuoci la pasta."},{"@type":"HowToStep","text":"Rosola il guanciale."}]},{"@type":"HowToStep","text":"Mantecare."}]}]}"""

    @Test fun recipeFromJsonLd() {
        val r = RecipeLd.parse(listOf("{non valido", ld), "https://ricette.giallozafferano.it/Carbonara.html")!!
        assertEquals("Carbonara & co", r.title); assertEquals("4", r.servings); assertEquals("1 h 30 min", r.time)
        assertEquals("https://x.it/a.jpg", r.image); assertEquals(3, r.ingredients.size); assertEquals("4 tuorli", r.ingredients[1]); assertEquals("100 g di guanciale", r.ingredients[2])
        assertEquals(listOf("Cuoci la pasta.", "Rosola il guanciale.", "Mantecare."), r.steps)
    }

    @Test fun recipeEdgeCases() {
        assertNull(RecipeLd.parse(listOf("""{"@type":"Article","name":"x"}"""), "u"))
        assertNull(RecipeLd.parse(listOf("""{"@type":"Recipe","name":"Vuota"}"""), "u"))
        val s = RecipeLd.parse(listOf("""[{"@type":"Recipe","name":"Uova","recipeIngredient":["2 uova"],"recipeInstructions":"Rompi le uova.\nCuocile."}]"""), "u")!!
        assertEquals(listOf("Rompi le uova.", "Cuocile."), s.steps)
        assertEquals("45 min", RecipeLd.duration("PT45M")); assertEquals("2 h", RecipeLd.duration("PT2H")); assertEquals("", RecipeLd.duration("boh"))
        assertEquals("6", RecipeLd.servings("6 persone")); assertEquals("’", RecipeLd.clean("&rsquo;"))
    }

    @Test fun backupFormatIsCompatibleWithWebLauncher() {
        // i campi di Web Launcher: FoodEntry e Recipe hanno gli stessi nomi
        val d = Backup.Data(1, listOf(FoodEntry("e1", 5, "cena", "Zuppa", 300.0, 10.0, 40.0, 8.0, 350.0)), mapOf("2026-11-01" to 1500), 2200, 250, listOf("Glutine"),
            "f", 1985, 168.0, 1.375, "keep", 62.5, listOf(Recipe("r1", "Zuppa", "http://x", null, "2", "30 min", listOf("a"), listOf("b"), 9)), listOf(ShopItem("s", "Latte")), mapOf("0-pranzo" to "r1"))
        val back = Gson().fromJson(Gson().toJson(d), Backup.Data::class.java)
        assertEquals(d, back)
        val wl = """{"version":1,"entries":[{"id":"a","time":1,"meal":"pranzo","name":"Riso","kcal":200.0,"protein":4.0,"carbs":40.0,"fat":1.0}],"recipes":[]}"""
        val w = Gson().fromJson(wl, Backup.Data::class.java)
        assertEquals(1, w.entries.size); assertEquals(0.0, w.entries[0].grams, 0.0); assertFalse(w.menu.isNotEmpty()); assertNotNull(w.avoid)
    }

    @Test fun todayIndexIsMondayFirst() {
        val mon = java.util.Calendar.getInstance().apply { set(2026, 10, 16) }   // lunedì 16 novembre 2026
        assertEquals(0, Plan.todayIndex(mon)); mon.add(java.util.Calendar.DAY_OF_YEAR, 6); assertEquals(6, Plan.todayIndex(mon))
    }
}

class HealthTest {
    @Test fun medTimesAndStock() {
        assertEquals(listOf("08:00", "13:00", "20:30"), Meds.parseTimes("8, 20:30 , 13.00, 99, boh"))
        val m = Med("1", "X", "", listOf("08:00", "20:00"), 12, 1)
        assertEquals(2, Meds.perDay(m)); assertEquals(6, Meds.daysLeft(m)); assertFalse(Meds.isLow(m)); assertTrue(Meds.isLow(m.copy(stock = 8)))
        assertTrue(Meds.isLow(m.copy(stock = 0)))
        val now = java.util.Calendar.getInstance().apply { set(2026, 10, 17, 9, 0) }
        assertEquals("20:00", Meds.nextDose(m, now)); assertEquals("domani 08:00", Meds.nextDose(m, java.util.Calendar.getInstance().apply { set(2026, 10, 17, 21, 0) }))
    }

    @Test fun visitReminders() {
        val visit = java.util.Calendar.getInstance().apply { set(2026, 10, 20, 15, 30, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        val now = java.util.Calendar.getInstance().apply { set(2026, 10, 17, 9, 0, 0) }.timeInMillis
        val t = Visits.reminderTimes(visit, now)
        assertEquals(2, t.size); assertEquals(visit - 2 * 3_600_000L, t[1])
        assertEquals(0, Visits.reminderTimes(visit, visit - 3_600_000L).size)
    }

    @Test fun reminderNextOccurrence() {
        val day = 86_400_000L
        val now = java.util.Calendar.getInstance().apply { set(2026, 10, 17, 12, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        assertEquals(now + 1000, Reminders.nextOccurrence(now + 1000, null, now))
        assertNull(Reminders.nextOccurrence(now - 1000, null, now))
        val n = Reminders.nextOccurrence(now - 3 * day - 3_600_000, "day", now)!!
        assertTrue(n > now && n - now <= day)
    }

    @Test fun reportAndEmergencyText() {
        val d = Report.Data("Maria", 0, 86_400_000L * 30, listOf(1L to 64.0, 2L to 62.0), listOf(Triple(1L, 130, 85), Triple(2L, 120, 80)), listOf(3L to 100.0), listOf("Vitamina D (1 cp)"), "Penicillina", "")
        val s = Report.sections(d).toMap()
        assertTrue(s.getValue("Peso (kg)")[0].contains("-2,0")); assertTrue(s.getValue("Pressione arteriosa (mmHg)")[0].contains("media 125/82"))
        assertTrue(Report.sections(d.copy(weights = emptyList(), pressures = emptyList(), glucose = emptyList(), medicines = emptyList(), allergies = "")).any { it.first == "Dati" })
        assertEquals(listOf("Maria · nato/a il 1985", "Gruppo sanguigno: A+", "⚠️ Allergie: Penicillina"), Emergency.lines(EmergencyCard("Maria", "1985", "A+", "Penicillina")))
    }

    @Test fun backupWithHealthFields() {
        val d = Backup.Data(1, measures = listOf(Measure("a", "peso", 70.0, null, 5)), meds = listOf(Med("m", "X", "d", listOf("08:00"), 10)),
            visits = listOf(Visit("v", "Visita", 99)), emergency = EmergencyCard("Maria"))
        assertEquals(d, Gson().fromJson(Gson().toJson(d), Backup.Data::class.java))
        val old = Gson().fromJson("""{"version":1,"entries":[]}""", Backup.Data::class.java)
        assertTrue(old.measures.isEmpty()); assertNull(old.emergency)
    }
}

class WaterTest {
    @Test fun waterTimes() { assertEquals(5, Food.WATER_TIMES.size); assertEquals(5, Food.WATER_TIMES.map { Meds.parseTimes(it).single() }.distinct().size) }
}

class TrainingTest {
    private val day = 86_400_000L
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = java.util.Calendar.getInstance().apply { set(y, m - 1, d, h, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis

    @Test fun weekCountAndStreak() {
        val now = at(2026, 11, 18)                       // mercoledì
        val times = listOf(at(2026, 11, 16), at(2026, 11, 17), at(2026, 11, 10), at(2026, 11, 11), at(2026, 11, 12), at(2026, 11, 3))
        assertEquals(2, Fitness.weekCount(times, now))
        assertEquals(1, Fitness.streakWeeks(times, 3, now))     // la settimana scorsa ne ha 3, questa solo 2
        assertEquals(2, Fitness.streakWeeks(times, 2, now))     // questa (2) + scorsa (3)
        assertEquals(0, Fitness.streakWeeks(emptyList(), 3, now))
        assertEquals(Fitness.weekIndex(at(2026, 11, 16)), Fitness.weekIndex(at(2026, 11, 22, 23)))   // lunedì e domenica: stessa settimana
    }

    @Test fun dedupeSameSession() {
        val t = at(2026, 11, 18, 9)
        assertEquals(1, Fitness.dedupe(listOf(t, t + 10 * 60_000L, t + 30 * 60_000L)).size)
        assertEquals(2, Fitness.dedupe(listOf(t, t + 3 * 3_600_000L)).size)
    }

    @Test fun exercisesParseAndPrint() {
        val l = Fitness.parseExercises("Squat 3x12 riposo 45\nPlank 3x30s riposo 30\nPanca 4x8 riposo 90 40kg\nbla bla")
        assertEquals(3, l.size)
        assertEquals(Ex("Squat", 3, 12, 45), l[0]); assertEquals(Ex("Plank", 3, 0, 30, 0.0, 30), l[1]); assertEquals(40.0, l[2].kg, 0.0)
        assertEquals("Panca 4x8 riposo 90 40kg", Fitness.exerciseText(l[2])); assertEquals("Plank 3x30s riposo 30", Fitness.exerciseText(l[1]))
        assertEquals(19, Fitness.planMinutes(Fitness.PRESETS[0]))
    }

    @Test fun tabataPhases() {
        val p = Fitness.tabata(10, 20, 10, 8)
        assertEquals(1 + 8 + 7, p.size); assertEquals("prepara", p.first().kind); assertEquals("lavoro", p.last().kind)
        assertEquals(10 + 8 * 20 + 7 * 10, p.sumOf { it.seconds }); assertEquals("1:30", Fitness.clock(90))
        assertEquals(3, Fitness.tabata(0, 20, 0, 3).size)
    }

    @Test fun sessionCalories() {
        assertEquals(350.0, Fitness.kcalForSession(70.0, 60), 0.1); assertEquals(350.0, Fitness.kcalForSession(0.0, 60), 0.1)
    }

    @Test fun healthConnectHelpers() {
        val days = listOf(Hc.Day("2026-11-16", steps = 4000, sleepMin = 420), Hc.Day("2026-11-17", steps = 0, sleepMin = 0), Hc.Day("2026-11-18", steps = 8000, sleepMin = 360))
        assertEquals(6000.0, Hc.avg(days) { it.steps.toDouble() }, 0.1)
        assertEquals("7 h 00 min", Hc.duration(420)); assertEquals("45 min", Hc.duration(45)); assertEquals("—", Hc.duration(0))
        assertEquals(2, Hc.last(days, 2).size); assertEquals("2026-11-18", Hc.last(days, 2).last().date)
        val s = Hc.Snapshot(0, days, emptyList())
        assertEquals("2026-11-18", Hc.lastNight(s)?.date); assertEquals(8000L, Hc.today(s, java.time.LocalDate.of(2026, 11, 18))?.steps)
    }

    @Test fun backupWithTraining() {
        val d = Backup.Data(1, plans = listOf(WorkoutPlan("p", "Mia", listOf(Ex("Squat", 3, 10, 45)))), acts = listOf(Act("a", "manual", "Corsa", 5, 30, 5000.0, 300.0)), weeklyGoal = 4,
            measures = listOf(Measure("s", "sonno", 7.0, null, 3)))
        assertEquals(d, Gson().fromJson(Gson().toJson(d), Backup.Data::class.java))
        assertEquals("7 h", Health.fmt(Measure("s", "sonno", 7.0, null, 3)))
    }

    @Test fun movesCatalogue() {
        assertEquals("plank-laterale", Moves.find("Plank laterale (per lato)")?.id)
        assertEquals("plank", Moves.find("Plank")?.id)
        assertEquals("squat-profondo", Moves.find("Squat profondo tenuto")?.id)
        assertEquals("flessori", Moves.find("Allungamento dei fianchi")?.id)
        assertEquals("gatto", Moves.find("GATTO-CAMMELLO")?.id)
        assertNull(Moves.find("Panca piana"))
        Fitness.PRESETS.flatMap { it.exercises }.forEach { assertNotNull(it.name, Moves.find(it.name)) }
        assertEquals(Moves.ALL.size, Moves.ALL.map { it.id }.toSet().size)
        // ogni disegno resta dentro il riquadro e tocca il pavimento
        Moves.ALL.forEach { m ->
            for (k in 0 until m.frames.size * 6) {
                val o = Moves.figure(m, k / 6f)
                for (i in 0 until Moves.SPINE) {
                    assertTrue("${m.id} x", o[i * 2] in -1f..101f); assertTrue("${m.id} y", o[i * 2 + 1] in -1f..(Moves.FLOOR + 0.01f))
                }
            }
        }
    }

    @Test fun generatedPlans() {
        for (g in Moves.Goal.values()) for (lv in 0..2) for (min in listOf(5, 10, 20, 45)) {
            val p = Moves.generate(g, min, lv, 7L)
            assertTrue("$g $lv $min vuota", p.exercises.isNotEmpty())
            assertTrue("$g $lv $min: ${Fitness.planMinutes(p)} min", Fitness.planMinutes(p) in (min * 3 / 4)..(min + 6))
            p.exercises.forEach { e -> assertNotNull(e.name, Moves.find(e.name)); assertTrue(e.sets > 0); assertTrue(e.reps > 0 || e.seconds > 0) }
            // la scheda si può riscrivere e rileggere come quelle fatte a mano
            assertEquals(p.exercises, Fitness.parseExercises(p.exercises.joinToString("\n") { Fitness.exerciseText(it) }))
            if (lv == 0) assertTrue(p.exercises.none { "jump" in (Moves.find(it.name)?.tags ?: emptySet()) })
        }
        assertEquals(Moves.generate(Moves.Goal.CORE, 20, 1, 5L).exercises, Moves.generate(Moves.Goal.CORE, 20, 1, 5L).exercises)
    }

    @Test fun icons() {
        val need = mapOf('M' to 2, 'L' to 2, 'H' to 1, 'V' to 1, 'C' to 6, 'Q' to 4, 'Z' to 0, 'O' to 3, 'R' to 5)
        Icons.PATHS.forEach { (k, d) ->
            val cmds = Icons.commands(d)
            assertTrue(k, cmds.isNotEmpty() && cmds[0].first.uppercaseChar() in setOf('M', 'O', 'R'))
            cmds.forEach { (c, n) -> val m = need[c.uppercaseChar()]!!; assertTrue("$k $c ${n.size}", if (m == 0) n.isEmpty() else n.size % m == 0 && n.isNotEmpty()) }
            // tutto dentro la griglia 24×24
            cmds.filter { it.first.isUpperCase() && it.first !in setOf('O', 'R') }.forEach { (_, n) -> n.forEach { v -> assertTrue("$k $v", v in -0.5f..24.5f) } }
        }
        assertTrue(Icons.has("⚖️")); assertTrue(Icons.has("🏋️")); assertTrue(Icons.has("🏋️\u200D♀️")); assertTrue(Icons.has("2️⃣"))
        // copertura 1.9.0: ogni chiave usata come icona in UI (e negli obiettivi del generatore) ha un disegno
        Icons.USED.forEach { assertTrue("icona mancante: $it", Icons.has(it)) }
        Moves.Goal.values().forEach { assertTrue("icona obiettivo mancante: ${it.emoji}", Icons.has(it.emoji)) }
        assertEquals("2", Icons.digit("2️⃣")); assertFalse(Icons.has("🫁"))
    }

    @Test fun autoCount() {
        val squat = Moves.find("Squat"); val jj = Moves.find("Jumping jack")
        assertEquals(3.0, Moves.repSeconds(squat), 0.001)
        assertTrue(Moves.repSeconds(jj) < Moves.repSeconds(squat))
        assertEquals(1.5, Moves.repSeconds(squat, 0.5), 0.001); assertEquals(6.0, Moves.repSeconds(squat, 2.0), 0.001)
        assertEquals(6.0, Moves.repSeconds(squat, 9.0), 0.001)          // oltre il massimo resta al massimo
        assertEquals(0 to 5, Moves.autoState(0, 12, 3000))               // pronti
        assertEquals(0 to 1, Moves.autoState(4500, 12, 3000))            // … 1
        assertEquals(0 to 0, Moves.autoState(5000, 12, 3000))            // via
        assertEquals(2 to 0, Moves.autoState(5000 + 6500, 12, 3000))     // due ripetizioni fatte
        assertEquals(12 to 0, Moves.autoState(999_999, 12, 3000))        // mai più di quelle della serie
    }

    @Test fun challenges() {
        Challenges.ALL.forEach { ch ->
            ch.items.forEach { assertNotNull("${ch.id} ${it.moveId}", it.move) }
            assertEquals(ch.rounds * ch.items.size, ch.steps().size)
            assertTrue(ch.estMinutes() in 2..40)
        }
        assertEquals(Challenges.ALL.size, Challenges.ALL.map { it.id }.toSet().size)
        assertEquals("1:05", Challenges.clock(65_000)); assertEquals("1:00:01", Challenges.clock(3_601_000))
    }

    @Test fun coachProgram() {
        val start = java.time.LocalDate.of(2026, 11, 16)   // un lunedì
        val p = CoachPlan("forza", 3, 20, 0.0, false, start.toEpochDay())
        val w = Coach.weekPlan(p, start.plusDays(2))
        assertEquals(7, w.size); assertEquals(3, w.count { it.goal != null })
        assertEquals(listOf(0, 2, 4), w.mapIndexedNotNull { i, d -> if (d.goal != null) i else null })
        assertEquals(1, Coach.week(p, start)); assertEquals(2, Coach.week(p, start.plusDays(7)))
        assertTrue(Coach.minutesFor(p, 3) > Coach.minutesFor(p, 1)); assertTrue(Coach.minutesFor(p, 4) < p.minutes)   // la quarta settimana è leggera
        for (n in 1..7) assertEquals(n, Coach.trainingDays(n).toSet().size)
        // «resistenza»: l'ultimo giorno è contro il tempo
        assertNotNull(Coach.weekPlan(p.copy(goal = "resistenza"), start).last { it.goal != null }.challenge)
        // facile alza il livello, difficile lo abbassa, sempre tra 0 e 2
        assertEquals(1, Coach.level(Coach.feedback(Coach.feedback(p, 0), 0)))
        assertEquals(0.0, Coach.feedback(p, 2).level, 0.001)
        // richieste del giorno
        val day = w.first { it.goal != null }
        assertTrue(Fitness.planMinutes(Coach.todayPlan(p, day, setOf(Coach.Tweak.SHORT), null, 1L)) <= 16)
        val back = Coach.todayPlan(p, day, setOf(Coach.Tweak.BACK), null, 1L)
        assertTrue(back.exercises.none { "jump" in (Moves.find(it.name)?.tags ?: emptySet()) })
        assertTrue(Coach.todayPlan(p, day, emptySet(), 5.0, 1L).exercises.isNotEmpty())   // dormito poco: più leggera ma c'è
    }

    @Test fun coachAi() {
        val reply = "Ecco una scheda per le gambe.\n```json\n{\"nome\": \"Gambe veloci\", \"esercizi\": [{\"nome\": \"squat\", \"serie\": 3, \"ripetizioni\": 12, \"riposo\": 40}, {\"nome\": \"Plank\", \"serie\": 2, \"ripetizioni\": 0, \"secondi\": 30}, {\"nome\": \"Affondi\", \"serie\": 99, \"ripetizioni\": 10}]}\n```"
        val plan = Coach.parsePlan(reply)!!
        assertEquals("🤖 Gambe veloci", plan.name)
        assertEquals(listOf("Squat", "Plank", "Affondi"), plan.exercises.map { it.name })
        assertEquals(30, plan.exercises[1].seconds); assertEquals(0, plan.exercises[1].reps)
        assertEquals(10, plan.exercises[2].sets)   // tenuto nei limiti
        assertEquals("Ecco una scheda per le gambe.", Coach.withoutPlan(reply))
        assertNull(Coach.parsePlan("Bevi acqua e dormi bene."))
        val req = org.json.JSONObject(Coach.request("m", "sys", listOf("user" to "ciao")))
        assertEquals("system", req.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertEquals("ciao", req.getJSONArray("messages").getJSONObject(1).getString("content"))
        assertEquals("Ok", Coach.replyText("""{"choices":[{"message":{"role":"assistant","content":" Ok "}}]}"""))
        assertNull(Coach.replyText("{}"))
        assertTrue(Coach.errorText(401, """{"error":{"message":"Invalid API Key"}}""").contains("chiave"))
        assertTrue(Coach.errorText(429, null).contains("limite"))
        assertTrue(Coach.systemPrompt("x").contains("Squat con salto"))
    }

    @Test fun moveInfos() {
        Moves.ALL.forEach { m ->
            val info = MoveInfos.ALL[m.id]
            assertNotNull(m.id, info)
            assertTrue("${m.id} passi", info!!.steps.size in 2..6); assertTrue("${m.id} errori", info.mistakes.isNotEmpty())
            assertTrue("${m.id} muscoli", info.primary.isNotEmpty() && (info.primary + info.secondary).all { it in MoveInfos.MUSCLES })
            assertTrue("${m.id} consiglio", info.cue.isNotBlank())
            listOfNotNull(info.easier, info.harder).forEach { assertNotNull("${m.id} → $it", Moves.byId(it)) }
            m.equip.forEach { assertTrue("${m.id} $it", it in MoveInfos.EQUIPMENT) }
            assertTrue(info.space in 0..2)
        }
        assertTrue(MoveInfos.photoUrl("Plank", 0).endsWith("/exercises/Plank/0.jpg"))
        assertTrue(MoveInfos.muscleWikiUrl("Push-up").contains("musclewiki"))
    }

    @Test fun trainingOptions() {
        val tiny = Moves.Opts(noJumps = true, spaceCap = 0)
        for (g in Moves.Goal.values()) for (lv in 0..2) {
            val p = Moves.generate(g, 15, lv, 3L, opts = tiny)
            assertTrue("$g $lv vuota", p.exercises.isNotEmpty())
            p.exercises.forEach { e -> val m = Moves.find(e.name)!!; assertTrue("$g ${m.id}", Moves.allowed(m, tiny)) }
        }
        val knees = Moves.Opts(avoid = setOf("ginocchia"))
        Moves.generate(Moves.Goal.LEGS, 20, 1, 4L, opts = knees).exercises.forEach { e -> assertFalse(e.name, "ginocchia" in MoveInfos.of(Moves.find(e.name)!!.id).stress) }
        // senza attrezzi niente manubri; con i manubri si usano
        assertTrue(Moves.generate(Moves.Goal.UPPER, 20, 1, 5L).exercises.none { Moves.find(it.name)!!.equip.isNotEmpty() })
        assertTrue(Moves.generate(Moves.Goal.UPPER, 20, 1, 5L, opts = Moves.Opts(equip = setOf("manubri"))).exercises.any { "manubri" in Moves.find(it.name)!!.equip })
    }

    @Test fun personalAndFitTest() {
        val old = Coach.personal(Body(age = 70)); assertTrue(old.noJumps); assertEquals(1, old.maxLevel)
        assertTrue(Coach.personal(Body(bmi = 32.0)).noJumps)
        assertEquals(2, Coach.personal(Body(age = 30, bmi = 22.0, avgSteps = 9000.0)).maxLevel)
        val o = Coach.opts(CoachPlan(space = 2, quiet = true, equip = listOf("manubri"), avoid = listOf("polsi")))
        assertEquals(0, o.spaceCap); assertTrue(o.noJumps); assertEquals(setOf("manubri"), o.equip); assertEquals(setOf("polsi"), o.avoid)
        assertEquals(2, Coach.opts(CoachPlan()).spaceCap)
        val r = FitResult(0, 30, 45, 90)
        assertEquals(2, FitTest.levels(r, Body(age = 30, sex = "m"))["overall"])
        assertEquals(0, FitTest.levels(FitResult(0, 3, 15, 15), Body(age = 30))["overall"])
        assertEquals(2, FitTest.levels(FitResult(0, 12, 32, 50), Body(age = 66, sex = "f"))["overall"])   // a 66 anni sono ottimi risultati
        assertEquals(listOf("+5 flessioni", "−3 squat"), FitTest.progress(FitResult(0, 10, 30, 60), FitResult(1, 15, 27, 60)))
    }

    @Test fun aiProgram() {
        val text = "Ecco il programma.\n```json\n{\"settimane\": [{\"allenamenti\": [{\"nome\": \"A\", \"esercizi\": [{\"nome\": \"Squat\", \"serie\": 3, \"ripetizioni\": 10}]}, {\"nome\": \"B\", \"esercizi\": [{\"nome\": \"Plank\", \"serie\": 2, \"secondi\": 30}]}]}, {\"allenamenti\": [{\"nome\": \"C\", \"esercizi\": [{\"nome\": \"Crunch\", \"serie\": 2, \"ripetizioni\": 15}]}]}]}\n```"
        val plans = Coach.parseProgram(text)!!
        assertEquals(listOf("🤖 A", "🤖 B", "🤖 C"), plans.map { it.name })
        val monday = java.time.LocalDate.of(2026, 11, 16)
        val prog = Coach.AiProgram(monday.toEpochDay(), 2, plans)
        assertEquals("🤖 A", Coach.fromProgram(prog, monday.plusDays(1))?.name)     // martedì: primo giorno con 2 a settimana
        assertNull(Coach.fromProgram(prog, monday))                                  // lunedì riposo
        assertEquals("🤖 C", Coach.fromProgram(prog, monday.plusDays(8))?.name)      // settimana 2
        assertNull(Coach.parseProgram("niente"))
        assertTrue(Coach.programRequest(CoachPlan(), "niente salti").contains("4 settimane"))
    }

    @Test fun balanceAndBreathing() {
        val start = java.time.LocalDate.of(2026, 11, 16)
        val p = CoachPlan("forma", 3, 20, 1.0, false, start.toEpochDay())
        val day = Coach.weekPlan(p, start).first { it.goal != null }
        val pers = Coach.personal(Body(age = 70))
        assertTrue(pers.balance)
        assertTrue(Coach.todayPlan(p, day, emptySet(), null, 1L, pers).exercises.any { "balance" in (Moves.find(it.name)?.tags ?: emptySet()) })
        // gli allenamenti da 15 minuti in su finiscono con un minuto di respirazione
        assertEquals("respiro", Moves.find(Moves.generate(Moves.Goal.FULL, 20, 1, 2L).exercises.last().name)?.id)
        assertTrue(Moves.generate(Moves.Goal.BALANCE, 15, 0, 2L).exercises.any { "balance" in (Moves.find(it.name)?.tags ?: emptySet()) })
        assertEquals(131, Moves.ALL.size)
    }

    @Test fun aiExercises() {
        assertEquals(listOf("gemini", "groq", "nvidia", "openrouter"), Coach.PROVIDERS.map { it.id }.sorted())
        val models = Coach.parseModels("""{"data":[{"id":"llama-3.3-70b-versatile"},{"id":"whisper-large-v3"},{"id":"models/gemini-2.5-flash"},{"id":"text-embedding-004"}]}""")
        assertEquals(listOf("gemini-2.5-flash", "llama-3.3-70b-versatile"), models)
        val groq = Coach.PROVIDERS.first { it.id == "groq" }
        val gemini = Coach.PROVIDERS.first { it.id == "gemini" }
        assertEquals("meta-llama/llama-4-scout-17b-16e-instruct", Coach.visionModel(groq, groq.model))
        assertEquals("gemini-2.5-flash", Coach.visionModel(gemini, gemini.model))
        assertEquals("mio-vision", Coach.visionModel(groq, "mio-vision"))
        assertTrue(Coach.parseModels("non json").isEmpty())
        val reply = "Ecco:\n```json\n" + """{"nome": "Rematore seduto con l'elastico", "descrizione": "Seduto, elastico intorno ai piedi. Tira verso la pancia.", "passi": ["Siediti", "Tira", "Torna"], "errori": ["Schiena curva"],
            "respiro": "Espira tirando", "consiglio": "Scapole strette", "attenzione": "", "muscoli": ["dorsali", "inventato"], "muscoli_secondari": ["bicipiti"], "attrezzi": ["elastico", "bilanciere"],
            "tipo": ["upper", "back"], "livello": 5, "ripetizioni": 500, "secondi": 0, "per_lato": false, "salti": false, "spazio": 1, "vista": "profilo",
            "pose": [{"torso": 175, "rUa": 90, "rFa": 90, "lUa": 92, "lFa": 92, "rTh": 90, "rSh": 90, "lTh": 92, "lSh": 92}, {"torso": 170, "rUa": -40, "rFa": 80, "lUa": -38, "lFa": 82, "rTh": 90, "rSh": 90, "lTh": 92, "lSh": 92, "air": 99}]}""" + "\n```"
        val (m, info) = Coach.parseExercise(reply, "ai-test")!!
        assertEquals("Rematore seduto con l'elastico", m.name)
        assertEquals(setOf("elastico"), m.equip); assertEquals(3, m.minLevel); assertEquals(60, m.reps)   // tenuti nei limiti
        assertEquals(setOf("dorsali"), info.primary); assertEquals(20.0, m.frames[1].air.toDouble(), 0.001)
        assertTrue("strength" in m.tags && "upper" in m.tags)
        assertNull(Coach.parseExercise("{\"nome\": \"x\"}", "ai-x"))
        // nel catalogo: si trova per nome e può entrare nelle schede
        Moves.setCustom(listOf(m)); MoveInfos.setCustom(mapOf(m.id to info))
        try {
            assertEquals("ai-test", Moves.find("Rematore seduto con l'elastico (per lato)")?.id)
            assertEquals(setOf("dorsali"), MoveInfos.of("ai-test").primary)
            Moves.figure(m, 0.5f)
            assertTrue(Coach.exerciseRequest("spalle", listOf("elastico")).contains("Rematore seduto con l'elastico"))
        } finally { Moves.setCustom(emptyList()); MoveInfos.setCustom(emptyMap()) }
        assertNull(Moves.byId("ai-test"))
    }

    @Test fun aiAreasAreSeparate() {
        // il coach conosce gli esercizi e la scheda; la cucina no, e chiede di rispettare il formato richiesto
        val fit = Coach.systemPrompt("ctx")
        val food = Coach.foodSystemPrompt("Allergeni da evitare: glutine")
        assertTrue(fit.contains("Squat con salto"))
        assertFalse(food.contains("Squat con salto"))
        assertFalse(food.contains("coach di allenamento"))
        assertTrue(food.contains("glutine"))
        assertTrue(food.contains("solo con JSON"))
    }

    @Test fun draftsRoundTripAndExpiry() {
        val fields = mapOf("nome" to "Squat", "esercizi" to "Squat 3x12 riposo 45")
        val back = Drafts.decode(Drafts.encode(fields, 1000L))!!
        assertEquals(fields, back.fields); assertEquals(1000L, back.at)
        assertNull(Drafts.decode(null)); assertNull(Drafts.decode("non json"))
        // fresca entro 30 giorni, scaduta dopo; tutta vuota = niente bozza
        assertNotNull(Drafts.fresh(back, 1000L + Drafts.MAX_AGE_MS))
        assertNull(Drafts.fresh(back, 1000L + Drafts.MAX_AGE_MS + 1))
        assertNull(Drafts.fresh(Drafts.Draft(1000L, mapOf("nome" to "  ")), 2000L))
        assertFalse(Drafts.dirty(fields, fields))
        assertTrue(Drafts.dirty(fields, fields + ("nome" to "Plank")))
        assertTrue(Drafts.dirty(mapOf("nome" to ""), mapOf("nome" to "x")))
        assertFalse(Drafts.dirty(emptyMap(), mapOf("nome" to "")))
    }

    @Test fun startWorkoutChoice() {
        assertEquals(StartChoice.Kind.QUICK, StartChoice.decide(hasCoach = false, restDay = false, hasChallenge = false))
        assertEquals(StartChoice.Kind.QUICK, StartChoice.decide(hasCoach = false, restDay = true, hasChallenge = true))
        assertEquals(StartChoice.Kind.COACH_PLAN, StartChoice.decide(hasCoach = true, restDay = false, hasChallenge = false))
        assertEquals(StartChoice.Kind.CHALLENGE, StartChoice.decide(hasCoach = true, restDay = false, hasChallenge = true))
        assertEquals(StartChoice.Kind.REST_QUICK, StartChoice.decide(hasCoach = true, restDay = true, hasChallenge = false))
        assertEquals(StartChoice.Kind.REST_QUICK, StartChoice.decide(hasCoach = true, restDay = true, hasChallenge = true))
    }

    @Test fun remindersSortedByNext() {
        val now = 1_700_000_000_000L; val h = 3_600_000L
        val soon = Rem(1, "presto", now + h)
        val later = Rem(2, "dopo", now + 5 * h)
        val daily = Rem(3, "ogni giorno", now - 22 * h, "day")   // prossima tra ~2 ore
        val past = Rem(4, "passato", now - h)
        val sorted = sortedReminders(listOf(later, past, soon, daily), now)
        assertEquals(listOf(1, 3, 2, 4), sorted.map { it.id })
        assertTrue(reminderWhen(daily, now).startsWith("Ogni giorno alle"))
        assertTrue(reminderWhen(past, now).contains("già passato"))
    }

    @Test fun coachAnswerLength() {
        assertTrue(Coach.systemPrompt("x", 0).contains("massimo 4 righe"))
        assertTrue(Coach.systemPrompt("x", 1).contains("massimo 8 righe"))
        assertTrue(Coach.systemPrompt("x", 2).contains("massimo 15 righe"))
        // un valore fuori scala non rompe niente
        assertEquals(Coach.styleLimit(2), Coach.styleLimit(99))
        assertEquals(Coach.styleLimit(0), Coach.styleLimit(-3))
    }

    // ---------- Progressi (1.11.0): conti su dati esistenti ----------
    @Test fun progressAverages() {
        val day = 86_400_000L
        val now = java.util.Calendar.getInstance().apply { set(2026, 11, 19, 12, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        val entries = listOf(
            FoodEntry("a", now, "pranzo", "Pasta", 600.0, 0.0, 0.0, 0.0),
            FoodEntry("b", now - day, "cena", "Pizza", 900.0, 0.0, 0.0, 0.0),
            FoodEntry("c", now - 20 * day, "cena", "Vecchio", 3000.0, 0.0, 0.0, 0.0))
        val kcal = ProgressCalc.kcalAverage(entries, now)!!
        assertEquals(750.0, kcal.first, 0.01); assertEquals(2, kcal.second)
        assertEquals(7, ProgressCalc.kcalPerDay(entries, now).size)
        assertNull(ProgressCalc.kcalAverage(emptyList(), now))
        val water = mapOf(Food.dayKey(now) to 1500, Food.dayKey(now - day) to 2000, "2020-01-01" to 5000)
        val w = ProgressCalc.waterAverage(water, now)!!
        assertEquals(1750.0, w.first, 0.01); assertEquals(2, w.second)
        assertNull(ProgressCalc.waterAverage(emptyMap(), now))
    }

    @Test fun progressWeightAndSleep() {
        val day = 86_400_000L; val now = 1_800_000_000_000L
        val measures = listOf(
            Measure("1", "peso", 70.0, null, now - 60 * day),
            Measure("2", "peso", 68.0, null, now - 10 * day),
            Measure("3", "peso", 67.5, null, now),
            Measure("4", "pressione", 120.0, 80.0, now))
        val w = ProgressCalc.weightSummary(measures)!!
        assertEquals(67.5, w.first, 0.01); assertEquals(-0.5, w.second, 0.01); assertEquals(3, w.third)
        assertNull(ProgressCalc.weightSummary(emptyList()))
        // sonno: uniti per data, nella stessa data vince il manuale (fix 1.12.1)
        val hcNow = java.util.Calendar.getInstance().apply { set(2026, 11, 19, 12, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        val hc = listOf(Hc.Day("2026-12-18", sleepMin = 420), Hc.Day("2026-12-19", sleepMin = 480), Hc.Day("2026-11-01", sleepMin = 600))
        assertEquals(listOf(7.0, 6.0), ProgressCalc.sleepHours(hc, listOf(Measure("s", "sonno", 6.0, null, hcNow)), now = hcNow))
        assertEquals(listOf(6.0), ProgressCalc.sleepHours(emptyList(), listOf(Measure("s", "sonno", 6.0, null, hcNow)), now = hcNow))
        assertTrue(ProgressCalc.sleepHours(emptyList(), listOf(Measure("s", "sonno", -3.0, null, hcNow)), now = hcNow).isEmpty())
        assertTrue(ProgressCalc.sleepHours(emptyList(), emptyList()).isEmpty())
        assertEquals(8000.0, ProgressCalc.stepsAverage(listOf(Hc.Day("2026-12-19", steps = 8000), Hc.Day("2026-11-01", steps = 20000)), now = hcNow)!!, 0.01)
        assertNull(ProgressCalc.stepsAverage(emptyList()))
    }

    @Test fun sleepManualCountsAndStaleWatchIgnored() {
        val now = java.util.Calendar.getInstance().apply { set(2026, 11, 20, 9, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        val day = 86_400_000L
        // notte orologio vecchia e corta: non è «stanotte», niente stanchezza per sempre
        val stale = listOf(Hc.Day("2026-12-10", sleepMin = 300))
        assertNull(SleepCalc.lastNightHours(stale, emptyList(), now))
        assertFalse(SleepCalc.isTired(SleepCalc.lastNightHours(stale, emptyList(), now)))
        // manuale di oggi conta subito, anche con notte orologio vecchia presente
        val manual = listOf(Measure("s", "sonno", 7.5, null, now))
        assertEquals(7.5, SleepCalc.lastNightHours(stale, manual, now)!!, 0.01)
        assertFalse(SleepCalc.isTired(7.5))
        // stessa data: vince il manuale; ieri orologio vale ancora come notte scorsa
        val watchToday = listOf(Hc.Day("2026-12-20", sleepMin = 300), Hc.Day("2026-12-19", sleepMin = 480))
        assertEquals(7.5, SleepCalc.lastNightHours(watchToday, manual, now)!!, 0.01)
        assertEquals(8.0, SleepCalc.lastNightHours(listOf(Hc.Day("2026-12-19", sleepMin = 480)), emptyList(), now)!!, 0.01)
        // dato vero e recente sotto 6 ore: stanco; senza dato: mai
        assertTrue(SleepCalc.isTired(SleepCalc.lastNightHours(emptyList(), listOf(Measure("s", "sonno", 5.0, null, now)), now)))
        assertFalse(SleepCalc.isTired(null))
        // due manuali stesso giorno: vince l'ultimo, niente doppi conteggi
        val two = listOf(Measure("a", "sonno", 5.0, null, now - 3_600_000), Measure("b", "sonno", 8.0, null, now))
        assertEquals(listOf(8.0), SleepCalc.recentHours(emptyList(), two, now = now))
        // parse ore
        assertEquals(7.5, SleepCalc.parseHours("7,5")!!, 0.01)
        assertEquals(7.0, SleepCalc.parseHours("7")!!, 0.01)
        assertNull(SleepCalc.parseHours("sette")); assertNull(SleepCalc.parseHours("20")); assertNull(SleepCalc.parseHours(""))
        // manuale di ieri sera conta, di tre giorni fa no
        assertEquals(7.0, SleepCalc.lastNightHours(emptyList(), listOf(Measure("s", "sonno", 7.0, null, now - day)), now)!!, 0.01)
        assertNull(SleepCalc.lastNightHours(emptyList(), listOf(Measure("s", "sonno", 7.0, null, now - 3 * day)), now))
    }

    @Test fun progressWorkoutsAndEmpty() {
        val day = 86_400_000L; val now = 1_800_000_000_000L
        val times = listOf(now, now - 10 * day, now - 40 * day)
        assertEquals(2, ProgressCalc.workoutsIn(times, now))
        val acts = listOf(Act("a", "manual", "Corsa", now, 30), Act("b", "manual", "Vecchia", now - 40 * day, 90))
        // stessa sessione app+orologio: minuti contati una volta sola
        val watch = listOf(Hc.Exercise(now, now + 20 * 60_000L, "Corsa", ""))
        assertEquals(30, ProgressCalc.workoutMinutes(acts, watch, now))
        val watch2 = listOf(Hc.Exercise(now - 5 * day, now - 5 * day + 20 * 60_000L, "Corsa", ""))
        assertEquals(50, ProgressCalc.workoutMinutes(acts, watch2, now))
        assertTrue(ProgressCalc.isEmpty(emptyList(), emptyMap(), emptyList(), emptyList(), emptyList()))
        assertFalse(ProgressCalc.isEmpty(emptyList(), emptyMap(), emptyList(), listOf(now), emptyList()))
        assertEquals("8h", Food.sleepGoalLabel(480)); assertEquals("7h30", Food.sleepGoalLabel(450))
    }

    // ---------- Chiavi AI cifrate (1.11.0): formato e migrazione ----------
    @Test fun keyCryptoFormatAndRoundTrip() {
        val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val stored = KeyCrypto.encryptWith(key, "chiave-di-prova")!!
        assertTrue(stored.startsWith(KeyCrypto.PREFIX))
        assertFalse(stored.contains("chiave-di-prova"))
        assertEquals(KeyCrypto.Kind.ENCRYPTED, KeyCrypto.kind(stored))
        assertEquals("chiave-di-prova", KeyCrypto.decryptWith(key, stored))
        // ogni cifratura usa un IV nuovo: due valori salvati non sono uguali
        assertFalse(stored == KeyCrypto.encryptWith(key, "chiave-di-prova"))
        // chiave diversa: non si apre, niente eccezioni
        val other = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertNull(KeyCrypto.decryptWith(other, stored))
        // formato rotto o in chiaro: non è cifrato
        assertNull(KeyCrypto.parse("enc1:non-base64!:x"))
        assertNull(KeyCrypto.parse("chiave-in-chiaro"))
        assertEquals(KeyCrypto.Kind.PLAIN, KeyCrypto.kind("chiave-in-chiaro"))
        assertEquals(KeyCrypto.Kind.PLAIN, KeyCrypto.kind("enc1:solo-un-pezzo"))
        assertEquals(KeyCrypto.Kind.EMPTY, KeyCrypto.kind(""))
        assertEquals(KeyCrypto.Kind.EMPTY, KeyCrypto.kind(null))
    }

    @Test fun keyCryptoMigrationDecision() {
        // in chiaro + cifratura possibile: si migra; senza cifratura resta in chiaro (non si perde)
        assertTrue(KeyCrypto.shouldMigrate("chiave-vecchia", canEncrypt = true))
        assertFalse(KeyCrypto.shouldMigrate("chiave-vecchia", canEncrypt = false))
        // già cifrata o vuota: niente da fare
        val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertFalse(KeyCrypto.shouldMigrate(KeyCrypto.encryptWith(key, "x"), canEncrypt = true))
        assertFalse(KeyCrypto.shouldMigrate("", canEncrypt = true))
        assertFalse(KeyCrypto.shouldMigrate(null, canEncrypt = true))
    }

    @Test fun workoutNavigation() {
        val sets = listOf(3, 2, 1)
        // AVANTI: serie dopo serie, poi esercizio dopo, poi fine scheda
        assertEquals(0 to 1, Fitness.nextPos(sets, 0, 0))
        assertEquals(1 to 0, Fitness.nextPos(sets, 0, 2))
        assertEquals(2 to 0, Fitness.nextPos(sets, 1, 1))
        assertNull(Fitness.nextPos(sets, 2, 0))
        assertNull(Fitness.nextPos(sets, 3, 0))
        // INDIETRO: torna alla serie prima, anche a cavallo di esercizio; alla prima non si va
        assertEquals(0 to 1, Fitness.prevPos(sets, 0, 2))
        assertEquals(0 to 2, Fitness.prevPos(sets, 1, 0))
        assertEquals(1 to 1, Fitness.prevPos(sets, 2, 0))
        assertNull(Fitness.prevPos(sets, 0, 0))
        assertNull(Fitness.prevPos(emptyList(), 0, 0))
    }
}

class QaTest {
    @Test fun parseExercisesRejectsZero() {
        assertTrue(Fitness.parseExercises("Squat 0x12").isEmpty())
        assertTrue(Fitness.parseExercises("Squat 3x0").isEmpty())
        assertTrue(Fitness.parseExercises("Plank 3x0s").isEmpty())
        assertEquals(1, Fitness.parseExercises("Squat 3x12").size)
    }
    @Test fun sanitizePlansDropsBroken() {
        val broken = listOf(
            null,
            WorkoutPlan("a", "Ok", listOf(Ex("Squat", 3, 12, 45), Ex("Zero", 0, 0, -5))),
            WorkoutPlan("a", "Duplicata", listOf(Ex("Squat", 3, 12, 45))),
            WorkoutPlan("b", "", listOf(Ex("Squat", 3, 12, 45))),
            WorkoutPlan("c", "Vuota", emptyList()),
            WorkoutPlan("d", "Negativa", listOf(Ex("Squat", -2, -10, 9999, Double.NaN))))
        val out = Fitness.sanitizePlans(broken)
        assertEquals(listOf("a"), out.map { it.id })
        assertEquals(1, out[0].exercises.size)
    }
    @Test fun tabataClampsRounds() {
        assertEquals(50, Fitness.tabata(0, 20, 0, 100000).size)
        assertTrue(Fitness.tabata(0, 0, 0, 1).all { it.seconds >= 1 })
    }
}
