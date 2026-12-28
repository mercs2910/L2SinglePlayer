package org.l2jmobius.gameserver.aibots;

import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;

/** Interlude weapon shots. Only NPC offers and non-crafting sources use this rule. */
public final class AiShotTrade
{
	private AiShotTrade()
	{
	}

	/** Also excludes both sizes of D-S packs. NG, beast shots and recipes stay available. */
	public static boolean craftOnly(int id)
	{
		return ((id >= 1463) && (id <= 1467)) || ((id >= 2510) && (id <= 2514)) || ((id >= 3948) && (id <= 3952))
			|| ((id >= 5135) && (id <= 5139)) || ((id >= 5141) && (id <= 5145)) || ((id >= 5147) && (id <= 5151))
			|| ((id >= 5251) && (id <= 5255)) || ((id >= 5257) && (id <= 5261)) || ((id >= 5263) && (id <= 5267));
	}

	/** Convert only quest rewards. Preserve the original item multiplier and never apply a second, adena multiplier. */
	public static int rewardAdena(int id, int count, boolean rated)
	{
		if (rated)
		{
			count *= RatesConfig.RATE_QUEST_REWARD;
		}
		return (int) Math.clamp((long) count * ItemData.getInstance().getTemplate(id).getReferencePrice(), 0L, Integer.MAX_VALUE);
	}
}
