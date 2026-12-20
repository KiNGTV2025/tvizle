package com.umitm0d.tvizle

import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException

   
                                       
                                                                                          
                                                                                                  
   
internal class AdaptivePlaybackEngine {
    enum class NetworkGrade { UNKNOWN, WEAK, FAIR, GOOD }

    data class Snapshot(
        val grade: NetworkGrade,
        val estimatedBitrateBps: Long,
        val startupMs: Long,
        val bufferingMs: Long,
        val bufferEvents: Int,
        val retryCount: Int
    )

    private var sessionStartedAt = 0L
    private var firstReadyAt = 0L
    private var bufferingStartedAt = 0L
    private var totalBufferingMs = 0L
    private var bufferEvents = 0
    private var estimatedBps = 0L
    private var retryCount = 0
    private var lastStallRecoveryAt = 0L
    private var recoveredThisStall = false
    private var lastGrade = NetworkGrade.UNKNOWN

    @Synchronized fun beginSession() {
        sessionStartedAt = SystemClock.elapsedRealtime()
        firstReadyAt = 0L
        bufferingStartedAt = 0L
        totalBufferingMs = 0L
        bufferEvents = 0
        retryCount = 0
        estimatedBps = 0L
        lastGrade = NetworkGrade.UNKNOWN
        recoveredThisStall = false
        lastStallRecoveryAt = 0L
    }

    @Synchronized fun onPlaybackState(state: Int) {
        val now = SystemClock.elapsedRealtime()
        if (state == Player.STATE_BUFFERING) {
            if (bufferingStartedAt == 0L) {
                bufferingStartedAt = now
                bufferEvents++
                recoveredThisStall = false
            }
        } else if (bufferingStartedAt != 0L) {
            totalBufferingMs += (now - bufferingStartedAt).coerceAtLeast(0L)
            bufferingStartedAt = 0L
            recoveredThisStall = false
        }
        if (state == Player.STATE_READY) {
            if (firstReadyAt == 0L) firstReadyAt = now
            retryCount = 0
        }
    }

    @Synchronized fun onBandwidth(totalLoadTimeMs: Int, bytesLoaded: Long, bitrateEstimate: Long) {
        val sample = if (totalLoadTimeMs > 0 && bytesLoaded > 0L)
            (bytesLoaded.toDouble() * 8_000.0 / totalLoadTimeMs).toLong().coerceAtLeast(1L)
        else bitrateEstimate.coerceAtLeast(0L)
        if (sample <= 0L) return
        estimatedBps = if (estimatedBps <= 0L) sample else ((estimatedBps * 0.65) + (sample * 0.35)).toLong()
        lastGrade = when {
            estimatedBps < 1_800_000L -> NetworkGrade.WEAK
            estimatedBps < 5_000_000L -> NetworkGrade.FAIR
            else -> NetworkGrade.GOOD
        }
    }

                                                                                           
    @Synchronized fun shouldRecoverStall(isBuffering: Boolean, hasRenderedFrame: Boolean, isLive: Boolean): Boolean {
        if (!isBuffering || !hasRenderedFrame || bufferingStartedAt == 0L || recoveredThisStall) return false
        val now = SystemClock.elapsedRealtime()
        if (now - bufferingStartedAt < (if (isLive) 10_000L else 20_000L) || now - lastStallRecoveryAt < 30_000L) return false
        recoveredThisStall = true
        lastStallRecoveryAt = now
        retryCount++
        return true
    }

    @Synchronized fun retryDelayMs(httpCode: Int, errorCode: Int): Long {
        retryCount++
                                                                                                              
        if (httpCode in setOf(401, 403, 410)) return 0L
        val base = when {
            httpCode == 429 -> 3_000L
            httpCode in 500..599 -> 1_500L
            errorCode == PlaybackException.ERROR_CODE_TIMEOUT ||
                errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> 1_200L
            else -> 800L
        }
        return (base * (1L shl (retryCount - 1).coerceIn(0, 2))).coerceAtMost(5_000L)
    }

    @Synchronized fun snapshot(): Snapshot {
        val now = SystemClock.elapsedRealtime()
        val buffering = totalBufferingMs + if (bufferingStartedAt != 0L) (now - bufferingStartedAt).coerceAtLeast(0L) else 0L
        val startup = if (firstReadyAt > 0L && sessionStartedAt > 0L) firstReadyAt - sessionStartedAt else -1L
        return Snapshot(lastGrade, estimatedBps, startup, buffering, bufferEvents, retryCount)
    }
}
