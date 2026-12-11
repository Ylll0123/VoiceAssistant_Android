package com.example.voiceassistant.network

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * 网络层：最底下的一层 HTTP。
 *
 * ## 为什么不用 Retrofit / OkHttp
 * 语音助手只有两个接口要打（`/chat/completions` 和几个公开数据源），
 * 引一套 HTTP 栈 + 序列化库只为两三个请求不划算，
 * 而且会让 APK 变大、构建变慢。这里是原生 [HttpURLConnection] +
 * 项目自带的极简 JSON 解析器（[com.example.voiceassistant.data.JsonLite]）。
 *
 * ## 约定
 * - 所有方法**阻塞**，只能在子线程调用（UI 线程调用会直接被系统判死）；
 * - 失败**返回 null / 抛异常**，不弹 Toast、不写界面——那是上层的职责。
 */
object Http {

    const val DEFAULT_TIMEOUT_MS = 7_000

    private const val UA = "VoiceAssistant/3.1 (Android; offline-first)"

    /** 阻塞式 GET，失败返回 null */
    fun get(url: String, timeoutMs: Int = DEFAULT_TIMEOUT_MS): String? = runCatching {
        // 飞行模式 / 没网：直接失败，别让用户干等 7 秒超时
        if (!NetworkState.isOnline()) return null
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Accept-Language", "zh-CN,zh")
            if (conn.responseCode !in 200..299) return@runCatching null
            readBody(conn)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * 阻塞式 POST（JSON）。
     *
     * @return 「响应体 to HTTP 状态码」；连接直接失败时响应体为 null。
     */
    fun postJson(
        url: String,
        apiKey: String,
        body: String,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS
    ): Pair<String?, Int> {
        // 没网就别连了：返回 (null, 0)，上层按「连不上」处理并回落本地
        if (!NetworkState.isOnline()) return null to 0
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            readBody(conn, code) to code
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 流式 POST（SSE）：模型吐一个字就回调一次，界面能立刻显示、语音能立刻开口。
     *
     * 协议是 OpenAI 兼容的 `stream:true`：响应体是一串
     * `data: {...}\n\n`，最后一行 `data: [DONE]`。
     *
     * @param onEvent 每收到一个完整事件回调一次，参数是 `data:` 后面的原文
     *        （`[DONE]` 也会传进去，由上层决定是否停止）。
     * @return 「HTTP 状态码 to 非 2xx 时的响应体」。连接直接失败时状态码为 0，
     *         响应体是给人看的原因（[describe]）。
     */
    fun postStream(
        url: String,
        apiKey: String,
        body: String,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        onEvent: (String) -> Unit
    ): Pair<Int, String?> {
        if (!NetworkState.isOnline()) return 0 to "没有网络"
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = timeoutMs
            // 流式下这个超时是「两段数据之间最多等多久」，不是总时长
            conn.readTimeout = timeoutMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "text/event-stream")
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code !in 200..299) return code to readBody(conn, code)

            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    // 空行是事件分隔，注释行（: ping）直接跳过
                    if (line.isEmpty() || line.startsWith(":")) continue
                    if (!line.startsWith("data:")) continue
                    val payload = line.removePrefix("data:").trim()
                    if (payload.isEmpty()) continue
                    onEvent(payload)
                    if (payload == "[DONE]") break
                }
            }
            code to null
        } catch (e: IOException) {
            // 已经读到一半断掉：上层会看到「有内容但没收尾」，按降级逻辑再试一次
            0 to describe(e, timeoutMs)
        } finally {
            conn.disconnect()
        }
    }

    private fun readBody(conn: HttpURLConnection, code: Int = conn.responseCode): String? {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return stream?.use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(4096)
            while (true) {
                val read = input.read(chunk)
                if (read <= 0) break
                buffer.write(chunk, 0, read)
            }
            String(buffer.toByteArray(), Charsets.UTF_8)
        }
    }

    /** 把网络异常翻成用户看得懂的中文 */
    fun describe(e: Throwable, timeoutMs: Int): String = when (e) {
        is SocketTimeoutException -> "请求超过 ${timeoutMs / 1000} 秒没回来（可能网络不通）"
        is UnknownHostException -> "域名解析不了，检查一下网络或接口地址"
        is ConnectException -> "连不上服务器，检查接口地址或网络"
        is SSLException -> "HTTPS 握手失败，检查接口地址"
        is IOException -> e.message?.takeIf { it.isNotBlank() } ?: "网络读写出错了"
        else -> e.message?.takeIf { it.isNotBlank() } ?: "请求失败"
    }
}
