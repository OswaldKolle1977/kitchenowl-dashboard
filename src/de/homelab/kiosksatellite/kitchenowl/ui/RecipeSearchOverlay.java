// SPDX-License-Identifier: MIT
package de.homelab.kiosksatellite.kitchenowl.ui;

import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.RecipeDetail;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * Native Kiosk Satellite overlay for searching KitchenOwl recipes on the tablet.
 */
public final class RecipeSearchOverlay implements OverlayFactory {

    public interface RecipeSelectCallback {
        void onSelect(int recipeId);
    }

    private final List<RecipeDetail> recipes;
    private final RecipeSelectCallback onSelect;
    private final Runnable onClose;

    public RecipeSearchOverlay(List<RecipeDetail> recipes, RecipeSelectCallback onSelect, Runnable onClose) {
        this.recipes = recipes;
        this.onSelect = onSelect;
        this.onClose = onClose;
    }

    @Override
    public View create(final Context context, final KsTheme theme) {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(theme.card());
        int pad = theme.px(theme.inset());
        root.setPadding(pad, pad, pad, pad);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(context);
        title.setText("Rezepte durchsuchen");
        theme.styleText(title, 18f, 700, "onSurface");
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = new TextView(context);
        closeBtn.setText("Schließen");
        theme.stylePill(closeBtn, false);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClose.run(); }
        });
        header.addView(closeBtn);
        root.addView(header);

        EditText searchInput = new EditText(context);
        searchInput.setHint("Titel oder Kategorie suchen ...");
        searchInput.setSingleLine(true);
        searchInput.setInputType(InputType.TYPE_CLASS_TEXT);
        theme.styleText(searchInput, 15f, 400, "onSurface");
        searchInput.setHintTextColor(safeColor(theme, "onSurfaceVariant", Color.GRAY));
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(safeColor(theme, "surfaceContainerHighest", Color.DKGRAY));
        inputBg.setCornerRadius(theme.px(theme.radiusControl()));
        inputBg.setStroke(Math.max(1, theme.px(1)), safeColor(theme, "outlineVariant", Color.GRAY));
        searchInput.setBackground(inputBg);
        searchInput.setPadding(theme.px(14), theme.px(12), theme.px(14), theme.px(12));

        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        searchLp.topMargin = theme.px(12);
        root.addView(searchInput, searchLp);

        ScrollView scroll = new ScrollView(context);
        final LinearLayout listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer, new ScrollView.LayoutParams(
            ScrollView.LayoutParams.MATCH_PARENT,
            ScrollView.LayoutParams.WRAP_CONTENT
        ));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        );
        scrollLp.topMargin = theme.px(12);
        root.addView(scroll, scrollLp);

        renderResults(context, theme, listContainer, "");

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                renderResults(context, theme, listContainer, s != null ? s.toString() : "");
            }
        });

        return root;
    }

    private void renderResults(Context context, KsTheme theme, LinearLayout container, String rawQuery) {
        container.removeAllViews();
        String query = rawQuery.trim().toLowerCase(Locale.GERMANY);
        int matches = 0;

        for (final RecipeDetail recipe : recipes) {
            boolean ok = query.isEmpty()
                || recipe.name.toLowerCase(Locale.GERMANY).contains(query)
                || recipe.category.toLowerCase(Locale.GERMANY).contains(query);
            if (!ok) continue;
            matches++;

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setColor(safeColor(theme, "surfaceContainerHighest", Color.DKGRAY));
            rowBg.setCornerRadius(theme.px(theme.radiusRow()));
            row.setBackground(rowBg);
            row.setPadding(theme.px(14), theme.px(10), theme.px(14), theme.px(10));

            TextView nameView = new TextView(context);
            nameView.setText(recipe.name);
            theme.styleText(nameView, 15f, 600, "onSurface");
            row.addView(nameView);

            TextView subView = new TextView(context);
            subView.setText(recipe.category + " \u00B7 " + recipe.yields + " Portionen"
                + (recipe.totalMinutes() > 0 ? " \u00B7 " + recipe.totalMinutes() + " Min." : ""));
            theme.styleText(subView, 12f, 400, "onSurfaceVariant");
            row.addView(subView);

            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { onSelect.onSelect(recipe.id); }
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = theme.px(8);
            container.addView(row, lp);
        }

        if (matches == 0) {
            TextView empty = new TextView(context);
            empty.setText("Keine passenden Rezepte gefunden.");
            theme.styleText(empty, 14f, 400, "onSurfaceVariant");
            empty.setPadding(theme.px(8), theme.px(16), theme.px(8), theme.px(16));
            container.addView(empty);
        }
    }

    private static int safeColor(KsTheme theme, String role, int fallback) {
        try {
            return theme.color(role);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
