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
    fun modelsRemoveBrokenGemini25AndGemmaAndIncludeFreeGroqAndOpenRouter() {
        // Broken Gemini 2.5 and Gemma models auto-migrate to Gemini 3.8 Flash
        assertEquals("gemini-3.8-flash", Models.resolve(Provider.GEMINI, "gemini-2.5-flash"))
        assertEquals("gemini-3.8-flash", Models.resolve(Provider.GEMINI, "gemma-3-27b-it"))
        assertEquals("gemini-3.5-flash-lite", Models.resolve(Provider.GEMINI, "gemini-3.5-flash-lite"))
        assertEquals("claude-sonnet-5-5", Models.resolve(Provider.CLAUDE, "claude-sonnet-5-5"))
        assertEquals("orbi-tools", Models.resolve(Provider.ORBI_TOOLS, null))

        // No 2.5 or Gemma models remain in Gemini catalog
        assertTrue(Models.forProvider(Provider.GEMINI).none { it.id.startsWith("gemini-2.") || it.id.startsWith("gemma-") })
        assertTrue(Models.forProvider(Provider.GEMINI, freeOnly = true).all { it.isFree })

        // Free Groq and OpenRouter catalogs are present
        val groqModels = Models.forProvider(Provider.GROQ, freeOnly = true)
        assertTrue(groqModels.isNotEmpty() && groqModels.all { it.isFree })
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
}
