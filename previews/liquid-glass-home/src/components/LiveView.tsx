import { useEffect, useMemo, useState } from 'react'
import { HugeiconsIcon } from '@hugeicons/react'
import { Loading03Icon } from '@hugeicons/core-free-icons'

import { GlassCard } from '@/components/liquid-glass'
import { fetchChannels, type Channel } from '@/lib/playback'

const LIMIT = 90

export default function LiveView({ onPlay }: { onPlay: (channel: Channel) => void }) {
  const [channels, setChannels] = useState<Channel[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [group, setGroup] = useState('All')

  useEffect(() => {
    const controller = new AbortController()
    fetchChannels(controller.signal)
      .then(setChannels)
      .catch((err: unknown) => {
        if (controller.signal.aborted) return
        setError(err instanceof Error ? err.message : 'Playlist failed to load')
      })
    return () => controller.abort()
  }, [])

  const groups = useMemo(() => {
    if (!channels) return ['All']
    const seen = new Map<string, number>()
    for (const channel of channels) seen.set(channel.group, (seen.get(channel.group) ?? 0) + 1)
    return ['All', ...[...seen.entries()].sort((a, b) => b[1] - a[1]).map(([name]) => name)]
  }, [channels])

  const list = useMemo(() => {
    if (!channels) return []
    return group === 'All' ? channels : channels.filter((channel) => channel.group === group)
  }, [channels, group])

  return (
    <section className="px-4 pt-20 sm:px-6 lg:px-10">
      <div className="flex items-baseline justify-between gap-3">
        <h1 className="text-[22px] font-extrabold tracking-[-0.02em]">Live TV</h1>
        <p className="text-[11px] text-white/45">
          {channels ? `${channels.length} Indian channels · iptv-org` : 'Loading playlist'}
        </p>
      </div>

      {channels && (
        <div className="no-scrollbar mt-4 -mx-4 flex gap-2 overflow-x-auto px-4 pb-1 sm:mx-0 sm:px-0">
          {groups.map((name) => (
            <button
              key={name}
              type="button"
              onClick={() => setGroup(name)}
              className={`shrink-0 rounded-full px-3 py-1.5 text-[11.5px] font-semibold transition-colors ${
                name === group ? 'bg-white text-black' : 'bg-white/10 text-white/70 hover:bg-white/15'
              }`}
            >
              {name}
            </button>
          ))}
        </div>
      )}

      {!channels && !error && (
        <p className="mt-6 flex items-center gap-2 text-[12.5px] text-white/60">
          <HugeiconsIcon icon={Loading03Icon} className="size-4 animate-spin" />
          Loading channels
        </p>
      )}

      {error && (
        <GlassCard className="mt-6 p-4">
          <p className="text-[13px] font-semibold">The channel list did not load</p>
          <p className="mt-1 text-[12px] text-white/60">{error}</p>
        </GlassCard>
      )}

      {channels && (
        <>
          <div className="mt-4 grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-5">
            {list.slice(0, LIMIT).map((channel) => (
              <button key={`${channel.name}-${channel.url}`} type="button" onClick={() => onPlay(channel)} className="text-left">
                <GlassCard className="flex h-[104px] flex-col items-center justify-center gap-2 rounded-2xl p-2.5">
                  {channel.logo ? (
                    <img
                      src={channel.logo}
                      alt=""
                      loading="lazy"
                      className="h-9 w-auto max-w-[80%] object-contain"
                      onError={(event) => {
                        event.currentTarget.style.visibility = 'hidden'
                      }}
                    />
                  ) : (
                    <span className="text-[11px] font-bold text-white/40">{channel.name.slice(0, 2)}</span>
                  )}
                  <span className="line-clamp-2 text-center text-[11px] leading-tight font-semibold text-white/85">
                    {channel.name}
                  </span>
                </GlassCard>
              </button>
            ))}
          </div>
          {list.length > LIMIT && (
            <p className="mt-4 text-[11px] text-white/40">
              Showing the first {LIMIT} of {list.length} in this group.
            </p>
          )}
        </>
      )}
    </section>
  )
}
