/**
 * SPYTube Web — Software WASM Video Decoder & WebGL2 YUV Renderer
 * Fallback video renderer used seamlessly whenever a browser/device rejects
 * hardware video decoding (e.g., 10-bit HEVC Main10 or Firefox/Linux lacking HEVC),
 * while the <video> element drives audio playback via audio-only MSE + timeline/subtitles.
 */

import { EncodedPacketSink } from 'mediabunny';

let libavModulePromise = null;
async function loadLibavHevc() {
  if (!libavModulePromise) {
    // Load static unbundled ES module from /wasm/libav so Web Workers / pthreads resolve relative URLs cleanly
    const modUrl = new URL('/wasm/libav/libav-6.10.9.0-decoder-hevc.mjs', window.location.origin).href;
    libavModulePromise = import(/* @vite-ignore */ modUrl).then(m => m.default || m);
  }
  return libavModulePromise;
}

const VERT_SRC = `#version 300 es
in vec2 aPos;
out vec2 vUv;
void main() {
  vUv = vec2(aPos.x * 0.5 + 0.5, 0.5 - aPos.y * 0.5);
  gl_Position = vec4(aPos, 0.0, 1.0);
}`;

const FRAG_SRC = `#version 300 es
precision highp float;
in vec2 vUv;
out vec4 outColor;
uniform sampler2D uTexY;
uniform sampler2D uTexU;
uniform sampler2D uTexV;
uniform int uIs10Bit;
uniform int uMode;      // 0 = SDR BT.709, 1 = HDR10 (PQ), 2 = HLG, 3 = SDR BT.2020
uniform int uFullRange;
uniform vec2 uScaleY;
uniform vec2 uScaleUV;

float samplePlane(sampler2D tex, vec2 uv) {
  if (uIs10Bit == 1) {
    vec2 rg = texture(tex, uv).rg;
    return clamp((rg.r * 255.0 + rg.g * 65280.0) / 1023.0, 0.0, 1.0);
  }
  return texture(tex, uv).r;
}

const float M1 = 2610.0 / 16384.0;
const float M2 = 2523.0 / 4096.0 * 128.0;
const float C1 = 3424.0 / 4096.0;
const float C2 = 2413.0 / 4096.0 * 32.0;
const float C3 = 2392.0 / 4096.0 * 32.0;

// PQ signal (0..1) -> absolute nits
vec3 pqToNits(vec3 N) {
  vec3 Np = pow(max(N, vec3(0.0)), vec3(1.0 / M2));
  return 10000.0 * pow(max(Np - C1, vec3(0.0)) / max(C2 - C3 * Np, vec3(1e-6)), vec3(1.0 / M1));
}
// absolute nits -> PQ signal (0..1)
vec3 nitsToPq(vec3 L) {
  vec3 Lp = pow(max(L, vec3(0.0)) / 10000.0, vec3(M1));
  return pow((C1 + C2 * Lp) / (1.0 + C3 * Lp), vec3(M2));
}
// HLG signal -> display nits (1000 nit reference display, system gamma 1.2)
vec3 hlgToNits(vec3 e) {
  const float a = 0.17883277;
  const float b = 0.28466892;
  const float c = 0.55991073;
  vec3 lo = e * e / 3.0;
  vec3 hi = (exp((e - c) / a) + b) / 12.0;
  vec3 scene = vec3(e.r <= 0.5 ? lo.r : hi.r, e.g <= 0.5 ? lo.g : hi.g, e.b <= 0.5 ? lo.b : hi.b);
  float ys = dot(scene, vec3(0.2627, 0.6780, 0.0593));
  return 1000.0 * pow(max(ys, 1e-6), 0.2) * scene;
}
// ITU-R BT.2390 EETF: HDR (1000 nit master) -> SDR (203 nit reference white = 1.0)
float eetf(float e) {
  const float srcMax = 0.75182709;   // PQ(1000 nits)
  const float tgtMax = 0.58068888;   // PQ(203 nits)
  float e1 = clamp(e / srcMax, 0.0, 1.0);
  float maxLum = tgtMax / srcMax;
  float ks = 1.5 * maxLum - 0.5;
  float e2 = e1;
  if (e1 >= ks) {
    float t = (e1 - ks) / (1.0 - ks);
    float t2 = t * t;
    float t3 = t2 * t;
    e2 = (2.0 * t3 - 3.0 * t2 + 1.0) * ks + (t3 - 2.0 * t2 + t) * (1.0 - ks) + (-2.0 * t3 + 3.0 * t2) * maxLum;
  }
  return e2 * srcMax;
}
vec3 srgbOetf(vec3 c) {
  c = clamp(c, 0.0, 1.0);
  return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(vec3(0.0031308), c));
}

void main() {
  float yRaw = samplePlane(uTexY, vUv * uScaleY);
  float uRaw = samplePlane(uTexU, vUv * uScaleUV);
  float vRaw = samplePlane(uTexV, vUv * uScaleUV);

  float y;
  float u;
  float v;
  if (uFullRange == 1) {
    y = yRaw;
    u = uRaw - 0.5;
    v = vRaw - 0.5;
  } else {
    y = clamp((yRaw - 0.0627451) * 1.1643835, 0.0, 1.0);
    u = (uRaw - 0.5019608) * 1.1383929;
    v = (vRaw - 0.5019608) * 1.1383929;
  }

  vec3 rgb;
  if (uMode == 0) {
    // BT.709 YUV -> RGB (gamma-coded, shown as is)
    rgb = vec3(
      y + 1.5748 * v,
      y - 0.1873 * u - 0.4681 * v,
      y + 1.8556 * u
    );
    outColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);
    return;
  }

  // BT.2020 NCL YUV -> RGB (non-linear signal)
  rgb = clamp(vec3(
    y + 1.47460 * v,
    y - 0.16455 * u - 0.57135 * v,
    y + 1.88140 * u
  ), 0.0, 1.0);

  vec3 lin2020;
  if (uMode == 1 || uMode == 2) {
    vec3 nits = (uMode == 1) ? pqToNits(rgb) : hlgToNits(rgb);
    // Tone map each channel in the PQ domain (BT.2390), then back to linear light.
    vec3 e = nitsToPq(nits);
    vec3 mapped = vec3(eetf(e.r), eetf(e.g), eetf(e.b));
    lin2020 = pqToNits(mapped) / 203.0;
  } else {
    // SDR content in BT.2020 primaries: undo BT.1886-like gamma 2.4, keep relative level
    lin2020 = pow(rgb, vec3(2.4));
  }
  // BT.2020 -> BT.709 primaries
  vec3 lin709 = vec3(
     1.6605 * lin2020.r - 0.5876 * lin2020.g - 0.0728 * lin2020.b,
    -0.1246 * lin2020.r + 1.1329 * lin2020.g - 0.0083 * lin2020.b,
    -0.0182 * lin2020.r - 0.1006 * lin2020.g + 1.1187 * lin2020.b
  );
  lin709 = clamp(lin709, 0.0, 1.0);
  outColor = vec4(srgbOetf(lin709), 1.0);
}`;

const IS_LITTLE_ENDIAN = (new Uint8Array(new Uint32Array([1]).buffer))[0] === 1;

const HDR_MODE_SDR = 0;
const HDR_MODE_PQ = 1;
const HDR_MODE_HLG = 2;
const HDR_MODE_BT2020_SDR = 3;

/**
 * Decide how a track's colours must be rendered from its colour-space tags.
 * Returns one of the HDR_MODE_* constants.
 */
export function detectHdrMode(colorSpace) {
  if (!colorSpace) return HDR_MODE_SDR;
  const t = colorSpace.transfer;
  if (t === 'pq' || t === 'smpte2084') return HDR_MODE_PQ;
  if (t === 'hlg' || t === 'arib-std-b67') return HDR_MODE_HLG;
  if (colorSpace.primaries === 'bt2020' || colorSpace.matrix === 'bt2020-ncl') return HDR_MODE_BT2020_SDR;
  return HDR_MODE_SDR;
}

function pqNits(n) {
  const m1 = 2610.0 / 16384.0;
  const m2 = (2523.0 / 4096.0) * 128.0;
  const c1 = 3424.0 / 4096.0;
  const c2 = (2413.0 / 4096.0) * 32.0;
  const c3 = (2392.0 / 4096.0) * 32.0;
  const np = Math.pow(Math.max(n, 0), 1 / m2);
  return 10000 * Math.pow(Math.max(np - c1, 0) / Math.max(c2 - c3 * np, 1e-6), 1 / m1);
}

function pqEncode(nits) {
  const m1 = 2610.0 / 16384.0;
  const m2 = (2523.0 / 4096.0) * 128.0;
  const c1 = 3424.0 / 4096.0;
  const c2 = (2413.0 / 4096.0) * 32.0;
  const c3 = (2392.0 / 4096.0) * 32.0;
  const lp = Math.pow(Math.max(nits, 0) / 10000, m1);
  return Math.pow((c1 + c2 * lp) / (1 + c3 * lp), m2);
}

function bt2390Eetf(e) {
  const srcMax = 0.75182709;
  const tgtMax = 0.58068888;
  const e1 = Math.min(1, Math.max(0, e / srcMax));
  const maxLum = tgtMax / srcMax;
  const ks = 1.5 * maxLum - 0.5;
  let e2 = e1;
  if (e1 >= ks) {
    const t = (e1 - ks) / (1 - ks);
    const t2 = t * t;
    const t3 = t2 * t;
    e2 = (2 * t3 - 3 * t2 + 1) * ks + (t3 - 2 * t2 + t) * (1 - ks) + (-2 * t3 + 3 * t2) * maxLum;
  }
  return e2 * srcMax;
}

function srgbOetf(c) {
  const x = Math.min(1, Math.max(0, c));
  return x <= 0.0031308 ? 12.92 * x : 1.055 * Math.pow(x, 1 / 2.4) - 0.055;
}

// Luma-only lookup used by the slow 2D-canvas fallback (no WebGL2).
function buildLuma298Lut(is10Bit, hdrMode, fullRange) {
  const size = is10Bit ? 1024 : 256;
  const lut = new Int32Array(size);
  for (let i = 0; i < size; i++) {
    let y8;
    if (!is10Bit) {
      y8 = i;
    } else if (hdrMode === HDR_MODE_SDR || hdrMode === HDR_MODE_BT2020_SDR) {
      y8 = i >> 2;
    } else {
      const yNorm = fullRange
        ? Math.min(1, Math.max(0, i / 1023))
        : Math.min(1, Math.max(0, (i / 1023 - 0.0627451) * 1.1643835));
      let nits;
      if (hdrMode === HDR_MODE_HLG) {
        const a = 0.17883277, b = 0.28466892, c = 0.55991073;
        const scene = yNorm <= 0.5 ? (yNorm * yNorm) / 3 : (Math.exp((yNorm - c) / a) + b) / 12;
        nits = 1000 * Math.pow(Math.max(scene, 1e-6), 1.2);
      } else {
        nits = pqNits(yNorm);
      }
      const mapped = pqNits(bt2390Eetf(pqEncode(nits))) / 203;
      const sdr = srgbOetf(mapped) * 255;
      y8 = Math.min(235, Math.max(16, Math.round(16 + (sdr * 219) / 255)));
    }
    const clamped = y8 <= 16 ? 0 : (y8 >= 235 ? 219 : y8 - 16);
    lut[i] = clamped * 298 + 128;
  }
  return lut;
}

function create2dYuvRenderer(initialCanvas, hdrMode, video) {
  let canvas = initialCanvas;
  let ctx = canvas.getContext('2d', { alpha: false });
  if (!ctx) {
    // If initial canvas was locked to a lost WebGL2 context, swap in a fresh 2D canvas
    const fresh = document.createElement('canvas');
    fresh.className = initialCanvas.className;
    fresh.style.filter = video?.style?.filter || '';
    if (initialCanvas.parentElement) {
      initialCanvas.parentElement.replaceChild(fresh, initialCanvas);
    }
    canvas = fresh;
    ctx = canvas.getContext('2d', { alpha: false });
    if (!ctx) return null;
  }
  let curW = 0;
  let curH = 0;
  let imgData = null;
  let out32 = null;
  let yLut8 = null;
  let yLut10 = null;

  return {
    get canvas() { return canvas; },
    render(frame) {
      const w = frame.width;
      const h = frame.height;
      const data = frame.data;
      const layout = frame.layout;
      if (!w || !h || !data || !layout || layout.length < 3) return;

      if (curW !== w || curH !== h || !imgData) {
        curW = w;
        curH = h;
        canvas.width = w;
        canvas.height = h;
        imgData = ctx.createImageData(w, h);
        out32 = new Uint32Array(imgData.data.buffer);
      }

      const is10Bit = frame.format === 62 || (layout[0].stride >= w * 2 && frame.format !== 0 && frame.format !== 12);
      const yLut = is10Bit
        ? (yLut10 || (yLut10 = buildLuma298Lut(true, hdrMode, false)))
        : (yLut8 || (yLut8 = buildLuma298Lut(false, HDR_MODE_SDR, false)));

      const yOff = layout[0].offset;
      const uOff = layout[1].offset;
      const vOff = layout[2].offset;
      const yStride = layout[0].stride;
      const uStride = layout[1].stride;
      const vStride = layout[2].stride;

      const cw = w >> 1;
      const ch = h >> 1;
      const u8Bytes = imgData.data;

      for (let cy = 0; cy < ch; cy++) {
        const yRow0 = yOff + (cy << 1) * yStride;
        const yRow1 = yRow0 + yStride;
        const uRow = uOff + cy * uStride;
        const vRow = vOff + cy * vStride;
        let outRow0 = (cy << 1) * w;
        let outRow1 = outRow0 + w;

        for (let cx = 0; cx < cw; cx++) {
          let u8;
          let v8;
          let yy00;
          let yy01;
          let yy10;
          let yy11;
          if (is10Bit) {
            const cByte = cx << 1;
            u8 = (((data[uRow + cByte] | (data[uRow + cByte + 1] << 8)) >> 2) & 0xFF) - 128;
            v8 = (((data[vRow + cByte] | (data[vRow + cByte + 1] << 8)) >> 2) & 0xFF) - 128;
            const lByte = cx << 2;
            yy00 = yLut[(data[yRow0 + lByte] | (data[yRow0 + lByte + 1] << 8)) & 0x3FF];
            yy01 = yLut[(data[yRow0 + lByte + 2] | (data[yRow0 + lByte + 3] << 8)) & 0x3FF];
            yy10 = yLut[(data[yRow1 + lByte] | (data[yRow1 + lByte + 1] << 8)) & 0x3FF];
            yy11 = yLut[(data[yRow1 + lByte + 2] | (data[yRow1 + lByte + 3] << 8)) & 0x3FF];
          } else {
            u8 = data[uRow + cx] - 128;
            v8 = data[vRow + cx] - 128;
            const lx = cx << 1;
            yy00 = yLut[data[yRow0 + lx]];
            yy01 = yLut[data[yRow0 + lx + 1]];
            yy10 = yLut[data[yRow1 + lx]];
            yy11 = yLut[data[yRow1 + lx + 1]];
          }

          const rD = 459 * v8;
          const gD = -55 * u8 - 136 * v8;
          const bD = 541 * u8;

          let r;
          let g;
          let b;
          if (IS_LITTLE_ENDIAN) {
            r = (yy00 + rD) >> 8; r = r < 0 ? 0 : (r > 255 ? 255 : r);
            g = (yy00 + gD) >> 8; g = g < 0 ? 0 : (g > 255 ? 255 : g);
            b = (yy00 + bD) >> 8; b = b < 0 ? 0 : (b > 255 ? 255 : b);
            out32[outRow0++] = (0xFF000000 | (b << 16) | (g << 8) | r) >>> 0;

            r = (yy01 + rD) >> 8; r = r < 0 ? 0 : (r > 255 ? 255 : r);
            g = (yy01 + gD) >> 8; g = g < 0 ? 0 : (g > 255 ? 255 : g);
            b = (yy01 + bD) >> 8; b = b < 0 ? 0 : (b > 255 ? 255 : b);
            out32[outRow0++] = (0xFF000000 | (b << 16) | (g << 8) | r) >>> 0;

            r = (yy10 + rD) >> 8; r = r < 0 ? 0 : (r > 255 ? 255 : r);
            g = (yy10 + gD) >> 8; g = g < 0 ? 0 : (g > 255 ? 255 : g);
            b = (yy10 + bD) >> 8; b = b < 0 ? 0 : (b > 255 ? 255 : b);
            out32[outRow1++] = (0xFF000000 | (b << 16) | (g << 8) | r) >>> 0;

            r = (yy11 + rD) >> 8; r = r < 0 ? 0 : (r > 255 ? 255 : r);
            g = (yy11 + gD) >> 8; g = g < 0 ? 0 : (g > 255 ? 255 : g);
            b = (yy11 + bD) >> 8; b = b < 0 ? 0 : (b > 255 ? 255 : b);
            out32[outRow1++] = (0xFF000000 | (b << 16) | (g << 8) | r) >>> 0;
          } else {
            const p0 = (outRow0++) << 2;
            r = (yy00 + rD) >> 8; u8Bytes[p0] = r < 0 ? 0 : (r > 255 ? 255 : r);
            g = (yy00 + gD) >> 8; u8Bytes[p0 + 1] = g < 0 ? 0 : (g > 255 ? 255 : g);
            b = (yy00 + bD) >> 8; u8Bytes[p0 + 2] = b < 0 ? 0 : (b > 255 ? 255 : b);
            u8Bytes[p0 + 3] = 255;

            const p1 = (outRow0++) << 2;
            r = (yy01 + rD) >> 8; u8Bytes[p1] = r < 0 ? 0 : (r > 255 ? 255 : r);
            g = (yy01 + gD) >> 8; u8Bytes[p1 + 1] = g < 0 ? 0 : (g > 255 ? 255 : g);
            b = (yy01 + bD) >> 8; u8Bytes[p1 + 2] = b < 0 ? 0 : (b > 255 ? 255 : b);
            u8Bytes[p1 + 3] = 255;

            const p2 = (outRow1++) << 2;
            r = (yy10 + rD) >> 8; u8Bytes[p2] = r < 0 ? 0 : (r > 255 ? 255 : r);
            g = (yy10 + gD) >> 8; u8Bytes[p2 + 1] = g < 0 ? 0 : (g > 255 ? 255 : g);
            b = (yy10 + bD) >> 8; u8Bytes[p2 + 2] = b < 0 ? 0 : (b > 255 ? 255 : b);
            u8Bytes[p2 + 3] = 255;

            const p3 = (outRow1++) << 2;
            r = (yy11 + rD) >> 8; u8Bytes[p3] = r < 0 ? 0 : (r > 255 ? 255 : r);
            g = (yy11 + gD) >> 8; u8Bytes[p3 + 1] = g < 0 ? 0 : (g > 255 ? 255 : g);
            b = (yy11 + bD) >> 8; u8Bytes[p3 + 2] = b < 0 ? 0 : (b > 255 ? 255 : b);
            u8Bytes[p3 + 3] = 255;
          }
        }
      }

      ctx.putImageData(imgData, 0, 0);
    },
    destroy() {
      imgData = null;
      out32 = null;
      if (canvas !== initialCanvas) canvas.remove();
    },
  };
}

function createWebGlYuvRenderer(video, hdrMode, fullRange) {
  const canvas = document.createElement('canvas');
  canvas.className = 'custom-player-sw-canvas';
  canvas.style.filter = video.style.filter || '';

  const parent = video.parentElement;
  if (parent) {
    if (video.nextSibling) {
      parent.insertBefore(canvas, video.nextSibling);
    } else {
      parent.appendChild(canvas);
    }
  }

  let fallback2d = null;
  const filterObserver = new MutationObserver(() => {
    const f = video.style.filter || '';
    if (canvas.style.filter !== f) canvas.style.filter = f;
    if (fallback2d && fallback2d.canvas.style.filter !== f) fallback2d.canvas.style.filter = f;
  });
  filterObserver.observe(video, { attributes: true, attributeFilter: ['style'] });

  const gl = canvas.getContext('webgl2', {
    alpha: false,
    antialias: false,
    depth: false,
    stencil: false,
    powerPreference: 'high-performance',
  });

  if (!gl) {
    const r2d = create2dYuvRenderer(canvas, hdrMode, video);
    return {
      canvas: r2d ? r2d.canvas : canvas,
      render(frame) { if (r2d) r2d.render(frame); },
      destroy() {
        filterObserver.disconnect();
        if (r2d) r2d.destroy();
        canvas.remove();
      },
    };
  }

  const onContextLost = (e) => {
    e.preventDefault();
    if (!fallback2d) fallback2d = create2dYuvRenderer(canvas, hdrMode, video);
  };
  canvas.addEventListener('webglcontextlost', onContextLost);

  const compile = (type, src) => {
    const sh = gl.createShader(type);
    gl.shaderSource(sh, src);
    gl.compileShader(sh);
    return sh;
  };
  const prog = gl.createProgram();
  gl.attachShader(prog, compile(gl.VERTEX_SHADER, VERT_SRC));
  gl.attachShader(prog, compile(gl.FRAGMENT_SHADER, FRAG_SRC));
  gl.linkProgram(prog);
  gl.useProgram(prog);

  const vbo = gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
  const aPos = gl.getAttribLocation(prog, 'aPos');
  gl.enableVertexAttribArray(aPos);
  gl.vertexAttribPointer(aPos, 2, gl.FLOAT, false, 0, 0);

  const createTex = (unit, uniformName) => {
    const tex = gl.createTexture();
    gl.activeTexture(gl.TEXTURE0 + unit);
    gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    gl.uniform1i(gl.getUniformLocation(prog, uniformName), unit);
    return tex;
  };

  const texY = createTex(0, 'uTexY');
  const texU = createTex(1, 'uTexU');
  const texV = createTex(2, 'uTexV');

  const uIs10Bit = gl.getUniformLocation(prog, 'uIs10Bit');
  const uMode = gl.getUniformLocation(prog, 'uMode');
  const uFullRange = gl.getUniformLocation(prog, 'uFullRange');
  const uScaleY = gl.getUniformLocation(prog, 'uScaleY');
  const uScaleUV = gl.getUniformLocation(prog, 'uScaleUV');
  gl.uniform1i(uMode, hdrMode);
  gl.uniform1i(uFullRange, fullRange ? 1 : 0);

  let curW = 0;
  let curH = 0;

  return {
    canvas,
    render(frame) {
      if (fallback2d || gl.isContextLost()) {
        if (!fallback2d) fallback2d = create2dYuvRenderer(canvas, hdrMode, video);
        if (fallback2d) fallback2d.render(frame);
        return;
      }
      const w = frame.width;
      const h = frame.height;
      const data = frame.data;
      const layout = frame.layout;
      if (!w || !h || !data || !layout || layout.length < 3) return;

      if (curW !== w || curH !== h) {
        curW = w;
        curH = h;
        canvas.width = w;
        canvas.height = h;
        gl.viewport(0, 0, w, h);
      }

      const is10Bit = frame.format === 62 || (layout[0].stride >= w * 2 && frame.format !== 0 && frame.format !== 12);
      gl.uniform1i(uIs10Bit, is10Bit ? 1 : 0);
      gl.uniform2f(uScaleY, 1.0, 1.0);
      gl.uniform2f(uScaleUV, 1.0, 1.0);
      gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);

      const cw = w >> 1;
      const ch = h >> 1;
      const planes = [
        [0, texY, layout[0], w, h],
        [1, texU, layout[1], cw, ch],
        [2, texV, layout[2], cw, ch],
      ];

      const internalFmt = is10Bit ? gl.RG8 : gl.R8;
      const fmt = is10Bit ? gl.RG : gl.RED;
      const bpsShift = is10Bit ? 1 : 0;

      for (const [unit, tex, pl, pw, ph] of planes) {
        const stridePixels = Math.max(pw, pl.stride >> bpsShift);
        gl.activeTexture(gl.TEXTURE0 + unit);
        gl.bindTexture(gl.TEXTURE_2D, tex);
        gl.pixelStorei(gl.UNPACK_ROW_LENGTH, stridePixels === pw ? 0 : stridePixels);
        gl.texImage2D(gl.TEXTURE_2D, 0, internalFmt, pw, ph, 0, fmt, gl.UNSIGNED_BYTE, data.subarray(pl.offset));
      }
      gl.pixelStorei(gl.UNPACK_ROW_LENGTH, 0);
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    },
    destroy() {
      filterObserver.disconnect();
      canvas.removeEventListener('webglcontextlost', onContextLost);
      if (fallback2d) fallback2d.destroy();
      try {
        gl.deleteTexture(texY);
        gl.deleteTexture(texU);
        gl.deleteTexture(texV);
        gl.deleteBuffer(vbo);
        gl.deleteProgram(prog);
      } catch (_) {}
      canvas.remove();
    },
  };
}

export async function createMkvSwVideoRenderer({
  vTrack,
  vDecoderConfig,
  video,
  initialSeekSec = 0,
  onFirstFrame,
  onError,
}) {
  const LibAV = await loadLibavHevc();
  const baseUrl = new URL('/wasm/libav', window.location.origin).href;
  const av = await LibAV.LibAV({ yesthreads: true, base: baseUrl });

  const isThreaded = av.libavjsMode === 'threads';
  const threads = isThreaded ? Math.min(4, Math.max(2, navigator.hardwareConcurrency || 4)) : 1;
  const codecName = vTrack.codec === 'hevc' ? 'hevc' : 'hevc';

  const [, decCtx, pktPtr, framePtr] = await av.ff_init_decoder(codecName, {
    codecpar: vDecoderConfig?.description
      ? { extradata: new Uint8Array(vDecoderConfig.description) }
      : undefined,
    ...(threads > 1 ? { threads } : {}),
  });

  const cs = vDecoderConfig?.colorSpace;
  const hdrMode = detectHdrMode(cs);
  const renderer = createWebGlYuvRenderer(video, hdrMode, Boolean(cs && cs.fullRange));
  const prevOpacity = video.style.opacity;
  video.style.opacity = '0';

  const is4k = (vTrack.codedWidth || 0) > 1920 || (vTrack.codedHeight || 0) > 1080;
  const maxQueue = is4k ? 12 : 24;

  let disposed = false;
  let decodeGen = 0;
  let frameQueue = [];
  let lastRenderedPts = -1;
  let lastDecodedPts = -1;
  let firstFrameFired = false;
  let skipNonRef = false;
  let rafId = null;

  const pushDecodedFrames = (decodedFrames) => {
    for (const f of decodedFrames) {
      if (!f || !f.data) continue;
      const ptsSec = typeof f.pts === 'number' ? f.pts / 1000 : 0;
      lastDecodedPts = Math.max(lastDecodedPts, ptsSec);
      frameQueue.push({ ptsSec, frame: f });
    }
    if (frameQueue.length > 1) {
      frameQueue.sort((a, b) => a.ptsSec - b.ptsSec);
    }
    if (!firstFrameFired && frameQueue.length > 0) {
      firstFrameFired = true;
      const first = frameQueue[0];
      lastRenderedPts = first.ptsSec;
      renderer.render(first.frame);
      if (onFirstFrame) onFirstFrame(first.ptsSec);
    }
  };

  async function runDecodeLoop(seekSec) {
    const myGen = ++decodeGen;
    frameQueue = [];
    lastRenderedPts = -1;
    lastDecodedPts = -1;
    if (skipNonRef) {
      skipNonRef = false;
      try { await av.av_opt_set(decCtx, 'skip_frame', 'default', 0); } catch (_) {}
    }
    try { await av.avcodec_flush_buffers(decCtx); } catch (_) {}

    const vSink = new EncodedPacketSink(vTrack);
    const startPkt = seekSec > 0
      ? ((await vSink.getKeyPacket(seekSec)) || (await vSink.getFirstPacket()))
      : await vSink.getFirstPacket();

    let batch = [];
    const flushBatch = async (fin = false) => {
      if (disposed || myGen !== decodeGen) return;
      if (batch.length === 0 && !fin) return;
      const curT = video.currentTime || 0;
      const shouldSkip = !video.paused && lastDecodedPts > 0 && lastDecodedPts < curT - 0.35;
      if (shouldSkip !== skipNonRef) {
        skipNonRef = shouldSkip;
        try {
          await av.av_opt_set(decCtx, 'skip_frame', shouldSkip ? 'noref' : 'default', 0);
        } catch (_) {}
      }
      const pkts = batch;
      batch = [];
      const out = await av.ff_decode_multi(decCtx, pktPtr, framePtr, pkts, fin);
      if (disposed || myGen !== decodeGen) return;
      pushDecodedFrames(out);
    };

    for await (const pkt of vSink.packets(startPkt || undefined)) {
      if (disposed || myGen !== decodeGen) break;
      while (!disposed && myGen === decodeGen && frameQueue.length >= maxQueue) {
        await new Promise(r => setTimeout(r, 30));
      }
      if (disposed || myGen !== decodeGen) break;
      batch.push({
        data: new Uint8Array(pkt.data),
        pts: Math.round(pkt.timestamp * 1000),
        ptshi: 0,
        flags: pkt.type === 'key' ? 1 : 0,
      });
      if (batch.length >= 4) {
        await flushBatch(false);
      }
    }
    if (!disposed && myGen === decodeGen) {
      await flushBatch(true);
    }
  }

  const renderTick = () => {
    if (disposed) return;
    if (frameQueue.length > 0) {
      const t = video.currentTime || 0;
      // Drop frames further in the past while keeping the closest frame <= t + 25ms
      while (frameQueue.length > 1 && frameQueue[1].ptsSec <= t + 0.025) {
        frameQueue.shift();
      }
      const top = frameQueue[0];
      if (top && top.ptsSec !== lastRenderedPts && top.ptsSec <= t + 0.12) {
        lastRenderedPts = top.ptsSec;
        renderer.render(top.frame);
      }
    }
    rafId = requestAnimationFrame(renderTick);
  };
  rafId = requestAnimationFrame(renderTick);

  runDecodeLoop(initialSeekSec).catch((err) => {
    if (!disposed && onError) onError(err);
  });

  return {
    seek(newSec) {
      if (disposed) return;
      runDecodeLoop(newSec).catch((err) => {
        if (!disposed && onError) onError(err);
      });
    },
    destroy() {
      disposed = true;
      decodeGen++;
      if (rafId !== null) {
        cancelAnimationFrame(rafId);
        rafId = null;
      }
      frameQueue = [];
      video.style.opacity = prevOpacity || '';
      renderer.destroy();
      av.ff_free_decoder(decCtx, pktPtr, framePtr).catch(() => {}).finally(() => {
        try { av.terminate(); } catch (_) {}
      });
    },
  };
}
