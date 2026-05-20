package com.lolet.omnilect.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Data model for the OmniLect media composition contract.
 * Represents the structured JSON output from the Python reference compiler.
 */
@Serializable
data class MediaComposition(
    @SerialName("target_mobile_specification") val targetMobileSpecification: String,
    @SerialName("source_fingerprint_hash") val sourceFingerprintHash: String,
    @SerialName("base_background_audio_track") val baseBackgroundAudioTrack: String,
    @SerialName("target_vocal_sample_rate_hz") val targetVocalSampleRateHz: Int,
    @SerialName("target_vocal_channel_layout") val targetVocalChannelLayout: String,
    @SerialName("composition_playlist") val compositionPlaylist: List<CompositionSegment>
)

@Serializable
data class CompositionSegment(
    @SerialName("segment_index") val segmentIndex: Int,
    @SerialName("is_gap_interval") val isGapInterval: Boolean,
    @SerialName("source_english_text") val sourceEnglishText: String,
    @SerialName("target_hindi_text") val targetHindiText: String,
    @SerialName("vocal_asset_local_path") val vocalAssetLocalPath: String,
    @SerialName("physical_media_bounds") val physicalMediaBounds: PhysicalMediaBounds,
    @SerialName("elastic_player_directives") val elasticPlayerDirectives: ElasticPlayerDirectives,
    @SerialName("parametric_vocal_audio_effects") val parametricVocalAudioEffects: ParametricVocalAudioEffects
)

@Serializable
data class PhysicalMediaBounds(
    @SerialName("start_ms") val startMs: Long,
    @SerialName("end_ms") val endMs: Long,
    @SerialName("duration_ms") val durationMs: Long
)

@Serializable
data class ElasticPlayerDirectives(
    @SerialName("timeline_action") val timelineAction: String,
    @SerialName("action_delta_ms") val actionDeltaMs: Long,
    @SerialName("cumulative_drift_offset_ms") val cumulativeDriftOffsetMs: Long
)

@Serializable
data class ParametricVocalAudioEffects(
    @SerialName("resample_frequency_hz") val resampleFrequencyHz: Int,
    @SerialName("channel_layout_target") val channelLayoutTarget: String,
    @SerialName("apply_dynamic_sidechain_ducking") val applyDynamicSidechainDucking: Boolean,
    @SerialName("ducking_attenuation_db") val duckingAttenuationDb: Double,
    @SerialName("envelope_attack_ms") val envelopeAttackMs: Int,
    @SerialName("envelope_release_ms") val envelopeReleaseMs: Int
)
