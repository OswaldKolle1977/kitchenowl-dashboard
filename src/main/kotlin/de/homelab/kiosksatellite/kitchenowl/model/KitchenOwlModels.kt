package de.homelab.kiosksatellite.kitchenowl.model

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

data class KitchenOwlConfig(
    val serverUrl: String,
    val username: String,
    val password: String,
    val householdId: Int = 1,
    val defaultListName: String = "Wocheneinkauf",
    val syncIntervalSeconds: Long = 60L,
    val tokenRefreshBufferSeconds: Long = 120L,
    val hideCompleted: Boolean = false,
    val groupByCategory: Boolean = true,
    val enableQuickAdd: Boolean = true,
    val enablePortionScaler: Boolean = true,
    val enableAddIngredientsToList: Boolean = true,
    val showRecipePhotos: Boolean = true
)

data class Household(
    val id: Int,
    val name: String
)

data class ShoppingItem(
    val id: Int,
    val name: String,
    val description: String,
    val category: String,
    val completed: Boolean = false
)

data class ShoppingList(
    val id: Int,
    val name: String,
    val items: List<ShoppingItem>
)

data class RecipeIngredient(
    val name: String,
    val amount: Double?,
    val unit: String,
    val rawDescription: String
)

data class Recipe(
    val id: Int,
    val name: String,
    val category: String,
    val prepMinutes: Int,
    val cookMinutes: Int,
    val yields: Int,
    val photoPath: String?,
    val ingredients: List<RecipeIngredient>,
    val steps: List<String>
)

object PortionScaler {
    fun formatScaled(amount: Double?, baseYields: Int, targetYields: Int): String {
        if (amount == null || amount.isNaN()) return ""
        val safeBase = if (baseYields > 0) baseYields else 1
        val scaled = (amount * targetYields) / safeBase.toDouble()
        if (abs(scaled - scaled.roundToInt()) < 0.04) {
            return scaled.roundToInt().toString()
        }
        val whole = floor(scaled).toInt()
        val rem = scaled - whole
        val fractions = listOf(
            0.25 to "¼",
            0.5 to "½",
            0.75 to "¾",
            1.0 / 3.0 to "⅓",
            2.0 / 3.0 to "⅔"
        )
        for ((value, symbol) in fractions) {
            if (abs(rem - value) < 0.06) {
                return if (whole > 0) "$whole $symbol" else symbol
            }
        }
        return String.format("%.1f", scaled).replace('.', ',')
    }
}
