package com.rec0mp.screenbridge.feature.webrtc

import android.util.Log
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SignalingEvent {
  data class MessageReceived(val message: SignalingMessage) : SignalingEvent
  data class PeerDisconnected(val reason: String) : SignalingEvent
  data class Error(val message: String) : SignalingEvent
}

class SignalingServer {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val writeMutex = Mutex()

  private var serverSocket: ServerSocket? = null
  private var activeClientSocket: Socket? = null
  private var activeWriter: BufferedWriter? = null
  private var acceptJob: Job? = null
  private var readJob: Job? = null

  private val _isListening = MutableStateFlow(false)
  val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

  private val _isClientConnected = MutableStateFlow(false)
  val isClientConnected: StateFlow<Boolean> = _isClientConnected.asStateFlow()

  private val _events = MutableSharedFlow<SignalingEvent>(extraBufferCapacity = 64)
  val events: SharedFlow<SignalingEvent> = _events.asSharedFlow()

  suspend fun start(port: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
      stop()
      runCatching {
        val server =
          ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(port))
          }
        serverSocket = server
        _isListening.value = true
        Log.i(TAG, "SignalingServer listening on TCP port $port")

        acceptJob =
          scope.launch {
            while (isActive && !server.isClosed) {
              val client =
                runCatching { server.accept() }.getOrElse { error ->
                  if (!server.isClosed && isActive) {
                    Log.w(TAG, "SignalingServer accept ended: ${error.message}")
                  }
                  break
                }
              handleAcceptedClient(client)
            }
          }
      }.onFailure { error ->
        Log.e(TAG, "Failed to bind SignalingServer on port $port", error)
        _isListening.value = false
      }
    }

  private fun handleAcceptedClient(client: Socket) {
    closeActiveClient()
    activeClientSocket = client
    client.tcpNoDelay = true
    activeWriter = BufferedWriter(OutputStreamWriter(client.getOutputStream(), Charsets.UTF_8))
    _isClientConnected.value = true
    val remoteAddr = client.inetAddress?.hostAddress ?: "unknown"
    Log.i(TAG, "SignalingServer accepted sender from $remoteAddr:${client.port}")

    readJob =
      scope.launch {
        try {
          val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
          while (isActive && !client.isClosed) {
            val line = reader.readLine() ?: break
            SignalingCodec.decode(line)
              .onSuccess { message -> _events.tryEmit(SignalingEvent.MessageReceived(message)) }
              .onFailure { err ->
                Log.w(TAG, "Ignoring malformed signaling message: ${err.message}")
              }
          }
        } catch (err: Exception) {
          if (isActive && !client.isClosed) {
            Log.w(TAG, "SignalingServer read error: ${err.message}")
          }
        } finally {
          _isClientConnected.value = false
          _events.tryEmit(SignalingEvent.PeerDisconnected("Sender signaling socket closed"))
        }
      }
  }

  suspend fun send(message: SignalingMessage): Boolean =
    withContext(Dispatchers.IO) {
      writeMutex.withLock {
        val writer = activeWriter ?: return@withLock false
        runCatching {
          writer.write(SignalingCodec.encode(message))
          writer.newLine()
          writer.flush()
          true
        }.getOrElse { err ->
          Log.w(TAG, "SignalingServer send failed: ${err.message}")
          false
        }
      }
    }

  private fun closeActiveClient() {
    readJob?.cancel()
    readJob = null
    runCatching { activeWriter?.close() }
    activeWriter = null
    runCatching { activeClientSocket?.close() }
    activeClientSocket = null
    _isClientConnected.value = false
  }

  fun stop() {
    acceptJob?.cancel()
    acceptJob = null
    closeActiveClient()
    runCatching { serverSocket?.close() }
    serverSocket = null
    _isListening.value = false
    Log.i(TAG, "SignalingServer stopped")
  }

  companion object {
    private const val TAG = "ScreenBridge"
  }
}

class SignalingClient {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val writeMutex = Mutex()

  private var socket: Socket? = null
  private var writer: BufferedWriter? = null
  private var readJob: Job? = null

  private val _isConnected = MutableStateFlow(false)
  val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

  private val _events = MutableSharedFlow<SignalingEvent>(extraBufferCapacity = 64)
  val events: SharedFlow<SignalingEvent> = _events.asSharedFlow()

  suspend fun connect(host: String, port: Int, timeoutMs: Int = 5_000): Result<Unit> =
    withContext(Dispatchers.IO) {
      disconnect()
      runCatching {
        val sock = Socket()
        sock.connect(InetSocketAddress(host, port), timeoutMs)
        sock.tcpNoDelay = true
        socket = sock
        writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8))
        _isConnected.value = true
        Log.i(TAG, "SignalingClient connected to $host:$port")

        readJob =
          scope.launch {
            try {
              val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
              while (isActive && !sock.isClosed) {
                val line = reader.readLine() ?: break
                SignalingCodec.decode(line)
                  .onSuccess { message -> _events.tryEmit(SignalingEvent.MessageReceived(message)) }
                  .onFailure { err ->
                    Log.w(TAG, "Ignoring malformed receiver message: ${err.message}")
                  }
              }
            } catch (err: Exception) {
              if (isActive && !sock.isClosed) {
                Log.w(TAG, "SignalingClient read error: ${err.message}")
              }
            } finally {
              _isConnected.value = false
              _events.tryEmit(SignalingEvent.PeerDisconnected("Receiver signaling socket closed"))
            }
          }
      }.onFailure { error ->
        Log.e(TAG, "SignalingClient failed to connect to $host:$port", error)
        _isConnected.value = false
      }
    }

  suspend fun send(message: SignalingMessage): Boolean =
    withContext(Dispatchers.IO) {
      writeMutex.withLock {
        val out = writer ?: return@withLock false
        runCatching {
          out.write(SignalingCodec.encode(message))
          out.newLine()
          out.flush()
          true
        }.getOrElse { err ->
          Log.w(TAG, "SignalingClient send failed: ${err.message}")
          false
        }
      }
    }

  fun disconnect() {
    readJob?.cancel()
    readJob = null
    runCatching { writer?.close() }
    writer = null
    runCatching { socket?.close() }
    socket = null
    _isConnected.value = false
  }

  companion object {
    private const val TAG = "ScreenBridge"
  }
}
