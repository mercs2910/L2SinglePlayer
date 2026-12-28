package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.aibots.AiStoreGoals.Goal;
import org.l2jmobius.gameserver.aibots.AiStoreLedger.Job;
import org.l2jmobius.gameserver.aibots.AiStoreUpgrade.Offer;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;

/** One exact exchange or improvement. The client can approve the quoted objects, never supply its own ingredients. */
record AiStoreWork(Goal goal, Offer offer, Map<Item, Integer> payment, String terms)
{
	// Recipe IDs between -N and N already identify normal recipes and salvage.
	static final int DUAL = Integer.MIN_VALUE;
	static final int SA = DUAL + 1;
	static final int ENCHANT = DUAL + 2;
	static final int AUGMENT = DUAL + 3;
	static final int FORGE = DUAL + 4;

	int operation()
	{
		return offer == null ? DUAL : switch (offer.kind())
		{
			case SA, MAMMON -> SA;
			case ENCHANT -> ENCHANT;
			case AUGMENT -> AUGMENT;
		};
	}

	static boolean plain(Item item)
	{
		return (item.getCustomType1() == 0) && (item.getCustomType2() == 0) && !item.isAugmented() && !item.isEnchanted() && !item.isHeroItem() && !item.isShadowItem()
			&& !item.isTimeLimitedItem() && !item.isQuestItem() && item.isTradeable() && item.isDestroyable()
			&& (!item.isEquipable() || (item.isWeapon() && (AiData.bestowOf(item.getId()) == null)));
	}

	static AiStoreWork bind(Goal goal, Offer offer, Map<Item, Integer> payment)
	{
		final Item target = offer == null ? null : offer.item();
		final List<Object> stamp = new ArrayList<>();
		if (target != null)
		{
			stamp.add(List.of(offer.kind().name(), offer.product(), offer.stone(), target.getObjectId(), target.getId(),
				target.getEnchantLevel(), AiStore.augmentation(target), target.getLocationSlot(), offer.action()));
		}
		payment.entrySet().stream().sorted(Comparator.comparingInt(e -> e.getKey().getObjectId())).forEach(e ->
			stamp.add(List.of(e.getKey().getObjectId(), e.getKey().getId(), e.getValue())));
		return new AiStoreWork(goal, offer, Map.copyOf(payment), AiConsole.json(stamp));
	}

	String action()
	{
		return offer == null ? "Обмін на дуали" : offer.action();
	}

	String subject()
	{
		final String name = ItemData.getInstance().getTemplate(goal.item()).getName();
		return goal.who().getName() + " · " + name + (offer == null ? " · два мечі +0 буде витрачено" : " +" + offer.item().getEnchantLevel());
	}

	Job job(int serial, Player smith)
	{
		final int by = smith.getObjectId();
		return new Job(serial, by, smith.getName(), subject(), 1, 0, offer == null ? goal.item() : offer.item().getObjectId(),
			offer == null ? 0 : offer.item().getEnchantLevel(), 0, operation(), 0, by, terms, goal.who().getObjectId(), goal.item());
	}

	static boolean busy(Player p)
	{
		return !AiAct.canUseItems(p) || AiSocial.handsLocked(p) || !p.isOnline() || p.isInCombat() || p.isAttackingNow() || p.isCastingNow()
			|| p.isCrafting() || p.isProcessingTransaction() || p.isTeleporting() || p.isInStoreMode() || p.isFishing()
			|| p.isSitting() || p.isEnchanting() || p.isInOlympiadMode() || (p.getActiveTradeList() != null);
	}

	String issue(Player smith)
	{
		if (busy(smith))
		{
			return "Коваль зараз зайнятий.";
		}
		return (offer != null) && busy(goal.who()) ? "Дочекайся, поки персонаж звільниться." : "";
	}

	Map<String, Object> quote(Player smith)
	{
		final var need = new LinkedHashMap<Integer, Integer>();
		final var have = new HashMap<Integer, Integer>();
		for (var e : payment.entrySet())
		{
			need.merge(e.getKey().getId(), e.getValue(), Math::addExact);
			have.merge(e.getKey().getId(), e.getKey().getCount(), Math::addExact);
		}
		final var costs = need.keySet().stream().sorted().map(id -> List.of(id, need.get(id), have.get(id))).toList();
		return Map.of("id", operation(), "smith", smith.getObjectId(), "by", smith.getName(), "cost", costs,
			"gain", List.of(), "max", 1, "action", action(), "issue", issue(smith));
	}
}
