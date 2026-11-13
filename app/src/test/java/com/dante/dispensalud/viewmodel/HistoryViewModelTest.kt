package com.dante.dispensalud.viewmodel

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val store = ViewModelStore()
    private val doses = FakeDoses()
    private val clock = MutableClock(Fixtures.at(21))
    private fun viewModel(): HistoryViewModel = ViewModelProvider(store, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = HistoryViewModel(doses, clock) as T
    })[HistoryViewModel::class.java]
    private fun TestScope.observe(vm: HistoryViewModel) =
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect() }
    private fun data(vm: HistoryViewModel) = (vm.uiState.value as UiState.Success).data
    @After fun clear() { store.clear() }

    @Test fun `carga historial ordenado y calcula adherencia de 60 por ciento`() = runTest {
        val vm = viewModel()
        assertEquals(UiState.Loading, vm.uiState.value)
        observe(vm); runCurrent()
        assertEquals(listOf(20, 12, 11, 10, 8), data(vm).dosis.map { it.fechaHoraProgramada.atZone(Fixtures.zone).hour })
        assertEquals(5, data(vm).adherencia.dosisVencidas)
        assertEquals(3, data(vm).adherencia.dosisTomadas)
        assertEquals(60.0, data(vm).adherencia.porcentaje!!, 0.001)
    }

    @Test fun `sin datos devuelve Empty`() = runTest {
        doses.source.result.value = AppResult.Success(emptyList())
        val vm = viewModel(); observe(vm); runCurrent()
        assertEquals(UiState.Empty, vm.uiState.value)
    }

    @Test fun `propaga errores tipados`() = runTest {
        doses.source.result.value = AppResult.Failure(Fixtures.error)
        val vm = viewModel(); observe(vm); runCurrent()
        assertEquals(UiState.Error(Fixtures.error), vm.uiState.value)
    }

    @Test fun `una excepcion de origen produce Error y retry recupera`() = runTest {
        doses.source.exception = IllegalStateException("Fallo de prueba")
        val vm = viewModel(); observe(vm); runCurrent()
        assertTrue(vm.uiState.value is UiState.Error)
        doses.source.exception = null
        vm.retry(); runCurrent()
        assertTrue(vm.uiState.value is UiState.Success)
    }

    @Test fun `filtros por paciente y fechas se envian al repository y estado solo filtra la lista`() = runTest {
        val vm = viewModel(); observe(vm); runCurrent()
        vm.setFilters(Fixtures.patient.id, Fixtures.day, Fixtures.day, DoseStatus.TAKEN)
        runCurrent()
        assertEquals(HistoryFilter(Fixtures.patient.id, Fixtures.day, Fixtures.day), doses.filters.last())
        assertEquals(3, data(vm).dosis.size)
        assertTrue(data(vm).dosis.all { it.estado == DoseStatus.TAKEN })
        assertEquals(60.0, data(vm).adherencia.porcentaje!!, 0.001)
        assertEquals(1, doses.source.active)
        assertEquals(1, doses.source.maxActive)
    }

    @Test fun `rango invalido devuelve validacion y permite corregirlo`() = runTest {
        val vm = viewModel(); observe(vm); runCurrent()
        vm.setFilters(desde = Fixtures.day.plusDays(1), hasta = Fixtures.day)
        runCurrent()
        assertEquals(ErrorCode.VALIDATION, (vm.uiState.value as UiState.Error).error.code)
        vm.clearFilters(); runCurrent()
        assertTrue(vm.uiState.value is UiState.Success)
    }

    @Test fun `limpia filtros y no recolecciona al repetir filtros identicos`() = runTest {
        val vm = viewModel(); observe(vm); observe(vm); runCurrent()
        vm.setFilters(estado = DoseStatus.MISSED); runCurrent()
        assertEquals(UiState.Empty, vm.uiState.value)
        val starts = doses.source.starts
        vm.setFilters(estado = DoseStatus.MISSED); runCurrent()
        assertEquals(starts, doses.source.starts)
        vm.clearFilters(); runCurrent()
        assertEquals(5, data(vm).dosis.size)
    }

    @Test fun `dosis futuras no reducen adherencia y denominador cero devuelve null`() = runTest {
        clock.current = Fixtures.at(7)
        val vm = viewModel(); observe(vm); runCurrent()
        assertEquals(0, data(vm).adherencia.dosisVencidas)
        assertNull(data(vm).adherencia.porcentaje)
        clock.current = Fixtures.at(11, 30)
        advanceTimeBy(30_000); runCurrent()
        assertEquals(100.0, data(vm).adherencia.porcentaje!!, 0.001)
        assertEquals(1, doses.source.starts)
    }

    @Test fun `incluye dosis tardias como tomadas y contabiliza omitidas y pendientes vencidas`() = runTest {
        doses.source.result.value = AppResult.Success(listOf(Fixtures.dose(8, DoseStatus.TAKEN),
            Fixtures.dose(10, DoseStatus.LATE), Fixtures.dose(11, DoseStatus.MISSED), Fixtures.dose(12)))
        val vm = viewModel(); observe(vm); runCurrent()
        assertEquals(50.0, data(vm).adherencia.porcentaje!!, 0.001)
        assertEquals(1, data(vm).adherencia.omitidas)
        assertEquals(1, data(vm).adherencia.pendientesVencidas)
    }

    @Test fun `no oculta CancellationException en UiState Error`() = runTest {
        val seen = mutableListOf<UiState<Int>>()
        try {
            flow<AppResult<Int>> { throw CancellationException("Cancelación de prueba") }.uiStates { false }.toList(seen)
            fail("Se esperaba cancelación")
        } catch (_: CancellationException) {
            assertEquals(listOf(UiState.Loading), seen)
        }
    }
}
