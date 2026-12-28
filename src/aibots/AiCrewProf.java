/*
 * Local (captain's brigade, 24.12): a profession is not given. In a town a companion pays the Class Manager's price from his own adena, the
 * others chip in when he lacks (healers and buffers first); or the captain sends him to earn it by the class quests of the game, like the wolf.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

final class AiCrewProf
{
	/** The class quests are open one level before the profession. */
	private static final int BEFORE = AiQuest.PROF_QUEST_BEFORE;
	/** After "soon a profession" the captain has this long to send somebody to the quest before they buy it. */
	private static final long THINK_MS = 3 * 60_000L;
	private static final long LACK_MS = 10 * 60_000L;
	/** Kept by everybody who chips in: shots and the gatekeepers. */
	private static final int KEEP = 5000;

	/** Who is out for the class quests now (the book of the captain, for the engine's threads). */
	private static final Set<String> OUT = ConcurrentHashMap.newKeySet();
	/** Whose quests cannot be done: he comes back without. */
	private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();
	/** Name + tier -> when the captain was told. */
	private static final Map<String, Long> TOLD = new ConcurrentHashMap<>();
	private static final Map<String, Long> LACKED = new ConcurrentHashMap<>();

	private AiCrewProf()
	{
	}

	// ---------------------------------------------------------------- the money

	/** The same price as for the captain; -1 - no profession is ahead. */
	static int fee(Player p)
	{
		return p.isSubClassActive() || p.getPlayerClass().getNextClasses().isEmpty() ? -1 : AiBrain.professionFee(p.getPlayerClass().level(), false);
	}

	private static int due(Player p)
	{
		return AiBrain.professionLevel(p.getPlayerClass().level());
	}

	/** AiCrewGear.town: what he does not spend on gear, from a few levels before the profession. */
	static long fund(Player p)
	{
		final int fee = fee(p);
		return (fee > 0) && (p.getLevel() >= (due(p) - 3)) ? fee : 0;
	}

	/** Pure (test): who gives how much to collect {@code need}, by what everybody can spare; {@code null} - not enough even together. */
	static long[] shares(long need, long[] spare)
	{
		final long all = Arrays.stream(spare).sum();
		if (all < need)
		{
			return null;
		}
		final long[] out = new long[spare.length];
		long left = need;
		for (int i = 0; i < spare.length; i++)
		{
			out[i] = (long) (((double) need * spare[i]) / Math.max(1, all));
			left -= out[i];
		}
		for (int i = 0; (i < spare.length) && (left != 0); i++) // What the rounding lost.
		{
			final long more = Math.max(-out[i], Math.min(left, spare[i] - out[i]));
			out[i] += more;
			left -= more;
		}
		return out;
	}

	/** Healers and buffers: the pack stands on them, they get the money first. */
	private static boolean support(AiBot bot)
	{
		return switch (AiCrewTactics.part(AiCrewPack.calling(bot.getName())))
		{
			case HEAL, MANA, BUFF, WARCRY, SONG, DANCE -> true;
			default -> false;
		};
	}

	private static long spare(AiBot from, boolean toSupport)
	{
		final Player p = from.getPlayer();
		return Math.max(0, p.getAdena() - KEEP - (toSupport && !support(from) ? 0 : fund(p)));
	}

	private static void pay(Player owner, long now)
	{
		final List<AiBot> here = AiCrew.crew(owner).stream().filter(b -> AiCompanion.crew(b.getName()) && AiCrewGear.free(b.getPlayer()) && !b.getPlayer().isInCombat() && b.getPlayer().isInsideZone(ZoneId.PEACE)).toList();
		final List<AiBot> want = here.stream().filter(b -> (fee(b.getPlayer()) >= 0) && (b.getPlayer().getLevel() >= due(b.getPlayer())) && ((now - TOLD.getOrDefault(key(b), now)) > THINK_MS)).sorted(Comparator.comparing(b -> !support(b))).toList();
		boolean together = true;
		for (AiBot bot : want)
		{
			final Player p = bot.getPlayer();
			final PlayerClass current = p.getPlayerClass();
			final int fee = fee(p);
			final long lack = fee - p.getAdena();
			String helped = "";
			if (lack > 0)
			{
				final boolean first = support(bot);
				final List<AiBot> others = here.stream().filter(b -> b != bot).toList();
				final long[] give = together ? shares(lack, others.stream().mapToLong(b -> spare(b, first)).toArray()) : null;
				if (give == null)
				{
					together = false; // The next ones pay only from their own: his turn is first.
					if ((now - LACKED.getOrDefault(key(bot), 0L)) > LACK_MS)
					{
						LACKED.put(key(bot), now);
						AiCrew.note(owner, "Профа, " + AiCompanion.title(p.getName()) + ": є " + p.getAdena() + " з " + fee + ", решта паку поки не може докинути. Збираємо далі.");
					}
					continue;
				}
				final List<String> names = new ArrayList<>();
				for (int i = 0; i < give.length; i++)
				{
					final Player from = others.get(i).getPlayer();
					if ((give[i] > 0) && from.reduceAdena(ItemProcessType.TRANSFER, (int) give[i], p, false))
					{
						p.addAdena(ItemProcessType.TRANSFER, (int) give[i], from, false);
						names.add(AiCompanion.title(from.getName()) + " " + give[i]);
					}
				}
				helped = ", скинулись: " + String.join(", ", names);
			}
			if (new AiReflex(bot).buyProfession(p, current, fee, 0))
			{
				AiCrew.note(owner, "Профа! " + AiCompanion.title(p.getName()) + " тепер " + title(p.getPlayerClass()) + " за " + fee + " адени" + helped + ".");
				AiCrew.say(owner, p.getName(), "ты только что получил" + bot.getPersona().g("", "а") + " профессию " + title(p.getPlayerClass()) + " у менеджера классов за " + fee + " адены" + (helped.isEmpty() ? " из своего кошелька" : ", и друзья из пачки скинулись тебе на неё") + ". Порадуйся в своём стиле", "Нарешті профа!");
			}
		}
	}

	private static String key(AiBot bot)
	{
		return bot.getName() + bot.getPlayer().getPlayerClass().level();
	}

	/** One line for all of them, a level before. */
	private static void tell(Player owner, long now)
	{
		final List<String> names = new ArrayList<>();
		int fee = 0;
		int level = 0;
		for (AiBot bot : AiCrew.crew(owner))
		{
			final Player p = bot.getPlayer();
			if (AiCompanion.crew(bot.getName()) && (fee(p) > 0) && (p.getLevel() >= (due(p) - BEFORE)) && (TOLD.putIfAbsent(key(bot), now) == null))
			{
				names.add(AiCompanion.title(bot.getName()));
				fee = fee(p);
				level = due(p);
			}
		}
		if (!names.isEmpty())
		{
			AiCrew.note(owner, "Профа на " + level + " рівні: " + String.join(", ", names) + ". У місті куплять самі, по " + fee + " адени, бафери й хіли перші. Або відправ на квест: «" + names.get(0) + ", іди пройди профу».");
		}
	}

	// ---------------------------------------------------------------- the errand

	/** For the engine: he does nothing but the class quests. */
	static boolean errand(AiBot bot)
	{
		return OUT.contains(bot.getName());
	}

	/** The engine: every quest given up, or the master refused. */
	static void failed(AiBot bot)
	{
		FAILED.add(bot.getName());
	}

	static boolean away(String owner, String name)
	{
		return AiCrewLife.book(owner).profs.containsKey(name);
	}

	/** {@code names} - "Claire,Stepan", {@code null} - everybody, "" - nobody named: the window. */
	static void order(Player owner, String names)
	{
		if ("".equals(names))
		{
			window(owner);
			return;
		}
		final List<String> who = names == null ? AiCrewPack.people(owner.getName()) : List.of(names.split(","));
		final List<String> go = new ArrayList<>();
		for (String name : who)
		{
			final AiBot bot = AiCrew.crew(owner).stream().filter(b -> b.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
			final String no = AiCrewLife.out(owner.getName(), name) ? "уже на своєму завданні." : bot == null ? "зараз не в паку." : bar(owner, bot);
			if (no != null)
			{
				AiCrew.note(owner, AiCompanion.title(name) + ": " + no);
				continue;
			}
			final Player p = bot.getPlayer();
			AiCrewLife.book(owner.getName()).profs.put(name, p.getPlayerClass().level());
			go.add(AiCompanion.title(name) + " (" + title(PlayerClass.getPlayerClass(bot.getQuest().nextChange().to())) + ", десь " + Math.max(10, Math.round(bot.getQuest().professionMinutes())) + " хв)");
			AiCrew.say(owner, name, "капитан отпустил тебя пройти квест на профессию. Ты прямо сейчас уходишь из группы выполнять его и вернёшься с профессией. Попрощайся в своём стиле", "Окей, " + bot.getPersona().g("пішов", "пішла") + " по профу!");
			ThreadPool.schedule(() -> leave(owner, bot), 6_000); // He says it first, in the chat of the party.
		}
		AiCrewLife.save();
		if (!go.isEmpty())
		{
			AiCrew.note(owner, "Ідуть по профу: " + String.join(", ", go) + ". Час приблизний. Покликати назад: «" + AiCompanion.title(who.get(0)) + ", повертайся, профа почекає».");
		}
	}

	/** @return why he cannot go, or {@code null} */
	private static String bar(Player owner, AiBot bot)
	{
		final Player p = bot.getPlayer();
		final int fee = fee(p);
		if (!AiCompanion.crew(bot.getName()))
		{
			return "з вільних людей, про свою профу дбає без нас.";
		}
		if (fee < 0)
		{
			return "далі профи вже немає.";
		}
		if (p.getLevel() < (due(p) - BEFORE))
		{
			return "рано, квест дають з " + (due(p) - BEFORE) + " рівня, а зараз " + p.getLevel() + ".";
		}
		final AiQuestPlan.Change change = bot.getQuest().nextChange();
		if ((change == null) || !change.complete())
		{
			return "цей квест боти проходити не вміють, тільки купити за " + fee + " адени.";
		}
		return AiCrew.team(owner).trip != null ? "ми в поході, спершу закінчимо його." : null;
	}

	private static void leave(Player owner, AiBot bot)
	{
		if (!away(owner.getName(), bot.getName()))
		{
			return; // Called back meanwhile.
		}
		bot.leaveParty();
		AiCompanionService.free(bot);
		begin(bot);
	}

	private static void begin(AiBot bot)
	{
		FAILED.remove(bot.getName());
		bot.getQuest().errandReset();
		OUT.add(bot.getName());
	}

	/** The quest stays in the journal and goes on from its place the next time. */
	static void cancel(Player owner, String names)
	{
		final Map<String, Integer> profs = AiCrewLife.book(owner.getName()).profs;
		final List<String> back = (names == null) || names.isEmpty() ? new ArrayList<>(profs.keySet()) : List.of(names.split(","));
		boolean any = false;
		for (String name : back)
		{
			if (profs.containsKey(name))
			{
				any = true;
				back(owner, name, "капитан позвал тебя обратно, квест на профессию не закончен и подождёт. Скажи, что возвращаешься", "Гаразд, профа почекає. Повертаюсь.");
			}
		}
		AiCrew.note(owner, any ? "Повертаються, квест продовжать з того ж місця." : "Зараз ніхто не пішов по профу.");
	}

	private static void back(Player owner, String name, String outcome, String plain)
	{
		AiCrewLife.book(owner.getName()).profs.remove(name);
		AiCrewLife.save();
		OUT.remove(name);
		FAILED.remove(name);
		final AiBot bot = AiBotManager.getInstance().getBot(name);
		if ((bot != null) && (bot.getPlayer() != null))
		{
			bot.getQuest().errandReset();
			AiCrewWolf.welcome(owner, bot, outcome, plain);
		}
	}

	/** AiCrew.tick, every few seconds, also when everybody is out. */
	static void errands(Player owner)
	{
		for (Map.Entry<String, Integer> e : new ArrayList<>(AiCrewLife.book(owner.getName()).profs.entrySet()))
		{
			final String name = e.getKey();
			AiBot bot = AiBotManager.getInstance().getBot(name);
			if ((bot == null) || !bot.isSpawned())
			{
				bot = AiCrewPack.enter(name, owner); // After a restart of the server: he goes on.
			}
			final Player p = bot == null ? null : bot.getPlayer();
			if ((p == null) || AiCompanion.serving(bot))
			{
				continue; // Still saying goodbye.
			}
			if (p.getPlayerClass().level() > e.getValue())
			{
				AiCrew.note(owner, AiCompanion.title(name) + " повертається з профою: " + title(p.getPlayerClass()) + "!");
				back(owner, name, "ты прош" + bot.getPersona().g("ёл", "ла") + " квест на профессию, теперь ты " + title(p.getPlayerClass()) + ", и вернул" + bot.getPersona().g("ся", "ась") + " к капитану. Похвастайся", "Я з профою! Приймайте назад.");
			}
			else if (FAILED.contains(name))
			{
				AiCrew.note(owner, AiCompanion.title(name) + ": квест на профу не дався, повертається. Доведеться купити.");
				back(owner, name, "квест на профессию у тебя не вышел, ты возвращаешься к капитану без неё, придётся покупать. Признайся в своём стиле", "Не вийшло з квестом. Доведеться купити.");
			}
			else
			{
				if (!OUT.contains(name))
				{
					begin(bot);
				}
				if (p.isInsideZone(ZoneId.PEACE) && !p.isDead())
				{
					AiCrewGear.provision(p);
					final List<String> bought = AiCrewGear.outfit(bot, p, 2 * AiCrewGear.ROAD_MONEY); // The profession costs him nothing now: the money goes to what keeps him alive.
					if (!bought.isEmpty())
					{
						AiCrew.note(owner, AiCompanion.title(name) + " у дорогу купує: " + String.join(", ", bought) + ".");
					}
				}
			}
		}
	}

	/** AiCrewPack.tick, every few seconds. */
	static void tick(Player owner, long now)
	{
		tell(owner, now);
		// Do not collect contributions while the captain is paying the shortfall from a notice.
		synchronized (AiCrew.team(owner))
		{
			pay(owner, now);
		}
	}

	// ---------------------------------------------------------------- the window

	static void click(Player owner, String[] a)
	{
		if ((a.length > 2) && AiCrewBuild.all().contains(a[2]))
		{
			if (a[1].equals("go"))
			{
				order(owner, a[2]);
			}
			else
			{
				cancel(owner, a[2]);
			}
		}
		window(owner);
	}

	static void window(Player owner)
	{
		final StringBuilder sb = new StringBuilder("Профу купують у місті за свої: 20 рівень, 40 і 76. Бракує - скидаються, бафери й хіли перші. Або відправ на квест: безкоштовно, але пак поки воює без цієї людини.<br1>");
		final List<String> go = new ArrayList<>();
		final List<String> stop = new ArrayList<>();
		sb.append(AiCrew.head("Хто з профою"));
		for (String name : AiCrewPack.people(owner.getName()))
		{
			final AiBot bot = AiBotManager.getInstance().getBot(name);
			final Player p = bot == null ? null : bot.getPlayer();
			if (p == null)
			{
				continue;
			}
			final int fee = fee(p);
			String text = title(p.getPlayerClass()) + ", " + p.getLevel() + " рівень";
			if (away(owner.getName(), name))
			{
				text = "<font color=\"00FF00\">на квесті</font>, " + text;
				stop.add(AiCompanion.title(name));
				stop.add("squadp stop " + name);
			}
			else if ((fee > 0) && (p.getLevel() >= (due(p) - 3)))
			{
				text += ", є " + p.getAdena() + " з " + fee;
				if (bar(owner, bot) == null)
				{
					go.add(AiCompanion.title(name));
					go.add("squadp go " + name);
				}
			}
			else if (fee > 0)
			{
				text += ", наступна на " + due(p);
			}
			sb.append("<font color=\"LEVEL\">").append(AiCompanion.title(name)).append("</font>: ").append(text).append("<br1>");
		}
		if (!go.isEmpty())
		{
			sb.append(AiCrew.head("Відправити на квест")).append(AiCrew.grid(go.toArray(new String[0])));
		}
		if (!stop.isEmpty())
		{
			sb.append(AiCrew.head("Покликати назад")).append(AiCrew.grid(stop.toArray(new String[0])));
		}
		sb.append("<br1>Можна й голосом: «Клер, Степане, ідіть пройдіть профу».<br1>").append(AiCrew.grid("Назад", "squadt"));
		AiCrew.window(owner, "Профи", sb.toString());
	}

	/** "PALUS_KNIGHT" -> "Palus Knight". */
	static String title(PlayerClass c)
	{
		final StringBuilder sb = new StringBuilder();
		for (String w : c.name().split("_"))
		{
			sb.append(sb.isEmpty() ? "" : " ").append(w.charAt(0)).append(w.substring(1).toLowerCase(Locale.ROOT));
		}
		return sb.toString();
	}
}
