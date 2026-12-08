package com.facebeauty;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sticker picker in the style of live-streaming apps: a black sheet with the tabs
 * "Cute  Funny  Magic  Make Up  Grid" and a grid of square thumbnails, "none" first. Built in code (no
 * resources); thumbnails are drawn off the main thread from the stickers' own procedural art.
 *
 * <pre>
 * StickerPanelView stickers = new StickerPanelView(context);
 * stickers.setListener(id -&gt; { params.sticker = id; beautyView.setParams(params); });
 * </pre>
 */
public final class StickerPanelView extends LinearLayout {

    /** Reports the chosen sticker. */
    public interface Listener {
        /** @param stickerId a {@link Stickers} id, or null for none */
        void onStickerSelected(String stickerId);
    }

    private static final int SHEET = 0xFF000000;
    private static final int CELL_BG = 0xFF1E1F22;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0x99FFFFFF;
    private static final int COLUMNS = 5;
    private static final int THUMB_DP = 58;

    private static final Stickers.Category[] TABS = {
            Stickers.Category.CUTE, Stickers.Category.FUNNY, Stickers.Category.MAGIC, Stickers.Category.MAKEUP,
            Stickers.Category.GRID};

    private static final ExecutorService THUMBS = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "StickerThumbs");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        return t;
    });

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<TextView> tabs = new ArrayList<>();
    private final List<View> underlines = new ArrayList<>();
    private final LinearLayout grid;
    /** Cell frames and ids of the current tab (index 0 = none). */
    private final List<FrameLayout> boxes = new ArrayList<>();
    private final List<String> boxIds = new ArrayList<>();
    private final List<TextView> labels = new ArrayList<>();
    private final Map<String, Bitmap> thumbs = new HashMap<>();
    private final Map<String, ImageView> images = new HashMap<>();

    private Stickers.Category category = Stickers.Category.CUTE;
    private String selected;
    private Listener listener;

    public StickerPanelView(Context context) {
        this(context, null);
    }

    public StickerPanelView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setBackgroundColor(SHEET);
        setClickable(true); // taps on the sheet never reach the preview below
        setPadding(0, dp(6), 0, dp(12));

        LinearLayout tabRow = new LinearLayout(context);
        tabRow.setOrientation(HORIZONTAL);
        tabRow.setGravity(Gravity.CENTER_VERTICAL);
        tabRow.setPadding(dp(4), 0, dp(4), 0);
        for (Stickers.Category c : TABS) {
            LinearLayout tab = new LinearLayout(context);
            tab.setOrientation(VERTICAL);
            tab.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView t = text(context, 14, TEXT_DIM);
            t.setText(c.label);
            t.setPadding(dp(10), dp(4), dp(10), dp(4));
            tab.addView(t, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            View line = new View(context);
            line.setBackgroundColor(TEXT);
            tab.addView(line, new LayoutParams(dp(20), dp(2)));
            tab.setOnClickListener(v -> selectCategory(c));
            tab.setContentDescription(c.label);
            tabRow.addView(tab);
            tabs.add(t);
            underlines.add(line);
        }
        addView(tabRow, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));

        grid = new LinearLayout(context);
        grid.setOrientation(VERTICAL);
        grid.setPadding(dp(8), dp(8), dp(8), 0);
        addView(grid, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        selectCategory(category);
    }

    // ------------------------------------------------------------ API

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Shows {@code stickerId} (or none) as selected, opening its tab; does not call the listener. */
    public void setSelected(String stickerId) {
        Stickers.Sticker s = Stickers.find(stickerId);
        selected = s != null ? s.id : null;
        if (s != null && s.category != category) selectCategory(s.category);
        else refresh();
    }

    /** The selected sticker id, or null. */
    public String getSelected() {
        return selected;
    }

    /** Opens a tab. */
    public void selectCategory(Stickers.Category c) {
        category = c;
        for (int i = 0; i < TABS.length; i++) {
            boolean on = TABS[i] == c;
            tabs.get(i).setTextColor(on ? TEXT : TEXT_DIM);
            underlines.get(i).setVisibility(on ? VISIBLE : INVISIBLE);
        }
        buildGrid();
    }

    // ------------------------------------------------------------ cells

    private void buildGrid() {
        grid.removeAllViews();
        boxes.clear();
        boxIds.clear();
        labels.clear();
        images.clear();
        Context ctx = getContext();
        List<Stickers.Sticker> items = Stickers.of(category);
        List<String> ids = new ArrayList<>();
        ids.add(null);
        for (Stickers.Sticker s : items) ids.add(s.id);
        LinearLayout row = null;
        for (int i = 0; i < ids.size(); i++) {
            if (i % COLUMNS == 0) {
                row = new LinearLayout(ctx);
                row.setOrientation(HORIZONTAL);
                grid.addView(row, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            String id = ids.get(i);
            Stickers.Sticker s = Stickers.find(id);
            row.addView(cell(ctx, id, s != null ? s.label : "None"),
                    new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        // Keep the last row's cells the same width as the others.
        int rest = (COLUMNS - ids.size() % COLUMNS) % COLUMNS;
        for (int i = 0; i < rest && row != null; i++) row.addView(new View(ctx), new LayoutParams(0, 1, 1f));
        refresh();
        loadThumbs(items);
    }

    private View cell(Context ctx, String id, String label) {
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(0, 0, 0, dp(8));
        FrameLayout box = new FrameLayout(ctx);
        box.setPadding(dp(3), dp(3), dp(3), dp(3));
        int size = dp(THUMB_DP);
        if (id == null) {
            TextView none = text(ctx, 24, 0xFFDDDDDD);
            none.setText("⊘"); // circled slash
            none.setGravity(Gravity.CENTER);
            none.setBackground(rounded(CELL_BG, 0, 0));
            box.addView(none, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            ImageView img = new ImageView(ctx);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            img.setBackground(rounded(CELL_BG, 0, 0));
            img.setClipToOutline(true);
            Bitmap thumb = thumbs.get(id);
            if (thumb != null) img.setImageBitmap(thumb);
            box.addView(img, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            images.put(id, img);
        }
        cell.addView(box, new LayoutParams(size + dp(6), size + dp(6)));
        TextView name = text(ctx, 11, TEXT_DIM);
        name.setText(label);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        cell.addView(name, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cell.setContentDescription(label);
        cell.setOnClickListener(v -> onTapped(id));
        boxes.add(box);
        boxIds.add(id);
        labels.add(name);
        return cell;
    }

    private void onTapped(String id) {
        selected = id;
        refresh();
        if (listener != null) listener.onStickerSelected(id);
    }

    private void refresh() {
        for (int i = 0; i < boxes.size(); i++) {
            String id = boxIds.get(i);
            boolean on = id == null ? selected == null : id.equals(selected);
            boxes.get(i).setBackground(on ? rounded(0, dp(2), LivePanel.ACCENT) : null);
            labels.get(i).setTextColor(on ? TEXT : TEXT_DIM);
        }
    }

    private void loadThumbs(List<Stickers.Sticker> items) {
        final List<Stickers.Sticker> todo = new ArrayList<>();
        for (Stickers.Sticker s : items) if (!thumbs.containsKey(s.id)) todo.add(s);
        if (todo.isEmpty()) return;
        final int px = dp(THUMB_DP);
        THUMBS.execute(() -> {
            for (Stickers.Sticker s : todo) {
                Bitmap b = Stickers.thumbnail(s.id, px);
                main.post(() -> {
                    thumbs.put(s.id, b);
                    ImageView img = images.get(s.id);
                    if (img != null) img.setImageDrawable(new BitmapDrawable(getResources(), b));
                });
            }
        });
    }

    // ------------------------------------------------------------ helpers

    private GradientDrawable rounded(int fill, int strokePx, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(10));
        d.setColor(fill);
        if (strokePx > 0) d.setStroke(strokePx, strokeColor);
        return d;
    }

    private TextView text(Context ctx, int sp, int color) {
        TextView t = new TextView(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
