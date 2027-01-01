package com.arx.cloudnest

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * TDLib JSON-interface wrapper.
 *
 * TDLib is Telegram's official client library (C++). The Android build
 * ships `libtdjson.so` (arm64-v8a + armeabi-v7a) and the generated Java
 * class `org.drinkless.tdlib.Client` (from tdlib/td examples). This class
 * only talks JSON to that client, so it compiles and can be unit-checked
 * even before the native library is added.
 *
 * Drop-in native files (see README "TDLib setup"):
 *   app/src/main/jniLibs/arm64-v8a/libtdjson.so
 *   app/src/main/jniLibs/armeabi-v7a/libtdjson.so
 *   app/src/main/java/org/drinkless/tdlib/Client.java (+ generated types)
 *
 * Until those files are present, [available] is false and the app keeps
 * using the Bot API path — nothing crashes.
 */
object TdlibNative {
    @Volatile var loadAttempted = false
    @Volatile var loaded = false
    @Volatile var error: String = ""

    fun ensureLoaded(): Boolean {
        if (loaded) return true
        if (loadAttempted) return loaded
        loadAttempted = true
        loaded = runCatching {
            System.loadLibrary("tdjson")
            true
        }.getOrElse { error = it.message ?: "libtdjson.so not found"; false }
        return loaded
    }
}

class TdlibClient(
    context: Context,
    private val apiId: Int,
    private val apiHash: String,
    private val databaseDirectory: File,
    private val filesDirectory: File,
    private val onUpdate: (JSONObject) -> Unit = {}
) {
    private val client: Any // org.drinkless.tdlib.Client once native is added
    private val nextId = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CountDownLatch>()
    private val results = ConcurrentHashMap<Long, JSONObject>()

    init {
        check(TdlibNative.ensureLoaded()) { "TDLib native library not available: ${TdlibNative.error}" }
        databaseDirectory.mkdirs(); filesDirectory.mkdirs()
        client = createNativeClient()
        setCredentials()
    }

    private fun createNativeClient(): Any {
        val clazz = Class.forName("org.drinkless.tdlib.Client")
        val handlerClass = Class.forName("org.drinkless.tdlib.Client\$Handler")
        val handler = java.lang.reflect.Proxy.newProxyInstance(
            clazz.classLoader, arrayOf(handlerClass)
        ) { _, method, args ->
            if (method.name == "onResult" && args != null && args.isNotEmpty()) {
                val obj = args[0] as? JSONObject
                if (obj != null) {
                    val extra = obj.optString("@extra")
                    val id = extra.toLongOrNull()
                    if (id != null && pending.containsKey(id)) {
                        results[id] = obj
                        pending[id]?.countDown()
                    } else {
                        runCatching { onUpdate(obj) }
                    }
                }
            }
            null
        }
        val ctor = clazz.getConstructor(handlerClass)
        return ctor.newInstance(handler)
    }

    private fun sendRaw(json: String) {
        val clazz = Class.forName("org.drinkless.tdlib.Client")
        clazz.getMethod("send", String::class.java).invoke(client, json)
    }

    /** Synchronous JSON call with @extra correlation. */
    fun call(function: String, params: JSONObject = JSONObject(), timeoutSec: Long = 120): JSONObject {
        val id = nextId.getAndIncrement()
        val latch = CountDownLatch(1)
        pending[id] = latch
        val req = JSONObject(function)
        params.keys().forEach { req.put(it, params.get(it)) }
        req.put("@extra", id.toString())
        sendRaw(req.toString())
        val ok = latch.await(timeoutSec, TimeUnit.SECONDS)
        pending.remove(id)
        if (!ok) throw IllegalStateException("TDLib timeout: $function")
        val res = results.remove(id) ?: throw IllegalStateException("TDLib empty result: $function")
        if (res.optString("@type") == "error") {
            throw IllegalStateException("TDLib error ${res.optInt("code")}: ${res.optString("message")}")
        }
        return res
    }

    fun sendAsync(function: JSONObject) = sendRaw(function.toString())

    private fun setCredentials() {
        val params = JSONObject()
            .put("database_encryption_key", "")
            .put("api_id", apiId)
            .put("api_hash", apiHash)
            .put("system_language_code", "en")
            .put("device_model", "CloudNest Android")
            .put("system_version", "Android")
            .put("application_version", BuildConfig.VERSION_NAME)
            .put("enable_storage_optimizer", true)
            .put("ignore_file_names", false)
        // setTdlibParameters must be the first call after create.
        runCatching { call("setTdlibParameters", params, 30) }
    }

    fun setPhoneNumber(phone: String): JSONObject {
        val p = JSONObject().put("phone_number", phone)
        return call("setAuthenticationPhoneNumber", p)
    }

    fun checkAuthenticationCode(code: String): JSONObject =
        call("checkAuthenticationCode", JSONObject().put("code", code))

    fun checkAuthenticationPassword(password: String): JSONObject =
        call("checkAuthenticationPassword", JSONObject().put("password", password))

    fun getMe(): JSONObject = call("getMe")

    /** Saved Messages chat id for the logged-in user (chatTypePrivate with self). */
    fun getSavedMessagesChatId(): Long {
        val me = getMe()
        val userId = me.optLong("id")
        val chat = call("createPrivateChat", JSONObject().put("user_id", userId))
        return chat.optLong("id")
    }

    fun sendDocumentToChat(chatId: Long, filePath: String, fileName: String, caption: String, onProgress: ((Long, Long) -> Unit)? = null): JSONObject {
        val input = JSONObject()
            .put("@type", "inputFileLocal")
            .put("path", filePath)
        val content = JSONObject()
            .put("@type", "inputMessageDocument")
            .put("document", JSONObject().put("@type", "inputDocument").put("document", input))
            .put("caption", JSONObject().put("@type", "formattedText").put("text", caption))
        val msg = JSONObject()
            .put("@type", "sendMessage")
            .put("chat_id", chatId)
            .put("input_message_content", content)
        // TDLib reports upload progress via updateFile / updateMessageSendSucceeded;
        // the blocking call returns the sent message, which is our verification.
        val result = call("sendMessage", msg, 600)
        return result
    }

    fun sendTextToChat(chatId: Long, text: String): JSONObject {
        val content = JSONObject()
            .put("@type", "inputMessageText")
            .put("text", JSONObject().put("@type", "formattedText").put("text", text.take(4000)))
        val msg = JSONObject().put("@type", "sendMessage").put("chat_id", chatId).put("input_message_content", content)
        return call("sendMessage", msg, 120)
    }

    fun close() {
        runCatching { sendAsync(JSONObject().put("@type", "close")) }
    }
}
