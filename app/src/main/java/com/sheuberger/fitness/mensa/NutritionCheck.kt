package com.sheuberger.fitness.mensa

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Wie eine einzelne Prüfung ausging. */
enum class CheckLevel {
    /** Bestanden. */
    Passed,

    /** Zur Info, z. B. "aus kJ umgerechnet" oder "nicht nachrechenbar". */
    Info,

    /** Verdächtig, aber nicht widerlegt: Das Gericht bleibt in der Rangliste, mit Warnzeichen. */
    Warning,
}

/** Ein Ergebnis der Prüfung, so formuliert, dass es im Detail-Sheet stehen kann. */
data class CheckNote(val level: CheckLevel, val text: String)

/** Was die Prüfung über die Nährwerte eines Gerichts sagt. */
sealed interface Verdict {
    /** Die Werte taugen (vielleicht korrigiert, das steht dann in [Nutrition.checks]). */
    data class Accepted(val nutrition: Nutrition) : Verdict

    /** Die Mensa gibt Werte an, aber sie widersprechen sich oder sind unmöglich. [reason] sagt, warum. */
    data class Rejected(val reason: String) : Verdict

    /** Die Mensa gibt keine Nährwerte an (oder nicht einmal Kalorien und Protein). */
    data object Missing : Verdict
}

/**
 * Prüft die Nährwerte der Mensen, bevor sie in die Rangliste und ins Ernährungstagebuch kommen.
 *
 * Warum es das braucht: Zwei Betreiber liefern die Werte in verschiedenen Formaten. Die ETH gibt alles pro 100 g
 * an, die Energie in kJ ("energy") und kcal ("energy-outdated"); die ZFV (UZH) gibt alles pro Portion in kcal an,
 * mit Gewicht. Bis Version 2.3 las die App die ETH-kJ als "kcal pro Portion". Weil 1 kcal = 4,184 kJ ist, sah
 * dadurch jedes Polymensa-Gericht wie eine 418-g-Portion aus. Solche Fehler (und Tippfehler der Betreiber)
 * sollen nicht mehr als echte Werte erscheinen.
 *
 * Die Prüfungen:
 * 1. Nachrechnen (Atwater-Faktoren): 1 g Protein und 1 g Kohlenhydrate liefern je etwa 4 kcal, 1 g Fett etwa
 *    9 kcal. 4·Protein + 4·Kohlenhydrate + 9·Fett muss ungefähr die angegebenen kcal ergeben. Bei den echten
 *    Gerichten beider Mensen liegt das fast immer innerhalb von ±10 %; erlaubt sind −25 % bis +33 %
 *    (Ballaststoffe und Rundung).
 * 2. kJ oder kcal: Passt die Angabe erst geteilt durch 4,184, stand dort kJ statt kcal. Dann rechnet die App
 *    um und warnt. Passt keine Lesart, gelten die Werte nicht.
 * 3. Energiedichte eines Hauptgerichts: 50 bis 400 kcal pro 100 g (gemessen: 65 bis 222), Protein höchstens
 *    40 g pro 100 g (Pouletbrust hat 31 g).
 * 4. Pro Portion (UZH) höchstens 2000 kcal und 120 g Protein.
 * 5. Dasselbe Gericht in zwei Mensen mit stark verschiedenen Werten: Warnung an beiden ([crossCheck]).
 */
object NutritionCheck {

    const val KJ_PER_KCAL = 4.184

    /** Erlaubtes Verhältnis angegebene kcal / nachgerechnete kcal. */
    const val MIN_RATIO = 0.75
    const val MAX_RATIO = 1.33

    /** Kleine Abweichungen zählen nie als Widerspruch (Rundung, z. B. bei einer Suppe mit 20 kcal pro 100 g). */
    const val SLACK_PER_100G = 15.0
    const val SLACK_PER_PORTION = 60.0

    const val MIN_KCAL_PER_100G = 50.0
    const val MAX_KCAL_PER_100G = 400.0
    const val MAX_PROTEIN_PER_100G = 40.0
    const val MAX_KCAL_PER_PORTION = 2000.0
    const val MAX_PROTEIN_PER_PORTION = 120.0

    /** Ab diesem Faktor widersprechen sich zwei Angaben zum selben Gericht. */
    const val CONFLICT_FACTOR = 1.5

    /** Gewichte außerhalb davon sind keine Portion (Tippfehler), die App nutzt sie nicht. */
    private const val MIN_WEIGHT_G = 100.0
    private const val MAX_WEIGHT_G = 1500.0

    /** Größer ist keine Energie-Angabe mehr, auch nicht in kJ (reines Fett: 900 kcal = 3766 kJ pro 100 g). */
    private const val MAX_ENERGY_PER_100G = 5000.0
    private const val MAX_ENERGY_PER_PORTION = 15000.0

    private const val INVALID = "Die Mensa gibt eine unmögliche Zahl an (z. B. negativ oder unendlich)."

    fun atwater(proteinG: Double, carbsG: Double, fatG: Double): Double = 4 * proteinG + 4 * carbsG + 9 * fatG

    /**
     * Polymensa: alle Werte pro 100 g, die Energie in kJ ([kj]) und in kcal ([kcal]). Eine 0 heißt bei der ETH
     * "keine Angabe". [main]: Hauptgericht, dann gelten auch die Grenzen für die Energiedichte.
     * Die Werte pro Portion im Ergebnis gelten für [portionG] Gramm (siehe [Nutrition.withPortion]).
     */
    fun per100g(
        kj: Double?,
        kcal: Double?,
        proteinG: Double?,
        carbsG: Double?,
        fatG: Double?,
        main: Boolean,
        portionG: Double,
    ): Verdict {
        val kjValue = kj?.takeIf { it != 0.0 }
        val kcalValue = kcal?.takeIf { it != 0.0 }
        if ((kjValue == null && kcalValue == null) || proteinG == null) return Verdict.Missing
        // Nur wirklich unmögliche Zahlen fallen hier heraus. Eine zu große kcal-Zahl kann eine kJ-Angabe sein,
        // das klärt erst die Prüfung der Lesarten unten.
        if (!valid(kcalValue, MAX_ENERGY_PER_100G) || !valid(kjValue, MAX_ENERGY_PER_100G) || !valid(proteinG, 100.0)) {
            return Verdict.Rejected(INVALID)
        }
        // Ungültige Kohlenhydrate oder Fett fehlen nur, die anderen Werte können trotzdem stimmen.
        val carbs = carbsG?.takeIf { valid(it, 100.0) }
        val fat = fatG?.takeIf { valid(it, 100.0) }

        // Mögliche Lesarten der Energie, die übliche zuerst.
        val readings = buildList {
            if (kcalValue != null) {
                val units = when {
                    kjValue == null -> null
                    close(kjValue / KJ_PER_KCAL, kcalValue) ->
                        passed("${kjValue.r} kJ = ${kcalValue.r} kcal: Die beiden Energie-Angaben passen zusammen.")
                    else -> warning(
                        "Die kcal-Angabe (${kcalValue.r}) passt nicht zur kJ-Angabe (${kjValue.r} kJ = " +
                            "${(kjValue / KJ_PER_KCAL).r} kcal). Es gilt die kcal-Angabe.",
                    )
                }
                add(Reading(kcalValue, units, plain = true))
            }
            if (kjValue != null && (kcalValue == null || !close(kjValue / KJ_PER_KCAL, kcalValue))) {
                val note = if (kcalValue == null) {
                    info("Energie nur in kJ angegeben, in kcal umgerechnet (${kjValue.r} kJ = ${(kjValue / KJ_PER_KCAL).r} kcal).")
                } else {
                    warning(
                        "Die kcal-Angabe (${kcalValue.r}) passt nicht zur kJ-Angabe (${kjValue.r} kJ = " +
                            "${(kjValue / KJ_PER_KCAL).r} kcal). Es gilt die kJ-Angabe, sie passt zu den Makros.",
                    )
                }
                add(Reading(kjValue / KJ_PER_KCAL, note, plain = kcalValue == null))
            }
            if (kcalValue != null) {
                add(
                    Reading(
                        kcalValue / KJ_PER_KCAL,
                        warning(
                            "Als kcal angegeben: ${kcalValue.r} pro 100 g. Das passt nur als kJ zu Protein, " +
                                "Kohlenhydraten und Fett, deshalb umgerechnet: ${(kcalValue / KJ_PER_KCAL).r} kcal.",
                        ),
                        plain = false,
                    ),
                )
            }
        }

        val notes = mutableListOf<CheckNote>()
        val kcal100 = when (val energy = energy(readings, proteinG, carbs, fat, SLACK_PER_100G, " pro 100 g")) {
            is Energy.Fail -> return Verdict.Rejected(energy.reason)
            is Energy.Ok -> {
                notes += energy.notes
                energy.kcal
            }
        }
        if (main) {
            densityProblem(kcal100, proteinG)?.let { return Verdict.Rejected(it) }
            notes += passed("${kcal100.r} kcal pro 100 g: üblich für ein Hauptgericht.")
        }
        return Verdict.Accepted(Per100g(kcal100, proteinG, carbs, fat).portion(portionG, notes))
    }

    /**
     * UZH: alle Werte pro Portion, dazu das Portionsgewicht. [energyUnit] steht bei food2050 neben der Zahl
     * ("kcal"); fehlt sie, gilt kcal.
     */
    fun portion(
        energy: Double?,
        energyUnit: String?,
        proteinG: Double?,
        carbsG: Double?,
        fatG: Double?,
        weightG: Double?,
        main: Boolean,
    ): Verdict {
        if (energy == null || energy == 0.0 || proteinG == null) return Verdict.Missing
        val inKj = energyUnit?.trim()?.equals("kJ", ignoreCase = true) == true
        if (!valid(energy, MAX_ENERGY_PER_PORTION) || !valid(proteinG, 300.0)) return Verdict.Rejected(INVALID)
        val carbs = carbsG?.takeIf { valid(it, 600.0) }
        val fat = fatG?.takeIf { valid(it, 300.0) }
        val weight = weightG?.takeIf { it.isFinite() && it in MIN_WEIGHT_G..MAX_WEIGHT_G }

        val stated = if (inKj) energy / KJ_PER_KCAL else energy
        val readings = buildList {
            add(Reading(stated, if (inKj) info("Energie in kJ angegeben, in kcal umgerechnet (${energy.r} kJ = ${stated.r} kcal).") else null, plain = true))
            if (!inKj) {
                add(
                    Reading(
                        stated / KJ_PER_KCAL,
                        warning(
                            "Als kcal angegeben: ${stated.r}. Das passt nur als kJ zu Protein, Kohlenhydraten und " +
                                "Fett, deshalb umgerechnet: ${(stated / KJ_PER_KCAL).r} kcal.",
                        ),
                        plain = false,
                    ),
                )
            }
        }

        val notes = mutableListOf<CheckNote>()
        val kcal = when (val result = energy(readings, proteinG, carbs, fat, SLACK_PER_PORTION, "")) {
            is Energy.Fail -> return Verdict.Rejected(result.reason)
            is Energy.Ok -> {
                notes += result.notes
                result.kcal
            }
        }
        if (main) {
            if (kcal > MAX_KCAL_PER_PORTION) return Verdict.Rejected("${kcal.r} kcal für eine Portion: unplausibel viel.")
            if (proteinG > MAX_PROTEIN_PER_PORTION) {
                return Verdict.Rejected("${proteinG.r} g Protein für eine Portion: unplausibel viel.")
            }
            if (weight != null) {
                val kcal100 = kcal / weight * 100
                densityProblem(kcal100, proteinG / weight * 100)?.let { return Verdict.Rejected(it) }
                notes += passed("${kcal100.r} kcal pro 100 g (Portion ${weight.r} g): üblich für ein Hauptgericht.")
            } else {
                notes += info("Ohne Portionsgewicht: Die Energiedichte lässt sich nicht prüfen.")
            }
        }
        return Verdict.Accepted(
            Nutrition(kcal = kcal, proteinG = proteinG, carbsG = carbs, fatG = fat, weightG = weight, estimated = false, checks = notes),
        )
    }

    /**
     * Vergleicht jedes erkannte Hauptgericht mit typischen Werten aus der Schweizer Nährwertdatenbank
     * ([DishReference]) und schreibt das Ergebnis in die Prüfung: bestanden oder Warnung.
     */
    fun referenceCheck(meals: List<Meal>): List<Meal> = meals.map { meal ->
        val comparison = DishReference.compare(meal) ?: return@map meal
        meal.copy(nutrition = meal.nutrition!!.copy(checks = meal.nutrition.checks + comparison.note()))
    }

    /**
     * Dasselbe Gericht (gleicher Name) zweimal, aber mit stark verschiedenen Werten, z. B. "Getreide Risotto" am
     * 2.12.2026: 1276 kcal in der Unteren Mensa, 690 kcal in der Mensa Irchel. Mindestens eine Angabe stimmt dann
     * nicht. Welche, lässt sich nicht sagen: Beide bekommen eine Warnung und bleiben in der Rangliste.
     *
     * Verglichen werden nur Werte, die eine Mensa pro Portion angibt. Die der Polymensa sind hochgerechnet und
     * hängen vom angenommenen Gewicht ab.
     */
    fun crossCheck(meals: List<Meal>): List<Meal> {
        val candidates = meals.indices.filter { i ->
            val m = meals[i]
            !m.isSide && m.nutrition?.estimated == false
        }
        val extra = mutableMapOf<Int, MutableList<CheckNote>>()
        for ((ai, a) in candidates.withIndex()) {
            for (b in candidates.drop(ai + 1)) {
                val one = meals[a]
                val other = meals[b]
                if (!one.name.trim().equals(other.name.trim(), ignoreCase = true)) continue
                val x = one.nutrition!!
                val y = other.nutrition!!
                if (!differs(x.kcal, y.kcal, 150.0) && !differs(x.proteinG, y.proteinG, 10.0)) continue
                // Passt eine Angabe zur Referenz (DishReference) und die andere nicht, ist klar, welche verdächtig ist.
                val oneRef = DishReference.compare(one)
                val otherRef = DishReference.compare(other)
                val oneTypical = oneRef?.typical == true
                val otherTypical = otherRef?.typical == true
                val onlyOtherSuspect = oneTypical && otherRef != null && !otherTypical
                val onlyOneSuspect = otherTypical && oneRef != null && !oneTypical
                if (!onlyOtherSuspect) extra.getOrPut(a) { mutableListOf() } += conflictNote(here = x, other = other)
                if (!onlyOneSuspect) extra.getOrPut(b) { mutableListOf() } += conflictNote(here = y, other = one)
            }
        }
        if (extra.isEmpty()) return meals
        return meals.mapIndexed { i, meal ->
            val notes = extra[i] ?: return@mapIndexed meal
            meal.copy(nutrition = meal.nutrition!!.copy(checks = meal.nutrition.checks + notes))
        }
    }

    private fun conflictNote(here: Nutrition, other: Meal): CheckNote {
        val n = other.nutrition!!
        return warning(
            "${other.mensa.title} · ${other.line} (${other.time.label}): dasselbe Gericht mit ${n.kcal.r} kcal und " +
                "${n.proteinG.r} g Protein, hier ${here.kcal.r} kcal und ${here.proteinG.r} g. " +
                "Eine der beiden Angaben stimmt wohl nicht.",
        )
    }

    private fun differs(a: Double, b: Double, minDifference: Double): Boolean =
        abs(a - b) > minDifference && max(a, b) > CONFLICT_FACTOR * min(a, b)

    // --- Bausteine ---

    /** Eine mögliche Lesart der Energie-Angabe. [plain]: so, wie die Mensa es meint (sonst eine Korrektur). */
    private class Reading(val kcal: Double, val note: CheckNote?, val plain: Boolean)

    private sealed interface Energy {
        class Ok(val kcal: Double, val notes: List<CheckNote>) : Energy
        class Fail(val reason: String) : Energy
    }

    /**
     * Wählt die erste Lesart, die zu den Makros passt. Eine Korrektur (z. B. kJ statt kcal) muss dabei wirklich
     * im Verhältnis passen, die Rundungs-Toleranz [slack] gilt nur für die übliche Lesart. Ohne Kohlenhydrate oder
     * Fett lässt sich nur prüfen, dass die bekannten Makros nicht schon mehr Energie ergeben als das ganze Gericht.
     */
    private fun energy(
        readings: List<Reading>,
        proteinG: Double,
        carbsG: Double?,
        fatG: Double?,
        slack: Double,
        basis: String,
    ): Energy {
        val first = readings.first()
        if (carbsG != null && fatG != null) {
            val computed = atwater(proteinG, carbsG, fatG)
            val chosen = readings.firstOrNull { r ->
                val ratioOk = computed > 0 && r.kcal / computed in MIN_RATIO..MAX_RATIO
                ratioOk || (r.plain && abs(r.kcal - computed) <= slack)
            } ?: return Energy.Fail(
                "Die Kalorien passen nicht zu Protein, Kohlenhydraten und Fett: angegeben ${first.kcal.r} kcal$basis, " +
                    "nachgerechnet ${computed.r} kcal.",
            )
            return Energy.Ok(
                chosen.kcal,
                listOfNotNull(
                    chosen.note,
                    passed(
                        "Kalorien passen zu Protein, Kohlenhydraten und Fett: ${chosen.kcal.r} kcal$basis, " +
                            "nachgerechnet ${computed.r} kcal.",
                    ),
                ),
            )
        }
        val known = 4 * proteinG + 4 * (carbsG ?: 0.0) + 9 * (fatG ?: 0.0)
        if (known > first.kcal * MAX_RATIO + slack) {
            return Energy.Fail(
                "Schon die angegebenen Makros ergeben ${known.r} kcal$basis, das ganze Gericht soll aber nur " +
                    "${first.kcal.r} kcal haben.",
            )
        }
        return Energy.Ok(first.kcal, listOfNotNull(first.note, info("Nicht nachrechenbar: Kohlenhydrate oder Fett fehlen.")))
    }

    /** Grund, warum die Energie- oder Proteindichte nicht zu einem Hauptgericht passt, sonst null. */
    private fun densityProblem(kcalPer100g: Double, proteinPer100g: Double): String? = when {
        kcalPer100g < MIN_KCAL_PER_100G ->
            "Nur ${kcalPer100g.r} kcal pro 100 g: zu wenig für ein Hauptgericht (üblich sind etwa 70 bis 250)."
        kcalPer100g > MAX_KCAL_PER_100G ->
            "${kcalPer100g.r} kcal pro 100 g: zu viel für ein Hauptgericht (üblich sind etwa 70 bis 250)."
        proteinPer100g > MAX_PROTEIN_PER_100G ->
            "${proteinPer100g.r} g Protein pro 100 g: mehr als in reinem Pouletfleisch."
        else -> null
    }

    /** Endliche Zahl von 0 bis [max]; null zählt als gültig (fehlt einfach). */
    private fun valid(value: Double?, max: Double): Boolean = value == null || (value.isFinite() && value >= 0 && value <= max)

    private fun close(a: Double, b: Double): Boolean = abs(a - b) <= max(2.0, 0.05 * max(a, b))

    private fun passed(text: String) = CheckNote(CheckLevel.Passed, text)
    private fun info(text: String) = CheckNote(CheckLevel.Info, text)
    private fun warning(text: String) = CheckNote(CheckLevel.Warning, text)

    private val Double.r: Int get() = roundToInt()
}
