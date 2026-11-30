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
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val allowMulti = args.any { it.equals("--allow-multi", ignoreCase = true) }
    val startMinimizedArg = args.any { it.equals("--minimized", ignoreCase = true) }
    val explicitOrbiDir = parseOrbiDirArg(args)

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
        var popupDismissedManually by remember { mutableStateOf(false) }

        val controller = remember {
            DesktopOrbiController(
                explicitOrbiDir = explicitOrbiDir,
                onRequestRestoreMain = { restoreTrigger++ },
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

        // Sync minimized flag to controller and reset manual popup dismissal when active voice starts
        LaunchedEffect(windowState.isMinimized) {
            controller.isMainWindowMinimized = windowState.isMinimized
            if (!windowState.isMinimized) {
                popupDismissedManually = false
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

        val showVoicePopup = windowState.isMinimized &&
            uiState.desktop.popupWhenMinimized &&
            !popupDismissedManually &&
            (uiState.orb != OrbState.READY ||
                uiState.draft.isNotBlank() ||
                uiState.desktop.ephemeralHasTurns)

        if (showVoicePopup) {
            VoicePopupWindow(
                state = uiState,
                controller = controller,
                icon = appIcon,
                onOpenAndSaveMain = {
                    controller.desktopSavePopupChat()
                    windowState.isMinimized = false
                },
                onDismissPopup = {
                    popupDismissedManually = true
                    controller.desktopDiscardPopupChat()
                },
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
