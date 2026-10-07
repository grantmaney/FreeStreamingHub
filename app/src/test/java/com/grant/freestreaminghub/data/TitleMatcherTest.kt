package com.grant.freestreaminghub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleMatcherTest {

    private fun parsed(name: String) = TitleMatcher.parse(name).let { it.title to it.year }

    @Test
    fun parsesPlexStyleNames() {
        assertEquals("Dune" to 2021, parsed("Dune (2021).mkv"))
        assertEquals("Dune" to 2021, parsed("Dune (2021) - 4K.mkv"))
        assertEquals("Blade Runner 2049" to 2017, parsed("Blade Runner 2049 (2017).mp4"))
        assertEquals("2001 A Space Odyssey" to 1968, parsed("2001 A Space Odyssey (1968).mkv"))
    }

    @Test
    fun parsesReleaseStyleNames() {
        assertEquals("Dune Part Two" to 2024, parsed("Dune.Part.Two.2024.2160p.WEB-DL.DDP5.1.x265.mkv"))
        assertEquals("The Matrix" to 1999, parsed("The_Matrix_1999_1080p_BluRay.mkv"))
        assertEquals("Heat" to 1995, parsed("[YTS] Heat.1995.720p.mp4"))
        assertEquals("Arrival" to null, parsed("Arrival.1080p.BluRay.x264.mkv"))
    }

    @Test
    fun aTitleThatIsAYearHasNoYear() {
        assertEquals("1917" to null, parsed("1917.mkv"))
        assertEquals("1917" to 2019, parsed("1917 (2019).mkv"))
    }

    @Test
    fun titleWordsThatLookLikeTagsSurvive() {
        assertEquals("Charlotte's Web" to null, parsed("Charlotte's Web.mkv"))
    }

    @Test
    fun episodesAreSpotted() {
        assertTrue(TitleMatcher.parse("Severance.S02E03.1080p.mkv").isEpisode)
        assertTrue(TitleMatcher.parse("The Office 3x07.mp4").isEpisode)
        assertFalse(TitleMatcher.parse("Dune (2021).mkv").isEpisode)
    }

    @Test
    fun normalizeIgnoresCasePunctuationAccentsAndLeadingThe() {
        assertEquals(TitleMatcher.normalize("Amélie"), TitleMatcher.normalize("Amelie"))
        assertEquals(TitleMatcher.normalize("Schindler's List"), TitleMatcher.normalize("Schindlers.List"))
        assertEquals(TitleMatcher.normalize("The Matrix"), TitleMatcher.normalize("Matrix, The"))
        assertEquals(TitleMatcher.normalize("Fast & Furious"), TitleMatcher.normalize("Fast and Furious"))
        assertEquals(TitleMatcher.normalize("Spider-Man: No Way Home"), TitleMatcher.normalize("Spider Man No Way Home"))
    }

    @Test
    fun yearsMustAgreeWithinOne() {
        val dune2021 = TitleMatcher.parse("Dune (2021).mkv")
        assertTrue(TitleMatcher.isMovieMatch(dune2021, listOf("Dune"), 2021))
        assertTrue(TitleMatcher.isMovieMatch(dune2021, listOf("Dune"), 2022))
        assertFalse("the 1984 film isn't the 2021 one", TitleMatcher.isMovieMatch(dune2021, listOf("Dune"), 1984))
        assertTrue("no year in the file name: the title decides", TitleMatcher.isMovieMatch(TitleMatcher.parse("Arrival.1080p.mkv"), listOf("Arrival"), 2016))
    }

    @Test
    fun episodesNeverMatchMovies() {
        assertFalse(TitleMatcher.isMovieMatch(TitleMatcher.parse("Dune.S01E01.mkv"), listOf("Dune"), 2021))
    }

    @Test
    fun originalTitlesMatchToo() {
        val file = TitleMatcher.parse("Le Fabuleux Destin d'Amelie Poulain (2001).mkv")
        assertTrue(TitleMatcher.isMovieMatch(file, listOf("Amélie", "Le Fabuleux Destin d'Amélie Poulain"), 2001))
    }

    // ---- TV episodes ----

    private fun episode(path: String) = TitleMatcher.parseEpisode(path)

    @Test
    fun readsSeasonAndEpisodeTags() {
        assertEquals(2, episode("/TV/Severance.S02E03.1080p.mkv")!!.season)
        assertEquals(3..3, episode("/TV/Severance.S02E03.1080p.mkv")!!.episodes)
        assertEquals(3..3, episode("/TV/Severance - s2e3 - Who Is Alive.mkv")!!.episodes)
        assertEquals(7..7, episode("/TV/The Office (US) - 3x07.mkv")!!.episodes)
        assertEquals(1..2, episode("/TV/Lost.S01E01E02.mkv")!!.episodes)
        assertEquals(1..2, episode("/TV/Lost.S01E01-E02.Pilot.mkv")!!.episodes)
    }

    @Test
    fun resolutionsAndCodecsAreNotEpisodeTags() {
        assertNull(episode("/Movies/Heat.1995.1920x1080.mkv"))
        assertNull(episode("/Movies/Dune (2021).x264.mkv"))
        assertEquals(3..3, episode("/TV/Severance.S02E03.1920x1080.x264.mkv")!!.episodes)
    }

    @Test
    fun readsTheShowFromTheFileNameOrItsFolder() {
        assertEquals(listOf("Severance" to null), episode("/Severance.S02E03.mkv")!!.names)
        // Only the folders name the show: skip "Season 2" and use "Severance (2022)".
        assertEquals(listOf("Severance" to 2022), episode("/TV/Severance (2022)/Season 2/S02E03.mkv")!!.names)
        assertEquals(
            listOf("Doctor Who" to null, "Doctor Who" to 2005),
            episode("/TV/Doctor Who (2005)/Series 01/Doctor.Who.S01E01.mkv")!!.names,
        )
        assertEquals("The Office", episode("/TV/The Office (US)/S03/The Office (US) - 3x07.mkv")!!.names.first().first)
    }

    @Test
    fun showYearsMustAgreeWithinOne() {
        val newWho = episode("/TV/Doctor Who (2005)/Series 01/Doctor.Who.S01E01.mkv")!!
        assertTrue(TitleMatcher.isShowMatch(newWho, listOf("Doctor Who"), 2005))
        assertFalse("the 2005 files aren't the 1963 series", TitleMatcher.isShowMatch(newWho, listOf("Doctor Who"), 1963))
        assertFalse(TitleMatcher.isShowMatch(newWho, listOf("Torchwood"), 2006))
    }

    @Test
    fun episodeMatchesMapsEveryEpisodeOfTheShow() {
        val videos = listOf(
            IndexedVideo("a", "Severance.S01E01.720p.mkv", "/TV/Severance/Season 1/Severance.S01E01.720p.mkv", size = 1_000),
            IndexedVideo("b", "Severance.S01E01.2160p.mkv", "/TV/Severance/Season 1/Severance.S01E01.2160p.mkv", size = 9_000),
            IndexedVideo("c", "S02E03.mkv", "/TV/Severance (2022)/Season 2/S02E03.mkv", size = 2_000),
            IndexedVideo("d", "Lost.S01E01E02.mkv", "/TV/Lost/Lost.S01E01E02.mkv", size = 5_000),
            IndexedVideo("e", "Severance (2022).mkv", "/Movies/Severance (2022).mkv", size = 7_000),
        )

        val severance = TitleMatcher.episodeMatches(videos, listOf("Severance"), 2022)

        assertEquals(setOf(1 to 1, 2 to 3), severance.keys)
        assertEquals("the biggest copy wins", "b", severance[1 to 1]?.url)
        assertEquals("c", severance[2 to 3]?.url)
        assertEquals(setOf(1 to 1, 1 to 2), TitleMatcher.episodeMatches(videos, listOf("Lost"), 2004).keys)
    }

    @Test
    fun bestMatchPrefersExactYearThenTheBiggestFile() {
        val videos = listOf(
            IndexedVideo("u1", "Dune.2022.720p.mkv", "/a", size = 9_000),
            IndexedVideo("u2", "Dune (2021).mkv", "/b", size = 2_000),
            IndexedVideo("u3", "Dune.2021.2160p.mkv", "/c", size = 8_000),
            IndexedVideo("u4", "Dune (1984).mkv", "/d", size = 99_000),
            IndexedVideo("u5", "Arrival.mkv", "/e", size = 5_000),
        )
        assertEquals("u3", TitleMatcher.bestMovieMatch(videos, listOf("Dune"), 2021)?.url)
        assertEquals("u4", TitleMatcher.bestMovieMatch(videos, listOf("Dune"), 1984)?.url)
        assertNull(TitleMatcher.bestMovieMatch(videos, listOf("Heat"), 1995))
    }
}
