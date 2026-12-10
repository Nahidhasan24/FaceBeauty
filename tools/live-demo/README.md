# Live filters demo

How [`docs/media/live-filters-demo.mp4`](../../docs/media/live-filters-demo.mp4) and [`docs/images/live-filters.webp`](../../docs/images/live-filters.webp) were made. Every filtered frame comes from the library on a phone; this folder only adds labels and transitions.

**Source clips** (Pexels, free to use and modify, [Pexels license](https://www.pexels.com/license/)):

| Clip | Creator | Used |
|---|---|---|
| `bd_f`: [Elegant Bengali Woman in Traditional Saree Outdoors](https://www.pexels.com/video/elegant-bengali-woman-in-traditional-saree-outdoors-40290378/) | Capture Point (Dhaka) | 13.0–18.0 s, crop 720x1280 at (220, 100) |
| `bd_m`: [Young Man in Traditional Attire in Green Forest](https://www.pexels.com/video/young-man-in-traditional-attire-in-green-forest-35203853/) | Mahadi Hassan Molla (Gazipur) | whole clip, crop 608x1080 at (586, 0) |

**1. Frames**

```sh
ffmpeg -ss 13 -t 5 -i 40290378.mp4 -vf "crop=720:1280:220:100,fps=25" -start_number 0 frames/bd_f/%03d.png
ffmpeg -i 35203853.mp4 -vf "crop=608:1080:586:0,fps=25" -start_number 0 frames/bd_m/%03d.png
```

**2. Render on the phone** with the sample app's [`DemoRenderActivity`](../../app/src/main/java/com/facebeauty/sample/DemoRenderActivity.kt). `live_beauty` is `BeautyCatalog.liveDefaults()` (the live panel's starting look); `live_filter_<id>` is that plus one `ColorFilters` filter at 80.

```sh
adb push frames/bd_f frames/bd_m /data/local/tmp/
adb shell "run-as com.facebeauty.sample sh -c 'mkdir -p files/demo && cp -r /data/local/tmp/bd_f /data/local/tmp/bd_m files/demo/'"
adb shell am start -n com.facebeauty.sample/.DemoRenderActivity --es clips bd_f,bd_m \
  --es looks live_beauty,live_filter_pink6,live_filter_peach2,live_filter_bright3,live_filter_cold4,live_filter_pers1,live_filter_warm1,live_filter_fade2,live_filter_nature2,live_filter_fresh1
# wait for "DONE" in: adb logcat -s FaceBeautyDemo
adb exec-out run-as com.facebeauty.sample tar -C files/out -cf - bd_f bd_m > renders.tar
mkdir renders && tar -C renders -xf renders.tar
```

**3. Compose** (Pillow + ffmpeg). [`plan.json`](plan.json) lists the filters per person and the closing grid.

```sh
python compose.py frames renders demo.mp4 plan.json
ffmpeg -i demo.mp4 -c:v libx264 -preset veryslow -crf 26 -pix_fmt yuv420p -movflags +faststart live-filters-demo.mp4
ffmpeg -i demo.mp4 -filter_complex "[0]trim=2.2:9.5,setpts=PTS-STARTPTS[a];[0]trim=16.68:21.08,setpts=PTS-STARTPTS[b];[a][b]concat=n=2:v=1,fps=25,scale=300:-2:flags=lanczos[v]" -map "[v]" -c:v libwebp -q:v 45 -compression_level 6 -loop 0 live-filters.webp
```

**Makeup and stickers** ([`docs/images/makeup-before-after.jpg`](../../docs/images/makeup-before-after.jpg), [`docs/images/stickers.webp`](../../docs/images/stickers.webp)): `--es looks` also takes the sample's `TestLooks` names (`none`, `tan`, `makeup_party`, `sticker_cat`...).

```sh
adb shell am start -n com.facebeauty.sample/.DemoRenderActivity --es clips bd_f,bd_m   --es looks none,default,tan,smooth_whiten,brow_up,makeup_soft_pink,makeup_party,makeup_bridal,makeup_smoky,makeup_groomed,sticker_angel_halo,sticker_fire_aura,sticker_snowfall,sticker_cat,sticker_butterflies,sticker_love_burst
```

The before/after grid is frame 060 of each clip, face crops 320x400 at (215, 300) for `bd_f` and (150, 120) for `bd_m`, scaled to 240x300. The sticker animation is every second frame of `bd_f` (Fire: `bd_m`), cropped to the head, 3x2 tiles of 210x276, 80 ms a frame, WebP quality 55.

**Panel screenshots** ([`docs/images/live-panel.webp`](../../docs/images/live-panel.webp)): the sample app shows the live panel over a still frame instead of the camera, re-rendering it on every change, with filter thumbnails made from the same face.

```sh
adb shell am start -n com.facebeauty.sample/.DemoRenderActivity --es panel demo/bd_f/060.png
adb shell am start -n com.facebeauty.sample/.DemoRenderActivity --es panel demo/bd_f/060.png --es tab FILTER
adb shell screencap -p /sdcard/panel.png && adb pull /sdcard/panel.png
```

The two screenshots were cropped (status bar and screen edges), scaled to 360 px wide and placed side by side.
