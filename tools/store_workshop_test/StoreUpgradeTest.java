package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.entity.item.enums.ItemLocation;
import org.l2jmobius.gameserver.entity.item.instance.Item;

/** Run in an isolated game fixture with config/Player.ini, data/aibots/kb, stats/items, xsd, multisell and EnchantItem{Data,Groups}.xml. */
public final class StoreUpgradeTest
{
	private static int checks;

	private static void check(boolean condition, String label)
	{
		if (!condition)
		{
			throw new AssertionError(label);
		}
		checks++;
	}

	private static int scroll(int id, int plus, Map<Integer, Integer> stock)
	{
		return scroll(id, plus, stock, Map.of());
	}

	private static int scroll(int id, int plus, Map<Integer, Integer> stock, Map<Integer, Integer> used)
	{
		final Item item = new Item(900_000_000 + checks, id);
		item.setItemLocation(ItemLocation.PAPERDOLL, 0, false);
		item.setEnchantLevel(plus);
		return AiStoreUpgrade.scroll(null, item, stock, used);
	}

	public static void main(String[] args)
	{
		PlayerConfig.load();
		AiData.loadKb();
		final var archer = AiBrain.profile(List.of(9));
		final var mage = AiBrain.profile(List.of(12));
		final var bow = AiStoreUpgrade.ability(archer, 286);
		check(!bow.mammon() && (bow.weapon() == 286) && "Cheap Shot".equals(bow.sa()), "Eminence Bow, archer SA");
		check(AiStoreUpgrade.materials(bow).equals(Map.of(4659, 1, 2131, 555, 57, 1665000)), "C-grade crystal, gems and adena");
		check(AiStoreUpgrade.ability(archer, bow.product()) == null, "do not replace an existing SA");
		check(AiStoreUpgrade.ability(archer, 280) == null, "D-grade weapon has no SA");
		check("Acumen".equals(AiStoreUpgrade.ability(mage, 84).sa()), "caster SA");
		final var staff = AiStoreUpgrade.ability(mage, 212);
		check(staff.mammon() && AiStoreUpgrade.materials(staff).equals(Map.of(5579, 1, 2133, 147)), "Mammon A-grade staff");
		final var draconic = AiStoreUpgrade.ability(archer, 7575);
		check(draconic.mammon() && AiStoreUpgrade.materials(draconic).equals(Map.of(draconic.crystal(), 1, 2134, 82)), "Mammon S-grade bow");
		check(AiStoreUpgrade.stone(45, Map.of(8753, 1)) == 0, "no stone before level 46");
		check(AiStoreUpgrade.stone(46, Map.of(8723, 1, 8753, 1, 8754, 1)) == 8753, "best available legal grade");
		check(AiStoreUpgrade.stone(76, Map.of(8729, 1, 8743, 1, 8748, 1, 8753, 0)) == 8748, "ignore reserved stones");
		check(AiStoreUpgrade.stone(52, Map.of(8762, 1)) == 8725, "collect a normal stone at the right level");
		check(scroll(286, 0, Map.of()) == 951, "ordinary scroll to gather");
		check(scroll(286, 2, Map.of(951, 1, 953, 1, 6573, 1)) == 951, "ordinary scroll first");
		check(scroll(286, 3, Map.of(951, 1, 6573, 1)) == 0, "no ordinary or blessed risk after +3");
		check(scroll(286, 3, Map.of(953, 1)) == 953, "guaranteed crystal bonus");
		check(scroll(286, 3, Map.of(953, 1), Map.of(953, 1)) == 0, "crystal scroll cannot be reserved twice");
		check(scroll(286, 16, Map.of(953, 1)) == 0, "weapon cap");
		check(scroll(356, 3, Map.of(952, 1)) == 952, "full body can reach +4 safely");
		check(scroll(356, 4, Map.of(952, 1)) == 0, "full body beyond safe range");
		check(scroll(924, 2, Map.of(730, 1)) == 730, "jewelry uses armor scroll");
		check(scroll(924, 3, Map.of(730, 1)) == 0, "risk to jewelry rejected");
		check(scroll(924, 2, Map.of(730, 1, 6570, 1), Map.of(730, 1)) == 6570, "the second accessory can use the other safe scroll");
		System.out.println("STORE UPGRADE OK: " + checks + " checks");
	}
}
