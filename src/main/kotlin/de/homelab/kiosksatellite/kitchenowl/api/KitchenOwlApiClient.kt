package de.homelab.kiosksatellite.kitchenowl.api

import de.homelab.kiosksatellite.kitchenowl.model.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * REST-Client für selbst gehostete KitchenOwl-Instanzen.
 * Fängt 401-Antworten ab, erneuert das JWT-Token automatisch und wiederholt den Aufruf einmalig.
 */
class KitchenOwlApiClient(
    private val configProvider: () -> KitchenOwlConfig
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val authManager = KitchenOwlAuthManager(httpClient, configProvider)

    @Throws(IOException::class)
    fun fetchShoppingLists(householdId: Int): List<ShoppingList> {
        val listsRaw = authorizedRequest("GET", "/api/household/$householdId/shoppinglist")
        val listArray = JSONArray(listsRaw)
        val result = mutableListOf<ShoppingList>()

        for (i in 0 until listArray.length()) {
            val obj = listArray.getJSONObject(i)
            val listId = obj.getInt("id")
            val listName = obj.optString("name", "Einkaufsliste")
            val itemsRaw = authorizedRequest("GET", "/api/shoppinglist/$listId/items")
            val itemsArray = JSONArray(itemsRaw)
            val items = mutableListOf<ShoppingItem>()

            for (j in 0 until itemsArray.length()) {
                val itemObj = itemsArray.getJSONObject(j)
                val catObj = itemObj.optJSONObject("category")
                items += ShoppingItem(
                    id = itemObj.getInt("id"),
                    name = itemObj.optString("name", "Artikel"),
                    description = itemObj.optString("description", ""),
                    category = catObj?.optString("name")?.takeIf { it.isNotBlank() } ?: "Sonstiges",
                    completed = false
                )
            }
            result += ShoppingList(id = listId, name = listName, items = items)
        }
        return result
    }

    @Throws(IOException::class)
    fun addItemByName(shoppingListId: Int, name: String, description: String = "") {
        val payload = JSONObject()
            .put("name", name.trim())
            .put("description", description.trim())
            .toString()
        authorizedRequest("POST", "/api/shoppinglist/$shoppingListId/add-item-by-name", payload)
    }

    @Throws(IOException::class)
    fun removeItem(shoppingListId: Int, itemId: Int) {
        authorizedRequest("DELETE", "/api/shoppinglist/$shoppingListId/item/$itemId")
    }

    @Throws(IOException::class)
    fun fetchRecipes(householdId: Int): List<Recipe> {
        val raw = authorizedRequest("GET", "/api/household/$householdId/recipe")
        val array = JSONArray(raw)
        return (0 until array.length()).map { parseRecipe(array.getJSONObject(it)) }
    }

    @Throws(IOException::class)
    fun fetchRecipeDetail(recipeId: Int): Recipe {
        val raw = authorizedRequest("GET", "/api/recipe/$recipeId")
        return parseRecipe(JSONObject(raw))
    }

    private fun parseRecipe(obj: JSONObject): Recipe {
        val tags = obj.optJSONArray("tags")
        val firstCategory = if (tags != null && tags.length() > 0) {
            tags.optJSONObject(0)?.optString("name") ?: tags.optString(0, "Allgemein")
        } else {
            "Allgemein"
        }

        val rawItems = obj.optJSONArray("items") ?: JSONArray()
        val ingredients = (0 until rawItems.length()).map { idx ->
            val itemObj = rawItems.getJSONObject(idx)
            val desc = itemObj.optString("description", "").trim()
            val match = Regex("^(\\d+(?:[.,]\\d+)?)\\s*(.*)$").find(desc)
            val amount = match?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
            val unit = match?.groupValues?.get(2)?.trim().orEmpty()
            RecipeIngredient(
                name = itemObj.optString("name", "Zutat"),
                amount = amount,
                unit = unit,
                rawDescription = desc
            )
        }

        val description = obj.optString("description", "")
        val steps = description
            .split(Regex("\\n+"))
            .map { it.replace(Regex("^\\s*(?:\\d+[.)]|[-*])\\s*"), "").trim() }
            .filter { it.isNotEmpty() }

        return Recipe(
            id = obj.getInt("id"),
            name = obj.optString("name", "Rezept"),
            category = firstCategory.ifBlank { "Allgemein" },
            prepMinutes = obj.optInt("prep_time", 15),
            cookMinutes = obj.optInt("cook_time", 20),
            yields = obj.optInt("yields", 2).coerceAtLeast(1),
            photoPath = obj.optString("photo").takeIf { it.isNotBlank() },
            ingredients = ingredients,
            steps = if (steps.isNotEmpty()) steps else listOf("Keine Zubereitungsschritte hinterlegt.")
        )
    }

    @Throws(IOException::class)
    private fun authorizedRequest(method: String, path: String, jsonBody: String? = null): String {
        val baseUrl = configProvider().serverUrl.trimEnd('/')
        var token = authManager.getValidAccessToken(forceRefresh = false)

        repeat(2) { attempt ->
            val builder = Request.Builder()
                .url("$baseUrl$path")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")

            when (method) {
                "POST" -> builder.post((jsonBody ?: "{}").toRequestBody(jsonMediaType))
                "DELETE" -> builder.delete()
                else -> builder.get()
            }

            httpClient.newCall(builder.build()).execute().use { response ->
                if (response.code == 401 && attempt == 0) {
                    token = authManager.getValidAccessToken(forceRefresh = true)
                    return@repeat
                }
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("KitchenOwl API Fehler ${response.code} auf $path")
                }
                return body
            }
        }
        throw IOException("KitchenOwl Anfrage nach automatischer Token-Erneuerung fehlgeschlagen.")
    }

    fun shutdown() {
        authManager.clearSession()
    }
}
