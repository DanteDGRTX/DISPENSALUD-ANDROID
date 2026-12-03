package com.dante.dispensalud.data.sync

import com.dante.dispensalud.domain.auth.ProfilePreferences
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.OkHttpClient
import okhttp3.HttpUrl

@Singleton
class AccountSyncFactory private constructor(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    internal val profiles: ProfilePreferences,
    private val lifecycle: ForegroundSyncLifecycle,
    private val clock: Clock,
    private val http: OkHttpClient,
    private val emulator: HttpUrl?,
) {
    @Inject constructor(auth: FirebaseAuth, firestore: FirebaseFirestore, profiles: ProfilePreferences,
        lifecycle: ForegroundSyncLifecycle, clock: Clock, http: OkHttpClient
    ) : this(auth, firestore, profiles, lifecycle, clock, http, null)

    companion object {
        /** Explicit local integration only; normal Hilt construction always uses production. */
        internal fun forLocalEmulator(auth: FirebaseAuth, firestore: FirebaseFirestore,
            profiles: ProfilePreferences, lifecycle: ForegroundSyncLifecycle, clock: Clock,
            http: OkHttpClient, endpoint: HttpUrl
        ): AccountSyncFactory {
            require(com.dante.dispensalud.BuildConfig.DEBUG)
            require(auth.app === firestore.app && firestore.app.options.projectId == "demo-dispensalud-web")
            require(endpoint.scheme == "http" && endpoint.host == "127.0.0.1" && endpoint.port == 8089 &&
                endpoint.encodedPath == "/" && endpoint.query == null && endpoint.fragment == null &&
                endpoint.username.isEmpty() && endpoint.password.isEmpty())
            return AccountSyncFactory(auth, firestore, profiles, lifecycle, clock, http, endpoint)
        }
    }
    internal fun create(
        uid: String,
        journal: SyncJournal,
        allowed: () -> Boolean,
        afterSync: (suspend () -> Unit)? = null,
        extraPendingCount: () -> Int = { 0 },
    ): AccountSyncController {
        val project = requireNotNull(firestore.app.options.projectId)
        check(project == if (emulator == null) "dispensalud-130f5" else "demo-dispensalud-web") { "Proyecto de sincronización inesperado" }
        val tokens = FirebaseSyncTokens(auth, uid, allowed)
        val remote = if (emulator == null) FirestoreRestTransport(uid, project, tokens, http)
            else FirestoreRestTransport(uid, project, tokens, http, emulator)
        return AccountSyncController(
            uid,
            journal,
            remote,
            allowed,
            lifecycle.foreground,
            profiles,
            clock,
            afterSync = afterSync,
            extraPendingCount = extraPendingCount,
        )
    }

    internal fun createElderPatientRemote(uid: String, allowed: () -> Boolean): ElderPatientRemoteSource {
        val project = requireNotNull(firestore.app.options.projectId)
        check(project == if (emulator == null) "dispensalud-130f5" else "demo-dispensalud-web") { "Proyecto de sincronización inesperado" }
        val tokens = FirebaseSyncTokens(auth, uid, allowed)
        return if (emulator == null) FirestoreElderPatientRemote(uid, project, tokens, http)
            else FirestoreElderPatientRemote(uid, project, tokens, http, emulator)
    }
}
