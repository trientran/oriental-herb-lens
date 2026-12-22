package com.uri.lee.dl.domain.model

import com.uri.lee.dl.testing.fakes.species
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpeciesNamesTest {

    private val ginger = species(1, "Zingiber officinale", vi = listOf("Gừng"), en = listOf("Ginger"))
        .copy(otherNames = mapOf("zh" to listOf("姜", "生姜"), "pt" to listOf("Gengibre")))
    private val vietnameseOnly = species(2, "Abelmoschus crinitus", vi = listOf("Bụp tóc"))

    @Test
    fun `a species is named in the reader's language with the English name under it`() {
        assertEquals("姜", ginger.displayName("zh"))
        assertEquals("Ginger", ginger.otherName("zh"))
        assertEquals("Gừng", ginger.displayName("vi"))
        assertEquals("Ginger", ginger.otherName("vi"))
    }

    @Test
    fun `readers of English see no second name`() {
        assertEquals("Ginger", ginger.displayName("en"))
        assertNull(ginger.otherName("en"))
    }

    @Test
    fun `without a name in the reader's language the English one is shown once and then the scientific one`() {
        assertEquals("Ginger", ginger.displayName("fr"))
        assertNull(ginger.otherName("fr"))
        assertEquals("Abelmoschus crinitus", vietnameseOnly.displayName("en"))
        assertNull(vietnameseOnly.otherName("en"))
    }

    @Test
    fun `Chinese and Portuguese variants stand in for each other`() {
        assertEquals("姜", ginger.displayName("zh-Hant"))
        assertEquals("Gengibre", ginger.displayName("pt-BR"))
    }

    @Test
    fun `names are listed in the reader's language and in English`() {
        assertEquals(listOf("zh", "en"), NameLanguages.shownTo("zh"))
        assertEquals(listOf("en"), NameLanguages.shownTo("en"))
    }
}
