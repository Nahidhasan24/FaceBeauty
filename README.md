# FaceBeauty

[![](https://jitpack.io/v/Nahidhasan24/FaceBeauty.svg)](https://jitpack.io/#Nahidhasan24/FaceBeauty)

Real-time, on-device face beautification for Android: skin retouch, face reshape, makeup, eye effects and colour filters, similar to Snapchat or TikTok beauty. It is built for **low-end phones** and **live video**, with a drop-in [LiveKit](https://livekit.io) integration.

<p align="center"><img src="docs/images/hero.webp" width="640" alt="Original video next to FaceBeauty looks: Natural, White, Golden, Glam makeup, Lenses and lashes, Reshape"></p>

* **On-device.** Nothing leaves the phone. MediaPipe's 478-point face landmarks run on the CPU; every effect is a GPU shader.
* **Fast on budget hardware.** Measured on a Helio G85 / Mali-G52 phone (vivo Y17s): a 30 fps live preview with every look, makeup and sticker, and about 12–19 ms of GPU per 720p frame.
* **Stays on the face.** Makeup is decided per pixel from each frame inside soft landmark regions, and the preview interpolates landmarks between detections, so lipstick and liner stay on the real lips and lash line even when the landmark model (50–100 ms on that phone) is slower than the camera.
* **Ready-made UI.** A TikTok-style effect selector (`BeautyPanelView`), which opens as the Skin / Reshape / Makeup / Filter / Image panel of live-streaming apps (`Mode.LIVE`; `Mode.SIMPLE` and `Mode.FULL` are one call away), or build your own from `BeautyCatalog`.
* **Java and Kotlin.** The library is written in Java. Every example below is shown in both languages, and the **[Java guide](docs/java.md)** walks through every integration in Java.

| Category | Effects |
|---|---|
| Beauty | Hero filters tuned for South Asian taste: Everyday, Fair glow, Kajal, Eid glam, Bridal. Feature sets: Skin white, Nose set, Eye set, Lips natural, Face V-line |
| Filters | 63 live-streaming filters (`ColorFilters`): Nature, Grey, Peach, Bright, Pink, Cold tone, Warm tone, Personality, Fresh, Fade. Looks: Natural, White, Golden, Silky, Glow, Fresh, Rosy, Peach, Milk, Bronze, Mono. Custom LUT images (PNG) |
| Skin | Smooth, Whiten, Skin tone (golden, peach, porcelain, bronze, rosy), Rosy, Tan, Blemish (acne), Clarity, Dark circles, Smile lines, Highlight, Neck match |
| Reshape | Big eyes, Slim face, Small face, V chin, Chin length ±, Cheekbones, Forehead ±, Slim nose, Nose length ±, Mouth ±, Eye distance ±, Brow lift ± |
| Eyes | Bright eyes, Coloured lenses, Lashes, Eyeliner, Eyeshadow, Dark circles |
| Makeup | Lipstick (with gloss), Blush, Eyeshadow, Eyeliner, Lashes, Teeth whitening. 11 makeup looks (`MakeupLook`): Nude, Soft pink, Coral, Kajal, Doe eyes, Party, Smoky, Berry, Bridal; Groomed and Sharp for men |
| Image | Brightness ±, Contrast ±, Saturation ±, Warmth ± (whole frame, after the filter) |
| Stickers | 27 animated AR stickers drawn in code (`Stickers`, picker `StickerPanelView`): Cute (kitty, bunny, teddy, flower crown, hearts, stars), Funny (glasses, mustache, clown, piggy, doggy), Magic particle and glow effects (love burst, angel, butterflies, sakura, snow, party, neon, fire), Make Up face paint (freckles, glitter, bindi, flag, whiskers), Grid (2x2, 3x3, mirror) |

![The same looks on three different faces](docs/images/gallery.jpg)

<p align="center"><img src="docs/images/panel.png" width="480" alt="BeautyPanelView in full mode (setMode(Mode.FULL)), Eyes tab with lens colours"></p>

<sub>Every frame above was rendered by this library (`BeautyImageProcessor.processVideoFrame`) on a Helio G85 phone. Source footage: free stock clips from [Mixkit](https://mixkit.co) ([4756](https://mixkit.co/free-stock-video/girl-smiling-portrait-in-the-library-4756/), [4535](https://mixkit.co/free-stock-video/portrait-of-a-smiling-man-4535/), [4883](https://mixkit.co/free-stock-video/a-girls-face-in-detail-while-smiling-4883/)), used under the Mixkit Stock Video Free License.</sub>

### Live panel: beauty and filters

<p align="center"><img src="docs/images/live-filters.webp" width="300" alt="A Bangladeshi woman and man: original next to the live panel's starting beauty look, and the Pink 6 filter"></p>

<p align="center"><img src="docs/images/live-panel.webp" width="620" alt="BeautyPanelView in live mode, the default: Skin tab with Fine smooth selected, and Filter tab with face thumbnails, Pink 6 selected"></p>

`BeautyPanelView` opens in this live mode: a red strength slider over the preview, **Skin / Reshape / Makeup / Filter / Image** tabs, Recover, and filter thumbnails made from your own image (`setFilterPreview`). Makeup holds 11 one-tap [makeup looks](docs/effects.md#makeup-looks) (two for men) that go on top of the skin and filter; Image has Brightness, Contrast, Saturation and Warmth. The screenshots, from before the Makeup and Image tabs, are the sample app (`DemoRenderActivity --es panel <image>`, see [`tools/live-demo`](tools/live-demo/README.md)) on a still frame of the clip below.

The live panel's starting look (`BeautyCatalog.liveDefaults()`: Fine smooth, Whiten, Ruddy) and its filters, rendered on a phone. **[Full 33-second video (MP4)](docs/media/live-filters-demo.mp4)**: Pink 6, Peach 2, Bright 3, Cold tone 4, Personality 1, Warm tone 1, Fade 2 on the woman; Nature 2, Bright 3, Cold tone 4, Warm tone 1, Fresh 1, Fade 2 on the man; each filter at 80 on top of the starting look. How it was made: [`tools/live-demo`](tools/live-demo/README.md).

<sub>Source footage: free stock clips from [Pexels](https://www.pexels.com): [Elegant Bengali Woman in Traditional Saree Outdoors](https://www.pexels.com/video/elegant-bengali-woman-in-traditional-saree-outdoors-40290378/) by Capture Point and [Young Man in Traditional Attire in Green Forest](https://www.pexels.com/video/young-man-in-traditional-attire-in-green-forest-35203853/) by Mahadi Hassan Molla, used under the [Pexels license](https://www.pexels.com/license/).</sub>

### Makeup, tan and brow lift

<p align="center"><img src="docs/images/makeup-before-after.jpg" width="720" alt="Original next to Tan and the Soft Pink, Party, Bridal and Smoky makeup looks on a woman; Original next to the live beauty look, Tan, Fine smooth and Whiten at 100, the Groomed look and Brow lift on a man"></p>

Original (left) and the live panel's starting look with one change each: [makeup looks](docs/effects.md#makeup-looks) at 100, Tan, Fine smooth + Whiten at 100 and Brow lift. Lipstick is a tint that keeps the lip's own shading; liner and lashes deepen the real lash line, with no painted strokes.

### AR stickers

<p align="center"><img src="docs/images/stickers.webp" width="480" alt="Animated AR stickers: Angel with a glowing halo and wings, Fire, Snow, Kitty, Butterfly and Love Burst"></p>

[Stickers](docs/effects.md#stickers) move with the face: springy ears, glowing halos, falling snow and hearts, flames. Both images were rendered on a phone from the clips above with `DemoRenderActivity` (see [`tools/live-demo`](tools/live-demo/README.md)).

## Install (JitPack)

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.github.Nahidhasan24.FaceBeauty:beauty:1.4.0")
    // Only for LiveKit video calls (your app provides io.livekit:livekit-android):
    implementation("com.github.Nahidhasan24.FaceBeauty:beauty-livekit:1.4.0")
}

android {
    // Lets the library memory-map the 3.6 MB face model instead of copying it into RAM.
    androidResources { noCompress += "task" }
}
```

Groovy (`settings.gradle` / `app/build.gradle`):

```groovy
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url 'https://jitpack.io' }
    }
}

dependencies {
    implementation 'com.github.Nahidhasan24.FaceBeauty:beauty:1.4.0'
    implementation 'com.github.Nahidhasan24.FaceBeauty:beauty-livekit:1.4.0'   // LiveKit only
}

android {
    androidResources { noCompress 'task' }
}
```

Requirements: `minSdk 24`, OpenGL ES 2.0+, camera permission. The face model ships inside the AAR, and R8/ProGuard rules are applied automatically.

## Quick start: LiveKit video call

**Kotlin**

```kotlin
val beauty = BeautyVideoProcessor(context, room.lkObjects.eglBase)
beauty.setParams(BeautyParams.natural())

val track = room.localParticipant.createVideoTrack(
    name = "camera",
    capturer = BeautyCameraCapturer.create(context, /* front = */ true),
    options = LocalVideoTrackOptions(position = CameraPosition.FRONT, captureParams = VideoPreset169.H720.capture),
    videoProcessor = beauty,
)
track.startCapture()
room.localParticipant.publishVideoTrack(track)

// Effect selector bound to the call:
val panel = BeautyPanelView(context)          // opens in live mode (Skin / Reshape / Makeup / Filter / Image)
beauty.setParams(panel.params)               // its starting look
panel.setListener { params -> beauty.setParams(params) }
panel.setCompareListener { original -> beauty.isEnabled = !original }
```

**Java**

LiveKit's API is Kotlin-first (default arguments, `suspend` functions), so `BeautyLiveKit` wraps the calls Java needs:

```java
Room room = LiveKit.INSTANCE.create(getApplicationContext(), new RoomOptions(), new LiveKitOverrides());
BeautyVideoProcessor beauty = new BeautyVideoProcessor(this, room.getLkObjects().getEglBase());
beauty.setParams(BeautyParams.natural());

// Beautified front-camera track (capture starts; local preview works before connecting).
LocalVideoTrack track = BeautyLiveKit.createCameraTrack(this, room, beauty, true, VideoPreset169.H720.getCapture());
track.addRenderer(renderer);                 // after room.initVideoRenderer(renderer)

BeautyLiveKit.connect(room, url, token, new BeautyLiveKit.Callback<Object>() {
    @Override public void onSuccess(Object unused) { BeautyLiveKit.publish(room, track, null); }
    @Override public void onError(Throwable error) { Log.e("Call", "connect failed", error); }
});

// Effect selector bound to the call:
BeautyPanelView panel = new BeautyPanelView(this);   // opens in live mode (Skin / Reshape / Makeup / Filter / Image)
beauty.setParams(panel.getParams());                 // its starting look
panel.setListener(beauty::setParams);
panel.setCompareListener(original -> beauty.setEnabled(!original));
```

A complete Java screen is in [`LiveKitJavaActivity.java`](app/src/main/java/com/facebeauty/sample/LiveKitJavaActivity.java).

## Quick start: camera preview

```xml
<com.facebeauty.BeautyGLView
    android:id="@+id/beautyView"
    android:layout_width="match_parent"
    android:layout_height="match_parent" />
```

**Kotlin**

```kotlin
beautyView.setParams(BeautyParams.glow())
preview.setSurfaceProvider(mainExecutor) { request ->           // CameraX Preview use case
    val res = request.resolution
    beautyView.requestInputSurface(res.width, res.height) { st ->
        val surface = Surface(st)
        request.provideSurface(surface, mainExecutor) {
            surface.release()
            beautyView.releaseInputSurface(st)
        }
    }
}
```

**Java**

```java
beautyView.setParams(BeautyParams.glow());
preview.setSurfaceProvider(mainExecutor, request -> {           // CameraX Preview use case
    Size res = request.getResolution();
    beautyView.requestInputSurface(res.getWidth(), res.getHeight(), st -> {
        Surface surface = new Surface(st);
        request.provideSurface(surface, mainExecutor, result -> {
            surface.release();
            beautyView.releaseInputSurface(st);
        });
    });
});
```

A complete Java camera screen (CameraX, effect panel, capture, photo editing) is in [`MainActivity.java`](app/src/main/java/com/facebeauty/sample/MainActivity.java).

## One-line looks

```kotlin
beautyView.setParams(HeroFilter.BRIDAL.params())                    // EVERYDAY, FAIR_GLOW, KAJAL, EID_GLAM, BRIDAL
beautyView.setParams(HeroFilter.KAJAL.params(0.6f))                 // any look at 60 %

// Build your own from feature sets (each 0..1, chainable):
val mine = BeautyParams.natural().skinWhite(0.7f).noseSet(0.5f).eyeSet(0.6f).lipsNatural(0.5f)

mine.withIntensity(0.5f)                                            // whole look weaker
BeautyParams.lerp(mine, HeroFilter.EID_GLAM.params(), 0.3f)         // blend two looks
prefs.edit().putString("look", mine.toJson()).apply()               // save; BeautyParams.fromJson(...) restores
```

The Java calls are the same. See [Hero filters, feature sets and helpers](docs/effects.md#hero-filters).

## Documentation

| Guide | |
|---|---|
| **[Java guide](docs/java.md)** | **Every integration in Java: camera screen, effect panel, effects, photos and video, LiveKit, custom UI** |
| [Getting started](docs/getting-started.md) | Install, camera preview, photos, lifecycle |
| [LiveKit integration](docs/livekit.md) | Beautify a published camera track, capturer, lifecycle, settings |
| [Effects reference](docs/effects.md) | Every `BeautyParams` field, presets, filters, custom LUTs |
| [Effect selector](docs/effect-selector.md) | `BeautyPanelView` and building your own UI with `BeautyCatalog` |
| [Performance and advanced use](docs/advanced.md) | Device tiers, frame sync, custom GL pipelines, tuning |
| [Troubleshooting](docs/troubleshooting.md) | Common problems and fixes |

A runnable sample is in [`app/`](app): a CameraX preview, the LiveKit pipeline without a server, photo editing, and a model benchmark.

## Modules

| Artifact | Contents |
|---|---|
| `beauty` | Core: `BeautyGLView`, `BeautyImageProcessor`, `BeautyRenderer`, `SyncedBeautyRenderer`, `FaceTracker`, `BeautyParams`, `HeroFilter`, `ColorGrade`, `ColorFilters`, `BeautyConfig`, `BeautyPanelView`, `BeautyCatalog` |
| `beauty-livekit` | `BeautyVideoProcessor` (LiveKit/WebRTC `VideoProcessor`), `BeautyCameraCapturer` |

## License

Apache License 2.0, see [LICENSE](LICENSE). Third-party components (the MediaPipe Face Landmarker model and canonical face mesh, both Apache 2.0) are listed in [NOTICE](NOTICE).
