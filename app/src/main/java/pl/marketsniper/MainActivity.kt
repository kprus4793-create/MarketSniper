package pl.marketsniper

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SystemSettings
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var store: Store
    private val items = mutableListOf<WatchItem>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = Store(this)

        findViewById<Spinner>(R.id.spinLayout).adapter = ArrayAdapter(this,
            android.R.layout.simple_spinner_dropdown_item,
            resources.getStringArray(R.array.layouts))

        findViewById<Button>(R.id.btnAdd).setOnClickListener { addItem() }
        findViewById<Button>(R.id.btnSave).setOnClickListener { if (save()) toast(R.string.saved) }
        findViewById<Button>(R.id.btnLaunch).setOnClickListener { launchOverlay() }
        findViewById<Button>(R.id.btnStopAll).setOnClickListener {
            stopService(Intent(this, SniperService::class.java))
        }
        findViewById<Button>(R.id.btnClear).setOnClickListener {
            store.clearHistory()
            showHistory()
        }

        findViewById<Button>(R.id.btnDiag).setOnClickListener { copyDiagnostics() }
        findViewById<Button>(R.id.btnExport).setOnClickListener { exportHistory() }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
    }

    override fun onResume() {
        super.onResume()
        val s = store.loadSettings()
        findViewById<EditText>(R.id.inCurrency).setText(s.currency.toString())
        findViewById<EditText>(R.id.inBudget).setText(s.budget.toString())
        findViewById<EditText>(R.id.inMaxDetections).setText(s.maxDetections.toString())
        findViewById<EditText>(R.id.inInterval).setText(s.intervalMs.toString())
        findViewById<EditText>(R.id.inStale).setText(s.staleSec.toString())
        findViewById<Spinner>(R.id.spinLayout).setSelection(s.layout.ordinal)
        items.clear()
        items.addAll(s.items)
        showItems()
        showHistory()
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    private fun number(id: Int): Long? = findViewById<EditText>(id).text.toString().trim().toLongOrNull()

    private fun save(): Boolean {
        val currency = number(R.id.inCurrency)
        val budget = number(R.id.inBudget)
        val max = number(R.id.inMaxDetections)
        val interval = number(R.id.inInterval)
        val stale = number(R.id.inStale)
        if (currency == null || budget == null || max == null || currency < 0 || budget < 0 ||
            max !in 1L..1000L || interval == null || interval !in 100L..5000L || stale == null || stale !in 0L..600L) {
            toast(R.string.invalid_numbers)
            return false
        }
        val layout = MarketLayout.values()[findViewById<Spinner>(R.id.spinLayout).selectedItemPosition]
        store.saveSettings(Settings(currency, budget, max.toInt(), layout, items.toList(), interval.toInt(), stale.toInt()))
        return true
    }

    private fun addItem() {
        val nameField = findViewById<EditText>(R.id.inName)
        val name = nameField.text.toString().trim()
        val price = number(R.id.inPrice)
        if (OfferParser.normalize(name).isEmpty() || price == null || price <= 0) {
            toast(R.string.invalid_item)
            return
        }
        // Ta sama nazwa nadpisuje limit (edycja).
        items.removeAll { OfferParser.normalize(it.name) == OfferParser.normalize(name) }
        val enchants = findViewById<EditText>(R.id.inEnchants)
        items.add(WatchItem(name, price, enchants = enchants.text.toString().trim()))
        enchants.text.clear()
        nameField.text.clear()
        findViewById<EditText>(R.id.inPrice).text.clear()
        showItems()
        save()
    }

    private fun row(text: String, action: String?, onAction: () -> Unit, onTap: (() -> Unit)? = null): View {
        val view = LinearLayout(this)
        val label = TextView(this)
        label.text = text
        label.textSize = 16f
        label.setTextColor(getColor(R.color.text))
        onTap?.let { tap -> label.setOnClickListener { tap() } }
        view.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (action != null) {
            val button = Button(this)
            button.text = action
            button.setOnClickListener { onAction() }
            view.addView(button)
        }
        view.setPadding(0, 8, 0, 8)
        return view
    }

    private fun showItems() {
        val list = findViewById<LinearLayout>(R.id.listItems)
        list.removeAllViews()
        items.forEach { item ->
            val view = row("${item.name}  ≤ ${item.maxPrice}" +
                if (item.enchants.isEmpty()) "" else "\n✨ ${item.enchants}", getString(R.string.remove), {
                items.remove(item)
                showItems()
                save()
            }) {
                findViewById<EditText>(R.id.inName).setText(item.name)
                findViewById<EditText>(R.id.inPrice).setText(item.maxPrice.toString())
                findViewById<EditText>(R.id.inEnchants).setText(item.enchants)
            }
            // Przełącznik: przedmiot zostaje na liście, ale można go wyłączyć.
            val toggle = CheckBox(this)
            toggle.isChecked = item.enabled
            toggle.setOnCheckedChangeListener { _, checked ->
                val index = items.indexOfFirst { it.name == item.name }
                if (index >= 0) items[index] = items[index].copy(enabled = checked)
                save()
                showItems()
            }
            (view as LinearLayout).addView(toggle, 0)
            list.addView(view)
        }
    }

    private fun showHistory() {
        val list = findViewById<LinearLayout>(R.id.listHistory)
        list.removeAllViews()
        val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
        store.loadHistory().take(50).forEach { d ->
            val discount = OfferParser.discountPercent(d.price, d.limit)
            val mark = (if (discount > 0) "  −$discount%" else "") + (if (d.bought) " ✓" else "")
            list.addView(row("${d.name}: ${d.price}$mark\n${format.format(Date(d.time))}",
                if (d.bought) null else getString(R.string.bought), {
                    if (save()) {
                        store.markBought(d.id)
                        onResume()
                    }
                }))
        }
    }

    private fun copyDiagnostics() {
        val text = store.diagnostics
        if (text.isEmpty()) {
            toast(R.string.no_diag)
            return
        }
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("OCR", text))
        toast(R.string.copied)
    }

    private fun exportHistory() {
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val csv = "czas;przedmiot;cena;limit;kupione\n" + store.loadHistory().joinToString("\n") {
            "${format.format(Date(it.time))};${it.name.replace(';', ',')};${it.price};${it.limit};${it.bought}"
        }
        startActivity(Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, csv),
            getString(R.string.export)))
    }

    private fun launchOverlay() {
        if (!save()) return
        if (!SystemSettings.canDrawOverlays(this)) {
            toast(R.string.grant_overlay)
            startActivity(Intent(SystemSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")))
            return
        }
        if (SniperService.running) {
            startService(Intent(this, SniperService::class.java))
            moveTaskToBack(true)
            return
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        // Android 14+: wymuś cały ekran, bo od niego liczone są współrzędne obszaru.
        val intent = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_CAPTURE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != REQUEST_CAPTURE) return
        if (resultCode != RESULT_OK || data == null) {
            toast(R.string.capture_denied)
            return
        }
        startForegroundService(Intent(this, SniperService::class.java)
            .putExtra(SniperService.EXTRA_CODE, resultCode)
            .putExtra(SniperService.EXTRA_DATA, data))
        moveTaskToBack(true)
    }

    private fun toast(id: Int) = Toast.makeText(this, id, Toast.LENGTH_LONG).show()

    companion object { private const val REQUEST_CAPTURE = 1 }
}
