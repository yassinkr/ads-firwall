package com.yassinkr.adsfirewall

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.ActivityEventListener
import com.facebook.react.bridge.BaseActivityEventListener
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.bridge.WritableArray
import com.facebook.react.modules.core.DeviceEventManagerModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class FirewallModule(private val appContext: ReactApplicationContext) :
    ReactContextBaseJavaModule(appContext) {

  private var permissionPromise: Promise? = null
  private val firewallPreferences = FirewallPreferences(appContext)

  private val activityEventListener: ActivityEventListener =
      object : BaseActivityEventListener() {
        override fun onActivityResult(
            activity: Activity,
            requestCode: Int,
            resultCode: Int,
            data: Intent?
        ) {
          if (requestCode == VPN_REQUEST_CODE) {
            permissionPromise?.resolve(resultCode == Activity.RESULT_OK)
            permissionPromise = null
          }
        }
      }

  private val statusReceiver =
      object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
          if (intent?.action != FirewallVpnService.ACTION_STATUS) return

          val payload = Arguments.createMap().apply {
            putString("state", intent.getStringExtra(FirewallVpnService.EXTRA_STATE) ?: "STOPPED")
            putString("message", intent.getStringExtra(FirewallVpnService.EXTRA_MESSAGE))
          }
          appContext
              .getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter::class.java)
              .emit(STATUS_EVENT, payload)
        }
      }

  init {
    appContext.addActivityEventListener(activityEventListener)
    val filter = IntentFilter(FirewallVpnService.ACTION_STATUS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      appContext.registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
    } else {
      @Suppress("DEPRECATION") appContext.registerReceiver(statusReceiver, filter)
    }
  }

  override fun getName(): String = "FirewallModule"

  @ReactMethod
  fun getInstalledApps(promise: Promise) {
    try {
      val packageManager = appContext.packageManager
      val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
      val activities = packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_DEFAULT_ONLY)
      val apps = LinkedHashMap<String, String>()

      activities.forEach { result ->
        val info = result.activityInfo?.applicationInfo ?: return@forEach
        if (info.packageName == appContext.packageName) return@forEach
        val label = packageManager.getApplicationLabel(info).toString()
        apps[info.packageName] = label
      }

      val output: WritableArray = Arguments.createArray()
      apps.entries
          .sortedBy { it.value.lowercase() }
          .forEach { (packageName, label) ->
            output.pushMap(
                Arguments.createMap().apply {
                  putString("packageName", packageName)
                  putString("name", label)
                })
          }
      promise.resolve(output)
    } catch (error: Exception) {
      promise.reject("APP_LIST_FAILED", "Could not read launchable apps", error)
    }
  }

  @ReactMethod
  fun getSelectedApps(promise: Promise) {
    CoroutineScope(Dispatchers.IO).launch {
      try {
        val selectedPackages = firewallPreferences.getSelectedPackages()
        val output = Arguments.createArray()
        selectedPackages.sorted().forEach(output::pushString)
        promise.resolve(output)
      } catch (error: Exception) {
        promise.reject("SELECTION_LOAD_FAILED", "Could not load saved app selections", error)
      }
    }
  }

  @ReactMethod
  fun saveSelectedApps(packageNames: com.facebook.react.bridge.ReadableArray, promise: Promise) {
    val selectedPackages = packageNames.toArrayList()
        .mapNotNull { it as? String }
        .filter { it.isNotBlank() && it != appContext.packageName }
        .toSet()
    CoroutineScope(Dispatchers.IO).launch {
      try {
        firewallPreferences.setSelectedPackages(selectedPackages)
        promise.resolve(true)
      } catch (error: Exception) {
        promise.reject("SELECTION_SAVE_FAILED", "Could not save app selections", error)
      }
    }
  }

  @ReactMethod
  fun requestVpnAuthorization(promise: Promise) {
    val intent = VpnService.prepare(appContext)
    if (intent == null) {
      promise.resolve(true)
      return
    }

    val activity = appContext.currentActivity
    if (activity == null) {
      promise.reject("NO_ACTIVITY", "Open the app before requesting VPN authorization")
      return
    }
    if (permissionPromise != null) {
      promise.reject("AUTHORIZATION_PENDING", "A VPN authorization request is already open")
      return
    }

    permissionPromise = promise
    activity.startActivityForResult(intent, VPN_REQUEST_CODE)
  }

  @ReactMethod
  fun startFirewall(packageNames: com.facebook.react.bridge.ReadableArray, promise: Promise) {
    try {
      val selectedPackages = packageNames.toArrayList().mapNotNull { it as? String }
          .distinct()
          .filter { it != appContext.packageName }
      if (selectedPackages.isEmpty()) {
        promise.reject("NO_APPS_SELECTED", "Select at least one app to block")
        return
      }
      if (VpnService.prepare(appContext) != null) {
        promise.reject("VPN_NOT_AUTHORIZED", "VPN authorization is required before starting")
        return
      }

      val intent = Intent(appContext, FirewallVpnService::class.java).apply {
        action = FirewallVpnService.ACTION_START
        putStringArrayListExtra(FirewallVpnService.EXTRA_PACKAGES, ArrayList(selectedPackages))
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        appContext.startForegroundService(intent)
      } else {
        appContext.startService(intent)
      }
      promise.resolve(true)
    } catch (error: Exception) {
      promise.reject("FIREWALL_START_FAILED", "Could not start the VPN service", error)
    }
  }

  @ReactMethod
  fun stopFirewall(promise: Promise) {
    try {
      val intent = Intent(appContext, FirewallVpnService::class.java).apply {
        action = FirewallVpnService.ACTION_STOP
      }
      appContext.startService(intent)
      promise.resolve(true)
    } catch (error: Exception) {
      promise.reject("FIREWALL_STOP_FAILED", "Could not stop the VPN service", error)
    }
  }

  @ReactMethod
  fun getStatus(promise: Promise) {
    try {
      val savedRunning =
          appContext
              .getSharedPreferences(FirewallVpnService.PREFERENCES, Context.MODE_PRIVATE)
              .getBoolean(FirewallVpnService.PREF_RUNNING, false)
      val connectivity = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
      val vpnIsActive =
          connectivity.allNetworks.any { network ->
            connectivity.getNetworkCapabilities(network)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
          }
      promise.resolve(if (FirewallVpnService.isRunning || (savedRunning && vpnIsActive)) "RUNNING" else "STOPPED")
    } catch (error: Exception) {
      promise.reject("STATUS_FAILED", "Could not read VPN status", error)
    }
  }

  @ReactMethod
  fun addListener(eventName: String) {}

  @ReactMethod
  fun removeListeners(count: Int) {}

  companion object {
    private const val VPN_REQUEST_CODE = 7814
    private const val STATUS_EVENT = "FirewallStatus"
  }
}
