# Групові вміння

Нові ранги вивчаються через звичайне дерево професії. Персонаж потрібного рівня отримує їх при вході, зміні професії або підвищенні рівня. Старі вміння, їхні рівні заточування й номери комірок залишаються у збереженні. Книга та панель показують актуальні вміння поточного класу. Якщо на панелі були обидві частини пари, обидві кнопки працюють і зберігають свої місця. Поки заміна недоступна, працює початкове вміння.

## Бафи

| Ефект | Поєднує | Рівні персонажа | Професії після другого переходу |
| --- | --- | --- | --- |
| Combat | Might + Shield | 7–70 | Prophet, Elven Elder, Shillien Elder, Warcryer, Overlord |
| Magic | Empower + Magic Barrier | 20–70 | усі п’ять |
| Rampage | Haste + Vampiric Rage | 25–70 | Prophet, Shillien Elder, Warcryer, Overlord |
| Critical Attack | Focus + Death Whisper | 20–70 | усі п’ять |
| Condition | Blessed Body + Blessed Soul | 40–70 | Prophet, Warcryer, Overlord |
| Shield Defence | Bless Shield + Advanced Block | 40–70 | Prophet, Elven Elder |
| Movement | Wind Walk + Agility | 20–52 | усі п’ять |

Прості бафи мають номери 11001–11007, групові версії 31001–31007. Варіанти для Warcryer і Overlord мають номери 11011–11017 і 11021–11027, за винятком Shield Defence. Орк-шаман починає з групових заклять. Після переходу в Overlord кланові вміння замінюють групові в міру вивчення. Наприклад, Combat of Pa’agrio доступний із 42-го рівня. Під час порівняння сили враховується спільна шкала обох професій.

Одна пара займає одну комірку ефектів. Її складові повторно не додаються. Block Shield і Block Wind Walk зберігають дію. Ранній окремий баф залишається доступним лише до вивчення заміни. Бафи діють 20 хвилин. Як і для інших місцевих групових бафів, масова версія коштує вдвічі більше мани. Для орчих варіантів застосовано потрійну базову вартість.

## Барди

Swordsinger і Bladedancer вивчають ті самі 14 ритмів, включно з наступними професіями. Номери 11031–11044. Перші рівні Power, Defense, Critical, Rage, Body і Benefit відкриваються на 40, 42, 44, 46, 48 і 50. На 60 доступні Divine, Cyclonic і Magmatic, на 62 — Reflection, на 70 — Clarity, на 73 — Shadows, на 75 — Dominance і Resistance.

Звичайні ритми діють 10 хвилин за місцевим правилом. Shadows діє 60 секунд і вдвічі зменшує кінцеву швидкість. Чотири стихійні ритми діють 120 секунд і взаємно замінюються. Divine захищає від світла й темряви, Cyclonic від води й вітру, Magmatic від вогню й землі. Resistance захищає від усіх шести стихій. Кожен активний ритм множить витрати мани на наступний на 1,5. Слабший ранг того самого ритму не замінює сильніший. Боти враховують склад групи, доступну ману та активні ритми. Shadows вмикає сам гравець.

## Танки

На 68-му та 75-му рівнях кожен клас отримує два ранги власного вміння.

| Клас | Вміння | Дія |
| --- | --- | --- |
| Paladin | Flame Icon, 11051 | Обидва захисти, критичні удари за типом зброї й опір ослабленням. Angelic Icon витісняє Flame Icon лише в самого паладина. |
| Temple Knight | Touch of Eva, 11052 | Одразу відновлює 50% максимального здоров’я, потім 20 або 30 HP за секунду. Додає ухилення, захист від спалювання мани й ослаблень. |
| Shillien Knight | Spirit of Shillien, 11053 | Підвищує фізичну та магічну атаку, критичні удари за типом зброї й вампіризм у ближньому бою. |
| Dark Avenger | Insane Crusher, 11054 | Удар навколо персонажа по 6–18 цілях, якщо ворогів достатньо. На 15 секунд може зменшити опір ослабленням та отримане лікування на 15 або 25%. На шанс впливає CON. |

Перші три діють 30 секунд, коштують 650 або 850 HP, відновлюються 5 або 3 хвилини. Вони дають швидкість руху й атаки. Одночасно діє одне підсилення танка та один захисний ритм барда. Кожне прив’язане до своєї групи. Через 30 секунд після вступу їх можна застосувати, якщо попереднє відновлення вже завершилося. Вихід з групи прибирає ефект з персонажа і його призваної істоти. Вихід автора прибирає його ефект з усієї групи. Вивчення нового рангу не скидає відновлення.

Insane Crusher має окреме фіксоване відновлення 60 секунд. Сила удару становить [2905 і 4065 за рангами](https://la2wiki.com/lu4/skill/insane-crusher). Довідник наводить ціну 60 MP для першого рангу. У нас вона зберігається й для другого. Радіус 200, базовий шанс критичного удару 20% та початковий шанс ослаблення 80% — параметри цієї реалізації. Вартість [Flame Icon](https://la2wiki.com/lu4/skill/flame-icon) на другому ранзі узгоджено з двома іншими груповими вміннями танків. Дальність групових умінь, час застосування та частину витрат мани адаптовано до місцевого сервера. Боти не застосовують кругову атаку поряд зі сплячим чи незалученим монстром. Рішення про витрати HP гравця залишається за ним.

## Побудова і перевірка

Спільним джерелом є [генератор](../../kb/tools/combined_buffs.py). Він створює дві таблиці XML і перелік замін для Java. Параметр `--client` додатково створює таблицю рангів у сусідньому проєкті `lineage-rust`. Обидва проєкти збираються окремо з уже створених файлів. Клієнт завантажує доповнення для Interlude та складає значки зі своїх локальних ресурсів. Початкові файли клієнта залишаються без змін.

З кореня серверного проєкту на Mac можна запустити перевірки до встановлення. Параметр `--source-buffs` копіює обидва XML тільки в тимчасовий світ. Кожен запуск арени використовує окрему базу даних і локальні порти.

```sh
python3 -B kb/tools/combined_buffs.py --check --client
trial=$(mktemp -d)
python3 -B tools/party_combat/check.py --candidate "$trial/GameServer.jar"
python3 -B tools/party_combat/arena.py --classpath "$trial/GameServer.jar" --source-buffs --combined --logs "$trial/packets"
python3 -B tools/party_combat/arena.py --classpath "$trial/GameServer.jar" --source-buffs --contracts
python3 -B tools/party_combat/arena.py --classpath "$trial/GameServer.jar" --source-buffs all field 1
```

Етапи 09 і 10 звичайного встановлення підключають зміни ядра та копіюють таблиці. На Mac із зупиненим сервером архів встановлює `python3 -B tools/party_combat/check.py --install`. Потрібно також скопіювати обидва файли зі [статистики вмінь](../../src/datapack/stats/skills/custom/combined_buffs.xml) і [дерева професій](../../src/datapack/stats/players/skillTrees/CombinedBuffs.xml) за тими самими відносними шляхами з `src/datapack` до `server/game/data`. Після цього команда `python3 -B tools/party_combat/arena.py --combined` перевіряє саме встановлені дані.

У корені клієнта виконайте ці команди з того самого термінала. Перший тест читає пакети книги вмінь та обох панелей тестових персонажів без входу у світ гравця.

```sh
KILLER_SKILL_PACKETS="$trial/packets" ./build.sh test -p killer-world --test combined_skills -- --ignored
KILLER_CLIENT_DIR="$PWD/../repo/client" ./build.sh test -p killer-assets --lib combined:: -- --include-ignored
./build.sh test -p killer --bin killer
./build.sh build --release -p killer
```

## Джерела Lu4

- [Рівні й параметри бафів, ритмів і чотирьох танків](https://mw5.community/topic/218681-lu4-liberta-ultimata-concept-alpha-1-220626-gamma-update/).
- [Витрати мани та заміна ритмів](https://mw5.community/topic/220013-patchnote-240826-liberta-ultimata-alpha-1-global-update-11/), [стихійні пари й назви бафів](https://mw5.community/topic/220379-patchnote-280926-liberta-ultimata-alpha-1-global-update-15/), [ліміти кругових ударів](https://mw5.community/topic/220505-patchnote-121026-liberta-ultimata-alpha-1-global-update-16/) та [прив’язка до групи](https://mw5.community/topic/220613-patchnote-261026-liberta-ultimata-alpha-1-global-update-17/).
- Довідник для [Touch of Eva](https://masterwork.wiki/lu4/skill/31174-touch-of-eva/1), [Spirit of Shillien](https://masterwork.wiki/lu4/skill/31175-spirit-of-shillien/2), [Dark Avenger](https://masterwork.wiki/lu4/class/6-darkavenger/all) та [Magmatic Rhythm](https://masterwork.wiki/lu4/skill/308-magmatic-rhythm/1).
