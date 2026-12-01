package net.perfectdreams.butterscotch.android

import android.content.Context
import android.util.Log
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Mods bundled with a game: every folder in `<game>/mods/` that has a `data.win` and a `mod.json`.
 * The game's own chapter select menu finds them the same way; mods turned off here are written to
 * `mods_disabled.txt` in the game's save folder before it starts, and the game skips those.
 */
object Mods {
    private const val TAG = "Mods"
    const val MODS_DIR = "mods"
    private const val INFO_FILE = "mod.json"
    private const val WAD_FILE = "data.win"
    private const val DISABLED_FILE = "mods_disabled.txt"

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class ModJson(
        val name: String? = null,
        val label: String? = null,
        val title: String? = null,
        val description: String? = null,
        // Shown on the mod's card in the app only; the game's mod menu doesn't read it
        val credits: String? = null,
        val version: String? = null,
        val color: List<Int>? = null,
    )

    data class Mod(
        val folder: String,
        val name: String,
        val label: String,
        val title: String,
        val description: String,
        val version: String,
        val color: Color,
        val credits: String,
    )

    /** Reads the mods of every bundled game, sorted by folder name like the game does. */
    fun load(context: Context): List<Mod> {
        val assets = context.assets
        return EmbeddedGames.games.flatMap { game ->
            val base = "${game.folder}/$MODS_DIR"
            assets.list(base).orEmpty().sortedBy { it.lowercase() }.mapNotNull { folder ->
                val files = assets.list("$base/$folder").orEmpty()
                if (WAD_FILE !in files || INFO_FILE !in files) return@mapNotNull null
                runCatching {
                    val info = assets.open("$base/$folder/$INFO_FILE").bufferedReader().use { json.decodeFromString<ModJson>(it.readText()) }
                    val c = info.color?.takeIf { it.size >= 3 }
                    Mod(
                        folder = folder,
                        name = info.name ?: folder,
                        label = info.label ?: "MOD",
                        title = info.title.orEmpty(),
                        description = info.description.orEmpty(),
                        version = info.version.orEmpty(),
                        color = if (c != null) Color(c[0].coerceIn(0, 255), c[1].coerceIn(0, 255), c[2].coerceIn(0, 255)) else Color(0xFF969EB9),
                        credits = info.credits.orEmpty(),
                    )
                }.onFailure { Log.w(TAG, "Couldn't read $base/$folder/$INFO_FILE", it) }.getOrNull()
            }
        }.distinctBy { it.folder }
    }

    /** Writes the folder names of the disabled mods, one per line, where the game reads them (its save folder). */
    fun writeDisabledList(savesDir: File, disabled: List<String>) {
        runCatching {
            val file = File(savesDir, DISABLED_FILE)
            if (disabled.isEmpty()) file.delete() else file.writeText(disabled.joinToString("\n", postfix = "\n"))
        }.onFailure { Log.w(TAG, "Couldn't write the disabled mods list", it) }
    }
}
