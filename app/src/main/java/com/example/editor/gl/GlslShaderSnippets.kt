package com.example.editor.gl

/**
 * Reusable GLSL shader blocks interpolated into [GlslShaderCatalog.FRAGMENT_SHADER].
 */
internal object GlslShaderSnippets {

  const val PROCEDURAL_BG_GLSL = """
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
  """

  const val SHADER_FX_GLSL = """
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
  """
}
