package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.ai.CreatureAI;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.network.SystemMessageId;
import org.l2jmobius.gameserver.network.serverpackets.ActionFailed;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager;

/** One mover for the client's attack, an offensive cast, the captain and offline players. */
final class AiBattleNavigation
{
	private static final Logger LOG = Logger.getLogger(AiBattleNavigation.class.getName());
	private static final int STALL_MS = 2000;
	private static final Map<Player, Walk> WALKING = new ConcurrentHashMap<>();

	private record Walk(Monster mob, int instance, Intention action, int radius, Location step,
		int tx, int ty, int tz, int x, int y, long checked, int retries)
	{
		boolean owns(Player p)
		{
			if (!p.hasAI() || p.getInstanceId() != instance || p.getAI().getIntention() != action) return false;
			return switch (action)
			{
				case ATTACK -> p.getAI().getAttackTarget() == mob;
				case CAST -> p.getAI().getCastTarget() == mob;
				case MOVE_TO -> p.getTarget() == mob && p.isAutoPlaying();
				default -> false;
			};
		}

		boolean onCourse(Player p)
		{
			return step != null && p.isMoving() && Math.abs(p.getZdestination() - step.getZ()) < 64
				&& Math.hypot(p.getXdestination() - step.getX(), p.getYdestination() - step.getY()) < 24;
		}

		boolean pending(Player p)
		{
			// An autoplay pulse must not restart the stall clock if the core rejected this step.
			return owns(p) && (step == null || onCourse(p) || !p.isMoving() && p.calculateDistance2D(step) >= 8);
		}
	}

	static void init()
	{
		try
		{
			CreatureAI.class.getField("AIBOTS_APPROACH").set(null, (BiPredicate<Creature, Integer>) AiBattleNavigation::approach);
			AutoPlayTaskManager.class.getField("AIBOTS_PICK").set(null, (BiFunction<Player, List<Monster>, Monster>) AiBattlePath::nearest);
			AutoPlayTaskManager.class.getField("AIBOTS_ADVANCE").set(null, (BiPredicate<Player, Creature>) AiBattleNavigation::advance);
		}
		catch (ReflectiveOperationException e)
		{
			LOG.warning("Combat navigation needs the H42 callbacks. Run setup 09.");
		}
	}

	static void leave(Player p)
	{
		var leg = WALKING.remove(p);
		if (leg != null && leg.step == null) AiBattlePath.forget(p, leg.mob);
	}

	private static boolean ground(Player p, Monster m)
	{
		return !p.isAlikeDead() && !p.isTeleporting() && !p.isFlying() && !p.isInVehicle() && !p.isInsideZone(ZoneId.WATER)
			&& !m.isAlikeDead() && !m.isFakePlayer() && m.isSpawned() && p.getInstanceId() == m.getInstanceId()
			&& m.isAutoAttackable(p) && p.isInsideRadius3D(m, 3000);
	}

	/** Called before Mobius shortens a move by the weapon/skill range, including when the monster is already in range. */
	private static boolean approach(Creature actor, int range)
	{
		if (!(actor instanceof Player p)) return false;
		var ai = p.getAI();
		var action = ai.getIntention();
		if (action != Intention.ATTACK && action != Intention.CAST) return false;
		boolean cast = action == Intention.CAST;
		if (!((cast ? ai.getCastTarget() : ai.getAttackTarget()) instanceof Monster m) || !ground(p, m)) return false;
		if (cast && p.getCurrentSkill() != null && p.getCurrentSkill().isShiftPressed()) return false;
		int radius = AiBattlePath.radius(p, m, range);
		if (AiBattlePath.direct(p, m, radius))
		{
			leave(p);
			return false;
		}
		if (p.isMovementDisabled() || p.getMoveSpeed() <= 0) return false;
		walk(p, m, radius, action, 0);
		return true;
	}

	/** The core would otherwise discard a hidden target every 700 ms, even on the way to a validated turn. */
	private static boolean advance(Player p, Creature target)
	{
		if (!(target instanceof Monster m) || !ground(p, m) || !p.hasAI()) return false;
		var current = WALKING.get(p);
		if (current != null && current.mob == m && current.pending(p)) return true;
		var ai = p.getAI();
		int radius = AiBattlePath.radius(p, m, AiBattlePath.range(p));
		if (AiBattlePath.direct(p, m, radius)) return false;
		if (ai.getIntention() == Intention.CAST && ai.getCastTarget() == m && p.isMoving()) return true;
		if (p.isAttackingNow() || p.isCastingNow() || p.isDisabled() || p.isMovementDisabled() || p.getMoveSpeed() <= 0) return true;
		if (p.getAutoUseSettings().getAutoActions().contains(2))
			ai.setIntentionAttack(m);
		else
			walk(p, m, radius, Intention.MOVE_TO, 0);
		return true;
	}

	private static void walk(Player p, Monster m, int radius, Intention action, int retries)
	{
		var old = WALKING.get(p);
		if (old != null && old.mob == m && old.radius == radius && old.pending(p)) return;

		var ai = p.getAI();
		var previous = ai.getIntention();
		var route = AiBattlePath.plan(p, m, radius);
		// The path search can race a click, a retreat order or a new spell, including when it fails.
		if (ai.getIntention() != previous || !ground(p, m) || p.isMovementDisabled()) return;
		if (action == Intention.MOVE_TO ? p.getTarget() != m || !p.isAutoPlaying() || p.isCastingNow()
			: previous != action || (action == Intention.ATTACK ? ai.getAttackTarget() : ai.getCastTarget()) != m) return;
		if (route == null && !AiBattlePath.searching(p, m, radius))
		{
			giveUp(p, m, radius);
			return;
		}
		// A short background search may still be in progress. Autocasters poll on their own
		// pulse. Keep a manual command intact until the existing combat clock can resume it.
		if (route == null && action == Intention.MOVE_TO) return;
		var step = route == null ? null : route.step();
		ai.stopFollow();
		if (step == null) ai.clientStopMoving(null);
		else if (action == Intention.MOVE_TO) ai.setIntentionMoveTo(step);
		else ai.moveTo(step); // Keep ATTACK/CAST. ARRIVED rechecks sight and resumes the original action.
		var leg = new Walk(m, p.getInstanceId(), action, radius, step, m.getX(), m.getY(), m.getZ(),
			p.getX(), p.getY(), System.currentTimeMillis(), retries);
		if (leg.owns(p))
		{
			var replaced = WALKING.put(p, leg);
			if (replaced != null && replaced.step == null && replaced.mob != m) AiBattlePath.forget(p, replaced.mob);
		}
	}

	private static void giveUp(Player p, Monster m, int radius)
	{
		WALKING.remove(p);
		AiBattlePath.remember(p, m, radius, null);
		p.getAI().setIntentionIdle();
		if (p.isAutoPlaying())
		{
			if (p.getTarget() == m) p.setTarget(null);
		}
		else
		{
			p.sendPacket(SystemMessageId.CANNOT_SEE_TARGET);
			p.sendPacket(ActionFailed.STATIC_PACKET);
		}
	}

	/** Called by the existing combat clock. A cancelled action is never restarted by the watchdog. */
	static void tick(long now)
	{
		for (var entry : WALKING.entrySet())
		{
			var p = entry.getKey();
			var leg = entry.getValue();
			try
			{
				check(p, leg, now);
			}
			catch (RuntimeException e)
			{
				WALKING.remove(p, leg);
				LOG.log(Level.WARNING, "Combat route recheck", e);
			}
		}
	}

	private static void check(Player p, Walk leg, long now)
	{
		var m = leg.mob;
		if (!p.isOnline() || !leg.owns(p) || !ground(p, m) || (p.isMoving() && !leg.onCourse(p)))
		{
			if (WALKING.remove(p, leg) && leg.step == null) AiBattlePath.forget(p, m);
			return;
		}
		if (p.isCastingNow() || p.isAttackingNow() || p.isMovementDisabled()) return;
		if (leg.step == null)
		{
			if (now - leg.checked < AiPath.SEARCH_WAIT_MS && AiBattlePath.waiting(p, m, leg.radius)) return;
			if (!WALKING.remove(p, leg) || !leg.owns(p)) return;
			if (AiBattlePath.direct(p, m, leg.radius)) p.getAI().notifyActionThink();
			else if (now - leg.checked >= AiPath.SEARCH_WAIT_MS) giveUp(p, m, leg.radius);
			else walk(p, m, leg.radius, leg.action, leg.retries);
			return;
		}
		if (now - leg.checked < 500) return;
		boolean changed = Math.abs(m.getZ() - leg.tz) > 64 || Math.hypot(m.getX() - leg.tx, m.getY() - leg.ty) > 96
			|| !AiBattlePath.clear(p, leg.step);
		boolean progress = Math.hypot(p.getX() - leg.x, p.getY() - leg.y) >= 12;
		if (!changed && progress && leg.onCourse(p))
		{
			WALKING.replace(p, leg, new Walk(m, leg.instance, leg.action, leg.radius, leg.step, leg.tx, leg.ty, leg.tz,
				p.getX(), p.getY(), now, 0));
			return;
		}
		if (!changed && now - leg.checked < STALL_MS) return;
		if (!WALKING.remove(p, leg) || !leg.owns(p)) return;
		if (leg.retries >= 1 && !progress)
		{
			giveUp(p, m, leg.radius);
			return;
		}
		AiBattlePath.forget(p, m);
		p.getAI().clientStopMoving(null);
		if (AiBattlePath.direct(p, m, leg.radius))
		{
			if (leg.action == Intention.MOVE_TO) p.getAI().setIntentionActive();
			else p.getAI().notifyActionThink();
		}
		else walk(p, m, leg.radius, leg.action, progress ? 0 : leg.retries + 1);
	}
}
