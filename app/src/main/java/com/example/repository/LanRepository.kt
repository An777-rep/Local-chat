package com.example.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.db.AppDatabase
import com.example.data.db.FileTransferEntity
import com.example.data.db.MessageEntity
import com.example.data.db.PeerEntity
import com.example.network.DeviceInfoResponse
import com.example.network.KtorEmbeddedServer
import com.example.network.KtorLanClient
import com.example.network.LanDiscoveryManager
import com.example.network.MessageRequest
import com.example.network.NetworkUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "landrop_settings")

class LanRepository(private val context: Context) {

    private val db = AppDatabase.getDatabase(context)
    private val peerDao = db.peerDao()
    private val messageDao = db.messageDao()
    private val fileTransferDao = db.fileTransferDao()

    val client = KtorLanClient(context)

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanProgress = MutableStateFlow(0f)
    val scanProgress: StateFlow<Float> = _scanProgress.asStateFlow()

    private val _serverStatus = MutableStateFlow(false)
    val serverStatus: StateFlow<Boolean> = _serverStatus.asStateFlow()

    val allPeers: Flow<List<PeerEntity>> = peerDao.getAllPeers()
    val allMessages: Flow<List<MessageEntity>> = messageDao.getAllMessages()
    val allTransfers: Flow<List<FileTransferEntity>> = fileTransferDao.getAllTransfers()

    // Preferences keys
    private object PrefKeys {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val AVATAR_COLOR = stringPreferencesKey("avatar_color")
        val SERVER_PORT = intPreferencesKey("server_port")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val deviceNameFlow: Flow<String> = context.dataStore.data.map {
        it[PrefKeys.DEVICE_NAME] ?: NetworkUtils.getDeviceName()
    }

    val avatarColorFlow: Flow<String> = context.dataStore.data.map {
        it[PrefKeys.AVATAR_COLOR] ?: "#6366F1"
    }

    val serverPortFlow: Flow<Int> = context.dataStore.data.map {
        it[PrefKeys.SERVER_PORT] ?: 8888
    }

    val darkThemeFlow: Flow<Boolean> = context.dataStore.data.map {
        it[PrefKeys.DARK_THEME] ?: true
    }

    private var server: KtorEmbeddedServer? = null
    private var discoveryManager: LanDiscoveryManager? = null

    init {
        discoveryManager = LanDiscoveryManager(context, client) { deviceInfo ->
            savePeerFromInfo(deviceInfo)
        }
    }

    suspend fun saveSettings(deviceName: String, avatarColor: String, port: Int, darkTheme: Boolean) {
        context.dataStore.edit {
            it[PrefKeys.DEVICE_NAME] = deviceName
            it[PrefKeys.AVATAR_COLOR] = avatarColor
            it[PrefKeys.SERVER_PORT] = port
            it[PrefKeys.DARK_THEME] = darkTheme
        }
        // Restart server with updated settings
        startServer()
    }

    fun startServer() {
        CoroutineScope(Dispatchers.IO).launch {
            val deviceName = deviceNameFlow.first()
            val avatarColor = avatarColorFlow.first()
            val port = serverPortFlow.first()

            server?.stop()
            server = KtorEmbeddedServer(
                context = context,
                port = port,
                onMessageReceived = { msgReq ->
                    CoroutineScope(Dispatchers.IO).launch {
                        val entity = MessageEntity(
                            id = msgReq.id,
                            peerIp = msgReq.senderIp,
                            senderName = msgReq.senderName,
                            senderIp = msgReq.senderIp,
                            isOutgoing = false,
                            text = msgReq.text,
                            timestamp = msgReq.timestamp,
                            status = "RECEIVED"
                        )
                        messageDao.insertMessage(entity)

                        // Update or add peer in db
                        val existingPeer = peerDao.getPeerByIp(msgReq.senderIp)
                        if (existingPeer == null) {
                            peerDao.insertOrUpdatePeer(
                                PeerEntity(
                                    ipAddress = msgReq.senderIp,
                                    port = port,
                                    deviceName = msgReq.senderName,
                                    lastSeenTimestamp = System.currentTimeMillis(),
                                    isOnline = true
                                )
                            )
                        } else {
                            peerDao.updateOnlineState(msgReq.senderIp, true)
                        }
                    }
                },
                onFileReceived = { fileName, fileSize, localPath, peerIp ->
                    CoroutineScope(Dispatchers.IO).launch {
                        val transfer = FileTransferEntity(
                            id = UUID.randomUUID().toString(),
                            peerIp = peerIp,
                            fileName = fileName,
                            fileSize = fileSize,
                            mimeType = getMimeType(fileName),
                            localPath = localPath,
                            isOutgoing = false,
                            progress = 1.0f,
                            status = "COMPLETED",
                            timestamp = System.currentTimeMillis()
                        )
                        fileTransferDao.insertTransfer(transfer)
                    }
                },
                onPeerDiscovered = { info ->
                    savePeerFromInfo(info)
                }
            ).apply {
                start(deviceName, avatarColor)
            }

            discoveryManager?.startDiscovery(deviceName, avatarColor, port)
            _serverStatus.value = true
        }
    }

    fun stopServer() {
        server?.stop()
        discoveryManager?.stopDiscovery()
        _serverStatus.value = false
    }

    private fun savePeerFromInfo(info: DeviceInfoResponse) {
        CoroutineScope(Dispatchers.IO).launch {
            val entity = PeerEntity(
                ipAddress = info.ip,
                port = info.port,
                deviceName = info.deviceName,
                deviceType = info.deviceType,
                avatarColorHex = info.avatarColor,
                lastSeenTimestamp = System.currentTimeMillis(),
                isOnline = true
            )
            peerDao.insertOrUpdatePeer(entity)
        }
    }

    suspend fun scanNetwork() {
        if (_isScanning.value) return
        _isScanning.value = true
        _scanProgress.value = 0f
        try {
            val port = serverPortFlow.first()
            discoveryManager?.scanSubnet(port) { progress ->
                _scanProgress.value = progress
            }
        } catch (e: Exception) {
            Log.e("LanRepository", "Scan error", e)
        } finally {
            _isScanning.value = false
            _scanProgress.value = 1.0f
        }
    }

    suspend fun addManualPeer(ip: String, port: Int = 8888): Boolean = withContext(Dispatchers.IO) {
        val info = client.getPeerInfo(ip, port)
        if (info != null) {
            savePeerFromInfo(info)
            true
        } else {
            // Save basic peer even if offline
            val peer = PeerEntity(
                ipAddress = ip,
                port = port,
                deviceName = "Peer ($ip)",
                isOnline = false
            )
            peerDao.insertOrUpdatePeer(peer)
            false
        }
    }

    fun getMessagesForPeer(peerIp: String): Flow<List<MessageEntity>> {
        return messageDao.getMessagesForPeer(peerIp)
    }

    fun getTransfersForPeer(peerIp: String): Flow<List<FileTransferEntity>> {
        return fileTransferDao.getTransfersForPeer(peerIp)
    }

    suspend fun sendMessage(peerIp: String, text: String): Boolean = withContext(Dispatchers.IO) {
        val myIp = NetworkUtils.getLocalIpAddress()
        val deviceName = deviceNameFlow.first()
        val port = serverPortFlow.first()

        val msgId = UUID.randomUUID().toString()
        val outgoingMsg = MessageEntity(
            id = msgId,
            peerIp = peerIp,
            senderName = deviceName,
            senderIp = myIp,
            isOutgoing = true,
            text = text,
            timestamp = System.currentTimeMillis(),
            status = "SENDING"
        )
        messageDao.insertMessage(outgoingMsg)

        val req = MessageRequest(
            id = msgId,
            senderName = deviceName,
            senderIp = myIp,
            text = text,
            timestamp = outgoingMsg.timestamp
        )

        val success = client.sendMessage(peerIp, port, req)
        val finalStatus = if (success) "DELIVERED" else "FAILED"
        messageDao.updateMessageStatus(msgId, finalStatus)
        success
    }

    suspend fun sendFile(peerIp: String, uri: Uri, fileName: String, fileSize: Long): Boolean = withContext(Dispatchers.IO) {
        val port = serverPortFlow.first()
        val transferId = UUID.randomUUID().toString()

        val transfer = FileTransferEntity(
            id = transferId,
            peerIp = peerIp,
            fileName = fileName,
            fileSize = fileSize,
            mimeType = getMimeType(fileName),
            localPath = uri.toString(),
            isOutgoing = true,
            progress = 0.1f,
            status = "TRANSFERRING",
            timestamp = System.currentTimeMillis()
        )
        fileTransferDao.insertTransfer(transfer)

        val success = client.sendFile(peerIp, port, uri, fileName) { progress ->
            CoroutineScope(Dispatchers.IO).launch {
                fileTransferDao.updateProgress(transferId, progress, "TRANSFERRING")
            }
        }

        val finalStatus = if (success) "COMPLETED" else "FAILED"
        fileTransferDao.updateProgress(transferId, 1.0f, finalStatus)
        success
    }

    suspend fun deletePeer(peerIp: String) {
        peerDao.deletePeer(peerIp)
    }

    suspend fun clearHistory(peerIp: String) {
        messageDao.clearHistoryForPeer(peerIp)
    }

    private fun getMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg", "png", "gif", "webp" -> "image/$ext"
            "mp4", "mkv", "webm", "avi" -> "video/$ext"
            "mp3", "wav", "ogg", "flac" -> "audio/$ext"
            "pdf" -> "application/pdf"
            "txt" -> "text/plain"
            "zip" -> "application/zip"
            else -> "application/octet-stream"
        }
    }
}
