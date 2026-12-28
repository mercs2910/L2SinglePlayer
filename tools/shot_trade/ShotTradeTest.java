package org.l2jmobius.gameserver.aibots;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;

import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.data.xml.BuyListData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.MultisellData;
import org.l2jmobius.gameserver.mechanics.multisell.Ingredient;
import org.l2jmobius.gameserver.mechanics.multisell.ListContainer;

/** Read the current Interlude data in isolation. Never start the game server or open the buy-list database. */
public final class ShotTradeTest
{
	private static void check(boolean ok, String message)
	{
		if (!ok)
		{
			throw new AssertionError(message);
		}
	}

	@SuppressWarnings("unchecked")
	public static void main(String[] args) throws Exception
	{
		final Set<Integer> graded = new HashSet<>();
		final var name = Pattern.compile("(?i)(?:(?:Greater )?Compressed Package of )?(?:Blessed )?(?:Soulshot|Spiritshot)s?: [DCBAS][ -]Grade");
		for (var item : ItemData.getInstance().getAllItems())
		{
			if ((item != null) && name.matcher(item.getName()).matches())
			{
				graded.add(item.getId());
			}
		}
		check(graded.size() == 45, "15 loose and 30 packed shots: " + graded);
		for (int id = -300; id < 100000; id++)
		{
			check(AiShotTrade.craftOnly(id) == graded.contains(id), "wrong shot classification: " + id);
		}

		final var buys = new BuyListData() { @Override public void load() {} };
		final var multis = new MultisellData() { @Override public void load() {} };
		final var field = MultisellData.class.getDeclaredField("_entries");
		field.setAccessible(true);
		final var lists = (Map<Integer, ListContainer>) field.get(multis);
		final var parser = DocumentBuilderFactory.newInstance().newDocumentBuilder();
		int files = 0, removed = 0, kept = 0;
		for (String shop : List.of("buylists", "multisell"))
		{
			try (var paths = Files.walk(Path.of("data", shop)))
			{
				for (Path file : paths.filter(f -> f.getFileName().toString().matches("[0-9]+\\.xml")).toList())
				{
					files++;
					final var doc = parser.parse(file.toFile());
					final var rows = doc.getElementsByTagName("item");
					final int listId = Integer.parseInt(file.getFileName().toString().replace(".xml", ""));
					if (shop.equals("buylists"))
					{
						buys.parseDocument(doc, file.toFile());
						final var list = buys.getBuyList(listId);
						final Set<Integer> expected = new LinkedHashSet<>();
						for (int j = 0; j < rows.getLength(); j++)
						{
							final int id = Integer.parseInt(((Element) rows.item(j)).getAttribute("id"));
							if (graded.contains(id))
							{
								removed++;
								check(list.getProductByItemId(id) == null, "still purchasable: " + file + " / " + id);
							}
							else if (ItemData.getInstance().getTemplate(id) != null)
							{
								expected.add(id);
							}
						}
						check(list.getProducts().stream().map(p -> p.getItemId()).toList().equals(List.copyOf(expected)), "buy list: " + file);
						kept += expected.size();
						continue;
					}

					multis.parseDocument(doc, file.toFile());
					final var entries = lists.get(listId).getEntries();
					int index = 0;
					for (int j = 0; j < rows.getLength(); j++)
					{
						final var products = ((Element) rows.item(j)).getElementsByTagName("production");
						final List<Integer> ids = new ArrayList<>();
						for (int p = 0; p < products.getLength(); p++)
						{
							ids.add(Integer.parseInt(((Element) products.item(p)).getAttribute("id")));
						}
						if (ids.stream().anyMatch(graded::contains))
						{
							removed++;
							continue;
						}
						final var entry = entries.get(index++);
						check(entry.getEntryId() == index && entry.getProducts().stream().map(Ingredient::getItemId).toList().equals(ids), "multisell: " + file + " / " + index);
						kept++;
					}
					check(entries.size() == index, "unexpected offers: " + file);
				}
			}
		}
		check(lists.get(9100401).getEntries().size() == 12, "GM shop, NG + arrows + beast shots");
		check(lists.get(320540001).getEntries().size() == 5, "mixed bundles removed");
		check(removed >= 148, "missing Interlude shops");
		RatesConfig.RATE_QUEST_REWARD_ADENA = 3;
		RatesConfig.RATE_QUEST_REWARD = 1.5f;
		check(AiShotTrade.rewardAdena(1463, 71, true) == 1060, "count rounded before pricing");
		check(AiShotTrade.rewardAdena(2510, 50, false) == 900, "no double multiplier");
		check(AiShotTrade.rewardAdena(2511, 600, false) == 21000, "C-grade spiritshots");
		System.out.println("Shot trade OK: " + files + " lists, " + kept + " retained offers, " + removed + " removed, 45 shot IDs, quest prices");
	}
}
