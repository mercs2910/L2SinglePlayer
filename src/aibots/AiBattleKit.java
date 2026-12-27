package org.l2jmobius.gameserver.aibots;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.aibots.AiBattleSet.Role;
import org.l2jmobius.gameserver.aibots.AiBuffs.Slot;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.targets.TargetType;
import org.l2jmobius.gameserver.mechanics.stats.Formulas;

/**
 * What a character keeps in use: his own buffs and attack skills, and the buffs he asks for. The tables of {@link AiBattleSet.Role} decide it by
 * themselves; once a level a language model looks through the skills of a companion, puts the list in order and drops what is outdated. Its answer
 * is only a choice among what the code offers. No names and no chat are sent.
 */
final class AiBattleKit
{
	private static final Logger LOG = Logger.getLogger(AiBattleKit.class.getName());
	private static final Path FILE = AiData.KB_DIR.resolveSibling("kits.json");
	/** Before the first profession there is nothing to choose from. */
	private static final int FROM_LEVEL = 20;
	private static final long GAP_MS = 60_000, DAY_MS = 86_400_000;
	// shortcut: counted since the start of the server, keep in a file if restarts ever become frequent.
	private static final int DAILY = 40;
	/** The first buffs of the table always lead, the model adds that many more. */
	private static final int SURE = 5, MORE = 2;
	/** An own buff that takes a smaller share of the regeneration is not a question. */
	private static final double CHEAP = .2;

	/** {@code off} - own buffs and attack skills he does not use, {@code sign} - the profession and the level it was written for. */
	record Kit(String sign, List<Slot> must, Set<Integer> off, String why) {}

	private static final Map<String, Kit> KITS = new ConcurrentHashMap<>();
	private static long day, askedAt;
	static int asked;

	static
	{
		load();
	}

	private AiBattleKit() {}

	private static String sign(Player p)
	{
		return p.getPlayerClass().getId() + ":" + p.getLevel();
	}

	/** An older one of the same profession serves until the next is written. */
	static Kit of(Player p)
	{
		Kit kit = AiBotManager.getInstance().isBot(p) ? KITS.get(p.getName()) : null;
		return kit != null && kit.sign.startsWith(p.getPlayerClass().getId() + ":") ? kit : null;
	}

	// The own buffs.

	/**
	 * They paralyse, hide with half the strength, cut the heals of the healer or only answer to the skills of players. Lionheart eats the mana
	 * of a fighter every minute against stuns that are rare, the fire of Infernal Form adds a percent.
	 */
	private static final Set<Integer> NEVER = Set.of(1430, 441, 411, 406, 445, 350, 351, 439, 287, 423);
	/** Only one of a group works at a time, the best against monsters first: totems, Focus of the daggers, Detect Weakness (all monsters answer to any of them, the cheapest will do). */
	private static final List<List<Integer>> ONE_OF = List.of(List.of(425, 282, 76, 83, 292, 109, 298), List.of(357, 356, 355), List.of(75, 87, 104, 80, 88, 359, 360));
	private static final int RAPID_SHOT = 99, ONE_TARGET = 317, MORE_TARGETS = 421;

	/** A lasting buff worth his mana against monsters. */
	static boolean keeps(Player p, Skill s)
	{
		return sensible(s.getId(), id -> p.getKnownSkill(id) != null, Role.of(p) == Role.ARCHER, crowd(p)) && !off(p, s.getId());
	}

	static boolean sensible(int id, java.util.function.IntPredicate knows, boolean archer, boolean crowd)
	{
		if (NEVER.contains(id) || id == RAPID_SHOT && !archer) return false;
		// The spear either hits one monster harder or more of them.
		if (id == ONE_TARGET && crowd || id == MORE_TARGETS && !crowd && knows.test(ONE_TARGET)) return false;
		for (List<Integer> group : ONE_OF)
			if (group.contains(id)) return group.stream().filter(knows::test).findFirst().orElse(id) == id;
		return true;
	}

	private static boolean crowd(Player p)
	{
		AiBot bot = AiBotManager.getInstance().getBot(p.getName());
		Player captain = bot == null ? null : AiCrew.captain(bot);
		return captain != null && AiCrewTactics.of(captain.getName()).opening() == AiCrewTactics.Opening.CROWD;
	}

	static boolean off(Player p, int id)
	{
		Kit kit = of(p);
		return kit != null && kit.off.contains(id);
	}

	// The question, once a level.

	/** Everything the model may choose from; {@code needed} - own buffs and the strongest attack skill that stay whatever it says. */
	record Offer(Role role, List<Slot> buffs, Map<Integer, String> own, Set<Integer> needed, Map<Integer, String> attack)
	{
		List<Slot> table()
		{
			return role.must.stream().filter(buffs::contains).toList();
		}
	}

	private static Offer offer(Player p)
	{
		Role role = Role.of(p);
		Map<Integer, String> own = new TreeMap<>(), attack = new TreeMap<>();
		Set<Integer> needed = new HashSet<>();
		double minute = Formulas.calcMpRegen(p) * 60_000 / Formulas.getRegeneratePeriod(p);
		Set<AbnormalType> kinds = new HashSet<>();
		for (Skill s : p.getAllSkills())
		{
			if (!s.isActive() || s.isToggle()) continue;
			if (s.getTargetType() == TargetType.SELF && !s.isDamage() && !s.isDebuff() && AiReflex.lastingSelfBuff(s)
				&& sensible(s.getId(), id -> p.getKnownSkill(id) != null, role == Role.ARCHER, crowd(p)))
			{
				own.put(s.getId(), s.getName() + " " + s.getLevel() + " (" + s.getMpConsume() + " MP, " + s.getAbnormalTime() + " s)");
				if (s.getAbnormalTime() >= 600) kinds.add(s.getAbnormalType());
				if (s.getAbnormalTime() >= 600 || s.getMpConsume() * 60. / s.getAbnormalTime() <= CHEAP * minute) needed.add(s.getId());
			}
		}
		for (int id : AiTactics.autoSkills(p))
		{
			Skill s = p.getKnownSkill(id);
			if (s != null && s.getPower() > 0) attack.put(id, s.getName() + " " + s.getLevel() + " (power " + (int)s.getPower() + ", " + s.getMpConsume() + " MP, reuse " + s.getReuseDelay() / 1000 + " s)");
		}
		attack.keySet().stream().max(Comparator.comparingDouble(id -> p.getKnownSkill(id).getPower())).ifPresent(needed::add);
		List<Slot> buffs = new ArrayList<>(role.must);
		buffs.addAll(role.nice);
		// What he casts himself nobody else gives him, and he never drops it.
		buffs.removeIf(slot -> kinds.contains(AiBuffs.abnormalOf(slot.ids[0])));
		return new Offer(role, buffs, own, needed, attack);
	}

	/** One companion at a time, only in the party of a live player. */
	static void consider(List<Player> party, long now)
	{
		if (now - askedAt < GAP_MS || party.stream().allMatch(p -> AiBotManager.getInstance().isBot(p))) return;
		for (Player p : party)
		{
			if (!AiBotManager.getInstance().isBot(p) || p.getLevel() < FROM_LEVEL) continue;
			Kit kit = KITS.get(p.getName());
			if (kit != null && kit.sign.equals(sign(p))) continue;
			if (allowed(now)) ask(p);
			return;
		}
	}

	static synchronized boolean allowed(long now)
	{
		askedAt = now;
		if (now / DAY_MS != day)
		{
			day = now / DAY_MS;
			asked = 0;
		}
		return asked < DAILY;
	}

	static String schema(Offer o)
	{
		return "{\"type\":\"object\",\"properties\":{\"must\":" + array(o.buffs) + ",\"own\":" + numbers(o.own.keySet())
			+ ",\"attack\":" + numbers(o.attack.keySet()) + ",\"tactic\":{\"type\":\"string\",\"maxLength\":240}},\"required\":[\"must\",\"own\",\"attack\",\"tactic\"]}";
	}

	private static String array(Collection<? extends Enum<?>> values)
	{
		return "{\"type\":\"array\",\"maxItems\":" + values.size() + ",\"items\":{\"type\":\"string\",\"enum\":["
			+ values.stream().map(v -> "\"" + v.name() + "\"").collect(Collectors.joining(",")) + "]}}";
	}

	private static String numbers(Collection<Integer> ids)
	{
		return "{\"type\":\"array\",\"maxItems\":" + ids.size() + ",\"items\":{\"type\":\"integer\"}}";
	}

	static String request(String job, int level, Offer o)
	{
		return "Lineage 2 Interlude. Choose what a " + job + " of level " + level + " (party role: " + o.role + ") uses in a party that hunts ordinary monsters without breaks.\n"
			+ "BUFFS others can cast on him, now in this order: " + o.buffs.stream().map(s -> s + " = " + s.buff().name()).collect(Collectors.joining(", ")) + ".\n"
			+ "HIS OWN lasting buffs: " + o.own + ". Always kept: " + o.needed + ".\n"
			+ "HIS ATTACK SKILLS in use: " + o.attack + ".\n"
			+ "Share of his damage lost without a buff at levels 45 / 60 / 78: fighters - Haste 19 / 24 / 24%, Death Whisper with Focus (one skill here) 9 / 15 / 21 "
			+ "(archers and daggers 13 / 22 / 27), Victory or a Prophecy from level 70 16, Berserker 11 / 13 / 13, Might 9 / 10 / 11, Guidance up to 9, Greater Might 0 / 3 / 7; "
			+ "mages - Acumen 22 / 23 / 23, Empower 17 / 21 / 23, Berserker 11 / 13 / 13, no gain from physical buffs.\n"
			+ "Facts of this server: critical rate is capped at 50%, chance to hit at 98% (+1 accuracy is +2%), attributes give at most 3%, no mana potions, a buff costs the "
			+ "buffer 27-55 MP for 20 minutes, the tank holds the monsters, archers, tanks and bards only use plain attacks.\n"
			+ "Answer: must - the buffs he really needs, the most useful first (the first " + SURE + " keep their places, the first " + o.table().size() + " are cast anyway, at most " + MORE + " more); "
			+ "own - ids of his own buffs worth the mana; attack - ids of the attack skills worth keeping, leave out the outdated ones; "
			+ "tactic - one or two short sentences in Ukrainian on what matters most at this level.";
	}

	/** The answer within the limits: the formulas of the server decide what is needed, the model puts it in order, adds a little and drops what is outdated or too dear. */
	static Kit clean(String sign, Object json, Offer o)
	{
		if (json == null) return null;
		List<Slot> picks = pick(json, "must", o.buffs);
		if (picks.isEmpty()) return null;
		List<Slot> table = o.table();
		List<Slot> more = picks.stream().filter(s -> !table.contains(s)).limit(MORE).toList();
		Set<Slot> must = new LinkedHashSet<>(table.subList(0, Math.min(SURE, table.size())));
		picks.stream().filter(s -> table.contains(s) || more.contains(s)).forEach(must::add);
		must.addAll(table);
		Set<Integer> off = new HashSet<>(o.own.keySet());
		off.addAll(o.attack.keySet());
		off.removeAll(o.needed);
		off.removeAll(ids(json, "own"));
		off.removeAll(ids(json, "attack"));
		return new Kit(sign, List.copyOf(must), Set.copyOf(off), AiData.getString(json, "tactic", ""));
	}

	private static <T extends Enum<T>> List<T> pick(Object json, String key, Collection<T> from)
	{
		return AiData.getList(json, key).stream().flatMap(o -> from.stream().filter(v -> v.name().equals(String.valueOf(o)))).distinct().toList();
	}

	private static Set<Integer> ids(Object json, String key)
	{
		return AiData.getList(json, key).stream().filter(Number.class::isInstance).map(n -> ((Number)n).intValue()).collect(Collectors.toSet());
	}

	private static void ask(Player p)
	{
		var llm = AiBotManager.getInstance().llm();
		if (llm == null) return;
		String sign = sign(p), name = p.getName();
		Offer offer = offer(p);
		if (offer.buffs.isEmpty()) return;
		boolean sent = llm.requestJson(name, "KIT", "You are an expert in the classes of Lineage 2 Interlude. Be brief and exact.",
			request(p.getPlayerClass().name(), p.getLevel(), offer), schema(offer), 0.2, 500, json ->
		{
			Kit kit = clean(sign, json, offer);
			if (kit == null) return;
			KITS.put(name, kit);
			save();
			LOG.info("Battle kit of " + name + " (" + sign + "): " + kit.must + ", off " + kit.off + " | " + kit.why);
			if (!p.isOnline()) return;
			AiReflex.refreshAutoSkills(p);
			AiReflex.refreshAutoBuffs(p);
		});
		if (sent) asked++;
	}

	// The file.

	static String json(Map<String, Kit> kits)
	{
		return "{" + new TreeMap<>(kits).entrySet().stream().map(e -> "\n" + AiLlm.jsonString(e.getKey()) + ": {\"sign\": " + AiLlm.jsonString(e.getValue().sign)
			+ ", \"must\": " + list(e.getValue().must, v -> "\"" + v + "\"")
			+ ", \"off\": " + list(e.getValue().off, String::valueOf) + ", \"why\": " + AiLlm.jsonString(e.getValue().why) + "}").collect(Collectors.joining(",")) + "\n}";
	}

	private static <T> String list(Collection<T> values, Function<T, String> text)
	{
		return values.stream().map(text).collect(Collectors.joining(", ", "[", "]"));
	}

	static Map<String, Kit> parse(Object root)
	{
		Map<String, Kit> out = new TreeMap<>();
		if (root instanceof Map<?, ?> all)
			all.forEach((name, o) -> out.put(String.valueOf(name), new Kit(AiData.getString(o, "sign", ""), pick(o, "must", List.of(Slot.values())), ids(o, "off"), AiData.getString(o, "why", ""))));
		return out;
	}

	private static void load()
	{
		if (!Files.exists(FILE)) return;
		try
		{
			KITS.putAll(parse(AiData.parseJson(Files.readString(FILE))));
		}
		catch (Exception e)
		{
			LOG.warning("AiBattleKit: cannot read " + FILE + " (" + e + "), the lists are written again");
		}
	}

	private static synchronized void save()
	{
		try
		{
			Path tmp = FILE.resolveSibling("kits.json.tmp");
			Files.writeString(tmp, json(KITS));
			Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
		}
		catch (Exception e)
		{
			LOG.warning("AiBattleKit: cannot write " + FILE + " (" + e + ")");
		}
	}
}
