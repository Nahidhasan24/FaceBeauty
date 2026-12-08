package com.facebeauty;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Body of {@link BeautyPanelView.Mode#LIVE}: the five-tab beauty panel of live-streaming apps.
 * Strength slider on top (over the preview), then a black sheet with
 * "Skin  Reshape  Makeup  Filter  Image" (scrolls sideways on narrow phones), Recover, and a row
 * of round effect buttons, painted makeup-look swatches or square filter thumbnails.
 */
final class LivePanel extends LinearLayout {

    interface Host {
        BeautyParams params();

        BeautyParams defaults();

        void changed();
    }

    static final int ACCENT = 0xFFE0457B;
    private static final int SHEET = 0xFF000000;
    private static final int BUTTON = 0xFF37383B;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0x99FFFFFF;
    private static final int THUMB_PX = 72;

    private static final BeautyCatalog.Category[] TABS = {
            BeautyCatalog.Category.LIVE_SKIN, BeautyCatalog.Category.LIVE_RESHAPE,
            BeautyCatalog.Category.LIVE_MAKEUP, BeautyCatalog.Category.FILTER, BeautyCatalog.Category.LIVE_IMAGE};

    private static final ExecutorService THUMBS = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "BeautyThumbs");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        return t;
    });

    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LiveSlider slider;
    private final LinearLayout whitenSwitch;
    private final TextView overall, skinOnly;
    private final List<TextView> tabs = new ArrayList<>();
    private final List<View> underlines = new ArrayList<>();
    private final HorizontalScrollView tabScroll;
    private final HorizontalScrollView scroll;
    private final LinearLayout row;
    private final List<View> cells = new ArrayList<>();
    private final List<View> faces = new ArrayList<>();
    private final List<View> dots = new ArrayList<>();
    private final List<TextView> labels = new ArrayList<>();
    private View tabRecover;

    private BeautyCatalog.Category category = BeautyCatalog.Category.LIVE_SKIN;
    private List<BeautyCatalog.Item> items = new ArrayList<>();
    private final Map<BeautyCatalog.Category, BeautyCatalog.Item> selectedPerTab = new HashMap<>();
    private BeautyCatalog.Item selected;
    /** Strength each filter was last left at, so going back to it restores it. */
    private final Map<String, Float> filterStrength = new HashMap<>();

    private Bitmap preview;
    private final Map<String, Bitmap> thumbs = new HashMap<>();
    private int thumbGeneration;

    LivePanel(Context ctx, Host host) {
        super(ctx);
        this.host = host;
        setOrientation(VERTICAL);

        // Slider, floating over the preview.
        slider = new LiveSlider(ctx);
        slider.setPadding(dp(8), 0, dp(8), 0);
        slider.setListener(this::onSlider);
        addView(slider, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        LinearLayout sheet = new LinearLayout(ctx);
        sheet.setOrientation(VERTICAL);
        sheet.setBackgroundColor(SHEET);
        sheet.setClickable(true);
        sheet.setPadding(0, dp(6), 0, dp(10));
        addView(sheet, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Overall | Skin, for Whiten.
        whitenSwitch = new LinearLayout(ctx);
        whitenSwitch.setOrientation(HORIZONTAL);
        GradientDrawable sw = new GradientDrawable();
        sw.setCornerRadius(dp(13));
        sw.setStroke(dp(1), 0xCCFFFFFF);
        whitenSwitch.setBackground(sw);
        overall = segment(ctx, "Overall");
        skinOnly = segment(ctx, "Skin");
        overall.setOnClickListener(v -> setWhitenOverall(true));
        skinOnly.setOnClickListener(v -> setWhitenOverall(false));
        whitenSwitch.addView(overall, new LayoutParams(dp(56), dp(26)));
        whitenSwitch.addView(skinOnly, new LayoutParams(dp(56), dp(26)));
        LayoutParams swLp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
        swLp.setMargins(dp(12), dp(2), 0, dp(6));
        sheet.addView(whitenSwitch, swLp);

        // Tabs + Recover. Five tabs and Recover just fit 360 dp at normal font size; with a larger
        // font or a narrower phone the tabs scroll (fading at the edge) while Recover stays put.
        LinearLayout tabRow = new LinearLayout(ctx);
        tabRow.setOrientation(HORIZONTAL);
        tabRow.setGravity(Gravity.CENTER_VERTICAL);
        tabRow.setPadding(0, 0, dp(10), 0);
        tabScroll = new HorizontalScrollView(ctx);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setHorizontalFadingEdgeEnabled(true);
        tabScroll.setFadingEdgeLength(dp(16));
        LinearLayout tabStrip = new LinearLayout(ctx);
        tabStrip.setOrientation(HORIZONTAL);
        tabStrip.setGravity(Gravity.CENTER_VERTICAL);
        tabStrip.setPadding(dp(4), 0, 0, 0);
        for (BeautyCatalog.Category c : TABS) {
            LinearLayout tab = new LinearLayout(ctx);
            tab.setOrientation(VERTICAL);
            tab.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView t = text(ctx, 14, TEXT_DIM);
            t.setText(c.label);
            t.setSingleLine(true);
            t.setPadding(dp(6), dp(4), dp(6), dp(4));
            tab.addView(t, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            View line = new View(ctx);
            line.setBackgroundColor(TEXT);
            tab.addView(line, new LayoutParams(dp(20), dp(2)));
            tab.setOnClickListener(v -> selectCategory(c));
            tabStrip.addView(tab);
            tabs.add(t);
            underlines.add(line);
        }
        tabScroll.addView(tabStrip, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tabRow.addView(tabScroll, new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        TextView recover = text(ctx, 13, TEXT);
        recover.setText("Recover");
        recover.setGravity(Gravity.CENTER_VERTICAL);
        recover.setCompoundDrawablePadding(dp(5));
        recover.setCompoundDrawablesRelative(recoverIcon(14), null, null, null);
        recover.setPadding(dp(6), dp(6), dp(2), dp(6));
        recover.setOnClickListener(v -> recoverAll());
        tabRow.addView(recover);
        sheet.addView(tabRow, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));

        // Effect buttons / filter thumbnails.
        scroll = new HorizontalScrollView(ctx);
        scroll.setHorizontalScrollBarEnabled(false);
        row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setPadding(dp(4), dp(8), dp(4), 0);
        scroll.addView(row);
        sheet.addView(scroll, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(92)));

        selectCategory(category);
    }

    // ------------------------------------------------------------ API (via BeautyPanelView)

    /** Re-reads the params (after setParams or a reset). */
    void refresh() {
        if (category == BeautyCatalog.Category.FILTER) selected = currentFilterItem();
        if (category == BeautyCatalog.Category.LIVE_MAKEUP) {
            BeautyCatalog.Item look = currentLookItem();
            if (look != null) selected = look;
        }
        refreshAll();
    }

    /** Opens one of the five tabs (other categories are ignored). */
    void select(BeautyCatalog.Category c) {
        for (BeautyCatalog.Category t : TABS) if (t == c) selectCategory(c);
    }

    void setPreview(Bitmap bmp) {
        preview = bmp;
        thumbs.clear();
        thumbGeneration++;
        if (category == BeautyCatalog.Category.FILTER) {
            showThumbs();
            loadThumbs();
        }
    }

    // ------------------------------------------------------------ tabs and items

    private void selectCategory(BeautyCatalog.Category c) {
        if (selected != null) selectedPerTab.put(category, selected);
        category = c;
        items = BeautyCatalog.items(c);
        if (c == BeautyCatalog.Category.FILTER) {
            selected = currentFilterItem();
        } else {
            // The Makeup tab opens on the look that is on, wherever it was applied from.
            selected = c == BeautyCatalog.Category.LIVE_MAKEUP ? currentLookItem() : null;
            if (selected == null) selected = selectedPerTab.get(c);
            if (selected == null && !items.isEmpty()) selected = items.get(0);
        }
        for (int i = 0; i < TABS.length; i++) {
            boolean on = TABS[i] == c;
            tabs.get(i).setTextColor(on ? TEXT : TEXT_DIM);
            tabs.get(i).setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
            underlines.get(i).setVisibility(on ? VISIBLE : INVISIBLE);
            if (on) scrollTabIntoView((View) tabs.get(i).getParent());
        }
        buildRow();
        refreshAll();
        if (c == BeautyCatalog.Category.FILTER || c == BeautyCatalog.Category.LIVE_MAKEUP) scrollToSelected();
    }

    /** Scrolls the tab strip just enough to show {@code tab} (e.g. "Image" opened from code). */
    private void scrollTabIntoView(View tab) {
        tabScroll.post(() -> {
            int x = tabScroll.getScrollX(), w = tabScroll.getWidth();
            if (w == 0) return; // not laid out yet
            if (tab.getLeft() < x) tabScroll.smoothScrollTo(tab.getLeft(), 0);
            else if (tab.getRight() > x + w) tabScroll.smoothScrollTo(tab.getRight() - w, 0);
        });
    }

    /** Item of the {@link MakeupLook} applied in the params, or null. */
    private BeautyCatalog.Item currentLookItem() {
        MakeupLook look = MakeupLook.of(host.params());
        return look != null ? BeautyCatalog.find(look.id) : null;
    }

    private BeautyCatalog.Item currentFilterItem() {
        BeautyParams p = host.params();
        for (BeautyCatalog.Item i : BeautyCatalog.items(BeautyCatalog.Category.FILTER)) {
            if (i.look != null && i.isSelectedLook(p)) return i;
        }
        return null;
    }

    private void buildRow() {
        row.removeAllViews();
        cells.clear();
        faces.clear();
        dots.clear();
        labels.clear();
        tabRecover = null;
        Context ctx = getContext();
        boolean filters = category == BeautyCatalog.Category.FILTER;
        if (!filters) {
            // First button resets just this tab.
            View cell = cell(ctx, null);
            tabRecover = cell;
            cell.setOnClickListener(v -> recoverTab());
            row.addView(cell, new LayoutParams(dp(66), ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        for (BeautyCatalog.Item item : items) {
            View cell = filters ? filterCell(ctx, item) : cell(ctx, item);
            cell.setOnClickListener(v -> onTapped(item));
            row.addView(cell, new LayoutParams(dp(66), ViewGroup.LayoutParams.WRAP_CONTENT));
            cells.add(cell);
        }
        if (filters) {
            showThumbs();
            loadThumbs();
        }
    }

    /** Filter thumbnails (a colour swatch until the real one is rendered). */
    private void showThumbs() {
        if (category != BeautyCatalog.Category.FILTER) return;
        for (int i = 0; i < items.size() && i < faces.size(); i++) {
            BeautyCatalog.Item item = items.get(i);
            Bitmap thumb = thumbs.get(item.id);
            View face = faces.get(i);
            if (item.look == null) {
                face.setBackground(rounded(0xFF4A4A4E, 0, 0, dp(6)));
            } else if (thumb != null) {
                face.setBackground(new RoundedBitmap(thumb, dp(6)));
            } else {
                face.setBackground(rounded(item.previewColor(), 0, 0, dp(6)));
            }
        }
    }

    /** Round button with an icon, a "this effect is on" dot and a label. Null item = Recover. */
    private View cell(Context ctx, BeautyCatalog.Item item) {
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout box = new FrameLayout(ctx);
        TextView face = text(ctx, 20, TEXT);
        face.setGravity(Gravity.CENTER);
        if (item == null) {
            face.setText("");
            face.setCompoundDrawablesRelative(null, recoverIcon(22), null, null);
            face.setPadding(0, dp(12), 0, 0);
        } else {
            face.setText(item.icon);
            MakeupLook look = item.category == BeautyCatalog.Category.LIVE_MAKEUP ? MakeupLook.find(item.id) : null;
            if (look != null) face.setBackground(new LookSwatch(look, dp(2))); // refreshItems keeps it
        }
        box.addView(face, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
        View dot = new View(ctx);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(ACCENT);
        dot.setBackground(d);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(6), dp(6), Gravity.TOP | Gravity.END);
        dlp.setMargins(0, dp(9), dp(9), 0);
        box.addView(dot, dlp);
        dot.setVisibility(INVISIBLE);
        cell.addView(box, new LayoutParams(dp(52), dp(52)));
        TextView label = text(ctx, 11, TEXT_DIM);
        label.setText(item == null ? "Recover" : item.label);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        cell.addView(label, new LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT));
        if (item != null) {
            faces.add(face);
            dots.add(dot);
            labels.add(label);
            cell.setContentDescription(item.label);
        } else {
            face.setBackground(oval(BUTTON, 0, 0));
            cell.setContentDescription("Recover " + category.label);
        }
        return cell;
    }

    /** Square thumbnail of the filter applied to the preview image, with its name below. */
    private View filterCell(Context ctx, BeautyCatalog.Item item) {
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout box = new FrameLayout(ctx);
        box.setPadding(dp(3), dp(3), dp(3), dp(3));
        TextView face = text(ctx, 22, 0xFFDDDDDD);
        face.setGravity(Gravity.CENTER);
        if (item.look == null) face.setText("⊘");
        box.addView(face, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
        cell.addView(box, new LayoutParams(dp(56), dp(56)));
        TextView label = text(ctx, 11, TEXT_DIM);
        label.setText(item.label);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        cell.addView(label, new LayoutParams(dp(66), ViewGroup.LayoutParams.WRAP_CONTENT));
        faces.add(face);
        dots.add(box); // the selection frame goes on the box
        labels.add(label);
        cell.setContentDescription(item.label);
        return cell;
    }

    private void onTapped(BeautyCatalog.Item item) {
        BeautyParams p = host.params();
        selected = item;
        if (item.isLook()) {
            if (item.look == null) {
                item.set(p, 1f); // Origin: no filter
                selected = null;
            } else if (!item.isSelectedLook(p)) {
                Float last = filterStrength.get(item.id);
                item.set(p, last != null ? last : item.defaultValue);
            }
            host.changed();
        } else if (!item.bipolar && item.get(p) <= 0.005f) {
            // First tap switches the effect on at a pleasant default; the slider fine-tunes it.
            item.set(p, item.defaultValue);
            host.changed();
        }
        refreshAll();
    }

    private void onSlider(float v) {
        if (selected == null) return;
        BeautyParams p = host.params();
        if (selected.isLook()) {
            v = Math.max(v, 0.01f); // keep the filter selected at 0
            filterStrength.put(selected.id, v);
        }
        selected.set(p, v);
        // A filter's strength changes nothing in the row; effects may switch their "on" dot.
        if (category != BeautyCatalog.Category.FILTER) refreshItems();
        host.changed();
    }

    private void setWhitenOverall(boolean on) {
        host.params().whiteningOverall = on ? 1f : 0f;
        refreshSwitch();
        host.changed();
    }

    private void recoverAll() {
        host.params().set(host.defaults());
        filterStrength.clear();
        if (category == BeautyCatalog.Category.FILTER) {
            selected = currentFilterItem();
            scrollToSelected();
        }
        refreshAll();
        host.changed();
    }

    /** Puts this tab's effects back to their default values; other tabs keep theirs. */
    private void recoverTab() {
        BeautyParams p = host.params(), d = host.defaults();
        if (category == BeautyCatalog.Category.LIVE_MAKEUP) {
            // Not the item loop: setting each look to its default 0 would leave the last one
            // "applied at 0" (and makeup set some other way untouched). Wipe makeup instead, then
            // put back the defaults' look if they have one (liveDefaults() has none).
            p.clearMakeup();
            MakeupLook look = MakeupLook.of(d);
            if (look != null) look.apply(p, d.makeupIntensity);
        } else {
            for (BeautyCatalog.Item item : items) item.set(p, item.get(d));
        }
        if (category == BeautyCatalog.Category.LIVE_SKIN) p.whiteningOverall = d.whiteningOverall;
        refreshAll();
        host.changed();
    }

    private boolean tabAtDefaults() {
        BeautyParams p = host.params(), d = host.defaults();
        if (category == BeautyCatalog.Category.LIVE_MAKEUP) return sameMakeup(p, d);
        for (BeautyCatalog.Item item : items) if (Math.abs(item.get(p) - item.get(d)) > 0.005f) return false;
        return category != BeautyCatalog.Category.LIVE_SKIN || p.whiteningOverall == d.whiteningOverall;
    }

    /**
     * Same makeup amounts (what the tab's reset changes). Compares the fields, not the looks, so
     * makeup set outside the panel (setParams, the full panel) also lights up the reset button.
     */
    private static boolean sameMakeup(BeautyParams p, BeautyParams d) {
        float[] a = {p.lipstick, p.lipGloss, p.blush, p.eyeshadow, p.eyeliner, p.eyelashes, p.lens, p.brows};
        float[] b = {d.lipstick, d.lipGloss, d.blush, d.eyeshadow, d.eyeliner, d.eyelashes, d.lens, d.brows};
        for (int i = 0; i < a.length; i++) if (Math.abs(a[i] - b[i]) > 0.005f) return false;
        return true;
    }

    // ------------------------------------------------------------ refresh

    private void refreshAll() {
        refreshItems();
        refreshSlider();
        refreshSwitch();
    }

    private void refreshItems() {
        BeautyParams p = host.params();
        boolean filters = category == BeautyCatalog.Category.FILTER;
        // One lookup for the applied filter instead of comparing every item's grade.
        String current = null;
        boolean none = p.grade == null && p.lut == null;
        if (filters && p.lut == null) {
            ColorFilters.Filter f = ColorFilters.of(p.grade);
            if (f != null) current = f.id;
        }
        for (int i = 0; i < items.size() && i < faces.size(); i++) {
            BeautyCatalog.Item item = items.get(i);
            boolean isSel = filters ? (item.look == null ? none : item.id.equals(current)) : item == selected;
            if (filters) {
                dots.get(i).setBackground(isSel ? rounded(0, dp(2), ACCENT, dp(9)) : null);
            } else {
                boolean on = item.isActive(p);
                Drawable bg = faces.get(i).getBackground();
                if (bg instanceof LookSwatch) ((LookSwatch) bg).setRing(isSel); // keep the painted look
                else faces.get(i).setBackground(oval(BUTTON, isSel ? dp(2) : 0, ACCENT));
                dots.get(i).setVisibility(on ? VISIBLE : INVISIBLE);
            }
            labels.get(i).setTextColor(isSel ? TEXT : TEXT_DIM);
        }
        if (tabRecover != null) tabRecover.setAlpha(tabAtDefaults() ? 0.4f : 1f);
    }

    private void refreshSlider() {
        boolean show = selected != null && !(selected.isLook() && selected.look == null);
        slider.setVisibility(show ? VISIBLE : INVISIBLE);
        if (show) slider.setValue(selected.get(host.params()), selected.bipolar);
    }

    private void refreshSwitch() {
        boolean show = category == BeautyCatalog.Category.LIVE_SKIN && selected != null
                && BeautyCatalog.LIVE_WHITEN.equals(selected.id);
        whitenSwitch.setVisibility(show ? VISIBLE : GONE);
        if (!show) return;
        boolean all = host.params().whiteningOverall >= 0.5f;
        styleSegment(overall, all, true);
        styleSegment(skinOnly, !all, false);
    }

    private void scrollToSelected() {
        if (selected == null) {
            scroll.post(() -> scroll.scrollTo(0, 0));
            return;
        }
        int idx = items.indexOf(selected);
        if (idx < 0 || idx >= cells.size()) return;
        View cell = cells.get(idx);
        scroll.post(() -> scroll.smoothScrollTo(Math.max(0, cell.getLeft() - (scroll.getWidth() - cell.getWidth()) / 2), 0));
    }

    // ------------------------------------------------------------ thumbnails

    private void loadThumbs() {
        if (preview == null) preview = defaultPreview(THUMB_PX);
        final Bitmap src = preview;
        final int gen = thumbGeneration;
        final List<BeautyCatalog.Item> todo = new ArrayList<>();
        for (BeautyCatalog.Item i : items) if (i.look != null && !thumbs.containsKey(i.id)) todo.add(i);
        if (todo.isEmpty()) return;
        THUMBS.execute(() -> {
            Bitmap scaled = src.getWidth() == THUMB_PX && src.getHeight() == THUMB_PX ? src
                    : Bitmap.createScaledBitmap(src, THUMB_PX, THUMB_PX, true);
            Map<String, Bitmap> done = new HashMap<>();
            for (BeautyCatalog.Item i : todo) done.put(i.id, i.look.applyTo(scaled, 1f));
            main.post(() -> {
                if (gen != thumbGeneration) return; // preview image changed meanwhile
                thumbs.putAll(done);
                showThumbs();
            });
        });
    }

    /**
     * A tiny painted portrait (sky, hair, skin, red top) so each thumbnail shows how its filter
     * treats skin, hair, sky and a saturated colour. Apps can pass a real photo instead.
     */
    static Bitmap defaultPreview(int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float s = size;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, s, 0xFF9CC6E8, 0xFFEBDCCB, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, s, s, p);
        p.setShader(null);
        p.setColor(0xFF2A1C15); // hair
        c.drawOval(new RectF(s * 0.20f, s * 0.10f, s * 0.80f, s * 0.86f), p);
        p.setColor(0xFFC98E72); // neck
        c.drawRect(s * 0.42f, s * 0.60f, s * 0.58f, s * 0.82f, p);
        p.setColor(0xFFD0453E); // top
        c.drawOval(new RectF(s * 0.06f, s * 0.78f, s * 0.94f, s * 1.30f), p);
        p.setShader(new RadialGradient(s * 0.47f, s * 0.42f, s * 0.30f, 0xFFF4CBB3, 0xFFD39A7E,
                Shader.TileMode.CLAMP)); // face
        c.drawOval(new RectF(s * 0.30f, s * 0.20f, s * 0.70f, s * 0.70f), p);
        p.setShader(null);
        p.setColor(0xFF2A1C15); // fringe
        c.drawArc(new RectF(s * 0.28f, s * 0.12f, s * 0.72f, s * 0.44f), 180f, 180f, false, p);
        p.setColor(0xFF3B2A22); // eyes
        c.drawOval(new RectF(s * 0.39f, s * 0.42f, s * 0.45f, s * 0.46f), p);
        c.drawOval(new RectF(s * 0.55f, s * 0.42f, s * 0.61f, s * 0.46f), p);
        p.setColor(0xFFC4505E); // lips
        c.drawOval(new RectF(s * 0.44f, s * 0.57f, s * 0.56f, s * 0.61f), p);
        return b;
    }

    /** A bitmap drawn with rounded corners, scaled to fill the bounds. */
    @SuppressWarnings("deprecation") // getOpacity() is abstract, so it has to be overridden
    private static final class RoundedBitmap extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final BitmapShader shader;
        private final Bitmap bitmap;
        private final float radius;
        private final Matrix matrix = new Matrix();
        private final RectF rect = new RectF();

        RoundedBitmap(Bitmap bitmap, float radius) {
            this.bitmap = bitmap;
            this.radius = radius;
            shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            paint.setShader(shader);
        }

        @Override
        public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            rect.set(b);
            matrix.setScale(b.width() / (float) bitmap.getWidth(), b.height() / (float) bitmap.getHeight());
            matrix.postTranslate(b.left, b.top);
            shader.setLocalMatrix(matrix);
            c.drawRoundRect(rect, radius, radius, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            paint.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * Makeup-tab button face: the dark round button with the look painted on it, a stylised eye
     * (eyeshadow lid, liner with a small wing) above lips in the lip colour, with a blush dot on
     * each cheek. Looks are told apart by colour at a glance, without bundling images.
     * {@link #setRing} adds the same accent ring as a selected round button.
     */
    @SuppressWarnings("deprecation") // getOpacity() is abstract, so it has to be overridden
    private static final class LookSwatch extends Drawable {
        private static final int EYE_WHITE = 0xFFE9E1DC;
        private static final int IRIS = 0xFF3B2A22;

        private final MakeupLook look;
        private final float ringPx;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path lid = new Path(), eye = new Path(), liner = new Path();
        private final Path lips = new Path(), mouthLine = new Path();
        private final RadialGradient[] blush = new RadialGradient[2];
        private final float[] blushX = new float[2];
        private float cx, cy, r, u, eyeY, blushY, blushR;
        private boolean ring;
        private int alpha = 255;

        LookSwatch(MakeupLook look, float ringPx) {
            this.look = look;
            this.ringPx = ringPx;
        }

        void setRing(boolean on) {
            if (ring == on) return;
            ring = on;
            invalidateSelf();
        }

        @Override
        protected void onBoundsChange(Rect b) {
            // Paths are built once per size; draw() only paints them.
            cx = b.exactCenterX();
            cy = b.exactCenterY();
            r = Math.min(b.width(), b.height()) / 2f;
            u = r * 0.8f; // drawing radius, clear of the selection ring
            lid.reset();
            eye.reset();
            liner.reset();
            lips.reset();
            mouthLine.reset();

            // Eye in the upper half: almond opening, lid shadow above it sweeping out to the
            // outer (right) corner, liner along the lash line ending in a small wing.
            eyeY = cy - 0.30f * u;
            float el = cx - 0.46f * u, er = cx + 0.46f * u;
            eye.moveTo(el, eyeY);
            eye.quadTo(cx, eyeY - 0.34f * u, er, eyeY);
            eye.quadTo(cx, eyeY + 0.26f * u, el, eyeY);
            eye.close();
            lid.moveTo(el - 0.04f * u, eyeY + 0.01f * u);
            lid.quadTo(cx - 0.05f * u, eyeY - 0.80f * u, er + 0.10f * u, eyeY - 0.10f * u);
            lid.lineTo(er, eyeY);
            lid.quadTo(cx, eyeY - 0.34f * u, el, eyeY);
            lid.close();
            liner.moveTo(el + 0.02f * u, eyeY - 0.01f * u);
            liner.quadTo(cx, eyeY - 0.36f * u, er, eyeY - 0.02f * u);
            liner.lineTo(er + 0.16f * u, eyeY - 0.15f * u);

            // Lips in the lower half: cupid's bow on top, a full rounded lower lip.
            float ly = cy + 0.42f * u, ll = cx - 0.36f * u, lr = cx + 0.36f * u;
            lips.moveTo(ll, ly);
            lips.cubicTo(cx - 0.28f * u, ly - 0.12f * u, cx - 0.18f * u, ly - 0.24f * u, cx - 0.09f * u, ly - 0.20f * u);
            lips.quadTo(cx - 0.04f * u, ly - 0.19f * u, cx, ly - 0.13f * u);
            lips.quadTo(cx + 0.04f * u, ly - 0.19f * u, cx + 0.09f * u, ly - 0.20f * u);
            lips.cubicTo(cx + 0.18f * u, ly - 0.24f * u, cx + 0.28f * u, ly - 0.12f * u, lr, ly);
            lips.cubicTo(cx + 0.28f * u, ly + 0.30f * u, cx - 0.28f * u, ly + 0.30f * u, ll, ly);
            lips.close();
            mouthLine.moveTo(ll + 0.02f * u, ly);
            mouthLine.quadTo(cx, ly + 0.07f * u, lr - 0.02f * u, ly);

            // Soft blush dots on the cheeks, between eye and lips.
            blushY = cy + 0.12f * u;
            blushR = 0.24f * u;
            int c = look.blushColor();
            for (int i = 0; i < 2; i++) {
                blushX[i] = cx + (i == 0 ? -0.62f : 0.62f) * u;
                blush[i] = blushR > 0f ? new RadialGradient(blushX[i], blushY, blushR,
                        c & 0x00FFFFFF | 0xB0000000, c & 0x00FFFFFF, Shader.TileMode.CLAMP) : null;
            }
        }

        @Override
        public void draw(Canvas c) {
            if (r <= 0f) return;
            paint.setStyle(Paint.Style.FILL);
            fill(BUTTON);
            c.drawCircle(cx, cy, r, paint);

            for (int i = 0; i < 2; i++) {
                if (blush[i] == null) continue;
                paint.setShader(blush[i]);
                paint.setAlpha(alpha);
                c.drawCircle(blushX[i], blushY, blushR, paint);
            }
            paint.setShader(null);

            fill(look.shadowColor());
            c.drawPath(lid, paint);
            fill(EYE_WHITE);
            c.drawPath(eye, paint);
            fill(IRIS);
            c.drawCircle(cx, eyeY - 0.02f * u, 0.11f * u, paint);

            fill(look.lipColor());
            c.drawPath(lips, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(0.08f * u);
            fill(look.linerColor());
            c.drawPath(liner, paint);
            paint.setStrokeWidth(0.035f * u);
            fill(BeautyCatalog.blend(look.lipColor(), 0xFF000000, 0.45f));
            c.drawPath(mouthLine, paint);

            if (ring) {
                paint.setStrokeWidth(ringPx);
                fill(ACCENT);
                c.drawCircle(cx, cy, r - ringPx / 2f, paint);
            }
        }

        /** Sets an opaque colour, scaled by the drawable's alpha. */
        private void fill(int color) {
            paint.setColor(color);
            paint.setAlpha((color >>> 24) * alpha / 255);
        }

        @Override
        public void setAlpha(int alpha) {
            this.alpha = alpha;
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            paint.setColorFilter(cf);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    // ------------------------------------------------------------ small helpers

    private TextView segment(Context ctx, String label) {
        TextView t = text(ctx, 12, TEXT);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void styleSegment(TextView t, boolean on, boolean leftSide) {
        GradientDrawable d = new GradientDrawable();
        float r = dp(13);
        d.setCornerRadii(leftSide ? new float[]{r, r, 0, 0, 0, 0, r, r} : new float[]{0, 0, r, r, r, r, 0, 0});
        d.setColor(on ? TEXT : 0);
        t.setBackground(d);
        t.setTextColor(on ? 0xFF000000 : TEXT);
    }

    private GradientDrawable recoverIcon(int sizeDp) {
        // A ring with a gap reads as "reset" without needing an icon font or resources.
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setStroke(dp(2), TEXT, dp(sizeDp) * 2.4f, dp(sizeDp) * 0.75f);
        d.setSize(dp(sizeDp), dp(sizeDp));
        d.setBounds(0, 0, dp(sizeDp), dp(sizeDp));
        return d;
    }

    private static GradientDrawable oval(int fill, int strokePx, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        if (strokePx > 0) d.setStroke(strokePx, strokeColor);
        return d;
    }

    private static GradientDrawable rounded(int fill, int strokePx, int strokeColor, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(radius);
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
