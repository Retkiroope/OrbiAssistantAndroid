package com.example.orbi.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.example.orbi.OrbState
import com.example.orbi.ui.OrbiApp
import com.example.ui.theme.OrbiTheme
import org.jetbrains.skia.Image
import java.awt.Color as AwtColor
import java.awt.Dimension
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val allowMulti = args.any { it.equals("--allow-multi", ignoreCase = true) }
    val startMinimizedArg = args.any { it.equals("--minimized", ignoreCase = true) }
    val explicitOrbiDir = parseOrbiDirArg(args)

    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        runCatching {
            val baseDir = explicitOrbiDir?.let(::File)?.takeIf { it.isDirectory }
                ?: File(System.getProperty("user.dir", "."))
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            File(baseDir, "orbi_compose_crash.log").appendText(
                "[${LocalDateTime.now()}] Uncaught exception on ${thread.name}:\n$sw\n",
                Charsets.UTF_8,
            )
        }
    }

    // 1. Set explicit Windows 11 AppUserModelID BEFORE initializing any AWT/Compose window
    Win32Interop.setAppUserModelId("Orbi.Assistant")

    // 2. Enforce single running instance unless --allow-multi is passed
    val instanceLock = if (allowMulti) null else {
        Win32Interop.acquireSingleInstanceMutex("Local\\Orbi.App.Running") ?: run {
            exitProcess(0)
        }
    }

    Runtime.getRuntime().addShutdownHook(Thread {
        runCatching { instanceLock?.close() }
    })

    application {
        var restoreTrigger by remember { mutableStateOf(0) }
        var compactPopupRequested by remember { mutableStateOf(false) }
        var popupDismissedManually by remember { mutableStateOf(false) }

        val controller = remember {
            DesktopOrbiController(
                explicitOrbiDir = explicitOrbiDir,
                onRequestRestoreMain = {
                    compactPopupRequested = false
                    restoreTrigger++
                },
                onRequestCompactPopup = {
                    popupDismissedManually = false
                    compactPopupRequested = true
                },
                onRequestQuit = {
                    runCatching { instanceLock?.close() }
                    exitApplication()
                },
            )
        }

        DisposableEffect(Unit) {
            onDispose {
                controller.shutdown()
                runCatching { instanceLock?.close() }
            }
        }

        val uiState by controller.uiState.collectAsState()
        val windowState = rememberWindowState(
            size = DpSize(1120.dp, 780.dp),
            position = WindowPosition(Alignment.Center),
            isMinimized = startMinimizedArg,
        )

        // Apply start_minimized setting once loaded from Python host on launch if requested
        var appliedInitialMinSetting by remember { mutableStateOf(false) }
        LaunchedEffect(uiState.desktop.startMinimized) {
            if (!appliedInitialMinSetting && uiState.desktop.startMinimized) {
                appliedInitialMinSetting = true
                windowState.isMinimized = true
            }
        }

        // Restore main window on demand
        LaunchedEffect(restoreTrigger) {
            if (restoreTrigger > 0) {
                windowState.isMinimized = false
            }
        }

        var wasMinimized by remember { mutableStateOf(startMinimizedArg) }

        LaunchedEffect(compactPopupRequested) {
            if (compactPopupRequested) {
                windowState.isMinimized = true
            }
        }

        // Sync minimized flag to controller; only clear manual popup request when restoring FROM minimized!
        LaunchedEffect(windowState.isMinimized) {
            controller.isMainWindowMinimized = windowState.isMinimized
            if (windowState.isMinimized) {
                wasMinimized = true
            } else if (wasMinimized) {
                wasMinimized = false
                popupDismissedManually = false
                compactPopupRequested = false
            }
        }
        LaunchedEffect(uiState.orb) {
            if (uiState.orb == OrbState.LISTENING || uiState.orb == OrbState.THINKING) {
                popupDismissedManually = false
            }
        }

        val appIcon: Painter? = remember { loadClasspathIcon("orbi_desktop_icon.png") }

        Window(
            onCloseRequest = {
                controller.shutdown()
                runCatching { instanceLock?.close() }
                exitApplication()
            },
            state = windowState,
            title = "Orbi",
            icon = appIcon,
            alwaysOnTop = uiState.desktop.alwaysOnTop,
        ) {
            LaunchedEffect(window) {
                window.minimumSize = Dimension(380, 480)
                window.background = AwtColor(0x0A, 0x0B, 0x0E)
                Win32Interop.applyDarkTitleBar(window)
            }

            OrbiTheme {
                OrbiApp(
                    vm = controller,
                    withMic = { action ->
                        action()
                        true
                    },
                )
            }
        }

        val hasBackgroundActivity = uiState.orb != OrbState.READY ||
            uiState.draft.isNotBlank() ||
            uiState.desktop.ephemeralHasTurns ||
            uiState.desktop.pendingConfirm != null

        val showVoicePopup = compactPopupRequested || (
            windowState.isMinimized &&
                !popupDismissedManually &&
                (uiState.desktop.popupWhenMinimized ||
                    (uiState.desktop.popupOnBackground && hasBackgroundActivity))
            )

        if (showVoicePopup) {
            val startedFromButton = compactPopupRequested
            val savedPopupBounds = remember { controller.loadPopupBounds() }
            VoicePopupWindow(
                state = uiState,
                controller = controller,
                icon = appIcon,
                startFocusable = startedFromButton,
                savedBounds = savedPopupBounds,
                onSaveBounds = controller::savePopupBounds,
                onOpenAndSaveMain = {
                    compactPopupRequested = false
                    controller.desktopSavePopupChat()
                    windowState.isMinimized = false
                },
                onDismissPopup = {
                    val reopenMain = compactPopupRequested
                    compactPopupRequested = false
                    popupDismissedManually = true
                    controller.desktopDiscardPopupChat()
                    if (reopenMain) {
                        windowState.isMinimized = false
                    }
                },
            )
        }

        val liveWatchAlert = uiState.desktop.liveWatch.activeAlert
        if (liveWatchAlert != null) {
            LiveWatchAlertWindow(
                alert = liveWatchAlert,
                lang = uiState.lang,
                icon = appIcon,
                onDismiss = controller::desktopDismissLiveWatchAlert,
            )
        }
    }
}

private fun parseOrbiDirArg(args: Array<String>): String? {
    for (i in args.indices) {
        val a = args[i]
        if (a.startsWith("--orbi-dir=", ignoreCase = true)) {
            return a.substringAfter('=').trim().trim('"', '\'')
        }
        if (a.equals("--orbi-dir", ignoreCase = true) && i + 1 < args.size) {
            return args[i + 1].trim().trim('"', '\'')
        }
    }
    return null
}

private fun loadClasspathIcon(resourceName: String): Painter? = runCatching {
    val bytes = Thread.currentThread().contextClassLoader
        ?.getResourceAsStream(resourceName)
        ?.use { it.readBytes() }
        ?: DesktopOrbiController::class.java.classLoader
            ?.getResourceAsStream(resourceName)
            ?.use { it.readBytes() }
        ?: return null
    BitmapPainter(Image.makeFromEncoded(bytes).toComposeImageBitmap())
}.getOrNull()
