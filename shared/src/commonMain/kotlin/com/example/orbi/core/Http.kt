package com.example.orbi.core

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

fun interface HttpPost {
    fun post(url: String, headers: Map<String, String>, body: String): Pair<Int, String>
}

object OkHttpPost : HttpPost {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun post(url: String, headers: Map<String, String>, body: String): Pair<Int, String> {
        val builder = Request.Builder()
            .url(url)
            .post(body.toRequestBody(jsonMediaType))
        headers.forEach { (k, v) -> builder.header(k, v) }
        client.newCall(builder.build()).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            return response.code to responseText
        }
    }

    /**
     * Streams an SSE HTTP response line by line.
     * On 2xx responses, invokes [onLine] for every line as it arrives and returns (code, "").
     * On non-2xx responses, reads and returns (code, errorBody) so callers can run retry/error logic.
     */
    fun postStream(
        url: String,
        headers: Map<String, String>,
        body: String,
        onLine: (String) -> Unit,
    ): Pair<Int, String> {
        val builder = Request.Builder()
            .url(url)
            .post(body.toRequestBody(jsonMediaType))
        headers.forEach { (k, v) -> builder.header(k, v) }
        val call = client.newCall(builder.build())
        call.execute().use { response ->
            val code = response.code
            val respBody = response.body ?: return code to ""
            if (code !in 200..299) {
                return code to respBody.string()
            }
            val source = respBody.source()
            while (true) {
                if (Thread.currentThread().isInterrupted) {
                    call.cancel()
                    break
                }
                val line = source.readUtf8Line() ?: break
                onLine(line)
            }
            return code to ""
        }
    }

    fun get(url: String, headers: Map<String, String>): Pair<Int, String> {
        val builder = Request.Builder()
            .url(url)
            .get()
        headers.forEach { (k, v) -> builder.header(k, v) }
        client.newCall(builder.build()).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            return response.code to responseText
        }
    }

    fun postForm(url: String, fields: Map<String, String>): Pair<Int, String> {
        val formBuilder = okhttp3.FormBody.Builder()
        fields.forEach { (k, v) -> formBuilder.add(k, v) }
        val request = Request.Builder()
            .url(url)
            .post(formBuilder.build())
            .build()
        client.newCall(request).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            return response.code to responseText
        }
    }
}
