package com.lolet.omnilect.playback

import android.content.Context
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import com.lolet.omnilect.data.model.CompositionSegment
import com.lolet.omnilect.data.model.MediaComposition
import com.lolet.omnilect.data.model.ParametricVocalAudioEffects
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.pow

/**
 * Manages the synchronization between the video player and AI-dubbed vocal chunks.
 * 
 * Optimized via Blueprint A: Event-Driven Reactive Sync Architecture.
 * This refactor eliminates high-frequency polling in favor of ExoPlayer's native
 * background thread scheduling mechanism (PlayerMessage).
 */
class TimelineSyncManager(
    private val context: Context,
    private val videoPlayer: ExoPlayer,
    private val composition: MediaComposition
) {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    
    // Coroutine job for active volume ducking/fading
    private var duckingJob: Job? = null

    // Track scheduled messages to cancel them on seek or release
    private val scheduledMessages = mutableListOf<PlayerMessage>()

    // Secondary player channel for localized vocal audio chunks
    private val vocalPlayer = ExoPlayer.Builder(context).build().apply {
        playWhenReady = true
    }

    private var lastTriggeredSegmentIndex = -1
    
    // Cached effects for the currently active vocal segment
    private var currentSegmentEffects: ParametricVocalAudioEffects? = null

    init {
        setupVocalPlayerListener()
        scheduleTimelineMessages()
    }

    private fun setupVocalPlayerListener() {
        vocalPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    // Vocal started: Apply ducking if configured
                    currentSegmentEffects?.let { effects ->
                        if (effects.applyDynamicSidechainDucking) {
                            // Convert dB to Linear: volume = 10^(db / 20)
                            val targetLinear = 10.0.pow(effects.duckingAttenuationDb / 20.0).toFloat()
                            fadeVideoVolume(targetLinear, effects.envelopeAttackMs)
                        }
                    }
                } else {
                    // Vocal stopped/finished: Restore volume
                    currentSegmentEffects?.let { effects ->
                        fadeVideoVolume(1.0f, effects.envelopeReleaseMs)
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    // Once vocal audio finishes, restore main player playback speed and resume
                    videoPlayer.setPlaybackSpeed(1.0f)
                    videoPlayer.play()
                }
            }
        })
    }

    /**
     * Schedules PlayerMessages for all timeline events based on the composition.
     * Replaces the high-frequency polling loop with native background callbacks.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    private fun scheduleTimelineMessages() {
        cancelAllMessages()
        val segments = composition.compositionPlaylist
        val currentPos = videoPlayer.currentPosition

        segments.forEachIndexed { index, segment ->
            val action = segment.elasticPlayerDirectives.timelineAction
            
            // NORMAL_SYNC/PAD_EMPTY triggers at the start boundary
            // FREEZE_HOLD triggers at the end boundary
            val triggerTime = if (action == "FREEZE_HOLD") {
                segment.physicalMediaBounds.endMs
            } else {
                segment.physicalMediaBounds.startMs
            }

            // Only schedule messages for future events relative to current head
            if (triggerTime >= currentPos) {
                val message = videoPlayer.createMessage { _, _ ->
                    handleTimelineEvent(index, segment)
                }
                message.setPosition(triggerTime)
                message.setLooper(Looper.getMainLooper())
                message.setDeleteAfterDelivery(true)
                message.send()
                scheduledMessages.add(message)
            }
        }
    }

    /**
     * Reactively handles timeline events triggered by PlayerMessages.
     */
    private fun handleTimelineEvent(index: Int, segment: CompositionSegment) {
        lastTriggeredSegmentIndex = index
        currentSegmentEffects = segment.parametricVocalAudioEffects
        
        when (segment.elasticPlayerDirectives.timelineAction) {
            "FREEZE_HOLD" -> handleFreezeHold(segment.vocalAssetLocalPath)
            "NORMAL_SYNC", "PAD_EMPTY" -> playParallelVocal(segment.vocalAssetLocalPath)
        }
    }

    /**
     * Cancels all pending PlayerMessages to prevent stale execution.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    private fun cancelAllMessages() {
        scheduledMessages.forEach { it.cancel() }
        scheduledMessages.clear()
    }

    /**
     * Resets the sync state and reschedules messages, typically after a user-initiated seek.
     */
    fun resetSync() {
        lastTriggeredSegmentIndex = -1
        vocalPlayer.stop()
        videoPlayer.setPlaybackSpeed(1.0f)
        fadeVideoVolume(1.0f, 0)
        
        // Re-establish the event-driven schedule from the new position
        scheduleTimelineMessages()
    }

    /**
     * Smoothly fades the main video player volume over the specified duration.
     * Cancels any existing ducking job to prevent overlapping volume threads.
     */
    private fun fadeVideoVolume(target: Float, durationMs: Int) {
        duckingJob?.cancel()
        
        if (durationMs <= 0) {
            videoPlayer.volume = target
            return
        }

        duckingJob = scope.launch {
            val startVolume = videoPlayer.volume
            val startTime = System.currentTimeMillis()
            
            while (isActive) {
                val elapsed = System.currentTimeMillis() - startTime
                if (elapsed >= durationMs) break
                
                val progress = elapsed.toFloat() / durationMs
                videoPlayer.volume = startVolume + (target - startVolume) * progress
                delay(16) // Smooth envelope update
            }
            videoPlayer.volume = target
        }
    }

    /**
     * Plays vocal audio in parallel with the video without pausing it.
     */
    private fun playParallelVocal(vocalPath: String) {
        val uriString = if (vocalPath.startsWith("/")) "file://$vocalPath" else "asset:///$vocalPath"
        vocalPlayer.setMediaItem(MediaItem.fromUri(uriString))
        vocalPlayer.prepare()
        vocalPlayer.play()
    }

    /**
     * Executes the FREEZE_HOLD directive: pauses video and plays localized audio.
     */
    private fun handleFreezeHold(vocalPath: String) {
        videoPlayer.pause()
        val uriString = if (vocalPath.startsWith("/")) "file://$vocalPath" else "asset:///$vocalPath"
        val vocalMediaItem = MediaItem.fromUri(uriString)
        vocalPlayer.setMediaItem(vocalMediaItem)
        vocalPlayer.prepare()
        vocalPlayer.play()
    }

    /**
     * Clean up resources, cancel messages, and unhook listeners.
     */
    fun release() {
        cancelAllMessages()
        vocalPlayer.release()
        scope.cancel()
    }
}
