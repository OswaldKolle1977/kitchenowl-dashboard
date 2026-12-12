// SPDX-License-Identifier: MIT
package de.homelab.kiosksatellite.kitchenowl.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Immutable domain models for KitchenOwl shopping lists and recipes plus German portion scaling.
 */
public final class KitchenOwlModels {

    private KitchenOwlModels() {}

    public static final class ShoppingItem {
        public final int id;
        public final String name;
        public final String description;
        public final String category;
        public final boolean completed;

        public ShoppingItem(int id, String name, String description, String category, boolean completed) {
            this.id = id;
            this.name = name != null ? name : "";
            this.description = description != null ? description : "";
            this.category = category != null && !category.trim().isEmpty() ? category.trim() : "Sonstiges";
            this.completed = completed;
        }
    }

    public static final class ShoppingList {
        public final int id;
        public final String name;
        public final List<ShoppingItem> items;

        public ShoppingList(int id, String name, List<ShoppingItem> items) {
            this.id = id;
            this.name = name != null && !name.trim().isEmpty() ? name.trim() : "Einkaufsliste";
            this.items = items != null
                ? Collections.unmodifiableList(new ArrayList<>(items))
                : Collections.<ShoppingItem>emptyList();
        }
    }

    public static final class RecipeIngredient {
        public final String name;
        public final String description;
        public final Double parsedAmount;
        public final String parsedUnit;
        public final boolean optional;

        public RecipeIngredient(String name, String description, Double parsedAmount, String parsedUnit, boolean optional) {
            this.name = name != null ? name : "";
            this.description = description != null ? description : "";
            this.parsedAmount = parsedAmount;
            this.parsedUnit = parsedUnit != null ? parsedUnit : "";
            this.optional = optional;
        }

        public String formattedForPortions(int baseYields, int targetYields) {
            if (parsedAmount == null) {
                return description;
            }
            String scaled = PortionScaler.format(parsedAmount.doubleValue(), baseYields, targetYields);
            if (parsedUnit.isEmpty()) {
                return scaled;
            }
            return scaled + " " + parsedUnit;
        }
    }

    public static final class RecipeDetail {
        public final int id;
        public final String name;
        public final String description;
        public final String photo;
        public final String source;
        public final String category;
        public final List<String> tags;
        public final int timeMinutes;
        public final int prepMinutes;
        public final int cookMinutes;
        public final int yields;
        public final List<RecipeIngredient> ingredients;
        public final List<String> steps;

        public RecipeDetail(
            int id,
            String name,
            String description,
            String photo,
            String source,
            String category,
            List<String> tags,
            int timeMinutes,
            int prepMinutes,
            int cookMinutes,
            int yields,
            List<RecipeIngredient> ingredients,
            List<String> steps
        ) {
            this.id = id;
            this.name = name != null ? name : "Rezept";
            this.description = description != null ? description : "";
            this.photo = photo != null ? photo.trim() : "";
            this.source = source != null ? source.trim() : "";
            this.category = category != null && !category.trim().isEmpty() ? category.trim() : "Allgemein";
            this.tags = tags != null
                ? Collections.unmodifiableList(new ArrayList<>(tags))
                : Collections.<String>emptyList();
            this.timeMinutes = Math.max(0, timeMinutes);
            this.prepMinutes = Math.max(0, prepMinutes);
            this.cookMinutes = Math.max(0, cookMinutes);
            this.yields = Math.max(1, yields);
            this.ingredients = ingredients != null
                ? Collections.unmodifiableList(new ArrayList<>(ingredients))
                : Collections.<RecipeIngredient>emptyList();
            this.steps = steps != null
                ? Collections.unmodifiableList(new ArrayList<>(steps))
                : Collections.<String>emptyList();
        }

        public int totalMinutes() {
            return timeMinutes > 0 ? timeMinutes : (prepMinutes + cookMinutes);
        }
    }

    public static final class PortionScaler {
        private static final double[] FRACTION_VALUES = { 0.25, 0.5, 0.75, 1.0 / 3.0, 2.0 / 3.0 };
        private static final String[] FRACTION_LABELS = { "\u00BC", "\u00BD", "\u00BE", "\u2153", "\u2154" };

        private PortionScaler() {}

        public static String format(double amount, int baseYields, int targetYields) {
            int safeBase = baseYields > 0 ? baseYields : 1;
            int safeTarget = targetYields > 0 ? targetYields : 1;
            double scaled = (amount * safeTarget) / (double) safeBase;
            long rounded = Math.round(scaled);
            if (Math.abs(scaled - rounded) < 0.04) {
                return Long.toString(rounded);
            }
            long whole = (long) Math.floor(scaled);
            double remainder = scaled - whole;
            for (int i = 0; i < FRACTION_VALUES.length; i++) {
                if (Math.abs(remainder - FRACTION_VALUES[i]) < 0.06) {
                    return whole > 0 ? (whole + " " + FRACTION_LABELS[i]) : FRACTION_LABELS[i];
                }
            }
            return String.format(Locale.GERMANY, "%.1f", scaled);
        }
    }
}
