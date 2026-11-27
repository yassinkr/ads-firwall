package com.yassinkr.adsfirewall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.IOException

class FirewallVpnService : VpnService() {

  @Volatile private var tunnel: ParcelFileDescriptor? = null
  @Volatile private var packetReader: Thread? = null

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
                      if (input.read(buffer) < 0) break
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
    private const val IPV4_TUN_ADDRESS = "10.111.0.1"
    private const val IPV4_DNS_ADDRESS = "10.111.0.2"
    private const val IPV6_TUN_ADDRESS = "fd00:111::1"
    private const val IPV6_DNS_ADDRESS = "fd00:111::2"
  }
}
