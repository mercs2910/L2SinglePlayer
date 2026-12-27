import { useEffect, useRef, useState } from 'react'
import { createReorderable } from '@astryxdesign/core'
import { HStack, VStack, Layout, LayoutContent, LayoutFooter } from '@astryxdesign/core/Layout'
import { Dialog, DialogHeader } from '@astryxdesign/core/Dialog'
import { List, ListItem } from '@astryxdesign/core/List'
import { Button } from '@astryxdesign/core/Button'
import { Icon } from '@astryxdesign/core/Icon'
import { IconButton } from '@astryxdesign/core/IconButton'
import { Selector } from '@astryxdesign/core/Selector'
import { Text } from '@astryxdesign/core/Text'
import { TextInput } from '@astryxdesign/core/TextInput'
import { TextArea } from '@astryxdesign/core/TextArea'
import {
  ArrowLeft,
  ArrowUp,
  ArrowDown,
  BookMarked,
  Check,
  Copy,
  Download,
  Save,
  Trash2,
  X,
} from 'lucide-react'
import { db, calculate, orderedBuffs, type Build, type Supporter } from './engine.ts'
import {
  captureSet,
  debuffText,
  effectKind,
  forAI,
  moveItem,
  readSets,
  rosterText,
  setTitle,
  setsKey,
  type SavedSet,
} from './sets.ts'
import { fmt } from './format.ts'
import { SkillIcon } from './slots.tsx'
import { s } from './styles.ts'

type Row = { id: number; title: string; detail: string; skill?: number; required?: boolean }
type RankedListProps = {
  rows: Row[]
  move: (from: number, to: number) => void
  open?: (id: number) => void
}

function RankedList({ rows, move, open }: RankedListProps) {
  const reorder = createReorderable({
    handle: { placement: 'start' },
    onReorder: ({ key, to }) =>
      move(
        rows.findIndex((row) => row.id === key),
        to,
      ),
  })
  return (
    <List density="compact" hasDividers edge="flush" reorderable={rows.length > 1 ? reorder : undefined}>
      {rows.map(({ id, title, detail, skill, required }, i) => (
        <ListItem
          key={id}
          itemKey={id}
          onClick={open ? () => open(id) : undefined}
          startContent={
            <HStack gap={2} vAlign="center">
              <Text xstyle={[s.priorityIndex, required && s.gold]} weight="semibold">
                {i + 1}
              </Text>
              {skill && <SkillIcon id={skill} />}
            </HStack>
          }
          label={
            <Text weight="semibold" xstyle={[s.tiny, required && s.gold]}>
              {title}
            </Text>
          }
          description={
            <Text size="sm" type="supporting" xstyle={s.tiny}>
              {detail}
            </Text>
          }
          endContent={
            rows.length > 1 && (
              <HStack gap={0}>
                <IconButton
                  size="sm"
                  variant="ghost"
                  label={'Вище · ' + title}
                  icon={<Icon icon={ArrowUp} />}
                  isDisabled={i === 0}
                  onClick={() => move(i, i - 1)}
                />
                <IconButton
                  size="sm"
                  variant="ghost"
                  label={'Нижче · ' + title}
                  icon={<Icon icon={ArrowDown} />}
                  isDisabled={i === rows.length - 1}
                  onClick={() => move(i, i + 1)}
                />
              </HStack>
            )
          }
        />
      ))}
    </List>
  )
}

function summary(b: Build, title = '') {
  const character = setTitle(b)
  return [
    title.startsWith(character) ? '' : character,
    db.weapons[b.weapon].name + ' +' + b.enchant,
    fmt(calculate(b).dps, 1) + ' DPS',
  ]
    .filter(Boolean)
    .join(' · ')
}

function libraryRow({ id, name, build, required }: SavedSet): Row {
  const title = name.trim() || setTitle(build)
  const count = orderedBuffs(build).length
  const detail = [summary(build, title), 'Умінь ' + count]
  if (required) detail.push('Обов’язкових ' + required)
  return { id, title, detail: detail.join(' · ') }
}

function SetEditor({
  item,
  update,
  load,
  remove,
}: {
  item: SavedSet
  update: (next: SavedSet) => void
  load: () => void
  remove: () => void
}) {
  const [confirm, ask] = useState(false)
  const { build, roster, required } = item
  const order = orderedBuffs(build)
  return (
    <VStack gap={3}>
      <TextInput
        label="Назва набору"
        value={item.name}
        placeholder={setTitle(build)}
        onChange={(name) => update({ ...item, name })}
      />
      <HStack gap={2} wrap="wrap" vAlign="center" hAlign="between">
        <VStack gap={1} xstyle={s.search}>
          <Text weight="semibold" size="sm" xstyle={s.tiny}>
            {summary(build)}
          </Text>
          <Text type="supporting" size="sm" xstyle={s.tiny}>
            {rosterText(roster)}
          </Text>
        </VStack>
        <Button label="Відкрити в калькуляторі" size="sm" onClick={load} />
      </HStack>
      <TextArea
        label="Побажання для ШІ"
        value={item.note}
        rows={2}
        placeholder="Наприклад, для соло-фарму важливіші вампіризм і швидкість бігу."
        onChange={(note) => update({ ...item, note })}
      />
      {order.length > 0 ? (
        <VStack gap={2}>
          <HStack vAlign="center" hAlign="between" gap={2} wrap="wrap">
            <Text weight="semibold">Пріоритет бафів</Text>
            <Selector
              label="Обов’язкові бафи"
              isLabelHidden
              value={String(required)}
              size="sm"
              width="min(100%, 12rem)"
              options={Array.from({ length: order.length + 1 }, (_, n) => ({
                value: String(n),
                label: 'Обов’язкові · ' + n,
                description:
                  n === 0 ? 'Лише порядок' : n === 1 ? 'Перший у списку' : 'Перші ' + n + ' у списку',
              }))}
              onChange={(value) => update({ ...item, required: Number(value) })}
            />
          </HStack>
          <Text type="supporting" size="sm">
            №1 — найважливіший баф. Перетягуй рядки за крапки зліва або натискай стрілки.
          </Text>
          <RankedList
            rows={order.map((id, i) => ({
              id,
              skill: id,
              title: db.effects[id].name,
              required: i < required,
              detail:
                (i < required ? 'Обов’язково · ' : '') + effectKind(id) + ' · рів. ' + build.buffs[id],
            }))}
            move={(from, to) =>
              update({ ...item, build: { ...build, buffOrder: moveItem(order, from, to) } })
            }
          />
        </VStack>
      ) : (
        <Text type="supporting">
          У наборі немає бафів. Вибери їх у калькуляторі та збережи новий набір.
        </Text>
      )}
      {build.debuffs.length > 0 && (
        <VStack gap={1}>
          <Text weight="semibold">Дебафи як умови бою</Text>
          {debuffText(build).map((text) => (
            <Text size="sm" type="supporting" key={text}>
              {text}
            </Text>
          ))}
        </VStack>
      )}
      <HStack vAlign="center" wrap="wrap" gap={2}>
        {confirm ? (
          <>
            <Text size="sm">Видалити цей набір із браузера?</Text>
            <Button label="Скасувати" size="sm" onClick={() => ask(false)} />
            <Button label="Видалити" variant="destructive" size="sm" onClick={remove} />
          </>
        ) : (
          <Button
            label="Видалити набір"
            variant="ghost"
            size="sm"
            icon={<Icon icon={Trash2} />}
            onClick={() => ask(true)}
          />
        )}
      </HStack>
    </VStack>
  )
}

function download(text: string, title: string) {
  const url = URL.createObjectURL(new Blob([text], { type: 'text/plain;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download =
    'Aden - ' +
    title
      .replace(/[^\p{L}\p{N} ._-]+/gu, ' ')
      .trim()
      .slice(0, 80) +
    '.txt'
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 30000)
}

type LibraryProps = { build: Build; roster: Supporter[]; load: (item: SavedSet) => void }

export function SetLibrary({ build, roster, load }: LibraryProps) {
  const [items, setItems] = useState<SavedSet[]>([])
  const [problem, warn] = useState('')
  const [ready, init] = useState(false)
  const [selected, select] = useState<number | null>(null) // zero opens the list
  const [preview, showText] = useState(false)
  const [copied, report] = useState<'ok' | 'manual' | null>(null)
  const manual = useRef<HTMLTextAreaElement>(null)
  const lastRead = useRef<string | null>(null)
  const current = items.find((item) => item.id === selected)

  useEffect(() => {
    // Other tabs may save examples. Never replace edits in an open dialog or an unsaved copy.
    if (selected !== null || problem) return
    function sync() {
      try {
        const raw = localStorage.getItem(setsKey)
        if (raw !== lastRead.current) {
          setItems(readSets(raw))
          lastRead.current = raw
        }
      } catch {
        warn('Не вдалося прочитати сховище. Нові набори доступні лише в цій вкладці. Завантаж їх у TXT.')
      }
      init(true)
    }
    sync()
    window.addEventListener('storage', sync)
    window.addEventListener('aden-party-saved', sync)
    return () => {
      window.removeEventListener('storage', sync)
      window.removeEventListener('aden-party-saved', sync)
    }
  }, [selected, problem])

  useEffect(() => {
    if (copied === 'manual') {
      manual.current?.focus()
      manual.current?.select()
    }
    if (copied === 'ok') {
      const timer = setTimeout(() => report(null), 2200)
      return () => clearTimeout(timer)
    }
  }, [copied])

  function save(next: SavedSet[]) {
    setItems(next)
    report(null)
    try {
      if (localStorage.getItem(setsKey) !== lastRead.current) {
        warn(
          'Сховище змінилося або його не вдалося прочитати. Зміни лишилися у вкладці. Завантаж TXT перед перезавантаженням.',
        )
        return
      }
      const value = JSON.stringify(next)
      localStorage.setItem(setsKey, value)
      lastRead.current = value
      warn('')
    } catch {
      warn('Зберегти в браузері не вдалося. Зміни доступні лише в цій вкладці. Завантаж TXT.')
    }
  }
  function navigate(id: number | null) {
    report(null)
    showText(false)
    select(id)
  }
  function capture() {
    const item = captureSet(build, roster, items)
    save([...items, item])
    navigate(item.id)
  }
  function exportText() {
    return forAI(current ? [current] : items)
  }
  async function copy() {
    try {
      await navigator.clipboard.writeText(exportText())
      report('ok')
    } catch {
      showText(true)
      report('manual')
    }
  }
  const close = () => navigate(null)
  const back = () => (preview ? navigate(selected) : navigate(0))
  const title = preview ? 'Текст для ШІ' : current ? 'Мій набір' : 'Мої набори'
  return (
    <>
      <Button
        label={'Мої набори · ' + items.length}
        icon={<Icon icon={BookMarked} />}
        size="sm"
        isDisabled={!ready}
        onClick={() => navigate(0)}
      />
      <Button
        label="Зберегти набір"
        icon={<Icon icon={Save} />}
        size="sm"
        variant="primary"
        isDisabled={!ready}
        onClick={capture}
      />
      <Dialog
        isOpen={selected !== null}
        onOpenChange={(open) => {
          if (!open) close()
        }}
        width="42rem"
        maxHeight="90dvh"
      >
        <Layout
          header={
            <DialogHeader
              title={title}
              hasDivider
              startContent={
                (current || preview) && (
                  <IconButton
                    variant="ghost"
                    label={preview ? 'До редагування' : 'До всіх наборів'}
                    icon={<Icon icon={ArrowLeft} />}
                    onClick={back}
                  />
                )
              }
              endContent={
                <IconButton
                  label="Закрити набори"
                  variant="ghost"
                  icon={<Icon icon={X} />}
                  onClick={close}
                />
              }
            />
          }
          content={
            selected !== null && (
              <LayoutContent key={title} padding={4}>
                <VStack gap={3}>
                  {problem ? (
                    <Text size="sm" xstyle={s.gold}>
                      {problem}
                    </Text>
                  ) : (
                    current &&
                    !preview && (
                      <Text size="sm" xstyle={s.up}>
                        Зміни збережено в браузері
                      </Text>
                    )
                  )}
                  {preview ? (
                    <>
                      {copied === 'manual' && (
                        <Text size="sm" xstyle={s.gold}>
                          Браузер не дозволив копіювання. Скопіюй виділений текст вручну або завантаж
                          TXT.
                        </Text>
                      )}
                      <TextArea
                        label="Текст для ШІ"
                        isLabelHidden
                        value={exportText()}
                        rows={16}
                        ref={manual}
                        isReadOnly
                        hasSpellCheck={false}
                      />
                    </>
                  ) : current ? (
                    <SetEditor
                      item={current}
                      update={(next) =>
                        save(items.map((item) => (item.id === current.id ? next : item)))
                      }
                      load={() => {
                        load(current)
                        close()
                      }}
                      remove={() => {
                        save(items.filter((item) => item.id !== current.id))
                        navigate(0)
                      }}
                    />
                  ) : items.length ? (
                    <>
                      <Text type="supporting">
                        Відкрий набір, щоб змінити пріоритети бафів. Для спільного експорту постав
                        найважливіший приклад першим.
                      </Text>
                      <RankedList
                        rows={items.map(libraryRow)}
                        move={(from, to) => save(moveItem(items, from, to))}
                        open={navigate}
                      />
                    </>
                  ) : (
                    <VStack gap={3} hAlign="start">
                      <Text>
                        Збережи перший набір, щоб розставити бафи за важливістю й передати приклад ШІ.
                      </Text>
                      <Button label="Зберегти поточний набір" onClick={capture} variant="primary" />
                    </VStack>
                  )}
                </VStack>
              </LayoutContent>
            )
          }
          footer={
            items.length > 0 && (
              <LayoutFooter hasDivider padding={3}>
                <HStack gap={2} wrap="wrap" vAlign="center">
                  <Button
                    variant="primary"
                    size="sm"
                    icon={<Icon icon={copied === 'ok' ? Check : Copy} />}
                    label={
                      copied === 'ok'
                        ? 'Скопійовано'
                        : current
                          ? 'Копіювати для ШІ'
                          : 'Копіювати всі для ШІ'
                    }
                    onClick={copy}
                  />
                  <Button
                    size="sm"
                    icon={<Icon icon={Download} />}
                    label={current ? 'Завантажити TXT' : 'Усі в TXT'}
                    onClick={() =>
                      download(
                        exportText(),
                        current ? current.name.trim() || setTitle(current.build) : 'Мої набори',
                      )
                    }
                  />
                  {!preview && (
                    <Button
                      variant="ghost"
                      size="sm"
                      label="Перегляд"
                      onClick={() => {
                        report(null)
                        showText(true)
                      }}
                    />
                  )}
                </HStack>
              </LayoutFooter>
            )
          }
        />
      </Dialog>
    </>
  )
}
