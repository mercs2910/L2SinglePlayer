package org.l2jmobius.gameserver.aibots;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The diary and the prices of the market: the days, the finds, the sums, the files. Runs without a server. */
public class AdenBooksTest
{
	private static final long NOW = 1_798_500_000_000L;
	private static int _bad;

	private static void check(String what, Object want, Object got)
	{
		final boolean ok = String.valueOf(want).equals(String.valueOf(got));
		_bad += ok ? 0 : 1;
		System.out.println(ok ? "ok   " + what : "FAIL " + what + ": want " + want + ", got " + got);
	}

	private static AiAdenDiary.Find find(int object, long value)
	{
		return new AiAdenDiary.Find(7577, "Bow \"X\"", "icon.bow", 0, value, "Rose", NOW, object);
	}

	private static String from(AiAdenDiary.Page p)
	{
		return p.levelFrom + "-" + p.level + " " + p.adenaFrom + "-" + p.adena;
	}

	private static void diary()
	{
		final AiAdenDiary.Book book = new AiAdenDiary.Book();
		check("the first page", "70-70 100-100", from(book.page("2026-12-28", NOW, 70, 100)));
		check("the same day", "70-71 100-500", from(book.page("2026-12-28", NOW + 60_000, 71, 500)));
		check("midnight while he plays: from the last known", "71-72 500-900", from(book.page("2026-12-29", NOW + 120_000, 72, 900)));
		check("a day after a pause: from the values now", "73-73 50-50", from(book.page("2026-12-30", NOW + 3_600_000, 73, 50)));
		book.seen = 0;
		check("a day after a logout: from the values now", "74-74 60-60", from(book.page("2026-12-31", NOW + 3_610_000, 74, 60)));
		check("yesterday is not changed", "70-71 100-500", from(book.days.get("2026-12-28")));
		for (int i = 1; i <= 410; i++)
		{
			book.page(LocalDate.of(2026, 12, 31).plusDays(i).toString(), NOW, 74, 60);
		}
		check("400 days are kept", "400 " + LocalDate.of(2026, 12, 31).plusDays(11), book.days.size() + " " + book.days.firstKey());
	}

	private static void finds()
	{
		final List<AiAdenDiary.Find> loot = new ArrayList<>();
		for (int i = 1; i <= 7; i++)
		{
			AiAdenDiary.keep(loot, find(i, i * 10));
		}
		AiAdenDiary.keep(loot, find(6, 60));
		AiAdenDiary.keep(loot, find(8, 5));
		check("the five dearest, an item once", "[70, 60, 50, 40, 30]", loot.stream().map(AiAdenDiary.Find::value).toList());
	}

	private static void diaryFile() throws Exception
	{
		final AiAdenDiary.Book book = new AiAdenDiary.Book();
		book.name = "Rose";
		final AiAdenDiary.Page p = book.page("2026-12-28", NOW, 70, 4_300_000_000L);
		p.minutes = 5;
		p.kills = 12;
		p.deaths = 1;
		p.bosses.add(new AiAdenDiary.Boss("Cyrion", 45, NOW));
		p.loot.add(find(1, 48_800_000));
		final String text = AiAdenDiary.text(Map.of(268_435_456, book));
		check("the diary: integers", "true true false", text.contains("\"adena\":4300000000,") + " " + text.contains("\"time\":" + NOW) + " " + text.matches("(?s).*\\d(\\.\\d|E\\d).*"));
		final Map<Integer, AiAdenDiary.Book> read = AiAdenDiary.parse(text);
		final Object a = AiData.parseJson(text);
		check("the diary: there and back", a, AiData.parseJson(AiAdenDiary.text(read)));
		AiAdenDiary.keep(read.get(268_435_456).days.get("2026-12-28").loot, find(1, 10));
		check("a find of the file does not hide a new one", 2, read.get(268_435_456).days.get("2026-12-28").loot.size());
		check("offline", "{days=[], error=offline, name=}", new TreeMap<>((Map<?, ?>) AiData.parseJson(AiAdenDiary.json(null))));
		check("offline: today", null, AiAdenDiary.today(null));

		final Path dir = Files.createTempDirectory("aden");
		for (String broken : List.of("{\"1\":{\"na", "[]", ""))
		{
			final Path file = Files.writeString(dir.resolve("diary.json"), broken);
			final int[] books = new int[1];
			AiAdenDiary.load(file, t -> books[0] = AiAdenDiary.parse(t).size() + 1);
			check("broken file '" + broken + "'", "0 false " + broken, books[0] + " " + Files.exists(file) + " " + Files.readString(dir.resolve("diary.json.bad")));
			Files.writeString(file, broken);
			AiAdenDiary.load(file, t -> books[0] = AiAdenMarket.parse(t).size() + 1);
			check("broken prices '" + broken + "'", "0 false", books[0] + " " + Files.exists(file));
		}
		Files.delete(dir.resolve("diary.json.bad"));
		Files.delete(dir);
	}

	private static AiBazaar.Lot lot(AiBazaar.Kind kind, boolean perUnit, long adena, AiBazaar.Line... lines)
	{
		final AiBazaar.Lot l = new AiBazaar.Lot(1, kind, 5, "Rose", false, perUnit, NOW, NOW);
		l.adena = adena;
		l.lines.addAll(List.of(lines));
		return l;
	}

	private static AiBazaar.Line line(int id, int count, int enchant, long unit)
	{
		final AiBazaar.Line l = new AiBazaar.Line(id, count, enchant, 0, 0);
		l.unitAdena = unit;
		return l;
	}

	private static int[] q(int... qty)
	{
		return qty;
	}

	private static void prices()
	{
		final Map<String, TreeMap<String, long[]>> all = new HashMap<>();
		final AiBazaar.Kind sell = AiBazaar.Kind.SELL;
		final String day = "2026-12-28";
		check("per unit", true, AiAdenMarket.add(all, day, lot(sell, true, 0, line(1870, 100, 0, 200), line(1871, 9, 0, 50)), q(10, 0), false));
		check("a wanted item", true, AiAdenMarket.add(all, day, lot(AiBazaar.Kind.BUY, true, 0, line(1870, 100, 0, 170)), q(20), false));
		check("a bundle of one item", true, AiAdenMarket.add(all, day, lot(sell, false, 1000, line(1870, 3, 0, 0)), q(3), false));
		check("lowest, average, highest, pieces", "[[2026-12-28, 170, 194, 333, 33]]", AiAdenMarket.rows(all).get("1870"));
		check("enchanted", true, AiAdenMarket.add(all, day, lot(sell, false, 51_000_000_000L, line(7577, 1, 4, 0)), q(1), false));
		check("the keys", "[1870, 7577+4]", new TreeMap<>(all).keySet());

		final AiBazaar.Line swap = line(1, 5, 0, 100);
		swap.unitItems.add(new AiBazaar.Want(1870, 2, 0));
		final AiBazaar.Lot barter = lot(sell, false, 100, line(1, 5, 0, 0));
		barter.items.add(new AiBazaar.Want(1870, 2, 0));
		check("no clear price", "false false false false false", AiAdenMarket.add(all, day, lot(sell, true, 0, swap), q(5), false) + " " + AiAdenMarket.add(all, day, barter, q(5), false) + " " + AiAdenMarket.add(all, day, lot(sell, false, 100, line(1, 5, 0, 0), line(2, 5, 0, 0)), q(5, 5), false) + " " + AiAdenMarket.add(all, day, lot(sell, true, 0, line(1, 5, 0, 10)), q(5), true) + " " + AiAdenMarket.add(all, day, lot(sell, false, 0, line(1, 5, 0, 0)), q(5), false));
		check("nothing of it is written", "[1870, 7577+4]", new TreeMap<>(all).keySet());

		final String text = AiAdenMarket.text(all);
		check("the prices: integers", "true false", text.contains("51000000000") + " " + text.matches("(?s).*\\d(\\.\\d|E\\d).*"));
		check("the prices: there and back", AiAdenMarket.rows(new TreeMap<>(all)), AiAdenMarket.rows(new TreeMap<>(AiAdenMarket.parse(text))));

		final LocalDate today = LocalDate.of(2027, 2, 26);
		for (int i = 0; i < 70; i++)
		{
			AiAdenMarket.add(all, today.minusDays(i).toString(), lot(sell, true, 0, line(1870, 1, 0, 200)), q(1), false);
		}
		AiAdenMarket.trim(all, today);
		check("60 days are kept, an empty item goes", "[1870] 60 " + today.minusDays(59), all.keySet() + " " + all.get("1870").size() + " " + all.get("1870").firstKey());
	}

	public static void main(String[] args) throws Exception
	{
		diary();
		finds();
		diaryFile();
		prices();
		System.out.println(_bad == 0 ? "AdenBooksTest: all ok" : "AdenBooksTest: " + _bad + " failed");
		System.exit(_bad == 0 ? 0 : 1);
	}
}
