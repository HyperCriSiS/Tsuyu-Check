package moe.shizuku.apicheck

import org.junit.Assert.assertEquals
import org.junit.Test

class StringsTest {

    private val placeholder = Regex("%\\d\\\$[sd]")

    /** A missing one in the translation would crash or show the wrong value. */
    @Test
    fun translationHasTheSamePlaceholders() {
        val english = EnglishTexts.strings("values") - "app_name"
        val german = EnglishTexts.strings("values-de")
        assertEquals(english.keys, german.keys)
        for ((name, text) in english) {
            assertEquals(name, placeholder.findAll(text).map { it.value }.toSet(), placeholder.findAll(german.getValue(name)).map { it.value }.toSet())
        }
    }
}
