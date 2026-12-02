package com.sheuberger.fitness.mensa

/**
 * Plausible Preise aus den Mensa-Seiten.
 *
 * Die Daten kommen aus dem Internet: Ein Tippfehler beim Betreiber oder eine manipulierte Antwort soll keine
 * Fantasiepreise in die Rangliste bringen. Ein Preis außerhalb des Bereichs oder eine nicht endliche Zahl (NaN,
 * Infinity) zählt deshalb wie ein fehlender. Die Nährwerte prüft [NutritionCheck], viel genauer als mit Bereichen.
 */
internal object Plausible {

    /** Preis in CHF: mehr als 0 (0.00 heißt "Preis fehlt noch"), höchstens 50. */
    fun price(value: Double?): Double? {
        val v = value ?: return null
        return v.takeIf { it.isFinite() && it > 0.0 && it <= 50.0 }
    }
}
