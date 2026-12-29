package org.l2jmobius.gameserver.aibots;

import java.sql.SQLException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.config.GeneralConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enums.ItemLocation;
import org.l2jmobius.gameserver.entity.item.holders.ItemHolder;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;

/** Per-captain counters. A rest pauses the same report. Inventory callbacks never query the database. */
final class AiArtisanLog
{
	private static final Logger LOG = Logger.getLogger(AiArtisanLog.class.getName());
	private static final Map<Integer, AiArtisanLog> LOGS = new ConcurrentHashMap<>();
	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
	private static final int EVENTS = 60, ITEMS = 80, EVENT_CHARS = 3400;
	private static boolean ready;

	private final int owner;
	private final Object io = new Object();
	private final Map<Integer, long[]> items = new LinkedHashMap<>();
	private final List<List<String>> events = new ArrayList<>();
	private long activeMs, lastTick, kills, revision, saved;
	private volatile long nextSave;
	private volatile boolean loaded;

	private AiArtisanLog(int owner)
	{
		this.owner = owner;
	}

	static void plug()
	{
		try
		{
			final BiConsumer<Player, ItemHolder> sink = AiArtisanLog::loot;
			Player.class.getField("AIBOTS_HAUL").set(null, sink);
		}
		catch (ReflectiveOperationException e)
		{
			LOG.warning("Artisan loot counts require the H41 Player hooks: " + e);
		}
		Runtime.getRuntime().addShutdownHook(new Thread(AiArtisanLog::saveAll, "artisan-log-save"));
	}

	private static AiArtisanLog log(int id)
	{
		return LOGS.computeIfAbsent(id, AiArtisanLog::new);
	}

	private static int owner(Player worker)
	{
		final AiBot bot = worker == null ? null : AiBotManager.getInstance().getBot(worker.getName());
		if ((bot == null) || (bot.getPlayer() != worker)) return 0;
		final Player captain = AiArtisans.owner(bot);
		return captain == null ? 0 : captain.getObjectId();
	}

	private synchronized void note(String kind, String text)
	{
		events.addFirst(List.of(LocalTime.now().format(CLOCK), kind, text));
		if (events.size() > EVENTS)
		{
			// Keep recent commands and warnings visible even after many common drops.
			int last = EVENTS;
			if ("loot".equals(kind))
			{
				while ((last >= 40) && !"loot".equals(events.get(last).get(1))) last--;
				if (last < 40) last = EVENTS;
			}
			events.remove(last);
		}
		revision++;
	}

	static void event(Player captain, String kind, String text)
	{
		if (captain != null) log(captain.getObjectId()).note(kind, text);
	}

	static void notice(Player worker, String kind, String text, int item)
	{
		final int id = owner(worker);
		if (id > 0)
		{
			final String detail = item > 0 ? " · " + name(item) : "";
			log(id).note(kind, AiCompanion.title(worker.getName()) + " · " + text + detail);
		}
	}

	private static String name(int item)
	{
		final var template = ItemData.getInstance().getTemplate(item);
		return template == null ? "#" + item : template.getName();
	}

	static void kill(Player killer)
	{
		final int id = owner(killer);
		if (id <= 0) return;
		final AiArtisanLog log = log(id);
		synchronized (log)
		{
			log.kills++;
			log.revision++;
		}
	}

	private static void loot(Player worker, ItemHolder drop)
	{
		try
		{
			final int id = owner(worker);
			if ((id <= 0) || (drop.getCount() <= 0)) return;
			// A server with multiple drops disabled creates just one non-stackable item per award.
			final int count = ((drop.getCount() > 1) && !GeneralConfig.MULTIPLE_ITEM_DROP
				&& !ItemData.getInstance().getTemplate(drop.getId()).isStackable()) ? 1 : drop.getCount();
			log(id).record(worker, drop.getId(), count, false);
		}
		catch (RuntimeException e)
		{
			LOG.log(Level.WARNING, "Cannot record artisan loot", e);
		}
	}

	static void deposited(int storeOwner, Player worker, int item, int count)
	{
		try
		{
			if ((storeOwner > 0) && (count > 0) && (owner(worker) == storeOwner)) log(storeOwner).record(worker, item, count, true);
		}
		catch (RuntimeException e)
		{
			LOG.log(Level.WARNING, "Cannot record artisan deposit", e);
		}
	}

	private synchronized void record(Player worker, int item, int count, boolean stored)
	{
		final long[] totals = items.computeIfAbsent(item, ignored -> new long[2]);
		totals[stored ? 1 : 0] += count;
		revision++;
		if ((item != Inventory.ADENA_ID) || stored)
		{
			note("loot", AiCompanion.title(worker.getName()) + (stored ? " · на склад · " : " · здобуто · ") + name(item) + " ×" + count);
		}
	}

	private synchronized void clock(boolean active, long now)
	{
		// Never bridge a logout, a pause or a long server stall.
		if (active && (lastTick > 0) && (now > lastTick) && (now - lastTick <= 5000))
		{
			activeMs += now - lastTick;
			revision++;
		}
		lastTick = active ? now : 0;
	}

	static void tick(Player captain, long now)
	{
		final boolean active = !AiArtisans.members(captain).isEmpty();
		final int id = captain.getObjectId();
		final AiArtisanLog log = active ? log(id) : LOGS.get(id);
		if (log == null) return;
		log.clock(active, now);
		if (now >= log.nextSave)
		{
			log.nextSave = now + 5000;
			log.sync(true);
		}
	}

	/** A failed read cannot safely become the zero point of a new order. */
	static long collected(Player captain, int item)
	{
		final AiArtisanLog log = log(captain.getObjectId());
		if (!log.loaded && !log.sync(false)) return -1;
		synchronized (log)
		{
			return log.collected(item);
		}
	}

	private long collected(int item)
	{
		final long[] totals = items.get(item);
		return totals == null ? 0 : totals[0];
	}

	static Map<String, Object> describe(Player captain)
	{
		final AiArtisanLog log = log(captain.getObjectId());
		if (!log.loaded) log.sync(false);
		// Count actual carried stock separately. A deposit can include older supplies, and a worker can consume or trade a drop.
		final Map<Integer, Long> bags = new HashMap<>();
		for (AiBot bot : AiArtisans.members(captain))
		{
			final Player worker = bot.getPlayer();
			if (worker == null) continue;
			for (var item : worker.getInventory().getItems())
			{
				if ((item.getItemLocation() == ItemLocation.INVENTORY) && (item.getOwnerId() == worker.getObjectId()) && (item.getCount() > 0))
				{
					bags.merge(item.getId(), (long) item.getCount(), Long::sum);
				}
			}
		}
		synchronized (log)
		{
			final var rows = log.rows(true);
			final var carried = rows.stream().map(row -> row.get(0).intValue())
				.map(id -> List.<Number>of(id, bags.getOrDefault(id, 0L))).toList();
			final List<List<String>> recent = new ArrayList<>();
			int left = EVENT_CHARS;
			for (var event : log.events)
			{
				left -= AiConsole.json(event).length() + 1;
				if (left < 0) break;
				recent.add(event);
			}
			return Map.of("seconds", log.activeMs / 1000, "kills", log.kills, "adena", log.collected(Inventory.ADENA_ID),
				"items", rows, "bags", carried, "events", recent);
		}
	}

	private List<List<Number>> rows(boolean forDesk)
	{
		final var entries = items.entrySet().stream();
		// Limit only the packet. Even a rare material outside the list still advances an order.
		final var selected = forDesk ? entries.filter(e -> e.getKey() != Inventory.ADENA_ID)
			.sorted((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0])).limit(ITEMS) : entries;
		return selected.map(e -> List.<Number>of(e.getKey(), e.getValue()[0], e.getValue()[1])).toList();
	}

	private static synchronized void init() throws SQLException
	{
		if (ready) return;
		try (var con = DatabaseFactory.getConnection(); var st = con.createStatement())
		{
			st.executeUpdate("CREATE TABLE IF NOT EXISTS ai_artisan_log (owner_id INT UNSIGNED PRIMARY KEY, state MEDIUMTEXT NOT NULL,"
				+ " FOREIGN KEY (owner_id) REFERENCES characters(charId) ON DELETE CASCADE) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
		}
		ready = true;
	}

	/** Loot may arrive before first login tick or while the database is busy. Merge the saved baseline exactly once. */
	private void load() throws SQLException
	{
		init();
		try (var con = DatabaseFactory.getConnection(); var st = con.prepareStatement("SELECT state FROM ai_artisan_log WHERE owner_id=?"))
		{
			st.setInt(1, owner);
			try (var rs = st.executeQuery())
			{
				if (rs.next())
				{
					final var data = (Map<?, ?>) AiData.parseJson(rs.getString(1));
					final long ms = ((Number) data.get("ms")).longValue();
					final long defeated = ((Number) data.get("kills")).longValue();
					final var previous = new LinkedHashMap<Integer, long[]>();
					final var history = new ArrayList<List<String>>();
					for (Object row : (List<?>) data.get("items"))
					{
						final var a = (List<?>) row;
						previous.put(((Number) a.get(0)).intValue(), new long[]{((Number) a.get(1)).longValue(), ((Number) a.get(2)).longValue()});
					}
					for (Object row : (List<?>) data.get("events"))
					{
						final var a = (List<?>) row;
						history.add(List.of((String) a.get(0), (String) a.get(1), (String) a.get(2)));
					}
					synchronized (this)
					{
						activeMs += ms;
						kills += defeated;
						previous.forEach((id, counts) ->
						{
							final long[] totals = items.computeIfAbsent(id, ignored -> new long[2]);
							totals[0] += counts[0];
							totals[1] += counts[1];
						});
						events.addAll(history.subList(0, Math.min(EVENTS - events.size(), history.size())));
					}
				}
			}
		}
		loaded = true;
	}

	/** Serialize database operations, but release the counters' lock while waiting for SQL. */
	private boolean sync(boolean save)
	{
		synchronized (io)
		{
			try
			{
				if (!loaded) load();
				final long version;
				final Map<String, Object> data;
				synchronized (this)
				{
					if (!save || (saved == revision)) return true;
					version = revision;
					data = Map.of("ms", activeMs, "kills", kills, "items", rows(false), "events", List.copyOf(events));
				}
				try (var con = DatabaseFactory.getConnection(); var st = con.prepareStatement(
					"INSERT INTO ai_artisan_log(owner_id,state) VALUES(?,?) ON DUPLICATE KEY UPDATE state=VALUES(state)"))
				{
					st.setInt(1, owner);
					st.setString(2, AiConsole.json(data));
					st.executeUpdate();
					saved = version;
				}
				return true;
			}
			catch (SQLException | RuntimeException e)
			{
				LOG.log(Level.WARNING, "Cannot update artisan report for " + owner, e);
				return false;
			}
		}
	}

	static void departures()
	{
		LOGS.forEach((id, log) ->
		{
			final Player p = World.getPlayer(id);
			if ((p == null) || !p.isOnline())
			{
				log.clock(false, 0);
				if (log.sync(true))
				{
					synchronized (log)
					{
						if (log.saved == log.revision) LOGS.remove(id, log);
					}
				}
			}
		});
	}

	static void saveAll()
	{
		LOGS.values().forEach(log -> log.sync(true));
	}

	static void clear()
	{
		LOGS.clear();
	}
}
