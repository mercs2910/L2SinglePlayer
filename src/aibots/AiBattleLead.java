package org.l2jmobius.gameserver.aibots;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.geoengine.GeoEngine;

/** The tank leads: he takes the next monster with his weapon while the party finishes the last one, nobody else opens a fight. */
final class AiBattleLead
{
	private static final int PULL_RANGE = 900;
	/** The tank cannot get to it: after this long the others may begin. */
	private static final long PATIENCE_MS = 8000;

	private record Hold(long since, long last) {}
	private static final Map<Player, Hold> HOLDS = new ConcurrentHashMap<>();
	private static final Set<Player> TIRED = ConcurrentHashMap.newKeySet();

	private AiBattleLead() {}

	/** A party of bots only follows its own rules. With a live leader he picks the monsters. */
	private static boolean own(Player p)
	{
		return p.isInParty() && AiBotManager.getInstance().isBot(p) && AiBotManager.getInstance().isBot(p.getParty().getLeader());
	}

	static boolean quiet(Monster m)
	{
		return AiBot.victimOf(m) == null && m.getCurrentHpPercent() >= 99;
	}

	/** Low on mana (30%) the tank only hits and the bards taunt, until he has 20% more. */
	static boolean tired(Player tank)
	{
		int mp = tank.getCurrentMpPercent();
		if (tired(mp, TIRED.contains(tank), AiBattleReview.tuning(tank).rest())) TIRED.add(tank);
		else TIRED.remove(tank);
		return TIRED.contains(tank);
	}

	static boolean tired(int mp, boolean before, int rest)
	{
		return mp < (before ? rest + 20 : rest);
	}

	/** This bard taunts for the tired tank: the one with more mana whose taunt is ready. */
	static boolean relieves(AiBattle.View view, Player bard)
	{
		boolean tank = false;
		for (Player p : view.allies())
		{
			if (AiGroup.isTank(p)) tank |= tired(p);
			else if (p != bard && AiBattleLine.bard(p) && p.getCurrentMpPercent() > bard.getCurrentMpPercent()
				&& AiBattleSkills.ready(p) && AiTactics.ready(p, AiTactics.profile(p), 28) != null) return false;
		}
		return tank;
	}

	/** The others hold their fire on a monster the tank has not touched yet. */
	static boolean waits(Player p, Monster m, long now)
	{
		if (AiGroup.isTank(p) || !quiet(m) || !own(p) || beside(p) == m) return false;
		boolean tank = false;
		for (Player t : p.getParty().getMembers())
			tank |= AiBattleThrift.solid(t) && t.isAutoPlaying() && AiBotManager.getInstance().isBot(t) && t.calculateDistance3D(p) < 1500;
		if (!tank) return false;
		Hold h = HOLDS.get(p);
		if (h == null || now - h.last > 1500) h = new Hold(now, now);
		HOLDS.put(p, new Hold(h.since, now));
		return now - h.since < PATIENCE_MS;
	}

	/** The bards go for the tank's monster together with him, but never reach an untouched one before him. */
	static Monster beside(Player bard)
	{
		if (!AiBattleLine.bard(bard) || !own(bard)) return null;
		for (Player t : bard.getParty().getMembers())
			if (AiBattleThrift.solid(t) && t.isAutoPlaying() && AiBotManager.getInstance().isBot(t) && t.calculateDistance3D(bard) < 1500
				&& t.getTarget() instanceof Monster m && !m.isAlikeDead() && AiBattle.normal(m) && !m.isSleeping()
				&& (!quiet(m) || behind(bard.calculateDistance2D(m), t.calculateDistance2D(m)))) return m;
		return null;
	}

	static boolean behind(double mine, double his)
	{
		return his < 200 || mine + 60 >= his;
	}

	/** The tank and the bards at his side may hit a monster beside the common target. */
	static boolean takes(AiBattle battle, Player p, Monster m, long now)
	{
		return p.isInParty() && (AiGroup.isTank(p) || beside(p) == m) && !m.isSleeping() && !AiCrewFight.slept(m) && !battle.ledger.pendingControl(m, now, true);
	}

	/** The nearest untouched monster, while the party is fit for one more; for a bard - the one the tank goes for. */
	static Monster next(Player tank)
	{
		if (AiCrewRaid.fight(tank)) return null;
		if (AiBattleLine.bard(tank)) return beside(tank);
		if (!own(tank) || !AiGroup.isTank(tank) || !tank.getParty().getLeader().isAutoPlaying()) return null;
		for (Player p : tank.getParty().getMembers())
			if (p.isAlikeDead() || p.getCurrentHpPercent() < 60 || p.isSitting() || (AiGroup.isHealer(p) && p.getCurrentMpPercent() < 25)
				|| p.calculateDistance3D(tank) > 1300) return null;
		var around = World.getVisibleObjectsInRange(tank, Monster.class, PULL_RANGE + 300);
		Player archer = AiBattleKnot.centre(tank.getParty().getMembers());
		Monster best = null;
		double near = Double.MAX_VALUE;
		for (Monster m : around)
		{
			double way = tank.calculateDistance2D(m);
			// Beside the archers first: there nobody has to move, and the heals, songs and dances reach everybody.
			double d = way + (archer == null ? 0 : 1.5 * archer.calculateDistance2D(m));
			if (way >= PULL_RANGE || d >= near || !AiBattle.normal(m) || !quiet(m) || m.isSleeping() || !m.isAutoAttackable(tank) || Math.abs(m.getZ() - tank.getZ()) > 200
				|| !GeoEngine.getInstance().canMoveToTarget(tank.getX(), tank.getY(), tank.getZ(), m.getX(), m.getY(), m.getZ(), tank.getInstanceId())) continue;
			int crowd = 0;
			for (Monster o : around) if (o != m && !o.isAlikeDead() && quiet(o) && o.calculateDistance2D(m) < 300) crowd++;
			if (crowd > 2) continue;
			best = m;
			near = d;
		}
		return best;
	}

	/** A bard's target is the tank's. The tank's own target: who bothers the rear, then the next monster, else the common one. */
	static Monster front(AiBattle battle, Player tank, Monster focus, long now)
	{
		if (!AiGroup.isTank(tank))
		{
			Monster his = beside(tank);
			return his == null ? focus : his;
		}
		var view = battle.view;
		Monster best = null;
		double near = 700;
		int fighting = 0;
		for (Monster m : view.threats())
		{
			if (AiBattleSkills.held(m) || !takes(battle, tank, m, now)) continue;
			if (!quiet(m)) fighting++;
			double d = tank.calculateDistance2D(m);
			if (m != focus && d < near && AiBot.victimOf(m) instanceof Player v && !AiGroup.isTank(v)
				&& GeoEngine.getInstance().canSeeTarget(tank, m))
			{
				best = m;
				near = d;
			}
		}
		if (best != null) return best;
		// On the way to the next one already, or the last one is nearly done.
		var tuning = AiBattleReview.tuning(tank);
		if (fighting > tuning.atOnce() || view.danger() || focus == null || quiet(focus) || focus.getCurrentHpPercent() > tuning.pullAt()) return focus;
		if (tank.getTarget() instanceof Monster m && m != focus && !m.isAlikeDead() && quiet(m) && tank.calculateDistance2D(m) < 1000) return m;
		Monster more = next(tank);
		return more == null ? focus : more;
	}
}
