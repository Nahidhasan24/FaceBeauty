# Effect selector

## `BeautyPanelView`: ready-made

A TikTok/Snapchat-style panel with two modes.

**Simple (default, `BeautyPanelView.Mode.SIMPLE`).** Eight controls, no tabs:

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

Both modes have **↺** reset and **◐** hold-to-compare. The panel needs no layouts, images or themes; everything is created in code. The examples below use full-mode categories (`selectCategory` only applies to tabs the current mode shows).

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
