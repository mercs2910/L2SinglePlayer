/*
 * Local (captain's brigade, 24.12): a rival pack - four ordinary bots that come to the captain's hunting place, tease his crew and fight it
 * pack against pack when he calls them out. Nobody loses exp in that fight: the fallen are raised with it back.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

final class AiCrewRivals
{
	private static final Logger LOGGER = Logger.getLogger(AiCrewRivals.class.getName());

	/** Name, a woman, the base class, the 2nd profession it grows into. */
	private record Rival(String name, boolean female, int base, int calling)
	{
	}

	private static final List<Rival> PACK = List.of(new Rival("Vorgas", false, 44, 46), new Rival("Karrin", true, 31, 36), new Rival("Nyxara", true, 38, 40), new Rival("Mirael", true, 25, 30));
	private static final int FROM_LEVEL = 3;
	private static final long EVERY_MIN_MS = 25 * 60_000L;
	private static final long EVERY_MAX_MS = 45 * 60_000L;
	private static final long STAY_MS = 5 * 60_000L;
	private static final long READY_MS = 10_000L;
	private static final long FIGHT_MS = 180_000L;
	private static final int FIELD = 2500;

	private enum Phase
	{
		COMING,
		AROUND,
		READY,
		FIGHT,
		OVER
	}

	private static final class Visit
	{
		final Player owner;
		final List<AiBot> pack = new ArrayList<>();
		final List<Location> homes = new ArrayList<>();
		final List<AiBot> crew = new ArrayList<>();
		volatile Phase phase = Phase.COMING;
		volatile long at = System.currentTimeMillis();
		volatile int[] spot;
		final boolean called;

		Visit(Player owner, boolean called)
		{
			this.owner = owner;
			this.called = called;
		}
	}

	/** One captain at a time: the pack is one. */
	private static volatile Visit _visit;
	private static volatile long _nextAt;

	private AiCrewRivals()
	{
	}

	// ---------------------------------------------------------------- queries

	static boolean around(Player owner)
	{
		final Visit v = _visit;
		return (v != null) && (v.owner == owner) && (v.phase != Phase.OVER);
	}

	/** The captain's crew gets ready for the fight or fights. */
	static boolean fight(Player owner)
	{
		final Visit v = _visit;
		return (v != null) && (v.owner == owner) && ((v.phase == Phase.READY) || (v.phase == Phase.FIGHT));
	}

	/** Both are on the two sides of the fight going on. */
	static boolean sparring(Creature a, Creature b)
	{
		final Visit v = _visit;
		return (v != null) && (v.phase == Phase.FIGHT) && ((rival(v, a) && ours(v, b)) || (rival(v, b) && ours(v, a)));
	}

	private static boolean rival(Visit v, Creature c)
	{
		return v.pack.stream().anyMatch(b -> b.getPlayer() == c);
	}

	private static boolean ours(Visit v, Creature c)
	{
		return (c == v.owner) || v.crew.stream().anyMatch(b -> b.getPlayer() == c);
	}

	/** Whom {@code p} fights: his target while it stands, else the nearest one of the other side. */
	private static Player foe(Visit v, Player p)
	{
		final List<Player> foes = new ArrayList<>();
		(rival(v, p) ? v.crew : v.pack).forEach(b -> foes.add(b.getPlayer()));
		if (rival(v, p))
		{
			foes.add(v.owner);
		}
		foes.removeIf(f -> (f == null) || f.isDead() || (f.calculateDistance3D(p) > FIELD));
		return foes.contains(p.getTarget()) ? (Player) p.getTarget() : foes.stream().min(Comparator.comparingDouble(f -> f.calculateDistance3D(p))).orElse(null);
	}

	/** For the autobattle of the captain. */
	static Player foeOf(Player owner)
	{
		final Visit v = _visit;
		return (v != null) && (v.owner == owner) && (v.phase == Phase.FIGHT) ? foe(v, owner) : null;
	}

	// ---------------------------------------------------------------- they come

	/** The tick of a captain: now and then they come by themselves, while he hunts in the field. */
	static void schedule(Player owner, AiCrew.Team team, long now)
	{
		if (_nextAt == 0)
		{
			_nextAt = now + Rnd.get(EVERY_MIN_MS, EVERY_MAX_MS);
		}
		if ((now < _nextAt) || (_visit != null) || (owner.getLevel() < FROM_LEVEL) || ((now - team.foughtAt) > 60_000) || (team.trip != null) || (team.campUntil > 0) || (AiCrew.busy(owner) != null) || owner.isInsideZone(ZoneId.PEACE) || (AiCrew.near(owner, 2000).size() < 2) || AiCrewRaid.near(owner))
		{
			return;
		}
		come(owner, false);
	}

	private static void come(Player owner, boolean called)
	{
		_nextAt = System.currentTimeMillis() + Rnd.get(EVERY_MIN_MS, EVERY_MAX_MS);
		final Visit v = new Visit(owner, called);
		_visit = v;
		ThreadPool.execute(() ->
		{
			try
			{
				bring(v);
			}
			catch (Exception e)
			{
				LOGGER.log(Level.WARNING, "AiCrewRivals: they could not come", e);
				_visit = null;
			}
		});
	}

	private static void bring(Visit v)
	{
		final Player owner = v.owner;
		v.spot = AiCrewTrip.around(owner, 900);
		for (Rival r : PACK)
		{
			AiNames.reserve(r.name(), r.female());
			final AiBot bot = AiCompanionBody.ensure(r.name(), r.female(), r.base(), r.calling(), new Location(owner.getX(), owner.getY(), owner.getZ()));
			final Player p = bot == null ? null : bot.getPlayer();
			if ((p == null) || p.isDead() || bot.isEscaping() || AiCompanion.serving(bot) || (AiCompanionOrders.busyWhy(bot, p) != null))
			{
				continue;
			}
			bot.leaveParty();
			level(bot, p, owner.getLevel());
			v.homes.add(p.getLocation());
			v.pack.add(bot); // From now on their tick is here.
			bot.getCombat().abandon("идёт к чужой пачке");
			bot.jumpTo(new Location(v.spot[0] + Rnd.get(-120, 120), v.spot[1] + Rnd.get(-120, 120), v.spot[2]), "соперники пришли к " + owner.getName());
			bot.getHunt().setSpotHere(p, false);
		}
		if (v.pack.size() < 2)
		{
			AiCrew.note(owner, "Суперники зараз зайняті, спробуй пізніше.");
			leave(v);
			return;
		}
		v.at = System.currentTimeMillis();
		v.phase = Phase.AROUND;
		final AiBot boss = v.pack.get(0);
		AiCrew.note(owner, "Поруч з'явилась чужа пачка: " + String.join(", ", v.pack.stream().map(AiBot::getName).toList()) + ".");
		if (v.called)
		{
			tell(v, boss, "капитан " + owner.getName() + " вызвал вашу пачку на бой пачка на пачку. Вы пришли. Дерзко ответь", "Кликали? Ну тримайтесь!");
			ready(v);
			return;
		}
		tell(v, boss, "вы пачкой пришли на место, где качается " + owner.getName() + " со своей бригадой, и забираете его мобов. Дерзко подколи их", "Це тепер наша точка, малеча.");
		ThreadPool.schedule(() ->
		{
			if (v.phase == Phase.AROUND)
			{
				AiCrew.say(owner, null, "чужая пачка (главный " + boss.getName() + ") пришла на ваше место и забирает мобов. Возмутись и подначь капитана вызвать их на бой", "Капітане, та вони наших мобів крадуть!");
			}
		}, 7000);
		AiCrew.window(owner, "Чужа пачка", boss.getName() + " і компанія забирають ваших мобів.<br>У бою ніхто не втрачає досвід, полеглих одразу піднімуть.<br>" + AiCrew.grid("До бою", "fight", "Ігнорувати", "ignore"));
	}

	/** Never weaker than the captain, at most two levels stronger. */
	private static void level(AiBot bot, Player p, int level)
	{
		final int want = Math.max(level, Math.min(p.getLevel(), level + 2));
		final long exp = ExperienceData.getInstance().getExpForLevel(want);
		if (p.getLevel() < want)
		{
			p.addExpAndSp(exp - p.getExp(), 0);
			bot.onLevelUp();
		}
		else if (p.getLevel() > want)
		{
			p.removeExpAndSp(p.getExp() - exp, 0, false);
		}
	}

	private static void tell(Visit v, AiBot bot, String outcome, String plain)
	{
		AiBotManager.getInstance().tells(bot, v.owner, outcome + ". Одной короткой фразой", plain);
	}

	// ---------------------------------------------------------------- his answer

	static void challenge(Player owner)
	{
		final Visit v = _visit;
		final String busy = AiCrew.busy(owner);
		if (busy != null)
		{
			AiCrew.note(owner, "Зараз не вийде: " + busy + ".");
			return;
		}
		if (owner.isInsideZone(ZoneId.PEACE))
		{
			AiCrew.note(owner, "Тут не поб'єшся: вийдіть з міста в поле.");
			return;
		}
		if (v == null)
		{
			AiCrew.note(owner, "Викликаємо суперників...");
			come(owner, true);
		}
		else if ((v.owner == owner) && (v.phase == Phase.AROUND))
		{
			tell(v, v.pack.get(0), "капитан " + owner.getName() + " вызвал вас на бой пачка на пачку. Прими вызов с издёвкой", "О, сміливі знайшлись. До бою!");
			ready(v);
		}
	}

	static void ignore(Player owner)
	{
		final Visit v = _visit;
		if ((v != null) && (v.owner == owner) && (v.phase == Phase.AROUND))
		{
			tell(v, v.pack.get(0), "бригада " + owner.getName() + " не приняла вызов и отмалчивается. Посмейся над ними напоследок, вы скоро уходите", "Так і думав. Боягузи.");
			v.at = Math.min(v.at, (System.currentTimeMillis() - STAY_MS) + 60_000);
		}
	}

	private static void ready(Visit v)
	{
		AiCrew.gather(v.owner);
		AiCrewTrip.cancel(v.owner, null);
		AiCrewFight.stopPull(v.owner.getName());
		v.crew.clear();
		// shortcut: the rivals are four, so are the captain's usual people; the bench fights too when the rivals bring a full pack.
		v.crew.addAll(AiCrew.near(v.owner, FIELD).stream().filter(b -> AiCrewPack.member(b.getName()) == null).toList());
		v.at = System.currentTimeMillis();
		v.phase = Phase.READY;
		AiCrew.note(v.owner, "Бій пачка на пачку за 10 секунд!");
	}

	// ---------------------------------------------------------------- the ticks of the bots

	/** AiBot.tick of a rival during the visit. @return {@code true} = taken */
	static boolean tick(AiBot bot, Player p)
	{
		final Visit v = _visit;
		if ((v == null) || !v.pack.contains(bot))
		{
			return false;
		}
		if (p.isDead())
		{
			return v.phase == Phase.FIGHT;
		}
		switch (v.phase)
		{
			case READY ->
			{
				bot.setHunting(false);
				if (p.calculateDistance3D(v.owner) > 600)
				{
					bot.go(v.owner.getX(), v.owner.getY(), v.owner.getZ(), 500, "идёт на бой с пачкой " + v.owner.getName());
				}
			}
			case FIGHT -> engage(v, bot, p);
			default ->
			{
				if ((p.getCurrentHpPercent() < 40) && !p.isInCombat())
				{
					bot.setHunting(false);
					bot.sit();
				}
				else if (!p.isSitting() || AiHunt.partyRested(p) || bot.isUnderAttack())
				{
					bot.stand();
					if (Math.hypot(p.getX() - v.spot[0], p.getY() - v.spot[1]) > 1500)
					{
						bot.setHunting(false);
						bot.go(v.spot[0], v.spot[1], v.spot[2], 300, "возвращается к своей пачке");
					}
					else
					{
						bot.setHunting(true);
					}
				}
			}
		}
		return true;
	}

	/** AiCrew.leaderTick of a companion. */
	static boolean crewTick(AiBot bot, Player me, Player owner)
	{
		final Visit v = _visit;
		if ((v == null) || (v.owner != owner) || !v.crew.contains(bot))
		{
			return false;
		}
		if (v.phase == Phase.FIGHT)
		{
			return engage(v, bot, me);
		}
		return false;
	}

	private static boolean engage(Visit v, AiBot bot, Player p)
	{
		final Player foe = foe(v, p);
		if (foe == null)
		{
			return false;
		}
		if (p.isSitting())
		{
			bot.stand();
		}
		if (AiGroup.isHealer(p) && (v.crew.contains(bot) ? v.crew : v.pack).stream().anyMatch(b -> (b != bot) && !b.getPlayer().isDead()))
		{
			bot.setHunting(false); // The healer keeps behind while somebody stands in front of it.
			return true;
		}
		bot.getCombat().engage(foe, "бой пачка на пачку");
		return true;
	}

	// ---------------------------------------------------------------- the course of the visit

	static void tick(long now)
	{
		final Visit v = _visit;
		if (v == null)
		{
			return;
		}
		final Player owner = v.owner;
		final boolean gone = !owner.isOnline() || (AiCrew.busy(owner) != null) && !owner.isDead() || (Math.hypot(owner.getX() - (v.spot == null ? owner.getX() : v.spot[0]), owner.getY() - (v.spot == null ? owner.getY() : v.spot[1])) > 5000);
		switch (v.phase)
		{
			case AROUND ->
			{
				if (gone || ((now - v.at) > STAY_MS) || (v.pack.stream().filter(b -> !b.getPlayer().isDead()).count() < 2))
				{
					leave(v);
				}
			}
			case READY ->
			{
				if (gone)
				{
					leave(v);
				}
				else if ((now - v.at) > READY_MS)
				{
					start(v, now);
				}
			}
			case FIGHT ->
			{
				flags(v);
				final long we = v.crew.stream().filter(b -> !b.getPlayer().isDead()).count() + (owner.isDead() ? 0 : 1);
				final long they = v.pack.stream().filter(b -> !b.getPlayer().isDead()).count();
				if (gone || (we == 0) || (they == 0) || ((now - v.at) > FIGHT_MS))
				{
					over(v, !gone && (we > they));
				}
			}
			default ->
			{
				// A last spell in the air starts it all over again: made peace every second until they leave.
				v.crew.stream().filter(b -> b.getCombat().isFighting()).forEach(b -> b.getCombat().abandon("бой пачек окончен"));
				v.pack.stream().filter(b -> b.getCombat().isFighting()).forEach(b -> b.getCombat().abandon("бой пачек окончен"));
			}
		}
	}

	private static void start(Visit v, long now)
	{
		all(v).forEach(p ->
		{
			if (!p.isDead())
			{
				p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
				p.setCurrentCp(p.getMaxCp());
			}
		});
		v.at = now;
		v.phase = Phase.FIGHT;
		flags(v);
		AiCrew.note(v.owner, "До бою!");
	}

	private static List<Player> all(Visit v)
	{
		final List<Player> out = new ArrayList<>();
		v.crew.forEach(b -> out.add(b.getPlayer()));
		v.pack.forEach(b -> out.add(b.getPlayer()));
		out.add(v.owner);
		out.removeIf(java.util.Objects::isNull);
		return out;
	}

	/** Everybody is flagged for the whole fight: no karma, and nobody stops at a white name. */
	private static void flags(Visit v)
	{
		all(v).stream().filter(p -> !p.isDead()).forEach(Player::updatePvPStatus);
	}

	private static void over(Visit v, boolean won)
	{
		v.phase = Phase.OVER;
		final Player owner = v.owner;
		v.crew.forEach(b -> b.getCombat().abandon("бой пачек окончен"));
		v.pack.forEach(b -> b.getCombat().abandon("бой пачек окончен"));
		all(v).forEach(p ->
		{
			p.abortCast();
			p.setTarget(null);
			if (p.isDead())
			{
				p.doRevive(100);
			}
			p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
			p.stopPvPFlag();
		});
		AiCrewLife.rivals(owner, won);
		AiCrew.note(owner, won ? "Перемога! Суперники розбиті." : "Цього разу сильніші суперники.");
		if (won)
		{
			AiCrewLife.salute(owner);
		}
		for (AiBot b : v.crew)
		{
			b.getPersona().adjust(owner.getName(), won ? 2 : 1, 1, won ? "вместе побили чужую пачку" : "вместе проиграли чужой пачке, но не сбежали");
		}
		AiCrew.gather(owner);
		AiCrew.say(owner, null, won ? "вы победили пачку соперников в бою пачка на пачку. Ликуй и подколи их" : "вы проиграли бой пачке соперников. Злись и обещай реванш", won ? "Ото їм перепало!" : "Наступного разу ми їх...");
		ThreadPool.schedule(() -> tell(v, v.pack.get(0), won ? "вы проиграли бой бригаде " + owner.getName() + ". Огрызнись и пообещай вернуться" : "вы победили бригаду " + owner.getName() + ". Поиздевайся и уходите", won ? "Пощастило вам. Ще побачимось!" : "Вчіться, малеча."), 6000);
		ThreadPool.schedule(() -> leave(v), 15_000);
	}

	private static void leave(Visit v)
	{
		v.phase = Phase.OVER;
		for (int i = 0; i < v.pack.size(); i++)
		{
			final AiBot bot = v.pack.get(i);
			if (bot.getPlayer() == null)
			{
				continue;
			}
			if (bot.getPlayer().isDead())
			{
				bot.getPlayer().doRevive(100);
			}
			bot.stand();
			bot.jumpTo(v.homes.get(i), "соперники ушли к себе");
			bot.getHunt().replan("вернулся от чужой пачки");
			bot.getGoals().setMode(AiGoals.Mode.HUNT, null);
		}
		if (_visit == v)
		{
			_visit = null;
		}
	}

	/** AiBotManager.onCreatureDeath, first: a death in the fight of the packs is nobody's grudge, trip to town or lost bet. */
	static boolean onDeath(Creature dead)
	{
		final Visit v = _visit;
		return (v != null) && (v.phase == Phase.FIGHT) && (rival(v, dead) || ours(v, dead));
	}
}
