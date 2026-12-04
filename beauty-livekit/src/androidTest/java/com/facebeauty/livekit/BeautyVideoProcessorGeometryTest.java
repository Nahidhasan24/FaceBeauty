package com.facebeauty.livekit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Matrix;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.facebeauty.BeautyConfig;
import com.facebeauty.BeautyParams;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import livekit.org.webrtc.EglBase;
import livekit.org.webrtc.PeerConnectionFactory;
import livekit.org.webrtc.TextureBufferImpl;
import livekit.org.webrtc.ThreadUtils;
import livekit.org.webrtc.VideoFrame;
import livekit.org.webrtc.VideoSink;
import livekit.org.webrtc.YuvConverter;

/**
 * Device test (needs a phone or emulator with GLES): feeds synthetic texture frames through the
 * real {@link BeautyVideoProcessor} and checks the output geometry contract, then measures
 * capture-to-output latency.
 *
 * <p>Input: a 1280x720 GL_TEXTURE_2D with four grey quadrants of different brightness, sent with
 * each WebRTC rotation. Output is compared with the input in buffer space after both are
 * converted to I420 by WebRTC's own YuvConverter, so no GL row-order assumptions are involved.
 *
 * <pre>./gradlew :beauty-livekit:connectedDebugAndroidTest</pre>
 * Benchmark numbers are logged with tag {@code FaceBeautyBench}.
 */
@RunWith(AndroidJUnit4.class)
public class BeautyVideoProcessorGeometryTest {

    private static final String TAG = "FaceBeautyBench";
    private static final int W = 1280;
    private static final int H = 720;
    // Grey levels of the quadrants: top-left, top-right, bottom-left, bottom-right (buffer rows).
    private static final int[] GREY = {230, 160, 90, 20};
    private static final int LUMA_TOLERANCE = 25;

    private Context context;
    private EglBase root;
    private HandlerThread srcThread;
    private Handler srcHandler;
    private EglBase srcEgl;
    private YuvConverter yuv;
    private int texture;
    private BeautyVideoProcessor processor;
    private Activity foreground;

    @Before
    public void setUp() {
        // Some phones freeze a UI-less test process mid-run; see ForegroundActivity. Started per
        // test: the runner finishes leftover activities when each test starts.
        foreground = ForegroundActivity.start();
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        // WebRTC's native code (I420 conversion below); LiveKit normally loads it when a Room is made.
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context)
                .createInitializationOptions());
        root = EglBase.create();
        srcThread = new HandlerThread("TestSource");
        srcThread.start();
        srcHandler = new Handler(srcThread.getLooper());
        ThreadUtils.invokeAtFrontUninterruptibly(srcHandler, () -> {
            srcEgl = EglBase.create(root.getEglBaseContext(), EglBase.CONFIG_PIXEL_BUFFER);
            srcEgl.createDummyPbufferSurface();
            srcEgl.makeCurrent();
            texture = quadrantTexture();
            yuv = new YuvConverter();
        });
        processor = new BeautyVideoProcessor(context, root, BeautyConfig.forTier(BeautyConfig.Tier.LOW));
    }

    @After
    public void tearDown() {
        if (processor != null) processor.dispose();
        ThreadUtils.invokeAtFrontUninterruptibly(srcHandler, () -> {
            GLES20.glDeleteTextures(1, new int[]{texture}, 0);
            yuv.release();
            srcEgl.release();
        });
        srcThread.quitSafely();
        root.release();
        foreground.finish();
    }

    @Test
    public void processedFramesKeepCameraBufferGeometryForEveryRotation() throws Exception {
        processor.setParams(BeautyParams.none());
        processor.setEnabled(true);
        for (int rot : new int[]{0, 90, 180, 270}) {
            Capture cap = run(rot, 20, false);
            assertTrue("no output frames for rotation " + rot, cap.frames > 0);
            assertEquals("width rot=" + rot, W, cap.lastWidth);
            assertEquals("height rot=" + rot, H, cap.lastHeight);
            assertEquals("rotation", rot, cap.lastRotation);
            assertQuadrantsMatchInput(cap.lastLuma, "rot=" + rot);
        }
    }

    @Test
    public void togglingTheEffectNeverChangesGeometry() throws Exception {
        processor.setParams(BeautyParams.none());
        Capture cap = run(270, 40, true);
        assertTrue(cap.frames > 0);
        assertEquals("every frame keeps one geometry", 1, cap.geometries.size());
        assertTrue(cap.geometries.contains(W + "x" + H + "@270"));
    }

    @Test
    public void legacyModeStillOutputsUprightFrames() throws Exception {
        processor.setPreserveOrientation(false);
        processor.setParams(BeautyParams.none());
        processor.setEnabled(true);
        Capture cap = run(90, 20, false);
        assertTrue(cap.frames > 0);
        assertEquals(H, cap.lastWidth);
        assertEquals(W, cap.lastHeight);
        assertEquals(0, cap.lastRotation);
    }

    /** Not a pass/fail perf gate: logs p50/p95/p99 so devices can be compared before/after. */
    @Test
    public void benchmarkCaptureToOutputLatency() throws Exception {
        processor.setParams(BeautyParams.natural());
        processor.setEnabled(true);
        run(270, 30, false); // warm-up: shaders, FBOs, model load
        Capture cap = run(270, 300, false);
        List<Long> lat = new ArrayList<>(cap.latenciesNs);
        Collections.sort(lat);
        assertTrue("frames delivered", !lat.isEmpty());
        Log.i(TAG, String.format(Locale.US,
                "%dx%d natural(): sent=%d delivered=%d p50=%.1fms p95=%.1fms p99=%.1fms "
                        + "glFrame=%.1fms outFps=%.1f inFps=%.1f",
                W, H, 300, lat.size(), pct(lat, 50), pct(lat, 95), pct(lat, 99),
                processor.getFrameMs(), processor.getFps(), processor.getInputFps()));
    }

    // ------------------------------------------------------------------ helpers

    private static final class Capture {
        volatile int frames;
        volatile int lastWidth;
        volatile int lastHeight;
        volatile int lastRotation;
        volatile int[] lastLuma;
        final java.util.Set<String> geometries = ConcurrentHashMap.newKeySet();
        final List<Long> latenciesNs = Collections.synchronizedList(new ArrayList<>());
    }

    /** Sends {@code count} frames at ~30 fps with {@code rotation}; optionally toggles the effect. */
    private Capture run(int rotation, int count, boolean toggle) throws InterruptedException {
        Capture cap = new Capture();
        ConcurrentHashMap<Long, Long> sentAt = new ConcurrentHashMap<>();
        VideoSink sink = frame -> {
            VideoFrame.Buffer b = frame.getBuffer();
            cap.lastWidth = b.getWidth();
            cap.lastHeight = b.getHeight();
            cap.lastRotation = frame.getRotation();
            cap.geometries.add(b.getWidth() + "x" + b.getHeight() + "@" + frame.getRotation());
            Long t = sentAt.remove(frame.getTimestampNs());
            if (t != null) cap.latenciesNs.add(SystemClock.elapsedRealtimeNanos() - t);
            if (cap.frames % 5 == 0) cap.lastLuma = quadrantLuma(b);
            cap.frames++;
        };
        processor.setSink(sink);
        processor.onCapturerStarted(true);
        for (int i = 0; i < count; i++) {
            if (toggle) processor.setEnabled(i % 2 == 0);
            long ts = SystemClock.elapsedRealtimeNanos();
            sentAt.put(ts, ts);
            VideoFrame f = new VideoFrame(inputBuffer(), rotation, ts);
            processor.onFrameCaptured(f);
            f.release();
            Thread.sleep(33);
        }
        Thread.sleep(600); // > maxSyncDelayMs: let queued frames drain
        processor.onCapturerStopped();
        processor.setSink(null);
        return cap;
    }

    private TextureBufferImpl inputBuffer() {
        return new TextureBufferImpl(W, H, VideoFrame.TextureBuffer.Type.RGB, texture, new Matrix(),
                srcHandler, yuv, null);
    }

    /** Mean luma of the centre half of each quadrant (buffer space), via WebRTC's I420 path. */
    private static int[] quadrantLuma(VideoFrame.Buffer buffer) {
        VideoFrame.I420Buffer i420 = buffer.toI420();
        try {
            int w = i420.getWidth(), h = i420.getHeight();
            ByteBuffer y = i420.getDataY();
            int stride = i420.getStrideY();
            int[] out = new int[4];
            for (int q = 0; q < 4; q++) {
                int x0 = (q % 2) * w / 2 + w / 8, y0 = (q / 2) * h / 2 + h / 8;
                long sum = 0;
                int n = 0;
                for (int yy = y0; yy < y0 + h / 4; yy += 4) {
                    for (int xx = x0; xx < x0 + w / 4; xx += 4) {
                        sum += y.get(yy * stride + xx) & 0xff;
                        n++;
                    }
                }
                out[q] = (int) (sum / Math.max(1, n));
            }
            return out;
        } finally {
            i420.release();
        }
    }

    private void assertQuadrantsMatchInput(int[] outLuma, String what) throws Exception {
        assertTrue("captured luma " + what, outLuma != null);
        int[][] in = new int[1][];
        CountDownLatch done = new CountDownLatch(1);
        srcHandler.post(() -> {
            TextureBufferImpl b = inputBuffer();
            in[0] = quadrantLuma(b);
            b.release();
            done.countDown();
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        for (int q = 0; q < 4; q++) {
            assertTrue(String.format(Locale.US, "%s quadrant %d: in=%d out=%d", what, q, in[0][q], outLuma[q]),
                    Math.abs(in[0][q] - outLuma[q]) <= LUMA_TOLERANCE);
        }
    }

    private static int quadrantTexture() {
        ByteBuffer px = ByteBuffer.allocateDirect(W * H * 4).order(ByteOrder.nativeOrder());
        for (int row = 0; row < H; row++) {
            for (int col = 0; col < W; col++) {
                int g = GREY[(row < H / 2 ? 0 : 2) + (col < W / 2 ? 0 : 1)];
                px.put((byte) g).put((byte) g).put((byte) g).put((byte) 255);
            }
        }
        px.flip();
        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, W, H, 0, GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE, px);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        GLES20.glFinish();
        return id[0];
    }

    private static double pct(List<Long> sorted, int p) {
        int i = Math.min(sorted.size() - 1, (int) Math.ceil(p / 100.0 * sorted.size()) - 1);
        return sorted.get(Math.max(0, i)) / 1e6;
    }
}
