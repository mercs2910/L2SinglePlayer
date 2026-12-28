package org.l2jmobius.gameserver.aibots;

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

	/** Early scrolls stay with the finder until the smith can read them. No warehouse withdrawals or purchases. */
	static void collect(AiBot smith, List<AiBot> party)
	{
		final Player p = smith == null ? null : smith.getPlayer();
		if ((p == null) || (smithOf(smith) != smith) || !p.hasDwarvenCraft() || !ready(p))
		{
			return;
		}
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
