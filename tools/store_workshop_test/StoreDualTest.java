package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.config.FeatureConfig;

/** Run with stats/items, xsd and multisell data from the Interlude server. */
public final class StoreDualTest
{
	private static void check(boolean ok, String what)
	{
		if (!ok)
		{
			throw new AssertionError(what);
		}
	}

	public static void main(String[] args)
	{
		final boolean strict = FeatureConfig.ALT_STRICT_SEVENSIGNS;
		try
		{
			FeatureConfig.ALT_STRICT_SEVENSIGNS = false;
			final var bills = AiStoreDual.recipes(Map.of(123, 1));
			check(bills.size() == 116, "Interlude duals: " + bills.size());
			check(Map.of(123, 2, 1458, 145, 57, 94250).equals(bills.get(2516)), "two distinct Sabers needed");
			check(List.copyOf(bills.get(2516).keySet()).equals(List.of(123, 1458, 57)), "display order");
			check(Map.of(72, 1, 75, 1, 5126, 1, 1459, 203, 57, 609000).equals(bills.get(2566)), "Helton stamp, crystal, fixed fee");
			check(Map.of(73, 1, 75, 1, 1875, 353, 57, 1059000).equals(bills.get(2576)), "Wilbert purity stones and fixed fee");
			check(Map.of(142, 2, 5126, 1, 5575, 1757700).equals(bills.get(5233)), "A stamp and Ancient Adena");
			check(Map.of(80, 1, 2500, 1, 5126, 1, 5575, 3240000).equals(bills.get(6580)), "S stamp and Ancient Adena");
			FeatureConfig.ALT_STRICT_SEVENSIGNS = true;
			final var limited = AiStoreDual.recipes(Map.of());
			check((limited.size() == 111) && !limited.containsKey(5233) && !limited.containsKey(6580), "no Mammon in strict mode");
			System.out.println("STORE DUAL OK: " + bills.size() + " blacksmith exchanges, " + limited.size() + " without Mammon");
		}
		finally
		{
			FeatureConfig.ALT_STRICT_SEVENSIGNS = strict;
		}
	}
}
