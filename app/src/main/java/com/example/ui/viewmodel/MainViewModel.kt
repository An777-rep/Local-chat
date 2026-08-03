package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.FileTransferEntity
import com.example.data.db.MessageEntity
import com.example.data.db.PeerEntity
import com.example.network.NetworkUtils
import com.example.repository.LanRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AppTab {
    PEERS,
    CHATS,
    FILES,
    RADAR,
    SETTINGS
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val repository = LanRepository(application)

    val allPeers: StateFlow<List<PeerEntity>> = repository.allPeers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTransfers: StateFlow<List<FileTransferEntity>> = repository.allTransfers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val isScanning: StateFlow<Boolean> = repository.isScanning
    val scanProgress: StateFlow<Float> = repository.scanProgress
    val serverStatus: StateFlow<Boolean> = repository.serverStatus

    val deviceName: StateFlow<String> = repository.deviceNameFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NetworkUtils.getDeviceName())

    val avatarColor: StateFlow<String> = repository.avatarColorFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "#6366F1")

    val serverPort: StateFlow<Int> = repository.serverPortFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 8888)

    val darkTheme: StateFlow<Boolean> = repository.darkThemeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    private val _selectedTab = MutableStateFlow(AppTab.PEERS)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _selectedPeerIp = MutableStateFlow<String?>(null)
    val selectedPeerIp: StateFlow<String?> = _selectedPeerIp.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val activePeerMessages: StateFlow<List<MessageEntity>> = _selectedPeerIp.flatMapLatest { ip ->
        if (ip != null) {
            repository.getMessagesForPeer(ip)
        } else {
            flowOf(emptyList())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _myIpAddress = MutableStateFlow("127.0.0.1")
    val myIpAddress: StateFlow<String> = _myIpAddress.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    init {
        updateLocalIp()
        repository.startServer()
    }

    fun updateLocalIp() {
        _myIpAddress.value = NetworkUtils.getLocalIpAddress()
    }

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
    }

    fun selectPeer(ip: String?) {
        _selectedPeerIp.value = ip
    }

    fun scanLan() {
        viewModelScope.launch {
            repository.scanNetwork()
        }
    }

    fun sendMessage(text: String) {
        val ip = _selectedPeerIp.value ?: return
        if (text.isBlank()) return

        viewModelScope.launch {
            val success = repository.sendMessage(ip, text.trim())
            if (!success) {
                _toastMessage.value = "Failed to deliver message to $ip"
            }
        }
    }

    fun sendFile(uri: Uri, fileName: String, fileSize: Long) {
        val ip = _selectedPeerIp.value ?: return
        viewModelScope.launch {
            _toastMessage.value = "Sending $fileName..."
            val success = repository.sendFile(ip, uri, fileName, fileSize)
            if (success) {
                _toastMessage.value = "File $fileName sent successfully!"
            } else {
                _toastMessage.value = "Failed to send $fileName"
            }
        }
    }

    fun addManualPeer(ip: String, port: Int = 8888) {
        viewModelScope.launch {
            val success = repository.addManualPeer(ip.trim(), port)
            if (success) {
                _toastMessage.value = "Peer $ip connected successfully"
                selectPeer(ip.trim())
            } else {
                _toastMessage.value = "Could not connect to $ip, added to saved peers"
            }
        }
    }

    fun saveSettings(deviceName: String, avatarColor: String, port: Int, darkTheme: Boolean) {
        viewModelScope.launch {
            repository.saveSettings(deviceName, avatarColor, port, darkTheme)
            _toastMessage.value = "Settings saved"
        }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun deletePeer(ip: String) {
        viewModelScope.launch {
            repository.deletePeer(ip)
            if (_selectedPeerIp.value == ip) {
                _selectedPeerIp.value = null
            }
        }
    }

    fun clearChatHistory(ip: String) {
        viewModelScope.launch {
            repository.clearHistory(ip)
        }
    }
}
