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

${GlslShaderSnippets.PROCEDURAL_BG_GLSL}

${GlslShaderSnippets.SHADER_FX_GLSL}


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
