import * as stylex from '@stylexjs/stylex'
import { MultiSelector } from '@astryxdesign/core/MultiSelector'
import { IconButton } from '@astryxdesign/core/IconButton'
import { Button } from '@astryxdesign/core/Button'
import { HStack, VStack } from '@astryxdesign/core/Layout'
import { Text } from '@astryxdesign/core/Text'
import { UsersRound, X } from 'lucide-react'
import { db, supportJobs, type Supporter, type SupportPool } from './engine.ts'
import { profession, currentProfession, numberedProfession } from './format.ts'
import { s } from './styles.ts'

const { classes, limits } = db
const aliases = new Map([
  [116, 'Варк'],
  [97, 'Бішоп'],
  [98, 'ПП'],
  [112, 'ШЕ'],
  [105, 'ЕЕ'],
  [115, 'Овер'],
  [107, 'БД'],
  [100, 'СвС'],
  [96, 'Кіт'],
  [104, 'Кінь'],
  [90, 'Паладин'],
  [91, 'ДА'],
  [99, 'ТК'],
  [106, 'ШК'],
  [117, 'Спойлер'],
  [118, 'Коваль'],
])
const shortName = (job: number) => aliases.get(job) ?? profession(job)
const jobs = [...aliases.keys(), ...supportJobs.filter((job) => !aliases.has(job))]
const options = jobs.map((job) => ({
  value: String(job),
  label: [aliases.get(job), profession(job), classes[job].name].filter(Boolean).join(' · '),
}))
const levels = Array.from({ length: limits.MaximumPlayerLevel }, (_, i) => limits.MaximumPlayerLevel - i)

export function sourceLabel(buff: SupportPool[number], roster: Supporter[]) {
  return Object.entries(buff.sources)
    .sort((a, b) => b[1] - a[1])
    .map(([job, rank]) => {
      const member = roster.find((s) => s.job === +job)
      const name = member && member.level < 40 ? currentProfession(member) : shortName(+job)
      return name + ' · рів. ' + rank
    })
    .join(' / ')
}

type Props = { roster: Supporter[]; onChange: (next: Supporter[]) => void }

export function SupportFilter({ roster, onChange }: Props) {
  return (
    <MultiSelector
      label="Сапорти"
      isLabelHidden
      placeholder="Усі сапорти"
      startIcon={<UsersRound size={17} />}
      options={options}
      hasSearch
      searchPlaceholder="Назва професії"
      emptySearchText="Такої професії немає"
      value={roster.map(({ job }) => String(job))}
      formatValue={(items) => 'Сапорти · ' + items.length}
      onChange={(values) =>
        onChange(
          values.map(
            (value) =>
              roster.find((s) => s.job === +value) ?? {
                job: +value,
                level: limits.MaximumPlayerLevel,
              },
          ),
        )
      }
      renderOption={({ value }) => (
        <VStack gap={0}>
          <Text size="sm" weight="semibold">
            {aliases.has(+value) && shortName(+value) + ' · '}
            {profession(+value)}
          </Text>
          <Text type="supporting" size="sm">
            {classes[+value].name}
          </Text>
        </VStack>
      )}
      width="100%"
    />
  )
}

export function SupportLevels({ roster, onChange }: Props) {
  return (
    <HStack gap={2} wrap="wrap" vAlign="center">
      {roster.map((member, i) => {
        const name = numberedProfession(member, i, roster)
        return (
          <HStack key={member.job} xstyle={s.supporter} gap={2} vAlign="center">
            <Text size="sm" weight="semibold">
              {name}
            </Text>
            <select
              aria-label={'Рівень сапорта ' + name}
              title={profession(member.job) + ' → ' + classes[member.job].name}
              {...stylex.props(s.rank)}
              value={member.level}
              onChange={(event) =>
                onChange(
                  roster.map((item) =>
                    item === member ? { ...item, level: +event.target.value } : item,
                  ),
                )
              }
            >
              {levels.map((level) => (
                <option value={level} key={level}>
                  Рів. {level}
                </option>
              ))}
            </select>
            <IconButton
              label={'Прибрати ' + name}
              icon={<X size={15} />}
              size="sm"
              variant="ghost"
              onClick={() => onChange(roster.filter((item) => item !== member))}
            />
          </HStack>
        )
      })}
      <Button size="sm" variant="ghost" label="Усі сапорти" onClick={() => onChange([])} />
    </HStack>
  )
}
