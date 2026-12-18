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
    }

    fun pop() {
        if (stack.size <= 1) return
        stack.removeLast().onClose?.invoke()
        keepChosenTheme()
        host.removeAllViews(); host.addView(stack.last().view, FrameLayout.LayoutParams(-1, -1))
        stack.last().refresh?.invoke()
    }

    fun refreshTop() { stack.lastOrNull()?.refresh?.invoke() }

    fun header(title: String, action: String?, onAction: (() -> Unit)?, back: Boolean = true, onBack: (() -> Unit)? = null): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(8), dp(12), dp(8))
        if (back) addView(TextView(this@MainActivity).apply { text = "‹"; textSize = 32f; gravity = Gravity.CENTER; setTextColor(col(R.color.text)); contentDescription = "Indietro"; setOnClickListener { (onBack ?: { pop() })() } }, LinearLayout.LayoutParams(dp(48), dp(44)))
        // titoli lunghi: più piccoli e su due righe, invece di tagliarli
        addView(TextView(this@MainActivity).apply {
            text = title; textSize = if (title.length > 22) 16.5f else 19f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 0.95f)
            if (!back) setPadding(dp(12), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (action != null && Icons.has(action)) addView(iconBox(action, 44).apply {
            background = roundBg(col(R.color.card), 22, col(R.color.stroke)); isClickable = true; contentDescription = "Impostazioni"
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES; setOnClickListener { onAction?.invoke() }
        })
        else if (action != null) addView(TextView(this@MainActivity).apply {
            text = action; textSize = 15f; setTextColor(col(R.color.onaccent)); setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = roundBg(col(R.color.accent), 18); setPadding(dp(16), dp(8), dp(16), dp(8)); setOnClickListener { onAction?.invoke() }
        })
    }

    /** Una pagina con titolo e freccia indietro. [build] riempie il contenuto; [Scr.refresh] ridisegna quando ci si torna. */
    fun openScreen(title: String, action: String? = null, onAction: (() -> Unit)? = null, build: (body: LinearLayout, scr: Scr) -> Unit): Scr {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        val scr = Scr(root)
        root.addView(header(title, action, onAction))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(24)) }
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
    private var homeTab = 0

    private fun buildHome(): Scr {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        val scr = Scr(root)
        val headerBox = FrameLayout(this)
        root.addView(headerBox)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(24)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(col(R.color.card)); setPadding(0, dp(4), 0, dp(4)) }
        root.addView(View(this).apply { setBackgroundColor(col(R.color.stroke)) }, LinearLayout.LayoutParams(-1, dp(1)))
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
        val tabs = listOf(Triple("🍽", "Cibo", 0), Triple("🏃", "Fitness", 1), Triple("💓", "Salute", 2))

        fun tiles(items: List<Triple<String, String, () -> Unit>>) {
            val grid = android.widget.GridLayout(this).apply { columnCount = 3 }
            items.forEach { (e, t, f) ->
                grid.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = roundBg(col(R.color.card), 16, col(R.color.stroke)); setPadding(dp(4), dp(14), dp(4), dp(12))
                    addView(iconBox(e, 46).apply { (layoutParams as LinearLayout.LayoutParams).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(6) } })
                    addView(TextView(this@MainActivity).apply { text = t; textSize = 13f; gravity = Gravity.CENTER; setTextColor(col(R.color.text)); setTypeface(typeface, android.graphics.Typeface.BOLD) })
                    setOnClickListener { f() }
                }, android.widget.GridLayout.LayoutParams().apply { width = 0; columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f); setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            body.addView(grid)
        }
        fun card(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = roundBg(col(R.color.card), 18, col(R.color.stroke)); setPadding(dp(16), dp(14), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }
        fun aiRow(what: String) {
            val on = AiKeys.ready(this).isNotEmpty()
            listRow(body, "✨", if (on) "AI attiva" else "Attiva l'AI (facoltativa)", if (on) what else "Con la tua chiave gratuita: $what") { aiSettings { refreshTop() } }
        }

        fun renderFood() {
            val key = Food.dayKey(System.currentTimeMillis())
            val tot = Food.totals(Food.day(Food.load(this), key))
            val target = Food.targets(this)
            val ml = Food.waterMl(this); val goal = Food.waterGoal(this)
            sectionLabel(body, "OGGI")
            val c = card()
            val kcalColor = if (target == null) col(R.color.accent) else if (tot.kcal > target.kcal * 1.1) RED else if (tot.kcal > target.kcal * 0.9) AMBER else col(R.color.accent)
            val rings = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, dp(4)) }
            fun ring(v: View) = rings.addView(v, LinearLayout.LayoutParams(0, -2, 1f))
            ring(ringStat("Calorie", "${tot.kcal.toInt()}", target?.let { "di ${it.kcal}" } ?: "kcal", target?.let { tot.kcal / it.kcal } ?: 0.0, kcalColor) { openDiary() })
            ring(ringStat("Acqua", if (ml >= 1000) String.format(Locale.ITALIAN, "%.1f l", ml / 1000.0) else "$ml ml", "di ${String.format(Locale.ITALIAN, "%.1f", goal / 1000.0)} l", ml.toDouble() / goal, BLUE) { openWater() })
            c.addView(rings)
            val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun small(t: String, f: () -> Unit) = btns.addView(TextView(this).apply {
                text = t; textSize = 14f; gravity = Gravity.CENTER; setTextColor(col(R.color.text)); background = roundBg(col(R.color.bg), 14, col(R.color.stroke))
                setPadding(dp(10), dp(10), dp(10), dp(10)); setOnClickListener { f() }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(6), dp(3), 0) })
            small("💧 +${Food.glass(this)} ml") { Food.addWater(this, Food.glass(this)); refreshTop() }
            small("＋ Pasto") { addMealMenu() }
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
            tiles(listOf(Triple("📒", "Diario") { openDiary() }, Triple("💧", "Acqua") { openWater() }, Triple("🍳", "Ricette") { openRecipes() },
                Triple("📅", "Menu") { openMenu() }, Triple("🛒", "Spesa") { openShopping() }, Triple("🧮", "Fabbisogno") { openCalculator() }))
            sectionLabel(body, "AI PER LA CUCINA")
            aiRow("foto del pasto, ricette e menu della settimana")
            if (Food.load(this).isEmpty() && recipes.isEmpty() && Health.load(this).isEmpty()) {
                hintLabel(body, "Hai già dati in Web Launcher (diario, ricette, peso, farmaci, allenamenti)? In ⚙️ → «Importa da Web Launcher» li porti qui.")
            }
        }

        // ---------- home Fitness (grafica 1.8.1) ----------
        val fitBlue = 0xFF0B84E5.toInt()
        val fitBlueDark = 0xFF4DA3FF.toInt()
        fun isNight() = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        fun fitAccent() = if (isNight()) fitBlueDark else fitBlue

        fun fitnessHeader(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(12), dp(6))
            addView(plainIcon("🏃", 54, fitAccent()))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0)
                addView(TextView(this@MainActivity).apply {
                    text = "Fitness"; textSize = 30f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
                })
                addView(TextView(this@MainActivity).apply {
                    text = "Piccoli passi, grandi risultati"; textSize = 14.5f
                    setTypeface(typeface, android.graphics.Typeface.ITALIC); setTextColor(col(R.color.muted))
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(iconBox("⚙️", 44).apply {
                background = roundBg(col(R.color.card), 22, col(R.color.stroke)); isClickable = true; isFocusable = true
                contentDescription = "Impostazioni"; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                setOnClickListener { openSettings() }
            })
        }

        fun fitSection(text: String) {
            body.addView(TextView(this).apply {
                this.text = text; textSize = 16f; letterSpacing = 0.02f
                setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
                setPadding(dp(2), dp(18), dp(2), dp(8))
            })
        }

        fun renderFitness() {
            val snap = Hc.cached(this)
            val steps = Hc.today(snap)?.steps ?: 0L
            val stepGoal = getSharedPreferences("cibo", MODE_PRIVATE).getInt("steps_goal", 8000)
            val n = Fitness.weekCount(Fitness.allTimes(this))
            val wgoal = Fitness.weeklyGoal(this).coerceAtLeast(1)
            val night = Hc.lastNight(snap)
            val manualSleep = Health.load(this).filter { it.type == "sonno" }.maxByOrNull { it.time }
            val sleepMin: Long? = night?.sleepMin?.toLong()
                ?: manualSleep?.takeIf { System.currentTimeMillis() - it.time < 36 * 3_600_000L }?.let { (it.v1 * 60).toLong() }

            // --- card riepilogo con i tre anelli ---
            val summary = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundBg(col(R.color.card), 20, col(R.color.stroke))
                setPadding(dp(12), dp(12), dp(12), dp(14))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            }
            summary.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = "IL TUO RIEPILOGO"; textSize = 13f; letterSpacing = 0.04f
                    setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(0xFFFFFFFF.toInt())
                    background = gradBg(0xFF0B84E5.toInt(), 0xFF0A6ED1.toInt(), 10)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                })
                addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = roundBg(col(R.color.track), 14); setPadding(dp(10), dp(5), dp(12), dp(5))
                    addView(plainIcon("📅", 18, col(R.color.muted)))
                    addView(TextView(this@MainActivity).apply {
                        text = "Oggi"; textSize = 13f; setTextColor(col(R.color.muted)); setPadding(dp(5), 0, 0, 0)
                    })
                })
            })

            fun summaryRing(icon: String, value: String, label: String, goal: String, progress: Double, color: Int, onClick: () -> Unit) =
                LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    isClickable = true; isFocusable = true
                    contentDescription = "$label: $value. Obiettivo: $goal"
                    setPadding(dp(2), dp(10), dp(2), 0)
                    setOnClickListener { onClick() }
                    val frame = FrameLayout(this@MainActivity)
                    frame.addView(RingView(this@MainActivity).apply {
                        this.progress = progress; this.color = color; thicknessDp = 8f
                    }, FrameLayout.LayoutParams(-1, -1))
                    frame.addView(plainIcon(icon, 32, color).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER)
                    })
                    addView(frame, LinearLayout.LayoutParams(dp(78), dp(78)))
                    addView(TextView(this@MainActivity).apply {
                        text = value; textSize = if (value.length > 6) 18f else 21f; gravity = Gravity.CENTER
                        setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
                        setPadding(0, dp(6), 0, 0)
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = label; textSize = 13.5f; gravity = Gravity.CENTER; setTextColor(col(R.color.text))
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = "Obiettivo: $goal"; textSize = 11f; gravity = Gravity.CENTER; setTextColor(color)
                        background = roundBg((color and 0x00FFFFFF) or (if (isNight()) 0x33000000 else 0x1F000000), 12)
                        setPadding(dp(7), dp(4), dp(7), dp(4))
                        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) }
                    })
                }

            val rings = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun separator() = rings.addView(View(this).apply {
                setBackgroundColor(col(R.color.stroke))
            }, LinearLayout.LayoutParams(dp(1), dp(120)).apply { topMargin = dp(28) })
            rings.addView(summaryRing("🚶",
                if (steps > 0) String.format(Locale.ITALIAN, "%,d", steps) else "—", "Passi",
                String.format(Locale.ITALIAN, "%,d", stepGoal),
                if (stepGoal > 0) steps.toDouble() / stepGoal else 0.0, fitAccent()) { openSteps() },
                LinearLayout.LayoutParams(0, -2, 1f))
            separator()
            rings.addView(summaryRing("🏋️", "$n", "Allenamenti", "$wgoal",
                n.toDouble() / wgoal, 0xFF16A34A.toInt()) { openTrain() },
                LinearLayout.LayoutParams(0, -2, 1f))
            separator()
            rings.addView(summaryRing("🌙",
                sleepMin?.let { Hc.duration(it) } ?: "—", "Sonno", "8h",
                (sleepMin ?: 0L) / 480.0, if (isNight()) 0xFFA78BFA.toInt() else 0xFF7C3AED.toInt()) { openSleep() },
                LinearLayout.LayoutParams(0, -2, 1f))
            summary.addView(rings)
            body.addView(summary)

            // --- pulsante principale ---
            fitSection("DA DOVE VUOI INIZIARE?")
            body.addView(TextView(this).apply {
                text = "▶   Inizia allenamento"; textSize = 18f; gravity = Gravity.CENTER
                setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(0xFFFFFFFF.toInt())
                background = gradBg(0xFF1293F2.toInt(), 0xFF0A6ED1.toInt(), 18)
                setPadding(dp(12), dp(16), dp(12), dp(16))
                isClickable = true; isFocusable = true; contentDescription = "Inizia allenamento"
                setOnClickListener { openTrain() }
            })

            // --- sei schede ---
            data class FitAction(val icon: String, val title: String, val sub: String, val color: Int, val go: () -> Unit)
            val actions = listOf(
                FitAction("📋", "Le mie schede", "I tuoi programmi", fitAccent()) { openPlans() },
                FitAction("🏋️", "Esercizi", "Scopri gli esercizi", 0xFFF97316.toInt()) { openMoves() },
                FitAction("👤", "Coach", "Il tuo personal trainer", 0xFF16A34A.toInt()) { openCoach() },
                FitAction("⏱", "Tabata", "Allenamenti veloci", 0xFFDC2626.toInt()) { openTabata() },
                FitAction("👟", "Passi", "Monitora i tuoi passi", 0xFF16A34A.toInt()) { openSteps() },
                FitAction("🛏", "Sonno", "Migliora il tuo riposo", if (isNight()) 0xFFA78BFA.toInt() else 0xFF7C3AED.toInt()) { openSleep() }
            )
            val grid = android.widget.GridLayout(this).apply { columnCount = 2 }
            actions.forEach { a ->
                grid.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = roundBg(col(R.color.card), 16, col(R.color.stroke))
                    setPadding(dp(10), dp(12), dp(6), dp(12)); minimumHeight = dp(72)
                    isClickable = true; isFocusable = true
                    contentDescription = "${a.title}. ${a.sub}"
                    setOnClickListener { a.go() }
                    addView(plainIcon(a.icon, 34, a.color))
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0)
                        addView(TextView(this@MainActivity).apply {
                            text = a.title; textSize = 14f; maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
                        })
                        addView(TextView(this@MainActivity).apply {
                            text = a.sub; textSize = 11.5f; maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(col(R.color.muted))
                        })
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(TextView(this@MainActivity).apply {
                        text = "›"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
                    }, LinearLayout.LayoutParams(dp(16), -2))
                }, android.widget.GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(5), dp(4), dp(5))
                })
            }
            body.addView(grid)

            // --- Coach AI ---
            fitSection("STRUMENTI FACOLTATIVI")
            val aiOn = AiKeys.ready(this).isNotEmpty()
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = roundBg(if (isNight()) 0xFF2A2445.toInt() else 0xFFE9E2FF.toInt(), 18)
                setPadding(dp(12), dp(12), dp(8), dp(12))
                isClickable = true; isFocusable = true
                contentDescription = if (aiOn) "Coach AI. Chiedi consigli e ricevi suggerimenti personalizzati"
                    else "Attiva l'AI (facoltativa). Con la tua chiave gratuita: consigli e suggerimenti personalizzati"
                setOnClickListener { aiSettings { refreshTop() } }
                addView(FrameLayout(this@MainActivity).apply {
                    background = roundBg(if (isNight()) 0xFF3B3263.toInt() else 0xFFFFFFFF.toInt(), 24)
                    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                    addView(plainIcon("🤖", 30, if (isNight()) 0xFFA78BFA.toInt() else 0xFF7C3AED.toInt()).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER)
                    })
                })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
                    addView(TextView(this@MainActivity).apply {
                        text = if (aiOn) "Coach AI" else "Attiva l'AI (facoltativa)"; textSize = 16.5f
                        setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = if (aiOn) "Chiedi consigli e ricevi suggerimenti personalizzati"
                            else "Con la tua chiave gratuita: consigli e suggerimenti personalizzati"
                        textSize = 12.5f; setTextColor(col(R.color.muted))
                    })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(this@MainActivity).apply {
                    text = "›"; textSize = 22f; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
                }, LinearLayout.LayoutParams(dp(20), -2))
            })
        }

        fun renderHealth() {
            val meds = Meds.load(this).filter { it.times.isNotEmpty() }
            if (meds.isNotEmpty()) {
                sectionLabel(body, "FARMACI DI OGGI")
                meds.forEach { m ->
                    val taken = Meds.takenToday(this, m.id)
                    listRow(body, if (Meds.isLow(m)) "⚠️" else "💊", m.name + if (m.dose.isNotBlank()) " · ${m.dose}" else "",
                        "oggi $taken/${m.times.size} · prossima ${Meds.nextDose(m)}" + if (Meds.isLow(m)) " · scorta quasi finita" else "") {
                        MaterialAlertDialogBuilder(this).setTitle(m.name).setItems(arrayOf("✅ Ho preso la dose", "Apri i farmaci")) { _, w -> if (w == 0) { Meds.markTaken(this, m.id); refreshTop() } else openMeds() }.show()
                    }
                }
            }
            sectionLabel(body, "SALUTE")
            tiles(listOf(Triple("⚖️", "Peso e misure") { openBody() }, Triple("💊", "Farmaci") { openMeds() }, Triple("🩺", "Visite") { openVisits() },
                Triple("🆘", "Emergenza") { openEmergency() }, Triple("📄", "Referto") { openReport() }))
        }

        fun render() {
            body.removeAllViews()
            headerBox.removeAllViews()
            headerBox.addView(if (homeTab == 1) fitnessHeader() else header(tabs[homeTab].second, "⚙️", { openSettings() }, back = false))
            when (homeTab) { 0 -> renderFood(); 1 -> renderFitness(); else -> renderHealth() }
            bar.removeAllViews()
            tabs.forEach { (icon, label, idx) ->
                val on = idx == homeTab
                val tint = if (on) fitAccent() else col(R.color.muted)
                bar.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(4), dp(6), dp(4), dp(5)); isClickable = true; isFocusable = true
                    contentDescription = label
                    addView(plainIcon(icon, 27, tint))
                    addView(TextView(this@MainActivity).apply {
                        text = label; textSize = 12.5f; gravity = Gravity.CENTER; setTextColor(tint)
                        if (on) setTypeface(typeface, android.graphics.Typeface.BOLD)
                    })
                    addView(View(this@MainActivity).apply {
                        background = if (on) roundBg(fitAccent(), 2) else null
                        layoutParams = LinearLayout.LayoutParams(dp(56), dp(3)).apply { topMargin = dp(4) }
                    })
                    setOnClickListener { if (homeTab != idx) { homeTab = idx; render() } }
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
        MaterialAlertDialogBuilder(this).setTitle("Aggiungi al diario")
            .setItems(arrayOf("📸 Foto del pasto con AI", "🔍 Scansiona un prodotto", "✏️ A mano", "🕘 Mangiati di recente")) { _, w ->
                when (w) {
                    0 -> scanMealWithAI()
                    1 -> scanFoodBarcode()
                    2 -> addFoodDialog(null)
                    else -> {
                        val r = Food.recents(Food.load(this), 12)
                        if (r.isEmpty()) toast("Ancora niente di recente")
                        else MaterialAlertDialogBuilder(this).setTitle("Mangiati di recente").setItems(r.map { "${it.name} · ${it.kcal.toInt()} kcal" }.toTypedArray()) { _, i ->
                            Food.add(this, r[i].copy(id = java.util.UUID.randomUUID().toString(), time = System.currentTimeMillis(), meal = Food.mealNow()))
                            refreshTop(); toast("Aggiunto")
                        }.show()
                    }
                }
            }.show()
    }

    // ---------- impostazioni ----------
    private fun openSettings() {
        openScreen("Impostazioni") { body, scr ->
            fun render() {
                body.removeAllViews()
                sectionLabel(body, "ASPETTO")
                listRow(body, "🎨", "Tema", listOf("Come il telefono", "Chiaro", "Scuro")[themeChoice()]) {
                    MaterialAlertDialogBuilder(this).setTitle("Tema").setSingleChoiceItems(arrayOf("Come il telefono", "Chiaro", "Scuro"), themeChoice()) { dl, w -> dl.dismiss(); setThemeChoice(w) }.show()
                }
                sectionLabel(body, "INTELLIGENZA ARTIFICIALE")
                listRow(body, "✨", "Chiavi, servizi e risposte", aiStatusLine()) { aiSettings { refreshTop() } }
                sectionLabel(body, "IL MIO CORPO")
                listRow(body, "🧮", "Fabbisogno di calorie", Food.targets(this)?.let { "${it.kcal} kcal al giorno" } ?: "Inserisci sesso, età, altezza e peso") { openCalculator() }
                listRow(body, "🔔", "Promemoria attivi", Reminders.load(this).size.toString() + " (farmaci, visite, misure)") { ensureNotificationPermission(); toast("Le notifiche sono permesse se vedi i promemoria arrivare") }
                listRow(body, "🛡", "Allergeni da evitare", Food.avoid(this).takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "Li segnalo quando scansioni un prodotto") { avoidDialog { render() } }
                sectionLabel(body, "I MIEI DATI")
                listRow(body, "📥", "Importa da Web Launcher o da un file", "Diario, ricette, peso, farmaci, visite, allenamenti: niente si cancella, i dati si uniscono") { importData() }
                listRow(body, "📤", "Esporta i miei dati", "Un file con tutto: per una copia o per cambiare telefono") {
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
                val text = runCatching { contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
                val r = text?.let { Backup.import(this, it) }
                runOnUiThread {
                    if (r == null) toast("Questo file non contiene dati di Cibo e ricette")
                    else { MaterialAlertDialogBuilder(this).setTitle("✓ Dati importati").setMessage("${r.entries} cibi nel diario, ${r.recipes} ricette, ${r.days} giorni di acqua, ${r.measures} misure, ${r.meds} farmaci, ${r.visits} visite, ${r.acts} allenamenti.").setPositiveButton("Ok", null).show(); refreshTop() }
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
                MaterialAlertDialogBuilder(this).setTitle("🛒 Aggiungere alla spesa?").setMessage(lines.take(15).joinToString("\n") + if (lines.size > 15) "\n…" else "")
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

    companion object {
        const val GREEN = 0xFF16A34A.toInt()
        const val AMBER = 0xFFF59E0B.toInt()
        const val RED = 0xFFDC2626.toInt()
        const val BLUE = 0xFF38BDF8.toInt()
    }
}

val GREEN get() = MainActivity.GREEN
val AMBER get() = MainActivity.AMBER
val RED get() = MainActivity.RED
val BLUE get() = MainActivity.BLUE
