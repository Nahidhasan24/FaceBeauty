package com.facebeauty;

/**
 * Test landmarks: the canonical UV layout wrapped onto a cylinder (plus a nose bump), turned by a
 * known yaw and roll, scaled and placed in a {@code w x h} image. Normalized, y down, like
 * {@link FaceFrame#faces}.
 */
final class SyntheticFace {

    private SyntheticFace() {
    }

    /**
     * @param yaw     radians, + = nose toward the image right
     * @param rollDeg counter-clockwise degrees as seen upright
     * @param faceW   face width (cheek to cheek) as a fraction of the image width
     * @param mirror  mirror the result left-right (a mirrored camera frame)
     */
    static float[] make(float yaw, float rollDeg, float faceW, float cx, float cy, int w, int h, boolean mirror) {
        float r = StickerPreview.CYLINDER_R;
        float[] lm = new float[478 * 2];
        double roll = Math.toRadians(rollDeg);
        float k = faceW * w / (2f * r); // pixels per UV unit
        for (int i = 0; i < 478; i++) {
            float u, v;
            if (i < FaceMesh.VERTEX_COUNT) {
                u = FaceMesh.UV[2 * i];
                v = FaceMesh.UV[2 * i + 1];
            } else {
                int[] eye = i < 473 ? FaceRegions.RIGHT_EYE : FaceRegions.LEFT_EYE;
                u = 0f;
                v = 0f;
                for (int e : eye) {
                    u += FaceMesh.UV[2 * e];
                    v += FaceMesh.UV[2 * e + 1];
                }
                u /= eye.length;
                v /= eye.length;
            }
            double th = (u - 0.5f) / r;
            double x = r * Math.sin(th);
            double z = r * Math.cos(th);
            // Nose protrudes in front of the cylinder.
            double du = u - 0.5, dv = v - 0.53;
            z += 0.13 * Math.exp(-(du * du / (2 * 0.045 * 0.045) + dv * dv / (2 * 0.09 * 0.09)));
            double xr = x * Math.cos(yaw) + z * Math.sin(yaw);
            double yy = v - 0.53; // y down, centred on the face
            // Roll counter-clockwise as seen upright (y down => negate the angle).
            double px = xr * Math.cos(-roll) - yy * Math.sin(-roll);
            double py = xr * Math.sin(-roll) + yy * Math.cos(-roll);
            float ox = (float) (cx * w + px * k);
            float oy = (float) (cy * h + py * k);
            if (mirror) ox = w - ox;
            lm[2 * i] = ox / w;
            lm[2 * i + 1] = oy / h;
        }
        return lm;
    }
}
