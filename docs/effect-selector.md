# Effect selector

## `BeautyPanelView`: ready-made

A TikTok/Snapchat-style panel with three modes. It opens in **live** mode, starting from `BeautyCatalog.liveDefaults()`; read that look with `panel.getParams()` to start your renderer in step with the panel.

**Simple (`panel.setMode(BeautyPanelView.Mode.SIMPLE)`).** Eight controls, no tabs:

| Control | What it does | Parameter, slider 100 = |
|---|---|---|
| **Beauty Level** | 0-100 master slider: moves all seven effects together (selected when the panel opens) | each effect at its Level-100 strength |
| Smooth Skin | Softens blemishes and skin texture | `smoothing` 0.85 |
| Skin Tone | From natural to brighter skin | `whitening` 0.60 |
| Face Slim | Slightly slimmer face | `faceSlim` 0.40 |
| Big Eyes | Slightly bigger eyes | `eyeEnlarge` 0.35 |
| Nose Slim | Slightly slimmer nose | `noseSlim` 0.40 |
| Bright Eyes | Brighter eyes | `eyeBrighten` 0.70 |
| Teeth Whitening | Whiter teeth | `teethWhiten` 0.80 |

Every slider is capped (the right-hand column), so even 100 stays natural and users can't push a face into distortion. **↺** restores Beauty Level 60 with every other effect off (`BeautyCatalog.beautyLevel(BeautyCatalog.DEFAULT_BEAUTY_LEVEL)`). Use `BeautyCatalog.beautyLevel(level)`, `applyBeautyLevel(params, level)` and `beautyLevelOf(params)` to drive the same presets from your own UI.

**Full (`panel.setMode(BeautyPanelView.Mode.FULL)`).**
* tabs: **Beauty, Filters, Skin, Reshape, Eyes, Makeup** (the tab strip scrolls on narrow screens)
* round effect buttons, with a ring on active effects
* one strength slider, which is two-way (−/+) for items like chin length
* colour swatches for colour effects

<p align="center"><img src="images/live-panel.webp" width="560" alt="Live mode: Skin tab and Filter tab"></p>

**Live (default, `BeautyPanelView.Mode.LIVE`).** The three-tab panel of live-streaming apps:
* a red strength slider floating above the panel, with a value bubble while dragging (two-way for Chin, Forehead, Nose long, Mouth, Eye space). Give the panel's top ~58 dp a view of the preview: that strip is see-through and passes taps through.
* a black sheet with **Skin  Reshape  Filter** tabs and **Recover** (back to the starting look)
* **Skin**: Fine smooth, Whiten (with an **Overall | Skin** switch: whole frame or skin only), Ruddy, Clarity, Face 3D, Eye brighten, Tooth whiten, Dark circles, Wrinkles
* **Reshape**: Cheek thin, V face, Cheek small, Cheekbones, Eye enlarge, Chin, Forehead, Nose thin, Nose long, Mouth, Eye space
* the first round button of Skin and Reshape resets just that tab; a pink dot marks effects that are on
* **Filter**: Origin (no filter), then the 63 [`ColorFilters`](effects.md#live-filters) as square thumbnails. A filter starts at 40 the first time it is picked and remembers its strength after that.

Every Skin and Reshape slider is capped like the simple panel's, so 100 stays natural. The starting look (and what Recover restores) is `BeautyCatalog.liveDefaults()`: Fine smooth 70, Whiten 30 (Overall), Ruddy 35, filter Pink 6 at 40. The panel opens with it; if the params were never changed, switching back to LIVE also applies it. The thumbnails are rendered off the main thread from a small painted portrait; `panel.setFilterPreview(bitmap)` uses your own image (a ~96 px square portrait works best).

```kotlin
videoProcessor.setParams(panel.params)          // the starting look
panel.setListener { videoProcessor.setParams(it) }
```

Simple and full mode have **↺** reset and **◐** hold-to-compare (live mode has Recover instead). The panel needs no layouts, images or themes; everything is created in code. The examples below use full-mode categories (`selectCategory` only applies to tabs the current mode shows).

```xml
<com.facebeauty.BeautyPanelView
    android:id="@+id/beautyPanel"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

```kotlin
panel.setParams(BeautyParams.natural())          // initial state (copied)
panel.setDefaults(BeautyParams.natural())        // what ↺ restores
panel.setListener { params ->                    // every change
    beautyView.setParams(params)                 // or videoProcessor.setParams(params)
}
panel.setCompareListener { showOriginal ->       // while ◐ is held
    videoProcessor.isEnabled = !showOriginal
}
panel.selectCategory(BeautyCatalog.Category.MAKEUP)
```

Java:

```java
BeautyPanelView panel = findViewById(R.id.beautyPanel);
panel.setParams(BeautyParams.natural());
panel.setListener(params -> videoProcessor.setParams(params));
panel.setCompareListener(showOriginal -> videoProcessor.setEnabled(!showOriginal));
panel.selectCategory(BeautyCatalog.Category.MAKEUP);

// Your own UI from the catalog:
for (BeautyCatalog.Item item : BeautyCatalog.items(BeautyCatalog.Category.RESHAPE)) {
    float value = item.get(params);           // -1..1 if item.bipolar, else 0..1
    item.set(params, 0.4f);
}
```

`getParams()` returns the panel's live object. Copy it (`params.copy()`) if you store it, for example to save the user's look:

```kotlin
// Save: the fields are plain values, so persist the ones you need (or all of them).
prefs.edit().putFloat("smoothing", panel.params.smoothing).apply()
```

Behaviour:
* Tapping an effect that is off turns it on at a pleasant default (`Item.defaultValue`); the slider fine-tunes it.
* Tapping a filter applies its colour grade and matching skin tone; the slider sets its strength.
* The **Beauty** tab (opened first) holds the five [hero filters](effects.md#hero-filters) and the [feature sets](effects.md#feature-sets) (Skin white, Nose set, Eye set, Lips natural, Face V-line). Tapping a hero filter replaces the whole look; its slider is the look's intensity. Every other tab then fine-tunes it.
* Picking a colour swatch also turns that effect on if it was off.

## `BeautyCatalog`: build your own UI

The panel is built only from `BeautyCatalog`, which describes every effect. Use the same data to build a selector in Compose or your own design:

```kotlin
@Composable
fun BeautyTab(category: BeautyCatalog.Category, params: BeautyParams, onChange: (BeautyParams) -> Unit) {
    var selected by remember { mutableStateOf<BeautyCatalog.Item?>(null) }
    LazyRow {
        items(BeautyCatalog.items(category)) { item ->
            EffectButton(
                icon = item.icon, label = item.label,
                active = item.isActive(params),
                swatch = if (item.isLook) Color(item.previewColor()) else null,
                onClick = {
                    selected = item
                    if (item.isLook || item.get(params) == 0f) item.set(params, item.defaultValue)
                    onChange(params)
                },
            )
        }
    }
    selected?.let { item ->
        Slider(
            value = item.get(params),
            valueRange = if (item.bipolar) -1f..1f else 0f..1f,
            onValueChange = { item.set(params, it); onChange(params) },
        )
        if (item.hasColors()) ColorRow(item.colors, item.getColor(params)) { c ->
            item.setColor(params, c); onChange(params)
        }
    }
}
```

`BeautyCatalog.Item`:

| Member | |
|---|---|
| `id`, `label`, `icon`, `category` | Identity and display. `icon` is a short emoji you can replace with your own artwork by `id` |
| `bipolar` | Slider is −1..1 with 0 neutral |
| `colors` | Palette for colour effects (empty otherwise) |
| `defaultValue` | Suggested strength when first switched on |
| `get(params)` / `set(params, v)` | Read/write the effect strength |
| `getColor` / `setColor` | Read/write the effect colour |
| `isActive(params)` | Effect currently on |
| `isLook`, `look`, `isSelectedLook(params)`, `previewColor()` | Filters: the grade, whether it is applied, and a preview swatch colour |
| `isHero()` | A whole `HeroFilter` look: `set` replaces every other effect, `get` is its intensity while it is the applied look |

Other helpers: `BeautyCatalog.items(category)`, `BeautyCatalog.all()`, `BeautyCatalog.find(id)`, and the palettes `LIP_COLORS`, `BLUSH_COLORS`, `SHADOW_COLORS`, `LINER_COLORS`, `LENS_COLORS`, `LASH_COLORS`, `SKIN_TONES`.

Some effects appear in two tabs (for example Big eyes under Reshape and Eyes). Both items edit the same field.
