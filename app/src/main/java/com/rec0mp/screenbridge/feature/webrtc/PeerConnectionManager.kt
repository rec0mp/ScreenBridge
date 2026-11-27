package com.rec0mp.screenbridge.feature.webrtc

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.util.Log
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.StreamStats
import com.rec0mp.screenbridge.feature.media.capture.H264Encoder
import com.rec0mp.screenbridge.feature.media.capture.ResolutionFallbackPolicy
import com.rec0mp.screenbridge.feature.media.capture.StreamingProfile
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.DataChannel
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsReport
import org.webrtc.RtpParameters
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.RtpTransceiver
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

interface PeerConnectionCallbacks {
  fun onIceCandidateGenerated(candidate: IceCandidate)
  fun onConnectionStateChanged(state: PeerConnection.PeerConnectionState)
  fun onRemoteVideoTrackReceived(videoTrack: VideoTrack?)
}

class PeerConnectionManager(
  context: Context,
) {
  private val appContext = context.applicationContext
  val eglBase: EglBase by lazy { EglBase.create() }

  private val factory: PeerConnectionFactory by lazy {
    ensureFactoryInitialized(appContext)
    PeerConnectionFactory.builder()
      .setVideoEncoderFactory(H264Encoder.createVideoEncoderFactory(eglBase.eglBaseContext))
      .setVideoDecoderFactory(H264Encoder.createVideoDecoderFactory(eglBase.eglBaseContext))
      .createPeerConnectionFactory()
  }

  private var peerConnection: PeerConnection? = null
  private var videoCapturer: ScreenCapturerAndroid? = null
  private var surfaceTextureHelper: SurfaceTextureHelper? = null
  private var videoSource: VideoSource? = null
  private var localVideoTrack: VideoTrack? = null
  private var localVideoSender: RtpSender? = null

  private val pendingRemoteIce = mutableListOf<IceCandidate>()
  private var hasRemoteDescription = false

  private val _activeProfile = MutableStateFlow<StreamingProfile?>(null)
  val activeProfile: StateFlow<StreamingProfile?> = _activeProfile.asStateFlow()

  private var lastBytesCount: Long = 0L
  private var lastStatsTimestampMs: Long = 0L

  fun createPeerConnection(
    settings: ConnectionSettings,
    callbacks: PeerConnectionCallbacks,
  ): PeerConnection {
    closeSessionResources()

    val iceServers =
      if (settings.useStunFallback) {
        listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
      } else {
        emptyList()
      }

    val rtcConfig =
      PeerConnection.RTCConfiguration(iceServers).apply {
        sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        iceTransportsType = PeerConnection.IceTransportsType.ALL
      }

    val observer =
      object : PeerConnection.Observer {
        override fun onSignalingChange(newState: PeerConnection.SignalingState?) = Unit

        override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
          Log.d(TAG, "ICE connection state: $newState")
        }

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
          if (newState != null) {
            Log.i(TAG, "PeerConnection state -> $newState")
            callbacks.onConnectionStateChanged(newState)
          }
        }

        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

        override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {
          Log.d(TAG, "ICE gathering state: $newState")
        }

        override fun onIceCandidate(candidate: IceCandidate?) {
          if (candidate != null) {
            callbacks.onIceCandidateGenerated(candidate)
          }
        }

        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit

        override fun onAddStream(stream: MediaStream?) {
          val track = stream?.videoTracks?.firstOrNull()
          if (track != null) {
            Log.i(TAG, "Remote video track received via onAddStream")
            callbacks.onRemoteVideoTrackReceived(track)
          }
        }

        override fun onRemoveStream(stream: MediaStream?) = Unit

        override fun onDataChannel(dataChannel: DataChannel?) = Unit

        override fun onRenegotiationNeeded() = Unit

        override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
          val track = receiver?.track() as? VideoTrack
          if (track != null) {
            Log.i(TAG, "Remote video track received via onAddTrack")
            callbacks.onRemoteVideoTrackReceived(track)
          }
        }

        override fun onTrack(transceiver: RtpTransceiver?) {
          val track = transceiver?.receiver?.track() as? VideoTrack
          if (track != null) {
            Log.i(TAG, "Remote video track received via onTrack")
            callbacks.onRemoteVideoTrackReceived(track)
          }
        }
      }

    val pc =
      factory.createPeerConnection(rtcConfig, observer)
        ?: throw IllegalStateException("Failed to create WebRTC PeerConnection")
    peerConnection = pc
    lastBytesCount = 0L
    lastStatsTimestampMs = 0L
    return pc
  }

  fun startScreenCapture(
    consentData: Intent,
    profile: StreamingProfile,
    onProjectionRevoked: () -> Unit,
  ) {
    val pc = peerConnection ?: throw IllegalStateException("PeerConnection must be created first")
    stopScreenCaptureOnly()

    val projectionCallback =
      object : MediaProjection.Callback() {
        override fun onStop() {
          Log.w(TAG, "MediaProjection system callback onStop() triggered")
          onProjectionRevoked()
        }
      }

    val capturer = ScreenCapturerAndroid(consentData, projectionCallback)
    val helper = SurfaceTextureHelper.create("ScreenBridgeCaptureThread", eglBase.eglBaseContext)
    val source = factory.createVideoSource(/* isScreencast = */ true)
    capturer.initialize(helper, appContext, source.capturerObserver)
    capturer.startCapture(profile.width, profile.height, profile.fps)

    val track = factory.createVideoTrack(VIDEO_TRACK_ID, source).apply { setEnabled(true) }
    val sender = pc.addTrack(track, listOf(STREAM_ID))

    videoCapturer = capturer
    surfaceTextureHelper = helper
    videoSource = source
    localVideoTrack = track
    localVideoSender = sender
    _activeProfile.value = profile

    applySenderEncodingParameters(sender, profile)
    Log.i(
      TAG,
      "Started ScreenCapturerAndroid ${profile.resolutionLabel} @ ${profile.fps}fps (${profile.targetBitrateMbps} Mbps)",
    )
  }

  fun updateCaptureProfile(profile: StreamingProfile): Boolean {
    val capturer = videoCapturer ?: return false
    runCatching {
      capturer.changeCaptureFormat(profile.width, profile.height, profile.fps)
      localVideoSender?.let { applySenderEncodingParameters(it, profile) }
      _activeProfile.value = profile
      Log.i(
        TAG,
        "Adjusted capture profile -> ${profile.resolutionLabel} @ ${profile.fps}fps (${profile.targetBitrateMbps} Mbps)",
      )
      return true
    }.onFailure { err ->
      Log.w(TAG, "Failed to change capture format: ${err.message}")
    }
    return false
  }

  private fun applySenderEncodingParameters(sender: RtpSender, profile: StreamingProfile) {
    runCatching {
      val params = sender.parameters
      params.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE
      params.encodings.forEach { encoding ->
        encoding.maxBitrateBps = profile.targetBitrateBps
        encoding.minBitrateBps = (profile.targetBitrateBps / 4).coerceAtLeast(500_000)
        encoding.maxFramerate = profile.fps
      }
      sender.parameters = params
    }.onFailure { err ->
      Log.w(TAG, "Unable to apply RTP sender parameters: ${err.message}")
    }
  }

  suspend fun createOffer(preferH264: Boolean): SessionDescription {
    val pc = peerConnection ?: throw IllegalStateException("PeerConnection not initialized")
    val constraints =
      MediaConstraints().apply {
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
      }
    val rawOffer = pc.createOfferAwait(constraints)
    val finalSdp =
      if (preferH264) H264Encoder.preferH264InSdp(rawOffer.description) else rawOffer.description
    val modifiedOffer = SessionDescription(rawOffer.type, finalSdp)
    pc.setLocalDescriptionAwait(modifiedOffer)
    return modifiedOffer
  }

  suspend fun createAnswer(preferH264: Boolean): SessionDescription {
    val pc = peerConnection ?: throw IllegalStateException("PeerConnection not initialized")
    val constraints =
      MediaConstraints().apply {
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
      }
    val rawAnswer = pc.createAnswerAwait(constraints)
    val finalSdp =
      if (preferH264) H264Encoder.preferH264InSdp(rawAnswer.description) else rawAnswer.description
    val modifiedAnswer = SessionDescription(rawAnswer.type, finalSdp)
    pc.setLocalDescriptionAwait(modifiedAnswer)
    return modifiedAnswer
  }

  suspend fun setRemoteDescription(description: SessionDescription) {
    val pc = peerConnection ?: throw IllegalStateException("PeerConnection not initialized")
    pc.setRemoteDescriptionAwait(description)
    synchronized(pendingRemoteIce) {
      hasRemoteDescription = true
      pendingRemoteIce.forEach { pc.addIceCandidate(it) }
      pendingRemoteIce.clear()
    }
  }

  fun addRemoteIceCandidate(candidate: IceCandidate) {
    val pc = peerConnection
    synchronized(pendingRemoteIce) {
      if (pc == null || !hasRemoteDescription) {
        pendingRemoteIce.add(candidate)
      } else {
        pc.addIceCandidate(candidate)
      }
    }
  }

  suspend fun collectStreamStats(isSender: Boolean, fallbackTier: Int, targetMbps: Int): StreamStats? {
    val pc = peerConnection ?: return null
    val report = pc.getStatsAwait() ?: return null
    return parseStatsReport(report, isSender, fallbackTier, targetMbps)
  }

  private fun parseStatsReport(
    report: RTCStatsReport,
    isSender: Boolean,
    fallbackTier: Int,
    targetMbps: Int,
  ): StreamStats {
    val values = report.statsMap.values
    val rtpType = if (isSender) "outbound-rtp" else "inbound-rtp"
    val rtpStats =
      values.firstOrNull { stats ->
        stats.type == rtpType && (stats.members["kind"] == "video" || stats.members["mediaType"] == "video")
      }

    val width = (rtpStats?.members?.get("frameWidth") as? Number)?.toInt()
      ?: _activeProfile.value?.width
      ?: 1920
    val height = (rtpStats?.members?.get("frameHeight") as? Number)?.toInt()
      ?: _activeProfile.value?.height
      ?: 1080
    val fps = (rtpStats?.members?.get("framesPerSecond") as? Number)?.toInt()
      ?: _activeProfile.value?.fps
      ?: 30

    val totalBytes =
      (rtpStats?.members?.get(if (isSender) "bytesSent" else "bytesReceived") as? Number)?.toLong()
        ?: 0L
    val nowMs = System.currentTimeMillis()
    val bitrateKbps =
      if (lastStatsTimestampMs > 0L && nowMs > lastStatsTimestampMs && totalBytes >= lastBytesCount) {
        val deltaBytes = totalBytes - lastBytesCount
        val deltaMs = nowMs - lastStatsTimestampMs
        ((deltaBytes * 8L) / deltaMs).toInt().coerceAtLeast(0)
      } else {
        0
      }
    lastBytesCount = totalBytes
    lastStatsTimestampMs = nowMs

    val codecId = rtpStats?.members?.get("codecId") as? String
    val codecMime =
      codecId?.let { report.statsMap[it]?.members?.get("mimeType") as? String }
        ?.substringAfter("/")
        ?.uppercase()
        ?: "H.264"

    val remoteInbound =
      values.firstOrNull {
        it.type == "remote-inbound-rtp" &&
          (it.members["kind"] == "video" || it.members["mediaType"] == "video")
      }
    val fractionLost =
      (remoteInbound?.members?.get("fractionLost") as? Number)?.toDouble()?.times(100.0)
        ?: run {
          val lost = (rtpStats?.members?.get("packetsLost") as? Number)?.toDouble() ?: 0.0
          val recv = (rtpStats?.members?.get("packetsReceived") as? Number)?.toDouble() ?: 0.0
          val total = lost + recv
          if (total > 0.0) (lost / total) * 100.0 else 0.0
        }

    val candidatePair =
      values.firstOrNull {
        it.type == "candidate-pair" && it.members["state"] == "succeeded"
      }
    val rttSec =
      (remoteInbound?.members?.get("roundTripTime") as? Number)?.toDouble()
        ?: (candidatePair?.members?.get("currentRoundTripTime") as? Number)?.toDouble()
        ?: 0.0

    return StreamStats(
      width = width,
      height = height,
      fps = fps,
      bitrateKbps = bitrateKbps,
      targetBitrateMbps = targetMbps,
      codec = if (codecMime.contains("H264")) "H.264" else codecMime,
      packetLossPercent = fractionLost.coerceIn(0.0, 100.0),
      rttMs = (rttSec * 1000.0).toLong().coerceAtLeast(0L),
      fallbackTier = fallbackTier,
    )
  }

  fun stopScreenCaptureOnly() {
    runCatching { videoCapturer?.stopCapture() }
    runCatching { videoCapturer?.dispose() }
    videoCapturer = null

    runCatching { localVideoTrack?.setEnabled(false) }
    runCatching { localVideoTrack?.dispose() }
    localVideoTrack = null
    localVideoSender = null

    runCatching { videoSource?.dispose() }
    videoSource = null

    runCatching { surfaceTextureHelper?.dispose() }
    surfaceTextureHelper = null

    _activeProfile.value = null
  }

  fun closeSessionResources() {
    stopScreenCaptureOnly()
    synchronized(pendingRemoteIce) {
      hasRemoteDescription = false
      pendingRemoteIce.clear()
    }
    runCatching { peerConnection?.close() }
    runCatching { peerConnection?.dispose() }
    peerConnection = null
    lastBytesCount = 0L
    lastStatsTimestampMs = 0L
  }

  fun disposeFactory() {
    closeSessionResources()
    runCatching { factory.dispose() }
    runCatching { eglBase.release() }
  }

  companion object {
    private const val TAG = "ScreenBridge"
    private const val VIDEO_TRACK_ID = "screenbridge-video-track"
    private const val STREAM_ID = "screenbridge-media-stream"

    private val isFactoryInitialized = AtomicBoolean(false)

    private fun ensureFactoryInitialized(appContext: Context) {
      if (isFactoryInitialized.compareAndSet(false, true)) {
        PeerConnectionFactory.initialize(
          PeerConnectionFactory.InitializationOptions.builder(appContext)
            .setEnableInternalTracer(false)
            .createInitializationOptions(),
        )
        Log.i(TAG, "PeerConnectionFactory initialized")
      }
    }
  }
}

private suspend fun PeerConnection.createOfferAwait(constraints: MediaConstraints): SessionDescription =
  suspendCancellableCoroutine { cont ->
    createOffer(
      object : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) {
          if (desc != null && cont.isActive) cont.resume(desc)
          else if (cont.isActive) cont.resumeWithException(IllegalStateException("Null offer SDP"))
        }

        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) {
          if (cont.isActive) cont.resumeWithException(IllegalStateException(error ?: "createOffer failed"))
        }

        override fun onSetFailure(error: String?) = Unit
      },
      constraints,
    )
  }

private suspend fun PeerConnection.createAnswerAwait(constraints: MediaConstraints): SessionDescription =
  suspendCancellableCoroutine { cont ->
    createAnswer(
      object : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) {
          if (desc != null && cont.isActive) cont.resume(desc)
          else if (cont.isActive) cont.resumeWithException(IllegalStateException("Null answer SDP"))
        }

        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) {
          if (cont.isActive) cont.resumeWithException(IllegalStateException(error ?: "createAnswer failed"))
        }

        override fun onSetFailure(error: String?) = Unit
      },
      constraints,
    )
  }

private suspend fun PeerConnection.setLocalDescriptionAwait(desc: SessionDescription) =
  suspendCancellableCoroutine<Unit> { cont ->
    setLocalDescription(
      object : SdpObserver {
        override fun onCreateSuccess(p0: SessionDescription?) = Unit
        override fun onSetSuccess() {
          if (cont.isActive) cont.resume(Unit)
        }

        override fun onCreateFailure(p0: String?) = Unit
        override fun onSetFailure(error: String?) {
          if (cont.isActive) cont.resumeWithException(IllegalStateException(error ?: "setLocalDescription failed"))
        }
      },
      desc,
    )
  }

private suspend fun PeerConnection.setRemoteDescriptionAwait(desc: SessionDescription) =
  suspendCancellableCoroutine<Unit> { cont ->
    setRemoteDescription(
      object : SdpObserver {
        override fun onCreateSuccess(p0: SessionDescription?) = Unit
        override fun onSetSuccess() {
          if (cont.isActive) cont.resume(Unit)
        }

        override fun onCreateFailure(p0: String?) = Unit
        override fun onSetFailure(error: String?) {
          if (cont.isActive) cont.resumeWithException(IllegalStateException(error ?: "setRemoteDescription failed"))
        }
      },
      desc,
    )
  }

private suspend fun PeerConnection.getStatsAwait(): RTCStatsReport? =
  suspendCancellableCoroutine { cont ->
    getStats { report ->
      if (cont.isActive) cont.resume(report)
    }
  }
