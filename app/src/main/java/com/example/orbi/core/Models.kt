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
    GROQ("groq", "Groq", "Groq"),
    OPENROUTER("openrouter", "OpenRouter", "OpenRouter"),
    CLAUDE("claude", "Anthropic", "Claude"),
    ORBI_TOOLS("orbi_tools", "Orbi", "OrbiTools");

    companion object {
        fun of(id: String?): Provider = entries.firstOrNull { it.id == id } ?: GEMINI
    }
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

    val ORBI_TOOLS: List<ModelInfo> = listOf(
        ModelInfo(
            id = ORBI_TOOLS_ID,
            label = "OrbiTools",
            provider = Provider.ORBI_TOOLS,
            hintEn = "100% local phone tools only — chains, delayed actions, math, units, flashlight, zero quota.",
            hintFi = "Vain paikalliset työkalut — ketjutukset, ajastukset, laskin, yksiköt, taskulamppu, ei kiintiöitä.",
            tierTag = "OFFLINE · FREE",
            isFree = true,
        ),
    )

    val GEMINI: List<ModelInfo> = listOf(
        ModelInfo(
            id = "gemini-3.8-flash",
            label = "Gemini 3.8 Flash",
            provider = Provider.GEMINI,
            hintEn = "Fast default for chat & phone tools (standard free tier).",
            hintFi = "Nopea oletusmalli chattiin ja puhelinkomentoihin (ilmaistaso).",
            tierTag = "DEFAULT",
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
            id = "gemini-4-hydrogen",
            label = "Gemini 4 Hydrogen",
            provider = Provider.GEMINI,
            hintEn = "Experimental Gemini 4 general-purpose model.",
            hintFi = "Kokeellinen Gemini 4 -yleismalli.",
            tierTag = "GEN 4",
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
            id = "gemini-robotics-er-2-preview",
            label = "Gemini Robotics ER 2",
            provider = Provider.GEMINI,
            hintEn = "Embodied & spatial reasoning preview.",
            hintFi = "Avaruudellinen ja toiminnallinen päättely.",
            tierTag = "PREVIEW",
            isFree = false,
        ),
    )

    val GROQ: List<ModelInfo> = listOf(
        ModelInfo(
            id = "llama-3.3-70b-versatile",
            label = "Llama 3.3 70B",
            provider = Provider.GROQ,
            hintEn = "Ultra-fast & smart with phone tools (~1,000 free req/day on console.groq.com).",
            hintFi = "Huippunopea ja älykäs työkaluilla (~1 000 ilmaista pyyntöä/vrk, console.groq.com).",
            tierTag = "FREE · FAST",
            isFree = true,
        ),
        ModelInfo(
            id = "llama-3.1-8b-instant",
            label = "Llama 3.1 8B Instant",
            provider = Provider.GROQ,
            hintEn = "Massive free quota (up to ~14,400 req/day!) — near-instant replies & tools.",
            hintFi = "Valtava ilmaiskiintiö (jopa ~14 400 pyyntöä/vrk!) — lähes välitön vastaus.",
            tierTag = "14K/DAY FREE",
            isFree = true,
        ),
        ModelInfo(
            id = "meta-llama/llama-4-scout-17b-16e-instruct",
            label = "Llama 4 Scout",
            provider = Provider.GROQ,
            hintEn = "Modern Llama 4 MoE model with fast free-tier inference on Groq.",
            hintFi = "Moderni Llama 4 MoE -malli nopealla Groq-ilmaistasolla.",
            tierTag = "FREE · GEN 4",
            isFree = true,
        ),
        ModelInfo(
            id = "qwen/qwen3-32b",
            label = "Qwen 3 32B",
            provider = Provider.GROQ,
            hintEn = "Strong multilingual/Finnish & step-by-step reasoning (shows collapsible thinking).",
            hintFi = "Vahva suomi & päättely (näyttää avattavan ajatteluketjun).",
            tierTag = "FREE · THINK",
            isFree = true,
        ),
    )

    val OPENROUTER: List<ModelInfo> = listOf(
        ModelInfo(
            id = "openrouter/free",
            label = "OpenRouter Auto Free",
            provider = Provider.OPENROUTER,
            hintEn = "Automatically routes to the best currently available free model (never 404s).",
            hintFi = "Valitsee automaattisesti parhaan saatavilla olevan ilmaismallin (ei 404-virheitä).",
            tierTag = "AUTO FREE",
            isFree = true,
        ),
        ModelInfo(
            id = "meta-llama/llama-3.3-70b-instruct:free",
            label = "Llama 3.3 70B Free",
            provider = Provider.OPENROUTER,
            hintEn = "Smart 70B model on OpenRouter's free tier (openrouter.ai).",
            hintFi = "Älykäs 70B-malli OpenRouterin ilmaistasolla (openrouter.ai).",
            tierTag = "FREE · 70B",
            isFree = true,
        ),
        ModelInfo(
            id = "deepseek/deepseek-r1-0528:free",
            label = "DeepSeek R1 Free",
            provider = Provider.OPENROUTER,
            hintEn = "Deep reasoning model with collapsible Thought Process (free tier).",
            hintFi = "Syvä päättelymalli avattavalla ajatteluketjulla (ilmaistaso).",
            tierTag = "FREE · THINK",
            isFree = true,
        ),
        ModelInfo(
            id = "mistralai/mistral-small-3.1-24b-instruct:free",
            label = "Mistral Small 3.1 Free",
            provider = Provider.OPENROUTER,
            hintEn = "Crisp European multilingual model (great Finnish/English) on free tier.",
            hintFi = "Terävä eurooppalainen monikielinen malli ilmaistasolla.",
            tierTag = "FREE · EU",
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
            hintEn = "Smartest Claude (highest API credit cost).",
            hintFi = "Älykkäin Claude (korkein API-krediittikulu).",
            tierTag = "FLAGSHIP",
            isFree = false,
        ),
    )

    val ALL: List<ModelInfo> = ORBI_TOOLS + GEMINI + GROQ + OPENROUTER + CLAUDE

    fun forProvider(p: Provider, freeOnly: Boolean = false): List<ModelInfo> {
        val list = when (p) {
            Provider.ORBI_TOOLS -> ORBI_TOOLS
            Provider.GEMINI -> GEMINI
            Provider.GROQ -> GROQ
            Provider.OPENROUTER -> OPENROUTER
            Provider.CLAUDE -> CLAUDE
        }
        return if (freeOnly) list.filter { it.isFree } else list
    }

    fun default(p: Provider): String = forProvider(p).first().id

    fun resolve(p: Provider, id: String?): String {
        if (p == Provider.ORBI_TOOLS) return ORBI_TOOLS_ID
        val clean = id?.trim()?.substringAfter("models/").orEmpty()
        if (clean.isEmpty()) return default(p)
        if (p == Provider.GEMINI && (clean.startsWith("gemini-2.") || clean.startsWith("gemma-"))) {
            return default(Provider.GEMINI)
        }
        if (p == Provider.CLAUDE && clean.contains("-4-")) return default(Provider.CLAUDE)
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
                Provider.ORBI_TOOLS -> "OrbiTools"
                Provider.GEMINI -> found.label
                Provider.GROQ -> "${found.label} · Groq"
                Provider.OPENROUTER -> "${found.label} · OR"
                Provider.CLAUDE -> "${found.label} · Claude"
            }
        }
        return shortLabel(clean)
    }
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
)

data class Chat(
    val id: String,
    val title: String,
    val updated: Long,
    val turns: List<Turn>,
)

data class Reply(
    val text: String,
    val model: String,
    val thinking: String? = null,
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
    val onStep: (String) -> Unit = {},
)

interface Brain {
    val provider: Provider
    val model: String
    fun respond(ask: Ask): Reply

    companion object {
        const val MAX_ROUNDS = 10
    }
}
