package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

	static List<Goal> goals(List<Player> pack, Set<Integer> products, Map<Integer, Integer> stock, Set<Integer> ready, Set<Integer> skilled)
	{
		final List<Goal> out = new ArrayList<>();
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
			final boolean archer = profile.weapons().contains("BOW");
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
				if (g.sealed())
				{
					continue; // Don't order another copy while the first awaits unsealing.
				}
				if (g.slot().equals("chest") && (AiBrain.score(g, profile, p.getLevel()) > 0))
				{
					chest = Math.max(chest, g.grade());
				}
				if (g.slot().equals("weapon") && (archer ? g.kind().equals("BOW") : AiBrain.score(g, profile, p.getLevel()) > 0))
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
			if (archer || support)
			{
				final int weapon = plan.weapon(attack, archer);
				if (weapon != 0)
				{
					out.add(new Goal(archer ? 1 : 4, p, weapon));
					stock.computeIfPresent(weapon, (k, n) -> n > 1 ? n - 1 : null);
				}
			}
			for (int id : plan.armor(chest))
			{
				out.add(new Goal(support ? 3 : 2, p, id));
				stock.computeIfPresent(id, (k, n) -> n > 1 ? n - 1 : null);
			}
		}
		// Stable within a tier: preserve party order and keep each set together.
		out.sort(Comparator.comparingInt(Goal::tier));
		return out;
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

		int weapon(int attack, boolean archer)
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
					if (have.contains(id) || (AiData.gearStats(id)[profile.mage() ? 1 : 0] <= attack))
					{
						continue;
					}
					final AiData.Gear g = AiData.getGear(id);
					if ((g == null) || !g.slot().equals("weapon") || (archer && !g.kind().equals("BOW"))
						|| ((profession == 34) && (grade >= 2) && !g.kind().equals("DUAL")))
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
