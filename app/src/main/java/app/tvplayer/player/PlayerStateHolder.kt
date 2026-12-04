package app.tvplayer.player

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer

/** Снимок состояния ExoPlayer в виде Compose-состояния. */
class PlayerStateHolder(val player: ExoPlayer) : Player.Listener {

    var isPlaying by mutableStateOf(false)
        private set
    /** Намерение играть (true и во время буферизации) — по нему рисуем кнопку пауза/плей. */
    var playWhenReady by mutableStateOf(false)
        private set
    var playbackState by mutableIntStateOf(Player.STATE_IDLE)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var bufferedMs by mutableLongStateOf(0L)
        private set
    var tracks by mutableStateOf(Tracks.EMPTY)
        private set
    var title by mutableStateOf<String?>(null)
        private set
    var itemIndex by mutableIntStateOf(0)
        private set
    var itemTitles by mutableStateOf<List<String>>(emptyList())
        private set
    var currentUri by mutableStateOf<String?>(null)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var error by mutableStateOf<PlaybackException?>(null)
        private set
    /** Идёт автоматическое переподключение после сбоя (например, при перемотке торрента). */
    var isRecovering by mutableStateOf(false)
        private set

    /** Частота кадров видео (измеренная или из контейнера). */
    var videoFps by mutableStateOf<Float?>(null)

    /** Сообщение от активити для всплывающей подсказки (id — чтобы повторы тоже показывались). */
    var notice by mutableStateOf<Notice?>(null)
        private set
    private var noticeId = 0

    private val handler = Handler(Looper.getMainLooper())
    private var recoveryAttempts = 0
    private var lastSeekTargetMs: Long? = null
    private var lastResumePositionMs: Long = 0L
    private var pendingRecovery: Runnable? = null

    fun postNotice(text: String) {
        notice = Notice(++noticeId, text)
    }

    val itemCount: Int get() = itemTitles.size.coerceAtLeast(1)
    val isBuffering: Boolean get() = playbackState == Player.STATE_BUFFERING || isRecovering
    val hasNext: Boolean get() = itemIndex < itemCount - 1
    val hasPrevious: Boolean get() = itemIndex > 0
    val nextTitle: String? get() = itemTitles.getOrNull(itemIndex + 1)
    val remainingMs: Long get() = if (durationMs > 0) ((durationMs - positionMs) / speed).toLong() else 0L

    init {
        player.addListener(this)
        sync()
    }

    fun updateProgress() {
        positionMs = player.currentPosition
        durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        bufferedMs = player.bufferedPosition
    }

    /** Перемотка с запоминанием целевой позиции для восстановления при сбое. */
    fun seekTo(targetMs: Long) {
        cancelRecovery()
        val clamped = PlaybackRecovery.clampSeekTarget(targetMs, durationMs)
        lastSeekTargetMs = clamped
        lastResumePositionMs = clamped
        error = null
        if (player.playbackState == Player.STATE_IDLE) {
            player.seekTo(player.currentMediaItemIndex, clamped)
            player.prepare()
        } else {
            player.seekTo(clamped)
        }
    }

    /** Повторная попытка с экрана ошибки — возвращаемся ровно на нужную позицию. */
    fun retry() {
        cancelRecovery()
        error = null
        recoveryAttempts = 0
        player.seekTo(player.currentMediaItemIndex, lastResumePositionMs)
        player.prepare()
        player.play()
    }

    fun clearError() {
        cancelRecovery()
        error = null
    }

    override fun onEvents(player: Player, events: Player.Events) = sync()

    override fun onPlayerError(error: PlaybackException) {
        val resumePos = PlaybackRecovery.recoveryPositionMs(
            errorCode = error.errorCode,
            lastSeekTargetMs = lastSeekTargetMs,
            currentPositionMs = player.currentPosition,
            durationMs = durationMs,
        )
        lastResumePositionMs = resumePos

        if (PlaybackRecovery.isRecoverable(error.errorCode) && recoveryAttempts < PlaybackRecovery.MAX_AUTO_ATTEMPTS) {
            recoveryAttempts++
            val shouldPlay = playWhenReady
            val delayMs = PlaybackRecovery.retryDelayMs(recoveryAttempts)
            cancelRecovery()
            isRecovering = true
            this.error = null
            if (recoveryAttempts >= 2) postNotice("Переподключение…")

            val task = Runnable {
                pendingRecovery = null
                player.seekTo(player.currentMediaItemIndex, resumePos)
                player.prepare()
                player.playWhenReady = shouldPlay
            }
            pendingRecovery = task
            handler.postDelayed(task, delayMs)
            return
        }

        cancelRecovery()
        this.error = error
    }

    private fun sync() {
        isPlaying = player.isPlaying
        playWhenReady = player.playWhenReady
        playbackState = player.playbackState
        if (playbackState == Player.STATE_READY) {
            isRecovering = false
            recoveryAttempts = 0
            lastSeekTargetMs = null
        }
        tracks = player.currentTracks
        title = player.mediaMetadata.title?.toString()
        val newIndex = player.currentMediaItemIndex
        if (newIndex != itemIndex) {
            lastSeekTargetMs = null
            recoveryAttempts = 0
        }
        itemIndex = newIndex
        currentUri = player.currentMediaItem?.localConfiguration?.uri?.toString()
        val titles = List(player.mediaItemCount) { i ->
            player.getMediaItemAt(i).mediaMetadata.title?.toString() ?: "Файл ${i + 1}"
        }
        if (titles != itemTitles) itemTitles = titles
        speed = player.playbackParameters.speed
        updateProgress()
    }

    private fun cancelRecovery() {
        pendingRecovery?.let { handler.removeCallbacks(it) }
        pendingRecovery = null
        isRecovering = false
    }

    fun release() {
        cancelRecovery()
        player.removeListener(this)
    }
}

data class Notice(val id: Int, val text: String)
