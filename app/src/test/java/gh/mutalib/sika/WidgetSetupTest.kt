package gh.mutalib.sika

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN W1 and W3 — the home-screen cards' Android side, read straight from the files: what the
 * manifest allows, whose colours they use, and that every save redraws them.
 */
class WidgetSetupTest {

    /** Each card and the file that tells Android about it. */
    private val cards = mapOf(
        "SikaWidget" to "widget_sika_info",
        "WeekWidget" to "widget_week_info",
        "OneTapWidget" to "widget_onetap_info",
        "SquareWidget" to "widget_square_info",
    )

    /** Only the receiver and its meta-data: no permission, and nothing anyone else can call. */
    @Test
    fun `the manifest gains no permission and an unexported receiver`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val permissions = Regex("""uses-permission\s+android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toSet()
        assertEquals(
            setOf(
                "android.permission.READ_SMS", "android.permission.RECEIVE_SMS",
                "android.permission.POST_NOTIFICATIONS", "android.permission.RECEIVE_BOOT_COMPLETED",
            ),
            permissions,
        )
        assertFalse(manifest.contains("android.permission.INTERNET\""))
        cards.forEach { (card, info) ->
            val receiver = receiver(manifest, card).substringBefore("</receiver>")
            assertTrue(card, receiver.contains("android:exported=\"false\""))
            assertTrue(card, receiver.contains("android.appwidget.action.APPWIDGET_UPDATE"))
            assertTrue(card, receiver.contains("@xml/$info\""))
        }
        // The one-tap buttons write to the ledger, so nobody else may press them.
        val buttons = receiver(manifest, "OneTapReceiver").substringBefore("/>")
        assertTrue(buttons.contains("android:exported=\"false\""))
    }

    private fun receiver(manifest: String, name: String): String {
        assertTrue("$name is not in the manifest", manifest.contains("android:name=\".widget.$name\""))
        return manifest.substringAfter("android:name=\".widget.$name\"")
    }

    /** A card in the manifest that `refresh` forgets would only change once an hour. */
    @Test
    fun `every card is redrawn after a save`() {
        val list = File("src/main/java/gh/mutalib/sika/widget/SikaWidget.kt").readText()
            .substringAfter("val CARDS = listOf(").substringBefore("\n")
        assertEquals(cards.keys, Regex("""(\w+)\(\)""").findAll(list).map { it.groupValues[1] }.toSet())
    }

    @Test
    fun `the widget asks for updates no more than Android allows, and only on the home screen`() {
        cards.values.forEach { name ->
            val info = File("src/main/res/xml/$name.xml").readText()
            val period = Regex("""updatePeriodMillis="(\d+)"""").find(info)!!.groupValues[1].toLong()
            assertTrue("Android ignores anything under 30 minutes", period >= 30 * 60 * 1000L)
            // Exactly home_screen: no "keyguard" (lock screen) category.
            val category = Regex("""android:widgetCategory="([^"]+)"""").find(info)!!.groupValues[1]
            assertEquals(name, "home_screen", category)
        }
    }

    /** Colour is his: each widget colour must be an exact copy of a value in Color.kt. */
    @Test
    fun `every widget colour is an existing theme colour`() {
        val kt = File("src/main/java/gh/mutalib/sika/ui/theme/Color.kt").readText()
        fun palette(name: String): Map<String, String> =
            Regex("""(\w+) = Color\(0x([0-9A-Fa-f]{8})\)""")
                .findAll(kt.substringAfter("val $name = SikaColors(").substringBefore("\n)"))
                .associate { it.groupValues[1] to "#" + it.groupValues[2].uppercase() }
        fun xml(path: String): Map<String, String> =
            Regex("""<color name="(widget_\w+)">(#[0-9A-Fa-f]{8})</color>""")
                .findAll(File(path).readText())
                .associate { it.groupValues[1] to it.groupValues[2].uppercase() }
        val tokens = mapOf(
            "widget_surface" to "surface", "widget_text" to "text", "widget_text_muted" to "textMuted", "widget_warn" to "warn",
            "widget_accent" to "accent", "widget_border" to "border",
        )
        listOf("src/main/res/values/colors.xml" to "SikaLight", "src/main/res/values-night/colors.xml" to "SikaDark").forEach { (path, name) ->
            val colours = xml(path)
            val theme = palette(name)
            assertEquals(path, tokens.keys, colours.keys)
            tokens.forEach { (res, token) -> assertEquals("$path $res vs $name.$token", theme[token], colours[res]) }
        }
    }

    /** The see-through tints are the same colours with an alpha, never a hex of their own. */
    @Test
    fun `no card draws a colour of its own`() {
        val res = File("src/main/res")
        val files = listOf("color", "drawable", "layout").flatMap { folder ->
            File(res, folder).listFiles { f -> f.name.startsWith("widget_") }!!.toList()
        } + File(res, "values/widget_styles.xml")
        assertTrue("found only ${files.size} card files", files.size > 10)
        files.forEach { assertFalse("${it.name} has a hex colour", Regex("""#[0-9A-Fa-f]{6}""").containsMatchIn(it.readText())) }
    }

    /** Every place that saves something the card shows pushes a fresh card. */
    @Test
    fun `every save the widget shows refreshes it`() {
        listOf(
            "sms/SmsIngest.kt", "sms/Sweeper.kt", "notify/CategoryReplyReceiver.kt", "widget/OneTapReceiver.kt",
            "ui/home/HomeViewModel.kt", "ui/cash/CashViewModel.kt", "ui/debts/DebtsViewModel.kt",
            "data/BackupIo.kt", "ui/settings/SettingsViewModel.kt",
        ).forEach { path ->
            val file = File("src/main/java/gh/mutalib/sika/$path")
            assertTrue("missing ${file.absolutePath}", file.exists())
            assertTrue("$path doesn't refresh the widget", file.readText().contains("SikaWidget.refresh("))
        }
        // HomeViewModel: a category chosen, a split saved, remembered money filed, and (PLAN
        // W2-4 / W2-5) "Count it" on a greyed bank debit and "Not a move".
        val vm = File("src/main/java/gh/mutalib/sika/ui/home/HomeViewModel.kt").readText()
        assertEquals(5, Regex("""SikaWidget\.refresh\(""").findAll(vm).count())
    }

    /** Sacred Rule 1, again: the widget never touches the network. */
    @Test
    fun `the widget code has no network in it`() {
        val main = File("src/main/java/gh/mutalib/sika")
        val cards = File(main, "widget").listFiles()!!.toList()
        (cards + listOf("WidgetFigures.kt", "OneTap.kt", "HomeFigures.kt").map { File(main, "ledger/$it") }).forEach { file ->
            listOf("java.net", "HttpURLConnection", "okhttp", "Socket").forEach { word ->
                assertFalse("${file.name} mentions $word", file.readText().contains(word))
            }
        }
    }
}
