// Each tool is an independent, same-origin document. Reuse its CSS variables,
// elements and listeners so the in-game and standalone versions use the same API.
const skin = `
html:root {
  color-scheme: dark;
  --bg: rgb(16 25 36); --panel: rgb(22 36 51); --panel2: rgb(31 49 67);
  --line: rgb(55 75 94); --text: rgb(241 243 237); --muted: rgb(174 192 207);
  --accent: rgb(231 193 132); --ok: rgb(105 214 187); --warn: rgb(254 195 111);
  --bad: rgb(255 145 145); --selected: rgb(60 57 51);
  accent-color: var(--ok); scrollbar-color: var(--line) var(--bg);
}
body { min-width: 0; font-family: -apple-system, system-ui, sans-serif; }
:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
.top .back, .brand .links { display: none; }
.top { flex-wrap: wrap; min-height: 42px; gap: 6px 14px; background: var(--bg); }
.top h1, .brand b, .card h2, #card h3 { color: var(--accent); font-weight: 600; }
.top h1, .brand b { font-family: Georgia, serif; font-size: 17px; }
.pagetabs, .tabs { align-items: center; flex-wrap: wrap; padding: 6px 10px; gap: 3px; }
.pagetabs a, .tabs button {
  background: transparent; border: 1px solid transparent; border-radius: 6px;
  padding: 6px 9px; margin: 0; color: var(--muted);
}
.pagetabs a:hover, .tabs button:hover, .item.clickable:hover { background: var(--panel2); color: var(--text); }
.pagetabs a.on, .tabs button.on, .seg button.on, .bar .grades button.on, .item.sel {
  background: var(--selected); color: var(--accent); border-color: var(--accent); font-weight: 600;
}
.card, .item, #card, .pick label { border-radius: 10px; }
.card { overflow-x: auto; scroll-margin-top: 64px; padding: 15px; }
.card h3 { color: var(--text); font-size: 14px; margin-top: 18px; }
.card .note, .opt .what .s, .pick .s { line-height: 1.55; }
.opt { padding: 12px 0; grid-template-columns: 220px minmax(0, 1fr) minmax(90px, 16%); }
.opt .what { overflow-wrap: anywhere; }
button, input:not(.switch), select, textarea { border-radius: 6px; }
button.primary, .switch:checked { color: var(--bg); background: var(--ok); border-color: var(--ok); }
button.primary { font-weight: 600; }
.switch:checked::before { background: var(--bg); }
button:enabled:hover { border-color: var(--accent); }
button.danger { background: rgb(81 39 45); color: var(--bad); border-color: rgb(140 70 77); }
table.grid { font-variant-numeric: tabular-nums; }
table.grid :is(td, th) { padding-block: 7px; }
table.rank th { top: 0; }
table.grid tbody tr:hover { background: var(--panel2); }
table.stat .share i { background: var(--ok); }
.charts { grid-template-columns: repeat(auto-fit, minmax(min(100%, 320px), 1fr)); }
.seg, .row2, .bar .grades, .bar .right { flex-wrap: wrap; }
tr.qrow.sel td { background: var(--selected); color: var(--accent); }
.b-fail { color: var(--bg); }
#side { width: clamp(272px, 31vw, 340px); }
#side .tabs button { padding: 5px 6px; }
#side .tabs, #toolbar { flex-shrink: 0; }
#toolbar { gap: 4px 10px; }
#status { font-size: 12px; overflow-wrap: anywhere; }
#card, #draftBar, #learnedSel { background: var(--panel); border-color: var(--accent); }
#card { width: min(330px, 50% - 24px); top: auto; bottom: 12px; max-height: 72%; }
#card td { overflow-wrap: anywhere; }
#card .x { padding: 4px 8px; }
@media (max-width: 800px) {
  .opt { grid-template-columns: 214px minmax(0, 1fr); }
  .opt .res { grid-column: 1 / -1; }
  .opt .res:empty { display: none; }
  .cards, .qlayout, #list { padding: 10px; gap: 10px; }
  .top, .bar:has(.grades) { position: static; }
  #card { position: relative; bottom: auto; right: auto; width: auto; max-height: 35%; flex: none; }
}
@media (max-width: 620px) {
  .opt, .form { grid-template-columns: minmax(0, 1fr); }
  .opt .what { grid-row: 1; }
  #app { flex-direction: column; }
  #main { order: -1; min-height: 0; }
  #side { width: 100%; height: 44%; overflow: auto; border-top: 1px solid var(--line); }
  #side .tab { flex: auto; overflow: visible; }
  #side .brand { flex-direction: row; gap: 8px; }
  #toolbar button { padding: 4px 6px; }
}
@media (prefers-reduced-motion: reduce) {
  .gotomark i, .switch::before { animation: none; transition: none; }
}
`

// Exact labels only. Never translate server values, player names, or editable fields.
const labels: Record<string, string> = {
  'Карта дорог ботов': 'Мапа маршрутів',
  Слои: 'Шари',
  Правки: 'Зміни',
  Поиск: 'Пошук',
  Боты: 'Боти',
  Осада: 'Облога',
  Дорогие: 'Цінні речі',
  Спорные: 'Спірні',
  Отчёты: 'Звіти',
  Выбор: 'Вибір',
  'Новая дорога': 'Нова дорога',
  Стена: 'Стіна',
  'Порядок списка': 'Сортування',
  'по уровню (топ сверху)': 'за рівнем від найвищого',
  'по имени': 'за іменем',
  'показывать дороги ботов': 'Показувати маршрути ботів',
  'следить за выбранным ботом': 'Стежити за вибраним ботом',
  'Обновить всё с сервера': 'Оновити дані із сервера',
  'Как пользоваться': 'Як користуватися',
  'Настройки сервера': 'Налаштування сервера',
  'Настройки ботов': 'Налаштування ботів',
  'Настройки фантомов': 'Налаштування фантомів',
  'Настройки ИИ': 'Штучний інтелект',
  'Семь Печатей': 'Сім печаток',
  Торговцы: 'Торговці',
  'Добавить товар': 'Додати товар',
  Кристаллизация: 'Кристалізація',
  'Кристаллизация: что боты бьют сами': 'Кристалізація предметів ботами',
  'Облачная модель': 'Хмарна модель',
  'Сейчас на облаке': 'Зараз у хмарі',
  'Все боты': 'Усі боти',
  'Локальные модели': 'Локальні моделі',
  'Наставник ботов': 'Наставник ботів',
  Спутники: 'Супутники',
  'Проверка связи': 'Перевірка зв’язку',
  Расход: 'Витрати',
  'Последние запросы': 'Останні запити',
  'Параметры моделей, транслита и болтовни': 'Моделі, транслітерація та розмови',
  Настройки: 'Налаштування',
  Режимы: 'Режими',
  Болтовня: 'Розмови',
  Оживлённые: 'Оживлені персонажі',
  Квесты: 'Квести',
  'Сводка по квестам': 'Огляд квестів',
  'Лаборатория квестов': 'Лабораторія квестів',
  'Журнал событий живых ботов': 'Журнал подій активних ботів',
  'Сейчас идут': 'Зараз тривають',
  'Итог по кодам': 'Підсумки за кодами',
  Команды: 'Команди',
  'Сбросить фильтры': 'Скинути фільтри',
  Уровень: 'Рівень',
  Кланы: 'Клани',
  Все: 'Усі',
  Живые: 'Гравці',
  Расы: 'Раси',
  'По уровням': 'За рівнями',
  Классы: 'Класи',
  Роли: 'Ролі',
  Сравнение: 'Порівняння',
  История: 'Історія',
  Статистика: 'Статистика',
  'Доля ролей, %': 'Частка ролей, %',
  'Таблица по дням': 'Таблиця за днями',
  'Нажмите на расу, роль или класс, чтобы открыть топ только по ним.':
    'Виберіть расу, роль або клас, щоб побачити їхній рейтинг.',
  'Сколько персонажей каждой расы на этих уровнях. Чем ярче клетка, тем больше доля внутри расы.':
    'Яскравість показує частку персонажів кожної раси в цьому діапазоні рівнів.',
  'Среднее на одного персонажа. Нажмите на заголовок, чтобы отсортировать.':
    'Середнє на персонажа. Натисніть на заголовок, щоб упорядкувати дані.',
  'Справа — какая часть каждой расы играет эту роль. Разбойники ещё не выбрали между кинжалами и луком. «Без профессии» — те, кто не взял первую профессию.':
    'Праворуч показано частку кожної раси в цій ролі. Розбійники ще обирають між кинджалом і луком. Окремо враховано персонажів без першої професії.',
  Сохранить: 'Зберегти',
  Сбросить: 'Скинути',
  Отменить: 'Скасувати',
  'По умолчанию': 'Стандартні',
  Обновить: 'Оновити',
  'Перечитать файл': 'Перечитати файл',
  Перечитать: 'Перечитати',
  Найти: 'Знайти',
  'Убрать с карты': 'Прибрати з мапи',
  Проложить: 'Прокласти',
  Очистить: 'Очистити',
}

export function prepareTool(doc: Document): void {
  if (!doc.head || doc.getElementById('aden-tool-skin')) return
  const style = doc.createElement('style')
  style.id = 'aden-tool-skin'
  style.textContent = skin
  doc.head.append(style)

  for (const el of doc.querySelectorAll(
    'h1, h2, h3, h4, summary, nav a, .brand b, button[id], nav button, .seg button, #tab-bots label, #botSort option, .rankpage .st .note',
  )) {
    for (const node of el.childNodes) {
      if (node.nodeType !== Node.TEXT_NODE) continue
      const text = node.nodeValue ?? ''
      const key = text.trim()
      if (Object.hasOwn(labels, key)) node.nodeValue = text.replace(key, labels[key])
    }
  }

  const map = doc.getElementById('map')
  const win = doc.defaultView
  if (!map || !win) return
  // map.js handles the actual selection and camera, including offline characters.
  if (new URL(doc.URL).searchParams.has('who'))
    doc.querySelector<HTMLButtonElement>('[data-tab="bots"]')?.click()
  // The toolbar changes height independently of the frame when the server sends a status.
  const observer = new win.ResizeObserver(() => win.dispatchEvent(new win.Event('resize')))
  observer.observe(map)
  win.addEventListener('pagehide', () => observer.disconnect(), { once: true })
}
