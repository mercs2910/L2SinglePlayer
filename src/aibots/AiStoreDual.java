package org.l2jmobius.gameserver.aibots;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.config.FeatureConfig;
import org.l2jmobius.gameserver.data.xml.MultisellData;
import org.l2jmobius.gameserver.entity.item.enums.BodyPart;
import org.l2jmobius.gameserver.entity.item.type.WeaponType;
import org.l2jmobius.gameserver.mechanics.multisell.Entry;
import org.l2jmobius.gameserver.mechanics.multisell.Ingredient;
import org.l2jmobius.gameserver.mechanics.multisell.ListContainer;

/** Interlude duals come from blacksmith exchanges, outside RecipeData. No inventory operations here. */
final class AiStoreDual
{
	private static final Map<?, ?> LISTS = loadedLists();

	private AiStoreDual()
	{
	}

	/** As in AiMultisell, read the core's live lists. Reload replaces the entries of the same map. */
	private static Map<?, ?> loadedLists()
	{
		try
		{
			final var field = MultisellData.class.getDeclaredField("_entries");
			field.setAccessible(true);
			if (field.get(MultisellData.getInstance()) instanceof Map<?, ?> lists)
			{
				return lists;
			}
		}
		catch (ReflectiveOperationException | RuntimeException e)
		{
			Logger.getLogger(AiStoreDual.class.getName()).warning("Blacksmith exchanges unavailable: " + e);
		}
		return Map.of();
	}

	static Map<Integer, Map<Integer, Integer>> recipes(Map<Integer, Integer> stock)
	{
		final var out = new LinkedHashMap<Integer, Map<Integer, Integer>>();
		for (int id : new int[] { 1001, 1006, 1007, 311262502, 311262503 })
		{
			final int npc = switch (id)
			{
				case 1001 -> 30283;
				case 1006 -> 30678;
				case 1007 -> 30846;
				default -> 31126;
			};
			// Strict servers require the individual player's winning cabal and Seal of Gnosis.
			final boolean mammon = npc == 31126;
			if ((mammon && FeatureConfig.ALT_STRICT_SEVENSIGNS) || !(LISTS.get(id) instanceof ListContainer list)
				|| list.getMaintainEnchantment() || !list.isNpcAllowed(npc))
			{
				continue;
			}
			for (Entry entry : list.getEntries())
			{
				if (entry.getProducts().size() != 1)
				{
					continue;
				}
				final Ingredient product = entry.getProducts().getFirst();
				if (!plain(product) || (product.getItemCount() != 1) || (product.getTemplate().getItemType() != WeaponType.DUAL))
				{
					continue;
				}
				final var cost = cost(entry, mammon);
				if (!cost.isEmpty())
				{
					out.merge(product.getItemId(), cost, (a, b) -> missing(b, stock) < missing(a, stock) ? b : a);
				}
			}
		}
		return Collections.unmodifiableMap(out);
	}

	/** The original town lists charge fixed adena. Reject entries with variable taxes or preserved inputs. */
	private static boolean plain(Ingredient i)
	{
		return (i.getTemplate() != null) && (i.getItemCount() > 0) && (i.getEnchantLevel() == 0)
			&& !i.isTaxIngredient() && !i.getMaintainIngredient();
	}

	private static Map<Integer, Integer> cost(Entry entry, boolean mammon)
	{
		final Map<Integer, Integer> cost = new LinkedHashMap<>();
		int swords = 0;
		for (Ingredient part : entry.getIngredients())
		{
			if (!plain(part))
			{
				return Map.of();
			}
			if (!part.isStackable())
			{
				if ((part.getTemplate().getItemType() != WeaponType.SWORD) || (part.getTemplate().getBodyPart() != BodyPart.R_HAND))
				{
					return Map.of();
				}
				swords += part.getItemCount();
			}
			cost.merge(part.getItemId(), part.getItemCount(), Math::addExact);
		}
		if ((swords != 2) || !cost.containsKey(mammon ? 5575 : 57) || (mammon && !cost.containsKey(5126)))
		{
			return Map.of();
		}
		return Collections.unmodifiableMap(cost);
	}

	/** Fully supplied alternatives win. Compare fractional deficits so adena does not swamp blade counts. */
	private static double missing(Map<Integer, Integer> bill, Map<Integer, Integer> stock)
	{
		double total = 0;
		for (var part : bill.entrySet())
		{
			final int need = part.getValue();
			total += (double) Math.max(0, need - stock.getOrDefault(part.getKey(), 0)) / need;
		}
		return total;
	}
}
