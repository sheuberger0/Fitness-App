package com.sheuberger.fitness.mensa

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Prüft das Lesen der echten Menüdaten. Die Dateien unter test/resources/mensa sind gekürzte Kopien
 * der Antworten von ETH (JSON) und food2050 (HTML) vom 2. und 3. November 2026, dazu vom 2. Dezember 2026
 * (eth_polymensa_dezember.json: nur die Tage, die die Tests brauchen; uzh_risotto_*.json: das "menuItem"
 * zweier Gerichtsseiten).
 */
class MensaParserTest {

    private fun resource(name: String) = javaClass.getResource("/mensa/$name")!!.readText()

    @Test
    fun eth_liestMittagUndAbendMitPreisenUndWertenPro100g() {
        val meals = EthMenuParser.parse(resource("eth_polymensa.json"), LocalDate.of(2026, 11, 2))

        val lasagne = meals.single { it.name == "Lasagne Emiliana" }
        assertEquals(MealTime.Lunch, lasagne.time)
        assertEquals("Street", lasagne.line)
        assertEquals(9.9, lasagne.price(PriceGroup.Students)!!, 0.001)
        assertEquals(11.9, lasagne.price(PriceGroup.Staff)!!, 0.001)
        assertEquals(15.9, lasagne.price(PriceGroup.External)!!, 0.001)
        val n = lasagne.nutrition!!
        // "energy" 584 sind kJ pro 100 g, "energy-outdated" 139 die kcal pro 100 g (584 / 4,184 = 139,6).
        // Bis Version 2.3 galten die 584 als kcal pro Portion, und die Portion wog 584 / 139 · 100 = 420 g.
        assertEquals(Per100g(139.0, 6.4, 11.0, 7.3), n.per100g)
        // Hochgerechnet auf die angenommene Portion von 550 g.
        assertEquals(550.0, n.weightG!!, 0.001)
        assertEquals(139 * 5.5, n.kcal, 0.01)
        assertEquals(6.4 * 5.5, n.proteinG, 0.01)
        assertTrue(n.estimated)
        assertFalse(lasagne.isSide)

        assertTrue(meals.any { it.time == MealTime.Dinner && it.name == "Butter Chicken" })
        assertTrue(meals.single { it.name == "Rotes Linsen Dal" && it.time == MealTime.Lunch }.vegan)
        // Suppe und Buffet nach Gewicht zählen nicht als Hauptgericht.
        assertTrue(meals.single { it.line == "Tagessuppe" }.isSide)
        assertTrue(meals.single { it.name == "Hot & Cold Buffet" }.isSide)
        // Poly-Bowls haben keine Nährwerte.
        assertNull(meals.first { it.name == "Poly-Bowls" }.nutrition)
    }

    @Test
    fun eth_ohneMenuAnDiesemTagIstDieListeLeer() {
        // Samstag steht ohne Mahlzeiten im Plan, Sonntag fehlt ganz, und Dezember liegt außerhalb.
        assertTrue(EthMenuParser.parse(resource("eth_polymensa.json"), LocalDate.of(2026, 11, 7)).isEmpty())
        assertTrue(EthMenuParser.parse(resource("eth_polymensa.json"), LocalDate.of(2026, 11, 8)).isEmpty())
        assertTrue(EthMenuParser.parse(resource("eth_polymensa.json"), LocalDate.of(2026, 12, 1)).isEmpty())
    }

    @Test
    fun uzh_findetDieGerichteDesTages() {
        val links = UzhMenuParser.dishLinks(resource("uzh_weekly.html"), LocalDate.of(2026, 11, 3))
        assertEquals(4, links.size)
        assertTrue(links.all { it.endsWith("/2026-11-03") })
        assertTrue(links.any { it.contains("obere-mensa/lunch,menu-2/") })
    }

    @Test
    fun uzh_liestGerichtMitPreisenUndNaehrwerten() {
        val link = "https://app.food2050.ch/de/zfv/universitat-zurich,campus-zentrum/obere-mensa/lunch,menu-2/2026-11-03"
        val meal = UzhMenuParser.parseDish(resource("uzh_dish.html"), link, Mensa.UzhObere, MealTime.Lunch)
        assertNotNull(meal)
        meal!!
        assertEquals("Burrito", meal.name)
        assertEquals("Menu 2", meal.line)
        assertEquals(6.1, meal.price(PriceGroup.Students)!!, 0.001)
        assertEquals(9.0, meal.price(PriceGroup.Staff)!!, 0.001)
        assertEquals(13.0, meal.price(PriceGroup.External)!!, 0.001)
        assertEquals(937.97, meal.nutrition!!.kcal, 0.01)
        assertEquals(28.86, meal.nutrition!!.proteinG, 0.01)
        assertEquals(829.0, meal.nutrition!!.weightG!!, 0.01)
        assertFalse(meal.nutrition!!.estimated)
        assertTrue(meal.vegetarian)
        assertFalse(meal.vegan)
        assertFalse(meal.isSide)
    }

    @Test
    fun uzh_seiteOhneGerichtGibtNull() {
        assertNull(UzhMenuParser.parseDish("<html></html>", "https://x/a,b/2026-11-03", Mensa.UzhObere, MealTime.Lunch))
    }

    @Test
    fun klammernInTextenStoerenNicht() {
        val text = """xx{"menuItem":{"name":"A {B} \"C\""}}yy"""
        assertEquals("""{"menuItem":{"name":"A {B} \"C\""}}""", UzhMenuParser.balancedObject(text, 2))
    }

    // --- Echte Daten vom 2.12.2026 (eth_polymensa_dezember.json, uzh_risotto_*.json) ---

    private val december = LocalDate.of(2026, 12, 2)

    @Test
    fun eth_dezember_jedesGerichtPro100gMitPassendenMakros() {
        val meals = EthMenuParser.parse(resource("eth_polymensa_dezember.json"), december)
        val mains = meals.filter { !it.isSide }
        assertEquals(8, mains.size)
        for (meal in mains) {
            val n = meal.nutrition!!
            // Nicht mehr 418 g wie bis Version 2.3 (energy / energy-outdated = 4,184), sondern die angenommene Portion.
            assertEquals(meal.name, 550.0, n.weightG!!, 0.001)
            assertTrue(meal.name, n.checks.any { it.level == CheckLevel.Passed && "Kalorien passen" in it.text })
            assertFalse(meal.name, n.doubtful)
        }
        // Die Schweinshaxe aus dem Screenshot: 92 kcal und 7,6 g Protein pro 100 g (die App zeigte 386 kcal und 32 g).
        val haxe = mains.single { it.name == "Geschmorte Schweins Haxe" }.nutrition!!
        assertEquals(Per100g(92.0, 7.6, 5.4, 4.1), haxe.per100g)
        assertEquals(92 * 5.5, haxe.kcal, 0.001)
        assertEquals(7.6 * 5.5, haxe.proteinG, 0.001)
        // Suppe, Buffet ("Hot & Cold 100g") und die Poly-Bowls (Klasse "Salat", ohne Nährwerte) sind Beilagen.
        assertTrue(meals.single { it.name == "Hot & Cold Buffet" }.isSide)
        assertTrue(meals.single { it.name == "Pastinaken-Apfel Suppe" }.isSide)
        val bowls = meals.single { it.name == "Poly-Bowls" }
        assertTrue(bowls.isSide)
        assertNull(bowls.nutrition)
        assertNull(bowls.nutritionProblem)
    }

    @Test
    fun eth_dezember_kjImKcalFeldWirdErkannt() {
        // Panang Gemüse Curry, 15.12.2026: "359 kcal pro 100 g", die Makros ergeben aber nur 95 kcal.
        // 359 ist die kJ-Zahl (= 86 kcal). Bis Version 2.3 hätte die App 1503 kcal angezeigt.
        val curry = EthMenuParser.parse(resource("eth_polymensa_dezember.json"), LocalDate.of(2026, 12, 15))
            .single { it.name == "Panang Gemüse Curry" }
        val n = curry.nutrition!!
        assertEquals(359 / NutritionCheck.KJ_PER_KCAL, n.per100g!!.kcal, 0.01)
        assertTrue(n.doubtful)
        assertTrue(n.checks.any { it.level == CheckLevel.Warning && "359" in it.text })
    }

    @Test
    fun eth_dezember_widerspruechlicheWerteFallenDurch() {
        // Winter Soul Ramen, 12.1.2027: 67 kcal pro 100 g, aber 1,1 g Protein, 1,5 g KH und 1,4 g Fett (23 kcal).
        val ramen = EthMenuParser.parse(resource("eth_polymensa_dezember.json"), LocalDate.of(2027, 1, 12))
            .single { it.name == "Winter Soul Ramen" }
        assertNull(ramen.nutrition)
        assertTrue(ramen.nutritionProblem!!, "passen nicht" in ramen.nutritionProblem!!)
    }

    @Test
    fun eth_dezember_platzhalterIstKeinGericht() {
        // Freitagabend steht nur "Beachten sie unser Tagesangebot!" im Plan, mit Preis und Nährwerten.
        val friday = EthMenuParser.parse(resource("eth_polymensa_dezember.json"), LocalDate.of(2026, 12, 4))
        assertTrue(friday.isNotEmpty())
        assertTrue(friday.none { it.time == MealTime.Dinner })
    }

    private fun uzhRisotto(file: String, mensa: Mensa): Meal {
        val page = "<html><script>self.__next_f.push([1,${JsonPrimitive(resource(file))}])</script></html>"
        return UzhMenuParser.parseDish(page, "https://app.food2050.ch/de/zfv/x/y,hauptspeisen,garden/2026-12-02", mensa, MealTime.Lunch)!!
    }

    @Test
    fun uzh_dezember_risottoStimmigInSich_aberNichtMitDerAnderenMensa() {
        val untere = uzhRisotto("uzh_risotto_untere.json", Mensa.UzhUntere)
        val irchel = uzhRisotto("uzh_risotto_irchel.json", Mensa.UzhIrchel)
        assertEquals("Getreide Risotto", untere.name)
        assertEquals(1276.16, untere.nutrition!!.kcal, 0.01)
        assertEquals(581.0, untere.nutrition!!.weightG!!, 0.01)
        assertEquals(689.86, irchel.nutrition!!.kcal, 0.01)
        // Jedes für sich ist stimmig: 4·30,9 + 4·163,7 + 9·53,2 = 1257 kcal.
        assertTrue(untere.nutrition!!.checks.any { "nachgerechnet 1257 kcal" in it.text })
        assertFalse(untere.nutrition!!.doubtful)

        // Zusammen nicht: dasselbe Gericht, fast doppelt so viele Kalorien. Die Schweizer Nährwertdatenbank sagt,
        // welche Angabe untypisch ist: 220 kcal pro 100 g (Untere) gegen 109 (Irchel), ein Risotto hat 125 bis 172.
        val (a, b) = NutritionCheck.crossCheck(NutritionCheck.referenceCheck(listOf(untere, irchel)))
        assertTrue(a.nutrition!!.doubtful)
        assertTrue(a.nutrition!!.checks.any { "220 kcal pro 100 g: 1,7-mal so viel wie ein typischer Risotto" in it.text })
        assertFalse(b.nutrition!!.doubtful)
        assertTrue(b.nutrition!!.checks.any { it.level == CheckLevel.Passed && "typischen Risotto" in it.text })
    }

    @Test
    fun grossbuchstabenWerdenRuhig() {
        assertEquals("Paniertes Schnitzel", "PANIERTES SCHNITZEL".calmCase())
        assertEquals("Lasagne Emiliana", "Lasagne Emiliana".calmCase())
        assertEquals("Hot & Cold 100g", "Hot & Cold 100g".calmCase())
    }
}
