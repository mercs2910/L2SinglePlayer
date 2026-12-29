package org.l2jmobius.gameserver.aibots;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/**
 * Harness of AiAdenApi without a live world: the paths, the nearest siege, the check of a translated chapter, the file of the translations
 * and the numbers in the JSON. The model is never asked. Run from an empty folder: the chronicle writes its files there.
 */
public class AdenApiTest
{
	static int ok;
	static int bad;

	static void check(boolean c, String what)
	{
		if (c)
		{
			ok++;
			System.out.println("ok   " + what);
		}
		else
		{
			bad++;
			System.out.println("FAIL " + what);
		}
	}

	public static void main(String[] args) throws Exception
	{
		paths();
		sieges();
		exp();
		translation();
		chronicle();

		if (bad == 0)
		{
			System.out.println("ADEN API TEST ALL OK (" + ok + ")");
			System.exit(0);
		}
		System.out.println("ADEN API TEST FAILED (" + bad + " of " + (ok + bad) + ")");
		System.exit(1);
	}

	static String get(String path)
	{
		return AiAdenApi.handle(AiAdenApi.PREFIX + path, false, Map.of(), null);
	}

	static String translate(Object body)
	{
		return AiAdenApi.handle(AiAdenApi.PREFIX + "chronicle/translate", true, Map.of(), body);
	}

	static boolean refused(String json, String error)
	{
		final Object o = AiData.parseJson(json);
		return Boolean.FALSE.equals(AiData.get(o, "ok")) && error.equals(AiData.get(o, "error"));
	}

	static void paths()
	{
		for (String p : List.of("", "nothing", "today/", "chronicle/", "chronicle/translate/x"))
		{
			check(get(p) == null, "not ours: \"" + p + "\"");
		}
		check(refused(get("chronicle/translate"), "POST only"), "GET does not translate");
		check(refused(translate(null), "unknown"), "a POST without a body");
		check(refused(translate(Map.of("time", 5.0)), "unknown"), "a chapter that is not there");
	}

	static Map<String, Object> castle(String name, long start, boolean on)
	{
		return Map.of("name", name, "start", start, "on", on);
	}

	static void sieges()
	{
		final Map<String, Object> past = castle("past", 100, false);
		final Map<String, Object> soon = castle("soon", 2000, false);
		final Map<String, Object> late = castle("late", 3000, false);
		final Map<String, Object> on = castle("on", 900, true);
		check(AiAdenApi.sorted(List.of(late, past, soon, on)).equals(List.of(on, past, soon, late)), "in progress first, then by the start");
		check(AiAdenApi.nearest(List.of(late, past, on, soon), 1000) == on, "nearest: the one in progress");
		check(AiAdenApi.nearest(List.of(late, past, soon), 1000) == soon, "nearest: the soonest to come, not the past one");
		check(AiAdenApi.nearest(List.of(past), 1000) == null, "nearest: none");
	}

	static void exp()
	{
		check(AiAdenApi.exp(1374, 1000, 2000) == 37.4, "37.4% of the level");
		check(AiAdenApi.exp(1999_999, 1000_000, 2000_000) == 99.9, "never 100% before the next level");
		check((AiAdenApi.exp(900, 1000, 2000) == 0) && (AiAdenApi.exp(5, 5, 5) == 0), "below the level and the last level");
	}

	static void translation()
	{
		final String source = "В тени колодца Гирана Vega услышала старую песню.\nЭхо ушло под гору.";
		final String text = "У тіні колодязя Гірана Vega почула стару пісню.\nЛуна пішла під гору.";
		check(Map.of("title", "Пісня", "text", text).equals(AiAdenApi.translation(source, Map.of("title", " Пісня ", "text", text + "\n"))), "a translation, its paragraphs kept");
		check(AiAdenApi.translation("Vega: пала", Map.of("title", "Хроніка", "text", "Vega: полягла")) != null, "a line that begins with a name");
		check(AiAdenApi.translation(source, null) == null, "no answer");
		check(AiAdenApi.translation(source, Map.of("title", "Пісня")) == null, "no text");
		check(AiAdenApi.translation(source, Map.of("title", " ", "text", text)) == null, "a blank title");
		check(AiAdenApi.translation(source, Map.of("title", "Пісня", "text", "У тіні колодязя.")) == null, "much shorter than the chapter");
		check(AiAdenApi.translation(source, Map.of("title", "Пісня", "text", text + "\", \"text\": \"" + text)) == null, "JSON inside the text");
		check(AiAdenApi.translation(source, Map.of("title", "Песня", "text", source)) == null, "the Russian text sent back");
	}

	static void chronicle() throws Exception
	{
		final AiChronicle.Chapter first = AiChronicle.addChapter("Первая", "Начало \"саги\".", List.of("Vega"), List.of(), Map.of());
		Thread.sleep(5); // The time is the key of a chapter.
		final AiChronicle.Chapter second = AiChronicle.addChapter("Вторая", "Продолжение.", List.of(), List.of(), Map.of());
		AiChronicle.note("Vega", "получила вторую профессию", 2);
		final Map<String, Object> uk = Map.of("title", "Перша", "text", "Початок \"саги\".\nДалі.");
		AiAdenApi.keep(first.time(), uk);
		check(AiAdenApi.read(AiAdenApi.UK).equals(Map.of(first.time(), uk)), "the file of the translations gives back what was saved");
		check("{\"ok\":true}".equals(translate(Map.of("time", (double) first.time()))), "a translated chapter - ok, the model is not asked");

		final String json = get("chronicle");
		check(json.contains("\"time\":" + first.time() + ",") && !json.matches("(?s).*\\d[.]\\d+E\\d+.*"), "whole numbers in the JSON");
		final Object page = AiData.parseJson(json);
		final List<?> chapters = AiData.getList(page, "chapters");
		check((chapters.size() == 2) && (AiData.getInt(chapters.get(0), "n") == 2) && (AiData.get(chapters.get(0), "uk") == null) && uk.equals(AiData.get(chapters.get(1), "uk")), "the newest first, each with its translation");
		check((AiData.getList(page, "events").size() == 1) && AiData.getList(page, "translating").isEmpty(), "one event waits, nothing is being translated");

		AiAdenApi._job = new AiAdenApi.Job(second.time(), System.currentTimeMillis());
		check(get("chronicle").contains("\"translating\":[" + second.time() + "]"), "the chapter being translated");
		check(refused(translate(Map.of("time", (double) second.time())), "busy"), "one at a time");
		check(AiAdenApi.running(System.currentTimeMillis() + AiAdenApi.JOB_MS + 1000) == null, "a job without an answer is forgotten");

		AiAdenApi.keep(12345, uk);
		check(AiAdenApi.read(AiAdenApi.UK).keySet().equals(java.util.Set.of(first.time())), "a chapter that is gone is not kept");
		for (String broken : List.of("", "{\"17", "[1]", "{\"x\":{}}"))
		{
			Files.writeString(AiAdenApi.UK, broken);
			check(AiAdenApi.read(AiAdenApi.UK).isEmpty(), "a broken file is empty: " + broken);
		}
		Files.delete(AiAdenApi.UK);
		check(AiAdenApi.read(AiAdenApi.UK).isEmpty(), "no file");
	}
}
