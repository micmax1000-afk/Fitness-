package com.micmax.cibo

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chat di cucina 1.13.0: prompt foto, parsing stima, validazione, diario, cronologia, visione. */
class KitchenChatTest {

    @Test fun photoPromptDeclaresUncertaintyAndFormat() {
        val p = KitchenChat.photoPrompt("")
        assertTrue(p.contains(KitchenChat.DEFAULT_PHOTO_QUESTION))
        assertTrue(p.contains("\"stima\""))
        assertTrue(p.contains("incertezza"))
        assertTrue(p.contains("non sono mai certi") || p.contains("Non presentare mai i numeri come certi"))
        assertTrue(KitchenChat.photoPrompt("È senza glutine?").startsWith("È senza glutine?"))
    }

    @Test fun kitchenSystemPromptKeepsAllergensAndUncertainty() {
        val s = Coach.kitchenSystemPrompt("Allergeni da evitare: glutine")
        assertTrue(s.contains("glutine"))
        assertTrue(s.contains("incertezza"))
        assertTrue(s.contains("sostituzioni"))
    }

    @Test fun parseEstimateFromFencedBlock() {
        val reply = """
            Sembra una pasta al pomodoro, porzione abbondante. L'olio non si vede bene, quindi la stima è incerta.
            ```json
            {"stima": {"nome": "Pasta al pomodoro", "ingredienti": ["pasta", "pomodoro", "olio"], "porzione_g": 350, "kcal": 640, "protein": 20, "carbs": 100, "fat": 14, "incertezza": "media", "nota": "olio stimato"}}
            ```
        """.trimIndent()
        val e = KitchenChat.parseEstimate(reply)!!
        assertEquals("Pasta al pomodoro", e.name)
        assertEquals(listOf("pasta", "pomodoro", "olio"), e.ingredients)
        assertEquals(640.0, e.kcal, 0.01)
        assertEquals("media", e.uncertainty)
        val shown = KitchenChat.withoutEstimate(reply)
        assertTrue(shown.contains("pasta al pomodoro"))
        assertFalse(shown.contains("\"stima\""))
    }

    @Test fun parseEstimateBareObjectAndOldMealFormat() {
        // formato della vecchia foto del pasto: deve continuare a leggersi
        val e = KitchenChat.parseEstimate("""{"nome": "Insalata", "kcal": 220, "protein": 8, "carbs": 12, "fat": 15}""")!!
        assertEquals("Insalata", e.name); assertEquals(220.0, e.kcal, 0.01); assertEquals("", e.uncertainty)
        assertNull(KitchenChat.parseEstimate("Nessuna stima qui."))
        assertNull(KitchenChat.parseEstimate("""{"altro": 1}"""))
        assertTrue(KitchenChat.uncertaintyLabel(e).contains("come alta"))
    }

    @Test fun validateRejectsInventedOrBrokenValues() {
        val ok = KitchenChat.Estimate("Pasta", kcal = 640.0, protein = 20.0, carbs = 100.0, fat = 14.0, grams = 350.0)
        assertNull(KitchenChat.validate(ok))
        assertNotNull(KitchenChat.validate(ok.copy(name = " ")))
        assertNotNull(KitchenChat.validate(ok.copy(kcal = 0.0)))
        assertNotNull(KitchenChat.validate(ok.copy(kcal = 9000.0)))
        assertNotNull(KitchenChat.validate(ok.copy(kcal = Double.NaN)))
        assertNotNull(KitchenChat.validate(ok.copy(protein = -1.0)))
        assertNotNull(KitchenChat.validate(ok.copy(grams = 99999.0)))
    }

    @Test fun scaledPortionAndDiaryEntry() {
        val e = KitchenChat.Estimate("Pasta", grams = 350.0, kcal = 640.0, protein = 20.0, carbs = 100.0, fat = 14.0)
        val half = KitchenChat.scaled(e, 0.5)
        assertEquals(320.0, half.kcal, 0.01); assertEquals(175.0, half.grams, 0.01)
        val entry = KitchenChat.diaryEntry(half, "pranzo", 123456789L, "id1")!!
        assertEquals("pranzo", entry.meal); assertEquals(320.0, entry.kcal, 0.01); assertEquals(175.0, entry.grams, 0.01)
        assertNull(KitchenChat.diaryEntry(half, "merenda", 0L, "id1"))
        assertNull(KitchenChat.diaryEntry(e.copy(kcal = 0.0), "pranzo", 0L, "id1"))
        assertTrue(KitchenChat.summary(half).contains("320 kcal"))
    }

    @Test fun historyRoundTripTextOnly() {
        val msgs = listOf(
            KitchenChat.Msg("user", "Che piatto è?", thumb = "thumb_1.jpg"),
            KitchenChat.Msg("assistant", "Pasta.", estimate = KitchenChat.Estimate("Pasta", kcal = 640.0, uncertainty = "alta"),
                addedToDiary = true, provider = "Groq"),
        )
        val json = KitchenChat.historyJson(msgs)
        assertFalse(json.contains("base64"))
        val back = KitchenChat.parseHistory(json)
        assertEquals(2, back.size)
        assertEquals("thumb_1.jpg", back[0].thumb)
        assertEquals(640.0, back[1].estimate!!.kcal, 0.01)
        assertTrue(back[1].addedToDiary)
        assertEquals("Groq", back[1].provider)
        // cronologia rotta o con ruoli strani: si scarta, non si crasha
        assertTrue(KitchenChat.parseHistory("non json").isEmpty())
        assertTrue(KitchenChat.parseHistory("""[{"role":"system","text":"x"}]""").isEmpty())
        assertTrue(KitchenChat.parseHistory("""[{"role":"user","text":"x","thumb":"../segreto.jpg"}]""")[0].thumb == null)
        // limite messaggi
        val many = (1..100).map { KitchenChat.Msg("user", "m$it") }
        assertEquals(KitchenChat.MAX_MESSAGES, KitchenChat.sanitize(many).size)
    }

    @Test fun requestJsonImageOnlyOnLastUserMessage() {
        val history = listOf(
            KitchenChat.Msg("user", "prima foto", thumb = "thumb_1.jpg"),
            KitchenChat.Msg("assistant", "Pasta.", estimate = KitchenChat.Estimate("Pasta", kcal = 640.0)),
            KitchenChat.Msg("user", KitchenChat.photoPrompt("E questo?")),
        )
        val body = JSONObject(KitchenChat.requestJson("modello", "sistema", history, imageBase64 = "QUJD"))
        val arr = body.getJSONArray("messages")
        assertEquals("sistema", arr.getJSONObject(0).getString("content"))
        // la foto vecchia non si rimanda: solo testo
        assertTrue(arr.getJSONObject(1).getString("content").contains("[Foto allegata"))
        assertTrue(arr.getJSONObject(2).getString("content").contains("[Stima dalla foto: Pasta, 640 kcal"))
        val last = arr.getJSONObject(3).getJSONArray("content")
        assertEquals("text", last.getJSONObject(0).getString("type"))
        assertEquals("data:image/jpeg;base64,QUJD", last.getJSONObject(1).getJSONObject("image_url").getString("url"))
        // senza foto: tutto testo
        val textOnly = JSONObject(KitchenChat.requestJson("m", "s", listOf(KitchenChat.Msg("user", "ciao"))))
        assertEquals("ciao", textOnly.getJSONArray("messages").getJSONObject(1).getString("content"))
    }

    @Test fun visionCapableModels() {
        assertTrue(Coach.visionCapable("gemini-2.5-flash"))
        assertTrue(Coach.visionCapable("meta-llama/llama-4-scout-17b-16e-instruct"))
        assertFalse(Coach.visionCapable("llama-3.3-70b-versatile"))
        assertFalse(Coach.visionCapable("nvidia/llama-3.1-70b-instruct"))
        val groq = Coach.PROVIDERS.first { it.id == "groq" }
        assertEquals("meta-llama/llama-4-scout-17b-16e-instruct", Coach.visionModel(groq, groq.model))
    }
}
