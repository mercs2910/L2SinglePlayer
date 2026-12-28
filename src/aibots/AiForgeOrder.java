package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.gameserver.aibots.AiStoreGoals.Goal;
import org.l2jmobius.gameserver.aibots.AiStoreLedger.Job;
import org.l2jmobius.gameserver.aibots.AiStoreWorkshop.Bill;
import org.l2jmobius.gameserver.aibots.AiStoreWorkshop.Formula;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.actor.Player;

/** A single attempt at a piece of gear which needs Interlude's town-only components.
 * The captain sees the net inputs (including fees), not a shopping list with intermediate costs counted twice. */
final class AiForgeOrder
{
	private static volatile Map<Integer, List<Formula>> _choices = Map.of();
	final Goal goal;
	final Formula gear;
	final Map<Integer, Integer> parts;
	final Map<Integer, Integer> fees;
	final Map<Integer, Integer> cost;
	final Map<Integer, Integer> missing = new LinkedHashMap<>();
	private final Map<Formula, Integer> make;
	private final int mp;
	private final String terms;

	private static Map<Integer, List<Formula>> choices()
	{
		final var data = RecipeData.getInstance();
		final var old = _choices;
		if (!old.isEmpty())
		{
			final var first = old.values().iterator().next().getFirst().recipe();
			if (data.getRecipeList(first.getId()) == first)
			{
				return old;
			}
		}
		final Map<Integer, List<Formula>> all = new HashMap<>();
		for (int scroll : data.getAllItemIds())
		{
			final Formula f = AiStoreWorkshop.forgeFormula(data.getRecipeByItemId(scroll));
			if (f != null)
			{
				all.computeIfAbsent(f.recipe().getItemId(), k -> new ArrayList<>()).add(f);
			}
		}
		all.values().forEach(list -> list.sort(Comparator.<Formula>comparingInt(f -> f.recipe().getSuccessRate()).reversed()
			.thenComparingInt(f -> f.recipe().getId())));
		_choices = Map.copyOf(all);
		return _choices;
	}

	/** Prefer a guaranteed scroll on hand. Otherwise target the normally obtainable variant.
	 * A newly deposited alternative must not replace a scroll already approved for a trip. */
	static void select(Map<Integer, Formula> products, Map<Integer, Integer> stock, Job approved)
	{
		choices().forEach((product, variants) ->
		{
			final boolean pinned = (approved != null) && (approved.goal() == product);
			final Formula guaranteed = products.get(product);
			if (!pinned && (guaranteed != null) && (stock.getOrDefault(guaranteed.recipe().getRecipeId(), 0) > 0))
			{
				return;
			}
			final Formula chosen = variants.stream().filter(f -> pinned ? (f.recipe().getId() == approved.type())
				: (stock.getOrDefault(f.recipe().getRecipeId(), 0) > 0)).findFirst().orElse(variants.getLast());
			products.put(product, chosen);
		});
	}

	static boolean required(Formula gear)
	{
		return gear.gear() && ((gear.recipe().getSuccessRate() < 100)
			|| gear.bill().cost().keySet().stream().anyMatch(AiStoreWorkshop::npcPart));
	}

	/** Expand only deficits. Surplus from one full batch can be reused inside this order, not by a lower priority job. */
	private static final class Allocation
	{
		final Map<Integer, Formula> products;
		final Map<Integer, Integer> left;
		final Map<Integer, Map<Integer, Integer>> prices;
		final Map<Integer, Integer> parts = new TreeMap<>();
		final Map<Formula, Integer> make = new LinkedHashMap<>();
		final Map<Integer, Integer> extra = new HashMap<>();
		final HashSet<Integer> path = new HashSet<>();
		final Map<Integer, Integer> missing = new LinkedHashMap<>();
		final Player smith;

		Allocation(Map<Integer, Formula> products, Map<Integer, Integer> left, Player smith)
		{
			this.products = products;
			this.left = left;
			this.smith = smith;
			prices = AiForge.prices();
		}

		void need(int id, int n)
		{
			final int available = left.getOrDefault(id, 0);
			final int used = Math.min(n, available);
			left.put(id, available - used);
			final int spare = extra.getOrDefault(id, 0);
			final int rest = n - used - spare;
			if (rest <= 0)
			{
				extra.put(id, -rest);
				return;
			}
			extra.remove(id);
			if (AiStoreWorkshop.npcPart(id))
			{
				final var unit = prices.get(id);
				if (unit == null)
				{
					missing.merge(id, rest, Math::addExact);
					return;
				}
				parts.merge(id, rest, Math::addExact);
				new TreeMap<>(unit).forEach((part, count) -> need(part, Math.multiplyExact(rest, count)));
				return;
			}
			final Formula sub = products.get(id);
			if ((sub == null) || sub.gear() || sub.shots() || !AiShotMarket.known(smith, sub.recipe())
				|| (path.size() >= 12) || !path.add(id))
			{
				missing.merge(id, rest, Math::addExact);
				return;
			}
			final int times = Math.ceilDiv(rest, sub.recipe().getCount());
			extra.put(id, Math.multiplyExact(times, sub.recipe().getCount()) - rest);
			sub.bill().times(times).cost().forEach(this::need);
			path.remove(id);
			make.merge(sub, times, Math::addExact);
		}
	}

	static AiForgeOrder reserve(Goal goal, Formula gear, Map<Integer, Formula> products, Map<Integer, Integer> left, Player smith)
	{
		final var allocation = new Allocation(products, left, smith);
		gear.bill().cost().forEach(allocation::need);
		final AiForgeOrder order = new AiForgeOrder(goal, gear, allocation.parts, allocation.make, AiForge.total(allocation.parts));
		order.missing.putAll(allocation.missing);
		return order;
	}

	private static void add(Map<Integer, Integer> sum, Map<Integer, Integer> items, int sign)
	{
		items.forEach((id, n) -> sum.merge(id, Math.multiplyExact(n, sign), Math::addExact));
	}

	private AiForgeOrder(Goal goal, Formula gear, Map<Integer, Integer> parts, Map<Formula, Integer> make, Map<Integer, Integer> fees)
	{
		this.goal = goal;
		this.gear = gear;
		this.parts = parts;
		this.make = make;
		this.fees = fees;
		cost = new TreeMap<>(gear.bill().cost());
		add(cost, parts, -1);
		add(cost, fees, 1);
		final Map<Integer, Integer> batches = new TreeMap<>();
		int mana = gear.bill().mp();
		for (var step : make.entrySet())
		{
			final Bill bill = step.getKey().bill().times(step.getValue());
			batches.put(step.getKey().recipe().getId(), step.getValue());
			add(cost, bill.cost(), 1);
			add(cost, bill.gain(), -1);
			mana = Math.addExact(mana, bill.mp());
		}
		mp = mana;
		cost.values().removeIf(n -> n <= 0);
		terms = AiConsole.json(List.of(gear.recipe().getId(), gear.recipe().getSuccessRate(), mp, cost, parts, new TreeMap<>(fees), batches));
	}

	private String title()
	{
		return ItemData.getInstance().getTemplate(goal.item()).getName() + " для " + goal.who().getName();
	}

	Job job(int id, Player smith)
	{
		final int by = smith.getObjectId();
		final int rate = gear.recipe().getSuccessRate();
		final String risk = rate < 100 ? " · невдача спалить матеріали" : "";
		return new Job(id, by, smith.getName(), title() + " · " + rate + "%" + risk, 1, 0, gear.recipe().getId(),
			0, 0, AiStoreWork.FORGE, 0, by, terms, goal.who().getObjectId(), goal.item());
	}

	boolean matches(Job j)
	{
		return j.forge() && (j.n() == 1) && (j.type() == gear.recipe().getId()) && terms.equals(j.terms());
	}

	Map<String, Object> quote(Player smith, AiStoreBox box, boolean approved)
	{
		final var inputs = cost.entrySet().stream().map(e -> List.of(e.getKey(), e.getValue(), box.getInventoryItemCount(e.getKey(), -1))).toList();
		final String action = (approved ? "Погоджено" : "Кузня · одна спроба") + " · " + mp + " MP";
		return Map.of("id", AiStoreWork.FORGE, "breakId", 0, "smith", smith.getObjectId(), "by", smith.getName(),
			"mp", mp, "cost", inputs, "gain", List.of(List.of(goal.item(), 1)), "action", action, "max", 1,
			"issue", approved ? "У роботі. Можна скасувати залишок." : "");
	}

	record Step(Bill bill, AiForgeOrder after, String action) {}

	/** Derive the next authorization by subtraction only. Never re-price or extend the original consent. */
	Step step(Player smith)
	{
		if (!make.isEmpty())
		{
			// Replanning can find enough stock for one branch but still need that same material for
			// another. Finish every outstanding input before starting the combined downstream batch.
			final var pendingItems = new HashSet<Integer>();
			make.keySet().forEach(f -> pendingItems.add(f.recipe().getItemId()));
			final var first = make.entrySet().stream()
				.filter(e -> e.getKey().bill().cost().keySet().stream().noneMatch(pendingItems::contains))
				.findFirst().orElseThrow();
			final Formula f = first.getKey();
			final int n = f.bill().mp() == 0 ? first.getValue() : Math.min(first.getValue(), (int) smith.getCurrentMp() / f.bill().mp());
			if (n <= 0)
			{
				return null;
			}
			final var pending = new LinkedHashMap<>(make);
			if (pending.merge(f, -n, Math::addExact) == 0)
			{
				pending.remove(f);
			}
			return new Step(f.bill().times(n), new AiForgeOrder(goal, gear, parts, pending, fees), "Виготовлено");
		}
		if (!parts.isEmpty())
		{
			return new Step(new Bill(fees, parts, 0), new AiForgeOrder(goal, gear, Map.of(), Map.of(), Map.of()), "Кузня");
		}
		return smith.getCurrentMp() < gear.bill().mp() ? null : new Step(gear.bill(), null, "Готово");
	}
}
