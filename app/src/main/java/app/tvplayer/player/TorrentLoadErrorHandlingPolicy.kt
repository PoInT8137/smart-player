package app.tvplayer.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.Loader
import java.io.FileNotFoundException

/**
 * Политика повторов для TorrServer и нестабильных HTTP-потоков.
 *
 * При перемотке торрента TorrServer переключает приоритеты кусков и часто
 * на несколько секунд сбрасывает соединение (EOF/SocketException) или отвечает
 * временной HTTP-ошибкой. Стандартная политика ExoPlayer делает всего 3 попытки
 * (6 с) и падает с экраном ошибки — здесь ждём терпеливее.
 */
@OptIn(UnstableApi::class)
class TorrentLoadErrorHandlingPolicy(
    private val maxRetries: Int = MAX_RETRIES,
) : DefaultLoadErrorHandlingPolicy(maxRetries) {

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = maxRetries

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val exception = loadErrorInfo.exception
        if (isFatal(exception)) return C.TIME_UNSET
        if (loadErrorInfo.errorCount > maxRetries) return C.TIME_UNSET
        return retryDelayMs(loadErrorInfo.errorCount)
    }

    companion object {
        const val MAX_RETRIES = 10
        private const val MAX_RETRY_DELAY_MS = 5_000L

        /** Ошибки, которые бессмысленно повторять. */
        internal fun isFatal(exception: Throwable): Boolean = when (exception) {
            is HttpDataSource.CleartextNotPermittedException -> true
            is Loader.UnexpectedLoaderException -> true
            is FileNotFoundException -> true
            is HttpDataSource.InvalidResponseCodeException -> isFatalHttpCode(exception.responseCode)
            else -> false
        }

        internal fun isFatalHttpCode(responseCode: Int): Boolean = responseCode == 401 || responseCode == 403

        /** Плавный рост паузы: 1 с, 2 с, 3 с, 4 с, далее по 5 с. */
        internal fun retryDelayMs(errorCount: Int): Long =
            (errorCount.coerceAtLeast(1) * 1_000L).coerceAtMost(MAX_RETRY_DELAY_MS)
    }
}
