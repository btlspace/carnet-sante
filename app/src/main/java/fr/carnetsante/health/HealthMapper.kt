package fr.carnetsante.health

import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.*
import fr.carnetsante.core.*
import kotlinx.serialization.json.*
import java.time.*
import kotlin.reflect.KClass

object HealthMapper {
    val types: Map<String, KClass<out Record>> = linkedMapOf(
        "Weight" to WeightRecord::class, "Height" to HeightRecord::class, "BloodPressure" to BloodPressureRecord::class,
        "HeartRate" to HeartRateRecord::class, "BloodGlucose" to BloodGlucoseRecord::class, "OxygenSaturation" to OxygenSaturationRecord::class,
        "BodyTemperature" to BodyTemperatureRecord::class, "Steps" to StepsRecord::class, "SleepSession" to SleepSessionRecord::class, "ExerciseSession" to ExerciseSessionRecord::class
    )
    fun toRecord(e: Entry, clientVersion: Long): Record {
        require(e.source == Source.MANUAL)
        val date = runCatching { OffsetDateTime.parse(e.date) }.getOrElse { throw IllegalArgumentException("${e.title} : ajoutez une heure et un fuseau avant publication.") }
        val time = date.toInstant(); val offset = date.offset
        val metadata = Metadata.manualEntry(clientRecordId = e.id, clientRecordVersion = clientVersion)
        val v = Clinical.value(e) ?: 0.0
        fun end(): Instant = runCatching { OffsetDateTime.parse(e.resource.obj("effectivePeriod").text("end")).toInstant() }.getOrElse { throw IllegalArgumentException("La durée de l'activité est obligatoire.") }
        return when (e.healthType) {
            "Weight" -> WeightRecord(time = time, zoneOffset = offset, weight = Mass.kilograms(v), metadata = metadata)
            "Height" -> HeightRecord(time = time, zoneOffset = offset, height = Length.meters(v / 100.0), metadata = metadata)
            "BloodPressure" -> {
                val parts = Clinical.componentQuantities(e).map { it["value"]!!.jsonPrimitive.double }
                BloodPressureRecord(time = time, zoneOffset = offset, systolic = Pressure.millimetersOfMercury(parts[0]), diastolic = Pressure.millimetersOfMercury(parts[1]), metadata = metadata)
            }
            "HeartRate" -> HeartRateRecord(startTime = time, startZoneOffset = offset, endTime = time.plusSeconds(1), endZoneOffset = offset, samples = listOf(HeartRateRecord.Sample(time, v.toLong())), metadata = metadata)
            "BloodGlucose" -> BloodGlucoseRecord(time = time, zoneOffset = offset, level = BloodGlucose.milligramsPerDeciliter(v), metadata = metadata)
            "OxygenSaturation" -> OxygenSaturationRecord(time = time, zoneOffset = offset, percentage = Percentage(v), metadata = metadata)
            "BodyTemperature" -> BodyTemperatureRecord(time = time, zoneOffset = offset, temperature = Temperature.celsius(v), metadata = metadata)
            "Steps" -> StepsRecord(startTime = time, startZoneOffset = offset, endTime = end(), endZoneOffset = offset, count = v.toLong(), metadata = metadata)
            "SleepSession" -> SleepSessionRecord(startTime = time, startZoneOffset = offset, endTime = end(), endZoneOffset = offset, title = e.title, notes = e.notes, metadata = metadata)
            "ExerciseSession" -> ExerciseSessionRecord(startTime = time, startZoneOffset = offset, endTime = end(), endZoneOffset = offset, exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT, title = e.title, notes = e.notes, metadata = metadata)
            else -> throw IllegalArgumentException("Type Health Connect non pris en charge.")
        }
    }
    fun fromRecord(record: Record, profileId: String): Entry {
        val type = types.entries.single { it.value.isInstance(record) }.key
        val m = measures.single { it.type == type }
        val time = when (record) {
            is WeightRecord -> record.time; is HeightRecord -> record.time; is BloodPressureRecord -> record.time
            is BloodGlucoseRecord -> record.time; is OxygenSaturationRecord -> record.time; is BodyTemperatureRecord -> record.time
            is HeartRateRecord -> record.startTime; is StepsRecord -> record.startTime; is SleepSessionRecord -> record.startTime; is ExerciseSessionRecord -> record.startTime
            else -> error("Type inconnu")
        }
        val end = when (record) { is HeartRateRecord -> record.endTime; is StepsRecord -> record.endTime; is SleepSessionRecord -> record.endTime; is ExerciseSessionRecord -> record.endTime; else -> null }
        val value = when (record) {
            is WeightRecord -> record.weight.inKilograms; is HeightRecord -> record.height.inMeters * 100.0
            is HeartRateRecord -> record.samples.map { it.beatsPerMinute }.average().takeIf { it.isFinite() }
            is BloodGlucoseRecord -> record.level.inMilligramsPerDeciliter; is OxygenSaturationRecord -> record.percentage.value
            is BodyTemperatureRecord -> record.temperature.inCelsius; is StepsRecord -> record.count.toDouble()
            is SleepSessionRecord -> Duration.between(record.startTime, record.endTime).toMinutes().toDouble()
            is ExerciseSessionRecord -> Duration.between(record.startTime, record.endTime).toMinutes().toDouble()
            else -> null
        }
        fun quantity(v: Double) = buildJsonObject { put("value", v); put("unit", m.unit); put("system", "http://unitsofmeasure.org"); put("code", m.ucum) }
        val resource = buildJsonObject {
            put("resourceType", "Observation"); put("status", "final"); put("code", coding("http://loinc.org", m.code, m.label))
            putJsonObject("subject") { put("reference", "Patient/$profileId") }
            putJsonArray("category") { add(coding("http://terminology.hl7.org/CodeSystem/observation-category", if (type in setOf("Steps", "SleepSession", "ExerciseSession")) "activity" else "vital-signs")) }
            if (end != null) putJsonObject("effectivePeriod") { put("start", time.toString()); put("end", end.toString()) } else put("effectiveDateTime", time.toString())
            if (value != null) put("valueQuantity", quantity(value))
            if (record is BloodPressureRecord) putJsonArray("component") {
                listOf("8480-6" to record.systolic.inMillimetersOfMercury, "8462-4" to record.diastolic.inMillimetersOfMercury).forEach { (code, v) -> add(buildJsonObject { put("code", coding("http://loinc.org", code)); put("valueQuantity", quantity(v)) }) }
            }
            // Preserve sleep staging and source metadata in a namespaced extension; heart rate samples are not kept (see DailySummary).
            putJsonArray("extension") {
                add(buildJsonObject {
                    put("url", "https://carnet.invalid/fhir/StructureDefinition/health-connect-record")
                    put("valueString", buildJsonObject {
                        put("id", record.metadata.id); put("origin", record.metadata.dataOrigin.packageName); put("lastModified", record.metadata.lastModifiedTime.toString())
                        put("recordingMethod", record.metadata.recordingMethod)
                        if (record is SleepSessionRecord) putJsonArray("stages") { record.stages.forEach { s -> add(buildJsonObject { put("start", s.startTime.toString()); put("end", s.endTime.toString()); put("stage", s.stage) }) } }
                        if (record is ExerciseSessionRecord) put("exerciseType", record.exerciseType)
                    }.toString())
                })
            }
        }
        return Entry(profileId = profileId, category = if (type in setOf("Steps", "SleepSession", "ExerciseSession")) Category.ACTIVITY else Category.MEASURE,
            title = when (record) {
                is HeartRateRecord -> "Fréquence cardiaque (moyenne)"
                // The source app's title, or the type in French: "Séance d’activité" alone says nothing of what was done.
                is ExerciseSessionRecord -> record.title?.takeIf { it.isNotBlank() } ?: ExerciseTypes.label(record.exerciseType)
                else -> m.label
            },
            date = time.toString(), source = Source.HEALTH_CONNECT, sourceKey = record.metadata.id, sourceLabel = record.metadata.dataOrigin.packageName,
            resource = resource, healthType = type)
    }
}
