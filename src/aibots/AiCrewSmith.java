/*
 * Local (captain's brigade, 24.12): the dwarf smith of the crew makes shots and arrows by the real recipes - from the materials the crew has
 * gathered, the ore is bought at the merchant's price - and breaks outgrown D+ gear into crystals. Without him everybody pays the shop.
 * And the wolves the crew has earned (AiCrewWolf): summoned, fed, back on their feet.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.data.holders.RecipeHolder;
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

	/**
	 * Fills the bag of {@code to} up to {@code upTo} pieces of a shot or an arrow. Materials: whatever the crew carries, the rest bought at a
	 * merchant for the money of {@code payer}; never dearer than the ready thing in the shop.
	 * @return how many were made
	 */
	static int make(Player owner, Player smith, Player payer, Player to, int id, int upTo, long money)
	{
		final RecipeList recipe = recipe(smith, id);
		if (recipe == null)
		{
			return 0;
		}
		final List<Player> crew = AiCrew.near(owner, 2000).stream().map(AiBot::getPlayer).toList();
		int made = 0;
		long left = money;
		while (((to.getInventory().getInventoryItemCount(id, -1)) < upTo) && AiBag.roomFor(to, id) && to.getInventory().validateWeight((long) recipe.getCount() * 6))
		{
			long cost = 0;
			for (RecipeHolder r : recipe.getRecipes())
			{
				final long lack = r.getQuantity() - crew.stream().mapToLong(p -> p.getInventory().getInventoryItemCount(r.getItemId(), -1)).sum();
				final long price = lack <= 0 ? 0 : AiGearDeal.merchantPrice(r.getItemId());
				if (price < 0)
				{
					return made; // Nobody has it and no merchant sells it.
				}
				cost += price * Math.max(0, lack);
			}
			if ((cost > left) || (cost > ((long) AiSupply.price(id) * recipe.getCount())) || ((cost > 0) && !payer.reduceAdena(ItemProcessType.BUY, (int) cost, null, false)))
			{
				return made;
			}
			left -= cost;
			for (RecipeHolder r : recipe.getRecipes())
			{
				int need = r.getQuantity();
				for (Player p : crew)
				{
					final int n = Math.min(need, p.getInventory().getInventoryItemCount(r.getItemId(), -1));
					if ((n > 0) && p.destroyItemByItemId(ItemProcessType.CRAFT, r.getItemId(), n, null, false))
					{
						need -= n;
					}
				}
			}
			to.addItem(ItemProcessType.CRAFT, id, recipe.getCount(), null, false);
			made += recipe.getCount();
		}
		return made;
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
