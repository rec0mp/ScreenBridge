package com.rec0mp.screenbridge.feature.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.rec0mp.screenbridge.core.model.DiscoveredPeer
import com.rec0mp.screenbridge.core.model.DiscoveryState
import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import com.rec0mp.screenbridge.core.model.TransportMode
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

class NsdLocalDiscoveryEngine(
  private val context: Context,
) : LocalDiscoveryEngine {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val nsdManager: NsdManager by lazy {
    context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
  }
  private val wifiManager: WifiManager? by lazy {
    context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
  }

  private val _discoveryState = MutableStateFlow<DiscoveryState>(DiscoveryState.Idle)
  override val discoveryState: StateFlow<DiscoveryState> = _discoveryState.asStateFlow()

  private val _isAdvertising = MutableStateFlow(false)
  override val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

  private val _advertisedServiceName = MutableStateFlow<String?>(null)
  override val advertisedServiceName: StateFlow<String?> = _advertisedServiceName.asStateFlow()

  override val architectureStatus =
    ModuleArchitectureStatus(
      id = "discovery",
      name = "Local Device Discovery (NSD/mDNS)",
      modulePackage = "com.rec0mp.screenbridge.feature.discovery",
      targetHardware = "NsdManager (_screenbridge._tcp.) + MulticastLock",
      phase = ImplementationPhase.IMPLEMENTED,
      details =
        "Active mDNS service registration on Receiver and LAN peer resolution on Sender, with manual IP fallback.",
    )

  private val peersByService = ConcurrentHashMap<String, DiscoveredPeer>()
  private val resolveMutex = Mutex()
  private val callbackExecutor = Executors.newSingleThreadExecutor()

  private var multicastLock: WifiManager.MulticastLock? = null
  private var discoveryListener: NsdManager.DiscoveryListener? = null
  private var registrationListener: NsdManager.RegistrationListener? = null
  private var activeInfoCallbacks = ConcurrentHashMap<String, Any>()

  override fun startDiscovery() {
    if (discoveryListener != null) {
      Log.d(TAG, "NSD discovery already active")
      return
    }

    peersByService.clear()
    _discoveryState.value = DiscoveryState.Searching(emptyList())
    acquireMulticastLock()

    val listener =
      object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(regType: String) {
          Log.i(TAG, "NSD discovery started for $regType")
        }

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
          Log.d(TAG, "NSD service found: ${serviceInfo.serviceName} (${serviceInfo.serviceType})")
          if (!serviceInfo.serviceType.contains(SERVICE_TYPE_PREFIX)) return
          val localName = _advertisedServiceName.value
          if (localName != null && serviceInfo.serviceName == localName) {
            Log.d(TAG, "Ignoring self-advertised NSD service: $localName")
            return
          }
          resolveDiscoveredService(serviceInfo)
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
          Log.i(TAG, "NSD service lost: ${serviceInfo.serviceName}")
          peersByService.remove(serviceInfo.serviceName)
          unregisterServiceInfoCallbackIfPresent(serviceInfo.serviceName)
          emitUpdatedPeers(stillSearching = true)
        }

        override fun onDiscoveryStopped(serviceType: String) {
          Log.i(TAG, "NSD discovery stopped for $serviceType")
        }

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
          Log.e(TAG, "NSD startDiscovery failed: errorCode=$errorCode")
          discoveryListener = null
          releaseMulticastLock()
          _discoveryState.value = DiscoveryState.Error("mDNS discovery failed (error $errorCode)")
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
          Log.w(TAG, "NSD stopDiscovery failed: errorCode=$errorCode")
        }
      }

    discoveryListener = listener
    runCatching {
      nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }.onFailure { error ->
      Log.e(TAG, "Failed to start NSD discovery", error)
      discoveryListener = null
      releaseMulticastLock()
      _discoveryState.value =
        DiscoveryState.Error(error.message ?: "Unable to start local mDNS discovery")
    }
  }

  override fun stopDiscovery() {
    val listener = discoveryListener ?: return
    discoveryListener = null
    clearAllServiceInfoCallbacks()
    runCatching { nsdManager.stopServiceDiscovery(listener) }
      .onFailure { Log.w(TAG, "stopServiceDiscovery error: ${it.message}") }
    releaseMulticastLock()
    peersByService.clear()
    _discoveryState.value = DiscoveryState.Idle
  }

  override fun startAdvertising(deviceName: String, port: Int) {
    stopAdvertising()
    val sanitizedName = sanitizeServiceName(deviceName)
    val serviceName = "$SERVICE_NAME_PREFIX$sanitizedName"
    val serviceInfo =
      NsdServiceInfo().apply {
        this.serviceName = serviceName
        this.serviceType = SERVICE_TYPE
        this.port = port
      }

    val listener =
      object : NsdManager.RegistrationListener {
        override fun onServiceRegistered(registeredInfo: NsdServiceInfo) {
          val assignedName = registeredInfo.serviceName
          Log.i(TAG, "NSD receiver advertised: $assignedName on port $port")
          _advertisedServiceName.value = assignedName
          _isAdvertising.value = true
        }

        override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
          Log.e(TAG, "NSD registration failed: errorCode=$errorCode")
          registrationListener = null
          _isAdvertising.value = false
          _advertisedServiceName.value = null
        }

        override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
          Log.i(TAG, "NSD receiver unregistered: ${serviceInfo.serviceName}")
          _isAdvertising.value = false
          _advertisedServiceName.value = null
        }

        override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
          Log.w(TAG, "NSD unregistration failed: errorCode=$errorCode")
          _isAdvertising.value = false
        }
      }

    registrationListener = listener
    runCatching {
      nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
    }.onFailure { error ->
      Log.e(TAG, "Failed to register NSD receiver service", error)
      registrationListener = null
      _isAdvertising.value = false
    }
  }

  override fun stopAdvertising() {
    val listener = registrationListener ?: return
    registrationListener = null
    runCatching { nsdManager.unregisterService(listener) }
      .onFailure { Log.w(TAG, "unregisterService error: ${it.message}") }
    _isAdvertising.value = false
    _advertisedServiceName.value = null
  }

  override fun getLocalIpv4Addresses(): List<String> =
    runCatching {
      NetworkInterface.getNetworkInterfaces()
        ?.toList()
        ?.filter { it.isUp && !it.isLoopback }
        ?.flatMap { iface ->
          iface.inetAddresses
            .toList()
            .filterIsInstance<Inet4Address>()
            .filter { !it.isLoopbackAddress && it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
        }
        ?.distinct()
        ?: emptyList()
    }.getOrDefault(emptyList())

  override fun createManualPeer(ipAddress: String, port: Int, label: String?): DiscoveredPeer? {
    val trimmedIp = ipAddress.trim()
    if (!IPV4_REGEX.matches(trimmedIp)) return null
    val validPort = port.coerceIn(1024, 65535)
    val display = label?.trim()?.ifEmpty { null } ?: "Manual Receiver ($trimmedIp)"
    return DiscoveredPeer(
      id = "manual:$trimmedIp:$validPort",
      serviceName = display,
      displayName = display,
      hostAddress = trimmedIp,
      port = validPort,
      transportMode = TransportMode.WIFI_LAN,
    )
  }

  private fun resolveDiscoveredService(serviceInfo: NsdServiceInfo) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      unregisterServiceInfoCallbackIfPresent(serviceInfo.serviceName)
      val callback =
        object : NsdManager.ServiceInfoCallback {
          override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
            Log.w(TAG, "ServiceInfoCallback registration failed for ${serviceInfo.serviceName}: $errorCode")
          }

          override fun onServiceUpdated(updatedInfo: NsdServiceInfo) {
            val host =
              updatedInfo.hostAddresses
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress }
                ?.hostAddress
                ?: updatedInfo.hostAddresses.firstOrNull { !it.isLinkLocalAddress }?.hostAddress
            if (host != null && updatedInfo.port > 0) {
              recordResolvedPeer(updatedInfo.serviceName, host, updatedInfo.port)
            }
          }

          override fun onServiceLost() {
            peersByService.remove(serviceInfo.serviceName)
            emitUpdatedPeers(stillSearching = true)
          }

          override fun onServiceInfoCallbackUnregistered() = Unit
        }
      activeInfoCallbacks[serviceInfo.serviceName] = callback
      runCatching {
        nsdManager.registerServiceInfoCallback(serviceInfo, callbackExecutor, callback)
      }.onFailure { error ->
        Log.w(TAG, "registerServiceInfoCallback failed: ${error.message}")
      }
    } else {
      scope.launch {
        resolveMutex.withLock {
          resolveLegacyServiceAwait(serviceInfo)
        }
      }
    }
  }

  private suspend fun resolveLegacyServiceAwait(serviceInfo: NsdServiceInfo) {
    withTimeoutOrNull(4_000L) {
      suspendCancellableCoroutine<Unit> { cont ->
        runCatching {
          @Suppress("DEPRECATION")
          nsdManager.resolveService(
            serviceInfo,
            object : NsdManager.ResolveListener {
              override fun onResolveFailed(failedInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD resolve failed for ${failedInfo.serviceName}: errorCode=$errorCode")
                if (cont.isActive) cont.resume(Unit)
              }

              override fun onServiceResolved(resolvedInfo: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                val inetAddress = resolvedInfo.host
                val host =
                  if (inetAddress is Inet4Address && !inetAddress.isLoopbackAddress) {
                    inetAddress.hostAddress
                  } else if (inetAddress != null && !inetAddress.isLinkLocalAddress) {
                    inetAddress.hostAddress
                  } else {
                    null
                  }
                if (host != null && resolvedInfo.port > 0) {
                  recordResolvedPeer(resolvedInfo.serviceName, host, resolvedInfo.port)
                } else {
                  Log.w(TAG, "Ignoring resolved NSD service ${resolvedInfo.serviceName} with unusable host=$inetAddress")
                }
                if (cont.isActive) cont.resume(Unit)
              }
            },
          )
        }.onFailure { error ->
          Log.w(TAG, "Legacy NSD resolveService threw for ${serviceInfo.serviceName}: ${error.message}")
          if (cont.isActive) cont.resume(Unit)
        }
      }
    }
  }

  private fun recordResolvedPeer(serviceName: String, hostAddress: String, port: Int) {
    val cleanDisplay = serviceName.removePrefix(SERVICE_NAME_PREFIX).ifBlank { serviceName }
    val peer =
      DiscoveredPeer(
        id = "$serviceName@$hostAddress:$port",
        serviceName = serviceName,
        displayName = cleanDisplay,
        hostAddress = hostAddress,
        port = port,
        transportMode = TransportMode.WIFI_LAN,
      )
    peersByService[serviceName] = peer
    Log.i(TAG, "Resolved ScreenBridge receiver: ${peer.displayName} at $hostAddress:$port")
    emitUpdatedPeers(stillSearching = discoveryListener != null)
  }

  private fun emitUpdatedPeers(stillSearching: Boolean) {
    val peers = peersByService.values.sortedBy { it.displayName.lowercase() }
    _discoveryState.value =
      if (peers.isNotEmpty()) {
        DiscoveryState.Available(peers)
      } else if (stillSearching) {
        DiscoveryState.Searching(emptyList())
      } else {
        DiscoveryState.Idle
      }
  }

  private fun unregisterServiceInfoCallbackIfPresent(serviceName: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      val cb = activeInfoCallbacks.remove(serviceName) as? NsdManager.ServiceInfoCallback
      if (cb != null) {
        runCatching { nsdManager.unregisterServiceInfoCallback(cb) }
      }
    }
  }

  private fun clearAllServiceInfoCallbacks() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      activeInfoCallbacks.keys.toList().forEach { key ->
        unregisterServiceInfoCallbackIfPresent(key)
      }
    }
    activeInfoCallbacks.clear()
  }

  private fun acquireMulticastLock() {
    runCatching {
      if (multicastLock == null) {
        multicastLock =
          wifiManager?.createMulticastLock("ScreenBridgeNsdLock")?.apply {
            setReferenceCounted(false)
          }
      }
      if (multicastLock?.isHeld == false) {
        multicastLock?.acquire()
      }
    }.onFailure { Log.w(TAG, "Unable to acquire MulticastLock: ${it.message}") }
  }

  private fun releaseMulticastLock() {
    runCatching {
      if (multicastLock?.isHeld == true) {
        multicastLock?.release()
      }
    }.onFailure { Log.w(TAG, "Unable to release MulticastLock: ${it.message}") }
  }

  private fun sanitizeServiceName(raw: String): String =
    raw.trim().replace(Regex("[^A-Za-z0-9 _-]"), "").take(28).ifEmpty { "Receiver" }

  companion object {
    private const val TAG = "ScreenBridge"
    const val SERVICE_TYPE = "_screenbridge._tcp."
    private const val SERVICE_TYPE_PREFIX = "_screenbridge._tcp"
    private const val SERVICE_NAME_PREFIX = "ScreenBridge-"
    private val IPV4_REGEX =
      Regex("^((25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\.){3}(25[0-5]|2[0-4]\\d|[01]?\\d\\d?)$")
  }
}
