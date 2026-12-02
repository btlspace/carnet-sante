package fr.carnetsante.health

import androidx.health.connect.client.records.ExerciseSessionRecord as E

/** French names of the Health Connect exercise types, for sessions that an app wrote without a title. */
object ExerciseTypes {
    const val FALLBACK = "Séance d’activité"
    val labels: Map<Int, String> = mapOf(
        E.EXERCISE_TYPE_OTHER_WORKOUT to FALLBACK, E.EXERCISE_TYPE_BADMINTON to "Badminton", E.EXERCISE_TYPE_BASEBALL to "Baseball",
        E.EXERCISE_TYPE_BASKETBALL to "Basket-ball", E.EXERCISE_TYPE_BIKING to "Vélo", E.EXERCISE_TYPE_BIKING_STATIONARY to "Vélo d’appartement",
        E.EXERCISE_TYPE_BOOT_CAMP to "Bootcamp", E.EXERCISE_TYPE_BOXING to "Boxe", E.EXERCISE_TYPE_CALISTHENICS to "Callisthénie",
        E.EXERCISE_TYPE_CRICKET to "Cricket", E.EXERCISE_TYPE_DANCING to "Danse", E.EXERCISE_TYPE_ELLIPTICAL to "Vélo elliptique",
        E.EXERCISE_TYPE_EXERCISE_CLASS to "Cours collectif", E.EXERCISE_TYPE_FENCING to "Escrime", E.EXERCISE_TYPE_FOOTBALL_AMERICAN to "Football américain",
        E.EXERCISE_TYPE_FOOTBALL_AUSTRALIAN to "Football australien", E.EXERCISE_TYPE_FRISBEE_DISC to "Frisbee", E.EXERCISE_TYPE_GOLF to "Golf",
        E.EXERCISE_TYPE_GUIDED_BREATHING to "Respiration guidée", E.EXERCISE_TYPE_GYMNASTICS to "Gymnastique", E.EXERCISE_TYPE_HANDBALL to "Handball",
        E.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING to "Entraînement fractionné (HIIT)", E.EXERCISE_TYPE_HIKING to "Randonnée",
        E.EXERCISE_TYPE_ICE_HOCKEY to "Hockey sur glace", E.EXERCISE_TYPE_ICE_SKATING to "Patinage sur glace", E.EXERCISE_TYPE_MARTIAL_ARTS to "Arts martiaux",
        E.EXERCISE_TYPE_PADDLING to "Pagaie", E.EXERCISE_TYPE_PARAGLIDING to "Parapente", E.EXERCISE_TYPE_PILATES to "Pilates",
        E.EXERCISE_TYPE_RACQUETBALL to "Racquetball", E.EXERCISE_TYPE_ROCK_CLIMBING to "Escalade", E.EXERCISE_TYPE_ROLLER_HOCKEY to "Roller hockey",
        E.EXERCISE_TYPE_ROWING to "Aviron", E.EXERCISE_TYPE_ROWING_MACHINE to "Rameur", E.EXERCISE_TYPE_RUGBY to "Rugby",
        E.EXERCISE_TYPE_RUNNING to "Course à pied", E.EXERCISE_TYPE_RUNNING_TREADMILL to "Course sur tapis", E.EXERCISE_TYPE_SAILING to "Voile",
        E.EXERCISE_TYPE_SCUBA_DIVING to "Plongée sous-marine", E.EXERCISE_TYPE_SKATING to "Patinage", E.EXERCISE_TYPE_SKIING to "Ski",
        E.EXERCISE_TYPE_SNOWBOARDING to "Snowboard", E.EXERCISE_TYPE_SNOWSHOEING to "Raquettes", E.EXERCISE_TYPE_SOCCER to "Football",
        E.EXERCISE_TYPE_SOFTBALL to "Softball", E.EXERCISE_TYPE_SQUASH to "Squash", E.EXERCISE_TYPE_STAIR_CLIMBING to "Montée d’escaliers",
        E.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE to "Simulateur d’escaliers", E.EXERCISE_TYPE_STRENGTH_TRAINING to "Renforcement musculaire",
        E.EXERCISE_TYPE_STRETCHING to "Étirements", E.EXERCISE_TYPE_SURFING to "Surf", E.EXERCISE_TYPE_SWIMMING_OPEN_WATER to "Natation en eau libre",
        E.EXERCISE_TYPE_SWIMMING_POOL to "Natation en piscine", E.EXERCISE_TYPE_TABLE_TENNIS to "Tennis de table", E.EXERCISE_TYPE_TENNIS to "Tennis",
        E.EXERCISE_TYPE_VOLLEYBALL to "Volley-ball", E.EXERCISE_TYPE_WALKING to "Marche", E.EXERCISE_TYPE_WATER_POLO to "Water-polo",
        E.EXERCISE_TYPE_WEIGHTLIFTING to "Haltérophilie", E.EXERCISE_TYPE_WHEELCHAIR to "Fauteuil roulant", E.EXERCISE_TYPE_YOGA to "Yoga",
    )
    /** Label of an exercise type; a missing or unknown type (newer Health Connect) falls back to the generic name. */
    fun label(type: Int?): String = type?.let { labels[it] } ?: FALLBACK
}
