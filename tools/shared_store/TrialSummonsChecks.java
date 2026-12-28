package org.l2jmobius.gameserver.aibots;

import java.util.HashSet;
import java.util.Set;

/** Drive the same journal condition through absence, appearance and expiry of a scripted NPC. */
final class TrialSummonsChecks
{
	private static void check(boolean ok, String message)
	{
		if (!ok)
		{
			throw new AssertionError(message);
		}
	}

	private static void encounter(int quest, int cond, int target, int trigger)
	{
		final var plan = AiQuestPlan.get(quest);
		final var first = plan.step(cond);
		final var asked = new HashSet<Integer>();
		final String label = "Q" + quest + " cond " + cond;
		final boolean summonByTalk = trigger >= 30000;
		final var retry = AiTrialSummons.step(plan, first, asked, id -> null);
		check(retry.cond() == cond, label + " must stay on the current journal condition");
		if (summonByTalk)
		{
			check("talk".equals(retry.kind()) && (retry.npc() == trigger) && (retry.xyz().length == 3), label + " summoner");
			asked.add(trigger);
			check(AiTrialSummons.step(plan, first, asked, id -> null) == first, label + " must not spam the summoner");
		}
		else
		{
			check("kill".equals(retry.kind()) && retry.items().isEmpty() && retry.mobs().equals(Set.of(trigger))
				&& (retry.spots().length > 0), label + " should repeat the kill even with a full bag");
		}
		final int[] pos = {123, 456, -789};
		final var live = AiTrialSummons.step(plan, first, asked, id -> id == target ? pos : null);
		check((live.cond() == cond) && !asked.contains(trigger), label + " must follow a fresh spawn");
		if (target >= 30000)
		{
			check("talk".equals(live.kind()) && (live.npc() == target) && (live.xyz()[0] == pos[0]), label + " live dialogue");
		}
		else
		{
			check("kill".equals(live.kind()) && live.mobs().equals(Set.of(target)), label + " live combat");
			if ((target == 27128) || (target == 27130))
			{
				check(live.spots()[0][0] == pos[0], label + " must track the actual spawn");
			}
		}
		final var expired = AiTrialSummons.step(plan, first, asked, id -> null);
		check((expired.npc() == retry.npc()) && expired.mobs().equals(retry.mobs()), label + " after expiry");
	}

	static void verify()
	{
		encounter(211, 7, 30646, 27113);
		encounter(211, 10, 30646, 27114);
		encounter(225, 17, 30628, 30627);
		encounter(227, 2, 27128, 27099);
		encounter(227, 6, 27129, 30668);
		encounter(227, 7, 30732, 30668);
		encounter(227, 8, 27130, 30668);
		encounter(227, 12, 27131, 30669);
		encounter(227, 15, 27132, 30670);
		final var plan = AiQuestPlan.get(227);
		final var inspector = plan.step(6);
		final var asked = new HashSet<>(Set.of(30668));
		check(AiTrialSummons.step(plan, inspector, asked, id -> id == 30732 ? new int[3] : null) == inspector,
			"cannot summon another inspector while the previous pilgrim is still here");
		check(AiTrialSummons.step(plan, inspector, asked, id -> null).npc() == 30668,
			"Katari can restart the encounter after the old pilgrim leaves");
		final var first = plan.step(1);
		check(AiTrialSummons.step(plan, first, Set.of(), id -> { throw new AssertionError("unexpected lookup"); }) == first,
			"regular hunts keep the original plan");
		System.out.println("PROBE PASS Q211/Q225/Q227 nine temporary encounters and recovery after expiry");
	}
}
