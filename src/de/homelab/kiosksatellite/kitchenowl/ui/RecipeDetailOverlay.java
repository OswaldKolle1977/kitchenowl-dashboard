// SPDX-License-Identifier: MIT
package de.homelab.kiosksatellite.kitchenowl.ui;

import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.PortionScaler;
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.RecipeDetail;
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlModels.RecipeIngredient;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ReplacementSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * Native Kiosk Satellite recipe detail overlay inspired by the original KitchenOwl layout:
 * 1) Recipe photo banner on top (tap to view fullscreen)
 * 2) Time & tag chips
 * 3) Portion scaler & KitchenOwl-style interactive ingredient tile grid (+ optional ingredients)
 * 4) Cleanly formatted Markdown preparation instructions
 */
public final class RecipeDetailOverlay implements OverlayFactory {

    public interface AddIngredientsCallback {
        void onAddIngredients(List<String[]> nameAndAmountPairs);
    }

    private static final class IngredientTileRef {
        final int index;
        final RecipeIngredient ingredient;
        final LinearLayout container;
        final TextView badgeView;
        final TextView amountView;

        IngredientTileRef(
            int index,
            RecipeIngredient ingredient,
            LinearLayout container,
            TextView badgeView,
            TextView amountView
        ) {
            this.index = index;
            this.ingredient = ingredient;
            this.container = container;
            this.badgeView = badgeView;
            this.amountView = amountView;
        }
    }

    private static final Pattern INLINE_NUMBER_PATTERN = Pattern.compile("([0-9]+(?:[.,][0-9]+)?)");

    private final RecipeDetail recipe;
    private final Bitmap photoBitmap;
    private final boolean enablePortionScaler;
    private final boolean enableAddToShoppingList;
    private final AddIngredientsCallback onAddIngredients;
    private final Runnable onOpenPhoto;
    private final Runnable onClose;

    private int targetPortions;
    private final Set<Integer> completedStepIndices = new HashSet<>();

    public RecipeDetailOverlay(
        RecipeDetail recipe,
        Bitmap photoBitmap,
        boolean enablePortionScaler,
        boolean enableAddToShoppingList,
        AddIngredientsCallback onAddIngredients,
        Runnable onOpenPhoto,
        Runnable onClose
    ) {
        this.recipe = recipe;
        this.photoBitmap = photoBitmap;
        this.enablePortionScaler = enablePortionScaler;
        this.enableAddToShoppingList = enableAddToShoppingList;
        this.onAddIngredients = onAddIngredients;
        this.onOpenPhoto = onOpenPhoto;
        this.onClose = onClose;
        this.targetPortions = Math.max(1, recipe.yields);
    }

    @Override
    public View create(final Context context, final KsTheme theme) {
        LinearLayout shell = new LinearLayout(context);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackground(theme.card());
        int pad = theme.px(theme.inset());
        shell.setPadding(pad, pad, pad, pad);

        // Clean top header bar: Title + Close
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleView = new TextView(context);
        titleView.setText(recipe.name);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        theme.styleText(titleView, 22f, 700, "onSurface");
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.rightMargin = theme.px(12);
        header.addView(titleView, titleLp);

        TextView closeBtn = new TextView(context);
        closeBtn.setText("Schließen");
        theme.stylePill(closeBtn, false);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClose.run(); }
        });
        header.addView(closeBtn);
        shell.addView(header);

        // Main vertical scroll area: Photo -> Meta -> Ingredients -> Instructions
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
        scrollLp.topMargin = theme.px(12);
        shell.addView(scroll, scrollLp);

        // 1. Hero Photo on Top (clickable for fullscreen!)
        if (photoBitmap != null) {
            FrameLayout photoFrame = new FrameLayout(context);
            GradientDrawable photoBg = new GradientDrawable();
            photoBg.setColor(safeColor(theme, "surfaceContainerHighest", Color.DKGRAY));
            photoBg.setCornerRadius(theme.px(16));
            photoFrame.setBackground(photoBg);
            photoFrame.setClipToOutline(true);

            ImageView heroImage = new ImageView(context);
            heroImage.setImageBitmap(photoBitmap);
            heroImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photoFrame.addView(heroImage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ));

            // Fullscreen hint badge
            TextView zoomBadge = new TextView(context);
            zoomBadge.setText("\u2922 Vollbild");
            zoomBadge.setTextColor(Color.WHITE);
            zoomBadge.setTextSize(12f);
            zoomBadge.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setColor(Color.argb(185, 15, 23, 42));
            badgeBg.setCornerRadius(theme.px(99));
            zoomBadge.setBackground(badgeBg);
            zoomBadge.setPadding(theme.px(12), theme.px(6), theme.px(12), theme.px(6));
            FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END
            );
            badgeLp.rightMargin = theme.px(12);
            badgeLp.bottomMargin = theme.px(12);
            photoFrame.addView(zoomBadge, badgeLp);

            if (onOpenPhoto != null) {
                photoFrame.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { onOpenPhoto.run(); }
                });
            }

            LinearLayout.LayoutParams photoLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                theme.px(230)
            );
            photoLp.bottomMargin = theme.px(14);
            content.addView(photoFrame, photoLp);
        }

        // 2. KitchenOwl Meta Chips (Time + Tags)
        boolean hasTime = recipe.totalMinutes() > 0;
        boolean hasTags = !recipe.tags.isEmpty();
        if (hasTime || hasTags) {
            HorizontalScrollView chipsScroll = new HorizontalScrollView(context);
            chipsScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout chipsRow = new LinearLayout(context);
            chipsRow.setOrientation(LinearLayout.HORIZONTAL);
            chipsRow.setGravity(Gravity.CENTER_VERTICAL);

            if (hasTime) {
                chipsRow.addView(createChip(context, theme, "\u23F1 " + recipe.totalMinutes() + " Min.", true));
            }
            for (String tag : recipe.tags) {
                chipsRow.addView(createChip(context, theme, tag, false));
            }
            chipsScroll.addView(chipsRow);
            LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            chipsLp.bottomMargin = theme.px(6);
            content.addView(chipsScroll, chipsLp);
        }

        if (recipe.prepMinutes > 0 || recipe.cookMinutes > 0) {
            StringBuilder timeDetails = new StringBuilder();
            if (recipe.prepMinutes > 0) {
                timeDetails.append("Vorbereitung: ").append(recipe.prepMinutes).append(" Min.");
            }
            if (recipe.cookMinutes > 0) {
                if (timeDetails.length() > 0) timeDetails.append("  \u00B7  ");
                timeDetails.append("Kochen: ").append(recipe.cookMinutes).append(" Min.");
            }
            TextView detailTimes = new TextView(context);
            detailTimes.setText(timeDetails.toString());
            theme.styleText(detailTimes, 12f, 400, "onSurfaceVariant");
            LinearLayout.LayoutParams dtLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            dtLp.bottomMargin = theme.px(10);
            content.addView(detailTimes, dtLp);
        }

        // 3. Ingredients & Portion Scaler (KitchenOwl Tile Grid)
        final boolean[] selectedFlags = new boolean[recipe.ingredients.size()];
        for (int i = 0; i < recipe.ingredients.size(); i++) {
            selectedFlags[i] = !recipe.ingredients.get(i).optional;
        }
        final List<IngredientTileRef> tileRefs = new ArrayList<>();

        addDivider(context, theme, content, 6, 12);

        LinearLayout ingHeaderRow = new LinearLayout(context);
        ingHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        ingHeaderRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView ingHeading = new TextView(context);
        ingHeading.setText("Zutaten");
        theme.styleText(ingHeading, 18f, 700, "onSurface");
        ingHeaderRow.addView(ingHeading, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Container for Markdown instructions so @ingredient pills re-scale live when portions change
        final LinearLayout descriptionContainer = new LinearLayout(context);
        descriptionContainer.setOrientation(LinearLayout.VERTICAL);

        final TextView portionLabel = new TextView(context);
        if (enablePortionScaler) {
            LinearLayout scalerBox = new LinearLayout(context);
            scalerBox.setOrientation(LinearLayout.HORIZONTAL);
            scalerBox.setGravity(Gravity.CENTER_VERTICAL);

            TextView minusBtn = new TextView(context);
            minusBtn.setText("\u2212");
            theme.stylePill(minusBtn, false);

            portionLabel.setText(targetPortions + " Port.");
            theme.styleText(portionLabel, 14f, 700, "onSurface");
            portionLabel.setPadding(theme.px(10), 0, theme.px(10), 0);

            TextView plusBtn = new TextView(context);
            plusBtn.setText("+");
            theme.stylePill(plusBtn, false);

            minusBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (targetPortions > 1) {
                        targetPortions--;
                        portionLabel.setText(targetPortions + " Port.");
                        refreshTileAmounts(tileRefs);
                        renderMarkdownDescription(context, theme, descriptionContainer, recipe.description);
                    }
                }
            });
            plusBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (targetPortions < 16) {
                        targetPortions++;
                        portionLabel.setText(targetPortions + " Port.");
                        refreshTileAmounts(tileRefs);
                        renderMarkdownDescription(context, theme, descriptionContainer, recipe.description);
                    }
                }
            });

            scalerBox.addView(minusBtn);
            scalerBox.addView(portionLabel);
            scalerBox.addView(plusBtn);
            ingHeaderRow.addView(scalerBox);
        }
        content.addView(ingHeaderRow);

        final TextView addBtn = new TextView(context);
        final TextView selectionInfo = new TextView(context);

        if (enableAddToShoppingList && !recipe.ingredients.isEmpty()) {
            LinearLayout selRow = new LinearLayout(context);
            selRow.setOrientation(LinearLayout.HORIZONTAL);
            selRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams selLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            selLp.topMargin = theme.px(6);
            selLp.bottomMargin = theme.px(10);

            theme.styleText(selectionInfo, 12f, 400, "onSurfaceVariant");
            selRow.addView(selectionInfo, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView allLink = new TextView(context);
            allLink.setText("Alle");
            theme.styleText(allLink, 12f, 600, "primary");
            allLink.setPadding(theme.px(8), theme.px(4), theme.px(8), theme.px(4));
            allLink.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int i = 0; i < selectedFlags.length; i++) selectedFlags[i] = true;
                    refreshAllTileStyles(theme, tileRefs, selectedFlags, selectionInfo, addBtn);
                }
            });
            selRow.addView(allLink);

            TextView noneLink = new TextView(context);
            noneLink.setText("Keine");
            theme.styleText(noneLink, 12f, 600, "onSurfaceVariant");
            noneLink.setPadding(theme.px(8), theme.px(4), theme.px(4), theme.px(4));
            noneLink.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int i = 0; i < selectedFlags.length; i++) selectedFlags[i] = false;
                    refreshAllTileStyles(theme, tileRefs, selectedFlags, selectionInfo, addBtn);
                }
            });
            selRow.addView(noneLink);
            content.addView(selRow, selLp);
        } else {
            View spacer = new View(context);
            content.addView(spacer, new LinearLayout.LayoutParams(1, theme.px(10)));
        }

        // Partition into required vs optional ingredients (like original KitchenOwl)
        List<Integer> requiredIndices = new ArrayList<>();
        List<Integer> optionalIndices = new ArrayList<>();
        for (int i = 0; i < recipe.ingredients.size(); i++) {
            if (recipe.ingredients.get(i).optional) {
                optionalIndices.add(Integer.valueOf(i));
            } else {
                requiredIndices.add(Integer.valueOf(i));
            }
        }

        if (recipe.ingredients.isEmpty()) {
            TextView noIng = new TextView(context);
            noIng.setText("Keine Zutaten hinterlegt.");
            theme.styleText(noIng, 14f, 400, "onSurfaceVariant");
            content.addView(noIng);
        } else {
            if (!requiredIndices.isEmpty()) {
                addIngredientTileGrid(context, theme, content, requiredIndices, tileRefs, selectedFlags, selectionInfo, addBtn);
            }
            if (!optionalIndices.isEmpty()) {
                TextView optHeading = new TextView(context);
                optHeading.setText("Optionale Zutaten");
                theme.styleText(optHeading, 15f, 600, "onSurfaceVariant");
                LinearLayout.LayoutParams optLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                );
                optLp.topMargin = theme.px(12);
                optLp.bottomMargin = theme.px(8);
                content.addView(optHeading, optLp);
                addIngredientTileGrid(context, theme, content, optionalIndices, tileRefs, selectedFlags, selectionInfo, addBtn);
            }
        }

        // Transfer ingredients CTA
        if (enableAddToShoppingList && !recipe.ingredients.isEmpty()) {
            theme.stylePill(addBtn, true);
            addBtn.setGravity(Gravity.CENTER);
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
            refreshAllTileStyles(theme, tileRefs, selectedFlags, selectionInfo, addBtn);
        }

        // 4. Clean Markdown Preparation Instructions
        addDivider(context, theme, content, 18, 14);

        TextView stepsHeading = new TextView(context);
        stepsHeading.setText("Zubereitung");
        theme.styleText(stepsHeading, 18f, 700, "onSurface");
        LinearLayout.LayoutParams stepsLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        stepsLp.bottomMargin = theme.px(10);
        content.addView(stepsHeading, stepsLp);

        content.addView(descriptionContainer, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ));
        renderMarkdownDescription(context, theme, descriptionContainer, recipe.description);

        return shell;
    }

    private void addIngredientTileGrid(
        Context context,
        final KsTheme theme,
        LinearLayout parent,
        List<Integer> indices,
        final List<IngredientTileRef> tileRefs,
        final boolean[] selectedFlags,
        final TextView selectionInfo,
        final TextView addBtn
    ) {
        final int columns = 3;
        int total = indices.size();
        for (int rowStart = 0; rowStart < total; rowStart += columns) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            rowLp.bottomMargin = theme.px(8);

            for (int col = 0; col < columns; col++) {
                int pos = rowStart + col;
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    1f
                );
                if (col < columns - 1) {
                    cellLp.rightMargin = theme.px(8);
                }
                if (pos < total) {
                    final int ingIdx = indices.get(pos).intValue();
                    RecipeIngredient ing = recipe.ingredients.get(ingIdx);
                    IngredientTileRef ref = buildIngredientTile(context, theme, ingIdx, ing, selectedFlags[ingIdx]);
                    tileRefs.add(ref);
                    if (enableAddToShoppingList) {
                        ref.container.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                selectedFlags[ingIdx] = !selectedFlags[ingIdx];
                                refreshAllTileStyles(theme, tileRefs, selectedFlags, selectionInfo, addBtn);
                            }
                        });
                    }
                    row.addView(ref.container, cellLp);
                } else {
                    View spacer = new View(context);
                    row.addView(spacer, cellLp);
                }
            }
            parent.addView(row, rowLp);
        }
    }

    private IngredientTileRef buildIngredientTile(
        Context context,
        KsTheme theme,
        int index,
        RecipeIngredient ing,
        boolean selected
    ) {
        LinearLayout tile = new LinearLayout(context);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(theme.px(12), theme.px(10), theme.px(12), theme.px(10));
        tile.setMinimumHeight(theme.px(66));

        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.TOP);

        TextView nameView = new TextView(context);
        nameView.setText(ing.name);
        nameView.setMaxLines(2);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        theme.styleText(nameView, 14f, 600, "onSurface");
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.rightMargin = theme.px(6);
        topRow.addView(nameView, nameLp);

        TextView badgeView = new TextView(context);
        badgeView.setTextSize(13f);
        badgeView.setTypeface(Typeface.DEFAULT_BOLD);
        if (!enableAddToShoppingList) {
            badgeView.setVisibility(View.GONE);
        }
        topRow.addView(badgeView);
        tile.addView(topRow);

        TextView amountView = new TextView(context);
        String amt = ing.formattedForPortions(recipe.yields, targetPortions);
        amountView.setText(amt != null && !amt.isEmpty() ? amt : "nach Bedarf");
        amountView.setMaxLines(1);
        amountView.setEllipsize(TextUtils.TruncateAt.END);
        theme.styleText(amountView, 12f, 500, "onSurfaceVariant");
        LinearLayout.LayoutParams amtLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        amtLp.topMargin = theme.px(4);
        tile.addView(amountView, amtLp);

        IngredientTileRef ref = new IngredientTileRef(index, ing, tile, badgeView, amountView);
        applyTileStyle(theme, ref, selected);
        return ref;
    }

    private void applyTileStyle(KsTheme theme, IngredientTileRef ref, boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(theme.px(theme.radiusRow()));
        int surfaceColor = safeColor(theme, "surfaceContainerHighest", Color.DKGRAY);
        int primaryColor = safeColor(theme, "primary", Color.rgb(16, 185, 129));
        int outlineColor = safeColor(theme, "outlineVariant", Color.GRAY);

        if (enableAddToShoppingList && selected) {
            bg.setColor(surfaceColor);
            bg.setStroke(Math.max(2, theme.px(2)), primaryColor);
            ref.container.setAlpha(1.0f);
            ref.badgeView.setText("\u2713");
            ref.badgeView.setTextColor(primaryColor);
        } else if (enableAddToShoppingList) {
            bg.setColor(surfaceColor);
            bg.setStroke(Math.max(1, theme.px(1)), outlineColor);
            ref.container.setAlpha(0.62f);
            ref.badgeView.setText("\u25CB");
            ref.badgeView.setTextColor(safeColor(theme, "onSurfaceVariant", Color.GRAY));
        } else {
            bg.setColor(surfaceColor);
            bg.setStroke(Math.max(1, theme.px(1)), outlineColor);
            ref.container.setAlpha(1.0f);
        }
        ref.container.setBackground(bg);
    }

    private void refreshTileAmounts(List<IngredientTileRef> refs) {
        for (IngredientTileRef ref : refs) {
            String amt = ref.ingredient.formattedForPortions(recipe.yields, targetPortions);
            ref.amountView.setText(amt != null && !amt.isEmpty() ? amt : "nach Bedarf");
        }
    }

    private void refreshAllTileStyles(
        KsTheme theme,
        List<IngredientTileRef> refs,
        boolean[] selectedFlags,
        TextView selectionInfo,
        TextView addBtn
    ) {
        int count = 0;
        for (boolean f : selectedFlags) {
            if (f) count++;
        }
        for (IngredientTileRef ref : refs) {
            applyTileStyle(theme, ref, selectedFlags[ref.index]);
        }
        selectionInfo.setText(count + " von " + selectedFlags.length + " Zutaten ausgewählt");
        if (count == 0) {
            addBtn.setText("Zutaten antippen zum Auswählen");
            addBtn.setAlpha(0.55f);
        } else if (count == 1) {
            addBtn.setText("1 Zutat auf Einkaufsliste setzen");
            addBtn.setAlpha(1.0f);
        } else {
            addBtn.setText(count + " Zutaten auf Einkaufsliste setzen");
            addBtn.setAlpha(1.0f);
        }
    }

    private void renderMarkdownDescription(
        Context context,
        KsTheme theme,
        LinearLayout container,
        String rawMarkdown
    ) {
        container.removeAllViews();
        if (rawMarkdown == null || rawMarkdown.trim().isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText("Keine Zubereitung hinterlegt.");
            theme.styleText(empty, 14f, 400, "onSurfaceVariant");
            container.addView(empty);
            return;
        }

        String[] lines = rawMarkdown.split("\\r?\\n");
        StringBuilder paragraphBuf = new StringBuilder();
        int autoStepNum = 0;

        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (trimmed.isEmpty()) {
                flushParagraph(context, theme, container, paragraphBuf);
                continue;
            }

            // Horizontal rule
            if (trimmed.matches("^[-*_]{3,}$")) {
                flushParagraph(context, theme, container, paragraphBuf);
                addDivider(context, theme, container, 8, 8);
                continue;
            }

            // Blockquote (> quote)
            if (trimmed.startsWith(">")) {
                flushParagraph(context, theme, container, paragraphBuf);
                String quoteText = trimmed.substring(1).trim();
                if (!quoteText.isEmpty()) {
                    addBlockquoteRow(context, theme, container, quoteText);
                }
                continue;
            }

            // Markdown Heading (#, ##, ###)
            if (trimmed.startsWith("#")) {
                flushParagraph(context, theme, container, paragraphBuf);
                int hashes = 0;
                while (hashes < trimmed.length() && trimmed.charAt(hashes) == '#') hashes++;
                String headingText = trimmed.substring(hashes).trim();
                if (!headingText.isEmpty()) {
                    TextView hView = new TextView(context);
                    hView.setText(parseInlineMarkdown(theme, headingText, false));
                    float size = hashes <= 1 ? 17f : (hashes == 2 ? 16f : 15f);
                    theme.styleText(hView, size, 700, "onSurface");
                    LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    );
                    hLp.topMargin = theme.px(12);
                    hLp.bottomMargin = theme.px(6);
                    container.addView(hView, hLp);
                }
                continue;
            }

            // Checklist item (- [ ] task / - [x] task)
            if (trimmed.startsWith("- [ ] ") || trimmed.startsWith("- [x] ") || trimmed.startsWith("- [X] ")) {
                flushParagraph(context, theme, container, paragraphBuf);
                boolean checked = trimmed.charAt(3) == 'x' || trimmed.charAt(3) == 'X';
                String taskText = trimmed.substring(6).trim();
                addChecklistRow(context, theme, container, taskText, checked);
                continue;
            }

            // Bullet list item (- text, * text, + text)
            if (trimmed.matches("^[-*+]\\s+.+$")) {
                flushParagraph(context, theme, container, paragraphBuf);
                String itemText = trimmed.substring(1).trim();
                addBulletRow(context, theme, container, itemText);
                continue;
            }

            // Numbered step (1. text, 2) text)
            if (trimmed.matches("^\\d+[.)]\\s+.+$")) {
                flushParagraph(context, theme, container, paragraphBuf);
                int splitIdx = 0;
                while (splitIdx < trimmed.length() && !Character.isWhitespace(trimmed.charAt(splitIdx))) {
                    splitIdx++;
                }
                String numStr = trimmed.substring(0, splitIdx).replace(".", "").replace(")", "").trim();
                String stepText = splitIdx < trimmed.length() ? trimmed.substring(splitIdx).trim() : "";
                autoStepNum++;
                addNumberedStepCard(
                    context,
                    theme,
                    container,
                    autoStepNum,
                    numStr.isEmpty() ? Integer.toString(autoStepNum) : numStr,
                    stepText
                );
                continue;
            }

            // Regular prose line: merge consecutive lines into clean paragraph
            if (paragraphBuf.length() > 0) {
                paragraphBuf.append(' ');
            }
            paragraphBuf.append(trimmed);
        }
        flushParagraph(context, theme, container, paragraphBuf);
    }

    private void flushParagraph(Context context, KsTheme theme, LinearLayout container, StringBuilder buf) {
        if (buf.length() == 0) return;
        String text = buf.toString().trim();
        buf.setLength(0);
        if (text.isEmpty()) return;

        TextView pView = new TextView(context);
        pView.setText(parseInlineMarkdown(theme, text, true));
        theme.styleText(pView, 15f, 400, "onSurface");
        pView.setLineSpacing(theme.px(7), 1.0f);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        pLp.bottomMargin = theme.px(10);
        container.addView(pView, pLp);
    }

    private void addBlockquoteRow(Context context, KsTheme theme, LinearLayout container, String text) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(safeColor(theme, "surfaceContainerHighest", Color.DKGRAY));
        bg.setCornerRadius(theme.px(theme.radiusRow()));
        box.setBackground(bg);
        box.setPadding(theme.px(12), theme.px(10), theme.px(14), theme.px(10));

        View accentBar = new View(context);
        accentBar.setBackgroundColor(safeColor(theme, "primary", Color.rgb(16, 185, 129)));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(theme.px(3), LinearLayout.LayoutParams.MATCH_PARENT);
        barLp.rightMargin = theme.px(10);
        box.addView(accentBar, barLp);

        TextView body = new TextView(context);
        body.setText(parseInlineMarkdown(theme, text, true));
        theme.styleText(body, 14f, 400, "onSurfaceVariant");
        body.setLineSpacing(theme.px(6), 1.0f);
        box.addView(body, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = theme.px(10);
        container.addView(box, lp);
    }

    private void addChecklistRow(Context context, KsTheme theme, LinearLayout container, String text, boolean initialChecked) {
        final LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);

        final TextView boxIcon = new TextView(context);
        boxIcon.setText(initialChecked ? "\u2611" : "\u2610");
        theme.styleText(boxIcon, 16f, 600, "primary");
        boxIcon.setPadding(theme.px(2), 0, theme.px(10), 0);
        row.addView(boxIcon);

        TextView body = new TextView(context);
        body.setText(parseInlineMarkdown(theme, text, true));
        theme.styleText(body, 15f, 400, "onSurface");
        body.setLineSpacing(theme.px(6), 1.0f);
        row.addView(body, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final boolean[] checked = new boolean[] { initialChecked };
        row.setAlpha(initialChecked ? 0.55f : 1.0f);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checked[0] = !checked[0];
                boxIcon.setText(checked[0] ? "\u2611" : "\u2610");
                row.setAlpha(checked[0] ? 0.55f : 1.0f);
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = theme.px(8);
        container.addView(row, lp);
    }

    private void addBulletRow(Context context, KsTheme theme, LinearLayout container, String text) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);

        TextView dot = new TextView(context);
        dot.setText("\u2022");
        theme.styleText(dot, 16f, 700, "primary");
        dot.setPadding(theme.px(4), 0, theme.px(10), 0);
        row.addView(dot);

        TextView body = new TextView(context);
        body.setText(parseInlineMarkdown(theme, text, true));
        theme.styleText(body, 15f, 400, "onSurface");
        body.setLineSpacing(theme.px(6), 1.0f);
        row.addView(body, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = theme.px(8);
        container.addView(row, lp);
    }

    private void addNumberedStepCard(
        Context context,
        final KsTheme theme,
        LinearLayout container,
        final int stepKey,
        String stepNum,
        String text
    ) {
        final LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.TOP);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(safeColor(theme, "surfaceContainerHighest", Color.DKGRAY));
        bg.setCornerRadius(theme.px(theme.radiusRow()));
        card.setBackground(bg);
        card.setPadding(theme.px(12), theme.px(10), theme.px(14), theme.px(10));

        final boolean isDone = completedStepIndices.contains(Integer.valueOf(stepKey));
        card.setAlpha(isDone ? 0.52f : 1.0f);

        final TextView numBadge = new TextView(context);
        numBadge.setText(isDone ? "\u2713" : stepNum);
        numBadge.setGravity(Gravity.CENTER);
        numBadge.setTextSize(12f);
        numBadge.setTypeface(Typeface.DEFAULT_BOLD);
        numBadge.setTextColor(safeColor(theme, "onPrimary", Color.WHITE));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(safeColor(theme, "primary", Color.rgb(16, 185, 129)));
        badgeBg.setCornerRadius(theme.px(99));
        numBadge.setBackground(badgeBg);
        LinearLayout.LayoutParams numLp = new LinearLayout.LayoutParams(theme.px(26), theme.px(26));
        numLp.rightMargin = theme.px(12);
        numLp.topMargin = theme.px(1);
        card.addView(numBadge, numLp);

        TextView body = new TextView(context);
        body.setText(parseInlineMarkdown(theme, text, true));
        theme.styleText(body, 15f, 400, "onSurface");
        body.setLineSpacing(theme.px(6), 1.0f);
        card.addView(body, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final String originalNum = stepNum;
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Integer key = Integer.valueOf(stepKey);
                if (completedStepIndices.contains(key)) {
                    completedStepIndices.remove(key);
                    card.setAlpha(1.0f);
                    numBadge.setText(originalNum);
                } else {
                    completedStepIndices.add(key);
                    card.setAlpha(0.52f);
                    numBadge.setText("\u2713");
                }
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = theme.px(8);
        container.addView(card, lp);
    }

    private CharSequence parseInlineMarkdown(KsTheme theme, String text, boolean allowIngredientPills) {
        if (text == null || text.isEmpty()) return "";
        // Strip markdown links [label](url) -> label
        String cleaned = text.replaceAll("\\[([^\\]]+)\\]\\([^)]+\\)", "$1");
        cleaned = cleaned.replace(String.valueOf((char) 96), "");

        int primaryColor = safeColor(theme, "primary", Color.rgb(16, 185, 129));
        int onSurfaceColor = safeColor(theme, "onSurface", Color.WHITE);
        int pillBg = Color.argb(46, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor));
        int pillStroke = Color.argb(145, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor));

        SpannableStringBuilder sb = new SpannableStringBuilder();
        int i = 0;
        int len = cleaned.length();
        while (i < len) {
            // KitchenOwl @ingredient_name or @ingredient_name{override} pill
            if (allowIngredientPills && cleaned.charAt(i) == '@') {
                int tokenEnd = i + 1;
                while (tokenEnd < len && !isMentionDelimiter(cleaned.charAt(tokenEnd))) {
                    tokenEnd++;
                }
                if (tokenEnd > i + 1) {
                    String rawToken = cleaned.substring(i + 1, tokenEnd);
                    String overrideDesc = null;
                    int nextPos = tokenEnd;
                    if (tokenEnd < len && cleaned.charAt(tokenEnd) == '{') {
                        int closeBrace = cleaned.indexOf('}', tokenEnd + 1);
                        if (closeBrace > tokenEnd) {
                            overrideDesc = cleaned.substring(tokenEnd + 1, closeBrace);
                            nextPos = closeBrace + 1;
                        }
                    }
                    RecipeIngredient matched = findIngredientByMention(rawToken);
                    if (matched != null) {
                        String desc;
                        if (overrideDesc != null) {
                            String trimmedOverride = overrideDesc.trim();
                            desc = trimmedOverride.isEmpty()
                                ? ""
                                : scaleInlineAmountText(trimmedOverride, recipe.yields, targetPortions);
                        } else {
                            desc = matched.formattedForPortions(recipe.yields, targetPortions);
                        }
                        String chipLabel = matched.name;
                        if (desc != null && !desc.trim().isEmpty()) {
                            chipLabel = matched.name + " (" + limitChipDescription(desc.trim()) + ")";
                        }
                        int startSpan = sb.length();
                        sb.append(chipLabel);
                        sb.setSpan(
                            new IngredientChipSpan(
                                pillBg,
                                pillStroke,
                                onSurfaceColor,
                                theme.px(7),
                                theme.px(2),
                                theme.px(2),
                                theme.px(7)
                            ),
                            startSpan,
                            sb.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        );
                        i = nextPos;
                        continue;
                    }
                }
            }

            if (i + 1 < len && cleaned.charAt(i) == '*' && cleaned.charAt(i + 1) == '*') {
                int end = cleaned.indexOf("**", i + 2);
                if (end > i + 2) {
                    int startSpan = sb.length();
                    sb.append(parseInlineMarkdown(theme, cleaned.substring(i + 2, end), allowIngredientPills));
                    sb.setSpan(new StyleSpan(Typeface.BOLD), startSpan, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 2;
                    continue;
                }
            }
            if (i + 1 < len && cleaned.charAt(i) == '_' && cleaned.charAt(i + 1) == '_') {
                int end = cleaned.indexOf("__", i + 2);
                if (end > i + 2) {
                    int startSpan = sb.length();
                    sb.append(parseInlineMarkdown(theme, cleaned.substring(i + 2, end), allowIngredientPills));
                    sb.setSpan(new StyleSpan(Typeface.BOLD), startSpan, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 2;
                    continue;
                }
            }
            if (cleaned.charAt(i) == '*') {
                int end = cleaned.indexOf('*', i + 1);
                if (end > i + 1) {
                    int startSpan = sb.length();
                    sb.append(parseInlineMarkdown(theme, cleaned.substring(i + 1, end), allowIngredientPills));
                    sb.setSpan(new StyleSpan(Typeface.ITALIC), startSpan, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 1;
                    continue;
                }
            }
            if (cleaned.charAt(i) == '_' && (i == 0 || Character.isWhitespace(cleaned.charAt(i - 1)))) {
                int end = cleaned.indexOf('_', i + 1);
                if (end > i + 1) {
                    int startSpan = sb.length();
                    sb.append(parseInlineMarkdown(theme, cleaned.substring(i + 1, end), allowIngredientPills));
                    sb.setSpan(new StyleSpan(Typeface.ITALIC), startSpan, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 1;
                    continue;
                }
            }
            sb.append(cleaned.charAt(i));
            i++;
        }
        return sb;
    }

    private RecipeIngredient findIngredientByMention(String rawToken) {
        if (rawToken == null || rawToken.isEmpty() || recipe.ingredients.isEmpty()) return null;
        String lookup = normalizeIngredientKey(rawToken.replace('_', ' '));
        if (lookup.isEmpty()) return null;
        for (RecipeIngredient ing : recipe.ingredients) {
            if (normalizeIngredientKey(ing.name).equals(lookup)) {
                return ing;
            }
        }
        return null;
    }

    private static boolean isMentionDelimiter(char c) {
        if (Character.isWhitespace(c)) return true;
        switch (c) {
            case '.': case '(': case ')': case (char) 92: case '/': case '?': case '*':
            case '+': case ',': case '!': case '%': case '$': case '#': case '@':
            case '^': case ';': case ':': case (char) 34: case '=': case '~': case '{': case '}':
                return true;
            default:
                return false;
        }
    }

    private static String normalizeIngredientKey(String raw) {
        if (raw == null) return "";
        String lower = raw.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c == '\n' || c == '\r') continue;
            if (!Character.isWhitespace(c) && isMentionDelimiter(c)) continue;
            sb.append(c);
        }
        return sb.toString().trim();
    }

    private static String scaleInlineAmountText(String raw, int baseYields, int targetYields) {
        if (raw == null || raw.isEmpty() || baseYields <= 0 || targetYields <= 0 || baseYields == targetYields) {
            return raw != null ? raw : "";
        }
        Matcher m = INLINE_NUMBER_PATTERN.matcher(raw);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String numStr = m.group(1);
            String replacement = numStr;
            try {
                double val = Double.parseDouble(numStr.replace(',', '.'));
                replacement = PortionScaler.format(val, baseYields, targetYields);
            } catch (NumberFormatException ignored) {
                // Keep original token
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String limitChipDescription(String s) {
        if (s == null) return "";
        return s.length() > 18 ? (s.substring(0, 18) + "\u2026") : s;
    }

    /**
     * Inline KitchenOwl-style rounded pill span for @ingredient mentions inside recipe steps.
     */
    private static final class IngredientChipSpan extends ReplacementSpan {
        private final int bgColor;
        private final int strokeColor;
        private final int textColor;
        private final int padH;
        private final int padV;
        private final int marginH;
        private final int cornerRadius;

        IngredientChipSpan(
            int bgColor,
            int strokeColor,
            int textColor,
            int padH,
            int padV,
            int marginH,
            int cornerRadius
        ) {
            this.bgColor = bgColor;
            this.strokeColor = strokeColor;
            this.textColor = textColor;
            this.padH = padH;
            this.padV = padV;
            this.marginH = marginH;
            this.cornerRadius = cornerRadius;
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            boolean prevBold = paint.isFakeBoldText();
            paint.setFakeBoldText(true);
            float textWidth = paint.measureText(text, start, end);
            paint.setFakeBoldText(prevBold);
            return Math.round(textWidth + (padH * 2) + (marginH * 2));
        }

        @Override
        public void draw(
            Canvas canvas,
            CharSequence text,
            int start,
            int end,
            float x,
            int top,
            int y,
            int bottom,
            Paint paint
        ) {
            int origColor = paint.getColor();
            Paint.Style origStyle = paint.getStyle();
            float origStroke = paint.getStrokeWidth();
            boolean origBold = paint.isFakeBoldText();

            paint.setFakeBoldText(true);
            float textWidth = paint.measureText(text, start, end);
            Paint.FontMetricsInt fm = paint.getFontMetricsInt();

            float rectLeft = x + marginH;
            float rectRight = rectLeft + textWidth + (padH * 2);
            float rectTop = Math.max(top, y + fm.ascent - padV);
            float rectBottom = Math.min(bottom, y + fm.descent + padV);
            RectF rect = new RectF(rectLeft, rectTop, rectRight, rectBottom);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(bgColor);
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, padV * 0.5f));
            paint.setColor(strokeColor);
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(textColor);
            canvas.drawText(text, start, end, rectLeft + padH, y, paint);

            paint.setColor(origColor);
            paint.setStyle(origStyle);
            paint.setStrokeWidth(origStroke);
            paint.setFakeBoldText(origBold);
        }
    }

    private static TextView createChip(Context context, KsTheme theme, String label, boolean accent) {
        TextView chip = new TextView(context);
        chip.setText(label);
        chip.setTextSize(12f);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(theme.px(99));
        if (accent) {
            bg.setColor(safeColor(theme, "primary", Color.rgb(16, 185, 129)));
            chip.setTextColor(safeColor(theme, "onPrimary", Color.WHITE));
        } else {
            bg.setColor(safeColor(theme, "surfaceContainerHighest", Color.DKGRAY));
            chip.setTextColor(safeColor(theme, "onSurface", Color.WHITE));
        }
        chip.setBackground(bg);
        chip.setPadding(theme.px(12), theme.px(6), theme.px(12), theme.px(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.rightMargin = theme.px(6);
        chip.setLayoutParams(lp);
        return chip;
    }

    private static void addDivider(Context context, KsTheme theme, LinearLayout container, int topDp, int bottomDp) {
        View line = new View(context);
        line.setBackgroundColor(safeColor(theme, "outlineVariant", Color.DKGRAY));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            Math.max(1, theme.px(1))
        );
        lp.topMargin = theme.px(topDp);
        lp.bottomMargin = theme.px(bottomDp);
        container.addView(line, lp);
    }

    private static int safeColor(KsTheme theme, String role, int fallback) {
        try {
            return theme.color(role);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
