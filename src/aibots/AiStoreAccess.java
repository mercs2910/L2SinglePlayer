package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.clan.Clan;

/** Resolve relations from the live squad and the clan on every command.
 * Never use the clan warehouse, the party target or a client-supplied roster. */
final class AiStoreAccess
{
	final Player actor;
	final int owner;
	final Clan clan;
	final Map<Integer, Player> pack = new LinkedHashMap<>();
	final Map<Integer, Player> members = new LinkedHashMap<>();
	private final Map<Integer, Player> helpers = new LinkedHashMap<>();
	final Map<Integer, Player> bags = new LinkedHashMap<>();

	static boolean leads(Clan clan, int id)
	{
		return (clan != null) && (id > 0) && (clan.getLeaderId() == id) && (clan.getClanMember(id) != null);
	}

	static boolean allowed(Player actor, int owner)
	{
		final Clan clan = actor.getClan();
		return (owner == actor.getObjectId()) || (leads(clan, owner) && (clan.getClanMember(actor.getObjectId()) != null));
	}

	AiStoreAccess(Player actor, int owner)
	{
		this.actor = actor;
		this.owner = owner;
		clan = leads(actor.getClan(), owner) ? actor.getClan() : null;
		final Player captain = owns() ? actor : World.getPlayer(owner);
		if ((captain != null) && (owns() || (captain.getClan() == clan)))
		{
			pack.put(owner, captain);
			for (AiBot bot : AiArtisans.members(captain))
			{
				final Player p = bot.getPlayer();
				if ((p != null) && p.isOnline())
				{
					helpers.put(p.getObjectId(), p);
				}
			}
			for (AiBot bot : AiCrew.crew(captain))
			{
				final Player p = bot.getPlayer();
				if ((p != null) && AiCompanion.serving(bot) && captain.getName().equalsIgnoreCase(AiCompanion.owner(bot)))
				{
					pack.put(p.getObjectId(), p);
				}
			}
		}
		members.putAll(pack);
		if (clan != null)
		{
			for (Player p : clan.getOnlineMembers(0))
			{
				if ((p != null) && (p.getClan() == clan) && (clan.getClanMember(p.getObjectId()) != null))
				{
					members.put(p.getObjectId(), p);
				}
			}
		}
		members.put(actor.getObjectId(), actor);
		bags.put(actor.getObjectId(), actor);
		if (owns())
		{
			bags.putAll(pack);
		}
	}

	boolean owns()
	{
		return actor.getObjectId() == owner;
	}

	boolean belongs(int id)
	{
		return (id == owner) || pack.containsKey(id) || helpers.containsKey(id) || (leads(clan, owner) && (clan.getClanMember(id) != null));
	}

	List<Player> workers()
	{
		return java.util.stream.Stream.concat(members.values().stream(), helpers.values().stream()).distinct().filter(p -> (p.getObjectId() == owner) || AiBotManager.getInstance().isBot(p)).toList();
	}

	List<Player> targets(int id)
	{
		if (id == -1)
		{
			return List.copyOf(pack.values());
		}
		if (id == -2)
		{
			return pack.values().stream().filter(AiStoreNeeds::archer).toList();
		}
		final Player p = members.get(id);
		return p == null ? List.of() : List.of(p);
	}

	void describe(Map<String, Object> out)
	{
		out.put("me", actor.getObjectId());
		out.put("owner", owner);
		out.put("clan", clan != null);
		out.put("people", pack.size() + (clan == null ? 0 : clan.getMembers().stream().filter(m -> !pack.containsKey(m.getObjectId())).count()));
		final List<Object> stores = new ArrayList<>();
		stores.add(List.of(actor.getObjectId(), actor.getName()));
		final Clan current = actor.getClan();
		if ((current != null) && (current.getLeaderId() != actor.getObjectId()) && allowed(actor, current.getLeaderId()))
		{
			stores.add(List.of(current.getLeaderId(), current.getLeaderName()));
		}
		out.put("stores", stores);
		out.put("bags", bags.values().stream().map(p -> List.of(p.getObjectId(), p.getName())).toList());
		final List<Object> to = new ArrayList<>();
		if (owns())
		{
			to.add(List.of(owner, actor.getName(), 1));
			if (pack.size() > 1)
			{
				to.add(List.of(-1, "Увесь пак", pack.size()));
				final int archers = targets(-2).size();
				if (archers > 0)
				{
					to.add(List.of(-2, "Лучники", archers));
				}
			}
			members.forEach((id, p) ->
			{
				if (id != owner)
				{
					to.add(List.of(id, p.getName(), 1));
				}
			});
		}
		out.put("targets", to);
	}
}
