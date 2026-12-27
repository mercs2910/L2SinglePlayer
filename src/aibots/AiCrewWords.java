/*
 * Local (captain's brigade, 24.12): what the captain orders his crew in his own words (RU / UK), without a model.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class AiCrewWords
{
	enum Cmd
	{
		MENU,
		AUTO_ON,
		AUTO_OFF,
		CHIEF,
		/** Everyone takes a monster of his own. */
		SPREAD,
		PULL,
		PULL_OFF,
		SLEEP,
		RETREAT,
		CAREFUL,
		HARD,
		NORMAL,
		PLACES,
		BOSS,
		GOAL,
		GOAL_LEVEL,
		GOAL_ADENA,
		GOAL_WEAPON,
		CAMP,
		CAMP_OFF,
		SCORE,
		BET,
		BET_DEATH,
		BET_KILLS,
		RIVALS,
		RIVALS_IGNORE,
		GATHER,
		/** The kind of the pack ({@code what} - {@link AiCrewPack.Pack}, {@code null} - the window). */
		SQUAD,
		/** "Go and get yourself a wolf" ({@link AiCrewWolf}), without a name - to everybody. */
		WOLF,
		WOLF_OFF,
		/** "Go and pass the profession" ({@link AiCrewProf}); {@code what} - the names by a comma, {@code null} - all, "" - not said. */
		PROF,
		PROF_OFF,
		/** "Go and do a quest" ({@link AiCrewQuest}); {@code who} does it, {@code number} - the quest, {@code what} - the helpers by a comma; a trade is "@BUFF". */
		QUEST,
		QUEST_OFF,
		/** The tactic of the pack; {@code what} - the captain's wish, {@code null} - show it. */
		TACTIC
	}

	/**
	 * @param who the companion named in the line, or {@code null}
	 * @param number the level / the adena of a goal, else 0
	 * @param what the weapon of a goal ("BOW", "SWORD"...), else {@code null}
	 */
	record Order(Cmd cmd, String who, int number, String what)
	{
	}

	private static final String B = "(?<!\\p{L})";
	private static final String E = "(?!\\p{L})";
	private static final Pattern STOP = p("(?:не|хватит|перестан\\p{L}*|прекра\\p{L}*|стоп|досить|годі|припин\\p{L}*|выключ\\p{L}*|вимкн\\p{L}*|вимик\\p{L}*|отключ\\p{L}*|конец|кінець)");
	private static final Pattern AUTO = p("(?:авто ?(?:бой|бою|боя|бій|бої|бою)|афк|afk|(?:мною|за меня|за мене) (?:\\p{L}+ ){0,2}(?:бот|кер|управл|рул|граєш|играешь|грай|играй)\\p{L}*)");
	private static final Pattern BACK = Pattern.compile("^(?:все |усе |так |ну )*(?:я )?(?:(?:уже |вже |снова |знову |опять )?(?:тут|вернулся|вернулась|повернувся|повернулась|за клавиатурой|за клавіатурою)|(?:дальше |далі )?сам (?:играю|граю|поведу|буду)|беру (?:управление|керування))$");
	private static final Pattern CHIEF = p("(?:главн(?:ый|ая|ым|ой)|головн(?:ий|а|им|ою)|старш(?:ий|ая|а|ой|им|ою)|командуй|командуеш|командуешь|лидер|лідер|ведеш|ведешь)");
	private static final Pattern SPREAD = p("(?:(?:кожен|кожний|каждый) (?:\\p{L}+ ){0,3}(?:свого|своего|свою|своїх|своих)|врозсип|врассыпную|вроссыпь|(?:роз|раз)б(?:и|е)ра\\p{L}* (?:моб|ціл|цел|монстр)\\p{L}*)");
	private static final Pattern PULL = p("(?:(?:по|при)?тягни|(?:при)?тяни|тягай|тягати|тягнути|тащи|таскай|пуль|пули|пулл|пулить|пулити|агри)");
	private static final Pattern SLEEP = p("(?:приспи|усыпи|усипи|приспати|усыпить|слип|сліп|законтроль|заморозь|обездвижь|знерухом)");
	private static final Pattern RETREAT = p("(?:відступа\\p{L}*|відступ|отступа\\p{L}*|отступ|отходим|відходимо|тікаємо|тікаєм|тікайте|убегаем|бежим|біжимо|уходим|сматываемся|змиваємось|валим отсюда|валимо звідси)");
	private static final Pattern CAREFUL = p("(?:обережн\\p{L}*|осторожн\\p{L}*|аккуратн\\p{L}*|акуратн\\p{L}*|не поспіша\\p{L}*|не спеш\\p{L}*)");
	private static final Pattern HARD = p("(?:жорстк\\p{L}*|жорсткіш\\p{L}*|жестк\\p{L}*|жестче|без (?:пауз|перерв|перерывов|отдыха|відпочинку)|на повну|по полной)");
	private static final Pattern NORMAL = p("(?:як завжди|как обычно|як зазвичай|обычный режим|звичайний режим|нормальный темп|нормальний темп)");
	private static final Pattern PLACES = p("(?:куда|куди) (?:\\p{L}+ ){0,3}(?:пойдем|пойти|идем|двинем|сходим|поедем|отправимся|підемо|піти|йдемо|ідемо|рушимо|рушаємо|поїдемо|гайда)");
	private static final Pattern BOSS = p("(?:бос(?:с)?(?:а|у|ом|и|ы|ів|ов)?|рейд(?:а|у|ы|и)?|рб)");
	private static final Pattern GO = p("(?:ид|йд|ід|пойд|підем|піш|пош|завал|убь|убит|вбит|вбє|вбьє|вбємо|полюв|охот|гайда|го|валим|бер|давай|збир|собир|хочу|нужен|треба)\\p{L}*");
	private static final Pattern GOAL = p("(?:цель|ціль|мета|мету|план|задание|завдання) (?:\\p{L}+ )?(?:на )?(?:вечер|вечір|вечора|сегодня|сьогодні)");
	private static final Pattern LEVEL = p("(?:возьм|візьм|бер|кача|докач|апн|дійд|дойд|доб|догон)\\p{L}* (?:\\p{L}+ ){0,3}?(\\d{1,2}) ?(?:й|ый|го|ий|і)? ?(?:уров|рівен|рівн|рівня|лвл|левел|lvl)\\p{L}*");
	private static final Pattern SAVE = p("(?:назбира|назбір|накоп|насобира|собер|соберем|збер|зібра|заробим|заробл|зароб|заработа)\\p{L}*");
	private static final Pattern ADENA = p("(\\d{1,9}) ?(к|тис|тыс|тысяч|тисяч|кк|млн)? ?(?:адени|адены|аден|адену)");
	private static final Pattern CAMP = p("(?:привал\\p{L}*|перекур|перепочин\\p{L}*|(?:біля|возле|у|до) (?:вогнища|багаття|костра))");
	private static final Pattern CAMP_OFF = Pattern.compile("^(?:все |всі |усі )?(?:підйом|подъем|встаем|встаємо|рушаємо|рушаєм|выдвигаемся|поехали дальше|йдемо далі|идем дальше)$");
	private static final Pattern SCORE = p("(?:кто|хто) (?:\\p{L}+ ){0,3}(?:набил|набив|убил|вбив|настрелял|настріляв|нафрагал|наколотил|наколотив)|(?:рахунок|статистика|счет) (?:пачки|пати|паті|бригади|бригады)");
	private static final Pattern BET = p("(?:спорю|спорим|споримо|поспорим|посперечаємось|сперечаємось|закладаюсь|забьемся|парі|(?:бюсь|бьюсь) об заклад)");
	private static final Pattern DIES = p("(?:помр|помре|умр|впад|упад|здохн|сдохн|поляж|ляж|скопит|скопыт|помер)\\p{L}*");
	private static final Pattern MORE = p("(?:больше|більше)");
	private static final Pattern RIVALS = p("(?:виклика|викличе|викличем|вызыва|вызов|вызовем|виклич)\\p{L}* (?:\\p{L}+ ){0,2}(?:їх|их|суперник\\p{L}*|соперник\\p{L}*|конкурент\\p{L}*|на бій|на бой)|(?:забьем|забємо) (?:стрелку|стрілку)");
	private static final Pattern IGNORE = p("(?:ігнор\\p{L}*|игнор\\p{L}*|не звертай\\p{L}* уваги|не обращай\\p{L}* внимания)");
	private static final Pattern GATHER = Pattern.compile("^(?:все |всі |усі |давайте |пачка |бригада )*(?:сбор|збір|збираємось|збираємося|собираемся|в пати|в паті|в группу|в групу|збираємо пачку|собираем пачку|зібрались|собрались)$");
	private static final String[][] SQUADS =
	{
		{ "QUEEN", "крит\\p{L}*|корол[еє]в\\p{L}*" },
		{ "OWN", "без найм\\p{L}*|без наем\\p{L}*|(?:лише|тільки|только) (?:свої|свои|своїх|своих|четвірка|четверка)|(?:своя|наша|стара|старая) (?:четвірка|четверка)" },
		{ "CRAFT", "(?:з |із |с )?(?:ковал\\p{L}*|кузнец\\p{L}*|крафтер\\p{L}*|гном\\p{L}*)" },
		{ "SPOIL", "спойл\\p{L}*|споил\\p{L}*|спойлпак\\p{L}*" },
		{ "WOLF", "вовк\\p{L}*|волк\\p{L}*|варк|варком|варка|варкраєр\\p{L}*|варкраер\\p{L}*" },
		{ "SUMMON", "сумон\\p{L}*|самон\\p{L}*|саммон\\p{L}*|кіт|котом|кошк\\p{L}*|кішк\\p{L}*" },
		{ "SONGS", "на піснях|на песнях|пісн\\p{L}* (?:і|та) танц\\p{L}*|свс\\p{L}*|сонг\\p{L}*" },
		{ "ARCHERS", "лучник\\p{L}*|арчер\\p{L}*|стрілк\\p{L}*|стрілець|стрільц\\p{L}*|стрелк\\p{L}*" },
		{ "MAGES", "маг|маги|магів|магов|магами|магпак\\p{L}*|маг пак\\p{L}*|чаклун\\p{L}*|чарівник\\p{L}*" },
		{ "AOE", "аое|aoe|фармпак\\p{L}*|натовп\\p{L}*|толп\\p{L}*|списник\\p{L}*|копейщик\\p{L}*" },
		{ "MELEE", "мілі|мили|мілішник\\p{L}*|милишник\\p{L}*|ближн\\p{L}* б(?:ій|ою|ой|оя)|рукопаш\\p{L}*" }
	};
	/** At the beginning of the line: "тактика: луки хай чекають", not a talk about it. */
	private static final Pattern TACTIC = Pattern.compile("^(?:(?:давай|давайте|наша|нова|новая|зміни|зміним|змінимо|смени|поменяй|покажи|яка|какая|перепиши|напиши) (?:у нас |новую |нову |нашу )?)?тактик(?:а|у|и|ою|ой)" + E);
	private static final Pattern WOLF = p("(?:вовк(?:а|и|ів|ом|ами)?|волк(?:а|и|ов|ом|ами)?|вовчик(?:а|и|ів)?|волчонк(?:а|и|ов)|вовченя)");
	private static final Pattern FOR_SELF = p("(?:собі|соби|себе|всі|усі|все|кожен|каждый|квест(?:а|у|и)?)");
	private static final Pattern GET = p("(?:(?:з|с)?роб(?:и|ити|имо|іть|ить|ите)|с?дела(?:й|йте|ть)|заведи(?:те)?|завести|заводь(?:те)?|здобудь(?:те)?|здобути|приручи(?:те|ти|ть)?|добудь(?:те)?|отримай(?:те)?|получи(?:те)?|(?:і|й|и)ди(?:те)?|іді|йдіть|ідіть|пі(?:ди|діть)|квест(?:а|у|и)?)");
	private static final Pattern WOLF_BACK = p("(?:поверта(?:й|йся|йтеся|йтесь|йсь)|возвраща(?:й|йся|йтесь)|назад|кидай|бросай|забудь|почекає|подождет|потім|потом)");
	private static final Pattern PROF = p("(?:проф(?:а|у|и|ою)?|професі\\p{L}*|професси\\p{L}*)");
	private static final Pattern PASS = p("(?:пройд(?:и|іть|ите)|проход(?:ь|ьте|и|ите)|пройти|проходити|проходить)");
	private static final Pattern YOU = p("(?:(?:і|й|и)д(?:и|іть|ите)|іді|йдіть|ідіть|піді(?:ть)?|сход(?:и|іть|ите)|(?:з|с)?роб(?:іть|ите)|с?делайте|пройд(?:и|іть|ите)|проход(?:ь|ьте|ите))");
	private static final Pattern ALL = p("(?:всі|усі|все|каждый|кожен)");
	private static final Pattern QUEST = p("(?:квест\\p{L}*|завданн\\p{L}*|задани\\p{L}*)");
	/** "Let us do it together" is not an errand: the pack takes the captain's quests by itself. */
	private static final Pattern WITH_ME = p("(?:мне|мені|нам|(?:давай(?:те)?|пошли|пішли) (?:разом|вместе)|(?:пошли|пішли) (?:с?делать|(?:з|с)?робити)|(?:зі|со|разом зі|вместе со) (?:мною|мной)|(?:з|с) (?:нами|нам)|ми|мы|(?:з|с)?робимо|(?:с)?делаем|підемо|пойдем|йдемо|идем)");
	private static final Pattern SEND = p("(?:відправ\\p{L}*|отправ\\p{L}*|пошли|надішли|візьми|возьми|допомо\\p{L}*|помо[гж]\\p{L}*|виконай(?:те)?|выполни(?:те)?)");
	private static final Pattern HELP = p("(?:допомо\\p{L}*|помо[гж]\\p{L}*)");
	private static final Pattern SHOTS = p("(?:сос(?:ок|к)\\p{L}*|новач\\p{L}*|новичк\\p{L}*)");
	/** The number beside the word only: "104", not "15 skeletons". */
	private static final Pattern QUEST_ID = Pattern.compile("(?:(?:квест|завдан|задан)\\p{L}* (?:номер )?(\\d{1,3})(?!\\d)|(?<!\\d)(\\d{1,3}) (?:квест|завдан|задан))");
	/** {@link #GET} without the quest itself, {@link #WOLF_BACK} without the words of any talk. */
	private static final Pattern QUEST_GET = p("(?:(?:з|с)?роб(?:и|ити|іть|ить|ите)|с?дела(?:й|йте|ть)|отримай(?:те)?|получи(?:те)?|(?:і|й|и)ди(?:те)?|іді|йдіть|ідіть|пі(?:ди|діть))");
	private static final Pattern FILLER = p("(?:для|щоб|чтобы|щоби|свій|свой|свого|своего|собі|себе|йому|ему|їй|разом|вместе|будь|ласка|пожалуйста|якийсь|какой|нибудь|небудь|зробил[иа]|сделал[иа]|зараз|сейчас|давай(?:те)?)");
	private static final Pattern QUEST_BACK = p("(?:поверта(?:й|йся|йтеся|йтесь|йсь)|возвраща(?:й|йся|йтесь)|кидай(?:те)?|бросай(?:те)?|почекає|подождет)");
	private static final String[][] TRADES =
	{
		{ "@BUFF", "баф+ер\\p{L}*" },
		{ "@HIT", "дд\\p{L}*|дамаг\\p{L}*|дпс" },
		{ "@HEAL", "[хг][іи]л\\p{L}*|лікар\\p{L}*|лекар\\p{L}*" },
		{ "@TANK", "танк\\p{L}*" },
		{ "@MAGE", "маг(?:а|у|ом|ові)?" }
	};
	private static final Pattern SQUAD = p("(?:магпак|фармпак|мініпак|минипак|фулпак|пак|паку|пака|паком|склад|складу|состав)");
	private static final Pattern MINI_PACK = p("(?:м[іи]н[іи] ?пак\\p{L}*)");
	private static final Pattern FULL_PACK = p("(?:фул+ ?пак\\p{L}*|повн\\p{L}* пак\\p{L}*|полн\\p{L}* пак\\p{L}*)");
	private static final String[][] DUOS =
	{
		{ "BUFF", "бафер|баффер|ауріел|ауриэл" },
		{ "HEAL", "хіл|хил|лікар|лекар|степан" },
		{ "MANA", "ман|елені|элени" }
	};
	private static final Pattern SQUAD_VERB = p("(?:створи|створити|створюємо|создай|создать|создаем|збира(?:ємо|єм|й|ю)|собира(?:ем|й|ю)|збери|собери|наймай|найми|наймаємо|нанимай|нанимаем|будемо|будем|граємо|играем|переходимо|переходим|міняємо|меняем|зміни|смени|зроби|сделай|обираю|выбираю)");
	private static final String[][] WEAPONS =
	{
		{ "BOW", "лук" },
		{ "SWORD", "меч", "мечь", "сабл", "катан" },
		{ "DAGGER", "кинджал", "кинжал", "ніж", "нож" },
		{ "BLUNT", "дубин", "булав", "молот", "посох", "сокир", "топор" },
		{ "POLE", "спис", "копь", "копьё", "алебард" },
		{ "FIST", "кастет", "кігт", "когт" },
		{ "DUAL", "дуал", "парні", "парные" }
	};

	private AiCrewWords()
	{
	}

	private static Pattern p(String regex)
	{
		return Pattern.compile(B + "(?:" + regex + ")" + E);
	}

	static String normalize(String text)
	{
		return text.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("['’ʼ`]", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
	}

	/** Pure (test). @return the order in the line, or {@code null} - not one of these: the usual way (a short command, the model) */
	static Order parse(String text)
	{
		if ((text == null) || text.isBlank())
		{
			return null;
		}
		final String t = normalize(text);
		final List<String> words = List.of(t.split(" "));
		if (words.size() > 30)
		{
			return null;
		}
		final String who = words.stream().map(AiCompanion::spoken).filter(java.util.Objects::nonNull).findFirst().orElse(null);
		final boolean ask = text.contains("?");
		final boolean stop = STOP.matcher(t).find();
		if (AUTO.matcher(t).find() && !ask)
		{
			return of(stop ? Cmd.AUTO_OFF : Cmd.AUTO_ON, who);
		}
		if (TACTIC.matcher(t).find())
		{
			final String wish = TACTIC.matcher(t).replaceFirst("").trim();
			return new Order(Cmd.TACTIC, null, 0, ask || wish.split(" ").length < 2 ? null : text.trim());
		}
		if (words.size() > 14)
		{
			return null;
		}
		if (WOLF.matcher(t).find() && !ask && ((who != null) || FOR_SELF.matcher(t).find()))
		{
			final boolean get = GET.matcher(t).find();
			if (get || WOLF_BACK.matcher(t).find())
			{
				return of(!get || stop || WOLF_BACK.matcher(t).find() ? Cmd.WOLF_OFF : Cmd.WOLF, who);
			}
		}
		if (PROF.matcher(t).find() && !ask)
		{
			final List<String> names = words.stream().map(AiCompanion::spoken).filter(java.util.Objects::nonNull).distinct().toList();
			final boolean back = WOLF_BACK.matcher(t).find();
			final boolean go = GET.matcher(t).find() || PASS.matcher(t).find();
			if (back || (go && (!names.isEmpty() || YOU.matcher(t).find())))
			{
				return new Order(back || stop ? Cmd.PROF_OFF : Cmd.PROF, who, 0, !names.isEmpty() ? String.join(",", names) : ALL.matcher(t).find() ? null : "");
			}
		}
		if (QUEST.matcher(t).find() && !ask)
		{
			final Order quest = quest(t, words, stop);
			if (quest != null)
			{
				return quest;
			}
		}
		final int own = words.size() - (who == null ? 0 : 1);
		if (t.matches("(?:меню|меню бригади|пульт|crew|покажи меню|відкрий меню|открой меню)"))
		{
			return of(Cmd.MENU, null);
		}
		if (who == null)
		{
			final Order squad = squad(t, own, ask, stop);
			if (squad != null)
			{
				return squad;
			}
		}
		if (PLACES.matcher(t).find())
		{
			return of(Cmd.PLACES, who);
		}
		if (SCORE.matcher(t).find())
		{
			return of(Cmd.SCORE, who);
		}
		if (GOAL.matcher(t).find())
		{
			return of(Cmd.GOAL, who);
		}
		if (BOSS.matcher(t).find() && GO.matcher(t).find() && !stop)
		{
			return of(Cmd.BOSS, who);
		}
		if (BET.matcher(t).find())
		{
			return of(who == null ? Cmd.BET : DIES.matcher(t).find() ? Cmd.BET_DEATH : MORE.matcher(t).find() ? Cmd.BET_KILLS : Cmd.BET, who);
		}
		final Matcher level = LEVEL.matcher(t);
		if (level.find() && !stop && !ask)
		{
			return new Order(Cmd.GOAL_LEVEL, who, Integer.parseInt(level.group(1)), null);
		}
		if (SAVE.matcher(t).find() && !stop && !ask)
		{
			final Matcher adena = ADENA.matcher(t);
			if (adena.find())
			{
				final String k = adena.group(2);
				final long n = Long.parseLong(adena.group(1)) * (k == null ? 1L : k.equals("кк") || k.equals("млн") ? 1_000_000L : 1_000L);
				return new Order(Cmd.GOAL_ADENA, who, (int) Math.min(n, 2_000_000_000L), null);
			}
			final String weapon = weapon(t);
			if (weapon != null)
			{
				return new Order(Cmd.GOAL_WEAPON, who, 0, weapon);
			}
		}
		if (ask)
		{
			return null;
		}
		if (RIVALS.matcher(t).find() && !stop)
		{
			return of(Cmd.RIVALS, who);
		}
		if (IGNORE.matcher(t).find() && (own <= 5))
		{
			return of(Cmd.RIVALS_IGNORE, who);
		}
		if (BACK.matcher(t).find())
		{
			return of(Cmd.AUTO_OFF, who);
		}
		if ((who != null) && CHIEF.matcher(t).find() && !stop)
		{
			return of(Cmd.CHIEF, who);
		}
		if (CAMP_OFF.matcher(t).find())
		{
			return of(Cmd.CAMP_OFF, who);
		}
		if (GATHER.matcher(t).find())
		{
			return of(Cmd.GATHER, who);
		}
		if (own > 6)
		{
			return null; // A long sentence with one of these words is talk.
		}
		if (SPREAD.matcher(t).find() && !stop && !WOLF.matcher(t).find())
		{
			return of(Cmd.SPREAD, null);
		}
		if (PULL.matcher(t).find())
		{
			return of(stop ? Cmd.PULL_OFF : Cmd.PULL, who);
		}
		if (CAREFUL.matcher(t).find())
		{
			return of(Cmd.CAREFUL, who);
		}
		if (HARD.matcher(t).find() && !t.contains("не жест") && !t.contains("не жорст"))
		{
			return of(Cmd.HARD, who);
		}
		if (NORMAL.matcher(t).find())
		{
			return of(Cmd.NORMAL, who);
		}
		if (CAMP.matcher(t).find())
		{
			return of(stop ? Cmd.CAMP_OFF : Cmd.CAMP, who);
		}
		if (stop)
		{
			return null;
		}
		return SLEEP.matcher(t).find() ? of(Cmd.SLEEP, who) : RETREAT.matcher(t).find() ? of(Cmd.RETREAT, who) : null;
	}

	/** "Клер, іди зроби квест 104", "відправ бафера і ДДшника зробити баферу квест", "Торак, допоможи Степану з квестом", "Клер, повертайся, квест почекає" */
	private static Order quest(String t, List<String> words, boolean stop)
	{
		final List<String> people = words.stream().map(AiCrewWords::person).filter(java.util.Objects::nonNull).toList();
		if (QUEST_BACK.matcher(t).find() && !stop)
		{
			return people.isEmpty() && !ALL.matcher(t).find() ? null : new Order(Cmd.QUEST_OFF, null, 0, people.isEmpty() ? null : String.join(",", people.stream().distinct().toList()));
		}
		if (stop || people.isEmpty() || WITH_ME.matcher(t).find() || !(QUEST_GET.matcher(t).find() || PASS.matcher(t).find() || YOU.matcher(t).find() || SEND.matcher(t).find()))
		{
			return null;
		}
		final int to = words.indexOf("для") + 1;
		final String named = to > 0 && to < words.size() ? person(words.get(to)) : null;
		final String twice = people.stream().filter(n -> people.indexOf(n) != people.lastIndexOf(n)).findFirst().orElse(null);
		final String doer = named != null ? named : twice != null ? twice : HELP.matcher(t).find() ? helped(words, people) : people.get(0);
		final List<String> with = people.stream().filter(n -> !n.equals(doer)).distinct().toList();
		final Matcher id = QUEST_ID.matcher(t);
		return new Order(Cmd.QUEST, doer, id.find() ? Integer.parseInt(id.group(1) != null ? id.group(1) : id.group(2)) : SHOTS.matcher(t).find() ? AiCrewQuest.SHOTS : 0, with.isEmpty() ? null : String.join(",", with));
	}

	/** Pure (test). @return something is left in the line of an errand besides the people, the verbs and the word "quest": the quest is named by words */
	static boolean titled(String text)
	{
		return java.util.Arrays.stream(normalize(text).split(" ")).filter(w -> (w.length() > 2) && !w.matches("[0-9]+") && (person(w) == null)).anyMatch(w -> java.util.stream.Stream.of(QUEST, QUEST_GET, PASS, YOU, SEND, FILLER).noneMatch(p -> p.matcher(w).matches()));
	}

	/** Whose quest it is: who is named right after "help" ("help Stepan, Torak"; of two in a row the second), else the last one. */
	private static String helped(List<String> words, List<String> people)
	{
		int i = 0;
		while ((i < words.size()) && !HELP.matcher(words.get(i)).matches())
		{
			i++;
		}
		final String one = (i + 1) < words.size() ? person(words.get(i + 1)) : null;
		final String two = (one != null) && ((i + 2) < words.size()) ? person(words.get(i + 2)) : null;
		return two != null ? two : one != null ? one : people.get(people.size() - 1);
	}

	/** A name, or the trade of somebody of the pack. */
	private static String person(String word)
	{
		final String name = AiCompanion.spoken(word);
		return name != null ? name : java.util.Arrays.stream(TRADES).filter(x -> word.matches(x[1])).map(x -> x[0]).findFirst().orElse(null);
	}

	/** "Збираємо пак лучників", "ми маги", "який у нас пак?" */
	private static Order squad(String t, int own, boolean ask, boolean stop)
	{
		final boolean pack = SQUAD.matcher(t).find();
		if ((own > 7) || stop)
		{
			return null;
		}
		if (ask)
		{
			return pack && (own <= 5) ? of(Cmd.SQUAD, null) : null;
		}
		final int size = MINI_PACK.matcher(t).find() ? 7 : FULL_PACK.matcher(t).find() ? 9 : 0;
		for (String[] duo : DUOS)
		{
			if (p("(?:соло|удвох|вдвох|вдвоем|дуо) (?:з|із|с) (?:" + duo[1] + ")\\p{L}*").matcher(t).find())
			{
				return new Order(Cmd.SQUAD, null, 2, duo[0]);
			}
		}
		for (String[] s : SQUADS)
		{
			if (p(s[1]).matcher(t).find() && (pack || SQUAD_VERB.matcher(t).find() || t.matches("(?:тепер |теперь |відтепер )?(?:ми|мы) (?:тепер |теперь )?(?:" + s[1] + ")")))
			{
				return new Order(Cmd.SQUAD, null, size, s[0]);
			}
		}
		if (size != 0)
		{
			return new Order(Cmd.SQUAD, null, size, null);
		}
		return t.matches("(?:(?:покажи|відкрий|открой|створи|створити|створимо|создай|создать|зміни|смени|зміним|сменим|змінимо|обрати|выбрать|міняємо|меняем) )?(?:пак|тип паку|тип пака|склад(?: бригади| паку)?|состав(?: бригады| пака)?)") ? of(Cmd.SQUAD, null) : null;
	}

	private static Order of(Cmd cmd, String who)
	{
		return new Order(cmd, who, 0, null);
	}

	private static String weapon(String t)
	{
		for (String[] w : WEAPONS)
		{
			for (int i = 1; i < w.length; i++)
			{
				if (Pattern.compile("(?<!\\p{L})на (?:\\p{L}+ )?" + w[i] + "\\p{L}*").matcher(t).find())
				{
					return w[0];
				}
			}
		}
		return Pattern.compile("(?<!\\p{L})на (?:\\p{L}+ )?(?:зброю|оружие|пушку)").matcher(t).find() ? "ANY" : null;
	}
}
