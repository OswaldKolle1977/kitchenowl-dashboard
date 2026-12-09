package de.homelab.kiosksatellite.kitchenowl

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.kiosksatellite.plugin.KioskPlugin
import com.kiosksatellite.plugin.KsTheme
import com.kiosksatellite.plugin.PluginHost
import com.kiosksatellite.plugin.overlay.OverlaySpec
import de.homelab.kiosksatellite.kitchenowl.api.KitchenOwlApiClient
import de.homelab.kiosksatellite.kitchenowl.cards.KitchenOwlRecipesCard
import de.homelab.kiosksatellite.kitchenowl.cards.KitchenOwlShoppingCard
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlConfig
import de.homelab.kiosksatellite.kitchenowl.model.Recipe
import de.homelab.kiosksatellite.kitchenowl.model.ShoppingItem
import de.homelab.kiosksatellite.kitchenowl.model.ShoppingList
import de.homelab.kiosksatellite.kitchenowl.ui.RecipeDetailOverlay
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Haupteinstiegspunkt für das Kiosk Satellite Plugin "KitchenOwl Dashboard".
 * Stellt zwei separate Native-Dashboard-Karten bereit:
 *   1. kitchenowl-dashboard.shopping_list — Einkaufsliste
 *   2. kitchenowl-dashboard.recipes       — Rezepte mit Detail-Overlay & Portions-Skalierung
 */
class KitchenOwlPlugin : KioskPlugin {

    private lateinit var host: PluginHost
    private lateinit var apiClient: KitchenOwlApiClient
    private val mainHandler = Handler(Looper.getMainLooper())
    private var scheduler: ScheduledExecutorService? = null

    @Volatile private var shoppingLists: List<ShoppingList> = emptyList()
    @Volatile private var selectedListId: Int? = null
    @Volatile private var recipes: List<Recipe> = emptyList()

    private lateinit var shoppingCard: KitchenOwlShoppingCard
    private lateinit var recipesCard: KitchenOwlRecipesCard

    override fun onStart(host: PluginHost) {
        this.host = host
        this.apiClient = KitchenOwlApiClient(::readConfig)

        shoppingCard = KitchenOwlShoppingCard(
            configProvider = ::readConfig,
            onToggleItem = ::handleToggleShoppingItem,
            onAddItem = ::handleQuickAddItem,
            onSelectList = { listId ->
                selectedListId = listId
                refreshUi()
            }
        )

        recipesCard = KitchenOwlRecipesCard(
            onOpenRecipe = ::openRecipeDetailOverlay
        )

        // Beide separaten Native-Dashboard-Karten beim Host registrieren
        host.registerDashboardCard("kitchenowl-dashboard.shopping_list") { ctx, theme ->
            shoppingCard.createView(ctx, theme)
        }
        host.registerDashboardCard("kitchenowl-dashboard.recipes") { ctx, theme ->
            recipesCard.createView(ctx, theme)
        }

        startBackgroundSync()
    }

    override fun onStop() {
        scheduler?.shutdownNow()
        scheduler = null
        if (::apiClient.isInitialized) {
            apiClient.shutdown()
        }
    }

    private fun readConfig(): KitchenOwlConfig = KitchenOwlConfig(
        serverUrl = host.getSettingString("server_url", "https://kitchenowl.heimnetz.lan"),
        username = host.getSettingString("username", ""),
        password = host.getSettingString("password", ""),
        householdId = host.getSettingInt("household_id", 1),
        defaultListName = host.getSettingString("default_list_name", "Wocheneinkauf"),
        syncIntervalSeconds = host.getSettingInt("sync_interval_seconds", 60).toLong(),
        tokenRefreshBufferSeconds = host.getSettingInt("token_refresh_buffer_seconds", 120).toLong(),
        hideCompleted = host.getSettingBoolean("hide_completed", false),
        groupByCategory = host.getSettingBoolean("group_by_category", true),
        enablePortionScaler = host.getSettingBoolean("enable_portion_scaler", true)
    )

    private fun startBackgroundSync() {
        val interval = readConfig().syncIntervalSeconds.coerceAtLeast(15L)
        scheduler = Executors.newSingleThreadScheduledExecutor().apply {
            scheduleWithFixedDelay(::syncAllSafe, 0L, interval, TimeUnit.SECONDS)
        }
    }

    private fun syncAllSafe() {
        try {
            val cfg = readConfig()
            val fetchedLists = apiClient.fetchShoppingLists(cfg.householdId)
            val fetchedRecipes = apiClient.fetchRecipes(cfg.householdId)

            shoppingLists = fetchedLists
            if (selectedListId == null) {
                selectedListId = fetchedLists.firstOrNull {
                    it.name.equals(cfg.defaultListName, ignoreCase = true)
                }?.id ?: fetchedLists.firstOrNull()?.id
            }
            recipes = fetchedRecipes
            refreshUi()
        } catch (ex: Exception) {
            host.log("KitchenOwl Sync-Fehler: ${ex.message}")
        }
    }

    private fun handleToggleShoppingItem(listId: Int, item: ShoppingItem) {
        scheduler?.execute {
            try {
                apiClient.removeItem(listId, item.id)
                syncAllSafe()
            } catch (ex: Exception) {
                host.log("Artikel konnte nicht abgehakt werden: ${ex.message}")
            }
        }
    }

    private fun handleQuickAddItem(listId: Int, rawInput: String) {
        scheduler?.execute {
            try {
                val match = Regex("^(\\d+(?:[.,]\\d+)?\\s*(?:kg|g|l|ml|stück|bund|x)?)\\s+(.+)$", RegexOption.IGNORE_CASE)
                    .find(rawInput.trim())
                val desc = match?.groupValues?.get(1)?.trim().orEmpty()
                val name = match?.groupValues?.get(2)?.trim() ?: rawInput.trim()
                apiClient.addItemByName(listId, name, desc)
                syncAllSafe()
            } catch (ex: Exception) {
                host.log("Artikel konnte nicht hinzugefügt werden: ${ex.message}")
            }
        }
    }

    private fun openRecipeDetailOverlay(recipe: Recipe) {
        val overlayId = "kitchenowl-dashboard_recipe_detail"
        val factory = RecipeDetailOverlay(
            recipe = recipe,
            config = readConfig(),
            onAddIngredientsToShoppingList = { items ->
                val listId = selectedListId ?: shoppingLists.firstOrNull()?.id ?: return@RecipeDetailOverlay
                scheduler?.execute {
                    items.forEach { (name, desc) ->
                        runCatching { apiClient.addItemByName(listId, name, desc) }
                    }
                    syncAllSafe()
                }
                host.hideOverlay(overlayId)
            },
            onDismiss = { host.hideOverlay(overlayId) }
        )
        host.showOverlay(overlayId, OverlaySpec.at(OverlaySpec.CENTER).inset(32), factory)
    }

    private fun refreshUi() {
        val ctx: Context = host.context
        val theme: KsTheme = host.theme
        mainHandler.post {
            shoppingCard.render(ctx, theme, shoppingLists, selectedListId)
            recipesCard.updateRecipes(ctx, theme, recipes)
        }
    }
}
