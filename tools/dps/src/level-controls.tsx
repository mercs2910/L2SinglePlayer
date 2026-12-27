import { useState } from 'react'
import { Button } from '@astryxdesign/core/Button'
import { Icon } from '@astryxdesign/core/Icon'
import { IconButton } from '@astryxdesign/core/IconButton'
import { HStack, VStack } from '@astryxdesign/core/Layout'
import { Selector } from '@astryxdesign/core/Selector'
import { Switch } from '@astryxdesign/core/Switch'
import { Text } from '@astryxdesign/core/Text'
import { TextInput } from '@astryxdesign/core/TextInput'
import { ChevronDown, ChevronUp, RotateCcw, UsersRound, Link2 } from 'lucide-react'
import { actualClass, calculate, db, lineage } from './engine.ts'
import { roleFor } from './advisor.ts'
import { equipmentText, sameEquipment } from './equipment.ts'
import { currentProfession, memberText, numberedProfession, signed } from './format.ts'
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
    groups.push({
      value: String(i),
      label: numberedProfession(p, i, players) + ' ' + p.level,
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

function Changes({
  preview,
  index,
  players,
}: {
  preview: LevelPreview
  index: number
  players: LevelSource['players']
}) {
  const [expanded, expand] = useState(false)
  const after = preview.report.variants[0].characters[index].result.build
  const { delta, changes } = levelChanges(preview.previous[index], after)
  const penalty = calculate(after).penalty
  const promotions = new Set<string>()
  players.forEach((player, i) => {
    const before = preview.previousPlayers[i]
    if (before && actualClass(before) !== actualClass(player))
      promotions.add(currentProfession(before) + ' → ' + currentProfession(player))
  })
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
      {promotions.size > 0 && (
        <Text size="sm" xstyle={s.gold}>
          {[...promotions].join(' · ')}
        </Text>
      )}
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

function LevelStepper({
  low,
  high,
  update,
  reset,
}: {
  low: number
  high: number
  update: (move: (level: number) => number) => void
  reset?: () => void
}) {
  return (
    <HStack gap={1} vAlign="center">
      <Button
        label="−1"
        aria-label="Знизити рівень на 1"
        tooltip="Знизити рівень на 1"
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
      <Button
        label="+1"
        aria-label="Підвищити рівень на 1"
        tooltip="Підвищити рівень на 1"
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
        isDisabled={!reset}
        onClick={reset}
      />
    </HStack>
  )
}

type Props = {
  current: LevelSource
  manual?: {
    initialLevel?: number
    setLevel: (level: number) => void
    party: () => void
    openLink: (text: string) => void
  }
  preview?: LevelPreview
  index: number
  change: (preview: LevelPreview | null) => void
}
export function LevelControls({ current, preview, index, change, manual }: Props) {
  const [scope, setScope] = useState('all')
  const [error, warn] = useState('')
  const [text, write] = useState<string | null>(null)
  const { players, builds } = current
  const standalone = players.length === 1 ? manual : undefined
  function submit() {
    if (!text || !manual) return
    try {
      manual.openLink(text)
      write(null)
      warn('')
    } catch (e) {
      warn((e as Error).message)
    }
  }

  const choices = groups(current)
  const selected = choices.find((o) => o.value === scope) ?? choices[0]
  const levels = selected.indices.map((i) => players[i].level)
  const low = Math.min(...levels),
    high = Math.max(...levels)
  function update(move: (level: number) => number, autoGear = preview?.autoGear ?? true) {
    if (standalone) {
      standalone.setLevel(move(players[0].level))
      return
    }
    const next = players.map((p, i) => (selected.indices.includes(i) ? move(p.level) : p.level))
    try {
      const result = previewLevels(preview?.source ?? current, next, builds, autoGear, players)
      warn('')
      change(result)
    } catch (e) {
      warn((e as Error).message)
    }
  }
  function reset() {
    warn('')
    if (standalone?.initialLevel) standalone.setLevel(standalone.initialLevel)
    else change(null)
  }
  const canReset = preview || (standalone?.initialLevel && standalone.initialLevel !== low)
  return (
    <VStack gap={2} xstyle={s.levelBar}>
      <HStack wrap="wrap" gap={3} vAlign="start">
        <Text weight="semibold" xstyle={[s.gold, s.levelHeading]}>
          {players.length > 1 ? 'Рівень пачки' : 'Рівень персонажа'}
        </Text>
        {players.length > 1 && (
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
        )}
        <LevelStepper low={low} high={high} update={update} reset={canReset ? reset : undefined} />
        {preview ? (
          <Changes preview={preview} index={index} players={players} />
        ) : (
          <Text type="supporting" size="sm" xstyle={[s.tiny, s.search, s.levelHeading]}>
            {standalone
              ? memberText(players[0])
              : 'Бафи, професії та спорядження зміняться разом із рівнем'}
          </Text>
        )}
        {manual && (
          <HStack gap={2} wrap="wrap">
            <Button
              size="sm"
              label="Вставити посилання"
              icon={<Icon icon={Link2} />}
              onClick={() => {
                warn('')
                write(text === null ? '' : null)
              }}
            />
            <Button
              size="sm"
              label="Зібрати пачку"
              icon={<Icon icon={UsersRound} />}
              onClick={manual.party}
            />
          </HStack>
        )}
      </HStack>
      {manual && text !== null && (
        <HStack gap={2} vAlign="center" wrap="wrap">
          <VStack xstyle={s.search}>
            <TextInput
              size="sm"
              label="Посилання на білд"
              isLabelHidden
              placeholder="Повне посилання з чату або ADEN1"
              width="100%"
              hasAutoFocus
              value={text}
              onChange={(v) => {
                write(v)
                warn('')
              }}
              onEnter={submit}
              onKeyDown={(e) => {
                if (e.key === 'Escape') {
                  write(null)
                  warn('')
                }
              }}
            />
          </VStack>
          <Button
            label="Відкрити білд"
            size="sm"
            variant="primary"
            isDisabled={!text.trim()}
            onClick={submit}
          />
        </HStack>
      )}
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
