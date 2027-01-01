package com.micmax.cibo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64

/**
 * Fotogrammi 3D degli esercizi (3 per esercizio: partenza, metà, massima escursione).
 * Nel repository stanno come testo base64 in assets/esercizi3d/<id>-<n>.b64, perché il
 * canale di scrittura su GitHub accetta solo file di testo; nell'APK gli asset .b64
 * vengono compressi, quindi il peso resta quasi quello delle WebP originali.
 * Se un fotogramma manca o non si decodifica, si torna all'omino disegnato in codice.
 */
object Exercise3d {
    private val cache = HashMap<String, List<Bitmap>?>()
    private val safeId = Regex("[a-z0-9-]+")

    fun frames(context: Context, id: String): List<Bitmap>? {
        if (!safeId.matches(id)) return null
        synchronized(cache) {
            if (cache.containsKey(id)) return cache[id]
            val loaded = runCatching {
                (1..3).map { n ->
                    val text = context.assets.open("esercizi3d/$id-$n.b64").bufferedReader().use { it.readText() }
                    val bytes = Base64.decode(text, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("fotogramma non valido")
                }
            }.getOrNull()
            cache[id] = loaded
            return loaded
        }
    }
}
