package pl.marketsniper

import java.math.BigDecimal

/** Jedna linia tekstu z OCR wraz z położeniem w przechwyconym obrazie. */
data class TextLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val height get() = (bottom - top).coerceAtLeast(1)
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
}

data class WatchItem(
    val name: String,
    val maxPrice: Long,
    val enabled: Boolean = true,
    /** Wymagane enchanty po przecinku; "A/B" oznacza A albo B. Puste = bez filtra. */
    val enchants: String = ""
)

/** Prostokąt w pikselach przeanalizowanego obrazu. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** Położenie nie wchodzi do porównania ofert: ta sama oferta po przewinięciu to nadal ta sama. */
data class Offer(val name: String, val price: Long) {
    var box: Box? = null
}

/** Gdzie na ekranie stoi cena względem nazwy przedmiotu. */
enum class MarketLayout { PRICE_RIGHT, PRICE_BELOW, PRICE_ABOVE }

object OfferParser {
    private val PRICE = Regex(
        """^(?:(?:cena|price)\s*:?\s*)?[$€£¥¢]?\s*(\d{1,3}(?:[ ,.\u00A0]\d{3})+|\d+(?:[.,]\d{1,2})?)\s*([kmb])?\s*[$€£¥¢]?$""",
        RegexOption.IGNORE_CASE
    )
    private val ICON_NOISE = Regex("""^[^\p{L}\p{N}\s]{1,2}\s*(?=\d)""")
    private val GROUPED = Regex("""\d{1,3}(?:[ ,.\u00A0]\d{3})+""")

    fun parsePrice(raw: String): Long? {
        // Ikona waluty bywa odczytana jako pojedynczy symbol przed liczbą.
        val match = PRICE.matchEntire(raw.trim().replace(ICON_NOISE, "")) ?: return null
        val number = match.groupValues[1]
        val suffix = match.groupValues[2].lowercase()
        val multiplier = when (suffix) {
            "k" -> 1_000L
            "m" -> 1_000_000L
            "b" -> 1_000_000_000L
            else -> 1L
        }
        val plain = when {
            GROUPED.matches(number) && suffix.isEmpty() -> number.filter { it.isDigit() }
            else -> number.replace(',', '.')
        }
        return try {
            BigDecimal(plain).multiply(BigDecimal.valueOf(multiplier)).longValueExact()
        } catch (e: ArithmeticException) {
            null // ułamek bez przyrostka albo liczba poza zakresem
        } catch (e: NumberFormatException) {
            null
        }
    }

    fun normalize(text: String): String = text.lowercase()
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
        .trim()
        .replace(Regex("""\s+x\s?\d+$"""), "")

    /** Dokładna nazwa; dla długich nazw dopuszcza jedną pomyłkę OCR w literze. */
    fun namesMatch(seen: String, wanted: String): Boolean {
        val a = normalize(seen)
        val b = normalize(wanted)
        if (b.isEmpty()) return false
        if (a == b) return true
        if (b.length < 6) return false
        if (a.filter { it.isDigit() } != b.filter { it.isDigit() }) return false
        return distanceAtMostOne(a, b)
    }

    private fun distanceAtMostOne(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        return when {
            a.length == b.length -> a.drop(i + 1) == b.drop(i + 1)
            a.length > b.length -> a.drop(i + 1) == b.drop(i)
            else -> a.drop(i) == b.drop(i + 1)
        }
    }

    fun discountPercent(price: Long, limit: Long): Int =
        if (limit <= 0 || price >= limit) 0 else ((limit - price) * 100.0 / limit).toInt()

    fun findOffers(lines: List<TextLine>, watch: List<WatchItem>, layout: MarketLayout): List<Offer> {
        val result = mutableListOf<Offer>()
        val prices = lines.mapNotNull { line -> parsePrice(line.text)?.let { line to it } }.toMutableList()

        for (line in lines.sortedWith(compareBy({ it.top }, { it.left }))) {
            // Nazwa i cena sklejone przez OCR w jedną linię.
            // Tylko układ listy; linia będąca dokładną nazwą przedmiotu nie jest dzielona.
            val inline = if (layout == MarketLayout.PRICE_RIGHT &&
                watch.none { normalize(it.name) == normalize(line.text) }
            ) splitInline(line.text, watch) else null
            if (inline != null) {
                inline.box = Box(line.left, line.top, line.right, line.bottom)
                val wanted = watch.first { it.name == inline.name }.enchants
                val near = nearbyText(line, inline.box!!, lines, layout)
                if (hasEnchants(near, wanted)) result += inline
                continue
            }
            val item = watch.firstOrNull { normalize(it.name) == normalize(line.text) }
                ?: watch.firstOrNull { namesMatch(line.text, it.name) }
                ?: continue
            val candidates = prices.filter { fits(line, it.first, layout) }
            val best = when (layout) {
                MarketLayout.PRICE_RIGHT -> candidates.maxByOrNull { it.first.left }
                MarketLayout.PRICE_BELOW -> candidates.minByOrNull { it.first.top - line.bottom }
                MarketLayout.PRICE_ABOVE -> candidates.minByOrNull { line.top - it.first.bottom }
            } ?: continue
            prices.remove(best)
            val price = best.first
            val box = Box(minOf(line.left, price.left), minOf(line.top, price.top),
                maxOf(line.right, price.right), maxOf(line.bottom, price.bottom))
            if (!hasEnchants(nearbyText(line, box, lines, layout), item.enchants)) continue
            result += Offer(item.name, best.second).also { it.box = box }
        }
        return result
    }

    /** Linie należące do tego samego wiersza (lista) albo kafelka. */
    private fun nearbyText(name: TextLine, box: Box, lines: List<TextLine>, layout: MarketLayout): List<String> {
        val h = name.height
        return lines.filter { other ->
            if (layout == MarketLayout.PRICE_RIGHT) {
                kotlin.math.abs(other.centerY - name.centerY) <= h * 3 / 2
            } else {
                other.centerX in (box.left - h)..(box.right + h) &&
                    other.centerY in (box.top - h * 3)..(box.bottom + h * 3)
            }
        }.map { it.text }
    }

    fun hasEnchants(texts: List<String>, wanted: String): Boolean {
        val seen = texts.map { " ${normalize(it)} " }
        return wanted.split(',').map { it.trim() }.filter { it.isNotEmpty() }.all { group ->
            group.split('/').map { normalize(it) }.filter { it.isNotEmpty() }
                .any { enchant -> seen.any { it.contains(" $enchant ") } }
        }
    }

    private fun splitInline(text: String, watch: List<WatchItem>): Offer? {
        val words = text.trim().split(Regex("""\s+"""))
        for (cut in 1 until words.size) {
            val name = words.subList(0, cut).joinToString(" ")
            val item = watch.firstOrNull { namesMatch(name, it.name) } ?: continue
            val price = parsePrice(words.subList(cut, words.size).joinToString(" ")) ?: continue
            // Jedna cyfra po nazwie to zwykle numer modelu ("Sword 2"), nie cena.
            if (price < 10) continue
            return Offer(item.name, price)
        }
        return null
    }

    private fun fits(name: TextLine, price: TextLine, layout: MarketLayout): Boolean {
        val h = name.height
        val columnMatch = kotlin.math.abs(price.centerX - name.centerX) <=
            maxOf(name.right - name.left, price.right - price.left) / 2 + h
        return when (layout) {
            MarketLayout.PRICE_RIGHT ->
                price.left >= name.right - h && kotlin.math.abs(price.centerY - name.centerY) <= h * 3 / 4
            MarketLayout.PRICE_BELOW ->
                columnMatch && price.top >= name.bottom - h / 3 && price.top - name.bottom <= h * 3
            MarketLayout.PRICE_ABOVE ->
                columnMatch && price.bottom <= name.top + h / 3 && name.top - price.bottom <= h * 3
        }
    }
}
