package net.perfectdreams.butterscotch.android

import java.io.File

/**
 * Backups of single save files taken before they're edited in [SaveEditorActivity]. A backup holds the save
 * file and the [SaveEditor.companion] file next to it (dr.ini), at their paths relative
 * to the save folder. They live next to the save slot folder instead of inside it, so the game never sees them.
 */
object SaveBackups {
    private val COMPANIONS = SaveEditor.entries.map { it.companion }.toSet()

    class Backup(val dir: File, val saveFile: String, val createdAt: Long)

    private fun backupsDir(saveDir: File): File = File(saveDir.parentFile!!.parentFile, "save-backups/${saveDir.name}")

    fun create(saveDir: File, saveFile: String): Backup {
        val createdAt = System.currentTimeMillis()
        val dir = File(backupsDir(saveDir), createdAt.toString())
        for (relative in filesOf(saveFile)) {
            val source = File(saveDir, relative)
            if (source.isFile) source.copyTo(File(dir, relative), overwrite = true)
        }
        return Backup(dir, saveFile, createdAt)
    }

    /** Newest first. */
    fun list(saveDir: File): List<Backup> = backupsDir(saveDir).listFiles().orEmpty()
        .filter { it.isDirectory }
        .mapNotNull { dir ->
            val createdAt = dir.name.toLongOrNull() ?: return@mapNotNull null
            val saveFile = dir.walkTopDown().firstOrNull { it.isFile && it.name !in COMPANIONS } ?: return@mapNotNull null
            Backup(dir, saveFile.relativeTo(dir).invariantSeparatorsPath, createdAt)
        }
        .sortedByDescending { it.createdAt }

    fun restore(saveDir: File, backup: Backup) {
        backup.dir.walkTopDown().filter { it.isFile }.forEach { file ->
            writeAtomically(File(saveDir, file.relativeTo(backup.dir).path), file.readBytes())
        }
    }

    fun delete(backup: Backup) {
        backup.dir.deleteRecursively()
    }

    /** The save file and the companion files in the same folder (only the ones that exist get copied). */
    private fun filesOf(saveFile: String): List<String> {
        val folder = saveFile.substringBeforeLast('/', "")
        return listOf(saveFile) + COMPANIONS.map { if (folder.isEmpty()) it else "$folder/$it" }
    }

    fun writeAtomically(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + ".tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }
}
