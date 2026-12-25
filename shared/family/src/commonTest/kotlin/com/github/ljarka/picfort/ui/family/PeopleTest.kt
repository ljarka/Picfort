package com.github.ljarka.picfort.ui.family

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json

class PeopleTest {
    private fun names(raw: String) = parseNamedPeople(raw, "http://nas", Json).map { it.name }

    @Test
    fun aPageThatIsNotImmichIsAnErrorAndNotAnEmptyLibrary() {
        assertEquals(emptyList(), names("""{"people":[]}"""))
        assertFailsWith<IllegalArgumentException> { names("<html>") }
        assertFailsWith<IllegalArgumentException> { names("<html><body>Welcome to the hotel</body></html>") }
    }
}
