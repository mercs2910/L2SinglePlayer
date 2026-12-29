/*
 * Local 28.12 (the captain): a buff for the party lands only on those the caster sees - out of a fight he first goes where he sees them all.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.Summon;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.geoengine.GeoEngine;

final class AiBuffSpot
{
	/** The party buffs reach 1000: a little less, somebody may take a step. */
	private static final int REACH = 900;
	/** No nearer to a monster than this, unless one of ours stands nearer to it already (never so with a raid). */
	private static final int SAFE = 550;
	/** He keeps his place so long after the last buff, and looks for another one no oftener. */
	private static final long HOLD_MS = 8000;

	/** By object id: till when he stays there, when he may look again. */
	private static final Map<Integer, long[]> PLACES = new ConcurrentHashMap<>();

	private AiBuffSpot()
	{
	}

	/** He buffs from there: the line does not call him back yet. */
	static boolean holds(Player me)
	{
		final long[] p = PLACES.get(me.getObjectId());
		return (p != null) && (System.currentTimeMillis() < p[0]);
	}

	/** AiCombat.partyBuff has a buff to cast. @return {@code true} = he goes to a better place first */
	static boolean goes(Player me)
	{
		final long now = System.currentTimeMillis();
		final long[] last = PLACES.get(me.getObjectId());
		if ((last != null) && (now < last[0]))
		{
			last[0] = now + HOLD_MS;
			if (me.isMoving())
			{
				return true;
			}
		}
		if (me.isInCombat() || me.isMovementDisabled() || !me.isInParty() || ((last != null) && (now < last[1])))
		{
			return false;
		}
		final List<Creature> all = people(me);
		final Location to = find(me, all);
		PLACES.put(me.getObjectId(), new long[]
		{
			to == null ? 0 : now + HOLD_MS,
			now + HOLD_MS
		});
		if (to == null)
		{
			return false;
		}
		AiDebugLog.log(me.getName(), "COMBAT", "party buff: goes where he sees " + seen(to.getX(), to.getY(), to.getZ(), all) + " of " + all.size() + ", here only " + seen(me.getX(), me.getY(), me.getZ(), all));
		return AiTactics.moveTo(me, to);
	}

	/** The members near with their servitors, but for himself. */
	static List<Creature> people(Player me)
	{
		final List<Creature> all = new ArrayList<>();
		for (Player p : me.getParty().getMembers())
		{
			final Summon pet = AiBuffs.petOf(p);
			for (Creature c : pet == null ? List.of(p) : List.of(p, pet))
			{
				if ((c != me) && !c.isDead() && (me.calculateDistance3D(c) <= (REACH * 1.5)))
				{
					all.add(c);
				}
			}
		}
		return all;
	}

	/** The nearest of the places that reach the most of them, {@code null} - none is better than his own. */
	static Location find(Player me, List<Creature> all)
	{
		long best = seen(me.getX(), me.getY(), me.getZ(), all);
		if (best == all.size())
		{
			return null;
		}
		final List<int[]> places = new ArrayList<>();
		for (Creature c : all)
		{
			for (int part = 1; part <= 3; part++)
			{
				places.add(new int[]
				{
					me.getX() + (((c.getX() - me.getX()) * part) / 4),
					me.getY() + (((c.getY() - me.getY()) * part) / 4)
				});
			}
		}
		for (int i = 0; i < 24; i++)
		{
			final double a = Math.toRadians(i * 45);
			final int r = 150 * (1 + (i / 8));
			places.add(new int[]
			{
				me.getX() + (int) (r * Math.cos(a)),
				me.getY() + (int) (r * Math.sin(a))
			});
		}
		places.sort(java.util.Comparator.comparingDouble(p -> Math.hypot(p[0] - me.getX(), p[1] - me.getY())));
		final List<Monster> foes = World.getVisibleObjectsInRange(me, Monster.class, REACH + SAFE).stream().filter(m -> !m.isDead()).toList();
		Location to = null;
		for (int[] p : places)
		{
			final int z = AiMove.groundZ(p[0], p[1], me.getZ());
			final long sees = seen(p[0], p[1], z, all);
			if ((sees > best) && foes.stream().allMatch(m -> safe(m, p, all)) && AiBattleRoute.clear(me.getX(), me.getY(), me.getZ(), p[0], p[1], z, me.getInstanceId()) && AiBattleRoute.room(p[0], p[1], z, me.getInstanceId()))
			{
				best = sees;
				to = new Location(p[0], p[1], z);
			}
		}
		return to;
	}

	private static boolean safe(Monster m, int[] p, List<Creature> all)
	{
		final double d = Math.hypot(m.getX() - p[0], m.getY() - p[1]);
		return (d >= SAFE) || (!m.isRaid() && !m.isRaidMinion() && all.stream().anyMatch(c -> c.calculateDistance2D(m) <= d));
	}

	static long seen(int x, int y, int z, List<Creature> all)
	{
		return all.stream().filter(c -> (c.calculateDistance3D(x, y, z) <= REACH) && GeoEngine.getInstance().canSeeTarget(x, y, z, c.getX(), c.getY(), c.getZ(), c.getInstanceId())).count();
	}
}
