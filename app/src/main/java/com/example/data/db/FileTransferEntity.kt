package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "file_transfers")
data class FileTransferEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val peerIp: String,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String,
    val localPath: String?,
    val isOutgoing: Boolean,
    val progress: Float = 1.0f,
    val status: String = "COMPLETED", // PENDING, TRANSFERRING, COMPLETED, FAILED
    val timestamp: Long = System.currentTimeMillis()
)
