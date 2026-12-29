import { useRef, useState } from 'react'
import * as stylex from '@stylexjs/stylex'
import { Button } from '@astryxdesign/core/Button'
import { SegmentedControl, SegmentedControlItem } from '@astryxdesign/core/SegmentedControl'
import { type Chronicle, type Happening, moment } from './aden.ts'
import { Card, k, Stale, useAden, Waiting } from './kit.tsx'

const p = stylex.props
const narrow = '@media (max-width: 58rem)'
const s = stylex.create({
  book: {
    display: 'grid',
    gap: '1rem',
    alignItems: 'start',
    gridTemplateColumns: { default: '16rem minmax(0, 1fr)', [narrow]: 'minmax(0, 1fr)' },
  },
  chapters: {
    maxHeight: { default: '68vh', [narrow]: '9rem' },
    overflowY: 'auto',
    scrollbarColor: 'rgb(65 84 104) transparent',
    scrollbarWidth: 'thin',
  },
  chapter: {
    display: 'grid',
    width: '100%',
    gap: '.1rem',
    padding: '.5rem .65rem',
    borderRadius: '.45rem',
    textAlign: 'start',
    cursor: 'pointer',
    outlineOffset: '-2px',
    overflowWrap: 'anywhere',
    backgroundColor: { default: 'transparent', ':hover': 'rgb(255 255 255 / 6%)' },
  },
  chosen: { color: 'rgb(234 199 142)', backgroundColor: 'rgb(227 183 111 / 12%)' },
  text: {
    '--font-family-body': 'Georgia, "Times New Roman", serif',
    '--text-body-size': '1.06rem',
    '--text-body-leading': 1.7,
    fontSize: '1.06rem',
    maxWidth: '68ch',
    display: 'grid',
    gap: '.85rem',
    overflowWrap: 'anywhere',
  },
  row: { display: 'flex', flexWrap: 'wrap', alignItems: 'center', columnGap: '.9rem', rowGap: '.4rem' },
  happening: { alignItems: 'baseline' },
  /** One event of the world can list hundreds of names. */
  words: {
    minWidth: 0,
    overflow: 'hidden',
    overflowWrap: 'anywhere',
    display: '-webkit-box',
    WebkitBoxOrient: 'vertical',
    WebkitLineClamp: 4,
  },
  thread: { fontFamily: 'inherit', fontSize: '.95rem', lineHeight: 1.45 },
  date: { flexShrink: 0 },
})

/** News of the world as the server tells them. The teller is named only when the text does not name him. */
export function Happenings({ events }: { events: Happening[] }) {
  return (
    <ul {...p(k.list)}>
      {events.map((e, i) => (
        <li key={i} {...p(k.line, s.happening)}>
          <p title={e.text} {...p(s.words)}>
            {e.who && e.who !== '-' && !e.text.includes(e.who) && e.who + ': '}
            {e.text}
          </p>
          <time {...p(k.muted, k.small, s.date)}>{moment(e.time)}</time>
        </li>
      ))}
    </ul>
  )
}
function Prose({ text, lang }: { text: string; lang: string }) {
  return (
    <article lang={lang} {...p(s.text)}>
      {text
        .split('\n')
        .filter((line) => line.trim())
        .map((line, i) => (
          <p key={i}>{line}</p>
        ))}
    </article>
  )
}

type Ask = { time: number; state: 'asking' | 'sent' | 'busy' | 'failed'; before?: Chronicle | null }
export function ChroniclePage({ hero }: { hero: (name: string) => void }) {
  const [fast, hurry] = useState(false)
  const { data, failed, reload } = useAden<Chronicle>('chronicle', fast ? 3000 : 30000)
  const latest = useRef(data)
  latest.current = data
  const [chosen, choose] = useState(0)
  const [original, setOriginal] = useState(false)
  const [ask, setAsk] = useState<Ask | null>(null)
  if (!data) return <Waiting failed={failed} reload={reload} />

  const chapter = data.chapters.find((c) => c.time === chosen) ?? data.chapters[0]
  // The newest chapter is chosen once, so the next one does not replace it under the reader's eyes.
  if (chapter && chapter.time !== chosen) choose(chapter.time)
  const mine = ask && ask.time === chapter?.time ? ask : null
  const running = Boolean(chapter && data.translating.includes(chapter.time))
  if (running && mine?.state !== 'sent') setAsk({ time: chapter.time, state: 'sent', before: data })
  // An answer older than the request says nothing about it.
  const waiting = running || mine?.state === 'asking' || (mine?.state === 'sent' && mine.before === data)
  const quick = waiting || data.translating.length > 0
  if (quick !== fast) hurry(quick)

  async function translate(time: number) {
    setAsk({ time, state: 'asking' })
    setOriginal(false)
    let state: Ask['state'] = 'failed'
    try {
      const res = await fetch('api/aden/chronicle/translate', {
        method: 'POST',
        headers: { 'X-AiMap': '1', 'Content-Type': 'application/json' },
        body: JSON.stringify({ time }),
        signal: AbortSignal.timeout(15000),
      })
      const answer: { ok: boolean; error?: string } = await res.json()
      state = answer.ok ? 'sent' : answer.error === 'busy' ? 'busy' : 'failed'
    } catch {}
    setAsk({ time, state, before: latest.current })
    reload()
  }
  const shown = chapter && !original && chapter.uk ? chapter.uk : chapter
  // The new chapters are written in Ukrainian, the old and the fallback ones in Russian.
  const native = Boolean(chapter && /[іїєґ]/i.test(chapter.text))
  return (
    <section {...p(k.page)}>
      <Stale failed={failed} reload={reload} />
      {chapter ? (
        <section {...p(s.book)}>
          <Card title="Глави">
            <ol {...p(k.list, s.chapters)}>
              {data.chapters.map((c) => (
                <li key={c.time}>
                  <button
                    aria-current={c === chapter || undefined}
                    onClick={() => choose(c.time)}
                    {...p(s.chapter, c === chapter && s.chosen)}
                  >
                    <b>
                      {c.n}. {(c.uk ?? c).title}
                    </b>
                    <time {...p(k.muted, k.small)}>{moment(c.time)}</time>
                  </button>
                </li>
              ))}
            </ol>
          </Card>
          <Card
            title={shown.title}
            side={
              chapter.uk ? (
                <SegmentedControl
                  label="Мова глави"
                  size="sm"
                  value={original ? 'original' : 'uk'}
                  onChange={(v) => setOriginal(v === 'original')}
                >
                  <SegmentedControlItem value="uk" label="Українською" />
                  <SegmentedControlItem value="original" label="Оригінал" />
                </SegmentedControl>
              ) : (
                !waiting &&
                !native && (
                  <Button size="sm" label="Перекласти українською" onClick={() => translate(chapter.time)} />
                )
              )
            }
          >
            <p {...p(k.muted, k.small)}>
              Глава {chapter.n} · {moment(chapter.time)}
              {data.chronicler && ' · ' + data.chronicler.split(' — ')[0]}
            </p>
            {!chapter.uk && mine && (
              <p role="status" {...p(waiting ? k.gold : k.danger)}>
                {waiting
                  ? 'Перекладаємо…'
                  : mine.state === 'busy'
                    ? 'ШІ зараз зайнятий. Спробуй за хвилину.'
                    : 'Перекласти не вдалося. Спробуй ще раз.'}
              </p>
            )}
            <Prose text={shown.text} lang={shown === chapter && !native ? 'ru' : 'uk'} />
            {chapter.heroes.length > 0 && (
              <footer {...p(s.row)}>
                <small {...p(k.muted, k.small)}>Герої глави:</small>
                {chapter.heroes.map((name) => (
                  <button key={name} onClick={() => hero(name)} {...p(k.link)}>
                    {name}
                  </button>
                ))}
              </footer>
            )}
          </Card>
        </section>
      ) : (
        <Card title={data.saga || 'Пролог'}>
          <Prose text={data.prologue} lang="ru" />
          <p {...p(k.muted)}>Перша глава ще попереду.</p>
        </Card>
      )}
      <section {...p(k.grid)}>
        {data.threads.length > 0 && (
          <Card title="Нитки історії">
            <ul {...p(k.list)}>
              {data.threads.map((t) => (
                <li key={t.id} {...p(k.line)}>
                  <section {...p(s.words)}>
                    <h3 {...p(k.gold, s.thread)}>{t.title}</h3>
                    <p>{t.text}</p>
                  </section>
                </li>
              ))}
            </ul>
          </Card>
        )}
        {data.events.length > 0 && (
          <Card title="Чекає на нову главу">
            <Happenings events={data.events} />
          </Card>
        )}
      </section>
    </section>
  )
}
