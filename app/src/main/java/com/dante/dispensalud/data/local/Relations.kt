package com.dante.dispensalud.data.local

import androidx.room.Embedded
import androidx.room.Relation

data class PatientWithTreatments(
    @Embedded val patient: PatientEntity,
    @Relation(parentColumn = "id", entityColumn = "patientId")
    val treatments: List<TreatmentEntity>,
)

data class TreatmentWithDoses(
    @Embedded val treatment: TreatmentEntity,
    @Relation(parentColumn = "id", entityColumn = "treatmentId")
    val doses: List<DoseEventEntity>,
)
