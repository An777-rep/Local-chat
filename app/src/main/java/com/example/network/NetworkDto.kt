package com.example.network

data class DeviceInfoResponse(
    val deviceName: String,
    val deviceType: String = "ANDROID",
    val ip: String,
    val port: Int,
    val avatarColor: String = "#6366F1"
)

data class MessageRequest(
    val id: String,
    val senderName: String,
    val senderIp: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class MessageResponse(
    val success: Boolean,
    val message: String
)
