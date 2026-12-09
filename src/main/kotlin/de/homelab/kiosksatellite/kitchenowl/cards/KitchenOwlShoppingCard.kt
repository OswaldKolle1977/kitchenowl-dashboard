package de.homelab.kiosksatellite.kitchenowl.cards

import android.content.Context
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import com.kiosksatellite.plugin.KsTheme
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlConfig
import de.homelab.kiosksatellite.kitchenowl.model.ShoppingItem
import de.homelab.kiosksatellite.kitchenowl.model.ShoppingList

/**
 * Native Dashboard Karte 1: KitchenOwl Einkaufsliste.
 * Rendert Kategorien, große Touch-Zeilen (>= 48dp), sofortiges Abhaken
 * und optionales Schnell-Hinzufügen direkt im nativen Kiosk-Satellite-Raster.
 */
class KitchenOwlShoppingCard(
    private val configProvider: () -> KitchenOwlConfig,
    private val onToggleItem: (listId: Int, item: ShoppingItem) -> Unit,
    private val onAddItem: (listId: Int, rawInput: String) -> Unit,
    private val onSelectList: (listId: Int) -> Unit
) {
    private var container: LinearLayout? = null
    private var listBody: LinearLayout? = null
    private var subtitleView: TextView? = null
    private var quickAddInput: EditText? = null
    private var activeListId: Int? = null
    private var hideCompleted: Boolean = configProvider().hideCompleted

    fun createView(context: Context, theme: KsTheme): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = theme.card()
            setPadding(theme.px(18), theme.px(16), theme.px(18), theme.px(16))
        }

        // Kopfzeile
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = TextView(context).apply { text = "Einkaufsliste" }
        theme.styleText(title, 18, 700, "onSurface")

        val subtitle = TextView(context).apply { text = "Wird geladen …" }
        theme.styleText(subtitle, 12, 400, "onSurfaceVariant")
        subtitleView = subtitle

        titleCol.addView(title)
        titleCol.addView(subtitle)

        val toggleBtn = TextView(context).apply {
            text = if (hideCompleted) "Erledigte zeigen" else "Erledigte ausblenden"
            setPadding(theme.px(12), theme.px(8), theme.px(12), theme.px(8))
            setOnClickListener {
                hideCompleted = !hideCompleted
                text = if (hideCompleted) "Erledigte zeigen" else "Erledigte ausblenden"
                activeListId?.let { id -> onSelectList(id) }
            }
        }
        theme.styleText(toggleBtn, 12, 600, "primary")

        header.addView(titleCol)
        header.addView(toggleBtn)
        root.addView(header)

        // Schnell-Eingabe (falls aktiviert)
        if (configProvider().enableQuickAdd) {
            val addRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, theme.px(12), 0, theme.px(10))
            }
            val input = EditText(context).apply {
                hint = "Artikel hinzufügen (z. B. 500g Tomaten)"
                isSingleLine = true
                imeOptions = EditorInfo.IME_ACTION_DONE
                layoutParams = LinearLayout.LayoutParams(0, theme.px(44), 1f)
                setOnEditorActionListener { _, actionId, _ ->
                    if (actionId == EditorInfo.IME_ACTION_DONE) {
                        submitQuickAdd()
                        true
                    } else false
                }
            }
            theme.styleText(input, 14, 400, "onSurface")
            quickAddInput = input

            val addBtn = Button(context).apply {
                text = "+"
                minWidth = theme.px(48)
                minimumHeight = theme.px(44)
                setOnClickListener { submitQuickAdd() }
            }
            addRow.addView(input)
            addRow.addView(addBtn)
            root.addView(addRow)
        }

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

        container = root
        return root
    }

    private fun submitQuickAdd() {
        val listId = activeListId ?: return
        val input = quickAddInput ?: return
        val raw = input.text.toString().trim()
        if (raw.isEmpty()) return
        onAddItem(listId, raw)
        input.setText("")
    }

    fun render(context: Context, theme: KsTheme, lists: List<ShoppingList>, selectedListId: Int?) {
        val active = lists.firstOrNull { it.id == selectedListId } ?: lists.firstOrNull()
        activeListId = active?.id
        val body = listBody ?: return
        body.removeAllViews()

        if (active == null) {
            subtitleView?.text = "Keine Einkaufsliste gefunden"
            return
        }

        val openCount = active.items.count { !it.completed }
        subtitleView?.text = "${active.name} · $openCount offen"

        val visibleItems = if (hideCompleted) active.items.filter { !it.completed } else active.items
        if (visibleItems.isEmpty()) {
            val empty = TextView(context).apply {
                text = "Alles erledigt — deine Einkaufsliste ist leer."
                setPadding(0, theme.px(20), 0, theme.px(20))
            }
            theme.styleText(empty, 14, 400, "onSurfaceVariant")
            body.addView(empty)
            return
        }

        val grouped = if (configProvider().groupByCategory) {
            visibleItems.groupBy { it.category }
        } else {
            mapOf("" to visibleItems)
        }

        grouped.forEach { (category, items) ->
            if (category.isNotBlank()) {
                val catLabel = TextView(context).apply {
                    text = category
                    setPadding(0, theme.px(10), 0, theme.px(4))
                }
                theme.styleText(catLabel, 12, 600, "onSurfaceVariant")
                body.addView(catLabel)
            }

            items.forEach { item ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = theme.px(48)
                    setPadding(theme.px(6), theme.px(8), theme.px(6), theme.px(8))
                    setOnClickListener { onToggleItem(active.id, item) }
                }

                val check = CheckBox(context).apply {
                    isChecked = item.completed
                    isClickable = false
                    isFocusable = false
                }
                val label = TextView(context).apply {
                    text = item.name
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    if (item.completed) {
                        paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                        alpha = 0.55f
                    }
                }
                theme.styleText(label, 15, 500, "onSurface")

                val qty = TextView(context).apply {
                    text = item.description
                }
                theme.styleText(qty, 13, 500, "onSurfaceVariant")

                row.addView(check)
                row.addView(label)
                if (item.description.isNotBlank()) row.addView(qty)
                body.addView(row)
            }
        }
    }
}
