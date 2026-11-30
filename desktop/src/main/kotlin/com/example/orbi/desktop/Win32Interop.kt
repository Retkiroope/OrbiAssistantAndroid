package com.example.orbi.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinError
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import java.awt.Window
import java.io.Closeable

private interface Shell32AppId : Library {
    fun SetCurrentProcessExplicitAppUserModelID(appID: WString): Int
}

private interface DwmApi : Library {
    fun DwmSetWindowAttribute(
        hwnd: WinDef.HWND,
        dwAttribute: Int,
        pvAttribute: Pointer,
        cbAttribute: Int,
    ): Int
}

object Win32Interop {
    private val isWindows: Boolean =
        System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)

    private const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
    private const val DWMWA_WINDOW_CORNER_PREFERENCE = 33
    private const val DWMWA_BORDER_COLOR = 34
    private const val DWMWCP_ROUND = 2
    private const val WS_EX_NOACTIVATE = 0x08000000
    private const val WS_EX_TOOLWINDOW = 0x00000080

    private val shell32: Shell32AppId? by lazy {
        if (!isWindows) null
        else runCatching { Native.load("shell32", Shell32AppId::class.java) }.getOrNull()
    }

    private val dwmApi: DwmApi? by lazy {
        if (!isWindows) null
        else runCatching { Native.load("dwmapi", DwmApi::class.java) }.getOrNull()
    }

    /**
     * Must be called before any AWT/Swing/Compose window is initialized so Windows 11
     * groups the taskbar button and notifications under "Orbi.Assistant".
     */
    fun setAppUserModelId(appId: String = "Orbi.Assistant") {
        if (!isWindows) return
        runCatching {
            shell32?.SetCurrentProcessExplicitAppUserModelID(WString(appId))
        }
    }

    /**
     * Acquires a named Win32 mutex ("Local\\Orbi.App.Running").
     * Returns null if another Orbi Desktop instance already holds the mutex.
     */
    fun acquireSingleInstanceMutex(mutexName: String = "Local\\Orbi.App.Running"): Closeable? {
        if (!isWindows) return Closeable {}
        return runCatching {
            val handle: WinNT.HANDLE? = Kernel32.INSTANCE.CreateMutex(null, true, mutexName)
            if (handle == null) return@runCatching Closeable {}
            val err = Kernel32.INSTANCE.GetLastError()
            if (err == WinError.ERROR_ALREADY_EXISTS) {
                Kernel32.INSTANCE.CloseHandle(handle)
                null
            } else {
                Closeable {
                    runCatching {
                        Kernel32.INSTANCE.ReleaseMutex(handle)
                        Kernel32.INSTANCE.CloseHandle(handle)
                    }
                }
            }
        }.getOrElse { Closeable {} }
    }

    /**
     * Enables Windows 11 dark immersive titlebar (#0A0B0E obsidian chrome) on a native window.
     */
    fun applyDarkTitleBar(window: Window) {
        if (!isWindows) return
        runCatching {
            val ptr = Native.getComponentPointer(window) ?: return
            val hwnd = WinDef.HWND(ptr)
            val dark = IntByReference(1)
            dwmApi?.DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, dark.pointer, 4)
        }
    }

    /**
     * Styles the secondary frameless VoicePopupWindow with rounded GPU corners,
     * tool-window style (hidden from Alt-Tab), and optional focus-safe WS_EX_NOACTIVATE.
     */
    fun styleFramelessPopup(window: Window, focusable: Boolean, borderBgrColorRef: Int = 0x0000FFB8) {
        if (!isWindows) return
        runCatching {
            val ptr = Native.getComponentPointer(window) ?: return
            val hwnd = WinDef.HWND(ptr)
            val dark = IntByReference(1)
            dwmApi?.DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, dark.pointer, 4)
            val round = IntByReference(DWMWCP_ROUND)
            dwmApi?.DwmSetWindowAttribute(hwnd, DWMWA_WINDOW_CORNER_PREFERENCE, round.pointer, 4)
            val border = IntByReference(borderBgrColorRef)
            dwmApi?.DwmSetWindowAttribute(hwnd, DWMWA_BORDER_COLOR, border.pointer, 4)

            val exStyle = User32.INSTANCE.GetWindowLong(hwnd, WinUser.GWL_EXSTYLE)
            val updated = if (focusable) {
                (exStyle or WS_EX_TOOLWINDOW) and WS_EX_NOACTIVATE.inv()
            } else {
                exStyle or WS_EX_TOOLWINDOW or WS_EX_NOACTIVATE
            }
            if (updated != exStyle) {
                User32.INSTANCE.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, updated)
            }
        }
    }
}
