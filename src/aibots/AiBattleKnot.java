package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.geoengine.GeoEngine;

/** The archers and the healers fight as one knot, so that a heal, a song and a dance reach everybody. */
final class AiBattleKnot
{
	/** An archer farther than {@code LOOSE} from the middle one comes back to {@code CLOSE}; in between nobody moves for it. */
	static final int LOOSE = 280, CLOSE = 110, ASIDE = 180, LIMIT = 400, HEAL = 580;
	private static final double[] TURNS = {0, .8, -.8, 1.35, -1.35};

	private AiBattleKnot() {}

	static boolean archer(Player p)
	{
		return AiTactics.role(p) == AiTactics.Role.ARCHER;
	}

	/** Index of the point with the least total way to the others. */
	static int middle(double[][] points)
	{
		int best = -1;
		double least = Double.MAX_VALUE;
		for (int i = 0; i < points.length; i++)
		{
			double sum = 0;
			for (double[] q : points) sum += Math.hypot(points[i][0] - q[0], points[i][1] - q[1]);
			if (sum < least - 1) { best = i; least = sum; }
		}
		return best;
	}

	/** The archer the others keep to: a living captain with a bow, else the middle one. */
	static Player centre(List<Player> allies)
	{
		List<Player> archers = allies.stream().filter(v -> !v.isAlikeDead() && archer(v)).toList();
		for (Player v : archers) if (!AiBotManager.getInstance().isBot(v)) return v;
		int i = middle(archers.stream().map(v -> new double[]{v.getX(), v.getY()}).toArray(double[][]::new));
		return i < 0 ? null : archers.get(i);
	}

	/** Whom this one keeps to while stepping back; the middle archer himself keeps to the nearest other one. */
	private static Player home(Player p, List<Player> allies)
	{
		Player centre = centre(allies);
		if (centre != p) return centre;
		Player near = null;
		for (Player v : allies)
			if (v != p && !v.isAlikeDead() && archer(v) && (near == null || p.calculateDistance2D(v) < p.calculateDistance2D(near))) near = v;
		return near;
	}

	/** Directions of a step back from a monster, those ending nearer to the knot first; one that would tear it is left out. */
	static double[] turns(Player p, AiBattle.View view, double dx, double dy, int step)
	{
		Player home = home(p, view.allies());
		return home == null ? TURNS : turns(home.getX() - p.getX(), home.getY() - p.getY(), dx, dy, step);
	}

	static double[] turns(double hx, double hy, double dx, double dy, int step)
	{
		double limit = Math.max(LIMIT, Math.hypot(hx, hy));
		return java.util.Arrays.stream(TURNS).boxed().filter(a -> after(hx, hy, dx, dy, step, a) <= limit)
			.sorted(java.util.Comparator.comparingDouble(a -> after(hx, hy, dx, dy, step, a))).mapToDouble(a -> a).toArray();
	}

	private static double after(double hx, double hy, double dx, double dy, int step, double angle)
	{
		return Math.hypot((dx * Math.cos(angle) - dy * Math.sin(angle)) * step - hx, (dy * Math.cos(angle) + dx * Math.sin(angle)) * step - hy);
	}

	/** Brings a strayed archer or healer back. @return {@code true} if he goes */
	static boolean gather(Player p, AiBattle.View view, Map<Player, Long> stepped, long now)
	{
		boolean bow = archer(p);
		if (!p.isInParty() || p.isMoving() || p.isMovementDisabled() || p.isCastingNow() || now < stepped.getOrDefault(p, 0L)
			|| (!bow && (!AiGroup.isSupport(p) || AiBattleLine.bard(p)))) return false;
		Player home = centre(view.allies());
		Monster main = view.focus();
		if (home == null || home == p || main == null) return false;
		// The healers stand between the archers and the tank: a heal reaches 600. While he is well they do not run after him.
		Player tank = null;
		if (!bow) for (Player v : view.allies()) if (AiGroup.isTank(v) && !v.isAlikeDead()) tank = v;
		double off = p.calculateDistance2D(home), front = tank == null ? 0 : home.calculateDistance2D(tank);
		if (bow || tank == null ? off <= LOOSE : off <= LIMIT + 50 && (tank.getCurrentHpPercent() >= 85 || p.calculateDistance2D(tank) <= HEAL || off > LIMIT - 70)) return false;
		var geo = GeoEngine.getInstance();
		int instance = p.getInstanceId(), reach = bow ? Math.max(500, p.getPhysicalAttackRange()) : 850;
		int aside = bow ? CLOSE : (int)Math.clamp(front - HEAL + 80, ASIDE, LIMIT);
		double back = tank != null && front > ASIDE ? Math.atan2(tank.getY() - home.getY(), tank.getX() - home.getX())
			: Math.atan2(p.getY() - home.getY(), p.getX() - home.getX());
		for (double turn : new double[]{0, .8, -.8, 1.6, -1.6, 2.4, -2.4})
		{
			int x = home.getX() + (int)(aside * Math.cos(back + turn)), y = home.getY() + (int)(aside * Math.sin(back + turn));
			int z = geo.getHeight(x, y, home.getZ());
			if (Math.abs(z - home.getZ()) > 80 || !AiBattleRoute.room(x, y, z, instance)
				|| Math.hypot(main.getX() - x, main.getY() - y) > reach
				|| !geo.canSeeTarget(x, y, z, main.getX(), main.getY(), main.getZ(), instance)
				|| view.allies().stream().anyMatch(v -> v != p && Math.hypot(v.getX() - x, v.getY() - y) < 45)
				|| view.threats().stream().anyMatch(m -> AiBattleRoute.keepAway(p, m) && Math.hypot(m.getX() - x, m.getY() - y) < 200)
				|| World.getFirstVisibleObjectInRange(p, Monster.class, 900, m -> AiBattle.normal(m) && m.isAggressive()
					&& !view.threats().contains(m) && Math.hypot(m.getX() - x, m.getY() - y) < 480) != null) continue;
			Location next = AiBattleRoute.clear(p.getX(), p.getY(), p.getZ(), x, y, z, instance) ? new Location(x, y, z)
				: AiBattleRoute.corner(p.getX(), p.getY(), p.getZ(), x, y, z, instance);
			if (next == null) continue;
			p.getAI().setIntentionMoveTo(next);
			stepped.put(p, now + 1700);
			return true;
		}
		return false;
	}
}
