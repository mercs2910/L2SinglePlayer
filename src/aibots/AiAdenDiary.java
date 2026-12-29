package org.l2jmobius.gameserver.aibots;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropHolder;
import org.l2jmobius.gameserver.entity.actor.instance.GrandBoss;
import org.l2jmobius.gameserver.entity.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.type.EtcItemType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.events.Containers;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.events.holders.IBaseEvent;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDeath;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.OnPlayerLogin;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.OnPlayerLogout;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.inventory.OnPlayerItemAdd;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.network.GameClient;

/** The diary of the live heroes for Alt+B: a page a day in {@code data/aibots/diary.json}. The shapes are DiaryDay and Find of aden.ts. */
final class AiAdenDiary
{
	private static final Logger LOGGER = Logger.getLogger(AiAdenDiary.class.getName());
	private static final Path FILE = Path.of("data", "aibots", "diary.json");
	static final int DAYS = 400;
	static final int FINDS = 5;
	private static final long TICK_MS = 60_000;
	/** Longer than two ticks out of sight: he was away, a new page does not go on from the last one. */
	private static final long AWAY_MS = 150_000;
	private static final int NEAR = 3000;
	private static final long LOOT_MS = 120_000;

	record Boss(String name, int level, long time)
	{
	}

	/** @param object the item itself, 0 - read from the file */
	record Find(int id, String name, String icon, int enchant, long value, String who, long time, int object)
	{
	}

	static final class Page
	{
		int levelFrom;
		int level;
		long adenaFrom;
		long adena;
		int minutes;
		int kills;
		int deaths;
		final List<Boss> bosses = new ArrayList<>();
		final List<Find> loot = new ArrayList<>();
	}

	static final class Book
	{
		String name = "";
		final TreeMap<String, Page> days = new TreeMap<>();
		/** When he was in the game last, 0 - he left it. */
		long seen;

		Page page(String day, long now, int level, long adena)
		{
			Page p = days.get(day);
			if (p == null)
			{
				final Page last = ((now - seen) < AWAY_MS) && !days.isEmpty() ? days.lastEntry().getValue() : null;
				p = new Page();
				p.levelFrom = last == null ? level : last.level;
				p.adenaFrom = last == null ? adena : last.adena;
				days.put(day, p);
				while (days.size() > DAYS)
				{
					days.pollFirstEntry();
				}
			}
			seen = now;
			p.level = level;
			p.adena = adena;
			return p;
		}
	}

	/** Guards the books. Nobody writes a file under it: game threads wait for it. */
	private static final Object LOCK = new Object();
	/** Keeps the writes of the file in order; taken before {@link #LOCK}. */
	private static final Object WRITING = new Object();
	private static final Map<Integer, Book> BOOKS = new HashMap<>();
	/** Hero -> what his party killed -> when. */
	private static final Map<Integer, Map<NpcTemplate, Long>> HUNTS = new ConcurrentHashMap<>();
	private static volatile long _huntAt;
	private static volatile boolean _started;
	private static boolean _dirty;

	private AiAdenDiary()
	{
	}

	static synchronized void start()
	{
		if (_started)
		{
			return;
		}
		load(FILE, text ->
		{
			final Map<Integer, Book> books = parse(text);
			synchronized (LOCK)
			{
				BOOKS.putAll(books);
			}
		});
		AiAdenMarket.load();
		_started = true;
		listen(EventType.ON_PLAYER_LOGIN, (OnPlayerLogin e) -> touch(e.getPlayer()));
		listen(EventType.ON_PLAYER_LOGOUT, (OnPlayerLogout e) -> onLogout(e.getPlayer()));
		listen(EventType.ON_CREATURE_DEATH, (OnCreatureDeath e) -> onDeath(e.getTarget(), e.getAttacker()));
		listen(EventType.ON_PLAYER_ITEM_ADD, (OnPlayerItemAdd e) -> onItem(e.getPlayer(), e.getItem()));
		ThreadPool.scheduleAtFixedRate(AiAdenDiary::tick, TICK_MS, TICK_MS);
		Runtime.getRuntime().addShutdownHook(new Thread(AiAdenDiary::save, "AiAdenDiary-save"));
	}

	private static <E extends IBaseEvent> void listen(EventType type, Consumer<E> action)
	{
		Containers.Global().addListener(new ConsumerEventListener(Containers.Global(), type, action, AiAdenDiary.class));
	}

	// ---------------------------------------------------------------- the game

	/** A live player in the game: not a bot, not a trader left behind by his client. */
	private static boolean live(Player p)
	{
		if ((p == null) || !p.isOnline() || p.isFakePlayer() || AiBotManager.getInstance().isBot(p))
		{
			return false;
		}
		final GameClient client = p.getClient();
		return (client != null) && !client.isDetached() && (client.getPlayer() == p);
	}

	/** The live heroes of the party of {@code p}, himself included. */
	private static List<Player> heroes(Player p)
	{
		final Party party = p.getParty();
		return (party == null ? List.of(p) : party.getMembers()).stream().filter(AiAdenDiary::live).toList();
	}

	private static void write(Player hero, Consumer<Page> line)
	{
		final int level = hero.getLevel();
		final long adena = AiBazaar.adenaOf(hero);
		synchronized (LOCK)
		{
			final Book book = BOOKS.computeIfAbsent(hero.getObjectId(), k -> new Book());
			book.name = hero.getName();
			line.accept(book.page(LocalDate.now().toString(), System.currentTimeMillis(), level, adena));
			_dirty = true;
		}
	}

	private static void touch(Player p)
	{
		if (live(p))
		{
			write(p, page ->
			{
			});
		}
	}

	private static void tick()
	{
		for (Player p : World.getPlayers())
		{
			if (live(p))
			{
				write(p, page -> page.minutes++);
			}
		}
		save();
	}

	private static void onLogout(Player p)
	{
		synchronized (LOCK)
		{
			final Book book = p == null ? null : BOOKS.get(p.getObjectId());
			if (book == null)
			{
				return;
			}
			book.seen = 0;
		}
		HUNTS.remove(p.getObjectId());
		save();
	}

	private static void onDeath(Creature dead, Creature attacker)
	{
		if (dead == null)
		{
			return;
		}
		if (dead.isPlayer())
		{
			final Player hero = dead.asPlayer();
			if (live(hero) && !hero.isInDuel() && !hero.isOnEvent() && !AiCrewRivals.onDeath(hero))
			{
				write(hero, page -> page.deaths++);
			}
			return;
		}
		final Player killer = attacker == null ? null : attacker.asPlayer();
		if ((killer == null) || !dead.isMonster())
		{
			return;
		}
		final long now = System.currentTimeMillis();
		final boolean boss = ((dead instanceof RaidBoss) || (dead instanceof GrandBoss)) && !dead.isRaidMinion() && !dead.isMinion();
		for (Player hero : heroes(killer))
		{
			HUNTS.computeIfAbsent(hero.getObjectId(), k -> new ConcurrentHashMap<>()).put(dead.asMonster().getTemplate(), now);
			_huntAt = now;
			if ((hero == killer) || (hero.calculateDistance3D(dead) <= NEAR))
			{
				write(hero, page ->
				{
					page.kills++;
					if (boss)
					{
						page.bosses.add(new Boss(dead.getName(), dead.getLevel(), now));
					}
				});
			}
		}
	}

	/** The event does not say where the item came from: it counts when something his party has just killed can drop it. */
	private static void onItem(Player who, Item item)
	{
		final long now = System.currentTimeMillis();
		// In a trade the event names the giver, the item has its new owner already.
		if (((now - _huntAt) > LOOT_MS) || (who == null) || (item == null) || (item.getOwnerId() != who.getObjectId()))
		{
			return;
		}
		final List<Player> heroes = heroes(who);
		if (heroes.isEmpty() || !worthy(item.getTemplate()) || who.isInsideZone(ZoneId.PEACE))
		{
			return;
		}
		final Find find = new Find(item.getId(), item.getItemName(), AiBazaar.icon(item.getId()), item.getEnchantLevel(), item.getReferencePrice(), who.getName(), now, item.getObjectId());
		for (Player hero : heroes)
		{
			if (HUNTS.getOrDefault(hero.getObjectId(), Map.of()).entrySet().stream().anyMatch(k -> ((now - k.getValue()) <= LOOT_MS) && drops(k.getKey(), find.id())))
			{
				write(hero, page -> keep(page.loot, find));
			}
		}
	}

	private static boolean worthy(ItemTemplate t)
	{
		return (t.getId() != AiBazaar.ADENA) && (t.getReferencePrice() > 0) && !t.isQuestItem() && !t.hasExImmediateEffect() //
			&& (t.getItemType() != EtcItemType.SHOT) && (t.getItemType() != EtcItemType.ARROW) && (t.getItemType() != EtcItemType.POTION) && !"Material".equals(AiBazaar.category(t.getId()));
	}

	/** By death or by spoil. */
	private static boolean drops(NpcTemplate npc, int itemId)
	{
		return has(npc.getDropList(), itemId) || has(npc.getSpoilList(), itemId) || ((npc.getDropGroups() != null) && npc.getDropGroups().stream().anyMatch(g -> has(g.getDropList(), itemId)));
	}

	private static boolean has(List<DropHolder> drops, int itemId)
	{
		return (drops != null) && drops.stream().anyMatch(d -> d.getItemId() == itemId);
	}

	/** The dearest finds of the day, an item only once. */
	static void keep(List<Find> loot, Find find)
	{
		if (loot.stream().anyMatch(f -> f.object() == find.object()))
		{
			return;
		}
		loot.add(find);
		loot.sort(Comparator.comparingLong(Find::value).reversed());
		if (loot.size() > FINDS)
		{
			loot.removeLast();
		}
	}

	// ---------------------------------------------------------------- the answers

	/** @param hero {@code null} - offline */
	static String json(Player hero)
	{
		if (hero == null)
		{
			return AiBehavior.toJson(Map.of("name", "", "days", List.of(), "error", "offline"));
		}
		touch(hero);
		final Map<String, Object> out;
		synchronized (LOCK)
		{
			out = map(BOOKS.getOrDefault(hero.getObjectId(), new Book()));
		}
		out.put("name", hero.getName());
		return AiBehavior.toJson(out);
	}

	/** @return the page of today or {@code null} */
	static Map<String, Object> today(Player hero)
	{
		if (hero == null)
		{
			return null;
		}
		touch(hero);
		final String day = LocalDate.now().toString();
		synchronized (LOCK)
		{
			final Book book = BOOKS.get(hero.getObjectId());
			final Page page = book == null ? null : book.days.get(day);
			return page == null ? null : map(day, page);
		}
	}

	private static Map<String, Object> map(Book book)
	{
		final List<Object> days = new ArrayList<>();
		book.days.forEach((day, page) -> days.add(map(day, page)));
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("name", book.name);
		out.put("days", days);
		return out;
	}

	private static Map<String, Object> map(String day, Page p)
	{
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("day", day);
		out.put("levelFrom", p.levelFrom);
		out.put("level", p.level);
		out.put("adena", p.adena);
		out.put("adenaFrom", p.adenaFrom);
		out.put("minutes", p.minutes);
		out.put("kills", p.kills);
		out.put("deaths", p.deaths);
		out.put("bosses", p.bosses.stream().map(b -> Map.of("name", b.name(), "level", b.level(), "time", b.time())).toList());
		out.put("loot", p.loot.stream().map(f -> Map.of("id", f.id(), "name", f.name(), "icon", f.icon(), "enchant", f.enchant(), "value", f.value(), "who", f.who(), "time", f.time())).toList());
		return out;
	}

	// ---------------------------------------------------------------- the file

	/** A broken file is kept as .bad. */
	static void load(Path file, Consumer<String> reader)
	{
		if (!Files.exists(file))
		{
			return;
		}
		try
		{
			reader.accept(Files.readString(file, StandardCharsets.UTF_8));
		}
		catch (Exception e)
		{
			LOGGER.warning("AiAdenDiary: cannot read " + file + " (" + e + ") - it starts empty, the old file is kept as .bad");
			try
			{
				Files.move(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
			}
			catch (Exception ignored)
			{
				// The next save writes over it.
			}
		}
	}

	static String text(Map<Integer, Book> books)
	{
		final Map<String, Object> all = new LinkedHashMap<>();
		books.forEach((id, book) -> all.put(String.valueOf(id), map(book)));
		return AiBehavior.toJson(all);
	}

	static Map<Integer, Book> parse(String text)
	{
		if (!(AiData.parseJson(text) instanceof Map<?, ?> all))
		{
			throw new IllegalArgumentException("not a map of heroes");
		}
		final Map<Integer, Book> out = new HashMap<>();
		all.forEach((id, o) ->
		{
			final Book book = new Book();
			book.name = AiData.getString(o, "name", "");
			for (Object d : AiData.getList(o, "days"))
			{
				final Page p = new Page();
				p.levelFrom = AiData.getInt(d, "levelFrom");
				p.level = AiData.getInt(d, "level");
				p.adenaFrom = (long) AiData.getDouble(d, "adenaFrom");
				p.adena = (long) AiData.getDouble(d, "adena");
				p.minutes = AiData.getInt(d, "minutes");
				p.kills = AiData.getInt(d, "kills");
				p.deaths = AiData.getInt(d, "deaths");
				for (Object b : AiData.getList(d, "bosses"))
				{
					p.bosses.add(new Boss(AiData.getString(b, "name", ""), AiData.getInt(b, "level"), (long) AiData.getDouble(b, "time")));
				}
				for (Object f : AiData.getList(d, "loot"))
				{
					p.loot.add(new Find(AiData.getInt(f, "id"), AiData.getString(f, "name", ""), AiData.getString(f, "icon", ""), AiData.getInt(f, "enchant"), (long) AiData.getDouble(f, "value"), AiData.getString(f, "who", ""), (long) AiData.getDouble(f, "time"), 0));
				}
				book.days.put(AiData.getString(d, "day", ""), p);
			}
			out.put(Integer.valueOf(String.valueOf(id)), book);
		});
		return out;
	}

	/** The diary and the prices of the market; before {@link #start} there is nothing read yet and the files stay as they are. */
	static void save()
	{
		if (!_started)
		{
			return;
		}
		AiAdenMarket.save();
		synchronized (WRITING)
		{
			final String text;
			synchronized (LOCK)
			{
				if (!_dirty)
				{
					return;
				}
				_dirty = false;
				text = text(BOOKS);
			}
			AiChronicle.writeAtomic(FILE, text);
		}
	}

	/** A new game: nobody has a diary. */
	static void forgetAll()
	{
		synchronized (WRITING)
		{
			synchronized (LOCK)
			{
				BOOKS.clear();
				_dirty = false;
			}
			HUNTS.clear();
			AiChronicle.writeAtomic(FILE, "{}");
		}
	}
}
