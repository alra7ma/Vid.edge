package com.example.editor.gl

/**
 * Single-pass unified OpenGL ES 2.0 fragment shader catalog for "فيديوهاتك".
 * Consolidates 4-corner homography warp, 6 procedural shader backgrounds (incl. 3-2-1 cinema countdown),
 * 23 artistic/lens/motion shaders, 3-way color grading + clarity + vignette + color splash + duotone,
 * Chroma Key + spill suppression, SDF shape masks, cinematic transitions, Broadcast Zebra warning,
 * and live GPU Before/After split comparison into a single zero-intermediate-FBO render pass.
 */
object GlslShaderCatalog {

  const val VERTEX_SHADER = """
    attribute vec4 aFramePosition;
    varying vec2 vTexSamplingCoord;
    void main() {
      gl_Position = aFramePosition;
      vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
    }
  """

  val FRAGMENT_SHADER = """
    precision mediump float;
    uniform sampler2D uTexSampler;
    varying vec2 vTexSamplingCoord;

    uniform float uTimeSec;
    uniform float uClipDurationSec;
    uniform vec2 uResolution;
    uniform float uOpacity;
    uniform float uSplitCompareX; // < 0.0 disabled; >= 0.0 left=original, right=graded

    // 4-Corner Perspective / Keystone Warp inverse homography (column-major 3x3)
    uniform int uUseWarp;
    uniform mat3 uInvHomography;

    // Procedural Background / Countdown Generator
    uniform int uProceduralBgMode; // 0=none, 1=wavy, 2=neon, 3=particles, 4=retro_grid, 5=nebula, 6=cinema_countdown

    // Shader FX
    uniform int uShaderMode; // 0..23
    uniform float uShaderIntensity;

    // Color Grading & Correction
    uniform int uHasColorGrading;
    uniform vec3 uWbGain;
    uniform float uBrightness;
    uniform float uContrast;
    uniform float uSaturation;
    uniform float uTemperature;
    uniform float uTint;
    uniform float uVignette;
    uniform float uClarity;
    uniform vec3 uShadowsTint;
    uniform vec3 uMidtonesTint;
    uniform vec3 uHighlightsTint;

    // Color Splash & Duotone
    uniform int uUseColorSplash;
    uniform float uSplashHueNorm; // 0..1
    uniform float uSplashRangeNorm;
    uniform int uUseDuotone;
    uniform vec3 uDuotoneShadow;
    uniform vec3 uDuotoneHighlight;

    // Chroma Key
    uniform int uUseChromaKey;
    uniform vec3 uChromaKeyColor;
    uniform float uChromaSimilarity;
    uniform float uChromaFeather;
    uniform float uChromaSpill;

    // Shape Mask
    uniform int uMaskMode; // 0=none, 1=circle, 2=round_rect, 3=star, 4=soft_grad, 5=diagonal
    uniform vec2 uMaskCenter;
    uniform float uMaskRadius;
    uniform float uMaskFeather;
    uniform int uMaskInvert;

    // Cinematic Transition
    uniform int uTransitionMode; // 0..8
    uniform float uTransitionProgress; // 0..1

    // Broadcast Safe Zebra
    uniform int uShowZebra;

    // Phase 6: Smart Face-Centered Auto Reframe (e.g. 16:9 -> 9:16)
    uniform int uUseReframe;
    uniform float uReframeCenterX; // 0..1
    uniform float uReframeSpanX;   // fraction of source width kept (e.g. 0.316)

    // Phase 6: Privacy Blur Regions (up to 4 simultaneous face/object/manual boxes)
    uniform int uBlurCount;
    uniform vec4 uBlurBoxes[4]; // (centerX, centerY_GL, halfW, halfH)
    uniform float uBlurIntensity;

    float hash21(vec2 p) {
      p = fract(p * vec2(123.34, 456.21));
      p += dot(p, p + 45.32);
      return fract(p.x * p.y);
    }

    float noise2(vec2 p) {
      vec2 i = floor(p);
      vec2 f = fract(p);
      f = f * f * (3.0 - 2.0 * f);
      float a = hash21(i);
      float b = hash21(i + vec2(1.0, 0.0));
      float c = hash21(i + vec2(0.0, 1.0));
      float d = hash21(i + vec2(1.0, 1.0));
      return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
    }

    float luma(vec3 c) {
      return dot(c, vec3(0.299, 0.587, 0.114));
    }

    vec3 rgb2hsv(vec3 c) {
      vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
      vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
      vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
      float d = q.x - min(q.w, q.y);
      float e = 1.0e-4;
      return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
    }

    // Seven-segment digit renderer in SDF for Old Cinema 3-2-1 Countdown
    float sdSegment(vec2 p, vec2 a, vec2 b) {
      vec2 pa = p - a;
      vec2 ba = b - a;
      float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
      return length(pa - ba * h);
    }

    float renderCountdownDigit(vec2 uv, int digit) {
      // Top, TopR, BotR, Bot, BotL, TopL, Mid
      vec2 p = (uv - 0.5) * 4.5;
      float d = 1.0;
      float w = 0.08;
      // Digit 3: top, topR, mid, botR, bot
      // Digit 2: top, topR, mid, botL, bot
      // Digit 1: topR, botR
      if (digit == 3 || digit == 2) {
        d = min(d, sdSegment(p, vec2(-0.35, 0.7), vec2(0.35, 0.7)));
        d = min(d, sdSegment(p, vec2(-0.35, 0.0), vec2(0.35, 0.0)));
        d = min(d, sdSegment(p, vec2(-0.35, -0.7), vec2(0.35, -0.7)));
      }
      if (digit == 3 || digit == 2 || digit == 1) {
        d = min(d, sdSegment(p, vec2(0.35, 0.7), vec2(0.35, 0.0)));
      }
      if (digit == 3 || digit == 1) {
        d = min(d, sdSegment(p, vec2(0.35, 0.0), vec2(0.35, -0.7)));
      }
      if (digit == 2) {
        d = min(d, sdSegment(p, vec2(-0.35, 0.0), vec2(-0.35, -0.7)));
      }
      return 1.0 - smoothstep(w, w + 0.03, d);
    }

    vec3 renderProceduralBackground(vec2 uv, float t) {
      float aspect = uResolution.x / max(uResolution.y, 1.0);
      vec2 p = (uv - 0.5) * vec2(aspect, 1.0);
      if (uProceduralBgMode == 1) {
        // Wavy luxury obsidian & gold-cobalt gradients
        float w1 = sin(uv.x * 4.0 + t * 1.4) * 0.5 + 0.5;
        float w2 = cos(uv.y * 3.5 - t * 1.1 + uv.x * 2.0) * 0.5 + 0.5;
        vec3 c1 = vec3(0.05, 0.09, 0.22);
        vec3 c2 = vec3(0.14, 0.36, 0.52);
        vec3 c3 = vec3(0.85, 0.65, 0.24);
        return mix(mix(c1, c2, w1), c3, smoothstep(0.65, 1.0, w2) * 0.45);
      } else if (uProceduralBgMode == 2) {
        // Neon waves
        vec3 col = vec3(0.02, 0.02, 0.06);
        for (int i = 0; i < 4; i++) {
          float fi = float(i);
          float yWave = 0.5 + 0.22 * sin(uv.x * (3.5 + fi) + t * (1.8 + fi * 0.3) + fi);
          float glow = 0.015 / (abs(uv.y - yWave) + 0.008);
          vec3 wc = mix(vec3(0.0, 0.85, 1.0), vec3(0.95, 0.22, 0.65), fi / 3.0);
          col += wc * glow * 0.45;
        }
        return clamp(col, 0.0, 1.0);
      } else if (uProceduralBgMode == 3) {
        // Floating bokeh particles
        vec3 col = mix(vec3(0.03, 0.05, 0.12), vec3(0.09, 0.04, 0.16), uv.y);
        for (int i = 0; i < 14; i++) {
          float fi = float(i);
          vec2 center = vec2(
            fract(hash21(vec2(fi, 1.7)) + t * (0.04 + 0.01 * mod(fi, 4.0))),
            fract(hash21(vec2(fi, 5.3)) + t * (0.06 + 0.015 * mod(fi, 3.0)))
          );
          float dist = length((uv - center) * vec2(aspect, 1.0));
          float radius = 0.02 + 0.025 * hash21(vec2(fi, 9.1));
          float glow = smoothstep(radius * 2.5, 0.0, dist);
          vec3 pCol = mix(vec3(0.95, 0.78, 0.32), vec3(0.25, 0.82, 0.96), mod(fi, 2.0));
          col += pCol * glow * 0.55;
        }
        return clamp(col, 0.0, 1.0);
      } else if (uProceduralBgMode == 4) {
        // 80s Retro Synthwave Grid
        float horizon = 0.48;
        if (uv.y > horizon) {
          vec3 sky = mix(vec3(0.18, 0.03, 0.28), vec3(0.95, 0.35, 0.25), 1.0 - (uv.y - horizon) * 1.8);
          float sun = 1.0 - smoothstep(0.16, 0.175, length(p - vec2(0.0, 0.12)));
          float stripes = step(0.35, fract(uv.y * 28.0));
          return mix(sky, vec3(1.0, 0.82, 0.22), sun * stripes);
        } else {
          float z = 0.25 / max(horizon - uv.y, 0.01);
          float gx = abs(fract((uv.x - 0.5) * z * 2.2) - 0.5);
          float gz = abs(fract(z - t * 2.2) - 0.5);
          float grid = smoothstep(0.06, 0.01, min(gx, gz));
          return mix(vec3(0.04, 0.01, 0.09), vec3(0.95, 0.20, 0.82), grid);
        }
      } else if (uProceduralBgMode == 5) {
        // Color Nebula FBM
        float n1 = noise2(uv * 3.5 + vec2(t * 0.15, -t * 0.1));
        float n2 = noise2(uv * 7.0 - vec2(t * 0.2, t * 0.12) + n1 * 1.5);
        float n3 = noise2(uv * 12.0 + n2 * 2.0);
        vec3 col = mix(vec3(0.03, 0.02, 0.09), vec3(0.15, 0.48, 0.78), n1);
        col = mix(col, vec3(0.75, 0.22, 0.65), n2 * 0.7);
        col += vec3(0.95, 0.82, 0.45) * smoothstep(0.72, 0.95, n3) * 0.65;
        return clamp(col, 0.0, 1.0);
      } else {
        // Old Cinema 3-2-1 Countdown + Radar Sweep + Gate Weave
        vec2 weave = vec2(sin(t * 23.0), cos(t * 19.0)) * 0.005;
        vec2 cuv = uv + weave;
        vec2 cp = (cuv - 0.5) * vec2(aspect, 1.0);
        float r = length(cp);
        float fracT = fract(t);
        int countDigit = 3 - int(clamp(floor(mod(t, 3.0)), 0.0, 2.0));
        float angle = atan(cp.y, cp.x);
        float sweepAngle = 3.14159 * 0.5 - fracT * 6.28318;
        float sweepDiff = mod(sweepAngle - angle + 6.28318, 6.28318);
        vec3 base = vec3(0.32, 0.30, 0.26) * (0.85 + 0.15 * smoothstep(1.2, 0.0, sweepDiff));
        // Crosshair
        float cross = step(abs(cp.x), 0.003) + step(abs(cp.y), 0.003);
        base = mix(base, vec3(0.12), clamp(cross, 0.0, 1.0));
        // Concentric rings
        float ring1 = 1.0 - smoothstep(0.005, 0.01, abs(r - 0.34));
        float ring2 = 1.0 - smoothstep(0.005, 0.01, abs(r - 0.26));
        base = mix(base, vec3(0.92, 0.90, 0.82), clamp(ring1 + ring2, 0.0, 1.0));
        // Digit
        float digMask = renderCountdownDigit(cuv, countDigit);
        base = mix(base, vec3(0.96, 0.94, 0.86), digMask);
        // Film flicker + vignette + scratches
        float flicker = 0.90 + 0.10 * hash21(vec2(floor(t * 24.0), 3.1));
        float scratch = step(0.996, hash21(vec2(floor(uv.x * 320.0), floor(t * 16.0))));
        base = base * flicker + vec3(0.28) * scratch;
        base *= smoothstep(0.85, 0.25, r);
        return clamp(base, 0.0, 1.0);
      }
    }

    vec4 sampleEffectColor(vec2 uv, float t) {
      if (uProceduralBgMode > 0) {
        return vec4(renderProceduralBackground(uv, t), 1.0);
      }
      if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
        return vec4(0.0, 0.0, 0.0, 0.0);
      }

      vec2 px = 1.0 / max(uResolution, vec2(320.0, 240.0));
      float inten = clamp(uShaderIntensity, 0.0, 1.0);
      vec2 sampleUv = uv;

      // UV-warping shaders
      if (uShaderMode == 1) {
        // Glitch
        float block = floor(uv.y * 22.0 + floor(t * 14.0));
        float jit = (hash21(vec2(block, floor(t * 18.0))) - 0.5) * 0.07 * inten;
        sampleUv.x = clamp(uv.x + jit * step(0.55, hash21(vec2(floor(t * 12.0), block))), 0.0, 1.0);
      } else if (uShaderMode == 3) {
        // Camera Shake
        sampleUv += vec2(sin(t * 32.0), cos(t * 27.0)) * 0.025 * inten;
      } else if (uShaderMode == 7) {
        // Pixelate
        float cells = mix(180.0, 26.0, inten);
        sampleUv = floor(uv * cells) / cells;
      } else if (uShaderMode == 8) {
        // Retro VHS horizontal jitter
        float wobble = sin(uv.y * 90.0 + t * 18.0) * 0.004 * inten;
        float line = step(0.94, fract(uv.y * 3.0 - t * 0.4)) * 0.018 * inten;
        sampleUv.x = clamp(uv.x + wobble + line, 0.0, 1.0);
      } else if (uShaderMode == 10) {
        // Beat Zoom Pulse
        float beat = pow(abs(sin(t * 6.28318 * 1.0)), 4.0);
        float z = 1.0 + 0.16 * inten * beat;
        sampleUv = (uv - 0.5) / z + 0.5;
      } else if (uShaderMode == 13) {
        // Fisheye / Barrel distortion correction
        vec2 d = uv - 0.5;
        float r2 = dot(d, d);
        float k = -0.55 * inten;
        sampleUv = 0.5 + d * (1.0 + k * r2);
      } else if (uShaderMode == 16) {
        // Water Mirror
        if (uv.y < 0.5) {
          sampleUv.y = 1.0 - uv.y + sin(uv.y * 65.0 + t * 5.0) * 0.012 * inten;
        }
      } else if (uShaderMode == 17) {
        // Kaleidoscope 6-fold
        vec2 d = uv - 0.5;
        float a = atan(d.y, d.x);
        float r = length(d);
        float seg = 3.14159 / mix(2.0, 4.0, inten);
        a = mod(a, seg * 2.0);
        a = abs(a - seg);
        sampleUv = clamp(0.5 + vec2(cos(a), sin(a)) * r, 0.0, 1.0);
      }

      vec4 tex = texture2D(uTexSampler, clamp(sampleUv, 0.0, 1.0));
      vec3 col = tex.rgb;

      // Multi-tap / color-transform shaders
      if (uShaderMode == 2 || uShaderMode == 1) {
        // RGB Split (and Glitch chromatic fringe)
        float off = (0.018 * inten) * (uShaderMode == 1 ? 1.3 : 1.0);
        float rC = texture2D(uTexSampler, clamp(sampleUv + vec2(off, 0.0), 0.0, 1.0)).r;
        float bC = texture2D(uTexSampler, clamp(sampleUv - vec2(off, 0.0), 0.0, 1.0)).b;
        col = vec3(rC, col.g, bC);
      } else if (uShaderMode == 4) {
        // Zoom Blur
        vec3 acc = vec3(0.0);
        vec2 dir = (sampleUv - 0.5) * 0.06 * inten;
        for (int i = 0; i < 6; i++) {
          float fi = float(i) / 5.0;
          acc += texture2D(uTexSampler, clamp(sampleUv - dir * fi, 0.0, 1.0)).rgb;
        }
        col = acc / 6.0;
      } else if (uShaderMode == 5) {
        // Radial Spin Blur
        vec3 acc = vec3(0.0);
        vec2 d = sampleUv - 0.5;
        float maxAng = 0.09 * inten;
        for (int i = 0; i < 6; i++) {
          float ang = (float(i) / 5.0 - 0.5) * maxAng;
          float cs = cos(ang); float sn = sin(ang);
          vec2 ruv = vec2(d.x * cs - d.y * sn, d.x * sn + d.y * cs) + 0.5;
          acc += texture2D(uTexSampler, clamp(ruv, 0.0, 1.0)).rgb;
        }
        col = acc / 6.0;
      } else if (uShaderMode == 6) {
        // Motion Trails (directional echo ghosting)
        vec3 t1 = texture2D(uTexSampler, clamp(sampleUv - vec2(0.018 * inten, 0.0), 0.0, 1.0)).rgb;
        vec3 t2 = texture2D(uTexSampler, clamp(sampleUv - vec2(0.036 * inten, 0.008 * inten), 0.0, 1.0)).rgb;
        col = col * 0.55 + t1 * 0.28 + t2 * 0.17;
      } else if (uShaderMode == 8) {
        // Retro VHS chroma bleed + scanlines
        float scan = 0.88 + 0.12 * sin(sampleUv.y * uResolution.y * 1.5);
        float n = (hash21(sampleUv * 120.0 + t * 25.0) - 0.5) * 0.14 * inten;
        col = col * scan + vec3(n);
      } else if (uShaderMode == 9) {
        // Bloom
        vec3 blur = (
          texture2D(uTexSampler, clamp(sampleUv + vec2(px.x * 4.0, 0.0), 0.0, 1.0)).rgb +
          texture2D(uTexSampler, clamp(sampleUv - vec2(px.x * 4.0, 0.0), 0.0, 1.0)).rgb +
          texture2D(uTexSampler, clamp(sampleUv + vec2(0.0, px.y * 4.0), 0.0, 1.0)).rgb +
          texture2D(uTexSampler, clamp(sampleUv - vec2(0.0, px.y * 4.0), 0.0, 1.0)).rgb
        ) * 0.25;
        vec3 bright = max(blur - vec3(0.58), vec3(0.0));
        col += bright * (1.8 * inten);
      } else if (uShaderMode == 11) {
        // Atmospheric Dehaze
        float minC = min(col.r, min(col.g, col.b));
        col = clamp((col - minC * 0.35 * inten) * (1.0 + 0.42 * inten), 0.0, 1.0);
      } else if (uShaderMode == 12) {
        // Tilt-Shift Miniature
        float blurMask = smoothstep(0.12, 0.42, abs(sampleUv.y - 0.5));
        vec3 blur = (
          texture2D(uTexSampler, clamp(sampleUv + vec2(px.x * 5.0, px.y * 5.0), 0.0, 1.0)).rgb +
          texture2D(uTexSampler, clamp(sampleUv - vec2(px.x * 5.0, px.y * 5.0), 0.0, 1.0)).rgb
        ) * 0.5;
        col = mix(col, blur, blurMask * inten);
        float y = luma(col);
        col = mix(vec3(y), col, 1.0 + 0.35 * inten);
      } else if (uShaderMode == 14) {
        // Low-Light Gamma Lift
        float gamma = mix(1.0, 0.55, inten);
        col = pow(max(col, vec3(0.0)), vec3(gamma));
      } else if (uShaderMode == 15) {
        // De-Flicker temporal/spatial smoothing
        vec3 avg = (
          texture2D(uTexSampler, clamp(sampleUv + vec2(0.0, px.y * 3.0), 0.0, 1.0)).rgb +
          texture2D(uTexSampler, clamp(sampleUv - vec2(0.0, px.y * 3.0), 0.0, 1.0)).rgb
        ) * 0.5;
        col = mix(col, avg, 0.45 * inten);
      } else if (uShaderMode == 18) {
        // Sketch (Sobel edge)
        vec3 nL = texture2D(uTexSampler, clamp(sampleUv - vec2(px.x * 2.0, 0.0), 0.0, 1.0)).rgb;
        vec3 nR = texture2D(uTexSampler, clamp(sampleUv + vec2(px.x * 2.0, 0.0), 0.0, 1.0)).rgb;
        vec3 nT = texture2D(uTexSampler, clamp(sampleUv + vec2(0.0, px.y * 2.0), 0.0, 1.0)).rgb;
        vec3 nB = texture2D(uTexSampler, clamp(sampleUv - vec2(0.0, px.y * 2.0), 0.0, 1.0)).rgb;
        float edge = length(nR - nL) + length(nT - nB);
        float paper = clamp(1.0 - edge * (3.5 * inten), 0.0, 1.0);
        col = mix(col, vec3(paper), inten);
      } else if (uShaderMode == 19) {
        // Comic posterize + ink outline
        float levels = mix(8.0, 4.0, inten);
        vec3 post = floor(col * levels) / levels;
        vec3 nR = texture2D(uTexSampler, clamp(sampleUv + vec2(px.x * 2.0, 0.0), 0.0, 1.0)).rgb;
        vec3 nT = texture2D(uTexSampler, clamp(sampleUv + vec2(0.0, px.y * 2.0), 0.0, 1.0)).rgb;
        float ink = step(0.32, length(nR - col) + length(nT - col));
        col = mix(col, post * (1.0 - ink * 0.85), inten);
      } else if (uShaderMode == 20) {
        // ASCII Matrix Retro
        vec2 cellSize = vec2(8.0, 12.0);
        vec2 cellUv = floor(sampleUv * (uResolution / cellSize)) / (uResolution / cellSize);
        float cLuma = luma(texture2D(uTexSampler, clamp(cellUv, 0.0, 1.0)).rgb);
        vec2 local = fract(sampleUv * (uResolution / cellSize)) - 0.5;
        float glyph = step(length(local), 0.15 + cLuma * 0.38);
        vec3 matrixCol = vec3(0.05, 0.95, 0.35) * glyph * (0.4 + cLuma);
        col = mix(col, matrixCol, inten);
      } else if (uShaderMode == 21) {
        // Thermal Vision
        float y = luma(col);
        vec3 therm = mix(vec3(0.05, 0.05, 0.45), vec3(0.92, 0.15, 0.35), smoothstep(0.0, 0.5, y));
        therm = mix(therm, vec3(1.0, 0.96, 0.25), smoothstep(0.5, 1.0, y));
        col = mix(col, therm, inten);
      } else if (uShaderMode == 22) {
        // Night Vision
        float y = luma(col);
        float grain = (hash21(sampleUv * 240.0 + t * 30.0) - 0.5) * 0.12;
        vec3 nv = vec3(0.12, 0.98, 0.28) * clamp(y * 1.45 + grain, 0.0, 1.0);
        nv *= 1.0 - 0.55 * length(sampleUv - 0.5);
        col = mix(col, nv, inten);
      } else if (uShaderMode == 23) {
        // Film Grain & Dust
        float grain = (hash21(sampleUv * 380.0 + vec2(t * 43.0, t * 17.0)) - 0.5) * 0.18 * inten;
        float dust = step(0.9985, hash21(vec2(floor(sampleUv.x * 220.0), floor(sampleUv.y * 180.0 + t * 18.0))));
        col = clamp(col + vec3(grain) + vec3(0.45 * dust * inten), 0.0, 1.0);
      }

      return vec4(clamp(col, 0.0, 1.0), tex.a);
    }

    float evalShapeMask(vec2 uv) {
      if (uMaskMode == 0) return 1.0;
      float aspect = uResolution.x / max(uResolution.y, 1.0);
      vec2 d = (uv - uMaskCenter) * vec2(aspect, 1.0);
      float f = max(uMaskFeather, 0.005);
      float maskAlpha = 1.0;
      if (uMaskMode == 1) {
        // Circle
        maskAlpha = 1.0 - smoothstep(uMaskRadius - f, uMaskRadius + f, length(d));
      } else if (uMaskMode == 2) {
        // Rounded Rect
        vec2 b = vec2(uMaskRadius * aspect * 0.85, uMaskRadius * 0.85);
        vec2 q = abs(d) - b + 0.08;
        float sd = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - 0.08;
        maskAlpha = 1.0 - smoothstep(-f, f, sd);
      } else if (uMaskMode == 3) {
        // 5-Point Star approximation
        float angle = atan(d.y, d.x);
        float starR = uMaskRadius * (0.72 + 0.28 * cos(5.0 * angle));
        maskAlpha = 1.0 - smoothstep(starR - f, starR + f, length(d));
      } else if (uMaskMode == 4) {
        // Soft Vertical Gradient
        maskAlpha = smoothstep(uMaskCenter.y - uMaskRadius, uMaskCenter.y + uMaskRadius, uv.y);
      } else if (uMaskMode == 5) {
        // Diagonal Split
        float diag = (uv.x - uMaskCenter.x) + (uv.y - uMaskCenter.y);
        maskAlpha = smoothstep(-f, f, diag + (uMaskRadius - 0.42));
      }
      return uMaskInvert == 1 ? (1.0 - maskAlpha) : maskAlpha;
    }

    vec3 applyColorGrading(vec3 col, vec2 uv) {
      vec3 c = col;
      // 1. White balance eyedropper RGB gain + temp & tint
      c *= uWbGain;
      c.r += uTemperature * 0.14 + uTint * 0.08;
      c.g -= uTint * 0.10;
      c.b -= uTemperature * 0.14;

      // 2. Clarity (high-pass local edge boost)
      if (uClarity > 0.01) {
        vec2 px = (1.0 / max(uResolution, vec2(320.0))) * 2.5;
        vec3 localBlur = (
          texture2D(uTexSampler, clamp(uv + vec2(px.x, 0.0), 0.0, 1.0)).rgb +
          texture2D(uTexSampler, clamp(uv - vec2(px.x, 0.0), 0.0, 1.0)).rgb +
          texture2D(uTexSampler, clamp(uv + vec2(0.0, px.y), 0.0, 1.0)).rgb +
          texture2D(uTexSampler, clamp(uv - vec2(0.0, px.y), 0.0, 1.0)).rgb
        ) * 0.25;
        c += (c - localBlur) * (uClarity * 0.9);
      }

      // 3. Brightness & Contrast
      c = ((c - 0.5) * uContrast + 0.5) + uBrightness;

      // 4. 3-Way Wheels (Shadows / Midtones / Highlights)
      float y = luma(clamp(c, 0.0, 1.0));
      float sW = clamp(1.0 - y * 2.0, 0.0, 1.0);
      float hW = clamp((y - 0.5) * 2.0, 0.0, 1.0);
      float mW = clamp(1.0 - sW - hW, 0.0, 1.0);
      c += uShadowsTint * sW + uMidtonesTint * mW + uHighlightsTint * hW;

      // 5. Saturation
      float lumNow = luma(clamp(c, 0.0, 1.0));
      c = mix(vec3(lumNow), c, uSaturation);

      // 6. Selective Color Splash
      if (uUseColorSplash == 1) {
        vec3 hsv = rgb2hsv(clamp(c, 0.0, 1.0));
        float hDiff = abs(hsv.x - uSplashHueNorm);
        hDiff = min(hDiff, 1.0 - hDiff);
        float keep = 1.0 - smoothstep(uSplashRangeNorm * 0.6, uSplashRangeNorm, hDiff);
        c = mix(vec3(luma(c)), c, keep * smoothstep(0.08, 0.25, hsv.y));
      }

      // 7. Duotone
      if (uUseDuotone == 1) {
        float dy = smoothstep(0.05, 0.95, luma(clamp(c, 0.0, 1.0)));
        c = mix(uDuotoneShadow, uDuotoneHighlight, dy);
      }

      // 8. Vignette
      if (uVignette > 0.01) {
        float dist = length(uv - 0.5) * 1.414;
        c *= 1.0 - smoothstep(0.45, 1.15, dist) * (uVignette * 0.85);
      }

      return clamp(c, 0.0, 1.0);
    }

    vec4 applyChromaKey(vec4 rgba) {
      if (uUseChromaKey == 0) return rgba;
      vec3 c = rgba.rgb;
      // Chrominance difference in YCbCr-like projection
      vec3 d = c - uChromaKeyColor;
      float dist = length(d * vec3(0.85, 1.15, 1.05));
      float alpha = smoothstep(uChromaSimilarity, uChromaSimilarity + max(uChromaFeather, 0.02), dist);
      // Spill suppression on green/blue dominant edge pixels
      float spill = uChromaSpill * (1.0 - alpha * 0.85);
      float avgRB = (c.r + c.b) * 0.5;
      if (uChromaKeyColor.g >= uChromaKeyColor.b) {
        c.g = mix(c.g, min(c.g, avgRB), spill);
      } else {
        float avgRG = (c.r + c.g) * 0.5;
        c.b = mix(c.b, min(c.b, avgRG), spill);
      }
      return vec4(c, rgba.a * alpha);
    }

    void main() {
      vec2 baseUv = vTexSamplingCoord;

      // Apply 4-corner inverse projective homography warp
      if (uUseWarp == 1) {
        vec3 p = uInvHomography * vec3(baseUv, 1.0);
        baseUv = p.xy / max(p.z, 0.0001);
      }

      // Apply Smart Face-Centered Auto Reframe horizontal pan
      if (uUseReframe == 1) {
        float halfSpan = clamp(uReframeSpanX * 0.5, 0.12, 0.5);
        float safeCx = clamp(uReframeCenterX, halfSpan, 1.0 - halfSpan);
        baseUv.x = clamp(safeCx + (baseUv.x - 0.5) * (halfSpan * 2.0), 0.0, 1.0);
      }

      // Optional transition UV displacement
      vec2 transUv = baseUv;
      float transAlpha = 1.0;
      if (uTransitionMode > 0 && uTransitionProgress < 1.0) {
        float p = clamp(uTransitionProgress, 0.0, 1.0);
        if (uTransitionMode == 1 || uTransitionMode == 2) {
          transAlpha = p;
        } else if (uTransitionMode == 3) {
          // Wipe Left
          if (baseUv.x > p) transAlpha = 0.0;
        } else if (uTransitionMode == 4) {
          // Wipe Right
          if (baseUv.x < (1.0 - p)) transAlpha = 0.0;
        } else if (uTransitionMode == 5) {
          // Radial Reveal
          float r = length(baseUv - 0.5);
          transAlpha = 1.0 - smoothstep(p * 0.78 - 0.04, p * 0.78, r);
        } else if (uTransitionMode == 6) {
          // Slide Left
          transUv.x = baseUv.x + (1.0 - p);
          if (transUv.x > 1.0) transAlpha = 0.0;
        } else if (uTransitionMode == 7) {
          // Zoom In
          float z = mix(1.85, 1.0, p);
          transUv = (baseUv - 0.5) * z + 0.5;
          transAlpha = p;
        } else if (uTransitionMode == 8) {
          // Diagonal Wipe
          float diag = (baseUv.x + baseUv.y) * 0.5;
          transAlpha = smoothstep(p - 0.04, p, 1.0 - diag + 0.04) * step(diag, p + 0.05);
        }
      }

      vec4 origSample = texture2D(uTexSampler, clamp(transUv, 0.0, 1.0));
      vec4 fxSample = sampleEffectColor(transUv, uTimeSec);

      // Phase 6 Privacy Blur (Face Blur, Object Tracking Blur, Manual Keyframed Blur)
      if (uBlurCount > 0 && uProceduralBgMode == 0 && transUv.x >= 0.0 && transUv.x <= 1.0 && transUv.y >= 0.0 && transUv.y <= 1.0) {
        float blurAmt = 0.0;
        for (int bi = 0; bi < 4; bi++) {
          if (bi < uBlurCount) {
            vec4 b = uBlurBoxes[bi];
            vec2 d = abs(transUv - b.xy) / max(b.zw, vec2(0.015));
            float ellip = length(d);
            blurAmt = max(blurAmt, 1.0 - smoothstep(0.82, 1.08, ellip));
          }
        }
        if (blurAmt > 0.01) {
          float rad = mix(0.008, 0.026, clamp(uBlurIntensity, 0.1, 1.0));
          vec3 bAcc = fxSample.rgb * 0.2;
          bAcc += texture2D(uTexSampler, clamp(transUv + vec2(rad, 0.0), 0.0, 1.0)).rgb * 0.1;
          bAcc += texture2D(uTexSampler, clamp(transUv - vec2(rad, 0.0), 0.0, 1.0)).rgb * 0.1;
          bAcc += texture2D(uTexSampler, clamp(transUv + vec2(0.0, rad), 0.0, 1.0)).rgb * 0.1;
          bAcc += texture2D(uTexSampler, clamp(transUv - vec2(0.0, rad), 0.0, 1.0)).rgb * 0.1;
          bAcc += texture2D(uTexSampler, clamp(transUv + vec2(rad * 0.7, rad * 0.7), 0.0, 1.0)).rgb * 0.1;
          bAcc += texture2D(uTexSampler, clamp(transUv + vec2(-rad * 0.7, rad * 0.7), 0.0, 1.0)).rgb * 0.1;
          bAcc += texture2D(uTexSampler, clamp(transUv + vec2(rad * 0.7, -rad * 0.7), 0.0, 1.0)).rgb * 0.1;
          bAcc += texture2D(uTexSampler, clamp(transUv + vec2(-rad * 0.7, -rad * 0.7), 0.0, 1.0)).rgb * 0.1;
          // Subtle frosted glass tint inside blurred privacy region
          fxSample.rgb = mix(fxSample.rgb, bAcc, blurAmt);
        }
      }
      vec3 gradedRgb = (uHasColorGrading == 1) ? applyColorGrading(fxSample.rgb, transUv) : fxSample.rgb;
      vec4 finalRgba = applyChromaKey(vec4(gradedRgb, fxSample.a));

      // Before/After split compare in live preview
      if (uSplitCompareX >= 0.0) {
        if (vTexSamplingCoord.x < uSplitCompareX) {
          finalRgba = origSample;
        } else if (abs(vTexSamplingCoord.x - uSplitCompareX) < 0.004) {
          finalRgba = vec4(0.90, 0.73, 0.36, 1.0);
        }
      }

      // Broadcast Safe Zebra Warning (clipped highlights > 0.94 or crushed shadows < 0.04)
      if (uShowZebra == 1 && uSplitCompareX < 0.0 || (uShowZebra == 1 && vTexSamplingCoord.x >= uSplitCompareX)) {
        float lum = luma(finalRgba.rgb);
        float stripe = step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y) * 0.09 + uTimeSec * 2.0));
        if (lum > 0.94 && stripe > 0.5) {
          finalRgba.rgb = mix(finalRgba.rgb, vec3(0.98, 0.25, 0.25), 0.75);
        } else if (lum < 0.04 && stripe > 0.5) {
          finalRgba.rgb = mix(finalRgba.rgb, vec3(0.22, 0.65, 0.98), 0.75);
        }
      }

      float maskAlpha = evalShapeMask(baseUv);
      finalRgba.a *= (maskAlpha * transAlpha * clamp(uOpacity, 0.0, 1.0));
      gl_FragColor = finalRgba;
    }
  """
}
