package com.openmusicguessr.app.core.hitster

import com.openmusicguessr.app.core.model.HitsterQrCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HitsterQrParserTest {

    @Test
    fun `parses modern hitster url with language sku and card number`() {
        val parsed = HitsterQrParser.parse("http://www.hitstergame.com/de/aaaa0039/00001")
        assertEquals(
            HitsterQrCode.HitsterCardRef(lang = "de", sku = "aaaa0039", cardNumber = "00001"),
            parsed,
        )
    }

    @Test
    fun `parses modern url with uppercase host and trailing slash query fragment`() {
        val parsed = HitsterQrParser.parse(
            "HTTPS://WWW.HITSTERGAME.COM/DE/AAAA0039/308/?utm=qr#top",
        )
        assertEquals(
            HitsterQrCode.HitsterCardRef(lang = "de", sku = "aaaa0039", cardNumber = "00308"),
            parsed,
        )
    }

    @Test
    fun `parses legacy language url and maps region to original sku`() {
        val parsed = HitsterQrParser.parse("https://hitstergame.com/de/00308")
        assertEquals(
            HitsterQrCode.HitsterCardRef(lang = "de", sku = "aaaa0002", cardNumber = "00308"),
            parsed,
        )
    }

    @Test
    fun `parses legacy language url for every mapped region`() {
        assertEquals("aaaa0001", (HitsterQrParser.parse("https://hitstergame.com/nl/1") as HitsterQrCode.HitsterCardRef).sku)
        assertEquals("aaaa0005", (HitsterQrParser.parse("https://hitstergame.com/en/1") as HitsterQrCode.HitsterCardRef).sku)
        assertEquals("aaac0001", (HitsterQrParser.parse("https://hitstergame.com/it/1") as HitsterQrCode.HitsterCardRef).sku)
        assertEquals("aaae0003", (HitsterQrParser.parse("https://hitstergame.com/hu/1") as HitsterQrCode.HitsterCardRef).sku)
    }

    @Test
    fun `parses legacy pure numeric url with default region`() {
        val parsed = HitsterQrParser.parse(
            "https://hitstergame.com/00058",
            defaultLang = "de",
            defaultSku = "aaaa0002",
        )
        assertEquals(
            HitsterQrCode.HitsterCardRef(lang = "de", sku = "aaaa0002", cardNumber = "00058"),
            parsed,
        )
    }

    @Test
    fun `uses requested default region for numeric codes`() {
        val parsed = HitsterQrParser.parse(
            "https://hitstergame.com/58",
            defaultLang = "nl",
            defaultSku = "aaaa0001",
        ) as HitsterQrCode.HitsterCardRef
        assertEquals("nl", parsed.lang)
        assertEquals("aaaa0001", parsed.sku)
        assertEquals("00058", parsed.cardNumber)
    }

    @Test
    fun `parses spotify web url and uri`() {
        assertEquals(
            HitsterQrCode.DirectSpotifyRef("3MjrueDQKVr6xDDseZwhEd"),
            HitsterQrParser.parse("https://open.spotify.com/track/3MjrueDQKVr6xDDseZwhEd?si=abc"),
        )
        assertEquals(
            HitsterQrCode.DirectSpotifyRef("3MjrueDQKVr6xDDseZwhEd"),
            HitsterQrParser.parse("spotify:track:3MjrueDQKVr6xDDseZwhEd"),
        )
        assertEquals(
            HitsterQrCode.DirectSpotifyRef("3MjrueDQKVr6xDDseZwhEd"),
            HitsterQrParser.parse("https://open.spotify.com/intl-de/track/3MjrueDQKVr6xDDseZwhEd"),
        )
    }

    @Test
    fun `parses custom app uri with escaped characters`() {
        val parsed = HitsterQrParser.parse(
            "openmusicguessr://track?artist=AC%2FDC&title=Hells%20Bells&year=1980",
        )
        assertEquals(
            HitsterQrCode.DirectTrackRef(title = "Hells Bells", artist = "AC/DC", year = 1980),
            parsed,
        )
    }

    @Test
    fun `parses custom json qr payload`() {
        val parsed = HitsterQrParser.parse("""{"title":"Hells Bells","artist":"AC/DC","year":1980}""")
        assertEquals(
            HitsterQrCode.DirectTrackRef(title = "Hells Bells", artist = "AC/DC", year = 1980),
            parsed,
        )
    }

    @Test
    fun `custom json without year and numeric year string are tolerated`() {
        val noYear = HitsterQrParser.parse("""{"title":"Song","artist":"Artist"}""")
        assertEquals(HitsterQrCode.DirectTrackRef("Song", "Artist", null), noYear)

        val stringYear = HitsterQrParser.parse("""{"title":"Song","artist":"Artist","year":"1999"}""")
        assertEquals(HitsterQrCode.DirectTrackRef("Song", "Artist", 1999), stringYear)
    }

    @Test
    fun `normalizes unpadded card numbers`() {
        listOf("1", "001", "00001").forEach { number ->
            val parsed = HitsterQrParser.parse("https://hitstergame.com/de/aaaa0039/$number")
                as HitsterQrCode.HitsterCardRef
            assertEquals("00001", parsed.cardNumber)
        }
    }

    @Test
    fun `accepts bare numeric manual input`() {
        val parsed = HitsterQrParser.parse("42")
        assertEquals(
            HitsterQrCode.HitsterCardRef(lang = "de", sku = "aaaa0002", cardNumber = "00042"),
            parsed,
        )
    }

    @Test
    fun `rejects malformed and unsupported payloads`() {
        assertNull(HitsterQrParser.parse(""))
        assertNull(HitsterQrParser.parse("   "))
        assertNull(HitsterQrParser.parse("https://example.com/de/aaaa0039/1"))
        assertNull(HitsterQrParser.parse("https://hitstergame.com/de/aaaa0039/"))
        assertNull(HitsterQrParser.parse("https://hitstergame.com/de/aaaa0039/not-a-number"))
        assertNull(HitsterQrParser.parse("openmusicguessr://track?title=OnlyTitle"))
        assertNull(HitsterQrParser.parse("""{"title":"No artist"}"""))
        assertNull(HitsterQrParser.parse("not a qr code"))
        assertNull(HitsterQrParser.parse("spotify:track:tooshort"))
    }
}
