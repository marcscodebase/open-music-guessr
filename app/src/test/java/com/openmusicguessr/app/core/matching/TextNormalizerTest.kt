package com.openmusicguessr.app.core.matching

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextNormalizerTest {

    @Test
    fun `lowercases folds accents and umlauts`() {
        assertEquals("beyonce", TextNormalizer.normalize("Beyoncé"))
        assertEquals("fur elise", TextNormalizer.normalize("Für Elise"))
        assertEquals("strasse", TextNormalizer.normalize("Straße"))
        assertEquals("motley crue", TextNormalizer.normalize("Mötley Crüe"))
    }

    @Test
    fun `strips remaster and version noise`() {
        assertEquals("machinehead", TextNormalizer.normalizeTitle("Machinehead - Remastered"))
        assertEquals("machinehead", TextNormalizer.normalizeTitle("Machinehead (Remastered 2011)"))
        assertEquals("purple rain", TextNormalizer.normalizeTitle("Purple Rain - Radio Edit"))
        assertEquals("song", TextNormalizer.normalizeTitle("Song [Single Version]"))
        assertEquals("song", TextNormalizer.normalizeTitle("Song (2019 Remaster)"))
    }

    @Test
    fun `removes featuring suffixes`() {
        assertEquals("under pressure", TextNormalizer.normalizeTitle("Under Pressure feat. David Bowie"))
        assertEquals("under pressure", TextNormalizer.normalizeTitle("Under Pressure ft. David Bowie"))
    }

    @Test
    fun `keeps meaningful bracketed content`() {
        assertEquals("song part two", TextNormalizer.normalizeTitle("Song (Part Two)"))
    }

    @Test
    fun `normalizes artist prefixes and ampersands`() {
        assertEquals("black crowes", TextNormalizer.normalizeArtist("The Black Crowes"))
        assertEquals("prince and the revolution", TextNormalizer.normalizeArtist("Prince & The Revolution"))
        assertEquals("simon and garfunkel", TextNormalizer.normalizeArtist("Simon und Garfunkel"))
    }

    @Test
    fun `AC DC variants collapse to the same artist`() {
        assertEquals(TextNormalizer.compactArtist("AC/DC"), TextNormalizer.compactArtist("ACDC"))
        assertEquals(TextNormalizer.compactArtist("AC/DC"), TextNormalizer.compactArtist("AC DC"))
    }

    @Test
    fun `tokens and jaccard`() {
        assertEquals(setOf("hells", "bells"), TextNormalizer.tokens("hells bells"))
        assertEquals(1.0, TextNormalizer.jaccard("hells bells", "hells bells"), 0.0)
        assertEquals(2.0 / 3.0, TextNormalizer.jaccard("hells bells", "hells bells live"), 0.0001)
        assertTrue(TextNormalizer.jaccard("hells bells", "purple rain") < 0.1)
    }

    @Test
    fun `blank input stays blank`() {
        assertEquals("", TextNormalizer.normalize(""))
        assertEquals("", TextNormalizer.normalize("   "))
    }
}
