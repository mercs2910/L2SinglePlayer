import { useState } from 'react'
import { Button } from '@astryxdesign/core/Button'
import { Icon } from '@astryxdesign/core/Icon'
import { IconButton } from '@astryxdesign/core/IconButton'
import { HStack, VStack } from '@astryxdesign/core/Layout'
import { Selector } from '@astryxdesign/core/Selector'
import { Switch } from '@astryxdesign/core/Switch'
import { Text } from '@astryxdesign/core/Text'
import { ChevronDown, ChevronUp, RotateCcw } from 'lucide-react'
import { calculate, db, lineage } from './engine.ts'
import { roleFor } from './advisor.ts'
import { equipmentText, sameEquipment } from './equipment.ts'
import { memberText } from './advisor-report.ts'
import { signed } from './format.ts'
import { levelChanges, previewLevels, type LevelPreview, type LevelSource } from './level-preview.ts'
import { s } from './styles.ts'

const max = db.limits.MaximumPlayerLevel
const options = Array.from({ length: max }, (_, i) => ({
  value: String(max - i),
  label: 'Рів. ' + (max - i),
}))
const archerJobs = new Set([92, 102, 109].flatMap((job) => lineage(job).slice(2)))
function groups({ players, request }: LevelSource) {
  const indices = players.map((_, i) => i)
  const groups = [{ value: 'all', label: players.length === 2 ? 'Обидва разом' : 'Усі разом', indices }]
  const archers = indices.filter((i) => archerJobs.has(players[i].job))
  if (archers.length > 1 && archers.length < indices.length)
    groups.push({ value: 'archers', label: 'Усі лучники', indices: archers })
  const supports = indices.filter((i) => {
    if (!request.members) return i > 0
    const role = request.members[i]?.role ?? roleFor(players[i].job)
    return role === 'support' || role === 'healer'
  })
  if (supports.length > 1 && supports.length < players.length)
    groups.push({ value: 'team', label: 'Усі сапорти', indices: supports })
  for (const [i, p] of players.entries()) {
    const repeated = players.some((m, n) => n !== i && m.job === p.job)
    groups.push({
      value: String(i),
      label: (repeated ? i + 1 + '. ' : '') + memberText(p),
      indices: [i],
    })
  }
  return groups
}

function EquipmentChanges({
  preview,
  index,
  toggle,
}: {
  preview: LevelPreview
  index: number
  toggle: (value: boolean) => void
}) {
  const { source, report, autoGear } = preview
  const actors = report.variants[0].characters
  const changed = actors.map((c, i) => !sameEquipment(source.equipment[i], c.result.build))
  const first = changed.indexOf(true)
  if (autoGear && first < 0) return null
  const seat = changed[index] || first < 0 ? index : first
  const before = source.equipment[seat]
  const after = actors[seat].result.build
  const removed = before.jewelry.filter((id) => !after.jewelry.includes(id))
  return (
    <HStack wrap="wrap" gap={2} vAlign="center">
      <Switch size="sm" label="Спорядження за рівнем" value={autoGear} onChange={toggle} />
      <Text size="sm" type="supporting" xstyle={s.tiny}>
        {seat !== index && seat + 1 + '. ' + memberText(after) + ' · '}
        {equipmentText(after, preview.previous[seat])}
        {removed.length > 0 && ' · Знято ' + removed.map((id) => db.jewels[id].name).join(', ')}
      </Text>
    </HStack>
  )
}

function Changes({ preview, index }: { preview: LevelPreview; index: number }) {
  const [expanded, expand] = useState(false)
  const after = preview.report.variants[0].characters[index].result.build
  const { delta, changes } = levelChanges(preview.previous[index], after)
  const penalty = calculate(after).penalty
  return (
    <VStack gap={1} xstyle={s.search}>
      <HStack gap={2} wrap="wrap" vAlign="center">
        <Text
          size="sm"
          weight="semibold"
          xstyle={delta > 0.049 ? s.up : delta < -0.049 ? s.down : s.muted}
        >
          {Math.abs(delta) < 0.05 ? 'DPS без змін' : signed(delta) + ' DPS'}
        </Text>
        {changes.length <= 2 ? (
          <Text size="sm" type="supporting" xstyle={s.tiny}>
            {changes.join(' · ') || 'Бафи без змін'}
          </Text>
        ) : (
          <Button
            variant="ghost"
            size="sm"
            label={(expanded ? 'Сховати зміни' : 'Зміни бафів') + ' · ' + changes.length}
            icon={<Icon icon={expanded ? ChevronUp : ChevronDown} />}
            onClick={() => expand(!expanded)}
          />
        )}
        {penalty && (
          <Text size="sm" xstyle={s.gold}>
            Діє штраф за ранг спорядження
          </Text>
        )}
      </HStack>
      {expanded && changes.length > 2 && (
        <Text size="sm" type="supporting" xstyle={s.tiny}>
          {changes.join(' · ')}
        </Text>
      )}
      {preview.skipped.length > 0 && (
        <Text size="sm" xstyle={s.gold}>
          Поки недоступно · {preview.skipped.map((id) => db.effects[id].name).join(', ')}
        </Text>
      )}
    </VStack>
  )
}

type Props = {
  current: LevelSource
  preview?: LevelPreview
  index: number
  change: (preview: LevelPreview | null) => void
}
export function LevelControls({ current, preview, index, change }: Props) {
  const [scope, setScope] = useState('all')
  const [error, warn] = useState('')
  const { players, builds } = current
  const choices = groups(current)
  const selected = choices.find((o) => o.value === scope) ?? choices[0]
  const levels = selected.indices.map((i) => players[i].level)
  const low = Math.min(...levels),
    high = Math.max(...levels)
  function update(move: (level: number) => number, autoGear = preview?.autoGear ?? true) {
    const next = players.map((p, i) => (selected.indices.includes(i) ? move(p.level) : p.level))
    try {
      const result = previewLevels(preview?.source ?? current, next, builds, autoGear)
      warn('')
      change(result)
    } catch (e) {
      warn((e as Error).message)
    }
  }
  if (players.length < 2) return null
  return (
    <VStack gap={1}>
      <HStack wrap="wrap" gap={2} vAlign="center">
        <Text size="sm" weight="semibold">
          Перерахунок бафів
        </Text>
        <Selector
          label="Кому змінити рівень"
          isLabelHidden
          size="sm"
          width="min(100%, 13rem)"
          value={selected.value}
          options={choices.map(({ value, label }) => ({ value, label }))}
          onChange={(value) => {
            if (value !== null) {
              setScope(value)
              warn('')
            }
          }}
        />
        <HStack gap={1} vAlign="center">
          <IconButton
            label="Знизити рівень на 1"
            icon={<Icon icon={ChevronDown} />}
            size="sm"
            isDisabled={low <= 1}
            onClick={() => update((level) => level - 1)}
          />
          <Selector
            label="Встановити рівень"
            size="sm"
            width="7.75rem"
            isLabelHidden
            hasSearch
            searchPlaceholder="Рівень"
            emptySearchText={'Введи число від 1 до ' + max}
            options={options}
            value={low === high ? String(low) : undefined}
            placeholder={low + '–' + high}
            onChange={(v) => {
              if (v !== null) update(() => Number(v))
            }}
          />
          <IconButton
            label="Підвищити рівень на 1"
            icon={<Icon icon={ChevronUp} />}
            size="sm"
            isDisabled={high >= max}
            onClick={() => update((level) => level + 1)}
          />
          <IconButton
            label="Повернути початковий білд"
            icon={<Icon icon={RotateCcw} />}
            size="sm"
            variant="ghost"
            isDisabled={!preview}
            onClick={() => {
              warn('')
              change(null)
            }}
          />
        </HStack>
        {preview ? (
          <Changes preview={preview} index={index} />
        ) : (
          <Text type="supporting" size="sm" xstyle={s.tiny}>
            Склад збережеться, спорядження підлаштується під рівень
          </Text>
        )}
      </HStack>
      {preview && (
        <EquipmentChanges
          preview={preview}
          index={index}
          toggle={(value) => update((level) => level, value)}
        />
      )}
      {error && (
        <Text size="sm" xstyle={s.down}>
          {error}
        </Text>
      )}
    </VStack>
  )
}
