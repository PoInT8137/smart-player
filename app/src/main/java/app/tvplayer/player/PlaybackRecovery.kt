package app.tvplayer.player

import androidx.media3.common.PlaybackException

/**
 * Логика автоматического восстановления при ошибках перемотки и стриминга (TorrServer).
 *
 * При резкой перемотке торрента сервер может оборвать поток посередине кластера MKV
 * (ParserException), вернуть HTTP 416 у самого конца файла или аппаратный декодер
 * приставки может споткнуться при сбросе буфера. Повторный prepare с той же (или чуть
 * более ранней) позиции обычно сразу восстанавливает просмотр без экрана ошибки.
 */
object PlaybackRecovery {

    const val MAX_AUTO_ATTEMPTS = 3
    private const val END_MARGIN_MS = 2_000L
    private const val OUT_OF_RANGE_BACKOFF_MS = 10_000L

    fun isRecoverable(errorCode: Int): Boolean = when (errorCode) {
        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        -> true
        else -> false
    }

    /** Пауза перед очередной попыткой: 1 с → 2 с → 3 с. */
    fun retryDelayMs(attempt: Int): Long = attempt.coerceAtLeast(1) * 1_000L

    /** Ограничивает целевую позицию перемотки, чтобы не запрашивать байты за концом файла (HTTP 416). */
    fun clampSeekTarget(targetMs: Long, durationMs: Long): Long = when {
        durationMs > END_MARGIN_MS -> targetMs.coerceIn(0L, durationMs - END_MARGIN_MS)
        durationMs > 0L -> targetMs.coerceIn(0L, durationMs)
        else -> targetMs.coerceAtLeast(0L)
    }

    /** Позиция, с которой восстанавливаем воспроизведение после ошибки. */
    fun recoveryPositionMs(
        errorCode: Int,
        lastSeekTargetMs: Long?,
        currentPositionMs: Long,
        durationMs: Long,
    ): Long {
        val base = (lastSeekTargetMs ?: currentPositionMs).coerceAtLeast(0L)
        if (errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE) {
            return (base - OUT_OF_RANGE_BACKOFF_MS).coerceAtLeast(0L)
        }
        return clampSeekTarget(base, durationMs)
    }
}
