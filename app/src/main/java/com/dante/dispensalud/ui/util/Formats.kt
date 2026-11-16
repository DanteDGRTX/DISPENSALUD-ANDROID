package com.dante.dispensalud.ui.util

import com.dante.dispensalud.domain.model.DataConventions
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Formateo de fechas y horas en la zona de negocio (America/Lima), independiente del teléfono. */
object Formats {
    val locale: Locale = Locale.forLanguageTag("es-PE")
    val zone: ZoneId = DataConventions.zone
    private val time = DateTimeFormatter.ofPattern("HH:mm", locale)
    private val shortDate = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    private val dayHeader = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", locale)
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", locale)
    private val dateTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)
    private val weekdayInitial = DateTimeFormatter.ofPattern("EEEEE", locale)

    fun time(value: LocalTime): String = value.format(time)
    fun time(value: Instant): String = value.atZone(zone).format(time)
    fun date(value: LocalDate): String = value.format(shortDate)
    fun dayMonth(value: LocalDate): String = value.format(dayMonth)
    fun dayHeader(value: LocalDate): String = value.format(dayHeader).replaceFirstChar { it.titlecase(locale) }
    fun dateTime(value: Instant): String = value.atZone(zone).format(dateTime)
    fun weekdayInitial(value: LocalDate): String = value.format(weekdayInitial).uppercase(locale)
    fun localDate(value: Instant): LocalDate = value.atZone(zone).toLocalDate()
    fun today(): LocalDate = LocalDate.now(zone)
}

/** Normaliza texto para búsquedas sin distinguir mayúsculas ni tildes. */
fun String.searchKey(): String = Normalizer.normalize(trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "")

fun matchesSearch(text: String, query: String): Boolean {
    val key = query.searchKey()
    return key.isEmpty() || text.searchKey().contains(key)
}

/** Conversión entre LocalDate y los milisegundos UTC que usan los DatePicker de Material 3. */
fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()
fun Long.pickerMillisToLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.of("UTC")).toLocalDate()
