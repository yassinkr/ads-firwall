package com.yassinkr.adsfirewall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

class FirewallVpnService : VpnService() {

  @Volatile private var tunnel: ParcelFileDescriptor? = null
  @Volatile private var packetReader: Thread? = null
  private val loggedIpv4 = AtomicBoolean(false)
  private val loggedIpv6 = AtomicBoolean(false)
  private val loggedDns = AtomicBoolean(false)
  private val loggedIpv4Http = AtomicBoolean(false)
  private val loggedIpv6Http = AtomicBoolean(false)
  private val loggedIpv4Https = AtomicBoolean(false)
  private val loggedIpv6Https = AtomicBoolean(false)

  override fun onCreate() {
    super.onCreate()
    createNotificationChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_START -> {
        val packages = intent.getStringArrayListExtra(EXTRA_PACKAGES).orEmpty()
        startFirewall(packages)
      }
      ACTION_STOP -> stopFirewall()
      else -> stopSelf(startId)
    }
    return START_NOT_STICKY
  }

  private fun startFirewall(packages: List<String>) {
    stopTunnel()
    val selectedPackages = packages.distinct().filter { it.isNotBlank() && it != packageName }
    if (selectedPackages.isEmpty()) {
      fail("Select at least one installed app to block")
      return
    }

    try {
      val builder =
          Builder()
              .setSession("Ads Firewall")
              .setMtu(1500)
              .addAddress(IPV4_TUN_ADDRESS, 32)
              .addRoute("0.0.0.0", 0)
              .addDnsServer(IPV4_DNS_ADDRESS)
              .addAddress(IPV6_TUN_ADDRESS, 128)
              .addRoute("::", 0)
              .addDnsServer(IPV6_DNS_ADDRESS)

      selectedPackages.forEach { builder.addAllowedApplication(it) }
      val establishedTunnel = builder.establish()
      if (establishedTunnel == null) {
        fail("Android did not establish the VPN interface. Reauthorize and try again.")
        return
      }

      tunnel = establishedTunnel
      loggedIpv4.set(false)
      loggedIpv6.set(false)
      loggedDns.set(false)
      loggedIpv4Http.set(false)
      loggedIpv6Http.set(false)
      loggedIpv4Https.set(false)
      loggedIpv6Https.set(false)
      val notification = buildNotification()
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
      } else {
        startForeground(NOTIFICATION_ID, notification)
      }

      startPacketDropper(establishedTunnel)
      setState("RUNNING", "Blocking network traffic for ${selectedPackages.size} selected app(s)")
    } catch (error: Exception) {
      fail(error.message ?: "Could not establish the VPN interface")
    }
  }

  private fun startPacketDropper(descriptor: ParcelFileDescriptor) {
    packetReader =
        Thread(
                {
                  val input = FileInputStream(descriptor.fileDescriptor)
                  val buffer = ByteArray(32767)
                  try {
                    while (!Thread.currentThread().isInterrupted) {
                      val packetLength = input.read(buffer)
                      if (packetLength < 0) break
                      recordPacketForDiagnostics(buffer, packetLength)
                      // Intentionally discard selected-app packets for the first prototype.
                    }
                  } catch (error: IOException) {
                    if (!Thread.currentThread().isInterrupted) {
                      fail(error.message ?: "The VPN packet reader stopped")
                    }
                  }
                },
                "FirewallPacketDropper")
            .apply {
              isDaemon = true
              start()
            }
  }

  private fun recordPacketForDiagnostics(packet: ByteArray, length: Int) {
    if (!BuildConfig.DEBUG || length <= 0) return

    val version = (packet[0].toInt() and 0xF0) ushr 4
    val family = when (version) {
      4 -> "IPv4"
      6 -> "IPv6"
      else -> return
    }
    if (version == 4 && loggedIpv4.compareAndSet(false, true)) {
      Log.i(TAG, "Selected-app $family packet reached the dropper")
    } else if (version == 6 && loggedIpv6.compareAndSet(false, true)) {
      Log.i(TAG, "Selected-app $family packet reached the dropper")
    }

    val transport = transportHeader(packet, length, version) ?: return
    if ((transport.protocol == UDP || transport.protocol == TCP) &&
        length >= transport.offset + 4) {
      val sourcePort = unsignedShort(packet, transport.offset)
      val destinationPort = unsignedShort(packet, transport.offset + 2)
      if (transport.protocol == TCP && destinationPort == HTTP_PORT) {
        val loggedHttp = if (version == 4) loggedIpv4Http else loggedIpv6Http
        if (loggedHttp.compareAndSet(false, true)) {
          Log.i(TAG, "Selected-app $family TCP packet to port 80 reached the dropper")
        }
      }
      if (destinationPort == HTTPS_PORT) {
        val loggedHttps = if (version == 4) loggedIpv4Https else loggedIpv6Https
        if (loggedHttps.compareAndSet(false, true)) {
          Log.i(TAG, "Selected-app $family TCP/UDP packet to port 443 reached the dropper")
        }
      }
      if ((sourcePort == DNS_PORT || destinationPort == DNS_PORT) &&
          loggedDns.compareAndSet(false, true)) {
        Log.i(TAG, "Selected-app DNS packet on port 53 reached the dropper over $family")
      }
    }
  }

  private fun transportHeader(packet: ByteArray, length: Int, version: Int): TransportHeader? {
    if (version == 4) {
      if (length < IPV4_MIN_HEADER) return null
      val headerLength = (packet[0].toInt() and 0x0F) * 4
      if (headerLength < IPV4_MIN_HEADER || length < headerLength) return null
      return TransportHeader(packet[9].toInt() and 0xFF, headerLength)
    }

    if (length < IPV6_HEADER) return null
    var nextHeader = packet[6].toInt() and 0xFF
    var offset = IPV6_HEADER
    repeat(MAX_IPV6_EXTENSION_HEADERS) {
      when (nextHeader) {
        TCP, UDP -> return TransportHeader(nextHeader, offset)
        IPV6_HOP_BY_HOP, IPV6_ROUTING, IPV6_DESTINATION_OPTIONS -> {
          if (length < offset + 2) return null
          val extensionLength = ((packet[offset + 1].toInt() and 0xFF) + 1) * 8
          nextHeader = packet[offset].toInt() and 0xFF
          offset += extensionLength
        }
        IPV6_FRAGMENT -> {
          if (length < offset + IPV6_FRAGMENT_HEADER) return null
          nextHeader = packet[offset].toInt() and 0xFF
          offset += IPV6_FRAGMENT_HEADER
        }
        IPV6_AUTHENTICATION -> {
          if (length < offset + 2) return null
          val extensionLength = ((packet[offset + 1].toInt() and 0xFF) + 2) * 4
          nextHeader = packet[offset].toInt() and 0xFF
          offset += extensionLength
        }
        else -> return null
      }
      if (length < offset) return null
    }
    return null
  }

  private fun unsignedShort(packet: ByteArray, offset: Int): Int =
      ((packet[offset].toInt() and 0xFF) shl 8) or (packet[offset + 1].toInt() and 0xFF)

  private fun stopFirewall() {
    stopTunnel()
    setState("STOPPED", "Firewall is off")
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  private fun stopTunnel() {
    packetReader?.interrupt()
    packetReader = null
    try {
      tunnel?.close()
    } catch (_: IOException) {
      // The descriptor may already have been closed by Android.
    }
    tunnel = null
  }

  private fun fail(message: String) {
    stopTunnel()
    setState("ERROR", message)
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  private fun setState(state: String, message: String?) {
    isRunning = state == "RUNNING"
    getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        .edit()
        .putBoolean(PREF_RUNNING, state == "RUNNING")
        .apply()
    sendBroadcast(
        Intent(ACTION_STATUS)
            .setPackage(packageName)
            .putExtra(EXTRA_STATE, state)
            .putExtra(EXTRA_MESSAGE, message))
  }

  private fun buildNotification(): Notification {
    val builder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          Notification.Builder(this, CHANNEL_ID)
        } else {
          @Suppress("DEPRECATION") Notification.Builder(this)
        }
    return builder
        .setSmallIcon(android.R.drawable.stat_sys_warning)
        .setContentTitle(getString(R.string.app_name))
        .setContentText("Blocking selected apps")
        .setCategory(Notification.CATEGORY_SERVICE)
        .setOngoing(true)
        .build()
  }

  private fun createNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val channel =
          NotificationChannel(
              CHANNEL_ID, "Firewall status", NotificationManager.IMPORTANCE_LOW)
      getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
  }

  override fun onRevoke() {
    stopFirewall()
    super.onRevoke()
  }

  override fun onDestroy() {
    stopTunnel()
    isRunning = false
    getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        .edit()
        .putBoolean(PREF_RUNNING, false)
        .apply()
    super.onDestroy()
  }

  companion object {
    @Volatile var isRunning: Boolean = false
      private set

    const val ACTION_START = "com.yassinkr.adsfirewall.action.START"
    const val ACTION_STOP = "com.yassinkr.adsfirewall.action.STOP"
    const val ACTION_STATUS = "com.yassinkr.adsfirewall.action.STATUS"
    const val EXTRA_PACKAGES = "selectedPackages"
    const val EXTRA_STATE = "state"
    const val EXTRA_MESSAGE = "message"
    const val PREFERENCES = "firewall_state"
    const val PREF_RUNNING = "running"

    private const val CHANNEL_ID = "firewall_status"
    private const val NOTIFICATION_ID = 8101
    private const val TAG = "FirewallVpnService"
    private const val IPV4_MIN_HEADER = 20
    private const val IPV6_HEADER = 40
    private const val IPV6_FRAGMENT_HEADER = 8
    private const val MAX_IPV6_EXTENSION_HEADERS = 8
    private const val TCP = 6
    private const val UDP = 17
    private const val DNS_PORT = 53
    private const val HTTP_PORT = 80
    private const val HTTPS_PORT = 443
    private const val IPV6_HOP_BY_HOP = 0
    private const val IPV6_ROUTING = 43
    private const val IPV6_FRAGMENT = 44
    private const val IPV6_AUTHENTICATION = 51
    private const val IPV6_DESTINATION_OPTIONS = 60
    private const val IPV4_TUN_ADDRESS = "10.111.0.1"
    private const val IPV4_DNS_ADDRESS = "10.111.0.2"
    private const val IPV6_TUN_ADDRESS = "fd00:111::1"
    private const val IPV6_DNS_ADDRESS = "fd00:111::2"
  }

  private data class TransportHeader(val protocol: Int, val offset: Int)
}
