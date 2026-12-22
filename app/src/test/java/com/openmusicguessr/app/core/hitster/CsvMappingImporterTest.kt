package com.openmusicguessr.app.core.hitster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CsvMappingImporterTest {

    private fun asset(name: String): String =
        File("src/main/assets/hitster_mappings/$name").readText(Charsets.UTF_8)

    @Test
    fun `imports all 308 hitster deutschland rock cards`() {
        val edition = CsvMappingImporter.parseEdition(
            csvText = asset("hitster-de-aaaa0039.csv"),
            fileName = "hitster-de-aaaa0039.csv",
            displayName = "Hitster Deutschland Rock",
        )
        assertNotNull(edition)
        val cards = requireNotNull(edition).cards
        assertEquals(308, cards.size)
        assertEquals("aaaa0039", edition.sku)
        assertEquals("de", edition.language)
        assertEquals("Hitster Deutschland Rock", edition.name)

        val first = cards.first { it.cardNumber == "00001" }
        assertEquals("Hells Bells", first.title)
        assertEquals("AC/DC", first.artist)
        assertEquals(1980, first.year)
        assertEquals("AUAP08000041", first.isrc)

        val last = cards.first { it.cardNumber == "00308" }
        assertEquals("00308", last.cardNumber)

        assertTrue(cards.all { it.cardNumber.length == 5 })
        assertTrue(cards.all { it.title.isNotBlank() && it.artist.isNotBlank() })
    }

    @Test
    fun `parses quoted fields containing commas and escaped quotes`() {
        val csv = "Card#,Title,Artist,Year,ISRC\r\n" +
            "1,\"Hello, Goodbye\",\"The Beatles\",1967,GBP070100001\r\n" +
            "2,\"Say \"\"Yes\"\"\",\"Artist, The\",, \r\n"
        val cards = CsvMappingImporter.parseCards(csv, fileName = "hitster-de-aaaa0039.csv")
        assertEquals(2, cards.size)
        assertEquals("Hello, Goodbye", cards[0].title)
        assertEquals("The Beatles", cards[0].artist)
        assertEquals(1967, cards[0].year)
        assertEquals("Say \"Yes\"", cards[1].title)
        assertEquals("Artist, The", cards[1].artist)
        assertEquals(null, cards[1].year)
        assertEquals(null, cards[1].isrc)
    }

    @Test
    fun `matches columns by header name regardless of order and case`() {
        val csv = "artist,TITLE,year,card#\n" +
            "Prince,Purple Rain,1984,7\n"
        val cards = CsvMappingImporter.parseCards(csv, fileName = "hitster-de-aaaa0039.csv")
        assertEquals(1, cards.size)
        assertEquals("Purple Rain", cards[0].title)
        assertEquals("Prince", cards[0].artist)
        assertEquals("00007", cards[0].cardNumber)
        assertEquals(1984, cards[0].year)
    }

    @Test
    fun `tolerates missing optional columns and empty rows`() {
        val csv = "Card#,Title,Artist\n" +
            "1,Song,Artist\n" +
            "\n" +
            "2,,MissingArtist\n" +
            "3,Another,Artist\n"
        val cards = CsvMappingImporter.parseCards(csv, fileName = "custom.csv", fallbackSku = "aaaa0039")
        assertEquals(2, cards.size)
        assertEquals("aaaa0039", cards[0].sku)
        assertEquals(null, cards[0].year)
        assertEquals(null, cards[0].isrc)
    }

    @Test
    fun `deduplicates repeated card numbers`() {
        val csv = "Card#,Title,Artist,Year\n1,First,Artist,2000\n1,Second,Artist,2001\n"
        val cards = CsvMappingImporter.parseCards(csv, fileName = "hitster-de.csv")
        assertEquals(1, cards.size)
        assertEquals("First", cards[0].title)
    }

    @Test
    fun `parses playlists index`() {
        val playlists = CsvMappingImporter.parsePlaylists(asset("playlists.csv"))
        assertEquals(19, playlists.size)
        val rock = playlists.first { it.fileName == "hitster-de-aaaa0039.csv" }
        assertEquals("Hitster Deutschland Rock", rock.gameName)
    }

    @Test
    fun `derives sku and language from filenames`() {
        assertEquals("aaaa0039", CsvMappingImporter.deriveSku("hitster-de-aaaa0039.csv"))
        assertEquals("aaaa0002", CsvMappingImporter.deriveSku("hitster-de.csv"))
        assertEquals("aaaa0004", CsvMappingImporter.deriveSku("hitster-fr.csv"))
        assertEquals("aaaa0001", CsvMappingImporter.deriveSku("hitster-nl.csv"))
        assertEquals("de", CsvMappingImporter.deriveLanguage("hitster-de.csv"))
        assertEquals("nordics", CsvMappingImporter.deriveLanguage("hitster-nordics.csv"))
    }

    @Test
    fun `parses custom json array import`() {
        val json = """[
            {"title":"Hells Bells","artist":"AC/DC","year":1980},
            {"title":"Purple Rain","artist":"Prince","year":1984,"cardNumber":"7"}
        ]"""
        val edition = CsvMappingImporter.parseCustomJson(json, sku = "custom", name = "Party")
        assertNotNull(edition)
        val cards = requireNotNull(edition).cards
        assertEquals(2, cards.size)
        assertEquals("00001", cards[0].cardNumber)
        assertEquals("00007", cards[1].cardNumber)
        assertEquals("custom", cards[0].sku)
    }

    @Test
    fun `returns null for empty or unparseable imports`() {
        assertEquals(null, CsvMappingImporter.parseEdition("", "empty.csv"))
        assertEquals(null, CsvMappingImporter.parseEdition("Card#,Title,Artist\n", "empty.csv"))
        assertEquals(null, CsvMappingImporter.parseCustomJson("not json"))
        assertEquals(null, CsvMappingImporter.parseCustomJson("[]"))
    }
}
