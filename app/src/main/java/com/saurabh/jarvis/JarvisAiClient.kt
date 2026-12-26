package com.saurabh.jarvis

import com.saurabh.jarvis.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class JarvisAiClient {
    suspend fun reply(messages: List<ConversationMessage>): String = withContext(Dispatchers.IO) {
        val baseUrl = BuildConfig.JARVIS_API_BASE_URL.trim().trimEnd('/')
        require(baseUrl.startsWith("https://")) {
            "JARVIS AI backend is not configured. Deploy the Python backend with HTTPS first."
        }

        val payload = JSONObject().apply {
            put("language", "auto")
            put("messages", JSONArray().apply {
                messages
                    .filterNot { it.speaker == MessageSpeaker.ASSISTANT && it.text.contains("built-in capability") }
                    .takeLast(20)
                    .forEach { message ->
                        put(JSONObject().apply {
                            put("role", if (message.speaker == MessageSpeaker.USER) "user" else "assistant")
                            put("content", message.text)
                        })
                    }
            })
        }

        val connection = (URL("$baseUrl/v1/chat").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }

        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val detail = runCatching { JSONObject(body).optString("detail") }.getOrNull()
                throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "AI backend request failed (HTTP $status).")
            }
            JSONObject(body).optString("reply").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("AI backend returned an empty reply.")
        } finally {
            connection.disconnect()
        }
    }
    suspend fun speech(text: String): ByteArray = withContext(Dispatchers.IO) {
        val baseUrl = BuildConfig.JARVIS_API_BASE_URL.trim().trimEnd('/')
        require(baseUrl.startsWith("https://")) {
            "JARVIS AI backend is not configured. Deploy the Python backend with HTTPS first."
        }
        val payload = JSONObject().put("text", text)
        val connection = (URL("$baseUrl/v1/speech").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            if (status !in 200..299) {
                val body = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val detail = runCatching { JSONObject(body).optString("detail") }.getOrNull()
                throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "JARVIS voice request failed (HTTP $status).")
            }
            connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

}
