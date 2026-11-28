package com.yassinkr.adsfirewall

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.firewallDataStore by preferencesDataStore(name = "firewall_settings")

class FirewallPreferences(private val context: Context) {
  private val selectedPackagesKey = stringSetPreferencesKey("selected_packages")

  suspend fun getSelectedPackages(): Set<String> =
      context.firewallDataStore.data.first()[selectedPackagesKey].orEmpty()

  suspend fun setSelectedPackages(packageNames: Set<String>) {
    context.firewallDataStore.edit { preferences ->
      preferences[selectedPackagesKey] = packageNames
    }
  }
}
