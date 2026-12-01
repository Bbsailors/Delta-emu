package net.perfectdreams.butterscotch.android

import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.perfectdreams.butterscotch.android.layouts.GmlKey
import androidx.compose.runtime.Stable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material.icons.filled.Info
import net.perfectdreams.butterscotch.android.settings.KeyboardTesterLayout

/** What the info card shows about the last key pressed, read out of the KeyEvent once when it arrives. */
data class TestedKey(
    val keyCode: Int,
    val scanCode: Int,
    val character: String?,
    val deviceName: String,
)

/**
 * Live state for the keyboard tester. [MainActivity] feeds it every key event while the screen is
 * open ([listening]); keyboard keys are consumed so Esc, Tab, arrows etc. don't move focus around.
 *
 * Auto-repeat events are consumed without touching any state: holding or mashing several keys produces
 * dozens of them a second, and redrawing for each one used to pile events up so the keys kept flashing
 * for seconds after they were released.
 */
@Stable
class KeyboardTesterState {
    var listening = false

    // Held and already-tested keys by scan code; events without one (virtual keys) are tracked by keycode instead
    val pressedKeys = mutableStateMapOf<Int, Boolean>()
    val pressedScanCodes = mutableStateMapOf<Int, Boolean>()
    /** Every key pressed at least once since the screen opened, so untested keys stand out. */
    val testedKeys = mutableStateMapOf<Int, Boolean>()
    val testedScanCodes = mutableStateMapOf<Int, Boolean>()
    var lastKey by mutableStateOf<TestedKey?>(null)
        private set

    private val deviceNames = HashMap<Int, String>()

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!listening) return false
        // Back from the navigation bar / gesture must still leave the screen
        if (event.keyCode == KeyEvent.KEYCODE_BACK) return false
        if (event.source and InputDevice.SOURCE_KEYBOARD != InputDevice.SOURCE_KEYBOARD) return false
        // Controllers also report SOURCE_KEYBOARD for their buttons, the gamepad tester covers those
        val device = event.device
        if (device != null && GamepadRouter.isGameController(device) && KeyEvent.isGamepadButton(event.keyCode)) return false

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount > 0) return true
                if (event.scanCode != 0) {
                    pressedScanCodes[event.scanCode] = true
                    testedScanCodes[event.scanCode] = true
                } else {
                    pressedKeys[event.keyCode] = true
                    testedKeys[event.keyCode] = true
                }
                lastKey = TestedKey(
                    keyCode = event.keyCode,
                    scanCode = event.scanCode,
                    character = characterOf(event),
                    deviceName = deviceNames.getOrPut(event.deviceId) { device?.name ?: "Bilinmiyor" },
                )
            }
            KeyEvent.ACTION_UP -> {
                if (event.scanCode != 0) pressedScanCodes.remove(event.scanCode) else pressedKeys.remove(event.keyCode)
            }
        }
        return true
    }

    fun reset() {
        pressedKeys.clear()
        pressedScanCodes.clear()
        testedKeys.clear()
        testedScanCodes.clear()
        lastKey = null
    }

    private fun characterOf(event: KeyEvent): String? {
        val char = event.getUnicodeChar(event.metaState)
        // Dead keys (like ¨ on Turkish layouts) come back flagged with COMBINING_ACCENT, which isn't a valid code point by itself
        val isDeadKey = char and KeyCharacterMap.COMBINING_ACCENT != 0
        val codePoint = char and KeyCharacterMap.COMBINING_ACCENT_MASK
        if (codePoint == 0 || !Character.isValidCodePoint(codePoint)) return null
        return String(Character.toChars(codePoint)) + if (isDeadKey) " (ölü tuş)" else ""
    }
}

// ===[ Layout ]===

// One key on the drawn keyboard: its Linux scan code (the physical position), label and width in key units.
// Keys are matched by scan code, not by Android keycode: keyboard layouts are allowed to remap keycodes (the Turkish
// layouts turn the key right of 0 into SLASH, Ö into EQUALS, "<" into PLUS...), so a keycode doesn't say which key it was.
// [keyCode] is only the fallback for events that come without a scan code.
private class KeyCap(val scanCode: Int, val label: String, val width: Float = 1f, val keyCode: Int = KeyEvent.KEYCODE_UNKNOWN)

// A gap of [width] units between keys
private fun gap(width: Float) = KeyCap(0, "", width)

// Linux scan codes of the letter keys, by their US position
private val LETTER_SCAN_CODES = mapOf(
    'Q' to 16, 'W' to 17, 'E' to 18, 'R' to 19, 'T' to 20, 'Y' to 21, 'U' to 22, 'I' to 23, 'O' to 24, 'P' to 25,
    'A' to 30, 'S' to 31, 'D' to 32, 'F' to 33, 'G' to 34, 'H' to 35, 'J' to 36, 'K' to 37, 'L' to 38,
    'Z' to 44, 'X' to 45, 'C' to 46, 'V' to 47, 'B' to 48, 'N' to 49, 'M' to 50,
)

// Keys at the US letter positions [positions], labelled with [labels] (same length)
private fun keys(positions: String, labels: List<String>) =
    positions.mapIndexed { i, c -> KeyCap(LETTER_SCAN_CODES.getValue(c), labels[i], keyCode = KeyEvent.KEYCODE_A + (c - 'A')) }
private fun letters(chars: String) = keys(chars, chars.map { it.toString() })
private fun labels(vararg l: String) = l.toList()

private val FUNCTION_ROW: List<KeyCap> = listOf(KeyCap(1, "Esc", keyCode = KeyEvent.KEYCODE_ESCAPE), gap(1f)) +
    listOf(59, 60, 61, 62, 63, 64, 65, 66, 67, 68, 87, 88).mapIndexed { i, scan -> KeyCap(scan, "F${i + 1}", keyCode = KeyEvent.KEYCODE_F1 + i) }
        .chunked(4).flatMapIndexed { i, chunk -> if (i < 2) chunk + gap(0.5f) else chunk } +
    listOf(
        gap(0.5f), KeyCap(99, "PrtSc", keyCode = KeyEvent.KEYCODE_SYSRQ), KeyCap(70, "ScrLk", keyCode = KeyEvent.KEYCODE_SCROLL_LOCK),
        KeyCap(119, "Pause", keyCode = KeyEvent.KEYCODE_BREAK),
    )

private val NAV_TOP = listOf(
    gap(0.5f), KeyCap(110, "Ins", keyCode = KeyEvent.KEYCODE_INSERT), KeyCap(102, "Home", keyCode = KeyEvent.KEYCODE_MOVE_HOME),
    KeyCap(104, "PgUp", keyCode = KeyEvent.KEYCODE_PAGE_UP),
)
private val NAV_MIDDLE = listOf(
    gap(0.5f), KeyCap(111, "Del", keyCode = KeyEvent.KEYCODE_FORWARD_DEL), KeyCap(107, "End", keyCode = KeyEvent.KEYCODE_MOVE_END),
    KeyCap(109, "PgDn", keyCode = KeyEvent.KEYCODE_PAGE_DOWN),
)
private val NAV_UP = listOf(gap(1.5f), KeyCap(103, "↑", keyCode = KeyEvent.KEYCODE_DPAD_UP))

private val BOTTOM_ROW = listOf(
    KeyCap(29, "Ctrl", 1.25f, KeyEvent.KEYCODE_CTRL_LEFT), KeyCap(125, "Win", 1.25f, KeyEvent.KEYCODE_META_LEFT), KeyCap(56, "Alt", 1.25f, KeyEvent.KEYCODE_ALT_LEFT),
    KeyCap(57, "Space", 6.25f, KeyEvent.KEYCODE_SPACE),
    KeyCap(100, "AltGr", 1.25f, KeyEvent.KEYCODE_ALT_RIGHT), KeyCap(126, "Win", 1.25f, KeyEvent.KEYCODE_META_RIGHT),
    KeyCap(127, "Menu", 1.25f, KeyEvent.KEYCODE_MENU), KeyCap(97, "Ctrl", 1.25f, KeyEvent.KEYCODE_CTRL_RIGHT),
    gap(0.5f), KeyCap(105, "←", keyCode = KeyEvent.KEYCODE_DPAD_LEFT), KeyCap(108, "↓", keyCode = KeyEvent.KEYCODE_DPAD_DOWN),
    KeyCap(106, "→", keyCode = KeyEvent.KEYCODE_DPAD_RIGHT),
)

private fun numberRow(grave: String, minus: String, equals: String) = listOf(KeyCap(41, grave, keyCode = KeyEvent.KEYCODE_GRAVE)) +
    (1..9).map { KeyCap(it + 1, it.toString(), keyCode = KeyEvent.KEYCODE_0 + it) } +
    listOf(
        KeyCap(11, "0", keyCode = KeyEvent.KEYCODE_0), KeyCap(12, minus, keyCode = KeyEvent.KEYCODE_MINUS), KeyCap(13, equals, keyCode = KeyEvent.KEYCODE_EQUALS),
        KeyCap(14, "⌫", 2f, KeyEvent.KEYCODE_DEL),
    ) + NAV_TOP

// Standard ANSI (US) tenkeyless layout: main block (15 units) + navigation block (3 units) after a half unit gap
private val US_ROWS: List<List<KeyCap>> = listOf(
    FUNCTION_ROW,
    numberRow("`", "-", "="),
    listOf(KeyCap(15, "Tab", 1.5f, KeyEvent.KEYCODE_TAB)) + letters("QWERTYUIOP") +
        listOf(KeyCap(26, "[", keyCode = KeyEvent.KEYCODE_LEFT_BRACKET), KeyCap(27, "]", keyCode = KeyEvent.KEYCODE_RIGHT_BRACKET), KeyCap(43, "\\", 1.5f, KeyEvent.KEYCODE_BACKSLASH)) + NAV_MIDDLE,
    listOf(KeyCap(58, "Caps", 1.75f, KeyEvent.KEYCODE_CAPS_LOCK)) + letters("ASDFGHJKL") +
        listOf(KeyCap(39, ";", keyCode = KeyEvent.KEYCODE_SEMICOLON), KeyCap(40, "'", keyCode = KeyEvent.KEYCODE_APOSTROPHE), KeyCap(28, "Enter", 2.25f, KeyEvent.KEYCODE_ENTER)),
    listOf(KeyCap(42, "Shift", 2.25f, KeyEvent.KEYCODE_SHIFT_LEFT)) + letters("ZXCVBNM") +
        listOf(
            KeyCap(51, ",", keyCode = KeyEvent.KEYCODE_COMMA), KeyCap(52, ".", keyCode = KeyEvent.KEYCODE_PERIOD), KeyCap(53, "/", keyCode = KeyEvent.KEYCODE_SLASH),
            KeyCap(54, "Shift", 2.75f, KeyEvent.KEYCODE_SHIFT_RIGHT),
        ) + NAV_UP,
    BOTTOM_ROW,
)

/**
 * ISO tenkeyless layout (Turkish keyboards): tall Enter (drawn as two pieces that light up together), an extra
 * key next to it and a short left Shift with the "<" key. Scan codes follow the physical position whatever the
 * layout, so only the labels change between Turkish Q and F.
 */
private fun isoRows(
    grave: String, minus: String, equals: String,
    top: List<String>, lBracket: String, rBracket: String,
    home: List<String>, semicolon: String, apostrophe: String, hash: String,
    less: String, bottom: List<String>, comma: String, period: String, slash: String,
): List<List<KeyCap>> = listOf(
    FUNCTION_ROW,
    numberRow(grave, minus, equals),
    listOf(KeyCap(15, "Tab", 1.5f, KeyEvent.KEYCODE_TAB)) + keys("QWERTYUIOP", top) +
        listOf(KeyCap(26, lBracket), KeyCap(27, rBracket), KeyCap(28, "Enter", 1.5f, KeyEvent.KEYCODE_ENTER)) + NAV_MIDDLE,
    listOf(KeyCap(58, "Caps", 1.75f, KeyEvent.KEYCODE_CAPS_LOCK)) + keys("ASDFGHJKL", home) +
        listOf(KeyCap(39, semicolon), KeyCap(40, apostrophe), KeyCap(43, hash), KeyCap(28, "", 1.25f, KeyEvent.KEYCODE_ENTER)),
    listOf(KeyCap(42, "Shift", 1.25f, KeyEvent.KEYCODE_SHIFT_LEFT), KeyCap(86, less)) + keys("ZXCVBNM", bottom) +
        listOf(KeyCap(51, comma), KeyCap(52, period), KeyCap(53, slash), KeyCap(54, "Shift", 2.75f, KeyEvent.KEYCODE_SHIFT_RIGHT)) + NAV_UP,
    BOTTOM_ROW,
)

private val TURKISH_Q_ROWS = isoRows(
    grave = "\"", minus = "*", equals = "-",
    top = labels("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"), lBracket = "Ğ", rBracket = "Ü",
    home = labels("A", "S", "D", "F", "G", "H", "J", "K", "L"), semicolon = "Ş", apostrophe = "İ", hash = ",",
    less = "<", bottom = labels("Z", "X", "C", "V", "B", "N", "M"), comma = "Ö", period = "Ç", slash = ".",
)

private val TURKISH_F_ROWS = isoRows(
    grave = "+", minus = "/", equals = "-",
    top = labels("F", "G", "Ğ", "I", "O", "D", "R", "N", "H", "P"), lBracket = "Q", rBracket = "W",
    home = labels("U", "İ", "E", "A", "Ü", "T", "K", "M", "L"), semicolon = "Y", apostrophe = "Ş", hash = "X",
    less = "<", bottom = labels("J", "Ö", "V", "C", "Ç", "Z", "S"), comma = "B", period = ".", slash = ",",
)

private fun rowsFor(layout: KeyboardTesterLayout) = when (layout) {
    KeyboardTesterLayout.TURKISH_Q -> TURKISH_Q_ROWS
    KeyboardTesterLayout.TURKISH_F -> TURKISH_F_ROWS
    KeyboardTesterLayout.ENGLISH_US -> US_ROWS
}

private val LAYOUT_OPTIONS = listOf(
    KeyboardTesterLayout.TURKISH_Q to "Türkçe Q",
    KeyboardTesterLayout.TURKISH_F to "Türkçe F",
    KeyboardTesterLayout.ENGLISH_US to "İngilizce Q",
)

// Width of the whole layout in key units: 15 for the main block, a half unit gap, 3 for the navigation block
private const val KEYBOARD_UNITS = 18.5f
private const val KEYBOARD_ROW_COUNT = 6
// Gap between keys as a fraction of one key unit
private const val GAP_FRACTION = 0.1f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyboardTesterScreen(state: KeyboardTesterState, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    DisposableEffect(state) {
        state.reset()
        state.listening = true
        onDispose { state.listening = false }
    }
    val settingsStore = Libraries.loadSettingsStore(LocalContext.current)
    val layout = settingsStore.settings.keyboardTesterLayout
    val rows = rowsFor(layout)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Klavye Test") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
            )
        },
    ) { padding ->
        // Landscape only app: the keyboard on the left, the explanation and the last key's details on the right
        Row(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(0.68f).fillMaxHeight().padding(start = 16.dp, top = 8.dp, bottom = 12.dp)) {
            // The keys are sized from the available width and height so the whole keyboard always fits on screen
            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val step = minOf(maxWidth / KEYBOARD_UNITS, maxHeight / (KEYBOARD_ROW_COUNT + GAP_FRACTION * 2), 44.dp)
                val gap = step * GAP_FRACTION
                val unit = step - gap
                Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                    for ((rowIndex, row) in rows.withIndex()) {
                        // A little extra space under the function key row, like real keyboards
                        if (rowIndex == 1) Spacer(Modifier.height(gap * 2))
                        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                            for (key in row) KeyCapView(key, state, unit, gap)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.width(8.dp))
                Text(
                    "Android bazı tuş basışlarını uygulamaya iletmeyebilir (Win, ses tuşları, PrtSc, bazı kombinasyonlar) ve bazı klavyeler aynı anda " +
                        "çok tuşu gönderemez. Bir tuş burada yanmıyorsa, klavyenin o tuşu bozuk demek değildir.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            }

            Column(
                Modifier.weight(0.32f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(end = 24.dp, top = 8.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    LAYOUT_OPTIONS.forEachIndexed { index, (value, label) ->
                        SegmentedButton(
                            selected = layout == value,
                            onClick = { settingsStore.update { copy(keyboardTesterLayout = value) } },
                            shape = SegmentedButtonDefaults.itemShape(index, LAYOUT_OPTIONS.size),
                            icon = {},
                        ) { Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Bağlı klavyedeki tuşlara bas. Basılı tuşlar beyaz yanar, denenmiş tuşlar yeşil kenarlıkla işaretlenir.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                LastKeyCard(state)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { state.reset() }) { Text("Sıfırla") }
            }
        }
    }
}

/** Its own composable so a key press only redraws this card and the keys that changed, not the whole screen. */
@Composable
private fun LastKeyCard(state: KeyboardTesterState) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            val key = state.lastKey
            if (key == null) {
                Text("Henüz tuşa basılmadı", style = MaterialTheme.typography.bodyMedium)
            } else {
                InfoRow("Son tuş", KeyEvent.keyCodeToString(key.keyCode).removePrefix("KEYCODE_"))
                InfoRow("Android kodu / tarama kodu", "${key.keyCode} / ${key.scanCode}")
                val vk = KeyboardRouter.keyCodeToVk(key.keyCode)
                InfoRow("Oyunda", if (vk == -1) "Kullanılmıyor" else (GmlKey.fromCode(vk)?.label ?: "vk $vk"))
                if (key.character != null) InfoRow("Karakter", key.character)
                InfoRow("Cihaz", key.deviceName)
            }
            Spacer(Modifier.height(4.dp))
            InfoRow("Denenen tuş sayısı", (state.testedScanCodes.size + state.testedKeys.size).toString())
        }
    }
}

@Composable
private fun KeyCapView(key: KeyCap, state: KeyboardTesterState, unit: Dp, gap: Dp) {
    // Every row is a sequence of w-unit slots each followed by a gap, so a w-unit key (or spacer) is w steps minus
    // the trailing gap. That lines wide keys up with the rows above and makes every row exactly KEYBOARD_UNITS wide
    val width = (unit + gap) * key.width - gap
    if (key.scanCode == 0) {
        Spacer(Modifier.size(width, unit))
        return
    }
    val byKeyCode = key.keyCode != KeyEvent.KEYCODE_UNKNOWN
    val pressed = state.pressedScanCodes[key.scanCode] == true || (byKeyCode && state.pressedKeys[key.keyCode] == true)
    val tested = state.testedScanCodes[key.scanCode] == true || (byKeyCode && state.testedKeys[key.keyCode] == true)
    val shape = RoundedCornerShape(unit * 0.18f)
    // Labels scale with the keys; long ones like "PrtSc" get a smaller size so they stay inside the cap
    val fontSize = with(LocalDensity.current) { (unit * if (key.label.length > 3) 0.27f else 0.4f).toSp() }
    Box(
        Modifier
            .size(width, unit)
            .background(if (pressed) Color(0xFFF2F2F4) else Color(0xFF26262A), shape)
            .border(if (unit < 24.dp) 1.dp else 1.5.dp, if (tested && !pressed) Color(0xFF3FB34F) else Color(0xFF3A3A40), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            key.label,
            color = if (pressed) Color(0xFF121214) else Color(0xFFE6E6E9),
            fontSize = fontSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
