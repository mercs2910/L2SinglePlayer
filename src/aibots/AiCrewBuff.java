/*
 * Local 28.12 (the captain): his crew buffs only by his word - everything, or just what he names ("на біг", "на ману").
 */
package org.l2jmobius.gameserver.aibots;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.aibots.AiBuffs.Slot;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;

final class AiCrewBuff
{
	/** shortcut: one order lives this long (a full buff of nine takes up to 94 s, the rest is for the mana to come back), a look at who is done when that is not enough. */
	static final long ORDER_MS = 180_000L;

	/** shortcut: an order older than this is over even while the boss still stands, longer when a fight takes more. */
	private static final long BOSS_MS = 30 * 60_000L;

	/** {@code only} - what he named, {@code null} - nothing by name; {@code full} - and everything else after it; {@code base} - what he said first ({@link AiCrewLessons#key}), {@code null} - what he adds is no lesson. */
	record Order(Set<Slot> only, boolean full, String base, long until)
	{
	}

	/** By the captain's name in lower case. */
	private static final Map<String, Order> ORDERS = new ConcurrentHashMap<>();

	private AiCrewBuff()
	{
	}

	/** @param what {@link AiCrewWords.Order#what()}: the slots by a comma, "+" before them - to the order that still runs, "=" - just these, {@code null} - everything */
	static void order(Player captain, String what)
	{
		final String name = captain.getName();
		final Order last = order(name);
		final Order now = next(name, last, what, System.currentTimeMillis());
		final Set<Slot> only = now.only();
		if (only != null)
		{
			AiBattleSet.wants(captain, only);
		}
		final boolean learned = learns(last, now, what);
		if (learned)
		{
			AiCrewLessons.put(name, now.base(), AiCrewLessons.key(only));
			AiCrewLessons.save();
		}
		ORDERS.put(key(name), now);
		AiCrew.crew(captain).forEach(b -> b.getCombat().freshBuffs());
		if (now.full())
		{
			AiCrew.note(captain, "Бригада: повний баф" + (only == null ? "." : ", і ще всім: " + only.stream().map(Slot::title).collect(Collectors.joining(", ")) + "."));
			return;
		}
		final Set<Slot> able = only.stream().filter(s -> AiCrew.crew(captain).stream().anyMatch(b -> (b.getPlayer() != null) && (AiBuffs.bestOf(b.getPlayer(), s, true, captain) != null))).collect(Collectors.toCollection(java.util.LinkedHashSet::new));
		final String none = only.stream().filter(s -> !able.contains(s)).map(Slot::title).collect(Collectors.joining(", "));
		AiCrew.note(captain, "Бригада: лише " + (able.isEmpty() ? "-" : able.stream().map(Slot::title).collect(Collectors.joining(", "))) + "." + (none.isEmpty() ? "" : " Ще ніхто не вміє: " + none + ".") + (learned ? " Запам'ятали на майбутнє, не треба - скажіть «забудь»." : ""));
	}

	/** Pure (test) but for the lessons: the order after these words. */
	static Order next(String captain, Order last, String what, long now)
	{
		if (what == null)
		{
			return new Order(null, true, null, now + ORDER_MS);
		}
		final Set<Slot> only = AiCrewLessons.slots(what);
		if (what.startsWith("+") && (last != null))
		{
			if (last.only() != null)
			{
				only.addAll(last.only());
			}
			return new Order(only, last.full(), last.base(), now + ORDER_MS);
		}
		if (what.startsWith("="))
		{
			return new Order(only, false, null, now + ORDER_MS);
		}
		final String base = AiCrewLessons.key(only);
		final String lesson = AiCrewLessons.get(captain, base);
		if (lesson != null)
		{
			only.addAll(AiCrewLessons.slots(lesson));
		}
		return new Order(only, false, base, now + ORDER_MS);
	}

	/** Pure (test). He added to what he had said first: next time the first words mean it all. */
	static boolean learns(Order last, Order now, String what)
	{
		return (last != null) && (what != null) && what.startsWith("+") && (now.base() != null) && !now.only().equals(last.only());
	}

	/** He took the lesson back: what he adds to this order is no lesson any more. */
	static void unlearn(String captain)
	{
		ORDERS.computeIfPresent(key(captain), (k, o) -> new Order(o.only(), o.full(), null, o.until()));
	}

	/** What his running order names, empty - everything, {@code null} - no order runs. */
	static Set<Slot> running(Player captain)
	{
		final Order order = order(captain.getName());
		return order == null ? null : order.only() == null ? Set.of() : order.only();
	}

	/** @return {@code false} - there was nothing to stop */
	static boolean stop(Player captain)
	{
		if (AiCrew.team(captain).auto)
		{
			ORDERS.put(key(captain.getName()), new Order(Set.of(), false, null, Long.MAX_VALUE)); // Nothing until he orders again.
			return true;
		}
		final Order order = ORDERS.remove(key(captain.getName()));
		return (order != null) && (order.until() > System.currentTimeMillis());
	}

	/** The autobattle goes on or off: a "no buffs" of before is over. */
	static void auto(Player captain)
	{
		ORDERS.values().removeIf(o -> (o.until() == Long.MAX_VALUE) && (o == ORDERS.get(key(captain.getName()))));
	}

	/** One of a captain's crew without an order: no buffs, songs or dances for the party. */
	static boolean silent(Player me)
	{
		final String captain = captain(me);
		return (captain != null) && (order(captain) == null);
	}

	/** What the captain named, {@code null} - everything or nobody's crew. */
	static Set<Slot> only(Player me)
	{
		final String captain = captain(me);
		final Order order = captain == null ? null : order(captain);
		return order == null ? null : order.only();
	}

	/** After what the captain named comes everything else too. */
	static boolean full(Player me)
	{
		final String captain = captain(me);
		final Order order = captain == null ? null : order(captain);
		return (order == null) || order.full();
	}

	private static String captain(Player me)
	{
		final AiBot bot = AiBotManager.getInstance().getBot(me.getName());
		return (bot != null) && AiCompanion.serving(bot) ? AiCompanion.owner(bot) : null;
	}

	static Order order(String captain)
	{
		final Order order = ORDERS.get(key(captain));
		final long late = order == null ? Long.MAX_VALUE : System.currentTimeMillis() - order.until();
		if ((late < 0) || ((late < BOSS_MS) && bossFight(captain)))
		{
			return order;
		}
		// On autobattle the buffers keep everything up by themselves (the captain, 28.12).
		final AiCrew.Team team = AiCrew.teamOf(captain);
		return (team != null) && team.auto ? new Order(null, true, null, Long.MAX_VALUE) : null;
	}

	/** Dances last two minutes: what he ordered before a boss is kept up until the boss is down. */
	private static boolean bossFight(String captain)
	{
		final Player player = World.getPlayer(captain);
		return (player != null) && ((AiCrewTrip.engaged(AiCrew.team(player)) != null) || AiCrewRaid.fight(player));
	}

	private static String key(String captain)
	{
		return captain.toLowerCase(Locale.ROOT);
	}
}
