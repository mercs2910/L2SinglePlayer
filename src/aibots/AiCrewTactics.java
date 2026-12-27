/*
 * Local (captain's brigade, 24.12): how a pack fights. Every composition - a ready one or of the constructor - gets a tactic: who leads, how the
 * fight begins, the pace, how strong monsters, what each one does. At once by the plain rules of the roles, and then the one the model (Sonnet)
 * writes for these very people from the knowledge of the game; the model turns only the levers the engine has, everything else is refused.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;

final class AiCrewTactics
{
	/** How the fight begins. */
	enum Opening
	{
		TOGETHER("усі разом", "Разом"),
		FRONT("спершу передній, стрільці й маги чекають", "Передній"),
		PETS("спершу звірі, люди за ними", "Звірі"),
		CROWD("передній збирає натовп, потім б'ють усі", "Натовп");

		final String title;
		final String button;

		Opening(String title, String button)
		{
			this.title = title;
			this.button = button;
		}
	}

	/** What one is in a pack. */
	enum Part
	{
		TANK("танк", "Танки"),
		MELEE("рубака", "Мілі"),
		DAGGER("кинджал", "Кинджали"),
		BOW("лучник", "Лучники"),
		MAGE("маг", "Маги"),
		SUMMON("призивач", "Призивачі"),
		HEAL("лікар", "Лікарі"),
		MANA("лікар і мана", "Лікарі з маною"),
		BUFF("бафер", "Бафери"),
		WARCRY("орк-бафер", "Орки-бафери"),
		SONG("пісні", "Пісні"),
		DANCE("танці", "Танці"),
		SPOIL("спойлер", "Спойл"),
		SMITH("коваль", "Ковалі");

		final String title;
		final String group;

		Part(String title, String group)
		{
			this.title = title;
			this.group = group;
		}

		boolean hits()
		{
			return (this == MELEE) || (this == DAGGER) || (this == BOW) || (this == MAGE) || (this == SUMMON);
		}

		boolean heals()
		{
			return (this == HEAL) || (this == MANA);
		}

		boolean far()
		{
			return (this == BOW) || (this == MAGE) || (this == SUMMON) || heals() || (this == BUFF);
		}
	}

	/** One of the pack; {@code pet} - a wolf or a servitor of his own fights at his side. */
	record Fact(String name, int calling, int level, Part part, boolean pet, boolean captain)
	{
	}

	/** @param crowd how many monsters make a crowd, 0 - by the level; {@code level} - the monsters stronger (+) or weaker (-) than usual; {@code ai} - written by the model */
	record Tactic(String name, String lead, Opening opening, int crowd, AiCrew.Stance pace, int level, String plan, String care, Map<String, String> roles, boolean ai)
	{
		Tactic with(Opening other)
		{
			return new Tactic(name, lead, other, crowd, pace, level, plan, care, roles, ai);
		}
	}

	private static final int KEEP = 20;
	/** People come and go one by one: the model is asked when the pack has settled. */
	private static final long SETTLED_MS = 20_000L;
	private static final long BUSY_MS = 15_000L;
	private static final long FAILED_MS = 5 * 60_000L;
	private static final int LEVEL_DOWN = -3;
	private static final int LEVEL_UP = 2;
	private static final int CROWD_MAX = 6;
	private static final int[] TIERS =
	{
		20,
		40,
		56
	};
	/** The first one stands in front, by the part. */
	private static final List<Part> FRONT = List.of(Part.TANK, Part.MELEE, Part.WARCRY, Part.DANCE, Part.SONG, Part.SPOIL, Part.SMITH, Part.DAGGER, Part.SUMMON, Part.BOW, Part.MAGE, Part.BUFF, Part.MANA, Part.HEAL);
	private static final String CUSTOM_TITLE = "Свій пак";

	/** What the model knows of the game; the levels of the skills are of this datapack. */
	private static final String LORE = """
		ЗНАННЯ ПРО LINEAGE 2 INTERLUDE
		Група: до 9 людей разом із капітаном. Досвід і здобич діляться на всіх, тому зайвий боєць теж коштує. Чотири опори пака: хто тримає моба, хто лікує, хто підсилює, хто завдає шкоди. Менший пак закриває дві опори однією людиною.
		Рівні: до 20 усі ще новачки без професії (воїн б'є мечем, маг слабкими заклинаннями), 20 - перша професія, 40 - друга, 76 - третя. До 20 рівня луків немає: лучники б'ються кинджалами. Перші бафи Might і Shield та лікування маги-люди й ельфи мають із 7 рівня.
		ТАНКИ. Паладин, Темний месник, Лицар храму, Лицар Шилен: важка броня, щит, Aggression з 24 (переводить моба на себе), Aura of Hate з 40 (переводить усіх довкола). Темний месник із 40 кличе пантеру; ельфійські танки з 40 мають куби. Самі б'ють слабо. Танк перший торкається моба і стоїть до нього обличчям, решта збоку. З 68 рівня кожен має своє вміння на 30 секунд раз на 3-5 хвилин: Лицар Шилен Spirit of Shillien (удар, магія і вампірик групі), Паладин Flame Icon (захист групі), Лицар храму Touch of Eva (одразу лікує групі половину HP), Темний месник Insane Crusher (раз на хвилину б'є натовп навколо себе).
		МІЛІ. Гладіатор (дуали, накопичує силу з 40), Володар війни (спис, з 40 Whirlwind і Thunder Storm по площі: головний у AoE), Руйнівник (дворучна зброя, найбільше HP, з 40 Whirlwind, найсильніший на низькому HP), Тиран (кастети, швидкі удари). Багато бігають і багато отримують, їм потрібен хіл або вампірик.
		КИНДЖАЛИ. Шукач скарбів, Мандрівник рівнин, Нічний убивця: удари зі спини й крити, мало HP, натовп не тримають. Починають після того, як моб відвернувся на іншого.
		ЛУЧНИКИ. Яструбине око, Срібний рейнджер, Примарний рейнджер: сильний одиночний удар здалеку, крити, Double Shot із 40. Витрачають стріли, тонка броня. Фокус в одну ціль; моб має померти раніше, ніж добіжить, або його стрічає передній.
		МАГИ. Чародій (вогонь), Співець заклять (вода, сповільнює), Крикун заклять (вітер, найшвидший), Некромант (темрява, з 40 піднімає мерця): найбільша шкода, але швидко закінчується мана і мало HP. Сон із 25 вимикає зайвого моба. Люблять Empower, Acumen, Dance of the Mystic і чужу ману.
		ПРИЗИВАЧІ. Чорнокнижник (коти з 20, Kai the Cat з 40), Стихійник (єдинороги), Примарний призивач (тіні): б'ється слуга, господар лікує його (Servitor Heal з 20) і стоїть позаду. Слуга добре приймає перший удар. З 56 рівня Чорнокнижник кличе Королеву котів (Feline Queen): Blessing of Queen дає групі шанс і силу критів, Gift of Queen - силу атаки й точність; найбільше це треба лучникам, кинджалам і дуалам. Стихійник із 56 кличе Серафима-єдинорога: відновлення мани й швидша перезарядка для магів. Бафну кличуть між боями, потім повертають бійця.
		ЛІКАРІ. Єпископ - найсильніше лікування (групове з 14, великі хіли з 40), воскрешає з 20, добре проти нежиті. Старійшина ельфів і Старійшина Шилен - слабше лікування, зате Recharge з 30 віддає ману. Старійшина Шилен ще має Empower з 25, Vampiric Rage з 30 (удар лікує) і Death Whisper з 40.
		БАФЕРИ. Пророк: найповніші бафи на групу (Wind Walk 20, Focus 25, Berserker Spirit 35, Death Whisper 40, Haste 44), лікує слабо. Варкраєр: крики одразу на всю групу (Shielding 20, Fire 20 для магів, Rage і Vampire 44, Fury 48, War і Earth Chant 58), важить як маленький бафер і боєць. Оверлорд: печатки, що ослаблюють багатьох мобів одразу (Binding 25, Slow 35, Winter 40), і бафи клану.
		БАРДИ. СВС (Співець меча) і БД (Танцівник смерті) з 40 рівня знають ті самі ритми на групу: Power 40 (атака), Defense 42, Critical 44 (шанс і сила криту), Rage 46 (швидкість удару й чаклування), Body 48 (HP і біг), Benefit 50, стихійні 60, Reflection 62, Clarity 70 (мана), Dominance 75. Однакові ритми не складаються, тому паку вистачає одного барда, другий додає лише власний удар. До 40 обоє легкі бійці ближнього бою, з 24 мають Aggression. Кожен наступний ритм дорожчий, бардові потрібна мана.
		ГНОМИ. Мисливець за головами: Spoil і Sweeper з 10 - треба торкнутися моба спойлом до його смерті й забрати після, Spoil Festival з 28 на натовп. Він б'ється кинджалом (Mortal Blow з 3 рівня), з 20 носить легку броню, у якій рідше отримує крити, а з 40 стрибає до цілі пака (Blazing Boost) і раз на 5 хвилин кидає групі монетку (Coin Flipping: орел - атака, решка - захист), із 65 Lucky Blow б'є і спойлить одним ударом. Коваль: кує соски, стріли й речі, голем із 28. Коваль б'є молотом, міцний, на 24 рівні ще не танк, але за потреби стоїть попереду.
		ВОВК: улюбленець за квестом після першої профи (20 рівень), росте від боїв, їсть корм, може загинути. Кілька вовків разом - це додаткові бійці, які беруть перший удар замість людей.
		ВІДОМІ СКЛАДИ. Удвох: боєць і бафер (Пророк або Варк) або боєць і лікар. Утрьох: боєць, варк, лікар. П'ять мілі: три бійці, один бард і старійшина, що водночас лікує. Луки: три лучники, один бард, бафер, лікар, танк або слуга попереду. Маги: танк, три-чотири маги, один бард, старійшина на ману, сон на зайвих. AoE: танк або списник збирає натовп, списник і руйнівник б'ють по площі, сильний лікар обов'язковий. Спойл: мілі-пак, де спойлер встигає торкнутися кожного моба. Без лікаря живуть на вампірику, піснях, вовках і привалах та беруть мобів свого рівня або слабших.
		НЕБЕЗПЕКИ. Соціальні моби кличуть сусідів. Мани немає - пак без лікування. Лікар притягує мобів до себе, його прикриває передній. Стрільців добігають. Натовп без лікаря або без міцного переднього вбиває пак.
		""";

	private AiCrewTactics()
	{
	}

	// ---------------------------------------------------------------- who is who

	/** Pure (test): the part of a class of any tier, by the second profession it belongs to. */
	static Part part(int classId)
	{
		for (PlayerClass c = PlayerClass.getPlayerClass(classId); c != null; c = c.getParent())
		{
			final Part p = switch (c.getId())
			{
				case 4, 5, 6, 19, 20, 32, 33 -> Part.TANK;
				case 21 -> Part.SONG;
				case 34 -> Part.DANCE;
				case 7, 8, 22, 23, 35, 36 -> Part.DAGGER;
				case 9, 24, 37 -> Part.BOW;
				case 14, 28, 41 -> Part.SUMMON;
				case 15, 17 -> Part.BUFF;
				case 16 -> Part.HEAL;
				case 29, 30, 42, 43 -> Part.MANA;
				case 50, 51, 52 -> Part.WARCRY;
				case 54, 55 -> Part.SPOIL;
				case 56, 57 -> Part.SMITH;
				case 10, 11, 12, 13, 25, 26, 27, 38, 39, 40, 49 -> Part.MAGE;
				case 0, 1, 2, 3, 18, 31, 44, 45, 46, 47, 48, 53 -> Part.MELEE;
				default -> null;
			};
			if (p != null)
			{
				return p;
			}
		}
		return Part.MELEE;
	}

	/** A permanent companion before he has come into the world. */
	static Fact fact(String name, int level)
	{
		final int calling = AiCrewPack.calling(name);
		final Part part = part(calling);
		return new Fact(name, calling, level, part, (part == Part.SUMMON) && (level >= 20), false);
	}

	static List<Fact> facts(Player owner)
	{
		final List<Fact> out = new ArrayList<>();
		final int own = owner.getPlayerClass().getId();
		out.add(new Fact(owner.getName(), own, owner.getLevel(), part(own), owner.getSummon() != null, true));
		for (AiBot bot : AiCrew.crew(owner))
		{
			final Player p = bot.getPlayer();
			final int calling = AiCrewPack.calling(bot.getName()) != 0 ? AiCrewPack.calling(bot.getName()) : bot.getCareer().targetClass() > 0 ? bot.getCareer().targetClass() : p.getPlayerClass().getId();
			final Part part = part(calling);
			out.add(new Fact(bot.getName(), calling, p.getLevel(), part, AiCrewWolf.has(p) || ((part == Part.SUMMON) && (p.getLevel() >= 20)), false));
		}
		return out;
	}

	/** Pure (test): the same people with the same professions, wolves and skills of the same age - the same tactic. */
	static String sign(List<Fact> facts)
	{
		final int level = facts.stream().filter(Fact::captain).mapToInt(Fact::level).findFirst().orElse(1);
		int tier = 0;
		while ((tier < TIERS.length) && (level >= TIERS[tier]))
		{
			tier++;
		}
		return facts.stream().map(f -> (f.captain() ? "@" : f.name() + ":") + f.calling() + (f.pet() ? "*" : "")).sorted().collect(Collectors.joining(",")) + "/" + tier;
	}

	private static long count(List<Fact> facts, Predicate<Part> what)
	{
		return facts.stream().filter(f -> what.test(f.part())).count();
	}

	/** Pure (test): what this composition lacks, for the constructor and the plain tactic. */
	static List<String> lacks(List<Fact> facts)
	{
		final List<String> out = new ArrayList<>();
		if (facts.size() < 2)
		{
			return out;
		}
		if (count(facts, Part::heals) == 0)
		{
			out.add(count(facts, p -> (p == Part.BUFF) || (p == Part.WARCRY)) > 0 ? "немає лікаря, бафер лікує слабо" : "немає лікаря");
		}
		if ((facts.size() >= 5) && (count(facts, p -> p == Part.TANK) == 0) && facts.stream().noneMatch(Fact::pet))
		{
			out.add("немає танка");
		}
		if (count(facts, Part::hits) < Math.max(1, facts.size() / 3))
		{
			out.add("мало удару");
		}
		if (count(facts, p -> (p == Part.BUFF) || (p == Part.WARCRY) || (p == Part.SONG) || (p == Part.DANCE) || (p == Part.MANA)) == 0)
		{
			out.add("немає бафів");
		}
		if ((count(facts, p -> p == Part.MAGE) >= 2) && (count(facts, p -> p == Part.MANA) == 0))
		{
			out.add("магам ніхто не дасть мани");
		}
		return out;
	}

	private static boolean hasPets(List<Fact> facts)
	{
		return facts.stream().anyMatch(f -> f.pet() && !f.captain());
	}

	private static Fact find(List<Fact> facts, String name)
	{
		return facts.stream().filter(f -> !f.captain() && f.name().equalsIgnoreCase(name)).findFirst().orElse(null);
	}

	/** Somebody tough in front and a healer behind: a crowd of monsters is not a suicide. */
	private static boolean crowdFit(List<Fact> facts, Fact lead)
	{
		return (facts.size() >= 5) && (lead != null) && ((lead.part() == Part.TANK) || (lead.part() == Part.MELEE)) && (count(facts, Part::heals) > 0);
	}

	// ---------------------------------------------------------------- by the plain rules

	/** Pure (test): the tactic without a model. {@code pack} - the ready pack or {@code null}: its front man and the crowd farm are ours. */
	static Tactic plain(List<Fact> facts, AiCrewPack.Pack pack)
	{
		final List<Fact> crew = facts.stream().filter(f -> !f.captain()).toList();
		final Fact own = pack == null ? null : find(facts, pack.lead);
		final Fact lead = own != null ? own : crew.stream().min(Comparator.comparingInt(f -> FRONT.indexOf(f.part()))).orElse(null);
		final long far = crew.stream().filter(f -> (f.part() == Part.BOW) || (f.part() == Part.MAGE)).count();
		final long close = crew.stream().filter(f -> !f.part().far()).count();
		final long pets = crew.stream().filter(Fact::pet).count();
		final Opening opening = (pack != null) && (pack.kind == AiCrewPack.Kind.AOE) && crowdFit(facts, lead) ? Opening.CROWD //
			: (pets >= 2) || ((pets == 1) && (close <= 1)) ? Opening.PETS //
			: (far >= 2) && (far >= (close - 1)) && (lead != null) && !lead.part().far() ? Opening.FRONT : Opening.TOGETHER;
		final boolean healer = count(facts, Part::heals) > 0;
		final int level = healer ? 0 : (pets >= 2) ? -1 : -2;
		final List<String> lacks = lacks(facts);
		final Map<String, String> roles = new LinkedHashMap<>();
		crew.forEach(f -> roles.put(f.name(), (f == lead ? "веде пак: вибирає моба і стоїть попереду; " : "") + role(f)));
		final String plan = (lead == null ? "" : "Веде " + AiCompanion.title(lead.name()) + ". ") + "Починаєте так: " + opening.title + ". Б'єте одну ціль, поки не впаде.";
		return new Tactic(pack != null ? pack.title : CUSTOM_TITLE, lead == null ? "" : lead.name(), opening, 0, healer || (facts.size() < 3) ? AiCrew.Stance.NORMAL : AiCrew.Stance.CAREFUL, level, plan, lacks.isEmpty() ? "" : "Увага: " + String.join(", ", lacks) + ".", roles, false);
	}

	private static String role(Fact f)
	{
		return switch (f.part())
		{
			case TANK -> "тримає мобів на собі";
			case MELEE -> "рубає ціль пака";
			case DAGGER -> "б'є зі спини, коли моб зайнятий іншим";
			case BOW -> f.level() < 20 ? "поки що б'ється кинджалом, лук із 20 рівня" : "стріляє здалеку в ціль пака";
			case MAGE -> "валить ціль магією, береже ману";
			case SUMMON -> f.level() < 20 ? "поки що б'ється сам, слуга з 20 рівня" : "посилає слугу першим і лікує його";
			case HEAL -> "лікує, стоїть позаду";
			case MANA -> f.level() < 30 ? "лікує, з 30 рівня ще й дає ману" : "лікує і ділиться маною";
			case BUFF -> "тримає бафи, підліковує";
			case WARCRY -> "кричить бафи на всю групу і б'ється поруч";
			case SONG -> f.level() < 40 ? "б'ється мечем, пісні з 40 рівня" : "співає пісні на групу, б'ється мечем";
			case DANCE -> f.level() < 40 ? "б'ється дуалами, танці з 40 рівня" : "танцює для групи, б'ється дуалами";
			case SPOIL -> "спойлить кожного моба, забирає здобич";
			case SMITH -> f.level() < 40 ? "б'ється молотом поруч із големом, кує соски й стріли"
				: "гартує зброю або броню всій групі, б'ється молотом поруч із големом, кує соски й стріли";
		} + (f.pet() && (f.part() != Part.SUMMON) ? "; вовк іде першим" : "");
	}

	// ---------------------------------------------------------------- now

	/** The tactic in force; the hunt asks it all the time. */
	static Tactic of(String owner)
	{
		final AiCrew.Team team = AiCrew.teamOf(owner);
		final Tactic now = team == null ? null : team.tactic;
		return now != null ? now : plain(AiCrewPack.people(owner).stream().map(n -> fact(n, 1)).toList(), AiCrewPack.of(owner));
	}

	/** The name of the constructor's pack: the model gives it one. */
	static String title(String owner)
	{
		final AiCrew.Team team = AiCrew.teamOf(owner);
		return (team != null) && (team.tactic != null) && !team.tactic.name().isEmpty() ? team.tactic.name() : CUSTOM_TITLE;
	}

	/** The captain's level as the choice of the monsters sees it. */
	static int level(Player owner)
	{
		return Math.max(1, owner.getLevel() + of(owner.getName()).level());
	}

	/** AiCrewPack.tick: a new composition - its known tactic or the plain one at once, then the model's. */
	static void tick(Player owner, AiCrew.Team team, long now)
	{
		if (AiCrew.crew(owner).isEmpty())
		{
			return;
		}
		final List<Fact> facts = facts(owner);
		final String sign = sign(facts);
		final AiCrewLife.Book book = AiCrewLife.book(owner.getName());
		if (!sign.equals(team.sign))
		{
			team.sign = sign;
			team.signAt = now;
			team.askAt = 0;
			final Tactic known = book.tactics.get(sign);
			apply(owner, team, known != null ? known : plain(facts, AiCrewPack.of(owner.getName())));
		}
		if (!book.tactics.containsKey(sign) && !team.asking && ((now - team.signAt) > SETTLED_MS) && (now > team.askAt))
		{
			ask(owner, team, facts, null);
		}
	}

	private static void apply(Player owner, AiCrew.Team team, Tactic tactic)
	{
		final String before = team.tactic == null ? null : team.tactic.lead();
		final String order = AiCrewLife.book(owner.getName()).opening;
		team.tactic = order.isEmpty() ? tactic : tactic.with(Opening.valueOf(order));
		team.stance = tactic.pace();
		team.crowdAt = 0;
		final String picker = AiCompanion.picker(owner.getName());
		if ((picker != null) && picker.equalsIgnoreCase(before) && !tactic.lead().isEmpty() && !picker.equalsIgnoreCase(tactic.lead()))
		{
			AiCompanion.setPack(owner.getName(), tactic.lead()); // He did not choose the front man himself.
		}
		AiDebugLog.log("-", "CREW", owner.getName() + " tactic " + team.tactic);
	}

	// ---------------------------------------------------------------- the model

	/** Pure (test): what the model wrote, only what the engine can and these people can. */
	static Tactic clean(Object json, List<Fact> facts, Tactic plain)
	{
		final Fact lead = find(facts, AiData.getString(json, "lead", ""));
		final Fact front = lead != null ? lead : find(facts, plain.lead());
		Opening opening = java.util.Arrays.stream(Opening.values()).filter(o -> o.name().equals(AiData.getString(json, "opening", ""))).findFirst().orElse(plain.opening());
		final boolean fits = switch (opening)
		{
			case TOGETHER -> true;
			case FRONT -> (front != null) && !front.part().far();
			case PETS -> hasPets(facts);
			case CROWD -> crowdFit(facts, front);
		};
		if (!fits)
		{
			opening = plain.opening();
		}
		final int level = facts.stream().mapToInt(Fact::level).max().orElse(1);
		final int crowd = opening != Opening.CROWD ? 0 : Math.max(2, Math.min(Math.min(CROWD_MAX, AiCrewPack.crowd(level, AiCrew.Stance.NORMAL) + 1), AiData.getInt(json, "crowd")));
		final AiCrew.Stance pace = java.util.Arrays.stream(AiCrew.Stance.values()).filter(s -> s.name().equals(AiData.getString(json, "pace", ""))).findFirst().orElse(plain.pace());
		final int most = count(facts, Part::heals) > 0 ? LEVEL_UP : 0; // Without a healer nobody goes for the stronger ones.
		final int strength = Math.max(LEVEL_DOWN, Math.min(most, AiData.getInt(json, "strength")));
		final Map<String, String> roles = new LinkedHashMap<>(plain.roles());
		for (Object r : AiData.getList(json, "roles"))
		{
			final Fact who = find(facts, AiData.getString(r, "who", ""));
			final String task = text(AiData.getString(r, "task", ""), 200);
			if ((who != null) && !task.isEmpty())
			{
				roles.put(who.name(), task);
			}
		}
		final String name = text(AiData.getString(json, "name", ""), 40);
		final String plan = text(AiData.getString(json, "tactic", ""), 700);
		return new Tactic(name.isEmpty() ? plain.name() : name, front == null ? "" : front.name(), opening, crowd, pace, strength, plan.isEmpty() ? plain.plan() : plan, text(AiData.getString(json, "care", ""), 250), roles, !plan.isEmpty());
	}

	/** One line for a window of the client: no markup of its own, cut at a word. */
	private static String text(String s, int max)
	{
		final String t = s.replaceAll("[<>\"&*#`]", "").replaceAll("\\s+", " ").trim();
		return t.length() <= max ? t : t.substring(0, Math.max(1, t.lastIndexOf(' ', max))) + "...";
	}

	private static void ask(Player owner, AiCrew.Team team, List<Fact> facts, String wish)
	{
		final AiLlm llm = AiBotManager.getInstance().llm();
		final String sign = sign(facts);
		final Tactic plain = plain(facts, AiCrewPack.of(owner.getName()));
		final Tactic old = team.tactic;
		final AiBot bot = AiCrew.crew(owner).stream().findFirst().orElse(null);
		if ((llm == null) || (bot == null))
		{
			return;
		}
		final String names = "{\"type\":\"string\",\"enum\":[" + facts.stream().filter(f -> !f.captain()).map(f -> AiLlm.jsonString(f.name())).collect(Collectors.joining(",")) + "]}";
		final String schema = "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"maxLength\":40},\"tactic\":{\"type\":\"string\",\"maxLength\":700},\"lead\":" + names + ",\"opening\":" + options(Opening.values()) + ",\"crowd\":{\"type\":\"integer\",\"minimum\":2,\"maximum\":" + CROWD_MAX + "},\"pace\":" + options(AiCrew.Stance.values()) + ",\"strength\":{\"type\":\"integer\",\"minimum\":" + LEVEL_DOWN + ",\"maximum\":" + LEVEL_UP + "},\"care\":{\"type\":\"string\",\"maxLength\":250},\"roles\":{\"type\":\"array\",\"maxItems\":8,\"items\":{\"type\":\"object\",\"properties\":{\"who\":" + names + ",\"task\":{\"type\":\"string\",\"maxLength\":200}},\"required\":[\"who\",\"task\"]}}},\"required\":[\"name\",\"tactic\",\"lead\",\"opening\",\"crowd\",\"pace\",\"strength\",\"care\",\"roles\"]}";
		team.asking = true;
		final boolean sent = llm.requestJson(bot.getName(), "TACTIC", LORE, request(facts, plain, wish, wish == null ? null : old), schema, 0.7, 1200, json ->
		{
			team.asking = false;
			final Tactic written = json == null ? null : clean(json, facts, plain);
			if ((written == null) || !written.ai())
			{
				team.askAt = System.currentTimeMillis() + FAILED_MS;
				if (wish != null)
				{
					AiCrew.note(owner, "ШІ зараз не відповів, тактика лишається стара. Спробуй ще раз трохи згодом.");
				}
				return;
			}
			final AiCrewLife.Book book = AiCrewLife.book(owner.getName());
			synchronized (book.tactics)
			{
				book.tactics.remove(sign);
				book.tactics.put(sign, written);
				while (book.tactics.size() > KEEP)
				{
					book.tactics.remove(book.tactics.keySet().iterator().next());
				}
			}
			if (sign.equals(team.sign) && owner.isOnline())
			{
				if (wish != null)
				{
					book.opening = "";
				}
				apply(owner, team, written);
				AiCrew.note(owner, "Нова тактика пака: «" + written.name() + "». Подивитися: меню, «Тактика».");
				AiCrew.say(owner, written.lead(), "вы только что договорились о тактике пака: " + written.plan() + (wish == null ? "" : " Капитан сам просил: " + wish) + ". Скажи капитану её суть в своём стиле", written.plan());
			}
			AiCrewLife.save();
		});
		if (!sent)
		{
			team.asking = false;
			team.askAt = System.currentTimeMillis() + BUSY_MS;
			if (wish != null)
			{
				AiCrew.note(owner, "ШІ зараз зайнятий, повтори за хвилину.");
			}
		}
		else if (wish != null)
		{
			AiCrew.note(owner, "Обговорюємо нову тактику, це до хвилини.");
		}
	}

	private static String options(Enum<?>[] values)
	{
		return "{\"type\":\"string\",\"enum\":[" + java.util.Arrays.stream(values).map(v -> "\"" + v.name() + "\"").collect(Collectors.joining(",")) + "]}";
	}

	/** Pure (test). */
	static String request(List<Fact> facts, Tactic plain, String wish, Tactic old)
	{
		final StringBuilder sb = new StringBuilder("Ти досвідчений пак-лідер Lineage 2. Напиши тактику фарму мобів саме для цього складу і саме на цьому рівні.\nСКЛАД:\n");
		for (Fact f : facts)
		{
			final PlayerClass c = PlayerClass.getPlayerClass(f.calling());
			sb.append("- ").append(f.name()).append(f.captain() ? " (капітан, живий гравець, керує собою сам)" : " (звертання: " + AiCompanion.title(f.name()) + ")").append(": ").append(f.part().title).append(", ").append(f.captain() || (f.level() >= 40) ? "клас " : "виросте в клас ").append(c).append(", рівень ").append(f.level()).append(f.pet() ? f.part() == Part.SUMMON ? ", має бойового слугу" : ", має вовка" : "").append('\n');
		}
		final List<String> lacks = lacks(facts);
		if (!lacks.isEmpty())
		{
			sb.append("Чого бракує: ").append(String.join(", ", lacks)).append(".\n");
		}
		sb.append("Що вміє робити гра за твоїм рішенням (інших команд немає, у тексті не обіцяй того, чого гра не робить):\n");
		sb.append("- lead: хто вибирає мобів і йде першим; решта б'є його ціль.\n");
		sb.append("- opening: TOGETHER - усі б'ють одразу; FRONT - лучники й маги чекають, доки lead зустріне моба (lead має бути ближнього бою); PETS - вовки й слуги біжать першими, люди чекають, доки моб кинеться на звіра (лише якщо звірі є); CROWD - lead збирає кількох мобів, потім усі б'ють разом (потрібні міцний lead, лікар і щонайменше п'ятеро).\n");
		sb.append("- crowd: скільки мобів збирати за CROWD, інакше 2.\n- pace: CAREFUL - частіше відпочивати, NORMAL, HARD - без пауз.\n");
		sb.append("- strength: від -3 (слабші моби) до 2 (міцніші), 0 - як завжди.\n");
		sb.append("Лікування, бафи, пісні, танці, спойл, прикликання і ману кожен клас робить сам, коли їх вивчить.\n");
		sb.append("Просте рішення без тебе: lead ").append(plain.lead()).append(", opening ").append(plain.opening()).append(", pace ").append(plain.pace()).append(", strength ").append(plain.level()).append(". Змінюй його, якщо знаєш краще.\n");
		if (old != null)
		{
			sb.append("Теперішня тактика: lead ").append(old.lead()).append(", opening ").append(old.opening()).append(", pace ").append(old.pace()).append(", strength ").append(old.level()).append(". ").append(old.plan()).append('\n');
		}
		if (wish != null)
		{
			sb.append("ПОБАЖАННЯ КАПІТАНА (врахуй обов'язково, якщо гра це вміє; якщо ні - чесно скажи про це в care): ").append(wish).append('\n');
		}
		sb.append("Відповідай JSON, увесь текст живою українською, без назв полів і англійських команд у тексті, імена людей пиши так, як у звертанні:\n- name: коротка влучна назва тактики, 2-4 слова;\n- tactic: 3-5 речень: як починаєте, хто що робить у бою, коли відпочиваєте;\n- care: одне речення, чого стерегтися цьому складу;\n- roles: для кожного, крім капітана, одне речення - що саме він робить на теперішньому рівні. Не приписуй умінь, які відкриються пізніше.");
		return sb.toString();
	}

	/** The captain's own words: "тактика: луки хай чекають танка". */
	static void wish(Player owner, String wish)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		if ((wish == null) || wish.isBlank())
		{
			window(owner, team);
		}
		else if (team.asking)
		{
			AiCrew.note(owner, "Тактику вже пишемо, зачекай хвилину.");
		}
		else
		{
			ask(owner, team, facts(owner), wish);
		}
	}

	/** AiBot.stateForPrompt: what he does in the pack, for his talk. */
	static String promptLine(AiBot bot)
	{
		final Player owner = AiCrew.captain(bot);
		if (owner == null)
		{
			return "";
		}
		final Tactic t = of(owner.getName());
		return "Тактика вашего пака «" + t.name() + "»: ведёт " + (t.lead().isEmpty() ? "капитан" : t.lead()) + ", начало боя: " + t.opening().title + ". Твоя роль: " + t.roles().getOrDefault(bot.getName(), "помогаешь паку") + ".";
	}

	// ---------------------------------------------------------------- the file

	static String json(Map<String, Tactic> tactics)
	{
		synchronized (tactics)
		{
			return "{" + tactics.entrySet().stream().map(e -> AiLlm.jsonString(e.getKey()) + ": " + json(e.getValue())).collect(Collectors.joining(", ")) + "}";
		}
	}

	private static String json(Tactic t)
	{
		return "{\"name\": " + AiLlm.jsonString(t.name()) + ", \"lead\": " + AiLlm.jsonString(t.lead()) + ", \"opening\": \"" + t.opening() + "\", \"crowd\": " + t.crowd() + ", \"pace\": \"" + t.pace() + "\", \"level\": " + t.level() + ", \"plan\": " + AiLlm.jsonString(t.plan()) + ", \"care\": " + AiLlm.jsonString(t.care()) + ", \"roles\": {" + t.roles().entrySet().stream().map(e -> AiLlm.jsonString(e.getKey()) + ": " + AiLlm.jsonString(e.getValue())).collect(Collectors.joining(", ")) + "}}";
	}

	static Tactic read(Object o)
	{
		final Map<String, String> roles = new LinkedHashMap<>();
		if (AiData.get(o, "roles") instanceof Map<?, ?> m)
		{
			m.forEach((k, v) -> roles.put(String.valueOf(k), String.valueOf(v)));
		}
		return new Tactic(AiData.getString(o, "name", ""), AiData.getString(o, "lead", ""), Opening.valueOf(AiData.getString(o, "opening", "TOGETHER")), AiData.getInt(o, "crowd"), AiCrew.Stance.valueOf(AiData.getString(o, "pace", "NORMAL")), AiData.getInt(o, "level"), AiData.getString(o, "plan", ""), AiData.getString(o, "care", ""), roles, true);
	}

	// ---------------------------------------------------------------- the window

	static void click(Player owner, AiCrew.Team team, String[] a)
	{
		if (AiCrew.crew(owner).isEmpty())
		{
			AiCrewPack.window(owner);
			return;
		}
		if ((a.length > 1) && a[1].equals("again"))
		{
			wish(owner, "напиши інший, свіжий варіант тактики");
			return;
		}
		if (a.length > 1)
		{
			order(owner, team, a[1].equals("own") ? "" : Opening.valueOf(a[1]).name());
		}
		window(owner, team);
	}

	/** The captain begins the fight his way with any composition, "" - as the tactic says. */
	private static void order(Player owner, AiCrew.Team team, String opening)
	{
		final List<Fact> facts = facts(owner);
		if (opening.equals(Opening.PETS.name()) && !hasPets(facts))
		{
			AiCrew.note(owner, "Звірів у паку ще немає: приручіть вовка або візьміть призивача.");
			return;
		}
		if (opening.equals(Opening.CROWD.name()) && !crowdFit(facts, find(facts, of(owner.getName()).lead())))
		{
			AiCrew.note(owner, "Увага: для натовпу бракує міцного переднього, лікаря або людей. Наказ ваш, але це небезпечно.");
		}
		AiCrewLife.book(owner.getName()).opening = opening;
		AiCrewLife.save();
		final Tactic known = AiCrewLife.book(owner.getName()).tactics.get(sign(facts));
		apply(owner, team, known != null ? known : plain(facts, AiCrewPack.of(owner.getName())));
	}

	private static void window(Player owner, AiCrew.Team team)
	{
		final Tactic t = of(owner.getName());
		final String order = AiCrewLife.book(owner.getName()).opening;
		final StringBuilder sb = new StringBuilder("<font color=\"00FF00\">").append(t.name()).append("</font><br1>");
		sb.append(t.ai() ? "" : team.asking ? "ШІ зараз пише тактику під ваш склад, поки що проста.<br1>" : "Проста тактика за ролями, ШІ допише свою трохи згодом.<br1>");
		sb.append(t.plan()).append("<br1>");
		if (!t.care().isEmpty())
		{
			sb.append("<font color=\"FF9900\">").append(t.care()).append("</font><br1>");
		}
		sb.append(AiCrew.head("Що робить гра"));
		sb.append("Веде: ").append(t.lead().isEmpty() ? "ти" : AiCompanion.title(t.lead())).append(". Темп: ").append(team.stance.title).append(".<br1>Початок бою: ").append(t.opening().title).append(order.isEmpty() ? "" : " (твій наказ)").append(".<br1>Моби: ").append(t.level() == 0 ? "твого рівня" : t.level() > 0 ? "міцніші на " + t.level() : "слабші на " + -t.level()).append(".<br1>");
		sb.append(AiCrew.head("Ролі"));
		for (AiBot bot : AiCrew.crew(owner))
		{
			sb.append("<font color=\"LEVEL\">").append(AiCompanion.title(bot.getName())).append("</font>: ").append(t.roles().getOrDefault(bot.getName(), "допомагає паку")).append("<br1>");
		}
		sb.append(AiCrew.head("Починати бій інакше"));
		final List<String> buttons = new ArrayList<>(List.of("За планом", "squadt own"));
		for (Opening o : Opening.values())
		{
			buttons.add(o.button);
			buttons.add("squadt " + o.name());
		}
		sb.append(AiCrew.grid(buttons.toArray(new String[0])));
		sb.append("<br1>Свої побажання скажи або напиши в чат: «тактика» і що змінити.<br1>").append(AiCrew.grid("Переписати", "squadt again", "Вовки", "squadw", "Профи", "squadp", "Квести", "squadq", "Меню", "menu"));
		AiCrew.window(owner, "Тактика", sb.toString());
	}
}
