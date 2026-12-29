package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** A temporary physical party. No changes to the captain's roster, service assignments or the artisan policy.
 * Changes are serialized with pack changes and the artisan maintenance pass, in that order. */
final class AiSpoilTrip
{
	private static final Logger LOG = Logger.getLogger(AiSpoilTrip.class.getName());
	private static final Map<Integer, Trip> TRIPS = new ConcurrentHashMap<>();
	private static final Map<AiBot, Trip> ASSIGNED = new ConcurrentHashMap<>();
	private record Trip(Player captain, List<AiBot> workers, List<AiBot> crew, AiBot guest, String picker)
	{
		boolean inField(AiBot bot)
		{
			return (bot == guest) || workers.contains(bot);
		}
	}

	private AiSpoilTrip()
	{
	}

	static boolean active(Player captain)
	{
		final Trip trip = captain == null ? null : TRIPS.get(captain.getObjectId());
		return (trip != null) && (trip.captain == captain);
	}

	static int workerLimit(Player captain)
	{
		final Trip trip = TRIPS.get(captain.getObjectId());
		return (trip != null) && (trip.captain == captain) ? trip.workers.size() : 0;
	}

	static boolean traveling(AiBot bot)
	{
		final Trip trip = bot == null ? null : ASSIGNED.get(bot);
		return (trip != null) && trip.inField(bot);
	}

	static boolean held(AiBot bot)
	{
		final Trip trip = bot == null ? null : ASSIGNED.get(bot);
		return (trip != null) && !trip.inField(bot);
	}

	static boolean follows(AiBot bot, Player captain)
	{
		final Trip trip = bot == null ? null : ASSIGNED.get(bot);
		if ((trip == null) || (trip.captain != captain) || !trip.inField(bot)) return false;
		final Player player = bot.getPlayer();
		final var party = captain.getParty();
		return (player != null) && (party != null) && party.isLeader(captain) && (player.getParty() == party);
	}

	private static boolean damageDealer(Player owner, AiBot bot)
	{
		final Player p = bot.getPlayer();
		if ((p == null) || !bot.isSpawned() || !AiCompanion.serving(bot) || !owner.getName().equalsIgnoreCase(AiCompanion.owner(bot)))
		{
			return false;
		}
		final int calling = AiCrewPack.calling(bot.getName());
		final int profession = calling > 0 ? calling : AiOutfit.classKey(AiSocial.gearChain(p));
		return !AiStoreGoals.support(AiSocial.profile(p).role(), profession) && switch (AiCrewTactics.part(profession))
		{
			case BOW, MELEE, DAGGER, MAGE, SUMMON -> true;
			default -> false;
		};
	}

	static Map<String, Object> describe(Player owner)
	{
		final Trip trip = TRIPS.get(owner.getObjectId());
		final Player guest = (trip == null) || (trip.guest == null) ? null : trip.guest.getPlayer();
		final List<Object> choices = new ArrayList<>();
		for (AiBot bot : AiCrew.crew(owner))
		{
			if (damageDealer(owner, bot))
			{
				final Player p = bot.getPlayer();
				choices.add(List.of(p.getObjectId(), AiCompanion.title(p.getName()), p.getLevel()));
			}
		}
		return Map.of("active", active(owner), "dd", guest == null ? 0 : guest.getObjectId(), "choices", choices);
	}

	private static boolean busy(Player p)
	{
		return (p == null) || !p.isOnline() || (AiCrew.busy(p) != null) || p.isInCombat() || p.isAttackingNow()
			|| p.isCastingNow() || p.isTeleporting() || p.isProcessingTransaction() || p.isCrafting()
			|| (p.getActiveTradeList() != null) || p.isInCrystallize() || p.isFishing();
	}

	private static boolean fighting(AiBot bot)
	{
		final Player p = bot.getPlayer();
		return (p != null) && (p.isInCombat() || p.isAttackingNow() || bot.isUnderAttack());
	}

	private static boolean aloneWith(Player owner, List<AiBot> bots)
	{
		final var party = owner.getParty();
		return (party == null) || (party.isLeader(owner) && party.getMembers().stream()
			.allMatch(p -> (p == owner) || bots.stream().anyMatch(b -> b.getPlayer() == p)));
	}

	private static boolean workersBusy(List<AiBot> workers)
	{
		final long now = System.currentTimeMillis();
		for (AiBot bot : workers)
		{
			final Player player = bot.getPlayer();
			if (busy(player) || bot.isUnderAttack() || AiForgeTrip.traveling(bot, now)
				|| AiRaid.busy(bot) || AiSiege.busy(bot) || AiFestival.busy(bot)) return true;
			final var party = player.getParty();
			if ((party != null) && party.getMembers().stream().anyMatch(p -> workers.stream().noneMatch(w -> w.getPlayer() == p))) return true;
		}
		return false;
	}

	static String change(Player owner, int dd)
	{
		synchronized (AiCrewPack.class)
		{
			synchronized (AiArtisans.class)
			{
				if (busy(owner) || !owner.isInsideZone(ZoneId.PEACE))
				{
					return "Збери або відпусти групу в мирній зоні після бою.";
				}
				final Trip current = TRIPS.get(owner.getObjectId());
				if (dd == -1)
				{
					if ((current == null) || (current.captain != owner))
					{
						return "Похід уже завершено.";
					}
					if (current.workers.stream().anyMatch(AiSpoilTrip::fighting) || ((current.guest != null) && fighting(current.guest)))
					{
						return "Дочекайся завершення бою ремісників.";
					}
					finish(current, true);
					final String message = "Похід завершено. Групи повернулися до свого складу.";
					AiArtisanLog.event(owner, "work", message);
					return message;
				}
				final var team = AiCrew.team(owner);
				if ((dd < 0) || (current != null) || (team.trip != null) || (team.campUntil > 0) || AiCrewRivals.fight(owner))
				{
					return "Спершу заверши поточний похід, привал або поєдинок.";
				}
				if (team.auto)
				{
					return "Перед спойлом вимкни автобій загону.";
				}
				final var crew = List.copyOf(AiCrew.crew(owner));
				final var guest = crew.stream().filter(b -> (b.getPlayer().getObjectId() == dd) && damageDealer(owner, b)).findFirst().orElse(null);
				if ((dd > 0) && (guest == null))
				{
					return "Обери доступного бійця зі свого загону.";
				}
				if (!aloneWith(owner, crew))
				{
					return "Потрібна власна група без сторонніх учасників.";
				}
				for (AiBot bot : crew)
				{
					final Player p = bot.getPlayer();
					if (busy(p) || !p.isInsideZone(ZoneId.PEACE) || (p.isInParty() && (p.getParty() != owner.getParty())))
					{
						return "Збери основний загін у мирній зоні. Зараз зайнятий " + AiCompanion.title(bot.getName()) + ".";
					}
				}
				// Reserve the captain's seat and the optional guest's seat. Do not dismiss a busy reserve.
				if (workersBusy(AiArtisans.members(owner, true)))
				{
					return "Ремісники ще зайняті. Спробуй після бою або справ у місті.";
				}
				final var workers = AiArtisans.forTrip(owner, AiArtisans.MAX - (guest == null ? 1 : 2));
				if (workers.isEmpty() || workersBusy(workers))
				{
					AiArtisans.sync(owner);
					return "Ремісники ще зайняті. Спробуй після бою або справ у місті.";
				}
				final Trip trip = new Trip(owner, workers, crew, guest, AiCompanion.picker(owner.getName()));
				TRIPS.put(owner.getObjectId(), trip);
				crew.forEach(b -> ASSIGNED.put(b, trip));
				workers.forEach(b -> ASSIGNED.put(b, trip));
				try
				{
					AiCompanion.setPack(owner.getName(), "");
					for (AiBot bot : crew)
					{
						AiCompanion.onCommand(bot);
						stop(bot);
						if (bot != guest)
						{
							bot.leaveParty();
							bot.getGoals().setMode(AiGoals.Mode.STAY, owner.getName());
						}
					}
					if (guest != null)
					{
						follow(guest, owner, false);
					}
					workers.forEach(AiBot::leaveParty);
					for (AiBot bot : workers)
					{
						stop(bot);
						follow(bot, owner, true);
					}
					AiArtisanLog.event(owner, "work", "Похід із капітаном · ремісників " + workers.size());
					return "Групу зібрано. Обирай ціль для спойлу.";
				}
				catch (RuntimeException e)
				{
					LOG.log(Level.WARNING, "Cannot form artisan outing", e);
					finish(trip, true);
					return "Не вдалося зібрати групу. Попередній склад відновлено.";
				}
			}
		}
	}

	private static void stop(AiBot bot)
	{
		bot.setHunting(false);
		bot.halt();
		AiPull.stop(bot);
		bot.getGoals().setPlan(List.of());
	}

	private static void follow(AiBot bot, Player owner, boolean artisan)
	{
		final Player p = bot.getPlayer();
		if (!p.isInParty())
		{
			AiSocial.acceptPartyInvite(p, owner);
		}
		if (!p.isInParty() || (p.getParty() != owner.getParty()))
		{
			throw new IllegalStateException("Party invite failed for " + bot.getName());
		}
		if (artisan)
		{
			bot.getGroup().startContract(p, System.currentTimeMillis());
		}
		if (owner.isSpawned() && (p.calculateDistance3D(owner) > 500))
		{
			AiBot.teleport(p, new Location(owner.getX(), owner.getY(), owner.getZ()));
		}
		bot.getGoals().setMode(AiGoals.Mode.ASSIST, owner.getName());
	}

	/** A manual disband or an unexpected outsider ends the outing. Never pull a new party apart. */
	static boolean maintain(Player owner)
	{
		final Trip trip = TRIPS.get(owner.getObjectId());
		if (trip == null)
		{
			return false;
		}
		final var party = owner.getParty();
		if ((owner != trip.captain) || (party == null) || !party.isLeader(owner)
			|| (party.getMemberCount() != trip.workers.size() + (trip.guest == null ? 1 : 2))
			|| trip.workers.stream().anyMatch(b -> !b.isSpawned() || !party.containsPlayer(b.getPlayer()))
			|| ((trip.guest != null) && (!trip.guest.isSpawned() || !party.containsPlayer(trip.guest.getPlayer()))))
		{
			finish(trip, false);
			if ((owner == trip.captain) && owner.isOnline())
			{
				AiArtisanLog.event(owner, "work", "Склад групи змінився. Спільний похід завершено.");
			}
			return false;
		}
		return true;
	}

	private static void finish(Trip trip, boolean regroup)
	{
		final Player owner = trip.captain;
		TRIPS.remove(owner.getObjectId(), trip);
		trip.workers.forEach(b -> ASSIGNED.remove(b, trip));
		trip.crew.forEach(b -> ASSIGNED.remove(b, trip));
		if ((trip.guest != null) && trip.guest.isSpawned())
		{
			trip.guest.getGroup().endSpoilTrip();
		}
		for (AiBot bot : trip.workers)
		{
			if (bot.isSpawned())
			{
				bot.leaveParty();
				bot.getGroup().endSpoilTrip();
				bot.getGoals().setMode(AiGoals.Mode.HUNT, null);
			}
		}
		final boolean online = owner.isOnline() && (World.getPlayer(owner.getObjectId()) == owner);
		if (!online)
		{
			// Do not leave the captain's temporary STAY as a persistent waiting order after a disconnect.
			for (AiBot bot : trip.crew)
			{
				if (bot.isSpawned() && owner.getName().equalsIgnoreCase(AiCompanion.owner(bot)))
				{
					bot.getGoals().setMode(AiGoals.Mode.HUNT, null);
				}
			}
			return;
		}
		if (aloneWith(owner, trip.crew))
		{
			for (AiBot bot : trip.crew)
			{
				if (bot.isSpawned() && (AiCrew.captain(bot) == owner))
				{
					if (regroup && owner.isSpawned() && (bot.getPlayer().calculateDistance3D(owner) > 500))
					{
						AiBot.teleport(bot.getPlayer(), new Location(owner.getX(), owner.getY(), owner.getZ()));
					}
					AiCrew.gather(owner, bot);
				}
			}
			AiCompanion.setPack(owner.getName(), trip.picker == null ? "" : trip.picker);
		}
		if (regroup)
		{
			AiArtisans.sync(owner);
		}
	}

	static void departures()
	{
		for (Trip trip : TRIPS.values())
		{
			if (!trip.captain.isOnline() || (World.getPlayer(trip.captain.getObjectId()) != trip.captain))
			{
				finish(trip, false);
			}
		}
	}

	static void clear()
	{
		TRIPS.clear();
		ASSIGNED.clear();
	}
}
