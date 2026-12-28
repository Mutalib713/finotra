package gh.mutalib.sika.ui.report

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import gh.mutalib.sika.TAG
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.ledger.ReportCsv
import gh.mutalib.sika.ledger.ReportPdfContent
import gh.mutalib.sika.ui.home.ACCRA
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the shared file is. PDF to read, CSV to open in a spreadsheet (PLAN K2). */
enum class ReportFormat(val extension: String, val mime: String) {
    PDF("pdf", "application/pdf"),
    CSV("csv", "text/csv"),
}

/**
 * Writes one report to a file and opens Android's share sheet on it (R6, PDF added at K2).
 * False when the file could not be written (a full phone), so the screen can say so.
 *
 * ⚠ **Nothing leaves the phone from here.** Sika has no INTERNET permission and this does not
 * change that: the share sheet hands the file to whichever app Mutalib picks (WhatsApp, Gmail,
 * Files), and from that moment it is that app's to send. The warning before this runs says so.
 *
 * ⚠ **The old file is deleted before the new one is written.** The folder exists only to hold
 * the file being shared right now; leaving every past report lying in the cache would keep
 * names and amounts on disk long after the reason for them had gone.
 */
suspend fun shareReport(
    context: Context,
    summary: PeriodSummary,
    format: ReportFormat,
    /** PLAN I1: whether money-in labels and "Where it came from" go in the file. */
    labelMoneyIn: Boolean = false,
    /** PLAN W2-6: which accounts the report covers, named in the file, its name and the subject. */
    account: String = ReportCsv.ALL_ACCOUNTS,
): Boolean {
    val file = try {
        withContext(Dispatchers.IO) { write(context, summary, format, labelMoneyIn, account) }
    } catch (e: IOException) {
        Log.e(TAG, "share report: the file could not be written", e)
        return false
    }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = format.mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "${ReportCsv.TITLE}: ${summary.period.label} ($account)")
        // ⚠ ClipData as well as EXTRA_STREAM: the read grant travels on the clip, and without
        // it some apps receive the link to the file but are refused when they open it.
        clipData = ClipData.newRawUri(file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(send, "Share ${summary.period.label}").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },
    )
    return true
}

private fun write(
    context: Context,
    summary: PeriodSummary,
    format: ReportFormat,
    labelMoneyIn: Boolean,
    account: String,
): File {
    val today = LocalDate.now(ACCRA)
    val folder = File(context.cacheDir, "shared").apply { mkdirs() }
    folder.listFiles()?.forEach { it.delete() }
    val file = File(folder, ReportCsv.fileName(summary.period, today, format.extension, account))
    when (format) {
        ReportFormat.CSV -> file.writeText(
            ReportCsv.build(summary, ACCRA, today, labelMoneyIn, account),
            Charsets.UTF_8,
        )
        ReportFormat.PDF -> file.outputStream().use { out ->
            ReportPdf.write(ReportPdfContent.from(summary, ACCRA, today, labelMoneyIn, account), out)
        }
    }
    return file
}
