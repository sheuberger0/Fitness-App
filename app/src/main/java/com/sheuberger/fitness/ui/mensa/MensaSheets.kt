package com.sheuberger.fitness.ui.mensa

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sheuberger.fitness.mensa.CheckLevel
import com.sheuberger.fitness.mensa.CheckNote
import com.sheuberger.fitness.mensa.Mensa
import com.sheuberger.fitness.mensa.MensaPreferences
import com.sheuberger.fitness.mensa.Per100g
import com.sheuberger.fitness.mensa.PriceGroup
import com.sheuberger.fitness.mensa.RankedMeal
import com.sheuberger.fitness.ui.components.AppFieldShape
import com.sheuberger.fitness.ui.components.AppFilterChip
import com.sheuberger.fitness.ui.components.AppSheet
import com.sheuberger.fitness.ui.components.AppSheetHeader
import com.sheuberger.fitness.ui.components.CircleIconButton
import com.sheuberger.fitness.ui.components.PillSegments
import com.sheuberger.fitness.ui.components.PrimaryButton
import com.sheuberger.fitness.ui.components.QuietButton
import com.sheuberger.fitness.ui.components.SectionLabel
import kotlin.math.roundToInt

/**
 * Details zu einem Gericht: Zutaten, alle Nährwerte und alle Preise.
 *
 * @param onLog null: kein Knopf "Eintragen". Sonst schließt sich das Sheet und ruft danach [onLog], z. B. um das
 *   Sheet zum Eintragen ins Ernährungstagebuch zu öffnen.
 */
@Composable
fun MealDetailSheet(meal: RankedMeal, group: PriceGroup, onDismiss: () -> Unit, onLog: (() -> Unit)? = null) {
    val m = meal.meal
    AppSheet(onDismiss = onDismiss) {
        AppSheetHeader(
            title = m.name,
            subtitle = "${m.place()} · ${m.time.label}${m.dietTag()}",
            action = { QuietButton("Fertig", onClick = { dismiss() }) },
        )
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            if (m.description.isNotEmpty()) {
                Text(m.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (meal.alsoAt.isNotEmpty()) {
                if (m.description.isNotEmpty()) Spacer(Modifier.height(8.dp))
                Text(
                    "Gibt es auch in: ${meal.alsoAt.joinToString(", ") { it.title }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (m.description.isNotEmpty() || meal.alsoAt.isNotEmpty()) Spacer(Modifier.height(20.dp))

            val n = m.nutrition
            SectionLabel(if (n != null) "Nährwerte pro Portion" else "Nährwerte")
            Spacer(Modifier.height(8.dp))
            if (n != null) {
                // "≈": hochgerechnet aus den Angaben pro 100 g (Polymensa).
                val approx = if (n.estimated) "≈ " else ""
                InfoTable(
                    buildList {
                        add("Kalorien" to "$approx${n.kcal.roundToInt()} kcal")
                        add("Protein" to approx + MensaFormat.grams(n.proteinG))
                        n.carbsG?.let { add("Kohlenhydrate" to approx + MensaFormat.grams(it)) }
                        n.fatG?.let { add("Fett" to approx + MensaFormat.grams(it)) }
                        n.weightG?.let { add("Portion" to if (n.estimated) "≈ ${it.roundToInt()} g, angenommen" else "${it.roundToInt()} g") }
                        add("Protein pro Franken" to "$approx${MensaFormat.decimal(meal.proteinPerFranc)} g")
                    },
                )
                n.per100g?.let { per100g ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        (
                            "Die Polymensa gibt Nährwerte nur pro 100 g an (${per100gSummary(per100g)}), aber nicht, " +
                                "wie schwer eine Portion ist. Die App rechnet mit ${n.weightG?.roundToInt()} g; in den " +
                                "Einstellungen lässt sich das ändern, am besten nach einmal Teller-Wiegen."
                            ).keepUnits(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (n.checks.isNotEmpty()) {
                    Spacer(Modifier.height(20.dp))
                    SectionLabel("Prüfung")
                    Spacer(Modifier.height(8.dp))
                    CheckList(n.checks)
                }
            } else if (m.nutritionProblem != null) {
                CheckList(listOf(CheckNote(CheckLevel.Warning, m.nutritionProblem)), failed = true)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Die Mensa gibt Nährwerte an, aber sie haben die Prüfung nicht bestanden. Deshalb steht das Gericht " +
                        "nicht in der Rangliste, und beim Eintragen schätzt die App nach dem Namen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "Diese Mensa gibt für das Gericht keine Nährwerte an.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(20.dp))
            SectionLabel("Preise")
            Spacer(Modifier.height(8.dp))
            InfoTable(
                PriceGroup.entries.mapNotNull { g -> m.price(g)?.let { g.label to MensaFormat.chf(it) } },
                highlight = m.price(group)?.let { group.label },
            )

            if (onLog != null) {
                Spacer(Modifier.height(24.dp))
                // Unten, nach den Nährwerten und Preisen: erst lesen, dann entscheiden. Erst schließt sich dieses
                // Sheet, dann öffnet sich das zum Eintragen (zwei Sheets übereinander wären unruhig).
                PrimaryButton(text = "Eintragen", onClick = { dismiss { onLog() } }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** Einstellungen der Rangliste: Preiskategorie, Budget und welche Mensen mitzählen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MensaSettingsSheet(
    prefs: MensaPreferences,
    onChange: ((MensaPreferences) -> MensaPreferences) -> Unit,
    onDismiss: () -> Unit,
) {
    AppSheet(onDismiss = onDismiss) {
        AppSheetHeader(
            title = "Einstellungen",
            subtitle = "Für die Mensa-Rangliste",
            action = { QuietButton("Fertig", onClick = { dismiss() }) },
        )
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            SectionLabel("Preiskategorie")
            Spacer(Modifier.height(8.dp))
            PillSegments(
                options = PriceGroup.entries,
                selected = prefs.group,
                onSelect = { g -> onChange { it.copy(group = g) } },
                label = {
                    when (it) {
                        PriceGroup.Students -> "Studierende"
                        PriceGroup.Staff -> "Personal"
                        PriceGroup.External -> "Extern"
                    }
                },
            )

            Spacer(Modifier.height(20.dp))
            SectionLabel("Budget pro Gericht")
            Spacer(Modifier.height(8.dp))
            Stepper(
                value = MensaFormat.chf(prefs.budget),
                what = "Budget",
                onStep = { direction -> onChange { it.copy(budget = stepBudget(it.budget, direction)) } },
                canDecrease = prefs.budget > MensaPreferences.MIN_BUDGET,
                canIncrease = prefs.budget < MensaPreferences.MAX_BUDGET,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Nur Gerichte bis zu diesem Preis kommen in die Rangliste.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(20.dp))
            SectionLabel("Portion in der Polymensa")
            Spacer(Modifier.height(8.dp))
            Stepper(
                value = "${prefs.polyPortionG.roundToInt()} g",
                what = "Portionsgewicht",
                onStep = { direction -> onChange { it.copy(polyPortionG = stepPortion(it.polyPortionG, direction)) } },
                canDecrease = prefs.polyPortionG > MensaPreferences.MIN_POLY_PORTION_G,
                canIncrease = prefs.polyPortionG < MensaPreferences.MAX_POLY_PORTION_G,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                (
                    "Die Polymensa gibt Nährwerte nur pro 100 g an. Mit diesem Gewicht rechnet die App sie auf eine " +
                        "Portion hoch. Die UZH-Mensen geben das Gewicht selbst an, meist 500 bis 650 g. Wiegst du " +
                        "deinen Teller einmal, wird es genauer."
                    ).keepUnits(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(20.dp))
            SectionLabel("Mensen")
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Mensa.entries.forEach { mensa ->
                    val selected = mensa in prefs.mensas
                    AppFilterChip(
                        label = mensa.title,
                        selected = selected,
                        onClick = {
                            onChange {
                                val next = if (selected) it.mensas - mensa else it.mensas + mensa
                                // Mindestens eine Mensa muss übrig bleiben, sonst wäre die Liste immer leer.
                                if (next.isEmpty()) it else it.copy(mensas = next)
                            }
                        },
                    )
                }
            }
        }
    }
}

/** Budget in 50-Rappen-Schritten, auf den nächsten Schritt gerundet. */
internal fun stepBudget(current: Double, direction: Int): Double {
    val step = MensaPreferences.BUDGET_STEP
    val next = (Math.round(current / step) + direction) * step
    return next.coerceIn(MensaPreferences.MIN_BUDGET, MensaPreferences.MAX_BUDGET)
}

/** Portionsgewicht der Polymensa in 50-g-Schritten, auf den nächsten Schritt gerundet. */
internal fun stepPortion(current: Double, direction: Int): Double {
    val step = MensaPreferences.PORTION_STEP_G
    val next = (Math.round(current / step) + direction) * step
    return next.coerceIn(MensaPreferences.MIN_POLY_PORTION_G, MensaPreferences.MAX_POLY_PORTION_G)
}

/** − Wert + auf einer Fläche, für Budget und Portionsgewicht. [what] für die Vorlese-Beschriftung der Knöpfe. */
@Composable
private fun Stepper(
    value: String,
    what: String,
    onStep: (direction: Int) -> Unit,
    canDecrease: Boolean,
    canIncrease: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppFieldShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(6.dp),
    ) {
        CircleIconButton(
            icon = Icons.Filled.Remove,
            contentDescription = "$what senken",
            onClick = { onStep(-1) },
            enabled = canDecrease,
            size = 48.dp,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        CircleIconButton(
            icon = Icons.Filled.Add,
            contentDescription = "$what erhöhen",
            onClick = { onStep(+1) },
            enabled = canIncrease,
            size = 48.dp,
        )
    }
}

/** Zahl und Einheit bleiben in einer Zeile: Sonst bricht z. B. "1257 kcal" zwischen Zahl und Einheit um. */
private val NumberAndUnit = Regex("""(\d) (kcal|kJ|g|CHF)\b""")

internal fun String.keepUnits(): String = replace(NumberAndUnit, "\$1\u00A0\$2")

/** "117 kcal, 4,8 g Protein, 15 g Kohlenhydrate, 3,8 g Fett" */
private fun per100gSummary(p: Per100g): String = buildList {
    add("${p.kcal.roundToInt()} kcal")
    add("${MensaFormat.decimal(p.proteinG)} g Protein")
    p.carbsG?.let { add("${MensaFormat.decimal(it)} g Kohlenhydrate") }
    p.fatG?.let { add("${MensaFormat.decimal(it)} g Fett") }
}.joinToString(", ")

/**
 * Die Ergebnisse der Prüfung, je eine Zeile mit Zeichen: ✓ bestanden, i zur Info, ⚠ verdächtig.
 * [failed]: Die Werte sind durchgefallen; dann steht ein ✗ statt ⚠.
 */
@Composable
private fun CheckList(notes: List<CheckNote>, failed: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppFieldShape)
            .background(colors.surfaceContainer)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        notes.forEach { note ->
            val (icon, tint) = when {
                failed -> Icons.Outlined.Cancel to colors.error
                note.level == CheckLevel.Passed -> Icons.Outlined.CheckCircle to colors.primary
                note.level == CheckLevel.Info -> Icons.Outlined.Info to colors.onSurfaceVariant
                else -> Icons.Outlined.WarningAmber to colors.error
            }
            Row {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(top = 1.dp).size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(note.text.keepUnits(), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            }
        }
    }
}

/** Zweispaltige Tabelle auf einer warmen Fläche, wie die Statistik-Karten. */
@Composable
private fun InfoTable(rows: List<Pair<String, String>>, highlight: String? = null) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(AppFieldShape)
            .background(colors.surfaceContainer)
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        rows.forEachIndexed { index, (label, value) ->
            if (index > 0) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant)
            val strong = label == highlight
            Row(Modifier.padding(vertical = 12.dp)) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (strong) colors.onSurface else colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    value,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Medium),
                    color = if (strong) colors.primary else colors.onSurface,
                )
            }
        }
    }
}
