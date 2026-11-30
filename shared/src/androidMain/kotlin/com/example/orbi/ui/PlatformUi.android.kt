package com.example.orbi.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.FileProvider
import com.example.orbi.core.AttachmentUtils
import com.example.orbi.core.Lang
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

actual val isAndroidPlatform: Boolean = true

actual fun monotonicMillis(): Long = SystemClock.elapsedRealtime()

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}

@Composable
actual fun rememberAttachmentPicker(
    onPicked: (List<String>) -> Unit,
): PlatformAttachmentPicker {
    val ctx = LocalContext.current
    val currentOnPicked by rememberUpdatedState(onPicked)
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(AttachmentUtils.MAX_ATTACHMENTS),
        onResult = { uris ->
            if (uris.isNotEmpty()) currentOnPicked(uris.map { it.toString() })
        },
    )
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            if (uris.isNotEmpty()) currentOnPicked(uris.map { it.toString() })
        },
    )
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
        onResult = { saved ->
            val captured = pendingCameraUri
            pendingCameraUri = null
            if (saved && captured != null) {
                currentOnPicked(listOf(captured.toString()))
            }
        },
    )

    return remember(ctx, photoPicker, filePicker, cameraLauncher) {
        object : PlatformAttachmentPicker {
            override val supportsCamera: Boolean = true

            override fun pickPhotos() {
                runCatching {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
            }

            override fun takePhoto() {
                runCatching {
                    val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
                    val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                    pendingCameraUri = uri
                    cameraLauncher.launch(uri)
                }
            }

            override fun pickFiles() {
                runCatching { filePicker.launch(arrayOf("*/*")) }
            }
        }
    }
}

@Composable
actual fun rememberFileImportLauncher(
    mimeTypes: List<String>,
    onPicked: (String) -> Unit,
): () -> Unit {
    val currentOnPicked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) currentOnPicked(uri.toString())
    }
    return remember(launcher, mimeTypes) {
        {
            runCatching {
                launcher.launch(mimeTypes.ifEmpty { listOf("*/*") }.toTypedArray())
            }
        }
    }
}

@Composable
actual fun rememberTextFileImportLauncher(
    onLoaded: (String) -> Unit,
    onError: (String) -> Unit,
): () -> Unit {
    val ctx = LocalContext.current
    val currentOnLoaded by rememberUpdatedState(onLoaded)
    val currentOnError by rememberUpdatedState(onError)
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val raw = ctx.contentResolver.openInputStream(uri)?.use { stream ->
                val buf = ByteArray(65536)
                val read = stream.read(buf)
                if (read <= 0) "" else String(buf, 0, read, Charsets.UTF_8)
            }.orEmpty()
            if (raw.isBlank()) {
                currentOnError("File is empty.")
            } else {
                currentOnLoaded(raw)
            }
        }.onFailure { err ->
            currentOnError(err.message ?: "Failed to read file.")
        }
    }
    return remember(launcher) {
        {
            runCatching {
                launcher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
            }
        }
    }
}

@Composable
actual fun rememberFolderPickerLauncher(
    onPicked: (String) -> Unit,
): () -> Unit = {}

actual suspend fun loadThumbnailBitmap(path: String, maxDim: Int): ImageBitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            if (!file.isFile) return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest > 0 && longest / (sample * 2) >= maxDim) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
        }.getOrNull()
    }

@Composable
actual fun rememberPlatformArtifactActions(
    file: AiCodeFile,
    lang: Lang,
): PlatformArtifactActions {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingSaveCallback by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val currentFile by rememberUpdatedState(file)

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(file.mimeType),
    ) { uri ->
        val cb = pendingSaveCallback
        pendingSaveCallback = null
        if (uri != null) {
            val snapshotFile = currentFile
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(snapshotFile.content.toByteArray(Charsets.UTF_8))
                            out.flush()
                        } ?: error("Cannot write destination")
                    }.isSuccess
                }
                cb?.invoke(ok)
            }
        }
    }

    return remember(ctx, scope, saveLauncher) {
        object : PlatformArtifactActions {
            override val shareLabelEn: String = "Share"
            override val shareLabelFi: String = "Jaa"

            override fun saveFile(file: AiCodeFile, onStatus: (Boolean) -> Unit) {
                pendingSaveCallback = onStatus
                runCatching { saveLauncher.launch(file.fileName) }
                    .onFailure {
                        pendingSaveCallback = null
                        onStatus(false)
                    }
            }

            override fun shareOrOpenFile(file: AiCodeFile, onStatus: (Boolean) -> Unit) {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { shareGeneratedFileAndroid(ctx, file, lang) }
                    onStatus(ok)
                }
            }
        }
    }
}

private fun shareGeneratedFileAndroid(ctx: Context, file: AiCodeFile, lang: Lang): Boolean = runCatching {
    val dir = File(ctx.cacheDir, "generated_files").apply { mkdirs() }
    val outFile = File(dir, file.fileName)
    outFile.writeText(file.content, Charsets.UTF_8)
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = file.mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.fileName)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(
        shareIntent,
        lang.t("Share ${file.fileName}", "Jaa ${file.fileName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    ctx.startActivity(chooser)
    true
}.getOrDefault(false)

@SuppressLint("SetJavaScriptEnabled")
@Composable
actual fun PlatformHtmlPreviewDialog(
    file: AiCodeFile,
    lang: Lang,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    var reloadNonce by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val htmlPayload = remember(file.content, file.isSvg) {
        if (file.isSvg) {
            """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body{margin:0;padding:16px;background:#0B0F17;display:flex;align-items:center;justify-content:center;width:100%;height:100%;min-height:100vh;box-sizing:border-box}svg{max-width:100%;max-height:100%;height:auto}</style></head><body>${file.content}</body></html>"""
        } else {
            ensureMobileViewportMeta(file.content)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
                webViewRef = null
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogView = LocalView.current
        SideEffect {
            (dialogView.parent as? DialogWindowProvider)?.window?.let { win ->
                win.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                win.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("html_preview_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = lang.t("Close preview", "Sulje esikatselu"),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.fileName,
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = lang.t("Sandboxed in-app preview", "Suojattu esikatselu sovelluksessa"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                IconButton(
                    onClick = { reloadNonce++ },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("html_preview_reload_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = lang.t("Reload", "Lataa uudelleen"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onSave,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("html_preview_save_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = lang.t("Save file", "Tallenna tiedosto"),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(
                    onClick = onShare,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("html_preview_share_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = lang.t("Share file", "Jaa tiedosto"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                val hasViewportSize = maxWidth > 0.dp && maxHeight > 0.dp
                if (hasViewportSize) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewCtx ->
                            WebView(viewCtx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                setBackgroundColor(AndroidColor.parseColor("#0B0F17"))
                                isFocusable = true
                                isFocusableInTouchMode = true
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                @Suppress("DEPRECATION")
                                settings.allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                settings.allowUniversalAccessFromFileURLs = false
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = false
                                settings.builtInZoomControls = false
                                webChromeClient = WebChromeClient()
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean {
                                        val url = request?.url?.toString().orEmpty()
                                        return !url.startsWith("https://orbi.local/")
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        view?.evaluateJavascript(
                                            "requestAnimationFrame(function(){window.dispatchEvent(new Event('resize'));});",
                                            null,
                                        )
                                    }
                                }
                                addOnLayoutChangeListener { v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                                    val newW = right - left
                                    val newH = bottom - top
                                    val oldW = oldRight - oldLeft
                                    val oldH = oldBottom - oldTop
                                    if (newW > 0 && newH > 0 && (newW != oldW || newH != oldH) && v.tag != null) {
                                        (v as? WebView)?.evaluateJavascript(
                                            "requestAnimationFrame(function(){window.dispatchEvent(new Event('resize'));});",
                                            null,
                                        )
                                    }
                                }
                                webViewRef = this
                            }
                        },
                        update = { wv ->
                            if (wv.tag != reloadNonce) {
                                val targetNonce = reloadNonce
                                fun loadNow() {
                                    if (wv.tag == targetNonce) return
                                    wv.tag = targetNonce
                                    wv.loadDataWithBaseURL(
                                        "https://orbi.local/",
                                        htmlPayload,
                                        "text/html",
                                        "UTF-8",
                                        null,
                                    )
                                    wv.requestFocus()
                                }
                                if (wv.width > 0 && wv.height > 0) {
                                    loadNow()
                                } else {
                                    wv.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                                        override fun onLayoutChange(
                                            v: View,
                                            left: Int,
                                            top: Int,
                                            right: Int,
                                            bottom: Int,
                                            oldLeft: Int,
                                            oldTop: Int,
                                            oldRight: Int,
                                            oldBottom: Int,
                                        ) {
                                            if (right - left > 0 && bottom - top > 0) {
                                                v.removeOnLayoutChangeListener(this)
                                                v.post { loadNow() }
                                            }
                                        }
                                    })
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}
