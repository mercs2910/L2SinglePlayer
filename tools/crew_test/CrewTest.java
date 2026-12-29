package org.l2jmobius.gameserver.aibots;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Local 24.12: the captain's orders in his own words, the places, the goals, the file of the counters. Runs without a server. */
public class CrewTest
{
	private static int _bad;

	private static void order(String text, String want)
	{
		final AiCrewWords.Order o = AiCrewWords.parse(text);
		final String got = o == null ? "-" : o.cmd() + (o.who() == null ? "" : " " + o.who()) + (o.number() == 0 ? "" : " " + o.number()) + (o.what() == null ? "" : " " + o.what());
		check(text, want, got);
	}

	private static void buff(String text, String want)
	{
		final AiCrewWords.Order o = AiCrewWords.parse(text);
		check(text, want, o == null ? "null" : o.cmd() + (o.what() == null ? "" : " " + o.what()));
	}

	private static AiWorth.Numbers worth(double pAtk, double mSpd, double pDef)
	{
		return new AiWorth.Numbers(pAtk, 350, 80, 1, 0, 80, 200, mSpd, 20, 2500, 1000, 5, pDef, 200, 80, 0, 0, 130, 1500);
	}

	private static void check(String what, Object want, Object got)
	{
		if (!String.valueOf(want).equals(String.valueOf(got)))
		{
			_bad++;
			System.out.println("BAD " + what + ": want " + want + ", got " + got);
		}
	}

	private static void rebirth() throws Exception
	{
		final Path file = AiPersona.DIR.resolve("claire.json");
		final Path archive = Files.createTempDirectory("crew");
		Files.createDirectories(AiPersona.DIR);
		if (Files.exists(file))
		{
			throw new IllegalStateException("run it in an empty folder: " + file.toAbsolutePath());
		}
		final String old = "{\"name\":\"Claire\",\"female\":true,\"bio\":\"b\",\"memories\":[{\"text\":\"m\"}],\"relations\":[]}";
		Files.writeString(file, old);
		AiPersona.rebirth(List.of("claire", "annie"), archive);
		final Object now = AiData.parseJson(Files.readString(file));
		check("rebirth: the character", "b", AiData.get(now, "bio"));
		check("rebirth: the memories", null, AiData.get(now, "memories"));
		check("rebirth: the archive", old, Files.readString(archive.resolve("claire.json")));
		Files.delete(file);
	}

	public static void main(String[] args) throws Exception
	{
		buff("дайте фул баф", "BUFF");
		buff("Дай full баф", "BUFF");
		buff("фулбаф", "BUFF");
		buff("баф", "BUFF");
		buff("киньте баф", "BUFF");
		buff("бафайте", "BUFF");
		buff("накиньте тільки на біг", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("тільки на біг", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("Киньте усім на ману і на біг", "BUFF WIND_WALK,BERSERKER,SONG_WIND,BLESSED_SOUL");
		buff("киньте всім на біг і ману", "BUFF WIND_WALK,BERSERKER,SONG_WIND,BLESSED_SOUL");
		buff("дайте на швидкість атаки", "BUFF HASTE");
		buff("Ауріель, кинь на біг", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("дай баф на хп", "BUFF BLESSED_BODY");
		buff("накинь на бег", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("Всем бафы на скорость раздай", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("Всем бафы на скорость раздайте: берс, э-э-э, песню на скорость", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("И берство же", "BUFF +BERSERKER");
		lessons();
		buff("дай віндволк", "BUFF WIND_WALK");
		buff("і берс теж", "BUFF +BERSERKER");
		buff("дай берс", "BUFF BERSERKER");
		buff("и на ману тоже", "BUFF +BLESSED_SOUL");
		buff("ще на захист", "BUFF +SHIELD");
		buff("бард, станцюй на біг", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("берс", "null");
		buff("і на ману не вистачає", "null");
		buff("і біжимо", "RETREAT");
		buff("у мене берс спав", "null");
		buff("Відступаємо, киньте на біг", "RETREAT");
		buff("Не тягни, баф спав", "PULL_OFF");
		buff("давай приспи берсерка", "SLEEP");
		buff("Привал, давай на ману почекаємо", "CAMP");
		buff("Мене ще не бафнули, дайте баф", "BUFF");
		buff("Не забудьте баф", "null");
		buff("не бафайте на ману, тільки на біг", "null");
		buff("Дайте швидкість", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("дай скорость", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("дай баф скорости", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("Дайте швидкість, берс", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("повісь на біг", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("давай на атаку", "null");
		buff("На атаку!", "null");
		buff("давай на захист хіла", "null");
		buff("Давай зачекаємо на ману", "null");
		buff("дай зброю на крит", "null");
		buff("дай банку на хп", "null");
		buff("на ману чекаємо", "null");
		buff("На скорость проходим", "null");
		buff("Дякую за баф на біг", "null");
		buff("у мене фул баф вже є", "null");
		buff("У нас повний баф, поїхали", "null");
		buff("давай без бафа", "null");
		buff("Давай потім баф", "null");
		buff("баф всім", "BUFF");
		buff("бафи всім, будь ласка", "BUFF");
		buff("Потрібен баф", "BUFF");
		buff("забафайте мене", "BUFF");
		buff("Раскидай бафы", "BUFF");
		buff("додай берс", "BUFF +BERSERKER");
		buff("а ще берс", "BUFF +BERSERKER");
		buff("и берса тоже дайте", "BUFF +BERSERKER");
		buff("Ще берсерк!", "null");
		buff("давай на берсерка", "null");
		buff("швидкість", "null");
		buff("мана", "null");
		buff("Киньте усім на ману і на біг, щоб ми швиденько підбігли, і поки добігаємо до місця локації, у нас уже мана була фулова", "BUFF WIND_WALK,BERSERKER,SONG_WIND,BLESSED_SOUL");
		buff("не тягни, поки баф не дали", "PULL_OFF");
		buff("не треба бафів", "BUFF_OFF");
		buff("дай крит", "BUFF FOCUS,DEATH_WHISPER");
		buff("слухайте, пацани, дайте нормальний баф на біг", "BUFF WIND_WALK,BERSERKER,SONG_WIND");
		buff("досить бафати", "BUFF_OFF");
		buff("не бафайте", "BUFF_OFF");
		buff("у мене баф спав", "null");
		buff("де наш бафер", "null");
		buff("бафнись", "null");
		buff("назбираємо на лук", "GOAL_WEAPON BOW");
		buff("який у нас баф?", "null");
		buff("біжимо", "RETREAT");
		buff("на місці", "null");
		check("new game", null, AiNewGame.refusal(true, false));
		check("new game: starting", true, AiNewGame.refusal(false, false) != null);
		check("new game: playing", true, AiNewGame.refusal(true, true) != null);
		final AiDynamic plan = AiDynamic.fromJson(AiDynamic.even(25, 10, 5, 1000).toJson());
		check("new game: settling", "10@1000 10@301000 5@601000", String.join(" ", plan.batches.stream().map(b -> b.size + "@" + b.due).toList()));
		rebirth();
		check("database", "l2_x", AiNewGame.database("jdbc:mysql://127.0.0.1:3306/l2_x?useUnicode=true"));
		check("spoken name", true, AiNameMatch.mentions("Клере, лікуй", "Claire", false));
		check("spoken name of another", false, AiNameMatch.mentions("Степане, лікуй", "Claire", false));

		order("Степан, ти головний, за тобою асист, а я - AFK, але я включаюсь в режим боя, і мною бот керує", "AUTO_ON Stepan");
		order("включи автобой", "AUTO_ON");
		order("Вимкни автобій", "AUTO_OFF");
		order("стоп автобой", "AUTO_OFF");
		order("я вернулся", "AUTO_OFF");
		order("я тут", "AUTO_OFF");
		order("Клер, ти головна, всі по асисту Клер", "CHIEF Claire");
		order("Кожен свого", "SPREAD");
		order("кожен бере свого моба", "SPREAD");
		order("пусть каждый бьёт своего", "SPREAD");
		order("розбирайте мобів", "SPREAD");
		order("кожен свого вовка любить", "-");
		order("Клер, тягни", "PULL Claire");
		order("Клэр, тяни мобов сюда", "PULL Claire");
		order("не тягни більше", "PULL_OFF");
		order("Енні, приспи того", "SLEEP Annie");
		order("Энни, усыпи его", "SLEEP Annie");
		order("Відступаємо!", "RETREAT");
		order("отступаем!!!", "RETREAT");
		order("не отступаем", "-");
		order("Обережно", "CAREFUL");
		order("жорстко, без пауз", "HARD");
		order("Куди підемо?", "PLACES");
		order("куда пойдем качаться?", "PLACES");
		order("Кому що треба?", "WISH");
		order("кому что нужно", "WISH");
		order("де вибити кращий шмот?", "WISH");
		order("куди підемо по шмот?", "WISH");
		order("що треба робити?", "-");
		order("Йдемо на боса", "BOSS");
		order("пойдем на рейд босса", "BOSS");
		order("візьмемо 10 рівень", "GOAL_LEVEL 10");
		order("сегодня возьмем 12-й уровень", "GOAL_LEVEL 12");
		order("назбираємо на лук", "GOAL_WEAPON BOW");
		order("накопим на новый меч", "GOAL_WEAPON SWORD");
		order("назбираємо 50к адени", "GOAL_ADENA 50000");
		order("какая цель на вечер?", "GOAL");
		order("Привал", "CAMP");
		order("Рушаємо", "CAMP_OFF");
		order("Хто скільки набив?", "SCORE");
		order("Степане, спорю, ти помреш першим", "BET_DEATH Stepan");
		order("Клер, спорим я больше набью", "BET_KILLS Claire");
		order("поспорим?", "BET");
		order("Викликаємо їх", "RIVALS");
		order("вызываем их на бой", "RIVALS");
		order("ігноруйте їх", "RIVALS_IGNORE");
		order("меню", "MENU");
		order("збір", "GATHER");
		order("Збираємо пак лучників", "SQUAD ARCHERS");
		order("ми тепер маги", "SQUAD MAGES");
		order("переходим на мили", "SQUAD MELEE");
		order("хочу пак для АоЕ", "SQUAD AOE");
		order("грати без найманців, міняємо пак", "SQUAD OWN");
		order("який у нас пак?", "SQUAD");
		order("склад", "SQUAD");
		order("ми били магів", "-");
		order("давайте вб'ємо тих лучників", "-");
		order("Магнусе, ти головний", "CHIEF Magnus");
		order("Селено, тягни", "PULL Selena");
		// Talk and the orders of the older code stay theirs.
		order("Клер, как дела?", "-");
		order("идите за мной", "-");
		order("атакуем по ассисту Клер", "-");
		order("я убил босса вчера", "-");
		order("давай посидим", "-");
		order("Энни, ты сегодня красивая", "-");
		order("главное не умереть", "-");
		order("Стойте тут", "-");

		for (AiCrewPack.Pack p : AiCrewPack.Pack.values())
		{
			check("people of " + p, true, p.people.contains(p.lead) && (p.people.stream().distinct().count() == p.people.size()) && p.people.stream().allMatch(n -> !AiCrewPack.job(n).isEmpty() && AiCompanion.crew(n) && AiBot.isValidName(n)));
		}
		for (AiCrewPack.Pack p : AiCrewPack.Pack.values())
		{
			check("places of " + p, p.size() >= 5, p.spare != null);
			// The rhythms are the same: a second bard brings nothing but his own weak blow.
			check("one bard in " + p, true, p.places().stream().map(AiCrewPack::calling).filter(c -> (c == 21) || (c == 34)).count() <= 1);
			check("one tank in " + p, true, p.places().stream().filter(n -> AiCrewTactics.part(AiCrewPack.calling(n)) == AiCrewTactics.Part.TANK).count() <= 1);
			if (p.spare != null)
			{
				check("spare of " + p, true, !p.people.contains(p.spare) && (p.places().size() == p.size()) && !AiCrewPack.job(p.spare).isEmpty());
				check("as before with the spare's place, " + p, p.people, p.without(p.spare));
				p.places().forEach(n -> check(n + "'s place in " + p, true, (p.without(n).size() == p.people.size()) && !p.without(n).contains(n) && !AiCrewTactics.plain(facts(0, 25, p.without(n).toArray(new String[0])), p).lead().isEmpty()));
				check("the places fit " + p, true, AiCrewPack.places(p, 0).length() < 4000);
			}
		}
		check("the captain is an archer", "[Magnus, Selena, Kael, Tilda, Claire, Auriel, Stepan, Felicia]", AiCrewPack.Pack.ARCHERS.without("Robin"));
		check("suits", "true true true false false", AiCrewPack.suits(0, 9) + " " + AiCrewPack.suits(7, 9) + " " + AiCrewPack.suits(92, 9) + " " + AiCrewPack.suits(8, 9) + " " + AiCrewPack.suits(10, 9));
		for (AiCrewPack.Member m : AiCrewPack.bench())
		{
			check(m.name() + " has a label in the constructor", false, AiCrewBuild.label(m.name()).isEmpty());
			check(m.name() + " calling", m.base(), AiCareer.baseOf(m.calling()));
			final Object json = AiData.parseJson(AiCrewPack.persona(m));
			check(m.name() + " persona", m.bio() + m.speech(), AiData.getString(json, "bio", "") + AiData.getString(json, "speech", ""));
		}
		order("збери міні-пак лучників", "SQUAD 7 ARCHERS");
		order("створи фул-пак магів", "SQUAD 9 MAGES");
		order("міні-пак", "SQUAD 7");
		order("створити пак", "SQUAD");
		order("пограємо соло з бафером", "SQUAD 2 BUFF");
		order("удвох з хілом", "SQUAD 2 HEAL");
		order("збираємо пак з гномом", "SQUAD CRAFT");
		order("хочу пак варк із вовком", "SQUAD WOLF");
		order("бий вовка", "-");
		check("find mini", "ARCHERS7", AiCrewPack.find(AiCrewPack.Kind.ARCHERS, 7));
		check("find full", "MAGES", AiCrewPack.find(AiCrewPack.Kind.MAGES, 0));
		check("find the nearest", "CRAFT5", AiCrewPack.find(AiCrewPack.Kind.CRAFT, 9));
		check("sizes", "[2, 3, 5, 7, 9]", java.util.Arrays.stream(AiCrewPack.Pack.values()).map(AiCrewPack.Pack::size).distinct().sorted().toList());

		constructor();
		wolves();
		quests();

		check("nobody takes", -1, AiCrewGear.taker(new long[]
		{
			0,
			0
		}));
		check("the captain first", 0, AiCrewGear.taker(new long[]
		{
			1,
			900
		}));
		check("the neediest", 2, AiCrewGear.taker(new long[]
		{
			0,
			5,
			9,
			9
		}));
		final long grade = 1_000_000_000L;
		final AiCrewGear.Ware bow = new AiCrewGear.Ware(1, "weapon", grade + 700, 1000);
		final AiCrewGear.Ware top = new AiCrewGear.Ware(2, "weapon", grade + 900, 5000);
		final AiCrewGear.Ware shirt = new AiCrewGear.Ware(3, "chest", 50, 300);
		final List<AiCrewGear.Ware> shop = List.of(bow, top, shirt);
		final long[] worn = new long[AiBrain.SLOTS.length];
		final long[] prices = new long[worn.length];
		worn[0] = 600;
		prices[0] = 100;
		check("dream", bow, AiCrewGear.dream(shop, worn[0]));
		final AiHenna.Dyes weak = new AiHenna.Dyes(46, List.of(1, 1, 2));
		final AiHenna.Dyes full = new AiHenna.Dyes(56, List.of(3, 4, 5));
		final List<AiHenna.Dyes> dyes = List.of(weak, full);
		check("no symbols yet", null, AiHenna.next(dyes, 45, List.of()));
		check("the first symbols", weak, AiHenna.next(dyes, 46, List.of()));
		check("drawn already", null, AiHenna.next(dyes, 55, List.of(2, 1, 1)));
		check("stronger symbols", full, AiHenna.next(dyes, 56, List.of(2, 1, 1)));
		check("stronger than the level", null, AiHenna.next(dyes, 46, List.of(5, 4, 3)));
		check("the captain's own symbols", null, AiHenna.next(dyes, 60, List.of(9)));
		check("the weapon first", bow, AiCrewGear.pick(shop, worn, prices, 1200));
		check("the best he can pay", top, AiCrewGear.pick(shop, worn, prices, 6000));
		check("saves for the weapon", null, AiCrewGear.pick(shop, worn, prices, 900));
		check("too far to save", null, AiCrewGear.pick(shop, worn, prices, 200));
		worn[0] = grade + 700;
		prices[0] = 1000;
		check("the body then", shirt, AiCrewGear.pick(shop, worn, prices, 800));
		prices[0] = 4000;
		worn[1] = 60;
		check("no small steps", null, AiCrewGear.pick(shop, worn, prices, 9000));
		check("title", "Магнус", AiCompanion.title("Magnus"));
		check("crowd", "2 3 4 5", AiCrewPack.crowd(10, AiCrew.Stance.NORMAL) + " " + AiCrewPack.crowd(20, AiCrew.Stance.NORMAL) + " " + AiCrewPack.crowd(45, AiCrew.Stance.NORMAL) + " " + AiCrewPack.crowd(45, AiCrew.Stance.HARD));
		check("tired careful", true, AiCrew.tired(AiCrew.Stance.CAREFUL, 0.65, false));
		check("tired hard", false, AiCrew.tired(AiCrew.Stance.HARD, 0.4, true));
		check("tired usual", true, AiCrew.tired(AiCrew.Stance.NORMAL, 0.4, true));
		check("percent", 50, AiCrewLife.percent(1, 11, 6));
		check("percent back", 0, AiCrewLife.percent(5, 10, 4));
		check("top", "[b=3, a=1]", AiCrewLife.top(Map.of("a", 1, "b", 3)));

		final AiCrewLife.Book book = new AiCrewLife.Book();
		book.kills.put("Echo", 7);
		book.saves.put("Annie", 2);
		book.goal = "ADENA";
		book.goalTitle = "500 адени на \"Лук\"";
		book.goalTo = 500;
		book.half = true;
		book.pack = "ARCHERS";
		book.people = List.of("Torak", "Annie");
		book.wolves.put("Annie", "QUEST");
		book.quests.put("Claire", new AiCrewQuest.Trip(104, List.of("Torak", "Annie")).text());
		final AiCrewLife.Book read = AiCrewLife.parse(AiCrewLife.json(Map.of("echo", book))).get("echo");
		check("file", "ARCHERS 7 2 500 адени на \"Лук\" 500 true", read.pack + " " + read.kills.get("Echo") + " " + read.saves.get("Annie") + " " + read.goalTitle + " " + read.goalTo + " " + read.half);
		check("file of the constructor", "[Torak, Annie] {Annie=QUEST}", read.people + " " + read.wolves);
		check("file of the quests", "Trip[id=104, helpers=[Torak, Annie]]", AiCrewQuest.Trip.of(read.quests.get("Claire")));

		final List<AiData.Zone> zones = List.of(zone(1, "here", 0, 5), zone(2, "near", 3000, 5), zone(3, "strong", 6000, 7), zone(4, "mid", 9000, 5), zone(5, "far", 90000, 6), zone(6, "high", 4000, 30));
		check("places", "[near, strong, far]", AiCrewTrip.choose(zones, 5, 0, 0).stream().map(AiData.Zone::name).toList());
		check("no weak places", "[strong]", AiCrewTrip.choose(List.of(new AiData.Zone(1, "weak", 3000, 0, 0, 500, 4, 9, 9, 0, 0, "", null), zone(2, "strong", 6000, 10)), 10, 0, 0).stream().map(AiData.Zone::name).toList());
		check("wrapped", "Кэп, \"да\"!", AiLlm.cleanup("{\"say\": \"Кэп, \\\"да\\\"!\"}"));
		check("wrapped, cut off", "Эй, народ", AiLlm.cleanup("{\"say\":\"Эй, народ"));
		check("next field", "Ну что, идём?", AiLlm.cleanup("Ну что, идём?\", \"think\": \""));
		check("wrapped, next field", "Идём", AiLlm.cleanup("{\"say\": \"Идём\", \"think\": \"да\"}"));
		check("next field, cut off", "ты рядом!", AiLlm.cleanup("ты рядом!\",\"t"));
		check("plain", "Привет {всем}", AiLlm.cleanup("Привет {всем}"));
		System.out.println(_bad == 0 ? "CREW ORDERS OK" : "CREW ORDERS: " + _bad + " BAD");
		System.exit(_bad == 0 ? 0 : 1);
	}

	private static List<AiCrewTactics.Fact> facts(int captain, int level, String... people)
	{
		final List<AiCrewTactics.Fact> out = new java.util.ArrayList<>();
		out.add(new AiCrewTactics.Fact("Echo", captain, level, AiCrewTactics.part(captain), false, true));
		java.util.Arrays.stream(people).forEach(n -> out.add(AiCrewTactics.fact(n, level)));
		return out;
	}

	private static AiCrewTactics.Fact wolf(String name, int level)
	{
		final AiCrewTactics.Fact f = AiCrewTactics.fact(name, level);
		return new AiCrewTactics.Fact(name, f.calling(), level, f.part(), true, false);
	}

	private static String brief(AiCrewTactics.Tactic t)
	{
		return t.lead() + " " + t.opening() + " " + t.pace() + " " + t.level();
	}

	private static void constructor()
	{
		check("all 31 second professions", 31L, AiCrewBuild.all().stream().map(AiCrewPack::calling).distinct().count());
		check("parts", "TANK SONG DANCE BUFF HEAL MANA WARCRY MELEE", AiCrewTactics.part(90) + " " + AiCrewTactics.part(100) + " " + AiCrewTactics.part(107) + " " + AiCrewTactics.part(98) + " " + AiCrewTactics.part(97) + " " + AiCrewTactics.part(29) + " " + AiCrewTactics.part(50) + " " + AiCrewTactics.part(0));
		check("a ready one", "WOLF", AiCrewBuild.ready(List.of("Lilith", "Torak")));
		check("an own one", null, AiCrewBuild.ready(List.of("Torak", "Annie", "Claire", "Stepan")));
		check("lacks", "[немає лікаря, немає танка]", AiCrewTactics.lacks(facts(0, 1, "Urgash", "Akane", "Claire", "Annie")));
		check("little damage", "[мало удару]", AiCrewTactics.lacks(facts(10, 1, "Magnus", "Stepan", "Elenia", "Auriel", "Annie")));
		check("balanced", "[]", AiCrewTactics.lacks(facts(0, 1, "Magnus", "Stepan", "Auriel", "Urgash")));
		final String html = AiCrewBuild.html(List.of("Magnus", "Stepan"), List.of("мало удару"));
		check("the window fits: " + html.length(), true, html.length() < 8000);

		// The ready packs keep their manner, the new ones get theirs from the people.
		for (AiCrewPack.Pack p : AiCrewPack.Pack.values())
		{
			check("lead of " + p, p.lead, AiCrewTactics.plain(facts(0, 25, p.people.toArray(new String[0])), p).lead());
		}
		check("archers", "Magnus FRONT NORMAL 0", brief(AiCrewTactics.plain(facts(0, 25, "Magnus", "Robin", "Selena", "Kael", "Auriel", "Stepan"), AiCrewPack.Pack.ARCHERS7)));
		check("crowd farm", "Ilmar CROWD NORMAL 0", brief(AiCrewTactics.plain(facts(0, 25, "Ilmar", "Leon", "Urgash", "Tilda", "Auriel", "Stepan"), AiCrewPack.Pack.AOE7)));
		check("no healer", "Urgash TOGETHER CAREFUL -2", brief(AiCrewTactics.plain(facts(0, 25, "Urgash", "Claire", "Annie"), null)));
		final List<AiCrewTactics.Fact> pack = facts(0, 25);
		pack.addAll(List.of(wolf("Torak", 25), wolf("Annie", 25), wolf("Claire", 25), wolf("Stepan", 25)));
		final AiCrewTactics.Tactic plain = AiCrewTactics.plain(pack, null);
		check("everybody with a wolf", "Torak PETS NORMAL 0", brief(plain));
		check("the sign knows the wolves", false, AiCrewTactics.sign(pack).equals(AiCrewTactics.sign(facts(0, 25, "Torak", "Annie", "Claire", "Stepan"))));
		check("the sign knows the age", false, AiCrewTactics.sign(facts(0, 19, "Torak")).equals(AiCrewTactics.sign(facts(0, 20, "Torak"))));
		check("the order of the people is nothing", true, AiCrewTactics.sign(facts(0, 25, "Torak", "Annie")).equals(AiCrewTactics.sign(facts(0, 26, "Annie", "Torak"))));

		// The model is not trusted.
		final String wild = "{\"name\": \"<b>Зграя</b>\", \"tactic\": \"Вовки вперед, люди за ними.\", \"lead\": \"Gandalf\", \"opening\": \"CROWD\", \"crowd\": 99, \"pace\": \"CRAZY\", \"strength\": 50, \"care\": \"\", \"roles\": [{\"who\": \"Annie\", \"task\": \"співає\"}, {\"who\": \"Gandalf\", \"task\": \"чаклує\"}]}";
		final AiCrewTactics.Tactic t = AiCrewTactics.clean(AiData.parseJson(wild), pack, plain);
		check("clean", "Torak PETS NORMAL 2 bЗграя/b", brief(t) + " " + t.name());
		check("clean roles", "співає 4", t.roles().get("Annie") + " " + t.roles().size());
		check("no strong ones without a healer", 0, AiCrewTactics.clean(AiData.parseJson("{\"strength\": 2}"), facts(0, 25, "Urgash", "Claire"), plain).level());
		check("no words - not written", false, AiCrewTactics.clean(AiData.parseJson("{}"), pack, plain).ai());
		final Map<String, AiCrewTactics.Tactic> kept = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<>(Map.of("a/1", t)));
		check("the file of the tactics", t, AiCrewTactics.read(AiData.get(AiData.parseJson(AiCrewTactics.json(kept)), "a/1")));
		check("the request names everybody", true, List.of("Torak", "Annie", "Claire", "Stepan", "Echo").stream().allMatch(AiCrewTactics.request(pack, plain, "луки чекають", t)::contains));

		order("тактика", "TACTIC");
		order("яка у нас тактика?", "TACTIC");
		order("тактика: вовки йдуть першими", "TACTIC тактика: вовки йдуть першими");
		order("збираємо пак на крити", "SQUAD QUEEN");
		check("queen 9", "QUEEN", AiCrewPack.find(AiCrewPack.Kind.QUEEN, 9));
	}

	private static void wolves()
	{
		order("Клер, іди зроби собі вовка, тобі буде прикольно", "WOLF Claire");
		order("Степане, иди сделай себе волка", "WOLF Stepan");
		order("Энни, сходи на квест за волком", "WOLF Annie");
		order("зробіть собі всі вовків", "WOLF");
		order("Клер, повертайся, вовк почекає", "WOLF_OFF Claire");
		order("Клер, Степане, ідіть пройдіть профу", "PROF Claire Claire,Stepan");
		order("так хлопці, Магнус і Степан, йдіть зробіть собі профу", "PROF Magnus Magnus,Stepan");
		order("Энни, иди пройди профессию", "PROF Annie Annie");
		order("всі йдіть пройдіть профу", "PROF");
		order("так, хлопці, ти і ти, йдіть пройдіть профу", "PROF ");
		order("Клер, повертайся, профа почекає", "PROF_OFF Claire Claire");
		order("Клер, коли в тебе профа?", "-");
		order("мені ще профу проходити", "-");
		check("chip in", "[30, 60] null [0, 0, 7]", java.util.Arrays.toString(AiCrewProf.shares(90, new long[] { 100, 200 })) + " " + java.util.Arrays.toString(AiCrewProf.shares(90, new long[] { 50, 39 })) + " " + java.util.Arrays.toString(AiCrewProf.shares(7, new long[] { 0, 0, 7 })));
		check("nobody gives more than he has", 100L, java.util.Arrays.stream(AiCrewProf.shares(100, new long[] { 33, 33, 34 })).sum());
		order("Магнусе, тягни вовка", "PULL Magnus");
		order("Торак, як там твій вовк?", "-");
		order("бийте вовків", "-");
		check("leave", "true true false false null null", AiCrewWolf.leave("Так, іди") + " " + AiCrewWolf.leave("Окей, Торак!") + " " + AiCrewWolf.leave("ні, потім") + " " + AiCrewWolf.leave("не іди") + " " + AiCrewWolf.leave("Обережно") + " " + AiCrewWolf.leave("куди йдемо, давай подумаємо?"));
		order("у мене був вовк", "-");
		final Map<Integer, Integer> bag = new java.util.HashMap<>();
		check("the lists handed in, nobody asked", 3, AiCrewWolf.stage(id -> bag.getOrDefault(id, 0), 0));
		bag.put(3419, 1);
		bag.put(3424, 49);
		check("hunts", 1, AiCrewWolf.stage(id -> bag.getOrDefault(id, 0), 0));
		bag.put(3424, 50);
		check("carries", 2, AiCrewWolf.stage(id -> bag.getOrDefault(id, 0), 0));
		bag.clear();
		check("the friends, then the exam", "4 5 6 3", AiCrewWolf.stage(id -> 0, 1) + " " + AiCrewWolf.stage(id -> 0, 3) + " " + AiCrewWolf.stage(id -> 0, 7) + " " + AiCrewWolf.stage(id -> 0, 6));
	}

	private static void quests()
	{
		order("Клер, іди зроби квест 104", "QUEST Claire 104");
		order("Клер, іди зроби квест на соски", "QUEST Claire -1");
		order("Степане, сходи сделай задание", "QUEST Stepan");
		order("Клер і Степане, зробіть квест 104 для Степана", "QUEST Stepan 104 Claire");
		order("Магнусе, допоможи Степану з квестом 101", "QUEST Stepan 101 Magnus");
		order("відправ бафера і ДДшника, щоб зробили баферу квест", "QUEST @BUFF @HIT");
		order("отправь хила с танком сделать квест 158", "QUEST @HEAL 158 @TANK");
		order("Клер, повертайся, квест почекає", "QUEST_OFF Claire");
		order("Степане і Клер, повертайтесь, квест почекає", "QUEST_OFF Stepan,Claire");
		order("бафере, повертайся, квест почекає", "QUEST_OFF @BUFF");
		order("допоможи Степану з квестом 104, Торак", "QUEST Stepan 104 Torak");
		order("Клер, помоги мне с квестом 104", "-");
		order("Клер, давай разом робити квест 104", "-");
		order("Степан, дякую за квест", "-");
		order("Клер, квест здали, молодець", "-");
		order("Клер, за квест дали 500 адени", "-");
		order("Клер, по квесту осталось 10 мобов", "-");
		order("Клер, не забудь про квест", "-");
		order("Ну все, квест здав, йдемо назад", "-");
		order("всі повертайтесь, квест почекає", "QUEST_OFF");
		order("Клер, підемо зі мною зробимо квест", "-");
		order("Клер, який у тебе квест?", "-");
		order("мені треба зробити квест", "-");
		order("Клер, пройди квест на профу", "PROF Claire Claire");
		check("the quest is named", "true true true false false false", AiCrewWords.titled("Клер, зроби квест Spirit of Mirrors") + " " + AiCrewWords.titled("Клер, іди зроби квест про дзеркала") + " " + AiCrewWords.titled("Торак, допоможи Степану з квестом духи дзеркал") + " " + AiCrewWords.titled("Клер, іди зроби квест") + " " + AiCrewWords.titled("Торак, допоможи Степану з квестом") + " " + AiCrewWords.titled("відправ бафера і ДДшника, щоб зробили баферу квест"));
		order("Клер, зроби квест Spirit of Mirrors", "QUEST Claire");
		order("Торак, допоможи Степану з квестом духи дзеркал", "QUEST Stepan Torak");
		check("trades", "true true false true", AiCrewQuest.trade("@BUFF", AiCrewTactics.Part.WARCRY) + " " + AiCrewQuest.trade("@HIT", AiCrewTactics.Part.BOW) + " " + AiCrewQuest.trade("@HIT", AiCrewTactics.Part.HEAL) + " " + AiCrewQuest.trade("@HEAL", AiCrewTactics.Part.MANA));
		check("whose kill", "true true false false false false false", AiCrewQuest.shared(257) + " " + AiCrewQuest.shared(101) + " " + AiCrewQuest.shared(70) + " " + AiCrewQuest.shared(100) + " " + AiCrewQuest.shared(508) + " " + AiCrewQuest.shared(604) + " " + AiCrewQuest.shared(-1));
		check("a kill that costs something is the killer's own", "false false true true false", AiCrewQuest.shared(415) + " " + AiCrewQuest.shared(334) + " " + AiCrewQuest.risky(420, 20589) + " " + AiCrewQuest.risky(224, 27090) + " " + AiCrewQuest.risky(420, 20600));
		final java.util.Set<String> page = new java.util.LinkedHashSet<>(List.of("a", "b", "c"));
		check("his click, what moves, the first", "c b a null", AiCrewQuest.choose(page, java.util.Set.of(), "c", java.util.Set.of("b")) + " " + AiCrewQuest.choose(page, java.util.Set.of(), "x", java.util.Set.of("b")) + " " + AiCrewQuest.choose(page, java.util.Set.of("b"), null, java.util.Set.of("b")) + " " + AiCrewQuest.choose(page, page, null, java.util.Set.of()));
	}

	/** He says it once, adds what they missed, and next time the first words are enough. */
	private static void lessons()
	{
		final String me = "Tester";
		final AiCrewBuff.Order run = AiCrewBuff.next(me, null, "WIND_WALK", 0);
		final AiCrewBuff.Order more = AiCrewBuff.next(me, run, "+BERSERKER", 0);
		check("an addition is a lesson, the same again is none", "true false", AiCrewBuff.learns(run, more, "+BERSERKER") + " " + AiCrewBuff.learns(more, AiCrewBuff.next(me, more, "+BERSERKER", 0), "+BERSERKER"));
		AiCrewLessons.put(me, more.base(), AiCrewLessons.key(more.only()));
		check("the tank provokes before he is overtaken", "true false", AiCrewRaid.slips(71301, 68223) + " " + AiCrewRaid.slips(80000, 68223));
		check("a hurt servitor leaves, comes back healed", "true false true false true", AiPet.leaves(false, 49, false) + " " + AiPet.leaves(false, 60, false) + " " + AiPet.leaves(true, 60, false) + " " + AiPet.leaves(true, 85, false) + " " + AiPet.leaves(false, 70, true));
		final AiWorth.Role shoot = AiWorth.role("ARCHER", false, false), hold = AiWorth.role("TANK", false, true), heal = AiWorth.role("HEALER", true, false);
		org.l2jmobius.gameserver.config.PlayerConfig.MAX_PATK_SPEED = 1500;
		org.l2jmobius.gameserver.config.PlayerConfig.MAX_MATK_SPEED = 1999;
		org.l2jmobius.gameserver.config.PlayerConfig.MAX_PCRIT_RATE = 500;
		org.l2jmobius.gameserver.config.PlayerConfig.MAX_MCRIT_RATE = 200;
		final AiWorth.Numbers now = worth(400, 300, 400), sharp = worth(480, 300, 400), thick = worth(400, 300, 480), quick = worth(400, 360, 400);
		check("a stronger bow is worth it to the archer, hardly to the healer", "true false", (AiWorth.worth(shoot, sharp, 46) > (AiWorth.worth(shoot, now, 46) * AiWorth.edge(shoot, true, false))) + " " + (AiWorth.worth(heal, sharp, 46) > AiWorth.worth(heal, now, 46)));
		check("armor means more to the tank, casting speed to the healer", "true true", ((AiWorth.worth(hold, thick, 46) / AiWorth.worth(hold, now, 46)) > (AiWorth.worth(shoot, thick, 46) / AiWorth.worth(shoot, now, 46))) + " " + (AiWorth.worth(heal, quick, 46) > AiWorth.worth(heal, now, 46)));
		check("a set is not broken for a trifle", true, AiWorth.edge(hold, false, true) > AiWorth.edge(hold, false, false));
		final long g = 1_000_000_000L;
		check("nobody buys what is weaker than the worn one, and still wants the better", (g + 50) + " " + (g + 10) + " " + (g + 10) + " " + ((2 * g) + 5), AiWorth.lift(g + 10, List.of(g + 50, g + 90), g + 70) + " " + AiWorth.lift(g + 10, List.of((2 * g) + 5), (2 * g) + 9) + " " + AiWorth.lift(g + 10, List.of(), Long.MAX_VALUE) + " " + AiWorth.lift(g + 10, List.of((2 * g) + 5), Long.MAX_VALUE));
		final AiCrewWish.Prize a = new AiCrewWish.Prize("Bow", 13, "ти", 5), b = new AiCrewWish.Prize("Bow", 13, "Робін", 8), rare = new AiCrewWish.Prize("Ring", 0.2, "ти", 50), none = new AiCrewWish.Prize("Robe", 20, "ти", 0);
		check("what a boss drops - to whom it helps most", "[Bow 13% - Робін +8%]", AiCrewWish.best(List.of(a, b, rare, none)).stream().map(AiCrewWish.Prize::text).toList());
		final AiCrewOdds.Sample lost = new AiCrewOdds.Sample(0, 230_000, 2600, 900), lostNow = new AiCrewOdds.Sample(40_000, 200_000, 2000, 700);
		check("the lost fight at Cletu is seen as lost, the won one as won", "LOSE WIN LOSE", AiCrewOdds.verdict(AiCrewOdds.need(lost, lostNow), AiCrewOdds.left(2600, 2000, 40_000), true) + " " + AiCrewOdds.verdict(80, 400, true) + " " + AiCrewOdds.verdict(80, 400, false));
		check("dry archers take longer", "20 35", (int) AiCrewOdds.need(new AiCrewOdds.Sample(0, 3000, 0, 9000), new AiCrewOdds.Sample(10_000, 2000, 0, 8900)) + " " + (int) AiCrewOdds.need(new AiCrewOdds.Sample(0, 3000, 0, 200), new AiCrewOdds.Sample(10_000, 2000, 0, 100)));
		check("out of mana is not 'the buffs are done'", "true false true", AiCrewReady.noMana(18, .15) + " " + AiCrewReady.noMana(25, .15) + " " + AiCrewReady.noMana(62, .6));
		check("next time both, 'only' is only", "[WIND_WALK, BERSERKER] [WIND_WALK]", AiCrewBuff.next(me, null, "WIND_WALK", 0).only() + " " + AiCrewBuff.next(me, null, "=WIND_WALK", 0).only());
		check("the keyboard", "фул баф фул баф баф", AiCrewWords.layout("фул ,fa") + " " + AiCrewWords.layout("aek ,fa") + " " + AiCrewWords.layout("баф"));
		check("the voice", "фул баф|фул баф|фул баф|фул баф|Дай фул баф|Дай фул баф всім|го|фулпак", String.join("|", java.util.stream.Stream.of("Фулба", "Full Ball", "Full bar", "Full buff", "Дай футбол", "Дай фулл бафф всім", "Go!", "фулпак").map(AiVoice::misheard).toList()));
		check("the line before a boss", "-450 -370 0 110 | 110 -110 220 | -110 0 110", AiCrewRaid.depth(true, true, false) + " " + AiCrewRaid.depth(false, true, false) + " " + AiCrewRaid.depth(false, false, false) + " " + AiCrewRaid.depth(false, false, true) + " | " + AiCrewRaid.side(0, 3, true) + " " + AiCrewRaid.side(1, 3, true) + " " + AiCrewRaid.side(2, 3, true) + " | " + AiCrewRaid.side(0, 3, false) + " " + AiCrewRaid.side(1, 3, false) + " " + AiCrewRaid.side(2, 3, false));
		check("over everything", "true [BERSERKER] false", AiCrewBuff.next(me, AiCrewBuff.next(me, null, null, 0), "+BERSERKER", 0).full() + " " + AiCrewBuff.next(me, AiCrewBuff.next(me, null, null, 0), "+BERSERKER", 0).only() + " " + run.full());
		check("only", "=WIND_WALK,BERSERKER,SONG_WIND", AiCrewLessons.parse(me, "лише на біг").what());
		check("forget the last", "WIND_WALK null", AiCrewLessons.forget(me, "забудь", System.currentTimeMillis()) + " " + AiCrewLessons.get(me, "WIND_WALK"));
		check("nothing to forget", "null null", AiCrewLessons.forget(me, "забудь", System.currentTimeMillis()) + " " + AiCrewLessons.forget(me, "Клер, не забудь про квест", 0));
		for (String said : List.of("Запам'ятай: розгін — це біг, берс і мана", "запомни разгон это бег берс и мана", "Каель, запам'ятай, розгін - біг, берс і мана"))
		{
			final String[] l = AiCrewLessons.taught(said);
			check(said, "WIND_WALK,BERSERKER,SONG_WIND,BLESSED_SOUL", l == null ? null : l[1]);
			AiCrewLessons.put(me, l[0], l[1]);
		}
		check("no lesson", "null null null", AiCrewLessons.taught("запам'ятай: стоп — це біг") + " " + AiCrewLessons.taught("запам'ятай: завтра — це п'ятниця") + " " + AiCrewLessons.taught("запам'ятай це місце"));
		for (String said : List.of("дай розгін", "всім розгон, будь ласка", "бафніть розгін"))
		{
			final AiCrewWords.Order o = AiCrewLessons.parse(me, said.replace("розгон", "розгін"));
			check(said, "BUFF WIND_WALK,BLESSED_SOUL,BERSERKER,SONG_WIND", o == null ? "-" : o.cmd() + " " + o.what());
		}
		check("his word elsewhere", "null", String.valueOf(AiCrewLessons.parse(me, "який був гарний розгін на трасі")));
		check("forget by name", "розгін", AiCrewLessons.forget(me, "забудь про розгін", 0));
		for (String said : List.of("запам'ятай, коли я кажу розгін, то це біг і берс", "запам'ятай коли кажу розгін це біг", "запам'ятай слово розгін це біг", "запомни розгін это значит бег и берс", "розгін, запомни: розгін - бег"))
		{
			final String[] l = AiCrewLessons.taught(said);
			check(said, "розгін WIND_WALK,BERSERKER,SONG_WIND", l == null ? null : l[0] + " " + l[1]);
		}
		for (String said : List.of("запам'ятай розгін це повний баф", "запомни розгін это полный баф"))
		{
			final String[] l = AiCrewLessons.taught(said);
			check(said, "розгін||", l == null ? null : String.join("|", l));
		}
		check("every buff of a list", "бойовий режим|HASTE,P_ATK,FOCUS,DEATH_WHISPER| по бойовому|VAMPIRIC,FOCUS,DEATH_WHISPER,BERSERKER|чіпси", String.join("|", AiCrewLessons.taught("запам'ятай бойовий режим це атака, крит і швидкість атаки")) + " " + String.join("|", AiCrewLessons.taught("запам'ятай: по-бойовому — це крит, вампірик, чіпси, берс")));
		check("not to be taught", "null null", AiCrewLessons.taught("запам'ятай баф це біг") + " " + AiCrewLessons.taught("запам'ятай клер це мана"));
		AiCrewLessons.put(me, "розгін", "WIND_WALK");
		check("with others", "+WIND_WALK =WIND_WALK WIND_WALK,BLESSED_SOUL =BERSERKER", AiCrewLessons.parse(me, "ще розгін").what() + " " + AiCrewLessons.parse(me, "тільки розгін").what() + " " + AiCrewLessons.parse(me, "дай розгін і ману").what() + " " + AiCrewLessons.parse(me, "лише берс").what());
		check("do not forget", "null null null розгін", AiCrewLessons.forget(me, "Не забудьте розгін!", 0) + " " + AiCrewLessons.forget(me, "не забудь", System.currentTimeMillis()) + " " + AiCrewLessons.forget(me, "не забудь баф на біг", 0) + " " + AiCrewLessons.forget(me, "забудь слово розгін", 0));
		check("a buff nobody knows here goes to the model", "true false false", AiCrewWords.vague(AiCrewWords.parse("бафніть грейтер шилд"), "бафніть грейтер шилд") + " " + AiCrewWords.vague(AiCrewWords.parse("дайте фул баф, пацани"), "дайте фул баф, пацани") + " " + AiCrewWords.vague(AiCrewWords.parse("баф всім"), "баф всім"));
		AiCrewLessons.put(me, "SHIELD", "HASTE,SHIELD");
		AiCrewLessons.put(me, "SHIELD", "HASTE,FOCUS,SHIELD");
		check("one word takes back the whole lesson", "SHIELD null", AiCrewLessons.forget(me, "забудь", System.currentTimeMillis()) + " " + AiCrewLessons.get(me, "SHIELD"));
		check("let's go", "true true true false false false", AiCrewWords.start("го") + " " + AiCrewWords.start("Ну все, погнали!") + " " + AiCrewWords.start("валимо його") + " " + AiCrewWords.start("го в Гіран") + " " + AiCrewWords.start("го?") + " " + AiCrewWords.start("вперед не йдіть"));
		for (String s : List.of("Починаємо бити РБ", "Начинаем бить РБ", "Погнали, валимо боса!", "бий РБ", "давай починай", "Б'ємо РБ", "все, починаємо"))
		{
			check("start: " + s, "true false", AiCrewWords.start(s) + " " + AiCrewWords.prepare(s));
		}
		check("blows by a boss: only the last one", "false true", AiBattleThrift.blows(9000, 500) + " " + AiBattleThrift.blows(400, 500));
		check("the room to a boss", "-150.0 100.0", AiCrewRaid.room(300, 450) + " " + AiCrewRaid.room(900, 450));
		check("how sure Jev has to be", "true false true false", AiCrewEar.sure(new AiBattleJev.Choice("START", 0.54)) + " " + AiCrewEar.sure(new AiBattleJev.Choice("RETREAT", 0.54)) + " " + AiCrewEar.sure(new AiBattleJev.Choice("RETREAT", 0.9)) + " " + AiCrewEar.sure(null));
		for (String s : List.of("Готуємся до атаки, до РБ", "Готуємось до бою", "готовимся к РБ", "Приготувались!", "бойове построєніє", "Пацани, стаємо в стрій", "підготовка до РБ"))
		{
			check("get ready: " + s, "false true", AiCrewWords.start(s) + " " + AiCrewWords.prepare(s));
		}
		for (String s : List.of("не починаємо", "не готуємось", "всі його", "готуємось?", "бити чи не бити", "готуйте баф", "РБ", "всі на рб"))
		{
			check("neither: " + s, "false false", AiCrewWords.start(s) + " " + AiCrewWords.prepare(s));
		}
		check("the model", "+WIND_WALK,BERSERKER|null||null", String.join("|", java.util.stream.Stream.of("{\"buff\":true,\"full\":false,\"add\":true,\"slots\":[\"WIND_WALK\",\"BERSERKER\",\"NONSENSE\"]}", "{\"buff\":false,\"full\":true,\"add\":false,\"slots\":[]}", "{\"buff\":true,\"full\":true,\"add\":false,\"slots\":[]}", "{\"buff\":true,\"full\":false,\"add\":false,\"slots\":[]}").map(j -> String.valueOf(AiCrewLessons.read(AiData.parseJson(j)))).toList()));
		check("whom to ask", "true false true false", AiCrewWords.buffish("накиньте баф для забігу", false) + " " + AiCrewWords.buffish("і політ теж", false) + " " + AiCrewWords.buffish("і політ теж", true) + " " + AiCrewWords.buffish("клер привіт", true));
	}

	private static AiData.Zone zone(int id, String name, int x, int level)
	{
		return new AiData.Zone(id, name, x, 0, 0, 500, level - 1, level + 1, level, 0, 0, "", null);
	}
}
