package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.recipe.RecipeList;

/** The independent workers share physical scrolls with their assigned smith, including before the first profession. */
final class AiArtisanRecipes
{
	private static volatile Map<Integer, RecipeList> _catalog = Map.of();

	private AiArtisanRecipes()
	{
	}

	/** Interlude's material trade class includes graded ammunition. No equipment, compressed packs or shop-only scrolls. */
	private static Map<Integer, RecipeList> catalog()
	{
		final RecipeData data = RecipeData.getInstance();
		final var old = _catalog;
		if (!old.isEmpty())
		{
			final var first = old.values().iterator().next();
			if (first == data.getRecipeList(first.getId()))
			{
				return old;
			}
		}
		final Map<Integer, RecipeList> found = new HashMap<>();
		for (int id : data.getAllItemIds())
		{
			if (AiData.getFarmMobs(id).isEmpty())
			{
				continue;
			}
			final RecipeList recipe = data.getRecipeByItemId(id);
			if ((recipe != null) && recipe.isDwarvenRecipe())
			{
				final var product = AiData.getGood(recipe.getItemId());
				if (AiShotMarket.scroll(id) || ((product != null) && "material".equals(product.cls())))
				{
					found.put(id, recipe);
				}
			}
		}
		_catalog = Map.copyOf(found);
		return _catalog;
	}

	private static AiBot smithOf(AiBot bot)
	{
		final Player owner = AiArtisans.owner(bot);
		return owner == null ? null : AiArtisans.smith(owner);
	}

	/** Lock-free with respect to the party and the market. Bag sorting and automatic deposits both consult this. */
	static boolean keep(AiBot bot, int id)
	{
		if (!AiArtisans.worker(bot))
		{
			return false;
		}
		final RecipeList recipe = catalog().get(id);
		if (recipe == null)
		{
			return false;
		}
		final AiBot smith = smithOf(bot);
		final Player p = smith == null ? null : smith.getPlayer();
		return (p != null) && !p.hasRecipeList(recipe.getId());
	}

	static Map<Integer, Integer> goals(AiBot smith, List<AiBot> party)
	{
		final Player p = smith == null ? null : smith.getPlayer();
		if ((p == null) || (smithOf(smith) != smith) || (p.getDwarvenRecipeBook().size() >= p.getDwarfRecipeLimit()))
		{
			return Map.of();
		}
		final Map<Integer, Integer> goals = new HashMap<>();
		catalog().forEach((id, recipe) ->
		{
			if (!p.hasRecipeList(recipe.getId()))
			{
				goals.put(id, recipe.getLevel() - 1);
			}
		});
		// A worker on a class errand can already be carrying the only copy.
		final var owner = AiArtisans.owner(smith);
		final var workers = owner == null ? party : AiArtisans.members(owner);
		for (AiBot donor : workers)
		{
			final Player from = donor.getPlayer();
			if ((from == null) || (AiArtisans.ownerId(donor) != AiArtisans.ownerId(smith)))
			{
				continue;
			}
			for (Item item : from.getInventory().getItems())
			{
				if (goals.containsKey(item.getId()) && AiShotMarket.availableScroll(donor, from, item))
				{
					goals.remove(item.getId());
				}
			}
		}
		return goals;
	}

	private static boolean ready(Player p)
	{
		return (p != null) && p.isOnline() && p.isInParty() && AiCrewSmith.ready(p) && (AiBazaar.busy(p) == null);
	}

	private static boolean together(Player p, Player from)
	{
		return ready(from) && (p.getParty() == from.getParty()) && (p.getInstanceId() == from.getInstanceId())
			&& (from.calculateDistance3D(p) <= 2000);
	}

	/** The smith shops separately from the group. Look up the actual equipment of the assigned workers. */
	static int spiritNeeded(AiBot smith, Player p, int grade)
	{
		final var owner = AiArtisans.owner(smith);
		if ((owner == null) || (AiArtisans.smith(owner) != smith))
		{
			return 0;
		}
		final int plain = AiBrain.plainSpiritshotFor(grade);
		final int blessed = AiBrain.shotOf(true, grade);
		if ((AiShotMarket.unlisted(p, plain) > 0) || (AiShotMarket.unlisted(p, blessed) > 0))
		{
			return 0;
		}
		for (AiBot worker : AiArtisans.members(owner))
		{
			final Player mage = worker.getPlayer();
			if ((mage != null) && (AiSocial.weaponGrade(mage) == grade) && (emptyFor(p, mage) == plain))
			{
				// A normal batch costs less. A learned blessed recipe is also usable when the normal scroll is still missing.
				final var f = AiShotMarket.formulas().get(plain);
				return (f != null) && AiShotMarket.known(p, f.recipe()) ? plain : blessed;
			}
		}
		return 0;
	}

	/** One leftover shot may be too few for a weapon charge. Plain spiritshots also work until blessed ones arrive. */
	private static int emptyFor(Player smith, Player to)
	{
		final int grade = AiSocial.weaponGrade(to);
		final var profile = AiSocial.profile(to);
		final var weapon = to.getActiveWeaponItem();
		if ((grade < 1) || (profile == null) || (weapon == null))
		{
			return 0;
		}
		final int shot = AiBrain.shotFor(profile, grade);
		final int plain = AiBrain.plainSpiritshotFor(grade);
		final int charge = profile.mage() ? weapon.getSpiritShotCount() : weapon.getSoulShotCount();
		if ((charge <= 0) || (to.getInventory().getInventoryItemCount(shot, -1) >= charge)
			|| (profile.mage() && (to.getInventory().getInventoryItemCount(plain, -1) >= charge)))
		{
			return 0;
		}
		return profile.mage() && (smith.getInventory().getItemByItemId(shot) == null) ? plain : shot;
	}

	/** Split a small first batch between nearby workers on their return from town. Never take a sale, a warehouse stack or raid loot. */
	private static void shareShots(AiBot smith, Player p, List<AiBot> party)
	{
		final Map<Integer, List<AiBot>> needs = new HashMap<>();
		for (AiBot other : party)
		{
			final Player to = other.getPlayer();
			if ((to == p) || !together(p, to) || (AiArtisans.ownerId(other) != AiArtisans.ownerId(smith)))
			{
				continue;
			}
			final int shot = emptyFor(p, to);
			if ((shot > 0) && (p.getInventory().getItemByItemId(shot) != null))
			{
				needs.computeIfAbsent(shot, k -> new ArrayList<>()).add(other);
			}
		}
		for (var entry : needs.entrySet())
		{
			final int shot = entry.getKey();
			final var f = AiShotMarket.formulas().get(shot);
			if ((f == null) || !AiShotMarket.known(p, f.recipe()))
			{
				continue;
			}
			final int keep = AiBrain.shotOf(false, AiSocial.weaponGrade(p)) == shot ? 1 : 0;
			int left = entry.getValue().size() + keep;
			for (AiBot other : entry.getValue())
			{
				final Player to = other.getPlayer();
				synchronized (AiBazaar.LOCK)
				{
					final var stack = p.getInventory().getItemByItemId(shot);
					if ((stack == null) || !stack.isTradeable() || AiRaid.reservedLoot(smith, stack) || (smithOf(other) != smith)
						|| !ready(p) || !together(p, to) || (emptyFor(p, to) != shot))
					{
						continue;
					}
					final int free = Math.min(stack.getCount(), AiShotMarket.unlisted(p, shot));
					final int n = Math.min(f.recipe().getCount(), free / left--);
					if ((n <= 0) || !AiBag.roomFor(to, shot) || !to.getInventory().validateWeight((long) n * stack.getTemplate().getWeight())
						|| (AiSocial.handOverStack(p, to, shot, n) <= 0))
					{
						continue;
					}
				}
				AiBot.refreshSupplies(to);
			}
		}
	}

	/** Early scrolls stay with the finder until the smith can read them. No warehouse withdrawals or purchases. */
	static void collect(AiBot smith, List<AiBot> party)
	{
		final Player p = smith == null ? null : smith.getPlayer();
		if ((p == null) || (smithOf(smith) != smith) || !p.hasDwarvenCraft() || !ready(p))
		{
			return;
		}
		shareShots(smith, p, party);
		final var recipes = catalog();
		for (AiBot donor : party)
		{
			final Player from = donor.getPlayer();
			if (!together(p, from) || (AiArtisans.ownerId(donor) != AiArtisans.ownerId(smith)))
			{
				continue;
			}
			for (Item item : from.getInventory().getItems())
			{
				final RecipeList recipe = recipes.get(item.getId());
				if ((recipe == null) || (p.getDwarvenCraft() < recipe.getLevel()) || p.hasRecipeList(recipe.getId()))
				{
					continue;
				}
				synchronized (AiBazaar.LOCK)
				{
					if ((smithOf(donor) != smith) || !ready(p) || !together(p, from)
						|| p.hasRecipeList(recipe.getId()) || (p.getDwarvenRecipeBook().size() >= p.getDwarfRecipeLimit())
						|| !AiShotMarket.availableScroll(donor, from, item))
					{
						continue;
					}
					if ((from != p) && ((p.getInventory().getItemByItemId(item.getId()) != null)
						|| !AiCrewSmith.handOver(from, p, item)))
					{
						continue;
					}
					AiShotMarket.learnFound(smith, p, recipe);
				}
			}
		}
	}
}
