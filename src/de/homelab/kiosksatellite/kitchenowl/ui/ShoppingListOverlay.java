// SPDX-License-Identifier: MIT
package de.homelab.kiosksatellite.kitchenowl.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.ShoppingItem;
import java.util.ArrayList;
import java.util.List;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * Native scrollable shopping list overlay allowing 1-tap check-off for lists with more than 10 items.
 */
public final class ShoppingListOverlay implements OverlayFactory {

    public interface CheckOffCallback {
        void onCheckOff(int itemId);
    }

    private final String listName;
    private final List<ShoppingItem> items;
    private final CheckOffCallback onCheckOff;
    private final Runnable onClose;

    public ShoppingListOverlay(
        String listName,
        List<ShoppingItem> items,
        CheckOffCallback onCheckOff,
        Runnable onClose
    ) {
        this.listName = listName != null ? listName : "Einkaufsliste";
        this.items = new ArrayList<>(items);
        this.onCheckOff = onCheckOff;
        this.onClose = onClose;
    }

    @Override
    public View create(final Context context, final KsTheme theme) {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(theme.card());
        root.setPadding(theme.px(20), theme.px(18), theme.px(20), theme.px(18));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        final TextView title = new TextView(context);
        title.setText(listName + " (" + items.size() + ")");
        theme.styleText(title, 18f, 700, "onSurface");
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(title, titleLp);

        TextView closeBtn = new TextView(context);
        closeBtn.setText("Schließen");
        theme.stylePill(closeBtn, false);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClose.run(); }
        });
        header.addView(closeBtn);
        root.addView(header);

        TextView hint = new TextView(context);
        hint.setText("Tippe auf einen Artikel, um ihn sofort in KitchenOwl abzuhaken.");
        theme.styleText(hint, 12f, 400, "onSurfaceVariant");
        hint.setPadding(0, theme.px(4), 0, theme.px(10));
        root.addView(hint);

        ScrollView scroll = new ScrollView(context);
        final LinearLayout listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer, new ScrollView.LayoutParams(
            ScrollView.LayoutParams.MATCH_PARENT,
            ScrollView.LayoutParams.WRAP_CONTENT
        ));
        root.addView(scroll, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ));

        renderItems(context, theme, listContainer, title);
        return root;
    }

    private void renderItems(
        final Context context,
        final KsTheme theme,
        final LinearLayout container,
        final TextView titleView
    ) {
        container.removeAllViews();
        titleView.setText(listName + " (" + items.size() + ")");

        if (items.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText("Alle Artikel abgehakt.");
            theme.styleText(empty, 14f, 400, "onSurfaceVariant");
            empty.setPadding(theme.px(8), theme.px(16), theme.px(8), theme.px(16));
            container.addView(empty);
            return;
        }

        for (final ShoppingItem item : new ArrayList<>(items)) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setColor(safeColor(theme, "surfaceContainerHighest", Color.DKGRAY));
            rowBg.setCornerRadius(theme.px(theme.radiusRow()));
            row.setBackground(rowBg);
            row.setPadding(theme.px(14), theme.px(10), theme.px(14), theme.px(10));

            TextView nameView = new TextView(context);
            nameView.setText("\u25CB  " + item.name);
            theme.styleText(nameView, 15f, 600, "onSurface");
            row.addView(nameView);

            String meta = !item.description.isEmpty()
                ? (item.description + " \u00B7 " + item.category)
                : item.category;
            if (!meta.isEmpty()) {
                TextView subView = new TextView(context);
                subView.setText(meta);
                theme.styleText(subView, 12f, 400, "onSurfaceVariant");
                row.addView(subView);
            }

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    items.remove(item);
                    renderItems(context, theme, container, titleView);
                    onCheckOff.onCheckOff(item.id);
                }
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = theme.px(8);
            container.addView(row, lp);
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
