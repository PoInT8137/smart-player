package app.tvplayer.player

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.FileNotFoundException
import java.net.SocketTimeoutException

@OptIn(UnstableApi::class)
class PlaybackRecoveryTest {

    @Test fun recoverableErrorCodes() {
        assertTrue(PlaybackRecovery.isRecoverable(PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
        assertTrue(PlaybackRecovery.isRecoverable(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertTrue(PlaybackRecovery.isRecoverable(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE))
        assertTrue(PlaybackRecovery.isRecoverable(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED))
        assertTrue(PlaybackRecovery.isRecoverable(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertFalse(PlaybackRecovery.isRecoverable(PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED))
        assertFalse(PlaybackRecovery.isRecoverable(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
    }

    @Test fun clampSeekTargetLeavesMarginBeforeEnd() {
        assertEquals(0L, PlaybackRecovery.clampSeekTarget(-5_000L, 120_000L))
        assertEquals(118_000L, PlaybackRecovery.clampSeekTarget(120_000L, 120_000L))
        assertEquals(50_000L, PlaybackRecovery.clampSeekTarget(50_000L, 120_000L))
        assertEquals(50_000L, PlaybackRecovery.clampSeekTarget(50_000L, 0L))
    }

    @Test fun outOfRangeRecoveryStepsBack() {
        val pos = PlaybackRecovery.recoveryPositionMs(
            errorCode = PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            lastSeekTargetMs = 95_000L,
            currentPositionMs = 10_000L,
            durationMs = 100_000L,
        )
        assertEquals(85_000L, pos)
    }

    @Test fun normalRecoveryKeepsSeekTarget() {
        val pos = PlaybackRecovery.recoveryPositionMs(
            errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            lastSeekTargetMs = 45_000L,
            currentPositionMs = 10_000L,
            durationMs = 100_000L,
        )
        assertEquals(45_000L, pos)
    }

    @Test fun torrentPolicyRetriesTransientErrorsAndStopsOnFatal() {
        assertFalse(TorrentLoadErrorHandlingPolicy.isFatal(EOFException()))
        assertFalse(TorrentLoadErrorHandlingPolicy.isFatal(SocketTimeoutException()))
        assertTrue(TorrentLoadErrorHandlingPolicy.isFatal(FileNotFoundException()))

        assertFalse(TorrentLoadErrorHandlingPolicy.isFatalHttpCode(503))
        assertFalse(TorrentLoadErrorHandlingPolicy.isFatalHttpCode(500))
        assertFalse(TorrentLoadErrorHandlingPolicy.isFatalHttpCode(416))
        assertTrue(TorrentLoadErrorHandlingPolicy.isFatalHttpCode(401))
        assertTrue(TorrentLoadErrorHandlingPolicy.isFatalHttpCode(403))

        assertEquals(1_000L, TorrentLoadErrorHandlingPolicy.retryDelayMs(1))
        assertEquals(3_000L, TorrentLoadErrorHandlingPolicy.retryDelayMs(3))
        assertEquals(5_000L, TorrentLoadErrorHandlingPolicy.retryDelayMs(8))
    }
}
