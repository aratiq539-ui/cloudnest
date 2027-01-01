package com.arx.cloudnest

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class AiChatMessage(val role: String, val content: String)

/** Structured lead analysis result (2.3.0). */
data class LeadInsight(
    var stage: String = "",
    var score: Int = 0,
    var summary: String = "",
    var tags: List<String> = emptyList()
)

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

    /**
     * ONE call that returns both the updated memory summary and tags as
     * JSON (2.3.1 optimization: replaces the two separate summarize +
     * tag calls). Parsing is tolerant; malformed output yields an empty
     * insight instead of an exception. Reuses the same JSON shape as
     * [analyzeLead] (stage/score default to 0 and are ignored here).
     */
    fun summarizeAndTag(existingMemory: String, transcript: String): LeadInsight {
        val prompt = "Update the customer CRM memory and tags.\n" +
            "Reply with ONLY a JSON object like: " +
            "{\"summary\":\"factual memory max 120 words: needs, preferences, promises, open issues, language\",\"tags\":[\"short-tag\",\"another-tag\"]}\n" +
            "tags: at most 5, lowercase, hyphens instead of spaces.\n\n" +
            "Existing memory:\n$existingMemory\n\nConversation:\n$transcript"
        val raw = chat("You maintain accurate CRM memory notes and tags. Output JSON only.", emptyList(), prompt)
        return parseInsightJson(raw)
    }

    /** Shared tolerant JSON → LeadInsight parser for analyzeLead/summarizeAndTag. */
    private fun parseInsightJson(raw: String): LeadInsight {
        val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return LeadInsight()
        val o = runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull() ?: return LeadInsight()
        val tags = mutableListOf<String>()
        o.optJSONArray("tags")?.let { a -> for (i in 0 until a.length()) a.optString(i).trim().takeIf { it.isNotBlank() }?.let(tags::add) }
        return LeadInsight(
            stage = o.optString("stage").trim().lowercase().replace(" ", "-"),
            score = o.optInt("score", 0).coerceIn(0, 100),
            summary = o.optString("summary").trim(),
            tags = tags.take(6)
        )
    }

    /**
     * Analyze intent and return stage + score + memory summary + tags.
     * Asks the model for JSON only; parsing is tolerant (falls back to
     * empty insight on any malformed output instead of crashing).
     */
    fun analyzeLead(memory: String, transcript: String): LeadInsight {
        val stages = "new, engaged, qualified, interested, customer, closed"
        val prompt = "Analyze this customer conversation for CRM lead management.\n" +
            "Reply with ONLY a JSON object like: " +
            "{\"stage\":\"engaged\",\"score\":45,\"summary\":\"short factual memory max 100 words\",\"tags\":[\"price-sensitive\",\"student\"]}\n" +
            "stage must be one of: $stages. score is intent 0-100 (100 = ready to buy/book now).\n\n" +
            "Existing memory:\n$memory\n\nConversation:\n$transcript"
        val raw = chat("You are a precise CRM lead-analysis assistant. Output JSON only.", emptyList(), prompt)
        return parseInsightJson(raw)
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
