/*
 * Local (captain's brigade, 28.12): the symbols (dyes) of a class by level, "kits" of kb\class_gear.json. A bot with its 2nd profession has
 * them drawn in a town for its own adena, and has a weaker set of the table redrawn when a stronger one opens. Symbols that are not of the
 * table (the captain's choice) are never touched.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.l2jmobius.gameserver.data.xml.HennaData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.item.Henna;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;

final class AiHenna
{
	/** Symbol ids wanted from a level on. */
	record Dyes(int from, List<Integer> ids)
	{
	}

	/** They cost at most a half of the money, like the body armor (AiCrewGear.pick). */
	private static final int SHARE = 2;

	/** 2nd profession -> its sets, the lowest level first. */
	private static volatile Map<Integer, List<Dyes>> _kits = Map.of();

	private AiHenna()
	{
	}

	/** @param root the parsed kb\class_gear.json */
	static void load(Object root)
	{
		final Map<Integer, List<Dyes>> kits = new HashMap<>();
		if (AiData.get(root, "kits") instanceof Map<?, ?> map)
		{
			for (Map.Entry<?, ?> e : map.entrySet())
			{
				final List<Dyes> sets = new ArrayList<>();
				for (Object d : AiData.getList(e.getValue(), "dyes"))
				{
					sets.add(new Dyes(AiData.getInt(d, "from"), AiData.getList(d, "ids").stream().map(i -> ((Number) i).intValue()).sorted().toList()));
				}
				kits.put(Integer.parseInt(String.valueOf(e.getKey())), List.copyOf(sets));
			}
		}
		_kits = Map.copyOf(kits);
	}

	static List<Dyes> kit(int secondProfession)
	{
		return _kits.getOrDefault(secondProfession, List.of());
	}

	/** Pure (test): the set to draw now, {@code null} - none opens at this level, it has it already, a stronger one or its own. */
	static Dyes next(List<Dyes> kit, int level, List<Integer> drawn)
	{
		final int best = (int) kit.stream().filter(d -> d.from() <= level).count() - 1;
		final int has = kit.stream().map(Dyes::ids).toList().indexOf(drawn.stream().sorted().toList());
		return (best < 0) || (!drawn.isEmpty() && ((has < 0) || (has >= best))) ? null : kit.get(best);
	}

	/** Has the symbols of its class drawn if they are within a half of {@code money}. @return what was drawn, for the note, or {@code null} */
	static String draw(Player p, long money)
	{
		if (p.isSubClassActive() || (p.getPlayerClass().level() < 2))
		{
			return null;
		}
		PlayerClass second = p.getPlayerClass();
		while (second.level() > 2)
		{
			second = second.getParent();
		}
		final List<Henna> old = Arrays.stream(p.getHennaList()).filter(Objects::nonNull).toList();
		final Dyes want = next(kit(second.getId()), p.getLevel(), old.stream().map(Henna::getDyeId).toList());
		if (want == null)
		{
			return null;
		}
		final List<Henna> marks = want.ids().stream().map(HennaData.getInstance()::getHenna).toList();
		if (marks.stream().anyMatch(h -> (h == null) || !h.isAllowedClass(p.getPlayerClass())))
		{
			return null;
		}
		final long price = marks.stream().mapToLong(h -> ((long) h.getWearCount() * AiSupply.price(h.getDyeItemId())) + h.getWearFee()).sum();
		final long wash = old.stream().mapToLong(Henna::getCancelFee).sum();
		if ((((price + wash) * SHARE) > money) || !p.reduceAdena(ItemProcessType.FEE, (int) price, null, false))
		{
			return null;
		}
		for (int slot = 1; slot <= 3; slot++)
		{
			p.removeHenna(slot); // Its fee and half of the old dyes back - the core's own rule.
		}
		marks.forEach(p::addHenna);
		return text(marks);
	}

	private static String text(List<Henna> marks)
	{
		final String[] names =
		{
			"STR",
			"DEX",
			"CON",
			"INT",
			"WIT",
			"MEN"
		};
		final int[] sum = new int[names.length];
		for (Henna h : marks)
		{
			final int[] one =
			{
				h.getStatSTR(),
				h.getStatDEX(),
				h.getStatCON(),
				h.getStatINT(),
				h.getStatWIT(),
				h.getStatMEN()
			};
			for (int i = 0; i < sum.length; i++)
			{
				sum[i] = Math.min(5, sum[i] + one[i]);
			}
		}
		final StringBuilder sb = new StringBuilder();
		for (int i = 0; i < sum.length; i++)
		{
			if (sum[i] != 0)
			{
				sb.append(sb.isEmpty() ? "" : " ").append(names[i]).append(sum[i] > 0 ? "+" : "").append(sum[i]);
			}
		}
		return sb.toString();
	}
}
