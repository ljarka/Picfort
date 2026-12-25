package com.github.ljarka.picfort.ui.events

import kotlin.test.Test
import kotlin.test.assertEquals

class MapsAddressTest {
    @Test
    fun `a place becomes one search in Apple Maps`() {
        assertEquals(
            "https://maps.apple.com/?q=Kr%C3%B3tka%205,%20Bar%20%26%20Grill%20%2B%20gar%C3%A1%C5%BC%231",
            mapsAddress("Krótka 5, Bar & Grill + garáż#1"),
        )
    }
}
