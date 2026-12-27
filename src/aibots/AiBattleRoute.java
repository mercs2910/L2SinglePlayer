package org.l2jmobius.gameserver.aibots;

import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.geoengine.pathfinding.PathFinding;

/** Short combat moves only. The next decision rechecks the path against the moving target. */
final class AiBattleRoute
{
	static boolean clear(int x, int y, int z, int tx, int ty, int tz, int instance)
	{
		return GeoEngine.getInstance().canMoveToTarget(x, y, z, tx, ty, tz, instance)
			&& !AiPath.doorBetween(x, y, z, tx, ty, tz, instance)
			&& (!AiWalls.any() || !AiWalls.crosses(x, y, z, tx, ty, tz));
	}

	static boolean room(int x, int y, int z, int instance)
	{
		// Don't park the centre of a character on the last walkable cell of a pillar.
		for (int d : new int[]{-32, 32})
			if (!clear(x, y, z, x + d, y, z, instance) || !clear(x, y, z, x, y + d, z, instance)) return false;
		return true;
	}

	static Location corner(int x, int y, int z, int tx, int ty, int tz, int instance)
	{
		var geo = GeoEngine.getInstance();
		if (!geo.hasGeo(x, y) || !geo.hasGeo(tx, ty)) return null;
		var path = PathFinding.getInstance().findPath(x, y, z, tx, ty, tz, instance, true);
		if (path == null) return null;
		Location next = null;
		int px = x, py = y, pz = z;
		for (var node : path)
		{
			int nx = node.getX(), ny = node.getY(), nz = node.getZ();
			if (AiPath.doorBetween(px, py, pz, nx, ny, nz, instance)
				|| (AiWalls.any() && AiWalls.crosses(px, py, pz, nx, ny, nz))) return null;
			if (Math.hypot(nx - x, ny - y) > 16 && clear(x, y, z, nx, ny, nz, instance))
				next = new Location(nx, ny, nz);
			px = nx;
			py = ny;
			pz = nz;
		}
		return next;
	}

	static boolean blocked(Player p, Monster m)
	{
		if (!GeoEngine.getInstance().canSeeTarget(p, m)) return true;
		if (AiTactics.ranged(p) || AiGroup.isSupport(p) || p.calculateDistance2D(m) < 80) return false;
		return !clear(p.getX(), p.getY(), p.getZ(), m.getX(), m.getY(), m.getZ(), p.getInstanceId());
	}

	static boolean keepAway(Player p, Monster m)
	{
		return AiBattle.normal(m) && !m.isSleeping() && (AiTactics.role(p) == AiTactics.Role.ARCHER ||
			(AiBot.onMe(m, p) && !AiBattleSkills.held(m) && AiTactics.melee(m)));
	}
}
