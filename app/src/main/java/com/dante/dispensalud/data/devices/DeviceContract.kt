package com.dante.dispensalud.data.devices

import org.json.JSONArray
import org.json.JSONObject

/** Validate before exposing JSON to the screen; incomplete upstream data stays an operation error. */
object DeviceContract {
    private fun JSONArray.objects()=(0 until length()).map { getJSONObject(it) }
    private fun JSONObject.identity() {
        require(getString("id").matches(Regex("[a-f0-9]{24}")))
        require(getString("name").isNotBlank())
        getJSONArray("lowStock")
    }
    fun list(result:JSONObject):JSONArray = result.getJSONArray("devices").also { rows -> rows.objects().forEach { it.identity() } }
    fun detail(result:JSONObject):JSONObject = result.also { d ->
        d.identity();require(d.getString("role") in setOf("owner","caregiver","viewer"))
        require(d.getLong("revision")>=0);d.getString("ownerUid");d.getJSONObject("members")
        if(!d.isNull("lastSeen"))d.getLong("lastSeen")
        val slots=d.getJSONArray("slots").objects();require(slots.size==4)
        require(slots.map { it.getInt("slot") }.toSet()==setOf(1,2,3,4))
        slots.forEach { s ->
            s.getInt("stock");s.getInt("units");s.getInt("threshold");s.getBoolean("decrementOnAccess")
            if(!s.isNull("treatmentId"))s.getString("treatmentId")
        }
        d.getJSONArray("patients").objects().forEach { it.getString("id");it.getString("name") }
        d.getJSONArray("treatments").objects().forEach { t ->
            t.getString("id");t.getString("patientId");t.getString("medicamento");t.getInt("compartimento")
            t.getLong("revision");t.getBoolean("activo");t.getLong("fechaInicio")
            if(!t.isNull("fechaFin"))t.getLong("fechaFin")
            val hours=t.getJSONArray("horarios");(0 until hours.length()).forEach { hours.getString(it) }
        }
        d.getJSONArray("events").objects().forEach { event ->
            require(event.getString("kind") in setOf("ACCESS","ALERT","SILENCED","MISSED"))
            require(event.getInt("slot") in 1..4)
        }
    }
}
