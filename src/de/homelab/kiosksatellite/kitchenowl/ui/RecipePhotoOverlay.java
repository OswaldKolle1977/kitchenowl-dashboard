// SPDX-License-Identifier: MIT
package de.homelab.kiosksatellite.kitchenowl.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * Fullscreen photo viewer overlay for recipe images (tap anywhere or press Schließen to dismiss).
 */
public final class RecipePhotoOverlay implements OverlayFactory {

    private final String title;
    private final Bitmap bitmap;
    private final Runnable onClose;

    public RecipePhotoOverlay(String title, Bitmap bitmap, Runnable onClose) {
        this.title = title != null ? title : "";
        this.bitmap = bitmap;
        this.onClose = onClose;
    }

    @Override
    public View create(Context context, KsTheme theme) {
        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Color.argb(242, 8, 10, 16));
        root.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClose.run(); }
        });

        ImageView imageView = new ImageView(context);
        imageView.setImageBitmap(bitmap);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int imgPad = theme.px(16);
        imageView.setPadding(imgPad, imgPad, imgPad, imgPad);
        imageView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClose.run(); }
        });
        root.addView(imageView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ));

        TextView closeBtn = new TextView(context);
        closeBtn.setText("Schließen");
        theme.stylePill(closeBtn, false);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClose.run(); }
        });
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END
        );
        closeLp.topMargin = theme.px(24);
        closeLp.rightMargin = theme.px(24);
        root.addView(closeBtn, closeLp);

        if (!title.isEmpty()) {
            TextView caption = new TextView(context);
            caption.setText(title);
            caption.setTextColor(Color.WHITE);
            caption.setTextSize(15f);
            caption.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable capBg = new GradientDrawable();
            capBg.setColor(Color.argb(175, 15, 23, 42));
            capBg.setCornerRadius(theme.px(12));
            caption.setBackground(capBg);
            caption.setPadding(theme.px(14), theme.px(8), theme.px(14), theme.px(8));
            FrameLayout.LayoutParams capLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START
            );
            capLp.leftMargin = theme.px(24);
            capLp.bottomMargin = theme.px(24);
            root.addView(caption, capLp);
        }

        return root;
    }
}
