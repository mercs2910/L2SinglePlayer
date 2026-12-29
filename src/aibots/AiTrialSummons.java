package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;

import org.l2jmobius.gameserver.entity.actor.Player;

/** Revisit the encounter that creates a temporary trial NPC, including after a reconnect. */
final class AiTrialSummons
{
	private AiTrialSummons()
	{
	}

	static AiQuestPlan.Step step(Player player, AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked)
	{
		return step(plan, first, asked, id ->
		{
			// Raldo can appear in two different caves. Look locally, in the player's own instance.
			final var npc = AiSocial.findNpc(player, 6000, n -> (n.getId() == id) && !n.isAlikeDead());
			return npc == null ? null : new int[] {npc.getX(), npc.getY(), npc.getZ()};
		});
	}

	static AiQuestPlan.Step step(AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked, IntFunction<int[]> locate)
	{
		final int cond = first.cond();
		final int trigger = switch (plan.id())
		{
			case 211 -> ((cond == 7) || (cond == 10)) ? cond - 1 : 0; // Baraham / Succubus Queen summon Raldo.
			case 225 -> cond == 17 ? 16 : 0; // Dig under the tree again for the chest.
			case 227 -> switch (cond)
			{
				case 2 -> 1; // Seven more Revenants summon Aruraune.
				case 6, 7, 8 -> 5; // Katari summons the inspector, rescued pilgrim or fleeing betrayer.
				case 12, 15 -> cond - 1; // Kakan / Nyakuri
				default -> 0;
			};
			default -> 0;
		};
		if (trigger == 0)
		{
			return first;
		}
		final var source = plan.step(trigger);
		final boolean talk = "talk".equals(first.kind()) || "meet".equals(first.kind());
		if ((source == null) || (!talk && (first.mobs().size() != 1)))
		{
			return first;
		}
		final int target = talk ? first.npc() : first.mobs().iterator().next();
		final int[] pos = locate.apply(target);
		if (pos != null)
		{
			// A new visit is useful only after the summoned NPC has actually appeared and gone.
			if ("talk".equals(source.kind()))
			{
				asked.remove(source.npc());
			}
			if (talk)
			{
				return new AiQuestPlan.Step(cond, "talk", target, pos, List.of(), Set.of(), new int[0][], first.title(), 0);
			}
			// Aruraune spawns on the last corpse. The betrayer runs away immediately.
			if ((cond == 2) || (cond == 8))
			{
				final int[][] spots = {{pos[0], pos[1], pos[2], 1}};
				return new AiQuestPlan.Step(cond, "kill", 0, null, List.of(), first.mobs(), spots, first.title(), first.mobMax());
			}
			return first;
		}
		if ("talk".equals(source.kind()))
		{
			// Another cleric can kill the shared inspector. Katari cannot start a second
			// encounter until the first pilgrim has left, so save the request until then.
			if ((target == 27129) && (locate.apply(30732) != null))
			{
				asked.remove(source.npc());
				return first;
			}
			if (asked.contains(source.npc()))
			{
				return first;
			}
			asked.remove(target);
			return new AiQuestPlan.Step(cond, "talk", source.npc(), source.xyz(), List.of(), Set.of(), new int[0][], source.title(), 0);
		}
		// Use kills even if the quest item from the first encounter is still in the bag.
		asked.remove(target);
		return new AiQuestPlan.Step(cond, "kill", 0, null, List.of(), source.mobs(), source.spots(), source.title(), source.mobMax());
	}
}
