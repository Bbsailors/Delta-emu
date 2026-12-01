package net.perfectdreams.butterscotch.android

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.annotation.RawRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Video from res/raw, with its sound. By default it loops and fills the whole area: when the aspect ratios
 * differ it is cropped like ContentScale.Crop but anchored to the bottom center, so what stands at the bottom
 * of the video stays on screen. With [crop] false it is fitted inside the area instead (centered, like
 * ContentScale.Fit), and with [loop] false it plays once and then calls [onCompletion] (also called when it
 * can't be played at all). [paused] holds it on the current frame. Pauses while the activity is in the
 * background and frees the player when it leaves the composition.
 */
@Composable
fun MenuBackgroundVideo(
    @RawRes video: Int,
    modifier: Modifier = Modifier,
    loop: Boolean = true,
    crop: Boolean = true,
    paused: Boolean = false,
    onCompletion: (() -> Unit)? = null,
) {
    val holder = remember { PlayerHolder(loop) }
    holder.onCompletion = onCompletion
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(paused) { holder.setHeld(paused) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> holder.resume()
                Lifecycle.Event.ON_PAUSE -> holder.pause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            holder.release()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            TextureView(context).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        holder.start(context, video, Surface(texture)) { videoW, videoH -> fitVideo(this@apply, videoW, videoH, crop) }
                    }

                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                        holder.videoSize?.let { (w, h) -> fitVideo(this@apply, w, h, crop) }
                    }

                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                        holder.release()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
                }
            }
        },
    )
}

/**
 * Keeps the video's aspect ratio in the view: [crop] scales it up until it covers the view, anchored to the
 * bottom center; otherwise it is scaled to fit inside the view, centered.
 */
private fun fitVideo(view: TextureView, videoW: Int, videoH: Int, crop: Boolean) {
    val viewW = view.width.toFloat()
    val viewH = view.height.toFloat()
    if (viewW <= 0f || viewH <= 0f || videoW <= 0 || videoH <= 0) return
    // TextureView stretches the video to the view first; undo that and apply a uniform scale
    val scale = if (crop) maxOf(viewW / videoW, viewH / videoH) else minOf(viewW / videoW, viewH / videoH)
    val sx = videoW * scale / viewW
    val sy = videoH * scale / viewH
    view.setTransform(Matrix().apply { setScale(sx, sy, viewW / 2f, if (crop) viewH else viewH / 2f) })
}

private class PlayerHolder(private val loop: Boolean) {
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var resumed = true
    private var held = false
    private var completed = false
    var onCompletion: (() -> Unit)? = null
    var videoSize: Pair<Int, Int>? = null
        private set

    fun start(context: android.content.Context, @RawRes video: Int, surface: Surface, onSize: (Int, Int) -> Unit) {
        release()
        this.surface = surface
        player = runCatching {
            MediaPlayer.create(context, video)?.apply {
                setSurface(surface)
                isLooping = loop
                setOnVideoSizeChangedListener { _, w, h ->
                    videoSize = w to h
                    onSize(w, h)
                }
                setOnCompletionListener { if (!loop) finish() }
                if (resumed && !held) start()
            }
        }.onFailure { Log.w(TAG, "Couldn't play the video", it) }.getOrNull()
        if (player == null) finish()
    }

    private fun finish() {
        if (completed) return
        completed = true
        onCompletion?.invoke()
    }

    private fun sync() {
        val p = player ?: return
        if (completed) return
        if (resumed && !held) {
            if (!p.isPlaying) p.start()
        } else if (p.isPlaying) {
            p.pause()
        }
    }

    fun resume() {
        resumed = true
        sync()
    }

    fun pause() {
        resumed = false
        sync()
    }

    fun setHeld(value: Boolean) {
        held = value
        sync()
    }

    fun release() {
        player?.release()
        player = null
        surface?.release()
        surface = null
    }

    companion object {
        private const val TAG = "MenuBackgroundVideo"
    }
}
