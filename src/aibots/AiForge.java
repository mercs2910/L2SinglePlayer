package org.l2jmobius.gameserver.aibots;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.data.xml.MultisellData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.mechanics.multisell.Entry;
import org.l2jmobius.gameserver.mechanics.multisell.Ingredient;
import org.l2jmobius.gameserver.mechanics.multisell.ListContainer;

/** Interlude's four NPC-only materials. The store pays the whole approved bill in its own transaction. */
final class AiForge
{
	private static final int LIST = 1004;
	private static final Set<Integer> PRODUCTS = Set.of(5551, 5552, 5553, 5554);
	private static final Map<?, ?> LISTS = loadedLists();
	private static volatile Sellers _sellers;

	private record Sellers(ListContainer source, Set<Integer> ids) {}

	private AiForge()
	{
	}

	/** Like AiStoreDual, keep the core's live index, never a copy of yesterday's tariffs. */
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
			Logger.getLogger(AiForge.class.getName()).warning("Town smiths unavailable: " + e);
		}
		return Map.of();
	}

	private static ListContainer template()
	{
		return (LISTS.get(LIST) instanceof ListContainer list) && (list.getListId() == LIST) && !list.getMaintainEnchantment()
			&& !list.isNpcAllowed(-1) ? list : null;
	}

	static Set<Integer> nearbySmiths()
	{
		final var list = template();
		if (list == null)
		{
			return Set.of();
		}
		final var old = _sellers;
		if ((old != null) && (old.source() == list))
		{
			return old.ids();
		}
		final var ids = NpcData.getInstance().getTemplates(t -> list.isNpcAllowed(t.getId())).stream()
			.map(t -> t.getId()).collect(Collectors.toUnmodifiableSet());
		_sellers = new Sellers(list, ids);
		return ids;
	}

	private static boolean plain(Ingredient part)
	{
		return (part.getTemplate() != null) && part.isStackable() && (part.getItemCount() > 0) && (part.getEnchantLevel() == 0)
			&& !part.getMaintainIngredient() && !part.isTaxIngredient() && (part.getItemInfo() == null);
	}

	/** Each of these exchanges consumes three distinct materials and an adena fee for a single output. */
	private static Map<Integer, Map<Integer, Integer>> read(List<Entry> entries)
	{
		final var prices = new LinkedHashMap<Integer, Map<Integer, Integer>>();
		for (Entry entry : entries)
		{
			final int id = AiMultisell.product(entry);
			if (!PRODUCTS.contains(id))
			{
				continue;
			}
			final var product = entry.getProducts().getFirst();
			if ((entry.getProducts().size() != 1) || !plain(product) || (product.getItemCount() != 1)
				|| (entry.getTaxAmount() != 0) || prices.containsKey(id))
			{
				return Map.of();
			}
			final Map<Integer, Integer> cost = new LinkedHashMap<>();
			for (Ingredient part : entry.getIngredients())
			{
				if (!plain(part) || PRODUCTS.contains(part.getItemId()) || (cost.put(part.getItemId(), part.getItemCount()) != null))
				{
					return Map.of();
				}
			}
			if ((cost.size() != 4) || !cost.containsKey(57))
			{
				return Map.of();
			}
			prices.put(id, Map.copyOf(cost));
		}
		return prices.keySet().equals(PRODUCTS) ? Map.copyOf(prices) : Map.of();
	}

	static Map<Integer, Map<Integer, Integer>> prices()
	{
		final var list = template();
		return list == null ? Map.of() : read(list.getEntries());
	}

	private static Map<Integer, Integer> total(Map<Integer, Integer> parts, Map<Integer, Map<Integer, Integer>> prices)
	{
		final Map<Integer, Integer> sum = new LinkedHashMap<>();
		try
		{
			for (var line : parts.entrySet())
			{
				final var price = line.getKey() == null ? null : prices.get(line.getKey());
				if ((price == null) || (line.getValue() == null) || (line.getValue() <= 0))
				{
					return Map.of();
				}
				price.forEach((id, n) -> sum.merge(id, Math.multiplyExact(n, line.getValue()), Math::addExact));
			}
		}
		catch (ArithmeticException overflow)
		{
			return Map.of();
		}
		return Map.copyOf(sum);
	}

	static Map<Integer, Integer> total(Map<Integer, Integer> parts)
	{
		return total(parts, prices());
	}

	/** Open afresh at the actual counter. The owner approved exact quantities, never a price range. */
	static boolean verify(Player smith, Npc npc, Map<Integer, Integer> parts, Map<Integer, Integer> approved)
	{
		if ((smith == null) || !smith.isOnline() || !smith.isSpawned() || smith.isAlikeDead() || smith.isTeleporting()
			|| (World.getPlayer(smith.getObjectId()) != smith) || (npc == null) || !npc.isSpawned() || npc.isAlikeDead() || npc.isInvisible()
			|| (World.findObject(npc.getObjectId()) != npc) || (smith.getInstanceId() != npc.getInstanceId())
			|| !npc.isInsideRadius3D(smith, Npc.INTERACTION_DISTANCE) || AiSocial.isPrivateNpc(npc) || !nearbySmiths().contains(npc.getId())
			|| (approved == null) || approved.isEmpty() || (parts == null) || !approved.equals(total(parts)))
		{
			return false;
		}
		final var previous = smith.getMultiSell();
		smith.setMultiSell(null);
		try
		{
			return approved.equals(total(parts, read(AiMultisell.open(smith, npc, LIST, false))));
		}
		finally
		{
			smith.setMultiSell(previous);
		}
	}
}
