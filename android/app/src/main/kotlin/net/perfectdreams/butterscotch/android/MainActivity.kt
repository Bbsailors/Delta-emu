package net.perfectdreams.butterscotch.android

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Typography
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.perfectdreams.butterscotch.android.theme.ButterscotchAndroidTheme
import java.io.File
import java.util.UUID

/** Start screen listing the games bundled in the `assets/game`, `assets/game1`, ... folders. Returning from [GameActivity] lands back here. */
class MainActivity : ComponentActivity() {
    // Physical keyboard / controller input is handed to whichever tool screen is listening (each only
    // consumes events while its screen is open), otherwise it keeps its normal behaviour
    private val gamepadTesterState = GamepadTesterState()
    private val keyboardTesterState = KeyboardTesterState()
    private val inputCapture = InputCaptureState()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        inputCapture.onKeyEvent(event) || gamepadTesterState.onKeyEvent(event) || keyboardTesterState.onKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        inputCapture.onMotionEvent(event) || gamepadTesterState.onMotionEvent(event) || super.dispatchGenericMotionEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val gameLibrary = Libraries.loadGameLibrary(this.applicationContext)
        val error = runCatching {
            EmbeddedGames.init(this.applicationContext)
            EmbeddedGames.ensureEntries(this.applicationContext, gameLibrary)
        }
            .onFailure { Log.e(TAG, "Failed to prepare the bundled games", it) }
            .exceptionOrNull()

        val cards = EmbeddedGames.games.map { game ->
            val entry = gameLibrary.findById(game.id)
            GameCard(
                id = game.id,
                title = entry?.title ?: game.folder,
                launcher = LauncherInfo.load(this, game.folder),
                saveDir = entry?.let { gameLibrary.savesDir(it) },
            )
        }

        setContent {
            ButterscotchAndroidTheme {
                // Which game's save screen is open, if any
                var savesFor by rememberSaveable { mutableStateOf<String?>(null) }
                var settingsOpen by rememberSaveable { mutableStateOf(false) }
                var modsOpen by rememberSaveable { mutableStateOf(false) }
                // Tool screens opened from settings; going back returns to the settings screen
                var settingsPage by rememberSaveable { mutableStateOf<String?>(null) }
                when (settingsPage) {
                    "gamepad" -> {
                        GamepadTesterScreen(gamepadTesterState, onBack = { settingsPage = null })
                        return@ButterscotchAndroidTheme
                    }
                    "keyboard" -> {
                        KeyboardTesterScreen(keyboardTesterState, onBack = { settingsPage = null })
                        return@ButterscotchAndroidTheme
                    }
                    "remap" -> {
                        InputRemapScreen(inputCapture, onBack = { settingsPage = null })
                        return@ButterscotchAndroidTheme
                    }
                }
                if (modsOpen) {
                    ModsScreen(onBack = { modsOpen = false })
                    return@ButterscotchAndroidTheme
                }
                if (settingsOpen) {
                    AppSettingsScreen(onBack = { settingsOpen = false }, onOpenPage = { settingsPage = it })
                    return@ButterscotchAndroidTheme
                }
                val savesGame = cards.firstOrNull { it.id.toString() == savesFor }
                if (savesGame?.saveDir != null) {
                    SavesScreen(
                        title = savesGame.title,
                        saveDir = savesGame.saveDir,
                        accentColor = savesGame.launcher.accentColor,
                        saveEditor = remember(savesGame.title) { SaveEditor.forGame(this@MainActivity, savesGame.title) },
                        onBack = { savesFor = null },
                        mods = remember { Mods.load(this@MainActivity.applicationContext) },
                    )
                    return@ButterscotchAndroidTheme
                }

                StartScreen(
                    games = cards,
                    error = when {
                        error != null -> stringResource(R.string.start_load_failed, error.message ?: error.toString())
                        cards.isEmpty() -> stringResource(R.string.start_no_games)
                        else -> null
                    },
                    onStart = ::startGame,
                    onOpenSaves = { savesFor = it.toString() },
                    onOpenSettings = { settingsOpen = true },
                    onOpenMods = { modsOpen = true },
                )
            }
        }
    }

    private fun startGame(gameId: UUID) {
        startActivity(Intent(this, GameActivity::class.java).apply {
            putExtra(GameActivity.EXTRA_GAME_ID, gameId.toString())
        })
    }

    companion object {
        private const val TAG = "MainActivity"
        const val ACTION_LAUNCH_GAME = "net.perfectdreams.butterscotch.android.action.LAUNCH_GAME"
    }
}

private class GameCard(val id: UUID, val title: String, val launcher: LauncherInfo, val saveDir: File?)

/**
 * Optional start screen extras for a bundled game, read from `assets/launcher/<game folder>/`:
 * `logo.png` replaces the title text, `info.json` sets the button color and a short description.
 * Kept outside the game folder so the game bundle itself stays untouched.
 */
private class LauncherInfo(val logo: ImageBitmap?, val accentColor: Color?, val description: String?) {
    @Serializable
    private class InfoFile(val accentColor: String? = null, val description: String? = null)

    companion object {
        private const val TAG = "LauncherInfo"
        private val json = Json { ignoreUnknownKeys = true }

        fun load(context: Context, folder: String): LauncherInfo {
            val dir = "launcher/$folder"
            val logo = runCatching {
                context.assets.open("$dir/logo.png").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
            val info = runCatching {
                context.assets.open("$dir/info.json").use { json.decodeFromString<InfoFile>(it.readBytes().toString(Charsets.UTF_8)) }
            }.onFailure { if (it !is java.io.FileNotFoundException) Log.w(TAG, "Invalid $dir/info.json", it) }.getOrNull()
            val accentColor = info?.accentColor?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }
            return LauncherInfo(logo, accentColor, info?.description)
        }
    }
}

/**
 * Main menu, laid out for landscape: the game's logo top center over a looping background video, "Oyna" bottom
 * center, the save editor bottom right and the credits bottom left. Settings stay in the top right corner.
 * Shows the first bundled game.
 */
@Composable
private fun StartScreen(games: List<GameCard>, error: String?, onStart: (UUID) -> Unit, onOpenSaves: (UUID) -> Unit, onOpenSettings: () -> Unit, onOpenMods: () -> Unit) {
    // Every text of the menu (buttons and credits included) uses the menu font; the other screens keep the app's
    MaterialTheme(typography = MaterialTheme.typography.withFontFamily(MenuFont)) {
        StartScreenContent(games, error, onStart, onOpenSaves, onOpenSettings, onOpenMods)
    }
}

/** Pixel font of the main menu and the credits */
private val MenuFont = FontFamily(Font(R.font.turkce_8bitoperator))

private fun Typography.withFontFamily(family: FontFamily): Typography = Typography(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)

@Composable
private fun StartScreenContent(games: List<GameCard>, error: String?, onStart: (UUID) -> Unit, onOpenSaves: (UUID) -> Unit, onOpenSettings: () -> Unit, onOpenMods: () -> Unit) {
    var creditsOpen by rememberSaveable { mutableStateOf(false) }
    val game = games.firstOrNull()
    // Easter egg: tapping the logo LOGO_TAPS_FOR_EGG times plays corba.mp4 once over the menu
    var logoTaps by remember { mutableStateOf(0) }
    var eggPlaying by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Held while the easter egg plays, so its sound isn't mixed with the menu music
        MenuBackgroundVideo(R.raw.menu_background, Modifier.fillMaxSize(), paused = eggPlaying)
        // Keeps the logo and the buttons readable whatever the video shows
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))
            )
        )

        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
            if (error != null || game == null) {
                Text(
                    error ?: stringResource(R.string.start_no_games),
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                // Top center: logo (or the title) and the short description under it
                Column(
                    Modifier.align(Alignment.TopCenter).padding(top = 16.dp).fillMaxWidth(0.6f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val logo = game.launcher.logo
                    if (logo != null) {
                        Image(
                            logo,
                            contentDescription = game.title,
                            modifier = Modifier
                                .widthIn(max = 520.dp)
                                .fillMaxWidth()
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    logoTaps++
                                    if (logoTaps >= LOGO_TAPS_FOR_EGG) {
                                        logoTaps = 0
                                        eggPlaying = true
                                    }
                                },
                            contentScale = ContentScale.FillWidth,
                            // Game logos are usually pixel art, keep them crisp when scaled up
                            filterQuality = FilterQuality.None,
                        )
                    } else {
                        Text(game.title, style = MaterialTheme.typography.displaySmall, color = Color.White, textAlign = TextAlign.Center)
                    }
                    val description = game.launcher.description
                    if (description != null) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            description,
                            // Shadow keeps it readable over bright parts of the video
                            style = MaterialTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black, Offset(0f, 2f), blurRadius = 6f)),
                            color = Color.White.copy(alpha = 0.9f),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                    }
                }

                // Bottom center: play
                val accent = game.launcher.accentColor
                Button(
                    onClick = { onStart(game.id) },
                    modifier = Modifier.align(Alignment.BottomCenter).widthIn(min = 240.dp).height(MENU_BUTTON_HEIGHT),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = (accent ?: MaterialTheme.colorScheme.primary).copy(alpha = MENU_BUTTON_ALPHA_PRIMARY),
                        contentColor = if (accent != null) Color.White else MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.start_game), style = MaterialTheme.typography.titleMedium)
                }

                // Bottom left: credits
                FilledTonalButton(
                    onClick = { creditsOpen = true },
                    modifier = Modifier.align(Alignment.BottomStart).height(MENU_BUTTON_HEIGHT),
                    colors = menuTonalButtonColors(),
                ) {
                    Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.start_credits))
                }

                // Bottom right: mods, then the save editor as an icon only button (the saves screen, which opens the editor for each save)
                Row(
                    Modifier.align(Alignment.BottomEnd),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(onClick = onOpenMods, modifier = Modifier.height(MENU_BUTTON_HEIGHT), colors = menuTonalButtonColors()) {
                        Icon(Icons.Filled.Extension, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.start_mods))
                    }
                    if (game.saveDir != null) {
                        FilledTonalIconButton(
                            onClick = { onOpenSaves(game.id) },
                            modifier = Modifier.size(MENU_BUTTON_HEIGHT),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = MENU_BUTTON_ALPHA),
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = stringResource(R.string.start_save_editor), modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }

            IconButton(onClick = onOpenSettings, modifier = Modifier.align(Alignment.TopEnd)) {
                Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.start_settings), tint = Color.White)
            }
        }

        if (creditsOpen) {
            CreditsOverlay(onClose = { creditsOpen = false })
        }

        if (eggPlaying) {
            // Plays once and goes away by itself; swallows taps so nothing behind it is hit meanwhile
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.85f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                MenuBackgroundVideo(
                    R.raw.corba,
                    Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                    loop = false,
                    crop = false,
                    onCompletion = { eggPlaying = false },
                )
            }
        }
    }
}

/** The credits in assets/credits.txt: a "# " title line, "## " section headers with the names under them, "//" comments. */
private class Credits(val title: String?, val sections: List<Pair<String, List<String>>>) {
    companion object {
        fun load(context: Context): Credits {
            val lines = runCatching { context.assets.open("credits.txt").use { it.readBytes().toString(Charsets.UTF_8) }.lines() }
                .onFailure { Log.w("Credits", "Couldn't read credits.txt", it) }
                .getOrDefault(emptyList())
            var title: String? = null
            val sections = mutableListOf<Pair<String, MutableList<String>>>()
            for (raw in lines) {
                val line = raw.trim()
                when {
                    line.isEmpty() || line.startsWith("//") -> {}
                    line.startsWith("## ") -> sections.add(line.removePrefix("## ").trim() to mutableListOf())
                    line.startsWith("# ") -> title = line.removePrefix("# ").trim()
                    sections.isEmpty() -> sections.add("" to mutableListOf(line))
                    else -> sections.last().second.add(line)
                }
            }
            return Credits(title, sections)
        }
    }
}

/**
 * Full screen credits rolling from the bottom up, then starting over. A tap or back closes them.
 */
@Composable
private fun CreditsOverlay(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val credits = remember { Credits.load(context) }
    val offset = remember { Animatable(0f) }
    var viewportHeight by remember { mutableStateOf(0) }
    var contentHeight by remember { mutableStateOf(0) }

    LaunchedEffect(viewportHeight, contentHeight) {
        if (viewportHeight == 0 || contentHeight == 0) return@LaunchedEffect
        val distance = (viewportHeight + contentHeight).toFloat()
        while (true) {
            offset.snapTo(viewportHeight.toFloat())
            // Constant speed whatever the length of the list
            val millis = (distance / CREDITS_PX_PER_SECOND * 1000).toInt()
            offset.animateTo(-contentHeight.toFloat(), tween(millis, easing = LinearEasing))
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .onSizeChanged { viewportHeight = it.height }
            .clipToBounds(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .wrapContentHeight(unbounded = true, align = Alignment.Top)
                .onSizeChanged { contentHeight = it.height }
                .graphicsLayer { translationY = offset.value },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                credits.title ?: stringResource(R.string.start_credits),
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(48.dp))
            for ((role, names) in credits.sections) {
                if (role.isNotEmpty()) {
                    Text(role, style = MaterialTheme.typography.titleLarge, color = Color(0xFFF7FF59), textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                }
                for (name in names) {
                    Text(name, style = MaterialTheme.typography.bodyLarge, color = Color.White, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(40.dp))
            }
        }

        Text(
            "Kapatmak için dokun",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.5f),
            modifier = Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(16.dp),
        )
    }
}

private const val CREDITS_PX_PER_SECOND = 120f

/** Logo taps that play the easter egg video */
private const val LOGO_TAPS_FOR_EGG = 31

/** Every main menu button has this height */
private val MENU_BUTTON_HEIGHT = 56.dp

/** Main menu buttons are see-through so the background video shows behind them; "Oyna" a bit less, so it stays the main one */
private const val MENU_BUTTON_ALPHA = 0.55f
private const val MENU_BUTTON_ALPHA_PRIMARY = 0.75f

@Composable
private fun menuTonalButtonColors() = ButtonDefaults.filledTonalButtonColors(
    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = MENU_BUTTON_ALPHA),
    contentColor = Color.White,
)
