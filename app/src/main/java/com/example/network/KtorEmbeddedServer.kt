package com.example.network

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.gson.gson
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receiveMultipart
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import io.ktor.utils.io.core.readBytes
import java.io.File
import java.util.UUID

class KtorEmbeddedServer(
    private val context: Context,
    private val port: Int = 8888,
    private val onMessageReceived: (MessageRequest) -> Unit,
    private val onFileReceived: (fileName: String, fileSize: Long, localPath: String, peerIp: String) -> Unit,
    private val onPeerDiscovered: (DeviceInfoResponse) -> Unit
) {
    private var engine: ApplicationEngine? = null
    private val gson = Gson()

    val downloadsDir: File by lazy {
        val dir = File(context.getExternalFilesDir(null), "LAN_Downloads")
        if (!dir.exists()) dir.mkdirs()
        dir
    }

    fun start(deviceName: String, avatarColor: String) {
        if (engine != null) return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                engine = embeddedServer(CIO, port = port) {
                    install(ContentNegotiation) {
                        gson()
                    }
                    routing {
                        get("/api/info") {
                            val clientIp = call.request.local.remoteHost
                            val localIp = NetworkUtils.getLocalIpAddress()
                            val response = DeviceInfoResponse(
                                deviceName = deviceName,
                                deviceType = "ANDROID",
                                ip = localIp,
                                port = port,
                                avatarColor = avatarColor
                            )
                            call.respond(response)

                            // Notify peer discovery from inbound ping
                            if (clientIp.isNotEmpty() && clientIp != "127.0.0.1") {
                                onPeerDiscovered(
                                    DeviceInfoResponse(
                                        deviceName = "Peer $clientIp",
                                        deviceType = "DEVICE",
                                        ip = clientIp,
                                        port = port,
                                        avatarColor = avatarColor
                                    )
                                )
                            }
                        }

                        get("/api/ping") {
                            call.respondText("PONG", ContentType.Text.Plain)
                        }

                        post("/api/message") {
                            try {
                                val bodyText = call.receiveText()
                                val msgReq = gson.fromJson(bodyText, MessageRequest::class.java)
                                val senderIp = call.request.local.remoteHost.ifEmpty { msgReq.senderIp }
                                val updatedReq = msgReq.copy(senderIp = senderIp)
                                onMessageReceived(updatedReq)
                                call.respond(MessageResponse(success = true, message = "Message received"))
                            } catch (e: Exception) {
                                Log.e("KtorServer", "Error parsing message", e)
                                call.respond(HttpStatusCode.BadRequest, MessageResponse(success = false, message = e.localizedMessage ?: "Error"))
                            }
                        }

                        post("/api/file") {
                            try {
                                val clientIp = call.request.local.remoteHost
                                var savedFileName = "file_${System.currentTimeMillis()}"
                                var savedFile: File? = null
                                var fileSize = 0L

                                val multipart = call.receiveMultipart()
                                multipart.forEachPart { part ->
                                    if (part is PartData.FileItem) {
                                        val originalName = part.originalFileName ?: "received_file"
                                        savedFileName = originalName
                                        val destFile = File(downloadsDir, "${System.currentTimeMillis()}_$originalName")
                                        val fileBytes = part.provider().readBytes()
                                        destFile.writeBytes(fileBytes)
                                        fileSize = destFile.length()
                                        savedFile = destFile
                                    }
                                    part.dispose()
                                }

                                if (savedFile != null) {
                                    onFileReceived(savedFileName, fileSize, savedFile!!.absolutePath, clientIp)
                                    call.respond(MessageResponse(success = true, message = "File received successfully"))
                                } else {
                                    call.respond(HttpStatusCode.BadRequest, MessageResponse(success = false, message = "No file data received"))
                                }
                            } catch (e: Exception) {
                                Log.e("KtorServer", "Error receiving file", e)
                                call.respond(HttpStatusCode.InternalServerError, MessageResponse(success = false, message = e.localizedMessage ?: "Error"))
                            }
                        }

                        get("/api/download/{filename}") {
                            val fileName = call.parameters["filename"]
                            if (fileName != null) {
                                val file = File(downloadsDir, fileName)
                                if (file.exists()) {
                                    call.respondFile(file)
                                } else {
                                    call.respond(HttpStatusCode.NotFound, "File not found")
                                }
                            } else {
                                call.respond(HttpStatusCode.BadRequest, "Invalid request")
                            }
                        }
                    }
                }.start(wait = false)
                Log.d("KtorServer", "Server started on port $port")
            } catch (e: Exception) {
                Log.e("KtorServer", "Failed to start server", e)
            }
        }
    }

    fun stop() {
        engine?.stop(1000, 2000)
        engine = null
    }
}
