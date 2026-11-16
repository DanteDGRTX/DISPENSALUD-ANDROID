package com.dante.dispensalud

import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.sync.*
import com.dante.dispensalud.data.sync.*
import com.dante.dispensalud.viewmodel.AccountWorkspaceState
import com.dante.dispensalud.viewmodel.AccountWorkspaceViewModel
import com.google.firebase.auth.FirebaseAuth
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import java.io.IOException
import java.util.concurrent.TimeUnit
import android.graphics.Bitmap
import android.provider.Settings
import okhttp3.OkHttpClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Diagnóstico opt-in de una sesión real que el usuario ya inició. No crea ni autentica cuentas. */
@RunWith(AndroidJUnit4::class)
class RealSyncProbeTest {
    @Test fun inspectExistingVerifiedSession() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        // Evita ejecutar esta prueba al lanzar por defecto el resto de la suite.
        org.junit.Assume.assumeTrue(arguments.getString("realSyncProbe") == "true")
        val label = arguments.getString("label", "snapshot").also { require(it.matches(Regex("[A-Za-z0-9_-]{1,64}"))) }
        val requireSynced = arguments.getString("requireSynced", "true") == "true"
        val mode = arguments.getString("mode", "snapshot").also {
            require(it in setOf("snapshot", "create-fixture", "local-update", "remote-update", "offline-update"))
        }
        val fixtureId = arguments.getString("fixtureId", "").also { if(it.isNotEmpty()) require(it.matches(Regex("real-sync-[A-Za-z0-9_-]{1,60}"))) }
        if(mode != "snapshot") {
            require(fixtureId.isNotEmpty() && !arguments.getString("expectedAccountFingerprint").isNullOrBlank()) {
                "Las mutaciones requieren fixture exclusivo y huella de cuenta esperada"
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            lateinit var workspace: AccountWorkspaceViewModel
            activity.onActivity { workspace = ViewModelProvider(it)[AccountWorkspaceViewModel::class.java] }
            val ready = withTimeoutOrNull(30_000) { workspace.state.first { it is AccountWorkspaceState.Ready || it is AccountWorkspaceState.Error } }
            check(ready is AccountWorkspaceState.Ready) { "Se requiere una sesión verificada iniciada por el usuario" }
            val user = requireNotNull(FirebaseAuth.getInstance().currentUser)
            check(user.isEmailVerified && ready.session.uid == user.uid)
            val sync = requireNotNull(ready.session.sync)
            val fingerprint = MessageDigest.getInstance("SHA-256").digest(user.uid.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            arguments.getString("expectedAccountFingerprint")?.let { check(it == fingerprint) { "La cuenta cambió; no se modifica ningún registro" } }
            suspend fun round() {
                val previous = sync.state.value
                var started = false
                sync.requestSync()
                withTimeoutOrNull(35_000) {
                    sync.state.first {
                        if(it.status == SyncStatus.SYNCING) started = true
                        (it.status == SyncStatus.SYNCED && it.lastSuccessMillis != previous.lastSuccessMillis) ||
                            (it.status == SyncStatus.ERROR && (started || it != previous))
                    }
                }
            }
            suspend fun settled() = withTimeoutOrNull(35_000) {
                sync.state.first { it.status == SyncStatus.SYNCED || it.status == SyncStatus.ERROR }
            } ?: sync.state.value
            suspend fun fixture(): Treatment = (ready.session.treatments.observeAll().first() as AppResult.Success).data
                .single { it.id == "$fixtureId-treatment" }.also {
                    check(it.patientId == fixtureId && it.medicamento.startsWith("PRUEBA SYNC")) { "Solo se permite modificar el registro ficticio de esta prueba" }
                }
            round()
            val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).retryOnConnectionFailure(false)
                .followRedirects(false).followSslRedirects(false).build()
            val cloud = FirestoreRestTransport(user.uid, "dispensalud-130f5",
                FirebaseSyncTokens(FirebaseAuth.getInstance(), user.uid) { ready.session.isActive }, client)
            val details = JSONObject().put("mode", mode)
            try {
                if(mode != "snapshot") check(settled().status == SyncStatus.SYNCED) { "Primero debe completarse la ronda inicial sin error" }
                when(mode) {
                    "snapshot" -> Unit
                    "create-fixture" -> {
                        check(fixtureId.isNotEmpty())
                        val existing = (ready.session.patients.observeAll().first() as AppResult.Success).data.find { it.id == fixtureId }
                        if(existing == null) check(ready.session.patients.create(Patient(fixtureId,
                            "PRUEBA SYNC Pixel 16NOV",30,notas="Registro ficticio de validacion tecnica; sin uso clinico",
                            contactoEmergencia="Contacto ficticio; no contactar")) is AppResult.Success)
                        else check(existing.nombre.startsWith("PRUEBA SYNC"))
                        val old = (ready.session.treatments.observeAll().first() as AppResult.Success).data.find { it.id == "$fixtureId-treatment" }
                        if(old == null) check(ready.session.treatments.create(Treatment("$fixtureId-treatment",fixtureId,
                            "PRUEBA SYNC - sin medicamento real","PRUEBA TECNICA inicial",listOf(LocalTime.of(8,0)),1,
                            LocalDate.of(2026,11,16),activo=false)) is AppResult.Success)
                        else fixture()
                        round()
                    }
                    "local-update" -> {
                        check(ready.session.treatments.update(fixture().copy(dosis="PRUEBA TECNICA Pixel a Firestore")) is AppResult.Success)
                        round()
                    }
                    "remote-update" -> {
                        val old = cloud.list(SyncCollection.TREATMENTS).single { it.id == "$fixtureId-treatment" }
                        val value = fixture().copy(dosis="PRUEBA TECNICA Firestore a Pixel")
                        val confirmed = cloud.put(SyncRecord(SyncCollection.TREATMENTS.path,old.id,SyncCodec.treatment(value),false,
                            UUID.randomUUID().toString(),old.version,old.updateTime))
                        details.put("remoteWriteRevision",confirmed.version)
                        round()
                        check(fixture().dosis == value.dosis) { "La descarga no aplicó la edición remota" }
                    }
                    "offline-update" -> {
                        val before = cloud.list(SyncCollection.TREATMENTS).single { it.id == "$fixtureId-treatment" }
                        val context = InstrumentationRegistry.getInstrumentation().targetContext
                        val wifi = Settings.Global.getInt(context.contentResolver,"wifi_on",1) != 0
                        val data = Settings.Global.getInt(context.contentResolver,"mobile_data",1) != 0
                        fun shell(command: String) {
                            android.os.ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command))
                                .use { it.readBytes() }
                        }
                        try {
                            shell("svc wifi disable"); shell("svc data disable")
                            var disconnected = false
                            for(attempt in 0..3) {
                                try { cloud.list(SyncCollection.PATIENTS); delay(300) }
                                catch(e:IOException) { disconnected=true; break }
                            }
                            check(disconnected) { "No se confirmó la pérdida de conexión; no se declara prueba offline" }
                            check(ready.session.treatments.update(fixture().copy(dosis="PRUEBA TECNICA pendiente sin conexion")) is AppResult.Success)
                            sync.requestSync()
                            withTimeoutOrNull(30_000) { sync.state.first { it.status == SyncStatus.ERROR && it.pendingCount > 0 } }
                            details.put("offlinePending",sync.state.value.pendingCount).put("offlineError",sync.state.value.error?.name)
                            check(sync.state.value.pendingCount > 0)
                        } finally {
                            if(wifi) shell("svc wifi enable")
                            if(data) shell("svc data enable")
                        }
                        var connected = false
                        for(attempt in 0..6) {
                            try { cloud.list(SyncCollection.PATIENTS); connected=true; break }
                            catch(e:IOException) { delay(500) }
                        }
                        check(connected) { "No se confirmó recuperación de Internet" }
                        round()
                        val after = cloud.list(SyncCollection.TREATMENTS).single { it.id == before.id }
                        details.put("beforeRevision",before.version).put("afterRevision",after.version)
                        check(after.version == before.version + 1) { "La edición offline no produjo una única revisión" }
                    }
                    else -> error("Modo de diagnóstico desconocido")
                }
                val remotePatients = cloud.list(SyncCollection.PATIENTS)
                val remoteTreatments = cloud.list(SyncCollection.TREATMENTS)
                details.put("remotePatients",JSONArray().also { rows -> remotePatients.forEach { rows.put(JSONObject().put("id",it.id).put("revision",it.version).put("deleted",it.deleted)) } })
                    .put("remoteTreatments",JSONArray().also { rows -> remoteTreatments.forEach { rows.put(JSONObject().put("id",it.id).put("revision",it.version).put("deleted",it.deleted)) } })
                val observed = settled()
                val patients = requireNotNull(ready.session.patients.observeAll().first() as? AppResult.Success).data
                val treatments = requireNotNull(ready.session.treatments.observeAll().first() as? AppResult.Success).data
                val doses = requireNotNull(ready.session.doses.observeAll().first() as? AppResult.Success).data
                val report = JSONObject().put("label", label).put("capturedAtMillis", System.currentTimeMillis())
                    .put("accountFingerprint", fingerprint).put("verified", true)
                    .put("status", observed.status.name).put("error", observed.error?.name ?: JSONObject.NULL)
                    .put("pendingCount", observed.pendingCount).put("conflictCount", observed.conflictCount)
                    .put("lastSuccessMillis", observed.lastSuccessMillis ?: JSONObject.NULL)
                    .put("doseCount",doses.size).put("details",details)
                    .put("patients", JSONArray().also { list -> patients.forEach { p -> list.put(JSONObject().put("id", p.id).put("nombre", p.nombre)) } })
                    .put("treatments", JSONArray().also { list -> treatments.forEach { t -> list.put(JSONObject().put("id", t.id)
                        .put("patientId", t.patientId).put("medicamento", t.medicamento).put("dosis", t.dosis).put("activo", t.activo)) } })
                check(ready.session.isActive && FirebaseAuth.getInstance().currentUser?.uid == user.uid)
                val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "real-sync-validation").apply { mkdirs() }
                File(directory, "$label.json").writeText(report.toString(2))
                if(arguments.getString("capture", "false") == "true") {
                    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
                    automation.waitForIdle(350,3_000)
                    val bitmap = requireNotNull(automation.takeScreenshot())
                    File(directory,"$label.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
                }
                // El informe no contiene correo, contraseña, tokens ni el UID en claro.
                assertTrue("La ronda real no quedó sincronizada: ${observed.error}", !requireSynced || observed.status == SyncStatus.SYNCED)
            } finally { client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown() }
        }
    }
}
