package com.dante.dispensalud.viewmodel

import com.dante.dispensalud.domain.repository.DoseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject

@HiltViewModel
class DoseActionsViewModel @Inject constructor(private val doses: DoseRepository) : EditingViewModel() {
    fun recordTaken(id: String, actual: Instant) = perform { doses.recordManual(id,actual,false) }
    fun recordOmitted(id: String) = perform { doses.recordManual(id,null,true) }
}
