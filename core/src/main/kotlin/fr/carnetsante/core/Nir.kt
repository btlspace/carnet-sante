package fr.carnetsante.core

/**
 * The French social security number (NIR, « numéro de sécurité sociale »): 13 characters and a 2-digit key. Stored
 * without spaces, in upper case. Characters 6 and 7 are the department of birth: digits, or 2A / 2B for Corsica.
 */
object Nir {
    private val shape = Regex("[1-478]\\d{2}(0[1-9]|1[0-2]|[2-9]\\d)(\\d{2}|2[AB])\\d{6}\\d{2}")

    /** [typed] without spaces, dots or dashes, in upper case: what is stored. */
    fun normalize(typed: String): String = typed.filterNot { it.isWhitespace() || it == '.' || it == '-' }.uppercase()

    /** The key of the first 13 characters: 97 minus the number modulo 97, Corsica's 2A and 2B counting as 19 and 18. */
    fun key(body: String): Int? {
        if (body.length != 13) return null
        val number = body.replace("2A", "19").replace("2B", "18").toLongOrNull() ?: return null
        return (97 - number % 97).toInt()
    }

    /** A stored number: 15 characters of the right shape whose key is right. */
    fun valid(nir: String): Boolean = shape.matches(nir) && key(nir.take(13)) == nir.takeLast(2).toInt()

    /** What is wrong with a [typed] number, in words; null when it is empty or valid. */
    fun problem(typed: String): String? {
        val nir = normalize(typed)
        return when {
            nir.isEmpty() || valid(nir) -> null
            nir.length < 15 -> "Le numéro compte 15 caractères, clé comprise : il en manque ${15 - nir.length}."
            nir.length > 15 -> "Le numéro compte 15 caractères, clé comprise : il y en a ${nir.length - 15} de trop."
            !shape.matches(nir) -> "Ce numéro ne ressemble pas à un numéro de sécurité sociale."
            else -> "La clé (les deux derniers chiffres) ne correspond pas : vérifiez le numéro."
        }
    }

    /** « 2 87 03 75 116 042 31 », as printed on a carte Vitale; [nir] as it is when it is not 15 characters. */
    fun format(nir: String): String = if (nir.length != 15) nir else
        listOf(nir.substring(0, 1), nir.substring(1, 3), nir.substring(3, 5), nir.substring(5, 7), nir.substring(7, 10), nir.substring(10, 13), nir.substring(13)).joinToString(" ")

    /** « 2 87 03 •• ••• ••• •• »: sex, year and month of birth only, for a screen someone else may see. */
    fun masked(nir: String): String = if (nir.length != 15) "•••" else "${nir.substring(0, 1)} ${nir.substring(1, 3)} ${nir.substring(3, 5)} •• ••• ••• ••"
}
