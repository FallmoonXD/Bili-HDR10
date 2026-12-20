package io.github.fallmoonxd.bilihdr10;

import android.graphics.SurfaceTexture;
import android.hardware.DataSpace;
import android.opengl.EGL14;
import android.opengl.GLES30;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;

import io.github.libxposed.api.XposedModule;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;

/**
 * Operates on Bilibili's external render thread and non-secure OES output only. No system-wide
 * hooks, no decoder capability changes, no access to the bitstream.
 */
public final class Entry extends XposedModule {
    static final String TAG = "BiliPQ";
    private static final String PACKAGE = "tv.danmaku.bili";
    private static final String BASE = "tv.danmaku.ijk.media.player.render.";
    private boolean installed;
    private volatile boolean ready;
    private final ThreadLocal<Boolean> chooseTen = new ThreadLocal<>();
    private final ThreadLocal<State> painting = new ThreadLocal<>();
    private final Map<Object, State> sessions = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Object, Boolean> converted = Collections.synchronizedMap(new WeakHashMap<>());
    private Field display,
            egl,
            weakWindow,
            dolby,
            oes,
            internalFormat,
            texType,
            st,
            activeTexture,
            handler,
            surface,
            core,
            hdr,
            quit,
            guard,
            callback;
    private Method setNeed, config, releaseSurface, newCore, makeSurface, options;
    private Class<?> thread;
    private volatile boolean frameWarning;

    private static final class State {
        boolean pq, pending, failed, activeNoted;
        int lastDS = -1, missed, unknown;
        long frames;
        PqShader shader;
        WeakReference<Object> trackedApi;
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static Method method(Class<?> type, String name, Class<?>... args)
            throws NoSuchMethodException {
        Method m = type.getDeclaredMethod(name, args);
        m.setAccessible(true);
        return m;
    }

    @Override
    public void onPackageReady(PackageReadyParam p) {
        if (installed
                || !PACKAGE.equals(p.getPackageName())
                || !PACKAGE.equals(android.app.Application.getProcessName())) return;
        installed = true;
        try {
            bind(p.getClassLoader());
            ready = true;
            Log.i(TAG, "installed render adapter v1.0.1 for " + PACKAGE);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            Log.e(TAG, "unsupported player: left unchanged", ex);
        }
    }

    private void bind(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> renderer = Class.forName(BASE + "output.IJKPlayerExternalRender", false, loader);
        thread = Class.forName(BASE + "IjkExternalRenderThread", false, loader);
        Class<?> api = Class.forName(BASE + "IDolbyHDRApi", false, loader);
        Class<?> eglCore = Class.forName(BASE + "core.IjkEglCore", false, loader);
        Class<?> out = Class.forName(BASE + "core.BiliRenderOutput", false, loader);
        Class<?> tex =
                Class.forName(BASE + "core.BiliFrameBuffer$BiliTextureOptions", false, loader);
        weakWindow = field(renderer, "mWeakWindow");
        dolby = field(renderer, "mDolbyModel");
        oes = field(renderer, "mOESRetrieval");
        egl = field(eglCore, "mEgl");
        display = field(eglCore, "mEGLDisplay");
        config = method(eglCore, "getConfig", int.class, int.class);
        internalFormat = field(tex, "internalFormat");
        texType = field(tex, "type");
        options = method(out, "getOutputTextureOptions");
        st = field(thread, "mAmcSurfaceTexture");
        activeTexture = field(thread, "updateSurfaceTexture");
        handler = field(thread, "mRenderHandler");
        surface = field(thread, "mInternalSurface");
        core = field(thread, "mEglCore");
        hdr = field(thread, "isOpenHDR");
        quit = field(thread, "mQuitRender");
        guard = field(thread, "mSurfaceOptionLock");
        callback = field(thread, "mRenderCallback");
        setNeed = method(eglCore, "setNeedOpenHDR", boolean.class);
        releaseSurface = method(thread, "releaseWindowSurfaceInternal");
        newCore = method(thread, "_createEGLCore");
        makeSurface = method(thread, "createWindowSurfaceInternal", Surface.class);
        Method draw = method(renderer, "drawFrame", int.class, long.class);
        Method process = method(api, "processFrame", int.class, float[].class, long.class);
        Method rpu = method(api, "sendRPU", java.nio.ByteBuffer.class, int.class, long.class);
        Method destroy = method(renderer, "onSurfaceDestroyed");
        Method created =
                method(
                        renderer,
                        "onSurfaceCreate",
                        Class.forName(
                                BASE + "IExternalRenderCallback$IExternalWindow", false, loader),
                        Surface.class,
                        Surface.class);
        hook(config)
                .intercept(
                        chain -> {
                            if (ready
                                    && Boolean.TRUE.equals(chooseTen.get())
                                    && (int) chain.getArg(1) >= 3) {
                                EGLConfig c = chooseConfig(chain.getThisObject());
                                if (c != null) return c;
                            }
                            return chain.proceed();
                        });
        hook(created)
                .intercept(
                        chain -> {
                            Object result = chain.proceed();
                            if (ready) {
                                Object win = chain.getArg(0);
                                State state = sessions.computeIfAbsent(win, key -> new State());
                                if (state.pq && hdr.getBoolean(win)) {
                                    Object output = oes.get(chain.getThisObject());
                                    if (output != null) tenBitOutput(output);
                                }
                            }
                            return result;
                        });
        hook(destroy)
                .intercept(
                        chain -> {
                            if (ready) {
                                Object win = window(chain.getThisObject());
                                State s = win == null ? null : sessions.get(win);
                                if (s != null) forget(s);
                            }
                            return chain.proceed();
                        });
        hook(rpu)
                .intercept(
                        chain -> {
                            if (ready && converted.containsKey(chain.getThisObject())) return null;
                            return chain.proceed();
                        });
        hook(process)
                .intercept(
                        chain -> {
                            State s = painting.get();
                            if (ready && s != null && s.pq && s.shader != null && !s.failed) {
                                try {
                                    s.shader.render(
                                            (int) chain.getArg(0), (float[]) chain.getArg(1));
                                    if (s.trackedApi == null
                                            || s.trackedApi.get() != chain.getThisObject()) {
                                        s.trackedApi = new WeakReference<>(chain.getThisObject());
                                        converted.put(chain.getThisObject(), true);
                                    }
                                    s.frames++;
                                    return null;
                                } catch (RuntimeException | LinkageError failure) {
                                    s.failed = true;
                                    Log.e(TAG, "shader path unavailable", failure);
                                }
                            }
                            return chain.proceed();
                        });
        // Draw runs after SurfaceTexture.updateTexImage. Only this render callback
        // may use the module program. In particular, the subtitle UI never sees it.
        hook(draw)
                .intercept(
                        chain -> {
                            if (!ready) return chain.proceed();
                            Object rendererObj = chain.getThisObject();
                            State s = null;
                            try {
                                s = prepare(rendererObj, (int) chain.getArg(0));
                            } catch (ReflectiveOperationException
                                    | RuntimeException
                                    | LinkageError ex) {
                                if (!frameWarning) {
                                    Log.e(TAG, "frame preparation error", ex);
                                    frameWarning = true;
                                }
                                failRenderer(rendererObj);
                            }
                            if (s == null) return chain.proceed();
                            long before = s.frames;
                            painting.set(s);
                            try {
                                return chain.proceed();
                            } finally {
                                painting.remove();
                                if (before != s.frames) s.missed = 0;
                                else if (s.failed || ++s.missed >= 4) {
                                    Log.w(
                                            TAG,
                                            "Dolby render callback absent or failed, restoring"
                                                + " default output");
                                    failRenderer(rendererObj);
                                }
                            }
                        });
        try {
            deoptimize(
                    method(
                            eglCore,
                            "tryCreateContext",
                            int.class,
                            int.class,
                            javax.microedition.khronos.egl.EGLContext.class));
            Class<?> filter = Class.forName(BASE + "filter.BiliOESRetrieval", false, loader);
            deoptimize(
                    method(
                            filter,
                            "renderToTexture",
                            java.nio.FloatBuffer.class,
                            java.nio.FloatBuffer.class));
        } catch (Exception | LinkageError ex) {
            Log.w(TAG, "optional deoptimization unavailable", ex);
        }
    }

    private Object window(Object renderer) throws IllegalAccessException {
        Object ref = weakWindow.get(renderer);
        return ref instanceof WeakReference<?> ? ((WeakReference<?>) ref).get() : null;
    }

    private void failRenderer(Object renderer) {
        try {
            Object win = window(renderer);
            State state = win == null ? null : sessions.get(win);
            if (state == null) return;
            state.failed = true;
            if (state.pq && !state.pending) schedule(win, renderer, state, false);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            if (!frameWarning) {
                Log.w(TAG, "cannot restore window", ex);
                frameWarning = true;
            }
        }
    }

    private void forget(State s) {
        if (s.trackedApi != null) {
            converted.remove(s.trackedApi.get());
            s.trackedApi = null;
        }
        if (s.shader != null) {
            s.shader.release();
            s.shader = null;
        }
        s.frames = 0;
        s.missed = 0;
        s.unknown = 0;
    }

    private EGLConfig chooseConfig(Object coreObj) throws IllegalAccessException {
        EGL10 e = (EGL10) egl.get(coreObj);
        EGLDisplay d = (EGLDisplay) display.get(coreObj);
        int[] attrs = {
            EGL10.EGL_RED_SIZE,
            10,
            EGL10.EGL_GREEN_SIZE,
            10,
            EGL10.EGL_BLUE_SIZE,
            10,
            EGL10.EGL_ALPHA_SIZE,
            2,
            EGL10.EGL_SURFACE_TYPE,
            EGL10.EGL_WINDOW_BIT,
            EGL10.EGL_RENDERABLE_TYPE,
            0x40,
            EGL10.EGL_NONE
        };
        EGLConfig[] choices = new EGLConfig[32];
        int[] count = new int[1], v = new int[1];
        if (!e.eglChooseConfig(d, attrs, choices, choices.length, count)) return null;
        for (int i = 0; i < Math.min(choices.length, count[0]); i++) {
            EGLConfig c = choices[i];
            if (!e.eglGetConfigAttrib(d, c, EGL10.EGL_RED_SIZE, v) || v[0] != 10) continue;
            if (!e.eglGetConfigAttrib(d, c, EGL10.EGL_ALPHA_SIZE, v) || v[0] != 2) continue;
            if (!e.eglGetConfigAttrib(d, c, EGL10.EGL_SAMPLE_BUFFERS, v) || v[0] != 0) continue;
            Log.i(TAG, "selected RGB10_A2 EGL configuration");
            return c;
        }
        Log.w(TAG, "no 10-bit config among " + count[0]);
        return null;
    }

    private void tenBitOutput(Object output) throws ReflectiveOperationException {
        Object param = options.invoke(output);
        internalFormat.setInt(param, GLES30.GL_RGB10_A2);
        texType.setInt(param, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV);
    }

    private State prepare(Object renderer, int texture) throws ReflectiveOperationException {
        Object win = window(renderer);
        if (win == null || !thread.isInstance(win)) return null;
        State s = sessions.computeIfAbsent(win, key -> new State());
        boolean dv = dolby.getBoolean(renderer);
        if (!s.activeNoted) {
            s.activeNoted = true;
            Log.i(
                    TAG,
                    "external renderer attached dv="
                            + dv
                            + " thread="
                            + Thread.currentThread().getName());
        }
        if (s.pending || texture <= 0) return null;
        if (s.pq && !hdr.getBoolean(win)) {
            s.pq = false;
            forget(s);
        }
        if (!dv || s.failed) {
            if (s.pq) schedule(win, renderer, s, false);
            return null;
        }
        SurfaceTexture t = (SurfaceTexture) activeTexture.get(win);
        if (t == null) t = (SurfaceTexture) st.get(win);
        int ds = t == null || t.isReleased() ? 0 : t.getDataSpace();
        if (s.lastDS != ds) {
            Log.i(
                    TAG,
                    "video dv="
                            + dv
                            + " input=0x"
                            + Integer.toHexString(ds)
                            + " limitedBT2020HLG="
                            + compatible(ds)
                            + " decoder="
                            + (st.get(win) == t));
            s.lastDS = ds;
        }
        if (ds == 0) {
            if (s.pq && ++s.unknown >= 3) schedule(win, renderer, s, false);
            return null;
        }
        s.unknown = 0;
        if (t != st.get(win) || !compatible(ds)) {
            if (s.pq) schedule(win, renderer, s, false);
            return null;
        }
        if (!s.pq) {
            if (!hdr.getBoolean(win)) {
                String extensionList =
                        EGL14.eglQueryString(EGL14.eglGetCurrentDisplay(), EGL14.EGL_EXTENSIONS);
                if (extensionList == null
                        || !extensionList.contains("EGL_EXT_gl_colorspace_bt2020_pq")) {
                    s.failed = true;
                    Log.w(TAG, "EGL PQ unavailable; keeping original renderer");
                } else schedule(win, renderer, s, true);
            }
            return null;
        }
        if (s.shader == null) {
            try {
                if (!PqShader.checkWindow())
                    throw new IllegalStateException("window did not negotiate 10-bit PQ");
                tenBitOutput(oes.get(renderer));
                s.shader = new PqShader();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                s.failed = true;
                Log.e(TAG, "PQ check failed, returning to native path", ex);
                schedule(win, renderer, s, false);
                return null;
            }
        }
        return s;
    }

    // DV Profile 8.4 has an HLG-compatible base layer. Never relabel IPT,
    // SDR, or an unclassified decoder buffer as PQ.
    static boolean compatible(int ds) {
        return ds == (DataSpace.STANDARD_BT2020 | DataSpace.TRANSFER_HLG | DataSpace.RANGE_LIMITED);
    }

    private void schedule(Object win, Object renderer, State state, boolean enable)
            throws IllegalAccessException {
        Handler h = (Handler) handler.get(win);
        Surface original = (Surface) surface.get(win);
        if (h == null || original == null || !original.isValid() || quit.getBoolean(win)) return;
        state.pending = true;
        boolean posted =
                h.post(
                        () -> {
                            try {
                                synchronized (guard.get(win)) {
                                    if (Looper.myLooper() != h.getLooper()
                                            || quit.getBoolean(win)
                                            || callback.get(win) != renderer
                                            || surface.get(win) != original
                                            || !original.isValid()
                                            || (enable && !dolby.getBoolean(renderer))) return;
                                    if (enable) {
                                        SurfaceTexture source = (SurfaceTexture) st.get(win);
                                        if (source == null
                                                || source.isReleased()
                                                || !compatible(source.getDataSpace())) return;
                                    }
                                    boolean ok = rebuild(win, original, state, enable);
                                    if (!ok && enable && original.isValid()) {
                                        state.failed = true;
                                        rebuild(win, original, state, false);
                                    }
                                }
                            } catch (ReflectiveOperationException
                                    | RuntimeException
                                    | LinkageError ex) {
                                state.failed = true;
                                Log.e(TAG, "recreate surface failed", ex);
                                try {
                                    if (original.isValid() && !quit.getBoolean(win))
                                        rebuild(win, original, state, false);
                                } catch (Exception | LinkageError secondary) {
                                    Log.e(TAG, "original renderer recovery failed", secondary);
                                }
                            } finally {
                                state.pending = false;
                            }
                        });
        if (!posted) state.pending = false;
    }

    private boolean rebuild(Object win, Surface target, State s, boolean enable)
            throws ReflectiveOperationException {
        Log.i(TAG, "switching video surface to " + (enable ? "PQ" : "original"));
        releaseSurface.invoke(win);
        s.pq = enable;
        s.missed = 0;
        s.unknown = 0;
        if (enable) chooseTen.set(true);
        boolean ok;
        try {
            ok = (boolean) newCore.invoke(win);
        } finally {
            chooseTen.remove();
        }
        if (!ok) return false;
        setNeed.invoke(core.get(win), enable);
        hdr.setBoolean(win, enable);
        ok = (boolean) makeSurface.invoke(win, target);
        Log.i(TAG, "rebuild " + (enable ? "PQ" : "original") + " result=" + ok);
        return ok;
    }
}
