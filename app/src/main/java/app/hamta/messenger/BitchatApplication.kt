package app.hamta.messenger

import android.app.Application
import app.hamta.messenger.nostr.RelayDirectory
import app.hamta.messenger.ui.theme.ThemePreferenceManager
import app.hamta.messenger.net.ArtiTorManager

/**
 * Main application class for hamta Android
 */
class HamtaApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // Hydrate encryption-key-backed local message archive before services emit messages
        try { app.hamta.messenger.services.AppStateStore.init(this) } catch (_: Exception) { }

        // Initialize Tor first so any early network goes over Tor
        try {
            val torProvider = ArtiTorManager.getInstance()
            torProvider.init(this)
        } catch (_: Exception){}

        // Initialize relay directory (loads assets/nostr_relays.csv)
        RelayDirectory.initialize(this)

        // Initialize LocationNotesManager dependencies early so sheet subscriptions can start immediately
        try { app.hamta.messenger.nostr.LocationNotesInitializer.initialize(this) } catch (_: Exception) { }

        // Initialize favorites persistence early so MessageRouter/NostrTransport can use it on startup
        try {
            app.hamta.messenger.favorites.FavoritesPersistenceService.initialize(this)
        } catch (_: Exception) { }

        // Warm up Nostr identity to ensure npub is available for favorite notifications
        try {
            app.hamta.messenger.nostr.NostrIdentityBridge.getCurrentNostrIdentity(this)
        } catch (_: Exception) { }

        // Initialize theme preference
        ThemePreferenceManager.init(this)

        // Initialize debug preference manager (persists debug toggles)
        try { app.hamta.messenger.ui.debug.DebugPreferenceManager.init(this) } catch (_: Exception) { }

        // Initialize Geohash Registries for persistence
        try {
            app.hamta.messenger.nostr.GeohashAliasRegistry.initialize(this)
            app.hamta.messenger.nostr.GeohashConversationRegistry.initialize(this)
        } catch (_: Exception) { }

        // Initialize P2P Alias Registry for P2P peer display name persistence
        try {
            app.hamta.messenger.p2p.P2PAliasRegistry.initialize(this)
            app.hamta.messenger.p2p.P2PFavoritesRegistry.initialize(this)
        } catch (_: Exception) { }

        // Initialize mesh service preferences
        try { app.hamta.messenger.service.MeshServicePreferences.init(this) } catch (_: Exception) { }

        // Proactively start the foreground service to keep mesh alive
        try { app.hamta.messenger.service.MeshForegroundService.start(this) } catch (_: Exception) { }

        // Onboarding/service initialized above
    }
}
