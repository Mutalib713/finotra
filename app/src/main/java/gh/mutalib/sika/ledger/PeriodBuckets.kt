package gh.mutalib.sika.ledger

import java.time.temporal.ChronoUnit

/**
 * The bars of the report's chart. They add up to Total spent, typed cash and remembered gaps included.
 *
 * Empty ones are kept on purpose: a week with nothing spent on Thursday must still draw a Thursday, or
 * the chart quietly relabels which day was which.
 */
internal fun PeriodRows.buckets(): List<BucketSpend> {
    // The previous period is the same length, so its buckets line up one to one — except at a month
    // boundary, where a 4-week month meets a 5-week one. Hence by index, tolerating a short list.
    val beforeBuckets = wholeBefore.buckets()
    // "All time" has an empty previous period, and one before the first text has no rows: in both,
    // "+GHS 120 on 1–7 Nov" would be a comparison with nothing dressed up as one with zero.
    val anyBefore = wholeBefore.length > 0 && !previousWhole.isEmpty

    return period.buckets().mapIndexed { index, bucket ->
        val prior = beforeBuckets.getOrNull(index)
        val running = bucket.contains(today)
        val inside = now.within(bucket)
        val window = if (running) prior?.upTo(ChronoUnit.DAYS.between(bucket.start, today) + 1) else prior
        BucketSpend(
            label = bucket.label,
            amount = inside.spent(),
            previous = prior?.let { previousWhole.within(it).spent() } ?: 0L,
            moneyIn = inside.received(),
            sub = bucket.sub,
            title = bucket.title,
            tiny = bucket.tiny,
            inProgress = running,
            compareTo = window?.let { previousWhole.within(it).spent() } ?: 0L,
            compareTitle = window?.takeIf { anyBefore }?.let { Period.rangeText(it.start, it.endExclusive) },
            comparePartly = window != prior,
        )
    }
}

/**
 * The first [days] of this bucket. ⚠ Like for like inside a bar too (review M5): on Sunday 6 Dec the
 * week 1–7 Dec has six days in it, so it is compared with 1–6 Nov, not with all of 1–7 Nov. The pale
 * bar still draws the whole slot, because the shape of last month is what the bar is read against.
 */
private fun Bucket.upTo(days: Long): Bucket {
    val end = start.plusDays(days)
    return if (end.isBefore(endExclusive)) copy(endExclusive = end) else this
}
