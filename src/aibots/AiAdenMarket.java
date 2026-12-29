package org.l2jmobius.gameserver.aibots;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;

/** The market for Alt+B: the lots, the player's deals and the prices of the finished deals by day. The shapes are Market of aden.ts. */
final class AiAdenMarket
{
	private static final Logger LOGGER = Logger.getLogger(AiAdenMarket.class.getName());
	private static final Path FILE = Path.of("data", "aibots", "market_prices.json");
	static final int DAYS = 60;

	/** Guards the prices; the deals wait for it, so nobody writes a file under it. */
	private static final Object LOCK = new Object();
	/** Keeps the writes of the file in order; taken before {@link #LOCK}. */
	private static final Object WRITING = new Object();
	/** "itemId" or "itemId+enchant" -> day -> the lowest price, all the adena paid, the highest price, pieces. */
	private static final Map<String, TreeMap<String, long[]>> PRICES = new HashMap<>();
	private static boolean _dirty;

	private AiAdenMarket()
	{
	}

	// ---------------------------------------------------------------- the prices

	/** A deal is done, the lines of the lot are still as they were before it. Called under the lock of {@link AiBazaar}. */
	static void sold(AiBazaar.Lot lot, int[] qty, boolean offer)
	{
		try
		{
			if (AiCraftLab.labSide(lot.owner))
			{
				return;
			}
			synchronized (LOCK)
			{
				_dirty |= add(PRICES, LocalDate.now().toString(), lot, qty, offer);
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiAdenMarket: the price of lot #" + lot.id + " is not recorded", e);
		}
	}

	/** Only a clear price of one piece counts: no barter, no accepted offer, no bundle of several items. */
	static boolean add(Map<String, TreeMap<String, long[]>> prices, String day, AiBazaar.Lot lot, int[] qty, boolean offer)
	{
		if (offer || (!lot.perUnit && ((lot.lines.size() != 1) || !lot.items.isEmpty())))
		{
			return false;
		}
		boolean added = false;
		for (int i = 0; i < qty.length; i++)
		{
			final AiBazaar.Line l = lot.lines.get(i);
			final int n = qty[i];
			final long paid = !lot.perUnit ? lot.adena : l.unitItems.isEmpty() ? l.unitAdena * n : 0;
			if ((n <= 0) || (paid <= 0))
			{
				continue;
			}
			final long unit = Math.max(1, Math.round((double) paid / n));
			prices.computeIfAbsent(l.enchant > 0 ? l.itemId + "+" + l.enchant : String.valueOf(l.itemId), k -> new TreeMap<>()).merge(day, new long[]
			{
				unit,
				paid,
				unit,
				n
			}, (a, b) -> new long[]
			{
				Math.min(a[0], b[0]),
				a[1] + b[1],
				Math.max(a[2], b[2]),
				a[3] + b[3]
			});
			added = true;
		}
		return added;
	}

	static void trim(Map<String, TreeMap<String, long[]>> prices, LocalDate today)
	{
		final String first = today.minusDays(DAYS - 1).toString();
		prices.values().forEach(days -> days.headMap(first).clear());
		prices.values().removeIf(TreeMap::isEmpty);
	}

	/** The rows PriceDay of aden.ts. */
	static Map<String, Object> rows(Map<String, TreeMap<String, long[]>> prices)
	{
		final Map<String, Object> out = new LinkedHashMap<>();
		prices.forEach((key, days) -> out.put(key, days.entrySet().stream().map(e -> List.of(e.getKey(), e.getValue()[0], Math.round((double) e.getValue()[1] / e.getValue()[3]), e.getValue()[2], e.getValue()[3])).toList()));
		return out;
	}

	// ---------------------------------------------------------------- the answer

	/** @param viewer {@code null} - what a stranger may see */
	static String json(Player viewer)
	{
		final String name = viewer == null ? null : viewer.getName();
		final int id = viewer == null ? 0 : viewer.getObjectId();
		final List<AiBazaar.Lot> seen = new ArrayList<>();
		final List<AiBazaar.Hist> history;
		synchronized (AiBazaar.LOCK)
		{
			for (AiBazaar.Lot l : AiBazaar.lotsFor(name))
			{
				if (l.visibleTo(name))
				{
					seen.add(copy(l));
				}
			}
			history = AiBazaar.history(id);
		}
		seen.sort(Comparator.comparingLong((AiBazaar.Lot l) -> l.created).reversed());
		final List<Object> lots = new ArrayList<>();
		for (AiBazaar.Lot l : seen)
		{
			final boolean mine = l.ownerId == id;
			if (mine || AiBazaar.offered(l)) // Outside the lock: it may ask the database about an offline owner.
			{
				lots.add(lot(l, mine));
			}
		}
		final Map<String, Object> prices;
		synchronized (LOCK)
		{
			prices = rows(PRICES);
		}
		final Map<String, Object> names = new LinkedHashMap<>();
		for (String key : prices.keySet())
		{
			names.computeIfAbsent(key.split("\\+")[0], item -> Map.of("name", AiBazaar.name(Integer.parseInt(item)), "icon", AiBazaar.icon(Integer.parseInt(item))));
		}
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("lots", lots);
		out.put("history", history.stream().map(h -> Map.of("time", h.time(), "text", h.text())).toList());
		out.put("prices", prices);
		out.put("names", names);
		return AiBehavior.toJson(out);
	}

	/** A deal changes the lines of a lot while we read it. */
	private static AiBazaar.Lot copy(AiBazaar.Lot l)
	{
		final AiBazaar.Lot out = new AiBazaar.Lot(l.id, l.kind, l.ownerId, l.owner, l.bot, l.perUnit, l.created, l.expires);
		out.adena = l.adena;
		out.items.addAll(l.items);
		for (AiBazaar.Line x : l.lines)
		{
			final AiBazaar.Line line = new AiBazaar.Line(x.itemId, x.count, x.enchant, x.objectId, x.augment);
			line.unitAdena = x.unitAdena;
			line.unitItems.addAll(x.unitItems);
			out.lines.add(line);
		}
		return out;
	}

	private static Map<String, Object> lot(AiBazaar.Lot l, boolean mine)
	{
		final List<Object> lines = new ArrayList<>();
		for (AiBazaar.Line x : l.lines)
		{
			final ItemTemplate t = ItemData.getInstance().getTemplate(x.itemId);
			final String grade = t == null ? "NG" : AiBazaarBoard.grade(t);
			final Map<String, Object> line = new LinkedHashMap<>();
			line.put("id", x.itemId);
			line.put("name", AiBazaar.name(x.itemId));
			line.put("icon", AiBazaar.icon(x.itemId));
			line.put("grade", "NG".equals(grade) ? "" : grade);
			line.put("category", AiBazaar.category(x.itemId));
			line.put("count", x.count);
			line.put("enchant", x.enchant);
			line.put("unit", l.perUnit ? x.unitAdena : 0);
			line.put("barter", words(x.unitItems));
			line.put("fair", t == null ? 0 : AiBazaar.fair(x.itemId, x.enchant));
			lines.add(line);
		}
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", l.id);
		out.put("kind", l.kind.name());
		out.put("owner", l.owner);
		out.put("bot", l.bot);
		out.put("mine", mine);
		out.put("perUnit", l.perUnit);
		out.put("expires", l.expires);
		out.put("adena", l.perUnit ? 0 : l.adena);
		out.put("barter", words(l.items));
		out.put("lines", lines);
		return out;
	}

	private static String words(List<AiBazaar.Want> items)
	{
		return items.isEmpty() ? "" : AiBazaar.priceWords(0, items);
	}

	// ---------------------------------------------------------------- the file

	static String text(Map<String, TreeMap<String, long[]>> prices)
	{
		final Map<String, Object> all = new LinkedHashMap<>();
		prices.forEach((key, days) ->
		{
			final Map<String, Object> rows = new LinkedHashMap<>();
			days.forEach((day, p) -> rows.put(day, List.of(p[0], p[1], p[2], p[3])));
			all.put(key, rows);
		});
		return AiBehavior.toJson(all);
	}

	static Map<String, TreeMap<String, long[]>> parse(String text)
	{
		final Map<String, TreeMap<String, long[]>> out = new HashMap<>();
		((Map<?, ?>) AiData.parseJson(text)).forEach((key, rows) ->
		{
			final TreeMap<String, long[]> days = new TreeMap<>();
			((Map<?, ?>) rows).forEach((day, p) -> days.put((String) day, ((List<?>) p).stream().mapToLong(n -> ((Double) n).longValue()).toArray()));
			out.put((String) key, days);
		});
		return out;
	}

	/** Called by {@link AiAdenDiary#start}. */
	static void load()
	{
		AiAdenDiary.load(FILE, text ->
		{
			final Map<String, TreeMap<String, long[]>> prices = parse(text);
			synchronized (LOCK)
			{
				PRICES.putAll(prices);
			}
		});
	}

	/** Called by {@link AiAdenDiary#save}, every minute. */
	static void save()
	{
		synchronized (WRITING)
		{
			final String text;
			synchronized (LOCK)
			{
				trim(PRICES, LocalDate.now());
				if (!_dirty)
				{
					return;
				}
				_dirty = false;
				text = text(PRICES);
			}
			AiChronicle.writeAtomic(FILE, text);
		}
	}

	/** A new game: no deals yet. */
	static void forgetAll()
	{
		synchronized (WRITING)
		{
			synchronized (LOCK)
			{
				PRICES.clear();
				_dirty = false;
			}
			AiChronicle.writeAtomic(FILE, "{}");
		}
	}
}
