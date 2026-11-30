package com.example.orbi.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.example.orbi.core.Ask
import com.example.orbi.core.ClaudeBrain
import com.example.orbi.core.CreditMonitor
import com.example.orbi.core.Fast
import com.example.orbi.core.FastCommands
import com.example.orbi.core.GeminiBrain
import com.example.orbi.core.Models
import com.example.orbi.core.NoteStore
import com.example.orbi.core.OpenAiCompatBrain
import com.example.orbi.core.Provider
import com.example.orbi.core.UsageBucket
import com.example.orbi.core.VoiceText
import com.example.orbi.data.Prefs
import com.example.orbi.data.SecureKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

class OrbiReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_DISMISS -> OrbiNotification.clear(context)
            ACTION_REPLY -> {
                val results = RemoteInput.getResultsFromIntent(intent) ?: return
                val query = results.getCharSequence(KEY_TEXT_REPLY)?.toString()?.trim() ?: return
                if (query.isEmpty()) return

                val prefs = Prefs(context)
                val settings = prefs.load()
                OrbiNotification.show(context, settings.lang.t("Thinking…", "Mietitään…"), settings.lang)

                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val notes = NoteStore(File(context.filesDir, "memory.json"))
                        val actions = PhoneActions(context, notes)
                        val fast = FastCommands.parse(query)
                        val answerText = if (fast is Fast.Tool) {
                            val args = JSONObject().apply {
                                fast.args.forEach { (k, v) -> put(k, v) }
                            }
                            actions.run(fast.name, args)
                        } else if (settings.provider == Provider.ORBI_TOOLS) {
                            settings.lang.t(
                                "OrbiTools mode: command not recognized as a local phone tool.",
                                "OrbiTools-tila: komentoa ei tunnistettu paikalliseksi puhelintyökaluksi.",
                            )
                        } else if (settings.provider == Provider.LOCAL) {
                            settings.lang.t(
                                "Local AI runs inside Orbi so it never stays loaded in the background. Open Orbi to ask Local AI.",
                                "Paikallinen AI toimii Orbi-sovelluksessa, jotta se ei jää taustalle kuluttamaan muistia. Avaa Orbi kysyäksesi paikalliselta AI:lta.",
                            )
                        } else {
                            val keys = SecureKeys(context)
                            val creditMonitor = CreditMonitor(File(context.filesDir, "credit_usage.json"))
                            val bucket = when (settings.provider) {
                                Provider.CLAUDE -> UsageBucket.ANTHROPIC_DIRECT
                                Provider.GEMINI -> if (!settings.freeOnly && keys.has(Provider.GEMINI, 2)) UsageBucket.GEMINI_PAID else UsageBucket.FREE_TIER
                                else -> UsageBucket.FREE_TIER
                            }
                            if (bucket == UsageBucket.GEMINI_PAID &&
                                settings.enforceCreditCap &&
                                creditMonitor.load().googleCloudTotalUsd >= settings.monthlyCreditBudgetUsd.toDouble()
                            ) {
                                settings.lang.t(
                                    "Monthly API credit cap reached. Open Orbi → Usage & Limits to adjust or switch to Free mode.",
                                    "Kuukauden API-krediittiraja täynnä. Avaa Orbi → Käyttö & rajat säätääksesi tai vaihda ilmaistilaan.",
                                )
                            } else {
                                val brain = when (settings.provider) {
                                    Provider.GEMINI -> {
                                        val key2 = if (settings.freeOnly) "" else keys.get(Provider.GEMINI, 2)
                                        val usingKey2 = key2.isNotBlank()
                                        val geminiKey = if (usingKey2) key2 else keys.get(Provider.GEMINI, 1)
                                        GeminiBrain(
                                            apiKey = geminiKey,
                                            model = settings.geminiModel,
                                            tools = actions,
                                            secondaryApiKey = "",
                                            keyLabel = Models.geminiKeyLabel(geminiKey, isKey2Paid = usingKey2, lang = settings.lang),
                                            thinkingLevel = Models.effectiveThinkingLevel(Provider.GEMINI, settings.geminiModel, settings.thinkingLevel),
                                        )
                                    }
                                    Provider.OPENROUTER -> OpenAiCompatBrain(
                                        provider = Provider.OPENROUTER,
                                        apiKey = keys.get(Provider.OPENROUTER, 1),
                                        model = settings.openRouterModel,
                                        tools = actions,
                                        thinkingLevel = Models.effectiveThinkingLevel(Provider.OPENROUTER, settings.openRouterModel, settings.thinkingLevel),
                                    )
                                    else -> ClaudeBrain(
                                        apiKey = keys.get(Provider.CLAUDE, 1),
                                        model = settings.claudeModel,
                                        tools = actions,
                                        thinkingLevel = Models.effectiveThinkingLevel(Provider.CLAUDE, settings.claudeModel, settings.thinkingLevel),
                                    )
                                }
                                val reply = brain.respond(
                                    Ask(
                                        history = emptyList(),
                                        text = query,
                                        spoken = false,
                                        lang = settings.lang,
                                        notes = notes.all(),
                                        accessibilityEnabled = OrbiAccessibilityService.isEnabled,
                                    )
                                )
                                creditMonitor.record(
                                    bucket = bucket,
                                    modelId = reply.model,
                                    usage = reply.usage,
                                    fallbackTokens = (query.length + reply.text.length) / 4,
                                )
                                VoiceText.split(reply.text).shown
                            }
                        }

                        withContext(Dispatchers.Main) {
                            OrbiNotification.showAnswer(context, answerText, settings.lang, isInteractive = true)
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            val prefix = settings.lang.t("Error: ", "Virhe: ")
                            OrbiNotification.showAnswer(context, "$prefix${e.message}", settings.lang, isInteractive = true)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_REPLY = "com.example.orbi.ACTION_REPLY"
        const val ACTION_DISMISS = "com.example.orbi.ACTION_DISMISS"
        const val KEY_TEXT_REPLY = "key_text_reply"
    }
}
