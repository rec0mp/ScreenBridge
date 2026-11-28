package com.rec0mp.screenbridge.feature.webrtc

import android.util.Log
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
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
import kotlinx.coroutines.withTimeoutOrNull

sealed interface SignalingEvent {
  val connectionId: Long

  data class MessageReceived(override val connectionId: Long, val message: SignalingMessage) : SignalingEvent
  data class PeerDisconnected(override val connectionId: Long, val reason: String) : SignalingEvent
  data class Error(override val connectionId: Long, val message: String) : SignalingEvent
}

/**
 * Pure Kotlin helper that validates whether a SignalingEvent belongs to the
 * currently active socket connection (preventing stale socket close events from
 * tearing down a newer session).
 */
object SignalingEventGuard {
  fun isForActiveConnection(event: SignalingEvent, activeConnectionId: Long): Boolean =
    activeConnectionId > 0L && event.connectionId == activeConnectionId
}

class SignalingServer {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val startMutex = Mutex()
  private val writeMutex = Mutex()
  private val socketLock = Any()
  private val connectionIdSeq = AtomicLong(0L)
  private val activeConnectionId = AtomicLong(0L)
  private val retiringJobs = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()

  @Volatile private var serverSocket: ServerSocket? = null
  @Volatile private var activeClientSocket: Socket? = null
  @Volatile private var activeWriter: BufferedWriter? = null
  @Volatile private var acceptJob: Job? = null
  @Volatile private var readJob: Job? = null

  private val _isListening = MutableStateFlow(false)
  val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

  private val _isClientConnected = MutableStateFlow(false)
  val isClientConnected: StateFlow<Boolean> = _isClientConnected.asStateFlow()

  val currentConnectionId: Long
    get() = activeConnectionId.get()

  private val _events = MutableSharedFlow<SignalingEvent>(extraBufferCapacity = 128)
  val events: SharedFlow<SignalingEvent> = _events.asSharedFlow()

  suspend fun start(port: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
      startMutex.withLock {
        stop()
        awaitRetiringJobs()
        runCatching {
          val server =
            ServerSocket().apply {
              reuseAddress = true
              bind(InetSocketAddress(port))
            }
          synchronized(socketLock) {
            serverSocket = server
            _isListening.value = true
          }
          Log.i(TAG, "SignalingServer listening on TCP port $port")

          val job =
            scope.launch {
              while (isActive && !server.isClosed) {
                val client =
                  runCatching { server.accept() }.getOrElse { error ->
                    if (!server.isClosed && isActive) {
                      Log.w(TAG, "SignalingServer accept ended: ${error.message}")
                    }
                    break
                  }
                handleAcceptedClient(server, client)
              }
            }
          synchronized(socketLock) {
            if (serverSocket === server) {
              acceptJob = job
            } else {
              job.cancel()
            }
          }
        }.onFailure { error ->
          Log.e(TAG, "Failed to bind SignalingServer on port $port", error)
          _isListening.value = false
        }
      }
    }

  private suspend fun awaitRetiringJobs() {
    val jobs = retiringJobs.toList()
    if (jobs.isEmpty()) return
    withTimeoutOrNull(2_000L) {
      jobs.forEach { job ->
        runCatching { job.join() }
        if (job.isCompleted) {
          retiringJobs.remove(job)
        }
      }
    }
  }

  private fun handleAcceptedClient(ownerServer: ServerSocket, client: Socket) {
    val connId: Long
    val newReadJob: Job
    synchronized(socketLock) {
      if (serverSocket !== ownerServer || ownerServer.isClosed) {
        runCatching { client.close() }
        return
      }
      closeActiveClientLocked(emitDisconnect = false)
      connId = connectionIdSeq.incrementAndGet()
      activeConnectionId.set(connId)
      activeClientSocket = client
      client.tcpNoDelay = true
      client.keepAlive = true
      activeWriter = BufferedWriter(OutputStreamWriter(client.getOutputStream(), Charsets.UTF_8))
      _isClientConnected.value = true
      val remoteAddr = client.inetAddress?.hostAddress ?: "unknown"
      Log.i(TAG, "SignalingServer accepted sender #$connId from $remoteAddr:${client.port}")

      newReadJob =
        scope.launch {
          try {
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
            while (isActive && !client.isClosed && activeConnectionId.get() == connId) {
              val line = reader.readLine() ?: break
              SignalingCodec.decode(line)
                .onSuccess { message ->
                  _events.tryEmit(SignalingEvent.MessageReceived(connId, message))
                }
                .onFailure { err ->
                  Log.w(TAG, "Ignoring malformed signaling message on #$connId: ${err.message}")
                }
            }
          } catch (err: Exception) {
            if (isActive && !client.isClosed && activeConnectionId.get() == connId) {
              Log.w(TAG, "SignalingServer read error on #$connId: ${err.message}")
            }
          } finally {
            if (activeConnectionId.get() == connId) {
              _isClientConnected.value = false
              _events.tryEmit(
                SignalingEvent.PeerDisconnected(connId, "Sender signaling socket closed"),
              )
            }
          }
        }
      readJob = newReadJob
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

  private fun closeActiveClientLocked(emitDisconnect: Boolean = false) {
    val prevId = activeConnectionId.getAndSet(0L)
    readJob?.let { job ->
      if (!job.isCompleted) retiringJobs.add(job)
      job.cancel()
    }
    readJob = null
    runCatching { activeWriter?.close() }
    activeWriter = null
    runCatching { activeClientSocket?.close() }
    activeClientSocket = null
    _isClientConnected.value = false
    if (emitDisconnect && prevId > 0L) {
      _events.tryEmit(SignalingEvent.PeerDisconnected(prevId, "Closed receiver client socket"))
    }
  }

  fun stop() {
    synchronized(socketLock) {
      acceptJob?.let { job ->
        if (!job.isCompleted) retiringJobs.add(job)
        job.cancel()
      }
      acceptJob = null
      closeActiveClientLocked(emitDisconnect = false)
      runCatching { serverSocket?.close() }
      serverSocket = null
      _isListening.value = false
    }
    Log.i(TAG, "SignalingServer stopped")
  }

  companion object {
    private const val TAG = "ScreenBridge"
  }
}

class SignalingClient {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val connectMutex = Mutex()
  private val writeMutex = Mutex()
  private val socketLock = Any()
  private val connectionIdSeq = AtomicLong(0L)
  private val activeConnectionId = AtomicLong(0L)
  private val retiringJobs = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()

  @Volatile private var socket: Socket? = null
  @Volatile private var writer: BufferedWriter? = null
  @Volatile private var readJob: Job? = null

  private val _isConnected = MutableStateFlow(false)
  val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

  val currentConnectionId: Long
    get() = activeConnectionId.get()

  private val _events = MutableSharedFlow<SignalingEvent>(extraBufferCapacity = 128)
  val events: SharedFlow<SignalingEvent> = _events.asSharedFlow()

  suspend fun connect(host: String, port: Int, timeoutMs: Int = 5_000): Result<Long> =
    withContext(Dispatchers.IO) {
      connectMutex.withLock {
        disconnect()
        awaitRetiringJobs()
        runCatching {
          val sock = Socket()
          sock.connect(InetSocketAddress(host, port), timeoutMs)
          sock.tcpNoDelay = true
          sock.keepAlive = true
          val connId = connectionIdSeq.incrementAndGet()
          synchronized(socketLock) {
            activeConnectionId.set(connId)
            socket = sock
            writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8))
            _isConnected.value = true
          }
          Log.i(TAG, "SignalingClient connected #$connId to $host:$port")

          val job =
            scope.launch {
              try {
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                while (isActive && !sock.isClosed && activeConnectionId.get() == connId) {
                  val line = reader.readLine() ?: break
                  SignalingCodec.decode(line)
                    .onSuccess { message ->
                      _events.tryEmit(SignalingEvent.MessageReceived(connId, message))
                    }
                    .onFailure { err ->
                      Log.w(TAG, "Ignoring malformed receiver message on #$connId: ${err.message}")
                    }
                }
              } catch (err: Exception) {
                if (isActive && !sock.isClosed && activeConnectionId.get() == connId) {
                  Log.w(TAG, "SignalingClient read error on #$connId: ${err.message}")
                }
              } finally {
                if (activeConnectionId.get() == connId) {
                  _isConnected.value = false
                  _events.tryEmit(
                    SignalingEvent.PeerDisconnected(connId, "Receiver signaling socket closed"),
                  )
                }
              }
            }
          synchronized(socketLock) {
            if (activeConnectionId.get() == connId) {
              readJob = job
            } else {
              job.cancel()
            }
          }
          connId
        }.onFailure { error ->
          Log.e(TAG, "SignalingClient failed to connect to $host:$port", error)
          activeConnectionId.set(0L)
          _isConnected.value = false
        }
      }
    }

  private suspend fun awaitRetiringJobs() {
    val jobs = retiringJobs.toList()
    if (jobs.isEmpty()) return
    withTimeoutOrNull(1_000L) {
      jobs.forEach { job ->
        runCatching { job.join() }
        if (job.isCompleted) {
          retiringJobs.remove(job)
        }
      }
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
    synchronized(socketLock) {
      activeConnectionId.set(0L)
      readJob?.let { job ->
        if (!job.isCompleted) retiringJobs.add(job)
        job.cancel()
      }
      readJob = null
      runCatching { writer?.close() }
      writer = null
      runCatching { socket?.close() }
      socket = null
      _isConnected.value = false
    }
  }

  companion object {
    private const val TAG = "ScreenBridge"
  }
}
