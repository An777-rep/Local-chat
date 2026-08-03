package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val peerIp: String,
    val senderName: String,
    val senderIp: String,
    val isOutgoing: Boolean,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val status: String = "SENT" // SENDING, SENT, DELIVERED, FAILED
)
