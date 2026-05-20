package com.lolet.omnilect.playback

import com.lolet.omnilect.data.model.MediaComposition

/**
 * Handles the mapping between Physical Player Time (ExoPlayer's head)
 * and Virtual Student Time (incorporating cumulative freeze-frame drift).
 *
 * Formula: T_virtual = T_physical + cumulative_drift_offset_ms
 */
class VirtualTimelineMapper(private val composition: MediaComposition) {

    /**
     * Converts a physical player position to the virtual timeline position.
     */
    fun getVirtualPosition(physicalPositionMs: Long): Long {
        val segment = composition.compositionPlaylist.find {
            physicalPositionMs >= it.physicalMediaBounds.startMs && 
            physicalPositionMs <= it.physicalMediaBounds.endMs
        } ?: return physicalPositionMs

        return physicalPositionMs + segment.elasticPlayerDirectives.cumulativeDriftOffsetMs
    }

    /**
     * Converts a virtual timeline position (from UI) back to a physical player position.
     */
    fun getPhysicalPosition(virtualPositionMs: Long): Long {
        // Find the segment where this virtual time lands
        // We look for the segment whose [virtualStart, virtualEnd] contains virtualPositionMs
        val segment = composition.compositionPlaylist.find {
            val virtualStart = it.physicalMediaBounds.startMs + it.elasticPlayerDirectives.cumulativeDriftOffsetMs
            val virtualEnd = it.physicalMediaBounds.endMs + it.elasticPlayerDirectives.cumulativeDriftOffsetMs + it.elasticPlayerDirectives.actionDeltaMs
            virtualPositionMs >= virtualStart && virtualPositionMs <= virtualEnd
        } ?: return virtualPositionMs

        // If we land in a freeze-frame expansion (actionDeltaMs), we clamp to the end of the physical segment
        val physicalBase = virtualPositionMs - segment.elasticPlayerDirectives.cumulativeDriftOffsetMs
        return physicalBase.coerceAtMost(segment.physicalMediaBounds.endMs)
    }

    /**
     * Calculates the total virtual duration of the lecture.
     */
    fun getTotalVirtualDuration(): Long {
        val lastSegment = composition.compositionPlaylist.lastOrNull() ?: return 0
        return lastSegment.physicalMediaBounds.endMs + 
               lastSegment.elasticPlayerDirectives.cumulativeDriftOffsetMs + 
               lastSegment.elasticPlayerDirectives.actionDeltaMs
    }
}
