package org.l2jmobius.gameserver.aibots;

import java.lang.ref.WeakReference;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropGroupHolder;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropHolder;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;

/** Read-only hints for targets and loot the party would already consider. Never open the store in combat. */
final class AiStoreHunt
{
	private static final long VALID_MS = 90_000L;
	private static final int SWEEPER = 42;
	private static final Map<Integer, Plan> PLANS = new ConcurrentHashMap<>();

	private record Plan(WeakReference<Player> owner, long until, Map<Integer, Integer> items, Map<NpcTemplate, Ranks> sources)
	{
		Ranks source(NpcTemplate npc)
		{
			return sources.computeIfAbsent(npc, t -> ranks(items, t.getDropList(), t.getDropGroups(), t.getSpoilList()));
		}
	}

	private AiStoreHunt()
	{
	}

	static void update(Player owner, Map<Integer, Integer> shortageRanks)
	{
		final long now = System.currentTimeMillis();
		PLANS.values().removeIf(plan -> (plan.until < now) || (plan.owner.get() == null));
		final int id = owner.getObjectId();
		if (shortageRanks.isEmpty() || !owner.isOnline())
		{
			PLANS.remove(id);
			return;
		}
		final Plan old = PLANS.get(id);
		if ((old != null) && (old.owner.get() == owner) && old.items.equals(shortageRanks))
		{
			PLANS.put(id, new Plan(old.owner, now + VALID_MS, old.items, old.sources));
			return;
		}
		PLANS.put(id, new Plan(new WeakReference<>(owner), now + VALID_MS, Map.copyOf(shortageRanks), new ConcurrentHashMap<>()));
	}

	private static Plan active(Player owner)
	{
		final Plan plan = owner == null ? null : PLANS.get(owner.getObjectId());
		return ((plan != null) && (plan.owner.get() == owner) && (plan.until >= System.currentTimeMillis()) && owner.isOnline()) ? plan : null;
	}

	static Map<Integer, Integer> items(Player owner)
	{
		final Plan plan = active(owner);
		return plan == null ? Map.of() : plan.items;
	}

	/** The caller has already applied the captain's orders, danger checks and the nearest-six limit.
	 * A stable sort preserves distance order within each priority. Only a real party spoiler can spoil a shared target. */
	static Stream<Monster> prefer(Player owner, Stream<Monster> nearest)
	{
		final Plan plan = active(owner);
		if (plan == null)
		{
			return nearest;
		}
		final var party = owner.getParty();
		final boolean spoil = (party != null) && party.getMembers().stream().anyMatch(p -> p.isOnline() && !p.isAlikeDead()
			&& (p.getInstanceId() == owner.getInstanceId()) && (p.calculateDistance3D(owner) <= AiCrewFight.FAR_TARGET)
			&& AiSpoiler.is(p) && (p.getKnownSkill(AiFarm.SPOIL_SKILL) != null) && (p.getKnownSkill(SWEEPER) != null));
		final int level = owner.getLevel();
		return nearest.sorted(Comparator.comparingInt(m -> AiFarm.fits(m.getLevel(), level)
			? plan.source(m.getTemplate()).best(spoil) : Integer.MAX_VALUE));
	}

	record Ranks(int drop, int spoil)
	{
		int best(boolean canSpoil)
		{
			return canSpoil ? Math.min(drop, spoil) : drop;
		}
	}

	/** Use the complete NPC drop tables. The KB only lists the best few sources of each resource. */
	static Ranks ranks(Map<Integer, Integer> wanted, List<DropHolder> drops, List<DropGroupHolder> groups, List<DropHolder> spoil)
	{
		int drop = rank(wanted, drops);
		if (groups != null)
		{
			for (DropGroupHolder group : groups)
			{
				if (group.getChance() > 0)
				{
					drop = Math.min(drop, rank(wanted, group.getDropList()));
				}
			}
		}
		return new Ranks(drop, rank(wanted, spoil));
	}

	private static int rank(Map<Integer, Integer> wanted, List<DropHolder> rows)
	{
		int best = Integer.MAX_VALUE;
		if (rows != null)
		{
			for (DropHolder row : rows)
			{
				if ((row.getChance() > 0) && (row.getMax() > 0))
				{
					best = Math.min(best, wanted.getOrDefault(row.getItemId(), Integer.MAX_VALUE));
				}
			}
		}
		return best;
	}
}
