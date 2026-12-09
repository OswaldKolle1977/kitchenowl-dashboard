package de.homelab.kiosksatellite.kitchenowl.cards

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.kiosksatellite.plugin.KsTheme
import de.homelab.kiosksatellite.kitchenowl.model.Recipe

/**
 * Native Dashboard Karte 2: KitchenOwl Rezepte.
 * Fokussiert auf schnelles Finden und Öffnen von Rezepten am Küchen-Tablet:
 * Live-Suche, Kategorie-Filter und direkter Sprung in das Detail-Overlay.
 */
class KitchenOwlRecipesCard(
    private val onOpenRecipe: (Recipe) -> Unit
) {
    private var listBody: LinearLayout? = null
    private var subtitleView: TextView? = null
    private var searchQuery: String = ""
    private var selectedCategory: String = "Alle"
    private var cachedRecipes: List<Recipe> = emptyList()

    fun createView(context: Context, theme: KsTheme): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = theme.card()
            setPadding(theme.px(18), theme.px(16), theme.px(18), theme.px(16))
        }

        val title = TextView(context).apply { text = "Rezepte" }
        theme.styleText(title, 18, 700, "onSurface")

        val subtitle = TextView(context).apply { text = "Wird geladen …" }
        theme.styleText(subtitle, 12, 400, "onSurfaceVariant")
        subtitleView = subtitle

        root.addView(title)
        root.addView(subtitle)

        val searchInput = EditText(context).apply {
            hint = "Rezept oder Zutat suchen …"
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                theme.px(44)
            )
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString().orEmpty().trim()
                    renderList(context, theme)
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        theme.styleText(searchInput, 14, 400, "onSurface")
        root.addView(searchInput)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        listBody = body
        scroll.addView(body)
        root.addView(scroll)

        return root
    }

    fun updateRecipes(context: Context, theme: KsTheme, recipes: List<Recipe>) {
        cachedRecipes = recipes
        renderList(context, theme)
    }

    private fun renderList(context: Context, theme: KsTheme) {
        val body = listBody ?: return
        body.removeAllViews()

        val filtered = cachedRecipes.filter { recipe ->
            val matchesCat = selectedCategory == "Alle" || recipe.category.equals(selectedCategory, ignoreCase = true)
            val matchesQuery = searchQuery.isBlank() ||
                recipe.name.contains(searchQuery, ignoreCase = true) ||
                recipe.category.contains(searchQuery, ignoreCase = true) ||
                recipe.ingredients.any { it.name.contains(searchQuery, ignoreCase = true) }
            matchesCat && matchesQuery
        }

        subtitleView?.text = "${filtered.size} von ${cachedRecipes.size} Rezepten"

        if (filtered.isEmpty()) {
            val empty = TextView(context).apply {
                text = "Keine passenden Rezepte gefunden."
                setPadding(0, theme.px(20), 0, theme.px(20))
            }
            theme.styleText(empty, 14, 400, "onSurfaceVariant")
            body.addView(empty)
            return
        }

        filtered.forEach { recipe ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = theme.px(60)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(theme.px(8), theme.px(10), theme.px(8), theme.px(10))
                setOnClickListener { onOpenRecipe(recipe) }
            }

            val nameView = TextView(context).apply { text = recipe.name }
            theme.styleText(nameView, 15, 600, "onSurface")

            val totalMin = recipe.prepMinutes + recipe.cookMinutes
            val metaView = TextView(context).apply {
                text = "${recipe.category} · $totalMin Min. · ${recipe.yields} Port. · ${recipe.ingredients.size} Zutaten"
            }
            theme.styleText(metaView, 12, 400, "onSurfaceVariant")

            row.addView(nameView)
            row.addView(metaView)
            body.addView(row)
        }
    }
}
