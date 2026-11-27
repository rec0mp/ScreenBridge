package com.rec0mp.screenbridge.feature.webrtc

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.util.Log
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.StreamStats
import com.rec0mp.screenbridge.feature.media.capture.H264Encoder
import com.rec0mp.screenbridge.feature.media.capture.StreamingProfile
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
  fun onIceCandidateGenerated(sessionEpoch: Long, candidate: IceCandidate)
  fun onConnectionStateChanged(sessionEpoch: Long, state: PeerConnection.PeerConnectionState)
  fun onRemoteVideoTrackReceived(sessionEpoch: Long, videoTrack: VideoTrack?)
}

/**
 * Thread-safe, single-executor WebRTC PeerConnection & MediaProjection capture coordinator.
 * All native PeerConnection, ScreenCapturerAndroid, and VideoTrack lifecycle calls run on
 * a dedicated background executor so the Main thread is never blocked and disposal races are prevented.
 */
class PeerConnectionManager(
  context: Context,
) {
  private val appContext = context.applicationContext
  val eglBase: EglBase by lazy { EglBase.create() }

  private val webrtcExecutor =
    Executors.newSingleThreadExecutor { runnable ->
      Thread(runnable, "ScreenBridge-WebRTC").apply { isDaemon = true }
    }
  val webrtcDispatcher: ExecutorCoroutineDispatcher = webrtcExecutor.asCoroutineDispatcher()

  private val factory: PeerConnectionFactory by lazy {
    ensureFactoryInitialized(appContext)
    PeerConnectionFactory.builder()
      .setVideoEncoderFactory(H264Encoder.createVideoEncoderFactory(eglBase.eglBaseContext))
      .setVideoDecoderFactory(H264Encoder.createVideoDecoderFactory(eglBase.eglBaseContext))
      .createPeerConnectionFactory()
  }

  private val sessionEpochSeq = AtomicLong(0L)
  private val activeSessionEpoch = AtomicLong(0L)
  private val stoppingResources = AtomicBoolean(false)

  private var peerConnection: PeerConnection? = null
  private var videoCapturer: ScreenCapturerAndroid? = null
  private var surfaceTextureHelper: SurfaceTextureHelper? = null
  private var videoSource: VideoSource? = null
  private var localVideoTrack: VideoTrack? = null
  private var localVideoSender: RtpSender? = null
  private var remoteVideoTrackRef: VideoTrack? = null
  private val projectionStoppedFlag = AtomicBoolean(false)

  private val pendingRemoteIce = mutableListOf<IceCandidate>()
  private var hasRemoteDescription = false

  private val _activeProfile = MutableStateFlow<StreamingProfile?>(null)
  val activeProfile: StateFlow<StreamingProfile?> = _activeProfile.asStateFlow()

  private var lastBytesCount: Long = 0L
  private var lastStatsTimestampMs: Long = 0L

  suspend fun createPeerConnection(
    settings: ConnectionSettings,
    callbacks: PeerConnectionCallbacks,
  ): Long =
    withContext(webrtcDispatcher) {
      closeSessionResourcesInternal()
      val epoch = sessionEpochSeq.incrementAndGet()
      activeSessionEpoch.set(epoch)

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
            Log.d(TAG, "ICE connection state [epoch=$epoch]: $newState")
          }

          override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
            if (newState != null && activeSessionEpoch.get() == epoch) {
              Log.i(TAG, "PeerConnection state [epoch=$epoch] -> $newState")
              callbacks.onConnectionStateChanged(epoch, newState)
            }
          }

          override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

          override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {
            Log.d(TAG, "ICE gathering state [epoch=$epoch]: $newState")
          }

          override fun onIceCandidate(candidate: IceCandidate?) {
            if (candidate != null && activeSessionEpoch.get() == epoch) {
              callbacks.onIceCandidateGenerated(epoch, candidate)
            }
          }

          override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit

          override fun onAddStream(stream: MediaStream?) {
            val track = stream?.videoTracks?.firstOrNull()
            if (track != null && activeSessionEpoch.get() == epoch && remoteVideoTrackRef !== track) {
              remoteVideoTrackRef = track
              Log.i(TAG, "Remote video track received via onAddStream [epoch=$epoch]")
              callbacks.onRemoteVideoTrackReceived(epoch, track)
            }
          }

          override fun onRemoveStream(stream: MediaStream?) = Unit

          override fun onDataChannel(dataChannel: DataChannel?) = Unit

          override fun onRenegotiationNeeded() = Unit

          override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
            val track = receiver?.track() as? VideoTrack
            if (track != null && activeSessionEpoch.get() == epoch && remoteVideoTrackRef !== track) {
              remoteVideoTrackRef = track
              Log.i(TAG, "Remote video track received via onAddTrack [epoch=$epoch]")
              callbacks.onRemoteVideoTrackReceived(epoch, track)
            }
          }

          override fun onTrack(transceiver: RtpTransceiver?) {
            val track = transceiver?.receiver?.track() as? VideoTrack
            if (track != null && activeSessionEpoch.get() == epoch && remoteVideoTrackRef !== track) {
              remoteVideoTrackRef = track
              Log.i(TAG, "Remote video track received via onTrack [epoch=$epoch]")
              callbacks.onRemoteVideoTrackReceived(epoch, track)
            }
          }
        }

      val pc =
        factory.createPeerConnection(rtcConfig, observer)
          ?: throw IllegalStateException("Failed to create WebRTC PeerConnection")
      peerConnection = pc
      lastBytesCount = 0L
      lastStatsTimestampMs = 0L
      epoch
    }

  suspend fun startScreenCapture(
    consentData: Intent,
    profile: StreamingProfile,
    onProjectionRevoked: () -> Unit,
  ) =
    withContext(webrtcDispatcher) {
      val pc = peerConnection ?: throw IllegalStateException("PeerConnection must be created first")
      stopScreenCaptureResourcesOnly()
      projectionStoppedFlag.set(false)

      val projectionCallback =
        object : MediaProjection.Callback() {
          override fun onStop() {
            if (projectionStoppedFlag.compareAndSet(false, true) && !stoppingResources.get()) {
              Log.w(TAG, "MediaProjection system callback onStop() triggered externally")
              onProjectionRevoked()
            }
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
        "Started ScreenCapturerAndroid ${profile.resolutionLabel} @ ${profile.fps}fps (${profile.targetBitrateMbps} Mbps, enc=${H264Encoder.findHardwareH264EncoderName()})",
      )
    }

  suspend fun updateBitrateOnly(profile: StreamingProfile): Boolean =
    withContext(webrtcDispatcher) {
      val sender = localVideoSender ?: return@withContext false
      val applied = applySenderEncodingParameters(sender, profile)
      if (applied) {
        _activeProfile.value = profile
        Log.i(
          TAG,
          "Adaptive bitrate adjusted -> ${profile.resolutionLabel} @ ${profile.fps}fps (${profile.targetBitrateBps / 1000} kbps)",
        )
      }
      applied
    }

  suspend fun updateCaptureProfile(profile: StreamingProfile): Boolean =
    withContext(webrtcDispatcher) {
      val capturer = videoCapturer ?: return@withContext false
      runCatching {
        capturer.changeCaptureFormat(profile.width, profile.height, profile.fps)
        localVideoSender?.let { applySenderEncodingParameters(it, profile) }
        _activeProfile.value = profile
        Log.i(
          TAG,
          "Adjusted capture profile -> ${profile.resolutionLabel} @ ${profile.fps}fps (${profile.targetBitrateMbps} Mbps)",
        )
        true
      }.getOrElse { err ->
        Log.w(TAG, "Failed to change capture format: ${err.message}")
        false
      }
    }

  private fun applySenderEncodingParameters(sender: RtpSender, profile: StreamingProfile): Boolean =
    runCatching {
      val params = sender.parameters
      params.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE
      params.encodings.forEach { encoding ->
        encoding.maxBitrateBps = profile.targetBitrateBps
        encoding.minBitrateBps = (profile.targetBitrateBps / 4).coerceAtLeast(500_000)
        encoding.maxFramerate = profile.fps
      }
      sender.parameters = params
      true
    }.getOrElse { err ->
      Log.w(TAG, "Unable to apply RTP sender parameters: ${err.message}")
      false
    }

  suspend fun createOffer(preferH264: Boolean): SessionDescription =
    withContext(webrtcDispatcher) {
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
      modifiedOffer
    }

  suspend fun createAnswer(preferH264: Boolean): SessionDescription =
    withContext(webrtcDispatcher) {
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
      modifiedAnswer
    }

  suspend fun setRemoteDescription(description: SessionDescription) =
    withContext(webrtcDispatcher) {
      val pc = peerConnection ?: throw IllegalStateException("PeerConnection not initialized")
      pc.setRemoteDescriptionAwait(description)
      synchronized(pendingRemoteIce) {
        hasRemoteDescription = true
        pendingRemoteIce.forEach { pc.addIceCandidate(it) }
        pendingRemoteIce.clear()
      }
    }

  suspend fun addRemoteIceCandidate(candidate: IceCandidate) =
    withContext(webrtcDispatcher) {
      val pc = peerConnection
      synchronized(pendingRemoteIce) {
        if (pc == null || !hasRemoteDescription) {
          pendingRemoteIce.add(candidate)
        } else {
          runCatching { pc.addIceCandidate(candidate) }
            .onFailure { Log.w(TAG, "addIceCandidate failed: ${it.message}") }
        }
      }
    }

  suspend fun collectStreamStats(
    isSender: Boolean,
    fallbackTier: Int,
    targetMbps: Int,
    sessionId: String,
  ): StreamStats? =
    withContext(webrtcDispatcher) {
      val pc = peerConnection ?: return@withContext null
      val report =
        withTimeoutOrNull(1_500L) {
          runCatching { pc.getStatsAwait() }.getOrNull()
        } ?: return@withContext null
      parseStatsReport(report, isSender, fallbackTier, targetMbps, sessionId)
    }

  private fun parseStatsReport(
    report: RTCStatsReport,
    isSender: Boolean,
    fallbackTier: Int,
    targetMbps: Int,
    sessionId: String,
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

    val encoderImpl =
      if (isSender) {
        (rtpStats?.members?.get("encoderImplementation") as? String)
          ?.ifBlank { null }
          ?: H264Encoder.findHardwareH264EncoderName()
      } else {
        H264Encoder.findHardwareH264EncoderName()
      }

    val decoderImpl =
      if (!isSender) {
        (rtpStats?.members?.get("decoderImplementation") as? String)
          ?.ifBlank { null }
          ?: H264Encoder.findHardwareH264DecoderName()
      } else {
        H264Encoder.findHardwareH264DecoderName()
      }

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
      encoderImplementation = encoderImpl,
      decoderImplementation = decoderImpl,
      packetLossPercent = fractionLost.coerceIn(0.0, 100.0),
      rttMs = (rttSec * 1000.0).toLong().coerceAtLeast(0L),
      fallbackTier = fallbackTier,
      sessionId = sessionId,
    )
  }

  suspend fun closeSessionResources() =
    withContext(webrtcDispatcher) {
      closeSessionResourcesInternal()
    }

  private fun closeSessionResourcesInternal() {
    stoppingResources.set(true)
    activeSessionEpoch.set(0L)
    projectionStoppedFlag.set(true)

    // 1. Stop ScreenCapturerAndroid first so VirtualDisplay stops pushing frames
    runCatching { videoCapturer?.stopCapture() }
      .onFailure { Log.w(TAG, "videoCapturer.stopCapture warning: ${it.message}") }

    synchronized(pendingRemoteIce) {
      hasRemoteDescription = false
      pendingRemoteIce.clear()
    }

    // 2. Close & dispose PeerConnection BEFORE disposing localVideoTrack / videoSource
    runCatching { peerConnection?.close() }
      .onFailure { Log.w(TAG, "peerConnection.close warning: ${it.message}") }
    runCatching { peerConnection?.dispose() }
      .onFailure { Log.w(TAG, "peerConnection.dispose warning: ${it.message}") }
    peerConnection = null
    remoteVideoTrackRef = null
    localVideoSender = null

    // 3. Dispose capture objects in strict reverse ownership order
    stopScreenCaptureResourcesOnly()

    lastBytesCount = 0L
    lastStatsTimestampMs = 0L
    stoppingResources.set(false)
  }

  private fun stopScreenCaptureResourcesOnly() {
    runCatching { videoCapturer?.dispose() }
      .onFailure { Log.w(TAG, "videoCapturer.dispose warning: ${it.message}") }
    videoCapturer = null

    runCatching { localVideoTrack?.setEnabled(false) }
    runCatching { localVideoTrack?.dispose() }
      .onFailure { Log.w(TAG, "localVideoTrack.dispose warning: ${it.message}") }
    localVideoTrack = null

    runCatching { videoSource?.dispose() }
      .onFailure { Log.w(TAG, "videoSource.dispose warning: ${it.message}") }
    videoSource = null

    runCatching { surfaceTextureHelper?.dispose() }
      .onFailure { Log.w(TAG, "surfaceTextureHelper.dispose warning: ${it.message}") }
    surfaceTextureHelper = null

    _activeProfile.value = null
  }

  suspend fun disposeFactory() =
    withContext(webrtcDispatcher) {
      closeSessionResourcesInternal()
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
