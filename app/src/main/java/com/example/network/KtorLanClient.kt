package com.example.network

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.gson.Gson
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.serialization.gson.gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

class KtorLanClient(private val context: Context) {

    private val gson = Gson()
    private val client = HttpClient(CIO) {
        install(ContentNegotiation) {
            gson()
        }
        engine {
            requestTimeout = 15000
        }
    }

    suspend fun getPeerInfo(ip: String, port: Int = 8888): DeviceInfoResponse? = withContext(Dispatchers.IO) {
        try {
            val responseText = client.get("http://$ip:$port/api/info").bodyAsText()
            gson.fromJson(responseText, DeviceInfoResponse::class.java)
        } catch (e: Exception) {
            Log.d("LanClient", "Ping $ip failed: ${e.message}")
            null
        }
    }

    suspend fun sendMessage(targetIp: String, port: Int = 8888, request: MessageRequest): Boolean = withContext(Dispatchers.IO) {
        try {
            val json = gson.toJson(request)
            val responseText = client.post("http://$targetIp:$port/api/message") {
                contentType(ContentType.Application.Json)
                setBody(json)
            }.bodyAsText()

            val resp = gson.fromJson(responseText, MessageResponse::class.java)
            resp.success
        } catch (e: Exception) {
            Log.e("LanClient", "Failed to send message to $targetIp", e)
            false
        }
    }

    suspend fun sendFile(
        targetIp: String,
        port: Int = 8888,
        fileUri: Uri,
        fileName: String,
        onProgress: (Float) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val contentResolver = context.contentResolver
            val inputStream: InputStream? = contentResolver.openInputStream(fileUri)
            if (inputStream == null) {
                Log.e("LanClient", "Could not open inputStream for uri: $fileUri")
                return@withContext false
            }

            // Copy to temp file to obtain length & stream reliably
            val tempFile = File(context.cacheDir, "upload_temp_${System.currentTimeMillis()}_$fileName")
            inputStream.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            val fileBytes = tempFile.readBytes()
            tempFile.delete()

            onProgress(0.5f)

            val response = client.submitFormWithBinaryData(
                url = "http://$targetIp:$port/api/file",
                formData = formData {
                    append("file", fileBytes, Headers.build {
                        append(HttpHeaders.ContentDisposition, "filename=\"$fileName\"")
                        append(HttpHeaders.ContentType, "application/octet-stream")
                    })
                }
            )

            onProgress(1.0f)
            val respText = response.bodyAsText()
            val resp = gson.fromJson(respText, MessageResponse::class.java)
            resp.success
        } catch (e: Exception) {
            Log.e("LanClient", "Failed to send file to $targetIp", e)
            false
        }
    }
}
