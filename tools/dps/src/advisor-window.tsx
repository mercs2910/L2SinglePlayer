import { useEffect, useRef, useState } from 'react'
import { Button } from '@astryxdesign/core/Button'
import { Dialog, DialogHeader } from '@astryxdesign/core/Dialog'
import { Icon } from '@astryxdesign/core/Icon'
import { IconButton } from '@astryxdesign/core/IconButton'
import { HStack, VStack, Layout, LayoutContent, LayoutFooter } from '@astryxdesign/core/Layout'
import { SegmentedControl, SegmentedControlItem } from '@astryxdesign/core/SegmentedControl'
import { Text } from '@astryxdesign/core/Text'
import { TextArea } from '@astryxdesign/core/TextArea'
import { ArrowLeft, Check, Copy, Save, WandSparkles, X } from 'lucide-react'
import { type Build, type Supporter } from './engine.ts'
import { captureParty, readSets, setsKey, type SavedSet } from './sets.ts'
import { type Request } from './advisor.ts'
import { LevelControls } from './level-controls.tsx'
import { levelSource, type LevelPreview } from './level-preview.ts'
import { AdvisorForm, startingForm, type Form } from './advisor-form.tsx'
import { AdvisorResults } from './advisor-results.tsx'
import type { ChatBuild } from './chat-build.tsx'
import {
  parseRequest,
  readCode,
  toCode,
  modelPrompt,
  validateRequest,
  isBuildLink,
} from './advisor-request.ts'
import { memberText, planSearch, reportText, type Report } from './advisor-report.ts'
import { s } from './styles.ts'

const examples = [
  ['Лучник із ПП', 'Лучник 78, ПП 80, бішоп 80, СвС і БД. Максимум DPS'],
  ['Порівняти сапортів', 'Лучник 78, BD, SVS, один хіл і один бафер, до 4 сапортів'],
  ['Танк у групі', 'Паладин 78, до 4 сапортів, один хіл. Пріоритет HP, CP, MP і P.Def'],
]
const packs = [
  ['Змішана пачка', 'Пачка, паладин 78, лучник 78, маг вітру 78, ПП 80, бішоп 80, БД 78'],
  ['Добрати сапортів', 'Пак, 2 лучники 78, танк 76, БД 77, добери до 2 сапортів, один хіл'],
]

function resolveForm(b: Build, roster: Supporter[], form: Form, value: string): Form {
  const changes = parseRequest(value, b, roster, !!form.r.members, form.r.supportLevel)
  if (isBuildLink(value)) return { r: changes, gear: [] }
  const r = { ...form.r, ...changes }
  if (changes.members) {
    delete r.job
    delete r.level
    delete r.role
    if (!changes.team) delete r.team
  } else if (changes.job) {
    delete r.members
    delete r.goal
    if (changes.role === undefined && form.r.job !== changes.job) delete r.role
  }
  if (changes.mode === 'fixed') {
    if (changes.limit === undefined) delete r.limit
    delete r.candidates
    if (changes.healer === undefined) delete r.healer
    if (changes.buffer === undefined) delete r.buffer
  }
  if (changes.mode === 'search' && !changes.team && !r.members) r.team = []
  if (r.members && r.members.length >= 9 && !r.team?.length && !changes.limit) {
    r.mode = 'fixed'
    delete r.limit
    delete r.candidates
  }
  if (r.mode === 'search' && r.members && r.limit && !changes.limit)
    r.limit = Math.min(9 - r.members.length, r.limit)
  // Validate all controls and chat text identically. Incoming text cannot
  // name files, alter equipment or execute commands.
  return {
    r: validateRequest(JSON.parse(JSON.stringify(r)), roster),
    gear:
      r.members?.map((member, i) =>
        form.gear[i]?.build.job === member.job ? form.gear[i] : undefined,
      ) ?? [],
  }
}

type Props = {
  b: Build
  roster: Supporter[]
  group?: SavedSet[]
  partyOpen: boolean
  closeParty: () => void
  apply: (selection: ChatBuild, preview: LevelPreview | null) => void
  chat: ChatBuild | null
  selectChat: (variant: number, index: number) => void
}
export function AdvisorWindow({
  b,
  roster,
  apply,
  chat: linked,
  selectChat,
  partyOpen,
  group,
  closeParty,
}: Props) {
  const [open, show] = useState(false)
  const [form, setForm] = useState(() => startingForm(b, roster))
  const [items, library] = useState<SavedSet[]>([])
  const [query, write] = useState('')
  const [found, display] = useState<Report | null>(null)
  const [preview, project] = useState<LevelPreview | null>(null)
  const [variant, choose] = useState(0),
    [index, select] = useState(0)
  const [problem, warn] = useState(''),
    [info, notify] = useState('')
  const [busy, wait] = useState(false),
    [saved, mark] = useState(false)
  const [progress, showProgress] = useState('')
  const [manual, copyByHand] = useState('')
  const field = useRef<HTMLTextAreaElement>(null)
  const timer = useRef<number | undefined>(undefined)
  const last = useRef<{ b: Build; roster: Supporter[] } | null>(null)
  const party = !!form.r.members
  const report = preview?.report ?? found
  const request = preview?.request ?? form.r
  const shown = preview ? 0 : variant
  const plan = report?.variants[shown]
  const current = plan?.characters[index].result
  function clear() {
    notify('')
    warn('')
    copyByHand('')
  }
  function reset() {
    clear()
    mark(false)
    choose(0)
    select(0)
    project(null)
    display(null)
  }
  function readLibrary() {
    try {
      library(readSets(localStorage.getItem(setsKey)))
    } catch {
      library([])
      warn('Не вдалося прочитати набори. Підбір працює без збереження.')
    }
  }
  function newForm(party: boolean): Form {
    if (!party || !group) return startingForm(b, roster, party)
    return {
      r: {
        members: group.map(({ build: { job, level } }) => ({ job, level })),
        mode: 'fixed',
        keep: true,
      },
      gear: group,
    }
  }
  function start(asParty = !!group && group.length > 1) {
    clear()
    if (
      asParty ||
      !last.current ||
      last.current.b !== b ||
      last.current.roster !== roster ||
      found === linked?.report
    ) {
      setForm(newForm(asParty))
      write('')
      reset()
    }
    readLibrary()
    last.current = { b, roster }
    show(true)
  }
  useEffect(() => {
    if (partyOpen) start(true)
  }, [partyOpen])
  function openLinkedPlan() {
    if (!linked) return
    reset()
    setForm({ r: linked.request, gear: [] })
    write('')
    choose(linked.variant)
    select(linked.index)
    display(linked.report)
    readLibrary()
    show(true)
  }
  function close() {
    window.clearTimeout(timer.current)
    wait(false)
    show(false)
    closeParty()
  }
  function run(next: Form) {
    reset()
    setForm(next)
    wait(true)
    window.clearTimeout(timer.current)
    showProgress('')
    const search = planSearch(
      b,
      roster,
      next.r,
      next.gear.map((item) => item?.build),
    )
    function step() {
      try {
        const start = performance.now()
        let part = search.next()
        while (!part.done && performance.now() - start < 24) part = search.next()
        if (!part.done) {
          showProgress(part.value.done + ' / ' + part.value.total)
          timer.current = window.setTimeout(step, 0)
          return
        }
        display(part.value)
        write('')
      } catch (err) {
        warn((err as Error).message)
      }
      wait(false)
    }
    timer.current = window.setTimeout(step, 20)
  }
  function calculate() {
    clear()
    try {
      run(resolveForm(b, roster, form, query))
    } catch (err) {
      warn((err as Error).message)
    }
  }
  useEffect(() => {
    function receive() {
      if (!window.location.hash.startsWith('#aden=')) return
      start()
      try {
        const code = decodeURIComponent(window.location.hash.slice(6))
        const r = readCode(code, roster)
        run({ r: { keep: false, ...r }, gear: [] })
        try {
          window.history.replaceState(null, '', window.location.href.split('#')[0])
        } catch {
          /* file URLs may disallow history changes */
        }
      } catch (err) {
        warn((err as Error).message)
      }
    }
    receive()
    window.addEventListener('hashchange', receive)
    return () => {
      window.removeEventListener('hashchange', receive)
      window.clearTimeout(timer.current)
    }
  }, [b, roster])
  useEffect(() => {
    if (manual) {
      field.current?.focus()
      field.current?.select()
    }
  }, [manual])
  async function copy(text: string, success: string) {
    clear()
    try {
      await navigator.clipboard.writeText(text)
      notify(success)
    } catch {
      copyByHand(text)
      notify('Скопіюй виділений текст вручну.')
    }
  }
  function save() {
    clear()
    if (!plan) return
    try {
      const before = localStorage.getItem(setsKey)
      const next = captureParty(plan, readSets(before))
      if (localStorage.getItem(setsKey) !== before) throw new Error()
      localStorage.setItem(setsKey, JSON.stringify(next))
      window.dispatchEvent(new Event('aden-party-saved'))
      library(next)
      mark(true)
      notify(
        'Пачка ' +
          next.at(-1)!.party!.id +
          ' збережена у «Моїх наборах». Можна відкрити весь склад або змінити окремий білд.',
      )
    } catch {
      warn('Не вдалося зберегти пачку. Скопіюй план перед закриттям.')
    }
  }
  function chat() {
    const text = modelPrompt(query, b, roster, form.r)
    copy(text, 'Встав запит у Codex або Claude. Поверни рядок ADEN1 у поле опису й натисни «Підібрати».')
  }
  return (
    <>
      {linked && (
        <Button
          size="sm"
          label={linked.origin ? 'План бафів' : 'План із чату'}
          onClick={openLinkedPlan}
        />
      )}
      <Button
        size="sm"
        icon={<Icon icon={WandSparkles} />}
        label="Підібрати білд"
        onClick={() => start()}
      />
      <Dialog
        isOpen={open}
        onOpenChange={(v) => {
          if (!v) close()
        }}
        width="46rem"
        maxHeight="92dvh"
      >
        <Layout
          header={
            <DialogHeader
              title={
                report ? (report.party ? 'Бафи для пачки' : 'Рекомендований білд') : 'Підібрати білд'
              }
              hasDivider
              startContent={
                report && (
                  <IconButton
                    label="Змінити умови"
                    variant="ghost"
                    icon={<Icon icon={ArrowLeft} />}
                    onClick={() => {
                      if (
                        preview ||
                        (request.mode === 'fixed' && request.members && request.team?.length)
                      ) {
                        const r = { ...request }
                        if (r.members && r.team?.length) {
                          r.members = [...r.members, ...r.team]
                          delete r.team
                        }
                        setForm({ ...form, r })
                      }
                      reset()
                    }}
                  />
                )
              }
              endContent={
                <IconButton
                  label="Закрити підбір"
                  variant="ghost"
                  icon={<Icon icon={X} />}
                  onClick={close}
                />
              }
            />
          }
          content={
            open && (
              <LayoutContent key={report ? 'results' : 'form'} padding={4}>
                {busy ? (
                  <VStack gap={2}>
                    <Text weight="semibold">Порівнюю склади… {progress}</Text>
                    <Text type="supporting" size="sm">
                      Звіряю доступні вміння, рівні й вільні місця.
                    </Text>
                  </VStack>
                ) : report && plan ? (
                  <VStack gap={3}>
                    <LevelControls
                      key={variant}
                      current={levelSource(
                        request,
                        plan,
                        undefined,
                        report === linked?.report ? linked.equipment : undefined,
                      )}
                      preview={preview ?? undefined}
                      index={index}
                      change={(next) => {
                        clear()
                        mark(false)
                        project(next)
                      }}
                    />
                    <AdvisorResults
                      report={report}
                      variant={shown}
                      change={(n) => {
                        choose(n)
                        select(0)
                        clear()
                        mark(false)
                      }}
                      index={index}
                      select={select}
                    />
                  </VStack>
                ) : (
                  <VStack gap={3}>
                    <SegmentedControl
                      label="Для кого підібрати"
                      value={party ? 'party' : 'solo'}
                      onChange={(v) => {
                        setForm(newForm(v === 'party'))
                        write('')
                        clear()
                      }}
                    >
                      <SegmentedControlItem label="Персонаж" value="solo" />
                      <SegmentedControlItem label="Вся пачка" value="party" />
                    </SegmentedControl>
                    <TextArea
                      label="Опиши ситуацію або встав відповідь ADEN1"
                      value={query}
                      rows={2}
                      htmlMaxLength={6000}
                      placeholder={party ? packs[0][1] : examples[1][1]}
                      onChange={(t) => {
                        write(t)
                        clear()
                      }}
                      hasSpellCheck={false}
                    />
                    <HStack wrap="wrap" gap={1}>
                      {(party ? packs : examples).map(([label, text]) => (
                        <Button
                          key={label}
                          label={label}
                          size="sm"
                          variant="ghost"
                          onClick={() => {
                            write(text)
                            clear()
                          }}
                        />
                      ))}
                      <Button
                        label="Скинути умови"
                        size="sm"
                        variant="ghost"
                        onClick={() => {
                          setForm(startingForm(b, roster, party))
                          write('')
                          clear()
                        }}
                      />
                    </HStack>
                    <Text type="supporting" size="sm">
                      Можна залишити поле порожнім. Умови з опису мають перевагу над налаштуваннями
                      нижче. Для складних запитів скопіюй коротку інструкцію для чату.
                    </Text>
                    <AdvisorForm
                      b={b}
                      roster={roster}
                      items={items}
                      form={form}
                      change={(next) => {
                        setForm(next)
                        clear()
                      }}
                    />
                  </VStack>
                )}
              </LayoutContent>
            )
          }
          footer={
            <LayoutFooter hasDivider padding={3}>
              <VStack gap={2}>
                {problem && (
                  <Text size="sm" xstyle={[s.tiny, s.down]}>
                    {problem}
                  </Text>
                )}
                {info && (
                  <Text size="sm" xstyle={[s.tiny, s.up]}>
                    {info}
                  </Text>
                )}
                {manual && (
                  <TextArea label="Скопіюй цей текст" rows={4} isReadOnly ref={field} value={manual} />
                )}
                {busy ? (
                  <Button
                    size="sm"
                    label="Зупинити підбір"
                    onClick={() => {
                      window.clearTimeout(timer.current)
                      wait(false)
                    }}
                  />
                ) : report && current ? (
                  <HStack wrap="wrap" gap={2} vAlign="center">
                    <Button
                      variant="primary"
                      size="sm"
                      label={
                        report.party ? 'Відкрити · ' + memberText(current.build) : 'Застосувати білд'
                      }
                      icon={<Icon icon={Check} />}
                      onClick={() => {
                        if (report === linked?.report) selectChat(shown, index)
                        else
                          apply(
                            {
                              report,
                              request,
                              variant: shown,
                              index,
                              drafts: {},
                              origin: 'advisor',
                              equipment: preview?.source.equipment,
                            },
                            preview,
                          )
                        close()
                      }}
                    />
                    {report.party && (
                      <Button
                        size="sm"
                        label={saved ? 'Пачку збережено' : 'Зберегти пачку'}
                        isDisabled={saved}
                        icon={<Icon icon={Save} />}
                        onClick={save}
                      />
                    )}
                    <Button
                      size="sm"
                      label="Копіювати план"
                      icon={<Icon icon={Copy} />}
                      onClick={() =>
                        copy(reportText(report, shown), 'Скопійовано склад і пріоритети вмінь.')
                      }
                    />
                    <Button
                      size="sm"
                      variant="ghost"
                      label="Код умов"
                      onClick={() =>
                        copy(toCode(request), 'Скопійовано ADEN1. Це умови підбору без спорядження.')
                      }
                    />
                  </HStack>
                ) : (
                  <HStack hAlign="between" wrap="wrap" gap={2} vAlign="center">
                    <Button
                      label="Запит для чату"
                      icon={<Icon icon={Copy} />}
                      size="sm"
                      onClick={chat}
                    />
                    <Text size="sm" type="supporting">
                      Локально · без токенів
                    </Text>
                    <Button
                      variant="primary"
                      size="sm"
                      label="Підібрати"
                      icon={<Icon icon={WandSparkles} />}
                      onClick={calculate}
                    />
                  </HStack>
                )}
              </VStack>
            </LayoutFooter>
          }
        />
      </Dialog>
    </>
  )
}
