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
