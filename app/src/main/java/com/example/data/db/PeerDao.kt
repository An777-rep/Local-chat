package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PeerDao {
    @Query("SELECT * FROM peers ORDER BY lastSeenTimestamp DESC")
    fun getAllPeers(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE ipAddress = :ip LIMIT 1")
    suspend fun getPeerByIp(ip: String): PeerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdatePeer(peer: PeerEntity)

    @Query("UPDATE peers SET isOnline = :isOnline, lastSeenTimestamp = :lastSeen WHERE ipAddress = :ip")
    suspend fun updateOnlineState(ip: String, isOnline: Boolean, lastSeen: Long = System.currentTimeMillis())

    @Query("DELETE FROM peers WHERE ipAddress = :ip")
    suspend fun deletePeer(ip: String)
}
