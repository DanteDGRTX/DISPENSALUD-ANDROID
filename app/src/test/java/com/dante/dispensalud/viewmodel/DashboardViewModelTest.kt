package com.dante.dispensalud.viewmodel

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.model.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val store = ViewModelStore()
    private val patients = FakePatients()
    private val doses = FakeDoses()
    private val devices = FakeDevices()
    private val alerts = FakeAlerts()
    private val treatments = FakeTreatments()
    private val clock = MutableClock(Fixtures.at(11, 30))

    private fun viewModel(): DashboardViewModel = ViewModelProvider(store, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
            DashboardViewModel(patients, doses, devices, alerts, treatments, clock, Fixtures.zone) as T
    })[DashboardViewModel::class.java]

    private fun TestScope.observe(vm: DashboardViewModel) =
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect() }
    private fun data(vm: DashboardViewModel) = (vm.uiState.value as UiState.Success).data
    @After fun clear() { store.clear() }

    @Test fun `carga paciente dosis dispositivo alertas y proxima dosis a mediodia`() = runTest {
        val vm = viewModel()
        assertEquals(UiState.Loading, vm.uiState.value)
        observe(vm)
        runCurrent()
        val data = data(vm)
        assertEquals(Fixtures.patient, data.patient)
        assertEquals(5, data.dosisDelDia.size)
        assertEquals(3, data.dosisDebidasDelDia)
        assertEquals(3, data.dosisDelDia.count { it.estado == DoseStatus.TAKEN })
        assertEquals(Fixtures.at(12), data.proximaDosis?.fechaHoraProgramada)
        assertEquals(85, data.dispositivo?.bateria)
        assertEquals(1, data.alertasRecientes.size)
    }

    @Test fun `sin pacientes expone Empty sin consultar datos asociados`() = runTest {
        patients.source.result.value = AppResult.Success(emptyList())
        val vm = viewModel(); observe(vm); runCurrent()
        assertEquals(UiState.Empty, vm.uiState.value)
        assertEquals(0, doses.source.starts)
    }

    @Test fun `fallo tipado de pacientes se expone como Error`() = runTest {
        patients.source.result.value = AppResult.Failure(Fixtures.error)
        val vm = viewModel(); observe(vm); runCurrent()
        assertEquals(UiState.Error(Fixtures.error), vm.uiState.value)
    }

    @Test fun `fallo del dispositivo no se oculta como datos vacios`() = runTest {
        devices.source.result.value = AppResult.Failure(Fixtures.error)
        val vm = viewModel(); observe(vm); runCurrent()
        assertEquals(UiState.Error(Fixtures.error), vm.uiState.value)
    }

    @Test fun `excepcion de origen puede reintentarse sin crash`() = runTest {
        patients.source.exception = IllegalStateException("Error de prueba")
        val vm = viewModel(); observe(vm); runCurrent()
        assertTrue(vm.uiState.value is UiState.Error)
        patients.source.exception = null
        vm.retry(); runCurrent()
        assertTrue(vm.uiState.value is UiState.Success)
    }

    @Test fun `al pasar mediodia selecciona las 20 y luego ninguna`() = runTest {
        val vm = viewModel(); observe(vm); runCurrent()
        clock.current = Fixtures.at(12, 1)
        advanceTimeBy(30_000); runCurrent()
        assertEquals(Fixtures.at(20), data(vm).proximaDosis?.fechaHoraProgramada)
        clock.current = Fixtures.at(21)
        vm.retry(); runCurrent()
        assertNull(data(vm).proximaDosis)
    }

    @Test fun `ignora pendientes vencidas y tratamientos inactivos`() = runTest {
        treatments.source.result.value = AppResult.Success(listOf(Fixtures.treatment,
            Fixtures.treatment.copy(id = "inactive", activo = false)))
        doses.source.result.value = AppResult.Success(listOf(Fixtures.dose(10), Fixtures.dose(12).copy(treatmentId = "inactive"), Fixtures.dose(20)))
        val vm = viewModel(); observe(vm); runCurrent()
        assertEquals("dose-20", data(vm).proximaDosis?.id)
    }

    @Test fun `incluye siguiente dia y actualiza dosis al cambiar dia local`() = runTest {
        val tomorrow = Fixtures.day.plusDays(1)
        doses.source.result.value = AppResult.Success(listOf(Fixtures.dose(8, date = tomorrow)))
        clock.current = Fixtures.at(23)
        val vm = viewModel(); observe(vm); runCurrent()
        assertTrue(data(vm).dosisDelDia.isEmpty())
        assertEquals(Fixtures.at(8, date = tomorrow), data(vm).proximaDosis?.fechaHoraProgramada)
        clock.current = Fixtures.at(0, date = tomorrow)
        advanceTimeBy(30_000); runCurrent()
        assertEquals(1, data(vm).dosisDelDia.size)
    }

    @Test fun `al editar horarios no propone eventos de un horario retirado`() = runTest {
        treatments.source.result.value = AppResult.Success(listOf(Fixtures.treatment.copy(horarios = listOf(java.time.LocalTime.of(20, 0)))))
        val vm = viewModel(); observe(vm); runCurrent()
        assertEquals(Fixtures.at(20), data(vm).proximaDosis?.fechaHoraProgramada)
        assertEquals(5, data(vm).dosisDelDia.size)
    }

    @Test fun `varios consumidores comparten una sola coleccion`() = runTest {
        val vm = viewModel(); observe(vm); observe(vm); runCurrent()
        assertEquals(1, doses.source.starts)
        vm.retry(); runCurrent()
        assertEquals(1, doses.source.active)
        assertEquals(1, doses.source.maxActive)
        assertEquals(1, patients.source.maxActive)
    }

    @Test fun `seleccion inexistente e identificador invalido producen Error y permiten recuperarse`() = runTest {
        val vm = viewModel(); observe(vm); runCurrent()
        vm.selectPatient("missing"); runCurrent()
        assertEquals(ErrorCode.NOT_FOUND, (vm.uiState.value as UiState.Error).error.code)
        vm.selectPatient(" "); runCurrent()
        assertEquals(ErrorCode.VALIDATION, (vm.uiState.value as UiState.Error).error.code)
        vm.selectPatient(null); runCurrent()
        assertTrue(vm.uiState.value is UiState.Success)
    }

    @Test fun `paciente sin datos asociados conserva contenido sin inventar dispositivo`() = runTest {
        doses.source.result.value = AppResult.Success(emptyList())
        devices.source.result.value = AppResult.Success(null)
        alerts.source.result.value = AppResult.Success(emptyList())
        val vm = viewModel(); observe(vm); runCurrent()
        assertNull(data(vm).dispositivo)
        assertNull(data(vm).proximaDosis)
        assertTrue(data(vm).alertasRecientes.isEmpty())
    }

    @Test fun `modo seleccion explicita en Usuario solo muestra la ficha elegida por Cuidador y falla cerrado sin elegir o al borrarse`() = runTest {
        val secondPatient = Fixtures.patient.copy(id = "patient-2", nombre = "Segundo Paciente")
        val elderRepo = FakeElderPatientRepository(initialPatientId = null)
        val patientsVm = PatientsViewModel(patients, elderRepo)
        val vm = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { patientsVm.elderScope.collect() }
        observe(vm)

        // 1 ficha existente pero sin elección explícita: falla cerrado a Unselected / Empty (NO usa firstOrNull):
        vm.selectExplicitPatient(null)
        runCurrent()
        assertEquals(ElderPatientScope.Unselected, patientsVm.elderScope.value)
        assertEquals(UiState.Empty, vm.uiState.value)

        // Con 2 fichas y elección explícita de la primera: muestra exclusivamente la elegida:
        patients.source.result.value = AppResult.Success(listOf(Fixtures.patient, secondPatient))
        patientsVm.selectForElderUser(Fixtures.patient.id)
        vm.selectExplicitPatient(Fixtures.patient.id)
        runCurrent()
        assertEquals(ElderPatientScope.Selected(Fixtures.patient), patientsVm.elderScope.value)
        assertEquals(Fixtures.patient, data(vm).patient)

        // Cambiar elección a la segunda ficha reemplaza la anterior:
        patientsVm.selectForElderUser(secondPatient.id)
        vm.selectExplicitPatient(secondPatient.id)
        runCurrent()
        assertEquals(ElderPatientScope.Selected(secondPatient), patientsVm.elderScope.value)
        assertEquals(secondPatient, data(vm).patient)

        // Si la ficha elegida deja de existir (p. ej. baja lógica) pero queda otra: pasa a Unselected y Dashboard emite Empty sin elegir al azar:
        patients.source.result.value = AppResult.Success(listOf(Fixtures.patient))
        runCurrent()
        assertEquals(ElderPatientScope.Unselected, patientsVm.elderScope.value)
        assertEquals(UiState.Empty, vm.uiState.value)

        // 0 fichas: estado NoPatients cerrado:
        patients.source.result.value = AppResult.Success(emptyList())
        vm.selectExplicitPatient(null)
        runCurrent()
        assertEquals(ElderPatientScope.NoPatients, patientsVm.elderScope.value)
        assertEquals(UiState.Empty, vm.uiState.value)

        // Mientras la selección está cargando (p. ej. cambio de UID): Loading cerrado:
        elderRepo.state.value = com.dante.dispensalud.domain.repository.ElderPatientSelectionState.Loading
        patients.source.result.value = AppResult.Success(listOf(Fixtures.patient))
        runCurrent()
        assertEquals(ElderPatientScope.Loading, patientsVm.elderScope.value)
    }

    @Test fun `AlertsViewModel selectStrictPatient con null emite Empty sin consultar todos los pacientes`() = runTest {
        val alertsVm = AlertsViewModel(alerts)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { alertsVm.uiState.collect() }
        alertsVm.selectStrictPatient(null)
        runCurrent()
        assertEquals(UiState.Empty, alertsVm.uiState.value)
        assertEquals(0, alerts.source.starts)

        alertsVm.selectStrictPatient(Fixtures.patient.id)
        runCurrent()
        assertTrue(alertsVm.uiState.value is UiState.Success)
        assertEquals(1, alerts.source.starts)
    }
}
