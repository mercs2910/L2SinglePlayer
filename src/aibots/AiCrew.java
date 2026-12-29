/*
 * Local (captain's brigade, 24.12): the captain's console - orders by chat, voice, the window and the hot keys go through here.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.enums.player.MacroType;
import org.l2jmobius.gameserver.entity.actor.enums.player.ShortcutType;
import org.l2jmobius.gameserver.entity.actor.holders.player.Macro;
import org.l2jmobius.gameserver.entity.actor.holders.player.MacroCmd;
import org.l2jmobius.gameserver.entity.actor.holders.player.Shortcut;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.handler.CommunityBoardHandler;
import org.l2jmobius.gameserver.handler.IParseBoardHandler;
import org.l2jmobius.gameserver.handler.IUserCommandHandler;
import org.l2jmobius.gameserver.handler.UserCommandHandler;
import org.l2jmobius.gameserver.network.enums.ChatType;
import org.l2jmobius.gameserver.network.serverpackets.NpcHtmlMessage;
import org.l2jmobius.gameserver.network.serverpackets.ShortcutInit;

final class AiCrew
{
	private static final Logger LOGGER = Logger.getLogger(AiCrew.class.getName());
	static final String BYPASS = "_bbscrew";

	/** How the crew spares itself between the fights. */
	enum Stance
	{
		CAREFUL("обережно"),
		NORMAL("звичайно"),
		HARD("жорстко");

		final String title;

		Stance(String title)
		{
			this.title = title;
		}
	}

	/** What one captain's crew does now (memory only; the counters and the goal - {@link AiCrewLife}). */
	static final class Team
	{
		volatile Stance stance = Stance.NORMAL;
		final AiCrewOrders orders = new AiCrewOrders();
		volatile boolean auto;
		/** Everyone takes a monster of his own ({@link AiCrewFight#own}), else all hit the one of the picker. */
		volatile boolean spread;
		volatile int[] anchor;
		volatile long deadSince;
		/** The scrolls spent on the captain on autobattle since this time. */
		volatile long raisedFrom;
		volatile int raised;
		volatile long idleSince;
		volatile String puller;
		/** The servant or the boss all of the crew hit (AiCrewRaid). */
		volatile Monster raidFocus;
		/** The raid fight: since when, and when it was last seen. */
		volatile long raidAt;
		volatile long raidSeen;
		volatile Creature prey;
		volatile boolean dragging;
		volatile long preySince;
		volatile Creature slept;
		volatile String sleeper;
		volatile long sleptUntil;
		volatile long retreatUntil;
		volatile long campUntil;
		volatile AiCrewTrip.Trip trip;
		volatile List<AiCrewTrip.Place> places = List.of();
		volatile long foughtAt;
		volatile Player seen;
		/** The monster the picker hits, its HP and when it last went down: out of reach - left alone for a while. */
		volatile Creature hit;
		volatile double hitHp;
		volatile long hitAt;
		/** The same for everyone on his own ({@link #spread}), by his object id. */
		final Map<Integer, Held> held = new ConcurrentHashMap<>();
		/** The crowd farm (AiCrewPack): since when the front man gathers, 0 - not now, -1 - all beat it. */
		volatile long crowdAt;
		volatile long packLookAt;
		/** The monster the pets were sent at and when (AiCrewPack.petsFirst). */
		volatile Creature petPrey;
		volatile long petAt;
		/** Who is chosen in the constructor (AiCrewBuild), {@code null} - not opened yet. */
		volatile List<String> draft;
		/** AiCrewTactics: the composition seen last and since when, when the model may be asked again. */
		volatile String sign = "";
		volatile long signAt;
		volatile long askAt;
		volatile boolean asking;
		volatile AiCrewTactics.Tactic tactic;
		/** Who has asked for leave to get a wolf (AiCrewWolf) and when. */
		volatile String wolfAsks;
		volatile long wolfAskedAt;
		/** The hero without a crew was shown the choice of the pack at this entry. */
		volatile Player offered;
		/** The hero the crew has greeted at this entry: one voice for all. */
		Player greeted;
		final java.util.Set<String> fewArrows = ConcurrentHashMap.newKeySet();
		final Map<Integer, Long> outOfReach = new ConcurrentHashMap<>();
	}

	private static final Map<String, Team> TEAMS = new ConcurrentHashMap<>();
	private static boolean _started;

	/** The hot keys: a client macro sends its text as a user command, these ids are free in the datapack or of no use here. */
	private record Key(int id, String verb, String name, String acronym, int icon, int slot, String run)
	{
	}

	/** The acronym: 4 letters at most (the column of the database). */
	private static final List<Key> KEYS = List.of(new Key(82, "/clanwarinfo", "Меню бригади", "Меню", 0, 4, "menu"), //
		new Key(83, "/allywarinfo", "Автобій", "Авто", 1, 5, "auto"), //
		new Key(102, "/fatiguetime", "Качаємось", "Кач", 2, 6, "pack"), //
		new Key(109, "/olympiadstat", "Відступ", "Геть", 3, 7, "retreat"), //
		new Key(90, "/warlist", "Привал", "Відп", 4, 8, "camp"));

	private AiCrew()
	{
	}

	// ---------------------------------------------------------------- the start

	static synchronized void init()
	{
		if (_started)
		{
			return;
		}
		_started = true;
		AiCrewLife.load();
		AiCrewLessons.load();
		installHandlers();
		ThreadPool.scheduleAtFixedRate(AiCrew::tick, 10_000, 1000);
	}

	/** The datapack registers its handlers later than the module starts: the board first, then ours in front of them. */
	private static void installHandlers()
	{
		if (CommunityBoardHandler.getInstance().getHandler("_bbshome") == null)
		{
			ThreadPool.schedule(AiCrew::installHandlers, 5_000);
			return;
		}
		CommunityBoardHandler.getInstance().registerHandler(new IParseBoardHandler()
		{
			@Override
			public boolean onCommand(String command, Player player)
			{
				click(player, command.substring(BYPASS.length()).trim());
				return true;
			}

			@Override
			public String[] getCommandList()
			{
				return new String[]
				{
					BYPASS
				};
			}
		});
		for (Key key : KEYS)
		{
			final IUserCommandHandler old = UserCommandHandler.getInstance().getHandler(key.id());
			UserCommandHandler.getInstance().registerHandler(new IUserCommandHandler()
			{
				@Override
				public boolean onCommand(int id, Player player)
				{
					if (!crew(player).isEmpty() || key.run().equals("menu"))
					{
						click(player, key.run());
						return true;
					}
					return (old != null) && old.onCommand(id, player);
				}

				@Override
				public int[] getCommandList()
				{
					return new int[]
					{
						key.id()
					};
				}
			});
		}
		LOGGER.info("AiCrew: the captain's window (" + BYPASS + ") and " + KEYS.size() + " hot keys are ready.");
	}

	// ---------------------------------------------------------------- who is who

	/** A new game. */
	static void forgetAll()
	{
		TEAMS.clear();
		AiArtisans.clear();
		AiNotices.clear();
		AiCrewLife.forgetAll();
	}

	record Held(Creature monster, double hp, long since)
	{
	}

	static Team team(Player owner)
	{
		return TEAMS.computeIfAbsent(owner.getName().toLowerCase(Locale.ROOT), k -> new Team());
	}

	static Team teamOf(String owner)
	{
		return owner == null ? null : TEAMS.get(owner.toLowerCase(Locale.ROOT));
	}

	/** The captain's companions in the world (dead ones too). */
	static List<AiBot> crew(Player owner)
	{
		final List<AiBot> out = new ArrayList<>();
		if ((owner == null) || AiBotManager.getInstance().isBot(owner))
		{
			return out;
		}
		for (String name : AiCompanion.companionsOf(owner.getName()))
		{
			final AiBot bot = AiBotManager.getInstance().getBot(name);
			if ((bot != null) && bot.isSpawned() && (bot.getPlayer() != null))
			{
				out.add(bot);
			}
		}
		return out;
	}

	/** Alive and near him. */
	static List<AiBot> near(Player owner, int range)
	{
		return crew(owner).stream().filter(b -> !b.getPlayer().isDead() && (b.getPlayer().calculateDistance3D(owner) <= range)).toList();
	}

	/** The captain of a companion if he is in the game, else {@code null}. */
	static Player captain(AiBot bot)
	{
		final String owner = AiCompanion.serving(bot) ? AiCompanion.owner(bot) : null;
		return owner == null ? null : bot.findPlayer(owner);
	}

	static boolean fighter(AiBot bot)
	{
		return !AiGroup.isHealer(bot.getPlayer());
	}

	// ---------------------------------------------------------------- the words

	/** One of the crew tells the captain, in his own words; {@code plain} - what he says without the model. */
	static void say(Player owner, String name, String outcome, String plain)
	{
		final List<AiBot> all = near(owner, 6000);
		if (all.isEmpty())
		{
			return;
		}
		final AiBot bot = all.stream().filter(b -> b.getName().equalsIgnoreCase(name)).findFirst().orElse(all.get(Rnd.get(all.size())));
		AiBotManager.getInstance().tells(bot, owner, outcome + ". Одной короткой фразой", plain);
	}

	/** The captain is back in the game: this one joins his party, and one of them all says hello - once per entry. */
	static void welcome(Player owner, AiBot bot)
	{
		gather(owner, bot);
		final Team team = team(owner);
		synchronized (team)
		{
			if (team.greeted == owner)
			{
				return;
			}
			team.greeted = owner;
		}
		// They are beside him by then: say() takes one who is near.
		ThreadPool.schedule(() -> say(owner, null, "капитан только что вошёл в игру, вы все уже у него в пати и рядом. Поприветствуй его за всех, по-свойски", "О, капітан! Ми всі тут."), 6000);
	}

	/** A line of the game itself, in his chat window. */
	static void note(Player owner, String text)
	{
		AiDebugLog.log("-", "CREW", owner.getName() + " <- " + text);
		owner.sendMessage(text);
	}

	/**
	 * AiBotManager.heard, a line of a live player in the general / party chat, by voice or whispered to his companion.
	 * @return {@code true} = an order of the crew, done here
	 */
	static boolean onChat(Player sender, ChatType type, Player target, String said)
	{
		// Typed with the wrong keyboard ("фул ,fa"), but an order all the same.
		final String typed = AiCrewWords.layout(said);
		final String text = (AiCrewWords.parse(said) == null) && (AiCrewWords.parse(typed) != null) ? typed : said;
		if (((type != ChatType.GENERAL) && (type != ChatType.PARTY) && (type != ChatType.WHISPER)) || AiBotManager.getInstance().isBot(sender))
		{
			return false;
		}
		if ((type == ChatType.WHISPER) && ((target == null) || crew(sender).stream().noneMatch(b -> b.getPlayer() == target)))
		{
			return false;
		}
		if (AiCrewWolf.heard(sender, text))
		{
			AiBotManager.getInstance().crewHeard(sender, text);
			return true;
		}
		if (!crew(sender).isEmpty() && AiCrewLessons.heard(sender, text))
		{
			AiBotManager.getInstance().crewHeard(sender, text);
			return true;
		}
		if ((type != ChatType.WHISPER) && AiCrewWords.prepare(text) && AiCrewTrip.prepare(sender))
		{
			AiBotManager.getInstance().crewHeard(sender, text);
			return true;
		}
		final AiCrewWords.Order order = AiCrewLessons.parse(sender.getName(), text);
		if (((order == null) || AiCrewWords.vague(order, text)) && !crew(sender).isEmpty() && AiCrewLessons.ask(sender, type, target, text, order))
		{
			return true;
		}
		if ((order == null) && AiCrewWords.start(text) && (type != ChatType.WHISPER) && AiCrewTrip.start(sender))
		{
			AiBotManager.getInstance().crewHeard(sender, text);
			return true;
		}
		if ((order == null) || (crew(sender).isEmpty() && (order.cmd() != AiCrewWords.Cmd.SQUAD) && (order.cmd() != AiCrewWords.Cmd.MENU) && (order.cmd() != AiCrewWords.Cmd.WOLF_OFF) && (order.cmd() != AiCrewWords.Cmd.PROF_OFF) && (order.cmd() != AiCrewWords.Cmd.QUEST_OFF)))
		{
			if ((order == null) && !crew(sender).isEmpty() && (AiCrewEar.ask(sender, type, target, text) || (((AiBattle.jev() == null) || !AiBattle.jev().ready()) && unheard(sender, text))))
			{
				return true;
			}
			return false;
		}
		final String who = (order.who() == null) && (type == ChatType.WHISPER) ? target.getName() : order.who();
		AiBotManager.getInstance().crewHeard(sender, text);
		if ((order.cmd() == AiCrewWords.Cmd.QUEST) && (order.number() == 0) && AiCrewWords.titled(text))
		{
			AiCrewQuest.named(sender, who, order.what(), text);
			return true;
		}
		return run(sender, new AiCrewWords.Order(order.cmd(), who, order.number(), order.what()));
	}

	/** By a boss a short word is an order the microphone spoilt: asked again at once, no jokes about it. */
	static boolean unheard(Player sender, String text)
	{
		if (!AiVoice.justSaid(text) || (AiVoice.words(text).size() > 3) || AiCrewLessons.talk(text) || !AiCrewRaid.near(sender) || crew(sender).isEmpty())
		{
			return false;
		}
		AiBotManager.getInstance().crewHeard(sender, text);
		AiSocial.say(crew(sender).get(0).getPlayer(), ChatType.PARTY, "Не розчули, повтори.");
		return true;
	}

	/** @return {@code false} - it means nothing now (the usual way takes the line) */
	static boolean run(Player owner, AiCrewWords.Order order)
	{
		if (AiSpoilTrip.active(owner) && (order.cmd() != AiCrewWords.Cmd.MENU))
		{
			note(owner, "Загін чекає, поки ти в поході з гномами.");
			return true;
		}
		final Team team = team(owner);
		final String who = order.who();
		AiDebugLog.log("-", "CREW", owner.getName() + ": " + order);
		switch (order.cmd())
		{
			case MENU ->
			{
				if (crew(owner).isEmpty())
				{
					AiCrewPack.window(owner);
				}
				else
				{
					menu(owner);
				}
			}
			case SQUAD ->
			{
				final boolean own = !crew(owner).isEmpty();
				if ((order.what() == null) && (order.number() == 0))
				{
					AiCrewPack.window(owner);
				}
				else if (order.what() == null)
				{
					AiCrewPack.window(owner, order.number());
				}
				else
				{
					AiCrewPack.ask(owner, AiCrewPack.find(AiCrewPack.Kind.valueOf(order.what()), order.number() != 0 ? order.number() : own ? crew(owner).size() + 1 : 0));
				}
			}
			case AUTO_ON -> AiCrewFight.auto(owner, true, who);
			case AUTO_OFF ->
			{
				if (!team.auto)
				{
					return false;
				}
				AiCrewFight.auto(owner, false, null);
			}
			case CHIEF ->
			{
				pack(owner, who);
				say(owner, who, "капитан назначил тебя ведущим пачки: ты выбираешь цели, остальные бьют по твоему ассисту. Подтверди", "Веду. Бейте мою цель.");
			}
			case SPREAD -> spread(owner);
			case PULL -> AiCrewFight.pull(owner, who);
			case PULL_OFF ->
			{
				if (team.puller == null)
				{
					return false;
				}
				AiCrewFight.stopPull(owner.getName());
				say(owner, who, "капитан сказал больше не тянуть мобов, ты вернулся в строй", "Добре, більше не тягну.");
			}
			case SLEEP -> AiCrewFight.sleep(owner, who);
			case RETREAT -> AiCrewFight.retreat(owner);
			case CAREFUL -> stance(owner, Stance.CAREFUL, who);
			case HARD -> stance(owner, Stance.HARD, who);
			case NORMAL -> stance(owner, Stance.NORMAL, who);
			case PLACES -> AiCrewTrip.places(owner);
			case BOSS -> AiCrewTrip.boss(owner);
			case WISH -> AiCrewWish.show(owner);
			case GOAL -> AiCrewLife.goals(owner);
			case GOAL_LEVEL -> AiCrewLife.goalLevel(owner, order.number());
			case GOAL_ADENA -> AiCrewLife.goalAdena(owner, order.number(), null);
			case GOAL_WEAPON -> AiCrewLife.goalWeapon(owner, order.what());
			case CAMP -> AiCrewLife.camp(owner);
			case CAMP_OFF ->
			{
				if (team.campUntil == 0)
				{
					return false;
				}
				AiCrewLife.campOver(owner, true);
			}
			case SCORE -> AiCrewLife.score(owner);
			case BET -> AiCrewLife.bets(owner);
			case BET_DEATH -> AiCrewLife.bet(owner, who, true);
			case BET_KILLS -> AiCrewLife.bet(owner, who, false);
			case RIVALS -> AiCrewRivals.challenge(owner);
			case RIVALS_IGNORE ->
			{
				if (!AiCrewRivals.around(owner))
				{
					return false;
				}
				AiCrewRivals.ignore(owner);
			}
			case GATHER ->
			{
				gather(owner);
				say(owner, who, "капитан собрал бригаду, все в сборе", "Ми тут, капітане.");
			}
			case WOLF -> AiCrewWolf.order(owner, who);
			case WOLF_OFF -> AiCrewWolf.cancel(owner, who);
			case PROF -> AiCrewProf.order(owner, order.what());
			case PROF_OFF -> AiCrewProf.cancel(owner, order.what());
			case QUEST -> AiCrewQuest.order(owner, who, order.number(), order.what());
			case QUEST_OFF ->
			{
				if (AiCrewLife.book(owner.getName()).quests.isEmpty())
				{
					return false; // Nobody is out: it is talk.
				}
				AiCrewQuest.cancel(owner, order.what() != null ? order.what() : who);
			}
			case TACTIC -> AiCrewTactics.wish(owner, order.what());
			case BUFF ->
			{
				AiCrewTrip.dance(owner); // He asks while they wait before a boss: the dances too.
				AiCrewBuff.order(owner, order.what());
			}
			case BUFF_OFF ->
			{
				if (!AiCrewBuff.stop(owner))
				{
					return false;
				}
				note(owner, "Бригада: баф зупинено.");
			}
		}
		return true;
	}

	/** The crew levels as a pack with {@code chief} (or the last one, or Claire) picking the monsters. */
	static void pack(Player owner, String chief)
	{
		gather(owner);
		team(owner).spread = false;
		final String now = AiCompanion.picker(owner.getName());
		AiCompanion.setPack(owner.getName(), chief != null ? chief : now != null ? now : AiCrewPack.lead(owner.getName()));
	}

	/** Everyone takes a monster of his own near the captain; who is left without one helps the others. */
	static void spread(Player owner)
	{
		pack(owner, null);
		team(owner).spread = true;
		say(owner, null, "капитан велел рассыпаться: каждый берёт своего моба рядом с ним, а у кого своего нет - помогает другим. Подтверди", "Кожен бере свого!");
	}

	/** Everybody alive in one party with him, on their feet and with him. */
	static void gather(Player owner)
	{
		final Team team = team(owner);
		team.orders.cancel();
		if (team.campUntil > 0)
		{
			AiCrewLife.campOver(owner, false);
		}
		team.retreatUntil = 0;
		crew(owner).forEach(bot -> gather(owner, bot));
	}

	static void gather(Player owner, AiBot bot)
	{
		if (AiSpoilTrip.active(owner))
		{
			return;
		}
		final Player p = bot.getPlayer();
		if (p.isDead())
		{
			return;
		}
		if (!p.isInParty() && ((owner.getParty() == null) || owner.getParty().isLeader(owner)))
		{
			AiSocial.acceptPartyInvite(p, owner);
		}
		if ((bot.getGoals().getMode() != AiGoals.Mode.ASSIST) || !owner.getName().equalsIgnoreCase(bot.getGoals().getModePlayer()))
		{
			AiCompanion.onCommand(bot);
			bot.getGoals().setPlan(List.of(new AiGoals.Step(AiGoals.Action.ASSIST, owner.getName())));
			bot.getGoals().setMode(AiGoals.Mode.ASSIST, owner.getName());
		}
	}

	private static void stance(Player owner, Stance stance, String who)
	{
		team(owner).stance = stance;
		note(owner, "Темп бригади: " + stance.title + ".");
		say(owner, who, switch (stance)
		{
			case CAREFUL -> "капитан велел осторожно: чаще отдыхаете и беретесь за нового моба только здоровыми. Подтверди";
			case HARD -> "капитан велел жёстко: бьёте без пауз, отдыхаете только на краю смерти. Подтверди с огоньком";
			default -> "капитан вернул обычный темп. Подтверди";
		}, "Зрозуміло.");
	}

	// ---------------------------------------------------------------- hooks of the hunt

	/** AiHunt.partyTired by the captain's order ({@link Stance}). */
	static boolean tired(Player p, String owner)
	{
		final Team team = teamOf(owner);
		final Stance stance = team == null ? Stance.NORMAL : team.stance;
		return tired(stance, p.getCurrentHp() / Math.max(1, p.getMaxHp()), AiHunt.partyTired(p)) && !p.isDead();
	}

	/** Pure (test). */
	static boolean tired(Stance stance, double hp, boolean usual)
	{
		return switch (stance)
		{
			case CAREFUL -> usual || (hp < 0.7);
			case HARD -> hp < 0.25;
			default -> usual;
		};
	}

	/** AiGoals.leaderTick, first: the crew's own business with the captain. @return {@code true} = this tick is taken */
	static boolean leaderTick(AiBot bot, Player me, Player owner)
	{
		if ((captain(bot) != owner) || (bot.getGoals().getMode() != AiGoals.Mode.ASSIST))
		{
			return false;
		}
		final Team team = team(owner);
		return AiCrewRivals.crewTick(bot, me, owner) || AiCrewRaid.tick(bot, me, owner) || AiCrewTrip.crewTick(bot, me, owner, team) || AiCrewFight.pullTick(bot, me, owner, team)
			|| team.orders.direct(bot, me) || AiCrewPack.crowdTick(bot, me, owner, team);
	}

	// ---------------------------------------------------------------- the tick

	/** The captain, 28.12: a servitor of the crew stays until it is dismissed or falls, and eats no crystals. */
	private static void keep(Player owner)
	{
		final List<Player> all = new ArrayList<>(List.of(owner));
		crew(owner).stream().map(AiBot::getPlayer).filter(java.util.Objects::nonNull).forEach(all::add);
		for (Player p : all)
		{
			if (p.getSummon() instanceof org.l2jmobius.gameserver.entity.actor.instance.Servitor s)
			{
				s.setLifeTimeRemaining(s.getLifeTime());
				s.setItemConsumeInterval(0);
			}
		}
	}

	private static void tick()
	{
		final long now = System.currentTimeMillis();
		try
		{
			for (Player p : new ArrayList<>((Collection<Player>) World.getPlayers()))
			{
				if (!p.isOnline() || AiBotManager.getInstance().isBot(p))
				{
					continue;
				}
				AiArtisans.tick(p, now);
				if (p.isSpawned()) AiNotices.tick(p, now);
				if (AiSpoilTrip.active(p))
				{
					AiStore.tick(p, now);
					continue;
				}
				if (AiCompanion.companionsOf(p.getName()).isEmpty())
				{
					final Team alone = team(p);
					final AiCrewLife.Book book = AiCrewLife.book(p.getName());
					if (!book.profs.isEmpty() || !book.wolves.isEmpty() || !book.quests.isEmpty())
					{
						AiCrewWolf.tick(p, now); // Everybody is out on an errand: they still come back.
						AiCrewProf.errands(p);
						AiCrewQuest.tick(p, now);
						continue;
					}
					if (alone.offered != p)
					{
						alone.offered = p; // A new hero: the game begins with the choice of the pack.
						ThreadPool.schedule(() -> AiCrewPack.offer(p), 8000);
					}
					continue;
				}
				final Team team = team(p);
				if (team.seen != p)
				{
					team.seen = p; // He has just come in.
					team.auto = false;
					team.trip = null;
					AiCrewLife.cameIn(p);
					ThreadPool.schedule(() -> keys(p), 4000);
				}
				if (p.isInCombat())
				{
					team.foughtAt = now;
				}
				keep(p);
				team.orders.tick(p, now);
				AiCrewFight.tick(p, team, now);
				AiCrewTrip.tick(p, team, now);
				AiCrewReady.tick(p, now);
				AiCrewOdds.tick(p, now);
				AiCrewWish.tick(p, team, now);
				AiCrewLife.tick(p, team, now);
				AiCrewPack.tick(p, team, now);
				AiCrewRivals.schedule(p, team, now);
			}
			AiArtisans.departures();
			AiNotices.departures();
			AiCrewRivals.tick(now);
			AiCrewLife.saveIfDue(now);
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiCrew: tick failed", e);
		}
	}

	// ---------------------------------------------------------------- the hot keys

	/** Once per character: the macros, and their places on the first bar where it is empty. Moved or thrown off - they are not put back. */
	private static void keys(Player owner)
	{
		boolean added = false;
		for (Key key : KEYS)
		{
			if (owner.getMacros().getAllMacroses().values().stream().anyMatch(m -> m.getCommands().stream().anyMatch(c -> key.verb().equals(c.getCmd()))))
			{
				continue;
			}
			final Macro macro = new Macro(0, key.icon(), key.name(), "Бригада", key.acronym(), List.of(new MacroCmd(0, MacroType.TEXT, 0, 0, key.verb())));
			owner.registerMacro(macro);
			added = true;
			for (int i = 0; i < 12; i++)
			{
				final int slot = (key.slot() + i) % 12;
				if (owner.getShortcut(slot, 0) == null)
				{
					owner.registerShortcut(new Shortcut(slot, 0, ShortcutType.MACRO, macro.getId(), 0));
					break;
				}
			}
		}
		if (added)
		{
			owner.sendPacket(new ShortcutInit(owner));
			note(owner, "На панелі з'явились кнопки бригади: Меню, Автобій, Качаємось, Відступ, Привал.");
		}
	}

	// ---------------------------------------------------------------- the window

	static void click(Player owner, String command)
	{
		if ((owner == null) || AiBotManager.getInstance().isBot(owner))
		{
			return;
		}
		if (command.equals("desk") || command.startsWith("desk "))
		{
			AiCrewDesk.click(owner, command.substring(4).trim());
			return;
		}
		final String[] a = command.split(" ");
		if (a[0].equals("drop"))
		{
			AiBattleSet.drop(owner, Integer.parseInt(a[1])); // Alt and a click on a buff in the client.
			return;
		}
		if (AiSpoilTrip.active(owner) && !a[0].equals("menu") && !a[0].isEmpty())
		{
			note(owner, "Загін чекає, поки ти в поході з гномами.");
			return;
		}
		if (a[0].equals("mate") || a[0].equals("mark"))
		{
			team(owner).orders.click(owner, a);
			return;
		}
		if (crew(owner).isEmpty() && !a[0].startsWith("squad") && !a[0].equals("recruit"))
		{
			AiCrewPack.window(owner); // Nobody to order yet: first the pack.
			return;
		}
		final Team team = team(owner);
		switch (a[0])
		{
			case "", "menu" -> menu(owner);
			case "auto" ->
			{
				AiCrewFight.auto(owner, !team.auto, null);
				menuIfOpen(owner, a);
			}
			case "chief" ->
			{
				pack(owner, AiCompanion.spoken(a[1]));
				menu(owner);
			}
			case "pack" ->
			{
				pack(owner, null);
				say(owner, AiCompanion.picker(owner.getName()), "капитан дал команду качаться: ты выбираешь ближайших мобов, остальные бьют вместе с тобой", "Качаємось! Бийте мою ціль.");
			}
			case "assist" ->
			{
				gather(owner);
				team.spread = false;
				AiCompanion.setPack(owner.getName(), "");
				say(owner, null, "капитан велел бить только его цель", "Б'ємо твою ціль.");
			}
			case "follow" ->
			{
				team.orders.cancel();
				AiCompanion.setPack(owner.getName(), "");
				crew(owner).forEach(b -> b.getGoals().command(List.of(new AiGoals.Step(AiGoals.Action.FOLLOW, owner.getName()))));
			}
			case "stay" ->
			{
				team.orders.cancel();
				AiCompanion.setPack(owner.getName(), "");
				crew(owner).forEach(b -> b.getGoals().command(List.of(new AiGoals.Step(AiGoals.Action.STAY, owner.getName()))));
			}
			case "stance" ->
			{
				stance(owner, Stance.valueOf(a[1]), null);
				menu(owner);
			}
			case "pull" ->
			{
				if (team.puller != null)
				{
					AiCrewFight.stopPull(owner.getName());
					note(owner, "Більше ніхто не тягне мобів.");
				}
				else
				{
					AiCrewFight.pull(owner, null);
				}
			}
			case "camp" ->
			{
				if (team.campUntil > 0)
				{
					AiCrewLife.campOver(owner, true);
				}
				else
				{
					AiCrewLife.camp(owner);
				}
			}
			case "squad" ->
			{
				if (a.length > 2)
				{
					AiCrewPack.choose(owner, AiCrewPack.Pack.valueOf(a[1]), a[2]);
				}
				else if (a.length > 1)
				{
					AiCrewPack.ask(owner, AiCrewPack.Pack.valueOf(a[1]));
				}
				else
				{
					AiCrewPack.window(owner);
				}
			}
			case "squadb" -> AiCrewBuild.click(owner, team, a);
			case "squadt" -> AiCrewTactics.click(owner, team, a);
			case "squadw" -> AiCrewWolf.click(owner, a);
			case "squadp" -> AiCrewProf.click(owner, a);
			case "squadq" -> AiCrewQuest.click(owner, a);
			case "squads" -> AiCrewPack.window(owner, Integer.parseInt(a[1]));
			case "recruit" -> AiCompanion.recruit(owner);
			case "dismiss" -> AiCompanion.dismiss(owner);
			case "place" -> AiCrewTrip.go(owner, Integer.parseInt(a[1]), "tp".equals(a[2]));
			case "goal" -> AiCrewLife.goalClick(owner, a);
			case "bet" -> AiCrewLife.betClick(owner, a);
			case "fight" -> AiCrewRivals.challenge(owner);
			case "ignore" -> AiCrewRivals.ignore(owner);
			default -> run(owner, new AiCrewWords.Order(AiCrewWords.Cmd.valueOf(a[0].toUpperCase(Locale.ROOT)), null, 0, null));
		}
	}

	private static void menuIfOpen(Player owner, String[] a)
	{
		if (a.length > 1)
		{
			menu(owner);
		}
	}

	static String button(String label, String cmd)
	{
		return "<button value=\"" + label + "\" action=\"bypass -h " + BYPASS + " " + cmd + "\"" + AiPanel.face(label) + ">";
	}

	/** Rows of three buttons: label, command, label, command... */
	static String grid(String... pairs)
	{
		final StringBuilder sb = new StringBuilder("<table width=270>");
		for (int i = 0; i < pairs.length; i += 6)
		{
			sb.append("<tr>");
			for (int j = i; j < (i + 6); j += 2)
			{
				sb.append("<td width=90 align=center>").append(j < pairs.length ? button(pairs[j], pairs[j + 1]) : "&nbsp;").append("</td>");
			}
			sb.append("</tr>");
		}
		return sb.append("</table>").toString();
	}

	static void window(Player owner, String title, String body)
	{
		if (AiCrewDesk.quiet())
		{
			return;
		}
		show(owner, title, body);
	}

	/** Also over the desk: it has no such question of its own. */
	static void show(Player owner, String title, String body)
	{
		final NpcHtmlMessage html = new NpcHtmlMessage("<html><title>" + title + "</title><body>" + body + "</body></html>");
		AiDebugLog.log("-", "CREW", owner.getName() + " window '" + title + "', " + body.length() + " chars");
		owner.sendPacket(html);
	}

	static String head(String text)
	{
		return "<br1><font color=\"LEVEL\">" + text + "</font><br1>";
	}

	static void menu(Player owner)
	{
		if (AiCrewDesk.open(owner))
		{
			return;
		}
		final Team team = team(owner);
		final String chief = AiCompanion.picker(owner.getName());
		final StringBuilder sb = new StringBuilder();
		sb.append("Пак: ").append(AiCrewPack.title(owner.getName())).append(", вас ").append(crew(owner).size() + 1).append(".<br1>");
		sb.append("Темп: ").append(team.stance.title).append(". Веде: ").append(chief == null ? "ти" : AiCompanion.title(chief)).append(".<br1>");
		sb.append("Автобій: ").append(team.auto ? "<font color=\"00FF00\">увімкнено</font>" : "вимкнено").append(".<br1>");
		final String goal = AiCrewLife.goalText(owner);
		if (goal != null)
		{
			sb.append("Ціль: ").append(goal).append("<br1>");
		}
		sb.append(head("Автобій і склад"));
		sb.append(grid(team.auto ? "Вимкнути" : "Увімкнути", "auto menu", "Склад", "squad", "Тактика", "squadt"));
		sb.append(head("Хто веде пачку"));
		final List<String> chiefs = new ArrayList<>();
		for (AiBot b : crew(owner))
		{
			chiefs.add(AiCompanion.title(b.getName()));
			chiefs.add("chief " + b.getName().toLowerCase(Locale.ROOT));
		}
		sb.append(grid(chiefs.toArray(new String[0])));
		sb.append(head("Бій"));
		sb.append(grid("Качаємось", "pack", "Врозсип", "spread", "Мій асист", "assist", team.puller == null ? "Тягни" : "Не тягни", "pull", "Приспи", "sleep", "Відступ", "retreat", "За мною", "follow", "Обережно", "stance CAREFUL", "Звичайно", "stance NORMAL", "Жорстко", "stance HARD"));
		sb.append(head("Пригоди"));
		sb.append(grid("Куди підемо", "places", "На боса", "boss", "Кому що треба", "wish", "Ціль вечора", "goal menu", "Суперники", "fight", "Привал", "camp", "Хто набив", "score", "Парі", "bet menu", "Збір", "gather", "Чекайте", "stay"));
		window(owner, "Бригада", sb.toString());
	}

	/** He may be moved / led now (not in a fight for the trip by the crew's teleport). */
	static String busy(Player owner)
	{
		return owner.isDead() ? "ти мертвий" : owner.isInOlympiadMode() || owner.isOnEvent() || owner.isInDuel() || owner.isInStoreMode() || owner.isInBoat() || owner.isInsideZone(ZoneId.JAIL) || (owner.getInstanceId() != 0) ? "ти зайнятий" : null;
	}
}
