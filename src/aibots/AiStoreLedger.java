package org.l2jmobius.gameserver.aibots;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;

/**
 * Only orders, permissions and the recent log live here. The single source of
 * truth for quantities and unique gear is items.loc = SHAREDWH. All changes
 * are serialized on the corresponding AiStoreBox.
 */
final class AiStoreLedger
{
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM HH:mm");
	private static volatile boolean ready;
	static final int LIMIT = 14;
	final int owner;
	final Map<Integer, Integer> scrap = new LinkedHashMap<>();
	final Map<Integer, Job> jobs = new LinkedHashMap<>();
	final Map<String, Long> snoozed = new HashMap<>();
	final List<String> log = new ArrayList<>();
	// Missing on older ledgers. Only the captain can change this setting.
	static final int OFF = 0;
	static final int MATERIALS = 1;
	static final int ALL = 2;
	int auto = ALL;
	// One approval for one named attempt. The active job always holds only the unpaid remainder.
	int forge;
	private record Grant(int who, int type, int count) {}
	private final Map<Integer, Grant> grants = new HashMap<>();
	private int serial;
	private boolean dirty;

	record Job(int id, int who, String name, String reason, int n, int object, int type, int enchant,
		long augmentation, int recipe, int scrap, int smith, String terms, int recipient, int goal)
	{
		boolean service()
		{
			return (recipe >= AiStoreWork.DUAL) && (recipe <= AiStoreWork.FORGE);
		}

		boolean forge()
		{
			return recipe == AiStoreWork.FORGE;
		}

		String key()
		{
			if (service())
			{
				return "service/" + recipient + "/" + type + "/" + goal + "/" + recipe;
			}
			return object > 0 ? who + "/" + type : "craft/" + recipe + "/" + scrap;
		}

		List<Object> fields()
		{
			return List.of(id, who, name, reason, n, object, type, enchant, augmentation, recipe, scrap, smith, terms, recipient, goal);
		}

		static Job read(List<?> a)
		{
			return new Job(num(a, 0), num(a, 1), (String) a.get(2), (String) a.get(3), num(a, 4), num(a, 5),
				num(a, 6), num(a, 7), ((Number) a.get(8)).longValue(), num(a, 9), num(a, 10), num(a, 11), (String) a.get(12),
				a.size() > 13 ? num(a, 13) : 0, a.size() > 14 ? num(a, 14) : 0);
		}
	}

	private static int num(List<?> a, int i)
	{
		return ((Number) a.get(i)).intValue();
	}

	private static synchronized void init() throws SQLException
	{
		if (!ready)
		{
			try (var con = DatabaseFactory.getConnection(); var st = con.createStatement())
			{
				st.executeUpdate("CREATE TABLE IF NOT EXISTS ai_shared_store (owner_id INT UNSIGNED PRIMARY KEY, state MEDIUMTEXT NOT NULL,"
					+ " FOREIGN KEY (owner_id) REFERENCES characters(charId) ON DELETE CASCADE) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
			}
			ready = true;
		}
	}

	AiStoreLedger(int owner) throws SQLException
	{
		this.owner = owner;
		if (!ready)
		{
			init();
		}
		try (var con = DatabaseFactory.getConnection(); var st = con.prepareStatement("SELECT state FROM ai_shared_store WHERE owner_id=?"))
		{
			st.setInt(1, owner);
			try (var rs = st.executeQuery())
			{
				if (!rs.next())
				{
					return;
				}
				final var data = (Map<?, ?>) AiData.parseJson(rs.getString(1));
				serial = ((Number) data.get("serial")).intValue();
				if (data.get("auto") instanceof Number mode)
				{
					auto = mode.intValue();
					if ((auto < OFF) || (auto > ALL))
					{
						auto = OFF;
					}
				}
				if (data.get("grants") instanceof List<?> rows)
				{
					for (Object entry : rows)
					{
						final var row = (List<?>) entry;
						grants.put(num(row, 0), new Grant(num(row, 1), num(row, 2), num(row, 3)));
					}
				}
				for (Object row : (List<?>) data.get("jobs"))
				{
					final Job job = Job.read((List<?>) row);
					jobs.put(job.id, job);
				}
				if ((data.get("forge") instanceof Number n) && jobs.containsKey(n.intValue()) && jobs.get(n.intValue()).forge())
				{
					forge = n.intValue();
				}
				((Map<?, ?>) data.get("scrap")).forEach((id, type) -> scrap.put(Integer.parseInt((String) id), ((Number) type).intValue()));
				((Map<?, ?>) data.get("wait")).forEach((key, until) -> snoozed.put((String) key, ((Number) until).longValue()));
				((List<?>) data.get("log")).forEach(line -> log.add((String) line));
			}
		}
	}

	void save() throws SQLException
	{
		if (!dirty)
		{
			return;
		}
		final String state = AiConsole.json(Map.of("serial", serial, "jobs", jobs.values().stream().map(Job::fields).toList(),
			"scrap", scrap, "wait", snoozed, "log", log, "auto", auto, "forge", forge, "grants", grants.entrySet().stream()
				.map(e -> List.of(e.getKey(), e.getValue().who, e.getValue().type, e.getValue().count)).toList()));
		try (var con = DatabaseFactory.getConnection(); var st = con.prepareStatement(
			"INSERT INTO ai_shared_store(owner_id,state) VALUES(?,?) ON DUPLICATE KEY UPDATE state=VALUES(state)"))
		{
			st.setInt(1, owner);
			st.setString(2, state);
			st.executeUpdate();
			dirty = false;
		}
	}

	/** An explicit issue stays with its recipient. Only new surplus above this
	 * amount may come back automatically, including after a restart. */
	void issued(Player p, Item item, int count)
	{
		if ((item != null) && AiBotManager.getInstance().isBot(p) && (item.isEquipable() || AiClanStock.pooled(item.getId()) || AiStoreAuto.upgradeMaterial(item)))
		{
			final int total = (int) Math.min(item.getCount(), (long) reserved(item) + count);
			grants.put(item.getObjectId(), new Grant(p.getObjectId(), item.getId(), total));
			dirty = true;
		}
	}

	int reserved(Item item)
	{
		final Grant grant = grants.get(item.getObjectId());
		return ((grant != null) && (grant.type == item.getId()) && (grant.who == item.getOwnerId())) ? grant.count : 0;
	}

	void reconcile(Player p)
	{
		for (var it = grants.entrySet().iterator(); it.hasNext();)
		{
			final var row = it.next();
			final var grant = row.getValue();
			if (grant.who != p.getObjectId())
			{
				continue;
			}
			final Item item = p.getInventory().getItemByObjectId(row.getKey());
			if ((item == null) || (grant.type != item.getId()) || (item.getOwnerId() != grant.who))
			{
				it.remove();
				dirty = true;
			}
			else if (item.getCount() < grant.count)
			{
				row.setValue(new Grant(grant.who, grant.type, item.getCount()));
				dirty = true;
			}
		}
	}

	void record(String text)
	{
		dirty = true;
		log.add(0, TIME.format(LocalDateTime.now()) + "  " + text);
		while (log.size() > LIMIT)
		{
			log.removeLast();
		}
	}

	int next()
	{
		return Math.incrementExact(serial);
	}

	boolean add(Job job, boolean automatic)
	{
		snoozed.values().removeIf(until -> until <= System.currentTimeMillis());
		if ((jobs.size() >= (automatic ? LIMIT - 4 : LIMIT)) || (automatic && snoozed.containsKey(job.key()))
			|| jobs.values().stream().anyMatch(j -> j.key().equals(job.key()) || ((job.scrap > 0) && (j.scrap == job.scrap))))
		{
			return false;
		}
		serial = job.id;
		jobs.put(job.id, job);
		dirty = true;
		return true;
	}

	/** Replanning is not a refusal. A previous goal may become relevant again. */
	void retire(Job job)
	{
		if (forge == job.id)
		{
			forge = 0;
			record("Кузня №" + job.id + " · зупинено через зміну умов. Готові складники на складі.");
		}
		jobs.remove(job.id);
		dirty = true;
	}

	void close(Job job)
	{
		if (forge == job.id)
		{
			forge = 0;
		}
		jobs.remove(job.id);
		snoozed.put(job.key(), System.currentTimeMillis() + 600_000);
		dirty = true;
	}

	/** Consume the exact approval durably before an irreversible item change.
	 * A crash can leave a check-log entry, never an auto-replayed approval. */
	void begin(Job job) throws SQLException
	{
		close(job);
		record("Перевір операцію №" + job.id + " · " + job.name + " після переривання");
		save();
		log.removeFirst();
	}

	void restore(Job job)
	{
		jobs.put(job.id, job);
		snoozed.remove(job.key());
		dirty = true;
	}
}
