package com.example.network

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class LanDiscoveryManager(
    private val context: Context,
    private val client: KtorLanClient,
    private val onPeerDiscovered: (DeviceInfoResponse) -> Unit
) {
    private var discoveryJob: Job? = null
    private var udpListenJob: Job? = null
    private var udpBroadcastJob: Job? = null
    private val gson = Gson()
    private val udpPort = 8889

    fun startDiscovery(deviceName: String, avatarColor: String, localPort: Int = 8888) {
        startUdpListener()
        startUdpBroadcaster(deviceName, avatarColor, localPort)
    }

    fun stopDiscovery() {
        discoveryJob?.cancel()
        udpListenJob?.cancel()
        udpBroadcastJob?.cancel()
    }

    private fun startUdpListener() {
        if (udpListenJob?.isActive == true) return
        udpListenJob = CoroutineScope(Dispatchers.IO).launch {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(udpPort)
                socket.broadcast = true
                val buffer = ByteArray(2048)
                while (isActive) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val senderIp = packet.address.hostAddress ?: continue
                    val myIp = NetworkUtils.getLocalIpAddress()
                    if (senderIp == myIp) continue

                    val message = String(packet.data, 0, packet.length)
                    try {
                        val peerInfo = gson.fromJson(message, DeviceInfoResponse::class.java)
                        val updatedInfo = peerInfo.copy(ip = senderIp)
                        onPeerDiscovered(updatedInfo)
                    } catch (e: Exception) {
                        Log.d("LanDiscovery", "Error parsing UDP packet from $senderIp")
                    }
                }
            } catch (e: Exception) {
                Log.e("LanDiscovery", "UDP listener stopped", e)
            } finally {
                socket?.close()
            }
        }
    }

    private fun startUdpBroadcaster(deviceName: String, avatarColor: String, localPort: Int) {
        if (udpBroadcastJob?.isActive == true) return
        udpBroadcastJob = CoroutineScope(Dispatchers.IO).launch {
            while (isActive) {
                val myIp = NetworkUtils.getLocalIpAddress()
                if (myIp != "127.0.0.1") {
                    try {
                        val payload = DeviceInfoResponse(
                            deviceName = deviceName,
                            deviceType = "ANDROID",
                            ip = myIp,
                            port = localPort,
                            avatarColor = avatarColor
                        )
                        val json = gson.toJson(payload)
                        val bytes = json.toByteArray()

                        val socket = DatagramSocket()
                        socket.broadcast = true
                        val broadcastAddr = InetAddress.getByName("255.255.255.255")
                        val packet = DatagramPacket(bytes, bytes.size, broadcastAddr, udpPort)
                        socket.send(packet)
                        socket.close()
                    } catch (e: Exception) {
                        Log.d("LanDiscovery", "UDP broadcast send error: ${e.message}")
                    }
                }
                delay(4000) // Broadcast every 4 seconds
            }
        }
    }

    suspend fun scanSubnet(serverPort: Int = 8888, onScanProgress: (Float) -> Unit = {}): List<DeviceInfoResponse> = withContext(Dispatchers.IO) {
        val localIp = NetworkUtils.getLocalIpAddress()
        if (localIp == "127.0.0.1") return@withContext emptyList()

        val subnetBase = NetworkUtils.getSubnetBase(localIp)
        val discoveredPeers = mutableListOf<DeviceInfoResponse>()

        val ipRange = (1..254).toList()
        val total = ipRange.size
        var completed = 0

        // Chunk IPs into batches of 32 parallel sweeps
        val chunkSize = 32
        val chunks = ipRange.chunked(chunkSize)

        for (chunk in chunks) {
            val jobs = chunk.map { i ->
                async {
                    val targetIp = "$subnetBase.$i"
                    if (targetIp != localIp) {
                        val peerInfo = client.getPeerInfo(targetIp, serverPort)
                        if (peerInfo != null) {
                            synchronized(discoveredPeers) {
                                discoveredPeers.add(peerInfo)
                            }
                            onPeerDiscovered(peerInfo)
                        }
                    }
                }
            }
            jobs.awaitAll()
            completed += chunk.size
            onScanProgress(completed.toFloat() / total.toFloat())
        }

        discoveredPeers
    }
}
