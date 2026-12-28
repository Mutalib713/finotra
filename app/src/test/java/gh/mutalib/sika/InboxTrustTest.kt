package gh.mutalib.sika

import gh.mutalib.sika.sms.LastRead
import gh.mutalib.sika.sms.RawSms
import gh.mutalib.sika.sms.SetAside
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** PLAN Milestone 7: nothing MoMo sends vanishes unseen (T1), and a stall is visible (T2). */
class InboxTrustTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")

    @Test
    fun `set aside lists only what was judged not money, with its reason`() {
        val payment = RawSms(
            "MobileMoney",
            "Payment made for GHS 5.00 to bbb Current Balance: GHS 202.45 . Available Balance: " +
                "GHS 202.45. Reference: -. Transaction ID: 77777777777. Fee charged: GHS0.50.",
            3L,
        )
        val advert = RawSms("MobileMoney", "Need more data? Upgrade to a bigger Just4U bundle.", 2L)
        val failed = RawSms(
            "MobileMoney",
            "Your payment of GHS 5.00 to MTN AIRTIME  has failed at 2026-07-01 10:47:43. " +
                "Financial Transaction Id: 90000000108.",
            1L,
        )
        val held = RawSms("MobileMoney", "Reversal of GH¢30.00 completed. Transaction ID: 1234567.", 4L)

        val out = SetAside.from(listOf(payment, advert, failed, held))

        // The payment is money and the reversal is held for review: neither is "not money".
        assertEquals(listOf(2L, 1L), out.map { it.receivedAt })
        assertEquals("No amount in it — not a transaction.", out[0].reason)
        assertEquals("Transaction failed — no money moved.", out[1].reason)
    }

    @Test
    fun `last read wording`() {
        val now = ZonedDateTime.of(2026, 12, 6, 15, 30, 0, 0, accra)
        fun at(d: Int, h: Int, m: Int) =
            ZonedDateTime.of(2026, 12, d, h, m, 0, 0, accra).toInstant().toEpochMilli()

        assertEquals("just now", LastRead.describe(at(6, 15, 29), now, accra))
        assertEquals("today, 9:15AM", LastRead.describe(at(6, 9, 15), now, accra))
        assertEquals("yesterday, 9:05PM", LastRead.describe(at(5, 21, 5), now, accra))
        assertEquals("3 Dec, 9:15AM", LastRead.describe(at(3, 9, 15), now, accra))
    }
}
