package org.l2jmobius.gameserver.aibots;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.aibots.AiStoreGoals.Goal;
import org.l2jmobius.gameserver.aibots.AiStoreLedger.Job;
import org.l2jmobius.gameserver.aibots.AiStoreWorkshop.Formula;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;

/** A fresh allocation of this captain's stock, in equipment priority order.
 * Only suggestions are persisted. Manual actions always remain the captain's choice. */
final class AiStorePlan
{
	private final Player smith;
	private final Map<Integer, Formula> products;
	private final Map<Integer, Integer> left = new HashMap<>();
	private final Map<Integer, Integer> hunt = new LinkedHashMap<>();
	private final Map<Integer, ArrayDeque<Item>> equipment = new HashMap<>();
	private final List<Row> rows = new ArrayList<>();
	private final AiStoreLedger ledger;
	private Row next;

	private record Step(int recipe, int item, int batches) {}

	private static final class Row
	{
		final Goal goal;
		final List<List<Integer>> cost = new ArrayList<>();
		final Map<Integer, Integer> gather = new LinkedHashMap<>();
		Item owned;
		Step step;
		boolean blocked;
		String state = "Збираємо матеріали";

		Row(Goal goal)
		{
			this.goal = goal;
		}

		boolean matches(Job j, Player smith)
		{
			return (j.recipient() == goal.who().getObjectId()) && (j.goal() == goal.item()) && (step != null)
				&& (j.recipe() == step.recipe()) && (j.smith() == smith.getObjectId()) && (j.n() == step.batches());
		}

		String proposal()
		{
			final String name = ItemData.getInstance().getTemplate(goal.item()).getName();
			final String target = name + " для " + goal.who().getName();
			return step.item() == goal.item() ? "Можу виготовити " + target + "."
				: "Можу виготовити " + ItemData.getInstance().getTemplate(step.item()).getName() + ". Мета — " + target + ".";
		}
	}

	AiStorePlan(AiStoreAccess access, AiStoreBox box, AiStoreLedger ledger)
	{
		this.ledger = ledger;
		final var pack = List.copyOf(access.pack.values());
		final var bots = AiBotManager.getInstance();
		smith = access.workers().stream().filter(p -> bots.isBot(p) && p.isOnline() && p.hasDwarvenCraft()
			&& (access.pack.containsKey(p.getObjectId()) || (AiCompanion.owner(p.getName()) == null)))
			.max(Comparator.comparingInt(Player::getDwarvenCraft).thenComparingInt(p -> access.pack.containsKey(p.getObjectId()) ? 1 : 0)
				.thenComparingInt(p -> -p.getObjectId())).orElse(null);
		// An archer pack may only have a spoiler. Keep the shopping list when the smith is on the bench.
		products = AiStoreWorkshop.products();
		for (Item item : box.getItems())
		{
			if (item.isStackable())
			{
				left.put(item.getId(), item.getCount());
			}
			else if (item.isEquipable() && !ledger.scrap.containsKey(item.getObjectId()))
			{
				equipment.computeIfAbsent(item.getId(), k -> new ArrayDeque<>()).add(item);
			}
		}
		final Map<Integer, Integer> copiesLeft = new HashMap<>();
		equipment.forEach((id, items) -> copiesLeft.put(id, items.size()));
		final Set<Integer> ready = new HashSet<>();
		final Set<Integer> skilled = new HashSet<>();
		products.forEach((id, f) ->
		{
			if (f.gear() && canMake(f))
			{
				skilled.add(id);
				if (f.bill().maximum(left, Integer.MAX_VALUE, true) > 0)
				{
					ready.add(id);
				}
			}
		});
		for (Goal goal : AiStoreGoals.goals(pack, products.keySet(), copiesLeft, ready, skilled))
		{
			final Row row = new Row(goal);
			rows.add(row);
			final var copies = equipment.get(goal.item());
			final Formula f = products.get(goal.item());
			if ((copies != null) && !copies.isEmpty())
			{
				row.owned = copies.removeFirst();
				row.state = "Є на складі · можна видати";
				continue;
			}
			if (f == null)
			{
				row.state = "Немає доступного рецепта";
				continue;
			}
			allocate(row, f, 1, new HashSet<>());
			if (!canMake(f))
			{
				row.state = "Потрібен коваль · ремесло " + f.recipe().getLevel();
				row.step = null;
			}
			else if (row.step != null)
			{
				row.state = row.step.item() == goal.item() ? "Матеріали зібрано" : "Спочатку виготовимо складник";
				if (copies != null)
				{
					// Workshop disallows duplicate gear while a copy is still on the shelf.
					row.state = "Спершу видай готову річ";
					row.step = null;
				}
				else if (ledger.snoozed.getOrDefault("craft/" + row.step.recipe() + "/0", 0L) > System.currentTimeMillis())
				{
					row.state = "Пропозицію відкладено";
					row.step = null;
				}
				else if ((next == null) || ((next.goal.tier() == goal.tier()) && (next.step.item() != next.goal.item()) && (row.step.item() == goal.item())))
				{
					next = row;
				}
			}
		}
	}

	private boolean canMake(Formula f)
	{
		return (smith != null) && ((f.recipe().isDwarvenRecipe() ? smith.getDwarvenCraft() : smith.getCommonCraft()) >= f.recipe().getLevel());
	}

	/** Reserve the direct bill first, then expand only the missing quantities.
	 * An ingredient made in the future is never counted as available for approval. */
	private void allocate(Row row, Formula formula, int batches, Set<Integer> path)
	{
		final int product = formula.recipe().getItemId();
		final boolean root = path.isEmpty();
		path.add(product);
		final Map<Integer, Integer> shortage = new LinkedHashMap<>();
		final var bill = formula.bill();
		int possible = batches;
		for (var part : bill.cost().entrySet())
		{
			final int id = part.getKey();
			final int need = Math.multiplyExact(part.getValue(), batches);
			final int have = left.getOrDefault(id, 0);
			final int used = Math.min(need, have);
			left.put(id, have - used);
			possible = Math.min(possible, used / part.getValue());
			if (root)
			{
				row.cost.add(List.of(id, need, used));
			}
			if (used < need)
			{
				shortage.put(id, need - used);
				hunt.putIfAbsent(id, hunt.size() + 1);
			}
		}
		if ((possible > 0) && (row.step == null) && canMake(formula))
		{
			final int max = bill.mp() > 0 ? Math.max(1, (int) smith.getCurrentMp() / bill.mp()) : possible;
			int amount = Math.min(max, possible);
			for (Job job : ledger.jobs.values())
			{
				if ((job.recipient() == row.goal.who().getObjectId()) && (job.goal() == row.goal.item())
					&& (job.recipe() == formula.recipe().getId()) && (job.n() <= possible))
				{
					amount = job.n(); // Regenerating MP must not silently change a pending order.
					break;
				}
			}
			row.step = new Step(formula.recipe().getId(), product, amount);
		}
		for (var missing : shortage.entrySet())
		{
			final int id = missing.getKey();
			final Formula sub = products.get(id);
			if ((sub == null) || sub.gear() || path.contains(id) || (path.size() >= 12))
			{
				row.gather.merge(id, missing.getValue(), Math::addExact);
			}
			else
			{
				allocate(row, sub, Math.ceilDiv(missing.getValue(), sub.recipe().getCount()), path);
			}
		}
		path.remove(product);
	}

	boolean current(Job job)
	{
		if (job.object() > 0)
		{
			return rows.stream().anyMatch(r -> (r.owned != null) && (r.owned.getObjectId() == job.object())
				&& (r.goal.item() == job.goal()) && (r.goal.who().getObjectId() == job.recipient()));
		}
		return (next != null) && next.matches(job, smith);
	}

	/** A single proposed workshop step. Never change an existing ticket's recipe or recipient. */
	void propose(AiStoreAccess access, AiStoreBox box)
	{
		AiStoreHunt.update(access.actor, ledger.auto == AiStoreLedger.OFF ? Map.of() : hunt);
		for (Job job : List.copyOf(ledger.jobs.values()))
		{
			if ((job.goal() > 0) && !current(job))
			{
				ledger.retire(job);
			}
		}
		if (next == null)
		{
			return;
		}
		final Step step = next.step;
		final int by = smith.getObjectId();
		final var quote = AiStoreWorkshop.quote(box, access.workers(), ledger.scrap.keySet(), step.recipe(), step.batches(), 0, by);
		if (!"".equals(quote.get("issue")))
		{
			next.blocked = true;
			next.state = (String) quote.get("issue");
			return;
		}
		final Job job = new Job(ledger.next(), by, smith.getName(), next.proposal(), step.batches(), 0, 0, 0, 0, step.recipe(), 0,
			by, AiStore.terms(quote), next.goal.who().getObjectId(), next.goal.item());
		if (ledger.add(job, true))
		{
			ledger.record("№" + job.id() + " · " + smith.getName() + " · " + job.reason());
		}
		else if (pending() == null)
		{
			next.blocked = true;
			next.state = "Перевір чергу заявок";
		}
	}

	/** Request one exact ready piece per bot. The owner still decides whether to hand it over. */
	void requestGear(int owner)
	{
		final Set<Integer> asked = new HashSet<>();
		final Set<Integer> claimed = new HashSet<>();
		for (Job j : ledger.jobs.values())
		{
			if (j.object() > 0)
			{
				asked.add(j.who());
				claimed.add(j.object());
			}
		}
		for (Row row : rows)
		{
			final Player p = row.goal.who();
			final int id = p.getObjectId();
			final Item item = row.owned;
			if ((item != null) && (id != owner) && !claimed.contains(item.getObjectId()) && asked.add(id))
			{
				ledger.add(new Job(ledger.next(), id, p.getName(), "Потрібно для спорядження за планом коваля.", 1,
					item.getObjectId(), item.getId(), item.getEnchantLevel(), AiStore.augmentation(item), 0, 0, 0, "", id, item.getId()), true);
			}
		}
	}

	boolean assigned(Item item)
	{
		return equipment.containsKey(item.getId()) && rows.stream().anyMatch(r -> r.owned == item);
	}

	/** A suggested consumable should not consume ingredients assigned to equipment. */
	boolean spare(Map<String, Object> quote)
	{
		if (rows.isEmpty())
		{
			return true;
		}
		for (Object line : (List<?>) quote.get("cost"))
		{
			final var pair = (List<?>) line;
			final int id = (int) pair.get(0);
			if (left.containsKey(id) && (left.get(id) < (int) pair.get(1)))
			{
				return false;
			}
		}
		return true;
	}

	Map<String, Object> show()
	{
		final var data = new ArrayList<Map<String, Object>>();
		for (Row row : rows)
		{
			final Goal g = row.goal;
			final int job = ledger.jobs.values().stream().filter(j -> (row.owned != null)
				? (j.object() == row.owned.getObjectId()) && (j.who() == g.who().getObjectId())
				: row.matches(j, smith)).mapToInt(Job::id).findFirst().orElse(0);
			final String state = AiData.getGear(g.item()).sealed() ? row.state + " · печатку знімає коваль окремо" : row.state;
			data.add(Map.of("tier", g.tier(), "item", g.item(), "who", g.who().getName(), "state", state,
				"cost", row.cost, "gather", row.gather.entrySet().stream().map(e -> List.of(e.getKey(), e.getValue())).toList(),
				"step", row.step == null ? 0 : row.step.item(), "job", job, "ready", (row.step != null) && !row.blocked, "owned", row.owned != null));
		}
		final String note = smith == null ? "Збираємо матеріали. Для крафту додай коваля в загін або клан." : rows.isEmpty() ? "Доступних покращень для загону немає."
			: ledger.auto == AiStoreLedger.OFF ? "Автовнески вимкнено. Збір вручну." : "Матеріали розподілено за пріоритетом.";
		return Map.of("by", smith == null ? "" : smith.getName(), "note", note, "rows", data);
	}

	Job pending()
	{
		return (next == null) || next.blocked ? null : ledger.jobs.values().stream()
			.filter(j -> (j.object() == 0) && current(j)).findFirst().orElse(null);
	}

	Player smith()
	{
		return smith;
	}
}
