package pl.marketsniper

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Settings(
    val currency: Long = 0,
    val budget: Long = 0,
    val maxDetections: Int = 20,
    val layout: MarketLayout = MarketLayout.PRICE_BELOW,
    val items: List<WatchItem> = emptyList(),
    val intervalMs: Int = 200,
    /** Po ilu sekundach bez zmian przypomnieć o odświeżeniu; 0 = wyłączone. */
    val staleSec: Int = 0
) {
    /** Kwota, której oferta nie może przekroczyć. */
    val available get() = minOf(currency, budget)
}

data class Detection(val id: Long, val name: String, val price: Long, val time: Long, val bought: Boolean, val limit: Long = 0)

/** Obszar marketu jako ułamki szerokości i wysokości ekranu. */
data class Region(val left: Float, val top: Float, val right: Float, val bottom: Float)

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("sniper", Context.MODE_PRIVATE)

    fun loadSettings(): Settings {
        val raw = prefs.getString("settings", null) ?: return Settings()
        return try {
            val o = JSONObject(raw)
            val array = o.getJSONArray("items")
            Settings(
                o.getLong("currency"),
                o.getLong("budget"),
                o.getInt("maxDetections"),
                MarketLayout.valueOf(o.getString("layout")),
                (0 until array.length()).map {
                    val item = array.getJSONObject(it)
                    WatchItem(item.getString("name"), item.getLong("max"), item.optBoolean("enabled", true),
                        item.optString("enchants", ""))
                },
                o.optInt("intervalMs", 200),
                o.optInt("stale", 0)
            )
        } catch (e: Exception) {
            Settings()
        }
    }

    fun saveSettings(s: Settings) {
        val items = JSONArray()
        s.items.forEach { items.put(JSONObject().put("name", it.name).put("max", it.maxPrice).put("enabled", it.enabled).put("enchants", it.enchants)) }
        val o = JSONObject()
            .put("currency", s.currency)
            .put("budget", s.budget)
            .put("maxDetections", s.maxDetections)
            .put("layout", s.layout.name)
            .put("items", items)
            .put("intervalMs", s.intervalMs)
            .put("stale", s.staleSec)
        prefs.edit().putString("settings", o.toString()).apply()
    }

    /** Od najnowszych. */
    fun loadHistory(): List<Detection> {
        val raw = prefs.getString("history", null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map {
                val o = array.getJSONObject(it)
                Detection(o.getLong("id"), o.getString("name"), o.getLong("price"),
                    o.getLong("time"), o.getBoolean("bought"), o.optLong("limit", 0))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveHistory(list: List<Detection>) {
        val array = JSONArray()
        list.take(200).forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("price", it.price)
                .put("time", it.time).put("bought", it.bought).put("limit", it.limit))
        }
        prefs.edit().putString("history", array.toString()).apply()
    }

    fun addDetection(offer: Offer, limit: Long) {
        val now = System.currentTimeMillis()
        val history = loadHistory()
        val id = maxOf(now, (history.maxOfOrNull { it.id } ?: 0) + 1)
        saveHistory(listOf(Detection(id, offer.name, offer.price, now, false, limit)) + history)
    }

    /** Użytkownik sam kupił ofertę w grze: odejmij kwotę od waluty i budżetu. */
    fun markBought(id: Long) {
        val history = loadHistory()
        val hit = history.firstOrNull { it.id == id && !it.bought } ?: return
        saveHistory(history.map { if (it.id == id) it.copy(bought = true) else it })
        // Przy automatycznym saldzie kwota schodzi z odczytu ekranu, nie drugi raz tutaj.
        if (loadBalanceRegion(true) != null || loadBalanceRegion(false) != null) return
        val s = loadSettings()
        saveSettings(s.copy(
            currency = (s.currency - hit.price).coerceAtLeast(0),
            budget = (s.budget - hit.price).coerceAtLeast(0)
        ))
    }

    /** Saldo odczytane z gry: aktualizuje walutę, a wydaną kwotę odejmuje od budżetu. */
    fun applyBalance(change: BalanceTracker.Change) {
        val s = loadSettings()
        saveSettings(s.copy(currency = change.balance, budget = (s.budget - change.spent).coerceAtLeast(0)))
    }

    fun loadBalanceRegion(landscape: Boolean) = loadRegion(landscape, "balance")

    fun saveBalanceRegion(landscape: Boolean, r: Region) = saveRegion(landscape, r, "balance")

    fun clearHistory() = prefs.edit().remove("history").apply()

    /** Ostatni test OCR, do skopiowania przy dostrajaniu. */
    var diagnostics: String
        get() = prefs.getString("diag", "").orEmpty()
        set(value) = prefs.edit().putString("diag", value).apply()

    // Osobny obszar dla pionu i poziomu.
    fun loadRegion(landscape: Boolean, kind: String = "region"): Region? {
        val parts = prefs.getString("${kind}_$landscape", null)?.split(";")?.mapNotNull { it.toFloatOrNull() }
        return if (parts?.size == 4) Region(parts[0], parts[1], parts[2], parts[3]) else null
    }

    fun saveRegion(landscape: Boolean, r: Region, kind: String = "region") =
        prefs.edit().putString("${kind}_$landscape", "${r.left};${r.top};${r.right};${r.bottom}").apply()
}
