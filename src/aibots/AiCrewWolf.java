/*
 * Local (captain's brigade, 24.12): "go and get yourself a wolf" - a wolf is not given, the companion earns it by the quest "Get a Pet" of the
 * game: leaves the pack, kills fifty beasts for Martin of Gludin, asks Bella, Metty and Ellie, passes the exam and comes back with the collar.
 * The quest never moves its journal step, so its stage is read from the lists in the bag and from its own variable (AiQuest asks here).
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.regex.Pattern;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.script.QuestState;

final class AiCrewWolf
{
	static final int QUEST = 419;
	static final int LEVEL = 15;
	private static final String SCRIPT = "Q00419_GetAPet";
	private static final String WISH = "WISH";
	private static final String ON = "QUEST";
	/** Animal Slayer's lists by race, then the proofs in the same order. */
	private static final int LIST = 3418;
	private static final int PROOF = 3423;
	private static final int RACES = 5;
	private static final int PROOFS = 50;
	private static final int MARTIN = 30731;
	private static final int[] MARTIN_XYZ =
	{
		-84624,
		150832,
		-3129
	};
	/** Who tells about the pets, in the order of the way from Gludin: the bit of the quest's variable "progress" is 1 &lt;&lt; index. */
	private static final int[][] FRIENDS =
	{
		{
			30256,
			-12736,
			122816,
			-3114
		},
		{
			30072,
			17503,
			147575,
			-3124
		},
		{
			30091,
			80510,
			149250,
			-3508
		}
	};
	/** The monsters of the race's list: human, elf, dark elf, orc, dwarf; without the strongest of each, their places kill a lone fighter of 20. */
	private static final List<Set<Integer>> MOBS = List.of(Set.of(20103, 20106), Set.of(20460, 20308), Set.of(20025, 20105), Set.of(20474, 20476), Set.of(20403));
	private static final long ANSWER_MS = 3 * 60_000L;
	private static final Pattern YES = Pattern.compile("(?<!\\p{L})(?:так|да|ага|угу|ок|окей|добре|хорошо|давай|звісно|конечно|(?:і|й|и)ди|іді|вперед|відпускаю|отпускаю|згода|можна|можно)(?!\\p{L})");
	private static final Pattern NO = Pattern.compile("(?<!\\p{L})(?:ні|нет|не|потім|потом|пізніше|позже|зачекай|почекай|подожди|рано)(?!\\p{L})");
	private static volatile AiQuestPlan.Plan _plan;

	private AiCrewWolf()
	{
	}

	// ---------------------------------------------------------------- the quest for the engine

	/** AiQuestPlan.get: the plan of the quest, made here (the generated file leaves it out: no steps in the journal). */
	static AiQuestPlan.Plan plan()
	{
		if (_plan == null)
		{
			final List<AiQuestPlan.Pick> picks = new ArrayList<>();
			for (int i = 0; i < RACES; i++)
			{
				picks.add(new AiQuestPlan.Pick(LIST + i, MOBS.get(i), AiQuest.spotsOf(MOBS.get(i), MARTIN_XYZ)));
			}
			final List<AiQuestPlan.Step> steps = new ArrayList<>();
			steps.add(new AiQuestPlan.Step(1, "kill", 0, null, List.of(), MOBS.get(0), picks.get(0).spots(), "50 доказов охоты на хищников", 17, picks));
			steps.add(talk(2, MARTIN, MARTIN_XYZ, "Мартин, доказы собраны"));
			steps.add(talk(3, FRIENDS[0][0], xyz(FRIENDS[0]), "Белла, рассказ о питомцах"));
			steps.add(talk(4, FRIENDS[1][0], xyz(FRIENDS[1]), "Метти, рассказ о питомцах"));
			steps.add(talk(5, FRIENDS[2][0], xyz(FRIENDS[2]), "Элли, рассказ о питомцах"));
			steps.add(talk(6, MARTIN, MARTIN_XYZ, "Мартин, экзамен"));
			final List<int[]> npcs = List.of(new int[]
			{
				MARTIN,
				MARTIN_XYZ[0],
				MARTIN_XYZ[1],
				MARTIN_XYZ[2]
			}, FRIENDS[0], FRIENDS[1], FRIENDS[2]);
			_plan = new AiQuestPlan.Plan(QUEST, "Get a Pet", SCRIPT, LEVEL, 0, Set.of(), true, MARTIN, "Martin", MARTIN_XYZ, List.copyOf(steps), Set.of("task", "30731-12.htm", "30256-03.htm", "30072-02.htm", "30091-02.htm", "test"), npcs, Set.of(), Set.of(), 90, 0, false);
		}
		return _plan;
	}

	private static AiQuestPlan.Step talk(int cond, int npc, int[] xyz, String title)
	{
		return new AiQuestPlan.Step(cond, "talk", npc, xyz, List.of(), Set.of(), new int[0][], title, 0);
	}

	private static int[] xyz(int[] npc)
	{
		return new int[]
		{
			npc[1],
			npc[2],
			npc[3]
		};
	}

	/** Pure (test): the step of {@link #plan} by the bag and the variable of the quest. */
	static int stage(IntUnaryOperator bag, int progress)
	{
		for (int i = 0; i < RACES; i++)
		{
			if (bag.applyAsInt(LIST + i) > 0)
			{
				return bag.applyAsInt(PROOF + i) < PROOFS ? 1 : 2;
			}
		}
		return (progress & 1) == 0 ? 3 : (progress & 2) == 0 ? 4 : (progress & 4) == 0 ? 5 : 6;
	}

	/** AiQuest: the stage instead of the journal step, which stays 1 to the end. */
	static int cond(AiQuestPlan.Plan plan, Player player, QuestState qs)
	{
		return plan.id() != QUEST ? qs.getCond() : stage(id -> player.getInventory().getInventoryItemCount(id, -1), qs.getInt("progress"));
	}

	/** AiQuest.dialog: the right answer of the exam (he has listened to all three), {@code null} - not a question. */
	static String answer(AiQuestPlan.Plan plan, String html)
	{
		return (plan.id() == QUEST) && html.contains(SCRIPT + " right\"") ? "right" : null;
	}

	// ---------------------------------------------------------------- the errand

	static boolean has(Player p)
	{
		return p.getInventory().getItemByItemId(AiCrewSmith.WOLF_COLLAR) != null;
	}

	/** He is out of the pack for his wolf. */
	static boolean away(String owner, String name)
	{
		return ON.equals(AiCrewLife.book(owner).wolves.get(name));
	}

	/** The quest is given at 15, but alone he survives it only with the first profession (20). */
	static boolean ready(Player p)
	{
		return p.getPlayerClass().level() > 0;
	}

	/** He hunts alone for the captain's errand (the wolf, the profession, a quest): a mystic stands and hits by hand too, the kiting circles only gather more beasts on him. */
	static boolean errand(AiBot bot)
	{
		return (AiCompanion.crew(bot.getName()) && (bot.getQuest().forced() > 0)) || AiCrewProf.errand(bot);
	}

	/** He dreams of a wolf himself: asks for leave as soon as he may go. */
	static void wish(String owner, String name)
	{
		AiCrewLife.book(owner).wolves.putIfAbsent(name, WISH);
		AiCrewLife.save();
	}

	/** Pure (test): the captain's answer to "will you let me go?": yes, no, {@code null} - something else. */
	static Boolean leave(String text)
	{
		final String t = AiCrewWords.normalize(text);
		return (t.split(" ").length > 6) || text.contains("?") ? null : NO.matcher(t).find() ? Boolean.FALSE : YES.matcher(t).find() ? Boolean.TRUE : null;
	}

	/** AiCrew.onChat, first: somebody has just asked for leave. @return {@code true} - it was the answer */
	static boolean heard(Player owner, String text)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		final String who = team.wolfAsks;
		final Boolean yes = (who == null) || ((System.currentTimeMillis() - team.wolfAskedAt) > ANSWER_MS) ? null : leave(text);
		if (yes == null)
		{
			return false;
		}
		team.wolfAsks = null;
		if (yes)
		{
			order(owner, who);
		}
		else
		{
			AiCrew.say(owner, who, "капитан не отпустил тебя за волком сейчас. Согласись в своём стиле, волк подождёт, пока капитан сам не скажет", "Добре, вовк почекає.");
		}
		return true;
	}

	/** "Клер, іди зроби собі вовка": one by name, {@code who} null - everybody who can. */
	static void order(Player owner, String who)
	{
		final List<AiBot> asked = AiCrew.crew(owner).stream().filter(b -> (who == null) || b.getName().equalsIgnoreCase(who)).toList();
		if (asked.isEmpty())
		{
			AiCrew.note(owner, (who != null) && away(owner.getName(), who) ? AiCompanion.title(who) + " вже здобуває вовка." : "Цієї людини зараз немає в паку.");
			return;
		}
		for (AiBot bot : asked)
		{
			ask(owner, bot, who != null);
		}
	}

	/** @param alone he was called by name: he answers himself, whatever it is; "everybody" - only those who go do */
	private static void ask(Player owner, AiBot bot, boolean alone)
	{
		final Player p = bot.getPlayer();
		final String name = AiCompanion.title(bot.getName());
		final String g = bot.getPersona().g("", "а");
		final AiCrewLife.Book book = AiCrewLife.book(owner.getName());
		if (!AiCompanion.crew(bot.getName()))
		{
			AiCrew.note(owner, name + " з вільних людей: вовка здобувають лише постійні напарники.");
		}
		else if (AiCrewLife.out(owner.getName(), bot.getName()))
		{
			AiCrew.note(owner, name + " уже на своєму завданні.");
		}
		else if (has(p))
		{
			no(owner, bot, alone, "капитан предложил тебе завести волка, но волк у тебя уже есть. Напомни ему", "Та в мене ж уже є вовк!");
		}
		else if (AiCrewTactics.part(AiCrewPack.calling(bot.getName())) == AiCrewTactics.Part.SUMMON)
		{
			no(owner, bot, alone, "капитан предложил тебе завести волка, но волк и твои призванные слуги вместе не ходят: два питомца сразу нельзя. Откажись в своём стиле", "Вовк? Мої слуги його не потерплять, двох одразу не можна.");
		}
		else if (!ready(p))
		{
			book.wolves.put(bot.getName(), WISH);
			AiCrewLife.save();
			no(owner, bot, alone, "капитан предложил тебе завести волка. Тебе нравится, но в одиночку среди хищников ты выживешь только после первой профессии (20 уровень), а ты ещё " + p.getLevel() + "-го. Пообещай пойти сразу, как её получишь", "Хочу! Але спершу перша профа, самому мені там ще рано. Одразу після неї і піду.");
		}
		else if (AiCrew.team(owner).trip != null)
		{
			book.wolves.put(bot.getName(), WISH);
			AiCrewLife.save();
			AiCrew.note(owner, "Ми в поході. " + name + " нагадає про вовка, коли він скінчиться.");
		}
		else
		{
			AiCrew.say(owner, bot.getName(), "капитан предложил тебе завести своего волка, и ты согласил" + bot.getPersona().g("ся", "ась") + ": прямо сейчас уходишь из группы один" + g + " выполнять задание Мартина в Глудине (50 хищников, трое знатоков питомцев, экзамен) и вернёшься с волком. Скажи, что пош" + bot.getPersona().g("ёл", "ла"), "Окей, я тоді " + bot.getPersona().g("пішов", "пішла") + " робити вовка!");
			book.wolves.put(bot.getName(), ON);
			AiCrewLife.save();
			AiCrew.note(owner, name + " іде здобувати вовка. Як там справи, видно в меню: «Тактика», «Вовки».");
			ThreadPool.schedule(() -> leave(bot), 6_000); // He says it first, in the chat of the party.
		}
	}

	private static void no(Player owner, AiBot bot, boolean alone, String outcome, String plain)
	{
		if (alone)
		{
			AiCrew.say(owner, bot.getName(), outcome, plain);
		}
		else
		{
			AiCrew.note(owner, AiCompanion.title(bot.getName()) + ": " + plain);
		}
	}

	private static void leave(AiBot bot)
	{
		bot.leaveParty();
		AiCompanionService.free(bot);
		bot.getQuest().force(QUEST, true);
	}

	/** Everybody back, with or without a wolf; the quest stays in the journal and goes on from its place the next time. */
	static void cancel(Player owner, String who)
	{
		final AiCrewLife.Book book = AiCrewLife.book(owner.getName());
		boolean any = false;
		for (String name : new ArrayList<>(book.wolves.keySet()))
		{
			if ((who != null) && !who.equalsIgnoreCase(name))
			{
				continue;
			}
			any = true;
			if (ON.equals(book.wolves.remove(name)))
			{
				back(owner, name, "капитан позвал тебя обратно, волк подождёт: задание не закончено. Скажи, что возвращаешься", "Гаразд, вовк почекає. Повертаюсь.");
			}
		}
		AiCrewLife.save();
		AiCrew.note(owner, any ? "Вовки почекають, усі повертаються." : "Зараз ніхто не пішов по вовка.");
	}

	private static void back(Player owner, String name, String outcome, String plain)
	{
		final AiBot bot = AiBotManager.getInstance().getBot(name);
		if ((bot == null) || (bot.getPlayer() == null))
		{
			return; // The next choice of the pack brings him.
		}
		bot.getQuest().errandReset();
		welcome(owner, bot, outcome, plain);
	}

	/** Back to the captain from an errand. */
	static void welcome(Player owner, AiBot bot, String outcome, String plain)
	{
		final String name = bot.getName();
		if (!AiCrewPack.people(owner.getName()).contains(name))
		{
			AiCrewPack.bench(bot); // Replaced meanwhile: he rests with his wolf until he is called.
			return;
		}
		if (AiCompanionService.takeOwner(bot, bot.getPlayer(), owner.getName()))
		{
			AiCompanionService.startCall(bot, owner.getName(), 0, 0, 0, false);
			AiCrew.gather(owner, bot); // Only him: the order of the others stands.
			if (!bot.getPlayer().isDead() && !bot.getPlayer().isInParty())
			{
				AiCrew.note(owner, AiCompanion.title(name) + " поруч, але в групі немає місця. Відпусти когось і скажи «збір».");
			}
			ThreadPool.schedule(() -> AiCrew.say(owner, name, outcome, plain), 10_000);
		}
	}

	/** AiCrewPack.tick, every few seconds: the wish comes true, the quest goes on after a restart or a failure, he comes back. */
	static void tick(Player owner, long now)
	{
		final AiCrewLife.Book book = AiCrewLife.book(owner.getName());
		for (String name : new ArrayList<>(book.wolves.keySet()))
		{
			if (WISH.equals(book.wolves.get(name)))
			{
				final AiBot bot = AiCrew.crew(owner).stream().filter(b -> b.getName().equals(name)).findFirst().orElse(null);
				if ((bot != null) && has(bot.getPlayer()))
				{
					book.wolves.remove(name);
				}
				else if ((bot != null) && ready(bot.getPlayer()) && (AiCrew.team(owner).trip == null))
				{
					book.wolves.remove(name);
					AiCrewLife.save();
					AiCrew.team(owner).wolfAsks = name;
					AiCrew.team(owner).wolfAskedAt = now;
					AiCrew.say(owner, name, "ты получил" + bot.getPersona().g("", "а") + " первую профессию и можешь пойти за своим волком, как мечтал" + bot.getPersona().g("", "а") + ". Спроси капитана, отпустит ли он тебя сейчас", "Капітане, я вже можу піти по вовка! Відпустиш?");
				}
				continue;
			}
			AiBot bot = AiBotManager.getInstance().getBot(name);
			if ((bot == null) || !bot.isSpawned())
			{
				bot = AiCrewPack.enter(name, owner); // After a restart of the server: he goes on.
			}
			final Player p = bot == null ? null : bot.getPlayer();
			if (p == null)
			{
				continue;
			}
			if (has(p))
			{
				book.wolves.remove(name);
				AiCrewLife.save();
				AiCrew.note(owner, AiCompanion.title(name) + " повертається з вовком!");
				back(owner, name, "ты прош" + bot.getPersona().g("ёл", "ла") + " всё задание, сдал" + bot.getPersona().g("", "а") + " экзамен Мартину и вернул" + bot.getPersona().g("ся", "ась") + " к капитану с собственным волчонком. Похвастайся и придумай волку кличку", "Дивіться, кого я привів! Мій власний вовк!");
			}
			else if (p.isInsideZone(ZoneId.PEACE) && !p.isDead() && !AiCompanion.serving(bot))
			{
				AiCrewGear.provision(p);
			}
			if (!has(p) && !AiCompanion.serving(bot) && !p.isInParty() && ((bot.getQuest().forced() != QUEST) || bot.getQuest().forcedOver()))
			{
				bot.getQuest().force(QUEST, true);
			}
		}
	}

	// ---------------------------------------------------------------- the window

	private static final String[] STAGES =
	{
		"іде до Мартіна в Глудін",
		"полює на хижаків",
		"несе докази Мартіну",
		"іде до Белли в Глудіо",
		"іде до Метті в Діон",
		"іде до Еллі в Гіран",
		"іде складати іспит у Глудін"
	};

	static void click(Player owner, String[] a)
	{
		if (a.length > 2)
		{
			final String who = AiCrewBuild.all().contains(a[2]) ? a[2] : null;
			if (a[1].equals("go"))
			{
				order(owner, who);
			}
			else
			{
				cancel(owner, who);
			}
		}
		window(owner);
	}

	private static void window(Player owner)
	{
		final AiCrewLife.Book book = AiCrewLife.book(owner.getName());
		final StringBuilder sb = new StringBuilder("Вовка не дарують: напарник сам іде на квест Мартіна в Глудіні. Після першої профи (20 рівень): 50 хижаків, троє знавців і іспит. Поки його немає, пак воює без нього.<br1>");
		final List<String> go = new ArrayList<>();
		final List<String> stop = new ArrayList<>();
		sb.append(AiCrew.head("Хто з вовком"));
		for (String name : AiCrewPack.people(owner.getName()))
		{
			final AiBot bot = AiBotManager.getInstance().getBot(name);
			final Player p = bot == null ? null : bot.getPlayer();
			if (p == null)
			{
				continue;
			}
			final String state = book.wolves.get(name);
			final String text;
			if (has(p))
			{
				text = "<font color=\"00FF00\">має вовка" + (p.getSummon() != null ? ", " + p.getSummon().getLevel() + " рівень" : "") + "</font>";
			}
			else if (ON.equals(state))
			{
				final QuestState qs = p.getQuestState(SCRIPT);
				final int stage = (qs == null) || !qs.isStarted() ? 0 : cond(plan(), p, qs);
				int proofs = 0;
				for (int i = 0; i < RACES; i++)
				{
					proofs += p.getInventory().getInventoryItemCount(PROOF + i, -1);
				}
				text = STAGES[stage] + (stage == 1 ? ", " + proofs + " з " + PROOFS : "");
				stop.add(AiCompanion.title(name));
				stop.add("squadw stop " + name);
			}
			else if (AiCrewTactics.part(AiCrewPack.calling(name)) == AiCrewTactics.Part.SUMMON)
			{
				text = "ходить зі своїми слугами";
			}
			else
			{
				text = WISH.equals(state) ? "піде одразу після першої профи" : "без вовка";
				if (!WISH.equals(state))
				{
					go.add(AiCompanion.title(name));
					go.add("squadw go " + name);
				}
			}
			sb.append("<font color=\"LEVEL\">").append(AiCompanion.title(name)).append("</font>: ").append(text).append("<br1>");
		}
		if (!go.isEmpty())
		{
			sb.append(AiCrew.head("Відправити по вовка")).append(AiCrew.grid(go.toArray(new String[0])));
		}
		if (!stop.isEmpty())
		{
			sb.append(AiCrew.head("Покликати назад")).append(AiCrew.grid(stop.toArray(new String[0])));
		}
		sb.append("<br1>Можна й голосом: «Клер, зроби собі вовка».<br1>").append(AiCrew.grid("Назад", "squadt"));
		AiCrew.window(owner, "Вовки", sb.toString());
	}
}
