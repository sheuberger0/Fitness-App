package com.sheuberger.fitness.mensa

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Typische Energiedichte bekannter Gerichte, aus der Schweizer Nährwertdatenbank (BLV, V 7.1, dieselbe Tabelle wie
 * `assets/naehrwerte/blv.tsv`; DishReferenceTest prüft jede ID und Zahl dort).
 *
 * Wozu: Die Mensen messen ihre Gerichte nicht, sie rechnen die Werte aus dem Rezept. Ein Fehler im Rezept (z. B.
 * doppelt so viel Getreide) ergibt Werte, die in sich stimmig sind, also die Atwater-Prüfung bestehen. So der
 * Getreide Risotto der Unteren Mensa am 2.12.2026: 220 kcal pro 100 g, ein Risotto hat sonst 125 bis 172.
 * Weicht ein Gericht so stark vom Typischen ab, bekommt es eine Warnung.
 *
 * Nur Gerichte, bei denen der Name den ganzen Teller beschreibt (Risotto, Lasagne, Pizza …). Bei "Schnitzel mit
 * Pommes" sagt der Wert für ein Schnitzel allein nichts über den Teller.
 */
object DishReference {

    /** Eine Gerichtsart mit ihren BLV-Einträgen: ID in der Nährwertdatenbank to kcal pro 100 g. */
    class Kind(val label: String, private val pattern: Regex, val blv: List<Pair<Int, Double>>) {
        val blvKcalPer100g: List<Double> get() = blv.map { it.second }

        fun matches(name: String): Boolean = pattern.containsMatchIn(name.lowercase())

        /** Der mittlere Wert der Referenzen (Median), daran wird gemessen. */
        val typical: Double get() = blvKcalPer100g.sorted().let { v ->
            if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2
        }
    }

    /**
     * Ab so viel mehr (oder weniger) als typisch gilt ein Wert als unglaubwürdig. Abgestimmt mit allen Gerichten
     * der ETH-Betriebe und 80 UZH-Gerichten der Woche vom 30.11.2026: Nur der Risotto der Unteren Mensa (1,7-fach)
     * fällt auf; ein Weizenotto (172 statt 129) oder Chili mit Reis (160 statt 118) liegen noch darunter.
     */
    const val MAX_FACTOR = 1.6
    const val MIN_FACTOR = 0.5

    val kinds = listOf(
        // Risotto ohne Käse, mit Käse, Tomatenrisotto, Pilzrisotto, Weizenotto
        Kind("Risotto", Regex("""risotto|\p{L}+otto\b"""), listOf(1584 to 125.0, 14255 to 144.0, 10567 to 125.0, 1585 to 129.0, 1588 to 172.0)),
        // Gemüselasagne, Fleischlasagne
        Kind("Lasagne", Regex("lasagne"), listOf(1666 to 133.0, 1664 to 154.0)),
        // mit Gemüse, Margherita, Hawaii, Calzone, al tonno, Prosciutto, Prosciutto e Funghi, Quattro Formaggi
        Kind(
            "Pizza",
            Regex("pizza"),
            listOf(1540 to 125.0, 1535 to 238.0, 1534 to 196.0, 1533 to 225.0, 1532 to 225.0, 1538 to 219.0, 1537 to 205.0, 1539 to 297.0),
        ),
        Kind("Chili", Regex("""chili (con|sin) carne"""), listOf(1648 to 118.0)),
        Kind("Älplermagronen", Regex("älplermagronen"), listOf(1478 to 180.0)),
        // Bami Goreng, Nasi Goreng
        Kind("Bami/Nasi Goreng", Regex("goreng"), listOf(1577 to 130.0, 1579 to 125.0)),
        // mit Poulet, mit Kalbfleisch
        Kind("Riz Casimir", Regex("casimir"), listOf(1675 to 126.0, 1677 to 124.0)),
        Kind("Capuns", Regex("capuns"), listOf(1692 to 166.0)),
        // mit Poulet, mit Fisch, Cheeseburger, Hamburger doppelt
        Kind("Burger", Regex("burger"), listOf(13460 to 247.0, 13461 to 262.0, 14024 to 281.0, 14025 to 258.0)),
        Kind("Flammkuchen", Regex("flammkuchen"), listOf(1504 to 263.0)),
    )

    fun kindOf(name: String): Kind? = kinds.firstOrNull { it.matches(name) }

    /** Energiedichte eines Gerichts, falls bekannt: angegeben pro 100 g (Polymensa) oder Portion durch Gewicht (UZH). */
    fun kcalPer100g(nutrition: Nutrition): Double? =
        nutrition.per100g?.kcal ?: nutrition.weightG?.takeIf { it > 0 }?.let { nutrition.kcal / it * 100 }

    /** Wie das Gericht zur Referenz passt. null: keine passende Gerichtsart oder kein Gewicht bekannt. */
    fun compare(meal: Meal): Comparison? {
        val n = meal.nutrition ?: return null
        if (meal.isSide) return null
        val kind = kindOf(meal.name) ?: return null
        val kcal100 = kcalPer100g(n) ?: return null
        return Comparison(kind, kcal100)
    }

    class Comparison(val kind: Kind, val kcalPer100g: Double) {
        val factor: Double get() = kcalPer100g / kind.typical
        val typical: Boolean get() = factor in MIN_FACTOR..MAX_FACTOR

        private val range: String get() =
            "${kind.blvKcalPer100g.min().roundToInt()} bis ${kind.blvKcalPer100g.max().roundToInt()}"

        fun note(): CheckNote = if (typical) {
            CheckNote(
                CheckLevel.Passed,
                "${kcalPer100g.roundToInt()} kcal pro 100 g: passt zu einem typischen ${kind.label} " +
                    "(Schweizer Nährwertdatenbank: $range kcal pro 100 g).",
            )
        } else {
            val how = if (factor > 1) "${String.format(Locale.ROOT, "%.1f", factor).replace('.', ',')}-mal so viel wie" else "viel weniger als"
            CheckNote(
                CheckLevel.Warning,
                "${kcalPer100g.roundToInt()} kcal pro 100 g: $how ein typischer ${kind.label} (Schweizer " +
                    "Nährwertdatenbank: $range kcal pro 100 g). Vermutlich stimmt das Rezept der Mensa nicht.",
            )
        }
    }
}
