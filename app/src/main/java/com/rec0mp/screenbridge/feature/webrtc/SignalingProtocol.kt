package com.rec0mp.screenbridge.feature.webrtc

import com.rec0mp.screenbridge.core.model.ConnectionState
import com.rec0mp.screenbridge.core.model.StreamStats
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
sealed interface SignalingMessage {

  @Serializable
  @SerialName("hello")
  data class Hello(
    val deviceName: String,
    val role: String,
    val protocolVersion: Int = 1,
  ) : SignalingMessage

  @Serializable
  @SerialName("offer")
  data class Offer(
    val sdp: String,
    val senderName: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val targetBitrateMbps: Int,
  ) : SignalingMessage

  @Serializable
  @SerialName("answer")
  data class Answer(
    val sdp: String,
    val receiverName: String,
  ) : SignalingMessage

  @Serializable
  @SerialName("ice_candidate")
  data class IceCandidate(
    val sdpMid: String?,
    val sdpMLineIndex: Int,
    val candidate: String,
  ) : SignalingMessage

  @Serializable
  @SerialName("stream_metadata")
  data class StreamMetadata(
    val width: Int,
    val height: Int,
    val fps: Int,
    val targetBitrateMbps: Int,
    val codec: String = "H.264",
    val fallbackTier: Int = 0,
  ) : SignalingMessage

  @Serializable
  @SerialName("disconnect")
  data class Disconnect(
    val reason: String = "Session ended",
  ) : SignalingMessage

  @Serializable
  @SerialName("ping")
  data class Ping(
    val timestampMs: Long,
  ) : SignalingMessage

  @Serializable
  @SerialName("pong")
  data class Pong(
    val timestampMs: Long,
  ) : SignalingMessage
}

object SignalingCodec {
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    classDiscriminator = "type"
  }

  fun encode(message: SignalingMessage): String =
    json.encodeToString(SignalingMessage.serializer(), message)

  fun decode(rawLine: String): Result<SignalingMessage> =
    runCatching {
      val trimmed = rawLine.trim()
      require(trimmed.isNotEmpty()) { "Empty signaling payload" }
      json.decodeFromString(SignalingMessage.serializer(), trimmed)
    }
}

sealed interface ConnectionEvent {
  data object StartSearching : ConnectionEvent
  data object StopSearching : ConnectionEvent
  data object StartConnecting : ConnectionEvent
  data object PeerConnected : ConnectionEvent
  data object StreamStarted : ConnectionEvent
  data object StreamStopped : ConnectionEvent
  data object Disconnect : ConnectionEvent
  data object Fail : ConnectionEvent
}

object ConnectionStateMachine {
  fun transition(current: ConnectionState, event: ConnectionEvent): ConnectionState =
    when (event) {
      ConnectionEvent.StartSearching ->
        when (current) {
          ConnectionState.DISCONNECTED,
          ConnectionState.ERROR,
          ConnectionState.SEARCHING -> ConnectionState.SEARCHING
          else -> current
        }
      ConnectionEvent.StopSearching ->
        if (current == ConnectionState.SEARCHING) ConnectionState.DISCONNECTED else current
      ConnectionEvent.StartConnecting -> ConnectionState.CONNECTING
      ConnectionEvent.PeerConnected ->
        when (current) {
          ConnectionState.CONNECTING,
          ConnectionState.SEARCHING,
          ConnectionState.DISCONNECTED -> ConnectionState.CONNECTED
          ConnectionState.STREAMING -> ConnectionState.STREAMING
          else -> ConnectionState.CONNECTED
        }
      ConnectionEvent.StreamStarted -> ConnectionState.STREAMING
      ConnectionEvent.StreamStopped ->
        if (current == ConnectionState.STREAMING) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED
      ConnectionEvent.Disconnect -> ConnectionState.DISCONNECTED
      ConnectionEvent.Fail -> ConnectionState.ERROR
    }
}

object SessionDiagnostics {
  fun newSessionId(): String = "sb-${UUID.randomUUID().toString().take(8)}"

  fun formatSummary(
    role: String,
    sessionId: String,
    state: ConnectionState,
    stats: StreamStats,
    heapUsedMb: Long,
    heapMaxMb: Long,
    nativeAllocatedMb: Long,
    reason: String? = null,
  ): String =
    buildString {
      append("role=").append(role)
      append(" session=").append(sessionId.ifEmpty { "none" })
      append(" state=").append(state.name)
      append(" res=").append(stats.width).append('x').append(stats.height)
      append(" fps=").append(stats.fps)
      append(" bitrate=").append(stats.bitrateKbps).append("kbps")
      append(" enc=").append(stats.encoderImplementation)
      append(" dec=").append(stats.decoderImplementation)
      append(" memJvm=").append(heapUsedMb).append('/').append(heapMaxMb).append("MB")
      append(" memNative=").append(nativeAllocatedMb).append("MB")
      if (!reason.isNullOrBlank()) {
        append(" reason=").append(reason)
      }
    }
}
