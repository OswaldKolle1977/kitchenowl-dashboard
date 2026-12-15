// SPDX-License-Identifier: MIT
package de.homelab.kiosksatellite.kitchenowl;

import de.homelab.kiosksatellite.kitchenowl.api.KitchenOwlApiClient;
import de.homelab.kiosksatellite.kitchenowl.api.KitchenOwlAuthManager;
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.RecipeDetail;
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.ShoppingItem;
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.ShoppingList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import de.homelab.kiosksatellite.kitchenowl.ui.EditItemOverlay;
import de.homelab.kiosksatellite.kitchenowl.ui.QuickAddOverlay;
import de.homelab.kiosksatellite.kitchenowl.ui.RecipeDetailOverlay;
import de.homelab.kiosksatellite.kitchenowl.ui.RecipePhotoOverlay;
import de.homelab.kiosksatellite.kitchenowl.ui.RecipeSearchOverlay;
import de.homelab.kiosksatellite.kitchenowl.ui.ShoppingListOverlay;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.OverlaySpec;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Kiosk Satellite SDK 1 entry point for KitchenOwl.
 * Publishes live data for two separate native dashboard cards (shopping-list & recipes)
 * and opens native KsTheme overlays for quick-add, item edit, full shopping checklist, recipe search, and recipe details.
 */
public final class KitchenOwlPlugin implements KioskPlugin {

    private static final String PLUGIN_ID = "kitchenowl-dashboard";
    private static final String OVERLAY_QUICK_ADD = "ko_quick_add";
    private static final String OVERLAY_EDIT_ITEM = "ko_edit_item";
    private static final String OVERLAY_SHOPPING_LIST = "ko_shopping_list";
    private static final String OVERLAY_RECIPE_DETAIL = "ko_recipe_detail";
    private static final String OVERLAY_RECIPE_PHOTO = "ko_recipe_photo";
    private static final String OVERLAY_RECIPE_SEARCH = "ko_recipe_search";
    private static final int MAX_CARD_ITEMS = 5;
    private static final int MAX_CARD_RECIPES = 3;
    private static final long RECENT_COMPLETED_TTL_MS = 5L * 60L * 1000L;

    private final KitchenOwlAuthManager auth = new KitchenOwlAuthManager();
    private final KitchenOwlApiClient api = new KitchenOwlApiClient(auth);

    private PluginHost host;
    private ScheduledExecutorService worker;
    private ScheduledFuture<?> syncTask;

    private volatile int householdId = 1;
    private volatile String defaultShoppingList = "Wocheneinkauf";
    private volatile int syncIntervalSeconds = 60;
    private volatile boolean hideCompleted = false;
    private volatile boolean groupByCategory = true;
    private volatile boolean enableQuickAdd = true;
    private volatile boolean enablePortionScaler = true;
    private volatile boolean enableAddIngredientsToList = true;

    private volatile List<ShoppingList> shoppingLists = Collections.emptyList();
    private volatile int activeListIndex = 0;
    private volatile int shoppingScrollOffset = 0;
    private volatile List<DisplayedSlotItem> displayedShoppingSlots = Collections.emptyList();
    private volatile List<Integer> displayedRecipeIds = Collections.emptyList();
    private final Map<Integer, List<CompletedRecord>> recentlyCompletedByList = new HashMap<>();
    private volatile int lastToggleSlot = -1;
    private volatile long lastToggleAtMs = 0L;
    private volatile List<RecipeDetail> recipes = Collections.emptyList();

    private static final class CompletedRecord {
        final ShoppingItem item;
        final long expiresAtMs;

        CompletedRecord(ShoppingItem item, long expiresAtMs) {
            this.item = item;
            this.expiresAtMs = expiresAtMs;
        }
    }

    private static final class DisplayedSlotItem {
        final int listId;
        final ShoppingItem item;
        final boolean completed;

        DisplayedSlotItem(int listId, ShoppingItem item, boolean completed) {
            this.listId = listId;
            this.item = item;
            this.completed = completed;
        }
    }

    /** Required public no-argument constructor for Kiosk Satellite SDK 1. */
    public KitchenOwlPlugin() {}

    @Override
    public synchronized void start(PluginHost host, Map<String, Object> settings) {
        this.host = host;
        worker = Executors.newSingleThreadScheduledExecutor();
        applySettings(settings);
        scheduleSync();
    }

    @Override
    public synchronized void configure(Map<String, Object> settings) {
        applySettings(settings);
        scheduleSync();
    }

    @Override
    public void execute(String command, Map<String, Object> arguments) {
        if (host == null || command == null) return;

        if ("syncNow".equals(command)) {
            submitAsync(new Runnable() {
                @Override public void run() { syncAll(); }
            });
            return;
        }

        if ("switchList".equals(command)) {
            List<ShoppingList> current = shoppingLists;
            if (current.size() > 1) {
                activeListIndex = (activeListIndex + 1) % current.size();
                shoppingScrollOffset = 0;
                publishShoppingCard(null);
            }
            return;
        }

        if ("scrollUp".equals(command)) {
            if (shoppingScrollOffset > 0) {
                shoppingScrollOffset = Math.max(0, shoppingScrollOffset - MAX_CARD_ITEMS);
                publishShoppingCard(null);
            }
            return;
        }

        if ("scrollDown".equals(command)) {
            ShoppingList active = getActiveShoppingList();
            if (active != null) {
                int openSize = getSortedOpenShoppingItems(active).size();
                int recentSize = hideCompleted ? 0 : getActiveRecentCompleted(active).size();
                int total = openSize + recentSize;
                int maxOffset = Math.max(0, total - MAX_CARD_ITEMS);
                if (shoppingScrollOffset < maxOffset) {
                    shoppingScrollOffset = Math.min(maxOffset, shoppingScrollOffset + MAX_CARD_ITEMS);
                    publishShoppingCard(null);
                }
            }
            return;
        }

        if ("openQuickAdd".equals(command)) {
            openQuickAddOverlay();
            return;
        }

        if ("openShoppingList".equals(command)) {
            final ShoppingList activeList = getActiveShoppingList();
            if (activeList == null) {
                host.status("Keine aktive Einkaufsliste gefunden.", true);
                return;
            }
            List<ShoppingItem> openItems = getSortedOpenShoppingItems(activeList);
            List<ShoppingItem> recentItems = getActiveRecentCompleted(activeList);
            OverlaySpec spec = OverlaySpec.at(OverlaySpec.CENTER)
                .size(640, OverlaySpec.FILL)
                .inset(24)
                .closeOnOutsideTouch(true)
                .closeOnBack(true)
                .enter(OverlaySpec.SCALE)
                .exit(OverlaySpec.FADE);
            host.showOverlay(OVERLAY_SHOPPING_LIST, spec, new ShoppingListOverlay(
                activeList.name,
                openItems,
                recentItems,
                hideCompleted,
                groupByCategory,
                new ShoppingListOverlay.ItemActionCallback() {
                    @Override
                    public void onEdit(ShoppingItem item) {
                        host.hideOverlay(OVERLAY_SHOPPING_LIST);
                        openEditItemOverlay(activeList.id, item);
                    }

                    @Override
                    public void onCheckOff(ShoppingItem item) {
                        checkOffShoppingItem(activeList.id, item);
                    }

                    @Override
                    public void onRestore(ShoppingItem item) {
                        restoreShoppingItem(activeList.id, item);
                    }
                },
                enableQuickAdd ? new Runnable() {
                    @Override
                    public void run() {
                        host.hideOverlay(OVERLAY_SHOPPING_LIST);
                        openQuickAddOverlay();
                    }
                } : null,
                new Runnable() {
                    @Override public void run() { host.hideOverlay(OVERLAY_SHOPPING_LIST); }
                }
            ));
            return;
        }

        if (command != null && command.startsWith("edit") && command.length() > 4 && Character.isDigit(command.charAt(4))) {
            int slot;
            try {
                slot = Integer.parseInt(command.substring(4));
            } catch (NumberFormatException ignored) {
                return;
            }
            List<DisplayedSlotItem> slots = displayedShoppingSlots;
            if (slot < 0 || slot >= slots.size()) {
                return;
            }
            DisplayedSlotItem slotItem = slots.get(slot);
            if (slotItem.completed) {
                restoreShoppingItem(slotItem.listId, slotItem.item);
            } else {
                openEditItemOverlay(slotItem.listId, slotItem.item);
            }
            return;
        }

        if (command != null && command.startsWith("toggle") && command.length() > 6 && Character.isDigit(command.charAt(6))) {
            int slot;
            try {
                slot = Integer.parseInt(command.substring(6));
            } catch (NumberFormatException ignored) {
                return;
            }
            long now = System.currentTimeMillis();
            if (slot == lastToggleSlot && (now - lastToggleAtMs) < 350L) {
                return;
            }
            lastToggleSlot = slot;
            lastToggleAtMs = now;

            List<DisplayedSlotItem> slots = displayedShoppingSlots;
            if (slot < 0 || slot >= slots.size()) {
                return;
            }
            DisplayedSlotItem slotItem = slots.get(slot);
            if (slotItem.completed) {
                restoreShoppingItem(slotItem.listId, slotItem.item);
            } else {
                checkOffShoppingItem(slotItem.listId, slotItem.item);
            }
            return;
        }

        if ("openRecipeSearch".equals(command)) {
            OverlaySpec spec = OverlaySpec.at(OverlaySpec.CENTER)
                .size(640, 560)
                .inset(24)
                .closeOnOutsideTouch(true)
                .closeOnBack(true)
                .enter(OverlaySpec.SCALE)
                .exit(OverlaySpec.FADE);
            host.showOverlay(OVERLAY_RECIPE_SEARCH, spec, new RecipeSearchOverlay(
                recipes,
                new RecipeSearchOverlay.RecipeSelectCallback() {
                    @Override
                    public void onSelect(int recipeId) {
                        host.hideOverlay(OVERLAY_RECIPE_SEARCH);
                        openRecipeById(recipeId);
                    }
                },
                new Runnable() {
                    @Override public void run() { host.hideOverlay(OVERLAY_RECIPE_SEARCH); }
                }
            ));
            return;
        }

        if (command != null && command.startsWith("recipe") && command.length() > 6 && Character.isDigit(command.charAt(6))) {
            int slot;
            try {
                slot = Integer.parseInt(command.substring(6));
            } catch (NumberFormatException ignored) {
                return;
            }
            List<Integer> currentIds = displayedRecipeIds;
            if (slot >= 0 && slot < currentIds.size()) {
                openRecipeById(currentIds.get(slot).intValue());
            }
            return;
        }
    }

    private void openQuickAddOverlay() {
        if (host == null || !enableQuickAdd) return;
        final ShoppingList activeList = getActiveShoppingList();
        if (activeList == null) {
            host.status("Keine Einkaufsliste geladen.", true);
            return;
        }
        OverlaySpec spec = OverlaySpec.at(OverlaySpec.CENTER)
            .size(520, OverlaySpec.WRAP)
            .inset(24)
            .closeOnOutsideTouch(true)
            .closeOnBack(true)
            .enter(OverlaySpec.SCALE)
            .exit(OverlaySpec.FADE);
        host.showOverlay(OVERLAY_QUICK_ADD, spec, new QuickAddOverlay(
            activeList.name,
            new QuickAddOverlay.SubmitCallback() {
                @Override
                public void onSubmit(final String itemName, final String description) {
                    host.hideOverlay(OVERLAY_QUICK_ADD);
                    submitAsync(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                api.addItemByName(activeList.id, itemName, description);
                                host.status("Hinzugefügt: " + itemName, false);
                                syncAll();
                            } catch (Exception e) {
                                host.status("Konnte Artikel nicht hinzufügen: " + e.getMessage(), true);
                            }
                        }
                    });
                }
            },
            new Runnable() {
                @Override public void run() { host.hideOverlay(OVERLAY_QUICK_ADD); }
            }
        ));
    }

    private void openEditItemOverlay(final int listId, final ShoppingItem item) {
        if (host == null || item == null) return;
        OverlaySpec spec = OverlaySpec.at(OverlaySpec.CENTER)
            .size(560, 360)
            .inset(24)
            .closeOnOutsideTouch(true)
            .closeOnBack(true)
            .enter(OverlaySpec.SCALE)
            .exit(OverlaySpec.FADE);
        host.showOverlay(OVERLAY_EDIT_ITEM, spec, new EditItemOverlay(
            item,
            new EditItemOverlay.SaveCallback() {
                @Override
                public void onSave(final String newName, final String newDescription) {
                    host.hideOverlay(OVERLAY_EDIT_ITEM);
                    updateItemOptimistically(listId, item.id, newName, newDescription);
                    publishShoppingCard(null);
                    submitAsync(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                api.updateItem(listId, item, newName, newDescription);
                                host.status("Gespeichert: " + newName, false);
                                syncAll();
                            } catch (Exception e) {
                                String err = "Speichern fehlgeschlagen: " + safeMessage(e);
                                host.status(err, true);
                                try {
                                    shoppingLists = api.fetchShoppingLists(householdId);
                                } catch (Exception ignored) {
                                    // Keep last known lists
                                }
                                publishShoppingCard(err);
                            }
                        }
                    });
                }
            },
            new Runnable() {
                @Override
                public void run() {
                    host.hideOverlay(OVERLAY_EDIT_ITEM);
                    checkOffShoppingItem(listId, item);
                }
            },
            new Runnable() {
                @Override public void run() { host.hideOverlay(OVERLAY_EDIT_ITEM); }
            }
        ));
    }

    private void checkOffShoppingItem(final int listId, final ShoppingItem item) {
        if (item == null) return;
        // Optimistically remove from open items and keep in 5-minute Undo grace list
        removeItemOptimistically(listId, item.id);
        addRecentCompleted(listId, item);
        scheduleRecentExpiryRefresh();
        publishShoppingCard(null);

        submitAsync(new Runnable() {
            @Override
            public void run() {
                try {
                    api.removeItem(listId, item.id);
                    host.status("Abgehakt: " + item.name, false);
                    syncAll();
                } catch (Exception e) {
                    removeRecentCompleted(listId, item.id);
                    String err = "Abhaken fehlgeschlagen: " + safeMessage(e);
                    host.status(err, true);
                    try {
                        shoppingLists = api.fetchShoppingLists(householdId);
                    } catch (Exception ignored) {
                        // Keep last known lists
                    }
                    publishShoppingCard(err);
                }
            }
        });
    }

    private void restoreShoppingItem(final int listId, final ShoppingItem item) {
        if (item == null) return;
        removeRecentCompleted(listId, item.id);
        addItemOptimistically(listId, new ShoppingItem(item.id, item.name, item.description, item.category, false));
        publishShoppingCard(null);

        submitAsync(new Runnable() {
            @Override
            public void run() {
                try {
                    api.restoreItem(listId, item);
                    host.status("Wiederhergestellt: " + item.name, false);
                    syncAll();
                } catch (Exception e) {
                    String err = "Wiederherstellen fehlgeschlagen: " + safeMessage(e);
                    host.status(err, true);
                    try {
                        shoppingLists = api.fetchShoppingLists(householdId);
                    } catch (Exception ignored) {
                        // Keep last known lists
                    }
                    publishShoppingCard(err);
                }
            }
        });
    }

    private void scheduleRecentExpiryRefresh() {
        ScheduledExecutorService exec = worker;
        if (exec != null && !exec.isShutdown()) {
            exec.schedule(new Runnable() {
                @Override
                public void run() {
                    publishShoppingCard(null);
                }
            }, RECENT_COMPLETED_TTL_MS + 500L, TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void onEvent(String event, Map<String, Object> payload) {
        // Optional host lifecycle events
    }

    @Override
    public synchronized void stop() {
        if (syncTask != null) {
            syncTask.cancel(true);
            syncTask = null;
        }
        if (worker != null) {
            worker.shutdownNow();
            worker = null;
        }
        if (host != null) {
            try {
                host.hideOverlay(OVERLAY_QUICK_ADD);
                host.hideOverlay(OVERLAY_EDIT_ITEM);
                host.hideOverlay(OVERLAY_SHOPPING_LIST);
                host.hideOverlay(OVERLAY_RECIPE_PHOTO);
                host.hideOverlay(OVERLAY_RECIPE_DETAIL);
                host.hideOverlay(OVERLAY_RECIPE_SEARCH);
                host.removeCardData("shopping");
                host.removeCardData("recipes");
            } catch (Exception ignored) {
                // Ignore host cleanup errors during shutdown
            }
        }
        auth.clear();
        host = null;
    }

    private void openRecipeById(final int recipeId) {
        submitAsync(new Runnable() {
            @Override
            public void run() {
                RecipeDetail detail = findCachedRecipe(recipeId);
                try {
                    detail = api.fetchRecipeDetail(recipeId);
                } catch (Exception ignored) {
                    // Use cached recipe summary if detail fetch fails
                }
                if (detail == null || host == null) return;
                final RecipeDetail resolved = detail;

                Bitmap decodedPhoto = null;
                if (!resolved.photo.isEmpty()) {
                    byte[] photoBytes = api.fetchPhotoBytes(resolved.photo);
                    decodedPhoto = decodeScaledBitmap(photoBytes, 1600);
                }
                final Bitmap photoBitmap = decodedPhoto;

                OverlaySpec spec = OverlaySpec.at(OverlaySpec.CENTER)
                    .size(780, OverlaySpec.FILL)
                    .inset(24)
                    .closeOnOutsideTouch(true)
                    .closeOnBack(true)
                    .enter(OverlaySpec.SCALE)
                    .exit(OverlaySpec.FADE);
                host.showOverlay(OVERLAY_RECIPE_DETAIL, spec, new RecipeDetailOverlay(
                    resolved,
                    photoBitmap,
                    enablePortionScaler,
                    enableAddIngredientsToList,
                    new RecipeDetailOverlay.AddIngredientsCallback() {
                        @Override
                        public void onAddIngredients(final List<String[]> pairs) {
                            host.hideOverlay(OVERLAY_RECIPE_PHOTO);
                            host.hideOverlay(OVERLAY_RECIPE_DETAIL);
                            submitAsync(new Runnable() {
                                @Override
                                public void run() {
                                    ShoppingList list = getActiveShoppingList();
                                    if (list == null) {
                                        host.status("Keine Einkaufsliste verfügbar.", true);
                                        return;
                                    }
                                    int added = 0;
                                    for (String[] pair : pairs) {
                                        try {
                                            api.addItemByName(list.id, pair[0], pair[1]);
                                            added++;
                                        } catch (Exception ignored) {
                                            // Continue with remaining ingredients
                                        }
                                    }
                                    host.status(added + " Zutaten auf " + list.name + " gesetzt", false);
                                    syncAll();
                                }
                            });
                        }
                    },
                    photoBitmap != null ? new Runnable() {
                        @Override
                        public void run() {
                            if (host == null) return;
                            OverlaySpec fullSpec = OverlaySpec.fullScreen()
                                .closeOnBack(true)
                                .enter(OverlaySpec.FADE)
                                .exit(OverlaySpec.FADE);
                            host.showOverlay(OVERLAY_RECIPE_PHOTO, fullSpec, new RecipePhotoOverlay(
                                resolved.name,
                                photoBitmap,
                                new Runnable() {
                                    @Override public void run() { host.hideOverlay(OVERLAY_RECIPE_PHOTO); }
                                }
                            ));
                        }
                    } : null,
                    new Runnable() {
                        @Override
                        public void run() {
                            host.hideOverlay(OVERLAY_RECIPE_PHOTO);
                            host.hideOverlay(OVERLAY_RECIPE_DETAIL);
                        }
                    }
                ));
            }
        });
    }

    private static Bitmap decodeScaledBitmap(byte[] bytes, int maxEdgePx) {
        if (bytes == null || bytes.length == 0) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            int width = bounds.outWidth;
            int height = bounds.outHeight;
            if (width <= 0 || height <= 0) return null;

            int inSampleSize = 1;
            int longest = Math.max(width, height);
            while ((longest / inSampleSize) > maxEdgePx) {
                inSampleSize *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = inSampleSize;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void applySettings(Map<String, Object> settings) {
        String serverUrl = getString(settings, "serverUrl", "https://kitchenowl.heimnetz.lan");
        String username = getString(settings, "username", "");
        String password = getString(settings, "password", "");
        householdId = Math.max(1, getInt(settings, "householdId", 1));
        defaultShoppingList = getString(settings, "defaultShoppingList", "Wocheneinkauf");
        syncIntervalSeconds = Math.max(15, getInt(settings, "syncIntervalSeconds", 60));
        int refreshBuffer = Math.max(30, getInt(settings, "tokenRefreshBufferSeconds", 120));
        hideCompleted = getBoolean(settings, "hideCompleted", false);
        groupByCategory = getBoolean(settings, "groupByCategory", true);
        enableQuickAdd = getBoolean(settings, "enableQuickAdd", true);
        enablePortionScaler = getBoolean(settings, "enablePortionScaler", true);
        enableAddIngredientsToList = getBoolean(settings, "enableAddIngredientsToList", true);

        auth.configure(serverUrl, username, password, refreshBuffer);
    }

    private synchronized void scheduleSync() {
        if (syncTask != null) {
            syncTask.cancel(false);
        }
        if (worker == null || worker.isShutdown()) return;
        syncTask = worker.scheduleAtFixedRate(new Runnable() {
            @Override
            public void run() {
                syncAll();
            }
        }, 0, syncIntervalSeconds, TimeUnit.SECONDS);
    }

    private void submitAsync(Runnable task) {
        ScheduledExecutorService exec = worker;
        if (exec != null && !exec.isShutdown()) {
            exec.execute(task);
        }
    }

    private void syncAll() {
        if (host == null) return;
        if (!auth.isConfigured()) {
            String msg = "Bitte Server-URL, Benutzername & Passwort in den Plugin-Einstellungen hinterlegen.";
            publishShoppingCard(msg);
            publishRecipesCard(msg);
            return;
        }

        try {
            List<ShoppingList> fetchedLists = api.fetchShoppingLists(householdId);
            shoppingLists = fetchedLists;
            if (activeListIndex >= fetchedLists.size()) {
                activeListIndex = findPreferredListIndex(fetchedLists, defaultShoppingList);
            }
            publishShoppingCard(null);
        } catch (Exception e) {
            publishShoppingCard(safeMessage(e));
        }

        try {
            recipes = api.fetchRecipes(householdId);
            publishRecipesCard(null);
        } catch (Exception e) {
            publishRecipesCard(safeMessage(e));
        }
    }

    private List<ShoppingItem> getSortedOpenShoppingItems(ShoppingList active) {
        List<ShoppingItem> result = new ArrayList<>();
        if (active == null) return result;
        List<ShoppingItem> sorted = new ArrayList<>(active.items);
        if (groupByCategory) {
            Collections.sort(sorted, new Comparator<ShoppingItem>() {
                @Override
                public int compare(ShoppingItem a, ShoppingItem b) {
                    int catCmp = a.category.compareToIgnoreCase(b.category);
                    return catCmp != 0 ? catCmp : a.name.compareToIgnoreCase(b.name);
                }
            });
        }
        for (ShoppingItem item : sorted) {
            if (!item.completed) {
                result.add(item);
            }
        }
        return result;
    }

    private void addRecentCompleted(int listId, ShoppingItem item) {
        long expiresAt = System.currentTimeMillis() + RECENT_COMPLETED_TTL_MS;
        synchronized (recentlyCompletedByList) {
            List<CompletedRecord> list = recentlyCompletedByList.get(Integer.valueOf(listId));
            if (list == null) {
                list = new ArrayList<>();
                recentlyCompletedByList.put(Integer.valueOf(listId), list);
            }
            Iterator<CompletedRecord> it = list.iterator();
            while (it.hasNext()) {
                CompletedRecord rec = it.next();
                if (rec.item.id == item.id) {
                    it.remove();
                }
            }
            list.add(0, new CompletedRecord(
                new ShoppingItem(item.id, item.name, item.description, item.category, true),
                expiresAt
            ));
        }
    }

    private void removeRecentCompleted(int listId, int itemId) {
        synchronized (recentlyCompletedByList) {
            List<CompletedRecord> list = recentlyCompletedByList.get(Integer.valueOf(listId));
            if (list == null) return;
            Iterator<CompletedRecord> it = list.iterator();
            while (it.hasNext()) {
                if (it.next().item.id == itemId) {
                    it.remove();
                }
            }
        }
    }

    private List<ShoppingItem> getActiveRecentCompleted(ShoppingList active) {
        List<ShoppingItem> result = new ArrayList<>();
        if (active == null) return result;
        long now = System.currentTimeMillis();
        Set<Integer> openIds = new HashSet<>();
        for (ShoppingItem item : active.items) {
            if (!item.completed) openIds.add(Integer.valueOf(item.id));
        }
        synchronized (recentlyCompletedByList) {
            List<CompletedRecord> list = recentlyCompletedByList.get(Integer.valueOf(active.id));
            if (list == null) return result;
            Iterator<CompletedRecord> it = list.iterator();
            while (it.hasNext()) {
                CompletedRecord rec = it.next();
                if (rec.expiresAtMs <= now || openIds.contains(Integer.valueOf(rec.item.id))) {
                    it.remove();
                } else {
                    result.add(rec.item);
                }
            }
        }
        return result;
    }

    private static String strikeThrough(String text) {
        if (text == null || text.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(text.length() * 2);
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            sb.append(ch);
            if (!Character.isWhitespace(ch)) {
                sb.append('\u0336');
            }
        }
        return sb.toString();
    }

    private void publishShoppingCard(String errorMessage) {
        if (host == null) return;
        ShoppingList active = getActiveShoppingList();

        List<Map<String, Object>> itemRows = new ArrayList<>();
        List<DisplayedSlotItem> slotItems = new ArrayList<>();
        int openCount = 0;
        int totalVisible = 0;
        int startIndex = 0;

        if (active != null) {
            List<ShoppingItem> openItems = getSortedOpenShoppingItems(active);
            openCount = openItems.size();
            List<ShoppingItem> recentItems = hideCompleted
                ? Collections.<ShoppingItem>emptyList()
                : getActiveRecentCompleted(active);

            List<DisplayedSlotItem> allEntries = new ArrayList<>(openItems.size() + recentItems.size());
            for (ShoppingItem item : openItems) {
                allEntries.add(new DisplayedSlotItem(active.id, item, false));
            }
            for (ShoppingItem item : recentItems) {
                allEntries.add(new DisplayedSlotItem(active.id, item, true));
            }

            totalVisible = allEntries.size();
            int maxOffset = Math.max(0, totalVisible - MAX_CARD_ITEMS);
            if (shoppingScrollOffset > maxOffset) {
                shoppingScrollOffset = maxOffset;
            }
            if (shoppingScrollOffset < 0) {
                shoppingScrollOffset = 0;
            }
            startIndex = shoppingScrollOffset;
            int endIndex = Math.min(totalVisible, startIndex + MAX_CARD_ITEMS);

            for (int i = startIndex; i < endIndex; i++) {
                DisplayedSlotItem entry = allEntries.get(i);
                int slotIdx = itemRows.size();
                slotItems.add(entry);

                Map<String, Object> row = new HashMap<>();
                row.put("id", Integer.toString(entry.item.id));
                row.put("editUrl", "ks://plugin/" + PLUGIN_ID + "/edit" + slotIdx);
                row.put("toggleUrl", "ks://plugin/" + PLUGIN_ID + "/toggle" + slotIdx);
                row.put("name", entry.item.name);
                if (entry.completed) {
                    row.put("displayName", strikeThrough(entry.item.name));
                    row.put("completed", true);
                    row.put("meta", "Abgehakt \u00B7 Tippen für Undo");
                } else {
                    row.put("displayName", entry.item.name);
                    row.put("completed", false);
                    String meta = !entry.item.description.isEmpty()
                        ? (entry.item.description + " \u00B7 " + entry.item.category)
                        : entry.item.category;
                    row.put("meta", meta);
                }
                itemRows.add(row);
            }
        }
        displayedShoppingSlots = slotItems;

        boolean canScroll = totalVisible > MAX_CARD_ITEMS;
        boolean canScrollUp = startIndex > 0;
        boolean canScrollDown = (startIndex + itemRows.size()) < totalVisible;
        String rangeLabel = totalVisible > 0
            ? ((startIndex + 1) + "\u2013" + (startIndex + itemRows.size()) + " von " + totalVisible + " \u00B7 Alle")
            : "Alle Artikel";

        Map<String, Object> card = new HashMap<>();
        card.put("listName", active != null ? active.name : "Einkaufsliste");
        card.put("listCount", shoppingLists.size());
        card.put("openCount", openCount);
        card.put("itemCount", itemRows.size());
        card.put("canScroll", canScroll);
        card.put("canScrollUp", canScrollUp);
        card.put("canScrollDown", canScrollDown);
        card.put("rangeLabel", rangeLabel);
        card.put("hasMore", canScroll);
        card.put("moreLabel", "Alle " + totalVisible + " Artikel öffnen");
        card.put("quickAddEnabled", enableQuickAdd);
        String countText = openCount == 1 ? "1 offen" : (openCount + " offen");
        card.put("subtitle", countText + " \u00B7 2\u00D7 Tipp: Abhaken");
        card.put("error", errorMessage != null ? errorMessage : "");
        card.put("items", itemRows);

        try {
            host.publishCardData("shopping", card);
        } catch (Exception e) {
            host.status("publishCardData(shopping) fehlgeschlagen: " + safeMessage(e), true);
        }
    }

    private void publishRecipesCard(String errorMessage) {
        if (host == null) return;
        List<Map<String, Object>> rows = new ArrayList<>();
        List<Integer> slotIds = new ArrayList<>();
        List<RecipeDetail> list = recipes;
        for (int i = 0; i < list.size() && rows.size() < MAX_CARD_RECIPES; i++) {
            RecipeDetail recipe = list.get(i);
            int slotIdx = rows.size();
            slotIds.add(Integer.valueOf(recipe.id));

            Map<String, Object> row = new HashMap<>();
            row.put("id", Integer.toString(recipe.id));
            row.put("tapUrl", "ks://plugin/" + PLUGIN_ID + "/recipe" + slotIdx);
            row.put("name", recipe.name);
            StringBuilder meta = new StringBuilder();
            meta.append(recipe.category);
            if (recipe.totalMinutes() > 0) {
                meta.append(" \u00B7 ").append(recipe.totalMinutes()).append(" Min.");
            }
            meta.append(" \u00B7 ").append(recipe.yields).append(" Port.");
            if (!recipe.ingredients.isEmpty()) {
                meta.append(" \u00B7 ").append(recipe.ingredients.size()).append(" Zutaten");
            }
            row.put("meta", meta.toString());
            rows.add(row);
        }
        displayedRecipeIds = slotIds;

        Map<String, Object> card = new HashMap<>();
        card.put("count", list.size());
        card.put("hasMore", list.size() > rows.size());
        card.put("moreLabel", "Alle " + list.size() + " Rezepte durchsuchen");
        card.put("subtitle", list.size() == 1 ? "1 Rezept verfügbar" : (list.size() + " Rezepte verfügbar"));
        card.put("error", errorMessage != null ? errorMessage : "");
        card.put("items", rows);

        try {
            host.publishCardData("recipes", card);
        } catch (Exception e) {
            host.status("publishCardData(recipes) fehlgeschlagen: " + safeMessage(e), true);
        }
    }

    private ShoppingList getActiveShoppingList() {
        List<ShoppingList> lists = shoppingLists;
        if (lists.isEmpty()) return null;
        int idx = activeListIndex;
        if (idx < 0 || idx >= lists.size()) {
            idx = findPreferredListIndex(lists, defaultShoppingList);
            activeListIndex = idx;
        }
        return lists.get(idx);
    }

    private static int findPreferredListIndex(List<ShoppingList> lists, String preferredName) {
        if (preferredName != null && !preferredName.trim().isEmpty()) {
            for (int i = 0; i < lists.size(); i++) {
                if (lists.get(i).name.equalsIgnoreCase(preferredName.trim())) {
                    return i;
                }
            }
        }
        return 0;
    }

    private RecipeDetail findCachedRecipe(int recipeId) {
        for (RecipeDetail r : recipes) {
            if (r.id == recipeId) return r;
        }
        return null;
    }

    private void removeItemOptimistically(int listId, int itemId) {
        List<ShoppingList> current = shoppingLists;
        List<ShoppingList> updated = new ArrayList<>(current.size());
        for (ShoppingList list : current) {
            if (list.id != listId) {
                updated.add(list);
            } else {
                List<ShoppingItem> remaining = new ArrayList<>();
                for (ShoppingItem item : list.items) {
                    if (item.id != itemId) {
                        remaining.add(item);
                    }
                }
                updated.add(new ShoppingList(list.id, list.name, remaining));
            }
        }
        shoppingLists = updated;
    }

    private void addItemOptimistically(int listId, ShoppingItem restored) {
        List<ShoppingList> current = shoppingLists;
        List<ShoppingList> updated = new ArrayList<>(current.size());
        for (ShoppingList list : current) {
            if (list.id != listId) {
                updated.add(list);
            } else {
                List<ShoppingItem> nextItems = new ArrayList<>(list.items);
                boolean exists = false;
                for (ShoppingItem item : nextItems) {
                    if (item.id == restored.id) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) {
                    nextItems.add(restored);
                }
                updated.add(new ShoppingList(list.id, list.name, nextItems));
            }
        }
        shoppingLists = updated;
    }

    private void updateItemOptimistically(int listId, int itemId, String newName, String newDesc) {
        List<ShoppingList> current = shoppingLists;
        List<ShoppingList> updated = new ArrayList<>(current.size());
        for (ShoppingList list : current) {
            if (list.id != listId) {
                updated.add(list);
            } else {
                List<ShoppingItem> nextItems = new ArrayList<>(list.items.size());
                for (ShoppingItem item : list.items) {
                    if (item.id == itemId) {
                        nextItems.add(new ShoppingItem(item.id, newName, newDesc, item.category, item.completed));
                    } else {
                        nextItems.add(item);
                    }
                }
                updated.add(new ShoppingList(list.id, list.name, nextItems));
            }
        }
        shoppingLists = updated;
    }

    private static Integer parseFirstIntArg(Map<String, Object> arguments) {
        if (arguments == null || arguments.isEmpty()) return null;
        Object rawArgs = arguments.get("args");
        Object candidate = null;
        if (rawArgs instanceof List<?>) {
            List<?> list = (List<?>) rawArgs;
            if (!list.isEmpty()) candidate = list.get(0);
        } else if (rawArgs instanceof Object[]) {
            Object[] arr = (Object[]) rawArgs;
            if (arr.length > 0) candidate = arr[0];
        } else if (rawArgs != null) {
            candidate = rawArgs;
        } else {
            for (Object val : arguments.values()) {
                if (val != null) {
                    candidate = val;
                    break;
                }
            }
        }
        if (candidate == null) return null;
        if (candidate instanceof Number) {
            return Integer.valueOf(((Number) candidate).intValue());
        }
        String raw = String.valueOf(candidate).trim();
        try {
            return Integer.valueOf(Integer.parseInt(raw));
        } catch (NumberFormatException ignored) {
            try {
                return Integer.valueOf((int) Math.round(Double.parseDouble(raw)));
            } catch (NumberFormatException ignored2) {
                return null;
            }
        }
    }

    private static String getString(Map<String, Object> map, String key, String fallback) {
        if (map == null || !map.containsKey(key) || map.get(key) == null) return fallback;
        return String.valueOf(map.get(key));
    }

    private static int getInt(Map<String, Object> map, String key, int fallback) {
        if (map == null || !map.containsKey(key) || map.get(key) == null) return fallback;
        Object v = map.get(key);
        if (v instanceof Number) return ((Number) v).intValue();
        try {
            return (int) Math.round(Double.parseDouble(String.valueOf(v)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static boolean getBoolean(Map<String, Object> map, String key, boolean fallback) {
        if (map == null || !map.containsKey(key) || map.get(key) == null) return fallback;
        Object v = map.get(key);
        if (v instanceof Boolean) return ((Boolean) v).booleanValue();
        return Boolean.parseBoolean(String.valueOf(v));
    }

    private static String safeMessage(Exception e) {
        String msg = e != null ? e.getMessage() : null;
        return msg != null && !msg.trim().isEmpty() ? msg : "Verbindungsfehler zu KitchenOwl";
    }
}
