import { type ReactNode, useState } from 'react'
import * as stylex from '@stylexjs/stylex'
import { Button } from '@astryxdesign/core/Button'
import { TextInput } from '@astryxdesign/core/TextInput'
import { Search } from 'lucide-react'
import { type Lot, type LotLine, type Market, moment, playerQuery, span } from './aden.ts'
import { fmt } from './data.ts'
import { DayChart, dayName } from './diary.tsx'
import { Card, ItemIcon, Stale, Waiting, k, useAden } from './kit.tsx'
import { s } from './styles.ts'

const p = stylex.props
const c = stylex.create({
  /** The theme gives a bare p its own font, one without Ukrainian letters. */
  text: { margin: 0, font: 'inherit', color: 'inherit', overflowWrap: 'anywhere' },
  filters: { display: 'flex', flexWrap: 'wrap', alignItems: 'end', gap: '.8rem' },
  field: { display: 'grid', gap: '.25rem', fontSize: '.82rem', minWidth: 0 },
  wide: { maxWidth: 'min(100%, 24rem)' },
  scroll: { overflowX: 'auto', minWidth: 0 },
  /** Without it the page takes the height of the lots away for the deals below them. */
  whole: { gridAutoRows: 'max-content' },
  item: { display: 'flex', alignItems: 'center', gap: '.6rem', minWidth: '7rem', whiteSpace: 'normal' },
  name: { fontWeight: 600 },
  note: { display: 'block', whiteSpace: 'normal' },
  tight: { paddingInline: '.4rem' },
})
const views = { SELL: 'Продають', BUY: 'Купують', mine: 'Мої лоти', prices: 'Ціни' }
type View = keyof typeof views
const grades = ['D', 'C', 'B', 'A', 'S']
const quiet = {
  SELL: 'Зараз ніхто нічого не продає.',
  BUY: 'Зараз ніхто нічого не купує.',
  mine: 'Твоїх лотів зараз немає.',
}
function compared(unit: number, fair: number) {
  const percent = Math.round((unit / fair - 1) * 100)
  return percent
    ? `на ${fmt(Math.abs(percent))}% ${percent > 0 ? 'дорожче' : 'дешевше'} за орієнтир`
    : 'як орієнтир'
}

function Price({
  adena,
  barter,
  unit,
  fair = 0,
}: {
  adena: number
  barter: string
  unit: string
  fair?: number
}) {
  return (
    <>
      {adena > 0 && (
        <strong {...p(k.gold)}>
          {fmt(adena)} <small>{unit}</small>
        </strong>
      )}
      {barter && (
        <small {...p(c.note)}>
          {adena > 0 ? 'і ще ' : 'в обмін на '}
          {barter}
          {adena > 0 ? '' : ' ' + unit}
        </small>
      )}
      {adena > 0 && fair > 0 && !barter && <small {...p(c.note, k.muted)}>{compared(adena, fair)}</small>}
    </>
  )
}
/** A lot is one body of the table: its price for everything, owner and time span all its lines. */
function Rows({ lot, lines, mine }: { lot: Lot; lines: LotLine[]; mine: boolean }) {
  return (
    <tbody>
      {lines.map((l, i) => (
        <tr key={i}>
          <th scope="row" {...p(s.cell)}>
            <section {...p(c.item)}>
              <ItemIcon icon={l.icon} />
              <p {...p(c.text)}>
                <b {...p(c.name)}>
                  {l.name}
                  {l.enchant > 0 && ' +' + l.enchant}
                </b>
                {l.enchant > 0 && lot.kind === 'BUY' && ' або вище'}
                {l.grade && <small {...p(k.muted)}> · грейд {l.grade}</small>}
              </p>
            </section>
          </th>
          <td {...p(s.cell, s.right)}>{fmt(l.count)}</td>
          {lot.perUnit ? (
            <td {...p(s.cell)}>
              <Price adena={l.unit} barter={l.barter} unit="за шт." fair={l.fair} />
            </td>
          ) : (
            i === 0 && (
              <td rowSpan={lines.length} {...p(s.cell)}>
                <Price adena={lot.adena} barter={lot.barter} unit="за весь лот" />
              </td>
            )
          )}
          {i === 0 && (
            <>
              <td rowSpan={lines.length} {...p(s.cell)}>
                {mine ? (lot.kind === 'SELL' ? 'продаєш' : 'купуєш') : lot.mine ? 'твій лот' : lot.owner}
              </td>
              <td rowSpan={lines.length} {...p(s.cell, k.muted)}>
                {span(lot.expires - Date.now())}
              </td>
            </>
          )}
        </tr>
      ))}
    </tbody>
  )
}
function Prices({
  prices,
  names,
  query,
  field,
}: Pick<Market, 'prices' | 'names'> & { query: string; field: ReactNode }) {
  const [chosen, choose] = useState('')
  const title = (key: string) => {
    const [id, enchant] = key.split('+')
    return (names[id]?.name ?? 'Річ ' + id) + (enchant ? ' +' + enchant : '')
  }
  const all = Object.keys(prices).filter((key) => prices[key].length)
  if (!all.length)
    return (
      <p role="status" {...p(c.text, k.center)}>
        Угод за адену ще не було. Ціни з’являться після перших продажів.
      </p>
    )
  const items = all
    .filter((key) => title(key).toLowerCase().includes(query))
    .sort((a, b) => title(a).localeCompare(title(b)))
  const key = items.includes(chosen) ? chosen : items[0],
    days = prices[key] ?? []
  return (
    <>
      <section {...p(c.filters)}>
        {field}
        {key && (
          <label {...p(c.field, k.muted, c.wide)}>
            Річ
            <select {...p(s.select, c.wide)} value={key} onChange={(e) => choose(e.target.value)}>
              {items.map((id) => (
                <option key={id} value={id}>
                  {title(id)}
                </option>
              ))}
            </select>
          </label>
        )}
      </section>
      {key ? (
        <section {...p(k.grid)}>
          <DayChart
            key={key}
            label={'Середня ціна: ' + title(key)}
            rows={days.map(([day, low, value, high]) => ({ day, value, range: [low, high] }))}
          />
          <Card title="Ціни за днями">
            <section tabIndex={0} aria-label="Таблиця цін за днями" {...p(c.scroll)}>
              <table {...p(s.table)}>
                <thead>
                  <tr>
                    {['День', 'Найнижча', 'Середня', 'Найвища', 'Продано'].map((head, i) => (
                      <th key={head} scope="col" {...p(s.head, c.tight, i > 0 && s.right)}>
                        {head}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {days.toReversed().map(([day, ...values]) => (
                    <tr key={day}>
                      <th scope="row" {...p(s.cell, c.tight)}>
                        {dayName(day)}
                      </th>
                      {values.map((n, i) => (
                        <td key={i} {...p(s.cell, c.tight, s.right)}>
                          {fmt(n)}
                        </td>
                      ))}
                    </tr>
                  ))}
                </tbody>
              </table>
            </section>
            <small {...p(k.muted, k.small)}>
              Ціна за одну штуку. Світлі смуги на графіку: від найнижчої до найвищої ціни дня.
            </small>
          </Card>
        </section>
      ) : (
        <p role="status" {...p(c.text, k.center)}>
          Нічого не знайдено.
        </p>
      )}
    </>
  )
}

/** The server keeps the deals in English; an unknown line stays as it is. */
const deals: [RegExp, string][] = [
  [
    /^(\S+) took lot #(\d+): you gave (.+), you got (.+)\.$/,
    '$1 забирає лот №$2: ти віддаєш $3, отримуєш $4.',
  ],
  [
    /^swap with (\S+) on lot #(\d+): you gave (.+), you got (.+)\.$/,
    'Обмін із $1, лот №$2: ти віддаєш $3, отримуєш $4.',
  ],
  [
    /^(?:swap, )?lot #(\d+) of (\S+): you got (.+), you gave (.+)\.$/,
    'Лот №$1, власник $2: ти отримуєш $3, віддаєш $4.',
  ],
  [
    /^(\S+) offers for your lot #(\d+): (.+) - Alt\+B, Market, My lots\.$/,
    '$1 пропонує за твій лот №$2: $3.',
  ],
  [/^(\S+) declined your offer for lot #(\d+)/, '$1 відхиляє твою пропозицію за лот №$2'],
  [/^your offer for lot #(\d+) of (\S+) is void/, 'Твоя пропозиція за лот №$1 ($2) більше не діє'],
  [/^your offer for lot #(\d+) is over/, 'Твоя пропозиція за лот №$1 закрита'],
]
const deal = (text: string) => deals.reduce((t, [shape, words]) => t.replace(shape, words), text)

export function MarketPage({ board }: { board?: () => void }) {
  const { data, failed, reload } = useAden<Market>('market' + playerQuery(), 30000)
  const [view, show] = useState<View>('SELL')
  const [search, find] = useState('')
  const [grade, pick] = useState('all')
  if (!data) return <Waiting failed={failed} reload={reload} />
  const query = search.trim().toLowerCase()
  const kept = data.lots.filter((lot) => (view === 'mine' ? lot.mine : lot.kind === view))
  const lots = kept
    .map((lot) => {
      const own = lot.owner.toLowerCase().includes(query)
      const lines = lot.lines.filter(
        (l) => (own || l.name.toLowerCase().includes(query)) && (grade === 'all' || l.grade === grade),
      )
      // A lot sold as a whole stays whole.
      return { lot, lines: lot.perUnit || !lines.length ? lines : lot.lines }
    })
    .filter(({ lines }) => lines.length)
  const field = (
    <section {...p(s.minSearch)}>
      <TextInput
        label="Пошук"
        placeholder={view === 'prices' ? 'Назва речі' : 'Річ або власник'}
        value={search}
        onChange={find}
        hasClear
        startIcon={<Search size={16} />}
        width="100%"
        controlXstyle={s.search}
      />
    </section>
  )
  return (
    <section tabIndex={0} aria-label="Ринок" {...p(k.page, view === 'mine' && c.whole)}>
      <Stale failed={failed} reload={reload} />
      <header {...p(k.head)}>
        <nav aria-label="Розділи ринку" {...p(s.tabs)}>
          {(Object.keys(views) as View[]).map((id) => (
            <button
              key={id}
              aria-pressed={view === id}
              {...p(s.tab, view === id && s.active)}
              onClick={() => show(id)}
            >
              {views[id]}
            </button>
          ))}
        </nav>
        {board && <Button label="Купити чи виставити лот" size="sm" onClick={board} />}
      </header>
      {view !== 'prices' && (
        <section {...p(c.filters)}>
          {field}
          <label {...p(c.field, k.muted)}>
            Грейд
            <select {...p(s.select)} value={grade} onChange={(e) => pick(e.target.value)}>
              <option value="all">Усі</option>
              <option value="">Без грейду</option>
              {grades.map((g) => (
                <option key={g}>{g}</option>
              ))}
            </select>
          </label>
        </section>
      )}
      {view === 'prices' ? (
        <Prices prices={data.prices} names={data.names} query={query} field={field} />
      ) : lots.length ? (
        <section tabIndex={0} aria-label="Лоти" {...p(c.scroll)}>
          <table {...p(s.table)}>
            <thead>
              <tr>
                <th scope="col" {...p(s.head)}>
                  Річ
                </th>
                <th scope="col" {...p(s.head, s.right)}>
                  Кількість
                </th>
                <th scope="col" {...p(s.head)}>
                  Ціна, адена
                </th>
                <th scope="col" {...p(s.head)}>
                  {{ SELL: 'Продавець', BUY: 'Покупець', mine: 'Що робиш' }[view]}
                </th>
                <th scope="col" {...p(s.head)}>
                  Ще діє
                </th>
              </tr>
            </thead>
            {lots.map(({ lot, lines }) => (
              <Rows key={lot.id} lot={lot} lines={lines} mine={view === 'mine'} />
            ))}
          </table>
        </section>
      ) : (
        <p role="status" {...p(c.text, k.center)}>
          {kept.length ? 'Нічого не знайдено.' : data.lots.length ? quiet[view] : 'На ринку поки порожньо.'}
        </p>
      )}
      {view === 'mine' && data.history.length > 0 && (
        <Card title="Мої угоди">
          <ul {...p(k.list)}>
            {data.history.map((h, i) => (
              <li key={i} {...p(k.line)}>
                <p {...p(c.text)}>{deal(h.text)}</p>
                <small {...p(k.muted, s.nowrap)}>{moment(h.time)}</small>
              </li>
            ))}
          </ul>
        </Card>
      )}
    </section>
  )
}
