package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Run in an isolated folder containing data/aibots/kb. Uses the actual profession and set tables, without a live server. */
public final class StoreGoalsTest
{
	private static int checks;

	private static void check(boolean value, String name)
	{
		if (!value)
		{
			throw new AssertionError(name);
		}
		checks++;
	}

	private static AiStoreGoals.Plan plan(int profession, int level, Set<Integer> have, Set<Integer> products, Set<Integer> stock)
	{
		final var profile = AiBrain.profile(List.of(profession));
		return new AiStoreGoals.Plan(profession, level < 40, AiBrain.gradeForLevel(level), profile, have, products, stock, Set.of(), products, id -> true);
	}

	private static List<Integer> jewelry(int level, Set<Integer> products, Set<Integer> stored, Map<String, List<Integer>> held)
	{
		final var stock = new HashSet<>(stored);
		final var out = new ArrayList<Integer>();
		plan(12, level, Set.of(), products, stock).jewels(held, id ->
		{
			out.add(id);
			stock.remove(id); // One physical copy of each stocked item in this fixture.
		});
		return out;
	}

	private static void weapons()
	{
		final var mixed = Set.of(84, 286, 228, 5286, 299, 2582, 266, 135, 2503);
		for (var job : AiOutfit.kb().plans().keySet())
		{
			final var plan = plan(job, 46, Set.of(), mixed, Set.of());
			final var role = plan.profile().role();
			final int id = plan.weapon(0);
			check(id > 0, "a suitable weapon for class " + job + " / " + role);
			final String kind = AiData.getGear(id).kind();
			check(switch (role)
			{
				case "NUKER", "SUMMONER", "HEALER", "BUFFER" -> kind.equals("MAGIC");
				case "DAGGER" -> kind.equals("DAGGER");
				case "ARCHER" -> kind.equals("BOW");
				case "DESTROYER" -> kind.equals("SWORD2H");
				case "DUELIST" -> kind.equals("DUAL");
				case "POLEARM" -> kind.equals("POLE");
				case "FIST" -> kind.equals("FIST");
				default -> plan.profile().weapons().contains(kind);
			}, "weapon for class " + job + " / " + role + ": " + id);
		}
		check(plan(2, 46, Set.of(), Set.of(5286), Set.of(2582)).weapon(0) == 2582, "stored Gladiator duals");
		check(plan(2, 46, Set.of(), Set.of(5286, 2572), Set.of()).weapon(0) == 2572, "available dual exchange");
		check(plan(2, 46, Set.of(), Set.of(5286), Set.of()).weapon(0) == 0, "no substitute if duals are unavailable");
		check(plan(3, 52, Set.of(), Set.of(78), Set.of()).weapon(0) == 0, "no two-handed sword for a polearm user");
		check(plan(46, 46, Set.of(), Set.of(7897, 299), Set.of()).weapon(0) == 7897, "Destroyer's two-handed blunt");
		check(plan(12, 46, Set.of(), Set.of(84, 228), Set.of()).weapon(101) == 0, "mage compares M.Atk");
		check(plan(12, 46, Set.of(84), Set.of(84, 198, 204), Set.of()).weapon(101) == 0, "do not re-order another staff after a preferred sword");
		check(plan(12, 46, Set.of(6313), Set.of(84, 198), Set.of(204)).weapon(101) == 0, "keep Homunkulus with Acumen");
		check(plan(12, 52, Set.of(6313), Set.of(210), Set.of()).weapon(101) == 210, "next-grade upgrade after Homunkulus");
		check(plan(8, 46, Set.of(), Set.of(228, 286), Set.of()).weapon(136) == 0, "dagger already strong enough");
	}

	private static void jewels()
	{
		final var jewels = Set.of(119, 855, 886);
		check(jewelry(46, jewels, Set.of(), Map.of()).equals(List.of(119, 855, 855, 886, 886)), "all five jewelry places");
		check(jewelry(46, jewels, Set.of(), Map.of("finger", List.of(32))).equals(List.of(119, 855, 855, 886)), "one ring already in bag");
		check(jewelry(46, jewels, Set.of(), Map.of("finger", List.of(32, 32), "ear", List.of(48, 48), "neck", List.of(64))).isEmpty(), "two identical rings, two identical earrings");
		check(jewelry(46, Set.of(886), Set.of(), Map.of("finger", List.of(24, 34, 26))).equals(List.of(886)), "use best two, replace weaker ring");
		check(jewelry(46, Set.of(), Set.of(886), Map.of()).equals(List.of(886)), "one stored ring fills one slot");
		check(jewelry(46, Set.of(886), Set.of(888), Map.of()).equals(List.of(888, 886)), "assign stored ring before crafting another");
		check(jewelry(46, Set.of(882, 886), Set.of(), Map.of("finger", List.of(40, 33))).isEmpty(), "do not downgrade enchanted rings");
		check(jewelry(39, Set.of(882, 886), Set.of(), Map.of()).equals(List.of(882, 882)), "no over-grade jewel");
		check(jewelry(76, Set.of(6725, 6658), Set.of(6658), Map.of()).equals(List.of(6725, 6725)), "sealed Tateossian ring, no epic requests");
		check(jewelry(76, Set.of(6725), Set.of(), Map.of("finger", List.of(AiStoreGoals.jewelDefence(AiData.getGear(6725)), AiStoreGoals.jewelDefence(AiData.getGear(6660))))).isEmpty(), "sealed and epic rings already in bag");
		check(jewelry(61, Set.of(6326, 6327, 6328), Set.of(), Map.of()).equals(List.of(6326, 6327, 6327, 6328, 6328)), "sealed Majestic jewelry");
	}

	public static void main(String[] args)
	{
		AiData.loadKb();
		final var bows = Set.of(272, 280, 283, 286, 287, 289, 7575);
		final var sets = Set.of(395, 417, 2424, 398, 418, 2431, 400, 420, 2436);
		for (int job : List.of(9, 24, 37))
		{
			check(plan(job, 39, Set.of(), bows, Set.of()).weapon(0) == 280, "D-Grade bow before 40");
			check(plan(job, 46, Set.of(), bows, Set.of()).weapon(0) == 286, "C-Grade bow");
			check(plan(job, 46, Set.of(), bows, Set.of(283)).weapon(0) == 283, "use the bow in stock first");
			check(plan(job, 46, Set.of(), bows, Set.of(4822)).weapon(0) == 4822, "existing SA weapon before new craft");
			check(plan(job, 46, Set.of(), bows, Set.of(283)).weapon(323) == 0, "no weaker replacement");
			check(plan(job, 76, Set.of(), Set.of(287), Set.of()).weapon(0) == 287, "fallback to the smith's best available grade");
			check(plan(job, 46, Set.of(398, 418), sets, Set.of()).armor(2).equals(List.of(2431)), "finish Plated Leather");
			check(plan(job, 46, Set.of(400), sets, Set.of()).armor(2).equals(List.of(420, 2436)), "finish Theca");
			check(plan(job, 46, Set.of(398, 418, 2431), sets, Set.of()).armor(2).isEmpty(), "already own the complete set");
			check(plan(job, 46, Set.of(398), Set.of(418, 2436), Set.of()).armor(2).isEmpty(), "no mixed set");
			check(plan(job, 46, Set.of(), sets, Set.of()).armor(3).isEmpty(), "no downgrade of chest");
		}
		final Set<Integer> doom = Set.of(2392, 2417, 601, 2475);
		check(Set.copyOf(plan(9, 52, Set.of(), doom, Set.of()).armor(-1)).equals(doom), "Doom Light requires the actual sealed boots and gloves");
		check(plan(9, 52, Set.of(2392, 2417, 601), doom, Set.of()).armor(3).equals(List.of(2475)), "one sealed pair already in the bag");
		check(plan(9, 52, doom, doom, Set.of()).armor(3).isEmpty(), "no second set while awaiting unsealing");
		check(plan(5, 46, Set.of(), Set.of(356, 2414), Set.of()).armor(-1).equals(List.of(356, 2414)), "Paladin Full Plate set, shield optional");
		check(plan(16, 46, Set.of(), Set.of(439, 471, 2454, 356, 2414), Set.of()).armor(-1).equals(List.of(439, 471, 2454)), "Bishop Karmian set");
		check(plan(16, 46, Set.of(), Set.of(84, 286), Set.of()).weapon(0) == 84, "Bishop caster weapon");
		check(plan(34, 46, Set.of(), Set.of(135, 2503), Set.of()).weapon(0) == 0, "dances require duals");
		for (int job : List.of(5, 16, 17, 21, 34, 57))
		{
			check(AiStoreGoals.support(AiData.roleOfClass(job), job), "support class " + job);
		}
		check(!AiStoreGoals.support("ARCHER", 9) && !AiStoreGoals.support("DUELIST", 2), "DD classes");
		weapons();
		jewels();
		System.out.println("STORE GOALS OK: " + checks + " checks");
	}
}
