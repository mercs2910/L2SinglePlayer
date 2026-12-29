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
		check(!AiData.isTopGear(28) && !AiBag.expensive(28), "eligible for return");
		System.out.println("STORE RETURN OK");
	}
}
