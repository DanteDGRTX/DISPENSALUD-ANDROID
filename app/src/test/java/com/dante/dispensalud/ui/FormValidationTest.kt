package com.dante.dispensalud.ui

import com.dante.dispensalud.ui.util.*
import org.junit.Assert.*
import org.junit.Test

class FormValidationTest {
    private fun treatment(times: String = "08:00, 20:00", slot: String = "4", start: String = "2026-11-13", end: String = "") =
        validateTreatmentForm("patient-1", null, " Ejemplo ", " 1 unidad ", times, slot, start, end, true)

    @Test fun `alta valida limpia campos y admite edad cero`() {
        val patient = validatePatientForm(" Ana Pérez ", "0", " Contacto de prueba ", null, " Nota ")
        assertEquals("Ana Pérez", patient.nombre)
        assertEquals(0, patient.edad)
        assertEquals("Nota", patient.notas)
    }

    @Test fun `edad invalida o contacto vacio impiden guardar`() {
        listOf("", "-1", "131", "12.5", "abc").forEach { age ->
            assertThrows(IllegalArgumentException::class.java) { validatePatientForm("Ana", age, "Contacto", null, "") }
        }
        assertThrows(IllegalArgumentException::class.java) { validatePatientForm("Ana", "20", " ", null, "") }
    }

    @Test fun `horarios estrictos sin duplicados ni segundos`() {
        listOf("", "8:00", "24:00", "12:60", "08:00,08:00", "08:00,", "08:00:30").forEach { value ->
            assertThrows("Horario: $value", IllegalArgumentException::class.java) { treatment(times = value) }
        }
    }

    @Test fun `fechas imposibles y rango invertido fallan`() {
        assertThrows(IllegalArgumentException::class.java) { treatment(start = "2026-02-30") }
        assertThrows(IllegalArgumentException::class.java) { treatment(end = "2026-11-12") }
        assertThrows(IllegalArgumentException::class.java) { treatment(start = "0000-01-01") }
    }

    @Test fun `casilla fisica es entero de uno a cuatro`() {
        listOf("0", "5", "28", "29", "a", "1.5").forEach { value -> assertThrows(IllegalArgumentException::class.java) { treatment(slot = value) } }
        assertEquals(4, treatment().compartimento)
    }

    @Test fun `edicion conserva identidad paciente y permite desactivar`() {
        val original = treatment()
        val changed = validateTreatmentForm("patient-1", original, "Nuevo nombre", "Otra dosis", "20:00, 08:00", "1", "2026-11-13", "2026-11-14", false)
        assertEquals(original.id, changed.id)
        assertEquals(original.patientId, changed.patientId)
        assertFalse(changed.activo)
        assertEquals("08:00", changed.horarios.first().toString())
    }

    @Test fun `edicion de paciente conserva identificador original`() {
        val original = validatePatientForm("Ana Pérez", "68", "Contacto inicial", null, "Nota inicial")
        val updated = validatePatientForm(" Ana María Pérez ", "69", " Nuevo contacto ", "content://local/photo.jpg", " Nota editada ", original)
        assertEquals(original.id, updated.id)
        assertEquals("Ana María Pérez", updated.nombre)
        assertEquals(69, updated.edad)
        assertEquals("Nuevo contacto", updated.contactoEmergencia)
        assertEquals("content://local/photo.jpg", updated.foto)
        assertEquals("Nota editada", updated.notas)
    }
}
