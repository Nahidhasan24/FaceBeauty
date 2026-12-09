# Changelog

## Unreleased

* Changed: a brighter, cleaner default look, closer to the live-streaming beauty SDKs. Measured on the same frames against a reference recording (HB Live), the old default was flat and hazy: whitening lifted the whole frame (hair and background as much as the face), skin stayed yellow-grey, and smoothing softened the eyes too.
  * `whitening` is new: a mid-tone lift that keeps blacks deep (hair, eyes, shadows) and reaches further into shaded skin, skin chroma toward a clean pink-white within a band that keeps brown skin rich (no ashy grey, no orange), and a soft glow on the skin's highlights. Darker-than-surroundings features (brow hairs, nostrils) are left alone. Whiten 33 -> 100 now lifts skin L* by about 6 (was 8-14) and hair and background by 2-5 (was 8-15), like the reference.
  * `smoothing` is stronger and wider (four extra taps of the low-res mean; edges kept), puts back a little pore texture, and gives the face's features (eyes, brows, lips, hair near the face) local clarity, so smoother skin comes with crisper eyes: eye detail at the live default is up 25-45 % where it used to drop 5-10 %.
  * The live default filter is Pink 6 at 70 (was 40): `BeautyCatalog.LIVE_DEFAULT_FILTER_STRENGTH`. Other filters still start at 40.
  * The skin uniforms come from one pure function, `BeautyRenderer.skinLook` (tested in `SkinLookTest`). Composite cost: about +10 % on a desktop GPU, no extra pass; not yet measured on a phone.

## 1.4.0

* Faster: the `BeautyGLView` preview now runs at the camera's frame rate whatever the speed of the landmark model. Before, each frame waited for its own landmarks, so on a Helio G85 (model 55-100 ms) the preview ran at the model's rate, 11-20 fps with a moving face. Now one frame is drawn per camera frame, a constant few frames behind the camera (the measured landmark latency rounded up, at most `BeautyConfig.maxPreviewDelayMs`, new, 150 ms): frames the model saw get their own landmarks, the others interpolated or, if the next detection is late, extrapolated for at most 120 ms. Measured on the vivo Y17s with a talking-head video: 30 fps for every look (was 11-22), lip/eyelid points within 0.1-0.5 px median of the real landmarks (5-8 px at the 90th percentile). New `SyncedBeautyRenderer.drainPreview`, `pollTracker`, `getPreviewDelayFrames`, `getLandmarkLatencyMs`, `takeAlignmentStats`; `BeautyGLView.getStats()`.
* Changed: video pipelines (`drain`) extrapolate the newest landmarks along the face's motion when a frame waited `maxSyncDelayMs` for its own, instead of reusing them as they are. The still-face check (`stillFaceDriftPx`) now also looks at the largest lip and eyelid movement, so talking and blinking count as motion. The landmark jitter filter in synced pipelines reacts faster to motion onset.
* Faster: new landmarks no longer redraw the screen in `BeautyGLView` (one full-screen pass and buffer swap saved per detection), and the model gets the next frame a few ms after the GPU copy finishes instead of at the next camera frame (also in `BeautyVideoProcessor`).
* New: `BeautyConfig.detectionHintMs` / `renderHintMs`: Android 12+ performance hints (`PerformanceHintManager`) for the model's threads and the GL thread, on devices that support them. `GpuPassTimer` (diagnostics): per-pass GPU time.

* New: live panel **Makeup** and **Image** tabs. The live panel now has five tabs, **Skin / Reshape / Makeup / Filter / Image**, and still opens on Skin. Makeup: the 11 makeup looks as round swatches (a painted eye and lips in the look's colours), one look at a time; the slider is its strength (a first tap gives 80) and the tab's reset button removes the makeup. Image: Brightness, Contrast, Saturation and Warmth, two-way sliders (-100..100, 0 = off).
* New: `MakeupLook`, 11 ready-made makeup looks: `NUDE`, `SOFT_PINK`, `CORAL`, `KAJAL`, `DOE_EYES`, `PARTY`, `SMOKY`, `BERRY`, `BRIDAL`, and for men `GROOMED` and `SHARP` (`forMen`). Unlike `HeroFilter`, a look sets only lips, gloss, blush, eyeshadow, eyeliner, lashes, lenses and brows, so it goes on top of the user's skin, reshape and filter. `apply(params, intensity)`, `intensityIn(params)`, `MakeupLook.of(params)`, `find(id)`, `clear(params)`. `BeautyParams.makeupLook` / `makeupIntensity` record the look, saved in JSON (`makeupLook`).
* New: `BeautyParams.tan`, a sun-kissed tan on skin only (warmer, golden-brown, about 10 % deeper; the neck follows like whitening). The live Skin tab has **Tan** after Ruddy (100 = `tan` 0.8), and the full panel's Skin tab has it too.
* New: image adjustments over the whole frame, after the colour look: `BeautyParams.brightness` (gamma curve), `contrast` (S-curve), `saturation` (extra colour goes mostly to dull pixels and less to skin, so faces never turn orange) and `warmth` (mid-tones only, blacks and whites stay neutral). All -1..1 with 0 = unchanged; none clips. `clearImage()` resets them.
* New: **brows**. `BeautyParams.brows` / `browColor` fill sparse brows and define the shape with a soft powder (denser along the lower edge, feathered tail) while the real hairs stay visible; palette `BeautyCatalog.BROW_COLORS` (black-brown, dark brown (default), brown, soft brown, grey-black). `browLift` (±) lowers or raises the brows without moving the eyes. Every `MakeupLook` and `HeroFilter` now fills the brows; the men's looks `GROOMED` and `SHARP` are mostly groomed, filled brows.
* New: **blemish / acne removal**, `BeautyParams.blemish`. Removes isolated small dark or red spots, measured against the local skin brightness so it works the same on brown skin. Pores, fine texture, eyes, brows, lips, nostrils and hair are untouched, moles stay at low strength, and a bindi between the brows is always kept. Runs inside the existing composite pass (no extra pass); background pixels pay nothing.
* New: **AR stickers**, `BeautyParams.sticker` (an id from `Stickers`, or null; kept by copy, lerp and JSON as `sticker`). 27 stickers in five categories: Cute (kitty, bunny, teddy, flower crown, hearts, stars), Funny (glasses, mustache, clown, piggy, doggy with a tongue when the mouth opens), Magic (Love Burst, Angel, Butterfly, Sakura, Snow, Party, Neon, Fire: particle and glow effects), Make Up face paint on the face mesh (freckles, glitter, bindi, Bangladesh flag, whiskers), and Grid (2x2, 3x3, mirror split). All art is drawn in code, no image assets. Stickers follow each face's position, size, tilt and head turn, stay on a reshaped face and fade with tracking, in the GL view, LiveKit (rotated output included) and still images. `Stickers.all()` / `of(category)` / `find(id)` / `thumbnail(id, px)`, and a ready-made picker, `StickerPanelView`. The sample app has a Stickers button. `tools/sticker-preview` draws the art off-device; its `anim synth|real|bench|trig` modes render animated previews and per-frame CPU timings.
* New: stickers move. Spring physics on ears, crowns and hair, wiggles, glints and flip-book frames, and reactions to mouth open, blink, smile, nod and head turn (debounced detectors with adaptive baselines). A particle system (fixed pool of 150 per face, deterministic, frame-rate independent, stops emitting when the face is lost) adds petals, snow, confetti, sparks, hearts and embers. Glow uses baked light sprites in the same draw call, so there is no extra draw call and no bloom pass. Glitter, Bindi and Flag face paints shimmer.
* New: catalog items `blemish` (Skin), `brow_lift` (Reshape), `brows` (Makeup, with colours); live panel **Acne** (after Fine smooth) and **Brows** in Skin, **Brow lift** in Reshape.
* New: `BeautyCatalog.Category.LIVE_MAKEUP`, `LIVE_IMAGE` (not in the full panel), and items `live_tan`, `tan`, `live_brightness`, `live_contrast`, `live_saturation`, `live_warmth` and one per `MakeupLook` id (`makeup_nude` ... `makeup_sharp`).
* Changed: **makeup follows the real face**. Lipstick, eyeliner, lashes, eyeshadow, blush and brows are now decided per pixel from each frame inside soft landmark regions, instead of being painted from the landmarks, so the colour stays on the actual lips and lash line when tracking is a few pixels off or a frame or two late. Lipstick is a tint that keeps the lip's own shading, and gloss boosts the lip's own highlights. Liner and lashes darken and thicken the real lash line (no painted wing or lash strands). Eyeshadow is a soft lid tint; brow powder only lands on real brow hair. The makeup region map is computed analytically (no Canvas painting at start-up) and drawn at half resolution; no new texture units. The public API is unchanged.
* Docs: README before/after of the makeup looks, Tan and Brows (`docs/images/makeup-before-after.jpg`) and an animated sticker demo (`docs/images/stickers.webp`), rendered on a phone from the Pexels clips; steps in `tools/live-demo`.
* Sample: `VideoLiveActivity` runs the live pipeline on a video instead of the camera (the "Video" button, or scripted over adb with per-look frame rates and captures); `DemoRenderActivity --es looks` also takes `TestLooks` names (makeup looks, tan, stickers).
* Changed: `clearSkin()` also turns off `tan` and `blemish`; `clearMakeup()` also turns off `brows` and forgets the makeup look; `clearReshape()` also resets `browLift`.
* Changed: the renderer accepts 48 warp ops (was 40), for the brow lift. The brow mask is one extra small map drawn only while `brows` > 0; the composite now uses all 8 texture units GLES2 guarantees. `BeautyCatalog.liveDefaults()` is unchanged.

## 1.3.1

* Docs: live panel screenshot (`docs/images/live-panel.webp`) in the README and the effect-selector guide. The sample's `DemoRenderActivity --es panel <image>` shows the live panel over a still photo instead of the camera.
* Tests (`beauty-livekit`): the device test no longer hangs on phones that freeze background apps during instrumentation (vivo's `fast_freezer`: every thread parked in `do_freezer_trap`, about a minute into the run, with no error). Each test now keeps a small activity in the foreground (`ForegroundActivity`).

## 1.3.0

* Fixed (`beauty-livekit`): `BeautyVideoProcessor` lost frames while the face moved (measured on a Helio G85: 24 fps in, 19–22 fps out; worse with a busy encoder). When a slow landmark result landed, every frame waiting for it was drawn at once; the output SurfaceTexture holds one queued frame, so all but the last of that burst were dropped, and the long burst also made the processor drop camera frames. Frames now go out one at a time, each after the consumer has taken the previous one (new `SyncedBeautyRenderer.drain(target, out, force, max)`). Same test after the fix: 30 fps in, 30 fps out, with a moving face and an encoder-like consumer.
* Changed: `BeautyPanelView` now opens in **live mode** (`Mode.LIVE`) with `BeautyCatalog.liveDefaults()` (Fine smooth 70, Whiten 30 overall, Ruddy 35, Pink 6 at 40). Read it with `panel.getParams()` to start the renderer with the same look. The 1.2.0 simple panel is `setMode(Mode.SIMPLE)`.
* New: **live panel**, `BeautyPanelView.Mode.LIVE`. The three-tab beauty panel of live-streaming apps: a red strength slider with a value bubble floating above a black sheet, **Skin / Reshape / Filter** tabs, Recover (whole look) and a per-tab reset button, round effect buttons with a dot on effects that are on, and filter thumbnails. Skin: Fine smooth, Whiten (Overall / Skin), Ruddy, Clarity, Face 3D, Eye brighten, Tooth whiten, Dark circles, Wrinkles. Reshape: Cheek thin, V face, Cheek small, Cheekbones, Eye enlarge, Chin, Forehead, Nose thin, Nose long, Mouth, Eye space. Starts from (and Recover restores) `BeautyCatalog.liveDefaults()`. `setFilterPreview(bitmap)` sets the image the thumbnails are made from.
* New: `ColorFilters`, 63 colour filters in ten families (Nature, Grey, Peach, Bright, Pink, Cold tone, Warm tone, Personality, Fresh, Fade). A filter starts at 40 (`DEFAULT_STRENGTH`) and the panel remembers each filter's strength.
* New: `ColorGrade.curveR` / `curveG` / `curveB`, per-channel tone curves (monotone cubic), saved in JSON and blended by `ColorGrade.lerp`. `ColorGrade.applyTo(Bitmap, strength)` renders a preview.
* New: `BeautyParams.whiteningOverall`: whitening on skin only (0, default) or the whole frame (1).
* New: `BeautyCatalog.Category.LIVE_SKIN`, `LIVE_RESHAPE`, `FILTER`, plus `LIVE_WHITEN`, `FILTER_ORIGIN`, `LIVE_DEFAULT_FILTER`. The full panel does not show them.
* `BeautyPanelView.setMode`: if the params were never changed (by the user or `setParams`), switching modes also switches to the new mode's starting look and tells the listener.
* Docs: live panel demo (`docs/images/live-filters.webp`, `docs/media/live-filters-demo.mp4`) on a Bangladeshi woman and man, with the steps to remake it in `tools/live-demo`. The sample's `DemoRenderActivity` renders `live_beauty` and `live_filter_<id>` looks.
* Sample: GPU and LiveKit-pipeline benchmarks on a real face (`DemoRenderActivity --es bench` / `--es pipeline`), see [Troubleshooting](docs/troubleshooting.md#low-frame-rate-indoors-1015-fps).

## 1.2.0

* Changed: `BeautyPanelView` now opens in a **simple mode** by default (`BeautyPanelView.Mode.SIMPLE`): Beauty Level (0-100, moves every effect together) plus Smooth Skin, Skin Tone, Face Slim, Big Eyes, Nose Slim, Bright Eyes and Teeth Whitening. Each slider is capped so 100 stays natural, and ↺ restores Beauty Level 60 with everything else off. The previous tabbed panel is `setMode(Mode.FULL)`. New: `BeautyCatalog.Category.SIMPLE`, `BeautyCatalog.beautyLevel` / `applyBeautyLevel` / `beautyLevelOf`, `BEAUTY_LEVEL`, `DEFAULT_BEAUTY_LEVEL`.
* Fixed (`beauty-livekit`): `BeautyVideoProcessor` frame geometry. Processed frames now keep the camera frame's buffer size and rotation, the same as pass-through frames, instead of being pre-rotated upright with rotation 0. Turning an effect on or off, or hold-to-compare, no longer changes the encoder input size (no hardware-encoder re-initialisation), and simulcast layer widths stay 16-aligned (1280/640/320 instead of 720/360/180 for a 1280x720 camera). Opt out with `setPreserveOrientation(false)`. No extra GPU pass: the rotation is applied in the final draw (`BeautyRenderer.Target.rotation`).
* Fixed (`beauty-livekit`): the pass-through path could throw a `NullPointerException` if the sink was cleared mid-frame.
* Fixed (`beauty-livekit`): `dispose()` waits at most 2 s for the GL thread instead of indefinitely (it runs on the main thread at room exit); a pending frame is released exactly once.
* Faster: no per-frame allocations in the synced pipeline's landmark interpolation (`LandmarkInterpolator`), the processor's texture matrix, or its frame hand-off.
* New: `BeautyRenderer.Target.rotation` (0/90/180/270) for writing into sensor-oriented targets.
* Tests: JVM unit tests (placement math, rotation contract, interpolation reuse, frame geometry) and a device test, `BeautyVideoProcessorGeometryTest` (`./gradlew :beauty-livekit:connectedDebugAndroidTest`), which checks the output geometry for every rotation and logs capture-to-output latency p50/p95/p99.

## 1.1.0

* New: `HeroFilter`, five complete looks tuned for South Asian (Bangladeshi) taste and skin tones: `EVERYDAY`, `FAIR_GLOW`, `KAJAL`, `EID_GLAM`, `BRIDAL`. `HeroFilter.BRIDAL.params()` gives the full look and `params(0.6f)` a weaker one.
* New: chainable feature sets on `BeautyParams`: `skinWhite`, `noseSet`, `eyeSet`, `lipsNatural`, `faceSet` (V-line).
* New: helpers `withIntensity`, `BeautyParams.lerp`, `clearSkin` / `clearReshape` / `clearMakeup` / `clearFilter`, `toJson` / `BeautyParams.fromJson`, and `ColorGrade.lerp`.
* New: `BeautyParams.preset` / `presetIntensity` record which hero filter a look came from.
* Faster: the `BeautyGLView` preview renders only the newest ready frame (new `SyncedBeautyRenderer.drainLatest`). Before, every queued frame was fully rendered when landmarks arrived, but only the last one was shown.
* Faster: no landmark wait while the face is nearly still (`BeautyConfig.stillFaceDriftPx`, default 3 px), and the model runs at `stillDetectionFps` (default 15) until the face moves. This cuts preview delay, CPU load and heat.
* Faster: the detection readback in the synced pipeline is asynchronous on GLES3 (PBO + fence) instead of a blocking `glReadPixels`.
* Faster: the colour look is no longer re-keyed with `String.format` on every frame, and live pipelines bake a new LUT on a worker thread, so dragging a look or intensity slider no longer stutters.
* Faster: the composite shader skips the skin classifier, whitening, skin tone and the deviation fetch outside the face.
* Better look: whitening lifts lightness and keeps hue and chroma, so brown and olive skin brightens without going grey or ashy.
* Better look: smoothing puts back a little pore-scale texture (clamped, so blemishes stay removed) instead of leaving skin plastic.
* `BeautyPanelView`: new first tab, **Beauty**, with the hero filters and feature sets. The panel now opens on it, and the tab strip scrolls on narrow screens. `BeautyCatalog.Category.HERO` and `Item.isHero()` were added for custom UIs.

## 1.0.1

* Fixed: with lashes enabled, or with smile lines plus any makeup, the whole face rendered dark. The mesh pass forced alpha to 1, and alpha is the lashes / smile-line layer.
* Fixed: coloured lenses left a thin colour line on closed eyelids. Lenses now fade out as the eye closes.
* New: `BeautyImageProcessor.processVideoFrame(bitmap, params, timestampMs)` beautifies recorded video frame by frame, with face tracking and jitter filtering for steady results.
* New: `BeautyLiveKit` (beauty-livekit). Java-friendly `createCameraTrack`, `connect` and `publish` for LiveKit's Kotlin-first API, plus Java examples in every guide and a Java sample screen (`LiveKitJavaActivity`).
* README: demo animation, gallery and selector screenshot.

## 1.0.0

First release.

* Skin: smoothing (fast guided filter), whitening, skin tone, rosy, clarity, dark circles, smile lines, highlight, neck matching.
* Reshape: big eyes, slim face, small face, V chin, chin length, cheekbones, forehead, slim nose, nose length, mouth size, eye distance.
* Eyes: bright eyes, coloured lenses, lashes, eyeliner, eyeshadow.
* Makeup: lipstick with gloss, blush, teeth whitening. Makeup is drawn on the tracked face mesh.
* Filters: 11 colour looks with matching skin tones, custom `ColorGrade`, and LUT images.
* Frame-accurate rendering (`SyncedBeautyRenderer`) for preview and video.
* `BeautyGLView`, `BeautyImageProcessor`, `BeautyPanelView`, `BeautyCatalog`.
* `beauty-livekit`: `BeautyVideoProcessor` and `BeautyCameraCapturer`.
