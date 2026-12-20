package io.github.fallmoonxd.bilihdr10;

import static android.opengl.GLES30.*;

import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Device-side test, compiled separately. Only synthetic test clips are supplied. */
public class Probe {
    static void require(boolean v, String step) {
        if (!v)
            throw new IllegalStateException(
                    step
                            + " GL="
                            + Integer.toHexString(glGetError())
                            + " EGL="
                            + Integer.toHexString(EGL14.eglGetError()));
    }

    static int texture(int target) {
        int[] a = {0};
        glGenTextures(1, a, 0);
        glBindTexture(target, a[0]);
        glTexParameteri(target, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(target, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(target, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(target, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        return a[0];
    }

    public static void main(String[] args) {
        try {
            run(args);
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    static void run(String[] args) throws Exception {
        EGLDisplay d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] tmp = {0, 0};
        require(EGL14.eglInitialize(d, tmp, 0, tmp, 1), "initialize");
        int[] opts = {
            EGL14.EGL_RENDERABLE_TYPE,
            64,
            EGL14.EGL_SURFACE_TYPE,
            1,
            EGL14.EGL_RED_SIZE,
            10,
            EGL14.EGL_GREEN_SIZE,
            10,
            EGL14.EGL_BLUE_SIZE,
            10,
            EGL14.EGL_ALPHA_SIZE,
            2,
            EGL14.EGL_NONE
        };
        EGLConfig[] cfg = new EGLConfig[1];
        require(
                EGL14.eglChooseConfig(d, opts, 0, cfg, 0, 1, tmp, 0) && tmp[0] == 1,
                "choose 10 bit pbuffer");
        EGLContext ctx =
                EGL14.eglCreateContext(
                        d, cfg[0], EGL14.EGL_NO_CONTEXT, new int[] {12440, 3, EGL14.EGL_NONE}, 0);
        EGLSurface surf =
                EGL14.eglCreatePbufferSurface(
                        d,
                        cfg[0],
                        new int[] {EGL14.EGL_WIDTH, 640, EGL14.EGL_HEIGHT, 320, EGL14.EGL_NONE},
                        0);
        require(EGL14.eglMakeCurrent(d, surf, surf, ctx), "make current");
        System.err.println(glGetString(GL_RENDERER));
        int ext = texture(0x8d65);
        HandlerThread ht = new HandlerThread("probe-frames");
        ht.start();
        SurfaceTexture st = new SurfaceTexture(ext);
        st.setDefaultBufferSize(640, 320);
        CountDownLatch latch = new CountDownLatch(1);
        st.setOnFrameAvailableListener(s -> latch.countDown(), new Handler(ht.getLooper()));
        Surface input = new Surface(st);
        MediaExtractor demux = new MediaExtractor();
        demux.setDataSource(args[0]);
        demux.selectTrack(0);
        MediaFormat fmt = demux.getTrackFormat(0);
        MediaCodec dec = MediaCodec.createByCodecName("c2.qti.hevc.decoder.low_latency");
        dec.configure(fmt, input, null, 0);
        dec.start();
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean eos = false, presented = false;
        for (int i = 0; i < 120 && !presented; i++) {
            int a = eos ? -1 : dec.dequeueInputBuffer(20000);
            if (a >= 0) {
                int sz = demux.readSampleData(dec.getInputBuffer(a), 0);
                long pts = demux.getSampleTime();
                if (sz < 0) {
                    dec.queueInputBuffer(a, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    eos = true;
                } else {
                    dec.queueInputBuffer(a, 0, sz, pts, 0);
                    demux.advance();
                }
            }
            int n = dec.dequeueOutputBuffer(info, 20000);
            if (n == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED)
                System.err.println(dec.getOutputFormat());
            if (n >= 0) {
                presented = info.size != 0;
                dec.releaseOutputBuffer(n, presented);
            }
        }
        require(presented && latch.await(2, TimeUnit.SECONDS), "decoder output");
        st.updateTexImage();
        System.err.println("input DS=0x" + Integer.toHexString(st.getDataSpace()));
        float[] matrix = new float[16];
        st.getTransformMatrix(matrix);
        int rgb = texture(GL_TEXTURE_2D);
        glTexImage2D(
                GL_TEXTURE_2D,
                0,
                GL_RGB10_A2,
                640,
                320,
                0,
                GL_RGBA,
                GL_UNSIGNED_INT_2_10_10_10_REV,
                null);
        glGenFramebuffers(1, tmp, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, tmp[0]);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, rgb, 0);
        glViewport(0, 0, 640, 320);
        require(glGetError() == 0, "setup inputs");
        PqShader shader = new PqShader();
        shader.render(ext, matrix);
        glFinish();
        ByteBuffer b = ByteBuffer.allocateDirect(640 * 320 * 4).order(ByteOrder.nativeOrder());
        glReadPixels(0, 0, 640, 320, GL_RGBA, GL_UNSIGNED_INT_2_10_10_10_REV, b);
        require(glGetError() == 0, "read");
        StringBuilder result = new StringBuilder("[");
        for (int i = 0; i < 32; i++) {
            int x = (i % 8) * 80 + 40, y = 319 - ((i / 8) * 80 + 40);
            int v = b.getInt(4 * (y * 640 + x));
            if (i > 0) result.append(',');
            result.append('[')
                    .append(v & 1023)
                    .append(',')
                    .append((v >>> 10) & 1023)
                    .append(',')
                    .append((v >>> 20) & 1023)
                    .append(']');
        }
        System.out.println("SAMPLES " + result.append(']'));
        shader.release();
        dec.stop();
        dec.release();
        demux.release();
        input.release();
        st.release();
        ht.quitSafely();
        EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        EGL14.eglDestroySurface(d, surf);
        EGL14.eglDestroyContext(d, ctx);
        EGL14.eglTerminate(d);
    }
}
