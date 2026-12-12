// SPDX-License-Identifier: MIT
package de.homelab.kiosksatellite.kitchenowl.api;

import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.RecipeDetail;
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.RecipeIngredient;
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.ShoppingItem;
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.ShoppingList;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.ProtocolException;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Pure Java 8 REST client for KitchenOwl shopping lists and recipes with automatic 401 token retry.
 */
public final class KitchenOwlApiClient {

    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final Pattern AMOUNT_PATTERN = Pattern.compile("^([0-9]+(?:[.,][0-9]+)?)\\s*(.*)$");

    private final KitchenOwlAuthManager auth;

    public KitchenOwlApiClient(KitchenOwlAuthManager auth) {
        this.auth = auth;
    }

    public List<ShoppingList> fetchShoppingLists(int householdId) throws IOException {
        String body = executeAuthorized("GET", "/api/household/" + householdId + "/shoppinglist", null);
        List<ShoppingList> lists = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(body);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) continue;
                int listId = obj.optInt("id", -1);
                if (listId < 0) continue;
                String name = safeString(obj, "name", "Einkaufsliste");
                List<ShoppingItem> items = fetchItemsForList(listId, obj.optJSONArray("items"));
                lists.add(new ShoppingList(listId, name, items));
            }
        } catch (Exception e) {
            throw new IOException("Einkaufslisten konnten nicht gelesen werden.", e);
        }
        return lists;
    }

    private List<ShoppingItem> fetchItemsForList(int shoppingListId, JSONArray embeddedItems) {
        JSONArray itemsArray = embeddedItems;
        if (itemsArray == null) {
            try {
                String body = executeAuthorized("GET", "/api/shoppinglist/" + shoppingListId + "/items", null);
                itemsArray = new JSONArray(body);
            } catch (Exception ignored) {
                itemsArray = null;
            }
        }
        List<ShoppingItem> items = new ArrayList<>();
        if (itemsArray == null) return items;

        for (int i = 0; i < itemsArray.length(); i++) {
            JSONObject obj = itemsArray.optJSONObject(i);
            if (obj == null) continue;
            int id = obj.optInt("id", -1);
            String name = safeString(obj, "name", "");
            if (id < 0 || name.isEmpty()) continue;
            String description = safeString(obj, "description", "");
            String category = extractCategory(obj);
            boolean completed = obj.optBoolean("done", false);
            items.add(new ShoppingItem(id, name, description, category, completed));
        }
        return items;
    }

    public void addItemByName(int shoppingListId, String name, String description) throws IOException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("name", name.trim());
            if (description != null && !description.trim().isEmpty()) {
                payload.put("description", description.trim());
            }
        } catch (Exception e) {
            throw new IOException("Artikel-Daten ungültig.", e);
        }
        executeAuthorized("POST", "/api/shoppinglist/" + shoppingListId + "/add-item-by-name", payload.toString());
    }

    /**
     * Checks off / removes an item from a KitchenOwl shopping list using KitchenOwl's real endpoint:
     * DELETE /api/shoppinglist/{id}/item with JSON body {"item_id": itemId}.
     */
    public void removeItem(int shoppingListId, int itemId) throws IOException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("item_id", itemId);
        } catch (Exception e) {
            throw new IOException("Artikel-ID ungültig.", e);
        }
        executeAuthorized("DELETE", "/api/shoppinglist/" + shoppingListId + "/item", payload.toString());
    }

    /**
     * Restores (Undo) a previously checked-off item back onto the KitchenOwl shopping list,
     * preserving its item ID, category, and description.
     */
    public void restoreItem(int shoppingListId, ShoppingItem item) throws IOException {
        if (item == null) return;
        if (item.id > 0) {
            try {
                JSONObject payload = new JSONObject();
                payload.put("description", item.description != null ? item.description : "");
                executeAuthorized("POST", "/api/shoppinglist/" + shoppingListId + "/item/" + item.id, payload.toString());
                return;
            } catch (Exception ignored) {
                // Fall back to add-item-by-name if item ID was deleted externally
            }
        }
        addItemByName(shoppingListId, item.name, item.description);
    }

    /**
     * Updates an item's description (quantity/note) on the active shopping list and optionally
     * renames the item in KitchenOwl (falling back to remove + add if target name already exists).
     */
    public void updateItem(int shoppingListId, ShoppingItem oldItem, String newName, String newDescription) throws IOException {
        String cleanName = newName != null ? newName.trim() : "";
        String cleanDesc = newDescription != null ? newDescription.trim() : "";
        if (cleanName.isEmpty()) {
            throw new IOException("Artikelname darf nicht leer sein.");
        }

        // Always persist description on the shopping list entry first
        try {
            JSONObject descPayload = new JSONObject();
            descPayload.put("description", cleanDesc);
            executeAuthorized("POST", "/api/shoppinglist/" + shoppingListId + "/item/" + oldItem.id, descPayload.toString());
        } catch (Exception e) {
            throw new IOException("Menge/Hinweis konnte nicht gespeichert werden: " + e.getMessage(), e);
        }

        // If the name also changed, update the household item or swap to existing item by name
        if (!cleanName.equals(oldItem.name)) {
            boolean renamed = false;
            try {
                JSONObject namePayload = new JSONObject();
                namePayload.put("name", cleanName);
                String body = executeAuthorized("POST", "/api/item/" + oldItem.id, namePayload.toString());
                JSONObject updatedObj = new JSONObject(body);
                String returnedName = safeString(updatedObj, "name", "");
                renamed = cleanName.equals(returnedName);
            } catch (Exception ignored) {
                renamed = false;
            }

            if (!renamed) {
                removeItem(shoppingListId, oldItem.id);
                addItemByName(shoppingListId, cleanName, cleanDesc);
            }
        }
    }

    public List<RecipeDetail> fetchRecipes(int householdId) throws IOException {
        String body = executeAuthorized("GET", "/api/household/" + householdId + "/recipe", null);
        List<RecipeDetail> recipes = new ArrayList<>();
        try {
            JSONArray array;
            String trimmed = body.trim();
            if (trimmed.startsWith("[")) {
                array = new JSONArray(trimmed);
            } else {
                JSONObject wrapper = new JSONObject(trimmed);
                array = wrapper.optJSONArray("recipes");
                if (array == null) array = wrapper.optJSONArray("items");
                if (array == null) array = new JSONArray();
            }
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) continue;
                recipes.add(parseRecipe(obj));
            }
        } catch (Exception e) {
            throw new IOException("Rezepte konnten nicht gelesen werden.", e);
        }
        return recipes;
    }

    public RecipeDetail fetchRecipeDetail(int recipeId) throws IOException {
        String body = executeAuthorized("GET", "/api/recipe/" + recipeId, null);
        try {
            return parseRecipe(new JSONObject(body));
        } catch (Exception e) {
            throw new IOException("Rezeptdetails konnten nicht gelesen werden.", e);
        }
    }

    /**
     * Downloads recipe photo bytes from KitchenOwl (/api/upload/{photo} or full URL),
     * sending the Bearer token and retrying once on HTTP 401.
     */
    public byte[] fetchPhotoBytes(String photo) {
        if (photo == null || photo.trim().isEmpty()) return null;
        String clean = photo.trim();
        String targetUrl;
        if (clean.startsWith("http://") || clean.startsWith("https://")) {
            targetUrl = clean;
        } else {
            String stripped = clean.startsWith("/") ? clean.substring(1) : clean;
            if (stripped.startsWith("api/")) {
                targetUrl = auth.getBaseUrl() + "/" + stripped;
            } else {
                targetUrl = auth.getBaseUrl() + "/api/upload/" + stripped;
            }
        }
        try {
            String token = auth.getValidAccessToken();
            byte[] first = downloadBytes(targetUrl, token);
            if (first != null) return first;
            String fresh = auth.forceReauthenticate();
            return downloadBytes(targetUrl, fresh);
        } catch (Exception ignored) {
            return null;
        }
    }

    private byte[] downloadBytes(String targetUrl, String token) throws IOException {
        URL url = new URL(targetUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("GET");
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        if (token != null && !token.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + token);
        }
        try {
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                return null;
            }
            InputStream in = conn.getInputStream();
            if (in == null) return null;
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                final int maxBytes = 6 * 1024 * 1024;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > maxBytes) {
                        return null;
                    }
                    out.write(buf, 0, n);
                }
                return out.toByteArray();
            } finally {
                in.close();
            }
        } finally {
            conn.disconnect();
        }
    }

    private RecipeDetail parseRecipe(JSONObject obj) {
        int id = obj.optInt("id", 0);
        String name = safeString(obj, "name", "Rezept");
        String description = safeString(obj, "description", "");
        String photo = safeString(obj, "photo", "");
        String source = safeString(obj, "source", "");
        int time = obj.optInt("time", 0);
        int prep = obj.optInt("prep_time", 0);
        int cook = obj.optInt("cook_time", 0);
        int yields = Math.max(1, obj.optInt("yields", 2));

        String category = "Rezept";
        List<String> tagList = new ArrayList<>();
        JSONArray tags = obj.optJSONArray("tags");
        if (tags != null) {
            for (int i = 0; i < tags.length(); i++) {
                JSONObject tagObj = tags.optJSONObject(i);
                String tagName = "";
                if (tagObj != null) {
                    tagName = safeString(tagObj, "name", "");
                } else {
                    String rawTag = tags.optString(i, "");
                    if (!rawTag.isEmpty() && !"null".equals(rawTag)) tagName = rawTag.trim();
                }
                if (!tagName.isEmpty()) {
                    tagList.add(tagName);
                }
            }
            if (!tagList.isEmpty()) {
                category = tagList.get(0);
            }
        }

        List<RecipeIngredient> ingredients = new ArrayList<>();
        JSONArray itemsArr = obj.optJSONArray("items");
        if (itemsArr != null) {
            for (int i = 0; i < itemsArr.length(); i++) {
                JSONObject itemObj = itemsArr.optJSONObject(i);
                if (itemObj == null) continue;
                String ingName = safeString(itemObj, "name", "");
                if (ingName.isEmpty()) continue;
                String ingDesc = safeString(itemObj, "description", "");
                boolean optional = itemObj.optBoolean("optional", false);
                ingredients.add(parseIngredient(ingName, ingDesc, optional));
            }
        }

        List<String> steps = parseSteps(description);
        return new RecipeDetail(id, name, description, photo, source, category, tagList, time, prep, cook, yields, ingredients, steps);
    }

    private static RecipeIngredient parseIngredient(String name, String description, boolean optional) {
        String trimmed = description != null ? description.trim() : "";
        if (trimmed.isEmpty()) {
            return new RecipeIngredient(name, "", null, "", optional);
        }
        Matcher matcher = AMOUNT_PATTERN.matcher(trimmed);
        if (matcher.matches()) {
            try {
                double amount = Double.parseDouble(matcher.group(1).replace(',', '.'));
                String unit = matcher.group(2) != null ? matcher.group(2).trim() : "";
                return new RecipeIngredient(name, trimmed, Double.valueOf(amount), unit, optional);
            } catch (NumberFormatException ignored) {
                // Keep unparsed text description
            }
        }
        return new RecipeIngredient(name, trimmed, null, "", optional);
    }

    private static List<String> parseSteps(String markdown) {
        List<String> steps = new ArrayList<>();
        if (markdown == null || markdown.trim().isEmpty()) {
            return steps;
        }
        String[] lines = markdown.split("\r?\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            // Strip leading markdown bullet or numbering
            line = line.replaceFirst("^(?:[-*+]|\\d+[.)])\\s+", "").trim();
            if (line.startsWith("#")) {
                line = line.replaceFirst("^#+\\s*", "").trim();
            }
            if (!line.isEmpty()) {
                steps.add(line);
            }
        }
        return steps;
    }

    private static String extractCategory(JSONObject obj) {
        Object cat = obj.opt("category");
        if (cat instanceof JSONObject) {
            String name = safeString((JSONObject) cat, "name", "");
            if (!name.isEmpty()) return name;
        } else if (cat instanceof String) {
            String str = ((String) cat).trim();
            if (!str.isEmpty() && !"null".equals(str)) return str;
        }
        return "Sonstiges";
    }

    private static String safeString(JSONObject obj, String key, String fallback) {
        if (obj == null || obj.isNull(key)) return fallback;
        String value = obj.optString(key, fallback);
        if (value == null || "null".equals(value)) return fallback;
        return value.trim();
    }

    private String executeAuthorized(String method, String path, String jsonBody) throws IOException {
        String token = auth.getValidAccessToken();
        HttpResult first = performRequest(method, path, jsonBody, token);
        if (first.status == 401) {
            String freshToken = auth.forceReauthenticate();
            HttpResult retry = performRequest(method, path, jsonBody, freshToken);
            if (retry.status < 200 || retry.status >= 300) {
                throw new IOException("KitchenOwl API Fehler (" + method + " " + path + " -> HTTP " + retry.status + formatErrBody(retry.body) + ")");
            }
            return retry.body;
        }
        if (first.status < 200 || first.status >= 300) {
            throw new IOException("KitchenOwl API Fehler (" + method + " " + path + " -> HTTP " + first.status + formatErrBody(first.body) + ")");
        }
        return first.body;
    }

    private static String formatErrBody(String body) {
        if (body == null) return "";
        String trimmed = body.trim();
        if (trimmed.isEmpty()) return "";
        if (trimmed.length() > 140) trimmed = trimmed.substring(0, 140) + "...";
        return ": " + trimmed;
    }

    private HttpResult performRequest(String method, String path, String jsonBody, String token) throws IOException {
        URL url = new URL(auth.getBaseUrl() + path);
        // Android's HttpURLConnection rejects or strips bodies on HTTP DELETE on many ROMs;
        // always send DELETE-with-JSON-body directly via SNI-capable HTTP/1.1 socket.
        if ("DELETE".equals(method) && jsonBody != null) {
            return sendRawHttpWithBody(url, method, jsonBody, token, 0);
        }

        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Authorization", "Bearer " + token);

        try {
            if (jsonBody != null) {
                byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setFixedLengthStreamingMode(bytes.length);
                conn.setDoOutput(true);
                OutputStream out = conn.getOutputStream();
                try {
                    out.write(bytes);
                } finally {
                    out.close();
                }
            }
            int status = conn.getResponseCode();
            InputStream stream = status >= 200 && status < 400 ? conn.getInputStream() : conn.getErrorStream();
            String body = "";
            if (stream != null) {
                try {
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    byte[] chunk = new byte[4096];
                    int count;
                    while ((count = stream.read(chunk)) != -1) {
                        buffer.write(chunk, 0, count);
                    }
                    body = buffer.toString("UTF-8");
                } finally {
                    stream.close();
                }
            }
            return new HttpResult(status, body);
        } catch (ProtocolException protocolEx) {
            if (jsonBody != null) {
                return sendRawHttpWithBody(url, method, jsonBody, token, 0);
            }
            throw protocolEx;
        } finally {
            conn.disconnect();
        }
    }

    /**
     * SNI-enabled HTTP/1.1 client for HTTP DELETE with JSON body (required by KitchenOwl's
     * DELETE /api/shoppinglist/{id}/item endpoint, where Android HttpURLConnection fails).
     */
    private HttpResult sendRawHttpWithBody(URL url, String method, String jsonBody, String token, int redirects) throws IOException {
        boolean isHttps = "https".equalsIgnoreCase(url.getProtocol());
        int port = url.getPort() > 0 ? url.getPort() : (isHttps ? 443 : 80);
        String host = url.getHost();
        String hostHeader = url.getPort() > 0 ? (host + ":" + port) : host;
        String file = url.getFile() != null && !url.getFile().isEmpty() ? url.getFile() : "/";
        byte[] bodyBytes = jsonBody.getBytes(StandardCharsets.UTF_8);

        Socket plain = new Socket();
        plain.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        plain.setSoTimeout(READ_TIMEOUT_MS);

        Socket socket;
        if (isHttps) {
            SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket ssl = (SSLSocket) factory.createSocket(plain, host, port, true);
            ssl.setSoTimeout(READ_TIMEOUT_MS);
            ssl.startHandshake();
            socket = ssl;
        } else {
            socket = plain;
        }

        try {
            StringBuilder headers = new StringBuilder();
            headers.append(method).append(" ").append(file).append(" HTTP/1.1\r\n");
            headers.append("Host: ").append(hostHeader).append("\r\n");
            headers.append("Authorization: Bearer ").append(token).append("\r\n");
            headers.append("Accept: application/json\r\n");
            headers.append("Content-Type: application/json; charset=utf-8\r\n");
            headers.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
            headers.append("Connection: close\r\n\r\n");

            OutputStream out = socket.getOutputStream();
            out.write(headers.toString().getBytes(StandardCharsets.UTF_8));
            out.write(bodyBytes);
            out.flush();

            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String statusLine = reader.readLine();
            int status = 500;
            if (statusLine != null) {
                String[] parts = statusLine.split(" ");
                if (parts.length >= 2) {
                    try {
                        status = Integer.parseInt(parts[1].trim());
                    } catch (NumberFormatException ignored) {
                        status = 500;
                    }
                }
            }

            String location = null;
            String headerLine;
            while ((headerLine = reader.readLine()) != null && !headerLine.isEmpty()) {
                int colon = headerLine.indexOf(':');
                if (colon > 0) {
                    String hName = headerLine.substring(0, colon).trim();
                    if ("location".equalsIgnoreCase(hName)) {
                        location = headerLine.substring(colon + 1).trim();
                    }
                }
            }

            if ((status == 301 || status == 302 || status == 307 || status == 308) && location != null && redirects < 2) {
                URL nextUrl = new URL(url, location);
                return sendRawHttpWithBody(nextUrl, method, jsonBody, token, redirects + 1);
            }

            StringBuilder respBody = new StringBuilder();
            String bodyLine;
            while ((bodyLine = reader.readLine()) != null && respBody.length() < 2048) {
                if (respBody.length() > 0) respBody.append(' ');
                respBody.append(bodyLine);
            }
            return new HttpResult(status, respBody.toString());
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Ignore close errors
            }
        }
    }

    private static final class HttpResult {
        final int status;
        final String body;

        HttpResult(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }
}
