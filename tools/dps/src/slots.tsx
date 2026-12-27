import * as stylex from '@stylexjs/stylex'
import { HStack, VStack } from '@astryxdesign/core/Layout'
import { Text } from '@astryxdesign/core/Text'
import { db, orderedBuffs, withBuff, withDebuff, takesNoSlot, type Build, type Side } from './engine.ts'
import { s } from './styles.ts'
import { skillLabel } from './format.ts'

export const tabNames = {
  all: 'Усі',
  support: 'Бафи',
  party: 'Групові',
  tanks: 'Танки',
  music: 'Ритми, пісні й танці',
  self: 'Свої',
  debuff: 'Дебафи',
  active: 'Активні',
}
export type EffectTab = keyof typeof tabNames
export const sideLabels = { target: 'На цілі', player: 'На персонажі' }
export type Entry = { id: number; side?: Side }

export function SkillIcon({ id }: { id: number }) {
  return (
    <img {...stylex.props(s.icon)} alt="" draggable={false} width={32} height={32} src={db.icons[id]} />
  )
}

type Props = {
  b: Build
  apply: (build: Build) => void
  filter: (tab: EffectTab) => void
}

export function EffectSlots({ b, apply, filter }: Props) {
  const selected = orderedBuffs(b).map((id) => ({ id, rank: b.buffs[id] }))
  const separate = selected.filter(({ id }) => takesNoSlot(db.effects[id]))
  const groups = [
    {
      tab: 'support',
      max: db.limits.MaxBuffAmount,
      cells: selected.filter(
        ({ id }) => !takesNoSlot(db.effects[id]) && db.effects[id].category !== 'music',
      ),
    },
    {
      tab: 'music',
      max: db.limits.MaxDanceAmount,
      cells: selected.filter(({ id }) => db.effects[id].category === 'music'),
    },
    { tab: 'debuff', max: db.limits.MaxDebuffAmount, cells: b.debuffs },
  ] as const
  function slot({ id, rank, side }: Entry & { rank: number }) {
    const name = skillLabel(id)
    const label = name + (side ? ' ' + sideLabels[side].toLowerCase() : '')
    const remove = () => apply(side ? withDebuff(b, id, 0, side) : withBuff(b, id, 0))
    return (
      <button
        key={id + '-' + side}
        {...stylex.props(
          s.cell,
          s.occupied,
          side === 'player' && s.onPlayer,
          side === 'target' && s.onTarget,
        )}
        aria-label={'Зняти ' + label}
        title={label + ' · рів. ' + rank + ' · натисни, щоб зняти'}
        onClick={remove}
        onContextMenu={(event) => {
          event.preventDefault()
          remove()
        }}
      >
        <SkillIcon id={id} />
        {side && <small {...stylex.props(s.actor)}>{side === 'target' ? 'Ц' : 'Я'}</small>}
      </button>
    )
  }
  return (
    <VStack gap={2}>
      <section {...stylex.props(s.rack)} aria-label="Слоти ефектів">
        {groups.map(({ tab, max, cells }) => {
          const label = tabNames[tab]
          return (
            <section
              key={tab}
              aria-label={label}
              {...stylex.props(s.tray, tab === 'support' && s.wideTray)}
            >
              <button
                {...stylex.props(s.trayLabel)}
                aria-label={'Вибрати · ' + label}
                onClick={() => filter(tab)}
              >
                <strong>{label}</strong>
                <small {...stylex.props(s.tiny, cells.length === max ? s.gold : s.muted)}>
                  {cells.length}/{max}
                </small>
              </button>
              <section
                {...stylex.props(
                  s.cells,
                  tab === 'support' ? s.regularCells : tab === 'music' ? s.musicCells : s.debuffCells,
                )}
              >
                {cells.map(slot)}
                {Array.from({ length: max - cells.length }, (_, i) => (
                  <button
                    type="button"
                    key={'empty-' + i}
                    {...stylex.props(s.cell, s.empty)}
                    title={'Вибрати · ' + label}
                    aria-label={label + ' · вільне місце ' + (cells.length + i + 1)}
                    tabIndex={-1}
                    onClick={() => filter(tab)}
                  />
                ))}
              </section>
              {tab === 'debuff' && <small {...stylex.props(s.legend)}>Ц — ціль · Я — персонаж</small>}
            </section>
          )
        })}
      </section>
      {!!separate.length && (
        <HStack wrap="wrap" gap={1} vAlign="center">
          <Text type="supporting">Без слота</Text>
          {separate.map(slot)}
        </HStack>
      )}
    </VStack>
  )
}
