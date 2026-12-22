package com.openmusicguessr.app.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "gamesets")
data class GamesetEntity(
    @PrimaryKey val sku: String,
    val name: String,
    val language: String,
    val source: String,
    val cardCount: Int,
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "resolved_cards",
    primaryKeys = ["sku", "cardNumber"],
    indices = [Index("sku")],
)
data class ResolvedCardEntity(
    val sku: String,
    val cardNumber: String,
    val title: String,
    val artist: String,
    val year: Int?,
    val spotifyTrackId: String? = null,
    val isrc: String? = null,
    val resolutionSource: String,
    val resolvedAtEpochMs: Long,
)

@Entity(
    tableName = "card_track_overrides",
    primaryKeys = ["sku", "cardNumber", "sourceId"],
)
data class CardTrackOverrideEntity(
    val sku: String,
    val cardNumber: String,
    val sourceId: String,
    val trackId: String,
    val cachedTrackTitle: String,
    val cachedTrackArtist: String,
    val cachedTrackYear: Int? = null,
    val updatedAtEpochMs: Long,
)

@Entity(tableName = "play_history")
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sku: String,
    val cardNumber: String,
    val title: String,
    val artist: String,
    val year: Int?,
    val sourceId: String,
    val playedAtEpochMs: Long,
    val revealed: Boolean = false,
)
