/*
 * Local (captain's brigade, 24.12): the dwarf smith of the crew makes shots and arrows by the real recipes - from the materials the crew has
 * gathered, the ore is bought at the merchant's price - and breaks outgrown D+ gear into crystals. Without him graded shots come from the Market.
 * And the wolves the crew has earned (AiCrewWolf): summoned, fed, back on their feet.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.data.holders.RecipeHolder;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.PetDataTable;
import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.Summon;
import org.l2jmobius.gameserver.entity.actor.instance.Pet;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.recipe.RecipeList;
import org.l2jmobius.gameserver.mechanics.skill.CommonSkill;

final class AiCrewSmith
{
	static final int WOLF_COLLAR = 2375;
	private static final int WOLF_FOOD = 2515;
	private static final int FOOD = 50;

	private AiCrewSmith()
	{
	}

	/** The best smith of the crew near the captain (a spoiler crafts too, but worse), {@code null} - none who can craft. */
	static Player near(Player owner)
	{
		return AiCrew.near(owner, 2000).stream().map(AiBot::getPlayer).filter(Player::hasDwarvenCraft).max(java.util.Comparator.comparingInt(Player::getDwarvenCraft)).orElse(null);
	}

	/** Outgrown gear of D grade and up into crystals. @return done */
	static boolean crystals(Player p, Item item)
	{
		if (!AiSocial.canCrystallize(item))
		{
			return false;
		}
		final int id = item.getTemplate().getCrystalItemId();
		final int count = item.getCrystalCount();
		return AiBag.roomFor(p, id) && p.destroyItem(ItemProcessType.DESTROY, item, null, false) && (p.addItem(ItemProcessType.CRAFT, id, count, null, false) != null);
	}

	private static RecipeList recipe(Player smith, int id)
	{
		final RecipeList recipe = java.util.Arrays.stream(RecipeData.getInstance().getAllItemIds()).mapToObj(RecipeData.getInstance()::getRecipeByItemId)
			.filter(r -> (r != null) && (r.getItemId() == id)).findFirst().orElse(null);
		return ((recipe != null) && (smith.getSkillLevel(CommonSkill.CREATE_DWARVEN.getId()) >= recipe.getLevel())) ? recipe : null;
	}

	/** A nearby packmate can hand over a learned-level scroll from their own bag. No shop or shared-store withdrawal. */
	static void collect(AiBot smithBot, List<AiBot> party)
	{
		final Player smith = smithBot.getPlayer();
		if ((smith == null) || !smith.hasDwarvenCraft() || !ready(smith))
		{
			return;
		}
		for (AiBot donor : party)
		{
			final Player from = donor.getPlayer();
			if ((from == null) || !ready(from) || (from.calculateDistance3D(smith) > 2000))
			{
				continue;
			}
			for (Item item : from.getInventory().getItems())
			{
				final int scroll = item.getId();
				if (!AiShotMarket.scroll(scroll))
				{
					continue;
				}
				final RecipeList r = RecipeData.getInstance().getRecipeByItemId(scroll);
				if ((r == null) || (smith.getDwarvenCraft() < r.getLevel()) || AiShotMarket.known(smith, r))
				{
					continue;
				}
				synchronized (AiBazaar.LOCK)
				{
					if (!AiShotMarket.availableScroll(donor, from, item) || AiShotMarket.known(smith, r))
					{
						continue;
					}
					if ((from != smith) && (AiShotMarket.unlisted(smith, scroll) == 0)
						&& !handOver(from, smith, item))
					{
						continue;
					}
					AiShotMarket.learn(smithBot, smith, r);
				}
			}
		}
	}

	static boolean handOver(Player from, Player smith, Item item)
	{
		return item.isTradeable() && AiBag.roomFor(smith, item.getId()) && smith.getInventory().validateWeight(item.getTemplate().getWeight())
			&& (from.transferItem(ItemProcessType.TRANSFER, item.getObjectId(), 1, smith.getInventory(), smith) != null);
	}

	static boolean ready(Player p)
	{
		return AiCrewGear.free(p) && !p.isTeleporting() && !p.isInCombat() && !p.isAttackingNow() && !p.isCastingNow() && !p.isCrafting() && !p.isInCrystallize();
	}

	static void reserve(Map<Integer, Integer> needs, Player smith, Player to, int id, int upTo)
	{
		final int missing = upTo - to.getInventory().getInventoryItemCount(id, -1);
		final RecipeList recipe = missing > 0 ? recipe(smith, id) : null;
		if (recipe != null)
		{
			final int crafts = AiShotKit.crafts(missing, recipe.getCount());
			for (RecipeHolder part : recipe.getRecipes())
			{
				needs.merge(part.getItemId(), crafts * part.getQuantity(), Integer::sum);
			}
		}
	}

	/** Physical contributions for a single batch. Restore them if payment or delivery fails. */
	private record Part(Player from, int id, int count)
	{
	}

	/** Shots require a learned recipe, crystals and mana. Only missing ore may be paid for at a merchant. */
	static int make(Player owner, Player smith, Player payer, Player to, int id, int upTo, long money)
	{
		// A delivery may stop early. Report its actual total once, after leaving the market lock.
		final int made = supply(owner, smith, payer, to, id, upTo, money);
		if (made > 0)
		{
			AiItemNotices.crafted(smith, id, made);
		}
		return made;
	}

	private static int supply(Player owner, Player smith, Player payer, Player to, int id, int upTo, long money)
	{
		if ((smith == null) || !ready(smith) || !ready(to) || (to.getInventory().getInventoryItemCount(id, -1) >= upTo))
		{
			return 0;
		}
		final RecipeList recipe = recipe(smith, id);
		final AiStoreWorkshop.Bill bill = AiStoreWorkshop.bill(recipe);
		if (bill == null)
		{
			return 0;
		}
		final boolean shots = AiShotTrade.craftOnly(id);
		final int start = payer.getAdena();
		if (shots && !AiShotMarket.known(smith, recipe))
		{
			final AiBot bot = AiBotManager.getInstance().getBot(smith.getName());
			if ((bot == null) || (bot.getPlayer() != smith) || !AiShotMarket.learn(bot, smith, recipe))
			{
				return 0;
			}
		}
		final List<Player> crew = AiCrew.near(owner, 2000).stream().map(AiBot::getPlayer).filter(AiCrewSmith::ready).toList();
		final long weight = (long) recipe.getCount() * ItemData.getInstance().getTemplate(id).getWeight();
		int made = 0;
		long left = Math.max(0, money - Math.max(0, start - payer.getAdena()));
		while (to.getInventory().getInventoryItemCount(id, -1) < upTo)
		{
			synchronized (AiBazaar.LOCK)
			{
				if (!AiBag.roomFor(to, id) || !to.getInventory().validateWeight(weight) || (shots && (smith.getCurrentMp() < bill.mp())))
				{
					break;
				}
				final List<Part> parts = new ArrayList<>();
				long cost = 0;
				for (var r : bill.cost().entrySet())
				{
					final int ingredient = r.getKey();
					int need = r.getValue();
					for (Player p : crew)
					{
						final int bag = p.getInventory().getInventoryItemCount(ingredient, -1);
						final int available = Math.min(bag, AiShotMarket.unlisted(p, ingredient)) - AiCrystal.owes(p.getName(), ingredient);
						final int n = Math.min(need, available);
						if (n > 0)
						{
							parts.add(new Part(p, ingredient, n));
							need -= n;
						}
						if (need == 0)
						{
							break;
						}
					}
					if (need > 0)
					{
						final long price = AiGearDeal.merchantPrice(ingredient);
						if ((price <= 0) || (shots && !AiBrain.isOre(ingredient)))
						{
							return made;
						}
						cost += price * need;
					}
				}
				final long cap = (long) (shots ? AiShotMarket.maxUnit(id) : AiSupply.price(id)) * recipe.getCount();
				if ((cost > left) || (cost > cap) || (cost > payer.getAdena()) || !deliver(parts, payer, (int) cost, to, recipe))
				{
					return made;
				}
				if (shots && (bill.mp() > 0))
				{
					smith.reduceCurrentMp(bill.mp());
				}
				left -= cost;
				made += recipe.getCount();
			}
		}
		return made;
	}

	private static boolean deliver(List<Part> parts, Player payer, int cost, Player to, RecipeList r)
	{
		if ((cost > 0) && !payer.reduceAdena(ItemProcessType.BUY, cost, null, false))
		{
			return false;
		}
		boolean done = false;
		int taken = 0;
		try
		{
			for (Part part : parts)
			{
				if (!part.from().destroyItemByItemId(ItemProcessType.CRAFT, part.id(), part.count(), null, false))
				{
					return false;
				}
				taken++;
			}
			done = to.addItem(ItemProcessType.CRAFT, r.getItemId(), r.getCount(), null, false) != null;
			return done;
		}
		finally
		{
			if (!done)
			{
				for (int i = 0; i < taken; i++)
				{
					final Part part = parts.get(i);
					part.from().addItem(ItemProcessType.CRAFT, part.id(), part.count(), null, false);
				}
				if (cost > 0)
				{
					payer.addAdena(ItemProcessType.BUY, cost, null, false);
				}
			}
		}
	}

	// ---------------------------------------------------------------- the wolf

	/** Whoever has earned a wolf (AiCrewWolf) keeps it at his side: AiCrewPack.tick, out of a fight. */
	static void wolf(Player p)
	{
		final Item collar = p.getInventory().getItemByItemId(WOLF_COLLAR);
		if ((collar == null) || (p.getLevel() < AiCrewWolf.LEVEL) || p.isCastingNow() || p.isAttackingNow() || p.isMounted())
		{
			return;
		}
		final Summon out = p.getSummon();
		if (out == null)
		{
			call(p, collar);
		}
		else if (out instanceof Pet pet)
		{
			if (pet.isDead())
			{
				pet.doRevive();
				pet.setCurrentHp(pet.getMaxHp() * 0.5);
			}
			else if (pet.isHungry() && p.destroyItemByItemId(ItemProcessType.FEE, WOLF_FOOD, 1, null, false))
			{
				pet.setCurrentFed(pet.getMaxFed());
			}
			if (p.calculateDistance3D(pet) > 2000)
			{
				pet.followOwner();
			}
		}
	}

	/** As the core's SummonPet does it for a player with a client. */
	private static void call(Player p, Item collar)
	{
		final Pet pet = Pet.spawnPet(NpcData.getInstance().getTemplate(PetDataTable.getInstance().getPetDataByItemId(WOLF_COLLAR).getNpcId()), p, collar);
		if (pet == null)
		{
			return;
		}
		if (!pet.isRespawned())
		{
			pet.fullRestore();
			pet.getStat().setExp(pet.getExpForThisLevel());
			pet.setCurrentFed(pet.getMaxFed());
		}
		pet.setRunning();
		if (!pet.isRespawned())
		{
			pet.storeMe();
		}
		collar.setEnchantLevel(pet.getLevel());
		p.setPet(pet);
		pet.spawnMe(p.getX() + 50, p.getY() + 50, p.getZ());
		pet.startFeed();
		pet.setFollowStatus(true);
		pet.broadcastStatusUpdate();
	}

	/** Food for the wolf and what the skills of a summoner or a buffer burn, for his own adena, in a town. */
	static void supplies(Player p)
	{
		final java.util.Map<Integer, Integer> want = new java.util.HashMap<>();
		if (p.getInventory().getItemByItemId(WOLF_COLLAR) != null)
		{
			want.put(WOLF_FOOD, FOOD);
		}
		AiSocial.reagents(p).forEach((id, use) -> want.put(id, (int) Math.ceil(use.perHour())));
		for (var e : new ArrayList<>(want.entrySet()))
		{
			final int price = AiSupply.price(e.getKey());
			final int n = (int) Math.min(e.getValue() - p.getInventory().getInventoryItemCount(e.getKey(), -1), (p.getAdena() / 4) / price);
			if (n > 0)
			{
				AiSocial.buyFromNpc(p, e.getKey(), n, price, null);
			}
		}
	}
}
