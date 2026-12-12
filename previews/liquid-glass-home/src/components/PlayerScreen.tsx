import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import Hls from 'hls.js'
import { HugeiconsIcon } from '@hugeicons/react'
import {
  ArrowLeft01Icon,
  ArrowReloadHorizontalIcon,
  Loading03Icon,
  PauseIcon,
  PlayIcon,
  SkipBackIcon,
  SkipForwardIcon,
  VolumeHighIcon,
  VolumeMute02Icon,
} from '@hugeicons/core-free-icons'

import { GlassButton, GlassButtonGroup, GlassButtonGroupItem } from '@/components/liquid-glass'
import {
  GlassMenu,
  GlassMenuContent,
  GlassMenuLabel,
  GlassMenuRadioGroup,
  GlassMenuRadioItem,
  GlassMenuSeparator,
  GlassMenuTrigger,
} from '@/components/liquid-glass/glass-menu'
import { RangeSlider } from '@/components/liquid-glass/controls/RangeSlider'
import { fetchStreams, liveSources, type PlayTarget, type StreamSource } from '@/lib/playback'

type Props = {
  title: string
  subtitle: string
  backdrop?: string | null
  target?: PlayTarget
  liveUrl?: string
  onClose: () => void
}

const clock = (seconds: number) => {
  if (!Number.isFinite(seconds) || seconds < 0) return '0:00'
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  const s = Math.floor(seconds % 60)
  return h > 0 ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}` : `${m}:${String(s).padStart(2, '0')}`
}

export default function PlayerScreen({ title, subtitle, backdrop, target, liveUrl, onClose }: Props) {
  const videoRef = useRef<HTMLVideoElement>(null)
  const wantPlay = useRef(true)
  const [queue, setQueue] = useState<StreamSource[] | null>(liveUrl ? liveSources(liveUrl) : null)
  const [cursor, setCursor] = useState(0)
  const [attempt, setAttempt] = useState(0)
  const [loadError, setLoadError] = useState<string | null>(null)
  const [playFailed, setPlayFailed] = useState(false)
  const [blocked, setBlocked] = useState(false)
  const [sourceFailed, setSourceFailed] = useState(false)
  const [buffering, setBuffering] = useState(true)
  const [playing, setPlaying] = useState(false)
  const [muted, setMuted] = useState(false)
  const [time, setTime] = useState(0)
  const [duration, setDuration] = useState(0)

  const source = queue && queue.length > 0 ? queue[Math.min(cursor, queue.length - 1)] : null

  // On-demand titles: ask the site's streams API, which takes a few seconds on a cold cache.
  useEffect(() => {
    if (!target) return
    const controller = new AbortController()
    setQueue(null)
    setLoadError(null)
    fetchStreams(target, controller.signal)
      .then((result) => {
        setQueue(result.sources)
        setCursor(0)
      })
      .catch((error: unknown) => {
        if (controller.signal.aborted) return
        setQueue([])
        setLoadError(error instanceof Error ? error.message : 'Streams request failed')
      })
    return () => controller.abort()
  }, [target, attempt])

  const refuse = useCallback((error: unknown) => {
    const name = error instanceof DOMException ? error.name : ''
    if (name === 'NotAllowedError') setBlocked(true)
    else setPlayFailed(true)
  }, [])

  const nextSource = useCallback(() => {
    setCursor((current) => {
      if (!queue || current + 1 >= queue.length) return current
      return current + 1
    })
    setPlayFailed(false)
    setSourceFailed(true)
  }, [queue])

  // Wire one source at a time. A fatal hls.js error or a media error moves to the next source.
  useEffect(() => {
    const video = videoRef.current
    if (!video || !source) return

    let hls: Hls | null = null
    let cancelled = false
    wantPlay.current = true
    setBuffering(true)
    setPlayFailed(false)
    setBlocked(false)
    setSourceFailed(false)

    const nativeHls = video.canPlayType('application/vnd.apple.mpegurl') !== ''

    if (source.isHls && !nativeHls && Hls.isSupported()) {
      hls = new Hls({ enableWorker: true, maxBufferLength: 24, maxMaxBufferLength: 48 })
      hls.attachMedia(video)
      hls.on(Hls.Events.ERROR, (_event, data) => {
        if (!data.fatal || cancelled) return
        if (data.type === Hls.ErrorTypes.MEDIA_ERROR) {
          hls?.recoverMediaError()
          return
        }
        nextSource()
      })
      hls.loadSource(source.url)
    } else {
      video.src = source.url
    }

    const attemptPlay = () => {
      video.play().catch(refuse)
    }
    if (video.readyState >= 2) attemptPlay()

    return () => {
      cancelled = true
      hls?.destroy()
      video.removeAttribute('src')
      video.load()
    }
  }, [source?.url, nextSource, refuse])

  const seek = (percent: number) => {
    const video = videoRef.current
    if (!video || !Number.isFinite(video.duration) || video.duration === 0) return
    video.currentTime = (percent / 100) * video.duration
    setTime(video.currentTime)
  }

  const percent = duration > 0 ? (time / duration) * 100 : 0
  const exhausted = queue !== null && queue.length > 0 && cursor >= queue.length - 1 && sourceFailed
  const noStreams = queue !== null && queue.length === 0
  const retry = () => {
    setCursor(0)
    setAttempt((n) => n + 1)
  }

  const qualityLabel = useMemo(() => {
    if (!source) return 'Auto'
    return source.height ? `${source.height}p` : 'Auto'
  }, [source])

  return (
    <div className="fixed inset-0 z-50 isolate overflow-hidden bg-black">
      {backdrop && (
        <img aria-hidden src={backdrop} alt="" className="absolute inset-0 h-full w-full scale-105 object-cover opacity-70" />
      )}
      <video
        ref={videoRef}
        playsInline
        muted={muted}
        className="absolute inset-0 h-full w-full bg-black object-contain"
        onTimeUpdate={(event) => setTime(event.currentTarget.currentTime)}
        onDurationChange={(event) => setDuration(event.currentTarget.duration)}
        onCanPlay={(event) => {
          const video = event.currentTarget
          if (wantPlay.current && video.paused) video.play().catch(refuse)
        }}
        onPlaying={() => {
          setPlaying(true)
          setBuffering(false)
        }}
        onPause={() => {
          wantPlay.current = false
          setPlaying(false)
        }}
        onWaiting={() => setBuffering(true)}
        onError={() => nextSource()}
      />

      <div aria-hidden className="absolute inset-0 bg-gradient-to-t from-black/85 via-transparent to-black/60" />

      <div className="relative flex h-full flex-col justify-between px-4 py-4 sm:px-6">
        <div className="flex items-center justify-between gap-2">
          <GlassButton
            aria-label="Close player"
            className="w-12 px-0"
            icon={<HugeiconsIcon icon={ArrowLeft01Icon} />}
            onClick={onClose}
          />
          <GlassMenu>
            <GlassMenuTrigger className="px-4 text-[12px] font-semibold">{qualityLabel}</GlassMenuTrigger>
            <GlassMenuContent align="end" className="min-w-56">
              <GlassMenuLabel>Source</GlassMenuLabel>
              <GlassMenuSeparator />
              <GlassMenuRadioGroup
                value={String(cursor)}
                onValueChange={(value) => {
                  setCursor(Number(value))
                  setPlayFailed(false)
                }}
              >
                {(queue ?? []).slice(0, 12).map((item, index) => (
                  <GlassMenuRadioItem key={`${item.url}-${index}`} value={String(index)}>
                    {item.label}
                  </GlassMenuRadioItem>
                ))}
              </GlassMenuRadioGroup>
            </GlassMenuContent>
          </GlassMenu>
        </div>

        <div className="mx-auto w-full max-w-xl">
          <p className="text-[10.5px] font-semibold tracking-[0.18em] text-white/50 uppercase">
            {liveUrl ? 'Live' : 'Now playing'}
          </p>
          <h1 className="mt-1.5 text-[24px] leading-tight font-extrabold tracking-[-0.02em] sm:text-3xl">{title}</h1>
          <p className="mt-1 text-[12px] text-white/55">{subtitle}</p>

          {queue === null && (
            <div className="mt-5 flex items-center gap-2.5 text-[12.5px] text-white/70">
              <HugeiconsIcon icon={Loading03Icon} className="size-4 animate-spin" />
              Finding a stream. This takes a few seconds.
            </div>
          )}

          {queue !== null && queue.length > 0 && (
            <>
              <div className="mt-5 flex items-center gap-2">
                <GlassButtonGroup aria-label="Transport" size="lg">
                  <GlassButtonGroupItem
                    aria-label="Back 10 seconds"
                    onClick={() => {
                      const video = videoRef.current
                      if (video) video.currentTime = Math.max(0, video.currentTime - 10)
                    }}
                  >
                    <HugeiconsIcon icon={SkipBackIcon} />
                  </GlassButtonGroupItem>
                  <GlassButtonGroupItem
                    aria-label={playing ? 'Pause' : 'Play'}
                    onClick={() => {
                      const video = videoRef.current
                      if (!video) return
                      if (video.paused) {
                        wantPlay.current = true
                        setBlocked(false)
                        video.play().catch(refuse)
                      } else {
                        video.pause()
                      }
                    }}
                  >
                    <HugeiconsIcon icon={playing ? PauseIcon : PlayIcon} />
                  </GlassButtonGroupItem>
                  <GlassButtonGroupItem
                    aria-label="Forward 10 seconds"
                    onClick={() => {
                      const video = videoRef.current
                      if (video) video.currentTime = Math.min(video.duration || 0, video.currentTime + 10)
                    }}
                  >
                    <HugeiconsIcon icon={SkipForwardIcon} />
                  </GlassButtonGroupItem>
                  <GlassButtonGroupItem aria-label={muted ? 'Unmute' : 'Mute'} onClick={() => setMuted((m) => !m)}>
                    <HugeiconsIcon icon={muted ? VolumeMute02Icon : VolumeHighIcon} />
                  </GlassButtonGroupItem>
                </GlassButtonGroup>

                {buffering && (
                  <span className="flex items-center gap-1.5 text-[11px] font-medium text-white/60">
                    <HugeiconsIcon icon={Loading03Icon} className="size-3.5 animate-spin" />
                    Buffering
                  </span>
                )}
              </div>

              {!liveUrl && (
                <div className="mt-4">
                  <RangeSlider
                    label=""
                    value={Number.isFinite(percent) ? Math.min(100, Math.max(0, percent)) : 0}
                    onChange={seek}
                    color="#e50914"
                    showValue={false}
                  />
                  <div className="mt-1.5 flex justify-between px-1 text-[11px] font-medium text-white/55 tabular-nums">
                    <span>{clock(time)}</span>
                    <span>{clock(duration)}</span>
                  </div>
                </div>
              )}
            </>
          )}

          {blocked && (
            <div className="mt-5">
              <GlassButton
                size="lg"
                material="tinted"
                className="bg-[#e50914] text-white"
                icon={<HugeiconsIcon icon={PlayIcon} />}
                onClick={() => {
                  const video = videoRef.current
                  if (!video) return
                  wantPlay.current = true
                  setBlocked(false)
                  video.play().catch(refuse)
                }}
              >
                Tap to play
              </GlassButton>
              <p className="mt-2 text-[11.5px] text-white/55">The browser blocks sound until you press play.</p>
            </div>
          )}

          {(noStreams || exhausted || (playFailed && !blocked) || loadError) && (
            <div className="mt-5 rounded-2xl border border-white/12 bg-black/45 p-4 backdrop-blur-xl">
              <p className="text-[13px] font-semibold">
                {noStreams ? 'No stream came back for this title' : 'Playback stopped'}
              </p>
              <p className="mt-1 text-[12px] leading-relaxed text-white/60">
                {loadError
                  ? `${loadError}. The streams API is the live site's, so this is a real failure and not a mock.`
                  : noStreams
                    ? 'The streams API answered but had nothing playable. Try again in a moment.'
                    : `Tried ${queue?.length ?? 0} sources and none of them played here. The source hosts rate-limit and block some networks.`}
              </p>
              <div className="mt-3 flex items-center gap-2">
                <GlassButton
                  size="sm"
                  icon={<HugeiconsIcon icon={ArrowReloadHorizontalIcon} />}
                  onClick={retry}
                >
                  Try again
                </GlassButton>
                <GlassButton size="sm" onClick={onClose}>
                  Close
                </GlassButton>
              </div>
            </div>
          )}

          {source && (
            <p className="mt-4 text-[10.5px] text-white/35">
              {source.isHls ? 'HLS' : 'File'} · {source.label} · source {cursor + 1} of {queue?.length}
            </p>
          )}
        </div>

        <p className="mx-auto max-w-md text-center text-[10.5px] leading-relaxed text-white/30">
          Streams come from spytube.in/api/streams, the same API the live site uses. Nothing here touches the live site.
        </p>
      </div>
    </div>
  )
}
