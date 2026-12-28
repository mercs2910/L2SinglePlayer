package org.l2jmobius.gameserver.aibots;

import java.util.Map;

import org.l2jmobius.gameserver.aibots.AiStoreWorkshop.Bill;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;
import org.l2jmobius.gameserver.entity.item.recipe.RecipeList;

/** Run from a copy of the game data folder's parent with Recipes.xml, stats/items and xsd. No database, player or live store. */
public final class StoreWorkshopTest
{
	private static int checks;

	private static void check(boolean value, String name)
	{
		if (!value)
		{
			throw new AssertionError(name);
		}
		checks++;
	}

	private static Bill recipe(int id, Map<Integer, Integer> input, int item, int n, int mp)
	{
		final RecipeList r = RecipeData.getInstance().getRecipeList(id);
		check(AiStoreWorkshop.formula(r) != null, "Store accepts " + id);
		final Bill bill = AiStoreWorkshop.bill(r);
		check(new Bill(input, Map.of(item, n), mp).equals(bill), "Recipe " + id + ": " + bill);
		return bill;
	}

	public static void main(String[] args)
	{
		final Bill soul = recipe(21, Map.of(1459, 1, 1785, 15), 1464, 476, 70);
		final Bill blessed = recipe(324, Map.of(1459, 2, 3031, 30), 3949, 200, 120);
		recipe(688, Map.of(6908, 3, 6911, 3), 1539, 1, 150);
		recipe(829, Map.of(1785, 380, 8658, 50), 8625, 10, 80);
		recipe(30, Map.of(1865, 5, 1869, 5), 1880, 1, 10);
		recipe(32, Map.of(1878, 5, 1869, 5, 1870, 5), 1883, 1, 20);
		final Bill boots = recipe(300, Map.of(2956, 10, 1894, 16, 1885, 2, 1459, 16, 2131, 6), 64, 1, 156);
		check(boots.maximum(boots.times(9).cost(), 5000, true) == 1, "one piece at a time");
		check(soul.times(3).equals(new Bill(Map.of(1459, 3, 1785, 45), Map.of(1464, 1428), 210)), "total amounts");
		check(soul.maximum(Map.of(1459, 100, 1785, 44), 2000, false) == 2, "only whole batches");
		check(soul.maximum(Map.of(1459, 100), 2000, false) == 0, "no ore purchase");
		check(soul.maximum(Map.of(1459, 100, 1785, 500), 209, false) == 2, "mana cap");
		check(soul.maximum(Map.of(1459, 100, 1785, 500, 1464, Integer.MAX_VALUE - 475), 500, false) == 0, "full stack");
		final ItemTemplate item = ItemData.getInstance().getTemplate(883);
		final Bill ring = AiStoreWorkshop.disassemble(item.getId(), item.getCrystalItemId(), item.getCrystalCount(), soul);
		check(ring.equals(new Bill(Map.of(883, 1, 1785, 150), Map.of(1464, 4760, 1459, 31), 700)), "ten batches and change");
		check(ring.gain().keySet().iterator().next() == 1464, "product before crystals");
		check(ring.maximum(Map.of(1785, 150, 883, 1), 699, true) == 0, "all mana needed up front");
		check(ring.maximum(Map.of(1785, 149, 883, 1), 700, true) == 0, "all ore needed up front");
		check(ring.maximum(Map.of(1785, 150, 883, 1), 700, true) == 1, "pay from the broken item");
		check(AiStoreWorkshop.disassemble(72, 1459, 916, null).equals(new Bill(Map.of(72, 1), Map.of(1459, 916), 0)), "pure break");
		check(AiStoreWorkshop.disassemble(883, 1458, 41, soul) == null, "wrong grade");
		check(AiStoreWorkshop.disassemble(883, 1459, 1, blessed) == null, "insufficient crystals");
		check(AiStoreWorkshop.disassemble(883, 1459, 6, blessed).equals(new Bill(Map.of(883, 1, 3031, 90), Map.of(3949, 600), 360)), "exact crystals");
		try
		{
			soul.times(Integer.MAX_VALUE);
			throw new AssertionError("overflow accepted");
		}
		catch (ArithmeticException expected)
		{
			checks++;
		}

		int safe = 0;
		int unsafe = 0;
		int eligible = 0;
		final RecipeData data = RecipeData.getInstance();
		for (int scroll : data.getAllItemIds())
		{
			final RecipeList r = data.getRecipeByItemId(scroll);
			final Bill b = AiStoreWorkshop.bill(r);
			final boolean allowed = AiStoreWorkshop.formula(r) != null;
			if (allowed)
			{
				eligible++;
			}
			if (r.getSuccessRate() == 100)
			{
				check((b != null) && (b.mp() > 0) && (b.maximum(b.cost(), b.mp(), false) == 1), r.getRecipeName());
				// Titan Key requires quest items. The ring and bead are themselves quest items.
				final boolean quest = (r.getItemId() == 3030) || (r.getItemId() == 3139) || (r.getItemId() == 3136);
				final boolean townOnly = (r.getItemId() >= 5551) && (r.getItemId() <= 5554);
				check(allowed == (!quest && !townOnly), "Store rules " + r.getRecipeName());
				safe++;
			}
			else
			{
				check((b == null) && !allowed, r.getRecipeName());
				unsafe++;
			}
		}
		check((safe > 0) && (unsafe > 0), "datapack loaded");
		System.out.println("WORKSHOP OK: " + checks + " checks, " + eligible + "/" + safe + " guaranteed recipes eligible, " + unsafe + " chance recipes rejected");
	}
}
