# Effects reference

All effects are fields of `BeautyParams`. Values are `0..1` (off at 0) unless marked **±**, which means `-1..1` with 0 neutral. Values outside the range are clamped. `BeautyParams` is a plain mutable object; renderers copy it on `setParams`, so you can keep editing the same instance.

## Presets

| Preset | Look |
|---|---|
| `BeautyParams.none()` | Everything off (camera image unchanged) |
| `natural()` | Subtle everyday retouch, light reshape, natural colour |
| `smooth()` | Strongest skin smoothing, soft matte tone |
| `glow()` | Warm, luminous skin, hint of blush |
| `fresh()` | Cool, clean and bright |
| `rosyLook()` | Pink cheeks and lips |
| `fair()` | Bright porcelain skin |
| `golden()` | Warm golden skin with a sun-kissed glow |
| `glam()` | Full makeup: liner, lashes, shadow, blush, lipstick, plus reshape |

Start from a preset and change single fields: `BeautyParams.natural().apply { lipstick = 0.5f }`.

## Hero filters

Complete looks tuned for South Asian (Bangladeshi) taste and skin tones: bright, glowing skin that stays warm instead of turning ashy, a sharp nose, big kajal-lined eyes, a V-line face, and natural to bridal lips. They are the first tab ("Beauty") of `BeautyPanelView`.

| `HeroFilter` | Look |
|---|---|
| `EVERYDAY` | Light polish: soft bright skin, a hint of kajal, rosy lips |
| `FAIR_GLOW` | Milky fair skin with a pink flush and soft glow |
| `KAJAL` | Big eyes, bold kohl liner and lashes, the rest natural |
| `EID_GLAM` | Festive: berry gloss lips, mauve shadow, liner, blush, highlight |
| `BRIDAL` | Bengali bride: golden glow, red lips, gold shadow, heavy kajal and lashes |

```kotlin
view.setParams(HeroFilter.BRIDAL.params())        // full strength
view.setParams(HeroFilter.KAJAL.params(0.6f))     // 60 %: every effect and the colour look scale together
val mine = HeroFilter.EID_GLAM.params().noseSet(0.3f).apply { lipColor = 0xFFC62828.toInt() }
```

`params()` returns a new object each time, so edit it freely. It records the look in `preset` (the filter's `id`) and `presetIntensity`; renderers ignore both, and `HeroFilter.find(id)` / `hero.isAppliedTo(params)` read them back.

## Makeup looks

Ready-made makeup: lips, gloss, blush, eyeshadow, eyeliner, lashes, lenses and brows together, with one strength. Unlike a hero filter, a `MakeupLook` owns only those makeup fields, so it goes on top of the user's skin, reshape and filter instead of replacing them. They are the live panel's Makeup tab.

| `MakeupLook` | Look |
|---|---|
| `NUDE` | Barely-there: nude-rose lips, a warm flush, soft brown liner |
| `SOFT_PINK` | Pink lips with gloss, pink cheeks, a touch of mauve on the lids |
| `CORAL` | Coral lips, peach blush, warm golden lids |
| `KAJAL` | Bold black kajal and lashes, the rest natural |
| `DOE_EYES` | Big, soft eyes: hazel lenses, long lashes, brown liner, pink lips |
| `PARTY` | Festive: glossy berry-pink lips, mauve lids, liner, coral blush |
| `SMOKY` | Dark smoky lids, heavy liner and lashes, nude lips |
| `BERRY` | Deep berry lips with matching cheeks and lids |
| `BRIDAL` | Bengali bride: red lips, gold lids, heavy kajal and lashes |
| `GROOMED` (men) | Groomed, filled brows, evened lip colour, warm cheek contour, a faint lash-line tightline. Reads as no makeup |
| `SHARP` (men) | Bold black-brown brows, stronger contour and deeper-set, defined eyes |

```kotlin
MakeupLook.PARTY.apply(p, 0.8f)          // party makeup at 80; skin, reshape and filter untouched
MakeupLook.of(p)                         // PARTY (or null)
MakeupLook.PARTY.intensityIn(p)          // 0.8 (0 if another look, or none, is applied)
MakeupLook.clear(p)                      // makeup off, same as p.clearMakeup()
```

Applying a look again with another strength re-tunes it; applying another look replaces it (one look at a time). `apply` records the look in `makeupLook` (its `id`, such as `"makeup_party"`) and `makeupIntensity`; `MakeupLook.find(id)` reads it back and `forMen` marks the two looks for men. Edit single fields afterwards as usual, for example `p.lipColor`.

## Feature sets

Each set tunes a group of related fields together with one `0..1` amount. Sets are chainable and can go on top of any preset. A set *owns* its fields and writes them as template × amount, so calling it again with a new amount re-tunes it. Whichever set or field you write last wins.

| Method | Fields it sets |
|---|---|
| `skinWhite(a)` | `smoothing`, `whitening`, porcelain `skinTint`, `rosy`, `darkCircles`, stronger `bodySkin` (so the neck matches) |
| `noseSet(a)` | `noseSlim`, slightly shorter `noseLength`, `highlight` on the bridge |
| `eyeSet(a)` | `eyeEnlarge`, `eyeBrighten`, black kajal `eyeliner`, `eyelashes` |
| `lipsNatural(a)` | Rosy-pink `lipstick` with light `lipGloss`, slightly fuller `mouthSize` |
| `faceSet(a)` | V-line: `faceSlim`, `chinSlim`, `cheekbone`, `faceSmall` |

```kotlin
val p = BeautyParams.none().skinWhite(0.7f).noseSet(0.5f).eyeSet(0.6f).lipsNatural(0.5f).faceSet(0.4f)
```

## Helpers

| Method | |
|---|---|
| `withIntensity(t)` | Copy with every effect, and the colour look's strength, scaled by `t` (0..1). Colours and `bodySkin` are kept. One "strength" slider for any look |
| `BeautyParams.lerp(a, b, t)` | Blend two looks: strengths, colours and colour grades mix. A colour look that only one side has fades in or out. Two different LUT images cannot mix, so the nearer one is used |
| `clearSkin()`, `clearReshape()`, `clearMakeup()`, `clearFilter()`, `clearImage()` | Switch off one group of effects (chainable). `clearSkin()` includes `tan` and `blemish`; `clearReshape()` includes `browLift`; `clearMakeup()` includes `brows` and forgets the [makeup look](#makeup-looks); `clearImage()` resets brightness, contrast, saturation and warmth |
| `toJson()` / `BeautyParams.fromJson(json)` | Save and restore a look (prefs, server, sharing). Colours are `"#AARRGGBB"`. Missing keys keep their defaults, so saved looks survive library updates. A custom `lut` bitmap is not saved |
| `ColorGrade.lerp(a, b, t)` | Mix two colour grades |

Blending between two *different* grades bakes a new LUT for every new `t`. That is fine for a short transition, but avoid doing it on every frame of a long animation on low-end phones. `withIntensity` never re-bakes.

## Skin

| Field | Effect |
|---|---|
| `smoothing` | Edge-preserving smoothing (fast guided filter with a wider base, so small tone patches even out too). Pores and blemishes go; a little pore texture comes back so skin never looks plastic. Eyes, brows, lips and hair stay sharp and get a little extra clarity as smoothing goes up |
| `whitening` | Brightens skin: a mid-tone lift that keeps blacks and highlights (hair, eyes and shadows stay deep, nothing clips), skin colour toward a clean pink-white (brown skin keeps its own hue and richness), and a soft glow on the skin's highlights |
| `whiteningOverall` | 0 = whitening on skin only (default), 1 = the whole frame (the live panel's "Overall") |
| `skinTint`, `skinTintAmount` | Skin-only tint (soft light): golden `0xFFE8B060`, peach `0xFFFFC4A8`, porcelain `0xFFFFE4E1`, bronze `0xFFC68A55`, rosy `0xFFF4A7B9` |
| `rosy` | Healthy pink tone on skin |
| `tan` | Sun-kissed tan on skin only: warmer, golden-brown and about 10 % deeper. The opposite of `whitening`; the neck follows it the same way (`bodySkin`) |
| `sharpen` | Clarity on everything that is not skin, so the result stays crisp |
| `darkCircles` | Lifts and neutralises the under-eye area |
| `smileLines` | Softens the nose-to-mouth folds |
| `highlight` | Soft highlight on nose bridge, cheekbones and chin |
| `blemish` | Removes small spots, acne and red marks; pores, fine texture, eyes, brows, lips, nostrils and hair are untouched. Moles are kept at low strength; a bindi between the brows is always kept |
| `bodySkin` | How much neck/ear skin follows the face's whitening and smoothing (default 0.7), so the face never looks like a mask |

## Reshape

| Field | Effect |
|---|---|
| `eyeEnlarge` | Bigger eyes |
| `faceSlim` | Slimmer jaw (V-line) |
| `faceSmall` | Whole face slightly smaller |
| `chinSlim` | Shorter, narrower chin |
| `chinLength` ± | Shorter (−) / longer (+) chin |
| `cheekbone` | Narrower cheekbones |
| `forehead` ± | Lower (−) / higher (+) forehead |
| `noseSlim` | Narrower nose wings |
| `noseLength` ± | Shorter (−) / longer (+) nose |
| `mouthSize` ± | Smaller (−) / fuller (+) mouth |
| `eyeDistance` ± | Closer (−) / wider-set (+) eyes |
| `browLift` ± | Lower (−) / raise (+) the brows; the eyes stay put |

Reshaping is a smooth mesh warp computed on the GPU, with displacement capped so the image never folds. Background close to the face bends slightly, as in every beauty app.

## Eyes

| Field | Effect |
|---|---|
| `eyeBrighten` | Whitens the eye whites (clipped to the real eye opening) and adds iris contrast |
| `lens`, `lensColor` | Coloured contact lenses: recolours the iris and keeps the pupil, with a natural dark limbal ring, clipped by the eyelids |
| `eyelashes`, `eyelashColor` | Fuller upper lashes: darkens and thickens the real lash line (no drawn strands) |
| `eyeliner`, `eyelinerColor` | Liner on the upper lash line, following the real lash line (no painted wing) |
| `eyeshadow`, `eyeshadowColor` | Soft lid tint fading toward the brow, on skin only |

## Makeup

| Field | Effect |
|---|---|
| `lipstick`, `lipColor` | A tint on the pixels that look like lip against the nearby skin: the lip's own shading is kept and the hue becomes the lipstick's; the open mouth and teeth are excluded. Lips whose colour is very close to the skin fall back to the tracked lip shape |
| `lipGloss` | Boosts the lip's own highlights (with lipstick) |
| `blush`, `blushColor` | Cheek-apple blush swept toward the temples, on skin only |
| `brows`, `browColor` | Fills sparse brows and defines the shape with a soft powder (denser along the lower edge, feathered tail); real hairs stay visible and the powder lands only where the frame shows brow hair. Palette `BeautyCatalog.BROW_COLORS`: black-brown, dark brown (default), brown, soft brown, grey-black |
| `teethWhiten` | Whitens teeth; tongue and gums untouched |

Makeup is decided per pixel from each frame inside soft regions of MediaPipe's canonical face layout, drawn on the tracked 478-point face mesh. The landmarks only say roughly where the lips, lash line and brows are; the frame's own colours decide where the colour goes, so it stays on the real lips and lash line when tracking is a few pixels off or a frame or two late. It follows expressions and head turns, and the far side of the face is culled when you turn.

## Filters (colour looks)

```kotlin
p.grade = ColorGrade.golden()     // natural, smooth, glow, fresh, rosy, fair, golden, peach, milk, bronze, mono
p.gradeStrength = 0.8f
```

A `ColorGrade` is a set of parameters (exposure, contrast, saturation, vibrance, temperature, tint, glow, fade, split toning, and optional per-channel tone curves `curveR` / `curveG` / `curveB`) baked once into a 32³ lookup table. Applying it costs one texture lookup per pixel, whatever the look. Make your own:

```kotlin
val myLook = ColorGrade().apply {
    temperature = 0.15f; vibrance = 0.2f; glow = 0.3f
    splitTone = 0.3f; highlightColor = 0xFFFFD27A.toInt()
}
```

### Live filters

`ColorFilters` holds the 63 filters of the live panel's Filter tab, in ten families: Nature 1-8, Grey 1-8, Peach 1-8, Bright 1-7, Pink 1/2/3/5/6/7/8, Cold tone 1/2/3/4/7/8/11, Warm tone 1-2, Personality 1/2/3/4/5/7/10/11, Fresh 1/3/4/6 and Fade 1-4. Each is a tone curve per channel plus saturation, so it bakes into the same LUT and costs the same as any grade.

```kotlin
val pink = ColorFilters.find("filter_pink6")!!
p.grade = pink.grade()
p.gradeStrength = ColorFilters.DEFAULT_STRENGTH      // 0.4, what a first tap gives
ColorFilters.of(p.grade)?.label                       // "Pink 6"
ColorFilters.family(ColorFilters.Family.COLD)         // the Cold tone filters
```

Tone curves are 2 or more output values at evenly spaced inputs (0, 1/8, ... 1 for 9 points), joined by a monotone cubic so they never overshoot:

```kotlin
val look = ColorGrade().apply {
    curveR = floatArrayOf(0.05f, 0.30f, 0.55f, 0.78f, 0.97f)   // lifted, slightly red highlights
}
```

### Custom LUT images

```kotlin
p.lut = BitmapFactory.decodeStream(assets.open("film.png"))   // treat as immutable once set
p.gradeStrength = 1f
```

Supported layouts: the common 512×512 (64³, 8×8 tiles) and N²×N strips, e.g. 1024×32. These are the formats exported from Photoshop, Resolve and most LUT packs. `lut` overrides `grade`.

The selector's filters also set a matching skin tint (`skinTint` / `skinTintAmount`), so White, Golden and similar looks change the *skin* tone naturally instead of only tinting the whole frame. See `BeautyCatalog`.

## Image

Adjustments over the whole frame, applied after the colour look. All are ±, 0 leaves the image unchanged, and none of them clips highlights or shadows.

| Field | Effect |
|---|---|
| `brightness` ± | Darker (−) / brighter (+), with a gamma curve |
| `contrast` ± | Flatter toward mid-grey (−) / punchier S-curve (+) |
| `saturation` ± | Grey at −1 / more colour (+). Extra colour goes mostly to dull pixels and less to skin, so faces never turn orange |
| `warmth` ± | Cooler, blue (−) / warmer, amber (+), on the mid-tones; blacks and whites stay neutral |

```kotlin
p.brightness = 0.2f; p.contrast = 0.15f; p.warmth = -0.1f
p.clearImage()                   // all four back to 0
```

They are the live panel's Image tab.

## Stickers

AR face stickers, one at a time, in five categories. All art is drawn in code (no image assets) and baked once per selection.

| Category | Stickers (`Stickers` id) |
|---|---|
| Cute | Kitty (`CAT`), Bunny (`BUNNY`, ears sway), Teddy (`BEAR`), Flowers (`FLOWERS`, crown), Love (`HEARTS`, pulsing heart blush and bobbing hearts), Stars (`STARS`, twinkling tiara) |
| Funny | Glasses (`GLASSES`), Mustache (`MUSTACHE`), Clown (`CLOWN`), Piggy (`PIG`), Doggy (`DOG`, the tongue shows when the mouth opens) |
| Magic | Particles and glow: Love Burst (`LOVE_BURST`), Angel (`ANGEL`, wings, halo, gold dust), Butterfly (`BUTTERFLIES`), Sakura (`SAKURA`, falling petals), Snow (`SNOW`, snowfall and frosty breath), Party (`PARTY`, confetti, cannons when the mouth opens), Neon (`NEON`, glowing glasses), Fire (`FIRE`, flames and embers around the face) |
| Make Up | Face paint on the face mesh: Freckles (`FRECKLES`), Glitter (`GLITTER`), Bindi (`BINDI`), Flag (`FLAG`, Bangladesh flag on the cheeks), Whiskers (`WHISKERS`) |
| Grid | The whole output repeated: 2x2 (`GRID_2X2`), 3x3 (`GRID_3X3`), Mirror (`MIRROR`, side by side, the second half mirrored) |

```kotlin
p.sticker = Stickers.CAT                 // null = none
view.setParams(p)                         // or videoProcessor.setParams / BeautyImageProcessor
Stickers.of(Stickers.Category.CUTE)       // the Cute stickers
Stickers.thumbnail(Stickers.CAT, 96)      // preview bitmap for your own UI
```

`StickerPanelView` is a ready-made picker (Cute / Funny / Magic / Make Up / Grid tabs, thumbnails, "None" first); its `setListener` reports the chosen id.

Stickers follow every tracked face's position, size, tilt and head turn (parts on the far side squash and fade), stay on a reshaped face, and fade out with tracking. Face paint is painted in MediaPipe's canonical face UV space like the built-in makeup, so it follows expressions and reshape. Stickers are animated: springy ears and crowns, wiggles and glints, particles (petals, snow, confetti, sparks) with glow, and reactions when the mouth opens or the user blinks, smiles, nods or turns the head. Particles stop when the face is lost and finish their life. A grid replaces any face sticker. Stickers are drawn after the colour look and image adjustments, so filters do not tint them. In live pipelines the art is baked off the GL thread, so a new sticker can appear a few frames after it is picked.

## Cost

Everything above runs in one full-resolution GPU pass plus a few tiny passes. Effects you leave at 0 cost nothing. Makeup and retouch regions add one cheap mesh pass each, only when used.
