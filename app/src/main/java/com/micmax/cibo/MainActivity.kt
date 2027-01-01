package com.micmax.cibo

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors

/** Una schermata dell'app: la vista, cosa fare quando si chiude e come ridisegnarla quando ci si torna. */
class Scr(val view: View) {
    var onClose: (() -> Unit)? = null
    var refresh: (() -> Unit)? = null
    /** Il tasto indietro prima chiede a questa funzione (true = ci ha pensato lei). */
    var back: (() -> Boolean)? = null
}

class MainActivity : AppCompatActivity() {
    val io = Executors.newSingleThreadExecutor()
    private lateinit var host: FrameLayout
    private val stack = ArrayList<Scr>()

    fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    private var undoView: View? = null

    /**
     * Barra in basso con «Annulla» dopo un'eliminazione (1.10.0): resta 7 secondi.
     * Sta sopra la schermata corrente, così si vede anche cambiando pagina.
     */
    fun undoBar(message: String, onUndo: () -> Unit) {
        undoView?.let { host.removeView(it) }
        lateinit var bar: LinearLayout
        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = roundBg(col(R.color.text), Design.RADIUS_CARD)
            setPadding(dp(16), dp(6), dp(6), dp(6))
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(16)) }
            addView(TextView(this@MainActivity).apply {
                text = message; textSize = Design.TEXT_BODY; setTextColor(col(R.color.bg)); maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(this@MainActivity).apply {
                text = "Annulla"; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER
                setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.on_inverse_accent))
                setPadding(dp(14), dp(10), dp(14), dp(10)); minimumHeight = dp(Design.TOUCH_MIN)
                contentDescription = "Annulla: $message"
                pressable(Design.RADIUS_PILL)
                setOnClickListener { host.removeView(bar); if (undoView === bar) undoView = null; onUndo(); toast("Ripristinato") }
            })
        }
        undoView = bar
        host.addView(bar)
        bar.postDelayed({ if (undoView === bar) { host.removeView(bar); undoView = null } }, 7000)
    }

    /** Errore con il testo intero e una via d'uscita (1.10.0): mai più errori troncati in un toast. */
    fun errorDialog(title: String, message: String?, retry: (() -> Unit)? = null) {
        val b = MaterialAlertDialogBuilder(this).setIcon(dialogIcon("⚠️")).setTitle(title)
            .setMessage(message?.takeIf { it.isNotBlank() } ?: "Qualcosa non ha funzionato. Controlla la connessione e riprova.")
        if (retry != null) b.setPositiveButton("Riprova") { _, _ -> retry() }.setNegativeButton("Chiudi", null)
        else b.setPositiveButton("Ok", null)
        b.show()
    }

    // ---------- Health Connect ----------
    val hcPermission = registerForActivityResult(androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()) { _ -> syncHealthConnect(true) { refreshTop() } }

    // ---------- notifiche ----------
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    /** Da Android 13 le notifiche vanno permesse: serve per i promemoria. */
    fun ensureNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            runCatching { notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    }

    // ---------- file ----------
    private var fileCb: ((Uri) -> Unit)? = null
    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) fileCb?.invoke(u) }
    fun pickFile(cb: (Uri) -> Unit) { fileCb = cb; runCatching { openFile.launch(arrayOf("application/json", "text/plain", "*/*")) }.onFailure { toast("Non riesco ad aprire i file") } }

    // ---------- fotocamera per AI pasto ----------
    private var photoCb: ((File) -> Unit)? = null
    private var photoFile: File? = null
    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) photoFile?.let { photoCb?.invoke(it) } else toast("Foto non scattata")
    }
    // ---------- galleria per la chat di cucina ----------
    private var galleryCb: ((File) -> Unit)? = null
    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { u ->
        val cb = galleryCb; galleryCb = null
        if (u == null || cb == null) return@registerForActivityResult
        val dir = File(cacheDir, "photos").apply { mkdirs() }
        val f = File(dir, "kitchen_${System.currentTimeMillis()}.jpg")
        val ok = runCatching {
            contentResolver.openInputStream(u)?.use { input -> f.outputStream().use { input.copyTo(it) } } ?: error("vuota")
            f.length() > 0
        }.getOrDefault(false)
        if (ok) cb(f) else toast("Non riesco a leggere questa foto")
    }
    /** «Allega una foto» dalla galleria: nessun permesso da chiedere, sceglie l'utente. */
    fun pickKitchenPhoto(cb: (File) -> Unit) {
        galleryCb = cb
        runCatching { pickImage.launch("image/*") }.onFailure { galleryCb = null; toast("Non riesco ad aprire la galleria") }
    }

    fun takeMealPhoto(cb: (File) -> Unit) {
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.CAMERA), 42)
            toast("Permesso fotocamera necessario per scansionare il pasto")
            return
        }
        photoCb = cb
        val dir = File(cacheDir, "photos").apply { mkdirs() }
        photoFile = File(dir, "meal_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.files", photoFile!!)
        takePicture.launch(uri)
    }

    fun shareFile(name: String, mime: String, text: String, chooserTitle: String, pkg: String? = null) {
        runCatching {
            val dir = File(cacheDir, "share").apply { mkdirs() }
            val f = File(dir, name).apply { writeText(text) }
            val u = FileProvider.getUriForFile(this, "$packageName.files", f)
            val i = Intent(Intent.ACTION_SEND).apply { type = mime; putExtra(Intent.EXTRA_STREAM, u); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            if (pkg != null) startActivity(i.setPackage(pkg)) else startActivity(Intent.createChooser(i, chooserTitle))
        }.onFailure { toast("Non riesco a condividere") }
    }

    fun shareText(text: String, pkg: String? = null) {
        val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
        runCatching { if (pkg != null) startActivity(i.setPackage(pkg)) else startActivity(Intent.createChooser(i, "Condividi")) }
            .onFailure { toast(if (pkg != null) "Web Launcher non è installato su questo telefono" else "Non riesco a condividere") }
    }

    // ---------- schermate ----------
    fun push(s: Scr) {
        stack += s
        host.removeAllViews(); host.addView(s.view, FrameLayout.LayoutParams(-1, -1))
        undoView?.let { host.addView(it) }   // la barra «Annulla» resta visibile anche cambiando pagina
    }

    fun pop() {
        if (stack.size <= 1) return
        stack.removeLast().onClose?.invoke()
        keepChosenTheme()
        host.removeAllViews(); host.addView(stack.last().view, FrameLayout.LayoutParams(-1, -1))
        undoView?.let { host.addView(it) }
        stack.last().refresh?.invoke()
    }

    fun refreshTop() { stack.lastOrNull()?.refresh?.invoke() }

    fun header(title: String, action: String?, onAction: (() -> Unit)?, back: Boolean = true, onBack: (() -> Unit)? = null, actionDesc: String? = null): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(8), dp(12), dp(8))
        if (back) addView(TextView(this@MainActivity).apply {
            text = "‹"; textSize = Design.TEXT_HERO; gravity = Gravity.CENTER; setTextColor(col(R.color.text)); contentDescription = "Indietro"
            pressable(Design.RADIUS_PILL); setOnClickListener { (onBack ?: { pop() })() }
        }, LinearLayout.LayoutParams(dp(Design.TOUCH_MIN), dp(Design.TOUCH_MIN)))
        // titoli lunghi: più piccoli e su due righe, invece di tagliarli
        addView(TextView(this@MainActivity).apply {
            text = title; textSize = if (title.length > 22) Design.TEXT_TITLE else Design.TEXT_HEADING; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 0.95f)
            if (!back) setPadding(dp(12), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (action != null && Icons.has(action)) addView(iconBox(action, Design.TOUCH_MIN).apply {
            background = roundBg(col(R.color.card), Design.RADIUS_PILL, col(R.color.stroke))
            contentDescription = actionDesc ?: if (Icons.key(action) == "⚙") "Impostazioni" else action
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            pressable(Design.RADIUS_PILL); setOnClickListener { onAction?.invoke() }
        })
        else if (action != null) addView(TextView(this@MainActivity).apply {
            text = action; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.onprimary)); setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = primaryBg(Design.RADIUS_PILL); setPadding(dp(16), dp(8), dp(16), dp(8))
            minimumHeight = dp(Design.TOUCH_MIN); contentDescription = actionDesc ?: action
            pressable(Design.RADIUS_PILL); setOnClickListener { onAction?.invoke() }
        })
    }

    /** Una pagina con titolo e freccia indietro. [build] riempie il contenuto; [Scr.refresh] ridisegna quando ci si torna. */
    fun openScreen(title: String, action: String? = null, onAction: (() -> Unit)? = null, actionDesc: String? = null, build: (body: LinearLayout, scr: Scr) -> Unit): Scr {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        val scr = Scr(root)
        // la freccia indietro chiede prima alla schermata (conferme di uscita/interruzione), come il tasto sistema
        root.addView(header(title, action, onAction, onBack = { if (scr.back?.invoke() != true) pop() }, actionDesc = actionDesc))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(Design.PAD_SCREEN), dp(4), dp(Design.PAD_SCREEN), dp(24)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        build(body, scr)
        push(scr)
        return scr
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppCompatDelegate.setDefaultNightMode(themeMode())
        super.onCreate(savedInstanceState)
        CustomMoves.load(this)   // gli esercizi creati con l'AI entrano nel catalogo
        host = FrameLayout(this).apply { setBackgroundColor(col(R.color.bg)) }
        setContentView(host)
        push(buildHome())
        Updater.schedule(this)   // controllo aggiornamenti ogni 12 ore (se l'interruttore è attivo)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (stack.lastOrNull()?.back?.invoke() == true) return
                if (stack.size > 1) pop() else finish()
            }
        })
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) { super.onNewIntent(intent); handleIntent(intent) }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }

    /** Tema: 0 come il telefono, 1 chiaro, 2 scuro. */
    fun themeChoice() = getSharedPreferences("cibo", MODE_PRIVATE).getInt("theme", 0)
    private fun themeMode() = when (themeChoice()) { 1 -> AppCompatDelegate.MODE_NIGHT_NO; 2 -> AppCompatDelegate.MODE_NIGHT_YES; else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM }
    fun setThemeChoice(v: Int) {
        getSharedPreferences("cibo", MODE_PRIVATE).edit().putInt("theme", v).apply()
        AppCompatDelegate.setDefaultNightMode(themeMode())
        recreate()
    }

    /**
     * Android, la prima volta che apre una pagina web (WebView), rimette nelle risorse dell'app il tema del telefono:
     * con «Chiaro» su un telefono scuro i colori diventavano metà chiari e metà scuri. Qui si rimette il tema scelto.
     */
    fun keepChosenTheme() {
        val want = when (themeChoice()) { 1 -> android.content.res.Configuration.UI_MODE_NIGHT_NO; 2 -> android.content.res.Configuration.UI_MODE_NIGHT_YES; else -> return }
        val mask = android.content.res.Configuration.UI_MODE_NIGHT_MASK
        val cfg = android.content.res.Configuration(resources.configuration)
        if (cfg.uiMode and mask == want) return
        cfg.uiMode = (cfg.uiMode and mask.inv()) or want
        @Suppress("DEPRECATION") resources.updateConfiguration(cfg, resources.displayMetrics)
    }

    override fun onResume() { super.onResume(); keepChosenTheme() }

    var tts: android.speech.tts.TextToSpeech? = null
    fun speak(text: String) {
        if (tts == null) { tts = android.speech.tts.TextToSpeech(this) { st -> if (st == android.speech.tts.TextToSpeech.SUCCESS) { tts?.language = Locale.ITALIAN; tts?.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "step") } }; return }
        tts?.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "step")
    }
    fun stopSpeaking() { tts?.stop() }

    // ---------- home: tre aree con la barra in basso (Cibo, Fitness, Salute) ----------
    // 1.9.0: le tre home parlano lo stesso linguaggio (header con icona e sottotitolo, sezioni,
    // scheda riepilogo con anelli, schede a 2 colonne con sottotitolo e freccia, riga AI viola).
    private var homeTab = 0

    /** Solo per le prove automatiche (Selftest): mostra una delle tre home. */
    fun showHomeTab(tab: Int) { homeTab = tab; refreshTop() }

    private fun buildHome(): Scr {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        val scr = Scr(root)
        val headerBox = FrameLayout(this)
        root.addView(headerBox)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(Design.PAD_SCREEN), dp(4), dp(Design.PAD_SCREEN), dp(24)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(col(R.color.card)); setPadding(0, dp(4), 0, dp(4)) }
        root.addView(View(this).apply { setBackgroundColor(col(R.color.stroke)) }, LinearLayout.LayoutParams(-1, dp(1)))
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
        val tabs = listOf(Triple("🍽", "Cibo", 0), Triple("🏃", "Fitness", 1), Triple("💓", "Salute", 2))

        fun homeHeader(icon: String, title: String, sub: String): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(12), dp(6))
            addView(plainIcon(icon, 54, Icons.tint(icon) ?: col(R.color.primary)))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0)
                addView(TextView(this@MainActivity).apply {
                    text = title; textSize = Design.TEXT_HERO; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
                })
                addView(TextView(this@MainActivity).apply {
                    text = sub; textSize = Design.TEXT_BODY
                    setTypeface(typeface, android.graphics.Typeface.ITALIC); setTextColor(col(R.color.muted))
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(iconBox("⚙️", Design.TOUCH_MIN).apply {
                background = roundBg(col(R.color.card), Design.RADIUS_PILL, col(R.color.stroke))
                contentDescription = "Impostazioni"; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                pressable(Design.RADIUS_PILL); setOnClickListener { openSettings() }
            })
        }

        /** Scheda riepilogo con pillola blu «IL TUO RIEPILOGO» e chip «Oggi»: uguale nelle tre aree. */
        fun summaryCard(): LinearLayout {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke))
                setPadding(dp(12), dp(12), dp(12), dp(14))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            }
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = "IL TUO RIEPILOGO"; textSize = Design.TEXT_CAPTION; letterSpacing = 0.04f
                    setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.onprimary))
                    background = primaryBg(Design.RADIUS_PILL)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                })
                addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = roundBg(col(R.color.track), Design.RADIUS_PILL); setPadding(dp(10), dp(5), dp(12), dp(5))
                    addView(plainIcon("📅", 18, col(R.color.muted)))
                    addView(TextView(this@MainActivity).apply {
                        text = "Oggi"; textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted)); setPadding(dp(5), 0, 0, 0)
                    })
                })
            })
            return card
        }

        fun summaryRing(icon: String, value: String, label: String, goal: String, progress: Double, color: Int, onClick: () -> Unit) =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                contentDescription = "$label: $value. Obiettivo: $goal"
                minimumHeight = dp(Design.TOUCH_MIN)
                setPadding(dp(2), dp(10), dp(2), 0)
                pressable(); setOnClickListener { onClick() }
                val frame = FrameLayout(this@MainActivity)
                frame.addView(RingView(this@MainActivity).apply {
                    this.progress = progress; this.color = color; thicknessDp = 8f
                }, FrameLayout.LayoutParams(-1, -1))
                frame.addView(plainIcon(icon, 32, color).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER)
                })
                addView(frame, LinearLayout.LayoutParams(dp(78), dp(78)))
                addView(TextView(this@MainActivity).apply {
                    text = value; textSize = if (value.length > 6) Design.TEXT_TITLE else Design.TEXT_HEADING; gravity = Gravity.CENTER
                    setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
                    setPadding(0, dp(6), 0, 0)
                })
                addView(TextView(this@MainActivity).apply {
                    text = label; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER; setTextColor(col(R.color.text))
                })
                addView(TextView(this@MainActivity).apply {
                    text = "Obiettivo: $goal"; textSize = Design.TEXT_CAPTION; gravity = Gravity.CENTER; setTextColor(col(R.color.text))
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    background = roundBg((color and 0x00FFFFFF) or 0x24000000, Design.RADIUS_PILL)
                    setPadding(dp(7), dp(4), dp(7), dp(4))
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) }
                })
            }

        fun ringsRow(rings: List<View>): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            rings.forEachIndexed { i, r ->
                if (i > 0) addView(View(this@MainActivity).apply { setBackgroundColor(col(R.color.stroke)) },
                    LinearLayout.LayoutParams(dp(1), dp(120)).apply { topMargin = dp(28) })
                addView(r, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }

        data class HomeAction(val icon: String, val title: String, val sub: String, val color: Int, val go: () -> Unit)

        /** Schede a 2 colonne con icona, titolo, sottotitolo e freccia: uguali nelle tre aree. */
        fun actionCards(actions: List<HomeAction>) {
            val grid = android.widget.GridLayout(this).apply { columnCount = 2 }
            actions.forEach { a ->
                grid.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke))
                    setPadding(dp(10), dp(12), dp(6), dp(12)); minimumHeight = dp(72)
                    contentDescription = "${a.title}. ${a.sub}"
                    pressable(); setOnClickListener { a.go() }
                    addView(plainIcon(a.icon, 34, a.color))
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0)
                        addView(TextView(this@MainActivity).apply {
                            text = a.title; textSize = Design.TEXT_BODY; maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
                        })
                        addView(TextView(this@MainActivity).apply {
                            text = a.sub; textSize = Design.TEXT_CAPTION; maxLines = 3
                            ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(col(R.color.muted))
                        })
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(TextView(this@MainActivity).apply {
                        text = "›"; textSize = Design.TEXT_HEADING; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(dp(16), -2))
                }, android.widget.GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(5), dp(4), dp(5))
                })
            }
            body.addView(grid)
        }

        /**
         * Riga AI viola (1.13.0): «AI per la cucina» apre sempre la chat di cucina,
         * anche senza chiave (dentro la chat c'è l'invito ad attivarla e il pulsante
         * per le impostazioni AI, che restano raggiungibili anche dall'ingranaggio).
         */
        fun aiCard(title: String, subOn: String, subOff: String, onClick: () -> Unit) {
            val on = AiKeys.ready(this).isNotEmpty()
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = roundBg(col(R.color.ai_bg), Design.RADIUS_CARD)
                setPadding(dp(12), dp(12), dp(8), dp(12)); minimumHeight = dp(72)
                contentDescription = "$title. " + if (on) subOn else subOff
                pressable(); setOnClickListener { onClick() }
                addView(FrameLayout(this@MainActivity).apply {
                    background = roundBg(col(R.color.card), Design.RADIUS_PILL)
                    layoutParams = LinearLayout.LayoutParams(dp(Design.TOUCH_MIN), dp(Design.TOUCH_MIN))
                    addView(plainIcon("🤖", 30, col(R.color.ai)).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER)
                    })
                })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
                    addView(TextView(this@MainActivity).apply {
                        text = title; textSize = Design.TEXT_TITLE
                        setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = if (on) subOn else subOff
                        textSize = Design.TEXT_CAPTION; setTextColor(col(R.color.muted))
                    })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(this@MainActivity).apply {
                    text = "›"; textSize = Design.TEXT_HEADING; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(20), -2))
            })
        }

        fun renderFood() {
            val key = Food.dayKey(System.currentTimeMillis())
            val tot = Food.totals(Food.day(Food.load(this), key))
            val target = Food.targets(this)
            val ml = Food.waterMl(this); val goal = Food.waterGoal(this)
            val c = summaryCard()
            val kcalColor = when {
                target == null -> col(R.color.primary)
                tot.kcal > target.kcal * 1.1 -> col(R.color.danger)
                tot.kcal > target.kcal * 0.9 -> col(R.color.warning)
                else -> col(R.color.primary)
            }
            c.addView(ringsRow(listOf(
                summaryRing("🍽", "${tot.kcal.toInt()}", "Calorie",
                    target?.let { "${it.kcal} kcal" } ?: "da impostare",
                    target?.let { tot.kcal / it.kcal } ?: 0.0, kcalColor) { openDiary() },
                summaryRing("💧", if (ml >= 1000) String.format(Locale.ITALIAN, "%.1f l", ml / 1000.0) else "$ml ml", "Acqua",
                    "${String.format(Locale.ITALIAN, "%.1f", goal / 1000.0)} l",
                    ml.toDouble() / goal, col(R.color.info)) { openWater() }
            )))
            val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btns.addView(TextView(this).apply {
                text = "Acqua +${Food.glass(this@MainActivity)} ml"; textSize = Design.TEXT_BODY; gravity = Gravity.CENTER
                setTextColor(col(R.color.primary_text)); setTypeface(typeface, android.graphics.Typeface.BOLD)
                background = roundBg(col(R.color.card), Design.RADIUS_CARD, col(R.color.stroke))
                setPadding(dp(10), dp(10), dp(10), dp(10)); minimumHeight = dp(Design.TOUCH_MIN)
                contentDescription = "Aggiungi un bicchiere d'acqua: ${Food.glass(this@MainActivity)} ml"
                pressable(); setOnClickListener { Food.addWater(this@MainActivity, Food.glass(this@MainActivity)); refreshTop() }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(12), dp(3), 0) })
            btns.addView(TextView(this).apply {
                text = "+ Pasto"; textSize = Design.TEXT_TITLE; gravity = Gravity.CENTER
                setTextColor(col(R.color.onprimary)); setTypeface(typeface, android.graphics.Typeface.BOLD)
                background = primaryBg()
                setPadding(dp(10), dp(10), dp(10), dp(10)); minimumHeight = dp(Design.TOUCH_MIN)
                contentDescription = "Aggiungi un pasto"
                pressable(); setOnClickListener { addMealMenu() }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(12), dp(3), 0) })
            c.addView(btns)
            body.addView(c)
            // menu di oggi
            val menu = Plan.menu(this); val recipes = Recipes.load(this)
            val today = Plan.MENU_MEALS.mapNotNull { (mk, ml2) -> menu[Plan.menuKey(Plan.todayIndex(), mk)]?.let { id -> recipes.firstOrNull { it.id == id }?.let { ml2 to it } } }
            if (today.isNotEmpty()) {
                sectionLabel(body, "OGGI IN TAVOLA")
                today.forEach { (mm, r) -> listRow(body, "🍳", r.title, mm + (r.time.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")) { showRecipe(r) } }
            }
            sectionLabel(body, "CIBO")
            actionCards(listOf(
                HomeAction("📒", "Diario", "Pasti e calorie di oggi", col(R.color.primary)) { openDiary() },
                HomeAction("💧", "Acqua", "Bicchieri e obiettivo", col(R.color.info)) { openWater() },
                HomeAction("🍳", "Ricette", "Le tue ricette", col(R.color.warning)) { openRecipes() },
                HomeAction("📅", "Menu", "Pranzo e cena della settimana", col(R.color.primary)) { openMenu() },
                HomeAction("🛒", "Spesa", "Lista da spuntare", col(R.color.info)) { openShopping() },
                HomeAction("🥗", "Prodotti sani", "Cerca · punteggio 0-100", col(R.color.success)) { openHealthy() },
                HomeAction("🧮", "Fabbisogno", "Calorie per il tuo obiettivo", col(R.color.ai)) { openCalculator() }
            ))
            sectionLabel(body, "AI PER LA CUCINA")
            aiCard("AI per la cucina", "Chat, foto del pasto e ricette", "Chat, foto del pasto e ricette · attiva con la tua chiave gratuita") { openKitchenChat() }
            if (Food.load(this).isEmpty() && recipes.isEmpty() && Health.load(this).isEmpty()) {
                hintLabel(body, "Hai già dati in Web Launcher (diario, ricette, peso, farmaci, allenamenti)? In Impostazioni → «Importa da Web Launcher» li porti qui.")
            }
        }

        fun renderFitness() {
            val snap = Hc.cached(this)
            val steps = Hc.today(snap)?.steps ?: 0L
            val stepGoal = Food.stepsGoal(this)
            val n = Fitness.weekCount(Fitness.allTimes(this))
            val wgoal = Fitness.weeklyGoal(this).coerceAtLeast(1)
            // Notte scorsa vera: orologio o manuale, solo oggi/ieri (SleepCalc).
            // Una notte vecchia non resta in home per sempre e il manuale conta subito.
            val sleepMin: Long? = SleepCalc.lastNightHours(snap?.days.orEmpty(), Health.load(this))
                ?.let { (it * 60).toLong() }

            val summary = summaryCard()
            summary.addView(ringsRow(listOf(
                summaryRing("🚶", if (steps > 0) String.format(Locale.ITALIAN, "%,d", steps) else "—", "Passi",
                    String.format(Locale.ITALIAN, "%,d", stepGoal),
                    if (stepGoal > 0) steps.toDouble() / stepGoal else 0.0, col(R.color.primary)) { openSteps() },
                summaryRing("🏋️", "$n", "Allenamenti", "$wgoal",
                    n.toDouble() / wgoal, col(R.color.warning)) { openTrain() },
                summaryRing("🌙", sleepMin?.let { Hc.duration(it) } ?: "—", "Sonno", Food.sleepGoalLabel(Food.sleepGoalMin(this)),
                    (sleepMin ?: 0L).toDouble() / Food.sleepGoalMin(this), col(R.color.ai)) { openSleep() }
            )))
            body.addView(summary)

            // 1.12.0: home essenziale, in ordine di importanza. Riepilogo vero qui sopra,
            // poi l'azione principale, poi solo quattro accessi. Coach, Passi, Sonno,
            // Coach AI e «Tutto l'allenamento» restano raggiungibili: anelli del riepilogo
            // (Passi/Allenamenti/Sonno), scelta di «Inizia allenamento», Progressi e hub.
            val today = coachToday()
            body.addView(TextView(this).apply {
                text = "▶  INIZIA ALLENAMENTO"; textSize = Design.TEXT_HEADING; gravity = Gravity.CENTER
                letterSpacing = 0.02f
                setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.onprimary))
                background = primaryBg()
                setPadding(dp(Design.SPACE_M), dp(Design.SPACE_L), dp(Design.SPACE_M), dp(Design.SPACE_L))
                minimumHeight = dp(Design.BUTTON_H_BIG)
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Design.SPACE_L) }
                contentDescription = "Inizia allenamento. " + today.label
                pressable(); setOnClickListener { startWorkout() }
            })
            hintLabel(body, today.label)

            actionCards(listOf(
                HomeAction("📋", "Le mie schede", "I tuoi programmi", col(R.color.primary)) { openPlans() },
                HomeAction("🏋️", "Esercizi", "Scopri gli esercizi", col(R.color.warning)) { openMoves() },
                HomeAction("⏱", "Tabata", "Allenamenti veloci", col(R.color.danger)) { openTabata() },
                HomeAction("📈", "Progressi", "Peso, passi, sonno e allenamenti", col(R.color.success)) { openProgress() }
            ))
        }

        fun renderHealth() {
            val meds = Meds.load(this).filter { it.times.isNotEmpty() }
            if (meds.isNotEmpty()) {
                sectionLabel(body, "FARMACI DI OGGI")
                meds.forEach { m ->
                    val taken = Meds.takenToday(this, m.id)
                    listRow(body, if (Meds.isLow(m)) "⚠️" else "💊", m.name + if (m.dose.isNotBlank()) " · ${m.dose}" else "",
                        "oggi $taken/${m.times.size} · prossima ${Meds.nextDose(m)}" + if (Meds.isLow(m)) " · scorta quasi finita" else "") {
                        MaterialAlertDialogBuilder(this).setIcon(dialogIcon("💊")).setTitle(m.name)
                            .setItems(arrayOf("Ho preso la dose", "Apri i farmaci")) { _, w -> if (w == 0) { Meds.markTaken(this, m.id); refreshTop() } else openMeds() }.show()
                    }
                }
            }
            sectionLabel(body, "SALUTE")
            actionCards(listOf(
                HomeAction("⚖️", "Peso e misure", "Peso, pressione e altro", col(R.color.primary)) { openBody() },
                HomeAction("💊", "Farmaci", "Dosi e promemoria", col(R.color.warning)) { openMeds() },
                HomeAction("🩺", "Visite", "Prossime visite e promemoria", col(R.color.info)) { openVisits() },
                HomeAction("🆘", "Emergenza", "Scheda per le emergenze", col(R.color.danger)) { openEmergency() },
                HomeAction("📄", "Referto", "PDF da dare al medico", col(R.color.primary)) { openReport() },
                HomeAction("📈", "Progressi", "Peso, passi, sonno e allenamenti insieme", col(R.color.success)) { openProgress() }
            ))
        }

        fun render() {
            body.removeAllViews()
            headerBox.removeAllViews()
            headerBox.addView(when (homeTab) {
                0 -> homeHeader("🍽", "Cibo", "Diario, ricette e menu")
                1 -> homeHeader("🏃", "Fitness", "Piccoli passi, grandi risultati")
                else -> homeHeader("💓", "Salute", "Farmaci, visite e misure")
            })
            when (homeTab) { 0 -> renderFood(); 1 -> renderFitness(); else -> renderHealth() }
            bar.removeAllViews()
            tabs.forEach { (icon, label, idx) ->
                val on = idx == homeTab
                val tint = if (on) col(R.color.primary_text) else col(R.color.muted)
                bar.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(4), dp(6), dp(4), dp(5)); minimumHeight = dp(Design.TOUCH_MIN)
                    contentDescription = label; isSelected = on
                    pressable(); setOnClickListener { if (homeTab != idx) { homeTab = idx; render() } }
                    addView(plainIcon(icon, 27, tint))
                    addView(TextView(this@MainActivity).apply {
                        text = label; textSize = Design.TEXT_CAPTION; gravity = Gravity.CENTER; setTextColor(tint)
                        if (on) setTypeface(typeface, android.graphics.Typeface.BOLD)
                    })
                    addView(View(this@MainActivity).apply {
                        background = if (on) roundBg(col(R.color.primary), 2) else null
                        layoutParams = LinearLayout.LayoutParams(dp(56), dp(3)).apply { topMargin = dp(4) }
                    })
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
        scr.refresh = { render() }
        // dalla Fitness o dalla Salute, «indietro» riporta prima su Cibo
        scr.back = { if (homeTab != 0) { homeTab = 0; render(); true } else false }
        render()
        syncHealthConnect { if (stack.lastOrNull() === scr) render() }
        return scr
    }

    fun addMealMenu() {
        MaterialAlertDialogBuilder(this).setIcon(dialogIcon("🍽")).setTitle("Aggiungi al diario")
            .setItems(arrayOf("Foto del pasto con AI", "Scansiona un prodotto", "A mano", "Mangiati di recente")) { _, w ->
                when (w) {
                    0 -> scanMealWithAI()
                    1 -> scanFoodBarcode()
                    2 -> addFoodDialog(null)
                    else -> {
                        val r = Food.recents(Food.load(this), 12)
                        if (r.isEmpty()) toast("Ancora niente di recente")
                        else MaterialAlertDialogBuilder(this).setTitle("Mangiati di recente").setItems(r.map { "${it.name} · ${it.kcal.toInt()} kcal" }.toTypedArray()) { _, i ->
                            Food.add(this, r[i].copy(id = java.util.UUID.randomUUID().toString(), time = System.currentTimeMillis(), meal = Food.mealNow()))
                            refreshTop(); toast("Pasto aggiunto: ${r[i].name} · ${r[i].kcal.toInt()} kcal")
                        }.show()
                    }
                }
            }.show()
    }

    // ---------- impostazioni ----------
    // 1.11.0: riordinate per area, con tutti gli obiettivi in un posto solo.
    // Gli obiettivi restano modificabili anche nelle loro schermate (Passi, Acqua,
    // Tutto l'allenamento, Fabbisogno): qui si scrivono le stesse chiavi di sempre.
    fun openSettings() {
        openScreen("Impostazioni") { body, scr ->
            fun render() {
                body.removeAllViews()
                sectionLabel(body, "ASPETTO")
                listRow(body, "🎨", "Tema", listOf("Come il telefono", "Chiaro", "Scuro")[themeChoice()]) {
                    MaterialAlertDialogBuilder(this).setTitle("Tema").setSingleChoiceItems(arrayOf("Come il telefono", "Chiaro", "Scuro"), themeChoice()) { dl, w -> dl.dismiss(); setThemeChoice(w) }.show()
                }
                sectionLabel(body, "OBIETTIVI")
                val stepGoal = Food.stepsGoal(this)
                listRow(body, "👟", "Passi al giorno", "${String.format(Locale.ITALIAN, "%,d", stepGoal)} passi") {
                    val et = field("Passi al giorno", stepGoal.toString(), number = true)
                    MaterialAlertDialogBuilder(this).setTitle("Obiettivo passi").setView(form(et)).setPositiveButton("Salva") { _, _ ->
                        Food.setStepsGoal(this, et.text.toString().toIntOrNull() ?: stepGoal); render()
                    }.setNegativeButton("Annulla", null).show()
                }
                val wGoal = Fitness.weeklyGoal(this)
                listRow(body, "🏋️", "Allenamenti a settimana", "$wGoal a settimana") {
                    MaterialAlertDialogBuilder(this).setTitle("Allenamenti a settimana")
                        .setSingleChoiceItems((1..7).map { "$it" }.toTypedArray(), (wGoal - 1).coerceIn(0, 6)) { dl, i ->
                            dl.dismiss(); Fitness.setWeeklyGoal(this, i + 1); render()
                        }.show()
                }
                val sleepGoal = Food.sleepGoalMin(this)
                listRow(body, "🌙", "Sonno a notte", "${Food.sleepGoalLabel(sleepGoal)} (consigliate 7–9 ore)") {
                    val choices = listOf(360, 390, 420, 450, 480, 510, 540, 570, 600)
                    MaterialAlertDialogBuilder(this).setTitle("Obiettivo sonno")
                        .setSingleChoiceItems(choices.map { Food.sleepGoalLabel(it) }.toTypedArray(), choices.indexOf(sleepGoal).coerceAtLeast(0)) { dl, i ->
                            dl.dismiss(); Food.setSleepGoalMin(this, choices[i]); render()
                        }.show()
                }
                val waterGoal = Food.waterGoal(this)
                listRow(body, "💧", "Acqua al giorno", "$waterGoal ml" + (Food.profile(this).weightKg.takeIf { it > 0 }?.let { " · consigliato ${Nutrition.waterGoalMl(it)} ml per il tuo peso" } ?: "")) {
                    val et = field("Millilitri al giorno", waterGoal.toString(), number = true)
                    MaterialAlertDialogBuilder(this).setTitle("Obiettivo acqua").setView(form(et)).setPositiveButton("Salva") { _, _ ->
                        Food.setWaterGoal(this, (Calc.num(et.text.toString())?.toInt() ?: waterGoal).coerceIn(500, 6000)); render()
                    }.setNegativeButton("Annulla", null).show()
                }
                listRow(body, "🧮", "Fabbisogno di calorie", Food.targets(this)?.let { "${it.kcal} kcal al giorno · tocca per ricalcolarlo" } ?: "Inserisci sesso, età, altezza e peso") { openCalculator() }
                sectionLabel(body, "PROMEMORIA")
                val rems = sortedReminders(Reminders.load(this), System.currentTimeMillis())
                listRow(body, "🔔", "Promemoria attivi", if (rems.isEmpty()) "Nessuno: nascono da farmaci, visite, acqua e sonno"
                    else "${rems.size} attivi · prossimo: ${rems.first().text} (${reminderWhen(rems.first())})") { openReminders() }
                sectionLabel(body, "INTELLIGENZA ARTIFICIALE")
                listRow(body, "✨", "Chiavi, servizi e risposte", aiStatusLine()) { aiSettings { refreshTop() } }
                sectionLabel(body, "I MIEI DATI")
                listRow(body, "🛡", "Allergeni da evitare", Food.avoid(this).takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "Li segnalo quando scansioni un prodotto") { avoidDialog { render() } }
                listRow(body, "📥", "Importa da Web Launcher o da un file", "Diario, ricette, peso, farmaci, visite, allenamenti: niente si cancella, i dati si uniscono") { importData() }
                listRow(body, "📤", "Esporta i miei dati", "Un file con tutto: per una copia o per cambiare telefono (senza le chiavi AI)") {
                    shareFile("cibo-e-ricette.json", "application/json", Backup.export(this), "Esporta i dati")
                }
                addUpdateSettings(body)
                sectionLabel(body, "INFO")
                hintLabel(body, "I prodotti vengono da Open Food Facts (gratuito, fatto dagli utenti): controlla sempre l'etichetta. Le calorie e i fabbisogni sono stime: per patologie, gravidanza o obiettivi importanti chiedi al medico.")
            }
            scr.refresh = { render() }
            render()
        }
    }

    fun importData() {
        pickFile { uri ->
            io.execute {
                val text = runCatching {
                    contentResolver.openInputStream(uri)!!.use { input ->
                        val bytes = input.readBytes()
                        if (bytes.size > 20_000_000) null else bytes.toString(Charsets.UTF_8)
                    }
                }.getOrNull()
                val r = text?.let { runCatching { Backup.import(this, it) }.getOrNull() }
                runOnUiThread {
                    if (r == null) toast("Questo file non contiene dati di Cibo e ricette")
                    else { MaterialAlertDialogBuilder(this).setIcon(dialogIcon("✅")).setTitle("Dati importati").setMessage("${r.entries} cibi nel diario, ${r.recipes} ricette, ${r.days} giorni di acqua, ${r.measures} misure, ${r.meds} farmaci, ${r.visits} visite, ${r.acts} allenamenti.").setPositiveButton("Ok", null).show(); refreshTop() }
                }
            }
        }
    }

    fun avoidDialog(done: () -> Unit) {
        val names = OpenFoodFacts.ALLERGENS.values.toList()
        val cur = Food.avoid(this)
        val checked = BooleanArray(names.size) { names[it] in cur }
        MaterialAlertDialogBuilder(this).setTitle("Allergeni da evitare")
            .setMultiChoiceItems(names.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Salva") { _, _ -> Food.setAvoid(this, names.filterIndexed { i, _ -> checked[i] }.toSet()); done() }
            .setNegativeButton("Annulla", null).show()
    }

    // ---------- da altre app e prove automatiche ----------
    private fun handleIntent(i: Intent?) {
        i ?: return
        if (i.getBooleanExtra(Updater.EXTRA_UPDATE, false)) {
            i.removeExtra(Updater.EXTRA_UPDATE)
            checkForUpdate(manual = true)
            return
        }
        if (i.action == Intent.ACTION_SEND && i.type == "text/plain") {
            val t = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            i.action = null
            val lines = t.lines().map { it.trim().removePrefix("☐").removePrefix("-").removePrefix("•").trim() }.filter { it.isNotEmpty() }
            if (lines.isNotEmpty()) {
                MaterialAlertDialogBuilder(this).setIcon(dialogIcon("🛒")).setTitle("Aggiungere alla spesa?").setMessage(lines.take(15).joinToString("\n") + if (lines.size > 15) "\n…" else "")
                    .setPositiveButton("Aggiungi ${lines.size}") { _, _ -> val n = Plan.addToShopping(this, lines); toast("Aggiunte $n voci"); openShopping() }.setNegativeButton("No", null).show()
            }
            return
        }
        i.getStringExtra("open")?.let { o ->
            i.removeExtra("open")
            when (o) { "meds" -> openMeds(); "visits" -> openVisits(); "emergency" -> openEmergency(); "body" -> openBody(); "sleep" -> openSleep(); "water" -> openWater() }
            return
        }
        val action = i.getStringExtra("action") ?: return
        i.removeExtra("action")
        Selftest.run(this, action)
    }

}

/** Colori semantici dai token chiaro/scuro (mai costanti del tema chiaro su fondo scuro). */
val MainActivity.GREEN get() = col(R.color.success)
val MainActivity.AMBER get() = col(R.color.warning)
val MainActivity.RED get() = col(R.color.danger)
val MainActivity.BLUE get() = col(R.color.info)
