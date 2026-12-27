# Танки як на Lu4

Чотири лінії танків з їхніми третіми професіями: Paladin (Pal), Dark Avenger (DA), Temple Knight (TK), Shillien Knight (SK). Вміння вчаться звичайним деревом професії. Flame Icon, Touch of Eva, Spirit of Shillien та Insane Crusher описані [окремо](../combined_buffs/README.md).

## Нові вміння

| Вміння | Хто | Рівні | Дія |
| --- | --- | --- | --- |
| Shield Strike, 11154 | усі | 40–74 | Удар щитом по цілі й тих, хто за нею, 6–18 цілей. Монстри переходять на танка. Замінює Power Strike |
| Combat Aura, 11155 | усі | 40, 50, 60, 70 | Група, 20 хв: атака й сила лікування +3/4/5/6%, швидкість атаки й магії +2/3/4/5% |
| Royal Sacrifice, 11156 | усі | 49 | Член групи: захист +30%, 90% шкоди по ньому йде танку, 15 с |
| Shield of Faith, 11157 | усі | 58, 66, 74 | Група, 15 с: фіз. захист +900/1200/1500, маг. +600/900/1200, 30/40/50% шкоди йде танку. Відкат 15 хв, на ту саму людину не частіше разу на 2 хв |
| Shield Deflect Magic, 11158 | усі | 60 | Шанс 40% повернути атакувальну магію, 20 хв |
| Iron Shield, 11159, пасивне | усі | 65 | Шкода від 100 з шансом 30% дає захист щита +30% на 10 с |
| Challenge for Fate, 11161 | усі | 72 | Провокує 8–20 ворогів навколо, захист танка +15% на 15 с, відкат 45 с |
| Anti-Magic Armor, 11163 | усі | 75 | Маг. захист +150% на 30 с, відкат 15 хв |
| Incredible Endurance, 11164–11167, пасивне | усі, у кожного своє | 40, 70, 75 | Отримана шкода з шансом 10% дає ефект на 15 с, він росте 5/7/10%. Pal: фіз. захист і отримане лікування. DA: фіз. атака й крит. TK: маг. захист і шанс криту. SK: сила криту й вампіризм 3/4/5% |
| Ready to Fight, 11172, пасивне | усі | 40 | Aggression дає групі на 8 с +5% захисту, отриманого лікування й опору ослабленням |
| Patience, 11174, пасивне | усі | 40 | Отримана шкода з шансом 10% дає силу фіз. умінь +10% на 15 с |
| Skill Mastery, 11150, пасивне | усі | 65 | Фіз. уміння іноді не йде на відкат або діє вдвічі довше |
| Deflect Magic, 11151, пасивне | усі | 69 | Подвоює шанс відбити магію |
| Wisdom, 11152, і Health, 11153, пасивні | усі | 40, 65, 73 | Опір контролю та отруті з кровотечею +10/15/20%. Замінюють 328 і 329, разом з ними не діють |
| Shield Whirlwind, 11176 | TK, SK | 52, 60, 68, 74 | Кидок щита: швидкості цілі −75% на 2 с |
| Summon Smart Cubic, 11177 | TK, SK | 73 | Кубик на 60 хв: лікує або знімає по одному ослабленню. 13 кристалів D |
| Eva's Bane, 11178 | TK | 55–74 | Водяний удар, отримане ціллю лікування −50% на 15 с |
| Dark Armor, 11179 | DA, SK | 40, 46 | Опір святості +7/10 |
| Dark Blade, 11180 | DA, SK | 43 | Зброя б’є темрявою +10 |
| Shillien's Fury, 11181 | Palus, SK | 32, 40, 48, 56, 64, 72 | Швидкість атаки на себе +10/15/20/25/29/33% |
| Shillien's Arcane, 11182 | Palus, SK | 36, 44, 52, 60, 68, 74 | Маг. атака на себе +35/45/55/62/69/75% |

Номери 11160, 11162, 11168–11171, 11173, 11175, 11183–11188 (наслідки вмінь, удари кубиків і пантери) ніхто не вчить. Combat Aura, Royal Sacrifice, Shield of Faith і Touch of Life зникають, щойно хтось із двох виходить із групи.

Дещо звідси Lu4 дає не лише танкам, тому ці рядки в `Knights.xml` стоять і для інших професій, уже зроблених як на Lu4. Wisdom і Health мають барди, хілери, Prophet, Warcryer, Overlord, спойлер і коваль. Skill Mastery та Deflect Magic мають ще й барди. Старі 328 і 329 прибирає з третьої професії генератор кожної групи. Deflect Arrow і Heavy Armor Mastery штатні, тож нові числа діють у всіх, хто їх вивчив. Skill Mastery для магів немає.

## Змінені штатні вміння

| Вміння | Що змінилося |
| --- | --- |
| Final Fortress | Один ранг з 40 рівня. У важкій броні захист +5/8/12/20%, коли HP менше 80/60/40/20% |
| Touch of Life, Touch of Death | З 56, 65, 73 рівня на 30/45/60 с. Death знімає 1–3 підсилення, працює при HP танка менше 75% |
| Physical Mirror (Pal, DA), Magical Mirror (TK, SK) | П’ять рангів з 52 рівня: 10–30% для свого виду ослаблень, 2–10% для іншого |
| Shield Bash (TK, SK) | З 52 рівня, оглушення 2 с, відкат 7 с |
| Shield Slam (Pal, DA) | З 73 рівня, оглушення 9 с і заборона фіз. умінь |
| Knighthood | 64, 72, 78: фіз. захист +25/50/100, захист щита +3/6/12% |
| Vengeance, Fortitude, Soul of the Phoenix | Тепер з 74, 70 і 72 рівня. Vengeance діє й на гравців, відкат 15 хв |
| Ultimate Defense, Vengeance | Танк рухається, але на 90% повільніше |
| Guard Stance | Фіз. захист +120/160/210/270, маг. +90/120/160/210, витрата мани 1,2 |
| Shield Fortress, Deflect Arrow | +420…570 і 8/12/16/20% |
| Heavy Armor Mastery | Шкода від фіз. критів −15…25%, від магічних −10…20% |
| Attack Aura, Defense Aura (TK, SK) | Нові ранги 3–5: +13/14/15% з 52, 62, 72 |
| Aggression | Дальність росте з 400 до 600 |
| Aura of Hate, Sanctuary, Corpse Plague, Holy Aura, Mass Shackling | 8–20 цілей, найближчі першими |
| Arrest, Shackle, Mass Shackling | Ще й провокують монстрів. Arrest з 52 |
| Holy Strike (Pal, TK) | Зветься Divine Strike, з 42 рівня, сила 65–120, швидший |
| Tribunal, Judgment | Базовий шанс криту 15% |
| Angelic Icon | Відкат 5 хв, опір ослабленням +40%, бонуси меча й дробильної за Lu4 |
| Holy Blade, Banish Undead | Тепер і в TK: 43 і 55–74 |
| Aegis Stance | Тепер і в DA: 46 |
| Кубики | Phantom, Viper, Attractive стоять 60 хв. Ослаблення Phantom 30 с, Viper ще й знижує маг. захист на 23% (Gloom) |
| Dark Panther | Не забирає досвід. Вміє Dark Claw, з 60 рівня Fatal Claw, з 68 Cancel |

## Звідки числа

[Концепт Lu4](https://mw5.community/topic/218681-lu4-liberta-ultimata-concept-alpha-1-220626-gamma-update/), його [російський текст](https://mw5.community/topic/218679-lu4-liberta-ultimata-kontsept-alpha-1-220626-gamma-update/), [огляд умінь](https://mw5.community/topic/214830-lu4-umeniya-i-mehaniki/) та описи оновлень: [6](https://mw5.community/topic/219242-patchnout-200726-liberta-ultimata-alpha-1-gamma-update-6/), [9](https://mw5.community/topic/219798-patchnout-100826-liberta-ultimata-alpha-1-global-update-9/), [10](https://mw5.community/topic/219908-patchnout-170826-liberta-ultimata-alpha-1-global-update-10/), [11](https://mw5.community/topic/220012-patchnout-240826-liberta-ultimata-alpha-1-global-update-11/), [12](https://mw5.community/topic/220089-patchnout-310826-liberta-ultimata-alpha-1-global-update-12/), [15](https://mw5.community/topic/220378-patchnout-280926-liberta-ultimata-alpha-1-global-update-15/), [16](https://mw5.community/topic/220504-patchnout-121026-liberta-ultimata-alpha-1-global-update-16/), [20](https://mw5.community/topic/220886-patchnout-141226-liberta-ultimata-alpha-1-global-update-20/), [21](https://mw5.community/topic/220926-patchnout-211226-liberta-ultimata-alpha-1-global-update-21/).

Там, де Lu4 мовчить, вибрали самі:

- сила й мана Shield Strike та Eva's Bane; ненависть від Shield Strike як від Aggression того самого рівня;
- Royal Sacrifice: 30%, 15 с, відкат 60 с; 10 с Iron Shield; 20 хв Shield Deflect Magic; 9 с Shield Slam;
- шанс 10% і 15 с в Incredible Endurance та Patience;
- ціна Touch of Life і Touch of Death у HP;
- рівні рангів Fury й Arcane;
- сила, мана й відкат ударів пантери, частота вмінь кубиків, вигляд Smart Cubic (у клієнті його немає, тому показано Spark Cubic);
- Attack і Defense Aura: замість десяти рангів Lu4 п’ять, бо перші два спільні з іншими професіями.

Не перенесено:

- числа не опубліковані: зниження захисту від ближньої зброї в Tribunal і Judgment, опір скасуванню в Angelic Icon;
- ранги Spirit Barrier, Sprint, Iron Will, мана Fortitude за рівнями, пряма шкода Shield Bash;
- взаємодія Soul of the Phoenix з Noblesse, відкат Shield of Faith при зміні підкласу;
- таланти й інкрустації.

## Бот

- Головне діло те саме: тримати монстрів. На Aggression мана лишається завжди.
- Shield Strike б’є, коли хтось поруч вирвався або мани понад половину. Challenge for Fate: коли вирвалося двоє чи більше або самого танка б’ють троє, а HP менше 60%.
- Royal Sacrifice отримує не танк з HP до 40%, якого б’ють. Shield of Faith: двоє в групі мають менше половини HP. Обидва лише тоді, коли в самого танка HP від 60%.
- Anti-Magic Armor: HP до половини й монстр саме чаклує на танка. Vengeance лише у справжній небезпеці.
- Combat Aura оновлює між боями, у бою тільки якщо її немає на ньому самому.
- Сплячих і незалучених монстрів не чіпає.
- Shield Whirlwind, Eva's Bane, дзеркала, Angelic Icon та обидва Touch лишені живому гравцеві.

## Побудова і перевірка

Усі числа живуть у [генераторі](../../kb/tools/knights.py). Він пише XML умінь, дерева, пантер і кубики, `AiKnightsData.java`, а з `--client` ще й таблицю сусіднього `lineage-rust`. Решту робить `AiKnights.java` через [зміни ядра](hooks.ps1).

```sh
python3 -B kb/tools/knights.py --check --client
trial=$(mktemp -d)
python3 -B tools/party_combat/check.py --family knights --candidate "$trial/GameServer.jar"
python3 -B tools/party_combat/arena.py --classpath "$trial/GameServer.jar" --source-buffs --family knights high
python3 -B tools/party_combat/arena.py --classpath "$trial/GameServer.jar" --source-buffs --family knights Cruma
```

`high` перевіряє дерева й ефекти, `Cruma` удари, кубики, пантеру й рішення бота. Обидві половини можна запускати разом.

Для встановлення зупиніть сервер і виконайте `python3 -B tools/party_combat/check.py --install`. Потім скопіюйте з `src/datapack` у `server/game/data`: `stats/skills/custom/knights.xml`, `stats/npcs/custom/Panthers.xml`, `stats/cubics/knights.xml`, `stats/players/skillTrees` (`Knights.xml`, `2ndClass`: `Paladin.xml`, `DarkAvenger.xml`, `TempleKnight.xml`, `ShillienKnight.xml`; `3rdClass`: `PhoenixKnight.xml`, `HellKnight.xml`, `Eva'sTemplar.xml`, `ShillienTemplar.xml`), а `kb/class_combat.json` в `aibots/kb`. Крок установки 10 копіює весь `src/datapack` сам.
