package de.homelab.kiosksatellite.kitchenowl.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.*
import com.kiosksatellite.plugin.KsTheme
import com.kiosksatellite.plugin.overlay.OverlayFactory
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlConfig
import de.homelab.kiosksatellite.kitchenowl.model.PortionScaler
import de.homelab.kiosksatellite.kitchenowl.model.Recipe
import de.homelab.kiosksatellite.kitchenowl.model.RecipeIngredient

/**
 * Natives Kiosk-Detail-Overlay für ein Rezept:
 * - Dynamische Portions-Skalierung (1..16 Portionen)
 * - Auswahl einzelner oder aller Zutaten zum direkten Übertragen auf die Einkaufsliste
 * - Klar gegliederte Schritt-für-Schritt-Zubereitung
 */
class RecipeDetailOverlay(
    private val recipe: Recipe,
    private val config: KitchenOwlConfig,
    private val onAddIngredientsToShoppingList: (List<Pair<String, String>>) -> Unit,
    private val onDismiss: () -> Unit
) : OverlayFactory {

    private var targetYields: Int = recipe.yields.coerceAtLeast(1)
    private val selectedIndices = recipe.ingredients.indices.toMutableSet()

    override fun create(context: Context, theme: KsTheme): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = theme.card()
            setPadding(theme.px(24), theme.px(20), theme.px(24), theme.px(20))
        }

        // Kopfzeile mit Titel und Schließen-Button
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = recipe.name
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        theme.styleText(title, 22, 700, "onSurface")

        val closeBtn = Button(context).apply {
            text = "Schließen"
            setOnClickListener { onDismiss() }
        }
        header.addView(title)
        header.addView(closeBtn)
        root.addView(header)

        // Container für dynamische Zutatenliste
        val ingredientsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, theme.px(12), 0, theme.px(12))
        }

        val portionsLabel = TextView(context)
        theme.styleText(portionsLabel, 15, 600, "onSurface")

        fun rebuildIngredients() {
            portionsLabel.text = "$targetYields Portionen"
            ingredientsContainer.removeAllViews()
            recipe.ingredients.forEachIndexed { index, ingredient ->
                val scaledText = buildScaledLabel(ingredient)
                val check = CheckBox(context).apply {
                    text = scaledText
                    isChecked = selectedIndices.contains(index)
                    minimumHeight = theme.px(44)
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) selectedIndices.add(index) else selectedIndices.remove(index)
                    }
                }
                theme.styleText(check, 15, 400, "onSurface")
                ingredientsContainer.addView(check)
            }
        }

        // Portions-Stepper
        if (config.enablePortionScaler) {
            val scalerRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, theme.px(12), 0, theme.px(8))
            }
            val minusBtn = Button(context).apply {
                text = "−"
                setOnClickListener {
                    if (targetYields > 1) {
                        targetYields -= 1
                        rebuildIngredients()
                    }
                }
            }
            val plusBtn = Button(context).apply {
                text = "+"
                setOnClickListener {
                    if (targetYields < 16) {
                        targetYields += 1
                        rebuildIngredients()
                    }
                }
            }
            scalerRow.addView(minusBtn)
            scalerRow.addView(portionsLabel)
            scalerRow.addView(plusBtn)
            root.addView(scalerRow)
        }

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val contentCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val ingHeading = TextView(context).apply { text = "Zutaten" }
        theme.styleText(ingHeading, 16, 700, "onSurface")
        contentCol.addView(ingHeading)
        contentCol.addView(ingredientsContainer)

        if (config.enableAddIngredientsToList) {
            val addToListBtn = Button(context).apply {
                text = "Ausgewählte Zutaten auf Einkaufsliste setzen"
                minimumHeight = theme.px(48)
                setOnClickListener {
                    val itemsToAdd = recipe.ingredients.mapIndexedNotNull { index, ing ->
                        if (!selectedIndices.contains(index)) return@mapIndexedNotNull null
                        val qty = PortionScaler.formatScaled(ing.amount, recipe.yields, targetYields)
                        val desc = listOf(qty, ing.unit).filter { it.isNotBlank() }.joinToString(" ")
                        ing.name to desc
                    }
                    if (itemsToAdd.isNotEmpty()) {
                        onAddIngredientsToShoppingList(itemsToAdd)
                    }
                }
            }
            contentCol.addView(addToListBtn)
        }

        val stepsHeading = TextView(context).apply {
            text = "Zubereitung"
            setPadding(0, theme.px(18), 0, theme.px(8))
        }
        theme.styleText(stepsHeading, 16, 700, "onSurface")
        contentCol.addView(stepsHeading)

        recipe.steps.forEachIndexed { index, stepText ->
            val stepView = TextView(context).apply {
                text = "${index + 1}. $stepText"
                setPadding(0, theme.px(6), 0, theme.px(6))
            }
            theme.styleText(stepView, 15, 400, "onSurface")
            contentCol.addView(stepView)
        }

        scroll.addView(contentCol)
        root.addView(scroll)

        rebuildIngredients()
        return root
    }

    private fun buildScaledLabel(ingredient: RecipeIngredient): String {
        val qty = PortionScaler.formatScaled(ingredient.amount, recipe.yields, targetYields)
        val prefix = listOf(qty, ingredient.unit).filter { it.isNotBlank() }.joinToString(" ")
        return if (prefix.isNotBlank()) "$prefix ${ingredient.name}" else ingredient.name
    }
}
