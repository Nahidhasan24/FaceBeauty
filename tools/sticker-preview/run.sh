#!/usr/bin/env sh
# Renders the procedural sticker art on the desktop JVM (no phone needed).
# Usage: tools/sticker-preview/run.sh [out-dir] [sticker-id]       PNGs: cells, thumbnails, poses
#        tools/sticker-preview/run.sh anim synth OUT ids           MP4s on a scripted cartoon face
#        tools/sticker-preview/run.sh anim real OUT ids FRAMES LM START COUNT TAG
#                                                                  MP4s on real footage
#        tools/sticker-preview/run.sh anim bench ids               CPU cost per frame
# ids: comma separated sticker ids or "all". anim needs ffmpeg on PATH; landmarks for real
# footage come from tools/sticker-preview/landmarks.py (MediaPipe), frames from ffmpeg
# (FRAMES/frame_0001.png ...).
# Needs JDK 17+ (JAVA_HOME or javac on PATH) and the Android SDK (ANDROID_HOME, or sdk.dir in
# local.properties) for android.jar, which only satisfies the compiler: no Android code runs.
set -e
cd "$(dirname "$0")/../.."
MAIN=com.facebeauty.StickerPreviewTool
if [ "$1" = "anim" ]; then MAIN=com.facebeauty.StickerAnimTool; shift; fi
OUT="${1:-build/sticker-preview}"
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null | sed 's/\\:/:/g; s/\\\\/\//g')}"
JAR="$(ls "$SDK"/platforms/android-*/android.jar | sort -V | tail -1)"
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
SRC=beauty/src/main/java/com/facebeauty
CLS=build/sticker-preview-classes
rm -rf "$CLS" && mkdir -p "$CLS"
"$JAVAC" -nowarn -d "$CLS" -cp "$JAR" \
  "$SRC"/StickerBrush.java "$SRC"/StickerSpec.java "$SRC"/StickerArt.java "$SRC"/StickerMath.java \
  "$SRC"/StickerPreview.java "$SRC"/Stickers.java "$SRC"/CanvasBrush.java "$SRC"/FaceMesh.java \
  "$SRC"/FaceRegions.java "$SRC"/StickerScene.java "$SRC"/StickerParticles.java \
  "$SRC"/StickerTriggers.java "$SRC"/LandmarkSmoother.java \
  beauty/src/test/java/com/facebeauty/SyntheticFace.java \
  tools/sticker-preview/src/com/facebeauty/*.java
SEP=":"; case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) SEP=";";; esac
if [ "$MAIN" = com.facebeauty.StickerPreviewTool ]; then
  "$JAVA" -cp "$CLS$SEP$JAR" "$MAIN" "$OUT" $2
else
  "$JAVA" -Xmx2g -cp "$CLS$SEP$JAR" "$MAIN" "$@"
fi
