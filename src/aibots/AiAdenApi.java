/*
 * The world and the hero for the Alt+B window: "Today", the chronicle, a clan, the sieges (/api/aden/...); the diary and the market are
 * AiAdenDiary and AiAdenMarket. The answers are typed in tools\aden-panel\src\aden.ts. Reads the world, writes only the translated chapters.
 */
package org.l2jmobius.gameserver.aibots;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.entity.clan.Clan;
import org.l2jmobius.gameserver.entity.residences.AuctionableHall;
import org.l2jmobius.gameserver.mechanics.siege.Castle;
import org.l2jmobius.gameserver.mechanics.siege.Siege;
import org.l2jmobius.gameserver.mechanics.siege.SiegeClan;

final class AiAdenApi
{
	static final String PREFIX = "/api/aden/";
	/** The chapters in Ukrainian by the time of the chapter. */
	static final Path UK = Path.of("data", "aibots", "chronicle_uk.json");
	/** A translation the model never answered stops blocking the next one after this long. */
	static final long JOB_MS = 5 * 60_000L;

	private static final Logger LOGGER = Logger.getLogger(AiAdenApi.class.getName());
	private static final int BOSSES = 3;
	private static final int EVENTS = 8;
	private static final String OK = "{\"ok\":true}";
	private static final String TRANSLATOR = "Ти — літературний перекладач. Перекладай главу фентезійної хроніки з російської на живу літературну українську мову. Імена й назви, написані латиницею, залишай латиницею без змін. Зберігай поділ на абзаци, нічого не додавай і не скорочуй. Відповідай JSON: title — назва глави, text — її текст.";
	private static final String TRANSLATION = "{\"type\":\"object\",\"properties\":{\"title\":{\"type\":\"string\",\"maxLength\":160},\"text\":{\"type\":\"string\"}},\"required\":[\"title\",\"text\"]}";
	/** Pieces of the answer's own JSON inside its text. */
	private static final Pattern JSON = Pattern.compile("[{}]|\"(title|text)\"");
	private static final Pattern RUSSIAN = Pattern.compile("[ыэъё]", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	private static final Pattern UKRAINIAN = Pattern.compile("[іїєґ]", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

	/** The translation being made. */
	record Job(long chapter, long since)
	{
	}

	/** Both guarded by the class monitor. */
	static Job _job;
	private static Map<Long, Map<String, Object>> _uk;

	private AiAdenApi()
	{
	}

	/** @return the JSON answer, {@code null} - not a path of this family */
	static String handle(String path, boolean post, Map<String, String> q, Object body)
	{
		return switch (path.substring(PREFIX.length()))
		{
			case "today" -> today(AiMapParty.self(q.get("player")));
			case "chronicle" -> chronicle();
			case "chronicle/translate" -> post ? translate(body) : refuse(AiMapApi.ERR_POST_ONLY);
			case "clan" -> clan(AiClanCore.byName(q.get("name")));
			case "sieges" -> AiBehavior.toJson(Map.of("castles", castles()));
			case "diary" -> AiAdenDiary.json(AiMapParty.self(q.get("player")));
			case "market" -> AiAdenMarket.json(AiMapParty.self(q.get("player")));
			default -> null;
		};
	}

	private static String refuse(String error)
	{
		return AiBehavior.toJson(Map.of("ok", false, "error", error));
	}

	// ---------------------------------------------------------------- today

	private static String today(Player hero)
	{
		final Map<String, Object> m = new LinkedHashMap<>();
		if (hero == null)
		{
			m.put("error", "offline");
		}
		m.put("hero", hero == null ? null : hero(hero));
		m.put("crew", AiCrew.crew(hero).stream().map(b -> mate(hero, b)).toList());
		m.put("goal", hero == null ? null : goal(hero));
		m.put("day", hero == null ? null : AiAdenDiary.today(hero));
		final Map<String, Object> siege = nearest(castles(), System.currentTimeMillis());
		m.put("siege", siege == null ? null : Map.of("castle", siege.get("name"), "start", siege.get("start"), "on", siege.get("on")));
		m.put("places", hero == null ? List.of() : AiCrewTrip.choose(AiData.getZones(), hero.getLevel(), hero.getX(), hero.getY()).stream().map(z -> place(hero, z)).toList());
		m.put("bosses", hero == null ? List.of() : AiCrewTrip.raids(hero).limit(BOSSES).map(b -> boss(hero, b)).toList());
		final List<Object> events = events();
		m.put("events", events.subList(0, Math.min(EVENTS, events.size())));
		final List<AiChronicle.Chapter> last = AiChronicle.lastChapters(1);
		m.put("chapter", last.isEmpty() ? null : Map.of("n", last.get(0).number(), "title", title(last.get(0)), "time", last.get(0).time()));
		return AiBehavior.toJson(m);
	}

	private static Map<String, Object> hero(Player p)
	{
		final ExperienceData table = ExperienceData.getInstance();
		final int level = p.getLevel();
		final Map<String, Object> m = new LinkedHashMap<>();
		m.put("id", p.getObjectId());
		m.put("name", p.getName());
		m.put("level", level);
		m.put("exp", exp(p.getExp(), table.getExpForLevel(level), table.getExpForLevel(level + 1)));
		m.put("cls", p.getPlayerClass().name());
		m.put("hp", p.getCurrentHpPercent());
		m.put("mp", p.getCurrentMpPercent());
		m.put("adena", AiBazaar.adenaOf(p));
		m.put("clan", clanName(p.getClanId()));
		m.put("place", AiRoutes.areaName(p.getX(), p.getY()).replace("недалеко от", "біля"));
		return m;
	}

	/** Percent of the level with one decimal, rounded down: 100 is the next level. */
	static double exp(long exp, long from, long to)
	{
		return to <= from ? 0 : Math.floor((Math.max(0, Math.min(to - from, exp - from)) * 1000.0) / (to - from)) / 10;
	}

	private static Map<String, Object> mate(Player hero, AiBot bot)
	{
		final Map<String, Object> m = new LinkedHashMap<>(AiCrewDesk.one(hero, bot));
		m.keySet().retainAll(Set.of("name", "title", "job", "level", "hp", "mp", "state", "low"));
		m.put("hp", bot.getPlayer().getCurrentHpPercent());
		m.put("mp", bot.getPlayer().getCurrentMpPercent());
		return m;
	}

	private static Map<String, Object> goal(Player hero)
	{
		final AiCrewLife.Book b = AiCrewLife.book(hero.getName());
		return b.goal.isEmpty() ? null : Map.of("title", b.goalTitle, "percent", AiCrewLife.percent(b.goalFrom, b.goalTo, AiCrewLife.now(hero, b)));
	}

	private static Map<String, Object> place(Player hero, AiData.Zone z)
	{
		final int[] s = Arrays.stream(z.spots()).min(Comparator.comparingDouble(o -> Math.hypot(o[0] - hero.getX(), o[1] - hero.getY()))).orElseThrow();
		return spot(hero, z.name(), z.lvlMin(), z.lvlMax(), s[0], s[1], s[2]);
	}

	private static Map<String, Object> boss(Player hero, RaidBoss b)
	{
		return spot(hero, b.getName(), b.getLevel(), b.getLevel(), b.getX(), b.getY(), b.getZ());
	}

	private static Map<String, Object> spot(Player hero, String name, int min, int max, int x, int y, int z)
	{
		return Map.of("name", name, "min", min, "max", max, "x", x, "y", y, "z", z, "distance", (int) Math.hypot(x - hero.getX(), y - hero.getY()));
	}

	// ---------------------------------------------------------------- the chronicle

	private static List<Object> events()
	{
		return AiChronicle.pending().stream().sorted(Comparator.comparingLong(AiChronicle.Event::time).reversed()).<Object> map(e -> Map.of("time", e.time(), "who", e.who(), "text", e.text(), "weight", e.weight())).toList();
	}

	private static String chronicle()
	{
		final Map<Long, Map<String, Object>> uk;
		final Job job;
		synchronized (AiAdenApi.class)
		{
			uk = new HashMap<>(translated());
			job = running(System.currentTimeMillis());
		}
		final List<Object> chapters = new ArrayList<>();
		for (AiChronicle.Chapter c : AiChronicle.lastChapters(AiChronicle.MAX_CHAPTERS).reversed())
		{
			final Map<String, Object> m = new LinkedHashMap<>();
			m.put("n", c.number());
			m.put("time", c.time());
			m.put("title", c.title());
			m.put("text", c.text());
			m.put("heroes", c.heroes());
			m.put("uk", uk.get(c.time()));
			chapters.add(m);
		}
		final Map<String, Object> m = new LinkedHashMap<>();
		m.put("saga", AiChronicle.sagaTitle());
		m.put("prologue", AiChronicle.sagaPrologue());
		m.put("chronicler", AiChronicle.chronicler());
		m.put("chapters", chapters);
		m.put("threads", AiChronicle.threads());
		m.put("events", events());
		m.put("translating", job == null ? List.of() : List.of(job.chapter()));
		return AiBehavior.toJson(m);
	}

	/** In Ukrainian when it is translated. */
	private static synchronized String title(AiChronicle.Chapter c)
	{
		return String.valueOf(translated().getOrDefault(c.time(), Map.of()).getOrDefault("title", c.title()));
	}

	private static String translate(Object body)
	{
		final long time = (long) AiData.getDouble(body, "time");
		final AiChronicle.Chapter chapter = AiChronicle.lastChapters(AiChronicle.MAX_CHAPTERS).stream().filter(c -> c.time() == time).findFirst().orElse(null);
		if (chapter == null)
		{
			return refuse("unknown");
		}
		final Job job = new Job(time, System.currentTimeMillis());
		synchronized (AiAdenApi.class)
		{
			if (translated().containsKey(time))
			{
				return OK;
			}
			if (running(job.since()) != null)
			{
				return refuse("busy");
			}
			_job = job;
		}
		// The answer is about as long as the chapter; a Cyrillic letter is one token at the worst.
		final boolean taken = AiBotManager.getInstance().llm().requestJson("-", "CHRONICLE translation", TRANSLATOR, "Назва: " + chapter.title() + "\nТекст:\n" + chapter.text(), TRANSLATION, 0.3, 300 + chapter.text().length(), json ->
		{
			try
			{
				final Map<String, Object> uk = translation(chapter.text(), json);
				if (uk == null)
				{
					LOGGER.info("AiAdenApi: chapter " + chapter.number() + " is not translated: " + (json == null ? "no answer of the model" : AiChronicle.cut(AiLlm.toJsonText(json), 200)));
					return;
				}
				keep(time, uk);
			}
			finally
			{
				finish(job);
			}
		});
		if (!taken)
		{
			finish(job);
			return refuse("busy");
		}
		return OK;
	}

	/** The translation being made at this time; one without an answer for {@link #JOB_MS} is forgotten. */
	static synchronized Job running(long now)
	{
		if ((_job != null) && ((now - _job.since()) > JOB_MS))
		{
			_job = null;
		}
		return _job;
	}

	/** A late answer of a forgotten job leaves the next one alone. */
	private static synchronized void finish(Job job)
	{
		if (_job == job)
		{
			_job = null;
		}
	}

	/** The model's answer as {title, text}, {@code null} - not a translation of this text. */
	static Map<String, Object> translation(String source, Object json)
	{
		final String title = AiData.getString(json, "title", "").trim();
		final String text = AiData.getString(json, "text", "").trim();
		if (title.isEmpty() || text.isEmpty() || ((text.length() * 2) < source.length()) || JSON.matcher(title + text).find() || (RUSSIAN.matcher(text).find() && !UKRAINIAN.matcher(text).find()))
		{
			return null;
		}
		return Map.of("title", title, "text", text);
	}

	private static synchronized Map<Long, Map<String, Object>> translated()
	{
		if (_uk == null)
		{
			_uk = read(UK);
		}
		return _uk;
	}

	/** Saves the translation; those of the chapters that are gone are dropped. */
	static synchronized void keep(long time, Map<String, Object> uk)
	{
		final Map<Long, Map<String, Object>> all = translated();
		all.put(time, uk);
		all.keySet().retainAll(AiChronicle.lastChapters(AiChronicle.MAX_CHAPTERS).stream().map(AiChronicle.Chapter::time).collect(Collectors.toSet()));
		AiChronicle.writeAtomic(UK, AiBehavior.toJson(all));
	}

	/** A broken file is an empty one: the chapters can be translated again. */
	static Map<Long, Map<String, Object>> read(Path file)
	{
		final Map<Long, Map<String, Object>> out = new HashMap<>();
		try
		{
			if (Files.exists(file) && (AiData.parseJson(Files.readString(file, StandardCharsets.UTF_8)) instanceof Map<?, ?> all))
			{
				all.forEach((time, uk) -> out.put(Long.valueOf(String.valueOf(time)), Map.of("title", AiData.getString(uk, "title", ""), "text", AiData.getString(uk, "text", ""))));
			}
			return out;
		}
		catch (Exception e)
		{
			LOGGER.warning("AiAdenApi: cannot read " + file.toAbsolutePath() + " (" + e + ") - the chapters are to be translated again.");
			return new HashMap<>();
		}
	}

	// ---------------------------------------------------------------- a clan

	private static String clan(Clan c)
	{
		if ((c == null) || AiCraftLab.isLabClan(c.getId()))
		{
			return "{\"error\":\"unknown\"}";
		}
		final AiClan.State s = AiClan.state(c.getId());
		final boolean story = (s != null) && !s.motto.isEmpty(); // A clan the bots only joined has a state too, but no motto: its nature and its founding are made up.
		final AuctionableHall hall = AiClanHall.hallOf(c);
		final Map<String, Object> m = new LinkedHashMap<>();
		m.put("name", c.getName());
		m.put("level", c.getLevel());
		m.put("leader", c.getLeaderName());
		m.put("members", c.getMembersCount());
		m.put("max", AiClanCore.maxMembers(c) + c.getAllSubPledges().stream().mapToInt(u -> c.getMaxNrOfMembers(u.getId())).sum()); // With the academy, the guards and the knights, as the members.
		m.put("rep", c.getReputationScore());
		m.put("treasury", AiClanCore.treasury(c));
		m.put("castle", AiSiege.castles().stream().filter(o -> o.getResidenceId() == c.getCastleId()).map(Castle::getName).findFirst().orElse(""));
		m.put("hall", hall == null ? "" : hall.getName());
		m.put("ally", (c.getAllyId() > 0) && (c.getAllyName() != null) ? c.getAllyName() : "");
		m.put("wars", Stream.concat(AiClanCore.wars(c).stream(), AiClanCore.attackers(c).stream()).distinct().map(AiAdenApi::clanName).filter(n -> !n.isEmpty()).toList());
		m.put("style", story ? s.style.name() : "");
		m.put("motto", story ? s.motto : "");
		m.put("founder", story ? s.founder : "");
		m.put("founded", story ? s.founded : 0);
		final Set<String> online = AiClanCore.online(c).stream().map(Player::getName).collect(Collectors.toSet());
		final List<String> names = AiClanCore.members(c);
		if (s == null)
		{
			m.put("officers", List.of());
			m.put("goal", null);
			m.put("log", List.of());
			m.put("people", names.stream().map(n -> person(n, 0, 0, 0, online)).toList());
			return AiBehavior.toJson(m);
		}
		synchronized (s)
		{
			m.put("officers", new ArrayList<>(s.officers));
			m.put("goal", s.goal.isEmpty() ? null : Map.of("kind", s.goal, "why", s.goalWhy, "cost", s.goalCost, "since", s.goalSince));
			m.put("log", new ArrayList<>(s.log).reversed());
			// Some writers of the shares and the joining times do not lock: these two are asked by name, never walked through.
			m.put("people", names.stream().map(n -> person(n, s.merit.getOrDefault(n, 0), s.given.getOrDefault(n, 0L), s.joined.getOrDefault(n, 0L), online)).toList());
		}
		return AiBehavior.toJson(m);
	}

	private static Map<String, Object> person(String name, int merit, long given, long joined, Set<String> online)
	{
		return Map.of("name", name, "merit", merit, "given", given, "joined", joined, "online", online.contains(name));
	}

	private static String clanName(int id)
	{
		final Clan c = AiClanCore.clan(id);
		return c == null ? "" : c.getName();
	}

	// ---------------------------------------------------------------- the sieges

	private static List<Map<String, Object>> castles()
	{
		final List<Map<String, Object>> out = new ArrayList<>();
		for (Castle c : AiSiege.castles())
		{
			final Siege siege = c.getSiege();
			final Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", c.getResidenceId());
			m.put("name", c.getName());
			m.put("owner", clanName(c.getOwnerId()));
			m.put("start", siege.getSiegeDate().getTimeInMillis());
			m.put("on", siege.isInProgress());
			m.put("open", !siege.isInProgress() && !siege.isRegistrationOver());
			m.put("attackers", side(siege.getAttackerClans()));
			m.put("defenders", side(siege.getDefenderClans()));
			out.add(m);
		}
		return sorted(out);
	}

	private static List<String> side(Collection<SiegeClan> clans)
	{
		return clans.stream().map(c -> clanName(c.getClanId())).filter(n -> !n.isEmpty()).sorted().toList();
	}

	/** Those in progress first, then by the start. */
	static List<Map<String, Object>> sorted(List<Map<String, Object>> castles)
	{
		return castles.stream().sorted(Comparator.comparing((Map<String, Object> c) -> !(Boolean) c.get("on")).thenComparing(c -> (Long) c.get("start"))).toList();
	}

	/** The siege in progress or the soonest to come; a start in the past is only a date nobody has moved yet. */
	static Map<String, Object> nearest(List<Map<String, Object>> castles, long now)
	{
		return sorted(castles).stream().filter(c -> (Boolean) c.get("on") || ((Long) c.get("start") > now)).findFirst().orElse(null);
	}
}
