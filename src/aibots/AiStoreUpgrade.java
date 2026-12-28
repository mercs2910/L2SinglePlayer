package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.config.FeatureConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.EnchantItemData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enchant.EnchantScroll;
import org.l2jmobius.gameserver.entity.item.enums.ItemLocation;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;

/** Quotes for the captain's approval. No rolling, consuming or changing equipment here. */
final class AiStoreUpgrade
{
	enum Kind { SA, MAMMON, ENCHANT, AUGMENT }

	record Offer(Kind kind, Player who, Item item, int product, int stone, Map<Integer, Integer> cost, String action) {}

	private AiStoreUpgrade()
	{
	}

	static List<Offer> offers(Player p, Map<Integer, Integer> remaining)
	{
		if (!p.isOnline() || AiSocial.handsLocked(p))
		{
			return List.of();
		}
		final var profile = AiSocial.profile(p);
		final var out = new ArrayList<Offer>();
		final var worn = AiEnchant.worn(p);
		worn.removeIf(i -> (i.getItemLocation() != ItemLocation.PAPERDOLL) || (i.getOwnerId() != p.getObjectId())
			|| (i.getCount() != 1) || i.isQuestItem() || i.isPvp() || i.isCommonItem() || !AiSocial.countsAsGear(p, i)
			|| !suitable(AiData.getGear(i.getId()), profile, p.getLevel()));
		worn.sort(Comparator.comparing(AiEnchant::kind));
		final Item w = p.getInventory().getPaperdollItem(Inventory.PAPERDOLL_RHAND);
		final boolean improve = AiEnchant.augmentable(w) && !w.isAugmented() && worn.contains(w);
		// A weapon with an augmentation cannot be exchanged for its SA version.
		final boolean needsSa = improve && !AiData.bestowFor(w.getId()).isEmpty();
		if (needsSa && w.isTradeable() && w.isDestroyable() && (w.getCustomType1() == 0) && (w.getCustomType2() == 0))
		{
			final var sa = ability(profile, w.getId());
			if (sa != null)
			{
				final var product = ItemData.getInstance().getTemplate(sa.product());
				if ((product != null) && product.checkCondition(p, p, false) && !product.isForNpc() && !product.isPetItem())
				{
					final boolean restricted = sa.mammon() && FeatureConfig.ALT_STRICT_SEVENSIGNS;
					out.add(new Offer(restricted ? Kind.MAMMON : Kind.SA, p, w, sa.product(), 0, materials(sa),
						"SA · " + sa.sa() + (restricted ? " · у Маммона" : "")));
				}
			}
		}
		final Map<Integer, Integer> scrolls = new HashMap<>();
		for (Item item : worn)
		{
			final int id = scroll(p, item, remaining, scrolls);
			if (id > 0)
			{
				scrolls.merge(id, 1, Integer::sum);
				final int level = item.getEnchantLevel();
				out.add(new Offer(Kind.ENCHANT, p, item, item.getId(), 0, Map.of(id, 1), "Заточка +" + level + " → +" + (level + 1)));
			}
		}
		if (improve && !needsSa && (Arrays.binarySearch(PlayerConfig.AUGMENTATION_BLACKLIST, w.getId()) < 0))
		{
			final int stone = stone(p.getLevel(), remaining);
			final var grade = w.getTemplate().getCrystalType();
			if ((stone > 0) && (AiEnchant.gemId(grade) > 0))
			{
				final var cost = new LinkedHashMap<Integer, Integer>();
				cost.put(stone, 1);
				cost.put(AiEnchant.gemId(grade), AiEnchant.gemCount(grade));
				out.add(new Offer(Kind.AUGMENT, p, w, w.getId(), stone, Collections.unmodifiableMap(cost), "Аугментація · випадкова"));
			}
		}
		return out;
	}

	private static boolean suitable(AiData.Gear g, AiBrain.Profile profile, int level)
	{
		return (g != null) && (g.temp() == 0) && (g.coupon() == 0) && (AiBrain.score(g, profile, level) > 0);
	}

	/** Town and Mammon use different multisells. Keep class-specific preferences on both. */
	static AiData.Bestow ability(AiBrain.Profile profile, int id)
	{
		final var town = AiCraft.chooseSa(profile, id);
		if ((town != null) || (AiData.bestowOf(id) != null))
		{
			return town;
		}
		final var gear = AiData.getGear(id);
		final var choices = AiData.bestowFor(id).stream().filter(AiData.Bestow::mammon).toList();
		if ((gear == null) || choices.isEmpty())
		{
			return null;
		}
		if (profile.outfit() != null)
		{
			for (String name : profile.outfit().saList(gear.grade(), id))
			{
				for (var sa : choices)
				{
					if (sa.sa().equalsIgnoreCase(name))
					{
						return sa;
					}
				}
			}
		}
		return choices.stream().max(Comparator.comparingInt(b -> AiCraft.saScore(b.sa(), profile.mage(),
			"BOW".equals(gear.kind()), "DAGGER".equals(gear.kind())))).orElse(null);
	}

	static Map<Integer, Integer> materials(AiData.Bestow sa)
	{
		final var cost = new LinkedHashMap<Integer, Integer>();
		cost.put(sa.crystal(), 1);
		cost.put(sa.gem(), sa.gems());
		if (sa.adena() > 0)
		{
			cost.put(Inventory.ADENA_ID, sa.adena());
		}
		return Collections.unmodifiableMap(cost);
	}

	/** Ordinary first. A rare scroll is an option only when actually owned and guaranteed by the core. */
	static int scroll(Player p, Item item, Map<Integer, Integer> remaining, Map<Integer, Integer> used)
	{
		if (!item.isEnchantable() || (item.getEnchantLevel() >= AiEnchantLadder.max(AiEnchant.kind(item))))
		{
			return 0;
		}
		int best = 0;
		int rank = Integer.MAX_VALUE;
		for (EnchantScroll s : EnchantItemData.getInstance().getScrolls())
		{
			if (!s.isValid(item) || (PlayerConfig.DISABLE_OVER_ENCHANTING && (item.getEnchantLevel() == s.getMaxEnchantLevel())))
			{
				continue;
			}
			final double base = s.getChance(p, item);
			if (!(base > 0) || !(base + s.getBonusRate() >= 100))
			{
				continue;
			}
			final int id = s.getId();
			final int rarity = s.getBonusRate() > 0 || s.isSafe() ? 2 : s.isBlessed() ? 1 : 0;
			final boolean available = remaining.getOrDefault(id, 0) > used.getOrDefault(id, 0);
			if (!available && (rarity > 0))
			{
				continue;
			}
			final int priority = available ? rarity : 3;
			if ((priority < rank) || ((priority == rank) && (id < best)))
			{
				rank = priority;
				best = id;
			}
		}
		return best;
	}

	/** Match the bot's stone preference. With no usable stone on hand, gather an ordinary one for this level. */
	static int stone(int level, Map<Integer, Integer> remaining)
	{
		int normal = 0;
		int best = 0;
		for (int id = AiBag.STONE_FIRST; id <= AiBag.STONE_LAST; id++)
		{
			if (AiBag.stonePlayerLevel(id) <= level)
			{
				if (AiBag.stoneGrade(id) == 0)
				{
					normal = id;
				}
				if ((remaining.getOrDefault(id, 0) > 0) && ((best == 0) || (AiBag.stoneRank(id) > AiBag.stoneRank(best))))
				{
					best = id;
				}
			}
		}
		return best == 0 ? normal : best;
	}
}
