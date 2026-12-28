package org.l2jmobius.gameserver.aibots;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enums.ItemLocation;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.instance.Item;

/** Called at delivery, after party distribution and the player's overflow check. */
public final class AiItemNotices
{
	private AiItemNotices()
	{
	}

	public static void loot(Player receiver, ItemProcessType process, Item item)
	{
		if ((process != ItemProcessType.LOOT) && (process != ItemProcessType.PICKUP) && (process != ItemProcessType.SWEEP))
		{
			return;
		}
		if ((item != null) && item.isEquipable() && !item.isStackable() && !item.isQuestItem()
			&& (item.getOwnerId() == receiver.getObjectId())
			&& ((item.getItemLocation() == ItemLocation.INVENTORY) || (item.getItemLocation() == ItemLocation.PAPERDOLL)))
		{
			AiNotices.event(receiver, "loot", "Здобуто спорядження", item.getId());
		}
	}

	/** Called once per successful batch. CRAFT inventory changes can also be refunds or crystallization. */
	public static void crafted(Player maker, int itemId, int amount)
	{
		if ((maker != null) && (amount > 0) && (itemId > 0))
		{
			AiNotices.event(maker, "craft", amount == 1 ? "Виготовлено" : "Виготовлено ×" + amount, itemId);
		}
	}
}
