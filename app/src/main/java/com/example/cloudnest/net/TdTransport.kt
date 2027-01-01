package com.example.cloudnest.net

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** A thin pipe to TDLib that speaks JSON, whichever Java flavour of TDLib is on the classpath. */
interface TdTransport {
    fun start(onUpdate: (JSONObject) -> Unit)
    fun send(request: JSONObject, onResult: (JSONObject) -> Unit)
    fun stop()
}

/** Why TDLib could not be loaded, shown on the login screen so the cause is visible. */
object TdDiagnostics {
    private val notes = ArrayList<String>()

    @Synchronized
    fun add(note: String) {
        if (note !in notes) notes.add(note)
    }

    @get:Synchronized
    val message: String
        get() = notes.joinToString("; ")
}

private fun errorJson(code: Int, message: String): JSONObject =
    JSONObject().put("@type", "error").put("code", code).put("message", message)

/** TDLib builds that contain org.drinkless.tdlib.JsonClient. */
class JsonTransport private constructor(
    private val create: Method,
    private val sendMethod: Method,
    private val receive: Method,
    private val execute: Method,
) : TdTransport {

    private val pending = ConcurrentHashMap<String, (JSONObject) -> Unit>()
    private val counter = AtomicLong(0)

    @Volatile private var running = false

    private var clientId = -1

    override fun start(onUpdate: (JSONObject) -> Unit) {
        running = true
        try {
            execute.invoke(null, """{"@type":"setLogVerbosityLevel","new_verbosity_level":1}""")
        } catch (e: Throwable) {
            // optional
        }
        clientId = create.invoke(null) as Int
        thread(name = "tdlib-receive", isDaemon = true) {
            while (running) {
                val raw = try {
                    receive.invoke(null, 1.0) as String?
                } catch (e: Throwable) {
                    null
                } ?: continue
                try {
                    val obj = JSONObject(raw)
                    val extra = obj.optString("@extra")
                    if (extra.isNotEmpty()) pending.remove(extra)?.invoke(obj) else onUpdate(obj)
                } catch (e: Exception) {
                    // ignore a malformed update
                }
            }
        }
        send(JSONObject().put("@type", "getOption").put("name", "version")) { }
    }

    override fun send(request: JSONObject, onResult: (JSONObject) -> Unit) {
        val extra = counter.incrementAndGet().toString()
        pending[extra] = onResult
        request.put("@extra", extra)
        try {
            sendMethod.invoke(null, clientId, request.toString())
        } catch (e: Throwable) {
            pending.remove(extra)
            onResult(errorJson(500, e.message ?: "TDLib send failed"))
        }
    }

    override fun stop() {
        running = false
    }

    companion object {
        fun create(): JsonTransport? = try {
            val c = Class.forName("org.drinkless.tdlib.JsonClient")
            JsonTransport(
                c.getMethod("createClientId"),
                c.getMethod("send", Int::class.javaPrimitiveType, String::class.java),
                c.getMethod("receive", Double::class.javaPrimitiveType),
                c.getMethod("execute", String::class.java),
            )
        } catch (e: Throwable) {
            TdDiagnostics.add("JsonClient: ${e.javaClass.simpleName}")
            null
        }
    }
}

/**
 * TDLib builds that contain the typed API (org.drinkless.tdlib.Client and TdApi), which is what most
 * prebuilt Android libraries ship. Requests and answers are converted to and from JSON by reflection, so
 * the rest of the app talks to both flavours in the same way.
 */
class TypedTransport private constructor(
    private val createClient: Method,
    private val sendMethod: Method,
    private val handlerType: Class<*>,
) : TdTransport {

    private var client: Any? = null

    override fun start(onUpdate: (JSONObject) -> Unit) {
        client = createClient.invoke(null, handler { onUpdate(it) }, null, null)
    }

    override fun send(request: JSONObject, onResult: (JSONObject) -> Unit) {
        val function = try {
            fromJson(request, null)
        } catch (e: Throwable) {
            null
        }
        if (function == null) {
            onResult(errorJson(400, "Unsupported request ${request.optString("@type")}"))
            return
        }
        try {
            sendMethod.invoke(client, function, handler(onResult))
        } catch (e: Throwable) {
            onResult(errorJson(500, e.message ?: "TDLib send failed"))
        }
    }

    override fun stop() {
        client = null
    }

    private fun handler(onResult: (JSONObject) -> Unit): Any =
        Proxy.newProxyInstance(
            handlerType.classLoader,
            arrayOf(handlerType),
            InvocationHandler { proxy, method, args ->
                when (method.name) {
                    "onResult" -> {
                        val json = try {
                            toJson(args?.getOrNull(0)) as? JSONObject
                        } catch (e: Throwable) {
                            null
                        }
                        if (json != null) onResult(json)
                        null
                    }

                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.getOrNull(0)
                    "toString" -> "CloudNestTdHandler"
                    else -> null
                }
            },
        )

    // ---------- reflection <-> JSON ----------

    private fun snake(name: String): String = name.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase()

    private fun camel(name: String): String =
        name.split('_').mapIndexed { i, part -> if (i == 0) part else part.replaceFirstChar { it.uppercase() } }.joinToString("")

    private fun toJson(value: Any?): Any? = when (value) {
        null -> JSONObject.NULL
        is Boolean, is Int, is Long, is Double, is String -> value
        is Float -> value.toDouble()
        is ByteArray -> Base64.encodeToString(value, Base64.NO_WRAP)
        is IntArray -> JSONArray().also { array -> value.forEach { array.put(it) } }
        is LongArray -> JSONArray().also { array -> value.forEach { array.put(it) } }
        is Array<*> -> JSONArray().also { array -> value.forEach { array.put(toJson(it)) } }
        else -> {
            val json = JSONObject()
            json.put("@type", value.javaClass.simpleName.replaceFirstChar { it.lowercase() })
            for (field in value.javaClass.fields) {
                if (Modifier.isStatic(field.modifiers)) continue
                json.put(snake(field.name), toJson(field.get(value)))
            }
            json
        }
    }

    private fun fromJson(json: JSONObject, expected: Class<*>?): Any? {
        val typeName = json.optString("@type")
        val cls: Class<*> = if (typeName.isNotEmpty()) {
            Class.forName(TD_API + typeName.replaceFirstChar { it.uppercase() })
        } else {
            expected ?: return null
        }
        val instance = cls.getDeclaredConstructor().newInstance()
        val fields = cls.fields.associateBy { it.name }
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key.startsWith("@")) continue
            val field = fields[camel(key)] ?: continue
            field.set(instance, convert(json.get(key), field.type))
        }
        return instance
    }

    private fun convert(raw: Any, type: Class<*>): Any? = when {
        raw === JSONObject.NULL -> null
        type == Int::class.javaPrimitiveType || type == Int::class.javaObjectType -> (raw as Number).toInt()
        type == Long::class.javaPrimitiveType || type == Long::class.javaObjectType -> (raw as Number).toLong()
        type == Double::class.javaPrimitiveType || type == Double::class.javaObjectType -> (raw as Number).toDouble()
        type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType -> raw as Boolean
        type == String::class.java -> raw.toString()
        type == ByteArray::class.java -> Base64.decode(raw.toString(), Base64.DEFAULT)
        type.isArray -> {
            val array = raw as JSONArray
            val componentType = type.componentType
            val out = java.lang.reflect.Array.newInstance(componentType, array.length())
            for (i in 0 until array.length()) {
                java.lang.reflect.Array.set(out, i, convert(array.get(i), componentType))
            }
            out
        }

        else -> fromJson(raw as JSONObject, type)
    }

    companion object {
        private const val TD_API = "org.drinkless.tdlib.TdApi$"

        fun create(): TypedTransport? = try {
            try {
                System.loadLibrary("tdjni")
            } catch (e: Throwable) {
                TdDiagnostics.add("tdjni: ${e.javaClass.simpleName} ${e.message.orEmpty().take(80)}")
            }
            val client = Class.forName("org.drinkless.tdlib.Client")
            Class.forName("org.drinkless.tdlib.TdApi")
            val handlerType = Class.forName("org.drinkless.tdlib.Client\$ResultHandler")
            val create = client.methods.firstOrNull { it.name == "create" && it.parameterCount == 3 }
            val send = client.methods.firstOrNull { it.name == "send" && it.parameterCount == 2 }
            if (create == null || send == null) {
                TdDiagnostics.add("Client: create/send not found")
                null
            } else {
                TypedTransport(create, send, handlerType)
            }
        } catch (e: Throwable) {
            TdDiagnostics.add("Client: ${e.javaClass.simpleName} ${e.message.orEmpty().take(80)}")
            null
        }
    }
}
