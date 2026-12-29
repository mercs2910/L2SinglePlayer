package org.l2jmobius.gameserver.aibots;

import java.lang.ref.WeakReference;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;

/** Personal crew journal. Item hooks only enqueue facts. Database I/O and progress checks run on the crew tick. */
final class AiNotices
{
	private static final Logger LOG = Logger.getLogger(AiNotices.class.getName());
	private static final Map<Integer, AiNotices> BOXES = new ConcurrentHashMap<>();
	private static final int LIMIT = 60;
	private static final long SNOOZE = 30 * 60;
	private static boolean ready;

	private final int owner;
	private final ArrayBlockingQueue<Event> queue = new ArrayBlockingQueue<>(128);
	private final List<Entry> rows = new ArrayList<>();
	private final Map<Integer, Progress> last = new HashMap<>();
	private final Map<Integer, Long> declined = new HashMap<>();
	private WeakReference<Player> session = new WeakReference<>(null);
	private long next;
	private int serial, read, fresh;
	private boolean muted, loaded, dirty;

	private record Event(String who, String kind, String text, int item) {}
	private record Progress(int level, int job, Set<Integer> recipes) {}
	private record Entry(int id, long at, String kind, String who, String text, int item, int amount, int worker, int job, boolean pending)
	{
		Entry close(String message)
		{
			return new Entry(id, at, kind, who, message, item, amount, worker, job, false);
		}

		Map<String, Object> fields(int read)
		{
			return Map.of("id", id, "at", at, "kind", kind, "who", who, "text", text, "item", item,
				"amount", amount, "pending", pending, "read", id <= read, "classId", job);
		}

		List<Object> saved()
		{
			return List.of(id, at, kind, who, text, item, amount, worker, job, pending);
		}

		static Entry load(List<?> a)
		{
			return new Entry(num(a.get(0)), ((Number) a.get(1)).longValue(), (String) a.get(2), (String) a.get(3), (String) a.get(4),
				num(a.get(5)), num(a.get(6)), num(a.get(7)), num(a.get(8)), Boolean.TRUE.equals(a.get(9)));
		}
	}

	private AiNotices(int owner)
	{
		this.owner = owner;
	}

	private static int num(Object n)
	{
		return ((Number) n).intValue();
	}

	private static synchronized void init() throws SQLException
	{
		if (!ready)
		{
			try (var con = DatabaseFactory.getConnection(); var st = con.createStatement())
			{
				st.executeUpdate("CREATE TABLE IF NOT EXISTS ai_crew_notices (owner_id INT UNSIGNED PRIMARY KEY, state MEDIUMTEXT NOT NULL,"
					+ " FOREIGN KEY (owner_id) REFERENCES characters(charId) ON DELETE CASCADE) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
			}
			ready = true;
		}
	}

	private void load() throws SQLException
	{
		if (loaded) return;
		init();
		try (var con = DatabaseFactory.getConnection(); var st = con.prepareStatement("SELECT state FROM ai_crew_notices WHERE owner_id=?"))
		{
			st.setInt(1, owner);
			try (var rs = st.executeQuery())
			{
				if (rs.next())
				{
					final var data = (Map<?, ?>) AiData.parseJson(rs.getString(1));
					serial = num(data.get("serial"));
					read = num(data.get("read"));
					muted = Boolean.TRUE.equals(data.get("muted"));
					rows.clear();
					for (Object row : (List<?>) data.get("rows"))
					{
						rows.add(Entry.load((List<?>) row));
					}
					for (Object row : (List<?>) data.get("later"))
					{
						final var pair = (List<?>) row;
						declined.put(num(pair.get(0)), ((Number) pair.get(1)).longValue());
					}
				}
			}
		}
		loaded = true;
	}

	private void save() throws SQLException
	{
		if (!dirty) return;
		final String state = AiConsole.json(Map.of("serial", serial, "read", read, "muted", muted, "rows",
			rows.stream().map(Entry::saved).toList(), "later", declined.entrySet().stream().map(e -> List.of(e.getKey(), e.getValue())).toList()));
		try (var con = DatabaseFactory.getConnection(); var st = con.prepareStatement(
			"INSERT INTO ai_crew_notices(owner_id,state) VALUES(?,?) ON DUPLICATE KEY UPDATE state=VALUES(state)"))
		{
			st.setInt(1, owner);
			st.setString(2, state);
			st.executeUpdate();
			dirty = false;
		}
	}

	private static AiNotices box(Player owner)
	{
		return BOXES.computeIfAbsent(owner.getObjectId(), AiNotices::new);
	}

	/** Never attribute a clan member's haul to the leader or notify on an unrelated public bot. */
	static void event(Player receiver, String kind, String text, int item)
	{
		if ((receiver == null) || !receiver.isOnline()) return;
		try
		{
			final AiBot bot = AiBotManager.getInstance().getBot(receiver.getName());
			final Player captain;
			if (bot != null)
			{
				if (bot.getPlayer() != receiver) return;
				captain = AiArtisans.worker(bot) ? AiArtisans.owner(bot) : AiCrew.captain(bot);
			}
			else
			{
				if (AiBotManager.getInstance().isBot(receiver)) return;
				captain = receiver;
			}
			if ((captain != null) && captain.isOnline() && (World.getPlayer(captain.getObjectId()) == captain))
			{
				final String who = bot == null ? receiver.getName() : AiCompanion.title(receiver.getName());
				box(captain).queue.offer(new Event(who, kind, text, item));
				if ((bot != null) && !kind.equals("loot")) AiArtisanLog.notice(receiver, "work", text, item);
			}
		}
		catch (RuntimeException e)
		{
			LOG.log(Level.WARNING, "Cannot queue crew event", e);
		}
	}

	private void add(Event e, int amount, int worker, int job, boolean alert)
	{
		final var entry = new Entry(++serial, System.currentTimeMillis() / 1000, e.kind, e.who, e.text, e.item, amount, worker, job, amount > 0);
		rows.addFirst(entry);
		if (rows.size() > LIMIT)
		{
			int pos = rows.size() - 1;
			while ((pos > 0) && rows.get(pos).pending) pos--;
			rows.remove(pos);
		}
		if (alert) fresh = entry.id;
		if (worker > 0) AiArtisanLog.notice(World.getPlayer(worker), amount > 0 ? "alert" : "work", e.text, e.item);
		dirty = true;
	}

	private void drain()
	{
		for (Event e; (e = queue.poll()) != null;)
		{
			add(e, 0, 0, 0, true);
		}
	}

	private static Map<Integer, AiBot> roster(Player captain)
	{
		final Map<Integer, AiBot> bots = new LinkedHashMap<>();
		for (var bot : Stream.concat(AiCrew.crew(captain).stream(), AiArtisans.members(captain).stream()).toList())
		{
			final Player p = bot.getPlayer();
			if ((p != null) && p.isOnline()) bots.put(p.getObjectId(), bot);
		}
		return bots;
	}

	private void progress(Player p)
	{
		final int id = p.getObjectId();
		final var known = Stream.concat(p.getDwarvenRecipeBook().stream(), p.getCommonRecipeBook().stream()).toList();
		final var state = new Progress(p.getLevel(), p.getPlayerClass().getId(), known.stream().map(r -> r.getId()).collect(Collectors.toSet()));
		final Progress old = last.put(id, state);
		if (old == null) return;
		final String who = AiCompanion.title(p.getName());
		if (state.level > old.level)
		{
			add(new Event(who, "level", "Досягнуто " + state.level + "-го рівня", 0), 0, id, state.job, true);
		}
		if (state.job != old.job)
		{
			declined.remove(id);
			add(new Event(who, "class", "Нова професія · " + AiCrewProf.title(p.getPlayerClass()), 0), 0, id, state.job, true);
		}
		for (var r : known)
		{
			if (!old.recipes.contains(r.getId()))
			{
				add(new Event(who, "recipe", "Вивчено рецепт", r.getItemId()), 0, id, state.job, true);
			}
		}
	}

	private void updateRequests(Map<Integer, AiBot> bots)
	{
		final long now = System.currentTimeMillis() / 1000;
		declined.values().removeIf(until -> until <= now);
		for (int i = 0; i < rows.size(); i++)
		{
			final Entry r = rows.get(i);
			if (r.pending && !bots.containsKey(r.worker))
			{
				rows.set(i, r.close("Запит закрито · персонаж поза групою"));
				dirty = true;
			}
		}
		for (var pair : bots.entrySet())
		{
			final int worker = pair.getKey();
			final Player p = pair.getValue().getPlayer();
			if (p == null) continue;
			final var job = p.getPlayerClass();
			final int amount = AiTuition.need(pair.getValue());
			final Entry old = rows.stream().filter(e -> e.pending && (e.worker == worker)).findFirst().orElse(null);
			if (old != null)
			{
				if ((old.job == job.getId()) && (old.amount == amount)) continue;
				if (amount > 0)
				{
					rows.remove(old); // A different amount requires a new confirmation and a new ID.
				}
				else
				{
					rows.set(rows.indexOf(old), old.close("Запит закрито · допомога вже не потрібна"));
				}
				dirty = true;
			}
			if ((amount > 0) && !declined.containsKey(worker))
			{
				final String tier = switch (job.level()) { case 0 -> "першу"; case 1 -> "другу"; default -> "третю"; };
				add(new Event(AiCompanion.title(p.getName()), "request", "Бракує адени на " + tier + " професію", 0),
					amount, worker, job.getId(), old == null);
			}
		}
	}

	private String command(Player captain, String cmd)
	{
		if (cmd.equals("view")) return "";
		if (cmd.equals("mute 1") || cmd.equals("mute 0"))
		{
			muted = cmd.endsWith("1");
			dirty = true;
			return muted ? "Спливаючі сповіщення вимкнено" : "Спливаючі сповіщення увімкнено";
		}
		final String[] args = cmd.split(" ", 2);
		if (args.length != 2) return "Невідома дія.";
		final int id;
		try { id = Integer.parseInt(args[1]); }
		catch (NumberFormatException ex) { return "Невідома подія."; }
		final Entry r = rows.stream().filter(row -> row.id == id).findFirst().orElse(null);
		if (r == null) return "Подія вже недоступна.";
		if (args[0].equals("read"))
		{
			read = Math.max(read, id);
			dirty = true;
			return "";
		}
		if (!r.pending) return "Цей запит уже закрито.";
		if (args[0].equals("no"))
		{
			declined.put(r.worker, (System.currentTimeMillis() / 1000) + SNOOZE);
			rows.set(rows.indexOf(r), r.close("Відхилено · без списання адени"));
			dirty = true;
			return "Запит відхилено. Повторне нагадування через 30 хв.";
		}
		if (!args[0].equals("yes")) return "Невідома дія.";
		final var bots = roster(captain);
		final AiBot bot = bots.get(r.worker);
		final String error = AiTuition.pay(captain, bot, r.job, r.amount);
		if (error != null)
		{
			updateRequests(bots);
			return error;
		}
		rows.set(rows.indexOf(r), r.close("Сплачено за професію"));
		dirty = true;
		progress(bot.getPlayer());
		return "Професію отримано · сплачено " + r.amount + " адени";
	}

	private Map<String, Object> snapshot(String note, boolean reply)
	{
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("rows", rows.stream().map(r -> r.fields(read)).toList());
		out.put("muted", muted);
		out.put("note", note);
		if (reply) out.put("reply", true);
		if (!muted && (fresh > read)) out.put("fresh", fresh);
		fresh = 0;
		return out;
	}

	static Map<String, Object> handle(Player captain, String cmd)
	{
		final AiNotices box = box(captain);
		synchronized (box)
		{
			try
			{
				box.load();
				box.drain();
				final String note = box.command(captain, cmd);
				box.save();
				return box.snapshot(note, true);
			}
			catch (SQLException | RuntimeException e)
			{
				LOG.log(Level.WARNING, "Cannot update notices for " + box.owner, e);
				return box.snapshot("Не вдалося оновити журнал. Перевір стан персонажа.", true);
			}
		}
	}

	static void tick(Player captain, long now)
	{
		AiArtisanLog.tick(captain, now);
		final AiNotices box = box(captain);
		synchronized (box)
		{
			final boolean login = box.session.get() != captain;
			if (!login && (now < box.next)) return;
			box.next = now + 3000;
			try
			{
				box.load();
				box.drain();
				final var bots = roster(captain);
				for (var bot : bots.values())
				{
					final Player p = bot.getPlayer();
					if (p != null) box.progress(p);
				}
				box.updateRequests(bots);
				final boolean push = login || box.dirty;
				box.save();
				if (push)
				{
					AiCrewDesk.send(captain, Map.of("notices", box.snapshot("", false)));
				}
				box.session = new WeakReference<>(captain);
			}
			catch (SQLException | RuntimeException e)
			{
				LOG.log(Level.WARNING, "Cannot check notices for " + box.owner, e);
			}
		}
	}

	static void departures()
	{
		AiArtisanLog.departures();
		BOXES.forEach((id, box) ->
		{
			final Player p = World.getPlayer(id);
			if ((p == null) || !p.isOnline())
			{
				synchronized (box)
				{
					try
					{
						box.load();
						box.drain();
						box.save();
						BOXES.remove(id, box);
					}
					catch (SQLException | RuntimeException e)
					{
						LOG.log(Level.WARNING, "Cannot save notices for " + id, e);
					}
				}
			}
		});
	}

	static void clear()
	{
		AiArtisanLog.clear();
		BOXES.clear();
	}
}
