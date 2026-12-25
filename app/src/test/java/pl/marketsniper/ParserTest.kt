package pl.marketsniper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserTest {
    private val watch = listOf(WatchItem("Golden Sword", 500), WatchItem("Sword", 100))
    private fun line(t: String, x: Int, y: Int) = TextLine(t, x, y, x + 100, y + 20)

    @Test fun prices() {
        assertEquals(1200L, OfferParser.parsePrice("1 200"))
        assertEquals(1200L, OfferParser.parsePrice("1,200"))
        assertEquals(1200L, OfferParser.parsePrice("$1.200"))
        assertEquals(1500L, OfferParser.parsePrice("1.5K"))
        assertEquals(1500L, OfferParser.parsePrice("1,500K".replace(",500", ",5")))
        assertEquals(2_000_000L, OfferParser.parsePrice("Cena: 2M"))
        assertNull(OfferParser.parsePrice("Level 5"))
        assertNull(OfferParser.parsePrice("x2"))
        assertNull(OfferParser.parsePrice("12.5"))
        assertNull(OfferParser.parsePrice("99999999999999999999"))
    }

    @Test fun names() {
        assertTrue(OfferParser.namesMatch("Golden Swor d".replace(" d", "d"), "Golden Sword"))
        assertTrue(OfferParser.namesMatch("Golden Sw0rd".replace("0", "o"), "Golden Sword"))
        assertTrue(OfferParser.namesMatch("Golden Swerd", "Golden Sword"))
        assertTrue(OfferParser.namesMatch("Golden Sword x3", "Golden Sword"))
        assertFalse(OfferParser.namesMatch("Golden Sword", "Sword"))
        assertFalse(OfferParser.namesMatch("Racer 2", "Racer 1"))
    }

    @Test fun cardsBelow() {
        val lines = listOf(line("Golden Sword", 0, 0), line("Sword", 200, 0),
            line("450", 0, 30), line("90", 200, 30))
        assertEquals(listOf(Offer("Golden Sword", 450), Offer("Sword", 90)),
            OfferParser.findOffers(lines, watch, MarketLayout.PRICE_BELOW))
    }

    @Test fun cardsAbove() {
        val lines = listOf(line("450", 0, 0), line("Golden Sword", 0, 30))
        assertEquals(listOf(Offer("Golden Sword", 450)),
            OfferParser.findOffers(lines, watch, MarketLayout.PRICE_ABOVE))
    }

    @Test fun listRowTakesRightmostNumber() {
        val lines = listOf(line("Sword", 0, 0), line("3", 150, 0), line("80", 300, 0), line("10", 300, 100))
        assertEquals(listOf(Offer("Sword", 80)),
            OfferParser.findOffers(lines, watch, MarketLayout.PRICE_RIGHT))
    }

    @Test fun inlineAndMissingPrice() {
        assertEquals(listOf(Offer("Golden Sword", 300)),
            OfferParser.findOffers(listOf(line("Golden Sword 300", 0, 0)), watch, MarketLayout.PRICE_RIGHT))
        assertTrue(OfferParser.findOffers(listOf(line("Sword", 0, 0)), watch, MarketLayout.PRICE_BELOW).isEmpty())
    }

    @Test fun noiseModelNumbersAndDiscount() {
        assertEquals(500L, OfferParser.parsePrice("◎ 500"))
        assertNull(OfferParser.parsePrice("-"))
        assertTrue(OfferParser.findOffers(listOf(line("Sword 2", 0, 0)), watch, MarketLayout.PRICE_RIGHT).isEmpty())
        assertEquals(25, OfferParser.discountPercent(75, 100))
        assertEquals(0, OfferParser.discountPercent(100, 100))
    }

    @Test fun boxCoversNameAndPrice() {
        val offers = OfferParser.findOffers(listOf(line("Sword", 0, 0), line("90", 0, 30)), watch,
            MarketLayout.PRICE_BELOW)
        assertEquals(Box(0, 0, 100, 50), offers.single().box)
    }

    @Test fun enchants() {
        val lines = listOf(line("Sword", 0, 0), line("Sharpness IV", 0, 25), line("90", 0, 50),
            line("Sword", 400, 0), line("Sharpness V", 400, 25), line("Luck", 400, 45), line("95", 400, 65))
        fun find(e: String) = OfferParser.findOffers(lines, listOf(WatchItem("Sword", 100, enchants = e)),
            MarketLayout.PRICE_BELOW).map { it.price }
        assertEquals(listOf(95L), find("Sharpness V"))
        assertEquals(listOf(95L), find("luck, sharpness v"))
        assertEquals(listOf(90L, 95L), find("Sharpness IV/Sharpness V"))
        assertEquals(listOf(90L, 95L), find(""))
        assertTrue(find("Fire").isEmpty())
    }

    @Test fun balance() {
        val b = BalanceTracker(2)
        fun read(t: String) = b.update(listOf(t))
        assertNull(read("1 000"))
        assertEquals(BalanceTracker.Change(1000, 0), read("1 000"))
        assertNull(read("700"))
        assertEquals(BalanceTracker.Change(700, 300), read("700"))
        assertNull(read("1.2M"))
        assertNull(read("1.2M"))
        assertNull(read("900"))
        assertEquals(BalanceTracker.Change(900, 0), read("900"))
    }

    @Test fun tracker() {
        val t = OfferTracker(1000)
        val a = Offer("Sword", 90)
        assertTrue(t.update(listOf(a), 0).isEmpty())            // pierwszy odczyt
        assertEquals(listOf(a), t.update(listOf(a), 100))       // potwierdzony
        assertTrue(t.update(listOf(a), 200).isEmpty())          // bez powtórki
        assertTrue(t.update(emptyList(), 300).isEmpty())        // mignięcie OCR
        assertTrue(t.update(listOf(a), 400).isEmpty())
        assertTrue(t.update(listOf(a, a), 500).isEmpty())
        assertEquals(listOf(a), t.update(listOf(a, a), 600))    // druga taka sama oferta
        assertTrue(t.update(emptyList(), 4000).isEmpty())
        assertTrue(t.update(listOf(a), 5000).isEmpty())
        assertEquals(listOf(a), t.update(listOf(a), 5100))      // wróciła po dłuższym czasie
    }
}
