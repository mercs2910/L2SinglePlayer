import { useEffect } from 'react'
import { HStack, VStack } from '@astryxdesign/core/Layout'
import { Selector } from '@astryxdesign/core/Selector'
import { Text } from '@astryxdesign/core/Text'
import {
  calculate,
  normalize,
  restoreSupporters,
  tankCycle,
  type Build,
  type Supporter,
} from './engine.ts'
import { roleNames, type Request } from './advisor.ts'
import { readCode } from './advisor-request.ts'
import { memberText, type Report } from './advisor-report.ts'
import { isFighter } from './party-advisor.ts'
import { rosterText } from './sets.ts'
import { fmt } from './format.ts'
import { s } from './styles.ts'

export type CalculatorState = { build: Build; pin: Build | null; roster: Supporter[] }
export type ChatBuild = {
  request: Request
  report: Report
  variant: number
  index: number
  drafts: Record<string, CalculatorState>
}

// Only the bundled, inert data block contains precomputed results. A URL or
// pasted chat response can still submit only a validated preview request.
export function readChatBuild(): ChatBuild | null {
  const raw = document.getElementById('aden-chat')?.textContent
  if (!raw || raw === 'null') return null
  const { code, report }: { code: string; report: Report } = JSON.parse(raw)
  const request = readCode(code)
  if (report.party !== !!request.members || !report.variants.length || report.variants.length > 3)
    throw new Error('Невірний план')
  for (const plan of report.variants) {
    if (!plan.characters.length || plan.characters.length > (report.party ? 9 : 1))
      throw new Error('Невірний склад')
    for (const { member, result } of plan.characters) {
      const b = normalize(result.build)
      const dps = calculate(b).dps
      if (
        b.job !== member.job ||
        b.level !== member.level ||
        !Number.isFinite(dps) ||
        Math.abs(dps - result.dps) > 0.00001 ||
        JSON.stringify(b.buffOrder) !== JSON.stringify(result.build.buffOrder)
      )
        throw new Error('Білд не відповідає даним калькулятора')
    }
  }
  return { request, report, variant: 0, index: 0, drafts: {} }
}
export function chatState(chat: ChatBuild): CalculatorState {
  const result = chat.report.variants[chat.variant].characters[chat.index].result
  return { build: normalize(result.build), roster: restoreSupporters(result.roster), pin: null }
}

export function ChatHeader({
  chat,
  current,
  select,
}: {
  chat: ChatBuild
  current: CalculatorState
  select: (variant: number, index: number) => void
}) {
  const { report, variant, index, drafts } = chat
  const plan = report.variants[variant]
  const supports = rosterText(plan.extra)
  const title =
    (report.party ? 'Пачка · ' + plan.characters.length + ' · ' : '') +
    memberText(current.build) +
    ' — Aden DPS'
  useEffect(() => {
    document.title = title
  }, [title])
  const character = (i: number) =>
    i === index ? current.build : (drafts[variant + '-' + i]?.build ?? plan.characters[i].result.build)
  let total = 0,
    count = 0
  if (report.party) {
    for (const [i, c] of plan.characters
      .slice(0, plan.characters.length - plan.extra.length)
      .entries()) {
      if (!isFighter(c.role)) continue
      const b = character(i)
      const dps = calculate(b).dps
      total += tankCycle(b, dps)?.average ?? dps
      count++
    }
  }
  return (
    <HStack xstyle={s.pin} hAlign="between" vAlign="center" gap={2} wrap="wrap">
      <VStack gap={1} xstyle={s.search}>
        <Text weight="semibold">
          {report.party
            ? 'Пачка з чату · ' + plan.characters.length
            : 'Білд із чату · ' + memberText(current.build)}
          {count > 0 && ' · ' + fmt(total, 1) + ' DPS бійців'}
        </Text>
        <Text size="sm" type="supporting">
          {report.party && (chat.request.goal === 'dps' ? 'Максимум DPS' : 'Баланс ролей')}
          {plan.extra.length > 0 && (report.party ? ' · Додано ' + supports : supports)}
        </Text>
      </VStack>
      {report.party && (
        <Selector
          label="Персонаж із пачки"
          isLabelHidden
          width="min(100%, 19rem)"
          size="sm"
          value={String(index)}
          options={plan.characters.map((c, i) => ({
            value: String(i),
            label: i + 1 + '. ' + memberText(character(i)) + ' · ' + roleNames[c.role],
          }))}
          onChange={(value) => {
            if (value !== null) select(variant, Number(value))
          }}
        />
      )}
    </HStack>
  )
}
