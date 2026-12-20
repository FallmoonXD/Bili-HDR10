package io.github.fallmoonxd.bilihdr10;

import static android.opengl.GLES30.*;

import android.opengl.EGL14;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.util.Log;

/** One program per video render context. No readbacks or allocations per pixel on the CPU. */
final class PqShader {
    private static final int OES = 0x8D65, OES_BIND = 0x8D67, COLORSPACE = 0x309D, PQ = 0x3340;
    private static final String VS =
            """
            #version 300 es
            precision highp float;
            uniform mat4 texMatrix;
            out highp vec2 tc;
            void main() {
                vec2 p = vec2(float((gl_VertexID<<1)&2), float(gl_VertexID&2));
                tc=(texMatrix*vec4(p,0.0,1.0)).xy;
                gl_Position=vec4(p*2.0-1.0,0.0,1.0);
            }
            """;
    // BT.2100 HLG -> display linear (1000 cd/m² reference, black=0) -> ST 2084.
    // The input is NONLINEAR Rec.2020 RGB from the decoder's external texture.
    private static final String FS =
            """
            #version 300 es
            #extension GL_OES_EGL_image_external_essl3 : require
            precision highp float;
            uniform highp samplerExternalOES video;
            in highp vec2 tc;
            out highp vec4 pixel;
            vec3 hlgInverse(vec3 e) {
                const float a=0.17883277, b=0.28466892, c=0.55991073;
                return mix(e*e/3.0, (exp((e-c)/a)+b)/12.0, greaterThan(e,vec3(0.5)));
            }
            vec3 pq(vec3 v) {
                vec3 a=pow(max(v,vec3(0.0)),vec3(2610.0/16384.0));
                return pow((3424.0/4096.0+(2413.0/128.0)*a)/(1.0+(2392.0/128.0)*a),vec3(2523.0/32.0));
            }
            void main() {
                vec3 scene=hlgInverse(clamp(texture(video,tc).rgb,0.0,1.0));
                float y=dot(scene,vec3(0.2627,0.6780,0.0593));
                vec3 luminance=scene*pow(max(y,0.0),0.2);
                pixel=vec4(pq(luminance*0.1),1.0);
            }
            """;

    private final int[] one = new int[1];
    private final int program, matrix, sampler;
    private final long context;
    private int draws;

    private int get(int which) {
        glGetIntegerv(which, one, 0);
        return one[0];
    }

    private static int compile(int kind, String src) {
        int id = glCreateShader(kind);
        if (id == 0) throw new IllegalStateException("cannot create shader");
        glShaderSource(id, src);
        glCompileShader(id);
        int[] status = new int[1];
        glGetShaderiv(id, GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            String why = glGetShaderInfoLog(id);
            glDeleteShader(id);
            throw new IllegalStateException(why);
        }
        return id;
    }

    PqShader() {
        context = EGL14.eglGetCurrentContext().getNativeHandle();
        int v = compile(GL_VERTEX_SHADER, VS);
        int f;
        try {
            f = compile(GL_FRAGMENT_SHADER, FS);
        } catch (RuntimeException ex) {
            glDeleteShader(v);
            throw ex;
        }
        program = glCreateProgram();
        glAttachShader(program, v);
        glAttachShader(program, f);
        glLinkProgram(program);
        glDeleteShader(v);
        glDeleteShader(f);
        glGetProgramiv(program, GL_LINK_STATUS, one, 0);
        if (one[0] == 0) {
            String why = glGetProgramInfoLog(program);
            glDeleteProgram(program);
            throw new IllegalStateException("link: " + why);
        }
        matrix = glGetUniformLocation(program, "texMatrix");
        sampler = glGetUniformLocation(program, "video");
        if (matrix < 0 || sampler < 0) throw new IllegalStateException("missing uniforms");
    }

    static boolean checkWindow() {
        EGLDisplay display = EGL14.eglGetCurrentDisplay();
        EGLSurface surface = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW);
        if (display == EGL14.EGL_NO_DISPLAY || surface == EGL14.EGL_NO_SURFACE) return false;
        int[] val = new int[1];
        boolean ok = EGL14.eglQuerySurface(display, surface, COLORSPACE, val, 0);
        int space = val[0];
        glGetIntegerv(GL_RED_BITS, val, 0);
        int bits = val[0];
        Log.i(
                Entry.TAG,
                "window RGB bits="
                        + bits
                        + " colorspace=0x"
                        + Integer.toHexString(space)
                        + " query="
                        + ok);
        if (bits < 10 || !ok || space != PQ) return false;
        String ext = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS);
        if (ext != null && ext.contains("EGL_EXT_surface_SMPTE2086_metadata")) {
            // Output reference volume, Rec.2020 D65. EGL units are 1/50000.
            int[] st = {35400, 14600, 8500, 39850, 6550, 2300, 15635, 16450, 50000000, 0};
            boolean set = true;
            for (int i = 0; i < st.length; i++)
                set &= EGL14.eglSurfaceAttrib(display, surface, 0x3341 + i, st[i]);
            Log.i(
                    Entry.TAG,
                    "ST2086 output metadata="
                            + set
                            + " result=0x"
                            + Integer.toHexString(EGL14.eglGetError()));
        }
        return true;
    }

    void release() {
        if (context == EGL14.eglGetCurrentContext().getNativeHandle()) glDeleteProgram(program);
    }

    void render(int texture, float[] transform) {
        if (texture <= 0 || transform == null || transform.length < 16)
            throw new IllegalArgumentException("missing decoder texture");
        if (draws == 0) {
            int fbo = get(GL_DRAW_FRAMEBUFFER_BINDING), bits = get(GL_RED_BITS);
            int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
            Log.i(
                    Entry.TAG,
                    "input pass bits="
                            + bits
                            + " fbo="
                            + fbo
                            + " complete="
                            + (status == GL_FRAMEBUFFER_COMPLETE)
                            + " transform="
                            + java.util.Arrays.toString(transform));
            if (fbo == 0 || bits < 10 || status != GL_FRAMEBUFFER_COMPLETE)
                throw new IllegalStateException("unexpected intermediate format");
        }
        int old = get(GL_CURRENT_PROGRAM);
        int oldUnit = get(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0 + 2);
        int oldOes = get(OES_BIND);
        try {
            glUseProgram(program);
            glBindTexture(OES, texture);
            glUniform1i(sampler, 2);
            glUniformMatrix4fv(matrix, 1, false, transform, 0);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            if (draws == 0) {
                int err = glGetError();
                if (err != 0)
                    throw new IllegalStateException("GL error 0x" + Integer.toHexString(err));
            }
            draws++;
            if (draws == 1 || draws == 90 || draws % 1800 == 0)
                Log.i(Entry.TAG, "HLG -> PQ, frames=" + draws);
        } finally {
            glBindTexture(OES, oldOes);
            glActiveTexture(oldUnit);
            glUseProgram(old);
        }
    }
}
