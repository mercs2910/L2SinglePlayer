package org.l2jmobius.gameserver.aibots;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;

import org.l2jmobius.gameserver.entity.actor.Player;

/** Q231 keeps all three recommendations under journal condition 1. */
final class AiMaestroQuest
{
	static final int QUEST = 231;
	private static final int BALANKI = 30533, FILAUR = 30535, ARIN = 30536, TOMA = 30556, CROTO = 30671, LORAIN = 30673;
	private static final int BALANKI_LETTER = 2864, FILAUR_LETTER = 2865, ARIN_LETTER = 2866;
	private static final int PORTRAIT = 2869, NECKLACE = 2870, BLUEPRINT = 2871, BROKEN_DEVICE = 2916;
	private static final int ARCHITECTURE = 2873, REPORT = 2874, INGREDIENTS = 2875;
	private static final List<AiQuestPlan.Need> KAMURU = List.of(new AiQuestPlan.Need(NECKLACE, 1, "Necklace of Kamuru", Set.of(27133)));
	private static final List<AiQuestPlan.Need> ANTIDOTE = List.of(
		new AiQuestPlan.Need(2876, 10, "Stinger Wasp Needle", Set.of(20229)),
		new AiQuestPlan.Need(2877, 10, "Marsh Spider Web", Set.of(20233)),
		new AiQuestPlan.Need(2878, 10, "Blood of Leech", Set.of(20225)));

	private AiMaestroQuest()
	{
	}

	static AiQuestPlan.Step step(Player player, AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked)
	{
		final var state = player.getQuestState(plan.script());
		return state == null ? first : step(plan, first, asked, state.getInt("bCond"), id -> (int) player.getInventory().getInventoryItemCount(id, -1));
	}

	static AiQuestPlan.Step step(AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked, int balanki, IntUnaryOperator count)
	{
		if (count.applyAsInt(ARIN_LETTER) == 0)
		{
			// The first visit to Toma breaks the prototype and teleports the player.
			// The second, possibly at another spawn, exchanges it for five devices.
			if ((count.applyAsInt(BLUEPRINT) > 0) || (count.applyAsInt(BROKEN_DEVICE) > 0))
			{
				return talk(plan, asked, TOMA, "Toma");
			}
			return talk(plan, asked, ARIN, "Arin");
		}
		if (count.applyAsInt(BALANKI_LETTER) == 0)
		{
			// Balanki starts Croto's errand with a flag alone. After Croto writes the
			// letter, the same flag becomes 2 and the portrait is removed.
			if (balanki != 1)
			{
				return talk(plan, asked, BALANKI, "Balanki");
			}
			if ((count.applyAsInt(PORTRAIT) == 0) || (count.applyAsInt(NECKLACE) > 0))
			{
				return talk(plan, asked, CROTO, "Croto");
			}
			return hunt(plan, CROTO, KAMURU, Set.of(27133), "Kamuru", 37);
		}
		if (count.applyAsInt(FILAUR_LETTER) == 0)
		{
			if ((count.applyAsInt(REPORT) > 0) || ((count.applyAsInt(ARCHITECTURE) == 0) && (count.applyAsInt(INGREDIENTS) == 0)))
			{
				return talk(plan, asked, FILAUR, "Filaur");
			}
			if (count.applyAsInt(INGREDIENTS) > 0)
			{
				final Set<Integer> mobs = new LinkedHashSet<>();
				for (AiQuestPlan.Need item : ANTIDOTE)
				{
					if (count.applyAsInt(item.id()) < item.count())
					{
						mobs.addAll(item.sources());
					}
				}
				if (!mobs.isEmpty())
				{
					return hunt(plan, LORAIN, ANTIDOTE, mobs, "Lorain", 34);
				}
			}
			return talk(plan, asked, LORAIN, "Lorain");
		}
		return first; // The last elder advances the journal to condition 2 for Lockirin.
	}

	private static AiQuestPlan.Step talk(AiQuestPlan.Plan plan, Set<Integer> asked, int npc, String name)
	{
		// Several errands return to the same NPC while the journal still reads 1.
		asked.remove(npc);
		return new AiQuestPlan.Step(1, "talk", npc, AiQuest.npcXyz(plan, npc), List.of(), Set.of(), new int[0][], name, 0);
	}

	private static AiQuestPlan.Step hunt(AiQuestPlan.Plan plan, int npc, List<AiQuestPlan.Need> items, Set<Integer> mobs, String name, int level)
	{
		final int[] anchor = AiQuest.npcXyz(plan, npc);
		return new AiQuestPlan.Step(1, "hunt", npc, anchor, items, mobs, AiQuest.spotsOf(mobs, anchor), name, level);
	}
}
