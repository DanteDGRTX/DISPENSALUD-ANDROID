package com.dante.dispensalud

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.account.AccountDataSession
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.remote.RemoteDataSource
import com.dante.dispensalud.data.repository.*
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.auth.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.ui.AccountWorkspace
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.*
import java.time.*
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*

/** Cuenta exclusivamente local de prueba en Room en memoria; no lee ni cambia la sesión Firebase. */
class IntegratedAccountFlowTest {
    @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
    @Test fun patientEditGeneratedDoseManualConfirmationAndMetrics() {
        val zone=DataConventions.zone
        val now=Instant.now().truncatedTo(ChronoUnit.MILLIS)
        val scheduled=now.minusSeconds(120).atZone(zone).truncatedTo(ChronoUnit.MINUTES)
        var current=now.minusSeconds(300)
        val clock=object:Clock() {
            override fun instant()=current
            override fun getZone()=zone
            override fun withZone(zone:ZoneId)=this
        }
        val uid="instrumented-local-only"
        val user=AuthUser(uid,"Prueba local","local@example.test",true)
        val auth=MutableStateFlow<AuthSession>(AuthSession.Verified(user))
        val db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),AppDatabase::class.java).build()
        // Controlled repository failure for the selection/navigation regression only.
        // Real provider inference is covered separately by JointProductFlowTest.
        val summaryInputs=java.util.concurrent.CopyOnWriteArrayList<CareSnapshot>()
        val session=AccountDataSession(uid,db,auth,RoomPatientRepository(db),RoomTreatmentRepository(db),RoomDoseRepository(db,zone,clock),
            RoomDeviceRepository(db,RemoteDataSource { AppResult.Failure(AppError(ErrorCode.REMOTE,"Sin equipo")) }),RoomAlertRepository(db),
            clock=clock,zone=zone,dosePolicy=DoseGenerationPolicy(),careSummary=CareSummaryRepository {
                summaryInputs += it
                AppResult.Failure(AppError(ErrorCode.REMOTE,"Fallo controlado de prueba de selección"))
            })
        try {
            runBlocking(Dispatchers.IO) {
                session.patients.create(Patient(id="local-patient",nombre="PRUEBA UI INTEGRADA",edad=50,contactoEmergencia="Contacto ficticio"))
                session.treatments.create(Treatment(id="local-treatment",patientId="local-patient",medicamento="PRUEBA SIN MEDICAMENTO REAL",dosis="Etiqueta ficticia",
                    horarios=listOf(scheduled.toLocalTime()),compartimento=1,fechaInicio=scheduled.toLocalDate()))
            }
            current=now
            val factory=AccountViewModelFactory(session,clock,zone)
            ui.setContent { DispensaludTheme {
                AccountWorkspace(user,AccountWorkspaceState.Ready(session,factory),{},false,onSignOut={},accountContent={})
            } }
            fun waitText(text:String) { ui.waitUntil(20_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() } }
            fun reveal(text:String) {
                ui.waitUntil(20000) {
                    try {
                        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
                        ui.onNodeWithText(text).performScrollTo();true
                    } catch (_: AssertionError) { false }
                }
            }
            waitText("Tu panel de cuidado")
            ui.onNodeWithText("Pacientes",useUnmergedTree=true).performClick();waitText("PRUEBA UI INTEGRADA")
            ui.onNodeWithText("PRUEBA UI INTEGRADA").performClick();waitText("Editar paciente")
            reveal("Editar paciente");ui.onNodeWithText("Editar paciente").performClick();waitText("Nombre completo *")
            ui.onNodeWithText("Nombre completo *").performScrollTo().performTextReplacement("PRUEBA UI EDITADA")
            ui.onNodeWithText("Guardar paciente").performScrollTo().performClick();waitText("Detalle del paciente");waitText("PRUEBA UI EDITADA")
            ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            waitText("Historial")
            ui.onNodeWithText("Historial",useUnmergedTree=true).performClick();waitText("Eventos registrados · horario de Lima")
            reveal("Registrar toma");ui.onNodeWithText("Registrar toma").performClick();waitText("Confirmar toma manual")
            // Cancelar no registra ningún resultado.
            ui.onNodeWithText("Cancelar").performScrollTo().performClick()
            runBlocking(Dispatchers.IO) { assertTrue((session.doses.observeAll().first() as AppResult.Success).data.all { it.estado==DoseStatus.PENDING }) }
            reveal("Registrar toma");ui.onNodeWithText("Registrar toma").performClick();waitText("Confirmar toma manual")
            current=Instant.now().truncatedTo(ChronoUnit.MILLIS)
            ui.onNodeWithText("Confirmar toma",substring=false).performScrollTo().performClick()
            waitText("Registro manual")
            reveal("1 tomadas de 1 dosis cuyo horario ya llegó.")
            waitText("1 tomadas de 1 dosis cuyo horario ya llegó.")
            runBlocking(Dispatchers.IO) {
                val doses=(session.doses.observeAll().first() as AppResult.Success).data
                assertEquals(1,doses.count { it.estado==DoseStatus.LATE })
                assertEquals(1,doses.count { it.recordSource==DoseRecordSource.MANUAL })
                assertEquals("local-patient",(session.treatments.observeAll().first() as AppResult.Success).data.single().patientId)
                assertEquals("PRUEBA UI EDITADA",(session.patients.observeAll().first() as AppResult.Success).data.single().nombre)
            }
            // Returning with a retained dashboard resolves the first available patient.
            // The selector's null value must not clear the summary's actual patient.
            ui.onNodeWithText("Inicio",useUnmergedTree=true).performClick()
            reveal("Generar resumen con IA");ui.onNodeWithText("Generar resumen con IA").performClick()
            ui.waitUntil(10000) { summaryInputs.size==1 }
            assertEquals("local-patient",summaryInputs.single().patientId)
            assertEquals(1,summaryInputs.single().taken)
            reveal("Reintentar resumen")
            ui.onNodeWithText("Pacientes",useUnmergedTree=true).performClick()
            waitText("Buscar por nombre")
            ui.onNodeWithText("Inicio",useUnmergedTree=true).performClick()
            reveal("Reintentar resumen")
            current=current.plusSeconds(61)
            reveal("Reintentar resumen");ui.onNodeWithText("Reintentar resumen").performClick()
            ui.waitUntil(10000) { summaryInputs.size==2 }
            assertEquals("local-patient",summaryInputs.last().patientId)
        } finally { runBlocking { session.close() } }
    }
}
