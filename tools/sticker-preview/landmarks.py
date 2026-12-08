"""Runs MediaPipe Face Landmarker over a video and writes 478 normalized landmarks per frame.
Output: little-endian int32 frames, int32 points, then per frame: int32 found, float32[points*2] (x, y)."""
import struct, sys
import cv2, numpy as np
import mediapipe as mp
from mediapipe.tasks import python as mpt
from mediapipe.tasks.python import vision

video, model, out = sys.argv[1], sys.argv[2], sys.argv[3]
opts = vision.FaceLandmarkerOptions(base_options=mpt.BaseOptions(model_asset_path=model),
                                    running_mode=vision.RunningMode.VIDEO, num_faces=1)
lm = vision.FaceLandmarker.create_from_options(opts)
cap = cv2.VideoCapture(video)
fps = cap.get(cv2.CAP_PROP_FPS) or 30
frames = []
i = 0
while True:
    ok, img = cap.read()
    if not ok:
        break
    rgb = cv2.cvtColor(img, cv2.COLOR_BGR2RGB)
    res = lm.detect_for_video(mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb), int(i * 1000 / fps))
    if res.face_landmarks:
        pts = res.face_landmarks[0]
        frames.append((1, np.array([[p.x, p.y] for p in pts], dtype=np.float32).reshape(-1)))
    else:
        frames.append((0, np.zeros(478 * 2, dtype=np.float32)))
    i += 1
with open(out, 'wb') as f:
    f.write(struct.pack('<ii', len(frames), 478))
    for found, a in frames:
        f.write(struct.pack('<i', found))
        f.write(a.astype('<f4').tobytes())
print('frames', len(frames), 'found', sum(fr[0] for fr in frames))
