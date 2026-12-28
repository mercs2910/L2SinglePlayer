package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;

import org.l2jmobius.gameserver.entity.actor.Player;

/** Q219 keeps condition 17 through both exchanges for Arkenia's ink. */
final class AiFateQuest
{
	static final int QUEST = 219;
	private static final int PIXY = 31845, TREANT = 31850, ARKENIA = 30419;
	private static final int GARNET = 3193, DUST = 3198, SEED = 3199, SAP = 3201;
	// Work north from Giran to Oren. Each camp stops counting at ten skulls.
	private static final List<AiQuestPlan.Need> SKULLS = List.of(
		new AiQuestPlan.Need(3196, 10, "Breka Overlord Skull", Set.of(20270)),
		new AiQuestPlan.Need(3194, 10, "Grandis's Skull", Set.of(20554)),
		new AiQuestPlan.Need(3195, 10, "Karul Bugbear Skull", Set.of(20600)),
		new AiQuestPlan.Need(3197, 10, "Leto Overlord Skull", Set.of(20582)));
	private static final AiQuestPlan.Need LEAF = new AiQuestPlan.Need(3200, 1, "Black Willow Leaf", Set.of(27079));

	private AiFateQuest()
	{
	}

	static AiQuestPlan.Step step(Player player, AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked)
	{
		return step(plan, first, asked, id -> player.getInventory().getInventoryItemCount(id, -1));
	}

	static AiQuestPlan.Step step(AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked, IntUnaryOperator count)
	{
		final boolean needDust = count.applyAsInt(DUST) == 0;
		final boolean needSap = count.applyAsInt(SAP) == 0;
		// Finish an existing seed errand even if the player started with the treant.
		if (needSap && (count.applyAsInt(SEED) > 0))
		{
			if (count.applyAsInt(LEAF.id()) == 0)
			{
				return hunt(plan, TREANT, LEAF);
			}
			asked.remove(TREANT);
			return talk(plan, TREANT, "Blight Treant");
		}
		if (needDust)
		{
			if (count.applyAsInt(GARNET) == 0)
			{
				return first;
			}
			for (var skull : SKULLS)
			{
				if (count.applyAsInt(skull.id()) < skull.count())
				{
					return hunt(plan, PIXY, skull);
				}
			}
			asked.remove(PIXY);
			return first;
		}
		if (needSap)
		{
			return talk(plan, TREANT, "Blight Treant");
		}
		asked.remove(ARKENIA);
		return talk(plan, ARKENIA, "Arkenia");
	}

	private static AiQuestPlan.Step talk(AiQuestPlan.Plan plan, int npc, String name)
	{
		return new AiQuestPlan.Step(17, "talk", npc, AiQuest.npcXyz(plan, npc), List.of(), Set.of(), new int[0][], name, 0);
	}

	private static AiQuestPlan.Step hunt(AiQuestPlan.Plan plan, int npc, AiQuestPlan.Need need)
	{
		final int[] anchor = AiQuest.npcXyz(plan, npc);
		final var mob = AiKb.getNpc(need.sources().iterator().next());
		return new AiQuestPlan.Step(17, "hunt", npc, anchor, List.of(need), need.sources(),
			AiQuest.spotsOf(need.sources(), anchor), need.name(), mob == null ? 0 : mob.level());
	}
}
