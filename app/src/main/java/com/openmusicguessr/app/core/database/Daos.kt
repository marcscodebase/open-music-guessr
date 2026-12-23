package com.openmusicguessr.app.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface GamesetDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(gamesets: List<GamesetEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(gameset: GamesetEntity)

    @Query("SELECT * FROM gamesets ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<GamesetEntity>>

    @Query("SELECT * FROM gamesets ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<GamesetEntity>

    @Query("SELECT * FROM gamesets WHERE sku = :sku LIMIT 1")
    suspend fun getBySku(sku: String): GamesetEntity?

    @Query("DELETE FROM gamesets WHERE source = :source")
    suspend fun deleteBySource(source: String)
}

@Dao
interface ResolvedCardDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(card: ResolvedCardEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(cards: List<ResolvedCardEntity>)

    @Query("SELECT * FROM resolved_cards WHERE sku = :sku AND cardNumber = :cardNumber LIMIT 1")
    suspend fun get(sku: String, cardNumber: String): ResolvedCardEntity?

    @Query("SELECT * FROM resolved_cards WHERE sku = :sku ORDER BY cardNumber")
    suspend fun getBySku(sku: String): List<ResolvedCardEntity>

    @Query("SELECT COUNT(*) FROM resolved_cards")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM resolved_cards")
    suspend fun count(): Int

    @Query("DELETE FROM resolved_cards WHERE resolutionSource = :source")
    suspend fun deleteBySource(source: String)

    @Query("DELETE FROM resolved_cards WHERE sku = :sku")
    suspend fun deleteBySku(sku: String)
}

@Dao
interface CardTrackOverrideDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(override: CardTrackOverrideEntity)

    @Query(
        "SELECT * FROM card_track_overrides WHERE sku = :sku AND cardNumber = :cardNumber AND sourceId = :sourceId LIMIT 1",
    )
    suspend fun get(sku: String, cardNumber: String, sourceId: String): CardTrackOverrideEntity?

    @Query("SELECT * FROM card_track_overrides WHERE sku = :sku AND cardNumber = :cardNumber")
    suspend fun getForCard(sku: String, cardNumber: String): List<CardTrackOverrideEntity>

    @Query("SELECT * FROM card_track_overrides WHERE sku = :sku")
    suspend fun getBySku(sku: String): List<CardTrackOverrideEntity>

    @Query("DELETE FROM card_track_overrides WHERE sku = :sku AND cardNumber = :cardNumber AND sourceId = :sourceId")
    suspend fun delete(sku: String, cardNumber: String, sourceId: String)

    @Query("SELECT COUNT(*) FROM card_track_overrides")
    fun observeCount(): Flow<Int>
}

@Dao
interface PlayHistoryDao {

    @Insert
    suspend fun insert(entry: PlayHistoryEntity): Long

    @Query("SELECT * FROM play_history ORDER BY playedAtEpochMs DESC")
    fun observeAll(): Flow<List<PlayHistoryEntity>>

    @Query("UPDATE play_history SET revealed = :revealed WHERE id = :id")
    suspend fun setRevealed(id: Long, revealed: Boolean)

    @Query("DELETE FROM play_history")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(entries: List<PlayHistoryEntity>) {
        clear()
        entries.forEach { insert(it) }
    }
}

@Dao
interface OfflineDownloadDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(download: OfflineDownloadEntity)

    @Query("SELECT * FROM offline_downloads ORDER BY downloadedAtEpochMs DESC")
    fun observeAll(): Flow<List<OfflineDownloadEntity>>

    @Query("SELECT * FROM offline_downloads")
    suspend fun getAll(): List<OfflineDownloadEntity>

    @Query("SELECT * FROM offline_downloads WHERE sku = :sku ORDER BY cardNumber")
    suspend fun getBySku(sku: String): List<OfflineDownloadEntity>

    @Query("SELECT * FROM offline_downloads WHERE sku = :sku AND cardNumber = :cardNumber LIMIT 1")
    suspend fun get(sku: String, cardNumber: String): OfflineDownloadEntity?

    @Query("DELETE FROM offline_downloads WHERE sku = :sku AND cardNumber = :cardNumber")
    suspend fun delete(sku: String, cardNumber: String)

    @Query("DELETE FROM offline_downloads WHERE sku = :sku")
    suspend fun deleteBySku(sku: String)

    @Query("DELETE FROM offline_downloads")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM offline_downloads")
    fun observeCount(): Flow<Int>

    @Query("SELECT EXISTS(SELECT 1 FROM offline_downloads WHERE contentUri = :contentUri)")
    suspend fun existsByContentUri(contentUri: String): Boolean
}
