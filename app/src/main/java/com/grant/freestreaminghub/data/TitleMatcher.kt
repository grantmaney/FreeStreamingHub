package com.grant.freestreaminghub.data

import java.text.Normalizer
import kotlin.math.abs

/** What a video file's name says it is: "Dune.2021.1080p.BluRay.x264.mkv" → ("Dune", 2021). */
data class ParsedName(val title: String, val year: Int?, val isEpisode: Boolean)

/**
 * Matches files on the drive to TMDB titles by name. Handles the two common naming styles:
 * Plex/Jellyfin ("Dune (2021).mkv", "Dune (2021) - 4K.mkv") and release names
 * ("Dune.Part.Two.2024.2160p.WEB-DL.mkv").
 */
object TitleMatcher {
    /** A plausible film year as its own token: "(2021)", ".2021.", " 2021 ", "[2021]". */
    private val YEAR = Regex("""(?<![^\s.(\[_-])(19\d{2}|20\d{2})(?![^\s.)\]_-])""")

    /** S01E02, s1e2, 1x02: a TV episode, which never matches a movie. */
    private val EPISODE = Regex("""(?i)\bS\d{1,2}\s?E\d{1,3}\b|\b\d{1,2}x\d{2,3}\b""")

    /** Where the title ends in a release name with no year: quality, source, and codec tags. */
    private val JUNK = Regex(
        """(?i)\b(2160p|1080p|720p|480p|4k|uhd|hdr|bluray|blu-ray|brrip|bdrip|webrip|web-dl|hdtv|dvdrip|remux|""" +
            """x264|x265|h\.?264|h\.?265|hevc|xvid|aac|ac3|dts|proper|repack|extended|unrated|imax)\b""",
    )

    fun parse(fileName: String): ParsedName {
        val base = fileName.substringBeforeLast('.', fileName)
        val isEpisode = EPISODE.containsMatchIn(base)
        // The last year-like token that isn't the very start: "2001 A Space Odyssey (1968)" → 1968,
        // and "1917.mkv" is the film 1917 with no year.
        val year = YEAR.findAll(base).lastOrNull { it.range.first > 0 }
        val titlePart = when {
            year != null -> base.substring(0, year.range.first)
            else -> JUNK.find(base)?.let { base.substring(0, it.range.first) } ?: base
        }
        val title = titlePart
            .replace(Regex("""\[[^\]]*]"""), " ") // "[YTS]" and other bracketed tags
            .replace('.', ' ').replace('_', ' ')
            .trim(' ', '-', '(', '[')
            .replace(Regex("""\s+"""), " ")
        return ParsedName(title, year?.value?.toInt(), isEpisode)
    }

    /** "The Lord of the Rings: The Return of the King" → "lord of the rings the return of the king". */
    fun normalize(title: String): String {
        val plain = Normalizer.normalize(title, Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "") // é → e
        return plain.lowercase()
            .replace("&", " and ")
            .replace(Regex("""['’]"""), "") // "Schindler's" and "Schindlers" match
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()
            .removePrefix("the ")
            .removeSuffix(" the") // "Matrix, The"
    }

    /**
     * True if [file] is the movie called any of [titles] from [year]. A year in the file name must be
     * within one of TMDB's (release dates differ by country), so remakes don't mix up.
     */
    fun isMovieMatch(file: ParsedName, titles: List<String>, year: Int?): Boolean {
        if (file.isEpisode || file.title.isBlank()) return false
        val name = normalize(file.title)
        if (titles.none { normalize(it) == name }) return false
        return file.year == null || year == null || abs(file.year - year) <= 1
    }

    // ---- TV episodes ----

    /** S01E02, s1e2, S01E01E02 / S01E01-E02 (a double episode). Group 3 is the last episode of a range. */
    private val SXXEYY = Regex("""(?i)(?<![a-z0-9])S(\d{1,2})[\s._-]?E(\d{1,3})(?:[\s._-]*E(\d{1,3}))?(?![0-9])""")

    /** 1x02, 3x07 (season x episode). */
    private val NXNN = Regex("""(?i)(?<![a-z0-9])(\d{1,2})x(\d{2,3})(?![0-9])""")

    /** Folders that only group episodes: "Season 2", "Series 02", "S02", "Specials". */
    private val SEASON_FOLDER = Regex("""(?i)^(season|series|staffel|saison)[\s._-]*\d+$|^s\d{1,2}$|^specials$""")

    /** Country tags Sonarr adds to tell shows apart: "The Office (US)". TMDB leaves them out. */
    private val COUNTRY_TAG = Regex("""\s*\((US|UK|AU|NZ|CA)\)\s*$""", RegexOption.IGNORE_CASE)

    /**
     * An episode file: which season and episode(s), plus the show name (and year) as the file name
     * and its show folder each say. [names] has one or two entries; either one may match the show.
     */
    data class ParsedEpisode(val season: Int, val episodes: IntRange, val names: List<Pair<String, Int?>>)

    /** Reads an episode file at [path] (decoded, e.g. "/TV/Severance (2022)/Season 2/S02E03.mkv"); null if it isn't one. */
    fun parseEpisode(path: String): ParsedEpisode? {
        val segments = path.split('/').filter { it.isNotEmpty() }
        val base = segments.lastOrNull()?.substringBeforeLast('.') ?: return null
        val sxe = SXXEYY.find(base)
        val tag = sxe ?: NXNN.find(base) ?: return null
        val season = tag.groupValues[1].toInt()
        val first = tag.groupValues[2].toInt()
        val last = sxe?.groupValues?.get(3)?.toIntOrNull()?.takeIf { it in first..first + 3 } ?: first

        val names = buildList {
            // The show name before the tag in the file name: "Severance - S02E03" → "Severance".
            titleAndYear(base.substring(0, tag.range.first))?.let(::add)
            // The nearest folder that isn't a season folder: ".../Severance (2022)/Season 2/" → "Severance", 2022.
            segments.dropLast(1).lastOrNull { !SEASON_FOLDER.matches(it.trim()) }?.let { titleAndYear(it) }?.let(::add)
        }
        return ParsedEpisode(season, first..last, names)
    }

    /** "Severance (2022) - " → ("Severance", 2022); "The.Office.(US)." → ("The Office", null); blank → null. */
    private fun titleAndYear(text: String): Pair<String, Int?>? {
        val parsed = parse("$text.x") // parse() drops the last ".extension"; give it a dummy one.
        val title = parsed.title.trim(' ', '-').replace(COUNTRY_TAG, "")
        return title.takeIf { it.isNotBlank() }?.let { it to parsed.year }
    }

    /**
     * True if [episode] belongs to the show called any of [titles], first aired in [year].
     * At least one of its names must match; if a matching name has a year, it must be within one
     * of [year] (so "Doctor Who (2005)" files don't show up on the 1963 series).
     */
    fun isShowMatch(episode: ParsedEpisode, titles: List<String>, year: Int?): Boolean {
        val wanted = titles.map(::normalize).toSet()
        val matching = episode.names.filter { (name, _) -> normalize(name) in wanted }
        if (matching.isEmpty()) return false
        val years = matching.mapNotNull { it.second }
        return years.isEmpty() || year == null || years.any { abs(it - year) <= 1 }
    }

    /**
     * Every episode of a show found among [videos], as (season, episode) → file. A double-episode
     * file counts for both episodes. With more than one file for an episode, the biggest wins.
     */
    fun episodeMatches(videos: List<IndexedVideo>, titles: List<String>, year: Int?): Map<Pair<Int, Int>, IndexedVideo> {
        val found = mutableMapOf<Pair<Int, Int>, IndexedVideo>()
        for (video in videos) {
            val episode = parseEpisode(video.path) ?: continue
            if (!isShowMatch(episode, titles, year)) continue
            for (number in episode.episodes) {
                val key = episode.season to number
                val current = found[key]
                if (current == null || (video.size ?: 0L) > (current.size ?: 0L)) found[key] = video
            }
        }
        return found
    }

    /** The best file for a movie: an exact year beats ±1 and no year; then the biggest (highest quality). */
    fun bestMovieMatch(videos: List<IndexedVideo>, titles: List<String>, year: Int?): IndexedVideo? =
        videos
            .map { it to parse(it.name) }
            .filter { (_, parsed) -> isMovieMatch(parsed, titles, year) }
            .sortedWith(
                compareByDescending<Pair<IndexedVideo, ParsedName>> { (_, p) -> p.year != null && p.year == year }
                    .thenByDescending { (_, p) -> p.year != null }
                    .thenByDescending { (v, _) -> v.size ?: 0L },
            )
            .firstOrNull()?.first
}
