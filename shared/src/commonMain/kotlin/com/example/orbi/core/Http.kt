package com.example.orbi.core

import kotlinx.coroutines.CancellationException
import okhttp3.Call
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Resilient DNS resolver for OkHttp clients:
 * 1. Tries [Dns.SYSTEM] first, sorting IPv4 addresses ahead of IPv6.
 * 2. Retries [Dns.SYSTEM] once after 200ms on [UnknownHostException].
 * 3. For public FQDNs only (never localhost, .local, .lan, .ts.net, or IP literals),
 *    falls back to DNS-over-HTTPS with a short TTL cache using a separate OkHttpClient
 *    backed by default [Dns.SYSTEM].
 */
object ResilientDns : Dns {
    private data class CachedDns(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long,
    )

    private val IPV4_LITERAL = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val LOCAL_SUFFIXES = listOf(
        ".local",
        ".lan",
        ".ts.net",
        ".internal",
        ".home",
        ".arpa",
        ".localhost",
        ".intranet",
        ".corp",
    )
    private val DOH_ENDPOINTS = listOf(
        "https://cloudflare-dns.com/dns-query",
        "https://1.1.1.1/dns-query",
        "https://8.8.8.8/resolve",
        "https://dns.google/resolve",
        "https://1.0.0.1/dns-query",
        "https://[2606:4700:4700::1111]/dns-query",
    )

    private val cache = ConcurrentHashMap<String, CachedDns>()

    private val dohClient: OkHttpClient = OkHttpClient.Builder()
        .dns(Dns.SYSTEM)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .build()

    fun sortIpv4First(addresses: List<InetAddress>): List<InetAddress> =
        addresses.sortedBy { if (it is Inet4Address) 0 else 1 }

    fun isPublicFqdn(hostname: String): Boolean {
        val clean = hostname.trim().trimEnd('.').lowercase()
        if (clean.isEmpty() || clean == "localhost") return false
        if (clean.startsWith("[") || clean.contains(":")) return false
        if (IPV4_LITERAL.matches(clean)) return false
        if (!clean.contains('.')) return false
        if (LOCAL_SUFFIXES.any { clean.endsWith(it) }) return false
        return true
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val firstError: UnknownHostException = try {
            val sys = Dns.SYSTEM.lookup(hostname)
            if (sys.isNotEmpty()) return sortIpv4First(sys)
            UnknownHostException("Empty system DNS result for $hostname")
        } catch (e: UnknownHostException) {
            e
        }

        try {
            Thread.sleep(200L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw firstError
        }

        try {
            val retrySys = Dns.SYSTEM.lookup(hostname)
            if (retrySys.isNotEmpty()) return sortIpv4First(retrySys)
        } catch (_: UnknownHostException) {
            // Proceed to DoH check below
        }

        if (!isPublicFqdn(hostname)) {
            throw firstError
        }

        val key = hostname.trim().trimEnd('.').lowercase()
        val now = System.currentTimeMillis()
        cache[key]?.let { hit ->
            if (hit.expiresAtMs > now && hit.addresses.isNotEmpty()) {
                return hit.addresses
            }
        }

        val dohResolved = resolveViaDoh(key)
        if (dohResolved != null && dohResolved.addresses.isNotEmpty()) {
            cache[key] = dohResolved
            return dohResolved.addresses
        }

        throw firstError
    }

    private fun resolveViaDoh(fqdn: String): CachedDns? {
        val encoded = URLEncoder.encode(fqdn, "UTF-8")
        for (base in DOH_ENDPOINTS) {
            val v4 = queryDohRecord(base, encoded, recordType = 1, queryType = "A")
            val v6 = if (v4.first.isEmpty()) {
                queryDohRecord(base, encoded, recordType = 28, queryType = "AAAA")
            } else {
                emptyList<InetAddress>() to v4.second
            }
            val combined = sortIpv4First((v4.first + v6.first).distinct())
            if (combined.isNotEmpty()) {
                val ttlSec = minOf(v4.second, v6.second).coerceIn(30L, 300L)
                return CachedDns(
                    addresses = combined,
                    expiresAtMs = System.currentTimeMillis() + ttlSec * 1000L,
                )
            }
        }
        return null
    }

    private fun queryDohRecord(
        baseUrl: String,
        encodedName: String,
        recordType: Int,
        queryType: String,
    ): Pair<List<InetAddress>, Long> = runCatching {
        val req = Request.Builder()
            .url("$baseUrl?name=$encodedName&type=$queryType")
            .header("Accept", "application/dns-json")
            .get()
            .build()
        dohClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList<InetAddress>() to 120L
            val raw = resp.body?.string().orEmpty()
            if (raw.isBlank()) return emptyList<InetAddress>() to 120L
            val json = JSONObject(raw)
            val answers = json.optJSONArray("Answer") ?: return emptyList<InetAddress>() to 120L
            val out = mutableListOf<InetAddress>()
            var minTtl = 300L
            for (i in 0 until answers.length()) {
                val item = answers.optJSONObject(i) ?: continue
                if (item.optInt("type", -1) != recordType) continue
                val data = item.optString("data", "").trim()
                val isLiteralIp = (recordType == 1 && IPV4_LITERAL.matches(data)) ||
                    (recordType == 28 && data.contains(':'))
                if (!isLiteralIp) continue
                val ttl = item.optLong("TTL", 120L)
                if (ttl > 0L && ttl < minTtl) minTtl = ttl
                runCatching { InetAddress.getByName(data) }.getOrNull()?.let(out::add)
            }
            out to minTtl
        }
    }.getOrElse { emptyList<InetAddress>() to 120L }
}

fun interface HttpPost {
    fun post(url: String, headers: Map<String, String>, body: String): Pair<Int, String>
}

object OkHttpPost : HttpPost {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()
    private val client: OkHttpClient = OkHttpClient.Builder()
        .dns(ResilientDns)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * Immediately aborts all in-flight HTTP requests and SSE streams (e.g. when the user taps Stop).
     */
    fun cancelAll() {
        val snapshot = activeCalls.toList()
        activeCalls.clear()
        snapshot.forEach { call -> runCatching { call.cancel() } }
    }

    private inline fun <T> executeTracked(call: Call, block: (Call) -> T): T {
        activeCalls.add(call)
        try {
            return block(call)
        } catch (e: IOException) {
            if (call.isCanceled()) throw CancellationException("HTTP request cancelled")
            throw e
        } finally {
            activeCalls.remove(call)
        }
    }

    override fun post(url: String, headers: Map<String, String>, body: String): Pair<Int, String> {
        val builder = Request.Builder()
            .url(url)
            .post(body.toRequestBody(jsonMediaType))
        headers.forEach { (k, v) -> builder.header(k, v) }
        return executeTracked(client.newCall(builder.build())) { call ->
            call.execute().use { response ->
                val responseText = response.body?.string().orEmpty()
                response.code to responseText
            }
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
        return executeTracked(client.newCall(builder.build())) { call ->
            call.execute().use { response ->
                val code = response.code
                val respBody = response.body ?: return@executeTracked code to ""
                if (code !in 200..299) {
                    return@executeTracked code to respBody.string()
                }
                val source = respBody.source()
                while (true) {
                    if (call.isCanceled() || Thread.currentThread().isInterrupted) {
                        call.cancel()
                        throw CancellationException("HTTP stream cancelled")
                    }
                    val line = source.readUtf8Line() ?: break
                    if (call.isCanceled()) throw CancellationException("HTTP stream cancelled")
                    onLine(line)
                }
                code to ""
            }
        }
    }

    fun get(url: String, headers: Map<String, String>): Pair<Int, String> {
        val builder = Request.Builder()
            .url(url)
            .get()
        headers.forEach { (k, v) -> builder.header(k, v) }
        return executeTracked(client.newCall(builder.build())) { call ->
            call.execute().use { response ->
                val responseText = response.body?.string().orEmpty()
                response.code to responseText
            }
        }
    }

    fun postForm(url: String, fields: Map<String, String>): Pair<Int, String> {
        val formBuilder = okhttp3.FormBody.Builder()
        fields.forEach { (k, v) -> formBuilder.add(k, v) }
        val request = Request.Builder()
            .url(url)
            .post(formBuilder.build())
            .build()
        return executeTracked(client.newCall(request)) { call ->
            call.execute().use { response ->
                val responseText = response.body?.string().orEmpty()
                response.code to responseText
            }
        }
    }
}
