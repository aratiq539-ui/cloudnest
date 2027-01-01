package com.arx.cloudnest

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class AiChatMessage(val role: String, val content: String)

/**
 * OpenAI-compatible client. Works with OpenAI, OpenRouter, Groq, Gemini
 * (OpenAI-compat endpoint) or any compatible gateway, configured by the
 * user with base URL + API key + model. No key is bundled in the app.
 */
class AiClient(private val baseUrl: String, private val apiKey: String, private val model: String) {
    private val base = baseUrl.trim().trimEnd('/')

    fun chat(systemPrompt: String, history: List<AiChatMessage>, userText: String): String {
        val messages = JSONArray()
        if (systemPrompt.isNotBlank()) messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        history.takeLast(12).forEach { messages.put(JSONObject().put("role", it.role).put("content", it.content)) }
        messages.put(JSONObject().put("role", "user").put("content", userText))
        val body = JSONObject().put("model", model).put("messages", messages).put("temperature", 0.7).toString()
        val json = postJson("$base/chat/completions", body)
        val choices = json.optJSONArray("choices") ?: throw IllegalStateException("AI: no choices in response")
        if (choices.length() == 0) throw IllegalStateException("AI: empty response")
        return choices.getJSONObject(0).optJSONObject("message")?.optString("content").orEmpty().trim()
            .ifBlank { throw IllegalStateException("AI: empty reply") }
    }

    /** Summarize a conversation into a short memory note for the CRM. */
    fun summarizeMemory(existingMemory: String, transcript: String): String {
        val prompt = "Update the customer memory. Keep it factual and concise (max 120 words): " +
            "needs, preferences, promises made, open issues, language used. " +
            "Reply with ONLY the updated memory text.\n\nExisting memory:\n$existingMemory\n\nConversation:\n$transcript"
        return chat("You maintain accurate CRM memory notes.", emptyList(), prompt)
    }

    /** Suggest short tags for a contact from its memory + last messages. */
    fun suggestTags(memory: String, transcript: String): List<String> {
        val prompt = "Reply with ONLY a comma-separated list of at most 5 short tags (no spaces inside a tag, use hyphens) " +
            "describing this customer.\n\nMemory:\n$memory\n\nRecent messages:\n$transcript"
        return chat("You are a CRM tagging assistant.", emptyList(), prompt)
            .split(",", "।", "\n").map { it.trim().trim('•', '-', ' ').replace(" ", "-") }.filter { it.isNotBlank() }.take(5)
    }

    /** Speech-to-text via /audio/transcriptions (e.g. whisper-1). Returns text. */
    fun transcribe(file: File, transcriptionModel: String = "whisper-1"): String {
        val boundary = "----CloudNest" + UUID.randomUUID().toString().replace("-", "")
        val conn = (URL("$base/audio/transcriptions").openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 300_000; requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        conn.outputStream.use { out ->
            out.write("--$boundary\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\n$transcriptionModel\r\n".toByteArray(Charsets.UTF_8))
            out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${file.name}\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
            file.inputStream().use { it.copyTo(out) }
            out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)); out.flush()
        }
        val body = readBody(conn)
        return JSONObject(body).optString("text").trim()
    }

    /** Text-to-speech via /audio/speech. Writes audio bytes to [dest]. */
    fun speechToFile(text: String, dest: File, voice: String = "alloy", ttsModel: String = "gpt-4o-mini-tts") {
        val body = JSONObject().put("model", ttsModel).put("voice", voice)
            .put("input", text.take(2000)).put("response_format", "mp3").toString()
        val conn = (URL("$base/audio/speech").openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 300_000; requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        if (conn.responseCode !in 200..299) throw IllegalStateException("AI speech HTTP ${conn.responseCode}: ${readBody(conn)}")
        conn.inputStream.use { input -> dest.outputStream().use { input.copyTo(it) } }
    }

    private fun postJson(url: String, body: String): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 180_000; requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        return JSONObject(readBody(conn))
    }

    private fun readBody(conn: HttpURLConnection): String {
        return try { conn.inputStream.bufferedReader().readText() }
        catch (e: Exception) { conn.errorStream?.bufferedReader()?.readText() ?: throw e }
    }
}
