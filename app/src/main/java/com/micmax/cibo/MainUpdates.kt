package com.micmax.cibo

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// ======================= Aggiornamenti dall'app (GitHub Releases) =======================

/** Sezione «AGGIORNAMENTI» delle impostazioni: controllo manuale e interruttore degli avvisi. */
internal fun MainActivity.addUpdateSettings(body: LinearLayout) {
    sectionLabel(body, "AGGIORNAMENTI")
    listRow(body, "⬆️", "Controlla aggiornamenti",
        "Versione installata: ${Updater.installedName(this)} (build ${Updater.installedCode(this)})") {
        checkForUpdate(manual = true)
    }
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = roundBg(col(R.color.card), 16, col(R.color.stroke)); setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        minimumHeight = dp(Design.TOUCH_MIN)
    }
    val texts = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
    }
    texts.addView(TextView(this).apply {
        text = "Avvisami delle nuove versioni"; textSize = Design.TEXT_TITLE
        setTextColor(col(R.color.text)); setTypeface(typeface, android.graphics.Typeface.BOLD)
    })
    texts.addView(TextView(this).apply {
        text = "Controllo automatico ogni 12 ore, con notifica se c'è una versione nuova"
        textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted))
    })
    row.addView(texts)
    row.addView(SwitchCompat(this).apply {
        isChecked = Updater.autoCheck(this@addUpdateSettings)
        contentDescription = "Avvisami delle nuove versioni"
        setOnCheckedChangeListener { _, on ->
            Updater.setAutoCheck(this@addUpdateSettings, on)
            if (on) ensureNotificationPermission()
            toast(if (on) "Avvisi di aggiornamento attivi" else "Avvisi di aggiornamento spenti")
        }
    })
    body.addView(row)
}

internal fun MainActivity.checkForUpdate(manual: Boolean) {
    if (manual) toast("Controllo aggiornamenti…")
    Thread {
        val res = runCatching { Updater.fetchLatest(this) }
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            val r = res.getOrNull()
            when {
                res.isFailure -> if (manual) MaterialAlertDialogBuilder(this).setTitle("Controllo non riuscito")
                    .setMessage("Non riesco a controllare gli aggiornamenti: verifica la connessione e riprova.")
                    .setPositiveButton("OK", null).show()
                r == null -> if (manual) MaterialAlertDialogBuilder(this).setTitle("Aggiornamenti")
                    .setMessage("Non ci sono ancora versioni pubblicate.").setPositiveButton("OK", null).show()
                !UpdateLogic.isNewer(r, Updater.installedCode(this)) -> if (manual) MaterialAlertDialogBuilder(this).setTitle("Sei aggiornato")
                    .setMessage("Hai già l'ultima versione (${Updater.installedName(this)}, build ${Updater.installedCode(this)}).")
                    .setPositiveButton("OK", null).show()
                else -> MaterialAlertDialogBuilder(this).setTitle("Nuova versione: ${r.name}")
                    .setMessage((r.notes.take(1200).ifBlank { "Miglioramenti e correzioni." }) +
                        (if (r.size > 0) "\n\nDimensione: %.1f MB".format(r.size / 1048576.0) else ""))
                    .setPositiveButton("Aggiorna") { _, _ -> downloadUpdate(r) }
                    .setNegativeButton("Più tardi", null).show()
            }
        }
    }.start()
}

internal fun MainActivity.downloadUpdate(r: UpdateLogic.Release) {
    if (!Updater.canInstall(this)) {
        MaterialAlertDialogBuilder(this).setTitle("Permesso necessario")
            .setMessage("Per installare l'aggiornamento Android chiede di consentire a Cibo e ricette di installare app. Attivalo nella pagina che si apre, poi torna qui e tocca di nuovo «Aggiorna».")
            .setPositiveButton("Apri impostazioni") { _, _ -> runCatching { startActivity(Updater.installPermissionIntent(this)) } }
            .setNegativeButton("Annulla", null).show()
        return
    }
    val bar = com.google.android.material.progressindicator.LinearProgressIndicator(this).apply { isIndeterminate = true; max = 100 }
    val label = TextView(this).apply { text = "Download in corso…"; setPadding(0, 0, 0, dp(8)) }
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(16), dp(24), 0)
        addView(label); addView(bar)
    }
    val dlg = MaterialAlertDialogBuilder(this).setTitle("Aggiornamento ${r.name}").setView(box).setCancelable(false).show()
    Thread {
        val res = runCatching {
            Updater.download(this, r) { p -> runOnUiThread { if (p >= 0) { bar.isIndeterminate = false; bar.setProgressCompat(p, true); label.text = "Download $p%" } } }
        }
        runOnUiThread {
            runCatching { dlg.dismiss() }
            if (isFinishing) return@runOnUiThread
            val apk = res.getOrNull()
            if (apk == null) {
                MaterialAlertDialogBuilder(this).setTitle("Download non riuscito")
                    .setMessage("Verifica la connessione e riprova.\n\n${res.exceptionOrNull()?.message ?: ""}".trim())
                    .setPositiveButton("OK", null).show()
                return@runOnUiThread
            }
            if (Updater.sameSignature(this, apk) == false) {
                MaterialAlertDialogBuilder(this).setTitle("Firma diversa")
                    .setMessage("Questa versione è firmata con una chiave diversa da quella installata: Android chiederà di disinstallare l'app, e i dati andrebbero persi.\n\nPrima fai «Esporta i miei dati» (Impostazioni → I miei dati), poi disinstalla e installa il file scaricato.")
                    .setPositiveButton("OK", null).show()
            } else {
                runCatching { Updater.install(this, apk) }
                    .onFailure { toast("Impossibile avviare l'installazione") }
            }
        }
    }.start()
}
