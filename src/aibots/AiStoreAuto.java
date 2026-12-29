package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** Deposit only the surplus of a bot's own bag. No withdrawals or workshop permissions here. */
final class AiStoreAuto
{
	private static final Logger LOG = Logger.getLogger(AiStoreAuto.class.getName());
	private static final Map<Integer, Long> NEXT = new ConcurrentHashMap<>();

	private AiStoreAuto()
	{
	}

	/** Crew town visits already run on a timer. Keep failed deposits out of the same visit's sale. */
	static Set<Integer> pack(Player owner, AiBot bot, Player p)
	{
		return collect(owner, bot, p, true);
	}

	static void clanTick(AiBot bot, Player p)
	{
		final boolean artisan = AiArtisans.worker(bot);
		if ((!artisan && (p.getClan() == null)) || !p.isInsideZone(ZoneId.PEACE))
		{
			NEXT.remove(p.getObjectId());
			return;
		}
		final long now = System.currentTimeMillis();
		if (now >= NEXT.getOrDefault(p.getObjectId(), 0L))
		{
			NEXT.put(p.getObjectId(), now + 30_000L);
			if (artisan)
			{
				collect(AiArtisans.owner(bot), bot, p, true);
			}
			else
			{
				clan(bot, p);
			}
		}
	}

	static void clan(AiBot bot, Player p)
	{
		final var clan = p == null ? null : p.getClan();
		if (clan != null)
		{
			collect(World.getPlayer(clan.getLeaderId()), bot, p, false);
		}
	}

	private static boolean allowed(Player owner, AiBot bot, Player p, boolean pack)
	{
		if ((owner == null) || (owner == p) || !owner.isOnline() || (World.getPlayer(owner.getObjectId()) != owner)
			|| AiBotManager.getInstance().isBot(owner) || (p == null) || (bot == null) || (bot.getPlayer() != p)
			|| !bot.isSpawned() || (AiBotManager.getInstance().getBot(p.getName()) != bot) || (World.getPlayer(p.getObjectId()) != p)
			|| !p.isInsideZone(ZoneId.PEACE) || !AiCrewGear.free(p) || p.isInCombat() || p.isAttackingNow() || p.isCastingNow()
			|| p.isCrafting() || p.isInCrystallize() || p.isTeleporting() || (AiMeet.of(bot) != null)
			|| AiRaid.busy(bot) || AiSiege.busy(bot) || AiFestival.busy(bot))
		{
			return false;
		}
		if (pack)
		{
			return (AiArtisans.owner(bot) == owner) || (AiCompanion.serving(bot) && owner.getName().equalsIgnoreCase(AiCompanion.owner(bot)));
		}
		final var clan = p.getClan();
		return !AiCompanion.serving(bot) && (AiCompanion.owner(bot) == null) && (owner.getClan() == clan)
			&& AiStoreAccess.leads(clan, owner.getObjectId()) && (clan.getClanMember(p.getObjectId()) != null)
			&& AiClanCore.may(p, AiClanCore.ClanPart.SHARE);
	}

	private static Set<Integer> collect(Player owner, AiBot bot, Player p, boolean pack)
	{
		final Set<Integer> reserved = new HashSet<>();
		collect(owner, bot, p, pack, reserved, false);
		return reserved;
	}

	/** A confirmed artisan return only moves eligible materials, even if automatic deposits are off. */
	static boolean deliver(Player owner, AiBot bot, Player p)
	{
		return (owner != null) && (AiArtisans.owner(bot) == owner) && collect(owner, bot, p, true, new HashSet<>(), true);
	}

	private static boolean collect(Player owner, AiBot bot, Player p, boolean pack, Set<Integer> reserved, boolean delivery)
	{
		if (!allowed(owner, bot, p, pack))
		{
			return false;
		}
		try
		{
			final AiStoreBox box = AiStoreBox.of(owner.getObjectId());
			synchronized (box)
			{
				final AiStoreLedger ledger = new AiStoreLedger(owner.getObjectId());
				final int policy = delivery ? AiStoreLedger.MATERIALS : ledger.auto;
				if (policy == AiStoreLedger.OFF)
				{
					return true;
				}
				ledger.reconcile(p);
				final boolean complete = deposit(owner, bot, p, pack, box, ledger, reserved, policy, delivery);
				ledger.reconcile(p);
				ledger.save();
				return complete;
			}
		}
		catch (Exception ex)
		{
			LOG.log(Level.WARNING, "Shared store visit failed for " + p.getName(), ex);
			// Do not send potential deposits to the merchant while the ledger is unavailable.
			p.getInventory().getItems().forEach(i -> reserved.add(i.getObjectId()));
			return false;
		}
	}

	static boolean upgradeMaterial(Item item)
	{
		final int id = item.getId();
		return AiBag.isLifeStone(id) || AiBazaarBot.isEnchantScroll(item.getTemplate()) || (AiData.getCrystal(id) != null);
	}

	private static boolean deposit(Player owner, AiBot bot, Player p, boolean pack, AiStoreBox box, AiStoreLedger ledger,
		Set<Integer> reserved, int policy, boolean delivery)
	{
		boolean complete = true;
		final var profile = AiSocial.profile(p);
		final Set<Integer> wish = bot.getGoals().getWish().items();
		final boolean artisan = pack && (AiArtisans.owner(bot) == owner);
		final var sorted = artisan ? AiSocial.sortForStore(p, profile, wish) : AiSocial.sortBag(p, profile, wish);
		final var candidates = new ArrayList<>(sorted.get(AiBrain.Use.STORE));
		candidates.addAll(sorted.get(AiBrain.Use.TRADE));
		candidates.addAll(sorted.get(AiBrain.Use.SELL));
		if (policy == AiStoreLedger.ALL)
		{
			candidates.addAll(AiSocial.marketGear(p, profile, wish));
			if (pack && !artisan)
			{
				for (Item item : p.getInventory().getItems())
				{
					if ((ledger.reserved(item) > 0) && item.isEquipable() && !item.isEquipped() && !candidates.contains(item))
					{
						candidates.add(item);
					}
				}
			}
		}
		final var priority = AiStoreHunt.items(owner);
		final int goal = artisan ? AiArtisanMission.cargo(owner) : 0;
		if ((goal != 0) || !priority.isEmpty())
		{
			// A confirmed order goes first when the shared store has little space left.
			candidates.sort(Comparator.comparingInt(i -> i.getId() == goal ? -1 : priority.getOrDefault(i.getId(), Integer.MAX_VALUE)));
		}
		final Map<Integer, Integer> surplus = AiMarket.surplusOf(bot, artisan);
		final Set<Integer> promised = promised(bot, p);
		final List<AiBot> workers = pack && AiArtisans.worker(bot) ? AiArtisans.members(owner) : List.of();
		final List<Player> crew = pack ? AiCrew.crew(owner).stream().map(AiBot::getPlayer).toList() : List.of();
		final Map<Integer, Integer> ammo = (pack && !surplus.isEmpty()) ? AiCrewGear.ammoReserve(owner) : Map.of();
		if (pack)
		{
			// Even in resources-only mode, keep issued equipment out of the merchant's list.
			p.getInventory().getItems().stream().filter(i -> ledger.reserved(i) > 0).forEach(i -> reserved.add(i.getObjectId()));
		}
		Map<Integer, Integer> shortages = null;
		for (Item item : candidates.stream().distinct().toList())
		{
			final int id = item.getId();
			final int obj = item.getObjectId();
			// Only true surplus from the pack's sale/trade lists, never the keeper's own scrolls or stones.
			final boolean extra = upgradeMaterial(item);
			if (extra && (!pack || (policy != AiStoreLedger.ALL) || !priority.containsKey(id)))
			{
				continue;
			}
			final boolean material = !extra && item.isStackable() && AiClanStock.pooled(id);
			final var gear = AiData.getGear(id);
			if (!material && !extra && ((policy != AiStoreLedger.ALL) || (gear == null)))
			{
				continue;
			}
			reserved.add(obj);
			if (AiShotMarket.scroll(id) || AiArtisanRecipes.keep(bot, id) || wish.contains(id) || promised.contains(id) || AiRaid.reservedLoot(bot, item) || AiBag.expensive(id)
				|| AiCrewGearDesk.kept(item)
				|| item.isEquipped() || item.isQuestItem() || item.isHeroItem() || item.isShadowItem() || !item.isTradeable()
				|| item.isAugmented() || (item.getEnchantLevel() != 0) || item.isTimeLimitedItem())
			{
				continue;
			}
			final int n;
			if (extra)
			{
				if (AiBazaarBot.isEnchantScroll(item.getTemplate()) && AiEnchant.usableScroll(p, item))
				{
					continue;
				}
				if (shortages == null)
				{
					// The cached hunting order may predate another deposit or a roster change.
					shortages = new AiStorePlan(new AiStoreAccess(owner, owner.getObjectId()), box, ledger).upgradeNeeds();
				}
				n = Math.min(item.getCount() - ledger.reserved(item), shortages.getOrDefault(id, 0));
			}
			else if (material)
			{
				if ((policy == AiStoreLedger.MATERIALS) && "recipe".equals(AiData.getGood(id).cls()))
				{
					continue;
				}
				// The market deducts the craft plan, the Luxury Shop reserve and crystal debts.
				// It also counts the private warehouse. Only ever move what is in this bag.
				n = Math.min(item.getCount(), surplus.getOrDefault(id, 0)) - ledger.reserved(item) - ammo.getOrDefault(id, 0);
			}
			else
			{
				final boolean issued = ledger.reserved(item) > 0;
				if (!item.isEquipable() || gear.sealed() || (gear.temp() != 0) || (gear.coupon() != 0)
					|| (AiOutfit.epicRank(id) >= 0) || (AiData.bestowOf(id) != null) || AiData.isTopGear(id)
					|| AiArtisanGear.needed(workers, p, item)
					|| (issued && (!pack || artisan || !AiStoreNeeds.redundant(p, item)))
					|| (!issued && AiStoreNeeds.upgrade(p, item))
					|| (!issued && pack && (AiStoreNeeds.upgrade(owner, item) || crew.stream().anyMatch(other -> (other != p) && AiStoreNeeds.upgrade(other, item)))))
				{
					continue;
				}
				n = 1;
			}
			if (n > 0)
			{
				if (!allowed(owner, bot, p, pack) || (delivery && ((AiArtisans.owner(bot) != owner) || !AiArtisanMission.pending(owner, p)))
					|| !box.put(p, obj, n))
				{
					complete = false;
					continue;
				}
				ledger.record(p.getName() + (delivery ? " → склад · доручення · " : " → склад · авто · ") + AiStore.title(item, n));
				if (artisan && AiRecipeQuest.source(id))
				{
					AiRecipeQuest.deposited(p, id);
				}
				if (extra)
				{
					shortages.merge(id, -n, Integer::sum);
				}
				else if (material)
				{
					surplus.remove(id);
				}
			}
		}
		return complete;
	}

	/** Market listings, barter payments and outstanding farm deliveries are already spoken for. */
	static Set<Integer> promised(AiBot bot, Player p)
	{
		final Set<Integer> types = new HashSet<>(AiFarmAsk.ordersOf(bot.getName()).keySet());
		for (var lot : AiBazaar.lotsOf(p.getObjectId()))
		{
			for (var line : lot.lines.toArray(AiBazaar.Line[]::new))
			{
				if (line != null)
				{
					types.add(line.itemId);
					line.unitItems.forEach(w -> types.add(w.itemId()));
				}
			}
			lot.items.forEach(w -> types.add(w.itemId()));
		}
		return types;
	}
}
