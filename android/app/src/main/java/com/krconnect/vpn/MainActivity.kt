package com.krconnect.vpn

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.krconnect.vpn.model.ServerCatalog
import com.krconnect.vpn.model.SplitTunnelCatalog
import com.krconnect.vpn.model.VpnServer
import com.krconnect.vpn.ui.KRConnectScreen
import com.krconnect.vpn.ui.theme.KRConnectTheme
import com.krconnect.vpn.ui.theme.ThemeMode
import com.krconnect.vpn.vpn.KRConnectVpnService
import com.krconnect.vpn.vpn.TunnelState

class MainActivity : ComponentActivity() {

    private var pendingServer: VpnServer? = null
    private var pendingDns: String = "1.1.1.1"
    private var pendingBypassPackages: Set<String> = SplitTunnelCatalog.defaultBypassPackages

    private val prefs by lazy {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            pendingServer?.let { startVpnService(it, pendingDns, pendingBypassPackages) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialBypass = prefs.getStringSet(KEY_BYPASS_PACKAGES, null)
            ?.toSet()
            ?: SplitTunnelCatalog.defaultBypassPackages

        setContent {
            var themeMode by remember { mutableStateOf(ThemeMode.SYSTEM) }
            var selectedServer by remember { mutableStateOf(ServerCatalog.defaultServer) }
            var adBlocking by remember { mutableStateOf(false) }
            var selectedDns by remember { mutableStateOf("Automatic") }
            var bypassedPackages by remember { mutableStateOf(initialBypass) }
            val tunnelState by KRConnectVpnService.tunnelState.collectAsState()

            fun resolvedDnsAddress(dnsLabel: String): String = when {
                dnsLabel.contains("1.1.1.1") -> "1.1.1.1"
                dnsLabel.contains("9.9.9.9") -> "9.9.9.9"
                adBlocking -> "94.140.14.14"
                else -> "1.1.1.1"
            }

            fun saveBypassPackages(updated: Set<String>) {
                bypassedPackages = updated
                prefs.edit().putStringSet(KEY_BYPASS_PACKAGES, updated).apply()
                if (tunnelState == TunnelState.CONNECTED) {
                    requestVpnAndConnect(selectedServer, resolvedDnsAddress(selectedDns), updated)
                }
            }

            KRConnectTheme(themeMode = themeMode) {
                KRConnectScreen(
                    tunnelState = tunnelState,
                    selectedServer = selectedServer,
                    adBlocking = adBlocking,
                    selectedDns = selectedDns,
                    bypassedPackages = bypassedPackages,
                    themeMode = themeMode,
                    onToggleConnection = {
                        if (tunnelState == TunnelState.CONNECTED) {
                            stopVpnService()
                        } else {
                            requestVpnAndConnect(
                                selectedServer,
                                resolvedDnsAddress(selectedDns),
                                bypassedPackages
                            )
                        }
                    },
                    onSelectServer = { server ->
                        selectedServer = server
                        requestVpnAndConnect(
                            server,
                            resolvedDnsAddress(selectedDns),
                            bypassedPackages
                        )
                    },
                    onToggleAdBlocking = { enabled ->
                        adBlocking = enabled
                        if (tunnelState == TunnelState.CONNECTED) {
                            requestVpnAndConnect(
                                selectedServer,
                                if (enabled) "94.140.14.14" else resolvedDnsAddress(selectedDns),
                                bypassedPackages
                            )
                        }
                    },
                    onSelectDns = { dns ->
                        selectedDns = dns
                        if (tunnelState == TunnelState.CONNECTED) {
                            requestVpnAndConnect(selectedServer, resolvedDnsAddress(dns), bypassedPackages)
                        }
                    },
                    onToggleBypassPackage = { pkg ->
                        val updated = if (pkg in bypassedPackages) bypassedPackages - pkg else bypassedPackages + pkg
                        saveBypassPackages(updated)
                    },
                    onBypassBdVoipApps = {
                        saveBypassPackages(bypassedPackages + SplitTunnelCatalog.defaultBypassPackages)
                    },
                    onClearBypassPackages = {
                        saveBypassPackages(emptySet())
                    },
                    onThemeModeChange = { themeMode = it }
                )
            }
        }
    }

    private fun requestVpnAndConnect(
        server: VpnServer,
        dns: String,
        bypassPackages: Set<String>
    ) {
        val intent = VpnService.prepare(this)
        if (intent != null) {
            pendingServer = server
            pendingDns = dns
            pendingBypassPackages = bypassPackages
            vpnConsentLauncher.launch(intent)
        } else {
            startVpnService(server, dns, bypassPackages)
        }
    }

    private fun startVpnService(
        server: VpnServer,
        dns: String,
        bypassPackages: Set<String>
    ) {
        val serviceIntent = Intent(this, KRConnectVpnService::class.java).apply {
            action = KRConnectVpnService.ACTION_CONNECT
            putExtra(KRConnectVpnService.EXTRA_SERVER_NAME, server.countryName)
            putExtra(KRConnectVpnService.EXTRA_DNS, dns)
            putStringArrayListExtra(
                KRConnectVpnService.EXTRA_BYPASS_PACKAGES,
                ArrayList(bypassPackages)
            )
        }
        startForegroundService(serviceIntent)
    }

    private fun stopVpnService() {
        val serviceIntent = Intent(this, KRConnectVpnService::class.java).apply {
            action = KRConnectVpnService.ACTION_DISCONNECT
        }
        startService(serviceIntent)
    }

    companion object {
        private const val PREFS_NAME = "kr_connect_prefs"
        private const val KEY_BYPASS_PACKAGES = "bypass_packages"
    }
}
