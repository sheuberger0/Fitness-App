package com.sheuberger.fitness.mensa

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalDate

/**
 * Liest den Wochenplan der ETH-Gastronomie (öffentliche JSON-Schnittstelle "cookpit", dieselbe, die
 * ethz.ch für die Menüseiten nutzt).
 *
 * Aufbau: weekly-rota-array (eine Woche pro Mensa) → day-of-week-array (Mo = 1) → opening-hour-array →
 * meal-time-array ("Mittag"/"Abend") → line-array (Ausgabe, z. B. "STREET") → meal.
 *
 * Achtung bei den Nährwerten: Alle gelten pro 100 g, nicht pro Portion. "energy" ist in kJ, "energy-outdated"
 * in kcal (die ETH-Webseite zeigt "Nährwerte (pro 100g): Energie 386 kJ (92 kcal)"). Bis Version 2.3 las die App
 * "energy" als kcal pro Portion; weil kJ / kcal immer 4,184 ergibt, wurde daraus für jedes Gericht eine
 * 418-g-Portion. Wie schwer eine Portion wirklich ist, gibt die ETH nicht an. Die App rechnet deshalb mit einem
 * angenommenen Gewicht ([MensaPreferences.polyPortionG]) und markiert die Werte als geschätzt.
 */
object EthMenuParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(body: String, date: LocalDate, mensa: Mensa = Mensa.Polymensa): List<Meal> {
        val root = json.parseToJsonElement(requireShallowJson(body)).obj ?: return emptyList()
        val facility = mensa.lunch?.toIntOrNull()
        val rota = root.arr("weekly-rota-array").mapNotNull { it.obj }.firstOrNull { rota ->
            val from = rota.str("valid-from")?.let(LocalDate::parse)
            val to = rota.str("valid-to")?.let(LocalDate::parse)
            (facility == null || rota.int("facility-id") == facility) &&
                from != null && to != null && !date.isBefore(from) && !date.isAfter(to)
        } ?: return emptyList()

        val day = rota.arr("day-of-week-array").mapNotNull { it.obj }
            .firstOrNull { it.int("day-of-week-code") == date.dayOfWeek.value } ?: return emptyList()

        val meals = mutableListOf<Meal>()
        for (hours in day.arr("opening-hour-array").mapNotNull { it.obj }) {
            for (mealTime in hours.arr("meal-time-array").mapNotNull { it.obj }) {
                val time = if (mealTime.str("name").orEmpty().contains("abend", ignoreCase = true)) {
                    MealTime.Dinner
                } else {
                    MealTime.Lunch
                }
                for (line in mealTime.arr("line-array").mapNotNull { it.obj }) {
                    // Noch nicht geplante Ausgaben stehen ohne "meal" im Plan.
                    val meal = line["meal"]?.obj ?: continue
                    parseMeal(mensa, time, line.str("name").orEmpty(), meal)?.let(meals::add)
                }
            }
        }
        return meals
    }

    private fun parseMeal(mensa: Mensa, time: MealTime, lineName: String, meal: JsonObject): Meal? {
        val name = meal.str("name")?.trim().orEmpty()
        // "Beachten Sie unser Tagesangebot!" steht freitagabends als Platzhalter im Plan, mit Preis und
        // Fantasie-Nährwerten. Das ist kein Gericht.
        if (name.isEmpty() || PlaceholderWords.any { name.contains(it, ignoreCase = true) }) return null

        val prices = buildMap {
            for (p in meal.arr("meal-price-array").mapNotNull { it.obj }) {
                // Unplausible Preise (0, negativ, über 50 CHF) überspringen wir wie fehlende.
                val price = Plausible.price(p.double("price")) ?: continue
                val group = when (p.int("customer-group-code")) {
                    10 -> PriceGroup.Students
                    11 -> PriceGroup.Staff
                    13 -> PriceGroup.External
                    else -> null
                } ?: continue
                put(group, price)
            }
        }

        val classes = meal.arr("meal-class-array").mapNotNull { it.obj?.str("desc")?.lowercase() }
        val vegan = "vegan" in classes
        // Preis pro 100 g ("price-unit-code" 11) heißt Buffet nach Gewicht, kein Tellergericht.
        val side = "suppe" in classes || "salat" in classes || meal.int("price-unit-code") == 11 ||
            SideWords.any { lineName.contains(it, ignoreCase = true) || name.contains(it, ignoreCase = true) }
        val verdict = NutritionCheck.per100g(
            kj = meal.double("energy"),
            kcal = meal.double("energy-outdated"),
            proteinG = meal.double("protein"),
            carbsG = meal.double("carbohydrates"),
            fatG = meal.double("fat"),
            main = !side,
            portionG = MensaPreferences.DEFAULT_POLY_PORTION_G,
        )

        return Meal(
            mensa = mensa,
            time = time,
            line = lineName.calmCase(),
            name = name.calmCase(),
            // Die ETH trennt die Zutaten mit " | ", manchmal mit Zeilenumbrüchen.
            description = meal.str("description").orEmpty()
                .replace('\n', ' ')
                .split('|').map { it.trim() }.filter { it.isNotEmpty() }
                .joinToString(", "),
            prices = prices,
            nutrition = (verdict as? Verdict.Accepted)?.nutrition,
            vegetarian = vegan || "vegetarisch" in classes,
            vegan = vegan,
            isSide = side,
            nutritionProblem = (verdict as? Verdict.Rejected)?.reason,
        )
    }

    /** Beilagen und Angebote nach Gewicht, die nicht in die Rangliste gehören. */
    private val SideWords = listOf("suppe", "smoothie", "100g", "100 g", "dessert", "salatbuffet")

    /** Einträge, die nur auf etwas anderes hinweisen ("Beachten Sie unser Tagesangebot!"). */
    private val PlaceholderWords = listOf("beachten sie")
}

// --- kleine Helfer, damit das Lesen des JSON kurz bleibt ---

/** Tiefer verschachtelt ist kein echter Menüplan (gemessen: ETH 16 Ebenen, food2050 8). */
internal const val MAX_JSON_DEPTH = 64

/**
 * Gibt [text] zurück, wenn seine Klammern ([ und {, außerhalb von Strings) höchstens [MAX_JSON_DEPTH] tief
 * verschachtelt sind, sonst IllegalArgumentException. kotlinx.serialization liest JSON rekursiv; Tausende
 * verschachtelte Klammern (kaputte oder manipulierte Antwort) führen dort zu einem StackOverflowError,
 * den MensaClient nicht abfangen würde. Diese Prüfung kostet nur einen Durchlauf über den Text.
 */
internal fun requireShallowJson(text: String): String {
    var depth = 0
    var inString = false
    var escaped = false
    for (c in text) {
        if (inString) {
            when {
                escaped -> escaped = false
                c == '\\' -> escaped = true
                c == '"' -> inString = false
            }
            continue
        }
        when (c) {
            '"' -> inString = true
            '[', '{' -> require(++depth <= MAX_JSON_DEPTH) { "JSON zu tief verschachtelt" }
            ']', '}' -> depth--
        }
    }
    return text
}

internal val JsonElement.obj: JsonObject? get() = this as? JsonObject
internal fun JsonObject.arr(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

/** Zahl, auch wenn sie als Text kommt ("6.1"). */
internal fun JsonObject.double(key: String): Double? {
    val p = this[key] as? JsonPrimitive ?: return null
    return p.doubleOrNull ?: p.content.replace(',', '.').toDoubleOrNull()
}
