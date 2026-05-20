package com.lolet.omnilect

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lolet.omnilect.data.repository.CompositionRepository
import com.lolet.omnilect.ui.screen.PlaybackScreen
import com.lolet.omnilect.ui.theme.OmniLectTheme
import com.lolet.omnilect.ui.viewmodel.PlaybackViewModel

/**
 * Root entry point for the OmniLect application.
 * Orchestrates dependency injection and initial UI state.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Ensure a modern full-screen presentation beneath system status bars
        enableEdgeToEdge()

        // Manual Dependency Injection: Instantiate the repository with application context
        val repository = CompositionRepository(applicationContext)

        // Inline ViewModel Factory to safely inject the repository into the PlaybackViewModel
        val viewModelFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(PlaybackViewModel::class.java)) {
                    return PlaybackViewModel(repository, applicationContext) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class")
            }
        }

        setContent {
            OmniLectTheme {
                // Initialize the ViewModel using the custom factory
                val playbackViewModel: PlaybackViewModel = viewModel(factory = viewModelFactory)
                
                // Launch the main playback screen
                PlaybackScreen(viewModel = playbackViewModel)
            }
        }
    }
}
