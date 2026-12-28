package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;

import org.l2jmobius.gameserver.entity.actor.Player;

/** Q405 keeps condition 1 throughout the three book errands and the hunt for Praga. */
final class AiClericQuest
{
	static final int QUEST = 405;
	private static final int VIVYAN = 30030;
	private static final int PRAGA = 30333;
	private static final int VIVYAN_BOOK = 1194;
	private static final int SIMPLON_BOOK = 1195;
	private static final int PRAGA_BOOK = 1196;
	private static final int PENDANT = 1198;
	private static final int NECKLACE = 1199;
	private static final Set<Integer> ZOMBIES = Set.of(20026, 20029);

	private AiClericQuest()
	{
	}

	static AiQuestPlan.Step step(Player player, AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked)
	{
		return step(plan, first, asked, id -> player.getInventory().getInventoryItemCount(id, -1) > 0);
	}

	static AiQuestPlan.Step step(AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked, IntPredicate has)
	{
		if (!has.test(SIMPLON_BOOK))
		{
			return first;
		}
		if (!has.test(VIVYAN_BOOK))
		{
			return talk(plan, VIVYAN, "Vivyan");
		}
		if (has.test(PRAGA_BOOK))
		{
			return first; // The quest script advances to condition 2 on receiving the last book.
		}
		if (!has.test(NECKLACE))
		{
			return talk(plan, PRAGA, "Praga");
		}
		if (has.test(PENDANT))
		{
			// Praga asked for the pendant without changing the journal condition.
			asked.remove(PRAGA);
			return talk(plan, PRAGA, "Praga");
		}
		final int[] anchor = AiQuest.npcXyz(plan, PRAGA);
		return new AiQuestPlan.Step(1, "hunt", PRAGA, anchor, List.of(new AiQuestPlan.Need(PENDANT, 1, "Pendant of Mother")),
			ZOMBIES, AiQuest.spotsOf(ZOMBIES, anchor), first.title(), 16);
	}

	private static AiQuestPlan.Step talk(AiQuestPlan.Plan plan, int npc, String name)
	{
		return new AiQuestPlan.Step(1, "talk", npc, AiQuest.npcXyz(plan, npc), List.of(), Set.of(), new int[0][], name, 0);
	}
}
