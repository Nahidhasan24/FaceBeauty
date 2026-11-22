# Changelog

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
