/*
 * Local (captain's brigade, 24.12): the life of the crew - who killed how many, bets, the camp, the goal of the evening, whom the captain
 * saved or left behind.
 */
package org.l2jmobius.gameserver.aibots;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.Weapon;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.network.serverpackets.MagicSkillUse;
import org.l2jmobius.gameserver.network.serverpackets.SocialAction;

final class AiCrewLife
{
	private static final Logger LOGGER = Logger.getLogger(AiCrewLife.class.getName());
	private static final Path FILE = AiData.KB_DIR.resolveSibling("crew.json");
	private static final long CAMP_MS = 3 * 60_000L;
	private static final long BET_KILLS_MS = 10 * 60_000L;
	private static final long SAVE_MS = 60_000L;
	private static final long FEEL_EVERY_MS = 5 * 60_000L;
	private static final int DANCE = 12;

	/** The counters of one captain's crew by name; {@code day} ones - since the server started. */
	static final class Book
	{
		final Map<String, Integer> kills = new ConcurrentHashMap<>();
		final Map<String, Integer> deaths = new ConcurrentHashMap<>();
		final Map<String, Integer> dayKills = new ConcurrentHashMap<>();
		final Map<String, Integer> dayDeaths = new ConcurrentHashMap<>();
		final Map<String, Integer> saves = new ConcurrentHashMap<>();
		final List<String> tales = new ArrayList<>();
		/** {@link AiCrewPack.Pack}, "" - only the usual four. */
		volatile String pack = "";
		/** Who the captain has chosen, of a ready pack too; empty - as {@link #pack} says. */
		volatile List<String> people = List.of();
		/** The opening the captain ordered himself ({@link AiCrewTactics.Opening}), "" - as the tactic says. */
		volatile String opening = "";
		/** What the model wrote, by the composition ({@link AiCrewTactics#sign}), the oldest first. */
		final Map<String, AiCrewTactics.Tactic> tactics = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<>());
		/** Who was told to earn a wolf: WISH - when he has grown up, QUEST - he is on it. */
		final Map<String, String> wolves = new ConcurrentHashMap<>();
		/** Who is out for the class quests -> the tier he left with ({@link AiCrewProf}). */
		final Map<String, Integer> profs = new ConcurrentHashMap<>();
		/** Who is out for a quest of his own -> the quest and his helpers ({@link AiCrewQuest.Trip}). */
		final Map<String, String> quests = new ConcurrentHashMap<>();
		volatile int rivalWins;
		volatile int rivalLosses;
		/** LEVEL, ADENA, KILLS or "". */
		volatile String goal = "";
		volatile String goalTitle = "";
		volatile long goalFrom;
		volatile long goalTo;
		volatile boolean half;
	}

	private record Bet(String bot, boolean death, int stake, long until, int mine, int his)
	{
	}

	private static final Map<String, Book> BOOKS = new ConcurrentHashMap<>();
	private static final Map<String, Bet> BETS = new ConcurrentHashMap<>();
	/** Companion -> when it was last seen nearly dead with a monster on it. */
	private static final Map<String, Long> DANGER = new ConcurrentHashMap<>();
	private static final Map<String, Long> FELT = new ConcurrentHashMap<>();
	private static volatile boolean _dirty;
	private static long _savedAt;

	private AiCrewLife()
	{
	}

	/** Sent by any captain for a quest, a profession or a wolf. */
	static boolean out(String name)
	{
		return BOOKS.keySet().stream().anyMatch(o -> out(o, name));
	}

	/** The same, by this captain only. */
	static boolean out(String owner, String name)
	{
		return AiCrewQuest.away(owner, name) || AiCrewProf.away(owner, name) || AiCrewWolf.away(owner, name);
	}

	static Book book(String owner)
	{
		return BOOKS.computeIfAbsent(owner.toLowerCase(Locale.ROOT), k -> new Book());
	}

	// ---------------------------------------------------------------- the file

	static void load()
	{
		if (!Files.exists(FILE))
		{
			return;
		}
		try
		{
			BOOKS.putAll(parse(Files.readString(FILE, StandardCharsets.UTF_8)));
		}
		catch (Exception e)
		{
			LOGGER.warning("AiCrewLife: cannot read " + FILE + " (" + e + ") - the counters start from zero, the old file is kept as .bad");
			try
			{
				Files.move(FILE, FILE.resolveSibling("crew.json.bad"), StandardCopyOption.REPLACE_EXISTING);
			}
			catch (Exception ignored)
			{
				// The next save writes over it.
			}
		}
	}

	static Map<String, Book> parse(String json)
	{
		final Map<String, Book> out = new ConcurrentHashMap<>();
		if (AiData.parseJson(json) instanceof Map<?, ?> all)
		{
			all.forEach((owner, o) ->
			{
				final Book b = new Book();
				counts(AiData.get(o, "kills"), b.kills);
				counts(AiData.get(o, "deaths"), b.deaths);
				counts(AiData.get(o, "saves"), b.saves);
				counts(AiData.get(o, "profs"), b.profs);
				b.rivalWins = (int) number(o, "rivalWins");
				b.rivalLosses = (int) number(o, "rivalLosses");
				b.pack = AiData.getString(o, "pack", "");
				b.people = AiData.getList(o, "people").stream().map(String::valueOf).toList();
				b.opening = AiData.getString(o, "opening", "");
				if (AiData.get(o, "tactics") instanceof Map<?, ?> tactics)
				{
					tactics.forEach((sign, tactic) -> b.tactics.put(String.valueOf(sign), AiCrewTactics.read(tactic)));
				}
				words(AiData.get(o, "wolves"), b.wolves);
				words(AiData.get(o, "quests"), b.quests);
				b.goal = AiData.getString(o, "goal", "");
				b.goalTitle = AiData.getString(o, "goalTitle", "");
				b.goalFrom = number(o, "goalFrom");
				b.goalTo = number(o, "goalTo");
				b.half = AiData.getBoolean(o, "half", false);
				out.put(String.valueOf(owner), b);
			});
		}
		return out;
	}

	private static long number(Object o, String key)
	{
		return AiData.get(o, key) instanceof Number n ? n.longValue() : 0;
	}

	private static void counts(Object from, Map<String, Integer> to)
	{
		if (from instanceof Map<?, ?> m)
		{
			m.forEach((k, v) -> to.put(String.valueOf(k), v instanceof Number n ? n.intValue() : 0));
		}
	}

	private static void words(Object from, Map<String, String> to)
	{
		if (from instanceof Map<?, ?> m)
		{
			m.forEach((k, v) -> to.put(String.valueOf(k), String.valueOf(v)));
		}
	}

	static String json(Map<String, Book> books)
	{
		final List<String> all = new ArrayList<>();
		books.forEach((owner, b) -> all.add(AiLlm.jsonString(owner) + ": {\"kills\": " + json2(b.kills) + ", \"deaths\": " + json2(b.deaths) + ", \"saves\": " + json2(b.saves) + ", \"profs\": " + json2(b.profs) + ", \"rivalWins\": " + b.rivalWins + ", \"rivalLosses\": " + b.rivalLosses + ", \"pack\": " + AiLlm.jsonString(b.pack) + ", \"people\": [" + String.join(", ", b.people.stream().map(AiLlm::jsonString).toList()) + "], \"opening\": " + AiLlm.jsonString(b.opening) + ", \"tactics\": " + AiCrewTactics.json(b.tactics) + ", \"wolves\": " + json3(b.wolves) + ", \"quests\": " + json3(b.quests) + ", \"goal\": " + AiLlm.jsonString(b.goal) + ", \"goalTitle\": " + AiLlm.jsonString(b.goalTitle) + ", \"goalFrom\": " + b.goalFrom + ", \"goalTo\": " + b.goalTo + ", \"half\": " + b.half + "}"));
		return "{" + String.join(",\n", all) + "}";
	}

	/** The captain chose his pack: written at once. */
	static void pack(String owner, String pack, List<String> people)
	{
		final Book book = book(owner);
		book.people = List.copyOf(people);
		book.pack = pack;
		book.opening = "";
		save();
	}

	private static String json2(Map<String, Integer> m)
	{
		final List<String> all = new ArrayList<>();
		m.forEach((k, v) -> all.add(AiLlm.jsonString(k) + ": " + v));
		return "{" + String.join(", ", all) + "}";
	}

	private static String json3(Map<String, String> m)
	{
		return "{" + String.join(", ", m.entrySet().stream().map(e -> AiLlm.jsonString(e.getKey()) + ": " + AiLlm.jsonString(e.getValue())).toList()) + "}";
	}

	static void saveIfDue(long now)
	{
		if (!_dirty || ((now - _savedAt) < SAVE_MS))
		{
			return;
		}
		save();
		_savedAt = now;
	}

	/** A new game: no captain has a pack or a score. */
	static void forgetAll()
	{
		BOOKS.clear();
		BETS.clear();
		save();
	}

	static synchronized void save()
	{
		_dirty = false;
		try
		{
			final Path tmp = FILE.resolveSibling("crew.json.tmp");
			Files.writeString(tmp, json(BOOKS), StandardCharsets.UTF_8);
			Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
		}
		catch (Exception e)
		{
			_dirty = true;
			LOGGER.warning("AiCrewLife: cannot write " + FILE + " (" + e + ")");
		}
	}

	// ---------------------------------------------------------------- kills, deaths, whom he saved

	/** The captain the player belongs to: himself, or the one the companion serves; {@code null} - neither. */
	private static Player captainOf(Player p)
	{
		final AiBot bot = AiBotManager.getInstance().getBot(p.getName());
		return bot != null ? AiCrew.captain(bot) : AiCompanion.companionsOf(p.getName()).isEmpty() ? null : p;
	}

	/** AiBotManager.onCreatureDeath. */
	static void onDeath(Creature target, Creature attacker)
	{
		if (target == null)
		{
			return;
		}
		final long now = System.currentTimeMillis();
		if (target.isPlayer())
		{
			final Player dead = target.asPlayer();
			final Player owner = captainOf(dead);
			if (owner != null)
			{
				fell(owner, dead, now);
			}
			return;
		}
		if (!target.isAttackable())
		{
			return;
		}
		final Player killer = (attacker == null) || !attacker.isPlayable() ? null : attacker.asPlayer();
		final Player owner = killer == null ? null : captainOf(killer);
		if (owner == null)
		{
			return;
		}
		final Book book = book(owner.getName());
		book.kills.merge(killer.getName(), 1, Integer::sum);
		book.dayKills.merge(killer.getName(), 1, Integer::sum);
		_dirty = true;
		final AiCrew.Team team = AiCrew.team(owner);
		if ((team.trip != null) && (team.trip.boss == target))
		{
			AiCrewTrip.won(owner, team, (Npc) target);
			tale(book, "завалили босса " + target.getName());
		}
		if (killer != owner)
		{
			return;
		}
		for (AiBot bot : AiCrew.near(owner, 900))
		{
			final Long at = DANGER.remove(bot.getName());
			if ((at != null) && ((now - at) < 4000))
			{
				book.saves.merge(bot.getName(), 1, Integer::sum);
				tale(book, owner.getName() + " спас " + bot.getName() + " от моба " + target.getName());
				if (feels(bot.getName(), now))
				{
					bot.getPersona().adjust(owner.getName(), 3, 4, "спас меня в бою: добил моба " + target.getName() + ", когда я почти погиб" + bot.getPersona().g("", "ла"));
					AiCrew.say(owner, bot.getName(), "капитан только что спас тебя: добил моба " + target.getName() + ", когда ты был" + bot.getPersona().g("", "а") + " почти мертв" + bot.getPersona().g("", "а") + ". Поблагодари в своём стиле", "Дякую, врятував!");
				}
			}
		}
	}

	private static boolean feels(String bot, long now)
	{
		final Long last = FELT.get(bot);
		if ((last != null) && ((now - last) < FEEL_EVERY_MS))
		{
			return false;
		}
		FELT.put(bot, now);
		return true;
	}

	private static void fell(Player owner, Player dead, long now)
	{
		final Book book = book(owner.getName());
		book.deaths.merge(dead.getName(), 1, Integer::sum);
		book.dayDeaths.merge(dead.getName(), 1, Integer::sum);
		_dirty = true;
		final Bet bet = BETS.get(owner.getName());
		if ((bet != null) && bet.death())
		{
			settle(owner, bet, dead.getName().equalsIgnoreCase(bet.bot()), dead.getName() + " упал первым");
		}
		if (dead == owner)
		{
			return;
		}
		tale(book, dead.getName() + " погиб в бою");
		final double away = owner.calculateDistance3D(dead);
		final AiCrew.Team team = AiCrew.team(owner);
		final AiBot bot = AiBotManager.getInstance().getBot(dead.getName());
		if (!owner.isDead() && !team.auto && (away > 1300) && (away < 6000) && (bot != null) && feels(dead.getName(), now))
		{
			book.saves.merge(dead.getName(), -1, Integer::sum);
			bot.getPersona().adjust(owner.getName(), -3, -4, "бросил меня умирать и убежал");
			ThreadPool.schedule(() -> AiCrew.say(owner, dead.getName(), "капитан убежал и бросил тебя, ты погиб" + bot.getPersona().g("", "ла") + ". Обидься и припомни ему это", "Кинув мене там... Запам'ятаю."), 12_000);
		}
	}

	private static void tale(Book book, String text)
	{
		synchronized (book.tales)
		{
			book.tales.add(text);
			if (book.tales.size() > 12)
			{
				book.tales.remove(0);
			}
		}
	}

	static void lostBoss(Player owner, String name)
	{
		tale(book(owner.getName()), "босс " + name + " всех положил");
		ThreadPool.schedule(() -> AiCrew.say(owner, null, "цель " + name + " победила вас, вся бригада погибла. Пошути горько и предложи реванш", "Нічого, ще повернемось."), 15_000);
	}

	static void rivals(Player owner, boolean won)
	{
		final Book book = book(owner.getName());
		if (won)
		{
			book.rivalWins++;
		}
		else
		{
			book.rivalLosses++;
		}
		tale(book, won ? "побили пачку соперников" : "проиграли пачке соперников");
		_dirty = true;
	}

	// ---------------------------------------------------------------- the score

	/** Pure (test): names by count, the most first. */
	static List<Map.Entry<String, Integer>> top(Map<String, Integer> counts)
	{
		return counts.entrySet().stream().sorted(Map.Entry.<String, Integer> comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey())).toList();
	}

	static void score(Player owner)
	{
		final Book book = book(owner.getName());
		final StringBuilder sb = new StringBuilder("<table width=270><tr><td width=90><font color=\"LEVEL\">Хто</font></td><td width=60>Сьогодні</td><td width=60>Усього</td><td width=60>Падав</td></tr>");
		final List<String> names = new ArrayList<>(List.of(owner.getName()));
		AiCrew.crew(owner).forEach(b -> names.add(b.getName()));
		names.sort(Comparator.comparing((String n) -> -book.dayKills.getOrDefault(n, 0)));
		for (String n : names)
		{
			sb.append("<tr><td>").append(AiCompanion.title(n)).append("</td><td>").append(book.dayKills.getOrDefault(n, 0)).append("</td><td>").append(book.kills.getOrDefault(n, 0)).append("</td><td>").append(book.deaths.getOrDefault(n, 0)).append("</td></tr>");
		}
		sb.append("</table><br>З суперниками: ").append(book.rivalWins).append(" перемог, ").append(book.rivalLosses).append(" поразок.<br>").append(AiCrew.grid("Меню", "menu"));
		AiCrew.window(owner, "Хто скільки набив", sb.toString());
		final List<String> line = new ArrayList<>();
		names.forEach(n -> line.add(n + " " + book.dayKills.getOrDefault(n, 0)));
		AiCrew.say(owner, null, "капитан спросил, кто сколько мобов убил сегодня. Счёт: " + String.join(", ", line) + ". Скажи, кто первый, и подколи последнего (лекарям и бафферам можно меньше)", "Рахунок у віконці, дехто сьогодні байдикує.");
	}

	// ---------------------------------------------------------------- bets

	static void bets(Player owner)
	{
		final StringBuilder sb = new StringBuilder();
		final Bet bet = BETS.get(owner.getName());
		if (bet != null)
		{
			sb.append("Вже сперечаєтесь: ").append(AiCompanion.title(bet.bot())).append(bet.death() ? ", хто перший впаде." : ", хто більше наб'є.").append("<br>");
		}
		for (AiBot b : AiCrew.crew(owner))
		{
			final String name = b.getName().toLowerCase(Locale.ROOT);
			sb.append(AiCrew.head(AiCompanion.title(b.getName()))).append(AiCrew.grid("Впаде перш.", "bet death " + name, "Я більше", "bet kills " + name));
		}
		sb.append("<br>«Впаде перш.»: ти ставиш, що саме цей помре першим.<br1>«Я більше»: хто за 10 хвилин наб'є більше мобів.<br>Програв боєць, він танцює.");
		AiCrew.window(owner, "Парі", sb.toString());
	}

	static void betClick(Player owner, String[] a)
	{
		if (a.length < 3)
		{
			bets(owner);
			return;
		}
		bet(owner, AiCompanion.spoken(a[2]), "death".equals(a[1]));
	}

	static void bet(Player owner, String who, boolean death)
	{
		final AiBot bot = AiCrew.crew(owner).stream().filter(b -> b.getName().equalsIgnoreCase(who)).findFirst().orElse(null);
		if (bot == null)
		{
			bets(owner);
			return;
		}
		final int stake = Math.max(0, Math.min(owner.getLevel() * 100, Math.min(owner.getAdena(), bot.getPlayer().getAdena())));
		final Book book = book(owner.getName());
		BETS.put(owner.getName(), new Bet(bot.getName(), death, stake, death ? Long.MAX_VALUE : System.currentTimeMillis() + BET_KILLS_MS, book.dayKills.getOrDefault(owner.getName(), 0), book.dayKills.getOrDefault(bot.getName(), 0)));
		AiCrew.note(owner, "Парі з " + AiCompanion.title(bot.getName()) + ": " + (death ? "хто з бригади впаде першим" : "хто більше наб'є за 10 хвилин") + ", ставка " + stake + " адени.");
		AiCrew.say(owner, bot.getName(), "капитан поспорил с тобой: " + (death ? "он ставит, что ты умрёшь первым из всей бригады, ты - что не ты" : "кто за 10 минут убьёт больше мобов, он или ты") + ". Ставка " + stake + " адены, проигравший боец танцует. Прими спор с вызовом", "Приймаю! Готуй гроші.");
	}

	private static void settle(Player owner, Bet bet, boolean ownerWon, String why)
	{
		if (!BETS.remove(owner.getName(), bet))
		{
			return;
		}
		final AiBot bot = AiBotManager.getInstance().getBot(bet.bot());
		final Player p = bot == null ? null : bot.getPlayer();
		if (p == null)
		{
			return;
		}
		final Player loser = ownerWon ? p : owner;
		final Player winner = ownerWon ? owner : p;
		if ((bet.stake() > 0) && loser.reduceAdena(ItemProcessType.TRANSFER, bet.stake(), winner, true))
		{
			winner.addAdena(ItemProcessType.TRANSFER, bet.stake(), loser, true);
		}
		AiCrew.note(owner, "Парі " + (ownerWon ? "твоє" : "за " + AiCompanion.title(bet.bot())) + "! " + why.replace(" упал первым", " впав першим") + ".");
		tale(book(owner.getName()), (ownerWon ? owner.getName() : bet.bot()) + " выиграл спор");
		ThreadPool.schedule(() ->
		{
			AiCrew.say(owner, bet.bot(), "ваш спор с капитаном закончился: " + why + ". " + (ownerWon ? "Ты проиграл" + bot.getPersona().g("", "а") + ", танцуй и ворчи" : "Ты выиграл" + bot.getPersona().g("", "а") + ", похвастайся"), ownerWon ? "Гаразд, гаразд, твоя взяла." : "Ха! Я ж казала.");
			if (ownerWon)
			{
				dance(p, DANCE);
			}
		}, bet.death() ? 15_000 : 1000);
	}

	static void dance(Player p, int action)
	{
		if (!p.isDead() && !p.isSitting() && !p.isInCombat())
		{
			p.broadcastPacket(new SocialAction(p.getObjectId(), action));
		}
	}

	/** Fireworks over the captain. */
	static void salute(Player owner)
	{
		owner.broadcastPacket(new MagicSkillUse(owner, owner, 2025, 1, 0, 0));
	}

	// ---------------------------------------------------------------- the camp

	static void camp(Player owner)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		final List<AiBot> crew = AiCrew.near(owner, 2000);
		if (crew.isEmpty())
		{
			AiCrew.note(owner, "Бригади немає поруч.");
			return;
		}
		if (owner.isInCombat() || crew.stream().anyMatch(b -> b.getPlayer().isInCombat()))
		{
			AiCrew.note(owner, "Спершу добийте мобів, тоді привал.");
			return;
		}
		if (AiCrewRivals.fight(owner))
		{
			return;
		}
		AiCrewTrip.cancel(owner, null);
		AiCrewFight.stopPull(owner.getName());
		team.campUntil = System.currentTimeMillis() + CAMP_MS;
		final int n = crew.size();
		for (int i = 0; i < n; i++)
		{
			final AiBot bot = crew.get(i);
			final double a = (2 * Math.PI * i) / n;
			final int x = owner.getX() + (int) (Math.cos(a) * 90);
			final int y = owner.getY() + (int) (Math.sin(a) * 90);
			AiCompanion.onCommand(bot);
			bot.getGoals().setPlan(List.of());
			bot.getGoals().setMode(AiGoals.Mode.STAY, owner.getName());
			bot.go(x, y, AiMove.groundZ(x, y, owner.getZ()), 30, "садится у костра");
			ThreadPool.schedule(() ->
			{
				if ((team.campUntil > 0) && !bot.getPlayer().isInCombat())
				{
					bot.getGoals().setMode(AiGoals.Mode.SIT, owner.getName());
				}
			}, 3500);
		}
		if (!owner.isSitting() && !owner.isMoving())
		{
			owner.sitDown();
		}
		AiCrew.note(owner, "Привал на 3 хвилини. «Рушаємо» або кнопка Привал, щоб іти далі.");
		final Book book = book(owner.getName());
		final List<String> tales;
		synchronized (book.tales)
		{
			tales = new ArrayList<>(book.tales);
		}
		final String day = "Сегодня убито мобов: " + book.dayKills.values().stream().mapToInt(Integer::intValue).sum() + ", смертей: " + book.dayDeaths.values().stream().mapToInt(Integer::intValue).sum() + (tales.isEmpty() ? "" : ". Было: " + String.join("; ", tales));
		final String[] parts =
		{
			"привал, все сели кругом. Вспомни вслух смешное или важное за сегодня. ",
			"привал, сидите кругом. Ответь на то, что вспомнили до тебя, и расскажи короткую байку из своего прошлого. ",
			"привал, сидите кругом. Поговори с капитаном: спроси о нём или скажи, что думаешь об этой бригаде. "
		};
		for (int i = 0; i < parts.length; i++)
		{
			final String part = parts[i];
			final AiBot bot = crew.get(i % n);
			ThreadPool.schedule(() ->
			{
				if (team.campUntil > 0)
				{
					AiCrew.say(owner, bot.getName(), part + day, "Гарно сидимо.");
				}
			}, 5000 + (i * 14_000L));
		}
	}

	static void campOver(Player owner, boolean said)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		if (team.campUntil == 0)
		{
			return;
		}
		team.campUntil = 0;
		if (owner.isSitting())
		{
			owner.standUp();
		}
		AiCrew.gather(owner);
		if (said)
		{
			AiCrew.say(owner, null, "привал окончен, все встают и идут дальше. Поторопи всех", "Підйом! Рушаємо.");
		}
	}

	// ---------------------------------------------------------------- the goal of the evening

	static void goals(Player owner)
	{
		final int next = owner.getLevel() + 2;
		final StringBuilder sb = new StringBuilder();
		final String now = goalText(owner);
		sb.append(now == null ? "Цілі поки немає." : "Зараз: " + now).append("<br>").append(AiCrew.head("Обери ціль на вечір"));
		sb.append(AiCrew.grid(next + " рівень", "goal level " + next, (owner.getLevel() + 5) + " рівень", "goal level " + (owner.getLevel() + 5), "300 мобів", "goal kills 300", "На зброю", "goal weapon ANY", "На лук", "goal weapon BOW", "Без цілі", "goal none"));
		sb.append("<br>Можна й словами: «візьмемо 10 рівень», «назбираємо на лук», «назбираємо 50к адени».");
		AiCrew.window(owner, "Ціль на вечір", sb.toString());
	}

	static void goalClick(Player owner, String[] a)
	{
		if (a.length < 2)
		{
			goals(owner);
			return;
		}
		switch (a[1])
		{
			case "level" -> goalLevel(owner, Integer.parseInt(a[2]));
			case "kills" -> goal(owner, "KILLS", a[2] + " мобів", "убить всей бригадой " + a[2] + " мобов", kills(owner), kills(owner) + Integer.parseInt(a[2]));
			case "weapon" -> goalWeapon(owner, a[2]);
			case "none" ->
			{
				book(owner.getName()).goal = "";
				_dirty = true;
				AiCrew.note(owner, "Ціль знято.");
			}
			default -> goals(owner);
		}
	}

	static void goalLevel(Player owner, int level)
	{
		if ((level <= owner.getLevel()) || (level > 80))
		{
			AiCrew.note(owner, "Ти вже на " + owner.getLevel() + " рівні, обери вищу ціль.");
			goals(owner);
			return;
		}
		goal(owner, "LEVEL", level + " рівень", "взять " + level + " уровень", owner.getLevel(), level);
	}

	static void goalAdena(Player owner, int adena, String on)
	{
		if (adena <= owner.getAdena())
		{
			AiCrew.note(owner, "Стільки в тебе вже є" + (on == null ? "." : ": " + on + " коштує " + adena + " адени."));
			return;
		}
		goal(owner, "ADENA", adena + " адени" + (on == null ? "" : " на " + on), "накопить " + adena + " адены" + (on == null ? "" : " на " + on), owner.getAdena(), adena);
	}

	/** The next weapon of the kind for his level: the cheapest one well dearer than his own (the price follows the power). */
	static void goalWeapon(Player owner, String kind)
	{
		final int grade = AiBrain.gradeForLevel(owner.getLevel());
		final Weapon mine = owner.getActiveWeaponItem();
		final int price = Math.max(1000, mine == null ? 0 : (mine.getReferencePrice() * 3) / 2);
		final boolean mage = AiGroup.isMystic(owner);
		final Weapon best = ItemData.getInstance().getAllWeapons().stream().filter(w -> (w.getCrystalType().getLevel() <= grade) && w.isTradeable() && w.isSellable() && !w.isQuestItem() && (w.getReferencePrice() >= price) && (kind.equals("ANY") ? (w.isMagicWeapon() == mage) && !w.getItemType().toString().equals("NONE") : w.getItemType().toString().equals(kind))).min(Comparator.comparingInt(Weapon::getReferencePrice)).orElse(null);
		if (best == null)
		{
			AiCrew.note(owner, "Кращої зброї такого типу для твого рівня не знайшов, постав ціль у грошах.");
			goals(owner);
			return;
		}
		goalAdena(owner, best.getReferencePrice(), best.getName());
	}

	private static long kills(Player owner)
	{
		return book(owner.getName()).kills.values().stream().mapToInt(Integer::intValue).sum();
	}

	private static void goal(Player owner, String kind, String title, String words, long from, long to)
	{
		final Book b = book(owner.getName());
		b.goal = kind;
		b.goalTitle = title;
		b.goalFrom = from;
		b.goalTo = to;
		b.half = false;
		_dirty = true;
		AiCrew.note(owner, "Ціль на вечір: " + title + ".");
		AiCrew.say(owner, null, "капитан поставил цель на вечер: " + words + ". Поддержи и настрой всех", "Зробимо!");
	}

	private static long now(Player owner, Book b)
	{
		return switch (b.goal)
		{
			case "LEVEL" -> owner.getLevel();
			case "ADENA" -> owner.getAdena();
			default -> kills(owner);
		};
	}

	static String goalText(Player owner)
	{
		final Book b = book(owner.getName());
		return b.goal.isEmpty() ? null : b.goalTitle + " (" + percent(b.goalFrom, b.goalTo, now(owner, b)) + "%)";
	}

	/** Pure (test). */
	static int percent(long from, long to, long now)
	{
		return to <= from ? 100 : (int) Math.max(0, Math.min(100, ((now - from) * 100) / (to - from)));
	}

	// ---------------------------------------------------------------- the tick (1 s)

	/** He has come into the game. */
	static void cameIn(Player owner)
	{
		BETS.remove(owner.getName());
		final String goal = goalText(owner);
		if (goal != null)
		{
			AiCrew.note(owner, "Ціль бригади: " + goal + ".");
		}
	}

	static void tick(Player owner, AiCrew.Team team, long now)
	{
		for (AiBot bot : AiCrew.near(owner, 1500))
		{
			if ((bot.getPlayer().getCurrentHpPercent() < 35) && bot.isUnderAttack())
			{
				DANGER.put(bot.getName(), now);
			}
		}
		if (team.campUntil > 0)
		{
			final boolean attacked = AiCrew.near(owner, 1500).stream().anyMatch(b -> b.getPlayer().isInCombat()) || owner.isInCombat();
			if ((now > team.campUntil) || attacked)
			{
				campOver(owner, !attacked);
			}
		}
		final Bet bet = BETS.get(owner.getName());
		if ((bet != null) && (now > bet.until()))
		{
			final Book b = book(owner.getName());
			final int mine = b.dayKills.getOrDefault(owner.getName(), 0) - bet.mine();
			final int his = b.dayKills.getOrDefault(bet.bot(), 0) - bet.his();
			settle(owner, bet, mine > his, "за 10 хв " + owner.getName() + " " + mine + ", " + bet.bot() + " " + his);
		}
		final Book b = book(owner.getName());
		if (b.goal.isEmpty() || owner.isInsideZone(ZoneId.SIEGE))
		{
			return;
		}
		final int done = percent(b.goalFrom, b.goalTo, now(owner, b));
		if (done >= 100)
		{
			final String title = b.goalTitle;
			b.goal = "";
			_dirty = true;
			salute(owner);
			AiCrew.near(owner, 2000).forEach(c -> dance(c.getPlayer(), DANCE));
			AiCrew.near(owner, 2000).forEach(c -> c.getPersona().adjust(owner.getName(), 2, 2, "вместе выполнили цель: " + title));
			tale(b, "выполнили цель: " + title);
			AiCrew.note(owner, "Ціль виконано: " + title + "! Обери наступну в меню.");
			AiCrew.say(owner, null, "бригада выполнила цель вечера: " + title + ". Отпразднуй", "Є! Ціль взяли!");
		}
		else if ((done >= 50) && !b.half)
		{
			b.half = true;
			_dirty = true;
			AiCrew.say(owner, null, "половина цели вечера позади: " + b.goalTitle + ", сделано " + done + "%. Подбодри", "Половина є, тиснемо далі!");
		}
	}
}
