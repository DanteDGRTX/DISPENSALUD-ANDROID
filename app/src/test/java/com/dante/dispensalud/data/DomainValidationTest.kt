package com.dante.dispensalud.data

import com.dante.dispensalud.data.local.DatabaseConverters
import com.dante.dispensalud.data.mapper.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.viewmodel.Fixtures
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class DomainValidationTest {
    @Test fun `rechaza bateria edad y compartimentos fuera de rango`() {
        assertThrows(IllegalArgumentException::class.java) { Fixtures.device.copy(bateria = 101) }
        assertThrows(IllegalArgumentException::class.java) { Fixtures.patient.copy(edad = -1) }
        assertThrows(IllegalArgumentException::class.java) { Fixtures.treatment.copy(compartimento = 0) }
        assertThrows(IllegalArgumentException::class.java) { Fixtures.device.copy(pastillasRestantes = mapOf(1 to -1)) }
    }

    @Test fun `rechaza fechas extremas invertidas y precision temporal no persistible`() {
        assertThrows(IllegalArgumentException::class.java) { HistoryFilter(desde = LocalDate.MAX) }
        assertThrows(IllegalArgumentException::class.java) { HistoryFilter(hasta = Fixtures.day.minusDays(1), desde = Fixtures.day) }
        assertThrows(IllegalArgumentException::class.java) { Fixtures.treatment.copy(fechaFin = Fixtures.day.minusYears(1)) }
        assertThrows(IllegalArgumentException::class.java) { DataConventions.validateInstant(Instant.MAX) }
        assertThrows(IllegalArgumentException::class.java) { DataConventions.validateInstant(Fixtures.at(12).plusNanos(1)) }
    }

    @Test fun `rechaza horarios duplicados y segundos`() {
        assertThrows(IllegalArgumentException::class.java) { Fixtures.treatment.copy(horarios = listOf(LocalTime.NOON, LocalTime.NOON)) }
        assertThrows(IllegalArgumentException::class.java) { Fixtures.treatment.copy(horarios = listOf(LocalTime.of(12, 0, 1))) }
    }

    @Test fun `estado de dosis requiere hora real coherente`() {
        assertThrows(IllegalArgumentException::class.java) { Fixtures.dose(12).copy(estado = DoseStatus.TAKEN) }
        assertThrows(IllegalArgumentException::class.java) { Fixtures.dose(12).copy(fechaHoraReal = Fixtures.at(12)) }
        assertThrows(IllegalArgumentException::class.java) { Fixtures.dose(12, DoseStatus.TAKEN).copy(estado = DoseStatus.LATE) }
    }

    @Test fun `converters conservan horarios stock fechas e instantes sin perder precision`() {
        val converters = DatabaseConverters()
        val times = Fixtures.treatment.horarios
        val stock = mapOf(28 to 2, 1 to 20)
        assertEquals(times, converters.stringToTimes(converters.timesToString(times)))
        assertEquals(stock, converters.stringToStock(converters.stockToString(stock)))
        assertEquals(Fixtures.day, converters.longToDate(converters.dateToLong(Fixtures.day)))
        val instant = Fixtures.at(12).plusMillis(123)
        assertEquals(instant, converters.longToInstant(converters.instantToLong(instant)))
        assertThrows(IllegalArgumentException::class.java) { converters.stringToStock("1:5,1:9") }
        assertThrows(IllegalArgumentException::class.java) { converters.stringToStock("1:-1") }
    }

    @Test fun `mappers mantienen todos los campos de los cinco modelos`() {
        assertEquals(Fixtures.patient, Fixtures.patient.toEntity().toDomain())
        assertEquals(Fixtures.treatment, Fixtures.treatment.toEntity().toDomain())
        val dose = Fixtures.dose(12, DoseStatus.LATE)
        assertEquals(dose, dose.toEntity().toDomain())
        assertEquals(Fixtures.device, Fixtures.device.toEntity().toDomain())
        val alert = AppAlert("alert-1", Fixtures.patient.id, AlertType.DESCONECTADO, "Ejemplo", Fixtures.at(12), true)
        assertEquals(alert, alert.toEntity().toDomain())
    }
}
