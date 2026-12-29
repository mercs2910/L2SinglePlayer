/*
 * Local 28.12 (the captain, Retreat Spider Cletu: "they did not hit in assist; at a boss with servants they must beat the servants first").
 */
package org.l2jmobius.gameserver.aibots;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.handler.IItemHandler;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.network.serverpackets.StopRotation;
import org.l2jmobius.gameserver.util.LocationUtil;

/** A raid boss against a captain's crew: one target for everybody, the healers and the summoner stay behind. */
final class AiCrewRaid
{
	private static final int RANGE = 2000;
	/** Nobody shoots before the tank has them, but not longer than this. */
	private static final long TANK_FIRST_MS = 10_000;
	private static final int BEHIND = 600;
	private static final int ULTIMATE_DEFENSE = 110;
	private static final int GREATER_HEAL = 1217;

	/** The line before the fight: how far from the boss the archers stand at least, and between two of a row. */
	private static final int LINE = 900;
	private static final int GAP = 110;
	private static final int GREATER_POTION_EFFECT = 2037;

	/** Everybody but the melee keeps so far from the boss (his Flamestrike burns 200 around its target) and from a servant. */
	private static final int FAR_BOSS = 450;
	private static final int FAR_SERVANT = 300;
	private static final int STEP = 350;
	/** By the character: till when he walks away, and when he may again. */
	private static final java.util.Map<Integer, long[]> STEPS = new java.util.concurrent.ConcurrentHashMap<>();

	/** The boss and the servants of our fight: till when they are ours ({@link AiBattle#normal}). */
	private static final java.util.Map<Integer, Long> MINE = new java.util.concurrent.ConcurrentHashMap<>();
	/** Who rests in the line: nobody else gets him up. */
	private static final java.util.Set<Integer> SEATED = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private static final int DRAW_MS = 10_000;

	private AiCrewRaid()
	{
	}

	private static Player captain(Player me)
	{
		final AiBot bot = AiBotManager.getInstance().getBot(me.getName());
		return bot != null ? AiCrew.captain(bot) : AiCompanion.companionsOf(me.getName()).isEmpty() ? null : me;
	}

	static List<Monster> raid(Player owner)
	{
		return World.getVisibleObjectsInRange(owner, Monster.class, RANGE, m -> (m.isRaid() || m.isRaidMinion()) && !m.isAlikeDead() && m.isTargetable());
	}

	static boolean kind(Monster m)
	{
		return m.isRaid() || m.isRaidMinion();
	}

	/** A captain's crew fights it now: the rules of the hunt ({@link AiBattle}) count for it too. */
	static boolean mine(Monster m)
	{
		return MINE.getOrDefault(m.getObjectId(), 0L) > System.currentTimeMillis();
	}

	/** A raid boss stands near: no guests here. */
	static boolean near(Player owner)
	{
		return !raid(owner).isEmpty();
	}

	/** The monsters of the boss are at us, or we have come for him. */
	static boolean fight(Player me)
	{
		final Player owner = captain(me);
		return (owner != null) && fight(owner, raid(owner));
	}

	private static boolean fight(Player owner, List<Monster> raid)
	{
		final boolean on = !raid.isEmpty() && (AiCrew.team(owner).retreatUntil == 0) && ((AiCrewTrip.engaged(AiCrew.team(owner)) != null) || raid.stream().anyMatch(m -> AiCrewFight.ours(AiBot.victimOf(m), owner)));
		if (on)
		{
			final AiCrew.Team team = AiCrew.team(owner);
			final long now = System.currentTimeMillis();
			final boolean begins = (now - team.raidSeen) > 15_000;
			team.raidSeen = now;
			MINE.values().removeIf(until -> until < now);
			raid.forEach(m -> MINE.put(m.getObjectId(), now + 3000));
			if (begins)
			{
				team.raidAt = now;
				roll(owner);
				AiCrew.near(owner, RANGE).stream().map(AiBot::getPlayer).filter(AiCrewRaid::controls).forEach(AiReflex::refreshAutoSkills);
			}
		}
		return on;
	}

	/** The one all of us hit now: the servants by the order of {@link AiRaidGuards} (who heals the boss goes first), then the boss. {@code null} - no raid fight, or the tank goes first. */
	static Monster focus(Player me)
	{
		final Player owner = captain(me);
		if (owner == null)
		{
			return null;
		}
		final List<Monster> raid = raid(owner);
		if (!fight(owner, raid))
		{
			return null;
		}
		final AiCrew.Team team = AiCrew.team(owner);
		final List<Monster> mine = raid.stream().filter(m -> m.isAutoAttackable(me) && !AiRaidGuards.curses(me, m) && !AiCrewFight.ignored(team, m)).toList();
		final boolean tank = AiGroup.isTank(me);
		if (tank)
		{
			// The boss is his from the first second to the last; the servants he only provokes (peel).
			final Monster boss = mine.stream().filter(m -> !m.isRaidMinion()).findFirst().orElse(null);
			if (boss != null)
			{
				return boss;
			}
		}
		else if (tankFirst(owner, raid))
		{
			return null;
		}
		synchronized (team)
		{
			final Monster now = team.raidFocus;
			if ((now != null) && now.isRaidMinion() && mine.contains(now))
			{
				return now; // To the end: a servant half dead bites as hard as a whole one.
			}
			// The captain hits by his own hand: his servant is the one.
			final Monster led = !team.auto && (owner.getTarget() instanceof Monster t) && t.isRaidMinion() && mine.contains(t) && owner.isInCombat() ? t : null;
			final Monster guard = led != null ? led : AiRaidGuards.pick(me, mine.stream().filter(m -> m.isRaidMinion()).collect(Collectors.toList()));
			final Monster next = guard != null ? guard : mine.stream().filter(m -> !m.isRaidMinion()).findFirst().orElse(null);
			if ((next != null) && (next != now))
			{
				AiDebugLog.log("-", "CREW", owner.getName() + " raid focus: " + next.getName() + "#" + next.getObjectId() + ", servants left " + mine.stream().filter(m -> m.isRaidMinion()).count());
			}
			team.raidFocus = next;
			return next;
		}
	}

	/** The log at the start of the fight: what everybody has on, his shots and potions. */
	private static void roll(Player owner)
	{
		if (!AiDebugLog.on())
		{
			return;
		}
		final List<Creature> all = new java.util.ArrayList<>(List.of(owner));
		AiCrew.near(owner, RANGE).forEach(b -> all.add(b.getPlayer()));
		for (Creature c : List.copyOf(all))
		{
			if (c.asPlayer().getSummon() != null)
			{
				all.add(c.asPlayer().getSummon());
			}
		}
		for (Creature c : all)
		{
			AiDebugLog.log("-", "CREW", "raid roll " + c.getName() + (c instanceof Player p ? ": shots " + p.getAutoSoulShot() + ", potions " + p.getInventory().getInventoryItemCount(AiBrain.GHP, -1) : " of " + c.asPlayer().getName()) + ", on: " + c.getEffectList().getEffects().stream().filter(i -> !i.getSkill().isPassive()).map(i -> i.getSkill().getName() + " " + i.getSkill().getLevel() + " (" + i.getTime() + " s)").collect(Collectors.joining(", ")));
		}
	}

	private static Monster loose(Player tank, Player owner, List<Monster> raid)
	{
		return raid.stream().filter(m -> (AiBot.victimOf(m) != tank) && AiCrewFight.ours(AiBot.victimOf(m), owner)).min(Comparator.comparing((Monster m) -> !(AiBot.victimOf(m) instanceof Player p && AiGroup.isSupport(p))).thenComparingDouble(m -> m.calculateDistance3D(tank))).orElse(null);
	}

	/** AiCombat.peel: the tank provokes the one that is at anybody else, the archers and the captain too; the bard takes another one when there are more than he can; the others hit the common target. */
	static Monster peel(Player me)
	{
		final boolean bard = AiBattleLine.bard(me);
		final Player owner = bard || AiGroup.isTank(me) ? captain(me) : null;
		if (owner == null)
		{
			return null;
		}
		final List<Monster> near = raid(owner).stream().filter(m -> !AiRaidGuards.curses(me, m) && (m.calculateDistance3D(me) < 900)).toList();
		if (!bard)
		{
			final Monster boss = near.stream().filter(m -> !m.isRaidMinion() && (AiBot.victimOf(m) != me)).findFirst().orElse(null);
			return boss != null ? boss : loose(me, owner, near);
		}
		final Player tank = AiCrew.near(owner, RANGE).stream().map(AiBot::getPlayer).filter(p -> AiGroup.isTank(p) && !p.isDead()).findFirst().orElse(null);
		// The boss himself is only for the tank.
		final List<Monster> rest = near.stream().filter(m -> m.isRaidMinion() && (AiBot.victimOf(m) != me) && (AiBot.victimOf(m) != tank)).toList();
		final Monster his = tank == null ? null : loose(tank, owner, rest);
		return loose(me, owner, rest.stream().filter(m -> m != his).toList());
	}

	/** AiBattle.peel: {@link #peel} that he can reach now; a tired tank leaves the servants of those who are well. */
	static Monster taunts(Player me, java.util.function.Predicate<Monster> taken)
	{
		Monster m = peel(me);
		if ((m == null) && AiGroup.isTank(me) && (me.getCurrentMpPercent() >= 25))
		{
			m = raid(captain(me)).stream().filter(b -> !b.isRaidMinion() && !AiRaidGuards.curses(me, b) && slips(hate(b, me, true), hate(b, me, false))).findFirst().orElse(null);
		}
		if ((m == null) || taken.test(m) || (m.calculateDistance3D(me) > 620))
		{
			return null;
		}
		return m.isRaidMinion() && AiGroup.isTank(me) && AiBattleLead.tired(me) && (AiBot.victimOf(m) instanceof Player v) && (v.getCurrentHpPercent() >= 50) ? null : m;
	}

	/** What the boss has against the tank, or the most he has against anybody else. */
	private static long hate(Monster boss, Player tank, boolean mine)
	{
		return boss.getAggroList().values().stream().filter(i -> (i.getAttacker() == tank) == mine).mapToLong(i -> i.getHate()).max().orElse(0);
	}

	/** Pure (test). Somebody is about to overtake the tank: he provokes before the boss turns away, not after (the captain, 28.12). */
	static boolean slips(long tank, long next)
	{
		return (next * 100) > (tank * 88);
	}

	/** The tank has provoked the boss from afar and lets him come: the fight goes on before the line, not in the lair. */
	static boolean draws(Player me)
	{
		final Player owner = AiGroup.isTank(me) && fight(me) ? captain(me) : null;
		return (owner != null) && ((System.currentTimeMillis() - AiCrew.team(owner).raidAt) < DRAW_MS) && raid(owner).stream().anyMatch(m -> !m.isRaidMinion() && (AiBot.victimOf(m) == me) && (m.calculateDistance2D(me) > 150));
	}

	/** A raised one gets his buffs back in the fight, while the buffer has mana to spare. */
	static boolean rebuffs(Player me)
	{
		return AiGroup.isBuffer(me) && (me.getCurrentMpPercent() >= 25) && fight(me);
	}

	/** This buffer still has something for the servitor. */
	static boolean dresses(Player buffer, Creature pet)
	{
		final AiBot bot = AiBotManager.getInstance().getBot(buffer.getName());
		if ((bot == null) || buffer.isDead() || !rebuffs(buffer))
		{
			return false;
		}
		final AiBuffs.Cast next = AiBuffs.nextPartyBuff(buffer, true, bot.getCombat().blockedBuffs());
		return (next != null) && (next.target() == pet);
	}

	/** The tank and the bard: they hold the monsters. */
	private static boolean controls(Player p)
	{
		return AiGroup.isTank(p) || AiBattleLine.bard(p);
	}

	/** Their mana is for the provoking and the dances, not for blows (28.12: Claire had 4% after the first minute at Cletu). */
	static boolean saves(Player me)
	{
		return controls(me) && fight(me);
	}

	/** He walks away now: nothing to hit till he is there. */
	static boolean stepping(Player me)
	{
		final long[] s = me == null ? null : STEPS.get(me.getObjectId());
		return (s != null) && (System.currentTimeMillis() < s[0]) && me.isMoving();
	}

	/** Only the melee fights close: the archers, the healers, the buffers and the summoner go away from the boss and his servants. @return {@code true} = he goes */
	static boolean step(Player me)
	{
		final long now = System.currentTimeMillis();
		final long[] last = STEPS.get(me.getObjectId());
		if (me.isDead() || me.isSitting() || me.isCastingNow() || me.isMovementDisabled() || controls(me) || !AiBattleLine.rear(me) || ((last != null) && (now < last[1])))
		{
			return false;
		}
		final Player owner = captain(me);
		final List<Monster> raid = owner == null ? List.of() : raid(owner);
		if ((owner == null) || !fight(owner, raid) || raid.stream().noneMatch(m -> m.calculateDistance2D(me) < far(m, me)))
		{
			return false;
		}
		final List<Player> mates = new java.util.ArrayList<>(AiCrew.near(owner, RANGE).stream().map(AiBot::getPlayer).filter(p -> !p.isDead()).toList());
		mates.add(owner);
		mates.remove(me);
		final Player tank = mates.stream().filter(AiGroup::isTank).findFirst().orElse(null);
		if ((me.getAI().getIntention() == org.l2jmobius.gameserver.ai.Intention.CAST) && (me.getTarget() instanceof org.l2jmobius.gameserver.entity.actor.Playable) && raid.stream().noneMatch(m -> AiBot.victimOf(m) == me))
		{
			return false; // On the way to heal or to buff one of ours: first that, then away.
		}
		final boolean chased = raid.stream().anyMatch(m -> (AiBot.victimOf(m) == me) && (m.calculateDistance2D(me) < 500));
		final Skill dash = chased ? AiTactics.first(me, AiTactics.profile(me), "gap", null, s -> !AiTactics.has(me, s)) : null;
		if ((dash != null) && me.useMagic(dash, false, false))
		{
			return true; // Then he runs.
		}
		final int step = chased ? STEP + 100 : STEP;
		double best = worth(me, me.getX(), me.getY(), raid, mates, tank) + 60;
		org.l2jmobius.gameserver.entity.Location to = null;
		for (int i = 0; i < 12; i++)
		{
			final double a = Math.toRadians(i * 30);
			final int x = me.getX() + (int) (step * Math.cos(a));
			final int y = me.getY() + (int) (step * Math.sin(a));
			final int z = AiMove.groundZ(x, y, me.getZ());
			final double w = worth(me, x, y, raid, mates, tank);
			if ((w > best) && (Math.abs(z - me.getZ()) < 200) && AiBattleRoute.clear(me.getX(), me.getY(), me.getZ(), x, y, z, me.getInstanceId()) && AiBattleRoute.room(x, y, z, me.getInstanceId()) && (World.getFirstVisibleObjectInRange(me, Monster.class, 900, m -> m.isAggressive() && !m.isRaid() && !m.isRaidMinion() && !m.isAlikeDead() && (Math.hypot(m.getX() - x, m.getY() - y) < 450)) == null))
			{
				best = w;
				to = new org.l2jmobius.gameserver.entity.Location(x, y, z);
			}
		}
		if (to == null)
		{
			return false;
		}
		STEPS.put(me.getObjectId(), new long[]
		{
			now + 2500,
			now + (AiGroup.isSupport(me) ? 3500 : 2500)
		});
		AiDebugLog.log(me.getName(), "COMBAT", "raid: steps away, the nearest at " + (int) raid.stream().mapToDouble(m -> m.calculateDistance2D(me)).min().orElse(0));
		return AiTactics.moveTo(me, to);
	}

	/** Who does not hit him is no reason to run: an archer on the move does not shoot. */
	private static int far(Monster m, Player me)
	{
		return !m.isRaidMinion() ? FAR_BOSS : AiBot.victimOf(m) == me ? FAR_SERVANT : 100;
	}

	/** How good a place is: far from them, not far from the tank, not in one heap with the others. */
	private static double worth(Player me, int x, int y, List<Monster> raid, List<Player> mates, Player tank)
	{
		final double free = raid.stream().mapToDouble(m -> room(Math.hypot(m.getX() - x, m.getY() - y), far(m, me))).min().orElse(0);
		final double lost = tank == null ? 0 : Math.max(0, Math.hypot(tank.getX() - x, tank.getY() - y) - 600);
		return free - lost - (mates.stream().filter(p -> Math.hypot(p.getX() - x, p.getY() - y) < 100).count() * 20);
	}

	/** Pure (test). The free room to one of them; more than a hundred to spare is no better. */
	static double room(double distance, int far)
	{
		return Math.min(100, distance - far);
	}

	/** Several of them are at others right beside the tank: Aura of Hate takes them all at once. */
	static boolean crowd(Player me)
	{
		final Player owner = AiGroup.isTank(me) && fight(me) ? captain(me) : null;
		return (owner != null) && (raid(owner).stream().filter(m -> (m.calculateDistance3D(me) <= 200) && (AiBot.victimOf(m) != me) && AiCrewFight.ours(AiBot.victimOf(m), owner)).count() >= 2);
	}

	/** Who leads the fight, {@code null} - no tank. */
	static String tankName(Player owner)
	{
		return AiCrew.near(owner, RANGE).stream().filter(b -> AiGroup.isTank(b.getPlayer()) && !b.getPlayer().isDead()).map(AiBot::getName).findFirst().orElse(null);
	}


	/** The captain points at a raid nobody fights yet: the tank opens. */
	static boolean waits(Player me, Creature target)
	{
		final Player owner = target.isRaid() || ((target instanceof Monster m) && m.isRaidMinion()) ? captain(me) : null;
		return (owner != null) && !AiGroup.isTank(me) && tank(owner) && !fight(me);
	}

	/** Not worth the mana now: nobody in danger, or another healer is already at him. */
	static boolean enough(Player me, Player target, double hp)
	{
		if (!AiGroup.isSupport(me) && (me != target))
		{
			// The summoner's mana is for the servitor: a new one instead of the fallen comes first.
			return ((hp >= 35) || ((AiTactics.role(me) == AiTactics.Role.SUMMONER) && ((me.getSummon() == null) || me.getSummon().isDead()))) && fight(me);
		}
		// The last of the mana is for a resurrection.
		return (hp >= 50) && fight(me) && ((hp > 75) || (me.getCurrentMpPercent() < 15) || AiCrew.near(captain(me), RANGE).stream().map(AiBot::getPlayer).anyMatch(p -> (p != me) && AiGroup.isSupport(p) && p.isCastingNow() && (p.getTarget() == target)));
	}

	private static boolean tank(Player owner)
	{
		return AiCrew.near(owner, RANGE).stream().anyMatch(b -> AiGroup.isTank(b.getPlayer()) && !b.getPlayer().isDead());
	}

	/** The fight has just begun and the boss is not at the tank yet. */
	private static boolean tankFirst(Player owner, List<Monster> raid)
	{
		return ((System.currentTimeMillis() - AiCrew.team(owner).raidAt) < TANK_FIRST_MS) && raid.stream().filter(m -> !m.isRaidMinion()).noneMatch(m -> AiBot.victimOf(m) instanceof Player p && AiGroup.isTank(p)) && tank(owner);
	}

	/** Pure (test). Rows by the way to the boss: the tank, the melee and the bard, the archers, the healers and the buffers. */
	static int depth(boolean tank, boolean melee, boolean support)
	{
		return tank ? -450 : melee ? -370 : support ? 110 : 0;
	}

	/** Pure (test). A row side by side; {@code captain} - he stands in the middle of it himself. */
	static int side(int slot, int count, boolean captain)
	{
		return captain ? (((slot % 2) == 0) ? 1 : -1) * GAP * (1 + (slot / 2)) : (int) ((slot - ((count - 1) / 2.0)) * GAP);
	}

	private static int depth(Player p)
	{
		final boolean bard = AiBattleLine.bard(p);
		return depth(AiGroup.isTank(p), bard || !AiBattleLine.rear(p), !bard && (AiGroup.isSupport(p) || (AiTactics.role(p) == AiTactics.Role.SUMMONER)));
	}

	/** Where he stands before the fight: the captain chooses the side, the rows are arcs around the boss. {@code null} - no room there. */
	private static int[] spot(Player me, Player owner, Creature boss)
	{
		final int row = depth(me);
		int slot = 0;
		int count = 0;
		for (AiBot b : AiCrew.near(owner, RANGE))
		{
			final Player p = b.getPlayer();
			if (!p.isDead() && (depth(p) == row))
			{
				count++;
				slot += p.getObjectId() < me.getObjectId() ? 1 : 0;
			}
		}
		final double base = Math.max(LINE, boss.calculateDistance2D(owner)) + row;
		final double course = Math.atan2(owner.getY() - boss.getY(), owner.getX() - boss.getX());
		for (int n = 0; n < 12; n++)
		{
			final double part = 1 - (0.3 * (n % 3));
			final double radius = base + new int[]
			{
				0,
				-60,
				60,
				-120
			}[n / 3];
			final double angle = course + ((side(slot, count, depth(owner) == row) * part) / radius);
			final int x = boss.getX() + (int) (radius * Math.cos(angle));
			final int y = boss.getY() + (int) (radius * Math.sin(angle));
			final int z = AiMove.groundZ(x, y, owner.getZ());
			if ((Math.abs(z - owner.getZ()) < 350) && AiBattleRoute.room(x, y, z, owner.getInstanceId()) && (AiBattleRoute.clear(owner.getX(), owner.getY(), owner.getZ(), x, y, z, owner.getInstanceId()) || AiBattleRoute.clear(me.getX(), me.getY(), me.getZ(), x, y, z, owner.getInstanceId())))
			{
				return new int[]
				{
					x,
					y,
					z
				};
			}
		}
		return null;
	}

	/** The boss they get ready for, {@code null} - none, or it is no time to stand in line. */
	private static Creature ahead(Player owner)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		final AiCrewTrip.Trip trip = team.trip;
		if (owner.isDead() || owner.isMoving() || owner.isInCombat() || (team.retreatUntil > 0) || ((trip != null) && (!trip.there || trip.fight)) || AiCrew.near(owner, RANGE).stream().anyMatch(b -> b.getPlayer().isInCombat()))
		{
			return null;
		}
		return (trip != null) && (trip.boss != null) ? trip.boss : AiCrewTrip.raidNear(owner);
	}

	/** The line before the fight. @return {@code true} = he goes to his place or stands there */
	private static boolean line(AiBot bot, Player me, Player owner)
	{
		final Creature boss = me.isDead() || me.isCastingNow() ? null : ahead(owner);
		final int[] at = boss == null ? null : spot(me, owner, boss);
		if (at == null)
		{
			if ((boss != null) && ((System.currentTimeMillis() / 1000 % 10) == 0))
			{
				AiDebugLog.log(me.getName(), "CREW", "raid line: no place for him before " + boss.getName());
			}
			return false;
		}
		if (AiBuffSpot.holds(me) && !me.isSitting())
		{
			return true;
		}
		// Tired, he rests on his place; who buffs now stays on his feet.
		final boolean support = AiGroup.isSupport(me);
		final boolean rests = !(support && AiCrewTrip.buffing(owner)) && (!AiHunt.partyRested(me) || (support && (me.getCurrentMpPercent() < (me.isSitting() ? 90 : 80))));
		if (me.isSitting())
		{
			if (!rests || (Math.hypot(me.getX() - at[0], me.getY() - at[1]) > AiCompanionCall.OFF_POINT))
			{
				bot.stand();
			}
			return true;
		}
		if (Math.hypot(me.getX() - at[0], me.getY() - at[1]) > AiCompanionCall.OFF_POINT)
		{
			bot.setHunting(false);
			bot.pace(true);
			return bot.go(at[0], at[1], at[2], AiCompanionCall.AT_POINT, "становится в строй перед боссом " + boss.getName()) == AiMove.Result.MOVING;
		}
		if (!me.isMoving())
		{
			final int heading = LocationUtil.calculateHeadingFrom(me, boss);
			if (Math.abs((short) (heading - me.getHeading())) > 4000)
			{
				me.setHeading(heading);
				me.broadcastPacket(new StopRotation(me.getObjectId(), heading, 0));
			}
		}
		if (rests && !me.isMoving())
		{
			bot.sit();
			SEATED.add(me.getObjectId());
		}
		return true;
	}

	/** AiCrewTrip.tick: everybody is at his place. */
	static boolean formed(Player owner)
	{
		final Creature boss = ahead(owner);
		return (boss == null) || AiCrew.near(owner, RANGE).stream().map(AiBot::getPlayer).allMatch(p ->
		{
			final int[] at = p.isDead() ? null : spot(p, owner, boss);
			return (at == null) || (Math.hypot(p.getX() - at[0], p.getY() - at[1]) <= 80);
		});
	}

	/** Everybody drinks in a raid fight, the healers too: the autoplay that drinks for a bot is off for them. */
	static void drink(Player me)
	{
		if ((me == null) || me.isDead() || (me.getCurrentHpPercent() >= (AiGroup.isTank(me) ? 90 : 70)) || me.isAffectedBySkill(GREATER_POTION_EFFECT) || !AiAct.canUseItems(me) || !fight(me))
		{
			return;
		}
		final Item potion = me.getInventory().getItemByItemId(AiBrain.GHP);
		final IItemHandler h = (potion == null) || (potion.getEtcItem() == null) ? null : ItemHandler.getInstance().getHandler(potion.getEtcItem());
		if ((h != null) && h.onItemUse(me, potion, false))
		{
			AiDebugLog.log(me.getName(), "COMBAT", "raid: drinks a potion at " + me.getCurrentHpPercent() + "% HP, left " + Math.max(0, potion.getCount() - 1));
		}
	}

	/** AiCrew.leaderTick. The healers and the buffer stay behind and heal, the summoner sends his servitor. @return {@code true} = this tick is taken */
	static boolean tick(AiBot bot, Player me, Player owner)
	{
		final boolean support = AiGroup.isSupport(me) && !AiBattleLine.bard(me);
		final boolean summoner = AiTactics.role(me) == AiTactics.Role.SUMMONER;
		if (!fight(me))
		{
			if (line(bot, me, owner))
			{
				return true;
			}
			if (SEATED.remove(me.getObjectId()) && me.isSitting())
			{
				bot.stand();
			}
			return false;
		}
		if (stepping(me) || draws(me))
		{
			return true; // The usual tick would take his autoplay off and call him back.
		}
		if (!support && !summoner)
		{
			return false;
		}
		if (me.isSitting())
		{
			bot.stand();
		}
		bot.setHunting(false);
		final Monster focus = focus(me);
		if (summoner && (focus != null))
		{
			AiTactics.petAttack(bot, me, focus);
		}
		final Creature front = AiCrew.near(owner, RANGE).stream().map(AiBot::getPlayer).filter(p -> AiGroup.isTank(p) && !p.isDead()).findFirst().orElse(owner);
		if (!me.isCastingNow() && (me.calculateDistance3D(front) > BEHIND))
		{
			bot.go(front.getX(), front.getY(), front.getZ(), BEHIND - 100, "держится за спиной у " + front.getName());
		}
		return true;
	}

	/** Ultimate Defense while several of them are at the tank. {@code null} - not now. */
	static Skill shield(Player me)
	{
		final Skill s = AiGroup.isTank(me) && (me.getCurrentHpPercent() < 80) ? me.getKnownSkill(ULTIMATE_DEFENSE) : null;
		return (s == null) || me.isSkillDisabled(s) || (me.getCurrentMp() < s.getMpConsume()) || !fight(me) || (AiTacticsSupport.pressure(me, 600) < 3) ? null : s;
	}

	/** Pure (test). The long heal is a third cheaper: enough while he is not in danger. */
	static boolean cheap(int hp)
	{
		return hp >= 60;
	}

	/** In a raid fight the mana has to last: {@code null} - the usual choice. */
	static Skill heal(Player me, Player target)
	{
		final Skill s = cheap(target.getCurrentHpPercent()) ? me.getKnownSkill(GREATER_HEAL) : null;
		return (s == null) || me.isSkillDisabled(s) || (me.getCurrentMp() < (s.getMpConsume() + s.getMpInitialConsume())) || target.isAffectedBySkill(GREATER_HEAL) || !s.checkCondition(me, target, false) || !fight(me) ? null : s;
	}
}
