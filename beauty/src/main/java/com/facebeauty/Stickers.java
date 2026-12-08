package com.facebeauty;

import android.graphics.Bitmap;
import android.graphics.Canvas;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Built-in AR stickers: ears, noses, glasses, crowns, particle and glow effects, face paint and
 * frame grids. Every piece of art is drawn in code at load time (no image assets, nothing
 * third-party), follows each tracked face (position, size, head roll and turn) and fades with
 * tracking. Stickers are alive: ears and hats swing on springs, glints sweep, and gestures (mouth
 * open, blink, smile, nod, head turn) set off reactions and bursts of particles.
 *
 * <pre>
 * params.sticker = Stickers.CAT;          // or null for none
 * beautyView.setParams(params);           // any pipeline: view, LiveKit, still images
 * </pre>
 *
 * For a picker UI use {@link StickerPanelView}, or list {@link #of(Category)} and draw
 * {@link #thumbnail(String, int)} yourself.
 */
public final class Stickers {

    // Cute
    public static final String CAT = "cat";
    public static final String BUNNY = "bunny";
    public static final String BEAR = "bear";
    public static final String FLOWERS = "flower_crown";
    public static final String HEARTS = "heart_blush";
    public static final String STARS = "star_crown";
    // Funny
    public static final String GLASSES = "big_glasses";
    public static final String MUSTACHE = "mustache";
    public static final String CLOWN = "clown";
    public static final String PIG = "piggy";
    public static final String DOG = "doggy";
    // Magic (particles and glow)
    public static final String LOVE_BURST = "love_burst";
    public static final String ANGEL = "angel_halo";
    public static final String SNOW = "snowfall";
    public static final String SAKURA = "sakura";
    public static final String BUTTERFLIES = "butterflies";
    public static final String PARTY = "party_confetti";
    public static final String NEON = "neon_glasses";
    public static final String FIRE = "fire_aura";
    // Make Up (face paint on the face mesh)
    public static final String FRECKLES = "freckles";
    public static final String GLITTER = "glitter";
    public static final String BINDI = "bindi";
    public static final String FLAG = "flag_cheeks";
    public static final String WHISKERS = "whisker_paint";
    // Grid (whole frame)
    public static final String GRID_2X2 = "grid_2x2";
    public static final String GRID_3X3 = "grid_3x3";
    public static final String MIRROR = "mirror_split";

    public enum Category {
        CUTE("Cute"), FUNNY("Funny"), MAGIC("Magic"), MAKEUP("Make Up"), GRID("Grid");

        public final String label;

        Category(String label) {
            this.label = label;
        }
    }

    /** One sticker of the catalog. */
    public static final class Sticker {
        public final String id;
        public final String label;
        public final Category category;
        private StickerSpec spec;

        Sticker(String id, String label, Category category) {
            this.id = id;
            this.label = label;
            this.category = category;
        }

        /** How it is drawn (built once, on first use). */
        synchronized StickerSpec spec() {
            if (spec == null) spec = StickerArt.spec(id);
            return spec;
        }
    }

    private static final List<Sticker> ALL;
    private static final Map<String, Sticker> BY_ID = new HashMap<>();

    static {
        List<Sticker> l = new ArrayList<>();
        l.add(new Sticker(CAT, "Kitty", Category.CUTE));
        l.add(new Sticker(BUNNY, "Bunny", Category.CUTE));
        l.add(new Sticker(BEAR, "Teddy", Category.CUTE));
        l.add(new Sticker(FLOWERS, "Flowers", Category.CUTE));
        l.add(new Sticker(HEARTS, "Love", Category.CUTE));
        l.add(new Sticker(STARS, "Stars", Category.CUTE));
        l.add(new Sticker(GLASSES, "Glasses", Category.FUNNY));
        l.add(new Sticker(MUSTACHE, "Mustache", Category.FUNNY));
        l.add(new Sticker(CLOWN, "Clown", Category.FUNNY));
        l.add(new Sticker(PIG, "Piggy", Category.FUNNY));
        l.add(new Sticker(DOG, "Doggy", Category.FUNNY));
        l.add(new Sticker(LOVE_BURST, "Love Burst", Category.MAGIC));
        l.add(new Sticker(ANGEL, "Angel", Category.MAGIC));
        l.add(new Sticker(BUTTERFLIES, "Butterfly", Category.MAGIC));
        l.add(new Sticker(SAKURA, "Sakura", Category.MAGIC));
        l.add(new Sticker(SNOW, "Snow", Category.MAGIC));
        l.add(new Sticker(PARTY, "Party", Category.MAGIC));
        l.add(new Sticker(NEON, "Neon", Category.MAGIC));
        l.add(new Sticker(FIRE, "Fire", Category.MAGIC));
        l.add(new Sticker(FRECKLES, "Freckles", Category.MAKEUP));
        l.add(new Sticker(GLITTER, "Glitter", Category.MAKEUP));
        l.add(new Sticker(BINDI, "Bindi", Category.MAKEUP));
        l.add(new Sticker(FLAG, "Flag", Category.MAKEUP));
        l.add(new Sticker(WHISKERS, "Whiskers", Category.MAKEUP));
        l.add(new Sticker(GRID_2X2, "2x2", Category.GRID));
        l.add(new Sticker(GRID_3X3, "3x3", Category.GRID));
        l.add(new Sticker(MIRROR, "Mirror", Category.GRID));
        ALL = Collections.unmodifiableList(l);
        for (Sticker s : l) BY_ID.put(s.id, s);
    }

    private Stickers() {
    }

    /** Every sticker, in panel order. */
    public static List<Sticker> all() {
        return ALL;
    }

    /** The stickers of one category, in panel order. */
    public static List<Sticker> of(Category category) {
        List<Sticker> out = new ArrayList<>();
        for (Sticker s : ALL) if (s.category == category) out.add(s);
        return out;
    }

    /** The sticker with this id, or null (also for null). */
    public static Sticker find(String id) {
        return id != null ? BY_ID.get(id) : null;
    }

    /**
     * A square preview for a picker: a small cartoon face wearing the sticker (or the grid
     * layout). Takes a few milliseconds; make thumbnails off the main thread and cache them.
     */
    public static Bitmap thumbnail(String id, int sizePx) {
        Bitmap b = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        StickerPreview.drawThumbnail(new CanvasBrush(new Canvas(b)), find(id), sizePx);
        return b;
    }
}
