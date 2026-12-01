package net.perfectdreams.butterscotch.android

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Import/export of one bundled game's save files (its active save slot folder) as a .zip.
 * Import replaces the current save, so it asks first. [SaveSlotZip] does the actual zip work.
 * With a [saveEditor] (Deltarune), its save files can be opened in [SaveEditorActivity], optionally after a backup.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavesScreen(
    title: String,
    saveDir: File,
    accentColor: Color?,
    saveEditor: SaveEditor?,
    onBack: () -> Unit,
    mods: List<Mods.Mod> = emptyList(),
) {
    BackHandler(onBack = onBack)

    // Whose saves are shown: the game itself (null) or one of its mods, which save into "<saveDir>/mods/<folder>"
    // (see the game_change handling in the native runner). The game's own view leaves that folder alone.
    var selectedMod by rememberSaveable { mutableStateOf<String?>(null) }
    val mod = mods.firstOrNull { it.folder == selectedMod }
    val gameTitle = title
    @Suppress("NAME_SHADOWING") val title = mod?.name ?: title
    @Suppress("NAME_SHADOWING") val saveDir = if (mod != null) File(saveDir, "${Mods.MODS_DIR}/${mod.folder}") else saveDir
    @Suppress("NAME_SHADOWING") val accentColor = mod?.color ?: accentColor
    @Suppress("NAME_SHADOWING") val saveEditor = if (mod != null) null else saveEditor
    val excluded = if (mod == null) MAIN_GAME_EXCLUDED else emptySet()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // Bumped after an import so the summary card rereads the folder
    var refresh by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    // Save file (relative path) waiting for the "back up first?" answer
    var pendingEdit by remember { mutableStateOf<String?>(null) }
    var pendingRestore by remember { mutableStateOf<SaveBackups.Backup?>(null) }

    val files = remember(saveDir, refresh) {
        SaveSlotZip.saveFiles(saveDir, excluded).sortedBy { it.relativeTo(saveDir).invariantSeparatorsPath.lowercase() }
    }
    val lastModified = files.maxOfOrNull { it.lastModified() }
    val backups = remember(saveDir, refresh) { if (saveEditor != null) SaveBackups.list(saveDir) else emptyList() }

    val editorLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        refresh++
        if (result.resultCode == android.app.Activity.RESULT_OK) scope.launch { snackbar.showSnackbar("Kayıt düzenlendi") }
    }

    fun openEditor(saveFile: String, backup: Boolean) {
        val editor = saveEditor ?: return
        scope.launch {
            if (backup) {
                val ok = runCatching { withContext(Dispatchers.IO) { SaveBackups.create(saveDir, saveFile) } }
                    .onFailure { Log.e(TAG, "Backup failed", it) }
                    .isSuccess
                if (!ok) {
                    snackbar.showSnackbar("Yedek alınamadı, düzenleme açılmadı")
                    return@launch
                }
                refresh++
            }
            editorLauncher.launch(SaveEditorActivity.intent(context, editor, saveDir, saveFile, editor.describe(saveFile) ?: saveFile))
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val message = runCatching { SaveSlotZip.exportSlotToZip(context, saveDir, uri, exclude = excluded) }
                .fold(
                    onSuccess = { "Kayıt dışa aktarıldı ($it dosya)" },
                    onFailure = { Log.e(TAG, "Export failed", it); "Dışa aktarılamadı: ${it.message}" },
                )
            busy = false
            snackbar.showSnackbar(message)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingImport = uri
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("$title - Kayıtlar") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // Landscape only app: summary and actions on the left, the save files and backups next to them on the right,
        // each column scrolling on its own, so the list isn't pushed below the fold
        Row(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
        Column(
            Modifier.weight(0.4f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 24.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (mods.isNotEmpty()) {
                // One button showing whose saves these are; tapping it lists the game and its mods to pick from
                var pickerOpen by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick = { pickerOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        if (mod != null) {
                            Box(Modifier.size(10.dp).background(mod.color, CircleShape))
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Filled.ArrowDropDown, contentDescription = "Oyun veya mod seç")
                    }
                    DropdownMenu(expanded = pickerOpen, onDismissRequest = { pickerOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(gameTitle) },
                            onClick = { selectedMod = null; pickerOpen = false },
                            trailingIcon = if (mod == null) ({ Icon(Icons.Filled.Check, contentDescription = null) }) else null,
                        )
                        if (mods.isNotEmpty()) HorizontalDivider()
                        for (m in mods) {
                            DropdownMenuItem(
                                text = { Text(m.name) },
                                onClick = { selectedMod = m.folder; pickerOpen = false },
                                leadingIcon = { Box(Modifier.size(10.dp).background(m.color, CircleShape)) },
                                trailingIcon = if (mod == m) ({ Icon(Icons.Filled.Check, contentDescription = null) }) else null,
                            )
                        }
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    if (files.isEmpty()) {
                        Text("Henüz kayıt yok", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Oyunu oynayıp kaydettiğinde burada görünecek. Başka bir cihazdan kayıt da içe aktarabilirsin.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text("${files.size} kayıt dosyası", style = MaterialTheme.typography.titleMedium)
                        if (lastModified != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Son değişiklik: ${SimpleDateFormat("d MMMM yyyy, HH:mm", Locale.forLanguageTag("tr")).format(Date(lastModified))}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
                    exportLauncher.launch("${title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')}-kayit-$date.zip")
                },
                enabled = !busy && files.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                colors = if (accentColor != null) ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = Color.White) else ButtonDefaults.buttonColors(),
            ) {
                Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Dışa Aktar (.zip)")
            }

            OutlinedButton(
                onClick = { importLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("İçe Aktar (.zip)")
            }
        }

        Column(
            Modifier.weight(0.6f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(end = 24.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (files.isNotEmpty()) {
                Text(
                    "Dosyalar",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Card(Modifier.fillMaxWidth()) {
                    files.forEachIndexed { index, file ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        val path = file.relativeTo(saveDir).invariantSeparatorsPath
                        SaveFileRow(
                            name = path,
                            label = saveEditor?.describe(path),
                            size = file.length(),
                            lastModified = file.lastModified(),
                            onEdit = if (saveEditor?.isEditable(path) == true) ({ pendingEdit = path }) else null,
                        )
                    }
                }
            }

            if (backups.isNotEmpty()) {
                if (files.isNotEmpty()) Spacer(Modifier.height(8.dp))
                Text(
                    "Yedekler",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Card(Modifier.fillMaxWidth()) {
                    backups.forEachIndexed { index, backup ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        BackupRow(
                            backup,
                            label = saveEditor?.describe(backup.saveFile) ?: backup.saveFile,
                            onRestore = { pendingRestore = backup },
                            onDelete = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { SaveBackups.delete(backup) }
                                    refresh++
                                }
                            },
                        )
                    }
                }
            }
        }
        }
    }

    val importUri = pendingImport
    if (importUri != null) {
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Kayıt içe aktarılsın mı?") },
            text = {
                Text(
                    if (files.isEmpty()) "Seçtiğin dosyadaki kayıt $title için yüklenecek."
                    else "$title için mevcut kayıt silinip yerine seçtiğin dosyadaki kayıt konacak. Bu geri alınamaz."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    busy = true
                    scope.launch {
                        val message = runCatching { SaveSlotZip.importZipIntoSlot(context, importUri, saveDir, keep = excluded) }
                            .fold(
                                onSuccess = { "Kayıt içe aktarıldı ($it dosya)" },
                                onFailure = { Log.e(TAG, "Import failed", it); "İçe aktarılamadı: ${it.message}" },
                            )
                        busy = false
                        refresh++
                        snackbar.showSnackbar(message)
                    }
                }) { Text("İçe Aktar") }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("İptal") } },
        )
    }

    val editFile = pendingEdit
    if (editFile != null) {
        AlertDialog(
            onDismissRequest = { pendingEdit = null },
            title = { Text("Düzenlemeden önce yedek alınsın mı?") },
            text = {
                Text("Düzenleyici bu kaydın üzerine yazacak. Yedek alırsan bir şey ters giderse yedekler bölümünden geri dönebilirsin.")
            },
            confirmButton = {
                Button(onClick = { pendingEdit = null; openEditor(editFile, backup = true) }) { Text("Yedek al ve düzenle") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { pendingEdit = null }) { Text("İptal") }
                    TextButton(onClick = { pendingEdit = null; openEditor(editFile, backup = false) }) { Text("Yedeksiz") }
                }
            },
        )
    }

    val restoreBackup = pendingRestore
    if (restoreBackup != null) {
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Yedek geri yüklensin mi?") },
            text = {
                Text("${saveEditor?.describe(restoreBackup.saveFile) ?: restoreBackup.saveFile} kaydı, ${formatDate(restoreBackup.createdAt)} tarihindeki haline dönecek. Şu anki hali silinir.")
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    scope.launch {
                        val message = runCatching { withContext(Dispatchers.IO) { SaveBackups.restore(saveDir, restoreBackup) } }
                            .fold(
                                onSuccess = { "Yedek geri yüklendi" },
                                onFailure = { Log.e(TAG, "Restore failed", it); "Geri yüklenemedi: ${it.message}" },
                            )
                        refresh++
                        snackbar.showSnackbar(message)
                    }
                }) { Text("Geri Yükle") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("İptal") } },
        )
    }
}

private const val TAG = "SavesScreen"

// The main game's save folder also holds the mods' saves and the app's disabled-mods list; its own export/import leaves them alone
private val MAIN_GAME_EXCLUDED = setOf(Mods.MODS_DIR, "mods_disabled.txt")

private fun formatDate(millis: Long): String = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.forLanguageTag("tr")).format(Date(millis))

@Composable
private fun BackupRow(backup: SaveBackups.Backup, label: String, onRestore: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(formatDate(backup.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onRestore) {
            Icon(Icons.Filled.Restore, contentDescription = "Geri yükle")
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Sil")
        }
    }
}

@Composable
private fun SaveFileRow(name: String, label: String?, size: Long, lastModified: Long, onEdit: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = if (onEdit != null) 4.dp else 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.InsertDriveFile,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label ?: name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (label != null) "$name · ${formatDate(lastModified)}" else formatDate(lastModified),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(formatSize(size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onEdit != null) {
            IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, contentDescription = "Düzenle")
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.forLanguageTag("tr"), "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024 -> String.format(Locale.forLanguageTag("tr"), "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
