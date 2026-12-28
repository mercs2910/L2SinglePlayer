export type Person = {
  name: string
  lvl: number
  cls: string
  race: string
  role: string
  human: boolean
  clan: string
  pvp: number
  pk: number
  adena: number
}
export type Clan = {
  name: string
  lvl: number
  leader: string
  members: number
  rep: number
  pvp: number
  pk: number
  adena: number
}
export type Rank = { people: Person[]; clans: Clan[]; updated: number; keep: number }
export type Filters = {
  who: 'all' | 'bots' | 'live'
  race: string
  cls: string
  role: string
  clan: string
  query: string
  online: boolean
}
export type Presence = {
  name: string
  hp?: number
  mode?: string
  why?: string
  dead?: boolean
  x: number
  y: number
  z: number
}
export type World = { bots: Presence[]; players: Presence[] }
export type SortKey = keyof Person | keyof Clan
export type Sort = { key: SortKey; desc: boolean }
export const empty: Filters = { who: 'all', race: '', cls: '', role: '', clan: '', query: '', online: false }
export const raceNames: Record<string, string> = {
  HUMAN: 'Людина',
  ELF: 'Ельф',
  DARK_ELF: 'Темний ельф',
  DWARF: 'Гном',
  ORC: 'Орк',
}
export const roleNames: Record<string, string> = {
  tank: 'Танк',
  melee: 'Воїн',
  rogue: 'Розбійник',
  dagger: 'Кинджальник',
  archer: 'Лучник',
  mage: 'Маг',
  summoner: 'Заклинач',
  healer: 'Цілитель',
  support: 'Підтримка',
  spoiler: 'Спойлер',
  crafter: 'Коваль',
  none: 'Без професії',
}
export const profession = (s: string) =>
  s
    .toLowerCase()
    .split('_')
    .map((word) => word.charAt(0).toUpperCase() + word.slice(1))
    .join(' ')
const numbers = new Intl.NumberFormat('uk-UA')
export const fmt = (n: number) => numbers.format(n)
const collator = new Intl.Collator('uk', { numeric: true, sensitivity: 'base' })
const includes = (s: string, q: string) => s.toLocaleLowerCase('uk').includes(q)
export function filterPeople(
  people: Person[],
  f: Filters,
  live: Map<string, Presence> | null,
  metric: SortKey,
) {
  const query = f.query.trim().toLocaleLowerCase('uk')
  return people.filter(
    (p) =>
      (f.who === 'all' || p.human === (f.who === 'live')) &&
      (!f.online || live?.has(p.name)) &&
      (!f.race || p.race === f.race) &&
      (!f.role || p.role === f.role) &&
      (!f.cls || p.cls === f.cls) &&
      (!f.clan || p.clan === f.clan) &&
      ((metric !== 'pvp' && metric !== 'pk') || p[metric] > 0) &&
      (!query ||
        [p.name, p.clan, profession(p.cls), roleNames[p.role] || p.role, raceNames[p.race] || p.race].some(
          (s) => includes(s, query),
        )),
  )
}
export function filterClans(clans: Clan[], text: string) {
  const q = text.trim().toLocaleLowerCase('uk')
  return clans.filter((c) => includes(c.name, q) || includes(c.leader, q))
}
export function ordered<T extends Person | Clan>(rows: T[], sort: Sort) {
  function value(row: T) {
    const key = sort.key
    if (key === 'race' && 'race' in row) return raceNames[row.race] || row.race
    return (row as Record<string, number | string>)[key] ?? ''
  }
  return [...rows].sort((a, b) => {
    const x = value(a),
      y = value(b)
    const dif = typeof x === 'number' && typeof y === 'number' ? x - y : collator.compare(String(x), String(y))
    const clanTie =
      'members' in a && 'members' in b ? b.rep - a.rep || b.members - a.members || b.adena - a.adena : 0
    return dif * (sort.desc ? -1 : 1) || b.lvl - a.lvl || clanTie || collator.compare(a.name, b.name)
  })
}
