// SPDX-License-Identifier: MIT
package de.homelab.kiosksatellite.kitchenowl.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * Native Kiosk Satellite overlay for quickly adding a shopping list item on the tablet.
 */
public final class QuickAddOverlay implements OverlayFactory {

    public interface SubmitCallback {
        void onSubmit(String itemName, String description);
    }

    private final String listName;
    private final SubmitCallback onSubmit;
    private final Runnable onClose;

    public QuickAddOverlay(String listName, SubmitCallback onSubmit, Runnable onClose) {
        this.listName = listName != null ? listName : "Einkaufsliste";
        this.onSubmit = onSubmit;
        this.onClose = onClose;
    }

    @Override
    public View create(Context context, KsTheme theme) {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(theme.card());
        int pad = theme.px(theme.inset());
        root.setPadding(pad, pad, pad, pad);

        // Header
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(context);
        title.setText("Artikel hinzufügen (" + listName + ")");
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

        // Name field
        final EditText nameInput = createInputField(context, theme, "Artikelname (z. B. Kirschtomaten)");
        LinearLayout.LayoutParams fieldLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        fieldLp.topMargin = theme.px(16);
        root.addView(nameInput, fieldLp);

        // Quantity / description field
        final EditText descInput = createInputField(context, theme, "Menge / Hinweis optional (z. B. 500 g)");
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        descLp.topMargin = theme.px(10);
        root.addView(descInput, descLp);

        // Action row
        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        actionsLp.topMargin = theme.px(18);

        TextView submitBtn = new TextView(context);
        submitBtn.setText("Auf Einkaufsliste setzen");
        theme.stylePill(submitBtn, true);
        submitBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String name = nameInput.getText().toString().trim();
                String desc = descInput.getText().toString().trim();
                if (!name.isEmpty()) {
                    onSubmit.onSubmit(name, desc);
                }
            }
        });
        actions.addView(submitBtn);
        root.addView(actions, actionsLp);

        return root;
    }

    private static EditText createInputField(Context context, KsTheme theme, String hint) {
        EditText field = new EditText(context);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        theme.styleText(field, 15f, 400, "onSurface");
        field.setHintTextColor(safeColor(theme, "onSurfaceVariant", Color.GRAY));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(safeColor(theme, "surfaceContainerHighest", Color.DKGRAY));
        bg.setCornerRadius(theme.px(theme.radiusControl()));
        bg.setStroke(Math.max(1, theme.px(1)), safeColor(theme, "outlineVariant", Color.GRAY));
        field.setBackground(bg);
        int hPad = theme.px(14);
        int vPad = theme.px(12);
        field.setPadding(hPad, vPad, hPad, vPad);
        return field;
    }

    private static int safeColor(KsTheme theme, String role, int fallback) {
        try {
            return theme.color(role);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
