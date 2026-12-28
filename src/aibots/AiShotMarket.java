/*
 * Artisans sell their own batches through the same Market that players use.
 * The captain's store, its adena and its approvals never enter this path.
 */
package org.l2jmobius.gameserver.aibots;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.aibots.AiStoreWorkshop.Bill;
import org.l2jmobius.gameserver.aibots.AiStoreWorkshop.Formula;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.recipe.RecipeList;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

final class AiShotMarket
{
	private static final Logger LOG = Logger.getLogger(AiShotMarket.class.getName());
	private static final int MAX_BATCHES = 10;
	private static final int STOCK = 1500;
	private static final long DEMAND_MS = 15 * 60_000L;

	private AiShotMarket()
	{
	}

	static boolean graded(int id)
	{
		return ((id >= 1463) && (id <= 1467)) || ((id >= 2510) && (id <= 2514)) || ((id >= 3948) && (id <= 3952));
	}

	static boolean scroll(int id)
	{
		return ((id >= 1804) && (id <= 1808)) || ((id >= 3032) && (id <= 3036)) || ((id >= 3953) && (id <= 3957));
	}

	private static boolean smith(Player p)
	{
		return switch (p.getPlayerClass())
		{
			case ARTISAN, WARSMITH, MAESTRO -> true;
			default -> false;
		};
	}

	/** The actual Recipes.xml batch sizes, materials and MP. Refresh on a datapack reload. */
	private static volatile Map<Integer, Formula> _formulas = Map.of();

	static Map<Integer, Formula> formulas()
	{
		final Map<Integer, Formula> old = _formulas;
		if (!old.isEmpty())
		{
			final RecipeList first = old.values().iterator().next().recipe();
			if (first == RecipeData.getInstance().getRecipeList(first.getId()))
			{
				return old;
			}
		}
		final Map<Integer, Formula> found = new HashMap<>();
		AiStoreWorkshop.products().forEach((id, f) ->
		{
			if (graded(id) && scroll(f.recipe().getRecipeId()) && f.recipe().isDwarvenRecipe() && (f.bill().mp() > 0))
			{
				found.put(id, f);
			}
		});
		_formulas = Map.copyOf(found);
		return _formulas;
	}

	static boolean known(Player p, RecipeList r)
	{
		return (p != null) && (r != null) && (p.getDwarvenCraft() >= r.getLevel()) && p.hasRecipeList(r.getId());
	}

	/** One copy stays with the smith until it can be read. Extra copies may be sold. */
	static boolean keepScroll(Player p, int id)
	{
		final var good = AiData.getGood(id);
		if ((good != null) && "recipe".equals(good.cls()) && AiArtisanRecipes.keep(AiBotManager.getInstance().getBot(p.getName()), id))
		{
			return true;
		}
		if (!scroll(id) || !smith(p))
		{
			return false;
		}
		final RecipeList r = RecipeData.getInstance().getRecipeByItemId(id);
		return (r != null) && !p.hasRecipeList(r.getId());
	}

	static int unlisted(Player p, int id)
	{
		synchronized (AiBazaar.LOCK)
		{
			final long listed = AiBazaar.listedBy(p.getObjectId(), AiBazaar.Kind.SELL).getOrDefault(id, 0L);
			return (int) Math.min(Integer.MAX_VALUE, Math.max(0, AiBazaar.countFree(p, id) - listed));
		}
	}

	static boolean ready(Player p)
	{
		return p.isOnline() && !p.isAlikeDead() && !p.isInCombat() && !p.isAttackingNow() && !p.isCastingNow() && !p.isTeleporting()
			&& !p.isCrafting() && !p.isInCrystallize() && !p.isProcessingTransaction() && (AiBazaar.busy(p) == null);
	}

	private static int bag(Player p, int id)
	{
		return p.getInventory().getInventoryItemCount(id, -1);
	}

	/** Only the smith's personal spending money, after the travel and buff reserves and the weapon savings rule. */
	static long budget(AiBot bot, Player p)
	{
		return Math.min(bot.getBazaar().budget(p), p.getAdena() / 4);
	}

	/** A found or bought scroll is consumed once and registered in the active class's persistent book. */
	static boolean learn(AiBot bot, Player p, RecipeList r)
	{
		if (known(p, r))
		{
			return true;
		}
		if ((p == null) || (bot == null) || (bot.getPlayer() != p) || (r == null) || !r.isDwarvenRecipe() || !graded(r.getItemId())
			|| !scroll(r.getRecipeId()) || (p.getDwarvenCraft() < r.getLevel()) || !ready(p))
		{
			return false;
		}
		final int id = r.getRecipeId();
		synchronized (AiBazaar.LOCK)
		{
			if (known(p, r))
			{
				return true;
			}
			if (p.getDwarvenRecipeBook().size() >= p.getDwarfRecipeLimit())
			{
				return false;
			}
			final var scroll = p.getInventory().getItemByItemId(id);
			if ((scroll != null) && AiRaid.reservedLoot(bot, scroll))
			{
				return false;
			}
			if (unlisted(p, id) == 0)
			{
				final long limit = Math.round(AiBazaarBot.value(id) * AiBazaarBot.MAX_PRICE);
				if ((AiArtisans.worker(bot) && (AiBazaar.listedBy(p.getObjectId(), AiBazaar.Kind.BUY).containsKey(id)
					|| !AiArtisanRecipes.goals(bot, List.of(bot)).containsKey(id)))
					|| !p.isInsideZone(ZoneId.PEACE) || (limit <= 0) || (AiSupplyShare.buyOnMarket(bot, p, id, 1, (int) Math.min(Integer.MAX_VALUE, limit + 1), budget(bot, p)) != 1))
				{
					return false;
				}
			}
			if ((bag(p, id) == 0) && (AiSocial.withdraw(p, id, 1, null, true) != 1))
			{
				return false;
			}
			return learnFound(bot, p, r);
		}
	}

	static boolean availableScroll(AiBot bot, Player p, Item item)
	{
		if ((item == null) || !item.isTradeable() || AiRaid.reservedLoot(bot, item) || AiClanStock.heldForClan(p).contains(item.getObjectId()))
		{
			return false;
		}
		synchronized (AiBazaar.LOCK)
		{
			return (p.getInventory().getItemByObjectId(item.getObjectId()) == item)
				&& !AiBazaar.listedObjects(p.getObjectId()).contains(item.getObjectId()) && (unlisted(p, item.getId()) > 0);
		}
	}

	/** Both callers hold the market lock. A found scroll can never cause a purchase or withdrawal. */
	static boolean learnFound(AiBot bot, Player p, RecipeList r)
	{
		if ((bot.getPlayer() != p) || !ready(p) || !r.isDwarvenRecipe() || (RecipeData.getInstance().getRecipeList(r.getId()) != r)
			|| (p.getDwarvenCraft() < r.getLevel()) || p.hasRecipeList(r.getId()) || (p.getDwarvenRecipeBook().size() >= p.getDwarfRecipeLimit()))
		{
			return false;
		}
		final int id = r.getRecipeId();
		final var scroll = p.getInventory().getItemByItemId(id);
		if (!availableScroll(bot, p, scroll))
		{
			return false;
		}
		// Player.registerDwarvenRecipeList(..., true) swallows SQL errors. Persist first so a failed insert keeps the scroll.
		try (var con = DatabaseFactory.getConnection();
			var insert = con.prepareStatement("INSERT INTO character_recipebook (charId,id,classIndex,type) VALUES (?,?,?,1)"))
		{
			insert.setInt(1, p.getObjectId());
			insert.setInt(2, r.getId());
			insert.setInt(3, p.getClassIndex());
			if (insert.executeUpdate() != 1)
			{
				return false;
			}
		}
		catch (SQLException | RuntimeException ex)
		{
			LOG.log(Level.WARNING, "Cannot save recipe " + r.getId() + " for " + p.getObjectId(), ex);
			return false;
		}
		p.registerDwarvenRecipeList(r, false);
		if (!p.destroyItem(ItemProcessType.CRAFT, scroll.getObjectId(), 1, null, false))
		{
			p.unregisterRecipeList(r.getId());
			return false;
		}
		bot.event("craft", "Вивчено " + AiSupply.name(id));
		return true;
	}

	/** Use replacement cost even for looted crystals. A shop price below zero is not a free input. */
	private static int materialPrice(int id)
	{
		final int live = AiShotKit.buyPrice(id);
		return live > 0 ? live : AiSupply.price(id);
	}

	static long cost(Bill bill)
	{
		long total = 0;
		for (var e : bill.cost().entrySet())
		{
			total += (long) materialPrice(e.getKey()) * e.getValue();
		}
		return total;
	}

	/** Round once per batch. A price war stops at the first whole adena above the cost of one piece. */
	static int ask(long cost, int count, double greed, long rival, boolean shortage)
	{
		if ((cost <= 0) || (count <= 0))
		{
			return 0;
		}
		final long floor = (cost / count) + 1;
		final double margin = 1.10 + (Math.max(0, Math.min(1, greed)) * 0.15) + (shortage ? 0.10 : 0);
		final long own = (long) Math.ceil(cost * margin / count);
		return (int) Math.min(Integer.MAX_VALUE - 1L, Math.max(floor, rival > 0 ? Math.min(own, rival - 1) : own));
	}

	static int maxUnit(int id)
	{
		final Formula f = graded(id) ? formulas().get(id) : null;
		return f == null ? 0 : ask(cost(f.bill()), f.recipe().getCount(), 1, 0, true);
	}

	/** Recent unmet demand rather than a running total. Repeated shopping attempts do not multiply it. */
	private record Need(int count, long expires)
	{
	}

	private static final Map<Integer, Need> SHORT = new ConcurrentHashMap<>();

	private static int key(Player p, int id)
	{
		return AiCraftLab.labSide(p.getName()) ? -id : id;
	}

	/** Bots buy per piece, from the cheapest visible player or bot. A budget can cover part of an order. */
	static int buy(Player buyer, int id, int wanted, long money)
	{
		if ((buyer == null) || !graded(id) || (wanted <= 0) || (money <= 0))
		{
			return 0;
		}
		final AiBot bot = AiBotManager.getInstance().getBot(buyer.getName());
		if ((bot == null) || (bot.getPlayer() != buyer))
		{
			return 0;
		}
		final int limit = maxUnit(id);
		final long spend = Math.min(money, buyer.getAdena());
		if ((limit <= 0) || (spend <= 0))
		{
			return 0;
		}
		final int bought = AiSupplyShare.buyOnMarket(bot, buyer, id, wanted, limit + 1, spend);
		if ((bought < wanted) && (spend >= limit))
		{
			SHORT.put(key(buyer, id), new Need(Math.min(4 * STOCK, wanted - bought), System.currentTimeMillis() + DEMAND_MS));
		}
		return bought;
	}

	/** Even if a smith uses some of his listed stack while hunting, the last personal supply is never delivered. */
	static int reserve(Player p, int id)
	{
		if ((p == null) || !graded(id))
		{
			return 0;
		}
		final int grade = AiSocial.weaponGrade(p);
		final boolean mage = AiBuffs.isMystic(p);
		if (!mage && ((AiBrain.plainSpiritshotFor(grade) == id) || (AiBrain.shotOf(true, grade) == id))
			&& smith(p) && AiArtisans.worker(AiBotManager.getInstance().getBot(p.getName())))
		{
			final Formula support = formulas().get(id);
			return support == null ? 0 : support.recipe().getCount(); // One batch for the two support characters on reunion.
		}
		if ((AiBrain.shotOf(mage, grade) != id) && (!mage || (AiBrain.plainSpiritshotFor(grade) != id)))
		{
			return 0;
		}
		return AiSupply.reserve(id, mage ? AiSupply.SPIRITSHOTS_PER_HOUR : AiSupply.SOULSHOTS_PER_HOUR);
	}

	static int lots(Player p)
	{
		if (p == null)
		{
			return 0;
		}
		synchronized (AiBazaar.LOCK)
		{
			int n = 0;
			for (AiBazaar.Lot l : AiBazaar.lotsOf(p.getObjectId()))
			{
				if ((l.kind == AiBazaar.Kind.SELL) && (l.expires > System.currentTimeMillis()) && (l.reservedFor == null))
				{
					final int[] available = AiBazaar.available(l);
					for (int i = 0; i < available.length; i++)
					{
						if ((available[i] > 0) && graded(l.lines.get(i).itemId))
						{
							n++;
							break;
						}
					}
				}
			}
			return n;
		}
	}

	private static final class Quote
	{
		long stock;
		long rival;
		int home;
		long price;
		int demand;

		long missing()
		{
			return STOCK + demand - stock;
		}
	}

	private static Map<Integer, Quote> quotes(Player p, long now)
	{
		final Map<Integer, Quote> book = new HashMap<>();
		for (int id : formulas().keySet())
		{
			final Quote q = new Quote();
			final Need need = SHORT.get(key(p, id));
			q.demand = ((need != null) && (need.expires() > now)) ? need.count() : 0;
			book.put(id, q);
		}
		synchronized (AiBazaar.LOCK)
		{
			for (AiBazaar.Lot lot : AiBazaar.lotsFor(p.getName()))
			{
				if (!lot.perUnit || (lot.expires <= now) || (lot.reservedFor != null) || lot.lines.stream().noneMatch(l -> book.containsKey(l.itemId)))
				{
					continue;
				}
				final int[] available = AiBazaar.available(lot);
				for (int i = 0; i < available.length; i++)
				{
					final AiBazaar.Line line = lot.lines.get(i);
					final Quote q = book.get(line.itemId);
					if ((q == null) || (line.unitAdena <= 0) || !line.unitItems.isEmpty())
					{
						continue;
					}
					if (lot.kind == AiBazaar.Kind.BUY)
					{
						final Formula f = formulas().get(line.itemId);
						if ((lot.ownerId != p.getObjectId()) && (line.unitAdena >= ask(cost(f.bill()), f.recipe().getCount(), 0, 0, false)))
						{
							q.demand = Math.min(4 * STOCK, q.demand + Math.min(4 * STOCK, available[i]));
						}
						continue;
					}
					if (lot.ownerId == p.getObjectId())
					{
						q.home = lot.id;
						q.price = line.unitAdena;
					}
					if ((available[i] > 0) && (line.unitAdena <= maxUnit(line.itemId)))
					{
						q.stock += available[i];
						if ((lot.ownerId != p.getObjectId()) && ((q.rival == 0) || (line.unitAdena < q.rival)))
						{
							q.rival = line.unitAdena;
						}
					}
				}
			}
		}
		return book;
	}

	/** Called from the normal Market tick and the autonomous workshop. Only one batch order per peace-zone pulse. */
	static void tick(AiBot bot, Player p)
	{
		if ((p == null) || !smith(p) || (bot == null) || (bot.getPlayer() != p) || !p.isInsideZone(ZoneId.PEACE) || !ready(p))
		{
			return;
		}
		final long now = System.currentTimeMillis();
		if (bot.getGoals().isOnTrip() || !bot.getBazaar().startShots(now))
		{
			return;
		}
		final int start = p.getAdena();
		AiArtisanRecipes.study(bot, p, true);
		if (p.getAdena() < start)
		{
			return; // One shopping allowance per visit, including a missing recipe.
		}
		final Map<Integer, Quote> book = quotes(p, now);
		final long money = budget(bot, p);
		final List<Formula> recipes = new ArrayList<>();
		for (Formula f : formulas().values())
		{
			final RecipeList r = f.recipe();
			if (p.getDwarvenCraft() >= r.getLevel())
			{
				if (!known(p, r) && (AiBazaar.countFree(p, r.getRecipeId()) > 0) && (unlisted(p, r.getRecipeId()) > 0))
				{
					learn(bot, p, r);
				}
				recipes.add(f);
			}
		}
		recipes.sort(Comparator.<Formula>comparingLong(f -> book.get(f.recipe().getItemId()).missing()).reversed()
			.thenComparing(f -> !known(p, f.recipe())).thenComparingInt(f -> f.recipe().getId()));
		for (Formula f : recipes)
		{
			final RecipeList r = f.recipe();
			final int id = r.getItemId();
			final Quote q = book.get(id);
			final long cost = cost(f.bill());
			final int unit = ask(cost, r.getCount(), AiBuffs.greedOf(bot), q.rival, q.demand > 0);
			if ((q.home != 0) && (unit != q.price))
			{
				AiBazaar.reprice(p, q.home, unit);
			}
			if ((q.missing() <= 0) || (unit <= 0))
			{
				continue;
			}
			final int want = (int) Math.min(STOCK, q.missing());
			final boolean learned = learn(bot, p, r);
			final long left = money - Math.max(0, start - p.getAdena());
			if (!learned || ((unlisted(p, id) <= reserve(p, id)) && (make(bot, p, f, want, left, false) == 0)))
			{
				// A paid scroll and its inputs share one allowance. Do not start shopping again for a different grade.
				if (p.getAdena() < start)
				{
					return;
				}
				continue;
			}
			// Stock rather than the planned production is authoritative. A partial batch, a race or a previous failed post is safe.
			final int forSale = Math.min(Math.max(want, r.getCount()), unlisted(p, id) - reserve(p, id));
			if (forSale > 0)
			{
				final AiBazaar.Line line = new AiBazaar.Line(id, forSale, 0, 0, 0);
				line.unitAdena = unit;
				final AiBazaar.Result result = q.home > 0 ? AiBazaar.topUp(p, q.home, id, forSale)
					: AiBazaar.post(p, AiBazaar.Kind.SELL, true, List.of(line), 0, List.of(), null);
				if (result.ok())
				{
					bot.event("market", "На ринку " + AiSupply.name(id) + " × " + forSale + " по " + unit + ", витрати на " + r.getCount() + " шт. " + cost);
				}
			}
			return;
		}
	}

	/** A learned recipe replaces the smith's personal shopping line. The town trip still visits real sellers for missing parts. */
	record Supply(int shot, int count, int spirit, Map<Integer, Integer> parts)
	{
	}

	static int spendingMoney(AiBot bot, Player p)
	{
		final int road = AiRoutes.travelReserve(p.getLevel(), p.getX(), p.getY(), p.getAdena());
		return Math.max(0, AiTrip.spendable(p) - bot.getQuest().travelReserve(road));
	}

	private static boolean apprentice(AiBot bot, Player p)
	{
		return AiArtisans.worker(bot) && (p.getPlayerClass().level() == 1);
	}

	/** A worker funds ammunition from the configured supply share, even during the first-hour restock. */
	static long allowance(AiBot bot, Player p)
	{
		final long free = spendingMoney(bot, p);
		return apprentice(bot, p) ? free * Math.clamp(AiLife.supplySharePercent(), 0, 100) / 100 : free;
	}

	/** Use the same threshold for leaving a party and for placing an order.
	 * A smith carrying 223 shots used to travel repeatedly for a batch he would refuse to buy. */
	static AiSupply.Rates tripRates(AiBot bot, Player p, AiSupply.Rates rates)
	{
		if (!apprentice(bot, p))
		{
			return rates;
		}
		final int shot = AiBrain.shotFor(AiSocial.profile(p), AiSocial.weaponGrade(p));
		final Formula f = graded(shot) ? formulas().get(shot) : null;
		if ((f == null) || rates.unsold().contains(shot) || (bag(p, shot) < f.recipe().getCount()))
		{
			return rates;
		}
		final var held = new java.util.HashSet<>(rates.unsold());
		held.add(shot);
		return new AiSupply.Rates(rates.perHour(), rates.income(), java.util.Set.copyOf(held));
	}

	/** Keep part of one trip's allowance for the actual recipe before allocating the remainder to a golem. */
	static void limitSupplies(AiBot bot, Player p, int shot, Supply order, Map<Integer, Integer> buy)
	{
		if (!apprentice(bot, p))
		{
			return;
		}
		long left = allowance(bot, p);
		if (order != null)
		{
			for (var part : order.parts().entrySet())
			{
				left -= (long) part.getValue() * materialPrice(part.getKey());
			}
		}
		else if (graded(shot) && buy.containsKey(shot))
		{
			final Formula f = formulas().get(shot);
			final int price = maxUnit(shot);
			final int n = ((f == null) || (price <= 0) || (bag(p, shot) >= f.recipe().getCount())) ? 0
				: (int) Math.min(buy.get(shot), left / price);
			if (n > 0)
			{
				buy.put(shot, n);
				left -= (long) n * price;
			}
			else
			{
				buy.remove(shot);
			}
		}
		final var golem = p.getKnownSkill(25);
		if ((golem == null) || (golem.getItemConsumeId() != AiBrain.SPIRIT_ORE))
		{
			return;
		}
		final var pet = p.getSummon();
		final boolean waiting = ((pet == null) || pet.isDead()) && (bag(p, AiBrain.SPIRIT_ORE) < golem.getItemConsumeCount());
		if (waiting)
		{
			buy.remove(AiPet.BEAST_SOULSHOT);
		}
		for (int id : new int[] { AiBrain.SPIRIT_ORE, AiPet.BEAST_SOULSHOT })
		{
			final int price = AiSupply.price(id);
			int n = (int) Math.min(buy.getOrDefault(id, 0), Math.max(0, left) / price);
			if ((id == AiBrain.SPIRIT_ORE) && waiting && (bag(p, id) + n < golem.getItemConsumeCount()))
			{
				// The generic supply check sees the purse before paying for healing and weapon shots.
				// Let the worker earn the remainder without leaving the party for the same failed order.
				bot.getSupply().unsold(id, System.currentTimeMillis() + AiSupply.TRIP_MIN_MINUTES * 60_000L);
				n = 0;
			}
			if (n > 0)
			{
				buy.put(id, n);
				left -= (long) n * price;
			}
			else
			{
				buy.remove(id);
			}
		}
	}

	static Supply planSupply(AiBot bot, Player p, int shot, int wanted)
	{
		if ((wanted <= 0) || !graded(shot) || !smith(p) || (bot.getPlayer() != p) || !ready(p) || !p.isInsideZone(ZoneId.PEACE))
		{
			return null;
		}
		final Formula f = formulas().get(shot);
		if ((f == null) || !known(p, f.recipe()) || !AiBag.roomFor(p, shot) || (apprentice(bot, p) && (bag(p, shot) >= f.recipe().getCount())))
		{
			return null;
		}
		// The planned supply budget is separate from speculative sales. Never spend the road reserve or a customer's money.
		final long budget = Math.min(allowance(bot, p), (long) wanted * AiSupply.price(shot));
		final int spirit = AiArtisanRecipes.spiritNeeded(bot, p, AiSocial.weaponGrade(p));
		final Formula extra = spirit > 0 ? formulas().get(spirit) : null;
		if ((extra != null) && known(p, extra.recipe()) && AiBag.roomFor(p, spirit))
		{
			final Supply both = order(bot, p, f, wanted, budget, extra);
			if (both != null)
			{
				return both;
			}
		}
		return order(bot, p, f, wanted, budget, null);
	}

	/** At least one physical batch. The optional caster batch shares both the crystals and the MP allowance. */
	private static Supply order(AiBot bot, Player p, Formula f, int wanted, long budget, Formula extra)
	{
		final int mana = (int) (p.getCurrentMp() - p.getMaxMp() * 0.35) - (extra == null ? 0 : extra.bill().mp());
		final int max = Math.min(batches(p, f, wanted), mana / f.bill().mp());
		final Map<Integer, Integer> have = new HashMap<>();
		final Map<Integer, Integer> prices = new HashMap<>();
		for (int n = max; n > 0; n--)
		{
			final Map<Integer, Integer> parts = new HashMap<>(f.bill().times(n).cost());
			if (extra != null)
			{
				extra.bill().cost().forEach((id, qty) -> parts.merge(id, qty, Integer::sum));
			}
			parts.replaceAll((id, need) -> need - have.computeIfAbsent(id, part -> availableMaterial(bot, p, part, true)));
			parts.values().removeIf(missing -> missing <= 0);
			long cost = 0;
			for (var part : parts.entrySet())
			{
				final int price = prices.computeIfAbsent(part.getKey(), AiShotKit::buyPrice);
				if (price <= 0)
				{
					cost = Long.MAX_VALUE;
					break;
				}
				cost += (long) price * part.getValue();
			}
			if (cost <= budget)
			{
				return new Supply(f.recipe().getItemId(), n * f.recipe().getCount(), extra == null ? 0 : extra.recipe().getItemId(), Map.copyOf(parts));
			}
		}
		return null;
	}

	/** Purchases are finished. Only consume actual free stock, with the same recipe, weight and MP checks as a market batch. */
	static int finishSupply(AiBot bot, Player p, Supply order)
	{
		final Formula f = formulas().get(order.shot());
		if ((p == null) || (bot.getPlayer() != p) || !smith(p) || (f == null) || !known(p, f.recipe()))
		{
			return 0;
		}
		final int made = make(bot, p, f, order.count(), 0, true);
		final Formula extra = order.spirit() > 0 ? formulas().get(order.spirit()) : null;
		if ((extra != null) && known(p, extra.recipe()))
		{
			final int magic = make(bot, p, extra, extra.recipe().getCount(), 0, true);
			if (AiDebugLog.on(bot.getName()))
			{
				AiDebugLog.log(bot.getName(), "SHOTS", "Support craft: " + AiSupply.name(order.spirit()) + " x" + magic);
			}
		}
		return made;
	}

	private static int availableMaterial(AiBot bot, Player p, int id, boolean supply)
	{
		final var stack = p.getInventory().getItemByItemId(id);
		if ((stack != null) && AiRaid.reservedLoot(bot, stack))
		{
			return 0;
		}
		// As in AiBrain.planTrip, ammunition precedes optional Luxury Shop upgrades. Customer crystals always stay untouched.
		final int keep = AiBrain.isOre(id) ? 0 : AiCrystal.owes(p.getName(), id) + AiMarket.questReserve(p, id)
			+ (supply ? 0 : AiMarket.luxuryKept(p).getOrDefault(id, 0));
		return Math.max(0, unlisted(p, id) - keep);
	}

	/** A shop can supply raw materials only. Check the live seller, its town and the actual price. */
	private static void source(AiBot bot, Player p, int id, int count, long money)
	{
		final int price = materialPrice(id);
		if ((count <= 0) || (price <= 0) || (money < price))
		{
			return;
		}
		final int allowed = (int) Math.min(count, money / price);
		final int n = allowed - AiSupplyShare.buyOnMarket(bot, p, id, allowed, price + 1, money);
		if (n <= 0)
		{
			return;
		}
		final Npc seller = AiSocial.findNpc(p, 5000, npc -> ((npc.getId() == AiTraders.counterNpc()) && (AiTraders.counterPrice(id) == price))
			|| ((npc.getId() != AiBrain.GM_SHOP_NPC) && (AiKb.shopPrice(npc.getId(), id) == price)));
		if (seller != null)
		{
			if (AiTraders.luxuryAt(seller.getId()))
			{
				AiTraders.buy(p, seller, id, n);
			}
			else
			{
				AiSocial.buyFromNpc(p, id, n, price, seller);
			}
		}
	}

	private static int batches(Player p, Formula f, int want)
	{
		final int mana = Math.max(0, (int) (p.getCurrentMp() - p.getMaxMp() * 0.35));
		return Math.min(MAX_BATCHES, Math.min(AiShotKit.crafts(want, f.recipe().getCount()), mana / f.bill().mp()));
	}

	private static int make(AiBot bot, Player p, Formula f, int want, long remaining, boolean supply)
	{
		final RecipeList r = f.recipe();
		final int id = r.getItemId();
		final ItemTemplate out = ItemData.getInstance().getTemplate(id);
		int batches = batches(p, f, want);
		if ((batches <= 0) || (out == null) || !AiBag.roomFor(p, id))
		{
			return 0;
		}
		// Secure crystals first. A missing crystal must not lead to repeated purchases of useless ore.
		final List<Integer> inputs = f.bill().cost().keySet().stream().sorted(Comparator.comparing(AiBrain::isOre)).toList();
		for (int part : inputs)
		{
			final int per = f.bill().cost().get(part);
			final var stack = p.getInventory().getItemByItemId(part);
			if ((stack != null) && AiRaid.reservedLoot(bot, stack))
			{
				return 0;
			}
			if (remaining > 0)
			{
				final int before = p.getAdena();
				source(bot, p, part, (per * batches) - availableMaterial(bot, p, part, supply), remaining);
				remaining -= Math.max(0, before - p.getAdena());
			}
			batches = Math.min(batches, availableMaterial(bot, p, part, supply) / per);
			if (batches == 0)
			{
				return 0;
			}
		}
		synchronized (AiBazaar.LOCK)
		{
			final Bill bill = f.bill().times(batches);
			final int made = bill.gain().get(id);
			if (!ready(p) || !known(p, r) || (p.getCurrentMp() < bill.mp()) || !p.isInsideZone(ZoneId.PEACE)
				|| (bag(p, id) > (Integer.MAX_VALUE - made)) || !AiBag.roomFor(p, id) || !p.getInventory().validateWeight((long) made * out.getWeight()))
			{
				return 0;
			}
			for (var e : bill.cost().entrySet())
			{
				final int part = e.getKey();
				final int lack = e.getValue() - bag(p, part);
				if ((availableMaterial(bot, p, part, supply) < e.getValue()) || ((lack > 0) && (AiSocial.withdraw(p, part, lack, null, true) != lack)))
				{
					return 0;
				}
			}
			final Map<Integer, Integer> paid = new HashMap<>();
			boolean done = false;
			try
			{
				for (var e : bill.cost().entrySet())
				{
					if (!p.destroyItemByItemId(ItemProcessType.CRAFT, e.getKey(), e.getValue(), null, false))
					{
						return 0;
					}
					paid.put(e.getKey(), e.getValue());
				}
				done = p.addItem(ItemProcessType.CRAFT, id, made, null, false) != null;
				if (done)
				{
					p.reduceCurrentMp(bill.mp());
					AiItemNotices.crafted(p, id, made);
					if (AiArtisans.worker(bot))
					{
						AiDebugLog.log(bot.getName(), "SHOTS", "CRAFTED #" + id + " x" + made + " " + (supply ? "supply" : "market") + " spent " + paid);
					}
				}
				return done ? made : 0;
			}
			finally
			{
				if (!done)
				{
					paid.forEach((part, n) -> p.addItem(ItemProcessType.CRAFT, part, n, null, false));
				}
			}
		}
	}
}
