package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.mechanics.stats.Stat;
import org.l2jmobius.gameserver.mechanics.stats.functions.FuncEnchant;

/** Equipment needs of the captain and companions. The planner allocates actual copies and ingredients. */
final class AiStoreGoals
{
	record Goal(int tier, Player who, int item) {}

	private AiStoreGoals()
	{
	}

	private record Member(Player player, Plan plan, boolean support, int attack, int chest, Map<String, List<Integer>> jewels) {}

	static List<Goal> goals(List<Player> pack, Set<Integer> products, Map<Integer, Integer> stock, Set<Integer> ready, Set<Integer> skilled)
	{
		final List<Member> members = new ArrayList<>();
		for (Player p : pack)
		{
			if (!p.isOnline())
			{
				continue;
			}
			final AiBrain.Profile profile = AiSocial.profile(p);
			final int profession = AiOutfit.classKey(AiSocial.gearChain(p));
			final int grade = AiBrain.gradeForLevel(p.getLevel());
			final boolean support = support(profile.role(), profession) || AiBuffs.isDancer(p);
			final Map<String, List<Integer>> jewels = new HashMap<>();
			final Set<Integer> have = new HashSet<>();
			int attack = 0;
			int chest = -1;
			for (Item item : p.getInventory().getItems())
			{
				final AiData.Gear g = item.isEquipable() ? AiData.getGear(item.getId()) : null;
				if ((g == null) || (g.grade() > grade) || (g.temp() > 0) || (g.coupon() > 0) || !AiSocial.countsAsGear(p, item))
				{
					continue;
				}
				have.add(g.id());
				if (AiBrain.isJewel(g.slot()))
				{
					final int defence = (int) new FuncEnchant(Stat.MAGIC_DEFENCE, 0, item, 0, null).calc(p, p, null, jewelDefence(g));
					jewels.computeIfAbsent(g.slot(), k -> new ArrayList<>()).add(defence);
					continue;
				}
				if (g.sealed())
				{
					continue; // Don't order another copy while the first awaits unsealing.
				}
				if (g.slot().equals("chest") && (AiBrain.score(g, profile, p.getLevel()) > 0))
				{
					chest = Math.max(chest, g.grade());
				}
				if (g.slot().equals("weapon") && suitable(profile, profession, grade, g.kind()))
				{
					final Stat stat = profile.mage() ? Stat.MAGIC_ATTACK : Stat.POWER_ATTACK;
					final int base = AiData.gearStats(g.id())[profile.mage() ? 1 : 0];
					attack = Math.max(attack, (int) new FuncEnchant(stat, 0, item, 0, null).calc(p, p, null, base));
				}
			}
			final Plan plan = new Plan(profession, p.getPlayerClass().level() < 2, grade, profile, have, products, stock.keySet(), ready, skilled, id ->
			{
				final var template = ItemData.getInstance().getTemplate(id);
				return (template != null) && !template.isForNpc() && !template.isPetItem() && template.checkCondition(p, p, false);
			});
			members.add(new Member(p, plan, support, attack, chest, jewels));
		}

		// Choose actual copies in the same order as ingredients. A support's staff
		// cannot take the only one on the shelf ahead of a caster DD.
		final List<Goal> out = new ArrayList<>();
		for (Member m : members)
		{
			if (!m.support)
			{
				add(out, stock, 1, m.player, m.plan.weapon(m.attack));
			}
		}
		for (boolean support : List.of(false, true))
		{
			for (Member m : members)
			{
				if (m.support == support)
				{
					for (int id : m.plan.armor(m.chest))
					{
						add(out, stock, support ? 3 : 2, m.player, id);
					}
				}
			}
		}
		for (Member m : members)
		{
			if (m.support)
			{
				add(out, stock, 4, m.player, m.plan.weapon(m.attack));
			}
		}
		for (Member m : members)
		{
			m.plan.jewels(m.jewels, id -> add(out, stock, 5, m.player, id));
		}
		return out;
	}

	private static void add(List<Goal> out, Map<Integer, Integer> stock, int tier, Player who, int id)
	{
		if (id != 0)
		{
			out.add(new Goal(tier, who, id));
			stock.computeIfPresent(id, (k, n) -> n > 1 ? n - 1 : null);
		}
	}

	/** Some class tables also list a levelling weapon. Keep the specialist's
	 * weapon skills usable even when a different weapon has higher raw attack. */
	private static boolean suitable(AiBrain.Profile profile, int profession, int grade, String kind)
	{
		if ((grade >= 2) && ((profession == 2) || (profession == 34)))
		{
			return kind.equals("DUAL");
		}
		if ((grade >= 2) && profile.role().equals("POLEARM"))
		{
			return kind.equals("POLE");
		}
		return profile.weapons().contains(kind);
	}

	static int jewelDefence(AiData.Gear g)
	{
		if (AiGearGift.EPIC.contains(g.id()))
		{
			return Integer.MAX_VALUE; // A normal jewel must never replace an epic.
		}
		if (g.sealed())
		{
			final List<Integer> opened = AiSignsTrade.unsealedFrom(g.id());
			if (!opened.isEmpty())
			{
				return AiData.gearStats(opened.getFirst())[3];
			}
		}
		return AiData.gearStats(g.id())[3];
	}

	/** The class table calls a Bladedancer a duelist. A Warlock supplies the archer party's cat buffs. */
	static boolean support(String role, int profession)
	{
		return switch (role)
		{
			case "TANK", "BUFFER", "HEALER", "DWARF_LIGHT", "DWARF_HEAVY" -> true;
			default -> (profession == 34) || (profession == 14);
		};
	}

	private static boolean lasting(AiData.Gear g)
	{
		return !g.sealed() && (g.temp() == 0) && (g.coupon() == 0);
	}

	record Plan(int profession, boolean pre, int grade, AiBrain.Profile profile, Set<Integer> have, Set<Integer> products, Set<Integer> stock, Set<Integer> ready, Set<Integer> skilled, IntPredicate wearable)
	{
		private boolean available(int id)
		{
			final AiData.Gear g = AiData.getGear(id);
			return (g != null) && (g.grade() <= grade) && lasting(g) && (stock.contains(id) || products.contains(id)) && wearable.test(id);
		}

		private int effort(int id)
		{
			return stock.contains(id) ? 0 : ready.contains(id) ? 1 : skilled.contains(id) ? 2 : 3;
		}

		int weapon(int attack)
		{
			for (int row = grade; row >= 0; row--)
			{
				final Set<Integer> choices = new LinkedHashSet<>();
				final AiOutfit.GradePlan table = AiOutfit.gradePlan(profession, row, pre);
				if (table != null)
				{
					table.weapons().forEach(w -> choices.addAll(w.ids()));
				}
				final AiData.GearPlan fallback = profile.plan(row);
				if (fallback != null)
				{
					choices.addAll(fallback.weapons());
				}
				int craft = 0;
				for (int id : choices)
				{
					final AiData.Gear g = AiData.getGear(id);
					if ((g == null) || (g.grade() != row) || !g.slot().equals("weapon") || !suitable(profile, profession, grade, g.kind()))
					{
						continue;
					}
					// The class table ranks a preferred weapon ahead of alternatives.
					// Do not replace a mage's Homunkulus + Acumen with a lower-ranked staff.
					if (have.contains(id) || AiData.bestowFor(id).stream().anyMatch(sa -> have.contains(sa.product())))
					{
						return craft;
					}
					if (AiData.gearStats(id)[profile.mage() ? 1 : 0] <= attack)
					{
						continue;
					}
					// A matching weapon with an SA can be issued instead of making a new blank.
					for (var sa : AiData.bestowFor(id))
					{
						if (stock.contains(sa.product()) && available(sa.product()))
						{
							return sa.product();
						}
					}
					if (!available(id))
					{
						continue;
					}
					if (stock.contains(id))
					{
						return id;
					}
					if ((craft == 0) || (effort(id) < effort(craft)))
					{
						craft = id;
					}
				}
				if (craft != 0)
				{
					return craft;
				}
			}
			return 0;
		}

		/** Count physical copies rather than distinct item IDs. Allocate one place
		 * at a time so a single stored ring never fills both hands. */
		void jewels(Map<String, List<Integer>> held, IntConsumer add)
		{
			for (String slot : List.of("neck", "ear", "finger"))
			{
				final List<Integer> best = held.getOrDefault(slot, List.of()).stream().sorted(Comparator.reverseOrder()).toList();
				final int places = slot.equals("neck") ? 1 : 2;
				for (int i = places - 1; i >= 0; i--)
				{
					final int id = jewel(slot, i < best.size() ? best.get(i) : 0);
					if (id == 0)
					{
						break; // No upgrade for the weaker place, nor for the stronger one.
					}
					add.accept(id);
				}
			}
		}

		private int jewel(String slot, int defence)
		{
			for (int row = grade; row >= 0; row--)
			{
				final Set<Integer> choices = new LinkedHashSet<>();
				AiOutfit.kb().jewels().getOrDefault(row, List.of()).forEach(choices::addAll);
				final var fallback = profile.plan(row);
				if (fallback != null)
				{
					choices.addAll(fallback.jewels());
				}
				int best = 0;
				for (int id : choices)
				{
					final AiData.Gear g = AiData.getGear(id);
					if ((g == null) || (g.grade() != row) || !g.slot().equals(slot) || AiGearGift.EPIC.contains(id)
						|| (AiData.gearStats(id)[3] <= defence))
					{
						continue;
					}
					int source = id;
					if (!available(id))
					{
						final AiData.Gear sealed = row >= 4 ? AiCraftGrade.sealedOf(id) : null;
						if ((sealed == null) || !wearable.test(id) || !(stock.contains(sealed.id()) || products.contains(sealed.id())))
						{
							continue;
						}
						source = sealed.id();
					}
					if ((best == 0) || (effort(source) < effort(best)))
					{
						best = source;
					}
				}
				if (best != 0)
				{
					return best;
				}
			}
			return 0;
		}

		/** B gloves and boots and most high-grade armor are crafted sealed.
		 * Only follow actual town / Mammon exchanges. Never grant the unsealed version for free. */
		private int part(int id)
		{
			if (have.contains(id) || available(id))
			{
				return id;
			}
			final AiData.Gear sealed = AiCraftGrade.sealedOf(id);
			if ((sealed == null) || (sealed.grade() > grade) || !wearable.test(id))
			{
				return 0;
			}
			final int source = sealed.id();
			return have.contains(source) || stock.contains(source) || products.contains(source) ? source : 0;
		}

		/** A set needs its exact parts, not a mix of the best pieces from each slot.
		 * Skip an incomplete recipe line unless the other parts are already on hand. */
		List<Integer> armor(int chest)
		{
			final var sets = AiOutfit.sets();
			final Set<Integer> preferred = new LinkedHashSet<>();
			for (int row = grade; row >= 0; row--)
			{
				final AiOutfit.GradePlan table = AiOutfit.gradePlan(profession, row, pre);
				if (table != null)
				{
					table.allowed().forEach(v -> preferred.add(v.set()));
				}
				else
				{
					final AiData.GearPlan fallback = profile.plan(row);
					if (fallback != null)
					{
						for (var set : sets.sets().values())
						{
							if (fallback.set1().contains(set.chest()) || fallback.set2().contains(set.chest()))
							{
								preferred.add(set.id());
							}
						}
					}
				}
			}
			int floor = chest;
			for (int id : AiOutfitFit.completeSets(have, sets))
			{
				final var set = sets.get(id);
				if ((set.grade() <= grade) && (preferred.contains(id) || set.type().equals(profile.armorFor(set.grade()))))
				{
					floor = Math.max(floor, set.grade() + 1);
				}
			}
			List<Integer> best = List.of();
			int bestGrade = -1;
			int toMake = Integer.MAX_VALUE;
			for (int id : preferred)
			{
				final var set = sets.get(id);
				if ((set == null) || (set.grade() < floor) || (set.grade() > grade) || (set.grade() < bestGrade))
				{
					continue;
				}
				final var missing = set.parts().values().stream().map(this::part).filter(part -> !have.contains(part)).toList();
				if (missing.contains(0))
				{
					continue;
				}
				final int cost = missing.stream().mapToInt(this::effort).sum();
				if ((set.grade() > bestGrade) || (cost < toMake) || ((cost == toMake) && (missing.size() < best.size())))
				{
					best = missing;
					bestGrade = set.grade();
					toMake = cost;
				}
			}
			return best;
		}
	}
}
