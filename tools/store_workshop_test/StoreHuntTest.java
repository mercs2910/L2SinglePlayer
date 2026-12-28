package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.entity.actor.enums.npc.DropType;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropGroupHolder;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropHolder;

/** No game world required. The smith's priority is independent of XML ordering and spoil-only items need a spoiler. */
public final class StoreHuntTest
{
	public static void main(String[] args)
	{
		final Map<Integer, Integer> wanted = Map.of(1869, 1, 1870, 2, 2956, 3);
		final DropHolder iron = new DropHolder(DropType.SPOIL, 1869, 1, 1, 5);
		final DropHolder coal = new DropHolder(DropType.DROP, 1870, 1, 3, 1);
		final DropHolder part = new DropHolder(DropType.DROP, 2956, 1, 1, 50);
		final var excluded = new DropGroupHolder(0);
		excluded.addDrop(coal);
		final var group = new DropGroupHolder(20);
		group.addDrop(coal);
		group.addDrop(part);
		final var mixed = AiStoreHunt.ranks(wanted, List.of(part), List.of(group), List.of(iron));
		if ((mixed.best(false) != 2) || (mixed.best(true) != 1)
			|| (AiStoreHunt.ranks(wanted, List.of(part), List.of(excluded), null).best(true) != 3)
			|| (AiStoreHunt.ranks(wanted, null, null, List.of(iron)).best(false) != Integer.MAX_VALUE)
			|| (AiStoreHunt.ranks(wanted, List.of(new DropHolder(DropType.DROP, 1870, 0, 0, 1),
				new DropHolder(DropType.DROP, 2956, 1, 1, 0)), null, null).best(false) != Integer.MAX_VALUE)
			|| (AiStoreHunt.ranks(Map.of(), List.of(part), List.of(group), List.of(iron)).best(true) != Integer.MAX_VALUE))
		{
			throw new AssertionError("Shared store hunt order");
		}
		System.out.println("STORE HUNT OK");
	}
}
