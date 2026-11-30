package com.example.orbi.platform

import com.example.orbi.core.Reply

data class LocalLlmState(
    val isLoaded: Boolean = false,
    val isLoading: Boolean = false,
    val isGenerating: Boolean = false,
    val loadedModelId: String? = null,
    val loadedBackend: String? = null,
    val downloadedSizes: Map<String, Long> = emptyMap(),
    val importedFileName: String? = null,
    val downloadingModelId: String? = null,
    val downloadProgress: Float = 0f,
    val downloadedMb: Int = 0,
    val totalMb: Int = 0,
    val statusMessage: String? = null,
    val lastError: String? = null,
) {
    fun isDownloaded(modelId: String): Boolean = (downloadedSizes[modelId] ?: 0L) > 0L
    val hasAnyModel: Boolean get() = downloadedSizes.values.any { it > 0L }
}

data class LocalLlmOutcome(
    val reply: Reply,
    val escalateToCloud: Boolean = false,
)
