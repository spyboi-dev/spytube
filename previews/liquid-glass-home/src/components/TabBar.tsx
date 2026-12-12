import { HugeiconsIcon } from '@hugeicons/react'
import {
  Bookmark02Icon,
  Film01Icon,
  Home01Icon,
  LiveStreaming01Icon,
  Tv01Icon,
} from '@hugeicons/core-free-icons'

import { GlassCard } from '@/components/liquid-glass'

export type View = 'home' | 'movies' | 'series' | 'live' | 'saved'

export const NAV = [
  { value: 'home' as View, label: 'Home', icon: Home01Icon },
  { value: 'movies' as View, label: 'Movies', icon: Film01Icon },
  { value: 'series' as View, label: 'Series', icon: Tv01Icon },
  { value: 'live' as View, label: 'Live', icon: LiveStreaming01Icon },
  { value: 'saved' as View, label: 'Saved', icon: Bookmark02Icon },
]

export default function TabBar({ value, onChange }: { value: View; onChange: (view: View) => void }) {
  return (
    <nav aria-label="Main" className="fixed inset-x-0 bottom-0 z-40 px-3 pb-3">
      <GlassCard className="mx-auto flex w-full max-w-md items-center gap-0.5 rounded-full p-1.5" blur={2}>
        {NAV.map((item) => {
          const active = item.value === value
          return (
            <button
              key={item.value}
              type="button"
              aria-current={active ? 'page' : undefined}
              onClick={() => onChange(item.value)}
              className={`flex min-w-0 flex-1 flex-col items-center gap-1 rounded-full py-1.5 text-[9.5px] leading-none font-semibold tracking-[0.02em] transition-colors ${
                active ? 'bg-white/15 text-white' : 'text-white/55 hover:text-white/80'
              }`}
            >
              <HugeiconsIcon icon={item.icon} className="size-[18px]" />
              <span className="truncate">{item.label}</span>
            </button>
          )
        })}
      </GlassCard>
    </nav>
  )
}
