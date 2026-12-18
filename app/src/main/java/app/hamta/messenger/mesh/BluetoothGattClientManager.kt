package app.hamta.messenger.mesh

import android.bluetooth.*
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.ParcelUuid
import android.util.Log
import app.hamta.messenger.protocol.HamtaPacket
import app.hamta.messenger.util.AppConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Job
import app.hamta.messenger.ui.debug.DebugSettingsManager
import app.hamta.messenger.ui.debug.DebugScanResult

/**
 * Manages GATT client operations, scanning, and client-side connections
 */
class BluetoothGattClientManager(
    private val context: Context,
    private val connectionScope: CoroutineScope,
    private val connectionTracker: BluetoothConnectionTracker,
    private val permissionManager: BluetoothPermissionManager,
    private val powerManager: PowerManager,
    private val delegate: BluetoothConnectionManagerDelegate?,
    private val myPeerID: String = ""
) {
    
    companion object {
        private const val TAG = "BluetoothGattClientManager"
    }
    
    // Core Bluetooth components
    private val bluetoothManager: BluetoothManager = 
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager.adapter
    private val bleScanner: BluetoothLeScanner? = bluetoothAdapter?.bluetoothLeScanner
    
    /**
     * Public: Connect to a device by MAC address (for debug UI)
     */
    fun connectToAddress(deviceAddress: String): Boolean {
        val device = bluetoothAdapter?.getRemoteDevice(deviceAddress)
        return if (device != null) {
            val rssi = connectionTracker.getBestRSSI(deviceAddress) ?: -50
            connectToDevice(device, rssi)
            true
        } else {
            Log.w(TAG, "connectToAddress: No device for $deviceAddress")
            false
        }
    }

    // Scan management
    private var scanCallback: ScanCallback? = null
    private var scanRetryJob: Job? = null

    // In-flight client connections by MAC address (watchdog / cleanup)
    private val connectingGatts = ConcurrentHashMap<String, BluetoothGatt>()
    
    // Scan rate limiting to prevent "scanning too frequently" errors
    private var lastScanStartTime = 0L
    private var lastScanStopTime = 0L
    private var isCurrentlyScanning = false
    private val scanRateLimit = 1500L // Minimum 1.5 seconds between scan start attempts
    
    // RSSI monitoring state
    private var rssiMonitoringJob: Job? = null
    
    // State management
    private var isActive = false
    
    /**
     * Start client manager
     */
    fun start(): Boolean {
        // Respect debug setting
        try {
            if (!app.hamta.messenger.ui.debug.DebugSettingsManager.getInstance().gattClientEnabled.value) {
                Log.i(TAG, "Client start skipped: GATT Client disabled in debug settings")
                return false
            }
        } catch (_: Exception) { }

        if (isActive) {
            Log.d(TAG, "GATT client already active; ensuring scan is running")
            if (!isCurrentlyScanning) {
                connectionScope.launch { startScanning() }
            }
            return true
        }
        if (!permissionManager.hasBluetoothPermissions()) {
            Log.e(TAG, "Missing Bluetooth permissions")
            return false
        }
        
        if (bluetoothAdapter?.isEnabled != true) {
            Log.e(TAG, "Bluetooth is not enabled")
            return false
        }
        
        if (bleScanner == null) {
            Log.e(TAG, "BLE scanner not available")
            return false
        }
        
        isActive = true
        
        connectionScope.launch {
            // Always start scanning immediately; power mode controls scan settings/duty cycle
            startScanning()
            
            // Start RSSI monitoring
            startRSSIMonitoring()
        }
        
        return true
    }
    
    /**
     * Stop client manager
     */
    fun stop() {
        scanRetryJob?.cancel()
        scanRetryJob = null
        val wasActive = isActive
        isActive = false

        // Stop scanning synchronously so a following start() cannot race with stale cleanup.
        stopScanning()
        stopRSSIMonitoring()

        if (!wasActive && connectingGatts.isEmpty()) {
            Log.i(TAG, "GATT client manager stopped (already inactive)")
            return
        }

        // Snapshot in-flight state, then disconnect/close old GATT handles off the caller thread.
        val conns = try {
            connectionTracker.getConnectedDevices().values.filter { it.isClient && it.gatt != null }.map { it.gatt }
        } catch (_: Exception) {
            emptyList()
        }
        val inFlight = connectingGatts.values.toList()
        connectingGatts.clear()

        connectionScope.launch {
            conns.forEach { gatt -> runCatching { gatt?.disconnect() } }
            inFlight.forEach { gatt ->
                runCatching { gatt.disconnect() }
                runCatching { gatt.close() }
            }
            Log.i(TAG, "GATT client manager stopped")
        }
    }
    
    /**
     * Handle scan state changes from power manager
     */
    fun onScanStateChanged(shouldScan: Boolean) {
        val enabled = try { app.hamta.messenger.ui.debug.DebugSettingsManager.getInstance().gattClientEnabled.value } catch (_: Exception) { true }
        if (shouldScan && enabled) {
            startScanning()
        } else {
            stopScanning()
        }
    }
    
    /**
     * Start periodic RSSI monitoring for all client connections
     */
    private fun startRSSIMonitoring() {
        rssiMonitoringJob?.cancel()
        rssiMonitoringJob = connectionScope.launch {
            while (isActive) {
                try {
                    // Request RSSI from all client connections
                    val connectedDevices = connectionTracker.getConnectedDevices()
                    connectedDevices.values.filter { it.isClient && it.gatt != null }.forEach { deviceConn ->
                        try {
                            Log.d(TAG, "Requesting RSSI from ${deviceConn.device.address}")
                            deviceConn.gatt?.readRemoteRssi()
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to request RSSI from ${deviceConn.device.address}: ${e.message}")
                        }
                    }
                    delay(AppConstants.Mesh.RSSI_UPDATE_INTERVAL_MS)
                } catch (e: Exception) {
                    Log.w(TAG, "Error in RSSI monitoring: ${e.message}")
                    delay(AppConstants.Mesh.RSSI_UPDATE_INTERVAL_MS)
                }
            }
        }
    }
    
    /**
     * Stop RSSI monitoring
     */
    private fun stopRSSIMonitoring() {
        rssiMonitoringJob?.cancel()
        rssiMonitoringJob = null
    }
    
    /**
     * Schedule a delayed scan retry (cancels any previous pending retry)
     */
    private fun scheduleScanRetry(delayMs: Long) {
        val enabled = try { app.hamta.messenger.ui.debug.DebugSettingsManager.getInstance().gattClientEnabled.value } catch (_: Exception) { true }
        if (!isActive || !enabled) return
        scanRetryJob?.cancel()
        scanRetryJob = connectionScope.launch {
            delay(delayMs)
            if (isActive && !isCurrentlyScanning) {
                startScanning()
            }
        }
    }

    /**
     * Start scanning with rate limiting
     */
    @Suppress("DEPRECATION")
    private fun startScanning() {
        // Respect debug setting
        val enabled = try { app.hamta.messenger.ui.debug.DebugSettingsManager.getInstance().gattClientEnabled.value } catch (_: Exception) { true }
        if (!permissionManager.hasBluetoothPermissions() || bleScanner == null || !isActive || !enabled) return
        
        // Rate limit scan starts to prevent "scanning too frequently" errors
        val currentTime = System.currentTimeMillis()
        if (isCurrentlyScanning) {
            Log.d(TAG, "Scan already in progress, skipping start request")
            return
        }
        
        val timeSinceLastStart = currentTime - lastScanStartTime
        if (timeSinceLastStart < scanRateLimit) {
            val remainingWait = scanRateLimit - timeSinceLastStart
            Log.w(TAG, "Scan rate limited: need to wait ${remainingWait}ms before starting scan")
            
            // Schedule delayed scan start
            scheduleScanRetry(remainingWait)
            return
        }
        
        val scanFilter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(AppConstants.Mesh.Gatt.SERVICE_UUID))
            .build()
        
        val scanFilters = listOf(scanFilter) 
        
        Log.d(TAG, "Starting BLE scan with target service UUID: ${AppConstants.Mesh.Gatt.SERVICE_UUID}")
        
        scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                // Log.d(TAG, "Scan result received: ${result.device.address}")
                handleScanResult(result)
            }
            
            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                Log.d(TAG, "Batch scan results received: ${results.size} devices")
                results.forEach { result ->
                    handleScanResult(result)
                }
            }
            
            override fun onScanFailed(errorCode: Int) {
                Log.e(TAG, "Scan failed: $errorCode")
                isCurrentlyScanning = false
                lastScanStopTime = System.currentTimeMillis()
                scanCallback = null
                
                val retryDelay = when (errorCode) {
                    1 -> 1500L  // SCAN_FAILED_ALREADY_STARTED
                    2 -> 3000L  // SCAN_FAILED_APPLICATION_REGISTRATION_FAILED
                    3 -> 1500L  // SCAN_FAILED_INTERNAL_ERROR
                    4 -> 5000L  // SCAN_FAILED_FEATURE_UNSUPPORTED
                    5 -> 3000L  // SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES
                    6 -> 2000L  // SCAN_FAILED_SCANNING_TOO_FREQUENTLY
                    else -> 2000L
                }
                Log.w(TAG, "Scan failed (code $errorCode), retrying in ${retryDelay}ms")
                scheduleScanRetry(retryDelay)
            }
        }
        
        try {
            lastScanStartTime = currentTime
            isCurrentlyScanning = true
            
            bleScanner.startScan(scanFilters, powerManager.getScanSettings(), scanCallback)
            Log.d(TAG, "BLE scan started successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Exception starting scan: ${e.message}")
            isCurrentlyScanning = false
            scanCallback = null
            scheduleScanRetry(1500L)
        }
    }
    
    /**
     * Stop scanning
     */
    @Suppress("DEPRECATION")
    private fun stopScanning() {
        scanRetryJob?.cancel()
        scanRetryJob = null
        if (!permissionManager.hasBluetoothPermissions() || bleScanner == null) {
            isCurrentlyScanning = false
            scanCallback = null
            return
        }
        
        if (isCurrentlyScanning) {
            try {
                scanCallback?.let { 
                    bleScanner.stopScan(it)
                    Log.d(TAG, "BLE scan stopped successfully")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping scan: ${e.message}")
            }
            
            isCurrentlyScanning = false
            lastScanStopTime = System.currentTimeMillis()
        }
        scanCallback = null
    }
    
    /**
     * Handle scan result and initiate connection if appropriate
     */
    private fun handleScanResult(result: ScanResult) {
        val device = result.device
        val rssi = result.rssi
        val deviceAddress = device.address
        val scanRecord = result.scanRecord

        // Try to extract peerID from Service Data (if available) for stable identity
        val serviceData = scanRecord?.getServiceData(ParcelUuid(AppConstants.Mesh.Gatt.SERVICE_UUID))

        // CRITICAL: Only process devices that advertise our service UUID or service data
        val hasOurService = scanRecord?.serviceUuids?.any { it.uuid == AppConstants.Mesh.Gatt.SERVICE_UUID } == true ||
            serviceData != null
        if (!hasOurService) {
            return
        }

        val peerID = if (serviceData != null && serviceData.size >= 8) {
            serviceData.joinToString("") { "%02x".format(it) }
        } else {
            null
        }

        if (peerID == null) {
            // Wait for the scan response that carries the advertiser's peerID.
            // Without it the deterministic role check below cannot run, so both
            // phones dial each other and replace the link in an endless loop.
            Log.d(TAG, "Scan result from $deviceAddress has no peerID yet; waiting for scan response")
            return
        }

        // Already linked to this peer (either as client, or as server once its
        // announce mapped the address)? Then never dial a second link.
        if (connectionTracker.isPeerConnected(peerID) ||
            connectionTracker.addressPeerMap.containsValue(peerID)) {
            Log.d(TAG, "Deduplication: Peer $peerID is already connected (ignoring $deviceAddress)")
            return
        }

        // Deterministic initiator: only the peer with the smaller ID dials out, the
        // other one advertises and accepts. Without this both phones connect to each
        // other in turn, each new link replacing the previous one in a loop.
        if (myPeerID.isNotEmpty() && myPeerID.compareTo(peerID, ignoreCase = true) >= 0) {
            return
        }

        // Log.d(TAG, "Received scan result from $deviceAddress - already connected: ${connectionTracker.isDeviceConnected(deviceAddress)}")
        
        // Store RSSI from scan results for later use (especially for server connections)
        connectionTracker.updateScanRSSI(deviceAddress, rssi)

        // Publish scan result to debug UI buffer
        try {
            DebugSettingsManager.getInstance().addScanResult(
                DebugScanResult(
                    deviceName = device.name,
                    deviceAddress = deviceAddress,
                    rssi = rssi,
                    peerID = peerID // Use the discovered peerID if available
                )
            )
        } catch (_: Exception) { }
        
        // Power-aware RSSI filtering
        if (rssi < powerManager.getRSSIThreshold()) {
            Log.d(TAG, "Skipping device $deviceAddress due to weak signal: $rssi < ${powerManager.getRSSIThreshold()}")
            // Even if we skip connecting, still publish scan result to debug UI
            try {
                DebugSettingsManager.getInstance().addScanResult(
                    DebugScanResult(
                        deviceName = device.name,
                        deviceAddress = deviceAddress,
                        rssi = rssi,
                        peerID = peerID
                    )
                )
            } catch (_: Exception) { }
            return
        }
        
        // Check if already connected OR already attempting to connect
        if (connectionTracker.isDeviceConnected(deviceAddress) || connectingGatts.containsKey(deviceAddress)) {
            return
        }
        
        // Check if connection attempt is allowed
        if (!connectionTracker.isConnectionAttemptAllowed(deviceAddress)) {
            Log.d(TAG, "Connection to $deviceAddress not allowed due to recent attempts")
            return
        }
        
        // Check if connection limit is reached
        val dbg = try { app.hamta.messenger.ui.debug.DebugSettingsManager.getInstance() } catch (_: Exception) { null }
        val maxOverall = dbg?.maxConnectionsOverall?.value ?: powerManager.getMaxConnections()
        val maxClient = dbg?.maxClientConnections?.value ?: maxOverall

        if (!connectionTracker.canConnectAsClient(maxOverall, maxClient)) {
            Log.d(TAG, "Client connection limit reached (overall: $maxOverall, client: $maxClient)")
            return
        }
        
        // Add pending connection and start connection
        if (connectionTracker.addPendingConnection(deviceAddress)) {
            connectToDevice(device, rssi, peerID)
        }
    }
    
    /**
     * Connect to a device as GATT client
     */
    @Suppress("DEPRECATION")
    private fun connectToDevice(device: BluetoothDevice, rssi: Int, peerID: String? = null) {
        if (!permissionManager.hasBluetoothPermissions()) return

        val deviceAddress = device.address
        Log.i(TAG, "Connecting to hamta device: $deviceAddress (peerID: $peerID)")

        // Drop any previous in-flight GATT for this address to avoid leaked connections
        connectingGatts.remove(deviceAddress)?.let { previous ->
            try { previous.disconnect() } catch (_: Exception) { }
            try { previous.close() } catch (_: Exception) { }
        }

        var connectionTimeoutJob: Job? = null
        var mtuRetried = false
        
        val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                Log.d(TAG, "Client: Connection state change - Device: $deviceAddress, Status: $status, NewState: $newState")

                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    Log.i(TAG, "Client: Successfully connected to $deviceAddress. Requesting MTU...")
                    // Ask for a short connection interval right away so each
                    // confirmed frame is fast (media and text both go faster),
                    // then request a larger MTU before any data transfer.
                    connectionScope.launch {
                        try {
                            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                        } catch (_: Exception) { }
                        delay(30)
                        try {
                            gatt.requestMtu(517)
                        } catch (e: Exception) {
                            Log.w(TAG, "Client: Failed to request MTU for $deviceAddress: ${e.message}")
                        }
                    }
                } else {
                    // Any non-success status or disconnection must clean up state, otherwise this
                    // address stays "pending" and blocks future discovery/reconnection attempts.
                    if (newState == BluetoothProfile.STATE_DISCONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                        Log.d(TAG, "Client: Cleanly disconnected from $deviceAddress")
                    } else {
                        Log.w(TAG, "Client: Connection failed/disconnected for $deviceAddress (status=$status, newState=$newState)")
                        if (status == 147) {
                            Log.e(TAG, "Client: Connection establishment failed (status 147) for $deviceAddress")
                        }
                    }

                    connectionTimeoutJob?.cancel()
                    connectionTimeoutJob = null
                    BleFrameFlowControl.onDisconnected(deviceAddress)
                    removeConnectingGatt(deviceAddress, gatt)
                    connectionTracker.cleanupDeviceConnection(deviceAddress)
                    connectionTracker.removePendingConnection(deviceAddress)
                    connectionTracker.noteConnectionEnded(deviceAddress)

                    // Notify higher layers about device disconnection to update direct flags
                    delegate?.onDeviceDisconnected(gatt.device)

                    connectionScope.launch {
                        delay(500) // CLEANUP_DELAY
                        try {
                            gatt.close()
                        } catch (e: Exception) {
                            Log.w(TAG, "Error closing GATT: ${e.message}")
                        }
                    }
                }
            }
            
            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                val address = gatt.device.address
                Log.i(TAG, "Client: MTU changed for $address to $mtu with status $status")

                if (status != BluetoothGatt.GATT_SUCCESS) {
                    if (!mtuRetried) {
                        // Some stacks reject 517. Try a safer value once.
                        mtuRetried = true
                        try { gatt.requestMtu(247) } catch (_: Exception) { }
                        return
                    }
                    // Without an MTU large enough for our fragments the link is
                    // useless for media, so drop it (cooldown avoids a tight loop).
                    Log.w(TAG, "MTU negotiation failed for $address; dropping connection")
                    cleanupFailedConnection(gatt, address)
                    return
                }

                connectionTimeoutJob?.cancel()
                connectionTimeoutJob = null

                val deviceConn = BluetoothConnectionTracker.DeviceConnection(
                    device = gatt.device,
                    gatt = gatt,
                    rssi = rssi,
                    isClient = true,
                    peerID = peerID, // Store the peerID discovered during scan
                    mtu = mtu
                )
                connectionTracker.addDeviceConnection(address, deviceConn)
                removeConnectingGatt(address, gatt)

                try {
                    gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                } catch (_: Exception) { }

                try {
                    gatt.discoverServices()
                } catch (e: Exception) {
                    Log.w(TAG, "Client: Failed to start service discovery for $address: ${e.message}")
                    cleanupFailedConnection(gatt, address)
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {                
                val address = gatt.device.address
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    val service = gatt.getService(AppConstants.Mesh.Gatt.SERVICE_UUID)
                    if (service != null) {
                        val characteristic = service.getCharacteristic(AppConstants.Mesh.Gatt.CHARACTERISTIC_UUID)
                        if (characteristic != null) {
                            connectionTracker.getDeviceConnection(address)?.let { deviceConn ->
                                val updatedConn = deviceConn.copy(characteristic = characteristic)
                                connectionTracker.updateDeviceConnection(address, updatedConn)
                                Log.d(TAG, "Client: Updated device connection with characteristic for $address")
                            }
                            
                            gatt.setCharacteristicNotification(characteristic, true)
                            val descriptor = characteristic.getDescriptor(AppConstants.Mesh.Gatt.DESCRIPTOR_UUID)
                            if (descriptor != null) {
                                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                                gatt.writeDescriptor(descriptor)
                                
                                connectionScope.launch {
                                    delay(80)
                                    Log.i(TAG, "Client: Connection setup complete for $address")
                                    delegate?.onDeviceConnected(gatt.device)
                                }
                            } else {
                                Log.e(TAG, "Client: CCCD descriptor not found for $address")
                                cleanupFailedConnection(gatt, address)
                            }
                        } else {
                            Log.e(TAG, "Client: Required characteristic not found for $address")
                            cleanupFailedConnection(gatt, address)
                        }
                    } else {
                        Log.e(TAG, "Client: Required service not found for $address")
                        cleanupFailedConnection(gatt, address)
                    }
                } else {
                    Log.e(TAG, "Client: Service discovery failed with status $status for $address")
                    cleanupFailedConnection(gatt, address)
                }
            }
            
            @Suppress("DEPRECATION")
            override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                // Wake the fragment sender waiting for this frame.
                BleFrameFlowControl.onFrameCompleted(gatt.device.address, status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                val value = characteristic.value
                Log.d(TAG, "Client: Received packet from ${gatt.device.address}, size: ${value.size} bytes")
                val packet = HamtaPacket.fromBinaryData(value)
                if (packet != null) {
                    val peerID = packet.senderID.take(8).toByteArray().joinToString("") { "%02x".format(it) }
                    Log.d(TAG, "Client: Parsed packet type ${packet.type} from $peerID")
                    delegate?.onPacketReceived(packet, peerID, gatt.device)
                } else {
                    Log.w(TAG, "Client: Failed to parse packet from ${gatt.device.address}, size: ${value.size} bytes")
                    Log.w(TAG, "Client: Packet data: ${value.joinToString(" ") { "%02x".format(it) }}")
                }
            }
            
            override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
                val deviceAddress = gatt.device.address
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    Log.d(TAG, "Client: RSSI updated for $deviceAddress: $rssi dBm")
                    
                    // Update the connection tracker with new RSSI value
                    connectionTracker.getDeviceConnection(deviceAddress)?.let { deviceConn ->
                        val updatedConn = deviceConn.copy(rssi = rssi)
                        connectionTracker.updateDeviceConnection(deviceAddress, updatedConn)
                    }
                } else {
                    Log.w(TAG, "Client: Failed to read RSSI for $deviceAddress, status: $status")
                }
            }
        }
        
        try {
            Log.d(TAG, "Client: Attempting GATT connection to $deviceAddress with autoConnect=false")
            val gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            if (gatt == null) {
                Log.e(TAG, "connectGatt returned null for $deviceAddress")
                connectionTracker.removePendingConnection(deviceAddress)
            } else {
                connectingGatts[deviceAddress] = gatt
                Log.d(TAG, "Client: GATT connection initiated successfully for $deviceAddress")

                // Watchdog: if the connection never becomes ready, clean up so discovery can retry
                connectionTimeoutJob = connectionScope.launch {
                    delay(15_000)
                    if (connectingGatts[deviceAddress] === gatt && !connectionTracker.isDeviceConnected(deviceAddress)) {
                        Log.w(TAG, "Client: Connection attempt timed out for $deviceAddress")
                        BleFrameFlowControl.onDisconnected(deviceAddress)
                        removeConnectingGatt(deviceAddress, gatt)
                        connectionTracker.cleanupDeviceConnection(deviceAddress)
                        connectionTracker.removePendingConnection(deviceAddress)
                        connectionTracker.noteConnectionEnded(deviceAddress)
                        delegate?.onDeviceDisconnected(device)
                        try { gatt.disconnect() } catch (_: Exception) { }
                        try { gatt.close() } catch (_: Exception) { }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Client: Exception connecting to $deviceAddress: ${e.message}")
            connectionTracker.removePendingConnection(deviceAddress)
        }
    }

    private fun removeConnectingGatt(deviceAddress: String, gatt: BluetoothGatt) {
        if (connectingGatts[deviceAddress] === gatt) {
            connectingGatts.remove(deviceAddress)
        }
    }

    private fun cleanupFailedConnection(gatt: BluetoothGatt, deviceAddress: String) {
        removeConnectingGatt(deviceAddress, gatt)
        connectionTracker.cleanupDeviceConnection(deviceAddress)
        connectionTracker.removePendingConnection(deviceAddress)
        connectionTracker.noteConnectionEnded(deviceAddress)
        try { gatt.disconnect() } catch (_: Exception) { }
        connectionScope.launch {
            delay(300)
            try { gatt.close() } catch (_: Exception) { }
        }
    }
    
    /**
     * Restart scanning for power mode changes
     */
    fun restartScanning() {
        // Respect debug setting
        val enabled = try { app.hamta.messenger.ui.debug.DebugSettingsManager.getInstance().gattClientEnabled.value } catch (_: Exception) { true }
        if (!isActive || !enabled) return
        
        connectionScope.launch {
            stopScanning()
            delay(300) // Short delay to avoid scan rate limiting
            
            if (isActive && enabled) {
                startScanning()
            }
        }
    }
} 
