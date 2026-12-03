package com.sheuberger.fitness.mensa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DishReferenceTest {

    @Test
    fun jedeReferenzStehtSoInDerBlvTabelle() {
        // Die Unit-Tests laufen im Modulordner "app".
        val blv = File("src/main/assets/naehrwerte/blv.tsv").readLines()
            .filterNot { it.startsWith("#") }
            .map { it.split('\t') }
            .associate { it[0] to it[4].toDouble() }
        for (kind in DishReference.kinds) {
            for ((id, kcal) in kind.blv) assertEquals("${kind.label} $id", blv.getValue(id.toString()), kcal, 0.001)
        }
    }

    @Test
    fun erkenntDieGerichtsart() {
        assertEquals("Risotto", DishReference.kindOf("Getreide Risotto")?.label)
        assertEquals("Risotto", DishReference.kindOf("Dinkelotto mit Pilzen")?.label)
        assertEquals("Lasagne", DishReference.kindOf("Lasagne Emiliana")?.label)
        assertEquals("Chili", DishReference.kindOf("Chili sin Carne")?.label)
        assertNull(DishReference.kindOf("Penne al Pesto"))
        assertNull(DishReference.kindOf("Poulet Cordon Bleu"))
        // Typisch ist der Median: Risotto 125, 125, 129, 144, 172 → 129.
        assertEquals(129.0, DishReference.kindOf("Risotto")!!.typical, 0.001)
    }

    @Test
    fun ohneGewichtOderAlsBeilageKeinVergleich() {
        val withoutWeight = Nutrition(700.0, 20.0, null, null, weightG = null, estimated = false)
        val meal = Meal(Mensa.UzhUntere, MealTime.Lunch, "Garden", "Risotto", "", emptyMap(), withoutWeight, true, false, false)
        assertNull(DishReference.compare(meal))
        assertNull(DishReference.compare(meal.copy(isSide = true, nutrition = withoutWeight.copy(weightG = 500.0))))
        assertTrue(DishReference.compare(meal.copy(nutrition = withoutWeight.copy(weightG = 500.0)))!!.typical)
    }
}
