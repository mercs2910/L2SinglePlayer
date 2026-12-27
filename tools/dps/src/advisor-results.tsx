import { useState } from 'react'
import { Collapsible } from '@astryxdesign/core/Collapsible'
import { Text } from '@astryxdesign/core/Text'
import { HStack, VStack } from '@astryxdesign/core/Layout'
import { Button } from '@astryxdesign/core/Button'
import { List, ListItem } from '@astryxdesign/core/List'
import { Selector } from '@astryxdesign/core/Selector'
import { db, type Build } from './engine.ts'
import { roleNames, type Priority } from './advisor.ts'
import {
  actionSummary,
  removalLines,
  battleText,
  fighterSummary,
  memberText,
  roleHint,
  skillDetail,
  slotText,
  variantText,
  type Report,
} from './advisor-report.ts'
import { splitCasts, type PartyPlan } from './party-advisor.ts'
import { fmt } from './format.ts'
import { SkillIcon } from './slots.tsx'
import { s } from './styles.ts'

function Effects({ rows, b }: { rows: Priority[]; b: Build }) {
  const [details, open] = useState(0)
  return rows.length ? (
    <List density="compact" hasDividers edge="flush">
      {rows.map((p, i) => (
        <ListItem
          key={p.id}
          itemKey={p.id}
          startContent={
            <HStack gap={2} vAlign="center">
              <Text xstyle={[s.priorityIndex, i < 3 && s.gold]} weight="semibold">
                {i + 1}
              </Text>
              <SkillIcon id={p.id} />
            </HStack>
          }
          onClick={() => open(details === p.id ? 0 : p.id)}
          label={
            <Text weight="semibold" xstyle={[s.tiny, i < 3 && s.gold]}>
              {db.effects[p.id].name} · {p.rank}
            </Text>
          }
          description={
            <VStack gap={1}>
              <Text size="sm" type="supporting" xstyle={s.tiny}>
                {p.source}
                {p.reason && ' · ' + p.reason}
              </Text>
              {details === p.id && (
                <Text size="sm" xstyle={s.tiny}>
                  {skillDetail(b, p.id, p.rank)}
                </Text>
              )}
            </VStack>
          }
        />
      ))}
    </List>
  ) : (
    <Text type="supporting">Додаткові бафи не потрібні або для них немає вільних місць.</Text>
  )
}

export function PartyInstructions({ plan, index }: { plan: PartyPlan; index?: number }) {
  if (!plan.actions) return null
  return (
    <VStack gap={1}>
      <Text type="supporting" size="sm">
        {actionSummary(plan)}
      </Text>
      {removalLines(plan, index).map((line) => (
        <Text key={line} weight="semibold" xstyle={s.gold} size="sm">
          {line}
        </Text>
      ))}
    </VStack>
  )
}

export function AdvisorResults({
  report,
  variant,
  change,
  index,
  select,
}: {
  report: Report
  variant: number
  change: (i: number) => void
  index: number
  select: (i: number) => void
}) {
  const [view, setView] = useState<'all' | 'personal' | 'shared'>(report.party ? 'shared' : 'all')
  const { party, variants, conditions, compared } = report
  const plan = variants[variant]
  const damage = party && fighterSummary(plan)
  const { member, result, role } = plan.characters[index]
  const ids = new Set(plan.common.map((p) => p.id))
  const shared = plan.common.map((p) => ({
    ...p,
    reason: [
      p.dpsGain && p.dpsGain > 0.05 ? '+' + fmt(p.dpsGain, 1) + ' DPS бійців' : '',
      p.removeFrom?.length ? 'Потім зняти · №' + p.removeFrom.join(', №') : '',
    ]
      .filter(Boolean)
      .join(' · '),
    locked: false,
  }))
  const individual = splitCasts(plan, index)
  const all = result.priorities.map((p) =>
    ids.has(p.id) ? { ...p, reason: 'На всіх · ' + p.reason } : p,
  )
  const buffTip = (i: number) => {
    const alt = variants[i].characters[0].result
    const unique = alt.priorities.find((p) => db.effects[p.id].group === 'MULTI_BUFF')
    return unique ? db.effects[unique.id].name : ''
  }
  return (
    <VStack gap={3}>
      <HStack vAlign="center" hAlign="between" gap={2} wrap="wrap">
        <Text weight="semibold">
          {party ? 'Пачка · ' + plan.characters.length : memberText(member) + ' · ' + roleNames[role]}
        </Text>
        <Text size="sm" type="supporting">
          Перевірено складів · {compared}
        </Text>
      </HStack>
      {!!conditions.length && (
        <Text type="supporting" size="sm" xstyle={s.tiny}>
          {conditions.join(' · ')}
        </Text>
      )}
      {variants.length > 1 ? (
        <List density="compact" hasDividers edge="flush">
          {variants.map((p, i) => {
            const { group, rating } = variantText(p, party)
            return (
              <ListItem
                key={i}
                itemKey={i}
                isSelected={variant === i}
                onClick={() => change(i)}
                label={
                  <Text weight="semibold" xstyle={[s.tiny, i === variant && s.gold]}>
                    {i + 1}. {party && p.extra.length ? 'Додати · ' : ''}
                    {group}
                  </Text>
                }
                description={
                  <Text size="sm" type="supporting">
                    {[rating, buffTip(i)].filter(Boolean).join(' · ')}
                  </Text>
                }
              />
            )
          })}
        </List>
      ) : (
        (!party || plan.extra.length > 0) && (
          <Text weight="semibold" xstyle={s.gold}>
            {party ? 'Додати · ' : ''}
            {variantText(plan, party).group}
          </Text>
        )
      )}
      {party && (
        <>
          {damage && <Text weight="semibold">{damage}</Text>}
          <PartyInstructions plan={plan} index={view === 'shared' ? undefined : index} />
          <Text type="supporting" size="sm">
            {plan.characters.map(({ member }, n) => n + 1 + '. ' + memberText(member)).join(' · ')}
          </Text>
          <HStack gap={1} wrap="wrap">
            <Button
              label={'На всіх · ' + shared.length}
              size="sm"
              variant={view === 'shared' ? 'primary' : 'ghost'}
              onClick={() => setView('shared')}
            />
            <Button
              label="Окремо"
              size="sm"
              variant={view === 'personal' ? 'primary' : 'ghost'}
              onClick={() => setView('personal')}
            />
            <Button
              label="Весь білд"
              size="sm"
              variant={view === 'all' ? 'primary' : 'ghost'}
              onClick={() => setView('all')}
            />
          </HStack>
          <Selector
            label="Учасник для перегляду"
            isLabelHidden
            width="100%"
            size="sm"
            value={String(index)}
            options={plan.characters.map((c, n) => ({
              value: String(n),
              label: n + 1 + '. ' + memberText(c.member) + ' · ' + roleNames[c.role],
              description: slotText(c.result.build),
            }))}
            onChange={(v) => {
              select(Number(v))
              if (view === 'shared') setView('all')
            }}
          />
        </>
      )}
      {view === 'shared' ? (
        <Text type="supporting" size="sm">
          Спочатку наклади спільні бафи. Усі зберігають однакові ритми в музичних слотах.
          {!!plan.actions?.removals && ' Потім танк знімає із себе позначені ефекти.'} Наприкінці додай
          персональні бафи з «Окремо».
        </Text>
      ) : (
        <VStack gap={1}>
          <Text weight="semibold">{slotText(result.build)}</Text>
          <Text type="supporting" size="sm">
            {battleText(result.build)}
          </Text>
          <Text weight="semibold" xstyle={role === 'damage' ? s.up : s.muted}>
            {fmt(result.average, 1)} DPS у середньому
            {Math.abs(result.average - result.dps) > 0.05 &&
              ' · ' + fmt(result.dps, 1) + ' DPS під час дії всіх підсилень'}
          </Text>
          <Text type="supporting" size="sm">
            {roleHint[role]}
          </Text>
        </VStack>
      )}
      {plan.fighterDamage !== undefined ? (
        <Text type="supporting" size="sm">
          Склади впорядковано за сумарною шкодою бійців. За однакового DPS перевагу мають бафи, корисні
          решті пачки.
        </Text>
      ) : (
        variants.length > 1 &&
        (party || role !== 'damage') && (
          <Text type="supporting" size="sm">
            Бали показують, як склад відповідає потребам ролей. Фактичну отриману шкоду й обсяг лікування
            калькулятор не моделює.
          </Text>
        )
      )}
      {plan.notes.map((note) => (
        <Text key={note} size="sm" type="supporting">
          {note}
        </Text>
      ))}
      <VStack gap={1}>
        <Text weight="semibold">
          {view === 'shared'
            ? 'Спільні ефекти'
            : view === 'personal'
              ? 'Окремо для ' + memberText(member)
              : 'Від найважливішого'}
        </Text>
        <Text size="sm" type="supporting">
          Натисни на вміння, щоб побачити бонуси. №1 має найбільший пріоритет.
        </Text>
      </VStack>
      <Effects
        key={index + ':' + view + ':' + variant}
        b={result.build}
        rows={view === 'shared' ? shared : view === 'personal' ? individual : all}
      />
      <Collapsible
        defaultIsOpen={false}
        trigger={
          <Text size="sm" weight="semibold" xstyle={s.tiny}>
            Як працює підбір
          </Text>
        }
      >
        <VStack xstyle={s.inset} gap={2}>
          {damage && (
            <Text size="sm">
              DPS бійців показує суму для початкових ролей «Шкода» й «Виживання» до та після підбору.
              Збережені активні ефекти входять в обидві цифри.
            </Text>
          )}
          <Text size="sm">
            Калькулятор звіряє професії, рівні, заміни та вільні слоти. Ефекти додаються по черзі, потім
            порівнюються заміни. Це рекомендація, без гарантії абсолютного максимуму.
          </Text>
          <Text size="sm">
            Внесок у DPS — різниця при знятті одного бафа з готового білда. Різниці не додаються. Захист,
            відновлення й зручність оцінюються за вагами ролей.
          </Text>
          {party && (
            <Text size="sm">
              Спільні бафи займають місце в кожного. Коли всім потрібне однакове вміння одного рангу,
              порадник шукає його масову версію. Для порівняння складів враховуються початкові персонажі.
            </Text>
          )}
        </VStack>
      </Collapsible>
    </VStack>
  )
}
