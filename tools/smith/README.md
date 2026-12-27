# Коваль як на Lu4

Warsmith (57) і Maestro (118) з молотом у важкій броні: бафи на групу, власні удари по площі й корисний голем. Вміння вчаться звичайним деревом професії. Спойлера це не стосується, він описаний [окремо](../spoiler/README.md).

## Вміння

| Вміння | Рівні | Дія |
| --- | --- | --- |
| Mass Hardened Weapon, 11071 | 40, 55, 62, 70 | Група, 20 хв. Фіз. атака +5/6/8/10%. Дробильна: шанс 6/8/10/12% оглушити звичайним ударом на 3 с. Меч, спис, кинджал, кастети: шанс криту +10/12/15/18%. Лук: дальність +50/65/80/100 |
| Mass Hardened Armor, 11072 | 40, 55, 62, 70 | Група, 20 хв. Важка: фіз. захист +8/10/12/15%. Легка: +5/6/8/10%, ухилення +2/3/4/5. Мантія: +5/6/8/10%, відновлення MP +2/2,4/2,8/3,2. Разом з попереднім не діє |
| Blazing Boost, 11062 | 40 | Стрибок до цілі, спільний зі спойлером |
| Crushing Strike, 11067 | 40–74 | Круговий удар дробильною, спільний зі спойлером |
| Expose Weak Point, 11078, пасивне | 52 | Хто б’є коваля, з шансом 10% дістає фіз. захист −20% і +30% до шансу криту по собі, 10 с |
| Forge Guardian, 11076, пасивне | 62, 68, 74 | З дробильною: фіз. атака +5/10/15%, крит +15/30/50. Удари нарощують силу криту до +15% |
| Wrath, 11082 | 62–74 | Спис: забирає 12–30% CP. Замінює 320 |
| Master of Combat, 11087, пасивне | 64, 72, 78 | Фіз. атака +25/50/100, CP +3/4/5%. Замінює 430 |
| Earthquake, 11081 | 68, 70, 72, 74 | Спис: круговий удар по 6–18 цілях. Забирає 120 HP. Замінює 347 |
| Braveheart, 11083 | 68 | 1000 CP одразу і 66 за секунду 15 с. Замінює 440 |
| Mechanist Spirit, 11074 | 70 | Швидкість атаки +10%, удари молотом можуть додати 25% до сили вмінь на 5 с |
| Parry Stance, 11084, і Riposte Stance, 11085 | 70 | Стійки захисту й відбиття. Замінюють 339 і 340 |
| Armor Crush, 11080 | 75 | Удар по 6–18 цілях: оглушення 5 с, захист −30%. Забирає 180 HP. Замінює 362 |
| Final Secret, 11086 | 75 | 30 с сила вмінь +30% |
| Battle Roar, 121 | від 40 | Штатне вміння |

| Голем | Рівні | Дія |
| --- | --- | --- |
| Summon Mechanic Golem, 25 | 28–72 | 20 Spirit Ore за виклик і 10 кожні 4 хв замість кристалів. Досвіду не забирає. З рангу 5 (55 рівень) б’є двох ворогів |
| Mech Cannon, 11088 | за рівнем голема | Постріл силою від 46 до 2617, ігнорує щит |
| Repair Golem, 11090 | 40 | +8% HP |
| Golem Reinforcement, 11091 | 40, 52, 64 | Фіз. захист +3/4/5%, HP +6/8/10%, поверх інших бафів |
| Strengthen Golem, 11092 | 43, 55, 67 | Фіз. атака +3/4/5%, швидкість атаки +3/5/7%, поверх інших бафів |

Номери 11073, 11075, 11077, 11079 (наслідки вмінь) і 11089 (природа голема) ніхто не вчить. Груповий баф коваля не займає місця серед бафів і зникає при виході з групи.

## Звідки числа

Більшість чисел взята з [концепту Lu4](https://mw5.community/topic/218681-lu4-liberta-ultimata-concept-alpha-1-220626-gamma-update/) та описів оновлень на тому ж форумі: [6](https://mw5.community/topic/219243-patchnote-200726-liberta-ultimata-alpha-1-gamma-update-6/), [11](https://mw5.community/topic/220013-patchnote-240826-liberta-ultimata-alpha-1-global-update-11/), [12](https://mw5.community/topic/220091-patchnote-310826-liberta-ultimata-alpha-1-global-update-12/), [16](https://mw5.community/topic/220505-patchnote-121026-liberta-ultimata-alpha-1-global-update-16/), [18](https://mw5.community/topic/220712-patchnote-091126-liberta-ultimata-alpha-1-global-update-18/).

Там, де Lu4 мовчить, вибрали самі:

- рівні рангів 2–4 обох Hardened, 3 с оглушення, уся мана;
- втрата HP: 180 в Armor Crush, 120 в Earthquake;
- сила Earthquake: Whirlwind того самого рівня × 1,6;
- базовий шанс оглушення Armor Crush 40%, діє загальна межа сервера 25%. Для Hardened Weapon і Expose Weak Point ця межа знята, інакше їхній шанс рахувався б двічі;
- Expose Weak Point: шанс 10%, 10 с; шанс зняти ціль 60%;
- 20 руди на виклик голема, 10 кожні 4 хв; рівні й ціна його бафів і ремонту.

Не перенесено: Merchant Golem, книги для Braveheart і Final Secret, загальні зміни всіх воїнів, зсув рівнів Create Item, слабша War Frenzy, дебаф −10% від Crushing Strike, старі гілки заточування Wrath. Mortal Blow лишився в книзі.

## Бот

- Hardened Weapon дає групі, що б’є, Hardened Armor групі магів. Робить це між боями, коли поруч дві третини групи. У бою лише тоді, коли сам без бафа.
- Удари по площі тільки за правилом танків: сплячих і незалучених монстрів не чіпає.
- Armor Crush лише коли має понад 55% HP. Final Secret на рейді або коли ворогів четверо й більше.
- Чверть мани тримає про запас. Руду для голема докуповує, ремонтує його між боями.
- Стійки, Braveheart і Wrath корисні тільки проти гравців, бот їх не чіпає.

## Побудова і перевірка

Усі числа живуть у [генераторі](../../kb/tools/smith.py). Він пише XML умінь, дерева й големів, `AiSmithData.java`, а з `--client` ще й таблицю сусіднього `lineage-rust`. Решту робить `AiSmith.java` через [зміни ядра](hooks.ps1).

```sh
python3 -B kb/tools/smith.py --check --client
trial=$(mktemp -d)
python3 -B tools/party_combat/check.py --candidate "$trial/GameServer.jar"
python3 -B tools/party_combat/arena.py --classpath "$trial/GameServer.jar" --source-buffs --smith
```

Для встановлення зупиніть сервер і виконайте `python3 -B tools/party_combat/check.py --install`. Потім скопіюйте з `src/datapack` у `server/game/data`: `stats/skills/custom/smith.xml`, `stats/npcs/custom/Golems.xml`, `stats/players/skillTrees` (`Smith.xml`, `2ndClass/Warsmith.xml`, `3rdClass/Maestro.xml`), а `kb/class_combat.json` і `kb/class_tactics.json` в `aibots/kb`. Клієнт збирається так само, як для спойлера.
