package com.sheuberger.fitness.mensa

// Datenmodell für die Mensa-Rangliste. Die Menüs kommen live aus dem Internet und werden nicht in der
// Datenbank gespeichert. Deshalb gibt es hier keine Room-Entities, und an der Datenbank ändert sich nichts.

enum class University(val label: String) { ETH("ETH"), UZH("UZH") }

/**
 * Die Mensen, deren Menüs die App liest.
 * [slug] ist bei der UZH der Pfad auf app.food2050.ch (dort veröffentlicht der Betreiber ZFV die Menüs),
 * bei der ETH die "facility"-Nummer der ETH-Gastronomie.
 */
enum class Mensa(
    val title: String,
    val university: University,
    val place: String,
    internal val lunch: String?,
    internal val dinner: String? = null,
) {
    Polymensa("Polymensa", University.ETH, "ETH Zentrum", lunch = "9", dinner = "9"),
    UzhObere(
        "Obere Mensa", University.UZH, "UZH Zentrum",
        lunch = "universitat-zurich,campus-zentrum/obere-mensa/lunch",
    ),
    UzhUntere(
        "Untere Mensa", University.UZH, "UZH Zentrum",
        lunch = "universitat-zurich,campus-zentrum/untere-mensa/mittagsverpflegung",
        dinner = "universitat-zurich,campus-zentrum/untere-mensa/abendverpflegung",
    ),
    UzhIrchel(
        "Mensa Irchel", University.UZH, "UZH Irchel",
        lunch = "universitat-zurich,campus-irchel/mensa/mittagsverpflegung",
    ),
    ;

    fun source(time: MealTime): String? = if (time == MealTime.Lunch) lunch else dinner
}

enum class MealTime(val label: String) { Lunch("Mittag"), Dinner("Abend") }

/** Preiskategorie. Beide Mensen haben dieselben drei Stufen, nur heißen sie leicht anders. */
enum class PriceGroup(val label: String) {
    Students("Studierende"),
    Staff("Mitarbeitende"),
    External("Externe"),
}

/**
 * Nährwerte für eine ganze Portion, geprüft von [NutritionCheck].
 *
 * [estimated]: Die Polymensa gibt alle Nährwerte nur pro 100 g an ([per100g]) und verrät nicht, wie schwer eine
 * Portion ist. Die Werte pro Portion sind dann mit einem angenommenen Gewicht ([weightG]) hochgerechnet, das sich
 * in den Mensa-Einstellungen ändern lässt (siehe [withPortion]).
 * [checks]: was die Prüfung ergeben hat, fürs Detail-Sheet.
 */
data class Nutrition(
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double?,
    val fatG: Double?,
    val weightG: Double?,
    val estimated: Boolean,
    val per100g: Per100g? = null,
    val checks: List<CheckNote> = emptyList(),
) {
    /** Die Prüfung hat etwas Verdächtiges gefunden, das die Werte aber nicht widerlegt (Warnzeichen in der Liste). */
    val doubtful: Boolean get() = checks.any { it.level == CheckLevel.Warning }

    /** Angaben pro 100 g auf eine Portion von [grams] Gramm hochgerechnet. Angaben pro Portion bleiben, wie sie sind. */
    fun withPortion(grams: Double): Nutrition = per100g?.portion(grams, checks) ?: this
}

/** Nährwerte pro 100 g, so wie die Polymensa sie angibt (kcal schon aus kJ umgerechnet, falls nötig). */
data class Per100g(val kcal: Double, val proteinG: Double, val carbsG: Double?, val fatG: Double?) {
    fun portion(grams: Double, checks: List<CheckNote> = emptyList()): Nutrition {
        val factor = grams / 100
        return Nutrition(
            kcal = kcal * factor,
            proteinG = proteinG * factor,
            carbsG = carbsG?.times(factor),
            fatG = fatG?.times(factor),
            weightG = grams,
            estimated = true,
            per100g = this,
            checks = checks,
        )
    }
}

data class Meal(
    val mensa: Mensa,
    val time: MealTime,
    /** Ausgabe/Linie, z. B. "STREET" (ETH) oder "Menu 1" (UZH). */
    val line: String,
    val name: String,
    val description: String,
    val prices: Map<PriceGroup, Double>,
    val nutrition: Nutrition?,
    val vegetarian: Boolean,
    val vegan: Boolean,
    /** Suppe, Salat, Dessert, Buffet nach Gewicht: zählt nicht als Hauptgericht. */
    val isSide: Boolean,
    /**
     * Warum die Nährwerte der Mensa nicht gelten: Sie gibt zwar welche an, aber sie haben die Prüfung nicht
     * bestanden ([NutritionCheck]). Dann ist [nutrition] null, und das Gericht steht nicht in der Rangliste.
     */
    val nutritionProblem: String? = null,
) {
    val id: String get() = "${mensa.name}|${time.name}|$line|$name"
    fun price(group: PriceGroup): Double? = prices[group]

    /** Dasselbe Gericht, Angaben pro 100 g (Polymensa) auf [grams] Gramm pro Portion gerechnet. */
    fun withPortion(grams: Double): Meal =
        if (nutrition?.per100g == null) this else copy(nutrition = nutrition.withPortion(grams))
}

/** Was beim Laden eines Tages herauskam. Eine Mensa kann ausfallen, ohne dass die anderen fehlen. */
data class DayMenu(
    val meals: List<Meal>,
    val failed: Set<Mensa>,
) {
    /** Alle Gerichte mit Angaben pro 100 g (Polymensa) auf [grams] Gramm pro Portion gerechnet. */
    fun withPortion(grams: Double): DayMenu = copy(meals = meals.map { it.withPortion(grams) })
}

/** "PANIERTES SCHNITZEL" -> "Paniertes Schnitzel". Die UZH schreibt Gerichte komplett in Großbuchstaben. */
internal fun String.calmCase(): String {
    val letters = filter { it.isLetter() }
    if (letters.isEmpty() || letters.any { it.isLowerCase() }) return trim()
    return lowercase().split(' ').joinToString(" ") { word ->
        word.replaceFirstChar { it.titlecase() }
    }.trim()
}
