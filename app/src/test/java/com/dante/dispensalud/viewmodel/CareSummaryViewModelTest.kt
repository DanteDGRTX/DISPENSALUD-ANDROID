package com.dante.dispensalud.viewmodel

import androidx.lifecycle.*
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class CareSummaryViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val store = ViewModelStore()
    private val treatments = FakeTreatments()
    private val doses = FakeDoses()
    private val alerts = FakeAlerts()
    private val clock = MutableClock(Fixtures.at(11,30))
    private val requests = mutableListOf<CareSnapshot>()
    private var answer: suspend (CareSnapshot) -> AppResult<CareSummary?> = { AppResult.Success(CareSummary("Resultado de prueba","test-double",clock.instant(),it.fingerprint)) }
    private fun vm(): CareSummaryViewModel = ViewModelProvider(store,object: ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T: ViewModel> create(modelClass:Class<T>):T =
            CareSummaryViewModel(treatments,doses,alerts,CareSummaryRepository { requests += it; answer(it) },clock,Fixtures.zone) as T
    })[CareSummaryViewModel::class.java]
    private fun TestScope.observe(vm:CareSummaryViewModel) = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
    @After fun clear() { store.clear() }

    @Test fun observesRealRepositoryCountsAndExcludesFutureAndForeignDoses() = runTest {
        val vm=vm();observe(vm);vm.selectPatient(Fixtures.patient.id);runCurrent()
        assertEquals(CareSummaryState.Idle,vm.state.value);assertTrue(requests.isEmpty())
        vm.generate();runCurrent()
        val sent=requests.single();assertEquals(3,sent.due);assertEquals(3,sent.taken);assertEquals(0,sent.pending)
        assertEquals(1,sent.activeTreatments);assertEquals(Fixtures.day,sent.date)
        assertTrue(vm.state.value is CareSummaryState.Ready)
        repeat(5) { vm.generate();runCurrent() }
        assertEquals(1,requests.size)
    }
    @Test fun dataChangesInvalidateTheOldResultAndAreRateLimited() = runTest {
        val vm=vm();observe(vm);vm.selectPatient(Fixtures.patient.id);vm.generate();runCurrent()
        doses.source.result.value=AppResult.Success(listOf(Fixtures.dose(8)))
        runCurrent();assertEquals(CareSummaryState.Waiting,vm.state.value);assertEquals(1,requests.size)
        clock.current=clock.current.plusSeconds(60);advanceTimeBy(60000);runCurrent()
        assertEquals(2,requests.size);assertEquals(1,requests.last().pending)
        assertEquals(0,requests.last().taken)
    }
    @Test fun switchingPatientCancelsTheOldInferenceAndDoesNotPresentIt() = runTest {
        var cancelled=false
        answer={ try { awaitCancellation() } finally { cancelled=true } }
        val vm=vm();observe(vm);vm.selectPatient(Fixtures.patient.id);vm.generate();runCurrent()
        assertEquals(CareSummaryState.Loading,vm.state.value)
        vm.selectPatient("patient-other");runCurrent()
        assertTrue(cancelled);assertEquals(CareSummaryState.Idle,vm.state.value)
    }
    @Test fun errorsStayVisibleAndRetryCanRecoverWithoutAFakeResult() = runTest {
        answer={ AppResult.Failure(AppError(ErrorCode.REMOTE,"Fallo controlado")) }
        val vm=vm();observe(vm);vm.selectPatient(Fixtures.patient.id);vm.generate();runCurrent()
        assertTrue(vm.state.value is CareSummaryState.Error)
        answer={ AppResult.Success(CareSummary("Recuperación de prueba","test-double",clock.instant(),it.fingerprint)) }
        clock.current=clock.current.plusSeconds(60);vm.generate();runCurrent()
        assertTrue(vm.state.value is CareSummaryState.Ready);assertEquals(2,requests.size)
    }
    @Test fun insufficientDataNeverCallsTheModel() = runTest {
        doses.source.result.value=AppResult.Success(emptyList())
        val vm=vm();observe(vm);vm.selectPatient(Fixtures.patient.id);vm.generate();runCurrent()
        assertEquals(CareSummaryState.Insufficient,vm.state.value);assertTrue(requests.isEmpty())
    }
    @Test fun failureInARepositoryDoesNotGetHiddenOrSentToTheModel() = runTest {
        treatments.source.result.value=AppResult.Failure(Fixtures.error)
        val vm=vm();observe(vm);vm.selectPatient(Fixtures.patient.id);vm.generate();runCurrent()
        assertEquals(CareSummaryState.Error(Fixtures.error),vm.state.value);assertTrue(requests.isEmpty())
        treatments.source.result.value=AppResult.Success(listOf(Fixtures.treatment));runCurrent()
        assertTrue(vm.state.value is CareSummaryState.Ready)
    }
    @Test fun rejectedFingerprintCannotBeShownAsCurrent() = runTest {
        answer={ AppResult.Success(CareSummary("Antiguo","test-double",clock.instant(),"0".repeat(64))) }
        val vm=vm();observe(vm);vm.selectPatient(Fixtures.patient.id);vm.generate();runCurrent()
        assertTrue(vm.state.value is CareSummaryState.Error)
    }
}
