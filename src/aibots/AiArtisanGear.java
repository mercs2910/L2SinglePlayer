package org.l2jmobius.gameserver.aibots;

import java.sql.SQLException;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.item.instance.Item;

/** The ordinary loot turn stands. Between fights, offer unworn gear to the worker it helps most. */
final class AiArtisanGear
{
	private static final Logger LOG = Logger.getLogger(AiArtisanGear.class.getName());
	private static final int NEAR = 2000;

	private AiArtisanGear()
	{
	}

	private static boolean ready(AiBot bot, Player captain, Party party)
	{
		final Player p = bot.getPlayer();
		return (p != null) && bot.isSpawned() && p.isOnline() && (p.getParty() == party) && party.containsPlayer(p)
			&& (AiArtisans.owner(bot) == captain) && !AiSpoilTrip.active(captain) && !bot.getGroup().artisanAway(System.currentTimeMillis())
			&& AiAct.canUseItems(p) && AiCrewSmith.ready(p) && (AiBazaar.busy(p) == null) && !p.isEnchanting()
			&& !p.isFishing() && !p.isInOlympiadMode() && (AiMeet.of(bot) == null)
			&& (AiCrewGearDesk.manual(p.getObjectId(), System.currentTimeMillis()) == null);
	}

	private static boolean near(Player from, Player to)
	{
		return (from.getInstanceId() == to.getInstanceId()) && (from.calculateDistance3D(to) <= NEAR);
	}

	private static boolean available(AiBot bot, Item item)
	{
		final Player p = bot.getPlayer();
		final int id = item.getId();
		final int obj = item.getObjectId();
		return item.isEquipable() && !item.isEquipped() && !item.isStackable() && (item.getCount() == 1)
			&& item.isTradeable() && !item.isQuestItem() && !item.isHeroItem() && !item.isShadowItem()
			&& !item.isAugmented() && (item.getEnchantLevel() == 0) && (item.getCustomType1() == 0) && (item.getCustomType2() == 0)
			&& (AiData.bestowOf(id) == null) && (AiOutfit.epicRank(id) < 0) && !AiBag.expensive(id)
			&& !AiCrewGearDesk.kept(item) && !AiRaid.reservedLoot(bot, item) && !bot.getGoals().getWish().items().contains(id)
			&& !AiClanStock.heldForClan(p).contains(obj) && !AiEnchantSpare.spareObjects(p).contains(obj)
			&& AiStoreBox.canPut(p, item) && !AiStoreAuto.promised(bot, p).contains(id);
	}

	private static long gain(Player p, Item item)
	{
		return AiSocial.wearable(p, item) ? AiWorth.gain(p, AiSocial.profile(p), AiData.getGear(item.getId()), item, false) : 0;
	}

	/** Protect useful items even while the future wearer is away on an errand. */
	static boolean needed(List<AiBot> workers, Player donor, Item item)
	{
		for (AiBot worker : workers)
		{
			final Player p = worker.getPlayer();
			if ((p != null) && (p != donor) && (gain(p, item) > 0))
			{
				return true;
			}
		}
		return false;
	}

	static void share(List<AiBot> party)
	{
		if (party.size() < 2)
		{
			return;
		}
		final Player captain = AiArtisans.owner(party.getFirst());
		final Player first = party.getFirst().getPlayer();
		final Party group = first == null ? null : first.getParty();
		if ((captain == null) || (group == null))
		{
			return;
		}
		final var workers = AiArtisans.members(captain).stream().filter(b -> party.contains(b) && ready(b, captain, group)).toList();
		if (workers.size() < 2)
		{
			return;
		}
		AiStoreLedger grants = null;
		for (AiBot giver : workers)
		{
			final Player from = giver.getPlayer();
			for (Item item : from.getInventory().getItems())
			{
				if (item.isEquipped() || !item.isEquipable())
				{
					continue;
				}
				final var gear = AiData.getGear(item.getId());
				if ((gear == null) || gear.sealed() || (gear.temp() != 0) || (gear.coupon() != 0) || !available(giver, item))
				{
					continue;
				}
				// Ties stay with the current owner. A hypothetical future set is not enough for a handoff.
				long best = Math.max(AiWorth.REAL - 1, gain(from, item));
				AiBot winner = null;
				for (AiBot other : workers)
				{
					final Player to = other.getPlayer();
					if ((other == giver) || !near(from, to))
					{
						continue;
					}
					final long score = gain(to, item);
					if (score > best)
					{
						best = score;
						winner = other;
					}
				}
				if (winner == null)
				{
					continue;
				}
				if (grants == null)
				{
					// Read only on a real offer. Do not acquire the store monitor under AiArtisans.sync.
					try
					{
						grants = new AiStoreLedger(captain.getObjectId());
					}
					catch (SQLException ex)
					{
						LOG.log(Level.WARNING, "Cannot verify artisan gear grants", ex);
						return;
					}
				}
				final Player to = winner.getPlayer();
				synchronized (AiBazaar.LOCK)
				{
					synchronized (item)
					{
						if (!ready(giver, captain, group) || !ready(winner, captain, group) || !near(from, to)
							|| !available(giver, item) || (grants.reserved(item) != 0) || (gain(to, item) != best)
							|| (gain(from, item) >= best) || !AiCrewSmith.handOver(from, to, item))
						{
							continue;
						}
					}
				}
				winner.equipBestNow();
				AiNotices.event(to, "info", AiCompanion.title(from.getName()) + (item.isEquipped() ? " → спорядження вдягнуто" : " → передано спорядження"), item.getId());
				LOG.info("Artisan gear " + item.getId() + " #" + item.getObjectId() + " " + from.getName() + " -> " + to.getName() + " worn=" + item.isEquipped());
				return; // Re-evaluate bags, complete sets and displaced pieces on the next pass.
			}
		}
	}
}
