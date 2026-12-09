// SPDX-License-Identifier: MIT
package de.homelab.kiosksatellite.kitchenowl.ui;

import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.RecipeDetail;
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.RecipeIngredient;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * Native Kiosk Satellite overlay showing full recipe instructions, portion scaling (1..16),
 * and one-tap transfer of selected scaled ingredients to the KitchenOwl shopping list.
 */
public final class RecipeDetailOverlay implements OverlayFactory {

    public interface AddIngredientsCallback {
        void onAddIngredients(List<String[]> nameAndAmountPairs);
    }

    private final RecipeDetail recipe;
    private final boolean enablePortionScaler;
    private final boolean enableAddToShoppingList;
    private final AddIngredientsCallback onAddIngredients;
    private final Runnable onClose;

    private int targetPortions;

    public RecipeDetailOverlay(
        RecipeDetail recipe,
        boolean enablePortionScaler,
        boolean enableAddToShoppingList,
        AddIngredientsCallback onAddIngredients,
        Runnable onClose
    ) {
        this.recipe = recipe;
        this.enablePortionScaler = enablePortionScaler;
        this.enableAddToShoppingList = enableAddToShoppingList;
        this.onAddIngredients = onAddIngredients;
        this.onClose = onClose;
        this.targetPortions = Math.max(1, recipe.yields);
    }

    @Override
    public View create(Context context, KsTheme theme) {
        LinearLayout shell = new LinearLayout(context);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackground(theme.card());
        int pad = theme.px(theme.inset());
        shell.setPadding(pad, pad, pad, pad);

        // Header bar
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(context);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = new TextView(context);
        titleView.setText(recipe.name);
        theme.styleText(titleView, 20f, 700, "onSurface");
        titleCol.addView(titleView);

        TextView metaView = new TextView(context);
        String meta = recipe.category
            + (recipe.totalMinutes() > 0 ? " \u00B7 " + recipe.totalMinutes() + " Min." : "")
            + " \u00B7 Basis: " + recipe.yields + " Portionen";
        metaView.setText(meta);
        theme.styleText(metaView, 13f, 400, "onSurfaceVariant");
        titleCol.addView(metaView);

        header.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = new TextView(context);
        closeBtn.setText("Schließen");
        theme.stylePill(closeBtn, false);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClose.run(); }
        });
        header.addView(closeBtn);
        shell.addView(header);

        // Scrollable content area
        ScrollView scroll = new ScrollView(context);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ScrollView.LayoutParams(
            ScrollView.LayoutParams.MATCH_PARENT,
            ScrollView.LayoutParams.WRAP_CONTENT
        ));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        );
        scrollLp.topMargin = theme.px(14);
        shell.addView(scroll, scrollLp);

        final List<CheckBox> ingredientChecks = new ArrayList<>();
        final boolean[] selectedFlags = new boolean[recipe.ingredients.size()];
        for (int i = 0; i < selectedFlags.length; i++) {
            selectedFlags[i] = true;
        }

        // Portion scaler row
        final TextView portionLabel = new TextView(context);
        if (enablePortionScaler) {
            LinearLayout scalerRow = new LinearLayout(context);
            scalerRow.setOrientation(LinearLayout.HORIZONTAL);
            scalerRow.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setColor(safeColor(theme, "surfaceContainerHighest", Color.DKGRAY));
            rowBg.setCornerRadius(theme.px(theme.radiusRow()));
            scalerRow.setBackground(rowBg);
            scalerRow.setPadding(theme.px(14), theme.px(8), theme.px(14), theme.px(8));

            TextView label = new TextView(context);
            label.setText("Portionen");
            theme.styleText(label, 14f, 600, "onSurface");
            scalerRow.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView minusBtn = new TextView(context);
            minusBtn.setText("\u2212");
            theme.stylePill(minusBtn, false);

            portionLabel.setText(Integer.toString(targetPortions));
            theme.styleText(portionLabel, 16f, 700, "onSurface");
            portionLabel.setPadding(theme.px(12), 0, theme.px(12), 0);

            TextView plusBtn = new TextView(context);
            plusBtn.setText("+");
            theme.stylePill(plusBtn, false);

            minusBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (targetPortions > 1) {
                        targetPortions--;
                        portionLabel.setText(Integer.toString(targetPortions));
                        refreshIngredientLabels(ingredientChecks);
                    }
                }
            });
            plusBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (targetPortions < 16) {
                        targetPortions++;
                        portionLabel.setText(Integer.toString(targetPortions));
                        refreshIngredientLabels(ingredientChecks);
                    }
                }
            });

            scalerRow.addView(minusBtn);
            scalerRow.addView(portionLabel);
            scalerRow.addView(plusBtn);
            content.addView(scalerRow);
        }

        // Ingredients heading
        TextView ingHeading = new TextView(context);
        ingHeading.setText("Zutaten (" + recipe.ingredients.size() + ")");
        theme.styleText(ingHeading, 15f, 700, "onSurface");
        LinearLayout.LayoutParams headingLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        headingLp.topMargin = theme.px(16);
        headingLp.bottomMargin = theme.px(6);
        content.addView(ingHeading, headingLp);

        for (int i = 0; i < recipe.ingredients.size(); i++) {
            final int idx = i;
            RecipeIngredient ing = recipe.ingredients.get(i);
            CheckBox check = new CheckBox(context);
            check.setChecked(true);
            check.setEnabled(enableAddToShoppingList);
            check.setText(formatIngredientLine(ing));
            theme.styleText(check, 14f, 400, "onSurface");
            check.setPadding(theme.px(6), theme.px(6), theme.px(6), theme.px(6));
            check.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    selectedFlags[idx] = isChecked;
                }
            });
            ingredientChecks.add(check);
            content.addView(check);
        }

        // Transfer ingredients CTA
        if (enableAddToShoppingList && !recipe.ingredients.isEmpty()) {
            TextView addBtn = new TextView(context);
            addBtn.setText("Ausgewählte Zutaten auf Einkaufsliste setzen");
            theme.stylePill(addBtn, true);
            LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            btnLp.topMargin = theme.px(12);
            addBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<String[]> pairs = new ArrayList<>();
                    for (int i = 0; i < recipe.ingredients.size(); i++) {
                        if (selectedFlags[i]) {
                            RecipeIngredient ing = recipe.ingredients.get(i);
                            String scaledAmt = ing.formattedForPortions(recipe.yields, targetPortions);
                            pairs.add(new String[] { ing.name, scaledAmt });
                        }
                    }
                    if (!pairs.isEmpty()) {
                        onAddIngredients.onAddIngredients(pairs);
                    }
                }
            });
            content.addView(addBtn, btnLp);
        }

        // Cooking steps heading
        TextView stepsHeading = new TextView(context);
        stepsHeading.setText("Zubereitung");
        theme.styleText(stepsHeading, 15f, 700, "onSurface");
        LinearLayout.LayoutParams stepsLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        stepsLp.topMargin = theme.px(20);
        stepsLp.bottomMargin = theme.px(8);
        content.addView(stepsHeading, stepsLp);

        if (recipe.steps.isEmpty()) {
            TextView emptySteps = new TextView(context);
            emptySteps.setText("Keine Zubereitungsschritte hinterlegt.");
            theme.styleText(emptySteps, 14f, 400, "onSurfaceVariant");
            content.addView(emptySteps);
        } else {
            for (int i = 0; i < recipe.steps.size(); i++) {
                TextView stepView = new TextView(context);
                stepView.setText((i + 1) + ". " + recipe.steps.get(i));
                theme.styleText(stepView, 14f, 400, "onSurface");
                stepView.setPadding(0, theme.px(4), 0, theme.px(8));
                content.addView(stepView);
            }
        }

        return shell;
    }

    private void refreshIngredientLabels(List<CheckBox> checks) {
        int count = Math.min(checks.size(), recipe.ingredients.size());
        for (int i = 0; i < count; i++) {
            checks.get(i).setText(formatIngredientLine(recipe.ingredients.get(i)));
        }
    }

    private String formatIngredientLine(RecipeIngredient ing) {
        String amount = ing.formattedForPortions(recipe.yields, targetPortions);
        if (amount == null || amount.isEmpty()) {
            return ing.name;
        }
        return amount + " " + ing.name;
    }

    private static int safeColor(KsTheme theme, String role, int fallback) {
        try {
            return theme.color(role);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
