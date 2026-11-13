package com.dante.dispensalud.data.local

import androidx.room.TypeConverter
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class DatabaseConverters {
    @TypeConverter fun instantToLong(value: Instant?): Long? = value?.toEpochMilli()
    @TypeConverter fun longToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)
    @TypeConverter fun dateToLong(value: LocalDate?): Long? = value?.toEpochDay()
    @TypeConverter fun longToDate(value: Long?): LocalDate? = value?.let(LocalDate::ofEpochDay)
    @TypeConverter fun statusToString(value: StoredDoseStatus): String = value.name
    @TypeConverter fun stringToStatus(value: String): StoredDoseStatus = StoredDoseStatus.valueOf(value)
    @TypeConverter fun alertToString(value: StoredAlertType): String = value.name
    @TypeConverter fun stringToAlert(value: String): StoredAlertType = StoredAlertType.valueOf(value)

    @TypeConverter
    fun timesToString(value: List<LocalTime>): String = value.joinToString(",")

    @TypeConverter
    fun stringToTimes(value: String): List<LocalTime> =
        if (value.isEmpty()) emptyList() else value.split(',').map(LocalTime::parse)

    @TypeConverter
    fun stockToString(value: Map<Int, Int>): String =
        value.toSortedMap().entries.joinToString(",") { "${it.key}:${it.value}" }

    @TypeConverter
    fun stringToStock(value: String): Map<Int, Int> {
        if (value.isEmpty()) return emptyMap()
        val entries = value.split(',').map { entry ->
            val parts = entry.split(':')
            require(parts.size == 2) { "Stock persistido inválido" }
            val slot = parts[0].toInt()
            val count = parts[1].toInt()
            require(slot in 1..28 && count >= 0) { "Stock persistido fuera de rango" }
            slot to count
        }
        require(entries.map { it.first }.distinct().size == entries.size) { "Compartimentos repetidos" }
        return entries.toMap()
    }
}
