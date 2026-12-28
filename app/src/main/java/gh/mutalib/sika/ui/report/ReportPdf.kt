package gh.mutalib.sika.ui.report

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.graphics.toArgb
import gh.mutalib.sika.ledger.ReportPdfContent
import gh.mutalib.sika.ui.theme.SikaLight
import java.io.OutputStream
import kotlin.math.ceil

/**
 * Draws a [ReportPdfContent] onto A4 pages with Android's own `PdfDocument` (PLAN K2).
 *
 * No library and no network: `PdfDocument` ships with Android, and the file is written into
 * Sika's private cache exactly like the CSV. Every decision about WHAT the report says is made
 * in [ReportPdfContent] and unit-tested there; this file only decides where it goes.
 *
 * ⚠ **Colours are the light theme's, never new ones** (his rule: no new colour enters the app).
 * Paper is white, so the dark theme's pale aqua would measure 1.49:1 and vanish; the light
 * accent `#4B7E88` is the same hue darkened to clear 4.5:1. Money out is the accent and money
 * in the muted grey, as he picked for the in-app chart.
 *
 * Page 1 is the summary; the transactions start on page 2, so the summary is always one sheet
 * that can be read on its own.
 */
object ReportPdf {

    private const val PAGE_W = 595 // A4 in points
    private const val PAGE_H = 842
    private const val M = 40f
    private const val CONTENT_W = PAGE_W - 2 * M
    private const val FOOTER_Y = PAGE_H - 26f
    private const val BOTTOM = PAGE_H - 50f

    private const val ROW_H = 15f
    private const val TABLE_TOP = 96f
    private val ROWS_PER_PAGE = ((BOTTOM - TABLE_TOP) / ROW_H).toInt()

    private val INK = SikaLight.text.toArgb()
    private val MUTED = SikaLight.textMuted.toArgb()
    private val ACCENT = SikaLight.accent.toArgb()
    private val RULE = SikaLight.border.toArgb()

    fun write(c: ReportPdfContent, out: OutputStream) {
        val pages = if (c.rows.isEmpty()) {
            emptyList()
        } else {
            ReportPdfContent.paginate(c.rows.size, ROWS_PER_PAGE, ROWS_PER_PAGE)
        }
        // PLAN I1: "Where it came from" gets a page of its own after the summary, because the
        // summary page is already full; squeezing it in would cut the people and shops.
        val sourcesPage = c.sources.isNotEmpty()
        // PLAN C1: each source of money gets a page right after the summary, once cash is typed.
        val pocketsPage = c.pockets.isNotEmpty()
        val pocketsAt = 2
        val sourcesAt = if (pocketsPage) 3 else 2
        val firstTable = 2 + (if (pocketsPage) 1 else 0) + (if (sourcesPage) 1 else 0)
        val total = firstTable - 1 + pages.size
        val doc = PdfDocument()
        try {
            doc.page(1) { summary(it, c); footer(it, c, 1, total) }
            if (pocketsPage) doc.page(pocketsAt) { pockets(it, c); footer(it, c, pocketsAt, total) }
            if (sourcesPage) doc.page(sourcesAt) { sources(it, c); footer(it, c, sourcesAt, total) }
            pages.forEachIndexed { i, range ->
                doc.page(i + firstTable) { table(it, c, range); footer(it, c, i + firstTable, total) }
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    private inline fun PdfDocument.page(number: Int, draw: (Canvas) -> Unit) {
        val page = startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, number).create())
        draw(page.canvas)
        finishPage(page)
    }

    // ---------------------------------------------------------------- page 1

    private fun summary(cv: Canvas, c: ReportPdfContent) {
        var y = 54f
        cv.drawText("FINOTRA", M, y, paint(9f, MUTED, bold = true))
        y += 26f
        cv.drawText(fit(c.title, paint(22f, INK, bold = true), CONTENT_W), M, y, paint(22f, INK, bold = true))
        // PLAN W2-6: the period and the accounts, so a one-account report says so on page one.
        y += 18f
        cv.drawText(fit(c.subtitle, paint(11f, INK), CONTENT_W), M, y, paint(11f, INK))
        y += 16f
        cv.drawText(c.covers, M, y, paint(11f, MUTED))
        y += 26f

        // Totals, two columns.
        val colW = CONTENT_W / 2
        c.totals.chunked(2).forEach { pair ->
            pair.forEachIndexed { i, (label, value) ->
                val x = M + i * colW
                cv.drawText(label, x, y, paint(9f, MUTED))
                cv.drawText(value, x, y + 16f, paint(13f, INK, bold = true))
            }
            y += 36f
        }

        c.notes.forEach { note ->
            wrap(note, paint(9f, MUTED), CONTENT_W).forEach { line ->
                cv.drawText(line, M, y, paint(9f, MUTED))
                y += 12f
            }
            y += 3f
        }

        y += 14f
        y = chart(cv, c, y)
        y += 22f
        y = categories(cv, c, y)
        y += 18f
        payees(cv, c, y)

        wrap(c.made, paint(8f, MUTED), CONTENT_W).forEachIndexed { i, line ->
            cv.drawText(line, M, BOTTOM - 2f + i * 10f, paint(8f, MUTED))
        }
    }

    private fun heading(cv: Canvas, text: String, y: Float): Float {
        cv.drawText(text, M, y, paint(12f, INK, bold = true))
        return y + 14f
    }

    /** Money out (accent) and in (grey) per bar, sharing one scale. */
    private fun chart(cv: Canvas, c: ReportPdfContent, top: Float): Float {
        var y = heading(cv, "Money out and in", top)
        // Legend.
        val legend = paint(8f, MUTED)
        fill(cv, M, y - 6f, 7f, 7f, ACCENT)
        cv.drawText("Money out", M + 11f, y, legend)
        fill(cv, M + 70f, y - 6f, 7f, 7f, MUTED)
        cv.drawText("Money in", M + 81f, y, legend)
        if (c.bars.any { it.soFar }) cv.drawText("Paler: not over yet", M + 140f, y, legend)
        y += 10f

        val h = 110f
        val base = y + h
        val bars = c.bars
        if (bars.isEmpty()) return base
        val max = bars.maxOf { maxOf(it.out, it.moneyIn) }.coerceAtLeast(1L)
        val slot = CONTENT_W / bars.size
        val barW = minOf(12f, slot * 0.36f)
        val label = paint(7.5f, MUTED)
        // Thin the labels out when they would collide: every Nth, never overlapping.
        val widest = bars.maxOf { label.measureText(it.label) } + 4f
        val every = ceil(widest / slot).toInt().coerceAtLeast(1)

        bars.forEachIndexed { i, b ->
            val cx = M + slot * i + slot / 2
            val alpha = if (b.soFar) 0x73 else 0xFF
            val outH = h * b.out / max
            val inH = h * b.moneyIn / max
            fill(cv, cx - barW - 1f, base - outH, barW, outH, withAlpha(ACCENT, alpha))
            fill(cv, cx + 1f, base - inH, barW, inH, withAlpha(MUTED, alpha))
            if (i % every == 0) {
                cv.drawText(b.label, cx - label.measureText(b.label) / 2, base + 11f, label)
            }
        }
        line(cv, M, base, M + CONTENT_W, base)
        return base + 14f
    }

    private fun categories(cv: Canvas, c: ReportPdfContent, top: Float): Float {
        if (c.categories.isEmpty()) return top
        var y = heading(cv, "How you spent your money", top) + 4f
        val name = paint(9.5f, INK)
        val amount = paint(9.5f, INK, bold = true)
        val trackX = M + 170f
        val trackW = CONTENT_W - 170f - 90f
        // Leave room for the payees under it; anything that would not fit is counted, not lost.
        val room = ((BOTTOM - 150f - y) / 16f).toInt().coerceAtLeast(3)
        val shown = c.categories.take(room)
        shown.forEach { cat ->
            val label = if (cat.remembered) cat.name + " *" else cat.name
            cv.drawText(fit(label, name, 160f), M, y, name)
            fill(cv, trackX, y - 7f, trackW, 6f, RULE)
            fill(cv, trackX, y - 7f, trackW * cat.share.coerceIn(0f, 1f), 6f, ACCENT)
            right(cv, cat.amount, M + CONTENT_W, y, amount)
            y += 16f
        }
        val hidden = c.categories.size - shown.size
        if (hidden > 0) {
            cv.drawText("and $hidden more — every one is in the CSV", M, y, paint(8.5f, MUTED))
            y += 13f
        }
        if (shown.any { it.remembered }) {
            cv.drawText("* part of this was remembered from a balance gap, not read from a message",
                M, y, paint(8f, MUTED))
            y += 12f
        }
        return y
    }

    private fun payees(cv: Canvas, c: ReportPdfContent, top: Float) {
        if (c.payees.isEmpty()) return
        var y = heading(cv, "Top people and shops", top) + 4f
        val name = paint(9.5f, INK)
        val count = paint(9f, MUTED)
        val amount = paint(9.5f, INK, bold = true)
        for (p in c.payees) {
            if (y > BOTTOM - 20f) break // the "Made by Finotra" line sits under this
            cv.drawText(fit(p.name, name, 300f), M, y, name)
            cv.drawText(if (p.payments == 1) "1 payment" else "${p.payments} payments", M + 320f, y, count)
            right(cv, p.amount, M + CONTENT_W, y, amount)
            y += 15f
        }
    }

    // ---------------------------------------------------------------- sources of money (PLAN C1)

    /**
     * MTN MoMo, then Physical cash, then both together — his layout, 2026-12-07. One block per
     * source, so a second SIM later is one more block, not a new page design.
     */
    private fun pockets(cv: Canvas, c: ReportPdfContent) {
        cv.drawText("Each source of money", M, 56f, paint(15f, INK, bold = true))
        cv.drawText(fit(c.title + "  ·  " + c.subtitle + "  ·  " + c.covers, paint(9f, MUTED), CONTENT_W), M, 72f, paint(9f, MUTED))
        var y = TABLE_TOP + 6f
        val colW = CONTENT_W / 3
        for (p in c.pockets) {
            if (y > BOTTOM - 60f) break
            cv.drawText(p.name, M, y, paint(12f, INK, bold = true))
            if (p.how.isNotEmpty()) right(cv, p.how, M + CONTENT_W, y, paint(8.5f, MUTED))
            y += 18f
            val cells = listOfNotNull("Money out" to p.moneyOut, "Money in" to p.moneyIn, p.left)
            cells.forEachIndexed { i, (label, value) ->
                val x = M + i * colW
                cv.drawText(label, x, y, paint(9f, MUTED))
                cv.drawText(value, x, y + 16f, paint(13f, INK, bold = true))
            }
            y += 30f
            line(cv, M, y, M + CONTENT_W, y)
            y += 20f
        }
        // The notes about typed cash are on page 1 with the totals they qualify.
    }

    // ---------------------------------------------------------------- money in (PLAN I1)

    /** Money in by label. Grey bars, the colour money in has in the chart on page 1. */
    private fun sources(cv: Canvas, c: ReportPdfContent) {
        cv.drawText("Where it came from", M, 56f, paint(15f, INK, bold = true))
        cv.drawText(fit(c.title + "  ·  " + c.subtitle + "  ·  " + c.covers, paint(9f, MUTED), CONTENT_W), M, 72f, paint(9f, MUTED))
        var y = TABLE_TOP + 6f
        val name = paint(9.5f, INK)
        val amount = paint(9.5f, INK, bold = true)
        val trackX = M + 170f
        val trackW = CONTENT_W - 170f - 90f
        for (src in c.sources) {
            if (y > BOTTOM - 10f) break
            cv.drawText(fit(src.name, name, 160f), M, y, name)
            fill(cv, trackX, y - 7f, trackW, 6f, RULE)
            fill(cv, trackX, y - 7f, trackW * src.share.coerceIn(0f, 1f), 6f, MUTED)
            right(cv, src.amount, M + CONTENT_W, y, amount)
            y += 16f
        }
    }

    // ---------------------------------------------------------------- pages 2+

    private val COLS = floatArrayOf(0f, 48f, 84f, 268f, 360f, 515f) // x of each column's left edge

    private fun table(cv: Canvas, c: ReportPdfContent, range: IntRange) {
        cv.drawText("Transactions", M, 56f, paint(15f, INK, bold = true))
        cv.drawText(fit(c.title + "  ·  " + c.subtitle + "  ·  " + c.covers, paint(9f, MUTED), CONTENT_W), M, 72f, paint(9f, MUTED))

        val head = paint(8f, MUTED, bold = true)
        val hy = TABLE_TOP - 8f
        cv.drawText("DATE", M + COLS[0], hy, head)
        cv.drawText("TIME", M + COLS[1], hy, head)
        cv.drawText("WHO", M + COLS[2], hy, head)
        cv.drawText("CATEGORY", M + COLS[3], hy, head)
        right(cv, "AMOUNT", M + COLS[4] + 75f, hy, head)
        right(cv, "BALANCE AFTER", M + COLS[5], hy, head)
        line(cv, M, hy + 4f, M + CONTENT_W, hy + 4f)

        val text = paint(8.5f, INK)
        val muted = paint(8.5f, MUTED)
        val money = paint(8.5f, INK, bold = true)
        var y = TABLE_TOP + 6f
        for (i in range) {
            val r = c.rows[i]
            cv.drawText(r.date, M + COLS[0], y, text)
            cv.drawText(r.time, M + COLS[1], y, muted)
            cv.drawText(fit(r.who, text, COLS[3] - COLS[2] - 8f), M + COLS[2], y, text)
            cv.drawText(fit(r.category, muted, COLS[4] - COLS[3] - 10f), M + COLS[3], y, muted)
            right(cv, r.amount, M + COLS[4] + 75f, y, money)
            right(cv, r.balance, M + COLS[5], y, muted)
            y += ROW_H
        }
    }

    private fun footer(cv: Canvas, c: ReportPdfContent, page: Int, of: Int) {
        val p = paint(8f, MUTED)
        cv.drawText("Finotra  ·  ${c.title}  ·  ${c.subtitle}", M, FOOTER_Y, p)
        right(cv, "Page $page of $of", M + CONTENT_W, FOOTER_Y, p)
    }

    // ---------------------------------------------------------------- drawing helpers

    private fun paint(size: Float, color: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
    }

    private fun fill(cv: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int) {
        if (w <= 0f || h <= 0f) return
        cv.drawRect(x, y, x + w, y + h, Paint().apply { this.color = color })
    }

    private fun line(cv: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
        cv.drawLine(x1, y1, x2, y2, Paint().apply { color = RULE; strokeWidth = 0.8f })
    }

    private fun right(cv: Canvas, text: String, rightX: Float, y: Float, p: Paint) {
        cv.drawText(text, rightX - p.measureText(text), y, p)
    }

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    /** Cuts a long name with an ellipsis instead of letting it run into the next column. */
    private fun fit(text: String, p: Paint, width: Float): String {
        if (p.measureText(text) <= width) return text
        var end = text.length
        while (end > 1 && p.measureText(text, 0, end) + p.measureText("…") > width) end--
        return text.substring(0, end).trimEnd() + "…"
    }

    private fun wrap(text: String, p: Paint, width: Float): List<String> {
        val lines = mutableListOf<String>()
        var current = ""
        for (word in text.split(' ')) {
            val trial = if (current.isEmpty()) word else "$current $word"
            if (p.measureText(trial) <= width || current.isEmpty()) {
                current = trial
            } else {
                lines += current
                current = word
            }
        }
        if (current.isNotEmpty()) lines += current
        return lines
    }
}
