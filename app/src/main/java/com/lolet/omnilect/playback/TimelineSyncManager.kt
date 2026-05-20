package com.lolet.omnilect.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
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
 * Implements an O(1) memory consumption paradigm by loading vocal chunks on-demand.
 */
class TimelineSyncManager(
    private val context: Context,
    private val videoPlayer: ExoPlayer,
    private val composition: MediaComposition
) {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var syncJob: Job? = null
    
    // Coroutine job for active volume ducking/fading
    private var duckingJob: Job? = null

    // Secondary player channel for localized vocal audio chunks
    private val vocalPlayer = ExoPlayer.Builder(context).build().apply {
        playWhenReady = true
    }

    private var lastTriggeredSegmentIndex = -1
    
    // Cached effects for the currently active vocal segment
    private var currentSegmentEffects: ParametricVocalAudioEffects? = null

    init {
        setupVocalPlayerListener()
        startSyncLoop()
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
                    // Once vocal audio finishes, restore main player playback speed
                    videoPlayer.setPlaybackSpeed(1.0f)
                    videoPlayer.play()
                }
            }
        })
    }

    /**
     * Smoothly fades the main video player volume over the specified duration.
     * Cancels any existing ducking job to prevent overlapping volume threads.
     */
    private fun fadeVideoVolume(target: Float, durationMs: Int) {
        duckingJob?.cancel()
        
        // If duration is effectively 0, apply immediately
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
                delay(16) // ~60fps refresh for smooth envelope
            }
            videoPlayer.volume = target
        }
    }

    /**
     * High-frequency monitoring loop (16ms / ~60fps) to sample player position.
     */
    private fun startSyncLoop() {
        syncJob = scope.launch {
            while (isActive) {
                val currentPos = videoPlayer.currentPosition
                syncTimeline(currentPos)
                delay(16)
            }
        }
    }

    /**
     * Logic to handle segment boundaries and elastic player directives.
     */
    private fun syncTimeline(position: Long) {
        val segments = composition.compositionPlaylist
        
        // Find if we are at the boundary of a segment
        for (index in segments.indices) {
            val segment = segments[index]
            val bounds = segment.physicalMediaBounds
            
            // Check if we reached the end boundary of a segment and haven't triggered it yet
            if (index != lastTriggeredSegmentIndex && position >= bounds.endMs && position < bounds.endMs + 100) {
                
                if (segment.elasticPlayerDirectives.timelineAction == "FREEZE_HOLD") {
                    lastTriggeredSegmentIndex = index
                    // Capture effects for the listener to use during ducking
                    currentSegmentEffects = segment.parametricVocalAudioEffects
                    handleFreezeHold(segment.vocalAssetLocalPath)
                }
            }
        }
    }

    /**
     * Executes the FREEZE_HOLD directive: pauses video and plays localized audio.
     */
    private fun handleFreezeHold(vocalPath: String) {
        // Dynamic playback adjustment: pause rendering stream
        videoPlayer.pause()

        // Prepare and play the secondary vocal channel
        // Support both relative asset paths and absolute local file paths
        val uriString = if (vocalPath.startsWith("/")) "file://$vocalPath" else "asset:///$vocalPath"
        val vocalMediaItem = MediaItem.fromUri(uriString)
        vocalPlayer.setMediaItem(vocalMediaItem)
        vocalPlayer.prepare()
        vocalPlayer.play()
    }

    /**
     * Clean up resources and unhook listeners.
     */
    fun release() {
        syncJob?.cancel()
        vocalPlayer.release()
        scope.cancel()
    }
}
