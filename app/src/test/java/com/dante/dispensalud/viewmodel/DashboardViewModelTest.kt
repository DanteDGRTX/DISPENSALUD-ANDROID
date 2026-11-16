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
}
