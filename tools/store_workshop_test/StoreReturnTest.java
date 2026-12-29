package org.l2jmobius.gameserver.aibots;

import java.util.List;

public class StoreReturnTest
{
	private static void check(boolean ok, String reason)
	{
		if (!ok)
		{
			throw new AssertionError(reason);
		}
	}

	public static void main(String[] args)
	{
		AiData.loadKb();
		final var pants = AiData.getGear(28);
		final var leather = AiData.getGear(29);
		for (int job : List.of(53, 54, 56))
		{
			final var profile = AiBrain.profile(List.of(job));
			final long plain = AiBrain.score(pants, profile, 12);
			final long better = AiBrain.score(leather, profile, 12);
			check(AiStoreNeeds.replaced(better, plain, 0), "Leather Pants replace Pants " + job);
			check(AiBrain.planSet(profile, pants, 12) == 0, "not a planned set " + job);
			check(AiStoreNeeds.replaced(plain, plain, 0), "duplicate");
			check(!AiStoreNeeds.replaced(plain, better, 1), "new upgrade");
			check(!AiStoreNeeds.replaced(better, plain, 1), "set benefit");
			check(!AiStoreNeeds.replaced(0, plain, 0), "empty slot");
		}
		// The starter exception covers both armor slots, without relaxing class rules for graded gear or robes.
		final var dwarf = AiBrain.profile(List.of(53));
		final long shirt = AiBrain.score(AiData.getGear(22), dwarf, 12);
		check((shirt > 0) && (AiBrain.score(AiData.getGear(26), dwarf, 12) > shirt), "Bronze Breastplate beats Leather Shirt");
		check(AiBrain.score(AiData.getGear(34), dwarf, 12) > AiBrain.score(leather, dwarf, 12), "Bronze Gaiters beat Leather Pants");
		check(AiBrain.score(AiData.getGear(425), dwarf, 12) == 0, "heavy fighter rejects robes");
		check(AiBrain.score(leather, AiBrain.profile(List.of(10)), 12) == 0, "mage rejects starter leather");
		check(AiBrain.score(AiData.getGear(376), dwarf, 20) > 0, "D-grade heavy armor is available");
		check(AiBrain.score(AiData.getGear(413), dwarf, 20) == 0, "D-grade light armor remains off class");
		check(!AiData.isTopGear(28) && !AiBag.expensive(28), "eligible for return");
		System.out.println("STORE RETURN OK");
	}
}
