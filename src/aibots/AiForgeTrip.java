package org.l2jmobius.gameserver.aibots;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;

/** A short-lived movement order, never a permission to spend. The store rechecks the saved approval at the counter. */
final class AiForgeTrip
{
	private static final Map<Integer, AiForgeTrip> TRIPS = new ConcurrentHashMap<>();
	private static final long LEASE = 90_000L;
	private static final long ATTEMPT = 10 * 60_000L;
	private static final int APPROACH = 2000;
	private final int owner;
	private final int job;
	private volatile long until;
	private volatile long started;
	private long retry;
	private long nextExchange;
	private Npc target;
	private final Set<Integer> blocked = new HashSet<>();

	private AiForgeTrip(int owner, int job)
	{
		this.owner = owner;
		this.job = job;
	}

	static boolean assigned(Player captain, Player smith)
	{
		if ((captain == null) || (smith == null) || !captain.isOnline() || !smith.isOnline() || !smith.hasDwarvenCraft())
		{
			return false;
		}
		final AiBot bot = AiBotManager.getInstance().getBot(smith.getName());
		return (bot != null) && (bot.getPlayer() == smith)
			&& (((AiArtisans.owner(bot) == captain) && (AiArtisans.smith(captain) == bot))
				|| (AiCompanion.serving(bot) && captain.getName().equalsIgnoreCase(AiCompanion.owner(bot))));
	}

	/** The captain's store renews only the currently approved job. No world scans or movement under its lock. */
	static void request(Player captain, Player smith, int job)
	{
		final int owner = captain.getObjectId();
		if ((job <= 0) || !assigned(captain, smith))
		{
			cancel(owner);
			return;
		}
		final int id = smith.getObjectId();
		final long now = System.currentTimeMillis();
		revoke(owner, id, now);
		TRIPS.compute(id, (key, old) ->
		{
			final var trip = ((old != null) && (old.owner == owner) && (old.job == job) && (now < old.until)) ? old : new AiForgeTrip(owner, job);
			trip.until = now + LEASE;
			return trip;
		});
	}

	static void cancel(int owner)
	{
		revoke(owner, 0, System.currentTimeMillis());
	}

	private static void revoke(int owner, int keep, long now)
	{
		TRIPS.forEach((key, trip) ->
		{
			if ((trip.owner == owner) && (key != keep))
			{
				trip.until = 0; // The smith stops its own walk on its next tick.
			}
			if ((now >= trip.until) && ((trip.started == 0) || (World.getPlayer(key) == null)))
			{
				TRIPS.remove(key, trip);
			}
		});
	}

	static boolean traveling(AiBot bot, long now)
	{
		final Player p = bot.getPlayer();
		final var trip = p == null ? null : TRIPS.get(p.getObjectId());
		return (trip != null) && (trip.started != 0) && (now < trip.until) && (now - trip.started < ATTEMPT);
	}

	static boolean tick(AiBot bot, Player p)
	{
		final int id = p.getObjectId();
		final var trip = TRIPS.get(id);
		if (trip == null)
		{
			return false;
		}
		final long now = System.currentTimeMillis();
		final Player captain = World.getPlayer(trip.owner);
		if ((now >= trip.until) || !assigned(captain, p))
		{
			if (TRIPS.remove(id, trip))
			{
				trip.stop(bot, p);
			}
			return false;
		}
		if ((now < trip.retry) || !AiCrewSmith.ready(p) || p.isFishing() || p.isInDuel()
			|| bot.isEscaping() || bot.getHunt().isFleeing() || bot.getCombat().isGroupBusy() || AiSupplyShare.partyInDanger(bot, p)
			|| AiClanDuty.busy(bot) || AiRaid.busy(bot) || AiSiege.busy(bot) || AiFestival.busy(bot)
			|| bot.getGoals().isOnTrip() || bot.getGoals().hasStep() || AiSpoilTrip.active(captain)
			|| ((trip.started == 0) && AiArtisans.worker(bot) && bot.getGroup().artisanAway(now))
			|| bot.getQuest().professionActive() || ((bot.getQuest().forced() > 0) && !bot.getQuest().forcedOver())
			|| bot.getQuest().isPartyQuest() || bot.getQuest().artisanShotsAway(now))
		{
			return false;
		}
		return trip.advance(bot, p, captain, now);
	}

	/** Avoid interrupting a quest, combat or a new movement order that already took over. */
	private void stop(AiBot bot, Player p)
	{
		if ((started == 0) || bot.getGoals().isOnTrip() || bot.isEscaping() || !AiCrewSmith.ready(p))
		{
			return;
		}
		final var goal = bot.getMove().mapState().goal();
		if ((goal != null) && (target != null) && (goal[0] == target.getX()) && (goal[1] == target.getY()))
		{
			bot.getMove().reset();
			p.stopMove(null);
		}
	}

	/** Only the smith's ordinary tick drives the trip. A helper rejoins via AiArtisans.sync, a companion retains its orders. */
	private boolean advance(AiBot bot, Player p, Player captain, long now)
	{
		if ((target != null) && (!target.isSpawned() || target.isAlikeDead() || target.isInvisible() || (target.getInstanceId() != p.getInstanceId())))
		{
			target = null;
		}
		if (target == null)
		{
			target = find(bot, p);
		}
		if ((target == null) || ((started != 0) && (now - started >= ATTEMPT)))
		{
			stop(bot, p);
			started = 0;
			target = null;
			blocked.clear();
			retry = now + 60_000L;
			bot.event("smith", "Не знайшов дороги до кузні. Спробую пізніше.");
			return false;
		}
		if ((System.currentTimeMillis() >= until) || (TRIPS.get(p.getObjectId()) != this))
		{
			return false;
		}
		if (started == 0)
		{
			started = now;
			bot.getMove().reset();
			if (AiArtisans.worker(bot) && bot.getGroup().isManaged())
			{
				bot.getGroup().leave("до кузні", false);
			}
			bot.event("smith", "Іду до кузні · " + target.getName() + " · заявка №" + job);
		}
		bot.setHunting(false);
		bot.stand();
		if (p.isInsideRadius3D(target, Npc.INTERACTION_DISTANCE))
		{
			bot.getMove().reset();
			if (p.isMoving())
			{
				p.stopMove(null);
			}
			if (now < nextExchange)
			{
				return true;
			}
			nextExchange = now + 5000L;
			if (AiStore.atForge(captain, p, job, target))
			{
				TRIPS.remove(p.getObjectId(), this);
			}
			return true;
		}
		final String name = target.getName();
		// The journey uses a genuine scroll or a paid gatekeeper when appropriate; the last stretch uses the NPC entrance.
		final boolean failed;
		if (p.calculateDistance2D(target) > APPROACH)
		{
			failed = AiClanDuty.travel(bot, p, target.getX(), target.getY(), target.getZ(), 800, name) < 0;
		}
		else
		{
			final var result = bot.getMove().goNpc(target, Npc.INTERACTION_DISTANCE - 40, "до коваля " + name);
			// goNpc can report a two-dimensional arrival on a different floor.
			failed = (result == AiMove.Result.BLOCKED) || ((result == AiMove.Result.ARRIVED) && !p.isInsideRadius3D(target, Npc.INTERACTION_DISTANCE));
		}
		if (failed)
		{
			blocked.add(target.getObjectId());
			target = null;
		}
		return true;
	}

	private Npc find(AiBot bot, Player p)
	{
		final Set<Integer> ids = AiForge.nearbySmiths();
		if (ids.isEmpty())
		{
			return null;
		}
		final Predicate<Npc> smith = n -> ids.contains(n.getId()) && !n.isAlikeDead() && !n.isInvisible() && !blocked.contains(n.getObjectId());
		final Npc local = AiSocial.findNpc(p, APPROACH, smith);
		if (local != null)
		{
			return local;
		}
		final var candidates = AiSocial.findNpcs(p, 1_000_000, smith, ids.size());
		final var reach = AiJourney.reach(AiRoutes.field(p.getX(), p.getY(), p.getZ(), p.getLevel()), AiJourney.budget(p.getAdena() - 20_000), bot.escapeArrival());
		Npc best = null;
		double cost = Double.MAX_VALUE;
		for (Npc npc : candidates)
		{
			final var plan = AiJourney.toPoint(reach, npc.getX(), npc.getY(), npc.getZ());
			if (plan.exists() && (plan.cost() < cost))
			{
				cost = plan.cost();
				best = npc;
			}
		}
		return best;
	}
}
