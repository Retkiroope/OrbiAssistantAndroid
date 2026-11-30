package com.example.orbi.platform

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.example.orbi.core.Ask
import com.example.orbi.core.BrainError
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.PhoneTools
import com.example.orbi.core.Reply
import com.example.orbi.core.TokenUsage
import com.example.orbi.core.ToolRunner
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Application-scoped manager for on-device LiteRT-LM (.litertlm) models:
 * - Strictly owns Engine & Conversation on a single background executor thread.
 * - Never runs in the background: loads on demand, supports instant unload from RAM,
 *   and automatically unloads after the configured idle timeout.
 * - Supports in-app download (into filesDir/local_models), local .litertlm file import,
 *   GPU acceleration with automatic CPU fallback, and Orbi phone tool execution.
 */
class LocalLlmManager(private val appContext: Context) {
    private val modelsDir = File(appContext.filesDir, "local_models").apply { mkdirs() }
    private val cacheDir = File(appContext.cacheDir, "litertlm_cache").apply { mkdirs() }

    // Single-thread executor mandated by LiteRT-LM: all initialize/send/cancel/close run here.
    private val lmExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "orbi-litertlm").apply { isDaemon = true }
    }
    private val lmDispatcher = lmExecutor.asCoroutineDispatcher()
    private val managerScope = CoroutineScope(lmDispatcher + SupervisorJob())
    private val downloadScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val engineMutex = Mutex()

    private var engine: Engine? = null
    private var activeConversation: Conversation? = null
    private var loadedPath: String? = null
    private var loadedGpu: Boolean = false
    @Volatile private var busyGenerating: Boolean = false

    private var idleUnloadJob: Job? = null
    private var downloadJob: Job? = null
    @Volatile private var activeDownloadCall: Call? = null

    private val downloadClient = OkHttpClient.Builder()
        .dns(com.example.orbi.core.ResilientDns)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _state = MutableStateFlow(LocalLlmState())
    val state: StateFlow<LocalLlmState> = _state.asStateFlow()

    init {
        refreshDownloadedFiles()
    }

    fun refreshDownloadedFiles() {
        val map = mutableMapOf<String, Long>()
        for (spec in Models.LOCAL_SPECS) {
            val f = modelFile(spec.id)
            if (f.exists() && f.length() >= spec.minExpectedBytes) {
                map[spec.id] = f.length()
            }
        }
        val importedFile = modelFile(Models.LOCAL_IMPORTED_ID)
        var importedName: String? = null
        if (importedFile.exists() && importedFile.length() > 10L * 1024L * 1024L) {
            map[Models.LOCAL_IMPORTED_ID] = importedFile.length()
            importedName = readImportedLabel() ?: importedFile.name
        }
        _state.update { it.copy(downloadedSizes = map, importedFileName = importedName) }
    }

    fun hasModelFile(modelId: String): Boolean {
        val f = modelFile(modelId)
        val spec = Models.localSpec(modelId)
        val minBytes = spec?.minExpectedBytes ?: (10L * 1024L * 1024L)
        return f.exists() && f.length() >= minBytes
    }

    fun firstAvailableModelId(): String? {
        for (spec in Models.LOCAL_SPECS) {
            if (hasModelFile(spec.id)) return spec.id
        }
        if (hasModelFile(Models.LOCAL_IMPORTED_ID)) return Models.LOCAL_IMPORTED_ID
        return null
    }

    private fun modelFile(modelId: String): File {
        val spec = Models.localSpec(modelId)
        return if (spec != null) {
            File(modelsDir, spec.fileName)
        } else {
            File(modelsDir, "custom_imported.litertlm")
        }
    }

    private fun importedLabelFile(): File = File(modelsDir, "custom_imported.name")

    private fun readImportedLabel(): String? = runCatching {
        importedLabelFile().takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    // ---- Model Download / Import / Delete ----

    fun downloadModel(modelId: String, lang: Lang) {
        val spec = Models.localSpec(modelId) ?: return
        if (_state.value.downloadingModelId != null) return

        downloadJob?.cancel()
        downloadJob = downloadScope.launch {
            val targetFile = modelFile(modelId)
            val partFile = File(modelsDir, "${spec.fileName}.part")
            _state.update {
                it.copy(
                    downloadingModelId = modelId,
                    downloadProgress = 0f,
                    downloadedMb = 0,
                    totalMb = spec.approxSizeMb,
                    statusMessage = lang.t("Connecting to Hugging Face…", "Yhdistetään Hugging Faceen…"),
                    lastError = null,
                )
            }
            try {
                val request = Request.Builder()
                    .url(spec.downloadUrl)
                    .header("User-Agent", "OrbiAndroid/2.0")
                    .build()
                val call = downloadClient.newCall(request)
                activeDownloadCall = call

                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val msg = when (resp.code) {
                            401, 403 -> lang.t(
                                "${spec.label} requires accepting Google's free license on Hugging Face. Try Qwen3 0.6B (1-tap) or download ${spec.fileName} in your browser and tap Import.",
                                "${spec.label} vaatii ilmaisen lisenssin hyväksynnän Hugging Facessa. Kokeile Qwen3 0.6B (suora lataus) tai lataa ${spec.fileName} selaimella ja valitse Tuo.",
                            )
                            else -> lang.t(
                                "Download failed (HTTP ${resp.code}). Check connection and retry.",
                                "Lataus epäonnistui (HTTP ${resp.code}). Tarkista yhteys ja yritä uudelleen.",
                            )
                        }
                        _state.update {
                            it.copy(
                                downloadingModelId = null,
                                downloadProgress = 0f,
                                statusMessage = null,
                                lastError = msg,
                            )
                        }
                        return@launch
                    }

                    val body = resp.body ?: throw IllegalStateException("Empty download body")
                    val contentLength = body.contentLength()
                    val expectedTotalBytes = if (contentLength > 0L) contentLength else (spec.approxSizeMb.toLong() * 1024L * 1024L)
                    val totalMb = (expectedTotalBytes / (1024L * 1024L)).toInt().coerceAtLeast(1)

                    if (partFile.exists()) partFile.delete()
                    var downloaded = 0L
                    var lastUiMs = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n == -1) break
                                output.write(buf, 0, n)
                                downloaded += n
                                val now = System.currentTimeMillis()
                                if (now - lastUiMs >= 200L) {
                                    lastUiMs = now
                                    val frac = (downloaded.toFloat() / expectedTotalBytes.toFloat()).coerceIn(0f, 0.99f)
                                    val dlMb = (downloaded / (1024L * 1024L)).toInt()
                                    _state.update {
                                        it.copy(
                                            downloadProgress = frac,
                                            downloadedMb = dlMb,
                                            totalMb = totalMb,
                                            statusMessage = lang.t(
                                                "Downloading ${spec.label}: $dlMb / $totalMb MB",
                                                "Ladataan ${spec.label}: $dlMb / $totalMb Mt",
                                            ),
                                        )
                                    }
                                }
                            }
                            output.flush()
                        }
                    }

                    if (downloaded < spec.minExpectedBytes) {
                        partFile.delete()
                        _state.update {
                            it.copy(
                                downloadingModelId = null,
                                downloadProgress = 0f,
                                statusMessage = null,
                                lastError = lang.t(
                                    "Downloaded file was incomplete (${downloaded / (1024 * 1024)} MB). Please retry.",
                                    "Ladattu tiedosto jäi vajaaksi (${downloaded / (1024 * 1024)} Mt). Yritä uudelleen.",
                                ),
                            )
                        }
                        return@launch
                    }

                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                    refreshDownloadedFiles()
                    _state.update {
                        it.copy(
                            downloadingModelId = null,
                            downloadProgress = 1f,
                            statusMessage = lang.t(
                                "${spec.label} downloaded & ready offline!",
                                "${spec.label} ladattu ja valmis offline-käyttöön!",
                            ),
                            lastError = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                partFile.delete()
                _state.update {
                    it.copy(
                        downloadingModelId = null,
                        downloadProgress = 0f,
                        statusMessage = lang.t("Download cancelled.", "Lataus peruutettu."),
                    )
                }
                throw e
            } catch (e: Exception) {
                partFile.delete()
                val msg = if (activeDownloadCall?.isCanceled() == true) {
                    lang.t("Download cancelled.", "Lataus peruutettu.")
                } else {
                    lang.t("Download error: ${e.message}", "Latausvirhe: ${e.message}")
                }
                _state.update {
                    it.copy(
                        downloadingModelId = null,
                        downloadProgress = 0f,
                        statusMessage = null,
                        lastError = msg,
                    )
                }
            } finally {
                activeDownloadCall = null
            }
        }
    }

    fun cancelDownload() {
        runCatching { activeDownloadCall?.cancel() }
        downloadJob?.cancel()
        downloadJob = null
    }

    fun importModelFromUri(uri: Uri, lang: Lang, onImported: (Boolean) -> Unit = {}) {
        downloadScope.launch {
            _state.update {
                it.copy(
                    statusMessage = lang.t("Importing .litertlm model…", "Tuodaan .litertlm-mallia…"),
                    lastError = null,
                )
            }
            val displayName = resolveDisplayName(uri) ?: "custom.litertlm"
            if (!displayName.endsWith(".litertlm", ignoreCase = true)) {
                _state.update {
                    it.copy(
                        statusMessage = null,
                        lastError = lang.t(
                            "Please choose a .litertlm file from Hugging Face litert-community.",
                            "Valitse .litertlm-tiedosto (esim. Hugging Face litert-community).",
                        ),
                    )
                }
                withContext(Dispatchers.Main) { onImported(false) }
                return@launch
            }

            val target = modelFile(Models.LOCAL_IMPORTED_ID)
            val part = File(modelsDir, "custom_imported.part")
            try {
                // Unload if imported model was previously loaded
                if (_state.value.loadedModelId == Models.LOCAL_IMPORTED_ID) {
                    unloadBlocking()
                }
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Could not open selected file")
                var copied = 0L
                input.use { src ->
                    FileOutputStream(part).use { dst ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = src.read(buf)
                            if (n == -1) break
                            dst.write(buf, 0, n)
                            copied += n
                        }
                        dst.flush()
                    }
                }
                if (copied < 10L * 1024L * 1024L) {
                    part.delete()
                    throw IllegalStateException("File is too small to be a valid .litertlm model.")
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                importedLabelFile().writeText(displayName)
                refreshDownloadedFiles()
                _state.update {
                    it.copy(
                        statusMessage = lang.t("Imported $displayName!", "Tuotiin $displayName!"),
                        lastError = null,
                    )
                }
                withContext(Dispatchers.Main) { onImported(true) }
            } catch (e: Exception) {
                part.delete()
                _state.update {
                    it.copy(
                        statusMessage = null,
                        lastError = lang.t("Import failed: ${e.message}", "Tuonti epäonnistui: ${e.message}"),
                    )
                }
                withContext(Dispatchers.Main) { onImported(false) }
            }
        }
    }

    fun deleteModel(modelId: String, lang: Lang) {
        managerScope.launch {
            engineMutex.withLock {
                if (_state.value.loadedModelId == modelId) {
                    releaseLocked()
                }
            }
            val f = modelFile(modelId)
            runCatching { if (f.exists()) f.delete() }
            if (modelId == Models.LOCAL_IMPORTED_ID) {
                runCatching { importedLabelFile().delete() }
            }
            refreshDownloadedFiles()
            _state.update {
                it.copy(
                    statusMessage = lang.t("Model removed from storage.", "Malli poistettu tallennustilasta."),
                    lastError = null,
                )
            }
        }
    }

    // ---- Engine Lifecycle (Strict Single-Owner, Zero Background Load) ----

    fun unload() {
        idleUnloadJob?.cancel()
        idleUnloadJob = null
        managerScope.launch {
            engineMutex.withLock {
                releaseLocked()
            }
        }
    }

    private suspend fun unloadBlocking() {
        idleUnloadJob?.cancel()
        idleUnloadJob = null
        withContext(lmDispatcher) {
            engineMutex.withLock {
                releaseLocked()
            }
        }
    }

    fun cancelActiveGeneration() {
        managerScope.launch {
            runCatching { activeConversation?.cancelProcess() }
        }
    }

    private suspend fun ensureLoadedLocked(
        modelId: String,
        useGpu: Boolean,
        lang: Lang,
        onStep: (String) -> Unit,
    ): Engine {
        val file = modelFile(modelId)
        if (!hasModelFile(modelId)) {
            throw BrainError(
                lang.t(
                    "Local AI model is not downloaded yet. Open Settings → AI & Phone → On-Device Local AI to download Qwen3 0.6B or import a .litertlm file.",
                    "Paikallista AI-mallia ei ole vielä ladattu. Avaa Asetukset → AI & Puhelin → Paikallinen AI ladataksesi Qwen3 0.6B -mallin tai tuodaksesi .litertlm-tiedoston.",
                )
            )
        }

        val existing = engine
        if (existing != null && loadedPath == file.absolutePath && loadedGpu == useGpu) {
            return existing
        }

        if (existing != null) {
            releaseLocked()
        }

        val label = Models.shortLabel(modelId)
        onStep(lang.t("Loading $label into RAM…", "Ladataan $label muistiin…"))
        _state.update { it.copy(isLoading = true, lastError = null) }

        val preferredBackend: Backend = if (useGpu) Backend.GPU() else Backend.CPU()
        var chosenBackendName = if (useGpu) "GPU" else "CPU"

        val initializedEngine = try {
            val cfg = EngineConfig(
                modelPath = file.absolutePath,
                backend = preferredBackend,
                cacheDir = cacheDir.absolutePath,
            )
            val created = Engine(cfg)
            created.initialize()
            created
        } catch (gpuErr: Throwable) {
            if (useGpu) {
                Log.w(TAG, "GPU backend failed; falling back to CPU", gpuErr)
                onStep(lang.t("GPU unavailable — switching to CPU…", "GPU ei käytettävissä — vaihdetaan CPU:lle…"))
                chosenBackendName = "CPU"
                val fallbackCfg = EngineConfig(
                    modelPath = file.absolutePath,
                    backend = Backend.CPU(),
                    cacheDir = cacheDir.absolutePath,
                )
                val fallback = Engine(fallbackCfg)
                try {
                    fallback.initialize()
                    fallback
                } catch (cpuErr: Throwable) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            lastError = cpuErr.message ?: cpuErr.toString(),
                        )
                    }
                    throw BrainError(
                        lang.t(
                            "Could not load local model: ${cpuErr.message}",
                            "Paikallisen mallin lataus epäonnistui: ${cpuErr.message}",
                        )
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        isLoading = false,
                        lastError = gpuErr.message ?: gpuErr.toString(),
                    )
                }
                throw BrainError(
                    lang.t(
                        "Could not load local model: ${gpuErr.message}",
                        "Paikallisen mallin lataus epäonnistui: ${gpuErr.message}",
                    )
                )
            }
        }

        // Only assign engine AFTER initialize() succeeded (mandated by LiteRT-LM)
        engine = initializedEngine
        loadedPath = file.absolutePath
        loadedGpu = (chosenBackendName == "GPU")
        _state.update {
            it.copy(
                isLoaded = true,
                isLoading = false,
                loadedModelId = modelId,
                loadedBackend = chosenBackendName,
                lastError = null,
            )
        }
        return initializedEngine
    }

    private suspend fun releaseLocked() {
        while (busyGenerating) {
            runCatching { activeConversation?.cancelProcess() }
            delay(80L)
        }
        activeConversation?.let { conv ->
            activeConversation = null
            runCatching { conv.close() }
        }
        engine?.let { eng ->
            engine = null
            runCatching { eng.close() }
        }
        loadedPath = null
        loadedGpu = false
        _state.update {
            it.copy(
                isLoaded = false,
                isLoading = false,
                isGenerating = false,
                loadedModelId = null,
                loadedBackend = null,
            )
        }
    }

    private fun scheduleIdleUnload(autoUnloadMinutes: Int) {
        idleUnloadJob?.cancel()
        idleUnloadJob = null
        if (autoUnloadMinutes <= 0) {
            unload()
            return
        }
        idleUnloadJob = managerScope.launch {
            delay(autoUnloadMinutes * 60_000L)
            engineMutex.withLock {
                if (!busyGenerating) {
                    releaseLocked()
                }
            }
        }
    }

    // ---- Prompt Execution + Offline Phone Tool Calling ----

    /**
     * Asynchronously pre-warms the local model into RAM on [lmDispatcher] so loading overlaps
     * in parallel with fast actions (e.g. reading the screen or speech draft review).
     * Idempotent: no-op if already loaded or currently loading, and still schedules auto-unload.
     */
    fun prewarm(
        modelId: String,
        useGpu: Boolean,
        autoUnloadMinutes: Int,
        lang: Lang,
    ) {
        val snap = _state.value
        if (snap.isLoaded && snap.loadedModelId == modelId) return
        if (snap.isLoading) return
        if (!hasModelFile(modelId)) return
        idleUnloadJob?.cancel()
        idleUnloadJob = null
        managerScope.launch {
            engineMutex.withLock {
                runCatching {
                    ensureLoadedLocked(modelId, useGpu, lang) { /* silent parallel prewarm */ }
                }
                if (!busyGenerating) {
                    scheduleIdleUnload(autoUnloadMinutes)
                }
            }
        }
    }

    suspend fun respond(
        ask: Ask,
        modelId: String,
        useGpu: Boolean,
        autoUnloadMinutes: Int,
        tools: ToolRunner,
    ): Reply = respondRouted(
        ask = ask,
        modelId = modelId,
        useGpu = useGpu,
        autoUnloadMinutes = autoUnloadMinutes,
        tools = tools,
        allowCloudEscalation = false,
    ).reply

    suspend fun respondRouted(
        ask: Ask,
        modelId: String,
        useGpu: Boolean,
        autoUnloadMinutes: Int,
        tools: ToolRunner,
        allowCloudEscalation: Boolean = false,
        toolFocused: Boolean = false,
    ): LocalLlmOutcome = withContext(lmDispatcher) {
        idleUnloadJob?.cancel()
        idleUnloadJob = null

        engineMutex.withLock {
            val eng = ensureLoadedLocked(modelId, useGpu, ask.lang, ask.onStep)
            val systemPrompt = buildLocalSystemPrompt(ask, allowCloudEscalation, toolFocused)
            val promptWithHistory = buildPromptWithRecentHistory(ask)

            val conv = eng.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(systemPrompt),
                    samplerConfig = SamplerConfig(
                        topK = 24,
                        topP = 0.9,
                        temperature = if (toolFocused) 0.25 else 0.35,
                    ),
                )
            )
            activeConversation = conv
            busyGenerating = true
            _state.update { it.copy(isGenerating = true) }

            val collectedThinking = mutableListOf<String>()
            val toolResultLog = mutableListOf<String>()
            var finalOutput = ""
            var shouldEscalate = false

            try {
                ask.onStep(
                    when {
                        allowCloudEscalation -> ask.lang.t("Checking locally first…", "Tarkistetaan ensin paikallisesti…")
                        toolFocused -> ask.lang.t("OrbiTools Smart thinking…", "OrbiTools Smart miettii…")
                        else -> ask.lang.t("Thinking offline…", "Mietitään paikallisesti…")
                    }
                )
                var currentInput = promptWithHistory

                val tracker = if (!allowCloudEscalation) {
                    com.example.orbi.core.StreamProgressTracker(ask, Models.shortLabel(modelId))
                } else null

                for (round in 1..MAX_LOCAL_TOOL_ROUNDS) {
                    if (ask.isCancelled()) throw CancellationException("Stopped by user")
                    val rawBuilder = StringBuilder()
                    var hideStreamForTool = false
                    conv.sendMessageAsync(currentInput).collect { chunk ->
                        val piece = chunk.toString()
                        rawBuilder.append(piece)
                        if (tracker != null && !hideStreamForTool) {
                            val soFar = rawBuilder.toString().trimStart()
                            if (soFar.startsWith("[[TOOL:", ignoreCase = true) || soFar.startsWith("[[")) {
                                hideStreamForTool = true
                            } else if (soFar.length >= 2) {
                                tracker.onTextDelta(piece)
                            }
                        }
                    }
                    val raw = rawBuilder.toString().trim()
                    val (thought, cleaned) = extractThinkBlock(raw)
                    if (!thought.isNullOrBlank()) collectedThinking.add(thought)

                    val toolCalls = parseToolCalls(cleaned)
                    if (allowCloudEscalation && round == 1 && toolCalls.isEmpty() &&
                        cleaned.contains(ESCALATE_MARKER, ignoreCase = true)
                    ) {
                        shouldEscalate = true
                        break
                    }

                    if (toolCalls.isEmpty()) {
                        finalOutput = cleaned
                        break
                    }

                    val roundResults = mutableListOf<String>()
                    for ((toolName, argsJson) in toolCalls) {
                        if (ask.isCancelled()) throw CancellationException("Stopped by user")
                        ask.onStep(PhoneTools.step(toolName, ask.lang))
                        val res = withContext(Dispatchers.IO) { tools.run(toolName, argsJson) }
                        roundResults.add("$toolName -> $res")
                        toolResultLog.add(res)
                    }

                    // If we ran clear direct actions (like play_on_spotify / open_app / set_volume)
                    // and no screen-reading follow-up is needed, finish fast for snappy local UX!
                    val needsFollowUpReasoning = toolCalls.any { (name, _) ->
                        name in setOf("read_screen", "clipboard_read", "recall", "system_status", "get_datetime", "calculate")
                    }
                    if (!needsFollowUpReasoning || round == MAX_LOCAL_TOOL_ROUNDS) {
                        finalOutput = toolResultLog.joinToString("\n")
                        break
                    }

                    ask.onStep(ask.lang.t("Summarizing result…", "Kootaan vastausta…"))
                    // Summarize live tool results in a fresh zero-history conversation so previous
                    // screen scans / clipboard / status turns in chat history never bleed into the answer.
                    val langName = if (ask.lang == Lang.FI) "Finnish" else "English"
                    val summarySys = "You are OrbiTools Smart, a concise on-device Android assistant. " +
                        "Always reply in plain, natural $langName. " +
                        "Use ONLY the current tool output below to answer the user concisely. " +
                        "Do NOT mention or repeat anything that is not in the current tool output."
                    val summaryConv = eng.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(summarySys),
                            samplerConfig = SamplerConfig(topK = 24, topP = 0.9, temperature = 0.2),
                        )
                    )
                    activeConversation = summaryConv
                    val summaryInput = "User asked: \"${ask.text}\"\nCurrent tool output:\n" +
                        "${roundResults.joinToString("\n").take(3500)}\n\n" +
                        "Answer concisely in $langName based ONLY on this current tool output."
                    val sumBuilder = StringBuilder()
                    try {
                        summaryConv.sendMessageAsync(summaryInput).collect { chunk ->
                            val piece = chunk.toString()
                            sumBuilder.append(piece)
                            tracker?.onTextDelta(piece)
                        }
                        tracker?.flushFinalPreview()
                    } finally {
                        activeConversation = conv
                        runCatching { summaryConv.close() }
                    }
                    val (sumThought, sumCleaned) = extractThinkBlock(sumBuilder.toString().trim())
                    if (!sumThought.isNullOrBlank()) collectedThinking.add(sumThought)
                    finalOutput = sumCleaned.ifBlank { toolResultLog.joinToString("\n") }
                    break
                }
            } catch (e: CancellationException) {
                runCatching { conv.cancelProcess() }
                throw e
            } finally {
                busyGenerating = false
                _state.update { it.copy(isGenerating = false) }
                activeConversation = null
                runCatching { conv.close() }
                scheduleIdleUnload(autoUnloadMinutes)
            }

            if (shouldEscalate) {
                return@withContext LocalLlmOutcome(
                    reply = Reply(text = "", model = modelId),
                    escalateToCloud = true,
                )
            }

            val cleanReply = finalOutput
                .replace(TOOL_MARKER_REGEX, "")
                .replace(ESCALATE_MARKER, "", ignoreCase = true)
                .trim()
                .ifBlank { toolResultLog.joinToString("\n") }
                .ifBlank { ask.lang.t("(no answer)", "(ei vastausta)") }

            val estIn = (systemPrompt.length + promptWithHistory.length) / 4
            val estOut = cleanReply.length / 4
            LocalLlmOutcome(
                reply = Reply(
                    text = cleanReply,
                    model = modelId,
                    thinking = collectedThinking.joinToString("\n\n").ifBlank { null },
                    usage = TokenUsage(inputTokens = estIn, outputTokens = estOut),
                ),
                escalateToCloud = false,
            )
        }
    }

    /**
     * Single-pass on-device summarization for verbose instant tool outputs (such as `read_screen`)
     * when OrbiTools Smart mode is enabled. Runs fast without any multi-round tool-calling loop.
     */
    suspend fun summarizeToolOutput(
        userPrompt: String,
        toolName: String,
        rawToolOutput: String,
        lang: Lang,
        modelId: String,
        useGpu: Boolean,
        autoUnloadMinutes: Int,
        onStep: (String) -> Unit,
        onStreamText: (String) -> Unit = {},
        onStreamThinking: (String) -> Unit = {},
    ): Reply = withContext(lmDispatcher) {
        idleUnloadJob?.cancel()
        idleUnloadJob = null

        engineMutex.withLock {
            val eng = ensureLoadedLocked(modelId, useGpu, lang, onStep)
            val langName = if (lang == Lang.FI) "Finnish" else "English"
            val sys = "You are OrbiTools Smart, a concise on-device Android assistant. " +
                "Always reply in plain, natural $langName. " +
                "Summarize ONLY the current tool output below to answer the user's question in 1–4 short sentences " +
                "(or a few crisp bullets if helpful). Do NOT invent items not in the output and do NOT dump every raw UI button or label."
            val conv = eng.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(sys),
                    samplerConfig = SamplerConfig(
                        topK = 24,
                        topP = 0.9,
                        temperature = 0.25,
                    ),
                )
            )
            activeConversation = conv
            busyGenerating = true
            _state.update { it.copy(isGenerating = true) }

            val trimmedOutput = rawToolOutput.take(3500)
            val input = "User asked: \"$userPrompt\"\nTool ($toolName) output:\n$trimmedOutput\n\n" +
                "Give a clear, concise summary in $langName answering what is on screen."

            val rawBuilder = StringBuilder()
            try {
                onStep(
                    lang.t(
                        "Summarizing screen with OrbiTools Smart…",
                        "Tiivistetään näyttöä (OrbiTools Smart)…",
                    )
                )
                val tracker = com.example.orbi.core.StreamProgressTracker(
                    Ask(
                        history = emptyList(),
                        text = userPrompt,
                        spoken = false,
                        lang = lang,
                        notes = emptyList(),
                        onStep = onStep,
                        onStreamText = onStreamText,
                        onStreamThinking = onStreamThinking,
                    ),
                    Models.shortLabel(modelId),
                )
                conv.sendMessageAsync(input).collect { chunk ->
                    val piece = chunk.toString()
                    rawBuilder.append(piece)
                    tracker.onTextDelta(piece)
                }
                tracker.flushFinalPreview()
            } catch (e: CancellationException) {
                runCatching { conv.cancelProcess() }
                throw e
            } finally {
                busyGenerating = false
                _state.update { it.copy(isGenerating = false) }
                activeConversation = null
                runCatching { conv.close() }
                scheduleIdleUnload(autoUnloadMinutes)
            }

            val raw = rawBuilder.toString().trim()
            val (thought, cleaned) = extractThinkBlock(raw)
            val finalText = cleaned.replace(TOOL_MARKER_REGEX, "").trim().ifBlank { rawToolOutput }
            Reply(
                text = finalText,
                model = modelId,
                thinking = thought,
                usage = TokenUsage(
                    inputTokens = (sys.length + input.length) / 4,
                    outputTokens = finalText.length / 4,
                ),
            )
        }
    }

    private fun buildLocalSystemPrompt(
        ask: Ask,
        allowCloudEscalation: Boolean = false,
        toolFocused: Boolean = false,
    ): String {
        val langName = if (ask.lang == Lang.FI) "Finnish" else "English"
        val notesLine = if (ask.notes.isNotEmpty()) {
            "User notes: " + ask.notes.takeLast(6).joinToString("; ")
        } else ""
        val modeRules = if (toolFocused) {
            "ORBITOOLS SMART MODE: Your primary job is to translate natural user requests into Orbi phone tool calls and execute them. " +
                "Whenever the user wants to control the phone, open/play media, type/paste/tap on screen, calculate, set timers/alarms, or check device info, output ONLY the exact [[TOOL:...]] line(s) with valid JSON (you may output multiple lines in order for multi-step commands). " +
                "If no phone tool applies, give a short, helpful offline answer in $langName."
        } else {
            "Rules: If the user asks to perform a phone action, output ONLY the needed [[TOOL:...]] line(s) with valid JSON. Otherwise answer briefly and clearly in $langName."
        }
        val template = ask.customLocalPrompt.trim().ifEmpty {
            com.example.orbi.core.SystemPrompt.defaultLocalTemplate(ask.accessibilityEnabled)
        }
        return template
            .replace("{lang}", langName)
            .replace("{notes}", notesLine)
            .replace("{modeRules}", modeRules)
            .trim()
    }

    private fun buildPromptWithRecentHistory(ask: Ask): String {
        val recent = ask.history
            .filter { it.role == "user" || it.role == "assistant" }
            .takeLast(4)
        if (recent.isEmpty()) return ask.text
        return buildString {
            append("Recent conversation:\n")
            for (t in recent) {
                val speaker = if (t.role == "user") "User" else "Orbi"
                append("$speaker: ${t.text.take(260)}\n")
            }
            append("\nUser: ${ask.text}")
        }
    }

    private fun extractThinkBlock(raw: String): Pair<String?, String> {
        val match = THINK_TAG_REGEX.find(raw) ?: return null to raw
        val thought = match.groupValues[1].trim()
        val cleaned = raw.replace(THINK_TAG_REGEX, "").trim()
        return thought.takeIf { it.isNotEmpty() } to cleaned
    }

    private fun parseToolCalls(text: String): List<Pair<String, JSONObject>> {
        val toolMap = PhoneTools.ALL.associateBy { it.name }
        val results = mutableListOf<Pair<String, JSONObject>>()
        TOOL_MARKER_REGEX.findAll(text).forEach { m ->
            val name = m.groupValues[1].trim().lowercase().replace('-', '_')
            val rawArg = m.groupValues.getOrNull(2)?.trim().orEmpty()
            val spec = toolMap[name] ?: return@forEach
            val obj = parseToolArgPayload(rawArg, spec)
            results.add(name to obj)
        }
        if (results.isEmpty()) {
            // Recover when a compact local model emits a bare tool name like "read-screen" or "`read_screen()`"
            val bare = text.trim()
                .trim('`', '"', '\'', ' ', '.')
                .removeSuffix("()")
                .removeSuffix("{}")
                .trim()
                .lowercase()
                .replace('-', '_')
            val spec = toolMap[bare]
            if (spec != null && spec.params.none { it.required }) {
                results.add(spec.name to JSONObject())
            }
        }
        return results
    }

    private fun parseToolArgPayload(rawArg: String, spec: com.example.orbi.core.ToolSpec): JSONObject {
        if (rawArg.isEmpty()) return JSONObject()
        if (rawArg.startsWith("{")) {
            runCatching { return JSONObject(rawArg) }
        }
        // Handle key=value or key:value pairs (e.g. "name=chrome" or "from=Water, to=Fire")
        if (rawArg.contains('=') && !rawArg.startsWith("[")) {
            val obj = JSONObject()
            rawArg.split(',').forEach { part ->
                val eq = part.indexOf('=')
                if (eq > 0) {
                    val k = part.substring(0, eq).trim().trim('"', '\'')
                    val v = part.substring(eq + 1).trim().trim('"', '\'')
                    if (k.isNotEmpty()) putTypedParam(obj, k, v, spec)
                }
            }
            if (obj.length() > 0) return obj
        }
        // Handle plain scalar argument (e.g. "[[TOOL:open_app|chrome]]" or "[[TOOL:tap_screen|Submit]]")
        val cleaned = rawArg.trim('"', '\'', ' ')
        val primary = spec.params.firstOrNull { it.required } ?: spec.params.firstOrNull()
        return JSONObject().apply {
            if (primary != null && cleaned.isNotEmpty()) {
                putTypedParam(this, primary.name, cleaned, spec)
            }
        }
    }

    private fun putTypedParam(
        obj: JSONObject,
        key: String,
        rawValue: String,
        spec: com.example.orbi.core.ToolSpec,
    ) {
        val paramType = spec.params.firstOrNull { it.name == key }?.type
        when (paramType) {
            "integer" -> obj.put(key, rawValue.toIntOrNull() ?: rawValue)
            "boolean" -> obj.put(key, rawValue.equals("true", ignoreCase = true) || rawValue == "1")
            "array" -> {
                val arr = runCatching { org.json.JSONArray(rawValue) }.getOrNull()
                if (arr != null) obj.put(key, arr) else obj.put(key, rawValue)
            }
            else -> obj.put(key, rawValue)
        }
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    companion object {
        private const val TAG = "LocalLlmManager"
        private const val MAX_LOCAL_TOOL_ROUNDS = 3
        const val ESCALATE_MARKER = "[[ESCALATE_CLOUD]]"
        private val THINK_TAG_REGEX = Regex("<think>([\\s\\S]*?)</think>", RegexOption.IGNORE_CASE)
        private val TOOL_MARKER_REGEX = Regex("\\[\\[TOOL:\\s*([a-z0-9_-]+)(?:\\|([\\s\\S]*?))?\\]\\]", RegexOption.IGNORE_CASE)
        private val CLOUD_INTENT_REGEX = Regex(
            "(```|\\b(?:create|make|build|generate|write|draft|design|code|program|script|game|snake|app|website|webpage|html|css|javascript|typescript|python|kotlin|java|rust|sql|json|csv|file|document|pdf|story|essay|poem|email|letter|recipe|workout|plan|explain|describe|analyze|analyse|compare|summarize|summarise|translate|debug|fix|refactor|improve|optimize|review|solve|recommend|suggest|difference|weather|news|price|stock|score|why|how does|how do|what is|who is|where is|tee|luo|rakenna|kirjoita|koodaa|ohjelmoi|peli|sovellus|verkkosivu|tiedosto|tarina|essee|sähköposti|resepti|suunnittele|selitä|vertaile|tiivistä|käännä|korjaa|ratkaise|suosittele|sää|uutiset|hinta|miksi|miten|mikä on|kuka on|missä on)\\b)",
            RegexOption.IGNORE_CASE,
        )

        private val LOCAL_PHONE_COMMAND_REGEX = Regex(
            "\\b(?:open|launch|start|play|pause|resume|stop|skip|next|previous|spotify|youtube|music|song|volume|louder|quieter|softer|mute|unmute|flashlight|torch|light|timer|alarm|clock|time|date|battery|storage|wifi|wi-fi|bluetooth|settings|display|brightness|sound|screen|tap|click|press|long press|scroll|swipe|type|paste|copy|clipboard|clear|home|back|recents|notifications|quick settings|lock|remember|recall|note|coin|dice|calculate|convert|avaa|käynnistä|soita|toista|tauko|jatka|pysäytä|seuraava|edellinen|musiikki|kappale|äänenvoimakkuus|kovemmalle|hiljemmalle|mykistä|taskulamppu|valo|ajastin|herätys|kello|aika|päivä|akku|tallennustila|asetukset|näyttö|ruutu|napauta|paina|vieritä|pyyhkäise|liitä|kopioi|leikepöytä|tyhjennä|koti|takaisin|ilmoitukset|lukitse|muista|muistiinpano|kolikko|noppa|laske|muunna)\\b",
            RegexOption.IGNORE_CASE,
        )

        private val SIMPLE_GREETING_REGEX = Regex(
            "^(?:hi|hello|hey|yo|thanks|thank you|thx|ok|okay|moi|hei|terve|moikka|kiitos|kiitti|okei)[!?.\\s]*$",
            RegexOption.IGNORE_CASE,
        )

        /**
         * Sub-millisecond pre-filter for Local-first smart routing when a cloud model is active.
         * Only intercepts obvious short phone/device commands or tiny greetings so coding,
         * creative, writing, file-generation, or general questions skip Local AI in 0 ms and
         * go straight to the active cloud model without loading RAM.
         */
        fun shouldTryLocalRouter(text: String): Boolean {
            val trimmed = text.trim()
            if (trimmed.isEmpty() || trimmed.length > 110 || trimmed.contains('\n')) return false
            if (SIMPLE_GREETING_REGEX.matches(trimmed)) return true
            if (CLOUD_INTENT_REGEX.containsMatchIn(trimmed)) return false
            return LOCAL_PHONE_COMMAND_REGEX.containsMatchIn(trimmed)
        }
    }
}
