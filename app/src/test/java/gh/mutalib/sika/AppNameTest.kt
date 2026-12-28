package gh.mutalib.sika

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Words the app must not show. Its code still says Sika and "texts" everywhere, so it is easy to write
 * either into a sentence by habit: three headings in capitals were missed in the rename itself.
 */
class AppNameTest {

    @Test
    fun `no sentence in the app says Sika`() {
        assertEquals(emptyList<String>(), sentencesWith(OLD_NAME).filter { it.substringAfter(": ") !in HIDDEN })
    }

    /** The wording rule: SMS rather than text, and how money was spent, not where it went. */
    @Test
    fun `sentences say SMS, not texts, and how money was spent, not where it went`() {
        assertEquals(emptyList<String>(), sentencesWith(OLD_WORDS))
    }

    /** Every quoted sentence in the app's code that matches, as "File.kt: sentence". */
    private fun sentencesWith(words: Regex): List<String> {
        val files = File("src/main/java").walk().filter { it.extension == "kt" }.toList()
        assertTrue("no source files found: the test would pass without looking", files.size > 100)
        return files.flatMap { file ->
            TEXT_OR_COMMENT.findAll(file.readText())
                .map { it.value }
                .filter { it.startsWith("\"") && words.containsMatchIn(it) }
                .map { "${file.name}: $it" }
        }
    }

    private companion object {
        /** Comments are matched too, so that a quote inside one isn't mistaken for text. */
        val TEXT_OR_COMMENT = Regex("""//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\\n])*"""")
        val OLD_NAME = Regex("""\b(Sika|SIKA)\b""")

        /** Not `text/csv`, a file type, nor `${line.texts}`, a value in the code. TEXT in capitals is also SQL. */
        val OLD_WORDS = Regex("""(?<![\w$.])([Tt]exts?\b(?!/)|TEXTS\b|THE TEXT\b)|\bwhere (it|your money|the money) went\b""")

        /** The log tag, and the first line of every backup, which old files need. */
        val HIDDEN = setOf("\"Sika\"", "\"SIKA BACKUP\"")
    }
}
