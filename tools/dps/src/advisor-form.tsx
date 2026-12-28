import { Collapsible } from '@astryxdesign/core/Collapsible'
import { Button } from '@astryxdesign/core/Button'
import { Icon } from '@astryxdesign/core/Icon'
import { IconButton } from '@astryxdesign/core/IconButton'
import { HStack, VStack } from '@astryxdesign/core/Layout'
import { Selector } from '@astryxdesign/core/Selector'
import { MultiSelector } from '@astryxdesign/core/MultiSelector'
import { Switch } from '@astryxdesign/core/Switch'
import { Text } from '@astryxdesign/core/Text'
import { Plus, X } from 'lucide-react'
import { db, lineage, slots, type Build, type Supporter } from './engine.ts'
import { profession, currentProfession } from './format.ts'
import {
  roleFor,
  roleNames,
  focusNames,
  type Member,
  type Role,
  type Focus,
  type Request,
} from './advisor.ts'
import { maxParty } from './party-advisor.ts'
import { memberText, battleText, slotText } from './advisor-report.ts'
import { setTitle, type SavedSet } from './sets.ts'
import { SupportFilter, SupportLevels } from './support-filter.tsx'
import { s } from './styles.ts'

const jobs = Object.keys(db.classes)
  .map(Number)
  .filter((j) => lineage(j).length === 4)
  .map((j) => ({
    value: String(j),
    label: profession(j),
    description: db.classes[j].name,
  }))
  .sort((a, b) => a.label.localeCompare(b.label))
const roles = Object.entries(roleNames).map(([value, label]) => ({ value, label }))
const focuses = Object.entries(focusNames).map(([value, label]) => ({ value, label }))

export type Form = { r: Request; gear: (SavedSet | undefined)[] }
export function startingForm(b: Build, roster: Supporter[], party = false): Form {
  const leader = { job: b.job, level: b.level }
  if (party)
    return {
      r: { members: [leader, ...roster.slice(0, maxParty - 1)], mode: 'fixed', keep: false },
      gear: [],
    }
  return {
    r: roster.length
      ? { team: roster, mode: 'fixed', keep: false }
      : { mode: 'search', limit: 4, keep: false },
    gear: [],
  }
}

function NumberChoice({
  label,
  n,
  min = 0,
  max,
  unit = '',
  width = '6rem',
  change,
  hidden = false,
}: {
  label: string
  n: number
  min?: number
  max: number
  unit?: string
  width?: string
  change: (n: number) => void
  hidden?: boolean
}) {
  return (
    <Selector
      label={label}
      size="sm"
      width={width}
      isLabelHidden={hidden}
      value={String(n)}
      hasSearch={max > 24}
      searchPlaceholder="Число"
      options={Array.from({ length: max - min + 1 }, (_, i) => ({
        value: String(max - i),
        label: unit + (max - i),
      }))}
      onChange={(v) => {
        if (v !== null) change(+v)
      }}
    />
  )
}

function FocusSelect({ value, change }: { value?: Focus[]; change: (v: Focus[]) => void }) {
  return (
    <MultiSelector
      label="Що особливо важливо"
      size="sm"
      width="100%"
      value={value ?? []}
      options={focuses}
      placeholder="За роллю персонажа"
      onChange={(v) => change(v as Focus[])}
    />
  )
}

function GroupEditor({
  form,
  items,
  change,
  b,
}: {
  form: Form
  items: SavedSet[]
  change: (form: Form) => void
  b: Build
}) {
  const { r, gear } = form,
    members = r.members!
  const savedGroups = [...new Set(items.flatMap((item) => (item.party ? [item.party.id] : [])))]
  function update(i: number, patch: Partial<Member>, reset = false) {
    const next = [...gear]
    if (reset) next[i] = undefined
    change({
      r: { ...r, members: members.map((m, n) => (n === i ? { ...m, ...patch } : m)) },
      gear: next,
    })
  }
  function add(item?: SavedSet) {
    if (members.length >= maxParty) return
    const member: Member = item?.party?.member ?? {
      job: item?.build.job ?? 92,
      level: item?.build.level ?? b.level,
    }
    const next = [...gear]
    next[members.length] = item
    change({ r: { ...r, members: [...members, member] }, gear: next })
  }
  function remove(i: number) {
    const next = [...gear]
    next.splice(i, 1)
    change({ r: { ...r, members: members.filter((_, n) => n !== i) }, gear: next })
  }
  return (
    <VStack gap={3}>
      <HStack hAlign="between" vAlign="center" wrap="wrap" gap={2}>
        <Text weight="semibold">
          Учасники · {members.length}/{maxParty}
        </Text>
        {!!savedGroups.length && (
          <Selector
            size="sm"
            width="12rem"
            label="Відкрити пачку"
            isLabelHidden
            hasClear
            value={null}
            placeholder="Відкрити пачку"
            options={savedGroups.map((id) => ({
              value: String(id),
              label: 'Пачка ' + id,
              description: items
                .filter((item) => item.party?.id === id)
                .map((item) => currentProfession(item.build))
                .join(', '),
            }))}
            onChange={(value) => {
              const saved = items
                .filter((item) => item.party?.id === Number(value))
                .sort((a, b) => a.party!.position - b.party!.position)
              if (saved.length)
                change({
                  r: {
                    members: saved.map((item) => item.party!.member),
                    goal: saved[0].party!.goal,
                    mode: 'fixed',
                    keep: false,
                  },
                  gear: saved,
                })
            }}
          />
        )}
      </HStack>
      <Text type="supporting" size="sm">
        Додай бійців і сапортів в один список. Усі отримають бафи, а вивчені ними вміння будуть доступні
        групі.
      </Text>
      {members.map((m, i) => {
        const n = i + 1
        const selected = gear[i]
        return (
          <VStack key={i} gap={1} xstyle={s.person}>
            <HStack gap={2} vAlign="center" wrap="wrap">
              <Text xstyle={s.priorityIndex} weight="semibold">
                {n}
              </Text>
              <VStack xstyle={s.personJob}>
                <Selector
                  label={'Професія учасника ' + n}
                  value={String(m.job)}
                  options={jobs.map((job) =>
                    job.value === String(m.job)
                      ? {
                          ...job,
                          label: currentProfession({ ...m, training: selected?.build.training }),
                          description: profession(m.job) + ' → ' + db.classes[m.job].name,
                        }
                      : job,
                  )}
                  isLabelHidden
                  width="100%"
                  size="sm"
                  hasSearch
                  searchPlaceholder="Професія"
                  onChange={(v) => {
                    if (v) update(i, { job: +v, role: undefined }, true)
                  }}
                />
              </VStack>
              <NumberChoice
                label={'Рівень учасника ' + n}
                n={m.level}
                min={1}
                max={80}
                unit="Рів. "
                hidden
                width="7.5rem"
                change={(level) => update(i, { level })}
              />
              <VStack xstyle={s.personRole}>
                <Selector
                  label={'Роль учасника ' + n}
                  value={m.role ?? roleFor(m.job)}
                  options={roles}
                  isLabelHidden
                  size="sm"
                  width="100%"
                  onChange={(v) => update(i, { role: v as Role })}
                />
              </VStack>
              <IconButton
                label={'Прибрати учасника ' + n}
                size="sm"
                variant="ghost"
                icon={<Icon icon={X} />}
                isDisabled={members.length === 1}
                onClick={() => remove(i)}
              />
            </HStack>
            <Collapsible
              defaultIsOpen={false}
              chevronPosition="start"
              trigger={
                <Text size="sm" type="supporting" xstyle={s.tiny}>
                  {selected
                    ? (selected.build.training ? 'З гри · «' : 'З набору «') + selected.name + '»'
                    : i === 0 && m.job === b.job
                      ? 'Поточне спорядження'
                      : 'Приклад спорядження'}
                  {' · '}Пріоритет ×{m.weight ?? 1}
                  {m.free !== undefined ? ' · Бафи ' + m.free : ''}
                  {m.music !== undefined ? ' · Музика ' + m.music : ''}
                  {!!m.focus?.length && ' · ' + m.focus.map((k) => focusNames[k]).join(', ')}
                </Text>
              }
            >
              <VStack gap={2} xstyle={s.inset}>
                <HStack wrap="wrap" gap={2}>
                  <NumberChoice
                    label="Пріоритет"
                    n={m.weight ?? 1}
                    min={1}
                    max={3}
                    unit="×"
                    width="8rem"
                    change={(weight) => update(i, { weight })}
                  />
                  <NumberChoice
                    label="Вільні бафи"
                    n={m.free ?? r.free ?? 24}
                    max={24}
                    width="8rem"
                    change={(free) => update(i, { free })}
                  />
                  <NumberChoice
                    label="Музика"
                    n={m.music ?? r.music ?? 12}
                    max={12}
                    width="7rem"
                    change={(music) => update(i, { music })}
                  />
                </HStack>
                <FocusSelect value={m.focus} change={(focus) => update(i, { focus })} />
                <Text type="supporting" size="sm">
                  Більший пріоритет дає потребам цього учасника більшу вагу у спільному виборі.
                </Text>
              </VStack>
            </Collapsible>
          </VStack>
        )
      })}
      {members.length < maxParty && (
        <HStack gap={2} wrap="wrap" vAlign="center">
          <Button label="Додати персонажа" size="sm" icon={<Icon icon={Plus} />} onClick={() => add()} />
          {!!items.length && (
            <Selector
              label="Додати з набору"
              size="sm"
              isLabelHidden
              hasClear
              value={null}
              hasSearch
              width="13rem"
              placeholder="Додати з набору"
              searchPlaceholder="Назва набору"
              options={items.map((item) => ({
                value: String(item.id),
                label: item.name || setTitle(item.build),
                description: battleText(item.build),
              }))}
              onChange={(v) => {
                if (v) add(items.find((item) => item.id === +v))
              }}
            />
          )}
        </HStack>
      )}
    </VStack>
  )
}

export function AdvisorForm({
  b,
  roster,
  form,
  items,
  change,
}: {
  b: Build
  roster: Supporter[]
  form: Form
  items: SavedSet[]
  change: (next: Form) => void
}) {
  const { r } = form,
    party = !!r.members
  const search = r.mode === 'search'
  const team = r.team ?? []
  const patch = (p: Partial<Request>) => change({ ...form, r: { ...r, ...p } })
  const hero = { job: r.job ?? b.job, level: r.level ?? b.level }
  const limit = Math.min(4, 9 - (r.members?.length ?? 1))
  const active = slots(b)
  return (
    <VStack gap={3}>
      {party ? (
        <>
          <Selector
            label="Мета пачки"
            size="sm"
            width="100%"
            value={r.goal ?? 'balanced'}
            onChange={(v) => patch({ goal: v === 'dps' ? 'dps' : 'balanced' })}
            options={[
              {
                value: 'balanced',
                label: 'Баланс ролей',
                description: 'Шкода, захист танка й підтримка',
              },
              {
                value: 'dps',
                label: 'Максимум DPS',
                description: 'Сумарна шкода бійців, за рівності — користь для решти групи',
              },
            ]}
          />
          <GroupEditor b={b} items={items} form={form} change={change} />
        </>
      ) : (
        <VStack gap={2}>
          <HStack hAlign="between" vAlign="center" gap={2} wrap="wrap">
            <VStack gap={1} xstyle={s.search}>
              <Text weight="semibold">{memberText(hero)}</Text>
              <Text type="supporting" size="sm">
                {hero.job === b.job ? battleText(b) : 'Приклад спорядження за професією та рівнем'}
              </Text>
            </VStack>
            <Selector
              label="Мета"
              size="sm"
              width="12rem"
              value={r.role ?? roleFor(hero.job)}
              options={roles}
              onChange={(v) => patch({ role: v as Role })}
            />
          </HStack>
          <Text type="supporting" size="sm">
            {slotText(b)}
          </Text>
        </VStack>
      )}
      {limit > 0 && (
        <Switch
          label={party ? 'Добрати сапортів на вільні місця' : 'Підібрати склад сапортів'}
          value={search}
          size="sm"
          onChange={(enabled) =>
            patch({
              mode: enabled ? 'search' : 'fixed',
              limit: enabled ? limit : undefined,
              team: enabled || party ? [] : roster,
              healer: undefined,
              buffer: undefined,
              candidates: undefined,
            })
          }
        />
      )}
      {search && limit > 0 && (
        <VStack gap={2}>
          <HStack wrap="wrap" gap={3} vAlign="center">
            <NumberChoice
              label={party ? 'Добрати до' : 'Сапортів до'}
              n={Math.min(r.limit ?? 4, limit)}
              min={1}
              max={limit}
              width="8rem"
              change={(limit) => patch({ limit })}
            />
            <NumberChoice
              label="Їхній рівень"
              n={r.supportLevel ?? 80}
              min={1}
              max={80}
              width="8rem"
              change={(supportLevel) => patch({ supportLevel })}
            />
            <VStack gap={2}>
              <Switch
                label="Один хіл"
                size="sm"
                value={r.healer ?? false}
                onChange={(healer) => patch({ healer })}
              />
              <Switch
                label="Один бафер"
                size="sm"
                value={r.buffer ?? false}
                onChange={(buffer) => patch({ buffer })}
              />
            </VStack>
          </HStack>
          <Text size="sm" type="supporting">
            Хіли — бішоп, ЕЕ, ШЕ. Бафери — варк, ПП, овер. За замовчуванням порівнюю також СвС, БД, кота
            й коня.
          </Text>
        </VStack>
      )}
      {!party && (!search || team.length > 0) && (
        <VStack gap={2}>
          <Text size="sm" weight="semibold">
            {search ? 'Обов’язкові сапорти' : 'Доступні сапорти'}
          </Text>
          <SupportFilter roster={team} onChange={(team) => patch({ team })} />
          {!!team.length && <SupportLevels roster={team} onChange={(team) => patch({ team })} />}
        </VStack>
      )}
      <Switch
        label={
          party ? 'Зберегти активні ефекти з наборів' : 'Залишити активні бафи й заповнити вільні місця'
        }
        value={!!r.keep}
        size="sm"
        onChange={(keep) => patch({ keep })}
      />
      <Collapsible
        defaultIsOpen={false}
        trigger={
          <Text size="sm" weight="semibold" xstyle={s.tiny}>
            Пріоритети, вільні місця та власні вміння
          </Text>
        }
      >
        <VStack gap={3} xstyle={s.inset}>
          <HStack gap={3} wrap="wrap">
            <NumberChoice
              label="Додати бафів"
              width="9rem"
              n={r.free ?? (r.keep && !party ? active.max - active.used : 24)}
              max={24}
              change={(free) => patch({ free })}
            />
            <NumberChoice
              label="Додати ритмів"
              width="9rem"
              n={r.music ?? (r.keep && !party ? 12 - active.music : 12)}
              max={12}
              change={(music) => patch({ music })}
            />
          </HStack>
          <FocusSelect value={r.focus} change={(focus) => patch({ focus })} />
          <Switch
            label="Додати власні вміння"
            description="Включає перемикачі та ситуативні ефекти на кшталт Snipe."
            value={!!r.self}
            size="sm"
            onChange={(self) => patch({ self })}
          />
        </VStack>
      </Collapsible>
      {search && limit > 0 && (
        <Collapsible
          defaultIsOpen={false}
          trigger={
            <Text size="sm" weight="semibold" xstyle={s.tiny}>
              Обмежити вибір сапортів{r.candidates?.length ? ' · ' + r.candidates.length : ''}
            </Text>
          }
        >
          <VStack gap={2} xstyle={s.inset}>
            {!party && !team.length && (
              <>
                <Text size="sm">Обов’язкові сапорти</Text>
                <SupportFilter roster={team} onChange={(team) => patch({ team })} />
              </>
            )}
            <Text size="sm">Кандидати на решту місць</Text>
            <SupportFilter
              roster={r.candidates ?? []}
              onChange={(c) => patch({ candidates: c.length ? c : undefined })}
            />
            {!!r.candidates?.length && (
              <SupportLevels
                roster={r.candidates}
                onChange={(c) => patch({ candidates: c.length ? c : undefined })}
              />
            )}
            {!!roster.length && (
              <Button
                label="Обрати серед моїх сапортів"
                size="sm"
                onClick={() => patch({ candidates: roster })}
              />
            )}
          </VStack>
        </Collapsible>
      )}
    </VStack>
  )
}
