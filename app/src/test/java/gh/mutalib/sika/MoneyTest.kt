package gh.mutalib.sika

import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.parser.asMoneyOut
import gh.mutalib.sika.parser.asPlainCedis
import gh.mutalib.sika.parser.parseMoney
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** Reading and writing amounts: what is written must read back, whatever the phone is set to. */
class MoneyTest {

    @Test
    fun `an amount reads back in any phone language`() {
        val before = Locale.getDefault()
        try {
            // Arabic (Egypt), Persian, Bengali and Nepali write numbers in their own digits.
            for (tag in listOf("en-GB", "fr-FR", "ar-EG", "fa-IR", "bn-BD", "ne-NP")) {
                Locale.setDefault(Locale.forLanguageTag(tag))
                assertEquals(tag, "GHS 1204.05", 120_405L.asCedis())
                assertEquals(tag, 120_405L, parseMoney(120_405L.asPlainCedis()))
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `below zero`() {
        assertEquals("-GHS 0.50", (-50L).asCedis())
        assertEquals("-0.50", (-50L).asPlainCedis())
        assertEquals("−GHS 0.50", 50L.asMoneyOut())
        assertEquals("nothing gone has no minus", "GHS 0.00", 0L.asMoneyOut())
    }

    @Test
    fun `a number too long to be money is not read as a wrong amount`() {
        assertNull(parseMoney("922337203685477580"))
        assertEquals(100_000_000_00L, parseMoney("100,000,000"))
    }
}
