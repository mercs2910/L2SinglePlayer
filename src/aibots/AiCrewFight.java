/*
 * Local (captain's brigade, 24.12): the fight orders of the captain - pull, sleep, retreat - and the autobattle: the server plays his
 * character next to the crew while he is away from the keyboard.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager;
import org.l2jmobius.gameserver.taskmanagers.AutoUseTaskManager;

final class AiCrewFight
{
	/** The autobattle looks for monsters this far from the picker, and never farther than {@link #ROAM} from where it was turned on. */
	private static final int SEARCH = 1800;
	private static final int ROAM = 3500;
	private static final long RAISE_MS = 15_000L;
	/** More scrolls than this in this time: the place is too strong, the autobattle stops instead of raising him for ever. */
	private static final int RAISES = 2;
	private static final long RAISES_MS = 10 * 60_000L;
	/** The autobattle without a single target for so long: another place. */
	private static final long EMPTY_MS = 75_000L;
	/** Out of the pack's sight: farther from the captain the pack drops the target. */
	static final int FAR_TARGET = 2500;
	private static final int PULL_RANGE = 1800;
	/** A pulled monster this close to the captain is everybody's. */
	private static final int CAMP_RANGE = 350;
	private static final long PULL_MS = 45_000L;
	/** Everyone his own: new monsters this close to the captain; below this share of HP a mate is helped by all who are free. */
	private static final int OWN_RANGE = 1000;
	private static final double TROUBLE = 0.35;
	private static final long STUCK_MS = 25_000L;
	private static final long UNSEEN_MS = 6_000L;
	private static final long LEFT_MS = 120_000L;
	private static final long SLEEP_MS = 60_000L;
	private static final long RETREAT_MS = 20_000L;
	private static final Integer ATTACK_ACTION = 2;
	/** Object ids of the captains under the autobattle (the core's autoplay asks from its own thread). */
	private static final Set<Integer> DRIVEN = ConcurrentHashMap.newKeySet();
	/** The monsters under control by his order. */
	private static final Set<Integer> MARKED = ConcurrentHashMap.newKeySet();

	private AiCrewFight()
	{
	}

	// ---------------------------------------------------------------- the pack's target

	/** AiCompanion.packTarget: nobody takes a new monster now (the captain is in a town, a pull, a camp, the captain sits, the trip is on, the boss is prepared). */
	static boolean holds(Player owner)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		return owner.isInsideZone(ZoneId.PEACE) || (team.puller != null) || (team.campUntil > 0) || owner.isSitting() || AiCrewTrip.leading(team) || AiCrewRivals.fight(owner) || (team.auto && AiCrew.tired(owner, owner.getName()));
	}

	/** The wide search of the picker under the autobattle, {@code null} - not on. */
	static Monster prey(AiBot bot, Player owner)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		if (!team.auto || (team.anchor == null))
		{
			return null;
		}
		if (Math.hypot(owner.getX() - team.anchor[0], owner.getY() - team.anchor[1]) > (ROAM + SEARCH))
		{
			team.anchor = new int[] // He is somewhere else by now (a boss, a teleport): the hunt is around him.
			{
				owner.getX(),
				owner.getY(),
				owner.getZ()
			};
		}
		final int level = AiCrewTactics.level(owner);
		final Monster good = free(bot, owner, team, SEARCH, (level - AiCompanionLevels.WEAK) + 1, level + AiCompanionLevels.ABOVE);
		return good != null ? good : free(bot, owner, team, SEARCH, owner.getLevel() - 12, level + AiCompanionLevels.ABOVE);
	}

	/** A free monster near the captain, not one the pack could not get. */
	static Monster around(AiBot bot, Player owner, int range, int min)
	{
		return free(bot, owner, AiCrew.team(owner), range, min, AiCrewTactics.level(owner) + AiCompanionLevels.ABOVE);
	}

	/** A free monster nobody has touched yet, for the crowd (AiCrewPack). */
	static Monster fresh(AiBot bot, Player owner, AiCrew.Team team, int range)
	{
		return free(bot, owner, team, range, owner.getLevel() - 12, AiCrewTactics.level(owner) + AiCompanionLevels.ABOVE, m -> AiBot.victimOf(m) == null);
	}

	private static Monster free(AiBot bot, Player owner, AiCrew.Team team, int range, int min, int max)
	{
		return free(bot, owner, team, range, min, max, m -> true);
	}

	private static Monster free(AiBot bot, Player owner, AiCrew.Team team, int range, int min, int max, java.util.function.Predicate<Monster> also)
	{
		return free(bot.getPlayer(), owner, team, range, min, max, also);
	}

	private static Monster free(Player me, Player owner, AiCrew.Team team, int range, int min, int max, java.util.function.Predicate<Monster> also)
	{
		// An explicit preference comes before the distance shortlist and the stock plan.
		final Comparator<Monster> priority = team.orders.priority();
		final Comparator<Monster> byDistance = Comparator.comparingDouble(m -> m.calculateDistance3D(me));
		final var nearest = World.getVisibleObjectsInRange(me, Monster.class, range, m -> !m.isAlikeDead() && !m.isRaid() && !m.isRaidMinion() && m.isTargetable() && (m.getLevel() >= min) && (m.getLevel() <= max) && (Math.abs(m.getZ() - me.getZ()) < 400) && !m.isInsideZone(ZoneId.PEACE) && m.isAutoAttackable(me) && (m.calculateDistance3D(owner) <= range) && ((team.anchor == null) || (!team.auto && (team.puller == null)) || (Math.hypot(m.getX() - team.anchor[0], m.getY() - team.anchor[1]) <= ROAM)) && AiBot.freeFor(m, me) && !ignored(team, m) && !slept(m) && also.test(m)) //
			.stream().sorted(priority == null ? byDistance : priority.thenComparing(byDistance)).toList();
		// Apply the six-monster stock limit after visibility. Six neighbours behind a wall must not hide the seventh.
		int preferred = 0;
		while (priority != null && preferred < nearest.size() && priority.compare(nearest.get(0), nearest.get(preferred)) == 0)
		{
			preferred++;
		}
		final var reachable = AiBattlePath.preferred(me, nearest, 6, preferred).stream().map(AiBattlePath.Option::mob);
		final var planned = AiStoreHunt.prefer(owner, reachable);
		return (priority == null ? planned : planned.sorted(priority)).findFirst().orElse(null);
	}

	/**
	 * The pack beats the monster and its HP does not go down for {@value #STUCK_MS} ms: out of reach, left alone for a while. One the picker does
	 * not see (a wall) - much sooner: the core's autoplay drops such a target at once, he would take it again and again.
	 */
	static boolean stuck(Player owner, Player picker, Creature m)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		final long now = System.currentTimeMillis();
		if ((team.hit != m) || (m.getCurrentHp() < team.hitHp))
		{
			team.hit = m;
			team.hitHp = m.getCurrentHp();
			team.hitAt = now;
			return false;
		}
		if ((now - team.hitAt) < (GeoEngine.getInstance().canSeeTarget(picker, m) ? STUCK_MS : UNSEEN_MS))
		{
			return false;
		}
		team.outOfReach.put(m.getObjectId(), now + LEFT_MS);
		team.hit = null;
		return true;
	}

	// ---------------------------------------------------------------- everyone his own (owner request 25.12)

	/** The own monster of a fighter of the crew, {@code null} - not in this order, or none left: he helps the others the usual way. */
	static Monster own(AiBot bot, Player owner)
	{
		if ((owner == null) || (bot.getGoals().getMode() != AiGoals.Mode.ASSIST))
		{
			return null;
		}
		final Player me = bot.getPlayer();
		final Monster marked = AiCrew.team(owner).orders.target(bot, me, System.currentTimeMillis());
		return (marked != null) || AiGroup.isSupport(me) ? marked : own(me, owner);
	}

	private static Monster own(Player me, Player owner)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		if (!team.spread || (AiCompanion.picker(owner.getName()) == null) || (team.retreatUntil > 0) || me.isDead() || (AiCrewTrip.engaged(team) != null) || holds(owner))
		{
			return null;
		}
		final Monster now = me.getTarget() instanceof Monster m ? m : null;
		final Monster pick = pick(me, owner, team, now);
		if ((pick == null) || (pick != now))
		{
			return pick;
		}
		final long time = System.currentTimeMillis();
		final AiCrew.Held held = team.held.get(me.getObjectId());
		if ((held == null) || (held.monster() != pick) || (pick.getCurrentHp() < held.hp()))
		{
			team.held.put(me.getObjectId(), new AiCrew.Held(pick, pick.getCurrentHp(), time));
			return pick;
		}
		if ((time - held.since()) < (GeoEngine.getInstance().canSeeTarget(me, pick) ? STUCK_MS : UNSEEN_MS))
		{
			return pick;
		}
		team.outOfReach.put(pick.getObjectId(), time + LEFT_MS);
		me.setTarget(null);
		return null;
	}

	/** The one on him, the one on a mate in trouble, the one he fights, one nobody of us fights back, a new one near the captain. */
	private static Monster pick(Player me, Player owner, AiCrew.Team team, Monster now)
	{
		final List<Player> mates = new ArrayList<>();
		near(owner, me, mates);
		final Set<Creature> taken = new java.util.HashSet<>();
		for (Player p : mates)
		{
			// Two at one new monster: the one it fights keeps it, else the one with the lower id.
			if ((p.getTarget() instanceof Monster m) && ((m != now) || AiBot.onMe(m, p) || (p.getObjectId() < me.getObjectId())))
			{
				taken.add(m);
			}
		}
		final List<Monster> all = World.getVisibleObjectsInRange(me, Monster.class, FAR_TARGET, m -> !m.isAlikeDead() && !m.isRaid() && !m.isRaidMinion() && m.isTargetable() && m.isAutoAttackable(me) && !m.isInsideZone(ZoneId.PEACE) && !slept(m) && !ignored(team, m) && (m.calculateDistance3D(owner) <= FAR_TARGET));
		final Comparator<Monster> nearest = Comparator.comparingDouble(m -> m.calculateDistance3D(me));
		final Monster onMe = AiBattlePath.first(me, all.stream().filter(m -> AiBot.onMe(m, me)).sorted(Comparator.<Monster, Boolean> comparing(m -> m != now).thenComparing(nearest)).toList());
		if (onMe != null)
		{
			return onMe;
		}
		final Monster trouble = AiBattlePath.nearest(me, all.stream().filter(m -> (AiBot.victimOf(m) instanceof Player v) && ours(v, owner) && ((v.getCurrentHp() < (v.getMaxHp() * TROUBLE)) || (AiGroup.isSupport(v) && !taken.contains(m)))).toList());
		if (trouble != null)
		{
			return trouble;
		}
		final int leash = team.auto ? SEARCH : OWN_RANGE;
		if ((now != null) && all.contains(now) && !AiBattlePath.unavailable(me, now) && !taken.contains(now) && ((now.getCurrentHp() < now.getMaxHp()) || (now.calculateDistance3D(owner) <= (leash + 300))) && AiBot.freeFor(now, me))
		{
			return now;
		}
		final Monster loose = AiBattlePath.nearest(me, all.stream().filter(m -> ours(AiBot.victimOf(m), owner) && !taken.contains(m)).toList());
		if (loose != null)
		{
			return loose;
		}
		return AiCrew.tired(me, owner.getName()) || me.isSitting() ? null : free(me, owner, team, leash, owner.getLevel() - 12, AiCrewTactics.level(owner) + AiCompanionLevels.ABOVE, m -> !taken.contains(m) && (AiBot.victimOf(m) == null));
	}

	/** Who else of us takes monsters: the captain and the fighters of the crew (the healers and buffers only help). */
	private static void near(Player owner, Player me, List<Player> out)
	{
		if ((owner != me) && !owner.isDead())
		{
			out.add(owner);
		}
		AiCrew.near(owner, FAR_TARGET).stream().map(AiBot::getPlayer).filter(p -> (p != me) && !AiGroup.isSupport(p)).forEach(out::add);
	}

	static boolean ignored(AiCrew.Team team, Creature m)
	{
		if ((m instanceof Monster monster) && team.orders.skip(monster))
		{
			return true;
		}
		final Long until = team.outOfReach.get(m.getObjectId());
		if ((until != null) && (until < System.currentTimeMillis()))
		{
			team.outOfReach.remove(m.getObjectId());
			return false;
		}
		return until != null;
	}

	// ---------------------------------------------------------------- pull

	static void pull(Player owner, String who)
	{
		AiCrew.gather(owner);
		final List<AiBot> all = AiCrew.near(owner, FAR_TARGET);
		final AiBot bot = all.stream().filter(b -> b.getName().equalsIgnoreCase(who)).findFirst().orElse(all.stream().filter(b -> b.getName().equals(AiCompanion.NAME)).findFirst().orElse(all.stream().filter(AiCrew::fighter).findFirst().orElse(null)));
		if (bot == null)
		{
			AiCrew.note(owner, "Нікому тягнути: бригади немає поруч.");
			return;
		}
		if (owner.isInsideZone(ZoneId.PEACE))
		{
			AiCrew.say(owner, bot.getName(), "капитан велел тянуть мобов, но вы в мирной зоне, тут некого", "Тут нема кого тягнути.");
			return;
		}
		AiCompanion.setPack(owner.getName(), "");
		final AiCrew.Team team = AiCrew.team(owner);
		team.prey = null;
		team.dragging = false;
		team.puller = bot.getName();
		team.preySince = 0;
		team.anchor = new int[]
		{
			owner.getX(),
			owner.getY(),
			owner.getZ()
		};
		AiCrew.say(owner, bot.getName(), "капитан велел тебе тянуть мобов к группе, остальные ждут на месте. Скажи, что пошёл за первым", "Пішла за першим, чекайте тут.");
	}

	static void stopPull(String owner)
	{
		final AiCrew.Team team = AiCrew.teamOf(owner);
		if (team != null)
		{
			team.puller = null;
			team.prey = null;
			team.dragging = false;
		}
	}

	/** AiGoals.leaderTick under a pull. @return {@code true} = this tick is taken */
	static boolean pullTick(AiBot bot, Player me, Player owner, AiCrew.Team team)
	{
		final String puller = team.puller;
		if (puller == null)
		{
			return false;
		}
		final AiBot runner = AiBotManager.getInstance().getBot(puller);
		if ((runner == null) || (runner.getPlayer() == null) || runner.getPlayer().isDead())
		{
			stopPull(owner.getName());
			return false;
		}
		final Creature prey = team.prey;
		final long now = System.currentTimeMillis();
		final boolean gone = (prey == null) || prey.isAlikeDead() || ignored(team, prey) || ((now - team.preySince) > PULL_MS);
		final boolean here = !gone && (prey.calculateDistance3D(owner) <= CAMP_RANGE);
		if (runner != bot)
		{
			if (here)
			{
				return beat(bot, prey);
			}
			if (gone || bot.isUnderAttack())
			{
				return false; // The rest between the pulls; whoever is hit fights back the usual way.
			}
			bot.setHunting(false);
			if (me.calculateDistance3D(owner) > 300)
			{
				bot.go(owner.getX(), owner.getY(), owner.getZ(), 200, "ждёт моба рядом с " + owner.getName());
			}
			return true;
		}
		if (here || (team.dragging && (me.calculateDistance3D(owner) < 150) && !gone))
		{
			team.dragging = false;
			return beat(bot, prey);
		}
		if (gone)
		{
			team.prey = null;
			team.dragging = false;
			if (me.isSitting() || bot.isUnderAttack() || owner.isSitting() || AiCrew.near(owner, FAR_TARGET).stream().anyMatch(b -> b.getGoals().isAssistResting() || AiCrew.tired(b.getPlayer(), owner.getName())))
			{
				return false;
			}
			final int level = owner.getLevel();
			final Monster good = free(bot, owner, team, PULL_RANGE, (level - AiCompanionLevels.WEAK) + 1, level + AiCompanionLevels.ABOVE);
			final Monster next = good != null ? good : free(bot, owner, team, PULL_RANGE, level - 12, level + AiCompanionLevels.ABOVE);
			if (next == null)
			{
				if ((now - team.preySince) > PULL_MS)
				{
					team.preySince = now; // Said once in a while, not on every tick.
					AiCrew.note(owner, "Тягнути поки нікого: поруч немає вільних мобів.");
				}
				return false;
			}
			team.preySince = now;
			team.prey = next;
			return beat(bot, next);
		}
		if (team.dragging || AiBot.onMe(prey, me))
		{
			team.dragging = AiBot.onMe(prey, me) || (me.calculateDistance3D(prey) < 200);
			bot.setHunting(false);
			bot.clearTarget();
			bot.go(owner.getX(), owner.getY(), owner.getZ(), 60, "тянет моба к " + owner.getName());
			return true;
		}
		return beat(bot, prey);
	}

	static boolean beat(AiBot bot, Creature target)
	{
		if (bot.getPlayer().isSitting())
		{
			bot.stand();
		}
		bot.setHunting(true);
		bot.attack(target);
		return true;
	}

	// ---------------------------------------------------------------- sleep

	/** The monster is put to sleep by the captain's order: nobody hits it. */
	static boolean slept(Creature m)
	{
		return (m != null) && MARKED.contains(m.getObjectId());
	}

	static void sleep(Player owner, String who)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		final Creature main = team.hit;
		Creature target = (owner.getTarget() instanceof Monster m) && !m.isAlikeDead() && !m.isRaid() ? m : null;
		if (target == null)
		{
			target = World.getVisibleObjectsInRange(owner, Monster.class, 900, m -> !m.isAlikeDead() && !m.isRaid() && (m != main) && ours(AiBot.victimOf(m), owner)).stream().findFirst().orElse(null);
		}
		if (target == null)
		{
			AiCrew.note(owner, "Познач моба, якого приспати.");
			return;
		}
		final List<AiBot> able = AiCrew.near(owner, 1500).stream().filter(b -> control(b.getPlayer()) != null).toList();
		final AiBot bot = able.stream().filter(b -> b.getName().equalsIgnoreCase(who)).findFirst().orElse(able.isEmpty() ? null : able.get(0));
		if (bot == null)
		{
			AiCrew.say(owner, who, "капитан просит усыпить моба, но никто в бригаде ещё не знает такого умения: рано, нужен уровень повыше. Признайся с юмором", "Ще не вмію такого, підрости треба.");
			return;
		}
		unmark(team);
		MARKED.add(target.getObjectId());
		team.slept = target;
		team.sleeper = bot.getName();
		team.sleptUntil = System.currentTimeMillis() + SLEEP_MS;
		AiCrew.say(owner, bot.getName(), "капитан велел тебе обездвижить моба " + target.getName() + ", ты берёшь его на себя, остальные его не трогают", "Цей мій, не чіпайте.");
	}

	private static void unmark(AiCrew.Team team)
	{
		if (team.slept != null)
		{
			MARKED.remove(team.slept.getObjectId());
			team.slept = null;
		}
	}

	static boolean ours(Creature c, Player owner)
	{
		return (c == owner) || ((c instanceof Player p) && owner.isInParty() && owner.getParty().containsPlayer(p));
	}

	/** A sleep first, else a root. */
	private static Skill control(Player p)
	{
		return p.getAllSkills().stream().filter(s -> AiBattleSkills.control(s) && !AiTacticsOdds.harms(s)).min(Comparator.comparing(s -> !AiTacticsOdds.sleepKind(s))).orElse(null);
	}

	private static void sleepTick(Player owner, AiCrew.Team team, long now)
	{
		final Creature m = team.slept;
		if (m == null)
		{
			return;
		}
		final AiBot bot = AiBotManager.getInstance().getBot(team.sleeper);
		if ((now > team.sleptUntil) || m.isAlikeDead() || (bot == null) || (bot.getPlayer() == null) || bot.getPlayer().isDead() || (m.calculateDistance3D(owner) > FAR_TARGET))
		{
			unmark(team);
			return;
		}
		if (((team.sleptUntil - now) < (SLEEP_MS - 10_000)) && World.getVisibleObjectsInRange(owner, Monster.class, 900, o -> (o != m) && !o.isAlikeDead() && ours(AiBot.victimOf(o), owner)).isEmpty())
		{
			unmark(team); // The others are down: this one is next.
			return;
		}
		if (m.isSleeping() || m.isRooted() || m.isStunned() || m.isParalyzed())
		{
			return;
		}
		if (m instanceof Monster monster)
		{
			bot.stand();
			if (!AiBattle.manual(bot.getPlayer(), monster, now))
			{
				// Another controller may have a better skill or more mana. The same monster has one shared budget.
				for (AiBot other : AiCrew.near(owner, 1500))
				{
					if (other != bot && AiBattle.manual(other.getPlayer(), monster, now)) break;
				}
			}
		}
	}

	// ---------------------------------------------------------------- retreat

	static void retreat(Player owner)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		if (team.auto)
		{
			auto(owner, false, null);
		}
		team.orders.cancel();
		unmark(team);
		AiCrewTrip.cancel(owner, null);
		AiCompanion.setPack(owner.getName(), "");
		team.retreatUntil = System.currentTimeMillis() + RETREAT_MS;
		for (AiBot bot : AiCrew.crew(owner))
		{
			if (bot.getPlayer().isDead())
			{
				continue;
			}
			AiCompanion.onCommand(bot);
			bot.getCombat().abandon("капитан велел отступать");
			bot.getGoals().setPlan(List.of());
			bot.getGoals().setMode(AiGoals.Mode.FOLLOW, owner.getName());
		}
		AiCrew.say(owner, null, "капитан крикнул отступать, все бросают бой и бегут за ним", "Валимо!");
	}

	// ---------------------------------------------------------------- the autobattle

	static boolean driven(Player player)
	{
		return DRIVEN.contains(player.getObjectId());
	}

	static void disconnected(Player owner)
	{
		AiCrew.Team team = AiCrew.teamOf(owner.getName());
		if (team != null && (team.seen == null || team.seen == owner))
		{
			unmark(team);
			team.orders.begin(null);
			team.auto = false;
		}
		if (team == null || team.seen == null || team.seen == owner) DRIVEN.remove(owner.getObjectId());
	}

	static void auto(Player owner, boolean on, String chief)
	{
		AiCrewBuff.auto(owner);
		final AiCrew.Team team = AiCrew.team(owner);
		if (!on)
		{
			team.auto = false;
			release(owner);
			AiCrew.note(owner, "Автобій вимкнено, керуєш сам.");
			AiCrew.say(owner, null, "капитан вернулся за управление своим персонажем, автобой выключен. Встреть его", "О, капітан з нами!");
			return;
		}
		if (owner.isDead())
		{
			AiCrew.note(owner, "Спершу треба ожити, тоді автобій.");
			return;
		}
		final boolean spread = team.spread && (chief == null);
		AiCrew.pack(owner, chief);
		team.spread = spread;
		team.anchor = null; // The tick puts it, outside of a town.
		team.idleSince = 0;
		team.deadSince = 0;
		team.auto = true;
		drive(owner);
		final String leads = AiCompanion.picker(owner.getName());
		AiCrew.note(owner, "Автобій увімкнено. Веде " + AiCompanion.title(leads) + ", твоїм персонажем керує сервер.");
		if (AiCrewTrip.held(owner))
		{
			AiCrewTrip.release(owner); // The tank says the rest when he starts.
			return;
		}
		AiCrew.say(owner, leads, "капитан отошёл от клавиатуры, его персонаж дерётся сам, а ты ведёшь пачку и выбираешь цели. Прими командование", "Командую я. Бийте мою ціль!");
		if (owner.isInsideZone(ZoneId.PEACE))
		{
			AiCrew.note(owner, "Тут мирна зона, бити нікого. Обери, куди йдемо, бо за хвилину бригада вирішить сама.");
			AiCrewTrip.places(owner);
		}
	}

	private static void drive(Player owner)
	{
		DRIVEN.add(owner.getObjectId());
		AiBattle.join(owner, null);
		final var play = owner.getAutoPlaySettings();
		play.setNextTargetMode(1);
		play.setPickup(true);
		play.setShortRange(true);
		play.setRespectfulHunting(true);
		final var actions = owner.getAutoUseSettings().getAutoActions();
		if (AiGroup.isMystic(owner))
		{
			actions.remove(ATTACK_ACTION);
		}
		else if (!actions.contains(ATTACK_ACTION))
		{
			actions.add(ATTACK_ACTION);
		}
		AiReflex.refreshAutoSkills(owner);
		AiReflex.refreshAutoBuffs(owner);
		AiBot.refreshSupplies(owner);
		AutoPlayTaskManager.getInstance().startAutoPlay(owner);
		AutoUseTaskManager.getInstance().startAutoUseTask(owner);
	}

	private static void release(Player owner)
	{
		DRIVEN.remove(owner.getObjectId());
		AiBattle.leave(owner);
		AutoPlayTaskManager.getInstance().stopAutoPlay(owner);
		AutoUseTaskManager.getInstance().stopAutoUseTask(owner);
		final var use = owner.getAutoUseSettings();
		use.getAutoSkills().clear();
		use.getAutoBuffs().clear();
		use.getAutoActions().clear();
		use.getAutoSupplyItems().clear();
		use.setAutoPotionItem(0);
		if (!owner.isDead())
		{
			owner.setTarget(null);
			owner.getAI().setIntentionActive();
			if (owner.isSitting())
			{
				owner.standUp();
			}
		}
	}

	/** Core hook H17 for a captain under the autobattle: his next target. */
	static Creature target(Player owner)
	{
		final Player foe = AiCrewRivals.foeOf(owner);
		if (foe != null)
		{
			return foe;
		}
		if (AiCrewRaid.stepping(owner))
		{
			return null;
		}
		final Monster raid = AiCrewRaid.focus(owner);
		if (raid != null)
		{
			return raid;
		}
		final AiCrew.Team team = AiCrew.team(owner);
		final Creature boss = AiCrewTrip.engaged(team);
		if ((boss != null) && !boss.isRaid())
		{
			return boss;
		}
		final Monster shared = AiBattle.focus(owner);
		if (shared != null)
		{
			return shared;
		}
		final Monster onMe = AiBattlePath.nearest(owner, World.getVisibleObjectsInRange(owner, Monster.class, 900, m -> AiBot.onMe(m, owner) && !slept(m) && m.isAutoAttackable(owner)));
		if (onMe != null)
		{
			return onMe;
		}
		if (AiCrew.tired(owner, owner.getName()) || (team.campUntil > 0) || (team.retreatUntil > 0) || AiCrewPack.gathering(team))
		{
			return null;
		}
		final Creature prey = team.prey;
		if (team.puller != null)
		{
			return (prey != null) && !prey.isAlikeDead() && (prey.calculateDistance3D(owner) <= CAMP_RANGE) ? prey : null;
		}
		final Monster mine = own(owner, owner);
		if (mine != null)
		{
			return mine;
		}
		final Monster onUs = AiBattlePath.nearest(owner, World.getVisibleObjectsInRange(owner, Monster.class, 900, m -> ours(AiBot.victimOf(m), owner) && !slept(m) && m.isAutoAttackable(owner)));
		if (onUs != null)
		{
			return onUs;
		}
		final AiBot chief = AiBotManager.getInstance().getBot(AiCompanion.picker(owner.getName()));
		return (chief != null) && (chief.getPlayer() != null) && (chief.getPlayer().getTarget() instanceof Monster m) && !m.isAlikeDead() && !slept(m) && !ignored(team, m) && m.isAutoAttackable(owner) && (m.calculateDistance3D(owner) <= FAR_TARGET) ? m : null;
	}

	// ---------------------------------------------------------------- the tick (1 s)

	static void tick(Player owner, AiCrew.Team team, long now)
	{
		sleepTick(owner, team, now);
		if ((team.retreatUntil > 0) && (now > team.retreatUntil))
		{
			AiCrew.gather(owner);
		}
		if (!team.auto)
		{
			if (driven(owner))
			{
				release(owner);
			}
			return;
		}
		if (owner.isDead())
		{
			if (team.deadSince == 0)
			{
				team.deadSince = now;
			}
			else if (((now - team.deadSince) > RAISE_MS) && !AiCrewRivals.fight(owner) && AiCrew.near(owner, FAR_TARGET).stream().anyMatch(b -> !b.getPlayer().isDead()))
			{
				if ((now - team.raisedFrom) > RAISES_MS)
				{
					team.raisedFrom = now;
					team.raised = 0;
				}
				if (++team.raised > RAISES)
				{
					team.raised = 0;
					auto(owner, false, null);
					AiCrew.note(owner, "Третя смерть за десять хвилин: тут для нас зарано. Вставай у місті, вдягнімось краще або візьмімо слабших монстрів.");
					return;
				}
				owner.doRevive(20); // As by the plain scroll: the captain is away, nobody else presses the button.
				owner.setCurrentHpMp(owner.getMaxHp() * 0.7, owner.getMaxMp() * 0.5);
				AiCrew.note(owner, "Бригада підняла тебе сувоєм, автобій триває.");
				AiCrew.say(owner, null, "персонаж капитана погиб, пока его самого не было у клавиатуры, и ты поднял его свитком воскрешения. Поворчи или подколи", "Вставай, капітане, ще не час лежати!");
			}
			else if ((now - team.deadSince) > 120_000)
			{
				auto(owner, false, null); // Nobody could raise him: he decides where to stand up.
			}
			return;
		}
		if (team.deadSince > 0)
		{
			team.deadSince = 0;
			drive(owner);
		}
		if (!owner.isAutoPlaying())
		{
			drive(owner);
		}
		if ((team.anchor == null) && !owner.isInsideZone(ZoneId.PEACE))
		{
			team.anchor = new int[]
			{
				owner.getX(),
				owner.getY(),
				owner.getZ()
			};
		}
		if (owner.isTeleporting() || (team.campUntil > 0))
		{
			return;
		}
		if (AiCrewRaid.step(owner))
		{
			return; // Under the autobattle he keeps the distance as the others do.
		}
		final Creature want = target(owner);
		owner.getAutoPlaySettings().setNextTargetMode(want instanceof Player ? 2 : (want != null) && want.isRaid() ? 0 : 1);
		if (owner.isSitting())
		{
			if ((want != null) && AiBot.onMe(want, owner))
			{
				owner.standUp();
			}
			else if (AiHunt.partyRested(owner))
			{
				owner.standUp();
			}
			return;
		}
		if (want != null)
		{
			team.idleSince = 0;
			if ((owner.getTarget() != want) && ((want instanceof Player) || !(owner.getTarget() instanceof Monster m) || m.isAlikeDead() || !ours(AiBot.victimOf(m), owner)))
			{
				owner.setTarget(want);
				if (!AiGroup.isMystic(owner))
				{
					owner.getAI().setIntentionAttack(want);
				}
			}
			return;
		}
		if (owner.isInCombat() || owner.isCastingNow())
		{
			return;
		}
		if (AiCrew.tired(owner, owner.getName()) && !owner.isMoving() && !owner.isInsideZone(ZoneId.PEACE))
		{
			owner.setTarget(null);
			owner.sitDown();
			return;
		}
		if ((owner.getTarget() != null) && !(owner.getTarget() instanceof Monster))
		{
			owner.setTarget(null);
		}
		walk(owner, team, now);
	}

	/** Nobody to beat: after the guide of a trip, else back to the place of the autobattle. */
	private static void walk(Player owner, AiCrew.Team team, long now)
	{
		final Player guide = AiCrewTrip.guide(team);
		if (guide != null)
		{
			if ((owner.calculateDistance3D(guide) > 250) && ((owner.getAI().getIntention() != Intention.FOLLOW) || !owner.isMoving()))
			{
				owner.getAI().setIntentionFollow(guide);
			}
			return;
		}
		if (AiCrewTrip.leading(team))
		{
			return; // At the boss: everybody gets ready.
		}
		if (team.idleSince == 0)
		{
			team.idleSince = now;
			return;
		}
		if (((now - team.idleSince) > EMPTY_MS) && (team.trip == null))
		{
			team.idleSince = now;
			AiCrewTrip.elsewhere(owner);
			return;
		}
		final int[] a = team.anchor;
		if ((a != null) && ((now - team.idleSince) > 12_000) && !owner.isMoving() && (Math.hypot(owner.getX() - a[0], owner.getY() - a[1]) > 700))
		{
			owner.getAI().setIntentionMoveTo(new Location(a[0], a[1], a[2]));
		}
	}
}
