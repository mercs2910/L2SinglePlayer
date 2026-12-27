import { useState, useRef, useEffect } from 'react'
import * as stylex from '@stylexjs/stylex'
import { HStack, VStack } from '@astryxdesign/core/Layout'
import { Text } from '@astryxdesign/core/Text'
import { Button } from '@astryxdesign/core/Button'
import { Grid } from '@astryxdesign/core/Grid'
import { Switch } from '@astryxdesign/core/Switch'
import { SegmentedControl, SegmentedControlItem } from '@astryxdesign/core/SegmentedControl'
import { ChevronDown, Crosshair, UserRound } from 'lucide-react'
import {
  db,
  attrs,
  actualClass,
  grades,
  lineage,
  learned,
  clamp,
  canEquipShield,
  hasShield,
  validSpellTarget,
  type Build,
  attackName,
  casts,
  servitorOf,
} from './engine.ts'
import { gradeName } from './equipment.ts'
import { s } from './styles.ts'
import { fmt } from './format.ts'

type Choice = [number, string]
export const ids = (record: object) => Object.keys(record).map(Number)
const { classes, weapons, sets, monsters, magic, jewels } = db
const byGrade = (a: { grade: string; name: string }, b: { grade: string; name: string }) =>
  grades.indexOf(b.grade) - grades.indexOf(a.grade) || a.name.localeCompare(b.name)
const equipmentName = (e: { grade: string; name: string }) => gradeName(e.grade) + ' · ' + e.name
const weaponChoices: Choice[] = Object.values(weapons)
  .sort(byGrade)
  .map((w) => [w.id, equipmentName(w)])
const armorChoices: Choice[] = [
  [0, 'Без комплекту'],
  ...ids(sets)
    .sort((a, b) => byGrade(sets[a], sets[b]))
    .map((id): Choice => [id, equipmentName(sets[id])]),
]
const targetChoices: Choice[] = [
  [0, 'Власна ціль'],
  ...ids(monsters)
    .sort(
      (a, b) =>
        monsters[b].level - monsters[a].level || monsters[a].name.localeCompare(monsters[b].name),
    )
    .map((id): Choice => [id, monsters[id].level + ' · ' + monsters[id].name]),
]
const professions = ids(classes).sort(
  (a, b) => lineage(b).length - lineage(a).length || classes[a].name.localeCompare(classes[b].name),
)

type FieldProps = { label: string; value: number; onChange: (v: number) => void }
export function NumberField({
  label,
  value,
  onChange,
  min = 1,
  max,
  levelInput = false,
}: FieldProps & { min?: number; max: number; levelInput?: boolean }) {
  const [draft, setDraft] = useState<string | null>(null)
  return (
    <label {...stylex.props(s.field)}>
      {label}
      <input
        {...stylex.props(s.input)}
        type="number"
        inputMode="numeric"
        min={min}
        max={max}
        value={draft ?? value}
        onChange={(e) => {
          const raw = e.target.value
          setDraft(raw)
          // Do not drop learned skills while typing the first digit of a new level.
          if (raw !== '' && +raw >= min && +raw <= max && (!levelInput || raw.length >= 2))
            onChange(Math.round(+raw))
        }}
        onBlur={() => {
          if (draft && +draft !== value) onChange(clamp(Math.round(+draft), min, max))
          setDraft(null)
        }}
        onKeyDown={(e) => {
          if (e.key === 'Enter') e.currentTarget.blur()
        }}
      />
    </label>
  )
}
function Picker({ label, value, onChange, options }: FieldProps & { options: Choice[] }) {
  const [query, search] = useState('')
  const [open, show] = useState(false)
  const root = useRef<HTMLElement>(null)
  const button = useRef<HTMLButtonElement>(null)
  useEffect(() => {
    if (!open) return
    const close = (e: PointerEvent) => {
      if (!root.current?.contains(e.target as Node)) show(false)
    }
    document.addEventListener('pointerdown', close)
    return () => document.removeEventListener('pointerdown', close)
  }, [open])
  const selected = options.find((o) => o[0] === value)![1]
  const visible = open
    ? options.filter(([id, title]) =>
        (title + ' ' + id).toLowerCase().includes(query.trim().toLowerCase()),
      )
    : []
  function choose(id: number) {
    onChange(id)
    show(false)
    button.current?.focus()
  }
  return (
    <section
      ref={root}
      {...stylex.props(s.picker, s.field)}
      onBlur={(e) => {
        if (e.relatedTarget && !e.currentTarget.contains(e.relatedTarget)) show(false)
      }}
      onKeyDown={(e) => {
        if (e.key === 'Escape') {
          show(false)
          button.current?.focus()
        }
      }}
    >
      {label}
      <button
        ref={button}
        aria-label={label + ' · ' + selected}
        title={selected}
        aria-expanded={open}
        {...stylex.props(s.input, s.current)}
        onClick={() => {
          search('')
          show(!open)
        }}
      >
        <strong {...stylex.props(s.truncate)}>{selected}</strong>
        <ChevronDown size={15} {...stylex.props(s.noShrink)} />
      </button>
      {open && (
        <section {...stylex.props(s.pop)}>
          <input
            autoFocus
            type="search"
            aria-label={'Знайти · ' + label}
            placeholder="Назва або ID"
            {...stylex.props(s.input)}
            value={query}
            onChange={(e) => search(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && visible.length) {
                e.preventDefault()
                choose(visible[0][0])
              }
            }}
          />
          <section {...stylex.props(s.options)}>
            {visible.map(([id, title]) => (
              <button
                key={id}
                {...stylex.props(s.option, id === value && s.gold)}
                onClick={() => choose(id)}
              >
                {title} {id > 0 && <small {...stylex.props(s.muted)}>#{id}</small>}
              </button>
            ))}
            {!visible.length && <Text type="supporting">Нічого не знайдено</Text>}
          </section>
        </section>
      )}
    </section>
  )
}

export function Sidebar({
  b,
  patch,
  penalty,
  effective,
}: {
  b: Build
  patch: (v: Partial<Build>) => void
  penalty: boolean
  effective: Build['custom']
}) {
  const ranks = learned(b)
  const spells = ids(ranks)
    .filter((i) => magic[i])
    .sort((i, j) => magic[i].reuse[ranks[i] - 1] - magic[j].reuse[ranks[j] - 1])
  const servitors = ids(ranks).filter((i) => db.servitors[i])
  const target = monsters[b.target] ?? b.custom
  const actual = actualClass(b)
  function toggleJewelry(id: number) {
    const existing = b.jewelry.filter((i) => i !== id)
    if (existing.length < b.jewelry.length) {
      patch({ jewelry: existing })
      return
    }
    const rings = existing.filter((i) => i !== 6657 && i !== 8191)
    patch({
      jewelry:
        id === 6657 || id === 8191
          ? [...rings, id]
          : [...existing.filter((i) => rings.length < 2 || i !== rings[0]), id],
    })
  }
  return (
    <VStack gap={4}>
      <section {...stylex.props(s.details)}>
        <VStack gap={3}>
          <HStack gap={2} vAlign="center">
            <UserRound size={18} {...stylex.props(s.gold)} />
            <Text weight="semibold">Персонаж</Text>
          </HStack>
          <section {...stylex.props(s.pair)}>
            <label {...stylex.props(s.field)}>
              Професія
              <select
                {...stylex.props(s.input)}
                value={actual}
                title={lineage(b.job)
                  .map((id) => classes[id].name)
                  .join(' → ')}
                onChange={(e) => patch({ job: +e.target.value, spell: 0 })}
              >
                {[4, 3, 2, 1].map((n) => (
                  <optgroup
                    key={n}
                    label={['Базовий клас', 'Перша професія', 'Друга професія', 'Третя професія'][n - 1]}
                  >
                    {professions
                      .filter((i) => lineage(i).length === n)
                      .map((i) => (
                        <option key={i} value={i}>
                          {classes[i].name}
                        </option>
                      ))}
                  </optgroup>
                ))}
              </select>
            </label>
            <NumberField
              label="Рівень"
              levelInput
              max={db.limits.MaximumPlayerLevel}
              value={b.level}
              onChange={(level) => patch({ level })}
            />
          </section>
          <section {...stylex.props(s.pair)}>
            <Picker
              label="Зброя та SA"
              value={b.weapon}
              options={weaponChoices}
              onChange={(weapon) => patch({ weapon })}
            />
            <NumberField
              label="Заточка"
              min={0}
              max={99}
              value={b.enchant}
              onChange={(enchant) => patch({ enchant })}
            />
          </section>
          {canEquipShield(b) && (
            <Switch
              label="Щит у лівій руці"
              value={hasShield(b)}
              onChange={(shield) => patch({ shield })}
              size="sm"
            />
          )}
          <label {...stylex.props(s.field)}>
            Комплект броні
            <select
              {...stylex.props(s.input)}
              value={b.armor}
              onChange={(e) => patch({ armor: +e.target.value })}
            >
              {armorChoices.map(([id, name]) => (
                <option value={id} key={id}>
                  {name}
                </option>
              ))}
            </select>
          </label>
          {penalty && (
            <Text size="sm" xstyle={s.gold}>
              Штраф за ранг спорядження. Доступний ранг — {gradeName(grades[ranks[239] ?? 0])}.
            </Text>
          )}
          <label {...stylex.props(s.field)}>
            Атака
            <select
              {...stylex.props(s.input)}
              value={b.spell}
              onChange={(e) => patch({ spell: +e.target.value })}
            >
              <option value="0">Фізична автоатака</option>
              {spells.map((i) => (
                <option value={i} key={i} disabled={!validSpellTarget(b, i)}>
                  {magic[i].name} · рів. {ranks[i]}
                  {i === 49 && ' · лише проти нежиті'}
                </option>
              ))}
              {servitors.map((i) => (
                <option value={i} key={i}>
                  Слуга · {attackName({ ...b, spell: i })} · рів. {ranks[i]}
                </option>
              ))}
            </select>
          </label>
          {servitorOf(b) && (
            <Text size="sm" type="supporting">
              Рахується шкода слуги рівня {servitorOf(b)!.level}. Бафи нижче лежать на ньому.
              Спорядження, тату й пасивні вміння господаря йому не додають.
            </Text>
          )}
          {casts(b) ? (
            <SegmentedControl
              label="Заряди духу"
              size="sm"
              layout="fill"
              value={String(b.spellshot)}
              onChange={(v) => patch({ spellshot: +v as Build['spellshot'] })}
            >
              <SegmentedControlItem value="0" label="Без" />
              <SegmentedControlItem value="1" label="SpS" />
              <SegmentedControlItem value="2" label="BSpS" />
            </SegmentedControl>
          ) : (
            <Switch
              size="sm"
              label={b.spell ? 'Beast Soulshot · заряд слуги' : 'Soulshot · заряд душі'}
              value={b.shots}
              onChange={(shots) => patch({ shots })}
            />
          )}
          <details>
            <summary {...stylex.props(s.summary)}>
              Біжутерія та тату {b.jewelry.length > 0 ? '· ' + b.jewelry.length : ''}
            </summary>
            <VStack gap={2} xstyle={s.inset}>
              {ids(jewels).map((i) => (
                <Switch
                  key={i}
                  size="sm"
                  label={jewels[i].name}
                  value={b.jewelry.includes(i)}
                  onChange={() => toggleJewelry(i)}
                />
              ))}
              <Text type="supporting">
                Два кільця й одне намисто. Зайвий предмет замінює найстаріший того ж типу.
              </Text>
              <Grid columns={2} gap={2}>
                {attrs.map((k) => (
                  <NumberField
                    key={k}
                    min={-15}
                    max={5}
                    label={k}
                    value={b.tattoos[k]}
                    onChange={(v) => patch({ tattoos: { ...b.tattoos, [k]: v } })}
                  />
                ))}
              </Grid>
              <Text type="supporting">
                Вкажи сумарні зміни від тату. Сумісність фарб і витрати CON та MEN не перевіряються.
              </Text>
            </VStack>
          </details>
        </VStack>
      </section>
      <section {...stylex.props(s.details)}>
        <VStack gap={3}>
          <HStack gap={2} vAlign="center">
            <Crosshair size={18} {...stylex.props(s.gold)} />
            <Text weight="semibold">Умови бою</Text>
          </HStack>
          <Picker
            label="Ціль"
            value={b.target}
            options={targetChoices}
            onChange={(target) => patch({ target })}
          />
          {b.target ? (
            <VStack gap={1}>
              <Text type="supporting">
                P.Def {fmt(effective.pDef, 1)} · M.Def {fmt(effective.mDef, 1)} · Ухилення{' '}
                {effective.rEvas}
              </Text>
              <Button
                label="Задати вручну"
                variant="ghost"
                size="sm"
                onClick={() =>
                  patch({
                    target: 0,
                    custom: {
                      level: target.level,
                      pDef: Math.round(target.pDef),
                      mDef: Math.round(target.mDef),
                      rEvas: target.rEvas,
                      undead: target.undead ?? 0,
                    },
                  })
                }
              />
            </VStack>
          ) : (
            <Grid columns={2} gap={2}>
              {(['level', 'pDef', 'mDef', 'rEvas'] as const).map((k) => (
                <NumberField
                  key={k}
                  label={{ level: 'Рів. цілі', pDef: 'P.Def', mDef: 'M.Def', rEvas: 'Ухилення' }[k]}
                  min={k === 'rEvas' ? 0 : 1}
                  max={k === 'level' ? 99 : k === 'rEvas' ? db.limits.MaxEvasion : 999999}
                  value={b.custom[k]}
                  onChange={(v) => patch({ custom: { ...b.custom, [k]: v } })}
                />
              ))}
            </Grid>
          )}
          {!!ranks[49] && !b.target && (
            <Switch
              label="Ціль належить до нежиті"
              value={!!b.custom.undead}
              size="sm"
              onChange={(undead) => patch({ custom: { ...b.custom, undead: Number(undead) } })}
            />
          )}
          {b.spell === 11296 && (
            <>
              <Switch
                label="HP цілі не більше 30%"
                value={!!b.targetLowHp}
                onChange={(targetLowHp) => patch({ targetLowHp })}
                size="sm"
              />
              <Text type="supporting" size="sm">
                {!b.targetLowHp
                  ? 'Final Verdict завдає на 30% менше шкоди.'
                  : b.debuffs.some((d) => d.id === 11291 && d.side === 'target')
                    ? 'Seal of Judgment дає +15% до сили Final Verdict.'
                    : 'Для додаткових 15% потрібна Seal of Judgment на цілі.'}
              </Text>
            </>
          )}
          {b.debuffs.some((d) => d.side === 'target') && (
            <Text size="sm" xstyle={s.gold}>
              {b.target
                ? 'Показано захист з урахуванням дебафів.'
                : 'Після дебафів · P.Def ' +
                  fmt(effective.pDef, 1) +
                  ' · M.Def ' +
                  fmt(effective.mDef, 1) +
                  ' · Ухилення ' +
                  effective.rEvas}
            </Text>
          )}
          {!casts(b) && (
            <SegmentedControl
              label="Позиція"
              layout="fill"
              size="sm"
              value={b.position}
              onChange={(v) => patch({ position: v as Build['position'] })}
            >
              <SegmentedControlItem value="front" label="У лоб" />
              <SegmentedControlItem value="side" label="Збоку" />
              <SegmentedControlItem value="back" label="Зі спини" />
            </SegmentedControl>
          )}
          <label {...stylex.props(s.field)}>
            Здоров’я персонажа
            <select
              {...stylex.props(s.input)}
              value={b.hp}
              onChange={(e) => patch({ hp: +e.target.value })}
            >
              {[100, 60, 30].map((v) => (
                <option key={v} value={v}>
                  {v}% HP
                </option>
              ))}
            </select>
          </label>
          {!casts(b) && (
            <Switch label="Ніч" value={b.night} onChange={(night) => patch({ night })} size="sm" />
          )}
          <Switch
            label="Пасивні вміння"
            value={b.passives}
            onChange={(passives) => patch({ passives })}
            size="sm"
          />
        </VStack>
      </section>
    </VStack>
  )
}
