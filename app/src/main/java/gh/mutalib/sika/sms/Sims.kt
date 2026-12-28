/*
 * Which SIM a text came in on (PLAN A2). Android numbers each SIM card it has seen and keeps that number with
 * every text. Reading it needs no permission beyond the ones Finotra already has.
 */
package gh.mutalib.sika.sms

import android.content.Intent
import android.telephony.SubscriptionManager
import android.util.Log
import gh.mutalib.sika.TAG

object Sims {

    /** Android writes -1 for "not known", which a text moved from another phone usually has. */
    fun known(raw: Int?): Int? = raw?.takeIf { it >= 0 }

    /** The SIM a live text came in on. The second name is what phones wrote before Android 10. */
    fun of(intent: Intent): Int? = known(
        intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, intent.getIntExtra("subscription", -1)),
    )

    /** 1 or 2 for a SIM that is in the phone now, or null: taken out, replaced, or from another phone. */
    fun slot(simId: Int): Int? = try {
        SubscriptionManager.getSlotIndex(simId).takeIf { it >= 0 }?.plus(1)
    } catch (e: RuntimeException) {
        // Only a label and one clue hang on this, so a phone that refuses is treated as "not in the phone".
        Log.w(TAG, "sims: the phone would not say which slot a SIM is in", e)
        null
    }

    /** "SIM 1", "SIM 1 and 2", "Older SIM" for one that has left this phone, or null when none is known. */
    fun label(simIds: Set<Int>): String? = label(simIds.isNotEmpty(), simIds.mapNotNull { slot(it) }.sorted())

    internal fun label(any: Boolean, slots: List<Int>): String? = when {
        slots.isNotEmpty() -> "SIM " + slots.distinct().joinToString(" and ")
        any -> "Older SIM"
        else -> null
    }

    fun inPhone(simIds: Collection<Int>): Set<Int> = simIds.filter { slot(it) != null }.toSet()
}
