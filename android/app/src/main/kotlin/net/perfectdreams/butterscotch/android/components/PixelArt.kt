package net.perfectdreams.butterscotch.android.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import net.perfectdreams.butterscotch.android.settings.GamepadStyle
import java.util.Locale
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

// Pixel art look for the on-screen gamepad (GamepadStyle.PIXEL_ART). Everything is drawn on a coarse
// cell grid scaled up to the element's size, with hard cell edges, so it matches the chunky look of
// the games themselves. Elements with a custom sprite keep their sprite in either style.
//
// The look: opaque gray keycaps with a dark outline and a darker lip under them, so they read as raised.
// A pressed key sinks onto its lip and its label lights up yellow. The global gamepad opacity setting
// still applies on top.

/** Which look the gamepad elements below use, provided by GameControls from the app settings. */
val LocalGamepadStyle = compositionLocalOf { GamepadStyle.PIXEL_ART }

internal object PixelColors {
    /** Key tops */
    val face = Color(0xFF797979)
    /** Outlines, and the d-pad's base disc */
    val outline = Color(0xFF2A2A2A)
    /** The side of a key, visible under its top */
    val lip = Color(0xFF373737)
    /** Labels and arrows while released */
    val glyph = Color(0xFF303030)
    /** Labels and arrows while held */
    val lit = Color(0xFFF7FF59)
    /** D-pad base disc */
    val base = Color(0xFF595959)
    /** Joystick: the thick ring around the well, and the well itself */
    val ring = Color(0xFF2A2A2A)
    val well = Color(0xFF000000)
}

// ===[ Grid drawing ]===

/**
 * Lays a [cols]x[rows] cell grid centered in the draw area (square cells) and lets [block] paint cells.
 * Cell edges are snapped to whole pixels, so neighbouring translucent cells never overlap or leave seams.
 */
internal class CellPainter(private val scope: DrawScope, val cols: Int, val rows: Int) {
    val cellSize: Float = min(scope.size.width / cols, scope.size.height / rows)
    private val originX = (scope.size.width - cellSize * cols) / 2f
    private val originY = (scope.size.height - cellSize * rows) / 2f

    fun cell(x: Int, y: Int, color: Color) {
        if (x < 0 || y < 0 || x >= cols || y >= rows) return
        val left = floor(originX + x * cellSize)
        val top = floor(originY + y * cellSize)
        val right = floor(originX + (x + 1) * cellSize)
        val bottom = floor(originY + (y + 1) * cellSize)
        scope.drawRect(color, Offset(left, top), Size(right - left, bottom - top))
    }
}

internal inline fun DrawScope.paintCells(cols: Int, rows: Int, block: CellPainter.() -> Unit) {
    CellPainter(this, cols, rows).block()
}

/** Cells of a filled circle of [diameter] cells, as a row-major boolean mask. */
internal fun circleMask(diameter: Int): BooleanArray {
    val mask = BooleanArray(diameter * diameter)
    val c = (diameter - 1) / 2f
    val r = diameter / 2f
    for (y in 0 until diameter) for (x in 0 until diameter) {
        val dx = x - c
        val dy = y - c
        mask[y * diameter + x] = dx * dx + dy * dy <= r * r - r * 0.35f
    }
    return mask
}

/** True for mask cells that touch the outside (4-neighbourhood), i.e. the 1 cell border of the shape. */
internal fun isEdge(mask: BooleanArray, cols: Int, rows: Int, x: Int, y: Int): Boolean {
    fun inside(ix: Int, iy: Int) = ix in 0 until cols && iy in 0 until rows && mask[iy * cols + ix]
    return inside(x, y) && (!inside(x - 1, y) || !inside(x + 1, y) || !inside(x, y - 1) || !inside(x, y + 1))
}

// ===[ Glyphs ]===

/** A 1-bit pixel picture, rows of '#' (set) and '.' (empty). */
class PixelGlyph(val rows: List<String>) {
    val width = rows.maxOf { it.length }
    val height = rows.size
    fun isSet(x: Int, y: Int) = rows[y].getOrNull(x) == '#'
}

object PixelIcons {
    val MENU = PixelGlyph(listOf(
        "#######",
        ".......",
        "#######",
        ".......",
        "#######",
    ))
    val FAST_FORWARD = PixelGlyph(listOf(
        "#...#...",
        "##..##..",
        "###.###.",
        "##..##..",
        "#...#...",
    ))
    val MOUSE = PixelGlyph(listOf(
        ".###.",
        "#.#.#",
        "#.#.#",
        "#####",
        "#...#",
        "#...#",
        ".###.",
    ))
    val DPAD = PixelGlyph(listOf(
        "..###..",
        "..###..",
        "#######",
        "#######",
        "#######",
        "..###..",
        "..###..",
    ))
    val JOYSTICK = PixelGlyph(listOf(
        "..###..",
        ".#...#.",
        "#..#..#",
        "#.###.#",
        "#..#..#",
        ".#...#.",
        "..###..",
    ))
}

// 3x5 font (arrows and the home glyph are 5 wide). Labels are upper-cased first; Turkish letters fall
// back to their base letter, anything else unknown is drawn as '?'
private val FONT: Map<Char, PixelGlyph> = mapOf(
    'A' to listOf(".#.", "#.#", "###", "#.#", "#.#"),
    'B' to listOf("##.", "#.#", "##.", "#.#", "##."),
    'C' to listOf(".##", "#..", "#..", "#..", ".##"),
    'D' to listOf("##.", "#.#", "#.#", "#.#", "##."),
    'E' to listOf("###", "#..", "##.", "#..", "###"),
    'F' to listOf("###", "#..", "##.", "#..", "#.."),
    'G' to listOf(".##", "#..", "#.#", "#.#", ".##"),
    'H' to listOf("#.#", "#.#", "###", "#.#", "#.#"),
    'I' to listOf("###", ".#.", ".#.", ".#.", "###"),
    'J' to listOf("..#", "..#", "..#", "#.#", ".#."),
    'K' to listOf("#.#", "#.#", "##.", "#.#", "#.#"),
    'L' to listOf("#..", "#..", "#..", "#..", "###"),
    'M' to listOf("#.#", "###", "###", "#.#", "#.#"),
    'N' to listOf("##.", "#.#", "#.#", "#.#", "#.#"),
    'O' to listOf(".#.", "#.#", "#.#", "#.#", ".#."),
    'P' to listOf("##.", "#.#", "##.", "#..", "#.."),
    'Q' to listOf(".#.", "#.#", "#.#", "##.", ".##"),
    'R' to listOf("##.", "#.#", "##.", "#.#", "#.#"),
    'S' to listOf(".##", "#..", ".#.", "..#", "##."),
    'T' to listOf("###", ".#.", ".#.", ".#.", ".#."),
    'U' to listOf("#.#", "#.#", "#.#", "#.#", "###"),
    'V' to listOf("#.#", "#.#", "#.#", "#.#", ".#."),
    'W' to listOf("#.#", "#.#", "###", "###", "#.#"),
    'X' to listOf("#.#", "#.#", ".#.", "#.#", "#.#"),
    'Y' to listOf("#.#", "#.#", ".#.", ".#.", ".#."),
    'Z' to listOf("###", "..#", ".#.", "#..", "###"),
    '0' to listOf("###", "#.#", "#.#", "#.#", "###"),
    '1' to listOf(".#.", "##.", ".#.", ".#.", "###"),
    '2' to listOf("##.", "..#", ".#.", "#..", "###"),
    '3' to listOf("##.", "..#", ".#.", "..#", "##."),
    '4' to listOf("#.#", "#.#", "###", "..#", "..#"),
    '5' to listOf("###", "#..", "##.", "..#", "##."),
    '6' to listOf(".##", "#..", "###", "#.#", "###"),
    '7' to listOf("###", "..#", ".#.", ".#.", ".#."),
    '8' to listOf("###", "#.#", "###", "#.#", "###"),
    '9' to listOf("###", "#.#", "###", "..#", "##."),
    '-' to listOf("...", "...", "###", "...", "..."),
    '+' to listOf("...", ".#.", "###", ".#.", "..."),
    '.' to listOf(".", ".", ".", ".", "#"),
    '/' to listOf("..#", "..#", ".#.", "#..", "#.."),
    '?' to listOf("##.", "..#", ".#.", "...", ".#."),
    ' ' to listOf("..", "..", "..", "..", ".."),
    '←' to listOf("..#..", ".#...", "#####", ".#...", "..#.."),
    '→' to listOf("..#..", "...#.", "#####", "...#.", "..#.."),
    '↑' to listOf("..#..", ".###.", "#.#.#", "..#..", "..#.."),
    '↓' to listOf("..#..", "..#..", "#.#.#", ".###.", "..#.."),
    '⌂' to listOf("..#..", ".#.#.", "#...#", "#...#", "#####"),
).mapValues { PixelGlyph(it.value) }

private val TURKISH_FALLBACK = mapOf('Ç' to 'C', 'Ş' to 'S', 'Ğ' to 'G', 'İ' to 'I', 'Ö' to 'O', 'Ü' to 'U')

/** Renders [text] with the 3x5 pixel font into one glyph (1 cell between letters). */
fun pixelText(text: String): PixelGlyph {
    val glyphs = text.uppercase(Locale.ROOT).map { ch -> FONT[TURKISH_FALLBACK[ch] ?: ch] ?: FONT.getValue('?') }
    if (glyphs.isEmpty()) return PixelGlyph(listOf(""))
    val rows = (0 until 5).map { y -> glyphs.joinToString(".") { g -> g.rows[y].padEnd(g.width, '.') } }
    return PixelGlyph(rows)
}

// ===[ Elements ]===

/** Rows the lip of a raised key takes under its top, and how far a pressed key sinks onto it */
private const val LIP = 2
private const val PRESS = 1

/** Labels this narrow (one or two letters, small icons) are drawn at twice the size, like the chunky key labels of the reference look */
private fun glyphScale(glyph: PixelGlyph) = if (glyph.width <= 7 && glyph.height <= 7) 2 else 1

/** A [cols]x[rows] rectangle with its corners rounded off by one cell. */
private fun roundedRectMask(cols: Int, rows: Int): BooleanArray = BooleanArray(cols * rows) { i ->
    val x = i % cols
    val y = i / cols
    val cx = minOf(x, cols - 1 - x)
    val cy = minOf(y, rows - 1 - y)
    cx + cy >= 1
}

/**
 * Draws a raised key of [mask] ([w]x[h] cells) at cell ([ox], [oy]) of the painter: the lip first, then the top
 * on it (sunk by [PRESS] when [pressed]), then [glyph] centered on the top, scaled by [scale].
 */
private fun CellPainter.key(mask: BooleanArray, w: Int, h: Int, ox: Int, oy: Int, glyph: PixelGlyph?, scale: Int, pressed: Boolean) {
    for (y in 0 until h) for (x in 0 until w) {
        if (!mask[y * w + x]) continue
        cell(ox + x, oy + y + LIP, if (isEdge(mask, w, h, x, y)) PixelColors.outline else PixelColors.lip)
    }
    val top = oy + if (pressed) PRESS else 0
    for (y in 0 until h) for (x in 0 until w) {
        if (!mask[y * w + x]) continue
        cell(ox + x, top + y, if (isEdge(mask, w, h, x, y)) PixelColors.outline else PixelColors.face)
    }
    if (glyph == null) return
    val gw = glyph.width * scale
    val gh = glyph.height * scale
    val gx = ox + (w - gw) / 2
    val gy = top + (h - gh) / 2
    val color = if (pressed) PixelColors.lit else PixelColors.glyph
    for (y in 0 until gh) for (x in 0 until gw) {
        if (glyph.isSet(x / scale, y / scale)) cell(gx + x, gy + y, color)
    }
}

/**
 * Pixel key with [glyph] centered on it. Single letters get a round key, longer labels and icons a rounded
 * square one that grows with the label, so "SHIFT" still fits with a margin.
 */
@Composable
fun PixelButtonFace(glyph: PixelGlyph, pressed: Boolean, modifier: Modifier = Modifier.fillMaxSize()) {
    val scale = remember(glyph) { glyphScale(glyph) }
    val gw = glyph.width * scale
    val gh = glyph.height * scale
    val round = glyph.width <= 5
    // Odd/even grid matching the glyph keeps it exactly centered
    val w = remember(glyph) {
        var s = maxOf(if (round) 20 else 14, gw + if (round) 12 else 6)
        if ((s - gw) % 2 != 0) s++
        s
    }
    val h = remember(glyph) {
        if (round) w else {
            var s = maxOf(14, gh + 6)
            if ((s - gh) % 2 != 0) s++
            s
        }
    }
    val mask = remember(w, h) { if (round) circleMask(w) else roundedRectMask(w, h) }
    Canvas(modifier) {
        paintCells(w, h + LIP) {
            key(mask, w, h, 0, 0, glyph, scale, pressed)
        }
    }
}

private const val JOYSTICK_CELLS = 25
private const val JOYSTICK_RING = 4
private const val JOYSTICK_THUMB_CELLS = 11

/**
 * Pixel joystick: a black well inside a thick dark ring, and a gray thumb that moves in whole cell steps.
 * Its inner circle lights up yellow while held. [thumbOffset] is the thumb displacement in pixels (as the
 * normal joystick tracks it).
 */
fun DrawScope.drawPixelJoystick(thumbOffset: Offset, drawBase: Boolean, drawThumb: Boolean, holding: Boolean) {
    val baseMask = circleMask(JOYSTICK_CELLS)
    val wellSize = JOYSTICK_CELLS - JOYSTICK_RING * 2
    val wellMask = circleMask(wellSize)
    val thumbMask = circleMask(JOYSTICK_THUMB_CELLS)
    val innerSize = JOYSTICK_THUMB_CELLS - 4
    val innerMask = circleMask(innerSize)
    paintCells(JOYSTICK_CELLS, JOYSTICK_CELLS) {
        if (drawBase) {
            for (y in 0 until JOYSTICK_CELLS) for (x in 0 until JOYSTICK_CELLS) {
                if (baseMask[y * JOYSTICK_CELLS + x]) cell(x, y, PixelColors.ring)
            }
            for (y in 0 until wellSize) for (x in 0 until wellSize) {
                if (wellMask[y * wellSize + x]) cell(JOYSTICK_RING + x, JOYSTICK_RING + y, PixelColors.well)
            }
        }
        if (drawThumb) {
            val dx = (thumbOffset.x / cellSize).roundToInt()
            val dy = (thumbOffset.y / cellSize).roundToInt()
            val start = (JOYSTICK_CELLS - JOYSTICK_THUMB_CELLS) / 2
            for (y in 0 until JOYSTICK_THUMB_CELLS) for (x in 0 until JOYSTICK_THUMB_CELLS) {
                if (!thumbMask[y * JOYSTICK_THUMB_CELLS + x]) continue
                val edge = isEdge(thumbMask, JOYSTICK_THUMB_CELLS, JOYSTICK_THUMB_CELLS, x, y)
                cell(start + x + dx, start + y + dy, if (edge) PixelColors.outline else PixelColors.face)
            }
            // Thin inner circle, like a thumb stick's grip
            for (y in 0 until innerSize) for (x in 0 until innerSize) {
                if (!isEdge(innerMask, innerSize, innerSize, x, y)) continue
                cell(start + 2 + x + dx, start + 2 + y + dy, if (holding) PixelColors.lit else PixelColors.outline)
            }
        }
    }
}

private const val DPAD_CELLS = 23
private const val DPAD_ARM = 7

/**
 * Pixel d-pad: a cross of keys on a dark disc, with an arrow near the end of each arm. A held arm sinks
 * by one cell and its arrow lights up yellow.
 */
fun DrawScope.drawPixelDPad(upHeld: Boolean, downHeld: Boolean, leftHeld: Boolean, rightHeld: Boolean) {
    val n = DPAD_CELLS
    val disc = circleMask(n)
    // The cross leaves a 3 cell margin of disc around it
    val lo = (n - DPAD_ARM) / 2
    val hi = lo + DPAD_ARM - 1
    val m = 3
    val cross = BooleanArray(n * n) { i ->
        val x = i % n
        val y = i / n
        (x in lo..hi && y in m until n - m) || (y in lo..hi && x in m until n - m)
    }
    val mid = n / 2
    fun armOf(x: Int, y: Int): Int = when {
        y < lo -> 0
        y > hi -> 1
        x < lo -> 2
        x > hi -> 3
        else -> -1
    }
    val held = booleanArrayOf(upHeld, downHeld, leftHeld, rightHeld)
    paintCells(n, n) {
        for (y in 0 until n) for (x in 0 until n) {
            if (!disc[y * n + x]) continue
            cell(x, y, if (isEdge(disc, n, n, x, y)) PixelColors.outline else PixelColors.base)
        }
        // Lip of the cross: a held arm sits on it, so only the released arms show it
        for (y in 0 until n) for (x in 0 until n) {
            if (!cross[y * n + x]) continue
            val sy = y + 1
            if (sy < n && !cross[sy * n + x]) cell(x, sy, PixelColors.lip)
        }
        for (y in 0 until n) for (x in 0 until n) {
            if (!cross[y * n + x]) continue
            val arm = armOf(x, y)
            val sink = if (arm >= 0 && held[arm]) 1 else 0
            cell(x, y + sink, if (isEdge(cross, n, n, x, y)) PixelColors.outline else PixelColors.face)
        }
        // Small ring in the middle
        val hub = circleMask(5)
        for (y in 0 until 5) for (x in 0 until 5) {
            if (isEdge(hub, 5, 5, x, y)) cell(mid - 2 + x, mid - 2 + y, PixelColors.outline)
        }
        // 3 wide, 2 deep arrows pointing outwards, clear of the arm's outline
        fun arrowColor(arm: Int) = if (held[arm]) PixelColors.lit else PixelColors.glyph
        fun sink(arm: Int) = if (held[arm]) 1 else 0
        for (row in 0 until 2) for (i in -row..row) {
            cell(mid + i, m + 2 + row + sink(0), arrowColor(0))
            cell(mid + i, n - m - 3 - row + sink(1), arrowColor(1))
            cell(m + 2 + row, mid + i + sink(2), arrowColor(2))
            cell(n - m - 3 - row, mid + i + sink(3), arrowColor(3))
        }
    }
}
