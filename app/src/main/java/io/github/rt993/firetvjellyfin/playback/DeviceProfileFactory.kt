package io.github.rt993.firetvjellyfin.playback

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import org.jellyfin.sdk.model.api.CodecProfile
import org.jellyfin.sdk.model.api.CodecType
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.DirectPlayProfile
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.EncodingContext
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.ProfileCondition
import org.jellyfin.sdk.model.api.ProfileConditionType
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.api.SubtitleProfile
import org.jellyfin.sdk.model.api.TranscodingProfile

/**
 * The largest HEVC frame this device's hardware decoder reports it can handle: 4K on TVs with a
 * 4K-capable decoder, 1080p on the Fire TV Stick. Asked of the system once, rather than hard-coded,
 * so a 4K TV direct-plays 4K HEVC instead of transcoding it down.
 */
private val hevcMaxSize: Pair<Int, Int> by lazy {
    val decodes4k = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
        !info.isEncoder && info.supportedTypes.any { it.equals("video/hevc", ignoreCase = true) } &&
            runCatching { info.getCapabilitiesForType("video/hevc").videoCapabilities.isSizeSupported(3840, 2160) }
                .getOrDefault(false)
    }
    if (decodes4k) 3840 to 2160 else 1920 to 1080
}

/**
 * Whether this device's HEVC decoder handles 10-bit (Main 10) streams. 4K discs are usually 10-bit,
 * so a device without this would transcode every one of them even if the resolution is fine.
 */
private val hevcMain10Supported: Boolean by lazy {
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
        !info.isEncoder && info.supportedTypes.any { it.equals("video/hevc", ignoreCase = true) } &&
            runCatching {
                info.getCapabilitiesForType("video/hevc").profileLevels
                    .any { it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 }
            }.getOrDefault(false)
    }
}

/**
 * Describes what this app/device can play, so the Jellyfin server can tell us in one round trip
 * (see [io.github.rt993.firetvjellyfin.data.JellyfinRepository.getPlaybackInfo]) whether an item
 * can be direct-played or must be transcoded. This is the single place that encodes the device's
 * playback capabilities - see [PlaybackDecisionMaker] for how the server's answer is then acted on.
 *
 * The codec lists below are a reasonable baseline for Fire TV Stick hardware decoders (H.264 and
 * HEVC main/main10 up to 1080p-4K depending on the specific stick generation, AAC/AC3/EAC3 audio
 * passthrough or decode). Tune these against the actual target device's supported formats -
 * MediaCodecList/CodecCapabilities can be queried at runtime for a more precise profile than this
 * static one.
 */
fun buildDeviceProfile(): DeviceProfile = DeviceProfile(
    name = "TreeHouse",
    maxStreamingBitrate = 120_000_000,
    maxStaticBitrate = 100_000_000,
    musicStreamingTranscodingBitrate = 384_000,
    directPlayProfiles = listOf(
        DirectPlayProfile(
            container = "mp4,m4v",
            videoCodec = "h264,hevc",
            audioCodec = "aac,ac3,eac3,mp3,flac",
            type = DlnaProfileType.VIDEO,
        ),
        DirectPlayProfile(
            container = "mkv",
            videoCodec = "h264,hevc,vp9",
            audioCodec = "aac,ac3,eac3,mp3,flac,opus",
            type = DlnaProfileType.VIDEO,
        ),
        DirectPlayProfile(
            container = "webm",
            videoCodec = "vp8,vp9",
            audioCodec = "vorbis,opus",
            type = DlnaProfileType.VIDEO,
        ),
    ),
    transcodingProfiles = listOf(
        TranscodingProfile(
            container = "ts",
            type = DlnaProfileType.VIDEO,
            videoCodec = "h264",
            audioCodec = "aac",
            protocol = MediaStreamProtocol.HLS,
            context = EncodingContext.STREAMING,
            minSegments = 1,
            breakOnNonKeyFrames = true,
            conditions = emptyList(),
        ),
    ),
    containerProfiles = emptyList(),
    codecProfiles = listOf(
        // Caps the H.264 target this device will accept - both for deciding whether a source
        // needs transcoding at all, AND (this is the part that was missing) for constraining the
        // actual transcode output when one happens: Jellyfin builds its ffmpeg scale filter from
        // these same conditions for whatever codec it's encoding to. Without the width/height
        // caps, a level-5.1 condition alone doesn't stop a 4K source from being "transcoded" at
        // its native 3840x1610 - level 5.1 permits resolutions far above 1080p at 24fps, which is
        // exactly what a real transcode logged: full source resolution, just re-encoded, handing
        // the device's decoder just as much work as before instead of the lighter 1080p stream
        // this profile is supposed to guarantee.
        CodecProfile(
            type = CodecType.VIDEO,
            codec = "h264",
            conditions = listOf(
                ProfileCondition(
                    condition = ProfileConditionType.LESS_THAN_EQUAL,
                    property = ProfileConditionValue.VIDEO_LEVEL,
                    value = "51",
                    isRequired = false,
                ),
                ProfileCondition(
                    condition = ProfileConditionType.LESS_THAN_EQUAL,
                    property = ProfileConditionValue.WIDTH,
                    value = "1920",
                    isRequired = false,
                ),
                ProfileCondition(
                    condition = ProfileConditionType.LESS_THAN_EQUAL,
                    property = ProfileConditionValue.HEIGHT,
                    value = "1080",
                    isRequired = false,
                ),
            ),
            applyConditions = emptyList(),
        ),
        // Same width/height reasoning as the h264 profile above, but this is the one that
        // actually matters most: this device's real decoder is OMX.MTK.VIDEO.DECODER.HEVC, and a
        // logged ExoPlayer DecoderInitializationException (IllegalArgumentException at
        // MediaCodec.native_configure) confirmed it flatly can't init for a 3840x2160 HEVC stream
        // - MediaCodec's own capability check already flagged it NO_EXCEEDS_CAPABILITIES before
        // that. Without a width/height cap here, DirectPlayProfile above declares hevc playable
        // with no resolution limit at all, so Jellyfin hands back a direct-play URL for a 4K HEVC
        // source this hardware can't decode, and playback fails immediately with no server-side
        // transcode ever considered. Capping it here forces Jellyfin to route anything above
        // 1080p through a transcode instead, the same way the h264 profile already does.
        CodecProfile(
            type = CodecType.VIDEO,
            codec = "hevc",
            conditions = listOf(
                ProfileCondition(
                    condition = ProfileConditionType.LESS_THAN_EQUAL,
                    property = ProfileConditionValue.WIDTH,
                    value = hevcMaxSize.first.toString(),
                    isRequired = false,
                ),
                ProfileCondition(
                    condition = ProfileConditionType.LESS_THAN_EQUAL,
                    property = ProfileConditionValue.HEIGHT,
                    value = hevcMaxSize.second.toString(),
                    isRequired = false,
                ),
                ProfileCondition(
                    condition = ProfileConditionType.LESS_THAN_EQUAL,
                    property = ProfileConditionValue.VIDEO_BIT_DEPTH,
                    value = if (hevcMain10Supported) "10" else "8",
                    isRequired = true,
                ),
            ),
            applyConditions = emptyList(),
        ),
    ),
    // Declaring these is what makes Jellyfin hand back a ready-to-fetch external VTT URL
    // (MediaStream.deliveryUrl, deliveryMethod == EXTERNAL) for text-based subtitle formats
    // instead of defaulting to burning them into the video or leaving them embedded and
    // unusable - without any subtitleProfiles at all, the server has no idea this client can
    // sideload subtitles on its own. Image-based formats (PGS/VobSub) aren't listed - ExoPlayer
    // can't render bitmap subtitles, and burning them in would mean a transcode restart.
    subtitleProfiles = listOf("srt", "subrip", "ass", "ssa", "vtt").map { format ->
        SubtitleProfile(format = format, method = SubtitleDeliveryMethod.EXTERNAL)
    },
)
