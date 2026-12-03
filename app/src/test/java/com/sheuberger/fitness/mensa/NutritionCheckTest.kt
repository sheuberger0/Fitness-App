package com.sheuberger.fitness.mensa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Die Prüfung der Nährwerte ([NutritionCheck]) mit erfundenen Grenzfällen. Echte Fälle (kJ statt kcal bei einem
 * Curry der Polymensa, zwei verschiedene Risotti der UZH) prüft MensaParserTest mit den echten Daten.
 */
class NutritionCheckTest {

    // --- UZH: Werte pro Portion ---

    /** Poulet Cordon Bleu, Mensa Irchel, 2.12.2026: 714 kcal, nachgerechnet 687 kcal. */
    private fun uzh(
        energy: Double? = 714.5,
        unit: String? = "kcal",
        protein: Double? = 32.9,
        carbs: Double? = 72.7,
        fat: Double? = 29.4,
        weight: Double? = 600.0,
        main: Boolean = true,
    ) = NutritionCheck.portion(energy, unit, protein, carbs, fat, weight, main)

    private fun Verdict.accepted(): Nutrition {
        assertTrue("Erwartet: angenommen, war $this", this is Verdict.Accepted)
        return (this as Verdict.Accepted).nutrition
    }

    private fun Verdict.rejected(): String {
        assertTrue("Erwartet: abgelehnt, war $this", this is Verdict.Rejected)
        return (this as Verdict.Rejected).reason
    }

    @Test
    fun stimmigeWerteBleibenUnveraendert() {
        val n = uzh().accepted()
        assertEquals(714.5, n.kcal, 0.001)
        assertEquals(32.9, n.proteinG, 0.001)
        assertEquals(600.0, n.weightG!!, 0.001)
        assertFalse(n.estimated)
        assertFalse(n.doubtful)
        assertTrue(n.checks.all { it.level == CheckLevel.Passed })
        assertTrue(n.checks.any { "nachgerechnet 687 kcal" in it.text })
    }

    @Test
    fun kjAlsKcalAngegeben_wirdErkanntUndUmgerechnet() {
        // 714,5 kcal sind 2989 kJ. Steht 2989 als "kcal" da, passt das erst geteilt durch 4,184 zu den Makros.
        val n = uzh(energy = 714.5 * NutritionCheck.KJ_PER_KCAL).accepted()
        assertEquals(714.5, n.kcal, 0.01)
        assertTrue(n.doubtful)
        assertTrue(n.checks.any { it.level == CheckLevel.Warning && "kJ" in it.text })
    }

    @Test
    fun einheitKj_wirdOhneWarnungUmgerechnet() {
        val n = uzh(energy = 714.5 * NutritionCheck.KJ_PER_KCAL, unit = "kJ").accepted()
        assertEquals(714.5, n.kcal, 0.01)
        assertFalse(n.doubtful)
        assertTrue(n.checks.any { it.level == CheckLevel.Info && "kJ" in it.text })
    }

    @Test
    fun kalorienPassenNichtZuDenMakros_werdenAbgelehnt() {
        // 4·20 + 4·50 + 9·10 = 370 kcal. Angegeben 2400: als kcal viel zu viel, als kJ (574 kcal) auch.
        val reason = uzh(energy = 2400.0, protein = 20.0, carbs = 50.0, fat = 10.0, weight = 800.0).rejected()
        assertTrue(reason, "passen nicht" in reason && "2400" in reason && "370" in reason)
    }

    @Test
    fun kleineAbweichungenZaehlenNicht() {
        // +33 % ist die Grenze: 4·20 + 4·50 + 9·10 = 370; 490 kcal (+32 %) gehen durch, 520 (+41 %) nicht.
        uzh(energy = 490.0, protein = 20.0, carbs = 50.0, fat = 10.0, weight = 450.0).accepted()
        uzh(energy = 520.0, protein = 20.0, carbs = 50.0, fat = 10.0, weight = 450.0).rejected()
    }

    @Test
    fun hauptgericht_energiedichteUndPortionsgrenzen() {
        // 1900 kcal auf 400 g sind 475 kcal pro 100 g: so dicht ist kein Tellergericht.
        assertTrue("pro 100 g" in uzh(energy = 1900.0, protein = 40.0, carbs = 150.0, fat = 120.0, weight = 400.0).rejected())
        // 2500 kcal für eine Portion, auch wenn sie stimmig wären.
        assertTrue("Portion" in uzh(energy = 2500.0, protein = 60.0, carbs = 300.0, fat = 115.0, weight = 1000.0).rejected())
        // 150 g Protein für eine Portion.
        assertTrue("Protein" in uzh(energy = 1100.0, protein = 150.0, carbs = 50.0, fat = 32.0, weight = 700.0).rejected())
        // Als Beilage gelten die Grenzen für Hauptgerichte nicht (Dessert: 323 kcal pro 100 g ist normal).
        uzh(energy = 193.5, protein = 3.1, carbs = 15.0, fat = 13.4, weight = 60.0, main = false).accepted()
    }

    @Test
    fun ohneGewicht_keineDichtepruefung_aberEinHinweis() {
        val n = uzh(weight = null).accepted()
        assertTrue(n.checks.any { it.level == CheckLevel.Info && "Portionsgewicht" in it.text })
        // Ein unmögliches Gewicht (Tippfehler) zählt wie keines.
        assertEquals(null, uzh(weight = 5.0).accepted().weightG)
    }

    @Test
    fun ohneKohlenhydrateOderFett_nurGrobePruefung() {
        val n = uzh(carbs = null).accepted()
        assertTrue(n.checks.any { it.level == CheckLevel.Info && "nicht nachrechenbar" in it.text.lowercase() })
        // Ungültige Werte fehlen nur, statt alles zu verwerfen.
        assertEquals(null, uzh(fat = Double.NaN).accepted().fatG)
        // Aber schon 100 g Protein (400 kcal) passen nicht in ein Gericht mit 200 kcal.
        uzh(energy = 200.0, protein = 100.0, carbs = null, fat = null, weight = 500.0).rejected()
    }

    @Test
    fun unmoeglicheZahlen_werdenAbgelehnt_fehlendeFehlenEinfach() {
        uzh(energy = Double.POSITIVE_INFINITY).rejected()
        uzh(protein = -5.0).rejected()
        assertEquals(Verdict.Missing, uzh(energy = null))
        assertEquals(Verdict.Missing, uzh(energy = 0.0))
        assertEquals(Verdict.Missing, uzh(protein = null))
    }

    // --- Polymensa: Werte pro 100 g ---

    /** Pasta con ratatouille, Polymensa, 2.12.2026: 489 kJ = 117 kcal pro 100 g. */
    private fun eth(
        kj: Double? = 489.0,
        kcal: Double? = 117.0,
        protein: Double? = 4.8,
        carbs: Double? = 15.0,
        fat: Double? = 3.8,
        main: Boolean = true,
        portion: Double = 550.0,
    ) = NutritionCheck.per100g(kj, kcal, protein, carbs, fat, main, portion)

    @Test
    fun eth_pro100gWirdAufDiePortionHochgerechnet() {
        val n = eth().accepted()
        assertEquals(Per100g(117.0, 4.8, 15.0, 3.8), n.per100g)
        assertEquals(117 * 5.5, n.kcal, 0.001)
        assertEquals(4.8 * 5.5, n.proteinG, 0.001)
        assertEquals(550.0, n.weightG!!, 0.001)
        assertTrue(n.estimated)
        assertFalse(n.doubtful)
        // kJ und kcal passen zusammen, die Makros auch, und 117 kcal pro 100 g sind normal.
        assertEquals(3, n.checks.count { it.level == CheckLevel.Passed })

        // Anderes Portionsgewicht (Einstellungen): dieselben Werte pro 100 g, andere Portion.
        val bigger = n.withPortion(700.0)
        assertEquals(117 * 7.0, bigger.kcal, 0.001)
        assertEquals(700.0, bigger.weightG!!, 0.001)
        assertEquals(n.checks, bigger.checks)
    }

    @Test
    fun eth_nurKj_wirdUmgerechnet() {
        val n = eth(kcal = null).accepted()
        assertEquals(489 / NutritionCheck.KJ_PER_KCAL, n.per100g!!.kcal, 0.001)
        assertTrue(n.checks.any { it.level == CheckLevel.Info })
    }

    @Test
    fun eth_kcalFalsch_kjPasst_esGiltKj() {
        val n = eth(kcal = 200.0).accepted()
        assertEquals(489 / NutritionCheck.KJ_PER_KCAL, n.per100g!!.kcal, 0.001)
        assertTrue(n.doubtful)
    }

    @Test
    fun eth_zuWenigEnergieFuerEinHauptgericht() {
        // Ramen mit 30 kcal pro 100 g: stimmig, aber für ein Hauptgericht zu wenig (550 g wären 165 kcal).
        val reason = eth(kj = 125.0, kcal = 30.0, protein = 1.5, carbs = 4.0, fat = 0.8).rejected()
        assertTrue(reason, "30 kcal pro 100 g" in reason)
        // Als Suppe (Beilage) ist das normal.
        eth(kj = 125.0, kcal = 30.0, protein = 1.5, carbs = 4.0, fat = 0.8, main = false).accepted()
    }

    @Test
    fun eth_zuVielProteinPro100g() {
        assertTrue("Protein" in eth(kj = 837.0, kcal = 200.0, protein = 45.0, carbs = 1.0, fat = 2.0).rejected())
    }

    @Test
    fun eth_kleineWerteBeiSuppenSindRundungssache() {
        // 4·0,5 + 4·2 + 9·0,3 = 12,7 kcal, angegeben 20: +57 %, aber nur 7 kcal Unterschied.
        eth(kj = 84.0, kcal = 20.0, protein = 0.5, carbs = 2.0, fat = 0.3, main = false).accepted()
    }

    @Test
    fun eth_nullHeisstKeineAngabe() {
        // So steht das Buffet nach Gewicht im Plan: alles 0.
        assertEquals(Verdict.Missing, eth(kj = 0.0, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0))
    }

    // --- Dasselbe Gericht in zwei Mensen ---

    private fun dish(mensa: Mensa, kcal: Double, protein: Double, estimated: Boolean = false, name: String = "Getreide Risotto") =
        Meal(
            mensa = mensa,
            time = MealTime.Lunch,
            line = "Garden",
            name = name,
            description = "",
            prices = mapOf(PriceGroup.Students to 6.1),
            nutrition = if (estimated) {
                Per100g(kcal / 5.5, protein / 5.5, null, null).portion(550.0)
            } else {
                Nutrition(kcal, protein, null, null, 600.0, estimated = false)
            },
            vegetarian = true,
            vegan = false,
            isSide = false,
        )

    @Test
    fun crossCheck_starkVerschiedeneWerte_dieUntypischeBekommtDieWarnung() {
        val meals = listOf(
            dish(Mensa.UzhUntere, 1276.0, 30.9),
            dish(Mensa.UzhIrchel, 690.0, 15.4),
            dish(Mensa.UzhObere, 721.0, 32.9, name = "Poulet Cordon Bleu"),
            dish(Mensa.UzhIrchel, 714.0, 32.9, name = "Poulet Cordon Bleu"),
        )
        val checked = NutritionCheck.crossCheck(meals)
        // 600 g: 213 kcal pro 100 g ist untypisch für einen Risotto (BLV: 125 bis 172), 115 kcal sind normal.
        assertTrue(checked[0].nutrition!!.doubtful)
        assertFalse(checked[1].nutrition!!.doubtful)
        val note = checked[0].nutrition!!.checks.single { it.level == CheckLevel.Warning }.text
        assertTrue(note, "Mensa Irchel" in note && "690 kcal" in note && "hier 1276 kcal" in note)
        // Fast gleiche Werte sind kein Widerspruch.
        assertFalse(checked[2].nutrition!!.doubtful)
        assertFalse(checked[3].nutrition!!.doubtful)
    }

    @Test
    fun crossCheck_ohneReferenz_warnungAnBeiden() {
        // Für einen "Tagesteller" gibt es keine typischen Werte: Welche Angabe falsch ist, bleibt offen.
        val checked = NutritionCheck.crossCheck(
            listOf(dish(Mensa.UzhUntere, 1276.0, 30.9, name = "Tagesteller"), dish(Mensa.UzhIrchel, 690.0, 15.4, name = "Tagesteller")),
        )
        assertTrue(checked.all { it.nutrition!!.doubtful })
    }

    @Test
    fun referenceCheck_vergleichtMitTypischenWerten() {
        val checked = NutritionCheck.referenceCheck(
            listOf(dish(Mensa.UzhUntere, 1276.0, 30.9), dish(Mensa.UzhIrchel, 690.0, 15.4), dish(Mensa.UzhObere, 700.0, 30.0, name = "Tagesteller")),
        )
        val untere = checked[0].nutrition!!.checks.last()
        assertEquals(CheckLevel.Warning, untere.level)
        assertTrue(untere.text, "213 kcal pro 100 g: 1,6-mal so viel wie ein typischer Risotto" in untere.text)
        assertEquals(CheckLevel.Passed, checked[1].nutrition!!.checks.last().level)
        // Unbekannte Gerichtsart: nichts hinzugefügt.
        assertTrue(checked[2].nutrition!!.checks.isEmpty())
    }

    @Test
    fun crossCheck_hochgerechneteWerteZaehlenNicht() {
        // Die Polymensa-Werte hängen vom angenommenen Gewicht ab, ein Vergleich sagte nichts.
        val meals = listOf(dish(Mensa.UzhUntere, 1276.0, 30.9), dish(Mensa.Polymensa, 500.0, 12.0, estimated = true))
        assertSame(meals, NutritionCheck.crossCheck(meals))
    }

    @Test
    fun angabenProPortionAendernSichMitDemGewichtNicht() {
        val n = uzh().accepted()
        assertSame(n, n.withPortion(800.0))
        assertNotNull(n.checks)
    }
}
