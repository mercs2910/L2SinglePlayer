package org.l2jmobius.gameserver.aibots;

import java.lang.ref.WeakReference;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntPredicate;
import java.util.stream.Stream;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropGroupHolder;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropHolder;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;

/** Short-lived, captain-specific hunt and deposit priorities. Never open the store in combat. */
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

	/** A worker must be allowed to deposit what we send it to collect. Recipe hunts for its own book are independent. */
	static void update(Player owner, Map<Integer, Integer> shortageRanks, int policy)
	{
		if (policy == AiStoreLedger.OFF)
		{
			update(owner, Map.of());
			return;
		}
		final var wanted = new HashMap<>(shortageRanks);
		wanted.keySet().removeIf(id -> (id == 57) || ((policy != AiStoreLedger.ALL)
			&& (!AiClanStock.pooled(id) || AiRecipeQuest.source(id) || "recipe".equals(AiData.getGood(id).cls()))));
		update(owner, wanted);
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

	/** Keep requested stacks in a worker's bag until a town visit. No access to the owner's personal inventory. */
	static IntPredicate cargo(AiBot bot)
	{
		final Player owner = AiArtisans.owner(bot);
		final var wanted = items(owner);
		final int goal = AiArtisanMission.cargo(owner);
		final int delivery = AiArtisans.worker(bot) ? AiRecipeQuest.cargo(bot.getPlayer()) : 0;
		return id -> ((goal != 0) && (id == goal)) || ((delivery != 0) && (id == delivery)) || (wanted.containsKey(id) && AiClanStock.pooled(id) && !AiBag.expensive(id));
	}

	/** The caller has already applied the captain's orders, danger checks and the nearest-six limit.
	 * A stable sort preserves distance order within each priority. Only a real party spoiler can spoil a shared target. */
	static Stream<Monster> prefer(Player owner, Stream<Monster> nearest)
	{
		final Comparator<Monster> order = priority(owner, owner);
		return order == null ? nearest : nearest.sorted(order);
	}

	/** The captain supplies the plan. The party in the field supplies its own level and spoil skills. */
	static Comparator<Monster> priority(Player owner, Player hunter)
	{
		final Plan plan = active(owner);
		final Plan recipes = ((owner == null) || (owner == hunter)) ? null : active(hunter);
		final int goal = owner == hunter ? 0 : AiArtisanMission.priority(owner);
		if ((plan == null) && (recipes == null) && (goal == 0))
		{
			return null;
		}
		final var party = hunter.getParty();
		final boolean spoil = (party == null ? Stream.of(hunter) : party.getMembers().stream()).anyMatch(p -> p.isOnline() && !p.isAlikeDead()
			&& (p.getInstanceId() == hunter.getInstanceId()) && (p.calculateDistance3D(hunter) <= AiCrewFight.FAR_TARGET)
			&& AiSpoiler.is(p) && (p.getKnownSkill(AiFarm.SPOIL_SKILL) != null) && (p.getKnownSkill(SWEEPER) != null));
		final int level = hunter.getLevel();
		final Map<Integer, Integer> order = goal == 0 ? Map.of() : Map.of(goal, -1);
		return Comparator.comparingInt(m ->
		{
			if (!AiFarm.fits(m.getLevel(), level))
			{
				return Integer.MAX_VALUE;
			}
			if (goal != 0)
			{
				final var npc = m.getTemplate();
				if (ranks(order, npc.getDropList(), npc.getDropGroups(), npc.getSpoilList()).best(spoil) < 0)
				{
					return -1;
				}
			}
			final int item = plan == null ? Integer.MAX_VALUE : plan.source(m.getTemplate()).best(spoil);
			return recipes == null ? item : Math.min(item, recipes.source(m.getTemplate()).best(spoil));
		});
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
