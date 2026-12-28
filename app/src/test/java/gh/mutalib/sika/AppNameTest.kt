package gh.mutalib.sika

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The app is called Finotra, but its code still says Sika everywhere, so it is easy to write the old
 * name into a sentence by habit. Three headings in capitals were missed in the rename itself.
 */
class AppNameTest {

    @Test
    fun `no sentence in the app says Sika`() {
        val files = File("src/main/java").walk().filter { it.extension == "kt" }.toList()
        assertTrue("no source files found: the test would pass without looking", files.size > 100)
        val found = files.flatMap { file ->
            TEXT_OR_COMMENT.findAll(file.readText())
                .map { it.value }
                .filter { it.startsWith("\"") && OLD_NAME.containsMatchIn(it) && it !in HIDDEN }
                .map { "${file.name}: $it" }
        }
        assertEquals(emptyList<String>(), found)
    }

    private companion object {
        /** Comments are matched too, so that a quote inside one isn't mistaken for text. */
        val TEXT_OR_COMMENT = Regex("""//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\\n])*"""")
        val OLD_NAME = Regex("""\b(Sika|SIKA)\b""")

        /** The log tag, and the first line of every backup, which old files need. */
        val HIDDEN = setOf("\"Sika\"", "\"SIKA BACKUP\"")
    }
}
