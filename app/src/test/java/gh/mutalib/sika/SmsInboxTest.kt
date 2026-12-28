package gh.mutalib.sika

import gh.mutalib.sika.sms.SmsInbox
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Review S12: the inbox sweep must date a row the way the live receiver does.
 *
 * The live path uses the network's send time; the sweep used the phone's store time, so a
 * phone that was off overnight put a 23:50 payment on the next morning's day.
 */
class SmsInboxTest {

    @Test
    fun `S12 - the send time wins when the phone recorded one`() {
        val sent = 1_764_975_000_000L      // 23:50 the night before
        val stored = sent + 7 * 3_600_000L // 06:50, when the phone came back on
        assertEquals(sent, SmsInbox.sentOrStored(dateSent = sent, date = stored))
    }

    @Test
    fun `S12 - a phone that leaves date_sent at zero falls back to the store time`() {
        assertEquals(1_000L, SmsInbox.sentOrStored(dateSent = 0L, date = 1_000L))
    }
}
