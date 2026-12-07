# Changelog

## Unreleased

* New: live panel **Makeup** and **Image** tabs. The live panel now has five tabs, **Skin / Reshape / Makeup / Filter / Image**, and still opens on Skin. Makeup: the 11 makeup looks as round swatches (a painted eye and lips in the look's colours), one look at a time; the slider is its strength (a first tap gives 80) and the tab's reset button removes the makeup. Image: Brightness, Contrast, Saturation and Warmth, two-way sliders (-100..100, 0 = off).
* New: `MakeupLook`, 11 ready-made makeup looks: `NUDE`, `SOFT_PINK`, `CORAL`, `KAJAL`, `DOE_EYES`, `PARTY`, `SMOKY`, `BERRY`, `BRIDAL`, and for men `GROOMED` and `SHARP` (`forMen`). Unlike `HeroFilter`, a look sets only lips, gloss, blush, eyeshadow, eyeliner, lashes and lenses, so it goes on top of the user's skin, reshape and filter. `apply(params, intensity)`, `intensityIn(params)`, `MakeupLook.of(params)`, `find(id)`, `clear(params)`. `BeautyParams.makeupLook` / `makeupIntensity` record the look, saved in JSON (`makeupLook`).
* New: `BeautyParams.tan`, a sun-kissed tan on skin only (warmer, golden-brown, about 10 % deeper; the neck follows like whitening). The live Skin tab has **Tan** after Ruddy (100 = `tan` 0.8), and the full panel's Skin tab has it too.
* New: image adjustments over the whole frame, after the colour look: `BeautyParams.brightness` (gamma curve), `contrast` (S-curve), `saturation` (extra colour goes mostly to dull pixels and less to skin, so faces never turn orange) and `warmth` (mid-tones only, blacks and whites stay neutral). All -1..1 with 0 = unchanged; none clips. `clearImage()` resets them.
* New: `BeautyCatalog.Category.LIVE_MAKEUP`, `LIVE_IMAGE` (not in the full panel), and items `live_tan`, `tan`, `live_brightness`, `live_contrast`, `live_saturation`, `live_warmth` and one per `MakeupLook` id (`makeup_nude` ... `makeup_sharp`).
* Changed: `clearSkin()` also turns off `tan`; `clearMakeup()` also forgets the makeup look. `BeautyCatalog.liveDefaults()` is unchanged.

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
