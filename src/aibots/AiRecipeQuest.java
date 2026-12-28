package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;

/** A store shortage is a reason to run a quest, never permission to withdraw anything.
 * Only one artisan leads it. The quest script owns the drops, progress and reward. */
final class AiRecipeQuest
{
	private static final Set<Integer> OLTLIN = Set.of(5364, 5366, 6329, 6331, 6333, 6335, 6337, 6339);
	private static final Set<Integer> JEREMY = Set.of(6847, 6849, 6851);
	private static final String DELIVERY = "ArtisanRecipeDelivery";

	record Order(int owner, int quest, int scroll, int need)
	{
		boolean current(AiBot bot, Player p)
		{
			final Player captain = AiArtisans.owner(bot);
			final var party = p.getParty();
			return (captain != null) && (captain.getObjectId() == owner) && !AiSpoilTrip.active(captain)
				&& (party != null) && party.isLeader(p) && AiStoreHunt.items(captain).containsKey(scroll)
				&& (count(p, scroll) == 0) && (cargo(p) == 0);
		}

		String status(Player p)
		{
			final var q = AiData.getCraftQuest(quest);
			if (quest == AiDinnQuest.QUEST)
			{
				return "Дінн · " + count(p, AiDinnQuest.TISSUE) + "/150 · яйце " + count(p, AiDinnQuest.EGG) + "/1";
			}
			if (quest == 623)
			{
				return "Джеремі · " + count(p, 7199) + "/100 · " + count(p, 7200) + "/100 · " + count(p, 7201) + "/100";
			}
			if (q != null)
			{
				return (quest == AiRecipeCounter.QUEST ? "Руні" : "Квест №" + quest) + " · " + count(p, q.collect()) + "/" + need;
			}
			return "Доставка для Джеремі · №" + quest;
		}
	}

	private AiRecipeQuest()
	{
	}

	static boolean managed(int quest)
	{
		return switch (quest)
		{
			case 358, AiRecipeCounter.QUEST, 619, 621, 622, 623, AiDinnQuest.QUEST, 647 -> true;
			default -> false;
		};
	}

	static boolean source(int scroll)
	{
		return AiRecipeCounter.offers(scroll) || AiDinnQuest.offers(scroll) || OLTLIN.contains(scroll)
			|| JEREMY.contains(scroll) || ((scroll >= 4963) && (scroll <= 4972));
	}

	static int count(Player p, int item)
	{
		return p.getInventory().getInventoryItemCount(item, -1);
	}

	private static List<Integer> routes(int scroll)
	{
		if (AiRecipeCounter.offers(scroll))
		{
			return List.of(AiRecipeCounter.QUEST, 619);
		}
		if (AiDinnQuest.offers(scroll))
		{
			return List.of(AiDinnQuest.QUEST);
		}
		if (JEREMY.contains(scroll))
		{
			return List.of(621, 622, 623);
		}
		return OLTLIN.contains(scroll) ? List.of(358) : List.of(647);
	}

	static Order choose(Player captain, Player lead)
	{
		return choose(captain, lead, id -> true);
	}

	static Order choose(Player captain, Player lead, IntPredicate allowed)
	{
		if ((captain == null) || (lead == null) || (lead.getLevel() < 46) || (cargo(lead) > 0))
		{
			return null;
		}
		final var goals = AiStoreHunt.items(captain);
		if (goals.isEmpty())
		{
			return null;
		}
		final var team = AiArtisans.members(captain);
		for (var entry : goals.entrySet().stream().filter(e -> source(e.getKey()))
			.sorted(Map.Entry.<Integer, Integer>comparingByValue().thenComparingInt(Map.Entry::getKey)).toList())
		{
			final int scroll = entry.getKey();
			if ((count(lead, scroll) > 0) || team.stream().map(AiBot::getPlayer).anyMatch(p -> (p != null) && (count(p, scroll) > 0)))
			{
				continue; // A real scroll on its way to town is not another shopping order.
			}
			Order first = null;
			for (int id : routes(scroll))
			{
				final var plan = AiQuestPlan.get(id);
				// Dinn leaves the quest started after each exchange. The journal correctly marks
				// the quest itself non-repeatable, but his trade remains available.
				if ((plan == null) || (!plan.repeatable() && (id != AiDinnQuest.QUEST))
					|| (lead.getLevel() < plan.min()) || !allowed.test(id))
				{
					continue;
				}
				final var state = lead.getQuestState(plan.script());
				if ((state != null) && state.isCompleted())
				{
					continue;
				}
				final var q = AiData.getCraftQuest(id);
				final int need = switch (id)
				{
					case AiRecipeCounter.QUEST -> AiRecipeCounter.COST;
					case AiDinnQuest.QUEST -> AiDinnQuest.COST;
					case 621, 622 -> 5;
					default -> q == null ? 0 : q.need();
				};
				if (need <= 0)
				{
					continue;
				}
				final Order order = new Order(captain.getObjectId(), id, scroll, need);
				if ((state != null) && state.isStarted())
				{
					return order;
				}
				if ((id == AiRecipeCounter.QUEST) && (AiRecipeCounter.find(lead) == null))
				{
					continue;
				}
				if (first == null)
				{
					first = order;
				}
			}
			if (first != null)
			{
				return first;
			}
		}
		return null;
	}

	/** Snapshot before onTalk, not only before onEvent. Oltlin rewards on the first click. */
	static Map<Integer, Integer> inventory(Player p)
	{
		final Map<Integer, Integer> amounts = new java.util.HashMap<>();
		for (Item item : p.getInventory().getItems())
		{
			if (source(item.getId()))
			{
				amounts.merge(item.getId(), item.getCount(), Integer::sum);
			}
		}
		return amounts;
	}

	static boolean received(AiBot bot, Player p, Map<Integer, Integer> before)
	{
		for (var stack : inventory(p).entrySet())
		{
			final int id = stack.getKey();
			if (stack.getValue() > before.getOrDefault(id, 0))
			{
				p.getVariables().set(DELIVERY, id);
				AiNotices.event(p, "recipe", "Рецепт за квест", id);
				bot.event("quest", "За квест отримано " + p.getInventory().getItemByItemId(id).getTemplate().getName() + " · несу на склад");
				return true;
			}
		}
		return false;
	}

	static int cargo(Player p)
	{
		final int item = p == null ? 0 : p.getVariables().getInt(DELIVERY, 0);
		return (item > 0) && (count(p, item) > 0) ? item : 0;
	}

	static void deposited(Player p, int id)
	{
		if (p.getVariables().getInt(DELIVERY, 0) == id)
		{
			p.getVariables().remove(DELIVERY);
		}
	}
}
