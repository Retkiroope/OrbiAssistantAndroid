package com.example.orbi.core

import kotlin.math.hypot

data class ScreenNodeCandidate(
    val index: Int,
    val label: String,
    val centerX: Float,
    val centerY: Float,
    val width: Int = 0,
    val height: Int = 0,
)

data class ResolvedDragEndpoints(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val fromLabel: String,
    val toLabel: String,
    val sourceNodeIndex: Int? = null,
    val targetNodeIndex: Int? = null,
)

/**
 * Pure KMP helper for smart Accessibility screen element matching and drag-and-drop resolution:
 * - Ranks whole-word and emoji-stripped exact matches (e.g. "🤖 AI" for "AI", "☀️ Sun" for "Sun")
 *   far above accidental substrings ("Rain", "Mountain", "Sunflower", "Tsunami").
 * - Disambiguates duplicate elements on screen (e.g. Infinite Craft workspace board vs. bottom item drawer):
 *   prefers workspace/upper copies for drop targets (`to`) and non-overlapping drawer/lower copies for
 *   drag sources (`from`), so even self-merges like `drag_screen("Water", "Water")` drag a fresh copy
 *   onto the board copy instead of moving 0px.
 */
object ScreenElementMatcher {
    private val WORKSPACE_ALIASES = setOf(
        "workspace", "board", "canvas", "center", "middle", "play area", "työtila", "keskelle",
    )

    private val STRIP_DECORATION_REGEX = Regex("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$")
    private val NON_ALNUM_SPLIT_REGEX = Regex("[^\\p{L}\\p{N}]+")

    fun isWorkspaceAlias(target: String?): Boolean {
        val clean = target?.trim()?.lowercase().orEmpty()
        return clean in WORKSPACE_ALIASES
    }

    fun cleanCoreText(raw: String): String =
        raw.trim().replace(STRIP_DECORATION_REGEX, "").trim().lowercase()

    /**
     * Scores how well [nodeText] or [nodeDesc] matches [query]:
     * - 100: exact match after stripping leading/trailing emoji & symbols ("🤖 AI" == "AI")
     * -  95: exact raw lowercase match
     * -  82: exact whole-word token sequence match ("💧 Water" contains whole word "water", "Rain" does NOT match "ai")
     * -  65: startsWith on stripped core text (only for queries >= 3 chars to avoid "ai" -> "air")
     * -  35: substring fallback (only for queries >= 4 chars so short tokens like "AI"/"Sun"/"Man" never misfire)
     * -   0: no match
     */
    fun scoreMatch(query: String, nodeText: String?, nodeDesc: String? = null): Int {
        val qRaw = query.trim().lowercase()
        if (qRaw.isEmpty()) return 0
        val qCore = cleanCoreText(qRaw).ifEmpty { qRaw }

        val bestText = scoreSingle(qRaw, qCore, nodeText)
        val bestDesc = scoreSingle(qRaw, qCore, nodeDesc)
        return maxOf(bestText, bestDesc)
    }

    private fun scoreSingle(qRaw: String, qCore: String, candidateRaw: String?): Int {
        val raw = candidateRaw?.trim()?.lowercase().orEmpty()
        if (raw.isEmpty()) return 0
        if (raw == qRaw) return 100

        val core = cleanCoreText(raw)
        if (core.isNotEmpty() && core == qCore) return 100

        // Whole-word token match (handles multi-word targets like "Solar System" inside "🌌 Solar System")
        val qTokens = qCore.split(NON_ALNUM_SPLIT_REGEX).filter { it.isNotEmpty() }
        val cTokens = raw.split(NON_ALNUM_SPLIT_REGEX).filter { it.isNotEmpty() }
        if (qTokens.isNotEmpty() && cTokens.isNotEmpty()) {
            if (cTokens == qTokens) return 98
            if (containsTokenSequence(cTokens, qTokens)) return 82
        }

        if (qCore.length >= 3 && core.startsWith(qCore)) return 65
        if (qCore.length >= 4 && raw.contains(qCore)) return 35
        return 0
    }

    private fun containsTokenSequence(haystack: List<String>, needle: List<String>): Boolean {
        if (needle.size > haystack.size) return false
        val limit = haystack.size - needle.size
        for (i in 0..limit) {
            var allEq = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    allEq = false
                    break
                }
            }
            if (allEq) return true
        }
        return false
    }

    fun pickBestTapCandidate(
        query: String,
        candidates: List<ScreenNodeCandidate>,
    ): ScreenNodeCandidate? {
        val scored = candidates
            .map { it to scoreMatch(query, it.label) }
            .filter { it.second > 0 }
        if (scored.isEmpty()) return null
        val topScore = scored.maxOf { it.second }
        // Keep top-tier matches (within 15 points of best score, e.g. exact/core over substring)
        return scored
            .filter { it.second >= topScore - 15 }
            .sortedWith(
                compareByDescending<Pair<ScreenNodeCandidate, Int>> { it.second }
                    .thenBy { it.first.label.length }
                    .thenBy { it.first.centerY }
                    .thenBy { it.first.centerX }
            )
            .first()
            .first
    }

    fun resolveDrag(
        candidates: List<ScreenNodeCandidate>,
        screenW: Int,
        screenH: Int,
        from: String?,
        to: String?,
        fromX: Int?,
        fromY: Int?,
        toX: Int?,
        toY: Int?,
    ): Result<ResolvedDragEndpoints> {
        val w = screenW.coerceAtLeast(320).toFloat()
        val h = screenH.coerceAtLeast(480).toFloat()

        // 1. Resolve destination first so source selection can avoid picking the exact same node
        var targetNode: ScreenNodeCandidate? = null
        val endX: Float
        val endY: Float
        val toLabel: String

        when {
            toX != null && toY != null -> {
                endX = toX.toFloat().coerceIn(4f, w - 4f)
                endY = toY.toFloat().coerceIn(4f, h - 4f)
                toLabel = "(${endX.toInt()}, ${endY.toInt()})"
            }
            isWorkspaceAlias(to) || (to.isNullOrBlank() && toX == null && toY == null) -> {
                endX = w * 0.50f
                endY = h * 0.33f
                toLabel = to?.trim()?.takeIf { it.isNotEmpty() } ?: "workspace"
            }
            else -> {
                val qTo = to!!.trim()
                val matches = rankedMatches(qTo, candidates)
                if (matches.isEmpty()) {
                    return Result.failure(IllegalArgumentException("Could not find destination \"$qTo\" on screen."))
                }
                // Prefer workspace/board copy (upper half, below browser URL bar y >= 0.09*h) when duplicates exist
                val topBandMinY = h * 0.09f
                targetNode = matches.sortedWith(
                    compareBy<ScreenNodeCandidate> { if (it.centerY >= topBandMinY) 0 else 1 }
                        .thenBy { it.centerY }
                        .thenBy { it.centerX }
                ).first()
                endX = targetNode.centerX.coerceIn(4f, w - 4f)
                endY = targetNode.centerY.coerceIn(4f, h - 4f)
                toLabel = targetNode.label
            }
        }

        // 2. Resolve source
        var sourceNode: ScreenNodeCandidate? = null
        val startX: Float
        val startY: Float
        val fromLabel: String

        when {
            fromX != null && fromY != null -> {
                startX = fromX.toFloat().coerceIn(4f, w - 4f)
                startY = fromY.toFloat().coerceIn(4f, h - 4f)
                fromLabel = "(${startX.toInt()}, ${startY.toInt()})"
            }
            !from.isNullOrBlank() -> {
                val qFrom = from.trim()
                val matches = rankedMatches(qFrom, candidates)
                if (matches.isEmpty()) {
                    return Result.failure(IllegalArgumentException("Could not find source \"$qFrom\" on screen."))
                }
                val nonOverlapping = matches.filter { cand ->
                    cand.index != targetNode?.index && hypot(cand.centerX - endX, cand.centerY - endY) > 20f
                }
                val pool = nonOverlapping.ifEmpty { matches }
                // Prefer drawer/palette copy (larger centerY) when dragging onto the workspace/board
                sourceNode = pool.sortedWith(
                    compareByDescending<ScreenNodeCandidate> { it.centerY }
                        .thenBy { it.centerX }
                ).first()
                startX = sourceNode.centerX.coerceIn(4f, w - 4f)
                startY = sourceNode.centerY.coerceIn(4f, h - 4f)
                fromLabel = sourceNode.label
            }
            else -> {
                return Result.failure(IllegalArgumentException("Missing drag source ('from' text or from_x/from_y)."))
            }
        }

        return Result.success(
            ResolvedDragEndpoints(
                startX = startX,
                startY = startY,
                endX = endX,
                endY = endY,
                fromLabel = fromLabel,
                toLabel = toLabel,
                sourceNodeIndex = sourceNode?.index,
                targetNodeIndex = targetNode?.index,
            )
        )
    }

    private fun rankedMatches(query: String, candidates: List<ScreenNodeCandidate>): List<ScreenNodeCandidate> {
        val scored = candidates
            .map { it to scoreMatch(query, it.label) }
            .filter { it.second > 0 }
        if (scored.isEmpty()) return emptyList()
        val best = scored.maxOf { it.second }
        val threshold = if (best >= 80) 80 else best - 10
        return scored
            .filter { it.second >= threshold }
            .sortedByDescending { it.second }
            .map { it.first }
    }
}
