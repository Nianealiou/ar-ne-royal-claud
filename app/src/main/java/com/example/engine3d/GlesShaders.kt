package com.example.engine3d

import android.opengl.GLES30
import android.util.Log

object GlesShaders {

    val SKY_VERT = """#version 300 es
        precision highp float;
        precision highp int;
        layout(location = 0) in vec3 aPos;
        uniform mat4 uProj;
        uniform mat4 uViewRot;
        out vec3 vDir;
        void main() {
            vDir = aPos;
            vec4 p = uProj * uViewRot * vec4(aPos, 1.0);
            gl_Position = vec4(p.xy, p.w * 0.999, p.w);
        }
    """.trimIndent()

    val SKY_FRAG = """#version 300 es
        precision highp float;
        precision highp int;
        in vec3 vDir;
        uniform vec3 uTop;
        uniform vec3 uHorizon;
        uniform vec3 uGround;
        uniform vec3 uSunDir;
        uniform float uTime;
        out vec4 fragColor;

        float h(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
        float noise(vec2 p) {
            vec2 i = floor(p);
            vec2 f = fract(p);
            f = f * f * (3.0 - 2.0 * f);
            return mix(mix(h(i), h(i + vec2(1.0, 0.0)), f.x),
                       mix(h(i + vec2(0.0, 1.0)), h(i + vec2(1.0, 1.0)), f.x), f.y);
        }
        float fbm(vec2 p) {
            float a = 0.5; float s = 0.0;
            for (int i = 0; i < 3; i++) { s += a * noise(p); p *= 2.03; a *= 0.5; }
            return s;
        }

        void main() {
            vec3 d = normalize(vDir);
            float y = d.y;
            vec3 col = mix(uHorizon, uTop, pow(clamp(y, 0.0, 1.0), 0.55));
            float sd = max(dot(d, normalize(uSunDir)), 0.0);
            col += vec3(1.0, 0.93, 0.75) * (pow(sd, 600.0) * 2.5 + pow(sd, 14.0) * 0.22);
            if (y > 0.0) {
                vec2 uv = d.xz / (y + 0.12) * 0.9 + uTime * 0.004;
                float c = smoothstep(0.52, 0.82, fbm(uv * 1.6));
                col = mix(col, vec3(1.0), c * 0.85 * smoothstep(0.0, 0.22, y));
            } else {
                col = mix(uHorizon, uGround, clamp(-y * 6.0, 0.0, 1.0));
            }
            fragColor = vec4(col, 1.0);
        }
    """.trimIndent()

    val MESH_VERT = """#version 300 es
        precision highp float;
        precision highp int;
        layout(location = 0) in vec3 aPos;
        layout(location = 1) in vec3 aNorm;
        layout(location = 2) in vec2 aUv;
        layout(location = 3) in vec4 aColor;
        layout(location = 4) in vec4 aJoints;
        layout(location = 5) in vec4 aWeights;

        uniform mat4 uModel;
        uniform mat4 uViewProj;
        uniform int uSkinned;
        uniform mat4 uBones[64];
        uniform float uTime;
        uniform int uIsWater;

        out vec3 vWorldPos;
        out vec3 vNorm;
        out vec2 vUv;
        out vec4 vColor;
        out float vLocalY;

        void main() {
            vLocalY = aPos.y;
            vec4 localPos = vec4(aPos, 1.0);
            vec3 localNorm = aNorm;
            if (uSkinned == 1) {
                float wSum = aWeights.x + aWeights.y + aWeights.z + aWeights.w;
                if (wSum > 0.001) {
                    int j0 = clamp(int(aJoints.x + 0.5), 0, 63);
                    int j1 = clamp(int(aJoints.y + 0.5), 0, 63);
                    int j2 = clamp(int(aJoints.z + 0.5), 0, 63);
                    int j3 = clamp(int(aJoints.w + 0.5), 0, 63);
                    mat4 skinMat =
                        uBones[j0] * aWeights.x +
                        uBones[j1] * aWeights.y +
                        uBones[j2] * aWeights.z +
                        uBones[j3] * aWeights.w;
                    localPos = skinMat * localPos;
                    localNorm = mat3(skinMat) * localNorm;
                }
            }
            vec4 worldPos = uModel * localPos;
            if (uIsWater == 1) {
                float w1 = sin(worldPos.x * 0.85 + uTime * 2.2) * cos(worldPos.z * 0.90 - uTime * 1.7);
                float w2 = sin((worldPos.x + worldPos.z) * 1.65 - uTime * 3.1);
                worldPos.y += w1 * 0.045 + w2 * 0.018;
            }
            vWorldPos = worldPos.xyz;
            vec3 wn = mat3(uModel) * localNorm;
            float wnLen = length(wn);
            vNorm = wnLen > 0.0001 ? (wn / wnLen) : vec3(0.0, 1.0, 0.0);
            vUv = aUv;
            vColor = aColor;
            gl_Position = uViewProj * worldPos;
        }
    """.trimIndent()

    val MESH_FRAG = """#version 300 es
        precision highp float;
        precision highp int;
        precision highp sampler2D;
        in vec3 vWorldPos;
        in vec3 vNorm;
        in vec2 vUv;
        in vec4 vColor;
        in float vLocalY;

        uniform vec4 uBaseColor;
        uniform vec3 uEmissive;
        uniform int uHasTex;
        uniform sampler2D uTex;
        uniform vec3 uSunDir;
        uniform vec3 uSkyColor;
        uniform vec3 uGroundColor;
        uniform vec3 uCamPos;
        uniform vec3 uFogColor;
        uniform float uFogNear;
        uniform float uFogFar;
        uniform float uUseFog;
        uniform float uTime;
        uniform int uIsWater;

        // Character customization look uniforms
        uniform int uLookMode; // 0=none, 1=skin, 2=hair, 3=cloth
        uniform vec3 uLookSkin;
        uniform vec3 uLookHair;
        uniform vec3 uLookHead;
        uniform vec3 uLookTop;
        uniform vec3 uLookBottom;
        uniform vec3 uLookShoes;
        uniform float uUseSkin;
        uniform float uUseHair;
        uniform float uUseHead;
        uniform float uUseTop;
        uniform float uUseBottom;
        uniform float uUseShoes;

        out vec4 fragColor;

        void main() {
            vec4 tex = uHasTex == 1 ? texture(uTex, vUv) : vec4(1.0);
            vec4 col = uBaseColor * tex * vColor;
            if (uIsWater == 0 && col.a < 0.02) discard;

            if (uLookMode > 0) {
                float lum = dot(col.rgb, vec3(0.299, 0.587, 0.114));
                if (uLookMode == 1) {
                    if (uUseSkin > 0.5) {
                        col.rgb = uLookSkin * clamp(lum / 0.45, 0.6, 1.3);
                    }
                } else {
                    bool headR = vLocalY > 1.47;
                    if (uLookMode == 2 && headR) {
                        if (uUseHair > 0.5) {
                            col.rgb = uLookHair * clamp(lum / 0.05, 0.45, 1.6);
                        }
                    } else {
                        float modV = clamp(lum / 0.06, 0.35, 1.6);
                        if (headR) {
                            if (uUseHead > 0.5) col.rgb = uLookHead * modV;
                        } else if (vLocalY < 0.12) {
                            if (uUseShoes > 0.5) col.rgb = uLookShoes * modV;
                        } else if (vLocalY < 0.9) {
                            if (uUseBottom > 0.5) col.rgb = uLookBottom * modV;
                        } else {
                            if (uUseTop > 0.5) col.rgb = uLookTop * modV;
                        }
                    }
                }
            }

            float nLen = length(vNorm);
            vec3 n = nLen > 0.0001 ? (vNorm / nLen) : vec3(0.0, 1.0, 0.0);
            if (!gl_FrontFacing) n = -n;
            vec3 sunN = normalize(uSunDir);
            vec3 lit;
            float outAlpha = col.a;

            if (uIsWater == 1) {
                vec2 p = vWorldPos.xz;
                float r1 = sin(p.x * 2.1 + uTime * 2.6) * cos(p.y * 1.9 - uTime * 2.1);
                float r2 = cos(p.x * 3.4 - p.y * 2.7 + uTime * 3.5);
                vec3 wn = normalize(vec3(
                    cos(p.x * 2.1 + uTime * 2.6) * 0.22 + sin(p.x * 3.4 - uTime * 3.5) * 0.12,
                    1.0,
                    -sin(p.y * 1.9 - uTime * 2.1) * 0.22 + cos(p.y * 2.7 + uTime * 3.5) * 0.12
                ));
                vec3 viewDir = normalize(uCamPos - vWorldPos);
                float fresnel = pow(1.0 - max(dot(viewDir, wn), 0.0), 3.0);
                vec3 deepWater = mix(vec3(0.05, 0.24, 0.36), col.rgb * 0.65, 0.35);
                vec3 shallowWater = vec3(0.12, 0.52, 0.64);
                vec3 waterBase = mix(deepWater, shallowWater, clamp(r1 * 0.5 + 0.5, 0.0, 1.0));
                vec3 skyRefl = mix(uSkyColor * 0.85, vec3(0.72, 0.90, 1.0), 0.35);
                vec3 halfDir = normalize(sunN + viewDir);
                float spec = pow(max(dot(wn, halfDir), 0.0), 96.0);
                float foam = smoothstep(0.55, 0.95, r1 * 0.55 + r2 * 0.45);
                lit = mix(waterBase, skyRefl, clamp(fresnel * 0.78 + 0.12, 0.0, 0.9));
                lit += vec3(1.0, 0.97, 0.88) * spec * 1.45;
                lit += vec3(0.86, 0.96, 1.0) * foam * 0.22;
                outAlpha = clamp(mix(0.64, 0.90, fresnel) + foam * 0.08, 0.60, 0.94);
            } else {
                float ndl = max(dot(n, sunN), 0.0);
                float hemi = n.y * 0.5 + 0.5;
                vec3 ambient = mix(uGroundColor, uSkyColor, hemi) * 0.72;
                vec3 sunLight = vec3(1.0, 0.96, 0.88) * ndl * 0.95;
                lit = col.rgb * (ambient + sunLight) + uEmissive;
            }

            // Simple ACES-like tone mapping + gamma
            lit = lit / (lit + vec3(0.55));
            lit = pow(max(lit, vec3(0.0)), vec3(1.0 / 2.15));

            if (uUseFog > 0.5) {
                float d = length(vWorldPos - uCamPos);
                float f = clamp((d - uFogNear) / max(1.0, uFogFar - uFogNear), 0.0, 1.0);
                lit = mix(lit, uFogColor, f);
            }
            fragColor = vec4(lit, outAlpha);
        }
    """.trimIndent()

    val UNLIT_VERT = """#version 300 es
        precision highp float;
        precision highp int;
        layout(location = 0) in vec3 aPos;
        uniform mat4 uModel;
        uniform mat4 uViewProj;
        void main() {
            gl_Position = uViewProj * uModel * vec4(aPos, 1.0);
        }
    """.trimIndent()

    val UNLIT_FRAG = """#version 300 es
        precision highp float;
        precision highp int;
        uniform vec4 uColor;
        out vec4 fragColor;
        void main() {
            fragColor = uColor;
        }
    """.trimIndent()

    fun compileProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e("GlesShaders", "Program link failed: ${GLES30.glGetProgramInfoLog(prog)}")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val status = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e("GlesShaders", "Shader compile failed: ${GLES30.glGetShaderInfoLog(s)}")
        }
        return s
    }
}
