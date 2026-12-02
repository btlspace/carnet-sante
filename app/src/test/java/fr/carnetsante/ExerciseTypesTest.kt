package fr.carnetsante

import androidx.health.connect.client.records.ExerciseSessionRecord
import fr.carnetsante.health.ExerciseTypes
import org.junit.Assert.*
import org.junit.Test

class ExerciseTypesTest {
    @Test fun runningIsCourseAPied() { assertEquals("Course à pied", ExerciseTypes.label(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING)) }
    @Test fun missingOrUnknownTypeFallsBack() {
        assertEquals("Séance d’activité", ExerciseTypes.label(null))
        assertEquals("Séance d’activité", ExerciseTypes.label(9999))
    }
    @Test fun everyLabelIsNamed() { assertTrue(ExerciseTypes.labels.values.all { it.isNotBlank() }); assertTrue(ExerciseTypes.labels.size > 50) }
}
