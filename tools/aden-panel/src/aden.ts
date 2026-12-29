// The contract with AiAdenApi.java, AiAdenDiary.java and AiAdenMarket.java. Times are milliseconds since the epoch.
export type Find = {
  id: number
  name: string
  icon: string
  enchant: number
  /** Reference price of one piece. */
  value: number
  who: string
  time: number
}
export type DiaryDay = {
  day: string
  levelFrom: number
  level: number
  /** The balance (bag and warehouse) at the end of the day. */
  adena: number
  adenaFrom: number
  minutes: number
  kills: number
  deaths: number
  bosses: { name: string; level: number; time: number }[]
  loot: Find[]
}
export type Diary = { name: string; days: DiaryDay[]; error?: string }
export type Mate = {
  name: string
  title: string
  job: string
  level: number
  hp: number
  mp: number
  state: string
  low: string[]
}
export type Spot = {
  name: string
  min: number
  max: number
  x: number
  y: number
  z: number
  distance: number
}
export type Today = {
  error?: string
  hero: null | {
    id: number
    name: string
    level: number
    exp: number
    cls: string
    hp: number
    mp: number
    adena: number
    clan: string
    place: string
  }
  crew: Mate[]
  goal: null | { title: string; percent: number }
  day: DiaryDay | null
  siege: null | { castle: string; start: number; on: boolean }
  places: Spot[]
  bosses: Spot[]
  events: Happening[]
  chapter: null | { n: number; title: string; time: number }
}
export type Happening = { time: number; who: string; text: string; weight: number }
export type Chapter = {
  n: number
  time: number
  title: string
  text: string
  heroes: string[]
  uk: null | { title: string; text: string }
}
export type Chronicle = {
  saga: string
  prologue: string
  chronicler: string
  /** Newest first. */
  chapters: Chapter[]
  threads: { id: string; title: string; text: string }[]
  /** What waits for the next chapter, newest first. */
  events: Happening[]
  /** `time` of the chapters being translated now. */
  translating: number[]
}
export type ClanCard = {
  error?: string
  name: string
  level: number
  leader: string
  members: number
  max: number
  rep: number
  treasury: number
  castle: string
  hall: string
  ally: string
  wars: string[]
  /** A clan founded by a live player has no story: style is '' and goal is null. */
  style: '' | 'CRUEL' | 'WAR' | 'GREED' | 'HONOR' | 'KIND'
  motto: string
  founder: string
  founded: number
  officers: string[]
  goal: null | { kind: string; why: string; cost: number; since: number }
  /** Newest first, no times. */
  log: string[]
  people: { name: string; merit: number; given: number; joined: number; online: boolean }[]
}
export type Castle = {
  id: number
  name: string
  owner: string
  start: number
  on: boolean
  /** Registration for the siege is still open. */
  open: boolean
  attackers: string[]
  defenders: string[]
}
export type Sieges = { castles: Castle[] }
export type LotLine = {
  id: number
  name: string
  icon: string
  grade: string
  category: string
  count: number
  enchant: number
  /** Adena for one piece, 0 - only the price of the whole lot. */
  unit: number
  /** The items asked for one piece, in words, or ''. */
  barter: string
  /** The guide price of one piece, 0 - unknown. */
  fair: number
}
export type Lot = {
  id: number
  kind: 'SELL' | 'BUY'
  owner: string
  bot: boolean
  mine: boolean
  perUnit: boolean
  expires: number
  /** The price of the whole lot when perUnit is false. */
  adena: number
  barter: string
  lines: LotLine[]
}
export type PriceDay = [day: string, min: number, average: number, max: number, pieces: number]
export type Market = {
  lots: Lot[]
  /** The player's own deals, newest first. */
  history: { time: number; text: string }[]
  /** Deals for adena by "itemId" or "itemId+enchant", oldest day first. */
  prices: Record<string, PriceDay[]>
  names: Record<string, { name: string; icon: string }>
}

const second = 1000,
  minute = 60 * second,
  hour = 60 * minute,
  day = 24 * hour
export const moment = (t: number) =>
  new Date(t).toLocaleString('uk-UA', {
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  })
/** "2 д 4 год", "3 год 10 хв", "5 хв". */
export function span(ms: number) {
  const left = Math.max(0, ms)
  if (left >= day) return Math.floor(left / day) + ' д ' + Math.floor((left % day) / hour) + ' год'
  if (left >= hour) return Math.floor(left / hour) + ' год ' + Math.floor((left % hour) / minute) + ' хв'
  return Math.max(1, Math.round(left / minute)) + ' хв'
}
export const castleNames: Record<string, string> = {
  Gludio: 'Глудіо',
  Dion: 'Діон',
  Giran: 'Гіран',
  Oren: 'Орен',
  Aden: 'Аден',
  Innadril: 'Іннадріл',
  Goddard: 'Годдард',
  Rune: 'Руна',
  Schuttgart: 'Шутгарт',
}
/** The hero of this window. Without one the server answers for the only local player. */
export function playerQuery() {
  const id = typeof window === 'undefined' ? null : new URLSearchParams(window.location.search).get('player')
  return id && /^[1-9]\d{0,9}$/.test(id) ? '?player=' + id : ''
}
