package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.geoengine.GeoEngine;

/** Positions are relative to the direction of travel, never absolute map coordinates. */
final class AiBattleLine
{
	static void expire(Map<Creature, Long> claims, long now)
	{
		claims.values().removeIf(until -> until <= now);
	}

	static boolean gathering(Player tank, AiBattle.View view, int radius)
	{
		int closing = 0;
		for (Monster m : view.threats())
		{
			if (AiBattleSkills.held(m) || !(AiBot.victimOf(m) instanceof Player victim) || AiGroup.isTank(victim)) continue;
			if (victim.getCurrentHpPercent() < 55 || m.calculateDistance2D(victim) < 160) return false;
			if (m.isMoving() && m.calculateDistance2D(tank) <= radius + 150 && AiTactics.melee(m)) closing++;
		}
		return closing >= 2;
	}

	static boolean bard(Player p)
	{
		var job = p.getPlayerClass();
		return job == PlayerClass.SWORDSINGER || job == PlayerClass.BLADEDANCER ||
			job == PlayerClass.SWORD_MUSE || job == PlayerClass.SPECTRAL_DANCER;
	}

	static boolean rear(Player p)
	{
		return AiGroup.isSupport(p) || AiTactics.ranged(p) || p.isMageClass();
	}

	static int priority(Player v)
	{
		if (AiGroup.isHealer(v)) return 1800;
		if (v.isMageClass() || AiGroup.isSupport(v)) return 1400;
		return AiTactics.ranged(v) ? 900 : 0;
	}

	static boolean emergency(int hp, int close, int attackers)
	{
		return close > 0 && (hp <= 25 || (hp <= 40 && attackers >= 2));
	}

	static boolean defend(Player p, AiBattle.View view)
	{
		if (p.getCurrentHpPercent() > 40 || p.isAffectedBySkill(110)) return false;
		int close = 0;
		for (Monster m : view.threats())
			if (AiBot.onMe(m, p) && !AiBattleSkills.held(m) && p.calculateDistance2D(m) <= 180) close++;
		return emergency(p.getCurrentHpPercent(), close, view.attackers(p));
	}

	static boolean needsHelp(Player bard, Player victim, Monster mob, AiBattle.View view)
	{
		if (!rear(victim) || bard.getCurrentHpPercent() < 45 || view.attackers(bard) >= 2) return false;
		boolean urgent = victim.getCurrentHpPercent() < 55 || view.attackers(victim) >= 2;
		if (view.attackers(bard) > 0 && !urgent) return false;
		for (Player tank : view.allies())
		{
			if (!AiGroup.isTank(tank) || tank.isAlikeDead() || tank.isDisabled() || !GeoEngine.getInstance().canSeeTarget(tank, mob)) continue;
			// Give the tank first refusal while the pack is still approaching the front.
			if (!urgent && mob.calculateDistance2D(victim) > 320 && tank.calculateDistance2D(mob) < 600
				&& (tank.isCastingNow() || AiTactics.ready(tank, AiTactics.profile(tank), 28) != null
				|| AiTactics.ready(tank, AiTactics.profile(tank), 18) != null)) return false;
		}
		return true;
	}

	private static int rank(Player p)
	{
		if (AiGroup.isTank(p)) return 230;
		if (bard(p)) return 120;
		return AiGroup.isSupport(p) ? -85 : 0;
	}

	static int[] station(Player p, Player leader, double course)
	{
		if (!leader.isInParty() || (!rear(p) && !bard(p) && !AiGroup.isTank(p))) return null;
		int slot = 0;
		boolean ranged = false, tank = false;
		for (Player m : leader.getParty().getMembers())
		{
			ranged |= AiTactics.ranged(m) && !AiGroup.isSupport(m);
			tank |= AiGroup.isTank(m);
			if (m != leader && rank(m) == rank(p) && m.getObjectId() < p.getObjectId()) slot++;
		}
		if (!ranged || !tank) return null;
		int depth = rank(p) - rank(leader);
		int side = AiGroup.isTank(p) && slot == 0 ? 0 : (slot % 2 == 0 ? 1 : -1) * (90 + 80 * (slot / 2));
		int x = leader.getX() + (int)(depth * Math.cos(course) - side * Math.sin(course));
		int y = leader.getY() + (int)(depth * Math.sin(course) + side * Math.cos(course));
		int z = GeoEngine.getInstance().getHeight(x, y, leader.getZ());
		int instance = leader.getInstanceId();
		if (Math.abs(z - leader.getZ()) > 70 || !AiBattleRoute.room(x, y, z, instance)
			|| !AiBattleRoute.clear(leader.getX(), leader.getY(), leader.getZ(), x, y, z, instance)
			|| unsafe(leader, x, y, List.of())) return null;
		return new int[]{x, y, z, AiMove.FAN_ARRIVE};
	}

	private static boolean unsafe(Player p, int x, int y, List<Monster> fighting)
	{
		return World.getFirstVisibleObjectInRange(p, Monster.class, 900, m -> AiBattle.normal(m) && m.isAggressive()
			&& !fighting.contains(m) && Math.hypot(m.getX() - x, m.getY() - y) < 480) != null;
	}

	// Leave the shooters in their corner. Move only enemies already following this tank.
	static Location draw(Player tank, AiBattle.View view)
	{
		if (tank.getCurrentHpPercent() < 50 || view.spread() || !view.ranged()) return null;
		var main = view.focus();
		if (main == null || !AiBot.onMe(main, tank) || !AiTactics.melee(main) || AiBattleSkills.held(main)
			|| tank.calculateDistance2D(main) > 190) return null;
		for (Monster m : view.threats())
			if (!AiBattleSkills.held(m) && AiBot.victimOf(m) instanceof Player v && rear(v)) return null;
		Player archer = null;
		double nearest = 390;
		for (Player p : view.allies())
		{
			if (AiTactics.role(p) != AiTactics.Role.ARCHER) continue;
			double d = p.calculateDistance2D(main);
			if (d < nearest) { archer = p; nearest = d; }
		}
		if (archer == null) return null;
		double away = Math.atan2(main.getY() - archer.getY(), main.getX() - archer.getX());
		int instance = tank.getInstanceId();
		var geo = GeoEngine.getInstance();
		for (double turn : new double[]{0, .65, -.65, 1.1, -1.1})
		{
			int x = tank.getX() + (int)(260 * Math.cos(away + turn));
			int y = tank.getY() + (int)(260 * Math.sin(away + turn));
			int z = geo.getHeight(x, y, tank.getZ());
			if (Math.abs(z - tank.getZ()) > 60 || Math.hypot(x - archer.getX(), y - archer.getY()) < nearest + 150
				|| !AiBattleRoute.clear(tank.getX(), tank.getY(), tank.getZ(), x, y, z, instance)
				|| !AiBattleRoute.room(x, y, z, instance) || unsafe(tank, x, y, view.threats())) continue;
			boolean covered = true;
			for (Player p : view.allies())
			{
				if (!rear(p)) continue;
				double distance = Math.hypot(x - p.getX(), y - p.getY());
				if (distance > 820 || distance < 235 || !geo.canSeeTarget(p.getX(), p.getY(), p.getZ(), x, y, z, instance))
				{
					covered = false;
					break;
				}
			}
			if (covered) return new Location(x, y, z);
		}
		return null;
	}
}
