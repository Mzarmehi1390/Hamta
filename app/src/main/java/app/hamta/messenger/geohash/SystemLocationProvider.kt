package app.hamta.messenger.geohash

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.ActivityCompat

class SystemLocationProvider(private val context: Context) : LocationProvider {

    companion object {
        private const val TAG = "SystemLocationProvider"
    }

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    
    // Map to keep track of listeners to unregister them later
    private val activeListeners = mutableMapOf<(Location) -> Unit, LocationListener>()
    private val activeOneShotListeners = mutableMapOf<(Location?) -> Unit, LocationListener>()
    private val activeOneShotRunnables = mutableMapOf<(Location?) -> Unit, Runnable>()
    private val activeCancellationSignals = mutableListOf<android.os.CancellationSignal>()

    private fun hasLocationPermission(): Boolean {
        return ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    override fun getLastKnownLocation(callback: (Location?) -> Unit) {
        if (!hasLocationPermission()) {
            callback(null)
            return
        }

        try {
            var bestLocation: Location? = null
            val providers = locationManager.getProviders(true)
            for (provider in providers) {
                val location = locationManager.getLastKnownLocation(provider)
                if (location != null) {
                    if (bestLocation == null || location.time > bestLocation.time) {
                        bestLocation = location
                    }
                }
            }
            callback(bestLocation)
        } catch (e: Exception) {
            Log.e(TAG, "Error getting last known location: ${e.message}")
            callback(null)
        }
    }

    @SuppressLint("MissingPermission")
    override fun requestFreshLocation(callback: (Location?) -> Unit) {
        if (!hasLocationPermission()) {
            callback(null)
            return
        }

        try {
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER
            ).filter { locationManager.isProviderEnabled(it) }

            if (providers.isEmpty()) {
                Log.w(TAG, "No active location providers, falling back to last known location")
                getLastKnownLocation(callback)
                return
            }

            val delivered = java.util.concurrent.atomic.AtomicBoolean(false)
            val listeners = java.util.concurrent.CopyOnWriteArrayList<LocationListener>()
            val signals = java.util.concurrent.CopyOnWriteArrayList<android.os.CancellationSignal>()
            var timeoutRunnable: Runnable? = null

            fun finish(location: Location?) {
                if (!delivered.compareAndSet(false, true)) return
                timeoutRunnable?.let { handler.removeCallbacks(it) }
                synchronized(activeCancellationSignals) {
                    activeCancellationSignals.removeAll(signals)
                }
                for (signal in signals) {
                    try { signal.cancel() } catch (_: Exception) {}
                }
                signals.clear()
                for (listener in listeners) {
                    try { locationManager.removeUpdates(listener) } catch (_: Exception) {}
                }
                listeners.clear()
                synchronized(activeOneShotListeners) {
                    activeOneShotListeners.remove(callback)
                    activeOneShotRunnables.remove(callback)
                }
                callback(location)
            }

            val timeout = Runnable {
                Log.w(TAG, "Location request timed out")
                finish(null)
            }
            timeoutRunnable = timeout
            synchronized(activeOneShotListeners) {
                activeOneShotRunnables[callback] = timeout
            }
            handler.postDelayed(timeout, 30000L)

            // Race GPS and network providers so an indoor fix still arrives quickly without Play Services.
            for (provider in providers) {
                Log.d(TAG, "Requesting fresh location from $provider")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val signal = android.os.CancellationSignal()
                    signals.add(signal)
                    synchronized(activeCancellationSignals) {
                        activeCancellationSignals.add(signal)
                    }
                    locationManager.getCurrentLocation(
                        provider,
                        signal,
                        context.mainExecutor
                    ) { location ->
                        if (location != null) finish(location)
                    }
                } else {
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            finish(location)
                        }
                        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                        override fun onProviderEnabled(provider: String) {}
                        override fun onProviderDisabled(provider: String) {}
                    }
                    listeners.add(listener)
                    synchronized(activeOneShotListeners) {
                        activeOneShotListeners[callback] = listener
                    }
                    locationManager.requestSingleUpdate(provider, listener, android.os.Looper.getMainLooper())
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error requesting fresh location: ${e.message}")
            callback(null)
        }
    }

    @SuppressLint("MissingPermission")
    override fun requestLocationUpdates(
        intervalMs: Long,
        minDistanceMeters: Float,
        callback: (Location) -> Unit
    ) {
        if (!hasLocationPermission()) return

        try {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    callback(location)
                }
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }

            // Store the listener so we can remove it later
            synchronized(activeListeners) {
                activeListeners[callback] = listener
            }

            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            var registered = false
            
            for (provider in providers) {
                if (locationManager.isProviderEnabled(provider)) {
                    locationManager.requestLocationUpdates(
                        provider,
                        intervalMs,
                        minDistanceMeters,
                        listener
                    )
                    registered = true
                    Log.d(TAG, "Registered updates for $provider")
                }
            }
            
            if (!registered) {
                Log.w(TAG, "No providers enabled for continuous updates")
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error requesting location updates: ${e.message}")
        }
    }

    override fun removeLocationUpdates(callback: (Location) -> Unit) {
        try {
            val listener = synchronized(activeListeners) {
                activeListeners.remove(callback)
            }
            
            if (listener != null) {
                locationManager.removeUpdates(listener)
                Log.d(TAG, "Removed location updates")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error removing updates: ${e.message}")
        }
    }

    override fun cancel() {
        try {
            // Cancel continuous updates
            synchronized(activeListeners) {
                for ((_, listener) in activeListeners) {
                    try { locationManager.removeUpdates(listener) } catch (_: Exception) {}
                }
                activeListeners.clear()
            }

            // Cancel one-shot requests
            synchronized(activeCancellationSignals) {
                for (signal in activeCancellationSignals) {
                    try { signal.cancel() } catch (_: Exception) {}
                }
                activeCancellationSignals.clear()
            }
            synchronized(activeOneShotListeners) {
                for ((_, listener) in activeOneShotListeners) {
                    try { locationManager.removeUpdates(listener) } catch (_: Exception) {}
                }
                activeOneShotListeners.clear()
                
                for ((_, runnable) in activeOneShotRunnables) {
                    handler.removeCallbacks(runnable)
                }
                activeOneShotRunnables.clear()
            }
            Log.d(TAG, "Cancelled all system location requests")
        } catch (e: Exception) {
            Log.e(TAG, "Error cancelling system provider: ${e.message}")
        }
    }
}
