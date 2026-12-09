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
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.ShoppingItem;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * Native Kiosk Satellite overlay for editing an existing shopping list item (name & quantity/note).
 */
public final class EditItemOverlay implements OverlayFactory {

    public interface SaveCallback {
        void onSave(String newName, String newDescription);
    }

    private final ShoppingItem item;
    private final SaveCallback onSave;
    private final Runnable onCheckOff;
    private final Runnable onClose;

    public EditItemOverlay(
        ShoppingItem item,
        SaveCallback onSave,
        Runnable onCheckOff,
        Runnable onClose
    ) {
        this.item = item;
        this.onSave = onSave;
        this.onCheckOff = onCheckOff;
        this.onClose = onClose;
    }

    @Override
    public View create(Context context, KsTheme theme) {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(theme.card());
        int pad = theme.px(theme.inset());
        root.setPadding(pad, pad, pad, pad);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(context);
        title.setText("Artikel bearbeiten");
        theme.styleText(title, 18f, 700, "onSurface");
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = new TextView(context);
        closeBtn.setText("Abbrechen");
        theme.stylePill(closeBtn, false);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClose.run(); }
        });
        header.addView(closeBtn);
        root.addView(header);

        final EditText nameInput = createInputField(context, theme, "Artikelname");
        nameInput.setText(item.name);
        nameInput.setSelection(nameInput.getText().length());
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        nameLp.topMargin = theme.px(16);
        root.addView(nameInput, nameLp);

        final EditText descInput = createInputField(context, theme, "Menge / Hinweis optional (z. B. 500 g)");
        descInput.setText(item.description != null ? item.description : "");
        descInput.setSelection(descInput.getText().length());
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        descLp.topMargin = theme.px(10);
        root.addView(descInput, descLp);

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        actionsLp.topMargin = theme.px(18);

        TextView checkBtn = new TextView(context);
        checkBtn.setText("Abhaken");
        theme.stylePill(checkBtn, false);
        checkBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onCheckOff.run(); }
        });
        LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        checkLp.rightMargin = theme.px(10);
        actions.addView(checkBtn, checkLp);

        TextView saveBtn = new TextView(context);
        saveBtn.setText("Speichern");
        theme.stylePill(saveBtn, true);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String updatedName = nameInput.getText().toString().trim();
                String updatedDesc = descInput.getText().toString().trim();
                if (!updatedName.isEmpty()) {
                    onSave.onSave(updatedName, updatedDesc);
                }
            }
        });
        actions.addView(saveBtn);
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
        field.setPadding(theme.px(14), theme.px(12), theme.px(14), theme.px(12));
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
