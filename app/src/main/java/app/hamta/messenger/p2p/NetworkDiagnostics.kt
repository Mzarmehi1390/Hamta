package app.hamta.messenger.p2p

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import app.hamta.messenger.mesh.BluetoothMeshService
import app.hamta.messenger.nostr.NostrRelayManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Result of a single diagnostic check.
 */
data class DiagnosticCheck(
    val name: String,
    val ok: Boolean,
    val detail: String
)

/**
 * Status of one transport route.
 */
data class RouteStatus(
    val name: String,
    val enabled: Boolean,
    val connected: Boolean,
    val peerCount: Int,
    val detail: String
)

/**
 * Full network diagnostics result.
 */
data class NetworkDiagnosticsResult(
    val dns: DiagnosticCheck,
    val bootstrap: DiagnosticCheck,
    val nat: DiagnosticCheck,
    val relay: DiagnosticCheck,
    val routes: List<RouteStatus>
)

/**
 * Runs real checks against DNS, bootstrap nodes, NAT/public address and relay
 * connectivity, plus per-route status for BLE/P2P/Nostr.
 */
object NetworkDiagnostics {

    private const val TAG = "NetworkDiagnostics"
    private const val TCP_TIMEOUT_MS = 3000

    suspend fun run(
        context: Context,
        p2pTransport: P2PTransport,
        p2pConfig: P2PConfig,
        meshService: BluetoothMeshService?,
        nostrConnected: Boolean,
        relayStatus: String = "{}"
    ): NetworkDiagnosticsResult = withContext(Dispatchers.IO) {
        val dns = checkDns(p2pConfig)
        val bootstrap = checkBootstrap(p2pTransport, p2pConfig)
        val nat = checkNat(p2pTransport)
        val relay = checkRelay(p2pConfig, nostrConnected, relayStatus)
        val routes = buildRoutes(context, p2pTransport, p2pConfig, meshService, nostrConnected)
        NetworkDiagnosticsResult(dns, bootstrap, nat, relay, routes)
    }

    private fun checkDns(config: P2PConfig): DiagnosticCheck {
        val hosts = linkedSetOf<String>()
        for (addr in config.getActiveBootstrapNodes()) {
            // /dnsaddr/host/... or /ip4/ip/... or /dns4/host/...
            val parts = addr.split("/")
            for (i in parts.indices) {
                if ((parts[i] == "dnsaddr" || parts[i] == "dns4" || parts[i] == "dns6") && i + 1 < parts.size) {
                    hosts.add(parts[i + 1])
                }
            }
            // /ip4/x.x.x.x -> already an IP; treat as resolved
            if (addr.contains("/ip4/")) {
                val ip = addr.split("/").getOrNull(addr.split("/").indexOf("ip4") + 1)
                if (!ip.isNullOrBlank()) hosts.add(ip)
            }
        }
        if (hosts.isEmpty()) {
            return DiagnosticCheck("DNS", false, "No bootstrap hosts configured")
        }
        var okCount = 0
        val failed = mutableListOf<String>()
        for (host in hosts) {
            try {
                InetAddress.getByName(host)
                okCount++
            } catch (e: Exception) {
                failed.add(host)
                Log.w(TAG, "DNS resolve failed for $host: ${e.message}")
            }
        }
        val ok = okCount > 0
        val detail = if (ok) {
            "Resolved $okCount/${hosts.size} bootstrap host(s)"
        } else {
            "Failed to resolve: ${failed.joinToString()}"
        }
        return DiagnosticCheck("DNS", ok, detail)
    }

    private fun checkBootstrap(
        p2pTransport: P2PTransport,
        config: P2PConfig
    ): DiagnosticCheck {
        // Try TCP connect to any /ip4 bootstrap node on its port
        var tcpOk = 0
        val tried = mutableListOf<String>()
        for (addr in config.getActiveBootstrapNodes()) {
            if (!addr.contains("/ip4/")) continue
            val parts = addr.split("/")
            val ipIdx = parts.indexOf("ip4")
            val tcpIdx = parts.indexOf("tcp")
            val quicIdx = parts.indexOf("udp")
            val ip = if (ipIdx >= 0 && ipIdx + 1 < parts.size) parts[ipIdx + 1] else null
            val portStr = when {
                tcpIdx >= 0 && tcpIdx + 1 < parts.size -> parts[tcpIdx + 1]
                quicIdx >= 0 && quicIdx + 1 < parts.size -> parts[quicIdx + 1]
                else -> null
            }
            if (ip == null || portStr == null) continue
            val port = portStr.toIntOrNull() ?: continue
            tried.add("$ip:$port")
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress(ip, port), TCP_TIMEOUT_MS)
                }
                tcpOk++
            } catch (e: Exception) {
                Log.w(TAG, "Bootstrap TCP connect failed $ip:$port: ${e.message}")
            }
            if (tcpOk > 0) break
        }

        val nodeStatus = p2pTransport.p2pRepository.nodeStatus.value
        val peers = p2pTransport.p2pRepository.totalConnectedPeers.value
        val dht = p2pTransport.p2pRepository.getDHTStatus()
        val hasPeers = peers > 0

        val ok = tcpOk > 0 || hasPeers || nodeStatus == P2PNodeStatus.RUNNING
        val detail = buildString {
            append("TCP bootstrap reachable: $tcpOk/${tried.size}")
            if (tried.isNotEmpty()) append(" (${tried.first()})")
            append(" • node: ${nodeStatus.name.lowercase()}")
            append(" • peers: $peers")
            if (dht.isNotBlank()) append(" • dht: ${dht.take(60)}")
        }
        return DiagnosticCheck("Bootstrap", ok, detail)
    }

    private fun checkNat(p2pTransport: P2PTransport): DiagnosticCheck {
        val nodeStatus = p2pTransport.p2pRepository.nodeStatus.value
        val publicAddr = p2pTransport.p2pRepository.getMyPublicAddress()
        val ok = nodeStatus == P2PNodeStatus.RUNNING && publicAddr.isNotBlank() && publicAddr != "Not available"
        val detail = if (ok) {
            "Public address observed: $publicAddr"
        } else {
            "No public address observed (NAT/CGNAT may block direct P2P). node=${nodeStatus.name.lowercase()}"
        }
        return DiagnosticCheck("NAT", ok, detail)
    }

    private fun checkRelay(config: P2PConfig, nostrConnected: Boolean, relayStatus: String): DiagnosticCheck {
        // Report real Circuit Relay v2 status from the Go node.
        val nostrEnabled = config.nostrEnabled
        val trimmed = relayStatus.trim()
        val hasReservation = trimmed.contains("\"reserved\":true") || trimmed.contains("\"reserved\": true")
        val detail = if (hasReservation) {
            "Circuit Relay v2 reservation active"
        } else if (trimmed.isNotBlank() && trimmed != "{}") {
            "Circuit Relay v2 status: $trimmed"
        } else if (nostrEnabled && nostrConnected) {
            "Nostr relay connected (fallback path available)"
        } else if (!nostrEnabled) {
            "No relay reservation; Nostr disabled by user"
        } else {
            "No relay reservation; Nostr relay not connected"
        }
        return DiagnosticCheck("Relay", hasReservation || (nostrEnabled && nostrConnected), detail)
    }

    private fun buildRoutes(
        context: Context,
        p2pTransport: P2PTransport,
        config: P2PConfig,
        meshService: BluetoothMeshService?,
        nostrConnected: Boolean
    ): List<RouteStatus> {
        val bleEnabled = config.bleEnabled
        val blePeers = meshService?.connectionManager?.getConnectedDeviceEntries()?.size ?: 0
        val bleConnected = meshService != null && blePeers > 0
        val bleDetail = if (meshService == null) {
            "Mesh service not attached"
        } else {
            "connected peers: $blePeers"
        }

        val p2pEnabled = config.p2pEnabled
        val p2pRunning = p2pTransport.isRunning()
        val p2pPeers = p2pTransport.p2pRepository.totalConnectedPeers.value
        val p2pDetail = "node: ${p2pTransport.p2pRepository.nodeStatus.value.name.lowercase()} • peers: $p2pPeers"

        val nostrEnabled = config.nostrEnabled
        val nostrDetail = if (nostrConnected) "relay connected" else "relay not connected"

        return listOf(
            RouteStatus("BLE", bleEnabled, bleConnected, blePeers, bleDetail),
            RouteStatus("P2P", p2pEnabled, p2pRunning, p2pPeers, p2pDetail),
            RouteStatus("Nostr", nostrEnabled, nostrConnected, 0, nostrDetail)
        )
    }
}
