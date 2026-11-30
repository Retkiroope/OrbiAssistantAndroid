package com.example.orbi.desktop

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.orbi.core.FastCommands
import com.example.orbi.core.Provider
import com.example.orbi.data.Settings
import com.example.orbi.remote.PcRemoteJsonParser
import com.example.orbi.remote.PcRemoteUiState
import com.example.orbi.remote.PcRemoteUrlParser
import com.example.orbi.ui.QrMatrixEncoder
import com.example.ui.theme.OrbiTypography
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DesktopModuleTest {

    @Test
    fun popupWindowRendersWithoutCrashing() {
        var caught: Throwable? = null
        val done = CountDownLatch(1)
        val t = Thread {
            try {
                androidx.compose.ui.window.application(exitProcessOnExit = false) {
                    val controller = androidx.compose.runtime.remember {
                        DesktopOrbiController(explicitOrbiDir = "C:\\nonexistent_orbi_test_dir")
                    }
                    val state by controller.uiState.collectAsState()
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        kotlinx.coroutines.delay(900L)
                        controller.shutdown()
                        exitApplication()
                    }
                    VoicePopupWindow(
                        state = state,
                        controller = controller,
                        icon = null,
                        startFocusable = true,
                        onOpenAndSaveMain = {},
                        onDismissPopup = { exitApplication() },
                    )
                }
            } catch (th: Throwable) {
                caught = th
            } finally {
                done.countDown()
            }
        }
        t.start()
        assertTrue("Popup application did not finish within 15s", done.await(15, TimeUnit.SECONDS))
        caught?.let { throw AssertionError("VoicePopupWindow crashed: ${it::class.java.name}: ${it.message}", it) }
    }

    @Test
    fun loadsDesktopFontsAndIconFromClasspath() {
        assertNotNull(OrbiTypography.displaySmall.fontFamily)
        assertNotNull(OrbiTypography.bodyLarge.fontFamily)
        assertNotNull(OrbiTypography.labelSmall.fontFamily)
        val iconStream = DesktopOrbiController::class.java.classLoader.getResourceAsStream("orbi_desktop_icon.png")
        assertNotNull("orbi_desktop_icon.png must be bundled in desktop resources", iconStream)
        iconStream!!.close()
    }

    @Test
    fun locatesCounterpartPythonDesktopHost() {
        val bridge = DesktopPythonBridge()
        val dir = bridge.locateOrbiDir()
        assertNotNull("Should locate ../orbi directory", dir)
        assertTrue(File(dir!!, "engine/desktop_host.py").isFile)
    }

    @Test
    fun desktopPrefsAndDpapiSecretsRoundTrip() {
        val tmpDir = Files.createTempDirectory("orbi_desktop_test_").toFile()
        try {
            val store = DesktopPrefsStore(tmpDir)
            store.saveSettings(Settings(provider = Provider.CLAUDE, freeOnly = true))
            val loaded = store.loadSettings()
            assertEquals(Provider.CLAUDE, loaded.provider)
            assertTrue(loaded.freeOnly)

            store.setKey(Provider.GEMINI, "test-dummy-value-12345678", 1)
            assertTrue(store.hasKey(Provider.GEMINI, 1))
            assertEquals("test-dummy-value-12345678", store.getKey(Provider.GEMINI, 1))
            store.setKey(Provider.GEMINI, "", 1)
            assertEquals("", store.getKey(Provider.GEMINI, 1))

            store.popupBounds = DesktopPrefsStore.PopupSavedBounds(
                x = 240,
                y = 620,
                width = 560,
                height = 360,
                customSize = true,
            )
            val loadedBounds = store.popupBounds
            assertNotNull(loadedBounds)
            assertEquals(560, loadedBounds!!.width)
            assertEquals(360, loadedBounds.height)
            assertTrue(loadedBounds.customSize)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun sharedCoreAndRemoteModelsWorkOnDesktopJvm() {
        val parsed = PcRemoteUrlParser.parse("http://192.168.1.25:8765/#pin=654321")
        assertNotNull(parsed)
        assertEquals("http://192.168.1.25:8765", parsed!!.baseUrl)
        assertEquals("654321", parsed.pin)

        val snap = JSONObject()
            .put("host", "Timi-PC")
            .put("version", "2.0.0")
            .put("api", 2)
            .put("state", "thinking")
            .put("status", "Searching files…")
        val updated = PcRemoteJsonParser.applySnapshot(PcRemoteUiState(), snap)
        assertEquals("Timi-PC", updated.host)
        assertEquals(2, updated.api)
        assertTrue(updated.busy)

        assertNotNull(FastCommands.parse("set volume to 40 and play music"))
    }

    @Test
    fun timerAndStepContractParsingMatchesWindowsEngine() {
        val timersJson = JSONArray()
            .put(JSONObject().put("label", "").put("remaining", 120).put("is_action", false))
            .put(JSONObject().put("label", "Mute PC").put("remaining", 45).put("is_action", true))
        val timers = PcRemoteJsonParser.parseTimers(timersJson)
        assertEquals(2, timers.size)
        assertEquals("Timer", timers[0].label)
        assertEquals("", timers[0].cancelLabel)
        assertFalse(timers[0].isDelayedAction)
        assertEquals("Mute PC", timers[1].label)
        assertEquals("Mute PC", timers[1].cancelLabel)
        assertTrue(timers[1].isDelayedAction)
        assertNotEquals(timers[0].id, timers[1].id)

        val stepEvent = JSONObject().put(
            "event",
            JSONObject()
                .put("type", "start")
                .put("name", "call_mcp_tool")
                .put("desc", "Setting timer: 5m"),
        )
        val parsedStep = PcRemoteJsonParser.parseStepEvent(stepEvent, 0)
        assertNotNull(parsedStep)
        assertEquals("Setting timer: 5m", parsedStep!!.displayLabel())
    }

    @Test
    fun liveLoopbackHandshakeEndpointsSseSnapshotAndCleanShutdown() {
        val bridge = DesktopPythonBridge("C:\\Users\\timih\\OneDrive\\Desktop\\AHK\\orbi")
        var spawnedPid: Long? = null
        try {
            val hs = bridge.startHost(timeoutSeconds = 25L)
            assertNotNull("DesktopPythonBridge should receive ORBI_DESKTOP_READY handshake", hs)
            spawnedPid = hs!!.pid
            assertTrue("Loopback port must be valid ephemeral port", hs.port in 1..65535)
            assertTrue("Session token must be non-empty", hs.token.length >= 24)
            assertTrue("Host name must be populated", hs.host.isNotBlank())
            assertTrue("Bridge must report isRunning=true", bridge.isRunning)

            val procHandle = ProcessHandle.of(hs.pid)
            assertTrue("Child Python process must exist and be alive", procHandle.isPresent && procHandle.get().isAlive)

            // 1. Fetch /api/state
            val stateObj = bridge.fetchState()
            assertTrue("/api/state must return ok=true", stateObj.optBoolean("ok", false))
            assertEquals(2, stateObj.optInt("api", 0))
            assertTrue("Snapshot must contain modes array", stateObj.has("modes"))
            assertTrue("Snapshot must contain messages array", stateObj.has("messages"))

            // 2. Fetch /desktop/settings
            val settingsObj = bridge.fetchDesktopSettings()
            assertTrue("/desktop/settings must return ok=true", settingsObj.optBoolean("ok", false))
            assertTrue("/desktop/settings must expose talkKey", settingsObj.optString("talkKey", "").isNotBlank())
            assertTrue("/desktop/settings must expose keys object", settingsObj.optJSONObject("keys") != null)

            // 3. Fetch /desktop/remote_status
            val remoteObj = bridge.fetchRemoteStatus()
            assertTrue("/desktop/remote_status must return ok=true", remoteObj.optBoolean("ok", false))
            assertTrue("/desktop/remote_status must include 6-digit PIN", remoteObj.optString("pin", "").length >= 6)
            assertTrue("/desktop/remote_status must include pairUrl", remoteObj.optString("pairUrl", "").contains("#pin="))

            // 4. Open SSE /api/events and verify immediate initial snapshot event
            val connectedLatch = CountDownLatch(1)
            val snapshotFuture = CompletableFuture<JSONObject>()
            val sseThread = Thread({
                bridge.streamEvents(
                    onConnected = { connectedLatch.countDown() },
                    onEvent = { evType, payload ->
                        if (evType == "snapshot" && !snapshotFuture.isDone) {
                            snapshotFuture.complete(payload)
                        }
                    },
                )
            }, "test-desktop-sse").apply {
                isDaemon = true
                start()
            }

            assertTrue("SSE /api/events must connect within 5s", connectedLatch.await(5, TimeUnit.SECONDS))
            val sseSnap = snapshotFuture.get(5, TimeUnit.SECONDS)
            assertTrue("Initial SSE snapshot must have ok=true", sseSnap.optBoolean("ok", false))
            assertEquals(2, sseSnap.optInt("api", 0))
            assertTrue("DEV edition must report isDev=true on Timi's PC", sseSnap.optBoolean("isDev", false))

            val qr = QrMatrixEncoder.encode("http://192.168.1.25:8765/#pin=654321")
            assertTrue("QR matrix must encode valid finder/version size", qr.size >= 25 && qr[0][0] && qr[0][6])

            val quickItems = bridge.fetchQuickItems()
            assertNotNull("Desktop quick_items endpoint must return JSONArray", quickItems)
            val localAi = bridge.fetchLocalAiStatus(false)
            assertTrue("Local AI status must include model field", localAi.has("model"))
            val homeObj = bridge.fetchHomeLights()
            assertTrue("Home lights endpoint must return ok boolean", homeObj.has("ok"))

            // 5. Close bridge and verify child Python process terminates cleanly within 5s (zero orphan processes)
            bridge.shutdown()
            sseThread.join(3000L)
            assertFalse("Bridge must report isRunning=false after shutdown", bridge.isRunning)

            val terminatedCleanly = procHandle.map { ph ->
                try {
                    ph.onExit().get(5, TimeUnit.SECONDS)
                    !ph.isAlive
                } catch (_: Exception) {
                    !ph.isAlive
                }
            }.orElse(true)
            assertTrue(
                "Child desktop_host.py process (pid=${hs.pid}) must terminate cleanly within 5 seconds",
                terminatedCleanly,
            )
        } finally {
            runCatching { bridge.shutdown() }
            spawnedPid?.let { pid ->
                ProcessHandle.of(pid).ifPresent { ph ->
                    if (ph.isAlive) ph.destroyForcibly()
                }
            }
        }
    }
}
