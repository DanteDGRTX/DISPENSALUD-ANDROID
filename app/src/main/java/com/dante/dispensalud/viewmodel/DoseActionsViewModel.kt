package com.dante.dispensalud.viewmodel

import com.dante.dispensalud.domain.repository.DoseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject

@HiltViewModel
class DoseActionsViewModel @Inject constructor(
    private val doses: DoseRepository,
    private val clock: Clock,
) : EditingViewModel() {
    constructor(doses: DoseRepository) : this(doses, Clock.systemDefaultZone())

    fun recordTaken(id: String, actual: Instant) = perform { doses.recordManual(id, actual, false) }
    fun recordTakenNow(id: String) = perform {
        doses.recordManual(id, clock.instant().truncatedTo(ChronoUnit.MILLIS), false)
    }
    fun recordOmitted(id: String) = perform { doses.recordManual(id, null, true) }
}
