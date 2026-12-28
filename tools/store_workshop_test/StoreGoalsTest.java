package org.l2jmobius.gameserver.aibots;

import java.util.List;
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

	public static void main(String[] args)
	{
		AiData.loadKb();
		final var bows = Set.of(272, 280, 283, 286, 287, 289, 7575);
		final var sets = Set.of(395, 417, 2424, 398, 418, 2431, 400, 420, 2436);
		for (int job : List.of(9, 24, 37))
		{
			check(plan(job, 39, Set.of(), bows, Set.of()).weapon(0, true) == 280, "D-Grade bow before 40");
			check(plan(job, 46, Set.of(), bows, Set.of()).weapon(0, true) == 286, "C-Grade bow");
			check(plan(job, 46, Set.of(), bows, Set.of(283)).weapon(0, true) == 283, "use the bow in stock first");
			check(plan(job, 46, Set.of(), bows, Set.of(4822)).weapon(0, true) == 4822, "existing SA weapon before new craft");
			check(plan(job, 46, Set.of(), bows, Set.of(283)).weapon(323, true) == 0, "no weaker replacement");
			check(plan(job, 76, Set.of(), Set.of(287), Set.of()).weapon(0, true) == 287, "fallback to the smith's best available grade");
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
		check(plan(16, 46, Set.of(), Set.of(84, 286), Set.of()).weapon(0, false) == 84, "Bishop caster weapon");
		check(plan(34, 46, Set.of(), Set.of(135, 2503), Set.of()).weapon(0, false) == 0, "dances require duals");
		for (int job : List.of(5, 16, 17, 21, 34, 57))
		{
			check(AiStoreGoals.support(AiData.roleOfClass(job), job), "support class " + job);
		}
		check(!AiStoreGoals.support("ARCHER", 9) && !AiStoreGoals.support("DUELIST", 2), "DD classes");
		System.out.println("STORE GOALS OK: " + checks + " checks");
	}
}
