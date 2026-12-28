/*
 * A shared-store order is a single exchange in AiStoreBox. No NPC, merchant, private bag
 * or auto-supply code may make up missing ingredients. The store locks the box while
 * quoting and approving, and checks the approved quantities against the new quote.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.data.enums.StatType;
import org.l2jmobius.gameserver.data.holders.RecipeHolder;
import org.l2jmobius.gameserver.data.holders.RecipeStatHolder;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.recipe.RecipeList;

final class AiStoreWorkshop
{
	private final Map<Integer, Integer> stock = new HashMap<>();
	private final List<Maker> makers = new ArrayList<>();
	private final List<Player> members;
	private final boolean pairing;

	private AiStoreWorkshop(AiStoreBox box, List<Player> members, int goal)
	{
		this.members = members;
		final var target = goal > 0 ? AiData.getGear(goal) : null;
		// Only a validated dual-sword plan may order a second copy of its base sword.
		pairing = (target != null) && "DUAL".equals(target.kind());
		for (Item item : box.getItems())
		{
			stock.merge(item.getId(), item.getCount(), Math::addExact);
		}
		for (Player p : members)
		{
			final boolean bot = AiBotManager.getInstance().isBot(p);
			if (bot || (p.getObjectId() == box.getOwnerId()))
			{
				makers.add(new Maker(p, bot, p.getDwarvenCraft(), p.getCommonCraft(), (int) p.getCurrentMp(), busy(p)));
			}
		}
	}

	/** A permission binds one object, never all copies of its template. Unknown and special gear stays protected. */
	static int flag(Item item, boolean marked)
	{
		if ((item == null) || (!item.isWeapon() && !item.isArmor()))
		{
			return 0;
		}
		final ItemTemplate t = item.getTemplate();
		final AiData.Gear gear = AiData.getGear(item.getId());
		if (!AiGmShop.catalogued(gear) || gear.sealed() || (gear.grade() < 1) || (gear.grade() > 2)
			|| (gear.temp() != 0) || (gear.coupon() != 0) || (AiOutfit.epicRank(item.getId()) >= 0)
			|| (AiData.bestowOf(item.getId()) != null) || AiBag.expensive(item.getId()) || (item.getEnchantLevel() != 0)
			|| item.isAugmented() || item.isEquipped() || item.isQuestItem() || item.isHeroItem() || item.isShadowItem()
			|| item.isTimeLimitedItem() || item.isStackable() || (item.getCount() != 1) || !item.isTradeable()
			|| !item.isDestroyable() || !item.isSellable() || t.isPvpItem() || t.isForNpc() || !t.isCrystallizable()
			|| (t.getCrystalItemId() <= 0) || (t.getCrystalCount() <= 0) || (item.getCrystalCount() != t.getCrystalCount()))
		{
			return 3;
		}
		return marked ? 2 : 1;
	}

	private static boolean busy(Player p)
	{
		return !p.isOnline() || p.isAlikeDead() || p.isInCombat() || p.isAttackingNow() || p.isCastingNow()
			|| p.isInStoreMode() || p.isInCrystallize() || p.isCrafting() || p.isProcessingTransaction();
	}

	private record Maker(Player player, boolean bot, int dwarf, int common, int mp, boolean busy)
	{
		boolean knows(RecipeList recipe)
		{
			if (recipe == null)
			{
				return true;
			}
			if (AiShotTrade.craftOnly(recipe.getItemId()))
			{
				return AiShotMarket.known(player, recipe);
			}
			return ((recipe.isDwarvenRecipe() ? dwarf : common) >= recipe.getLevel()) && (bot || player.hasRecipeList(recipe.getId()));
		}
	}

	/** Inputs and outputs in display order. The first output names the order in the client. */
	record Bill(Map<Integer, Integer> cost, Map<Integer, Integer> gain, int mp)
	{
		Bill times(int n)
		{
			return n == 1 ? this : new Bill(scaled(cost, n), scaled(gain, n), Math.multiplyExact(mp, n));
		}

		private static Map<Integer, Integer> scaled(Map<Integer, Integer> values, int n)
		{
			final Map<Integer, Integer> result = new LinkedHashMap<>();
			values.forEach((id, count) -> result.put(id, Math.multiplyExact(count, n)));
			return result;
		}

		int maximum(Map<Integer, Integer> stock, int mana, boolean single)
		{
			int batches = single ? 1 : Integer.MAX_VALUE;
			if (mp > 0)
			{
				batches = Math.min(batches, mana / mp);
			}
			for (var i : cost.entrySet())
			{
				batches = Math.min(batches, stock.getOrDefault(i.getKey(), 0) / i.getValue());
			}
			for (var i : gain.entrySet())
			{
				batches = Math.min(batches, (Integer.MAX_VALUE - stock.getOrDefault(i.getKey(), 0)) / i.getValue());
			}
			return batches;
		}
	}

	/** Exact RecipeData quantities. Reject unsupported resource costs instead of quietly making them free. */
	static Bill bill(RecipeList r)
	{
		return bill(r, false);
	}

	private static Bill bill(RecipeList r, boolean explicitRisk)
	{
		if ((r == null) || (r.getId() <= 0) || (r.getSuccessRate() <= 0) || (r.getSuccessRate() > 100)
			|| (!explicitRisk && (r.getSuccessRate() != 100)) || (r.getCount() <= 0) || (r.getRecipes().length == 0))
		{
			return null;
		}
		int mp = 0;
		for (RecipeStatHolder stat : r.getStatUse())
		{
			if ((stat.getType() != StatType.MP) || (stat.getValue() <= 0))
			{
				return null;
			}
			mp = Math.addExact(mp, stat.getValue());
		}
		final Map<Integer, Integer> cost = new LinkedHashMap<>();
		for (RecipeHolder ingredient : r.getRecipes())
		{
			if ((ingredient.getItemId() <= 0) || (ingredient.getQuantity() <= 0))
			{
				return null;
			}
			cost.merge(ingredient.getItemId(), ingredient.getQuantity(), Math::addExact);
		}
		return new Bill(cost, Map.of(r.getItemId(), r.getCount()), mp);
	}

	/** One marked item. Make up to ten batches from its crystals alone, returning all unspent crystals to the box. */
	static Bill disassemble(int item, int crystal, int count, Bill shots)
	{
		if (shots == null)
		{
			return new Bill(Map.of(item, 1), Map.of(crystal, count), 0);
		}
		final int perBatch = shots.cost().getOrDefault(crystal, 0);
		if ((perBatch <= 0) || (count < perBatch))
		{
			return null;
		}
		final int batches = Math.min(10, count / perBatch);
		final Bill total = shots.times(batches);
		final Map<Integer, Integer> cost = new LinkedHashMap<>();
		cost.put(item, 1);
		cost.putAll(total.cost());
		cost.remove(crystal);
		final Map<Integer, Integer> gain = new LinkedHashMap<>(total.gain());
		final int rest = count - (perBatch * batches);
		if (rest > 0)
		{
			gain.put(crystal, rest);
		}
		return new Bill(cost, gain, total.mp());
	}

	record Formula(RecipeList recipe, Bill bill, boolean gear, boolean shots)
	{
	}

	private static volatile Map<Integer, Formula> _book = Map.of();

	static Formula formula(RecipeList r)
	{
		return formula(r, false);
	}

	static boolean npcPart(int id)
	{
		return (id >= 5551) && (id <= 5554);
	}

	/** Chance recipes are never part of the ordinary workshop. Only a named, single-attempt forge order may use one. */
	static Formula forgeFormula(RecipeList r)
	{
		if ((r == null) || !r.isDwarvenRecipe() || (r.getCount() != 1))
		{
			return null;
		}
		final Formula f = formula(r, true);
		return (f != null) && f.gear() && f.bill().cost().containsKey(r.getRecipeId())
			&& (f.bill().cost().keySet().stream().anyMatch(AiStoreWorkshop::npcPart) || AiRecipeQuest.source(r.getRecipeId())) ? f : null;
	}

	private static Formula formula(RecipeList r, boolean explicitRisk)
	{
		final Bill bill = bill(r, explicitRisk);
		if ((bill == null) || npcPart(r.getItemId()))
		{
			return null;
		}
		final ItemTemplate out = ItemData.getInstance().getTemplate(r.getItemId());
		if (!AiStoreBox.canMake(out) || (!out.isStackable() && (r.getCount() != 1))
			|| !bill.cost().keySet().stream().allMatch(AiStoreWorkshop::material))
		{
			return null;
		}
		final boolean shots = (AiBrain.shotGrade(r.getItemId()) > 0) || r.getRecipeName().startsWith("mk_spiritshot_");
		return new Formula(r, bill, !out.isStackable(), shots);
	}

	/** RecipeData indexes by list id, but enumerates scroll ids. Build the reverse lookup once per datapack load. */
	private static Map<Integer, Formula> book()
	{
		final RecipeData data = RecipeData.getInstance();
		final Map<Integer, Formula> old = _book;
		if (!old.isEmpty())
		{
			final RecipeList first = old.values().iterator().next().recipe();
			if (first == data.getRecipeList(first.getId()))
			{
				return old;
			}
		}
		final Map<Integer, Formula> result = new LinkedHashMap<>();
		for (int scroll : data.getAllItemIds())
		{
			final RecipeList r = data.getRecipeByItemId(scroll);
			final Formula f = formula(r);
			if (f != null)
			{
				result.put(r.getId(), f);
			}
		}
		_book = result;
		return result;
	}

	/** The planner and the approval path use the very same guaranteed recipes. */
	static Map<Integer, Formula> products()
	{
		final Map<Integer, Formula> out = new HashMap<>();
		for (Formula f : book().values())
		{
			out.merge(f.recipe().getItemId(), f, (a, b) -> a.recipe().getId() <= b.recipe().getId() ? a : b);
		}
		return out;
	}

	/** No equipment can go down the ordinary materials path, even if a custom recipe names it. */
	private static boolean material(int id)
	{
		final ItemTemplate t = ItemData.getInstance().getTemplate(id);
		return (t != null) && t.isStackable() && !t.isEquipable() && !t.isQuestItem() && t.isTradeable() && t.isDestroyable();
	}

	private record Order(int id, int breakId, Maker maker, Bill bill, int max, String issue)
	{
		int priority()
		{
			final int product = bill.gain().keySet().iterator().next();
			if (id < 0)
			{
				return 0;
			}
			return switch (product)
			{
				case 1464, 3949, 1539, 8625, 1883, 1880, 64 -> 1;
				default -> (id == 0) || (AiBrain.shotGrade(product) > 0) ? 2 : 3;
			};
		}

		Map<String, Object> show(Map<Integer, Integer> stock)
		{
			final List<List<Integer>> cost = new ArrayList<>();
			final List<List<Integer>> gain = new ArrayList<>();
			bill.cost().forEach((k, v) -> cost.add(List.of(k, v, stock.getOrDefault(k, 0))));
			bill.gain().forEach((k, v) -> gain.add(List.of(k, v)));
			return Map.of("id", id, "breakId", breakId, "smith", maker.player().getObjectId(), "by", maker.player().getName(),
				"mp", bill.mp(), "cost", cost, "gain", gain, "max", max, "issue", issue);
		}
	}

	private Order order(Formula f, Item scrap, int n, int smithId, boolean needed)
	{
		final RecipeList recipe = f == null ? null : f.recipe();
		final Bill unit = scrap == null ? f.bill() : disassemble(scrap.getId(), scrap.getTemplate().getCrystalItemId(), scrap.getCrystalCount(), f == null ? null : f.bill());
		if (unit == null)
		{
			return null;
		}
		Maker best = null;
		for (Maker m : makers)
		{
			if (((smithId != 0) && (m.player().getObjectId() != smithId)) || !m.knows(recipe) || ((scrap != null) && !AiSocial.mayBreak(m.player(), scrap)))
			{
				continue;
			}
			if ((best == null) || (best.busy() && !m.busy()) || ((m.busy() == best.busy()) && (m.mp() > best.mp())))
			{
				best = m;
			}
		}
		if (best == null)
		{
			return null;
		}
		final boolean gear = (f != null) && f.gear();
		final int max = unit.maximum(stock, best.mp(), (scrap != null) || gear);
		final Bill total = unit.times(n);
		String issue = "";
		if (needed)
		{
			issue = "Ця річ покращить спорядження учасника.";
		}
		else if (gear && !pairing && stock.containsKey(recipe.getItemId()))
		{
			issue = "Таке спорядження вже є на складі.";
		}
		else if (best.busy())
		{
			issue = "Майстер зараз недоступний або в бою.";
		}
		else if (max < n)
		{
			issue = best.mp() < total.mp() ? "Бракує MP майстра." : "Перевір кількість і вільне місце на складі.";
			for (var i : total.cost().entrySet())
			{
				final int missing = i.getValue() - stock.getOrDefault(i.getKey(), 0);
				if (missing > 0)
				{
					issue = "Бракує " + ItemData.getInstance().getTemplate(i.getKey()).getName() + " ×" + missing + ".";
					break;
				}
			}
		}
		final int id = recipe == null ? 0 : scrap == null ? recipe.getId() : -recipe.getId();
		return new Order(id, scrap == null ? 0 : scrap.getObjectId(), best, total, issue.isEmpty() ? max : 0, issue);
	}

	private boolean needed(Item scrap)
	{
		return members.stream().anyMatch(p -> AiStoreNeeds.upgrade(p, scrap));
	}

	private static Item scrap(AiStoreBox box, Set<Integer> marked, int objectId)
	{
		final Item item = marked.contains(objectId) ? box.getItemByObjectId(objectId) : null;
		return flag(item, true) == 2 ? item : null;
	}

	static Catalog recipes(AiStoreBox box, List<Player> members, Set<Integer> marked)
	{
		final AiStoreWorkshop w = new AiStoreWorkshop(box, members, 0);
		final List<Order> rows = new ArrayList<>();
		final List<Formula> shots = new ArrayList<>();
		for (Formula f : book().values())
		{
			final Order order = w.order(f, null, 1, 0, false);
			if (order != null)
			{
				rows.add(order);
				if (f.shots())
				{
					shots.add(f);
				}
			}
		}
		for (int objectId : marked)
		{
			final Item item = scrap(box, marked, objectId);
			if (item == null)
			{
				continue;
			}
			final boolean needed = w.needed(item);
			final Order plain = w.order(null, item, 1, 0, needed);
			if (plain != null)
			{
				rows.add(plain);
				for (Formula f : shots)
				{
					final Order combined = w.order(f, item, 1, 0, needed);
					if (combined != null)
					{
						rows.add(combined);
					}
				}
			}
		}
		rows.sort(Comparator.comparing((Order row) -> row.max() == 0).thenComparingInt(Order::priority).thenComparingInt(Order::id).thenComparingInt(Order::breakId));
		return new Catalog(rows, w.stock);
	}

	/** The desk only sends six detailed recipes. The rest need just a product
	 * ID for search by localized name, plus links from approved scrap. */
	static final class Catalog extends AbstractList<Map<String, Object>>
	{
		private final List<Order> rows;
		private final Map<Integer, Integer> stock;

		Catalog(List<Order> rows, Map<Integer, Integer> stock)
		{
			this.rows = rows;
			this.stock = stock;
		}

		@Override public int size() { return rows.size(); }
		@Override public Map<String, Object> get(int index) { return rows.get(index).show(stock); }

		List<Integer> products()
		{
			return rows.stream().limit(1200).map(r -> r.bill().gain().keySet().iterator().next()).toList();
		}

		List<List<Integer>> scrapPages(int pageSize)
		{
			final var pages = new ArrayList<List<Integer>>();
			for (int i = 0; i < rows.size(); i++)
			{
				final Order r = rows.get(i);
				if (r.id() == 0)
				{
					pages.add(List.of(r.breakId(), i / pageSize));
				}
			}
			return pages;
		}
	}

	private Order resolve(AiStoreBox box, Set<Integer> marked, int id, int n, int breakId, int smithId)
	{
		if ((n < 1) || (smithId <= 0) || ((id > 0) ? (breakId != 0) : ((breakId <= 0) || (n != 1))))
		{
			return null;
		}
		final Item item = breakId == 0 ? null : scrap(box, marked, breakId);
		final Formula f = id == 0 ? null : book().get(Math.abs(id));
		if (((breakId > 0) && (item == null)) || ((id != 0) && ((f == null) || ((id < 0) && !f.shots()) || (f.gear() && (n != 1)))))
		{
			return null;
		}
		try
		{
			return order(f, item, n, smithId, (item != null) && needed(item));
		}
		catch (ArithmeticException overflow)
		{
			return null;
		}
	}

	static Map<String, Object> quote(AiStoreBox box, List<Player> members, Set<Integer> marked, int id, int n, int breakId, int smithId, int goal)
	{
		final AiStoreWorkshop w = new AiStoreWorkshop(box, members, goal);
		final Order order = w.resolve(box, marked, id, n, breakId, smithId);
		return order != null ? order.show(w.stock) : Map.of("id", id, "breakId", breakId, "smith", smithId, "by", "", "max", 0,
			"mp", 0, "cost", List.of(), "gain", List.of(), "issue", "Перевір майстра, рецепт, кількість і дозвіл на розбір.");
	}

	static boolean execute(AiStoreBox box, List<Player> members, Set<Integer> marked, int id, int n, int breakId, int smithId, int goal)
	{
		final Order order = new AiStoreWorkshop(box, members, goal).resolve(box, marked, id, n, breakId, smithId);
		if ((order == null) || !order.issue().isEmpty())
		{
			return false;
		}
		final Player smith = order.maker().player();
		final Bill bill = order.bill();
		if (busy(smith) || (smith.getCurrentMp() < bill.mp()))
		{
			return false;
		}
		boolean done = false;
		if (bill.mp() > 0)
		{
			smith.reduceCurrentMp(bill.mp());
		}
		try
		{
			done = box.craft(smith, breakId, bill.cost(), bill.gain());
			if (done && (id != 0))
			{
				final var result = bill.gain().entrySet().iterator().next();
				AiItemNotices.crafted(smith, result.getKey(), result.getValue());
			}
			return done;
		}
		finally
		{
			if (!done && (bill.mp() > 0))
			{
				smith.setCurrentMp(smith.getCurrentMp() + bill.mp());
			}
		}
	}
}
