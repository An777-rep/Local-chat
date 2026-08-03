package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val ipAddress: String,
    val port: Int = 8888,
    val deviceName: String,
    val deviceType: String = "ANDROID",
    val avatarColorHex: String = "#6366F1",
    val lastSeenTimestamp: Long = System.currentTimeMillis(),
    val isOnline: Boolean = true
)
