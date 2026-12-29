package org.l2jmobius.gameserver.aibots;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.entity.actor.Player;

/** The pin can refresh while the captain has an outstanding warehouse confirmation.
 * It must neither rotate that ticket nor run the store's automatic planning pass. */
final class AiArtisanDesk
{
	private static final Logger LOG = Logger.getLogger(AiArtisanDesk.class.getName());
	private static final String STALE = "Дані змінилися. Перевір вибір ще раз.";
	private static final Map<Player, AiArtisanDesk> SESSIONS = new WeakHashMap<>();
	private final WeakReference<Player> owner;
	private long ticket;

	private AiArtisanDesk(Player actor)
	{
		owner = new WeakReference<>(actor);
	}

	static Map<String, Object> handle(Player actor, long token, String command)
	{
		final AiArtisanDesk session;
		synchronized (SESSIONS)
		{
			// A reconnect may use an equal object ID, but must get a fresh ticket.
			final AiArtisanDesk old = SESSIONS.get(actor);
			if ((old == null) || (old.owner.get() != actor))
			{
				SESSIONS.remove(actor);
				SESSIONS.put(actor, new AiArtisanDesk(actor));
			}
			session = SESSIONS.get(actor);
		}
		synchronized (session)
		{
			try
			{
				return session.view(actor, token, command);
			}
			catch (RuntimeException e)
			{
				LOG.log(Level.WARNING, "Artisan desk unavailable for " + actor.getObjectId(), e);
				return Map.of("desk", true, "note", "Онови дані ремісників і перевір журнал перед повтором.");
			}
		}
	}

	private static String act(Player p, String command)
	{
		final String[] a = command.split(" ", -1);
		if ((a.length < 2) || (a.length > 4)) return STALE;
		try
		{
			final int id = Integer.parseInt(a[1]);
			return switch (a[0])
			{
				case "artisans" -> (a.length == 2) && (id >= 0) && (id <= 2) ? AiArtisans.change(p, id) : STALE;
				case "artsize" -> (a.length == 2) && (id >= 5) && (id <= 9) ? AiArtisans.resize(p, id) : STALE;
				case "artslot" -> (a.length == 3) && (id >= 1) && (id <= 9) && flag(a[2])
					? AiArtisans.enable(p, id, "1".equals(a[2])) : STALE;
				case "spoil" -> (a.length == 2) && (id >= -1) ? AiSpoilTrip.change(p, id) : STALE;
				case "artgoal" -> (a.length == 4) && flag(a[3]) ? AiArtisanMission.set(p, id, Integer.parseInt(a[2]), "1".equals(a[3])) : STALE;
				case "artdeposit" -> "artdeposit 1".equals(command) ? AiArtisanMission.send(p) : STALE;
				default -> STALE;
			};
		}
		catch (NumberFormatException e)
		{
			return STALE;
		}
	}

	private static boolean flag(String value)
	{
		return "0".equals(value) || "1".equals(value);
	}

	private Map<String, Object> view(Player actor, long token, String command)
	{
		final boolean valid = (ticket != 0) && (ticket == token) && actor.isOnline();
		ticket = 0;
		String note = "0".equals(command) ? "" : valid ? act(actor, command) : STALE;
		final Map<String, Object> group = new LinkedHashMap<>(AiArtisans.describe(actor));
		group.put("stats", AiArtisanLog.describe(actor));
		group.put("mission", AiArtisanMission.describe(actor));
		// CreatureSay uses a single UTF-16 packet. Preserve the controls even
		// if multiple smiths have exceptionally large recipe collections.
		if (AiConsole.json(group).length() > 31000)
		{
			group.put("books", List.of(Map.of("name", "Ковалі", "active", false, "unavailable", true, "recipes", List.of())));
			note += " Завеликі книги. Переглянь їх на складі.";
		}
		ticket = ThreadLocalRandom.current().nextLong(1, 1L << 52);
		final int id = actor.getObjectId();
		return Map.of("desk", true, "owner", id, "me", id, "token", ticket, "note", note, "artisans", group);
	}
}
