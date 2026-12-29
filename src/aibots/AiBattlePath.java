package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.geoengine.pathfinding.PathFinding;

/**
 * A short combat route ends where the attack becomes legal. Sight alone does not imply walkability
 * (a ledge), and a walkable route to a monster does not mean the attacker can see it (a corner).
 * The long journeys, danger maps and teleports belong to AiMove.
 */
final class AiBattlePath
{
	private static final int SEARCHES = 4;
	private static final int SAMPLE = 32;
	private static final int MAX_CACHE = 8192;
	private static final long PATH_MS = 1200, MISS_MS = 4500, CORRIDOR_MS = 20000;

	record Plan(Location step, double distance, Plan next) {}
	record Option(Monster mob, double walk, double extra) {}
	private record Pair(int player, int monster) {}
	private record Saved(int instance, int x, int y, int z, int tx, int ty, int tz, int range, Plan plan, AiPath.Ticket search, long until)
	{
		boolean sameTarget(Player p, Monster m, int radius)
		{
			return instance == p.getInstanceId() && instance == m.getInstanceId() && range == radius
				&& Math.abs(m.getX() - tx) < 32 && Math.abs(m.getY() - ty) < 32 && Math.abs(m.getZ() - tz) < 32;
		}

		boolean matches(Player p, Monster m, int radius, long now)
		{
			return now < until && sameTarget(p, m, radius)
				&& Math.abs(p.getX() - x) < 16 && Math.abs(p.getY() - y) < 16 && Math.abs(p.getZ() - z) < 16;
		}

		// Keep the remaining turns while crossing a long corridor. The first waypoint can be
		// outside the core's next search window, even though a complete path is already known.
		long expires()
		{
			return plan != null && plan.next != null ? until + CORRIDOR_MS : until;
		}
	}

	// No actor references. A different floor, range or target position invalidates the entry immediately.
	private static final Map<Pair, Saved> CACHE = new ConcurrentHashMap<>();

	static void expire(long now)
	{
		CACHE.values().removeIf(entry ->
		{
			if (entry.expires() > now) return false;
			AiPath.cancel(entry.search);
			return true;
		});
	}

	static int range(Player p)
	{
		int physical = p.getPhysicalAttackRange();
		if (p.getAutoUseSettings().getAutoActions().contains(2)) return physical;
		int magic = 0;
		for (int id : p.getAutoUseSettings().getAutoSkills())
		{
			var s = p.getKnownSkill(id);
			if (s != null && s.hasNegativeEffect() && s.isDamage() && s.getCastRange() > 0)
				magic = Math.max(magic, p.getMagicalAttackRange(s));
		}
		return magic > 0 ? magic : physical;
	}

	static int radius(Player p, Monster m, int range)
	{
		return Math.max(0, range) + p.getTemplate().getCollisionRadius() + m.getTemplate().getCollisionRadius();
	}

	private static boolean sight(int x, int y, int z, Monster m, int instance)
	{
		return instance == m.getInstanceId() && GeoEngine.getInstance().canSeeTarget(x, y, z, m.getX(), m.getY(), m.getZ(), instance)
			&& (!AiWalls.any() || !AiWalls.crosses(x, y, z, m.getX(), m.getY(), m.getZ()));
	}

	static boolean direct(Player p, Monster m, int radius)
	{
		if (!sight(p.getX(), p.getY(), p.getZ(), m, p.getInstanceId())) return false;
		// A bow can already hit across a gap. Do not ask the geodata to walk across it.
		if (p.isInsideRadius3D(m, radius)) return true;
		// The stock range check is two-dimensional and would start swinging on a different level.
		if (p.isInsideRadius2D(m, radius)) return false;
		return AiBattleRoute.clear(p.getX(), p.getY(), p.getZ(), m.getX(), m.getY(), m.getZ(), p.getInstanceId());
	}

	/** Keep explicit species orders and the hunter's open-before-claimed rule across both passes. */
	static List<Option> preferred(Player p, List<Monster> ordered, int limit, int end)
	{
		if (end <= 0 || end >= ordered.size()) return options(p, ordered, limit);
		var first = options(p, ordered.subList(0, end), limit);
		return !first.isEmpty() ? first : options(p, ordered.subList(end, ordered.size()), limit);
	}

	static Monster nearest(Player p, List<Monster> eligible)
	{
		if (eligible.isEmpty()) return null;
		var sorted = new ArrayList<>(eligible);
		sorted.sort(Comparator.comparingDouble(p::calculateDistance3D));
		return first(p, sorted);
	}

	static Monster first(Player p, List<Monster> ordered)
	{
		var options = options(p, ordered, 1);
		return options.isEmpty() ? null : options.get(0).mob;
	}

	/**
	 * Callers supply legal targets in preference order. Scan past a whole row of hidden monsters before
	 * spending any pathfinding budget. Never run geodata in a comparator or inside a world-region scan.
	 */
	static List<Option> options(Player p, List<Monster> ordered, int limit)
	{
		if (ordered.isEmpty() || limit <= 0) return List.of();
		int range = range(p);
		var result = new ArrayList<Option>();
		var hidden = new ArrayList<Monster>(SEARCHES);
		for (Monster m : ordered)
		{
			if (m.isAlikeDead() || m.getInstanceId() != p.getInstanceId()) continue;
			int radius = radius(p, m, range);
			if (direct(p, m, radius))
			{
				result.add(new Option(m, Math.max(0, p.calculateDistance3D(m) - radius), 0));
				if (result.size() >= limit) break;
			}
			else if (hidden.size() < SEARCHES && !missed(p, m, radius)) hidden.add(m);
		}
		if (!result.isEmpty()) return result;

		for (Monster m : hidden)
		{
			int radius = radius(p, m, range);
			var plan = plan(p, m, radius);
			if (plan != null)
			{
				double ideal = Math.max(0, p.calculateDistance3D(m) - radius);
				result.add(new Option(m, plan.distance, Math.max(0, plan.distance - ideal)));
			}
		}
		result.sort(Comparator.comparingDouble(Option::walk));
		return result.size() <= limit ? result : result.subList(0, limit);
	}

	private static Pair key(Player p, Monster m)
	{
		return new Pair(p.getObjectId(), m.getObjectId());
	}

	private static boolean missed(Player p, Monster m, int radius)
	{
		var saved = CACHE.get(key(p, m));
		return saved != null && saved.plan == null && (saved.search == null || !saved.search.done)
			&& saved.matches(p, m, radius, System.currentTimeMillis());
	}

	static boolean unavailable(Player p, Monster m)
	{
		var saved = CACHE.get(key(p, m));
		if (saved == null || saved.plan != null || saved.search != null) return false;
		int reach = radius(p, m, range(p));
		return saved.matches(p, m, reach, System.currentTimeMillis()) && !direct(p, m, reach);
	}

	static void forget(Player p, Monster m)
	{
		var old = CACHE.remove(key(p, m));
		if (old != null) AiPath.cancel(old.search);
	}

	static void remember(Player p, Monster m, int radius, Plan route)
	{
		save(p, m, radius, route, null);
	}

	private static void save(Player p, Monster m, int radius, Plan route, AiPath.Ticket pending)
	{
		var key = key(p, m);
		if (CACHE.size() >= MAX_CACHE && !CACHE.containsKey(key))
		{
			AiPath.cancel(pending);
			return;
		}
		var old = CACHE.put(key, new Saved(p.getInstanceId(), p.getX(), p.getY(), p.getZ(), m.getX(), m.getY(), m.getZ(),
			radius, route, pending, System.currentTimeMillis() + (route == null ? MISS_MS : PATH_MS)));
		if (old != null && old.search != pending) AiPath.cancel(old.search);
	}

	static boolean searching(Player p, Monster m, int radius)
	{
		var saved = CACHE.get(key(p, m));
		return saved != null && saved.search != null && saved.matches(p, m, radius, System.currentTimeMillis());
	}

	static boolean waiting(Player p, Monster m, int radius)
	{
		var saved = CACHE.get(key(p, m));
		return saved != null && saved.search != null && !saved.search.done && saved.matches(p, m, radius, System.currentTimeMillis());
	}

	static boolean clear(Player p, Location to)
	{
		return AiBattleRoute.clear(p.getX(), p.getY(), p.getZ(), to.getX(), to.getY(), to.getZ(), p.getInstanceId());
	}

	static Plan plan(Player p, Monster m, int radius)
	{
		if (p.getInstanceId() != m.getInstanceId() || m.isAlikeDead()) return null;
		var saved = CACHE.get(key(p, m));
		long now = System.currentTimeMillis();
		if (saved != null && saved.sameTarget(p, m, radius))
		{
			var previous = saved.plan;
			if (previous != null && previous.next != null && now < saved.expires()
				&& p.calculateDistance2D(previous.step) < 12 && Math.abs(p.getZ() - previous.step.getZ()) < 40
				&& clear(p, previous.next.step))
			{
				remember(p, m, radius, previous.next);
				return previous.next;
			}
			if (saved.matches(p, m, radius, now))
			{
				if (saved.search != null)
				{
					if (!saved.search.done) return null;
					var route = evaluate(p, m, radius, saved.search.pts);
					remember(p, m, radius, route);
					return route;
				}
				if (previous == null || p.calculateDistance2D(previous.step) >= 8 && clear(p, previous.step)) return previous;
			}
		}
		var geo = GeoEngine.getInstance();
		int x = p.getX(), y = p.getY(), z = p.getZ(), instance = p.getInstanceId();
		if (!geo.hasGeo(x, y) || !geo.hasGeo(m.getX(), m.getY())) return null;

		// A caster may only need to step sideways. The monster's cell can even be on an unreachable ledge.
		var route = radius > 200 && p.calculateDistance3D(m) < radius + 320 ? peek(p, m, radius) : null;
		if (route == null)
		{
			int tx = m.getX(), ty = m.getY(), tz = m.getZ();
			var path = PathFinding.getInstance().findPath(x, y, z, tx, ty, tz, instance, true);
			if (path == null)
			{
				// The core sizes its search by straight-line distance. A winding corridor can exceed that window.
				save(p, m, radius, null, AiPath.requestCombat(x, y, z, tx, ty, tz, instance));
				return null;
			}
			var points = new ArrayList<int[]>(path.size());
			for (var node : path) points.add(new int[]{node.getX(), node.getY(), node.getZ()});
			route = evaluate(p, m, radius, points);
		}
		remember(p, m, radius, route);
		return route;
	}

	private static Plan evaluate(Player p, Monster m, int radius, List<int[]> path)
	{
		if (path == null || path.isEmpty()) return null;
		var geo = GeoEngine.getInstance();
		int x = p.getX(), y = p.getY(), z = p.getZ(), instance = p.getInstanceId();
		var turns = new ArrayList<Location>();
		for (var node : path)
		{
			int nx = node[0], ny = node[1], nz = node[2];
			double segment = Math.hypot(nx - x, ny - y);
			if (segment < 1) continue;
			// Stop on the first leg where the attack is legal. Check every travelled segment against
			// doors, fences, extra walls and the actual floor, including the final partial segment.
			int samples = Math.max(1, (int) Math.ceil(segment / SAMPLE));
			double lowerBound = Math.max(0, Math.hypot(m.getX() - x, m.getY() - y) - radius);
			for (int i = Math.max(1, (int) Math.floor(lowerBound * samples / segment)); i <= samples; i++)
			{
				double t = (double) i / samples;
				int ax = x + (int) Math.round((nx - x) * t), ay = y + (int) Math.round((ny - y) * t);
				if (Math.hypot(ax - m.getX(), ay - m.getY()) > radius) continue;
				int az = geo.getHeight(ax, ay, z + (int) Math.round((nz - z) * t));
				if (!inReach(ax, ay, az, m, radius, instance) || !AiBattleRoute.clear(x, y, z, ax, ay, az, instance)) continue;
				var end = new Location(ax, ay, az);
				if (turns.isEmpty() && (p.calculateDistance2D(end) < 8 || !clear(p, end))) continue;
				turns.add(end);
				return chain(p.getLocation(), turns);
			}
			if (!AiBattleRoute.clear(x, y, z, nx, ny, nz, instance)) return null;
			if (!turns.isEmpty() || Math.hypot(nx - p.getX(), ny - p.getY()) >= 8)
			{
				var turn = new Location(nx, ny, nz);
				if (turns.isEmpty() && !clear(p, turn)) return null;
				turns.add(turn);
			}
			x = nx;
			y = ny;
			z = nz;
		}
		return null;
	}

	private static Plan chain(Location start, List<Location> turns)
	{
		Plan next = null;
		double left = 0;
		for (int i = turns.size() - 1; i >= 0; i--)
		{
			Location from = i == 0 ? start : turns.get(i - 1);
			Location to = turns.get(i);
			left += Math.hypot(to.getX() - from.getX(), to.getY() - from.getY());
			next = new Plan(to, left, next);
		}
		return next;
	}

	private static boolean inReach(int x, int y, int z, Monster m, int radius, int instance)
	{
		return Math.hypot(Math.hypot(x - m.getX(), y - m.getY()), z - m.getZ()) <= radius && sight(x, y, z, m, instance);
	}

	private static Plan peek(Player p, Monster m, int radius)
	{
		double angle = Math.atan2(m.getY() - p.getY(), m.getX() - p.getX());
		for (int step : new int[]{48, 96, 144, 224, 320})
		{
			if (p.calculateDistance3D(m) > radius + step) continue;
			for (int i = 0; i < 12; i++)
			{
				double a = angle + (i % 2 == 0 ? i : -i - 1) * Math.PI / 12;
				int x = p.getX() + (int) Math.round(step * Math.cos(a)), y = p.getY() + (int) Math.round(step * Math.sin(a));
				int z = GeoEngine.getInstance().getHeight(x, y, p.getZ());
				if (!inReach(x, y, z, m, radius, p.getInstanceId())) continue;
				var point = new Location(x, y, z);
				if (clear(p, point)) return new Plan(point, step, null);
			}
		}
		return null;
	}
}
