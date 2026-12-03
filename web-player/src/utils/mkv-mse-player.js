/**
 * SPYTube Web — Streaming MKV-to-MSE Player
 * Streams large MKV files (4K/1080p H.264/HEVC + AC-3 / E-AC-3 / DTS / TrueHD / AAC / FLAC)
 * via HTTP Range requests, decodes multi-format audio in WASM -> AAC, and remuxes video
 * zero-copy into fragmented MP4 for HTML5 <video> MediaSource Extensions (MSE).
 */

import {
  Input,
  UrlSource,
  MATROSKA,
  WEBM,
  MP4,
  EncodedPacketSink,
  AudioSampleSink,
  Output,
  Mp4OutputFormat,
  AppendOnlyStreamTarget,
  EncodedVideoPacketSource,
  EncodedAudioPacketSource,
  AudioSampleSource,
} from 'mediabunny';
import { registerAc3Decoder } from '@mediabunny/ac3';

let ac3Registered = false;
let dtsRegistered = false;
let trueHdRegistered = false;
let aacEncoderRegistered = false;
const swOnlyHevcProfiles = new Set();

async function ensureAudioCodecs({ codec, needsAacEncode }) {
  if (!ac3Registered && (codec === 'ac3' || codec === 'eac3')) {
    registerAc3Decoder();
    ac3Registered = true;
  }
  if (!dtsRegistered && codec === 'dts') {
    const { registerDtsDecoder } = await import('@mediabunny/dts');
    registerDtsDecoder();
    dtsRegistered = true;
  }
  if (!trueHdRegistered && codec === 'truehd') {
    const { registerTrueHdDecoder } = await import('@mediabunny/truehd');
    registerTrueHdDecoder();
    trueHdRegistered = true;
  }
  if (!aacEncoderRegistered && needsAacEncode) {
    const { registerAacEncoder } = await import('@mediabunny/aac-encoder');
    registerAacEncoder();
    aacEncoderRegistered = true;
  }
}

const DECODABLE_AUDIO_CODECS = new Set([
  'aac', 'opus', 'mp3', 'eac3', 'ac3', 'dts', 'truehd', 'flac', 'vorbis',
  'pcm-s16', 'pcm-s16be', 'pcm-s24', 'pcm-s24be', 'pcm-s32', 'pcm-s32be',
  'pcm-f32', 'pcm-f32be', 'pcm-u8', 'pcm-s8',
]);
const PASSTHROUGH_AUDIO_CODECS = new Set(['aac', 'opus']);
const AAC_SUPPORTED_RATES = [
  96000, 88200, 64000, 48000, 44100, 32000,
  24000, 22050, 16000, 12000, 11025, 8000, 7350,
];

// True for PQ (HDR10 / HDR10+ / Dolby Vision profile 8 base layer) or HLG video.
function isHdrColorSpace(cs) {
  if (!cs) return false;
  return cs.transfer === 'pq' || cs.transfer === 'smpte2084' || cs.transfer === 'hlg' || cs.transfer === 'arib-std-b67';
}

// Can this screen actually show HDR? Users can override with localStorage 'spytube.hdr'
// set to 'native' (never tone-map) or 'tonemap' (always tone-map HDR video).
function displaySupportsHdr() {
  try {
    const pref = localStorage.getItem('spytube.hdr');
    if (pref === 'native') return true;
    if (pref === 'tonemap') return false;
  } catch (_) {}
  try {
    if (typeof matchMedia === 'function') {
      const q = matchMedia('(dynamic-range: high)');
      if (q.media !== 'not all' && q.media !== 'bad query') return q.matches === true;
    }
  } catch (_) {}
  return false;
}

export function toCorsStreamUrl(rawUrl) {
  if (!rawUrl) return rawUrl;
  if (rawUrl.startsWith('/api/stream-proxy')) {
    return rawUrl.includes('cors=1') ? rawUrl : `${rawUrl}&cors=1`;
  }
  if (rawUrl.startsWith('http://') || rawUrl.startsWith('https://')) {
    return `/api/stream-proxy?url=${encodeURIComponent(rawUrl)}&cors=1`;
  }
  return rawUrl;
}

function matchLang(trackLang, trackName, preferred) {
  if (!preferred || preferred === 'Default') return false;
  const pl = preferred.toLowerCase();
  const map = { hindi: 'hi', english: 'en', tamil: 'ta', telugu: 'te', malayalam: 'ml', kannada: 'kn', bengali: 'bn', marathi: 'mr', punjabi: 'pa', japanese: 'ja', korean: 'ko', spanish: 'es', french: 'fr' };
  const code = map[pl];
  const candidates = [trackLang, trackName].filter(Boolean).map(v => v.toLowerCase());
  for (const cand of candidates) {
    if (cand === pl || cand.includes(pl) || cand.startsWith(pl.slice(0, 2))) return true;
    if (code && (cand === code || cand.startsWith(code) || cand.includes(` ${code} `))) return true;
  }
  return false;
}

function pickAudioTrack(aTracks, preferredAudio) {
  const supported = aTracks.filter(t => DECODABLE_AUDIO_CODECS.has((t.codec || '').toLowerCase()));
  if (!supported.length) return null;
  if (preferredAudio && preferredAudio !== 'Default') {
    const matched = supported.find(t => matchLang(t.languageCode, t.name, preferredAudio));
    if (matched) return matched;
  }
  return supported[0];
}

export async function createMkvMsePlayer({
  video,
  url,
  preferredAudio = 'Hindi',
  startTime = 0,
  onReady,
  onError,
  onStatus,
}) {
  const MediaSourceImpl = typeof MediaSource !== 'undefined'
    ? MediaSource
    : (typeof ManagedMediaSource !== 'undefined' ? ManagedMediaSource : null);

  if (!MediaSourceImpl) {
    throw new Error('MediaSource Extensions (MSE) not supported in this browser');
  }

  let disposed = false;
  let generation = 0;
  let currentInput = null;
  let currentOutput = null;
  let mediaSource = null;
  let objectUrl = null;
  let sourceBuffer = null;
  let sbQueue = [];
  let sbBusy = false;

  const corsUrl = toCorsStreamUrl(url);
  if (onStatus) onStatus('Reading MKV stream headers...');

  currentInput = new Input({
    formats: [MATROSKA, WEBM, MP4],
    source: new UrlSource(corsUrl, {
      requestInit: { mode: 'cors', credentials: 'omit', cache: 'default' },
      maxCacheSize: 160 * 1024 * 1024, // 160 MiB buffer cache for high bitrate 4K/1080p
      parallelism: 4, // 4 parallel workers for concurrent pipelined range chunk requests
      // Cap retries: default retries forever, which hangs the player on a dead host
      getRetryDelay: (x) => (x > 4 ? null : Math.min(2 ** (x - 2), 16)),
    }),
  });

  const vTrack = await currentInput.getPrimaryVideoTrack();
  if (!vTrack) {
    throw new Error('No video track found in MKV');
  }
  const vDecoderConfig = await vTrack.getDecoderConfig();
  const vCodecParam = await vTrack.getCodecParameterString();

  const aTracks = await currentInput.getAudioTracks();
  const aTrack = pickAudioTrack(aTracks, preferredAudio);

  if (disposed) {
    currentInput.dispose();
    return null;
  }

  const vCodec = vTrack.codec;
  const aCodec = aTrack ? (aTrack.codec || '').toLowerCase() : null;
  const aCodecParam = aTrack ? await aTrack.getCodecParameterString().catch(() => null) : null;

  const vParamHvc1 = vCodecParam.startsWith('hev1.')
    ? vCodecParam.replace(/^hev1\./, 'hvc1.')
    : vCodecParam;
  const vParamHev1 = vCodecParam.startsWith('hvc1.')
    ? vCodecParam.replace(/^hvc1\./, 'hev1.')
    : vCodecParam;
  const videoCandidates = [...new Set([vParamHvc1, vCodecParam, vParamHev1])].filter(Boolean);

  let passthroughAudio = false;
  if (aTrack && PASSTHROUGH_AUDIO_CODECS.has(aCodec) && aCodecParam) {
    passthroughAudio = videoCandidates.some(v =>
      MediaSourceImpl.isTypeSupported(`video/mp4; codecs="${v}, ${aCodecParam}"`)
    );
  }

  const outAudioCodec = passthroughAudio ? aCodec : 'aac';
  const audioCodecStr = aTrack ? (passthroughAudio ? aCodecParam : 'mp4a.40.2') : null;

  await ensureAudioCodecs({
    codec: aCodec,
    needsAacEncode: Boolean(aTrack && !passthroughAudio),
  });

  if (disposed) {
    currentInput.dispose();
    return null;
  }

  const mimeCandidates = videoCandidates.map(v =>
    audioCodecStr ? `video/mp4; codecs="${v}, ${audioCodecStr}"` : `video/mp4; codecs="${v}"`
  );
  const hasNativeMse = mimeCandidates.some(m => MediaSourceImpl.isTypeSupported(m));
  const supportedMimes = hasNativeMse
    ? mimeCandidates.filter(m => MediaSourceImpl.isTypeSupported(m))
    : [...mimeCandidates];

  let hevcMcUnsupported = false;
  if (vCodec === 'hevc' && !swOnlyHevcProfiles.has(vCodecParam) && navigator.mediaCapabilities?.decodingInfo) {
    try {
      const checks = await Promise.all(videoCandidates.map((vc) =>
        navigator.mediaCapabilities.decodingInfo({
          type: 'media-source',
          video: {
            contentType: `video/mp4; codecs="${vc}"`,
            width: vTrack.codedWidth || 1920,
            height: vTrack.codedHeight || 1080,
            bitrate: 15000000,
            framerate: 24,
          },
        }).catch(() => null)
      ));
      const valid = checks.filter(Boolean);
      if (valid.length > 0 && valid.every((r) => !r.supported)) {
        hevcMcUnsupported = true;
        if (vCodecParam) swOnlyHevcProfiles.add(vCodecParam);
      }
    } catch (_) {}
  }

  // HDR / wide-gamut HEVC on a screen that cannot show HDR: the browser's own decoder path
  // hands raw PQ/HLG BT.2020 pixels to an SDR display, which looks washed out and wrong.
  // In that case decode ourselves and tone-map to SDR (same renderer used for unsupported HEVC).
  const hdrContent = isHdrColorSpace(vDecoderConfig && vDecoderConfig.colorSpace);
  const forceTonemap = Boolean(vCodec === 'hevc' && hdrContent && !displaySupportsHdr());
  if (forceTonemap && onStatus) onStatus('HDR video on a standard screen: converting colours...');

  let useSwVideo = Boolean(vCodec === 'hevc' && (forceTonemap || swOnlyHevcProfiles.has(vCodecParam) || !hasNativeMse || hevcMcUnsupported));
  let swRenderer = null;
  let swFirstFrameReady = false;
  let swSwitching = false;
  let internalSeekTarget = null;
  let activeSeekBaseSec = startTime || 0;
  let readyFired = false;
  let initialReadySent = false;
  let durationRequested = false;

  async function openFreshMediaSource() {
    if (objectUrl) {
      try {
        video.removeAttribute('src');
        video.load();
      } catch (_) {}
      try { URL.revokeObjectURL(objectUrl); } catch (_) {}
      objectUrl = null;
    }
    sourceBuffer = null;
    sbQueue = [];
    sbBusy = false;

    mediaSource = new MediaSourceImpl();
    objectUrl = URL.createObjectURL(mediaSource);

    const sourceOpenPromise = new Promise((resolve, reject) => {
      const onOpen = () => {
        mediaSource.removeEventListener('sourceopen', onOpen);
        resolve();
      };
      mediaSource.addEventListener('sourceopen', onOpen);
      setTimeout(() => reject(new Error('MediaSource open timeout')), 5000);
    });

    video.src = objectUrl;
    video.load();
    await sourceOpenPromise;
  }

  await openFreshMediaSource();

  const applyDuration = (d) => {
    if (disposed || !mediaSource || mediaSource.readyState !== 'open') return;
    if (!d || !Number.isFinite(d) || d <= 0) return;
    try {
      if (sourceBuffer && (sourceBuffer.updating || sbBusy)) {
        sourceBuffer.addEventListener('updateend', () => applyDuration(d), { once: true });
        return;
      }
      let minDur = d;
      if (sourceBuffer && sourceBuffer.buffered.length > 0) {
        const end = sourceBuffer.buffered.end(sourceBuffer.buffered.length - 1);
        if (end > minDur) minDur = end;
      }
      mediaSource.duration = minDur;
    } catch (_) {}
  };

  function isSourceBufferAlive() {
    if (disposed || !sourceBuffer || !mediaSource) return false;
    try {
      return mediaSource.readyState === 'open' && Array.prototype.includes.call(mediaSource.sourceBuffers, sourceBuffer);
    } catch (_) {
      return false;
    }
  }

  function flushSbQueue() {
    if (disposed || sbBusy || sbQueue.length === 0 || !isSourceBufferAlive()) return;
    try {
      if (sourceBuffer.updating) return;
    } catch (_) {
      return;
    }
    const next = sbQueue.shift();
    sbBusy = true;
    try {
      sourceBuffer.appendBuffer(next);
    } catch (err) {
      sbBusy = false;
      if (err.name === 'QuotaExceededError') {
        sbQueue.unshift(next);
        try {
          const ct = video.currentTime || 0;
          if (ct > 15 && sourceBuffer.buffered.length > 0 && sourceBuffer.buffered.start(0) < ct - 10) {
            sourceBuffer.remove(0, ct - 10);
          }
        } catch (_) {}
      } else {
        console.warn('[MKV-MSE] appendBuffer error:', err);
      }
    }
  }

  function getBufferedAhead(pos) {
    if (!isSourceBufferAlive()) return 0;
    try {
      for (let i = 0; i < sourceBuffer.buffered.length; i++) {
        const s = sourceBuffer.buffered.start(i);
        const e = sourceBuffer.buffered.end(i);
        if (pos >= s - 1 && pos <= e) {
          return Math.max(0, e - pos);
        }
      }
    } catch (_) {}
    return 0;
  }

  function isBufferedAt(pos) {
    if (!isSourceBufferAlive()) return false;
    try {
      for (let i = 0; i < sourceBuffer.buffered.length; i++) {
        if (pos >= sourceBuffer.buffered.start(i) - 0.5 && pos <= sourceBuffer.buffered.end(i)) {
          return true;
        }
      }
    } catch (_) {}
    return false;
  }

  function maybeFireReady(seekSec) {
    if (disposed || readyFired || swSwitching) return;
    if (aTrack || !useSwVideo) {
      if (!isSourceBufferAlive()) return;
      let bufStart = 0;
      try {
        if (sourceBuffer.buffered.length === 0) return;
        bufStart = sourceBuffer.buffered.start(0);
      } catch (_) {
        return;
      }
      if (bufStart > (video.currentTime || 0) + 0.5 || seekSec > 0) {
        const target = seekSec > 0 ? Math.max(seekSec, bufStart) : bufStart;
        if (Math.abs((video.currentTime || 0) - target) > 0.25) {
          internalSeekTarget = target;
          try { video.currentTime = target; } catch (_) {}
        }
      }
    }
    const videoDecodedReady = useSwVideo
      ? swFirstFrameReady
      : (video.readyState >= 2 && video.videoWidth > 0);
    if (!videoDecodedReady) return;
    readyFired = true;
    if (!durationRequested && currentInput) {
      durationRequested = true;
      currentInput.computeDuration().then(applyDuration).catch(() => {});
    }
    if (!initialReadySent) {
      initialReadySent = true;
      if (onReady) onReady();
    }
  }

  async function switchToSwHevcMode(resumeSec) {
    if (disposed || useSwVideo || swSwitching || vCodec !== 'hevc') return false;
    swSwitching = true;
    if (vCodecParam) swOnlyHevcProfiles.add(vCodecParam);
    useSwVideo = true;
    readyFired = false;
    swFirstFrameReady = false;
    sbQueue = [];
    if (onStatus) onStatus('Switching to built-in HEVC decoder...');
    if (currentOutput) {
      try { await currentOutput.cancel(); } catch (_) {}
      currentOutput = null;
    }
    await openFreshMediaSource();
    swSwitching = false;
    await startPump(resumeSec || activeSeekBaseSec || startTime || 0);
    return true;
  }

  async function startPump(seekSec = 0) {
    const myGen = ++generation;
    sbQueue = [];
    activeSeekBaseSec = seekSec;

    if (currentOutput) {
      try { await currentOutput.cancel(); } catch (_) {}
      currentOutput = null;
    }

    if (isSourceBufferAlive()) {
      await new Promise((res) => {
        try {
          if (!sourceBuffer.updating) return res();
          sourceBuffer.addEventListener('updateend', res, { once: true });
        } catch (_) {
          res();
        }
      });
      try {
        if (isSourceBufferAlive() && sourceBuffer.buffered.length > 0) {
          sourceBuffer.abort();
          sourceBuffer.remove(0, Infinity);
          await new Promise((res) => {
            if (!isSourceBufferAlive() || !sourceBuffer.updating) return res();
            sourceBuffer.addEventListener('updateend', res, { once: true });
          });
        }
      } catch (_) {}
    }

    if (disposed || myGen !== generation) return;

    const vSource = useSwVideo ? null : new EncodedVideoPacketSource(vCodec);
    let aSource = null;
    if (aTrack) {
      if (passthroughAudio) {
        aSource = new EncodedAudioPacketSource(aCodec);
      } else {
        const inCh = aTrack.numberOfChannels || 2;
        const outCh = Math.min(inCh, 6);
        const needResample = !AAC_SUPPORTED_RATES.includes(aTrack.sampleRate);
        const transform = (outCh !== inCh || needResample)
          ? {
              ...(outCh !== inCh ? { numberOfChannels: outCh } : {}),
              ...(needResample ? { sampleRate: 48000 } : {}),
            }
          : undefined;
        aSource = new AudioSampleSource({
          codec: 'aac',
          bitrate: outCh > 2 ? 384000 : 192000,
          ...(transform ? { transform } : {}),
        });
      }
    }

    const needOutput = Boolean(vSource || aSource);
    if (needOutput) {
      let sbInitPromise = null;
      const writable = new WritableStream({
        write(chunk) {
          if (disposed || myGen !== generation) return;
          const data = chunk instanceof Uint8Array ? chunk : (chunk?.data instanceof Uint8Array ? chunk.data : new Uint8Array(chunk?.data || chunk));
          sbQueue.push(data);
          if (!sbInitPromise) {
            sbInitPromise = (async () => {
              const outMime = await currentOutput.getMimeType();
              if (disposed || myGen !== generation || !mediaSource || mediaSource.readyState !== 'open') return;
              if (!sourceBuffer) {
                const audioFallbackMime = audioCodecStr ? `audio/mp4; codecs="${audioCodecStr}"` : null;
                const tryMimes = useSwVideo
                  ? [...new Set([audioFallbackMime, outMime])].filter(Boolean)
                  : [...new Set([...supportedMimes, outMime])].filter(Boolean);
                let lastErr = null;
                for (const m of tryMimes) {
                  try {
                    sourceBuffer = mediaSource.addSourceBuffer(m);
                    break;
                  } catch (e) {
                    lastErr = e;
                    console.warn('[MKV-MSE] addSourceBuffer rejected', m, e && e.message);
                  }
                }
                if (!sourceBuffer) {
                  if (!useSwVideo && vCodec === 'hevc') {
                    await switchToSwHevcMode(seekSec);
                    return;
                  }
                  throw new Error(`MSE SourceBuffer init failed (${tryMimes.join(' | ')}): ${lastErr && lastErr.message}`);
                }
                sourceBuffer.mode = 'segments';
                sourceBuffer.addEventListener('updateend', () => {
                  sbBusy = false;
                  flushSbQueue();
                  maybeFireReady(seekSec);
                });
              }
              flushSbQueue();
            })().catch((err) => {
              console.error('[MKV-MSE] SourceBuffer init failed:', err);
              if (!disposed && !swSwitching && onError) onError(err);
            });
          } else {
            flushSbQueue();
          }
        },
      });

      currentOutput = new Output({
        format: new Mp4OutputFormat({
          fastStart: 'fragmented',
          minimumFragmentDuration: useSwVideo ? 0.5 : 1.0,
        }),
        target: new AppendOnlyStreamTarget(writable),
      });

      if (vSource) {
        currentOutput.addVideoTrack(vSource, {
          frameRate: 24,
        });
      }
      if (aSource && aTrack) {
        const lc = (aTrack.languageCode || '').toLowerCase();
        const iso3Map = { hi: 'hin', en: 'eng', ta: 'tam', te: 'tel', ml: 'mal', kn: 'kan', bn: 'ben', mr: 'mar', pa: 'pan', ja: 'jpn', ko: 'kor', es: 'spa', fr: 'fra' };
        const lang3 = /^[a-z]{3}$/.test(lc) ? lc : (iso3Map[lc] || 'und');
        currentOutput.addAudioTrack(aSource, {
          languageCode: lang3,
        });
      }

      await currentOutput.start();
      if (disposed || myGen !== generation) return;
    }

    const vSink = new EncodedPacketSink(vTrack);
    const startKeyPkt = seekSec > 0
      ? ((await vSink.getKeyPacket(seekSec)) || (await vSink.getFirstPacket()))
      : await vSink.getFirstPacket();
    const actualStartSec = startKeyPkt ? startKeyPkt.timestamp : 0;
    activeSeekBaseSec = actualStartSec;

    if (onStatus) onStatus(useSwVideo ? 'Decoding HEVC stream...' : 'Buffering full-quality MKV stream...');

    if (useSwVideo) {
      if (!swRenderer) {
        const { createMkvSwVideoRenderer } = await import('./mkv-sw-video.js');
        if (disposed || myGen !== generation) return;
        swRenderer = await createMkvSwVideoRenderer({
          vTrack,
          vDecoderConfig,
          video,
          initialSeekSec: actualStartSec,
          onFirstFrame: () => {
            swFirstFrameReady = true;
            maybeFireReady(seekSec);
          },
          onError: (err) => {
            if (!disposed && !readyFired && onError) onError(err);
          },
        });
      } else {
        swRenderer.seek(actualStartSec);
      }
    }

    const TARGET_BUFFER_AHEAD = 45; // Preload up to 45s ahead for seamless 4K / large file playback
    const vPump = !vSource ? Promise.resolve() : (async () => {
      let sentConfig = false;
      for await (const pkt of vSink.packets(startKeyPkt || undefined)) {
        if (disposed || myGen !== generation) break;
        while (!disposed && myGen === generation && getBufferedAhead(video.currentTime || actualStartSec) > TARGET_BUFFER_AHEAD) {
          await new Promise(r => setTimeout(r, 80));
        }
        if (disposed || myGen !== generation) break;
        if (!sentConfig) {
          sentConfig = true;
          await vSource.add(pkt, { decoderConfig: vDecoderConfig });
        } else {
          await vSource.add(pkt);
        }
        maybeFireReady(seekSec);
      }
      vSource.close();
    })();

    const aPump = (async () => {
      if (!aTrack || !aSource) return;
      if (passthroughAudio) {
        const aSink = new EncodedPacketSink(aTrack);
        const aDecCfg = await aTrack.getDecoderConfig().catch(() => undefined);
        const firstAudioPkt = actualStartSec > 0
          ? ((await aSink.getPacket(actualStartSec)) || (await aSink.getFirstPacket()))
          : await aSink.getFirstPacket();
        let sentCfg = false;
        for await (const pkt of aSink.packets(firstAudioPkt || undefined)) {
          if (disposed || myGen !== generation) break;
          while (!disposed && myGen === generation && getBufferedAhead(video.currentTime || actualStartSec) > TARGET_BUFFER_AHEAD) {
            await new Promise(r => setTimeout(r, 80));
          }
          if (disposed || myGen !== generation) break;
          if (!sentCfg && aDecCfg) {
            sentCfg = true;
            await aSource.add(pkt, { decoderConfig: aDecCfg });
          } else {
            await aSource.add(pkt);
          }
        }
      } else {
        const aSink = new AudioSampleSink(aTrack);
        for await (const sample of aSink.samples(actualStartSec)) {
          try {
            if (disposed || myGen !== generation) break;
            while (!disposed && myGen === generation && getBufferedAhead(video.currentTime || actualStartSec) > TARGET_BUFFER_AHEAD) {
              await new Promise(r => setTimeout(r, 80));
            }
            if (disposed || myGen !== generation) break;
            await aSource.add(sample);
          } finally {
            sample.close();
          }
        }
      }
      aSource.close();
    })();

    Promise.all([vPump, aPump])
      .then(async () => {
        if (!disposed && myGen === generation && currentOutput) {
          await currentOutput.finalize();
          if (mediaSource && mediaSource.readyState === 'open' && !sbBusy && sbQueue.length === 0) {
            try { mediaSource.endOfStream(); } catch (_) {}
          }
        }
      })
      .catch((err) => {
        if (!disposed && myGen === generation && !swSwitching) {
          console.error('[MKV-MSE] Stream pump error:', err);
          if (onError) onError(err);
        }
      });
  }

  const onVideoReadyCheck = () => {
    maybeFireReady(activeSeekBaseSec);
  };

  const onVideoElementError = () => {
    if (disposed || swSwitching) return;
    if (vCodec === 'hevc' && !useSwVideo && (!readyFired || (video.webkitVideoDecodedByteCount || 0) === 0)) {
      console.warn('[MKV-MSE] Hardware HEVC rejected by browser pipeline; switching to WASM HEVC decoder');
      switchToSwHevcMode(video.currentTime || activeSeekBaseSec).catch(err => {
        if (!disposed && onError) onError(err);
      });
      return;
    }
    if (!readyFired && onError) {
      const msg = (video.error && video.error.message) || 'Video decode failed';
      onError(new Error(msg));
    }
  };

  const onSeeking = () => {
    if (disposed || swSwitching) return;
    const t = video.currentTime || 0;
    if (internalSeekTarget !== null && Math.abs(t - internalSeekTarget) < 1.5) {
      internalSeekTarget = null;
      return;
    }
    if (!readyFired && Math.abs(t - activeSeekBaseSec) < 3) return;
    if (!isBufferedAt(t)) {
      readyFired = false;
      startPump(t).catch(err => {
        if (!disposed && onError) onError(err);
      });
    }
  };

  video.addEventListener('loadeddata', onVideoReadyCheck);
  video.addEventListener('canplay', onVideoReadyCheck);
  video.addEventListener('error', onVideoElementError);
  video.addEventListener('seeking', onSeeking);

  await startPump(startTime);

  return {
    destroy() {
      disposed = true;
      generation++;
      video.removeEventListener('loadeddata', onVideoReadyCheck);
      video.removeEventListener('canplay', onVideoReadyCheck);
      video.removeEventListener('error', onVideoElementError);
      video.removeEventListener('seeking', onSeeking);
      if (swRenderer) {
        try { swRenderer.destroy(); } catch (_) {}
        swRenderer = null;
      }
      if (currentOutput) {
        try { currentOutput.cancel(); } catch (_) {}
        currentOutput = null;
      }
      if (currentInput) {
        try { currentInput.dispose(); } catch (_) {}
        currentInput = null;
      }
      if (objectUrl) {
        try { URL.revokeObjectURL(objectUrl); } catch (_) {}
        objectUrl = null;
      }
      sbQueue = [];
      sourceBuffer = null;
      mediaSource = null;
    },
  };
}
