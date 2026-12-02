package com.example.orbi.core

enum class Lang(val code: String, val speechTag: String) {
    EN("en", "en-US"),
    FI("fi", "fi-FI");

    fun t(en: String, fi: String): String = if (this == FI) fi else en

    companion object {
        fun of(code: String?): Lang = if (code?.lowercase()?.startsWith("fi") == true) FI else EN
    }
}

enum class Provider(val id: String, val maker: String, val displayName: String) {
    GEMINI("gemini", "Google", "Gemini"),
    OPENROUTER("openrouter", "OpenRouter", "OpenRouter"),
    CLAUDE("claude", "Anthropic", "Claude"),
    LOCAL("local", "On-Device", "Local AI"),
    ORBI_TOOLS("orbi_tools", "Orbi", "OrbiTools");

    companion object {
        fun of(id: String?): Provider = entries.firstOrNull { it.id == id } ?: GEMINI
    }
}

data class LocalModelSpec(
    val id: String,
    val label: String,
    val fileName: String,
    val repo: String,
    val approxSizeMb: Int,
    val minExpectedBytes: Long,
    val tierTag: String,
    val hintEn: String,
    val hintFi: String,
) {
    val downloadUrl: String
        get() = "https://huggingface.co/$repo/resolve/main/$fileName"

    fun hint(lang: Lang): String = lang.t(hintEn, hintFi)
}

data class ModelInfo(
    val id: String,
    val label: String,
    val provider: Provider,
    val hintEn: String,
    val hintFi: String,
    val tierTag: String,
    val isFree: Boolean,
) {
    fun hint(lang: Lang): String = lang.t(hintEn, hintFi)
}

object Models {
    const val ORBI_TOOLS_ID = "orbi-tools"
    const val ORBI_TOOLS_SMART_ID = "orbi-tools-smart"

    const val LOCAL_IMPORTED_ID = "local-imported"

    val LOCAL_SPECS: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = "qwen3-0.6b",
            label = "Qwen3 0.6B",
            fileName = "Qwen3-0.6B.litertlm",
            repo = "litert-community/Qwen3-0.6B",
            approxSizeMb = 610,
            minExpectedBytes = 150L * 1024L * 1024L,
            tierTag = "FAST · 0.6 GB",
            hintEn = "Compact & fast offline model (CPU/GPU). Best for quick commands, low RAM, and 1-tap download.",
            hintFi = "Kevyt ja nopea offline-malli (CPU/GPU). Paras pikakomentoihin, pieneen RAM-käyttöön ja 1-napautuksen lataukseen.",
        ),
        LocalModelSpec(
            id = "gemma-4-e2b",
            label = "Gemma 4 E2B",
            fileName = "gemma-4-E2B-it.litertlm",
            repo = "litert-community/gemma-4-E2B-it-litert-lm",
            approxSizeMb = 2600,
            minExpectedBytes = 900L * 1024L * 1024L,
            tierTag = "SMART · 2.6 GB",
            hintEn = "Smarter multilingual offline model (CPU/GPU). Recommended for phones with 8 GB+ RAM.",
            hintFi = "Älykkäämpi monikielinen offline-malli (CPU/GPU). Suositellaan puhelimille, joissa on 8 Gt+ RAM.",
        ),
    )

    val LOCAL: List<ModelInfo> = LOCAL_SPECS.map { spec ->
        ModelInfo(
            id = spec.id,
            label = spec.label,
            provider = Provider.LOCAL,
            hintEn = spec.hintEn,
            hintFi = spec.hintFi,
            tierTag = spec.tierTag,
            isFree = true,
        )
    } + ModelInfo(
        id = LOCAL_IMPORTED_ID,
        label = "Custom .litertlm",
        provider = Provider.LOCAL,
        hintEn = "Any .litertlm model file imported from your phone storage.",
        hintFi = "Mikä tahansa puhelimen tallennustilasta tuotu .litertlm-mallitiedosto.",
        tierTag = "IMPORTED",
        isFree = true,
    )

    val ORBI_TOOLS: List<ModelInfo> = listOf(
        ModelInfo(
            id = ORBI_TOOLS_ID,
            label = "OrbiTools",
            provider = Provider.ORBI_TOOLS,
            hintEn = "Instant rule-based phone tools only — chains, timers, math, flashlight. 0 MB AI RAM, zero quota.",
            hintFi = "Vain välittömät puhelintyökalut — ketjutukset, ajastimet, laskin, taskulamppu. 0 Mt AI-muistia, ei kiintiöitä.",
            tierTag = "INSTANT · 0 RAM",
            isFree = true,
        ),
        ModelInfo(
            id = ORBI_TOOLS_SMART_ID,
            label = "OrbiTools Smart",
            provider = Provider.ORBI_TOOLS,
            hintEn = "OrbiTools powered by your on-device Local AI — understands natural commands, runs phone tools, and answers offline.",
            hintFi = "Paikallisen AI:n tehostama OrbiTools — ymmärtää luonnollisia komentoja, ohjaa työkaluja ja vastaa offline-tilassa.",
            tierTag = "LOCAL AI · OFFLINE",
            isFree = true,
        ),
    )

    val GEMINI: List<ModelInfo> = listOf(
        ModelInfo(
            id = "gemini-4-hydrogen",
            label = "Gemini 4 Hydrogen",
            provider = Provider.GEMINI,
            hintEn = "Newest default Gemini 4 — fast, accurate, free tier & paid.",
            hintFi = "Uusin oletus Gemini 4 — nopea, tarkka, ilmaistaso & maksullinen.",
            tierTag = "DEFAULT · GEN 4",
            isFree = true,
        ),
        ModelInfo(
            id = "gemini-3.8-flash",
            label = "Gemini 3.8 Flash",
            provider = Provider.GEMINI,
            hintEn = "Fast Flash model for chat & phone tools (free tier & paid).",
            hintFi = "Nopea Flash-malli chattiin ja työkaluihin (ilmaistaso & maksullinen).",
            tierTag = "FAST · FREE",
            isFree = true,
        ),
        ModelInfo(
            id = "gemini-3.5-flash-lite",
            label = "Gemini 3.5 Flash-Lite",
            provider = Provider.GEMINI,
            hintEn = "Ultra-fast with higher free quota (~15 RPM / 500 RPD).",
            hintFi = "Huippunopea ja korkeampi ilmaiskiintiö (~15/min, 500/vrk).",
            tierTag = "HIGH LIMIT",
            isFree = true,
        ),
        ModelInfo(
            id = "gemini-3.1-flash-lite",
            label = "Gemini 3.1 Flash-Lite",
            provider = Provider.GEMINI,
            hintEn = "High-limit lightweight preview (~15 RPM / 500 RPD).",
            hintFi = "Korkean kiintiön kevyt preview-malli (~15/min, 500/vrk).",
            tierTag = "HIGH LIMIT",
            isFree = true,
        ),
        ModelInfo(
            id = "gemini-3.6-flash",
            label = "Gemini 3.6 Flash",
            provider = Provider.GEMINI,
            hintEn = "Fast Flash model.",
            hintFi = "Nopea Flash-malli.",
            tierTag = "FREE",
            isFree = true,
        ),
        ModelInfo(
            id = "gemini-3-flash",
            label = "Gemini 3 Flash",
            provider = Provider.GEMINI,
            hintEn = "Stable V3 Flash model.",
            hintFi = "Vakaa V3 Flash -malli.",
            tierTag = "FREE",
            isFree = true,
        ),
        ModelInfo(
            id = "gemini-3.1-pro-preview",
            label = "Gemini 3.1 Pro Preview",
            provider = Provider.GEMINI,
            hintEn = "Advanced reasoning Pro model.",
            hintFi = "Edistynyt päättely-Pro-malli.",
            tierTag = "PRO",
            isFree = false,
        ),
        ModelInfo(
            id = "gemini-4-neon",
            label = "Gemini 4 Neon",
            provider = Provider.GEMINI,
            hintEn = "Frontier Gemini 4 model for complex tasks.",
            hintFi = "Huipputason Gemini 4 -malli vaativiin tehtäviin.",
            tierTag = "FRONTIER",
            isFree = false,
        ),
        ModelInfo(
            id = "gemini-4-carbon",
            label = "Gemini 4 Carbon",
            provider = Provider.GEMINI,
            hintEn = "Highest-intelligence Gemini 4 flagship model.",
            hintFi = "Älykkäin Gemini 4 -lippulaivamalli.",
            tierTag = "FLAGSHIP",
            isFree = false,
        ),
        ModelInfo(
            id = "gemini-4-argon",
            label = "Gemini 4 Argon",
            provider = Provider.GEMINI,
            hintEn = "Efficient Gemini 4 frontier reasoning model.",
            hintFi = "Tehokas Gemini 4 -päättelymalli.",
            tierTag = "EFFICIENT 4",
            isFree = false,
        ),
        ModelInfo(
            id = "gemini-robotics-er-2-preview",
            label = "Gemini Robotics ER 2",
            provider = Provider.GEMINI,
            hintEn = "Embodied & spatial reasoning preview.",
            hintFi = "Avaruudellinen ja toiminnallinen päättely.",
            tierTag = "PREVIEW",
            isFree = false,
        ),
    )

    val OPENROUTER: List<ModelInfo> = listOf(
        ModelInfo(
            id = "openrouter/free",
            label = "OpenRouter Auto Free",
            provider = Provider.OPENROUTER,
            hintEn = "Always $0 free — automatically picks the best currently live free model (never charges or 404s).",
            hintFi = "Aina 0 € ilmainen — valitsee automaattisesti parhaan nyt toimivan ilmaismallin (ei maksuja eikä 404-virheitä).",
            tierTag = "AUTO FREE",
            isFree = true,
        ),
    )

    val CLAUDE: List<ModelInfo> = listOf(
        ModelInfo(
            id = "claude-sonnet-5-5",
            label = "Sonnet 5.5",
            provider = Provider.CLAUDE,
            hintEn = "Balanced smarts and API credit cost.",
            hintFi = "Tasapainoinen älykkyys ja API-krediittien kulutus.",
            tierTag = "BALANCED",
            isFree = false,
        ),
        ModelInfo(
            id = "claude-haiku-5-5",
            label = "Haiku 5.5",
            provider = Provider.CLAUDE,
            hintEn = "Fastest and cheapest Claude API model.",
            hintFi = "Nopein ja edullisin Claude API -malli.",
            tierTag = "FAST",
            isFree = false,
        ),
        ModelInfo(
            id = "claude-opus-5-5",
            label = "Opus 5.5",
            provider = Provider.CLAUDE,
            hintEn = "Smartest everyday Claude (high API credit cost).",
            hintFi = "Älykkäin arki-Claude (korkea API-krediittikulu).",
            tierTag = "FLAGSHIP",
            isFree = false,
        ),
        ModelInfo(
            id = "claude-fable-5-2",
            label = "Fable 5.2",
            provider = Provider.CLAUDE,
            hintEn = "Most capable Claude for hardest coding & research (highest API cost).",
            hintFi = "Kyvykkäin Claude vaikeimpaan koodaukseen ja tutkimukseen (korkein kulu).",
            tierTag = "ULTRA",
            isFree = false,
        ),
    )

    val ALL: List<ModelInfo> = ORBI_TOOLS + LOCAL + GEMINI + OPENROUTER + CLAUDE

    fun localSpec(id: String): LocalModelSpec? = LOCAL_SPECS.firstOrNull { it.id == id }

    fun forProvider(p: Provider, freeOnly: Boolean = false): List<ModelInfo> {
        val list = when (p) {
            Provider.ORBI_TOOLS -> ORBI_TOOLS
            Provider.LOCAL -> LOCAL
            Provider.GEMINI -> GEMINI
            Provider.OPENROUTER -> OPENROUTER
            Provider.CLAUDE -> CLAUDE
        }
        return if (freeOnly) list.filter { it.isFree } else list
    }

    fun default(p: Provider): String = forProvider(p).first().id

    private val RETIRED_OPENROUTER_IDS = setOf(
        "meta-llama/llama-3.3-70b-instruct:free",
        "deepseek/deepseek-r1-0528:free",
        "mistralai/mistral-small-3.1-24b-instruct:free",
    )

    fun resolve(p: Provider, id: String?): String {
        val clean = id?.trim()?.substringAfter("models/").orEmpty()
        if (clean.isEmpty()) return default(p)
        if (p == Provider.ORBI_TOOLS) {
            return if (clean == ORBI_TOOLS_SMART_ID) ORBI_TOOLS_SMART_ID else ORBI_TOOLS_ID
        }
        if (p == Provider.LOCAL) {
            return if (LOCAL.any { it.id == clean }) clean else default(Provider.LOCAL)
        }
        if (p == Provider.GEMINI && (clean.startsWith("gemini-2.") || clean.startsWith("gemma-"))) {
            return default(Provider.GEMINI)
        }
        if (p == Provider.OPENROUTER && clean in RETIRED_OPENROUTER_IDS) {
            return default(Provider.OPENROUTER)
        }
        if (p == Provider.CLAUDE && clean.contains("-4-") && !clean.contains("@")) return default(Provider.CLAUDE)
        return clean
    }

    fun shortLabel(id: String): String {
        val clean = id.substringAfter("models/")
        ALL.firstOrNull { it.id == clean }?.let { return it.label }
        return clean.substringAfterLast("/").removeSuffix(":free")
            .split("-").take(4).joinToString(" ") { w ->
                w.replaceFirstChar { it.uppercase() }
            }
    }

    fun badgeLabel(id: String): String {
        val clean = id.substringAfter("models/")
        val found = ALL.firstOrNull { it.id == clean }
        if (found != null) {
            return when (found.provider) {
                Provider.ORBI_TOOLS -> found.label
                Provider.LOCAL -> "${found.label} · Local"
                Provider.GEMINI -> found.label
                Provider.OPENROUTER -> "${found.label} · OR"
                Provider.CLAUDE -> "${found.label} · Claude"
            }
        }
        return shortLabel(clean)
    }

    fun supportedThinkingLevels(provider: Provider, modelId: String): List<ThinkingLevel> {
        val low = modelId.trim().lowercase().removePrefix("models/")
        if (low.isEmpty()) return emptyList()
        return when (provider) {
            Provider.ORBI_TOOLS, Provider.LOCAL -> emptyList()
            Provider.GEMINI -> when {
                low.contains("gemma") -> emptyList()
                low.contains("pro") || low.contains("neon") || low.contains("carbon") || low.contains("hydrogen") ->
                    listOf(ThinkingLevel.AUTO, ThinkingLevel.LOW, ThinkingLevel.MEDIUM, ThinkingLevel.HIGH)
                low.contains("robotics") || ((low.contains("gemini-3") || low.contains("gemini-4")) && low.contains("flash")) ->
                    listOf(
                        ThinkingLevel.AUTO,
                        ThinkingLevel.MINIMAL,
                        ThinkingLevel.LOW,
                        ThinkingLevel.MEDIUM,
                        ThinkingLevel.HIGH,
                    )
                else ->
                    listOf(
                        ThinkingLevel.AUTO,
                        ThinkingLevel.OFF,
                        ThinkingLevel.LOW,
                        ThinkingLevel.MEDIUM,
                        ThinkingLevel.HIGH,
                    )
            }
            Provider.CLAUDE -> listOf(
                ThinkingLevel.AUTO,
                ThinkingLevel.OFF,
                ThinkingLevel.LOW,
                ThinkingLevel.MEDIUM,
                ThinkingLevel.HIGH,
            )
            Provider.OPENROUTER -> {
                val isReasoning = low == "openrouter/free" ||
                    low.contains("deepseek") ||
                    low.contains("qwen") ||
                    low.contains("r1") ||
                    low.contains("think") ||
                    low.contains("reason") ||
                    low.contains("nemotron") ||
                    low.contains("glm") ||
                    low.contains("minimax") ||
                    low.contains("gemini-3") ||
                    low.contains("gemini-4") ||
                    low.contains("claude") ||
                    low.contains("gpt-5") ||
                    low.contains("/o1") || low.startsWith("o1") ||
                    low.contains("/o3") || low.startsWith("o3") ||
                    low.contains("/o4") || low.startsWith("o4")
                if (isReasoning) {
                    listOf(
                        ThinkingLevel.AUTO,
                        ThinkingLevel.OFF,
                        ThinkingLevel.LOW,
                        ThinkingLevel.MEDIUM,
                        ThinkingLevel.HIGH,
                    )
                } else {
                    emptyList()
                }
            }
        }
    }

    fun effectiveThinkingLevel(provider: Provider, modelId: String, requested: String?): ThinkingLevel {
        val supported = supportedThinkingLevels(provider, modelId)
        if (supported.isEmpty()) return ThinkingLevel.AUTO
        val parsed = ThinkingLevel.of(requested)
        return if (parsed in supported) parsed else ThinkingLevel.AUTO
    }

    fun geminiKeyLabel(key: String, isKey2Paid: Boolean, lang: Lang = Lang.EN): String {
        val clean = key.trim()
        if (clean.isEmpty()) return ""
        val suffix = if (clean.length >= 4) "…${clean.takeLast(4)}" else "••••"
        return if (isKey2Paid) {
            lang.t("Key 2 Paid $suffix", "Avain 2 Maksullinen $suffix")
        } else {
            lang.t("Key 1 Free $suffix", "Avain 1 Ilmainen $suffix")
        }
    }
}

enum class ThinkingLevel(
    val id: String,
    val labelEn: String,
    val labelFi: String,
    val shortLabelEn: String,
    val shortLabelFi: String,
) {
    AUTO("auto", "Auto", "Auto", "Auto", "Auto"),
    OFF("off", "Off", "Pois", "Off", "Pois"),
    MINIMAL("minimal", "Minimal", "Minimi", "Min", "Min"),
    LOW("low", "Low", "Matala", "Low", "Mat"),
    MEDIUM("medium", "Medium", "Keskitaso", "Med", "Keski"),
    HIGH("high", "High", "Korkea", "High", "Korkea");

    fun label(lang: Lang): String = lang.t(labelEn, labelFi)
    fun shortLabel(lang: Lang): String = lang.t(shortLabelEn, shortLabelFi)

    companion object {
        fun of(id: String?): ThinkingLevel =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: AUTO
    }
}

data class PromptAttachment(
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val mimeType: String,
    val sizeBytes: Long = 0L,
    val localPath: String? = null,
    val base64Data: String? = null,
    val textContent: String? = null,
) {
    val isImage: Boolean get() = mimeType.startsWith("image/", ignoreCase = true)
    val isPdf: Boolean get() = mimeType.equals("application/pdf", ignoreCase = true)
}

data class Turn(
    val id: String = java.util.UUID.randomUUID().toString(),
    val role: String,
    val text: String,
    val model: String? = null,
    val spoken: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
    val thinking: String? = null,
    val steps: List<String> = emptyList(),
    val attachments: List<PromptAttachment> = emptyList(),
)

data class Chat(
    val id: String,
    val title: String,
    val updated: Long,
    val turns: List<Turn>,
    val providerId: String? = null,
    val modelId: String? = null,
)

data class TokenUsage(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val cachedInputTokens: Int = 0,
    val cacheWriteTokens: Int = 0,
) {
    val totalTokens: Int get() = inputTokens + outputTokens
}

data class Reply(
    val text: String,
    val model: String,
    val thinking: String? = null,
    val usage: TokenUsage = TokenUsage(),
)

class BrainError(message: String) : RuntimeException(message)

data class Ask(
    val history: List<Turn>,
    val text: String,
    val spoken: Boolean,
    val lang: Lang,
    val notes: List<String>,
    val accessibilityEnabled: Boolean = false,
    val summaryVoice: Boolean = true,
    val attachments: List<PromptAttachment> = emptyList(),
    val onStep: (String) -> Unit = {},
    val onStreamText: (String) -> Unit = {},
    val onStreamThinking: (String) -> Unit = {},
    val isCancelled: () -> Boolean = { false },
    val customLocalPrompt: String = "",
    val customCloudPrompt: String = "",
)

interface Brain {
    val provider: Provider
    val model: String
    fun respond(ask: Ask): Reply

    companion object {
        const val MAX_ROUNDS = 80
    }
}
