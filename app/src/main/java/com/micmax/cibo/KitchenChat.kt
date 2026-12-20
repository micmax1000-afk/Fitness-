package com.micmax.cibo

import org.json.JSONArray
import org.json.JSONObject

/**
 * Logica pura della chat «AI per la cucina» (1.13.0): prompt della foto, lettura della
 * stima, controlli sui valori, voce di diario e cronologia salvata.
 * Nessuna rete e nessuna grafica qui: si prova con i test unitari.
 *
 * La stima da foto è sempre dichiarata incerta: i numeri si possono correggere e
 * finiscono nel diario solo dopo la conferma esplicita dell'utente.
 */
object KitchenChat {

    /** Stima di un piatto da una foto. [uncertainty]: "bassa", "media", "alta" o "" se il modello non l'ha detta. */
    data class Estimate(
        val name: String,
        val ingredients: List<String> = emptyList(),
        val grams: Double = 0.0,
        val kcal: Double = 0.0,
        val protein: Double = 0.0,
        val carbs: Double = 0.0,
        val fat: Double = 0.0,
        val uncertainty: String = "",
        val note: String = "",
    )

    /**
     * Un messaggio della conversazione. [thumb] è solo il NOME di una miniatura piccola
     * nella cartella privata dell'app (mai l'immagine intera, mai in chiaro nelle
     * preferenze): la foto originale non resta salvata.
     */
    data class Msg(
        val role: String,
        val text: String,
        val thumb: String? = null,
        val estimate: Estimate? = null,
        val addedToDiary: Boolean = false,
        val provider: String? = null,
    )

    const val MAX_MESSAGES = 60
    const val MAX_TEXT = 4000
    val MEAL_KEYS = setOf("colazione", "pranzo", "cena", "spuntino")

    /** Domanda di partenza quando si allega una foto senza scrivere niente. */
    const val DEFAULT_PHOTO_QUESTION = "Che piatto è? Stima ingredienti, porzione e calorie."

    /**
     * La richiesta che accompagna la foto: testo libero per l'utente più, in fondo,
     * la stima in un formato che l'app sa leggere e far correggere.
     */
    fun photoPrompt(userText: String): String {
        val q = userText.trim().ifBlank { DEFAULT_PHOTO_QUESTION }
        return """
$q

Guarda la foto allegata. Rispondi in italiano, in modo semplice: di' cosa vedi, gli ingredienti probabili e quanto è incerta la stima (dalla foto non si pesano gli ingredienti: condimenti, olio e porzione reale possono cambiare molto le calorie). Non presentare mai i numeri come certi.
Alla fine aggiungi SOLO questo blocco, con la tua stima migliore per la porzione in foto:
```json
{"stima": {"nome": "breve nome del piatto", "ingredienti": ["ingrediente 1", "ingrediente 2"], "porzione_g": 350, "kcal": 450, "protein": 25, "carbs": 40, "fat": 15, "incertezza": "media", "nota": "perché la stima può sbagliare, in una frase"}}
```
"incertezza" deve essere "bassa", "media" o "alta". Se nella foto non riconosci cibo, metti "nome": "Non riconosciuto", "kcal": 0 e "incertezza": "alta".
""".trim()
    }

    /** Il testo da mostrare: la risposta senza il blocco della stima (la stima si mostra a parte, correggibile). */
    fun withoutEstimate(reply: String): String =
        reply.replace(Regex("""```(?:json)?\s*\{[\s\S]*?"stima"[\s\S]*?\}\s*```"""), "").trim()

    private fun num(o: JSONObject, vararg keys: String): Double {
        for (k in keys) {
            val v = o.optDouble(k, Double.NaN)
            if (v.isFinite()) return v
        }
        return 0.0
    }

    private fun strings(o: JSONObject, vararg keys: String): List<String> {
        for (k in keys) {
            val a = o.optJSONArray(k) ?: continue
            return (0 until a.length()).mapNotNull { a.optString(it).trim().takeIf { s -> s.isNotBlank() }?.take(80) }.take(12)
        }
        return emptyList()
    }

    private fun estimateFrom(o: JSONObject): Estimate? {
        val e = o.optJSONObject("stima") ?: o
        val name = e.optString("nome").ifBlank { e.optString("name") }.trim().take(120)
        if (name.isBlank()) return null
        val unc = e.optString("incertezza").ifBlank { e.optString("uncertainty") }.trim().lowercase()
        return Estimate(
            name = name,
            ingredients = strings(e, "ingredienti", "ingredients"),
            grams = num(e, "porzione_g", "grammi", "grams"),
            kcal = num(e, "kcal", "calorie", "calories"),
            protein = num(e, "protein", "proteine"),
            carbs = num(e, "carbs", "carboidrati"),
            fat = num(e, "fat", "grassi"),
            uncertainty = if (unc in setOf("bassa", "media", "alta")) unc else "",
            note = e.optString("nota").ifBlank { e.optString("note") }.trim().take(300),
        )
    }

    /** La stima dentro la risposta del modello (blocco ```json o oggetto nudo). null se non si legge. */
    fun parseEstimate(reply: String): Estimate? {
        val candidates = buildList {
            Regex("""```(?:json)?\s*(\{[\s\S]*?\})\s*```""").findAll(reply).forEach { add(it.groupValues[1]) }
            val start = reply.indexOf('{'); val end = reply.lastIndexOf('}')
            if (start >= 0 && end > start) add(reply.substring(start, end + 1))
        }
        for (c in candidates) {
            val o = runCatching { JSONObject(c) }.getOrNull() ?: continue
            if (!o.has("stima") && !o.has("kcal") && !o.has("calorie")) continue
            estimateFrom(o)?.let { return it }
        }
        return null
    }

    /**
     * Controllo dei valori prima del diario (stima del modello o correzione a mano):
     * null se va bene, altrimenti il motivo in parole semplici.
     */
    fun validate(e: Estimate): String? = when {
        e.name.isBlank() -> "Scrivi il nome del piatto."
        !e.kcal.isFinite() || e.kcal < 1 -> "Le calorie devono essere almeno 1: correggi la stima o scrivile a mano."
        e.kcal > 5000 -> "Calorie troppo alte per un pasto (massimo 5000): controlla il numero."
        listOf(e.protein, e.carbs, e.fat).any { !it.isFinite() || it < 0 || it > 600 } ->
            "Proteine, carboidrati e grassi devono stare tra 0 e 600 grammi."
        !e.grams.isFinite() || e.grams < 0 || e.grams > 5000 -> "La porzione deve stare tra 0 e 5000 grammi."
        else -> null
    }

    /** Porzione regolabile come nella foto del pasto esistente: ½, 1×, 1½, 2×. */
    fun scaled(e: Estimate, factor: Double): Estimate {
        val f = if (factor.isFinite()) factor.coerceIn(0.1, 4.0) else 1.0
        return e.copy(grams = e.grams * f, kcal = e.kcal * f, protein = e.protein * f, carbs = e.carbs * f, fat = e.fat * f)
    }

    /** La voce di diario dai valori confermati. null se i valori non passano [validate] o il pasto non esiste. */
    fun diaryEntry(e: Estimate, meal: String, time: Long, id: String): FoodEntry? {
        if (validate(e) != null || meal !in MEAL_KEYS || id.isBlank()) return null
        return FoodEntry(id, time, meal, e.name.trim().take(120), e.kcal, e.protein, e.carbs, e.fat, e.grams)
    }

    /** Riga di riepilogo della stima, per la scheda e per la conferma prima di salvare. */
    fun summary(e: Estimate): String = buildString {
        append(e.name)
        if (e.grams > 0) append(" · circa ${e.grams.toInt()} g")
        append("\n${e.kcal.toInt()} kcal · P ${e.protein.toInt()} g · C ${e.carbs.toInt()} g · G ${e.fat.toInt()} g")
        if (e.ingredients.isNotEmpty()) append("\nIngredienti probabili: " + e.ingredients.joinToString(", "))
    }

    /** Come dichiarare l'incertezza in schermata: mai numeri presentati come certi. */
    fun uncertaintyLabel(e: Estimate): String = when (e.uncertainty) {
        "bassa" -> "Incertezza bassa, ma resta una stima dalla foto, non una bilancia."
        "media" -> "Incertezza media: porzione, olio e condimenti possono cambiare le calorie."
        "alta" -> "Incertezza alta: dalla foto si capisce poco, controlla bene i valori."
        else -> "Il modello non ha dichiarato l'incertezza: trattala come alta e controlla i valori."
    }

    // ======================= cronologia salvata (solo testo) =======================

    private fun estimateJson(e: Estimate) = JSONObject().apply {
        put("nome", e.name); put("ingredienti", JSONArray(e.ingredients)); put("porzione_g", e.grams)
        put("kcal", e.kcal); put("protein", e.protein); put("carbs", e.carbs); put("fat", e.fat)
        put("incertezza", e.uncertainty); put("nota", e.note)
    }

    /** Solo testo, stima e nome della miniatura: mai immagini, mai chiavi. */
    fun historyJson(messages: List<Msg>): String = JSONArray().apply {
        sanitize(messages).forEach { m ->
            put(JSONObject().apply {
                put("role", m.role); put("text", m.text)
                m.thumb?.let { put("thumb", it) }
                m.estimate?.let { put("estimate", estimateJson(it)) }
                if (m.addedToDiary) put("added", true)
                m.provider?.let { put("provider", it) }
            })
        }
    }.toString()

    fun parseHistory(json: String?): List<Msg> {
        val arr = runCatching { JSONArray(json ?: "[]") }.getOrNull() ?: return emptyList()
        val out = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val role = o.optString("role").takeIf { it == "user" || it == "assistant" } ?: return@mapNotNull null
            val text = o.optString("text")
            val est = o.optJSONObject("estimate")?.let { estimateFrom(JSONObject().put("stima", it)) }
                ?.takeIf { validate(it) == null || it.kcal == 0.0 }
            Msg(
                role = role, text = text,
                thumb = o.optString("thumb").takeIf { it.matches(Regex("[A-Za-z0-9_.-]+")) && ".." !in it },
                estimate = est,
                addedToDiary = o.optBoolean("added", false),
                provider = o.optString("provider").takeIf { it.isNotBlank() }?.take(40),
            )
        }
        return sanitize(out)
    }

    /** Limiti sensati per la cronologia: ultimi messaggi, testi non enormi, niente ruoli strani. */
    fun sanitize(messages: List<Msg>): List<Msg> = messages
        .filter { it.role in setOf("user", "assistant") && (it.text.isNotBlank() || it.thumb != null) }
        .map { it.copy(text = it.text.take(MAX_TEXT)) }
        .takeLast(MAX_MESSAGES)

    // ======================= richiesta al servizio =======================

    /**
     * Corpo della richiesta (dialetto chat completions, come il resto dell'app).
     * La foto va solo nell'ultimo messaggio dell'utente e solo se [imageBase64] c'è:
     * le foto dei messaggi precedenti non si rimandano (resta il testo e la stima).
     */
    fun requestJson(model: String, system: String, history: List<Msg>, imageBase64: String? = null, maxTokens: Int = 1200): String {
        val msgs = sanitize(history).takeLast(12)
        val lastUser = msgs.indexOfLast { it.role == "user" }
        return JSONObject().apply {
            put("model", model); put("temperature", 0.6); put("max_tokens", maxTokens)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", system))
                msgs.forEachIndexed { i, m ->
                    var text = m.text
                    if (m.thumb != null && i != lastUser) text = "[Foto allegata in quel messaggio] $text"
                    m.estimate?.let { text += "\n[Stima dalla foto: ${it.name}, ${it.kcal.toInt()} kcal, incertezza ${it.uncertainty.ifBlank { "non dichiarata" }}]" }
                    if (imageBase64 != null && i == lastUser) {
                        put(JSONObject().put("role", "user").put("content", JSONArray().apply {
                            put(JSONObject().put("type", "text").put("text", text))
                            put(JSONObject().put("type", "image_url")
                                .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$imageBase64")))
                        }))
                    } else {
                        put(JSONObject().put("role", m.role).put("content", text))
                    }
                }
            })
        }.toString()
    }
}
