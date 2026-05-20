package com.lolet.omnilect.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.lolet.omnilect.data.model.MediaComposition
import com.lolet.omnilect.data.repository.CompositionRepository
import com.lolet.omnilect.playback.TimelineSyncManager
import com.lolet.omnilect.playback.VirtualTimelineMapper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * UI State for the Playback screen.
 */
sealed interface PlaybackUiState {
    object Loading : PlaybackUiState
    data class Success(val composition: MediaComposition, val player: ExoPlayer) : PlaybackUiState
    data class Error(val message: String) : PlaybackUiState
}

/**
 * ViewModel responsible for coordinating the media composition state and the ExoPlayer lifecycle.
 */
class PlaybackViewModel(
    private val repository: CompositionRepository,
    context: Context
) : ViewModel() {

    // Safely store applicationContext to avoid memory leaks
    private val appContext = context.applicationContext
    
    // Internal player instance
    private var exoPlayer: ExoPlayer? = null
    
    // Engine for elastic timeline synchronization
    private var syncManager: TimelineSyncManager? = null
    
    // Mapper for virtual vs physical timeline
    private var timelineMapper: VirtualTimelineMapper? = null

    // Backing property for UI state
    private val _uiState = MutableStateFlow<PlaybackUiState>(PlaybackUiState.Loading)
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()
    
    private val _virtualPosition = MutableStateFlow(0L)
    val virtualPosition: StateFlow<Long> = _virtualPosition.asStateFlow()
    
    private val _virtualDuration = MutableStateFlow(0L)
    val virtualDuration: StateFlow<Long> = _virtualDuration.asStateFlow()

    init {
        loadComposition()
    }

    /**
     * Triggers the repository to load the media composition JSON.
     */
    private fun loadComposition() {
        viewModelScope.launch {
            // STEP 8: Transition from local assets to network ingestion
            repository.downloadAndExtractPack("6a9653b7b307")
                .onSuccess { composition ->
                    initializePlayer(composition)
                }
                .onFailure { error ->
                    _uiState.value = PlaybackUiState.Error(error.message ?: "Failed to sync with translation server")
                }
        }
    }

    /**
     * Initializes the ExoPlayer and updates the UI state to Success.
     */
    private fun initializePlayer(composition: MediaComposition) {
        val player = ExoPlayer.Builder(appContext).build().apply {
            // Resolve the background track URI (Asset vs File)
            val backgroundPath = composition.baseBackgroundAudioTrack
            val uriString = if (backgroundPath.startsWith("/")) "file://$backgroundPath" else "asset:///$backgroundPath"
            
            setMediaItem(MediaItem.fromUri(uriString))
            prepare()
        }
        
        exoPlayer = player
        
        // Initialize the elastic timeline synchronization engine
        syncManager = TimelineSyncManager(appContext, player, composition)
        
        // Initialize timeline mapping
        val mapper = VirtualTimelineMapper(composition)
        timelineMapper = mapper
        _virtualDuration.value = mapper.getTotalVirtualDuration()
        
        startPositionPolling()
        
        _uiState.value = PlaybackUiState.Success(composition, player)
    }

    private fun startPositionPolling() {
        viewModelScope.launch {
            while (isActive) {
                exoPlayer?.let { player ->
                    timelineMapper?.let { mapper ->
                        _virtualPosition.value = mapper.getVirtualPosition(player.currentPosition)
                    }
                }
                delay(500) // Poll every half second for UI
            }
        }
    }

    /**
     * Maps a virtual UI seek position back to physical ExoPlayer time.
     */
    fun seekToVirtual(virtualPositionMs: Long) {
        timelineMapper?.let { mapper ->
            val physicalPos = mapper.getPhysicalPosition(virtualPositionMs)
            exoPlayer?.seekTo(physicalPos)
            syncManager?.resetSync()
        }
    }

    /**
     * Critical Memory Safety: Release the player when the ViewModel is cleared.
     */
    override fun onCleared() {
        super.onCleared()
        // Release the sync manager and all its resources
        syncManager?.release()
        syncManager = null

        // Release on main thread (ViewModel scope is main thread by default)
        exoPlayer?.release()
        exoPlayer = null
    }
}
