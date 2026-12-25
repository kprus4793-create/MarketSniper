package pl.marketsniper

/**
 * Zgłasza tylko nowe oferty. Wymaga dwóch kolejnych zgodnych odczytów (błędy OCR)
 * i nie powtarza alertu, dopóki oferta nie zniknie na dłużej niż [forgetAfterMs].
 */
class OfferTracker(private val forgetAfterMs: Long = 60_000) {
    private class Seen(var reported: Int, var lastSeen: Long)

    private var previous: Map<Offer, Int> = emptyMap()
    private val seen = HashMap<Offer, Seen>()

    fun update(offers: List<Offer>, now: Long): List<Offer> {
        val current = offers.groupingBy { it }.eachCount()
        seen.entries.removeAll { now - it.value.lastSeen > forgetAfterMs }
        val fresh = mutableListOf<Offer>()
        for ((offer, count) in current) {
            val stable = minOf(count, previous[offer] ?: 0)
            val entry = seen[offer]
            if (entry != null) entry.lastSeen = now
            val reported = entry?.reported ?: 0
            if (stable > reported) {
                repeat(stable - reported) { fresh += offer }
                seen[offer] = Seen(stable, now)
            }
        }
        previous = current
        return fresh
    }

    fun reset() {
        previous = emptyMap()
        seen.clear()
    }
}
