package com.example.orbi

import com.example.orbi.core.Fast
import com.example.orbi.core.FastCommands
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.OfflineMath
import com.example.orbi.core.Provider
import com.example.orbi.core.SpeechLearner
import com.example.orbi.core.VoiceText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OrbiCoreTest {

    private fun tempFile(): File = File.createTempFile("orbi_test_", ".json").apply {
        delete()
        deleteOnExit()
    }

    @Test
    fun speechLearnerExtractsReappliesAndAnalyzesCandidates() {
        val learner = SpeechLearner(tempFile())
        val learned = learner.learnFromEdit("avaa spottari", "avaa Spotify")
        assertEquals(listOf("spottari" to "Spotify"), learned)
        assertEquals("avaa Spotify nyt", learner.apply("avaa spottari nyt"))

        val analysis = learner.analyzeCandidates(
            listOf("avaa spottari kotona", "avaa spottari ulkona")
        )
        assertEquals("avaa Spotify kotona", analysis.correctedText)
        val spotifyToken = analysis.tokens[1]
        assertTrue(spotifyToken.isAutoFixed)
        assertEquals("spottari", spotifyToken.learnedFrom)

        val uncertainToken = analysis.tokens[2]
        assertTrue(uncertainToken.isUncertain)
        assertEquals(listOf("ulkona"), uncertainToken.alternatives)
    }

    @Test
    fun fastCommandsHandlesBilingualPhoneticChainedAndDelayedCommands() {
        assertEquals(Fast.Tool("open_app", mapOf("name" to "spotify")), FastCommands.parse("spotifai"))
        assertEquals(Fast.Tool("open_app", mapOf("name" to "youtube")), FastCommands.parse("avaa yutuubi"))
        assertEquals(Fast.Tool("set_volume", mapOf("percent" to 40)), FastCommands.parse("äänenvoimakkuus 40"))
        assertEquals(Fast.Tool("set_timer", mapOf("seconds" to 300)), FastCommands.parse("ajastin 5 minuuttia"))
        assertEquals(Fast.NewChat, FastCommands.parse("uusi keskustelu"))
        assertNull(FastCommands.parse("mikä on Ranskan pääkaupunki"))

        // Chained command
        val chain = FastCommands.parse("set volume to 30 and pause music")
        assertTrue(chain is Fast.Chain)
        val steps = (chain as Fast.Chain).steps
        assertEquals(2, steps.size)
        assertEquals(Fast.Tool("set_volume", mapOf("percent" to 30)), steps[0])
        assertEquals(Fast.Tool("media_control", mapOf("action" to "pause")), steps[1])

        // Delayed commands (EN + FI)
        val delayedEn = FastCommands.parse("mute in 10 minutes")
        assertTrue(delayedEn is Fast.Delayed)
        assertEquals(600, (delayedEn as Fast.Delayed).delaySeconds)
        assertEquals("set_volume", delayedEn.inner.name)

        val delayedFi = FastCommands.parse("mykistä 5 minuutin päästä")
        assertTrue(delayedFi is Fast.Delayed)
        assertEquals(300, (delayedFi as Fast.Delayed).delaySeconds)

        // New OrbiTools commands
        assertEquals(Fast.Tool("toggle_flashlight", mapOf("mode" to "on")), FastCommands.parse("flashlight on"))
        assertEquals(Fast.Tool("volume_adjust", mapOf("direction" to "up", "step_percent" to 15)), FastCommands.parse("volume up"))
        assertEquals(Fast.Tool("flip_coin", emptyMap()), FastCommands.parse("flip a coin"))
        assertEquals(Fast.Tool("roll_dice", mapOf("sides" to 20)), FastCommands.parse("roll a d20"))
        assertEquals(Fast.Tool("read_screen", emptyMap()), FastCommands.parse("what's on my screen"))
        assertEquals(Fast.Tool("read_screen", emptyMap()), FastCommands.parse("what\u2019s on my screen?"))
        assertEquals(Fast.Tool("read_screen", emptyMap()), FastCommands.parse("What is on the screen?"))
        assertEquals(Fast.Tool("read_screen", emptyMap()), FastCommands.parse("read my screen"))
        assertEquals(Fast.Tool("read_screen", emptyMap()), FastCommands.parse("mitä ruudulla näkyy?"))
    }

    @Test
    fun offlineMathEvaluatesExpressionsPercentagesAndUnits() {
        val mul = OfflineMath.evaluate("15 * 24")
        assertNotNull(mul)
        assertTrue(mul!!.contains("360"))
        val pct = OfflineMath.evaluate("20% off 85")
        assertNotNull(pct)
        assertTrue(pct!!.contains("68"))
        val km = OfflineMath.evaluate("100 km to miles")
        assertNotNull(km)
        assertTrue(km!!.contains("62.137"))
    }

    @Test
    fun voiceTextSplitsVoiceLineThinkingAndSummaryMode() {
        val raw = "<think>Checking details...</think>\nVOICE: Done in two steps.\n## Steps\n- **First**\n- `Second`"
        val split = VoiceText.split(raw)
        assertEquals("Checking details...", split.inlineThinking)
        assertEquals("Done in two steps.", split.voice)
        assertEquals("## Steps\n- **First**\n- `Second`", split.shown)
        assertEquals("Bold and code", VoiceText.plain("**Bold** and `code`"))

        // Summary mode vs Full mode
        assertEquals("Done in two steps.", VoiceText.speakable(raw, spoken = true, readTyped = false, summaryOnly = true))
        val full = VoiceText.speakable(raw, spoken = true, readTyped = false, summaryOnly = false)
        assertNotNull(full)
        assertTrue(full!!.contains("First") && full.contains("Second"))
        assertFalse(full.contains("Checking details"))
    }

    @Test
    fun modelsRemoveBrokenGemini25GemmaAndGroqAndIncludeFreeOpenRouter() {
        // Broken Gemini 2.5 and Gemma models auto-migrate to Gemini 4 Hydrogen (current default)
        assertEquals("gemini-4-hydrogen", Models.resolve(Provider.GEMINI, "gemini-2.5-flash"))
        assertEquals("gemini-4-hydrogen", Models.resolve(Provider.GEMINI, "gemma-3-27b-it"))
        assertEquals("gemini-3.5-flash-lite", Models.resolve(Provider.GEMINI, "gemini-3.5-flash-lite"))
        assertEquals("claude-sonnet-5-5", Models.resolve(Provider.CLAUDE, "claude-sonnet-5-5"))
        assertEquals("claude-fable-5-2", Models.resolve(Provider.CLAUDE, "claude-fable-5-2"))
        assertEquals("orbi-tools", Models.resolve(Provider.ORBI_TOOLS, null))

        // No 2.5 or Gemma models remain in Gemini catalog
        assertTrue(Models.forProvider(Provider.GEMINI).none { it.id.startsWith("gemini-2.") || it.id.startsWith("gemma-") })
        assertTrue(Models.forProvider(Provider.GEMINI, freeOnly = true).all { it.isFree })

        // Removed Groq provider safely falls back to Gemini; free OpenRouter catalog is present
        assertEquals(Provider.GEMINI, Provider.of("groq"))
        val orModels = Models.forProvider(Provider.OPENROUTER, freeOnly = true)
        assertTrue(orModels.isNotEmpty() && orModels.all { it.isFree })
    }

    @Test
    fun customCommandsCombineSaveAndMatch() {
        var sentence = ""
        sentence = com.example.orbi.core.CustomCommands.appendSnippet(sentence, "set volume to 30", Lang.EN)
        sentence = com.example.orbi.core.CustomCommands.appendSnippet(sentence, "pause music", Lang.EN)
        sentence = com.example.orbi.core.CustomCommands.appendSnippet(sentence, "flashlight off", Lang.EN)
        assertEquals("set volume to 30 and pause music and flashlight off", sentence)

        val store = com.example.orbi.core.CustomCommandStore(tempFile())
        val saved = store.save("Good night", sentence)
        assertNotNull(saved)

        val matched = store.match("Hey Orbi, good night please!")
        assertNotNull(matched)
        assertEquals(sentence, matched!!.sentence)

        val parsed = FastCommands.parse(matched.sentence)
        assertTrue(parsed is Fast.Chain)
        assertEquals(3, (parsed as Fast.Chain).steps.size)

        // Verify every click-click block parses cleanly offline in both EN and FI
        for (block in com.example.orbi.core.CustomCommands.BLOCKS) {
            assertNotNull("EN block failed: ${block.snippetEn}", FastCommands.parse(block.snippetEn))
            assertNotNull("FI block failed: ${block.snippetFi}", FastCommands.parse(block.snippetFi))
        }

        // Verify parameterized builders (Open <app>, Volume <%>, Timer <time>) + natural connectors
        val customApp = com.example.orbi.core.CustomCommands.buildParamSnippet(
            com.example.orbi.core.CommandParamKind.APP, "Discord", Lang.EN
        )
        val customVol = com.example.orbi.core.CustomCommands.buildParamSnippet(
            com.example.orbi.core.CommandParamKind.VOLUME_PERCENT, "65", Lang.EN
        )
        val naturalSentence = "$customVol, $customApp and then play music & battery"
        val naturalParsed = FastCommands.parse(naturalSentence)
        assertTrue(naturalParsed is Fast.Chain)
        assertEquals(4, (naturalParsed as Fast.Chain).steps.size)

        // Verify user's real-world Spotify + Play + Volume Up 90% + Wait chain
        val spotifyChain = FastCommands.parse("open spotify and wait 3 seconds and play music and volume up 90%")
        assertTrue(spotifyChain is Fast.Chain)
        val sSteps = (spotifyChain as Fast.Chain).steps
        assertEquals(4, sSteps.size)
        assertEquals(Fast.Tool("open_app", mapOf("name" to "spotify")), sSteps[0])
        assertEquals(Fast.Tool("wait", mapOf("seconds" to 3)), sSteps[1])
        assertEquals(Fast.Tool("media_control", mapOf("action" to "play")), sSteps[2])
        assertEquals(Fast.Tool("set_volume", mapOf("percent" to 90)), sSteps[3])
    }

    @Test
    fun mostUsedInstantCommandsRankInOrder() {
        val customStore = com.example.orbi.core.CustomCommandStore(tempFile())
        val usageStore = com.example.orbi.core.CommandUsageStore(tempFile())

        val musicCmd = customStore.save("Music mode", "open spotify and play music and set volume to 50")!!
        val sleepCmd = customStore.save("Sleep mode", "mute and pause music")!!

        // Record usage: Battery 3x, Music mode 2x, Flashlight on 1x
        val batteryFast = FastCommands.parse("battery")!!
        val flashFast = FastCommands.parse("flashlight on")!!
        usageStore.recordFast("battery", batteryFast, nowMs = 1000L)
        usageStore.recordFast("akku", batteryFast, nowMs = 2000L)
        usageStore.recordFast("battery status", batteryFast, nowMs = 3000L)
        usageStore.recordCustom(musicCmd, nowMs = 4000L)
        usageStore.recordCustom(musicCmd, nowMs = 5000L)
        usageStore.recordFast("flashlight on", flashFast, nowMs = 6000L)

        val rankedEn = usageStore.rankedCommands(customStore.all(), Lang.EN)
        assertEquals("Battery & storage", rankedEn[0].label)
        assertEquals(3, rankedEn[0].useCount)
        assertEquals("Music mode", rankedEn[1].label)
        assertTrue(rankedEn[1].isCustom)
        assertEquals(2, rankedEn[1].useCount)
        assertEquals("Flashlight on", rankedEn[2].label)
        assertEquals(1, rankedEn[2].useCount)
        // Unused custom command appears right after used commands, before unused starters
        assertEquals("Sleep mode", rankedEn[3].label)
        assertEquals(0, rankedEn[3].useCount)
        // No duplicate Battery starter
        assertEquals(1, rankedEn.count { it.key == "tool:system_status" })

        // Finnish labels translate seamlessly for built-in commands
        val rankedFi = usageStore.rankedCommands(customStore.all(), Lang.FI)
        assertEquals("Akun tila", rankedFi[0].label)
        assertEquals("Music mode", rankedFi[1].label)
        assertEquals("Taskulamppu päälle", rankedFi[2].label)

        // Removing a custom command cleans it from ranked results
        customStore.remove(musicCmd.id)
        usageStore.removeKey(com.example.orbi.core.CommandUsage.customKey(musicCmd.id))
        val afterRemove = usageStore.rankedCommands(customStore.all(), Lang.EN)
        assertTrue(afterRemove.none { it.label == "Music mode" })
    }

    @Test
    fun resilientDnsFiltersPrivateHostsAndSortsIpv4AheadOfIpv6() {
        assertTrue(com.example.orbi.core.ResilientDns.isPublicFqdn("generativelanguage.googleapis.com"))
        assertTrue(com.example.orbi.core.ResilientDns.isPublicFqdn("openrouter.ai"))
        assertTrue(com.example.orbi.core.ResilientDns.isPublicFqdn("api.anthropic.com."))

        assertFalse(com.example.orbi.core.ResilientDns.isPublicFqdn("localhost"))
        assertFalse(com.example.orbi.core.ResilientDns.isPublicFqdn("orbi-desktop.local"))
        assertFalse(com.example.orbi.core.ResilientDns.isPublicFqdn("home-pc.lan"))
        assertFalse(com.example.orbi.core.ResilientDns.isPublicFqdn("desktop.tail1234.ts.net"))
        assertFalse(com.example.orbi.core.ResilientDns.isPublicFqdn("192.168.1.50"))
        assertFalse(com.example.orbi.core.ResilientDns.isPublicFqdn("100.90.12.4"))
        assertFalse(com.example.orbi.core.ResilientDns.isPublicFqdn("[2606:4700:4700::1111]"))
        assertFalse(com.example.orbi.core.ResilientDns.isPublicFqdn("2606:4700:4700::1111"))

        val ipv6 = java.net.InetAddress.getByName("2606:4700:4700::1111")
        val ipv4 = java.net.InetAddress.getByName("1.1.1.1")
        val sorted = com.example.orbi.core.ResilientDns.sortIpv4First(listOf(ipv6, ipv4))
        assertEquals(ipv4, sorted[0])
        assertEquals(ipv6, sorted[1])
    }

    @Test
    fun geminiBrainFallsBackFrom503StreamToGenerateContentAndFormatsArrayErrorsWithKeyLabel() {
        val steps = mutableListOf<String>()
        val label = Models.geminiKeyLabel("AIzaSyTestPaidKey9876", isKey2Paid = true, lang = Lang.EN)
        assertEquals("Key 2 Paid …9876", label)

        var restCalls = 0
        val brainOk = com.example.orbi.core.GeminiBrain(
            apiKey = "AIzaSyTestPaidKey9876",
            model = "gemini-3.8-pro",
            tools = com.example.orbi.core.ToolRunner { _, _ -> "ok" },
            secondaryApiKey = "",
            keyLabel = label,
            thinkingLevel = com.example.orbi.core.ThinkingLevel.HIGH,
            http = com.example.orbi.core.HttpPost { url, _, body ->
                restCalls++
                assertTrue(url.endsWith("/models/gemini-3.8-pro:generateContent"))
                assertTrue(body.contains("\"thinkingLevel\":\"HIGH\""))
                200 to """{"candidates":[{"content":{"role":"model","parts":[{"thought":true,"text":"1. Analyzed"},{"text":"Recovered via REST"}]}}]}"""
            },
            streamHttp = { url, _, _, _ ->
                assertTrue(url.contains(":streamGenerateContent?alt=sse"))
                503 to """[{"error":{"code":503,"message":"The model is overloaded.","status":"UNAVAILABLE"}}]"""
            },
            sleep = {},
        )

        val reply = brainOk.respond(
            com.example.orbi.core.Ask(
                history = emptyList(),
                text = "Hello",
                spoken = false,
                lang = Lang.EN,
                notes = emptyList(),
                onStep = { steps.add(it) },
            )
        )
        assertEquals(1, restCalls)
        assertEquals("Recovered via REST", reply.text)
        assertEquals("1. Analyzed", reply.thinking)
        assertTrue(steps.first().contains("Key 2 Paid …9876"))

        // When both stream and REST return 503 JSON array errors, exact model + keyLabel + message surface
        val brainFail = com.example.orbi.core.GeminiBrain(
            apiKey = "AIzaSyTestPaidKey9876",
            model = "gemini-3.8-pro",
            tools = com.example.orbi.core.ToolRunner { _, _ -> "ok" },
            secondaryApiKey = "",
            keyLabel = label,
            http = com.example.orbi.core.HttpPost { _, _, _ ->
                503 to """[{"error":{"code":503,"message":"Spikes in demand on this model.","status":"UNAVAILABLE"}}]"""
            },
            streamHttp = { _, _, _, _ ->
                503 to """[{"error":{"code":503,"message":"Spikes in demand on this model.","status":"UNAVAILABLE"}}]"""
            },
            sleep = {},
        )
        val err = runCatching {
            brainFail.respond(
                com.example.orbi.core.Ask(
                    history = emptyList(),
                    text = "Hello",
                    spoken = false,
                    lang = Lang.EN,
                    notes = emptyList(),
                )
            )
        }.exceptionOrNull()
        assertNotNull(err)
        assertTrue(err!!.message!!.contains("gemini-3.8-pro"))
        assertTrue(err.message!!.contains("Key 2 Paid …9876"))
        assertTrue(err.message!!.contains("Spikes in demand"))
    }

    @Test
    fun thinkingLevelsResolveAcrossProvidersAndAutoRetryOnHttp400() {
        val lv = com.example.orbi.core.ThinkingLevel.entries
        assertEquals(
            listOf(
                com.example.orbi.core.ThinkingLevel.AUTO,
                com.example.orbi.core.ThinkingLevel.LOW,
                com.example.orbi.core.ThinkingLevel.MEDIUM,
                com.example.orbi.core.ThinkingLevel.HIGH,
            ),
            Models.supportedThinkingLevels(Provider.GEMINI, "gemini-3.8-pro")
        )
        assertEquals(
            listOf(
                com.example.orbi.core.ThinkingLevel.AUTO,
                com.example.orbi.core.ThinkingLevel.MINIMAL,
                com.example.orbi.core.ThinkingLevel.LOW,
                com.example.orbi.core.ThinkingLevel.MEDIUM,
                com.example.orbi.core.ThinkingLevel.HIGH,
            ),
            Models.supportedThinkingLevels(Provider.GEMINI, "gemini-3.8-flash")
        )
        assertTrue(Models.supportedThinkingLevels(Provider.GEMINI, "gemma-3-27b-it").isEmpty())
        assertTrue(Models.supportedThinkingLevels(Provider.ORBI_TOOLS, "orbi-tools").isEmpty())
        assertTrue(Models.supportedThinkingLevels(Provider.LOCAL, "qwen3-0.6b").isEmpty())
        assertTrue(Models.supportedThinkingLevels(Provider.CLAUDE, "claude-sonnet-5-5").contains(com.example.orbi.core.ThinkingLevel.HIGH))
        assertTrue(Models.supportedThinkingLevels(Provider.OPENROUTER, "deepseek/deepseek-r1:free").contains(com.example.orbi.core.ThinkingLevel.MEDIUM))
        assertTrue(Models.supportedThinkingLevels(Provider.OPENROUTER, "meta-llama/llama-4-scout").isEmpty())
        assertTrue(lv.isNotEmpty())

        // ClaudeBrain sends budget_tokens + adjusted max_tokens and retries without thinking on HTTP 400
        val claudeBodies = mutableListOf<String>()
        val claude = com.example.orbi.core.ClaudeBrain(
            apiKey = "sk-ant-test",
            model = "claude-sonnet-5-5",
            tools = com.example.orbi.core.ToolRunner { _, _ -> "ok" },
            thinkingLevel = com.example.orbi.core.ThinkingLevel.MEDIUM,
            http = com.example.orbi.core.HttpPost { _, _, body ->
                claudeBodies.add(body)
                if (body.contains("\"thinking\"")) {
                    400 to """{"error":{"message":"thinking is not supported for this endpoint"}}"""
                } else {
                    200 to """{"model":"claude-sonnet-5-5","stop_reason":"end_turn","content":[{"type":"text","text":"Claude ok"}]}"""
                }
            },
            sleep = {},
        )
        val claudeReply = claude.respond(
            com.example.orbi.core.Ask(emptyList(), "Test", false, Lang.EN, emptyList())
        )
        assertEquals("Claude ok", claudeReply.text)
        assertEquals(2, claudeBodies.size)
        assertTrue(claudeBodies[0].contains("\"budget_tokens\":6144"))
        assertTrue(claudeBodies[0].contains("\"max_tokens\":14336"))
        assertFalse(claudeBodies[1].contains("\"thinking\""))
    }

    @Test
    fun openAiCompatHandlesNullReasoningExtractsDetailsAndStreamsInlineThink() {
        val streamedThinking = mutableListOf<String>()
        val openRouterPayloads = mutableListOf<String>()

        val streamBrain = com.example.orbi.core.OpenAiCompatBrain(
            provider = Provider.OPENROUTER,
            apiKey = "sk-or-test",
            model = "qwen/qwen3-32b:free",
            tools = com.example.orbi.core.ToolRunner { _, _ -> "ok" },
            thinkingLevel = com.example.orbi.core.ThinkingLevel.LOW,
            http = com.example.orbi.core.HttpPost { _, _, _ -> 500 to "" },
            streamHttp = { _, _, body, onLine ->
                openRouterPayloads.add(body)
                if (body.contains("\"reasoning\"")) {
                    400 to """{"error":{"message":"reasoning parameter rejected"}}"""
                } else {
                    onLine("""data: {"choices":[{"delta":{"reasoning":null,"content":"<thi"}}]}""")
                    onLine("""data: {"choices":[{"delta":{"reasoning":null,"content":"nk>\n1. Check A\n- Item B</th"}}]}""")
                    onLine("""data: {"choices":[{"delta":{"content":"ink>\nVisible final answer"}}]}""")
                    onLine("data: [DONE]")
                    200 to ""
                }
            },
            sleep = {},
        )

        val streamReply = streamBrain.respond(
            com.example.orbi.core.Ask(
                history = emptyList(),
                text = "Solve",
                spoken = false,
                lang = Lang.EN,
                notes = emptyList(),
                onStreamThinking = { streamedThinking.add(it) },
            )
        )
        assertEquals(2, openRouterPayloads.size)
        assertTrue(openRouterPayloads[0].contains("\"effort\":\"low\""))
        assertFalse(openRouterPayloads[1].contains("\"reasoning\""))
        assertEquals("Visible final answer", streamReply.text)
        assertEquals("1. Check A\n- Item B", streamReply.thinking)
        assertTrue(streamedThinking.isNotEmpty() && streamedThinking.last().contains("1. Check A"))

        // Non-streaming: "reasoning": null must not shadow reasoning_details
        val restBrain = com.example.orbi.core.OpenAiCompatBrain(
            provider = Provider.OPENROUTER,
            apiKey = "sk-or-test",
            model = "openrouter/free",
            tools = com.example.orbi.core.ToolRunner { _, _ -> "ok" },
            http = com.example.orbi.core.HttpPost { _, _, _ ->
                200 to """{"model":"openrouter/free","choices":[{"message":{"role":"assistant","reasoning":null,"reasoning_details":[{"type":"reasoning.text","text":"1. First detail\n2. Second detail"}],"content":"Done!"}}]}"""
            },
            sleep = {},
        )
        val restReply = restBrain.respond(
            com.example.orbi.core.Ask(emptyList(), "Hi", false, Lang.EN, emptyList())
        )
        assertEquals("Done!", restReply.text)
        assertEquals("1. First detail\n2. Second detail", restReply.thinking)
    }

    @Test
    fun screenElementMatcherDisambiguatesBoardVsDrawerAndWholeWordsForInfiniteCraft() {
        val m = com.example.orbi.core.ScreenElementMatcher
        // Short words like "AI" and "Sun" must never false-match "Rain", "Mountain", or "Tsunami"
        assertEquals(0, m.scoreMatch("AI", "🌧️ Rain"))
        assertEquals(0, m.scoreMatch("AI", "🏔️ Mountain"))
        assertEquals(100, m.scoreMatch("AI", "🤖 AI"))
        assertTrue(m.scoreMatch("Sun", "☀️ Sun") > m.scoreMatch("Sun", "🌻 Sunflower"))
        assertEquals(0, m.scoreMatch("Sun", "🌊 Tsunami"))

        val nodes = listOf(
            // Board element (upper workspace on 1080x2400 screen)
            com.example.orbi.core.ScreenNodeCandidate(0, "💧 Water", centerX = 540f, centerY = 792f, width = 180, height = 76),
            // Distractors
            com.example.orbi.core.ScreenNodeCandidate(1, "🌧️ Rain", centerX = 760f, centerY = 1520f, width = 170, height = 76),
            // Bottom drawer elements
            com.example.orbi.core.ScreenNodeCandidate(2, "💧 Water", centerX = 220f, centerY = 1620f, width = 180, height = 76),
            com.example.orbi.core.ScreenNodeCandidate(3, "🔥 Fire", centerX = 480f, centerY = 1620f, width = 170, height = 76),
            com.example.orbi.core.ScreenNodeCandidate(4, "🤖 AI", centerX = 740f, centerY = 1740f, width = 150, height = 76),
        )

        val tapAi = m.pickBestTapCandidate("AI", nodes)
        assertNotNull(tapAi)
        assertEquals("🤖 AI", tapAi!!.label)

        // 1. Drag from drawer onto open workspace
        val toBoard = m.resolveDrag(nodes, 1080, 2400, from = "Fire", to = "workspace", fromX = null, fromY = null, toX = null, toY = null).getOrThrow()
        assertEquals(480f, toBoard.startX, 0.5f)
        assertEquals(1620f, toBoard.startY, 0.5f)
        assertEquals(540f, toBoard.endX, 0.5f)
        assertEquals(792f, toBoard.endY, 1.0f)

        // 2. Drag Fire onto Water -> drops onto BOARD Water (y=792), not drawer Water (y=1620)
        val mergeFireWater = m.resolveDrag(nodes, 1080, 2400, from = "Fire", to = "Water", fromX = null, fromY = null, toX = null, toY = null).getOrThrow()
        assertEquals(480f, mergeFireWater.startX, 0.5f)
        assertEquals(1620f, mergeFireWater.startY, 0.5f)
        assertEquals(540f, mergeFireWater.endX, 0.5f)
        assertEquals(792f, mergeFireWater.endY, 0.5f)

        // 3. Self-merge Water + Water -> drags DRAWER Water (220, 1620) onto BOARD Water (540, 792)
        val selfMerge = m.resolveDrag(nodes, 1080, 2400, from = "Water", to = "Water", fromX = null, fromY = null, toX = null, toY = null).getOrThrow()
        assertEquals(220f, selfMerge.startX, 0.5f)
        assertEquals(1620f, selfMerge.startY, 0.5f)
        assertEquals(540f, selfMerge.endX, 0.5f)
        assertEquals(792f, selfMerge.endY, 0.5f)

        // 4. Verify tool definitions and 30-round budget
        assertTrue(com.example.orbi.core.Brain.MAX_ROUNDS >= 30)
        val toolNames = com.example.orbi.core.PhoneTools.ALL.map { it.name }.toSet()
        assertTrue(toolNames.containsAll(listOf("drag_screen", "read_screen", "tap_screen", "wait")))
    }
}
