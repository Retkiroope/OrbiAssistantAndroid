package com.example.orbi.core

import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class UsageBucket {
    VERTEX_CLAUDE,
    GEMINI_PAID,
    ANTHROPIC_DIRECT,
    FREE_TIER,
}

data class MonthlyCreditSnapshot(
    val monthKey: String = CreditMonitor.currentMonthKey(),
    val vertexClaudeUsd: Double = 0.0,
    val vertexClaudeRequests: Int = 0,
    val vertexClaudeInputTokens: Long = 0L,
    val vertexClaudeOutputTokens: Long = 0L,
    val geminiPaidUsd: Double = 0.0,
    val geminiPaidRequests: Int = 0,
    val geminiPaidInputTokens: Long = 0L,
    val geminiPaidOutputTokens: Long = 0L,
    val anthropicDirectUsd: Double = 0.0,
    val anthropicDirectRequests: Int = 0,
    val freeRequests: Int = 0,
    val freeTokens: Long = 0L,
    val warned80Pct: Boolean = false,
) {
    /** Combined Google Cloud billing estimate covered by Google AI Ultra monthly credits. */
    val googleCloudTotalUsd: Double get() = vertexClaudeUsd + geminiPaidUsd
    val googleCloudTotalRequests: Int get() = vertexClaudeRequests + geminiPaidRequests
    val googleCloudTotalTokens: Long
        get() = vertexClaudeInputTokens + vertexClaudeOutputTokens +
            geminiPaidInputTokens + geminiPaidOutputTokens

    fun percentOf(budgetUsd: Double): Float {
        if (budgetUsd <= 0.0) return 0f
        return ((googleCloudTotalUsd / budgetUsd).toFloat()).coerceIn(0f, 1.5f)
    }
}

/**
 * Persistent monthly spend & token ledger for monitoring Google AI Ultra monthly cloud credits
 * (Vertex AI Claude + Paid Gemini Key 2) separately from Direct Anthropic API and Free tiers.
 * Auto-resets on the 1st of each calendar month.
 */
class CreditMonitor(private val file: File) {

    @Synchronized
    fun load(): MonthlyCreditSnapshot {
        val currentMonth = currentMonthKey()
        if (!file.isFile) return MonthlyCreditSnapshot(monthKey = currentMonth)
        return runCatching {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val savedMonth = obj.optString("monthKey")
            if (savedMonth != currentMonth) {
                val fresh = MonthlyCreditSnapshot(monthKey = currentMonth)
                persist(fresh)
                fresh
            } else {
                MonthlyCreditSnapshot(
                    monthKey = savedMonth,
                    vertexClaudeUsd = obj.optDouble("vertexClaudeUsd", 0.0),
                    vertexClaudeRequests = obj.optInt("vertexClaudeRequests", 0),
                    vertexClaudeInputTokens = obj.optLong("vertexClaudeInputTokens", 0L),
                    vertexClaudeOutputTokens = obj.optLong("vertexClaudeOutputTokens", 0L),
                    geminiPaidUsd = obj.optDouble("geminiPaidUsd", 0.0),
                    geminiPaidRequests = obj.optInt("geminiPaidRequests", 0),
                    geminiPaidInputTokens = obj.optLong("geminiPaidInputTokens", 0L),
                    geminiPaidOutputTokens = obj.optLong("geminiPaidOutputTokens", 0L),
                    anthropicDirectUsd = obj.optDouble("anthropicDirectUsd", 0.0),
                    anthropicDirectRequests = obj.optInt("anthropicDirectRequests", 0),
                    freeRequests = obj.optInt("freeRequests", 0),
                    freeTokens = obj.optLong("freeTokens", 0L),
                    warned80Pct = obj.optBoolean("warned80Pct", false),
                )
            }
        }.getOrElse { MonthlyCreditSnapshot(monthKey = currentMonth) }
    }

    @Synchronized
    fun record(
        bucket: UsageBucket,
        modelId: String,
        usage: TokenUsage,
        fallbackTokens: Int = 0,
    ): MonthlyCreditSnapshot {
        val current = load()
        val inTok = if (usage.totalTokens > 0) usage.inputTokens.toLong() else (fallbackTokens * 0.7).toLong()
        val outTok = if (usage.totalTokens > 0) usage.outputTokens.toLong() else (fallbackTokens * 0.3).toLong()
        val costUsd = estimateCostUsd(modelId, inTok, outTok, usage.cachedInputTokens.toLong(), usage.cacheWriteTokens.toLong())

        val updated = when (bucket) {
            UsageBucket.VERTEX_CLAUDE -> current.copy(
                vertexClaudeUsd = current.vertexClaudeUsd + costUsd,
                vertexClaudeRequests = current.vertexClaudeRequests + 1,
                vertexClaudeInputTokens = current.vertexClaudeInputTokens + inTok,
                vertexClaudeOutputTokens = current.vertexClaudeOutputTokens + outTok,
            )
            UsageBucket.GEMINI_PAID -> current.copy(
                geminiPaidUsd = current.geminiPaidUsd + costUsd,
                geminiPaidRequests = current.geminiPaidRequests + 1,
                geminiPaidInputTokens = current.geminiPaidInputTokens + inTok,
                geminiPaidOutputTokens = current.geminiPaidOutputTokens + outTok,
            )
            UsageBucket.ANTHROPIC_DIRECT -> current.copy(
                anthropicDirectUsd = current.anthropicDirectUsd + costUsd,
                anthropicDirectRequests = current.anthropicDirectRequests + 1,
            )
            UsageBucket.FREE_TIER -> current.copy(
                freeRequests = current.freeRequests + 1,
                freeTokens = current.freeTokens + inTok + outTok,
            )
        }
        persist(updated)
        return updated
    }

    @Synchronized
    fun markWarned80Pct(): MonthlyCreditSnapshot {
        val updated = load().copy(warned80Pct = true)
        persist(updated)
        return updated
    }

    @Synchronized
    fun resetCurrentMonth(): MonthlyCreditSnapshot {
        val fresh = MonthlyCreditSnapshot(monthKey = currentMonthKey())
        persist(fresh)
        return fresh
    }

    private fun persist(s: MonthlyCreditSnapshot) {
        runCatching {
            file.parentFile?.mkdirs()
            val obj = JSONObject().apply {
                put("monthKey", s.monthKey)
                put("vertexClaudeUsd", s.vertexClaudeUsd)
                put("vertexClaudeRequests", s.vertexClaudeRequests)
                put("vertexClaudeInputTokens", s.vertexClaudeInputTokens)
                put("vertexClaudeOutputTokens", s.vertexClaudeOutputTokens)
                put("geminiPaidUsd", s.geminiPaidUsd)
                put("geminiPaidRequests", s.geminiPaidRequests)
                put("geminiPaidInputTokens", s.geminiPaidInputTokens)
                put("geminiPaidOutputTokens", s.geminiPaidOutputTokens)
                put("anthropicDirectUsd", s.anthropicDirectUsd)
                put("anthropicDirectRequests", s.anthropicDirectRequests)
                put("freeRequests", s.freeRequests)
                put("freeTokens", s.freeTokens)
                put("warned80Pct", s.warned80Pct)
            }
            file.writeText(obj.toString(), Charsets.UTF_8)
        }
    }

    companion object {
        fun currentMonthKey(): String =
            SimpleDateFormat("yyyy-MM", Locale.US).format(Date())

        /**
         * Conservative published USD per 1M token pricing estimates so the credit cap
         * protects the user from unexpected overages.
         */
        fun estimateCostUsd(
            modelId: String,
            inputTokens: Long,
            outputTokens: Long,
            cachedInputTokens: Long = 0L,
            cacheWriteTokens: Long = 0L,
        ): Double {
            val id = modelId.lowercase(Locale.US)
            val (inPerM, outPerM) = when {
                id.contains("opus") -> 15.0 to 75.0
                id.contains("sonnet") -> 3.0 to 15.0
                id.contains("haiku") -> 1.0 to 5.0
                id.contains("carbon") -> 2.5 to 15.0
                id.contains("neon") || id.contains("pro") -> 1.5 to 10.0
                id.contains("flash-lite") -> 0.10 to 0.40
                id.contains("flash") || id.contains("hydrogen") -> 0.30 to 2.50
                else -> 3.0 to 15.0
            }
            val normalInput = (inputTokens - cachedInputTokens).coerceAtLeast(0L)
            val inputCost = (normalInput / 1_000_000.0) * inPerM
            val cacheReadCost = (cachedInputTokens / 1_000_000.0) * (inPerM * 0.1)
            val cacheWriteCost = (cacheWriteTokens / 1_000_000.0) * (inPerM * 1.25)
            val outputCost = (outputTokens / 1_000_000.0) * outPerM
            return (inputCost + cacheReadCost + cacheWriteCost + outputCost).coerceAtLeast(0.0)
        }

        fun formatUsd(amount: Double): String =
            if (amount > 0.0 && amount < 0.01) "<$0.01" else String.format(Locale.US, "$%.2f", amount)

        fun formatCompactTokens(tokens: Long): String = when {
            tokens >= 1_000_000L -> String.format(Locale.US, "%.2fM", tokens / 1_000_000.0)
            tokens >= 1_000L -> String.format(Locale.US, "%.1fk", tokens / 1_000.0)
            else -> "$tokens"
        }
    }
}
