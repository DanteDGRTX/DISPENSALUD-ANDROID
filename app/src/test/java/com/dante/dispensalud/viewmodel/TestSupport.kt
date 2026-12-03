package com.dante.dispensalud.viewmodel

import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.repository.*
import java.time.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = StandardTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
    override fun finished(description: Description) { Dispatchers.resetMain() }
}

class MutableClock(var current: Instant) : Clock() {
    override fun instant(): Instant = current
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = Clock.fixed(current, zone)
}

object Fixtures {
    val zone: ZoneId = DataConventions.zone
    val day: LocalDate = LocalDate.of(2026, 11, 13)
    fun at(hour: Int, minute: Int = 0, date: LocalDate = day): Instant = date.atTime(hour, minute).atZone(zone).toInstant()
    val patient = Patient(id = "patient-1", nombre = "Juan Pérez", edad = 75, contactoEmergencia = "Contacto de prueba")
    val treatment = Treatment(id = "treatment-1", patientId = patient.id, medicamento = "Demostración", dosis = "1 unidad",
        horarios = listOf(8, 10, 11, 12, 20).map { LocalTime.of(it, 0) }, compartimento = 1, fechaInicio = day.minusDays(5))
    val device = DeviceStatus(id = "device-1", patientId = patient.id, bateria = 85, conectado = true,
        pastillasRestantes = mapOf(1 to 20), ultimaSincronizacion = at(11))
    val error = AppError(ErrorCode.STORAGE, "Fallo de prueba")
    fun dose(hour: Int, status: DoseStatus = DoseStatus.PENDING, date: LocalDate = day, id: String = "dose-$hour") =
        DoseEvent(id, treatment.id, patient.id, at(hour, date = date),
            when (status) { DoseStatus.TAKEN -> at(hour, date = date); DoseStatus.LATE -> at(hour, 5, date); else -> null }, status)
    fun demoDoses() = listOf(dose(20), dose(8, DoseStatus.TAKEN), dose(12), dose(10, DoseStatus.TAKEN), dose(11, DoseStatus.TAKEN))
}

class Source<T>(initial: T) {
    val result = MutableStateFlow<AppResult<T>>(AppResult.Success(initial))
    var active = 0
    var maxActive = 0
    var starts = 0
    var exception: Exception? = null
    fun flow(): Flow<AppResult<T>> = flow {
        active++
        starts++
        maxActive = maxOf(active, maxActive)
        try {
            exception?.let { throw it }
            emitAll(result)
        } finally { active-- }
    }
}

class FakePatients : PatientRepository {
    val source = Source(listOf(Fixtures.patient))
    var created: Patient? = null
    val deletedIds = mutableListOf<String>()
    var deleteError: AppError? = null
    var onDelete: (suspend (String) -> AppResult<Unit>)? = null
    override fun observeAll() = source.flow()
    override suspend fun create(patient: Patient): AppResult<Unit> { created = patient; return AppResult.Success(Unit) }
    override suspend fun update(patient: Patient) = AppResult.Success(Unit)
    override suspend fun delete(patientId: String): AppResult<Unit> {
        onDelete?.let { return it(patientId) }
        deleteError?.let { return AppResult.Failure(it) }
        deletedIds += patientId
        val current = (source.result.value as? AppResult.Success)?.data
        if (current != null) {
            source.result.value = AppResult.Success(current.filterNot { it.id == patientId })
        }
        return AppResult.Success(Unit)
    }
}

class FakeElderPatientRepository(initialPatientId: String? = null) : ElderPatientRepository {
    val state = MutableStateFlow<ElderPatientSelectionState>(ElderPatientSelectionState.Ready(initialPatientId))
    val selectedHistory = mutableListOf<String?>()
    var selectError: AppError? = null
    var onSelect: (suspend (String?) -> AppResult<Unit>)? = null
    override fun observeSelection(): StateFlow<ElderPatientSelectionState> = state.asStateFlow()
    override suspend fun selectPatient(patientId: String?): AppResult<Unit> {
        onSelect?.let { return it(patientId) }
        selectError?.let { return AppResult.Failure(it) }
        selectedHistory += patientId
        state.value = ElderPatientSelectionState.Ready(patientId)
        return AppResult.Success(Unit)
    }
    override suspend fun clearIfMatching(patientId: String): AppResult<Unit> {
        val current = (state.value as? ElderPatientSelectionState.Ready)?.patientId
        if (current == patientId) {
            state.value = ElderPatientSelectionState.Ready(null)
        }
        return AppResult.Success(Unit)
    }
    override suspend fun sync(): AppResult<Unit> = AppResult.Success(Unit)
}

class FakeTreatments : TreatmentRepository {
    val source = Source(listOf(Fixtures.treatment))
    val created = mutableListOf<Treatment>()
    override fun observeAll(patientId: String?) = source.flow().map { result ->
        when (result) {
            is AppResult.Failure -> result
            is AppResult.Success -> AppResult.Success(result.data.filter { patientId == null || it.patientId == patientId })
        }
    }
    override suspend fun create(treatment: Treatment): AppResult<Unit> {
        created += treatment
        return AppResult.Success(Unit)
    }
    override suspend fun update(treatment: Treatment) = AppResult.Success(Unit)
}

class FakeDoses : DoseRepository {
    val source = Source(Fixtures.demoDoses())
    val filters = mutableListOf<HistoryFilter>()
    var lastUpdated: DoseEvent? = null
    override fun observeAll(filter: HistoryFilter): Flow<AppResult<List<DoseEvent>>> = flow {
        filters += filter
        emitAll(source.flow().map { result ->
            when (result) {
                is AppResult.Failure -> result
                is AppResult.Success -> AppResult.Success(result.data.filter { dose ->
                    val date = dose.fechaHoraProgramada.atZone(Fixtures.zone).toLocalDate()
                    (filter.patientId == null || dose.patientId == filter.patientId) &&
                        (filter.desde == null || date >= filter.desde) && (filter.hasta == null || date <= filter.hasta) &&
                        (filter.estado == null || dose.estado == filter.estado)
                })
            }
        })
    }
    override suspend fun create(dose: DoseEvent) = AppResult.Success(Unit)
    override suspend fun update(dose: DoseEvent): AppResult<Unit> {
        lastUpdated = dose
        return AppResult.Success(Unit)
    }
    override suspend fun recordManual(id: String, takenAt: Instant?, omitted: Boolean): AppResult<Unit> {
        val current = (source.result.value as? AppResult.Success)?.data ?: return AppResult.Success(Unit)
        val existing = current.find { it.id == id } ?: return AppResult.Success(Unit)
        val newStatus = if (omitted) DoseStatus.MISSED else DoseStatus.TAKEN
        val recordedAt = takenAt ?: existing.fechaHoraProgramada
        val updated = existing.copy(
            fechaHoraReal = takenAt,
            estado = newStatus,
            recordSource = DoseRecordSource.MANUAL,
            recordedAt = recordedAt,
        )
        lastUpdated = updated
        source.result.value = AppResult.Success(current.map { if (it.id == id) updated else it })
        return AppResult.Success(Unit)
    }
}

class FakeDevices : DeviceRepository {
    val source = Source<DeviceStatus?>(Fixtures.device)
    override fun observe(patientId: String) = source.flow().map { result ->
        when (result) {
            is AppResult.Failure -> result
            is AppResult.Success -> AppResult.Success(result.data?.takeIf { it.patientId == patientId })
        }
    }
    override suspend fun save(device: DeviceStatus) = AppResult.Success(Unit)
    override suspend fun refresh(patientId: String) = AppResult.Success(Unit)
}

class FakeAlerts : AlertRepository {
    val source = Source(listOf(AppAlert("alert-1", Fixtures.patient.id, AlertType.STOCK_BAJO, "Stock de prueba", Fixtures.at(11))))
    override fun observeAll(patientId: String?) = source.flow()
    override suspend fun create(alert: AppAlert) = AppResult.Success(Unit)
    override suspend fun markRead(id: String) = AppResult.Success(Unit)
}
