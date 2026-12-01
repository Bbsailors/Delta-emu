package net.perfectdreams.butterscotch.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.perfectdreams.butterscotch.android.theme.ButterscotchAndroidTheme
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale
import kotlin.coroutines.resume

/**
 * The save editors bundled as web pages in the assets, one per game that has one.
 * Each edits one save file plus the [companion] file next to it that the game keeps its save menu info in.
 */
enum class SaveEditor(
    /** Built by saveeditor/build.sh */
    val assetDir: String,
    val companion: String,
    private val saveFile: Regex,
) {
    /** Tenna Editor */
    DELTARUNE("saveeditor", "dr.ini", Regex("""(?:^|/)filech([1-5])_([0-5])(_b)?$""", RegexOption.IGNORE_CASE));

    fun isEditable(relativePath: String): Boolean = saveFile.containsMatchIn(relativePath)

    /** Deltarune: "Bölüm 1 · Slot 2" or "Bölüm 1 · Slot 2 (tamamlanmış)", raw slots 3-5 being the completion saves */
    fun describe(relativePath: String): String? {
        val match = saveFile.find(relativePath) ?: return null
        return when (this) {
            DELTARUNE -> {
                val rawSlot = match.groupValues[2].toInt()
                val completion = if (rawSlot >= 3) " (tamamlanmış)" else ""
                "Bölüm ${match.groupValues[1]} · Slot ${rawSlot % 3 + 1}$completion"
            }
        }
    }

    companion object {
        /** The editor for this game, if it has one and its files are in this build. */
        fun forGame(context: Context, title: String): SaveEditor? {
            val editor = when {
                title.contains("deltarune", ignoreCase = true) -> DELTARUNE
                else -> return null
            }
            val present = runCatching { context.assets.list(editor.assetDir)?.contains("index.html") == true }.getOrDefault(false)
            return editor.takeIf { present }
        }
    }
}

/**
 * A [SaveEditor] in a WebView. It gets one save file and its companion file through [Bridge] and "Kaydet" writes
 * the edited files back over them.
 */
class SaveEditorActivity : ComponentActivity() {
    @Serializable
    private class SaveFiles(val files: Map<String, String>)

    private lateinit var editor: SaveEditor
    private lateinit var saveDir: File
    private lateinit var saveFile: String

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        editor = SaveEditor.valueOf(intent.getStringExtra(EXTRA_EDITOR)!!)
        saveDir = File(intent.getStringExtra(EXTRA_SAVE_DIR)!!)
        saveFile = intent.getStringExtra(EXTRA_SAVE_FILE)!!
        val title = intent.getStringExtra(EXTRA_TITLE) ?: saveFile

        setContent {
            ButterscotchAndroidTheme {
                val scope = rememberCoroutineScope()
                val snackbar = remember { SnackbarHostState() }
                var loading by remember { mutableStateOf(true) }
                var error by remember { mutableStateOf<String?>(null) }
                var saving by remember { mutableStateOf(false) }
                var confirmExit by remember { mutableStateOf(false) }
                var savedOnce by remember { mutableStateOf(false) }
                val themeCss = themeCss(MaterialTheme.colorScheme)
                val background = MaterialTheme.colorScheme.background

                val webView = remember {
                    createWebView(
                        themeCss = themeCss,
                        onReady = { runOnUiThread { loading = false } },
                        background = background,
                        onError = { message -> runOnUiThread { loading = false; error = message } },
                    )
                }

                fun finishEditor() {
                    if (savedOnce) setResult(RESULT_OK)
                    finish()
                }

                suspend fun save(): Boolean {
                    saving = true
                    val ok = runCatching {
                        val exported = Json.decodeFromString<String>(webView.evaluate("window.corbaExport()"))
                        writeFiles(Json.decodeFromString<SaveFiles>(exported).files)
                    }.onFailure { Log.e(TAG, "Saving failed", it) }
                    saving = false
                    ok.onSuccess { savedOnce = true }
                    snackbar.showSnackbar(ok.fold({ "Kayıt kaydedildi" }, { "Kaydedilemedi: ${it.message}" }))
                    return ok.isSuccess
                }

                fun tryExit() {
                    if (loading || error != null) return finishEditor()
                    scope.launch {
                        val dirty = runCatching { webView.evaluate("window.corbaIsDirty()") == "true" }.getOrDefault(false)
                        if (dirty) confirmExit = true else finishEditor()
                    }
                }

                BackHandler {
                    if (webView.canGoBack()) webView.goBack() else tryExit()
                }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(title, maxLines = 1) },
                            navigationIcon = {
                                IconButton(onClick = ::tryExit) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                                }
                            },
                            actions = {
                                TextButton(
                                    onClick = { scope.launch { save() } },
                                    enabled = !loading && error == null && !saving,
                                ) { Text("Kaydet") }
                            },
                        )
                    },
                    snackbarHost = { SnackbarHost(snackbar) },
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
                        AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
                        if (loading) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                        val message = error
                        if (message != null) {
                            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                                Text("Kayıt açılamadı", style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.CenterHorizontally))
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.align(Alignment.CenterHorizontally),
                                )
                            }
                        }
                    }
                }

                if (confirmExit) {
                    AlertDialog(
                        onDismissRequest = { confirmExit = false },
                        title = { Text("Kaydedilmemiş değişiklikler") },
                        text = { Text("Yaptığın değişiklikler kayda yazılmadı. Çıkmadan önce kaydetmek ister misin?") },
                        confirmButton = {
                            TextButton(onClick = {
                                confirmExit = false
                                scope.launch { if (save()) finishEditor() }
                            }) { Text("Kaydet ve çık") }
                        },
                        dismissButton = {
                            Row {
                                TextButton(onClick = { confirmExit = false }) { Text("İptal") }
                                TextButton(onClick = { confirmExit = false; finishEditor() }) { Text("Kaydetmeden çık") }
                            }
                        },
                    )
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(themeCss: String, background: Color, onReady: () -> Unit, onError: (String) -> Unit): WebView =
        WebView(this).apply {
            // AndroidView would wrap_content it, which gives the page a 0px tall viewport
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(background.toArgb())
            settings.javaScriptEnabled = true
            // localStorage + IndexedDB, where the editor keeps its state
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            addJavascriptInterface(Bridge(themeCss, onReady, onError), "CorbaBridge")
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    Log.d(TAG, "console: ${message.message()} (${message.sourceId()}:${message.lineNumber()})")
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                    if (request.url.host == HOST) serveAsset(request.url.path.orEmpty()) else notFound()

                // Links out of the editor (wiki pages and such) go to the browser
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.url.host == HOST) return false
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                    return true
                }
            }
            loadUrl("https://$HOST/")
        }

    private inner class Bridge(
        private val themeCss: String,
        private val onReady: () -> Unit,
        private val onError: (String) -> Unit,
    ) {
        @JavascriptInterface
        fun getSave(): String = Json.encodeToString(SaveFiles.serializer(), SaveFiles(readFiles()))

        @JavascriptInterface
        fun getThemeCss(): String = themeCss

        @JavascriptInterface
        fun onReady() {
            onReady.invoke()
        }

        @JavascriptInterface
        fun onError(message: String) {
            Log.e(TAG, "Editor failed to load the save: $message")
            onError.invoke(message)
        }
    }

    /** The save file and the companion file next to it, by path relative to the save folder. */
    private fun readFiles(): Map<String, String> {
        val folder = saveFile.substringBeforeLast('/', "")
        val companion = if (folder.isEmpty()) editor.companion else "$folder/${editor.companion}"
        return listOf(saveFile, companion)
            .filter { File(saveDir, it).isFile }
            .associateWith { File(saveDir, it).readText() }
    }

    private suspend fun writeFiles(files: Map<String, String>) = withContext(Dispatchers.IO) {
        check(saveFile in files) { "Editor returned no save" }
        val root = saveDir.canonicalFile
        for ((relative, content) in files) {
            val target = File(root, relative).canonicalFile
            check(target.path.startsWith(root.path + File.separator)) { "Invalid path $relative" }
            SaveBackups.writeAtomically(target, content.toByteArray())
        }
    }

    private fun serveAsset(path: String): WebResourceResponse {
        val name = path.trimStart('/').ifEmpty { "index.html" }
        return try {
            WebResourceResponse(mimeType(name), "utf-8", assets.open("${editor.assetDir}/$name"))
        } catch (e: FileNotFoundException) {
            // Client side routes (/party, /inventory/...) are all the same page
            if ('.' in name.substringAfterLast('/')) notFound()
            else WebResourceResponse("text/html", "utf-8", assets.open("${editor.assetDir}/index.html"))
        }
    }

    private fun notFound() = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun mimeType(name: String): String = when (name.substringAfterLast('.').lowercase(Locale.ROOT)) {
        "html" -> "text/html"
        "js", "mjs" -> "text/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        else -> "application/octet-stream"
    }

    companion object {
        private const val TAG = "SaveEditorActivity"
        private const val HOST = "appassets.androidplatform.net"
        private const val EXTRA_SAVE_DIR = "save_dir"
        private const val EXTRA_SAVE_FILE = "save_file"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_EDITOR = "editor"

        fun intent(context: Context, editor: SaveEditor, saveDir: File, saveFile: String, title: String): Intent =
            Intent(context, SaveEditorActivity::class.java)
                .putExtra(EXTRA_EDITOR, editor.name)
                .putExtra(EXTRA_SAVE_DIR, saveDir.absolutePath)
                .putExtra(EXTRA_SAVE_FILE, saveFile)
                .putExtra(EXTRA_TITLE, title)
    }
}

/** Runs [script] and returns its result as JSON (a string result comes back quoted). */
private suspend fun WebView.evaluate(script: String): String = suspendCancellableCoroutine { continuation ->
    evaluateJavascript(script) { continuation.resume(it ?: "null") }
}

/**
 * The editor's theme variables set from the app's current colors: Tenna Editor's own (see its src/index.css).
 */
private fun themeCss(colors: ColorScheme): String {
    fun hex(color: Color) = String.format(Locale.ROOT, "#%06X", color.toArgb() and 0xFFFFFF)
    val bg = colors.background
    val text = colors.onSurface
    val variant = colors.surfaceVariant
    // Neutral ramp from the darkest layer (950) up to the lightest (50)
    val ramp = linkedMapOf(
        950 to lerp(bg, Color.Black, 0.2f),
        900 to bg,
        800 to colors.surface,
        700 to variant,
        600 to lerp(variant, text, 0.08f),
        500 to lerp(variant, text, 0.14f),
        400 to lerp(variant, text, 0.20f),
        300 to lerp(variant, text, 0.26f),
        200 to lerp(variant, text, 0.32f),
        100 to lerp(variant, text, 0.38f),
        50 to lerp(variant, text, 0.44f),
    )
    val primary = colors.primary
    return buildString {
        append(":root {\n")
        append("  color-scheme: ${if (bg.luminance() < 0.5f) "dark" else "light"};\n")
        append("  --color-tenna: ${hex(bg)};\n")
        for ((step, color) in ramp) append("  --color-tenna-$step: ${hex(color)};\n")
        append("  --color-text-1: ${hex(text)};\n")
        append("  --color-text-2: ${hex(colors.onSurfaceVariant)};\n")
        append("  --color-text-3: ${hex(lerp(colors.onSurfaceVariant, bg, 0.4f))};\n")
        append("  --color-accent: ${hex(primary)};\n")
        append("  --color-accent-hover: ${hex(lerp(primary, text, 0.12f))};\n")
        append("  --color-accent-active: ${hex(lerp(primary, bg, 0.15f))};\n")
        append("  --color-on-accent: ${hex(colors.onPrimary)};\n")
        append("  --font-sans: system-ui, Roboto, sans-serif;\n")
        append("  --font-mono: monospace;\n")
        append("  --font-mono-8: monospace;\n")
        // The editor's sizes are tuned for its pixel font, these are the usual ones for the system font
        append("  --font-scale: 1;\n")
        append("  --text-xs: 12px; --text-sm: 14px; --text-base: 16px; --text-lg: 18px; --text-xl: 20px;\n")
        append("  --text-2xl: 24px; --text-3xl: 30px; --text-4xl: 36px; --text-5xl: 48px;\n")
        append("  --app-bg: ${hex(bg)};\n")
        append("  --app-surface: ${hex(colors.surface)};\n")
        append("  --app-surface-variant: ${hex(variant)};\n")
        append("  --app-outline: ${hex(colors.outline)};\n")
        append("  --app-text: ${hex(text)};\n")
        append("  --app-text-2: ${hex(colors.onSurfaceVariant)};\n")
        append("  --app-text-3: ${hex(lerp(colors.onSurfaceVariant, bg, 0.4f))};\n")
        append("  --app-primary: ${hex(primary)};\n")
        append("  --app-on-primary: ${hex(colors.onPrimary)};\n")
        append("  --app-error: ${hex(colors.error)};\n")
        append("}\n")
    }
}
