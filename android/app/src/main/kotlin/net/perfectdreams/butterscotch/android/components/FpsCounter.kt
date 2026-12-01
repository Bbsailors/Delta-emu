package net.perfectdreams.butterscotch.android.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.StateFlow
import net.perfectdreams.butterscotch.android.ButterscotchDroidRunner
import kotlin.math.abs
import kotlin.math.max

private val FPS_OK = Color(0xFF6CF08A)
private val FPS_SLOW = Color(0xFFFFC24A)
private val FPS_FAST = Color(0xFFFF5C5C)

/**
 * Small badge with the game's measured frame rate and the rate it asks for (room_speed x game speed).
 * Green when they match, yellow when the game runs slower, red when it runs faster than it should
 * (a frame limiter that isn't working).
 */
@Composable
fun FpsCounter(samples: StateFlow<ButterscotchDroidRunner.FpsSample>, modifier: Modifier = Modifier) {
    val sample by samples.collectAsState()
    val target = sample.target
    val tolerance = max(1.5f, target * 0.05f)
    val color = when {
        target <= 0f || sample.fps <= 0f -> Color.White
        sample.fps > target + tolerance -> FPS_FAST
        sample.fps < target - tolerance -> FPS_SLOW
        else -> FPS_OK
    }
    val targetText = if (target <= 0f) "-" else if (abs(target - Math.round(target)) < 0.05f) Math.round(target).toString() else "%.1f".format(target)

    Row(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (sample.fps <= 0f) "-- FPS" else "%.1f FPS".format(sample.fps),
            color = color,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
        )
        Text(
            text = "  / $targetText",
            color = Color.White.copy(alpha = 0.7f),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
        )
    }
}
