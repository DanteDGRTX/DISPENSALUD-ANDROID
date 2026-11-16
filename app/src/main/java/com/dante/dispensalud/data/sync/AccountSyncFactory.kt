package com.dante.dispensalud.data.sync

import com.dante.dispensalud.domain.auth.ProfilePreferences
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Singleton
class AccountSyncFactory @Inject constructor(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    internal val profiles: ProfilePreferences,
    private val lifecycle: ForegroundSyncLifecycle,
    private val clock: Clock,
    private val http: OkHttpClient,
) {
    internal fun create(uid: String, journal: SyncJournal, allowed: () -> Boolean): AccountSyncController {
        val project = requireNotNull(firestore.app.options.projectId)
        check(project == "dispensalud-130f5") { "Proyecto de sincronización inesperado" }
        val remote = FirestoreRestTransport(uid, project, FirebaseSyncTokens(auth, uid, allowed), http)
        return AccountSyncController(uid, journal, remote, allowed, lifecycle.foreground, profiles, clock)
    }
}
