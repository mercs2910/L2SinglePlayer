import * as stylex from '@stylexjs/stylex'
import { Button } from '@astryxdesign/core/Button'
import { ProgressBar } from '@astryxdesign/core/ProgressBar'
import { ArrowLeft, Users } from 'lucide-react'
import { type ReactNode } from 'react'
import { type ClanCard, castleNames, span } from './aden.ts'
import { fmt } from './data.ts'
import { Card, Stale, Waiting, k, useAden } from './kit.tsx'
import { s } from './styles.ts'

const p = stylex.props
const c = stylex.create({
  /** The theme gives a bare p its own font, one without Ukrainian letters. */
  text: { margin: 0, font: 'inherit', color: 'inherit', overflowWrap: 'anywhere' },
  facts: {
    display: 'grid',
    gridTemplateColumns: 'max-content minmax(0, 1fr)',
    columnGap: '1.2rem',
    rowGap: '.45rem',
    margin: 0,
    overflowWrap: 'anywhere',
  },
  fact: { margin: 0 },
  nature: { fontFamily: 'Georgia, "Times New Roman", serif', fontSize: '1.35rem', lineHeight: 1.25 },
  motto: {
    margin: 0,
    fontFamily: 'Georgia, "Times New Roman", serif',
    fontStyle: 'italic',
    fontSize: '1.02rem',
    lineHeight: 1.5,
  },
  names: { display: 'flex', flexWrap: 'wrap', columnGap: '.8rem', rowGap: '.2rem' },
  scroll: { overflowX: 'auto', minWidth: 0 },
  row: { height: '2.4rem', paddingBlock: '.3rem' },
  person: { display: 'inline-flex', alignItems: 'center', gap: '.55rem' },
  dot: {
    width: '.55rem',
    height: '.55rem',
    borderRadius: '50%',
    backgroundColor: 'currentColor',
    flexShrink: 0,
  },
})
const natures = {
  CRUEL: 'Жорстокий',
  WAR: 'Войовничий',
  GREED: 'Торгашеський',
  HONOR: 'Чесний',
  KIND: 'Добрий',
}
const date = (time: number) => (time ? new Date(time).toLocaleDateString('uk-UA') : '—')

/** The kinds are those of AiClan.chooseGoal, "SKILL:id:level" and "HALL:id" included. The names of a skill and a hall come only inside `why`. */
function goalText({ goal, level, style }: ClanCard) {
  if (!goal) return ''
  const name = goal.why.match(/^клан-(?:скилл|холл) (.+?) \(/)?.[1] ?? ''
  switch (goal.kind.split(':')[0]) {
    case 'LEVEL':
      return `Збирають на ${level + 1} рівень клану`
    case 'SKILL':
      return `Збирають на вміння клану ${name}`
    case 'HALL':
      return `Збирають на клан-хол ${name}`
    case 'MANA':
      return 'Збирають на зілля мани для цілителів'
    case 'GEAR':
      return 'Збирають на спорядження для своїх'
    case 'CHEST':
      return style === 'GREED' ? 'Збирають на підкуп нових людей' : 'Збирають на війну, найманців і підкуп'
    case 'MERC':
      return 'Збирають на найманців для захисту замку'
    default:
      return goal.why
  }
}

export function ClanPage({
  name,
  back,
  hero,
  members,
}: {
  name: string
  back: () => void
  hero: (name: string) => void
  members: () => void
}) {
  const { data, failed, reload } = useAden<ClanCard>('clan?name=' + encodeURIComponent(name), 30000)
  const exit = <Button label="До кланів" size="sm" icon={<ArrowLeft size={16} />} onClick={back} />
  if (!data || data.error)
    return (
      <section {...p(k.page)}>
        <header {...p(k.head)}>{exit}</header>
        {data ? (
          <p role="status" {...p(c.text, k.center)}>
            Такого клану вже немає.
          </p>
        ) : (
          <Waiting failed={failed} reload={reload} />
        )}
      </section>
    )
  const { goal, leader, officers } = data
  const person = (who: string) => (
    <button key={who} {...p(k.link)} onClick={() => hero(who)}>
      {who}
    </button>
  )
  const rank = (who: string) => (who === leader ? 0 : officers.includes(who) ? 1 : 2)
  const people = [...data.people].sort((a, b) => rank(a.name) - rank(b.name) || b.given - a.given)
  const facts: [string, ReactNode][] = [
    ['Лідер', leader && person(leader)],
    ['Офіцери', officers.length > 0 && <section {...p(c.names)}>{officers.map(person)}</section>],
    ['Рівень', data.level],
    ['Людей', `${fmt(data.members)} з ${fmt(data.max)}`],
    ['Репутація', fmt(data.rep)],
    ['Скарбниця', !goal && fmt(data.treasury) + ' адени'],
    ['Замок', castleNames[data.castle] || data.castle || 'немає'],
    ['Клан-хол', data.hall || 'немає'],
    ['Альянс', data.ally || 'немає'],
    ['Війни', data.wars.join(', ') || 'немає'],
  ]
  return (
    <section tabIndex={0} aria-label={'Клан ' + name} {...p(k.page)}>
      <Stale failed={failed} reload={reload} />
      <header {...p(k.head)}>
        {exit}
        <Button label="У рейтингу" size="sm" icon={<Users size={16} />} onClick={members} />
      </header>
      <section {...p(k.grid)}>
        <Card title="Про клан">
          <dl {...p(c.facts)}>
            {facts.map(
              ([label, value]) =>
                value !== false &&
                value !== '' && [
                  <dt key={label} {...p(k.muted)}>
                    {label}
                  </dt>,
                  <dd key={label + ' value'} {...p(c.fact)}>
                    {value}
                  </dd>,
                ],
            )}
          </dl>
        </Card>
        {data.style && (
          <Card title="Вдача">
            <strong {...p(k.gold, c.nature)}>{natures[data.style]}</strong>
            {data.motto && <blockquote {...p(c.motto)}>«{data.motto}»</blockquote>}
            {data.founder && (
              <p {...p(c.text, k.muted, k.small)}>
                Засновник: {person(data.founder)}
                {data.founded > 0 && ', ' + date(data.founded)}
              </p>
            )}
          </Card>
        )}
        {goal && (
          <Card title="Ціль скарбниці">
            <p {...p(c.text)}>{goalText(data)}</p>
            <ProgressBar
              label="Зібрано"
              value={Math.min(data.treasury, goal.cost)}
              max={Math.max(1, goal.cost)}
              hasValueLabel
            />
            <p {...p(c.text, k.small)}>
              {fmt(data.treasury)} з {fmt(goal.cost)} адени
            </p>
            {goal.since > 0 && (
              <small {...p(k.muted, k.small)}>Збирають уже {span(Date.now() - goal.since)}</small>
            )}
          </Card>
        )}
      </section>
      <Card title="Люди клану">
        <section tabIndex={0} aria-label="Таблиця людей клану" {...p(c.scroll)}>
          <table {...p(s.table)}>
            <thead>
              <tr>
                <th scope="col" {...p(s.head)}>
                  Ім’я
                </th>
                <th scope="col" {...p(s.head, s.right)}>
                  Внесок, адена
                </th>
                <th scope="col" {...p(s.head, s.right)}>
                  Заслуги
                </th>
                <th scope="col" {...p(s.head, s.right)}>
                  У клані з
                </th>
              </tr>
            </thead>
            <tbody>
              {people.map((m) => (
                <tr key={m.name} {...p(s.tr)}>
                  <th scope="row" {...p(s.cell, c.row)}>
                    <section {...p(c.person)}>
                      <i
                        role="img"
                        aria-label={m.online ? 'у грі' : 'поза грою'}
                        title={m.online ? 'у грі' : 'поза грою'}
                        {...p(c.dot, m.online ? k.mint : s.dim)}
                      />
                      {person(m.name)}
                      <small {...p(k.muted)}>{['лідер', 'офіцер', ''][rank(m.name)]}</small>
                    </section>
                  </th>
                  <td {...p(s.cell, c.row, s.right)}>{fmt(m.given)}</td>
                  <td {...p(s.cell, c.row, s.right)}>{fmt(Math.round(m.merit))}</td>
                  <td {...p(s.cell, c.row, s.right, k.muted)}>{date(m.joined)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      </Card>
      {data.log.length > 0 && (
        <Card title="Події клану">
          <ul {...p(k.list)}>
            {data.log.map((text, i) => (
              <li key={i} {...p(k.line)}>
                <p {...p(c.text)}>{text}</p>
              </li>
            ))}
          </ul>
        </Card>
      )}
    </section>
  )
}
