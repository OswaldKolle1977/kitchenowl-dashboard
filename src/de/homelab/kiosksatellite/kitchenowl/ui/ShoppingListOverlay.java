// SPDX-License-Identifier: MIT
package de.homelab.kiosksatellite.kitchenowl.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Paint;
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
 * Native scrollable shopping list overlay:
 * - Single tap on open item opens EditItemOverlay
 * - Double tap on open item checks it off (moves crossed-out to bottom or hides it)
 * - Tap on crossed-out item restores (Undo) it immediately
 */
public final class ShoppingListOverlay implements OverlayFactory {

    public interface ItemActionCallback {
        void onEdit(ShoppingItem item);
        void onCheckOff(ShoppingItem item);
        void onRestore(ShoppingItem item);
    }

    private static final long DOUBLE_TAP_WINDOW_MS = 280L;

    private final String listName;
    private final List<ShoppingItem> openItems;
    private final List<ShoppingItem> recentCompleted;
    private final boolean hideCompleted;
    private final boolean groupByCategory;
    private final ItemActionCallback callback;
    private final Runnable onQuickAdd;
    private final Runnable onClose;

    private int pendingTapItemId = -1;
    private Runnable pendingEditRunnable = null;

    public ShoppingListOverlay(
        String listName,
        List<ShoppingItem> openItems,
        List<ShoppingItem> recentCompleted,
        boolean hideCompleted,
        boolean groupByCategory,
        ItemActionCallback callback,
        Runnable onQuickAdd,
        Runnable onClose
    ) {
        this.listName = listName != null ? listName : "Einkaufsliste";
        this.openItems = new ArrayList<>(openItems);
        this.recentCompleted = new ArrayList<>(recentCompleted);
        this.hideCompleted = hideCompleted;
        this.groupByCategory = groupByCategory;
        this.callback = callback;
        this.onQuickAdd = onQuickAdd;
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
        title.setText(listName + " (" + openItems.size() + ")");
        theme.styleText(title, 18f, 700, "onSurface");
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(title, titleLp);

        if (onQuickAdd != null) {
            TextView addBtn = new TextView(context);
            addBtn.setText("+ Neu");
            theme.stylePill(addBtn, true);
            addBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { onQuickAdd.run(); }
            });
            LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            addLp.rightMargin = theme.px(8);
            header.addView(addBtn, addLp);
        }

        TextView closeBtn = new TextView(context);
        closeBtn.setText("Schließen");
        theme.stylePill(closeBtn, false);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClose.run(); }
        });
        header.addView(closeBtn);
        root.addView(header);

        TextView hint = new TextView(context);
        hint.setText("1\u00D7 Tippen: Bearbeiten  \u00B7  2\u00D7 Tippen: Abhaken  \u00B7  Erledigte: Undo");
        theme.styleText(hint, 12f, 400, "onSurfaceVariant");
        hint.setPadding(0, theme.px(4), 0, theme.px(10));
        root.addView(hint);

        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(true);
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
        titleView.setText(listName + " (" + openItems.size() + ")");

        boolean showCompleted = !hideCompleted && !recentCompleted.isEmpty();
        if (openItems.isEmpty() && !showCompleted) {
            TextView empty = new TextView(context);
            empty.setText("Keine offenen Artikel auf dieser Liste.");
            theme.styleText(empty, 14f, 400, "onSurfaceVariant");
            empty.setPadding(theme.px(8), theme.px(16), theme.px(8), theme.px(16));
            container.addView(empty);
            return;
        }

        String lastCategory = null;
        for (final ShoppingItem item : new ArrayList<>(openItems)) {
            if (groupByCategory && item.category != null && !item.category.isEmpty()
                && !item.category.equalsIgnoreCase(lastCategory)) {
                lastCategory = item.category;
                TextView catHeader = new TextView(context);
                catHeader.setText(lastCategory);
                theme.styleText(catHeader, 12f, 700, "primary");
                catHeader.setPadding(theme.px(4), theme.px(6), theme.px(4), theme.px(4));
                container.addView(catHeader);
            }

            final LinearLayout row = new LinearLayout(context);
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
                    if (pendingTapItemId == item.id && pendingEditRunnable != null) {
                        v.removeCallbacks(pendingEditRunnable);
                        pendingTapItemId = -1;
                        pendingEditRunnable = null;
                        openItems.remove(item);
                        if (!hideCompleted) {
                            recentCompleted.add(0, new ShoppingItem(item.id, item.name, item.description, item.category, true));
                        }
                        renderItems(context, theme, container, titleView);
                        callback.onCheckOff(item);
                    } else {
                        if (pendingEditRunnable != null) {
                            v.removeCallbacks(pendingEditRunnable);
                        }
                        pendingTapItemId = item.id;
                        pendingEditRunnable = new Runnable() {
                            @Override
                            public void run() {
                                pendingTapItemId = -1;
                                pendingEditRunnable = null;
                                callback.onEdit(item);
                            }
                        };
                        v.postDelayed(pendingEditRunnable, DOUBLE_TAP_WINDOW_MS);
                    }
                }
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = theme.px(8);
            container.addView(row, lp);
        }

        if (showCompleted) {
            TextView dividerLabel = new TextView(context);
            dividerLabel.setText("Kürzlich abgehakt (Tippen zum Wiederherstellen)");
            theme.styleText(dividerLabel, 11f, 600, "onSurfaceVariant");
            dividerLabel.setPadding(theme.px(4), theme.px(8), theme.px(4), theme.px(6));
            container.addView(dividerLabel);

            for (final ShoppingItem item : new ArrayList<>(recentCompleted)) {
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setAlpha(0.65f);
                GradientDrawable rowBg = new GradientDrawable();
                rowBg.setColor(safeColor(theme, "surfaceContainerHighest", Color.DKGRAY));
                rowBg.setCornerRadius(theme.px(theme.radiusRow()));
                row.setBackground(rowBg);
                row.setPadding(theme.px(14), theme.px(10), theme.px(14), theme.px(10));

                TextView nameView = new TextView(context);
                nameView.setText("\u2713  " + item.name);
                nameView.setPaintFlags(nameView.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                theme.styleText(nameView, 15f, 500, "onSurfaceVariant");
                row.addView(nameView);

                TextView subView = new TextView(context);
                subView.setText("Abgehakt \u00B7 Tippen für Undo");
                theme.styleText(subView, 11f, 400, "onSurfaceVariant");
                row.addView(subView);

                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        recentCompleted.remove(item);
                        openItems.add(new ShoppingItem(item.id, item.name, item.description, item.category, false));
                        renderItems(context, theme, container, titleView);
                        callback.onRestore(item);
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
    }

    private static int safeColor(KsTheme theme, String role, int fallback) {
        try {
            return theme.color(role);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
