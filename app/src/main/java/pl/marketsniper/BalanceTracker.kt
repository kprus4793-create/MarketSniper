package pl.marketsniper

/**
 * Odczyt salda z ekranu. Przyjmuje wartość dopiero po [needed] zgodnych odczytach
 * (liczniki w grach bywają animowane). Skróty typu 1.2M są za mało dokładne i są pomijane.
 */
class BalanceTracker(private val needed: Int = 3) {
    private var candidate: Long? = null
    private var count = 0
    private var confirmed: Long? = null

    data class Change(val balance: Long, val spent: Long)

    fun update(texts: List<String>): Change? {
        val value = texts.filterNot { it.trim().trimEnd('$', '€', '£', '¥', '¢').lowercase()
            .let { t -> t.endsWith("k") || t.endsWith("m") || t.endsWith("b") } }
            .mapNotNull { OfferParser.parsePrice(it) }
            .singleOrNull()
        if (value == null) {
            count = 0
            return null
        }
        count = if (value == candidate) count + 1 else 1
        candidate = value
        if (count < needed || value == confirmed) return null
        val before = confirmed
        confirmed = value
        return Change(value, if (before != null && value < before) before - value else 0)
    }
}
