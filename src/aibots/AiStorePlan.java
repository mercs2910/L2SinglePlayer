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
import org.l2jmobius.gameserver.aibots.AiStoreUpgrade.Offer;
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
	private final Map<Integer, ArrayDeque<Item>> ingredients = new HashMap<>();
	private final Set<Item> allocated = new HashSet<>();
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
		AiStoreWork work;
		AiForgeOrder forge;
		Offer upgrade;
		boolean blocked;
		String state = "Збираємо матеріали";

		Row(Goal goal)
		{
			this.goal = goal;
		}

		boolean matches(Job j, Player smith)
		{
			if ((smith == null) || (j.recipient() != goal.who().getObjectId()) || (j.goal() != goal.item()) || (j.smith() != smith.getObjectId()))
			{
				return false;
			}
			if (j.forge())
			{
				return (forge != null) && forge.matches(j);
			}
			return j.service() ? (work != null) && (j.recipe() == work.operation()) && j.terms().equals(work.terms())
				: (step != null) && (j.recipe() == step.recipe()) && (j.n() == step.batches());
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
		final Job approved = ledger.jobs.get(ledger.forge);
		smith = access.workers().stream().filter(p -> bots.isBot(p) && p.isOnline() && p.hasDwarvenCraft()
			&& (access.pack.containsKey(p.getObjectId()) || (AiCompanion.owner(p.getName()) == null)))
			.max(Comparator.comparingInt((Player p) -> ((approved != null) && (approved.smith() == p.getObjectId())) ? 1 : 0)
				.thenComparingInt(p -> AiForgeTrip.assigned(access.actor, p) ? 1 : 0).thenComparingInt(Player::getDwarvenCraft)
				.thenComparingInt(p -> access.pack.containsKey(p.getObjectId()) ? 1 : 0)
				.thenComparingInt(p -> -p.getObjectId())).orElse(null);
		// An archer pack may only have a spoiler. Keep the shopping list when the smith is on the bench.
		products = AiStoreWorkshop.products();
		final var pending = new HashSet<Integer>();
		for (Job job : ledger.jobs.values())
		{
			if ((job.object() > 0) && (job.goal() == 0))
			{
				pending.add(job.object());
			}
		}
		// Life stones, crystals and swords may be separate instances of the same template.
		for (Item item : box.getItems().stream().sorted(Comparator.comparingInt(Item::getObjectId)).toList())
		{
			if (item.isEquipable() && !ledger.scrap.containsKey(item.getObjectId()))
			{
				equipment.computeIfAbsent(item.getId(), k -> new ArrayDeque<>()).add(item);
			}
			if (!ledger.scrap.containsKey(item.getObjectId()) && !pending.contains(item.getObjectId()) && AiStoreWork.plain(item))
			{
				ingredients.computeIfAbsent(item.getId(), k -> new ArrayDeque<>()).add(item);
				left.merge(item.getId(), item.getCount(), Math::addExact);
			}
		}
		AiForgeOrder.select(products, left, approved);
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
		final var duals = AiStoreDual.recipes(left);
		final var options = new HashSet<>(products.keySet());
		options.addAll(duals.keySet());
		if (smith != null)
		{
			duals.forEach((id, cost) ->
			{
				skilled.add(id);
				if (canPair(cost))
				{
					ready.add(id);
				}
			});
		}
		for (Goal goal : AiStoreGoals.goals(pack, options, copiesLeft, ready, skilled))
		{
			final Row row = new Row(goal);
			rows.add(row);
			final var copies = equipment.get(goal.item());
			final Formula f = products.get(goal.item());
			if ((copies != null) && !copies.isEmpty())
			{
				row.owned = copies.removeFirst();
				allocated.add(row.owned);
				final var plain = ingredients.get(goal.item());
				if ((plain != null) && plain.remove(row.owned))
				{
					left.merge(goal.item(), -1, Integer::sum);
				}
				row.state = "Є на складі · можна видати";
				continue;
			}
			if (duals.containsKey(goal.item()))
			{
				service(row, duals.get(goal.item()), "Обмін на дуали");
				continue;
			}
			if (f == null)
			{
				row.state = "Немає доступного рецепта";
				continue;
			}
			// A guaranteed recipe with all components on hand remains a normal workshop request.
			// Keep the original order after the smith has bought its last component.
			if (AiForgeOrder.required(f) && ((f.recipe().getSuccessRate() < 100)
				|| ((approved != null) && (approved.goal() == goal.item()) && (approved.recipient() == goal.who().getObjectId()))
				|| (f.bill().maximum(left, Integer.MAX_VALUE, true) == 0)))
			{
				forge(row, f, access.actor, approved);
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
				else if ((next == null) || ((next.goal.tier() == goal.tier()) && (next.step != null)
					&& (next.step.item() != next.goal.item()) && (row.step.item() == goal.item())))
				{
					next = row;
				}
			}
		}
		for (Player p : pack)
		{
			for (Offer offer : AiStoreUpgrade.offers(p, left))
			{
				final Row row = new Row(new Goal(6, p, offer.item().getId()));
				row.upgrade = offer;
				rows.add(row);
				service(row, offer.cost(), offer.action());
			}
		}
	}

	/** Allocate the full chain before proposing it. Never reserve an impossible NPC scroll or hunt adena. */
	private void forge(Row row, Formula f, Player owner, Job approved)
	{
		final int funds = left.getOrDefault(57, 0);
		final var order = AiForgeOrder.reserve(row.goal, f, products, left, smith);
		// Keep scarce materials for the priority weapon. An incomplete shopping list must not
		// lock all adena against a separate, ready service (for example an SA).
		final boolean available = canMake(f) && AiForgeTrip.assigned(owner, smith);
		if (!order.missing.isEmpty() || !available)
		{
			left.put(57, funds);
		}
		final String odds = " · " + f.recipe().getSuccessRate() + "%";
		order.cost.forEach((id, n) -> row.cost.add(List.of(id, n, n - order.missing.getOrDefault(id, 0))));
		row.gather.putAll(order.missing);
		for (int id : row.gather.keySet())
		{
			if ((id != 57) && !AiStoreWorkshop.npcPart(id))
			{
				hunt.putIfAbsent(id, hunt.size() + 1);
			}
		}
		if (!available)
		{
			row.state = "Потрібен свій коваль · ремесло " + f.recipe().getLevel();
			return;
		}
		if (!row.gather.isEmpty() || (!order.parts.isEmpty() && order.fees.isEmpty()))
		{
			row.state = row.gather.containsKey(f.recipe().getRecipeId()) ? "Потрібен сувій рецепта" + odds : "Збір для кузні" + odds;
			return;
		}
		if (equipment.containsKey(row.goal.item()))
		{
			left.put(57, funds);
			row.state = "Спершу видай готову річ";
			return;
		}
		final Job offer = order.job(0, smith);
		if (ledger.snoozed.getOrDefault(offer.key(), 0L) > System.currentTimeMillis())
		{
			left.put(57, funds);
			row.state = "Пропозицію відкладено";
			return;
		}
		row.forge = order;
		row.state = "Кузня · потрібна згода" + odds;
		if ((approved != null) && row.matches(approved, smith))
		{
			row.state = "Коваль виконує замовлення" + odds;
			next = row;
		}
		else if ((approved == null) && (next == null))
		{
			next = row;
		}
	}

	/** Reserve only the still-free balance. Bind every non-stackable by ID, including identical swords. */
	private void service(Row row, Map<Integer, Integer> cost, String action)
	{
		final Map<Item, Integer> payment = new LinkedHashMap<>();
		for (var line : cost.entrySet())
		{
			final int id = line.getKey();
			final int n = line.getValue();
			final int used = Math.min(n, left.getOrDefault(id, 0));
			left.merge(id, -used, Integer::sum);
			row.cost.add(List.of(id, n, used));
			if (used < n)
			{
				row.gather.put(id, n - used);
				if (id != 57)
				{
					hunt.putIfAbsent(id, hunt.size() + 1);
				}
			}
			for (int unpaid = used; unpaid > 0;)
			{
				final var pool = ingredients.get(id);
				final Item i = pool.getFirst();
				final int take = Math.min(unpaid, i.getCount());
				payment.put(i, take);
				unpaid -= take;
				if (!i.isStackable())
				{
					pool.removeFirst();
					allocated.add(i);
					if (i.isEquipable())
					{
						equipment.get(id).remove(i);
					}
				}
			}
		}
		row.state = action;
		if (!row.gather.isEmpty())
		{
			if (row.upgrade == null)
			{
				// The exchange fee is reserved first. Expand only what is still missing, including a second identical blade.
				for (var part : new LinkedHashMap<>(row.gather).entrySet())
				{
					final Formula recipe = products.get(part.getKey());
					if (recipe != null)
					{
						row.gather.remove(part.getKey());
						allocate(row, recipe, Math.ceilDiv(part.getValue(), recipe.recipe().getCount()), new HashSet<>(Set.of(row.goal.item())));
					}
				}
			}
			if (row.step == null)
			{
				row.state += " · бракує матеріалів";
			}
			else if (ledger.snoozed.getOrDefault("craft/" + row.step.recipe() + "/0", 0L) > System.currentTimeMillis())
			{
				row.state += " · відкладено";
				row.step = null;
			}
			else
			{
				row.state += " · спочатку виготовимо складник";
				if (next == null)
				{
					next = row;
				}
			}
			return;
		}
		if ((row.upgrade != null) && (row.upgrade.kind() == AiStoreUpgrade.Kind.MAMMON))
		{
			return;
		}
		if (smith == null)
		{
			row.state += " · потрібен коваль";
			return;
		}
		final AiStoreWork work = AiStoreWork.bind(row.goal, row.upgrade, payment);
		if (ledger.snoozed.getOrDefault(work.job(0, smith).key(), 0L) > System.currentTimeMillis())
		{
			row.state += " · відкладено";
			return;
		}
		final String issue = work.issue(smith);
		if (!issue.isEmpty())
		{
			row.state += " · " + issue;
			return;
		}
		row.work = work;
		if (next == null)
		{
			next = row;
		}
	}

	/** A complete bill for the missing blades also makes this pair attainable. */
	private boolean canPair(Map<Integer, Integer> cost)
	{
		final Map<Integer, Integer> total = new HashMap<>();
		for (var part : cost.entrySet())
		{
			final int id = part.getKey();
			final int missing = part.getValue() - left.getOrDefault(id, 0);
			final Formula f = products.get(id);
			if ((missing > 0) && (f != null) && f.gear() && canMake(f))
			{
				f.bill().cost().forEach((k, n) -> total.merge(k, Math.multiplyExact(missing, n), Math::addExact));
			}
			else
			{
				total.merge(id, part.getValue(), Math::addExact);
			}
		}
		return total.entrySet().stream().allMatch(c -> left.getOrDefault(c.getKey(), 0) >= c.getValue());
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
			int amount = formula.gear() ? 1 : Math.min(max, possible);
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
		AiStoreHunt.update(access.actor, hunt, ledger.auto);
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
		if (next.forge != null)
		{
			queue(next.forge.job(ledger.next(), smith));
			return;
		}
		if (next.work != null)
		{
			queue(next.work.job(ledger.next(), smith));
			return;
		}
		final Step step = next.step;
		final int by = smith.getObjectId();
		final var quote = AiStoreWorkshop.quote(box, access.workers(), ledger.scrap.keySet(), step.recipe(), step.batches(), 0, by, next.goal.item());
		if (!"".equals(quote.get("issue")))
		{
			next.blocked = true;
			next.state = (String) quote.get("issue");
			return;
		}
		final Job job = new Job(ledger.next(), by, smith.getName(), next.proposal(), step.batches(), 0, 0, 0, 0, step.recipe(), 0,
			by, AiStore.terms(quote), next.goal.who().getObjectId(), next.goal.item());
		queue(job);
	}

	private void queue(Job job)
	{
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

	Map<Integer, Integer> upgradeNeeds()
	{
		final Map<Integer, Integer> wanted = new HashMap<>();
		for (Row row : rows)
		{
			if (row.upgrade != null)
			{
				row.gather.forEach((id, n) -> wanted.merge(id, n, Math::addExact));
			}
		}
		return wanted;
	}

	boolean assigned(Item item)
	{
		return allocated.contains(item);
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

	AiForgeOrder forge(Job job)
	{
		return job.forge() && current(job) ? next.forge : null;
	}

	AiStoreWork work(Job job)
	{
		return job.service() && current(job) ? next.work : null;
	}

	/** Large parties keep their entire navigation index. Only details close to the requested card need to travel. */
	Map<String, Object> show(int focus, int radius)
	{
		final var data = new ArrayList<Map<String, Object>>();
		final Map<Goal, Integer> copies = new HashMap<>();
		final int center = Math.clamp(focus, 0, Math.max(rows.size() - 1, 0));
		for (Row row : rows)
		{
			final Goal g = row.goal;
			final String key = row.upgrade == null ? g.who().getObjectId() + "/" + g.item() + "/" + copies.merge(g, 1, Integer::sum)
				: row.upgrade.item().getObjectId() + "/" + row.upgrade.kind().name();
			final Map<String, Object> card = new LinkedHashMap<>();
			card.put("tier", g.tier());
			card.put("key", key);
			card.put("item", g.item());
			card.put("who", g.who().getName());
			final boolean deferred = Math.abs(data.size() - center) > radius;
			data.add(card);
			final int job = ledger.jobs.values().stream().filter(j -> (row.owned != null)
				? (j.object() == row.owned.getObjectId()) && (j.who() == g.who().getObjectId())
				: (row == next) && row.matches(j, smith)).mapToInt(Job::id).findFirst().orElse(0);
			if (deferred)
			{
				card.put("deferred", true);
				if (job > 0)
				{
					card.put("job", job);
				}
				continue;
			}
			final String state = AiData.getGear(g.item()).sealed() ? row.state + " · печатку знімає коваль окремо" : row.state;
			if (row.upgrade != null)
			{
				final Item current = row.upgrade.item();
				card.put("label", current.getTemplate().getName() + " +" + current.getEnchantLevel());
			}
			card.put("state", state);
			card.put("cost", row.cost);
			card.put("gather", row.gather.entrySet().stream().map(e -> List.of(e.getKey(), e.getValue())).toList());
			card.put("step", row.forge != null ? g.item() : row.step == null ? 0 : row.step.item());
			card.put("job", job);
			card.put("ready", ((row.step != null) || (row.work != null) || (row.forge != null)) && !row.blocked
				&& ((job == 0) || (ledger.forge != job)));
			card.put("owned", row.owned != null);
		}
		final String note = rows.isEmpty() ? "Доступних покращень для загону немає."
			: smith == null ? "Для крафту додай коваля в загін або клан." + (ledger.auto == AiStoreLedger.OFF ? " Збір вручну." : "")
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
