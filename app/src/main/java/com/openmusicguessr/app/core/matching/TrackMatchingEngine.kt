package com.openmusicguessr.app.core.matching

import com.openmusicguessr.app.core.database.CardTrackOverrideDao
import com.openmusicguessr.app.core.model.MatchQuality
import com.openmusicguessr.app.core.model.ResolvedHitsterCard
import com.openmusicguessr.app.core.source.api.MusicSource
import com.openmusicguessr.app.core.source.api.SourceTrack
import com.openmusicguessr.app.core.source.api.TrackSearchQuery
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

data class ScoredTrack(
    val track: SourceTrack,
    val score: Double,
)

data class TrackMatch(
    val matchedTrack: SourceTrack?,
    val quality: MatchQuality,
    val score: Double,
    val candidates: List<ScoredTrack> = emptyList(),
    val error: String? = null,
)

/**
 * Weighted fuzzy matcher tuned for the real Hitster Deutschland Rock dataset.
 * Overrides always win; otherwise a two-stage search (artist+title, then title) is scored.
 */
@Singleton
class TrackMatchingEngine @Inject constructor(
    private val overrideDao: CardTrackOverrideDao,
) {

    suspend fun findBestMatch(
        card: ResolvedHitsterCard,
        source: MusicSource,
    ): TrackMatch {
        overrideDao.get(card.sku, card.cardNumber, source.id.value)?.let { overrideEntry ->
            val overrideTrack = source.getTrackById(overrideEntry.trackId).getOrNull()
            if (overrideTrack != null) {
                return TrackMatch(
                    matchedTrack = overrideTrack,
                    quality = MatchQuality.MANUAL_OVERRIDE,
                    score = 1.0,
                    candidates = listOf(ScoredTrack(overrideTrack, 1.0)),
                )
            }
        }

        val search = searchCandidates(card, source)
        val best = search.candidates.firstOrNull()
            ?: return TrackMatch(
                matchedTrack = null,
                quality = MatchQuality.MISSING,
                score = 0.0,
                candidates = emptyList(),
                error = search.error,
            )
        return TrackMatch(
            matchedTrack = best.track,
            quality = classify(best.score),
            score = best.score,
            candidates = search.candidates,
            error = search.error,
        )
    }

    /** True when the user bound a specific track to this card for the given source. */
    suspend fun hasOverride(sku: String, cardNumber: String, sourceId: String): Boolean =
        overrideDao.get(sku, cardNumber, sourceId) != null

    /**
     * Candidate listing deliberately ignores saved overrides so a wrong permanent binding can
     * always be replaced by another track.
     */
    suspend fun findCandidates(
        card: ResolvedHitsterCard,
        source: MusicSource,
    ): List<ScoredTrack> = searchCandidates(card, source).candidates

    private data class CandidateSearchResult(
        val candidates: List<ScoredTrack>,
        val error: String?,
    )

    private suspend fun searchCandidates(
        card: ResolvedHitsterCard,
        source: MusicSource,
    ): CandidateSearchResult {
        val candidates = LinkedHashMap<String, ScoredTrack>()
        var error: String? = null

        val searchTitle = TextNormalizer.normalizeTitle(card.title).ifBlank { card.title }
        val searchArtist = TextNormalizer.normalizeArtist(card.artist)

        source.searchTracks(
            TrackSearchQuery(
                title = searchTitle,
                artist = searchArtist,
                year = card.year,
                isrc = card.isrc,
                limit = 15,
            ),
        ).onSuccess { tracks ->
            tracks.forEach { track ->
                candidates[track.trackId] = ScoredTrack(
                    track = track,
                    score = score(card.title, card.artist, card.year, track),
                )
            }
        }.onFailure { error = it.message }

        val bestCombined = candidates.values.maxByOrNull { it.score }?.score ?: 0.0
        if (bestCombined < FUZZY_SEARCH_TRIGGER) {
            source.searchTracks(
                TrackSearchQuery(
                    title = searchTitle,
                    artist = "",
                    year = card.year,
                    isrc = card.isrc,
                    limit = 15,
                ),
            ).onSuccess { tracks ->
                tracks.forEach { track ->
                    val existing = candidates[track.trackId]
                    val newScore = score(card.title, card.artist, card.year, track)
                    if (existing == null || newScore > existing.score) {
                        candidates[track.trackId] = ScoredTrack(track, newScore)
                    }
                }
            }.onFailure { if (error == null) error = it.message }
        }

        if (candidates.isEmpty() && searchTitle != card.title) {
            source.searchTracks(
                TrackSearchQuery(
                    title = card.title,
                    artist = "",
                    year = card.year,
                    isrc = card.isrc,
                    limit = 15,
                ),
            ).onSuccess { tracks ->
                tracks.forEach { track ->
                    candidates[track.trackId] = ScoredTrack(
                        track = track,
                        score = score(card.title, card.artist, card.year, track),
                    )
                }
            }
        }

        return CandidateSearchResult(
            candidates = candidates.values.sortedByDescending { it.score },
            error = error,
        )
    }

    fun score(
        queryTitle: String,
        queryArtist: String,
        queryYear: Int?,
        candidate: SourceTrack,
    ): Double {
        val titleScore = titleSimilarity(queryTitle, candidate.title)
        val artistScore = artistSimilarity(queryArtist, candidate.artist)
        val yearScore = yearSimilarity(queryYear, candidate.year)

        var result = titleScore * TITLE_WEIGHT +
            artistScore * ARTIST_WEIGHT +
            yearScore * YEAR_WEIGHT

        val queryText = TextNormalizer.normalize("$queryTitle $queryArtist")
        val candidateText = TextNormalizer.normalize(candidate.title)
        if (queryText.isNotEmpty() && candidateText.isNotEmpty()) {
            if (!queryText.contains(" live") &&
                !queryText.contains("live ") &&
                (candidateText.contains(" live") || candidateText.contains("unplugged") || candidateText.contains("acoustic"))
            ) {
                result -= LIVE_PENALTY
            }
            if (!queryText.contains("remix") &&
                !queryText.contains("karaoke") &&
                listOf("karaoke", "tribute", "instrumental", "cover", "8 bit", "remix").any {
                    candidateText.contains(it)
                }
            ) {
                result -= BAD_VERSION_PENALTY
            }
        }

        return result.coerceIn(0.0, 1.0)
    }

    fun classify(score: Double): MatchQuality = when {
        score >= EXACT_THRESHOLD -> MatchQuality.EXACT
        score >= FUZZY_THRESHOLD -> MatchQuality.FUZZY
        else -> MatchQuality.MISSING
    }

    private fun titleSimilarity(queryTitle: String, candidateTitle: String): Double {
        val query = TextNormalizer.normalizeTitle(queryTitle)
        val candidate = TextNormalizer.normalizeTitle(candidateTitle)
        if (query.isEmpty() || candidate.isEmpty()) return 0.0
        if (query == candidate) return 1.0
        val jw = StringSimilarity.jaroWinkler(query, candidate)
        val jaccard = TextNormalizer.jaccard(query, candidate)
        return (jw * 0.65 + jaccard * 0.35).coerceIn(0.0, 1.0)
    }

    private fun artistSimilarity(queryArtist: String, candidateArtist: String): Double {
        val query = TextNormalizer.normalizeArtist(queryArtist)
        val candidate = TextNormalizer.normalizeArtist(candidateArtist)
        if (query.isEmpty() || candidate.isEmpty()) return 0.5
        if (query == candidate) return 1.0

        val compactQuery = query.replace(" ", "")
        val compactCandidate = candidate.replace(" ", "")
        if (compactQuery == compactCandidate) return 1.0

        if (compactCandidate.contains(compactQuery) || compactQuery.contains(compactCandidate)) {
            return 0.9
        }

        val jw = StringSimilarity.jaroWinkler(query, candidate)
        val jaccard = TextNormalizer.jaccard(query, candidate)
        return (jw * 0.7 + jaccard * 0.3).coerceIn(0.0, 0.95)
    }

    private fun yearSimilarity(queryYear: Int?, candidateYear: Int?): Double {
        if (queryYear == null || candidateYear == null) return 0.5
        return when (val difference = abs(queryYear - candidateYear)) {
            0 -> 1.0
            1 -> 0.85
            2 -> 0.6
            3, 4, 5 -> 0.3
            else -> 0.0
        }
    }

    private companion object {
        const val TITLE_WEIGHT = 0.55
        const val ARTIST_WEIGHT = 0.35
        const val YEAR_WEIGHT = 0.10
        const val LIVE_PENALTY = 0.25
        const val BAD_VERSION_PENALTY = 0.35
        const val EXACT_THRESHOLD = 0.85
        const val FUZZY_THRESHOLD = 0.62
        const val FUZZY_SEARCH_TRIGGER = 0.72
    }
}
