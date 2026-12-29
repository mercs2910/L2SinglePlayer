// One hero with a crew in a lively world. The shapes follow src/aden.ts.
const hour = 3600_000
export function world(now = Date.now()) {
  const day = (back) => {
    const d = new Date(now - back * 24 * hour)
    return [
      d.getFullYear(),
      String(d.getMonth() + 1).padStart(2, '0'),
      String(d.getDate()).padStart(2, '0'),
    ].join('-')
  }
  const bow = {
    id: 7577,
    name: 'Draconic Bow',
    icon: 'icon.weapon_draconic_bow_i00',
    enchant: 0,
    value: 48800000,
    who: 'Rose',
    time: now - hour,
  }
  const scroll = {
    id: 948,
    name: 'Scroll: Enchant Armor (Grade B)',
    icon: 'icon.etc_blessed_scrl_of_ench_am_b_i02',
    enchant: 0,
    value: 200000,
    who: 'Iris',
    time: now - 2 * hour,
  }
  const days = [
    {
      day: day(4),
      levelFrom: 70,
      level: 71,
      adena: 900000,
      adenaFrom: 800000,
      minutes: 130,
      kills: 310,
      deaths: 1,
      bosses: [],
      loot: [scroll],
    },
    {
      day: day(3),
      levelFrom: 71,
      level: 73,
      adena: 1500000,
      adenaFrom: 900000,
      minutes: 245,
      kills: 720,
      deaths: 3,
      bosses: [{ name: 'Cyrion', level: 45, time: now - 70 * hour }],
      loot: [],
    },
    {
      day: day(0),
      levelFrom: 73,
      level: 74,
      adena: 1300000,
      adenaFrom: 1500000,
      minutes: 65,
      kills: 150,
      deaths: 0,
      bosses: [],
      loot: [bow, scroll],
    },
  ]
  const events = [
    {
      time: now - hour,
      who: 'Vega',
      text: 'бой у Rune Town: кланы Pines и Oaks; пали 4 (Vega, Orm)',
      weight: 4,
    },
    { time: now - 3 * hour, who: 'Iris', text: 'получила вторую профессию', weight: 2 },
  ]
  return {
    'today?player=42': {
      hero: {
        id: 42,
        name: 'Rose',
        level: 74,
        exp: 37.4,
        cls: 'HAWKEYE',
        hp: 82,
        mp: 55,
        adena: 1300000,
        clan: 'Pines',
        place: 'Dragon Valley',
      },
      crew: [
        {
          name: 'Iris',
          title: 'Ірис',
          job: 'лучниця',
          level: 72,
          hp: 100,
          mp: 70,
          state: 'поруч',
          low: ['соски', 'стріли'],
        },
        {
          name: 'Zephyr',
          title: 'Зефір',
          job: 'танцюрист',
          level: 73,
          hp: 0,
          mp: 10,
          state: 'загинув',
          low: [],
        },
      ],
      goal: { title: '76 рівень', percent: 40 },
      day: days[2],
      siege: { castle: 'Giran', start: now + 52 * hour, on: false },
      places: [
        { name: 'Dragon Valley', min: 71, max: 76, x: 73024, y: 118485, z: -3720, distance: 2300 },
        { name: 'Antharas Lair', min: 74, max: 79, x: 131131, y: 114597, z: -3715, distance: 58000 },
      ],
      bosses: [
        {
          name: 'Last Lesser Giant Glaki',
          min: 78,
          max: 78,
          x: 172000,
          y: 55000,
          z: -5400,
          distance: 120000,
        },
      ],
      events,
      chapter: { n: 2, title: 'Песня над тёмной водой', time: now - 5 * hour },
    },
    chronicle: {
      saga: 'Хроника Пробуждённых',
      prologue: 'Когда погасли звёзды…',
      chronicler: 'Безымянный Бард — хриплый странник.',
      chapters: [
        {
          n: 2,
          time: now - 5 * hour,
          title: 'Песня над тёмной водой',
          text: 'В тени колодца Гирана…\nВторой абзац <b>без разметки</b>.',
          heroes: ['Vega', 'Rose'],
          uk: null,
        },
        {
          n: 1,
          time: now - 40 * hour,
          title: 'Первый шёпот',
          text: 'Начало.',
          heroes: [],
          uk: { title: 'Перший шепіт', text: 'Початок українською.' },
        },
      ],
      threads: [{ id: 'shilen', title: 'Дыхание Шилен', text: 'Под горой проснулись знаки.' }],
      events,
      translating: [],
    },
    'clan?name=Pines': {
      name: 'Pines',
      level: 3,
      leader: 'Rose',
      members: 2,
      max: 20,
      rep: 1200,
      treasury: 120000,
      castle: 'Giran',
      hall: '',
      ally: '',
      wars: ['Oaks'],
      style: 'HONOR',
      motto: 'Слово дано — слово сдержано.',
      founder: 'Vega',
      founded: now - 90 * hour,
      officers: ['Vega'],
      goal: { kind: 'LEVEL', why: 'клан на 4 уровень', cost: 650000, since: now - 20 * hour },
      log: ['Vega внёсла в казну 70 744 из сбережений', 'Vega основала клан Pines'],
      people: [
        { name: 'Rose', merit: 5, given: 77399, joined: now - 80 * hour, online: true },
        { name: 'Vega', merit: 0, given: 0, joined: now - 90 * hour, online: false },
      ],
    },
    sieges: {
      castles: [
        {
          id: 3,
          name: 'Giran',
          owner: 'Pines',
          start: now + 52 * hour,
          on: false,
          open: true,
          attackers: ['Oaks'],
          defenders: ['Pines'],
        },
        {
          id: 1,
          name: 'Gludio',
          owner: '',
          start: now - hour,
          on: true,
          open: false,
          attackers: ['Pines', 'Oaks'],
          defenders: [],
        },
        {
          id: 5,
          name: 'Aden',
          owner: '',
          start: now + 300 * hour,
          on: false,
          open: true,
          attackers: [],
          defenders: [],
        },
      ],
    },
    'diary?player=42': { name: 'Rose', days },
    'market?player=42': {
      lots: [
        {
          id: 900,
          kind: 'SELL',
          owner: 'Sylith',
          bot: true,
          mine: false,
          perUnit: true,
          expires: now + 30 * hour,
          adena: 0,
          barter: '',
          lines: [
            {
              id: 1870,
              name: 'Coal',
              icon: 'icon.etc_coal_i00',
              grade: '',
              category: 'Material',
              count: 40,
              enchant: 0,
              unit: 254,
              barter: '',
              fair: 200,
            },
          ],
        },
        {
          id: 901,
          kind: 'SELL',
          owner: 'Rose',
          bot: false,
          mine: true,
          perUnit: false,
          expires: now + 4 * hour,
          adena: 5000000,
          barter: 'Mithril Ore x200',
          lines: [
            {
              id: 7577,
              name: 'Draconic Bow',
              icon: 'icon.weapon_draconic_bow_i00',
              grade: 'S',
              category: 'Weapon',
              count: 1,
              enchant: 4,
              unit: 0,
              barter: '',
              fair: 48000000,
            },
          ],
        },
        {
          id: 902,
          kind: 'BUY',
          owner: 'Vega',
          bot: true,
          mine: false,
          perUnit: true,
          expires: now + 11 * hour,
          adena: 0,
          barter: '',
          lines: [
            {
              id: 1870,
              name: 'Coal',
              icon: 'icon.etc_coal_i00',
              grade: '',
              category: 'Material',
              count: 500,
              enchant: 0,
              unit: 180,
              barter: '',
              fair: 200,
            },
          ],
        },
      ],
      history: [
        { time: now - 9 * hour, text: 'Vega took lot #880: you gave Coal x20, you got 4 000 adena.' },
      ],
      prices: {
        1870: [
          [day(4), 180, 200, 240, 300],
          [day(0), 210, 225, 250, 90],
        ],
        '7577+4': [[day(3), 51000000, 51000000, 51000000, 1]],
      },
      names: {
        1870: { name: 'Coal', icon: 'icon.etc_coal_i00' },
        7577: { name: 'Draconic Bow', icon: 'icon.weapon_draconic_bow_i00' },
      },
    },
  }
}
/** Answers /api/aden/... of the panel from the world above. @returns false for any other address */
export function answer(route, data) {
  const url = new URL(route.request().url())
  if (!url.pathname.startsWith('/api/aden/')) return false
  const json = data[decodeURIComponent(url.pathname.slice(10) + url.search)]
  route.fulfill(json ? { json } : { status: 404, json: { error: 'unknown ' + url.pathname + url.search } })
  return true
}
