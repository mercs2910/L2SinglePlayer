// Adapted from the Astryx dashboard template, copyright Meta Platforms, Inc. and affiliates.
import '@astryxdesign/core/reset.css'
import '@astryxdesign/core/astryx.css'
import { useEffect, useState } from 'react'
import * as stylex from '@stylexjs/stylex'
import { Theme } from '@astryxdesign/core/theme'
import { Button } from '@astryxdesign/core/Button'
import { IconButton } from '@astryxdesign/core/IconButton'

import {
  type LucideIcon,
  ArrowLeft,
  BookMarked,
  BookOpen,
  ChartNoAxesCombined,
  Compass,
  Calculator,
  Castle,
  Flame,
  Gem,
  Map,
  Maximize2,
  Minimize2,
  ScrollText,
  Settings2,
  Shield,
  Signal,
  SignalZero,
  Sparkles,
  Store,
  Swords,
  Trophy,
  Users,
  X,
} from 'lucide-react'
import { themes } from '../astryx-themes.ts'
import { type Filters } from '../data.ts'
import { Roster, type RosterView } from '../roster.tsx'
import { Statistics } from '../stats.tsx'
import { s } from '../styles.ts'
import { Today } from '../today.tsx'
import { ChroniclePage } from '../chronicle.tsx'
import { ClanPage } from '../clan.tsx'
import { SiegesPage } from '../sieges.tsx'
import { DiaryPage } from '../diary.tsx'
import { MarketPage } from '../market.tsx'
import { useWorld } from '../feed.ts'
import { prepareTool } from '../tools.ts'

const p = stylex.props
const tools = {
  map: 'index.html',
  quests: 'quests.html',
  server: 'settings.html#server',
  ai: 'ai.html',
  crystals: 'crystals.html',
  report: 'rank.html#stats',
  dps: 'aden-dps.html',
}
type Tool = keyof typeof tools
type Aden = 'today' | 'diary' | 'chronicle' | 'sieges' | 'market' | 'clan'
type Page = RosterView | 'stats' | Aden | Tool
const sections: Record<Page, [string, LucideIcon]> = {
  today: ['Сьогодні', Flame],
  diary: ['Щоденник', BookMarked],
  chronicle: ['Літопис', BookOpen],
  sieges: ['Облоги', Swords],
  market: ['Ринок', Store],
  clan: ['Клан', Shield],
  rank: ['Рейтинг', Trophy],
  bots: ['Боти', Users],
  clans: ['Клани', Shield],
  stats: ['Статистика', ChartNoAxesCombined],
  map: ['Мапа світу', Map],
  quests: ['Квести', ScrollText],
  server: ['Налаштування', Settings2],
  ai: ['ШІ й супутники', Sparkles],
  crystals: ['Кристалізація', Gem],
  dps: ['Калькулятор', Calculator],
  report: ['Повний звіт', ChartNoAxesCombined],
}
const groups: [string, Page[]][] = [
  ['Герой', ['today', 'diary']],
  ['Світ', ['chronicle', 'sieges', 'rank', 'bots', 'clans', 'stats', 'map']],
  ['Інструменти', ['market', 'dps', 'quests', 'crystals']],
  ['Сервер', ['server', 'ai']],
]
const nativeBridge = () =>
  typeof window === 'undefined'
    ? undefined
    : (window as Window & { webkit?: { messageHandlers?: { aden?: { postMessage: (s: string) => void } } } })
        .webkit?.messageHandlers?.aden
const isAden = (page: Page): page is Aden =>
  page in ({ today: 1, diary: 1, chronicle: 1, sieges: 1, market: 1, clan: 1 } satisfies Record<Aden, 1>)
const isRoster = (page: Page): page is RosterView => page === 'rank' || page === 'bots' || page === 'clans'
function confirmLeave() {
  return (
    ![...document.querySelectorAll('iframe')].some((frame) =>
      frame.contentDocument?.querySelector('#dirty.warn'),
    ) || window.confirm('Є незбережені зміни в переліку кристалізації. Вийти без збереження?')
  )
}
function WindowButtons() {
  const bridge = nativeBridge()
  const [full, set] = useState(false)
  useEffect(() => {
    const resized = () => set(document.documentElement.dataset.maximized === 'true')
    resized()
    window.addEventListener('aden-resize', resized)
    return () => window.removeEventListener('aden-resize', resized)
  }, [])
  if (!bridge) return null
  return (
    <aside {...p(s.close)}>
      <IconButton
        variant="ghost"
        label={full ? 'Відновити розмір' : 'Розгорнути'}
        tooltip={full ? 'Відновити розмір' : 'Розгорнути'}
        icon={full ? <Minimize2 size={16} /> : <Maximize2 size={16} />}
        onClick={() => bridge.postMessage('maximize')}
      />
      <IconButton
        variant="ghost"
        label="Закрити панель"
        tooltip="До гри · Alt+B або Esc"
        icon={<X size={18} />}
        onClick={() => {
          if (confirmLeave()) bridge.postMessage('close')
        }}
      />
    </aside>
  )
}
function calculatorUrl() {
  const id = new URLSearchParams(window.location.search).get('player')
  if (id && /^[1-9]\d{0,9}$/.test(id)) return tools.dps + '?player=' + id
  // The browser can use the only local player. A demo has no character.
  return !nativeBridge() && id === null ? tools.dps + '?local=1' : tools.dps
}
function Contents() {
  const [bridge, connect] = useState<ReturnType<typeof nativeBridge>>()
  useEffect(() => connect(nativeBridge()), [])
  const [page, set] = useState<Page>('today')
  const [clan, openClan] = useState('')
  const [who, locate] = useState('')
  const [roster, selectRoster] = useState<{ view: RosterView; initial: Partial<Filters>; id: number }>({
    view: 'rank',
    initial: {},
    id: 0,
  })
  const [calculator, visit] = useState(false)
  const [source, link] = useState('')
  const { rank, live, problem, loading, reload } = useWorld(isRoster(page))
  function go(next: Page, initial: Partial<Filters> = {}, url = '') {
    if (!confirmLeave()) return
    locate('')
    if (isRoster(next)) selectRoster((prev) => ({ view: next, initial, id: prev.id + 1 }))
    if (next === 'dps') visit(true)
    link(url)
    set(next)
  }
  function showClan(name: string) {
    openClan(name)
    go('clan')
  }
  const showHero = (name: string) => go('rank', { query: name })
  const showPlace = (x: number, y: number, z: number) => go('map', {}, tools.map + '?goto=' + [x, y, z].join(','))
  function exitBoard() {
    if (confirmLeave()) bridge?.postMessage('board')
  }
  function showMap(name: string) {
    locate(name)
    link(tools.map + '?who=' + encodeURIComponent(name))
    set('map')
  }
  function styleTool(frame: HTMLIFrameElement) {
    const doc = frame.contentDocument
    if (!doc || doc.URL === 'about:blank') return
    prepareTool(doc)
    // Keep the active section in sync with links from the original tools.
    doc.addEventListener('click', (e) => {
      const a = (e.target as Element)?.closest?.('a[href]') as HTMLAnchorElement | null
      if (!a || e.defaultPrevented) return
      const url = new URL(a.href)
      if (url.origin !== location.origin) return
      const entry = Object.entries(tools).find(([, path]) => '/' + path.split('#')[0] === url.pathname)
      if (!entry || (url.pathname === doc.location.pathname && !url.search)) return
      e.preventDefault()
      go(entry[0] as Tool, {}, url.pathname + url.search + url.hash)
    })
  }
  function item(id: Page) {
    const [name, Icon] = sections[id]
    const current = page === id || (page === 'report' && id === 'stats') || (page === 'clan' && id === 'clans')
    return (
      <button
        key={id}
        aria-label={name}
        title={id === 'dps' ? 'Калькулятор білдів' : name}
        aria-current={current ? 'page' : undefined}
        onClick={() => go(id)}
        {...p(s.nav, current && s.selected)}
      >
        <Icon aria-hidden size={18} strokeWidth={1.7} />
        <b {...p(s.wide, s.textLabel)}>{name}</b>
      </button>
    )
  }
  const ready = rank && !problem
  return (
    <section {...p(s.root)}>
      <aside {...p(s.side)}>
        <header {...p(s.logo)}>
          <Castle size={34} strokeWidth={1.35} aria-hidden />
          <section {...p(s.wide)}>
            <small {...p(s.logoSub)}>ECHOES OF</small>
            <strong {...p(s.logoText)}>ADEN</strong>
          </section>
        </header>
        {groups.map(([name, ids]) => (
          <nav key={name} aria-label={name} {...p(s.group)}>
            <small {...p(s.groupText)}>{name}</small>
            {ids.map(item)}
          </nav>
        ))}
        <footer {...p(s.bottom)}>
          {bridge && (
            <button
              {...p(s.nav)}
              aria-label="Ігрова дошка"
              title="Відкрити попереднє меню Alt+B"
              onClick={exitBoard}
            >
              <BookOpen size={18} />
              <b {...p(s.wide, s.textLabel)}>Ігрова дошка</b>
            </button>
          )}
          <section
            {...p(s.status, s.line)}
            title={ready ? 'Рейтинг завантажено' : problem ? 'Сервер не відповів' : 'Завантажуємо рейтинг'}
          >
            {ready ? (
              <Signal size={16} {...p(s.mint)} />
            ) : problem ? (
              <SignalZero size={16} {...p(s.danger)} />
            ) : (
              <Compass size={16} />
            )}
            <small {...p(s.wide, s.tiny)}>{ready ? 'Аден' : problem ? 'Немає зв’язку' : 'Завантаження…'}</small>
            {bridge && <kbd {...p(s.wide, s.key)}>Alt+B</kbd>}
          </section>
        </footer>
      </aside>
      <main {...p(s.main)}>
        {bridge && <WindowButtons />}
        {!isRoster(page) && (
          <header {...p(s.tooltop)}>
            {who && (
              <Button
                label="Назад"
                icon={<ArrowLeft size={16} />}
                size="sm"
                onClick={() => {
                  set(roster.view)
                  locate('')
                }}
              />
            )}
            <h1 {...p(s.tooltitle)}>{page === 'dps' ? 'Калькулятор білдів' : page === 'clan' ? clan : sections[page][0]}</h1>
            {page === 'stats' && <Button size="sm" label="Повний звіт" onClick={() => go('report')} />}
            {page === 'report' && <Button size="sm" label="Огляд" onClick={() => go('stats')} />}
          </header>
        )}
        {(page === 'stats' || isRoster(page)) && !rank && (
          <section role="status" {...p(s.center)}>
            <Compass size={32} {...p(s.gold)} />
            {problem
              ? 'Не вдалося отримати рейтинг. Перевірте з’єднання із сервером.'
              : 'Завантажуємо рейтинг…'}
            {problem && <Button label="Повторити" onClick={reload} isDisabled={loading} />}
          </section>
        )}
        {rank && problem && (isRoster(page) || page === 'stats') && (
          <section role="alert" {...p(s.status, s.danger)}>
            Сервер не відповідає. Показано останні дані.
            <Button label="Повторити" size="sm" onClick={reload} />
          </section>
        )}
        {rank && (
          <section {...p(s.main, s.fill, !isRoster(page) && s.hidden)}>
            <Roster
              key={roster.id}
              rank={rank}
              live={live}
              view={roster.view}
              start={roster.initial}
              map={showMap}
              go={go}
              clan={showClan}
              reload={reload}
              loading={loading}
            />
          </section>
        )}
        {page === 'stats' && rank && (
          <section {...p(s.main, s.fill)}>
            <Statistics rank={rank} onFilter={(filter) => go('rank', filter)} />
          </section>
        )}
        {page === 'today' && <Today go={go} map={showPlace} />}
        {page === 'diary' && <DiaryPage />}
        {page === 'chronicle' && <ChroniclePage hero={showHero} />}
        {page === 'sieges' && <SiegesPage clan={showClan} />}
        {page === 'market' && <MarketPage board={bridge ? exitBoard : undefined} />}
        {page === 'clan' && (
          <ClanPage
            key={clan}
            name={clan}
            back={() => (roster.view === 'clans' ? set('clans') : go('clans'))}
            hero={showHero}
            members={() => go('rank', { clan })}
          />
        )}
        {page !== 'stats' && !isRoster(page) && !isAden(page) && page !== 'dps' && (
          <iframe
            key={page}
            title={sections[page][0]}
            {...p(s.frame)}
            src={source || tools[page]}
            onLoad={(e) => styleTool(e.currentTarget)}
          />
        )}
        {calculator && (
          <iframe
            {...p(s.frame, page !== 'dps' && s.hidden)}
            src={calculatorUrl()}
            title="Калькулятор білдів"
            allow="clipboard-write"
          />
        )}
      </main>
    </section>
  )
}
export default function Dashboard() {
  return (
    <Theme theme={themes.gothic} mode="dark">
      <Contents />
    </Theme>
  )
}
