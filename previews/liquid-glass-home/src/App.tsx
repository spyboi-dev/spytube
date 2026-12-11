import { useMemo, useState } from 'react'
import { HugeiconsIcon } from '@hugeicons/react'
import {
  ArrowLeft01Icon,
  CheckmarkCircle02Icon,
  Menu01Icon,
  PauseIcon,
  PlayIcon,
  PlusSignIcon,
  Search01Icon,
  SkipBackIcon,
  SkipForwardIcon,
  StarIcon,
} from '@hugeicons/core-free-icons'

import {
  GlassButton,
  GlassButtonGroup,
  GlassButtonGroupItem,
  GlassCard,
  GlassTabs,
} from '@/components/liquid-glass'
import { sweepFrom, sweepPage } from '@/components/liquid-glass/glass-sweep'
import {
  GlassDialog,
  GlassDialogClose,
  GlassDialogContent,
  GlassDialogDescription,
  GlassDialogFooter,
  GlassDialogTitle,
} from '@/components/liquid-glass/glass-dialog'
import {
  GlassMenu,
  GlassMenuCheckboxItem,
  GlassMenuContent,
  GlassMenuGroup,
  GlassMenuItem,
  GlassMenuLabel,
  GlassMenuRadioGroup,
  GlassMenuRadioItem,
  GlassMenuSeparator,
  GlassMenuTrigger,
} from '@/components/liquid-glass/glass-menu'
import { GlassToaster, toast } from '@/components/liquid-glass/glass-toast'
import { RangeSlider } from '@/components/liquid-glass/controls/RangeSlider'

import catalog from '@/data/catalog.json'

type Media = 'movie' | 'tv'

type Item = {
  id: number
  media: Media
  title: string
  year: string
  rating: number | null
  overview: string
  poster: string
  backdrop: string | null
}

type ContinueItem = Item & { progress: number }

const data = catalog as unknown as {
  hero: Item[]
  continue: ContinueItem[]
  trending: Item[]
  trendingTv: Item[]
  topMovies: Item[]
  topShows: Item[]
  topRated: Item[]
  anime: Item[]
}

// The wave's four colours, from the back of it to its front: deep, vivid, light, pale.
const RED = ['#7a0008', '#e50914', '#ff5f68', '#ffc4c8']

const TABS = [
  { value: 'all', label: 'All' },
  { value: 'movies', label: 'Movies' },
  { value: 'series', label: 'Series' },
  { value: 'anime', label: 'Anime' },
]

const kind = (item: Item) => (item.media === 'tv' ? 'Series' : 'Movie')

function Logo() {
  return (
    <span className="flex items-center gap-2.5">
      <span className="text-[19px] font-extrabold tracking-[-0.03em] drop-shadow-[0_1px_10px_rgba(0,0,0,0.6)]">
        SPY<span className="text-[#e50914]">Tube</span>
      </span>
      <span className="rounded-full border border-white/25 px-2 py-[3px] text-[9.5px] font-semibold tracking-[0.14em] text-white/70 uppercase">
        preview
      </span>
    </span>
  )
}

function AccountMenu({ savedCount }: { savedCount: number }) {
  const [quality, setQuality] = useState('auto')
  const [autoplay, setAutoplay] = useState(true)

  return (
    <GlassMenu>
      <GlassMenuTrigger aria-label="Menu" className="w-12 px-0">
        <HugeiconsIcon icon={Menu01Icon} />
      </GlassMenuTrigger>
      <GlassMenuContent align="end" className="min-w-60">
        <GlassMenuGroup>
          <GlassMenuLabel>Deepak</GlassMenuLabel>
          <GlassMenuItem
            onSelect={() => toast('Watchlist', { description: `${savedCount} ${savedCount === 1 ? 'title' : 'titles'} saved` })}
          >
            Watchlist
          </GlassMenuItem>
          <GlassMenuItem onSelect={() => toast.info('Downloads are not connected in this preview')}>
            Downloads
          </GlassMenuItem>
        </GlassMenuGroup>
        <GlassMenuSeparator />
        <GlassMenuGroup>
          <GlassMenuLabel>Quality</GlassMenuLabel>
          <GlassMenuRadioGroup value={quality} onValueChange={setQuality}>
            <GlassMenuRadioItem value="auto">Auto</GlassMenuRadioItem>
            <GlassMenuRadioItem value="1080">1080p</GlassMenuRadioItem>
            <GlassMenuRadioItem value="720">720p</GlassMenuRadioItem>
          </GlassMenuRadioGroup>
        </GlassMenuGroup>
        <GlassMenuSeparator />
        <GlassMenuCheckboxItem value="autoplay" checked={autoplay} onCheckedChange={setAutoplay}>
          Autoplay next episode
        </GlassMenuCheckboxItem>
        <GlassMenuSeparator />
        <GlassMenuItem onSelect={() => toast.info('Sign in is not connected in this preview')}>Sign out</GlassMenuItem>
      </GlassMenuContent>
    </GlassMenu>
  )
}

function PosterCard({ item, onOpen, index }: { item: Item; onOpen: (item: Item) => void; index?: number }) {
  return (
    <button
      type="button"
      onClick={() => onOpen(item)}
      className="group w-[118px] shrink-0 snap-start text-left sm:w-[136px] lg:w-[152px]"
    >
      <span className="flex items-end gap-1.5">
        <span className="relative block flex-1 overflow-hidden rounded-xl bg-white/5 ring-1 ring-white/10">
          <img
            src={item.poster}
            alt=""
            loading="lazy"
            className="aspect-[2/3] w-full object-cover transition-transform duration-300 group-hover:scale-[1.03]"
          />
          {index !== undefined && (
            <span className="absolute top-1.5 left-1.5 rounded-md bg-black/65 px-1.5 py-0.5 text-[11px] font-bold text-white/90 tabular-nums backdrop-blur-sm">
              {index + 1}
            </span>
          )}
          {item.rating !== null && (
            <span className="absolute top-1.5 right-1.5 flex items-center gap-0.5 rounded-full bg-black/60 px-1.5 py-0.5 text-[10px] font-semibold text-[#f5c451] backdrop-blur-sm">
              <HugeiconsIcon icon={StarIcon} className="size-2.5" />
              {item.rating}
            </span>
          )}
        </span>
      </span>
      <span className="mt-2 block truncate text-[12.5px] font-medium text-white/90">{item.title}</span>
      <span className="block text-[11px] text-white/45">
        {item.year} · {kind(item)}
      </span>
    </button>
  )
}

function Row({
  title,
  items,
  numbered,
  onOpen,
}: {
  title: string
  items: Item[]
  numbered?: boolean
  onOpen: (item: Item) => void
}) {
  return (
    <section className="mt-8">
      <div className="flex items-end justify-between px-4 sm:px-6 lg:px-10">
        <h2 className="text-[17px] font-semibold tracking-[-0.01em]">{title}</h2>
        <button type="button" className="text-[11.5px] font-medium text-white/50 hover:text-white/80">
          See all
        </button>
      </div>
      <div className="no-scrollbar mt-3 flex snap-x scroll-pl-4 gap-3 overflow-x-auto px-4 pb-1 sm:scroll-pl-6 sm:px-6 lg:scroll-pl-10 lg:px-10">
        {items.map((item, i) => (
          <PosterCard key={item.id} item={item} index={numbered ? i : undefined} onOpen={onOpen} />
        ))}
      </div>
    </section>
  )
}

function ContinueRow({
  items,
  progress,
  onProgress,
  onOpen,
}: {
  items: ContinueItem[]
  progress: Record<number, number>
  onProgress: (id: number, value: number) => void
  onOpen: (item: Item) => void
}) {
  if (!items.length) return null
  return (
    <section className="relative mt-6 overflow-hidden py-6">
      <div aria-hidden className="absolute inset-0 -z-10">
        {items[0].backdrop && <img src={items[0].backdrop} alt="" className="h-full w-full object-cover" />}
        <div className="absolute inset-0 bg-[#050510]/80" />
        <div className="absolute inset-0 bg-gradient-to-r from-[#050510] via-[#050510]/40 to-[#050510]" />
      </div>
      <div className="px-4 sm:px-6 lg:px-10">
        <h2 className="text-[17px] font-semibold tracking-[-0.01em]">Continue watching</h2>
        <div className="no-scrollbar mt-3 flex snap-x scroll-pl-4 gap-3 overflow-x-auto pb-1 sm:scroll-pl-6 lg:scroll-pl-10">
          {items.map((item) => (
            <GlassCard key={item.id} className="w-[292px] shrink-0 snap-start p-3">
              <div className="flex gap-3">
                <button type="button" onClick={() => onOpen(item)} className="shrink-0">
                  <img src={item.poster} alt="" className="h-[86px] w-[58px] rounded-lg object-cover" />
                </button>
                <div className="min-w-0 flex-1">
                  <p className="truncate text-[13px] font-semibold">{item.title}</p>
                  <p className="mt-0.5 text-[11px] text-white/55">
                    {item.year} · {kind(item)}
                  </p>
                  <div className="mt-2">
                    <RangeSlider
                      label=""
                      value={progress[item.id] ?? 0}
                      onChange={(value) => onProgress(item.id, value)}
                      color="#e50914"
                      size="sm"
                      showValue={false}
                    />
                  </div>
                  <p className="mt-1 text-[10.5px] font-medium text-white/45 tabular-nums">
                    {Math.round(((progress[item.id] ?? 0) / 100) * 118)} min left
                  </p>
                </div>
              </div>
            </GlassCard>
          ))}
        </div>
      </div>
    </section>
  )
}

function PlayerScreen({ item, onClose }: { item: Item; onClose: () => void }) {
  const [playing, setPlaying] = useState(true)
  const [pos, setPos] = useState(26)
  const total = 126
  const clock = (seconds: number) => `${Math.floor(seconds / 60)}:${String(Math.round(seconds % 60)).padStart(2, '0')}`

  return (
    <div className="relative isolate min-h-dvh overflow-hidden">
      <div aria-hidden className="absolute inset-0 -z-10">
        {item.backdrop && <img src={item.backdrop} alt="" className="h-full w-full scale-105 object-cover blur-[1px]" />}
        <div className="absolute inset-0 bg-[#050510]/60" />
        <div className="absolute inset-0 bg-gradient-to-t from-[#050510] via-transparent to-[#050510]/80" />
      </div>

      <div className="flex min-h-dvh flex-col justify-between px-4 py-4 sm:px-6 lg:px-10">
        <div>
          <GlassButton aria-label="Back to home" className="w-12 px-0" icon={<HugeiconsIcon icon={ArrowLeft01Icon} />} onClick={onClose} />
        </div>

        <div className="mx-auto flex w-full max-w-xl flex-col items-center gap-5 text-center">
          <div>
            <p className="text-[10.5px] font-semibold tracking-[0.18em] text-white/50 uppercase">Now playing</p>
            <h1 className="mt-2 text-[26px] font-extrabold tracking-[-0.02em] sm:text-4xl">{item.title}</h1>
            <p className="mt-1 text-[12px] text-white/55">
              {item.year} · {kind(item)}
              {item.rating !== null ? ` · ${item.rating}` : ''}
            </p>
          </div>

          <GlassButtonGroup aria-label="Transport" size="lg">
            <GlassButtonGroupItem aria-label="Back 10 seconds" onClick={() => setPos((p) => Math.max(0, p - 8))}>
              <HugeiconsIcon icon={SkipBackIcon} />
            </GlassButtonGroupItem>
            <GlassButtonGroupItem aria-label={playing ? 'Pause' : 'Play'} onClick={() => setPlaying((p) => !p)}>
              <HugeiconsIcon icon={playing ? PauseIcon : PlayIcon} />
            </GlassButtonGroupItem>
            <GlassButtonGroupItem aria-label="Forward 10 seconds" onClick={() => setPos((p) => Math.min(100, p + 8))}>
              <HugeiconsIcon icon={SkipForwardIcon} />
            </GlassButtonGroupItem>
          </GlassButtonGroup>

          <div className="mx-auto w-full max-w-md">
            <RangeSlider label="" value={pos} onChange={setPos} color="#e50914" showValue={false} />
            <div className="mt-2 flex justify-between px-1 text-[11px] font-medium text-white/55 tabular-nums">
              <span>{clock((total * pos) / 100)}</span>
              <span>{clock(total)}</span>
            </div>
          </div>
        </div>

        <p className="mx-auto max-w-sm text-center text-[11px] leading-relaxed text-white/40">
          Preview build. Playback, search and account are not connected.
        </p>
      </div>
    </div>
  )
}

export default function App() {
  const [tab, setTab] = useState('all')
  const [heroIndex, setHeroIndex] = useState(0)
  const [selected, setSelected] = useState<Item | null>(null)
  const [nowPlaying, setNowPlaying] = useState<Item | null>(null)
  const [saved, setSaved] = useState<number[]>([])
  const [progress, setProgress] = useState<Record<number, number>>(() =>
    Object.fromEntries(data.continue.map((item) => [item.id, Math.round(item.progress * 100)])),
  )

  const hero = data.hero[heroIndex] ?? data.hero[0]

  const startPlay = (item: Item) => {
    setSelected(null)
    setNowPlaying(item)
  }

  // The one step that changes the whole screen turns the page behind a wave of colour.
  // Where the sweep cannot play (reduced motion, no WebGL2, no view transitions) the page just turns.
  const openPlayer = (control: Element, item: Item) => {
    const work = new Promise((done) => setTimeout(done, 500))
    const change = () => startPlay(item)
    if (!sweepPage({ ...sweepFrom(control), from: 'center', colors: RED, work, change })) work.then(change)
  }

  const toggleSaved = (item: Item) => {
    const isSaved = saved.includes(item.id)
    setSaved((prev) => (isSaved ? prev.filter((id) => id !== item.id) : [...prev, item.id]))
    if (isSaved) {
      toast('Removed from watchlist', { description: item.title })
    } else {
      toast.success('Saved to watchlist', {
        description: item.title,
        action: { label: 'Undo', onAction: () => setSaved((prev) => prev.filter((id) => id !== item.id)) },
      })
    }
  }

  const continueItems = useMemo(() => {
    if (tab === 'movies') return data.continue.filter((item) => item.media === 'movie')
    if (tab === 'series') return data.continue.filter((item) => item.media === 'tv')
    return data.continue
  }, [tab])

  const sections = useMemo(() => {
    switch (tab) {
      case 'movies':
        return [
          { title: 'Trending movies', items: data.trending },
          { title: 'Top 10 movies this week', items: data.topMovies, numbered: true },
          { title: 'Top rated movies', items: data.topRated },
        ]
      case 'series':
        return [
          { title: 'Trending series', items: data.trendingTv },
          { title: 'Top 10 series this week', items: data.topShows, numbered: true },
        ]
      case 'anime':
        return [
          { title: 'Anime', items: data.anime },
          { title: 'Trending series', items: data.trendingTv },
        ]
      default:
        return [
          { title: 'Trending now', items: data.trending },
          { title: 'Top 10 movies this week', items: data.topMovies, numbered: true },
          { title: 'Top 10 series this week', items: data.topShows, numbered: true },
          { title: 'Top rated', items: data.topRated },
        ]
    }
  }, [tab])

  if (nowPlaying) {
    return (
      <>
        <PlayerScreen
          item={nowPlaying}
          onClose={() => {
            setNowPlaying(null)
            setHeroIndex(heroIndex)
          }}
        />
        <GlassToaster side="bottom" align="center" title="Updates" />
      </>
    )
  }

  return (
    <div className="relative min-h-dvh bg-[#050510]">
      <header className="absolute inset-x-0 top-0 z-30 flex items-center justify-between gap-3 px-4 pt-4 sm:px-6 lg:px-10">
        <Logo />
        <div className="flex items-center gap-2">
          <GlassButton
            aria-label="Search"
            className="w-12 px-0"
            icon={<HugeiconsIcon icon={Search01Icon} />}
            onClick={() => toast.info('Search is not connected in this preview')}
          />
          <AccountMenu savedCount={saved.length} />
        </div>
      </header>

      <section className="relative isolate flex h-[76svh] max-h-[720px] min-h-[520px] w-full items-end overflow-hidden">
        <div aria-hidden className="absolute inset-0 -z-10">
          {hero.backdrop && (
            <img key={hero.id} src={hero.backdrop} alt="" className="hero-drift h-full w-full object-cover object-top" />
          )}
          <div
            className="absolute inset-0"
            style={{
              background:
                'linear-gradient(to top, #050510 0%, #050510 16%, rgba(5,5,16,0.78) 44%, rgba(5,5,16,0.15) 72%, rgba(5,5,16,0) 88%)',
            }}
          />
          <div
            className="absolute inset-0"
            style={{ background: 'linear-gradient(to right, rgba(5,5,16,0.9) 0%, rgba(5,5,16,0.35) 42%, rgba(5,5,16,0) 70%)' }}
          />
        </div>

        <div className="relative w-full px-4 pb-7 sm:px-6 lg:px-10">
          <div className="flex flex-wrap items-center gap-2 text-[11px] font-semibold">
            {hero.rating !== null && (
              <span className="flex items-center gap-1 rounded-full bg-black/50 px-2 py-1 text-[#f5c451]">
                <HugeiconsIcon icon={StarIcon} className="size-3" />
                {hero.rating}
              </span>
            )}
            <span className="rounded-full bg-black/45 px-2 py-1 text-white/85">{hero.year}</span>
            <span className="rounded-full bg-black/45 px-2 py-1 text-white/85">{kind(hero)}</span>
          </div>

          <h1 className="mt-3 max-w-2xl text-[34px] leading-[1.02] font-extrabold tracking-[-0.03em] drop-shadow-[0_2px_20px_rgba(0,0,0,0.55)] sm:text-5xl lg:text-6xl">
            {hero.title}
          </h1>
          <p className="mt-3 line-clamp-3 max-w-xl text-[13px] leading-relaxed text-white/75 sm:text-sm">
            {hero.overview}
          </p>

          <div className="mt-5 flex items-center gap-2">
            <GlassButton
              size="lg"
              material="tinted"
              className="bg-[#e50914] text-white"
              icon={<HugeiconsIcon icon={PlayIcon} />}
              onClick={(event) => openPlayer(event.currentTarget, hero)}
            >
              Play
            </GlassButton>
            <GlassButton
              size="lg"
              icon={<HugeiconsIcon icon={saved.includes(hero.id) ? CheckmarkCircle02Icon : PlusSignIcon} />}
              onClick={() => toggleSaved(hero)}
            >
              {saved.includes(hero.id) ? 'In watchlist' : 'Watchlist'}
            </GlassButton>
          </div>

          <div className="mt-6 flex items-center gap-1.5">
            {data.hero.map((item, index) => (
              <button
                key={item.id}
                type="button"
                onClick={() => setHeroIndex(index)}
                aria-label={`Show ${item.title}`}
                aria-current={index === heroIndex}
                className={
                  index === heroIndex
                    ? 'h-1 w-6 rounded-full bg-[#e50914]'
                    : 'h-1 w-2.5 rounded-full bg-white/35 hover:bg-white/60'
                }
              />
            ))}
          </div>
        </div>
      </section>

      <main className="relative z-10 pb-4">
        <div className="px-4 pt-1 sm:px-6 lg:px-10">
          <GlassTabs aria-label="Browse" value={tab} onValueChange={setTab} options={TABS} />
        </div>

        <ContinueRow
          items={continueItems}
          progress={progress}
          onProgress={(id, value) => setProgress((prev) => ({ ...prev, [id]: value }))}
          onOpen={setSelected}
        />

        {sections.map((section) => (
          <Row key={section.title} title={section.title} items={section.items} numbered={section.numbered} onOpen={setSelected} />
        ))}
      </main>

      <footer className="mt-10 border-t border-white/5 px-4 py-6 text-[11px] leading-relaxed text-white/35 sm:px-6 lg:px-10">
        Preview of the SPYTube home screen built with Liquid Glass UI (bilalgursen/liquid-glass, MIT). Not the live site.
        Titles and posters from TMDB.
      </footer>

      <GlassDialog
        open={Boolean(selected)}
        onOpenChange={(open) => {
          if (!open) setSelected(null)
        }}
      >
        <GlassDialogContent>
          {selected && (
            <>
              <GlassDialogTitle>{selected.title}</GlassDialogTitle>
              <GlassDialogDescription>
                {selected.year} · {kind(selected)}
                {selected.rating !== null ? ` · ${selected.rating} rating` : ''}
              </GlassDialogDescription>
              <div className="flex min-h-0 gap-4 overflow-y-auto">
                <img src={selected.poster} alt="" className="h-[132px] w-[88px] shrink-0 rounded-xl object-cover" />
                <p className="text-[13px] leading-relaxed text-white/75">
                  {selected.overview || 'No overview yet.'}
                </p>
              </div>
              <GlassDialogFooter>
                <GlassDialogClose>Close</GlassDialogClose>
                <GlassDialogClose variant="solid" onClick={() => startPlay(selected)}>
                  Play
                </GlassDialogClose>
              </GlassDialogFooter>
            </>
          )}
        </GlassDialogContent>
      </GlassDialog>

      <GlassToaster side="bottom" align="center" title="Updates" />
    </div>
  )
}
