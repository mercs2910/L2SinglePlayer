package org.l2jmobius.gameserver.aibots;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;
import org.l2jmobius.commons.network.buffer.WriteBuffer;
import org.l2jmobius.commons.network.pool.ResourcePool;
import org.l2jmobius.gameserver.aibots.AiBattleJev.State;
import org.l2jmobius.gameserver.aibots.AiBattleRules.Tactic;

/** Only run from a disposable working directory. All network tests are loopback only. */
public final class BattleTest
{
	private static int checks;
	private static final long NOW = System.currentTimeMillis();
	private static final String RESPONSE = """
		{"model":"typesafe/jev-1.16-20261216","answers":{"tactic":{"type":"choice","choice":"INTERCEPT",
		"confidence":0.87,"probabilities":{"INTERCEPT":0.92}}},"usage":{"input_tokens":487,"output_tokens":66,"cost":1.0227e-5}}
		""";
	private static final State PULL = new State(9, 5, 4, 2, 70, 70, 3, 3, true, 3, 0, 0, false, 3, 1, 80, 70);
	private static final State SECOND = new State(9, 3, 2, 2, 70, 70, 3, 3, true, 3, 0, 0, false, 3, 0, 80, 70);

	private static void check(boolean pass, String message)
	{
		checks++;
		if (!pass) throw new AssertionError(message);
	}

	private static ByteBuffer petTail(AiPartyPets.Snapshot pet)
	{
		var out = new WriteBuffer(new ResourcePool(), AiPartyPets.class);
		try
		{
			AiPartyPets.writeTail(out, pet);
			out.mark();
			var data = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
			check(data.getInt() == 0x31544550, "PET1 marker");
			return data;
		}
		finally { out.releaseResources(); }
	}

	private static void partyPets()
	{
		// Same fixture as the Rust party_pet_tail_is_optional_and_uses_party_spelled_effects test.
		var servitor = petTail(new AiPartyPets.Snapshot(550, 1, 13016, "Кіт", 42,
			150, 900, 201, 700, List.of(new AiPartyPets.Effect(1204, 2, 180))));
		check(servitor.getInt() == 550 && servitor.getInt() == 1 && servitor.getInt() == 13016, "servitor identity");
		for (char c : "Кіт\0".toCharArray()) check(servitor.getChar() == c, "pet name in UTF-16LE");
		for (int value : new int[]{42, 150, 900, 201, 700, 1, 1204})
			check(servitor.getInt() == value, "pet level, health, mana and skill");
		check(servitor.getShort() == 2 && servitor.getInt() == 180 && !servitor.hasRemaining(), "PartySpelled rank and time");
		var pet = petTail(new AiPartyPets.Snapshot(551, 2, 12077, "", 21, 0, 71, 0, 22, List.of()));
		check(pet.getInt() == 551 && pet.getInt() == 2 && pet.getInt(pet.limit() - 4) == 0, "pet with no effects");
		var removed = petTail(null);
		check(removed.getInt() == 0 && !removed.hasRemaining(), "dismissal only sends a zero object id");
	}

	private static void policy()
	{
		check(AiBattleRules.budget(0, true, false, 1) == 0, "immunity");
		check(AiBattleRules.budget(7.9, true, false, 1) == 0, "weak control");
		check(AiBattleRules.budget(14, true, false, 1) == 1, "one attempt");
		check(AiBattleRules.budget(14, false, false, 1) == 0, "unnecessary attempt");
		check(AiBattleRules.budget(35, true, false, .13) == 0, "heal reserve");
		check(AiBattleRules.budget(45, true, true, 1) == 1, "conserve");
		check(AiBattleRules.budget(95, true, false, 1) == 2, "party ceiling");
		check(!AiBattleRules.retryControl(25, true, true), "avoid repeating the same low-odds skill");
		check(!AiBattleRules.retryControl(25, false, false), "save second cast when safe");
		check(AiBattleRules.retryControl(25, false, true), "alternate controller can still rescue");
		check(AiBattleRules.retryControl(60, true, false), "strong retry");
		check(AiBattleRules.healPriority(57, 4) < AiBattleRules.healPriority(53, 0), "many attacking one");
		check(AiBattleRules.healPriority(23, 0) < AiBattleRules.healPriority(36, 4), "critical ally first");
		check(!AiBattleRules.safeCast(25, 1200, 3600, 90), "no long sleep while surrounded");
		check(AiBattleRules.safeCast(25, 5000, 3600, 90), "time to sleep");
		check(AiBattleRules.safeCast(25, 1300, 700, 75), "quick cast");
		check(AiBattleRules.arrival(520, 120, 100) == 4000, "arrival");
		check(AiBattleRules.worthwhile(false, true, true, false, false, 3400, 900, 6000, false), "root before contact");
		check(!AiBattleRules.worthwhile(false, true, false, false, false, 400, 1100, 6000, false), "late root");
		check(!AiBattleRules.worthwhile(false, true, false, true, false, 3000, 1100, 6000, false), "ranged root");
		check(!AiBattleRules.worthwhile(true, false, true, false, false, 400, 200, 6000, false), "sleep focus");
		check(!AiBattleRules.worthwhile(true, false, false, false, true, 400, 200, 6000, false), "sleep through dot");
		check(AiBattleRules.worthwhile(true, false, false, true, false, 0, 1500, 6000, false), "sleep ranged");
		check(!AiBattleRules.worthwhile(false, true, true, false, false, 2000, 700, 500, false), "target dying");
		check(AiBattleRules.damageScore(1500, 0, 20, 100, 400, false) == 0, "lethal shot underway");
		check(AiBattleRules.damageScore(1000, 50, 10, 60, 500, true) >
			AiBattleRules.damageScore(5000, 50, 52, 60, 500, true), "no waste on low HP");
		check(AiBattleRules.damageScore(1500, 400, 110, 100, 400, false) == 0, "not enough MP");
		check(AiBattleRules.skillPays(600, 1900, 1700, 3100, 9000, 80, false), "stronger skill above half MP");
		check(!AiBattleRules.skillPays(600, 1900, 1700, 3100, 9000, 49, false), "save below half MP");
		check(AiBattleRules.skillPays(600, 1900, 1700, 3100, 9000, 20, true), "rescue spends the reserve");
		check(!AiBattleRules.skillPays(600, 1100, 1700, 3100, 9000, 100, false), "plain arrows are as fast");
		check(AiBattleLead.tired(29, false, 30) && AiBattleLead.tired(49, true, 30), "a tired tank rests from taunting");
		check(!AiBattleLead.tired(30, false, 30) && !AiBattleLead.tired(50, true, 30), "a fresh tank taunts");
		check(AiBattleKnot.middle(new double[][]{{0, 0}, {100, 0}, {900, 0}}) == 1, "the archers gather at the middle one");
		check(AiBattleLoot.collects(true, true, true) && !AiBattleLoot.collects(false, true, true), "the bards collect, the healers stay with the archers");
		check(AiBattleLoot.collects(false, true, false) && !AiBattleLoot.collects(false, false, false), "without a bard the healers collect, an archer never");
		check(AiBattleLead.behind(500, 480) && AiBattleLead.behind(450, 480) && !AiBattleLead.behind(200, 480), "the bards run with the tank, not ahead of him");
		check(AiBattleThrift.spared(50, 1, true), "the healer heals, the buffer keeps his mana");
		check(!AiBattleThrift.spared(35, 1, true) && !AiBattleThrift.spared(50, 2, true) && !AiBattleThrift.spared(80, 0, false), "in an emergency or without a healer the buffer heals");
		var nowhere = java.util.EnumSet.noneOf(AiBattleSet.Local.class);
		var steel = AiBattleSet.Need.of(3, 1, 0, nowhere);
		var magic = AiBattleSet.Need.of(1, 0, 4, nowhere);
		check(!steel.magic() && steel.must().contains(AiBuffs.Slot.DANCE_FURY) && !steel.songs().contains(AiBuffs.Slot.DANCE_MYSTIC)
			&& magic.magic() && magic.must().contains(AiBuffs.Slot.DANCE_MYSTIC) && !magic.songs().contains(AiBuffs.Slot.DANCE_FURY), "songs and dances for the main damage of the party");
		check(!steel.songs().contains(AiBuffs.Slot.DANCE_LIGHT) && AiBattleSet.Need.of(3, 1, 0, java.util.EnumSet.of(AiBattleSet.Local.UNDEAD)).songs().contains(AiBuffs.Slot.DANCE_LIGHT),
			"the dance of light only against the undead");
		for (var need : new AiBattleSet.Need[]{steel, magic, AiBattleSet.Need.of(1, 3, 1, java.util.EnumSet.allOf(AiBattleSet.Local.class))})
			check(need.songs().containsAll(need.must()) && need.songs().size() <= 12 && need.songs().stream().distinct().count() == need.songs().size(), "the songs and dances have a place");
		for (var role : AiBattleSet.Role.values())
		{
			var all = new java.util.ArrayList<>(role.must);
			all.addAll(role.nice);
			check(all.stream().distinct().count() == all.size() && all.size() + role.local.stream().mapToInt(l -> l.ids.length).sum() + AiBattleSet.SPARE <= 24, "the buffs of " + role + " have a place");
			check(all.contains(AiBuffs.Slot.BERSERKER) != (role == AiBattleSet.Role.TANK), "Berserker for everybody but the tank: " + role);
			check(role.must.contains(AiBuffs.Slot.WIND_WALK) && role.must.contains(AiBuffs.Slot.SHIELD), role + " gets speed and defence");
			boolean caster = role == AiBattleSet.Role.NUKER || role == AiBattleSet.Role.HEALER || role == AiBattleSet.Role.SUMMONER;
			check(all.contains(AiBuffs.Slot.ACUMEN) == caster && all.contains(AiBuffs.Slot.P_ATK) != caster, "magic for the mages, strength for the fighters: " + role);
		}
		check(!AiBattleKit.sensible(1430, id -> true, false, false) && !AiBattleKit.sensible(411, id -> true, false, false), "nobody paralyses or hides himself");
		check(AiBattleKit.sensible(99, id -> true, true, false) && !AiBattleKit.sensible(99, id -> true, false, false), "Rapid Shot is for a bow");
		check(!AiBattleKit.sensible(317, id -> true, false, true) && AiBattleKit.sensible(421, id -> true, false, true) && AiBattleKit.sensible(317, id -> true, false, false),
			"the spear of a crowd pack hits the crowd");
		check(AiBattleKit.sensible(282, id -> id != 425, false, false) && !AiBattleKit.sensible(76, id -> id != 425, false, false), "one totem at a time");
		var offer = new AiBattleKit.Offer(AiBattleSet.Role.ARCHER, java.util.List.of(AiBuffs.Slot.HASTE, AiBuffs.Slot.DEATH_WHISPER, AiBuffs.Slot.VICTORY, AiBuffs.Slot.BERSERKER,
			AiBuffs.Slot.P_ATK, AiBuffs.Slot.FOCUS, AiBuffs.Slot.GUIDANCE, AiBuffs.Slot.BLESSED_BODY), java.util.Map.of(77, "Attack Aura", 99, "Rapid Shot", 297, "Duelist Spirit"), java.util.Set.of(77, 343),
			java.util.Map.of(19, "Double Shot", 343, "Lethal Shot"));
		var kit = AiBattleKit.clean("9:60", AiData.parseJson("{\"must\":[\"GUIDANCE\",\"BLESSED_BODY\",\"HASTE\",\"EMPOWER\"],\"own\":[99,5],\"attack\":[],\"tactic\":\"тест\"}"), offer);
		check(kit.must().equals(java.util.List.of(AiBuffs.Slot.HASTE, AiBuffs.Slot.DEATH_WHISPER, AiBuffs.Slot.VICTORY, AiBuffs.Slot.BERSERKER, AiBuffs.Slot.P_ATK,
			AiBuffs.Slot.GUIDANCE, AiBuffs.Slot.BLESSED_BODY, AiBuffs.Slot.FOCUS)),
			"the best buffs keep their places, the model orders the rest and adds to it");
		check(kit.off().equals(java.util.Set.of(297, 19)), "it drops the outdated, never the needed");
		check(AiBattleKit.clean("9:60", AiData.parseJson("{\"must\":[]}"), offer) == null, "an empty answer changes nothing");
		check(AiBattleKit.parse(AiData.parseJson(AiBattleKit.json(java.util.Map.of("Selena", kit)))).equals(java.util.Map.of("Selena", kit)), "the lists survive a restart");
		check(AiData.parseJson(AiBattleKit.schema(offer)) != null, "schema of the kit");
		int kits = 0;
		for (int i = 0; i < 100; i++)
		{
			if (!AiBattleKit.allowed(NOW)) break;
			AiBattleKit.asked++;
			kits++;
		}
		check(kits == 40 && AiBattleKit.allowed(NOW + 86_400_000), "forty questions a day at most");
		check(AiBattleSet.fading(299, 600) && !AiBattleSet.fading(540, 600), "the bards wait for the last old song, then sing the whole round");
		check(!AiBattleThrift.waits(true, 0, 0) && AiBattleThrift.waits(false, 0, 0) && !AiBattleThrift.waits(false, 0, 1) && AiBattleThrift.waits(true, 1, 0)
			&& !AiBattleThrift.waits(true, 1, 1), "a song, a dance, a song, a dance");
		check(AiBattleSet.round(60, 3) == 360 && AiBattleSet.affords(240, 240, 600, 360) && !AiBattleSet.affords(240, 240, 400, 360)
			&& !AiBattleSet.affords(200, 240, 2000, 360), "the song of running down to the last mana when it is back for the next round");
		check(AiRhythms.affords(1000, 1757, 300, 1200, 1500) && !AiRhythms.affords(1000, 1757, 300, 1200, 1600) && !AiRhythms.affords(200, 1757, 300, 9000, 100)
			&& !AiRhythms.affords(1700, 1757, 100, 9000, 1800), "a rhythm beyond the core only with the mana left for the next round of the core");
		check(AiBattleKnot.middle(new double[0][]) == -1, "no archers, no knot");
		double[] back = AiBattleKnot.turns(0, 200, 1, 0, 320);
		check(back.length > 0 && back[0] > 1, "a step back turns towards the others");
		for (double a : AiBattleKnot.turns(-300, 0, 1, 0, 320)) check(Math.hypot(320 * Math.cos(a) + 300, 320 * Math.sin(a)) <= 400, "nobody steps out of the knot");
		check(AiBattleReview.Tuning.of(500, 9, -4).equals(new AiBattleReview.Tuning(80, 3, 20)), "a model cannot leave the safe range");
		check(!new AiBattleReview.Report(0, 55, 68, 22, 40, 80, 70, 35, 4).bad(), "a good hunt asks nobody");
		check(new AiBattleReview.Report(0, 55, 68, 22, 40, 80, 70, 9, 4).bad(), "archers without mana are a reason");
		int plain = 0, deep = 0;
		for (int i = 0; i < 50; i++) if (AiBattleReview.allowed(true, NOW)) deep++;
		for (int i = 0; i < 50; i++) if (AiBattleReview.allowed(false, NOW)) plain++;
		check(deep + plain == 8, "eight reviews a day at most");
		check(AiBattleReview.allowed(false, NOW + 86_400_000), "a new day");
		for (boolean death : new boolean[]{true, false}) check(AiData.parseJson(AiBattleReview.schema(death)) != null, "schema");
		int fighters = 0, mages = 0;
		for (int i = 0; i < 10; i++)
		{
			check(AiNames.female(18) && AiNames.female(25) && AiNames.female(31) && AiNames.female(38), "elves are women");
			if (AiNames.female(0)) fighters++;
			if (AiNames.female(10)) mages++;
		}
		check(fighters == 5 && mages == 5, "human fighters and mages take turns");
		for (var m : AiCrewPack.bench()) check(m.female() || !AiNames.raceOf(m.base()).endsWith("ELF"), m.name() + " is an elf");
		check(!AiBattleRules.skillPays(600, 1900, 1700, 3100, 500, 100, true), "one arrow finishes it");
		var held = new State(9, 5, 4, 0, 90, 90, 3, 3, true, 3, 0, 0, false, 0, 4, 80, 40);
		check(!AiBattleJev.options(held).contains(Tactic.INTERCEPT) && AiBattleJev.options(held).contains(Tactic.CONSERVE), "tank holds the pull");
		check(AiBattleStrategy.safe(Tactic.CONSERVE, held, Tactic.FOCUS) == Tactic.CONSERVE, "archers low on MP");
		check(AiBattleRules.local(5, 3, 90, 85, 3, false) == Tactic.KITE, "ranged under pressure");
		check(AiBattleRules.local(5, 2, 25, 85, 2, false) == Tactic.PROTECT, "urgent heal");
		check(AiBattleRules.local(2, 1, 75, 20, 2, false) == Tactic.CONSERVE, "limited MP");
	}

	private static void reservations() throws Exception
	{
		var slot = new AiBattleLedger.Slot();
		var ready = new CountDownLatch(2);
		var start = new CountDownLatch(1);
		var won = new AtomicInteger();
		var jobs = List.of(1, 2).stream().map(caster -> Thread.ofPlatform().start(() -> {
			ready.countDown();
			try { start.await(); } catch (InterruptedException e) { throw new AssertionError(e); }
			if (slot.book(new AiBattleLedger.Pending(caster, caster + 100, NOW + 1500, true, null), NOW, 2)) won.incrementAndGet();
		})).toList();
		check(ready.await(2, TimeUnit.SECONDS), "parallel casters ready");
		start.countDown();
		for (Thread t : jobs) t.join();
		check(won.get() == 1, "double cast");
		var first = slot.pending;
		check(slot.finish(9, first.skill(), true, NOW) == null, "wrong caster");
		slot.cancel(first, NOW);
		check(slot.misses == 0 && slot.available(NOW + 300, 2), "interrupted is not resisted");
		check(slot.book(first, NOW + 301, 2), "new attempt");
		check(slot.finish(first.caster(), first.skill(), false, NOW + 800) == first, "resolve once");
		check(slot.finish(first.caster(), first.skill(), false, NOW + 810) == null, "duplicate callback");
		check(!slot.available(NOW + 1000, 2) && slot.available(NOW + 1551, 2), "delay retry");
		var retry = new AiBattleLedger.Pending(9, 1201, NOW + 5200, false, null);
		check(slot.book(retry, NOW + 1600, 2), "different ally retries");
		slot.finish(9, 1201, false, NOW + 2000);
		check(slot.misses == 2 && !slot.available(NOW + 60000, 2), "all controllers stop");
		var expired = new AiBattleLedger.Slot();
		expired.book(first, NOW, 2);
		check(expired.finish(first.caster(), first.skill(), false, NOW + 2600) == null, "late resist");
		check(expired.book(retry, NOW + 2601, 2), "expired cast released");
		expired.cancel(first, NOW + 2650);
		check(expired.finish(9, 1201, true, NOW + 2700) == retry && expired.misses == 0, "stale cancel");
	}

	private static void memory() throws Exception
	{
		var file = Path.of("data/aibots/battle-v1.tsv");
		Files.createDirectories(file.getParent());
		var a = new AiBattleMemory.Key(1, 20811, 1201, 15, 58, 20, 55, 2, 6);
		for (int n = 0; n < 5; n++) AiBattleMemory.resolved(a, false, NOW - 200 + n);
		check(AiBattleMemory.chance(a, 25, NOW) == 0, "cooldown after poor performance");
		for (var key : List.of(new AiBattleMemory.Key(2, 20811, 1201, 15, 58, 20, 55, 2, 6),
			new AiBattleMemory.Key(1, 20810, 1201, 15, 58, 20, 55, 2, 6),
			new AiBattleMemory.Key(1, 20811, 1201, 16, 58, 20, 55, 2, 6),
			new AiBattleMemory.Key(1, 20811, 1201, 15, 58, 21, 55, 2, 6),
			new AiBattleMemory.Key(1, 20811, 1201, 15, 58, 20, 55, 6, 6)))
			check(AiBattleMemory.chance(key, 25, NOW) == 25, "separate character/species/rank/gear/buff");
		AiBattleMemory.flush();
		var backup = Files.readString(file);
		AiBattleMemory.reset();
		check(AiBattleMemory.chance(a, 25, NOW) == 25, "wipe");
		Files.writeString(file, "damaged\n" + backup + "torn\trow\n");
		AiBattleMemory.load(file);
		check(AiBattleMemory.chance(a, 25, NOW) == 0, "reload evidence selectively");
		check(AiBattleMemory.chance(a, 25, NOW + 60_000) > 0 && AiBattleMemory.chance(a, 25, NOW + 60_000) < 25, "try again later");
		check(AiBattleMemory.chance(a, 25, NOW + 22L * 86400_000) == 25, "history expires");
		AiBattleMemory.resolved(a, true, NOW);
		check(AiBattleMemory.chance(a, 25, NOW) > 0 && AiBattleMemory.chance(a, 0, NOW) == 0, "learn success, respect immunity");
	}

	private static void budget() throws Exception
	{
		Path file = Path.of("budget/usage.txt");
		var budget = new AiBattleBudget(file);
		var today = LocalDate.of(2026, 12, 27);
		var booking = budget.reserve(today);
		check(Files.readString(file).strip().endsWith(" 1000"), "reserve before POST");
		budget.settle(booking, .000010227);
		check(Files.readString(file).strip().endsWith(" 11"), "round up to whole microdollars");
		check(budget.reserve(today) != null, "lost reply");
		check(Files.readString(file).strip().endsWith(" 1011"), "timeout charge");
		Files.writeString(file, today + " 999000\n");
		check(budget.reserve(today) != null, "exact last allowance");
		var restart = new AiBattleBudget(file);
		check(restart.reserve(today) == null && restart.reserve(today.minusDays(1)) == null, "one dollar including restarts");
		var tomorrow = restart.reserve(today.plusDays(1));
		check(tomorrow != null, "UTC daily reset");
		restart.settle(booking, 0);
		check(Files.readString(file).strip().endsWith(" 1000"), "no stale day refund");
		restart.settle(tomorrow, .008);
		check(new AiBattleBudget(file).reserve(today.plusDays(1)) == null, "unexpected price disables advisor");
		Files.writeString(file, "oops");
		try { new AiBattleBudget(file).reserve(today); throw new AssertionError("invalid budget accepted"); }
		catch (java.io.IOException expected) { checks++; }
	}

	private static void advisor() throws Exception
	{
		check(AiBattleJev.parse(RESPONSE).tactic() == Tactic.INTERCEPT, "versioned production model");
		for (String text : List.of("{}", "bad", RESPONSE.replace("INTERCEPT", "DELETE"), RESPONSE.replace("1.16", "1.6"),
			RESPONSE.replace("0.87", "1.23"), RESPONSE.replace("cost", "missing"), RESPONSE.replace("1.0227e-5", "-1")))
			check(AiBattleJev.parse(text) == null, "refuse malformed response");
		check(!AiBattleStrategy.applicable(PULL, SECOND), "stale situation");
		check(AiBattleStrategy.safe(Tactic.CONSERVE, PULL, Tactic.PROTECT) == Tactic.PROTECT, "unsafe advice");
		try { new AiBattleJev("test", URI.create("https://invalid.invalid/decisions"), 99); throw new AssertionError("bad host"); }
		catch (IllegalArgumentException expected) { checks++; }

		var requests = new AtomicInteger();
		var sent = new AtomicReference<>("");
		var response = new AtomicReference<>(RESPONSE);
		var status = new AtomicInteger(200);
		var delay = new AtomicInteger(120);
		var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/decisions", exchange -> {
			try (exchange)
			{
				requests.incrementAndGet();
				sent.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
				byte[] bytes = response.get().getBytes(StandardCharsets.UTF_8);
				try { Thread.sleep(delay.get()); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
				exchange.sendResponseHeaders(status.get(), bytes.length);
				exchange.getResponseBody().write(bytes);
			}
		});
		server.start();
		try
		{
			var endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/decisions");
			var empty = new AiBattleJev("", endpoint, 100);
			check(!empty.ask(PULL, NOW), "no key stays offline");
			var ledger = Path.of(".config", "echoes-of-aden", "jev-spend.txt");
			Files.createDirectories(ledger.getParent());
			var today = LocalDate.now(java.time.ZoneOffset.UTC);
			Files.writeString(ledger, today + " 1000000\n");
			var model = new AiBattleJev("demo-credential", endpoint, 1);
			try { model.query(PULL); throw new AssertionError("paid call after daily limit"); }
			catch (java.io.IOException expected) { check(requests.get() == 0, "daily budget stops the POST"); }
			Files.writeString(ledger, today + " 0\n");
			var strategy = new AiBattleStrategy();
			long start = System.currentTimeMillis();
			check(strategy.tactic(model, PULL, Tactic.PROTECT, start) == Tactic.PROTECT, "never await the network");
			check(!model.ask(PULL, start), "coalesced");
			long end = start + 2300;
			while (System.currentTimeMillis() < end && model.lookup(PULL, System.currentTimeMillis()) == null) Thread.sleep(10);
			long now = System.currentTimeMillis();
			check(requests.get() == 1 && strategy.tactic(model, PULL, Tactic.PROTECT, now) == Tactic.INTERCEPT, "adopt current tactic");
			check(strategy.tactic(model, SECOND, Tactic.PROTECT, now) == Tactic.PROTECT, "discard stale tactic");
			check(model.lookup(PULL, now + 50_000) == null && model.lookup(SECOND, now) == null, "cache match and expiry");
			check(!model.ask(SECOND, now + 5000), "hour cap shared");
			check(Files.readString(ledger).strip().endsWith(" 11"), "settle actual response amount");
			var doc = AiData.parseJson(sent.get());
			check(AiData.getString(doc, "state", "").equals(PULL.text()) && !sent.get().contains("demo-credential"), "numeric payload");
			model.reset();
			check(model.lookup(PULL, now) == null, "server reset invalidates advice");

			response.set(RESPONSE.replace("0.87", "0.22"));
			var unsure = new AiBattleJev("test", endpoint, 5);
			check(unsure.ask(PULL, System.currentTimeMillis()), "low confidence test");
			Thread.sleep(350);
			check(requests.get() == 2 && unsure.lookup(PULL, System.currentTimeMillis()) == null, "low confidence stays local");
			response.set(RESPONSE);
			status.set(503);
			var offline = new AiBattleJev("test", endpoint, 5);
			check(offline.ask(PULL, System.currentTimeMillis()), "offline test");
			Thread.sleep(350);
			check(requests.get() == 3 && !offline.ask(PULL, System.currentTimeMillis() + 4000), "back off after 503");
			status.set(200);
			delay.set(3000);
			var timeout = new AiBattleJev("test", endpoint, 5);
			check(timeout.ask(PULL, System.currentTimeMillis()), "start delayed request");
			Thread.sleep(2900);
			now = System.currentTimeMillis();
			check(requests.get() == 4 && timeout.lookup(PULL, now) == null && !timeout.ask(SECOND, now + 1500), "timeout backoff");
		}
		finally { server.stop(0); }
	}

	public static void main(String[] args) throws Exception
	{
		if (!Files.isRegularFile(Path.of(".test-only")) || !Files.isSameFile(Path.of("."), Path.of(System.getProperty("user.home")))) throw new IllegalStateException("Use check.py");
		partyPets();
		policy();
		reservations();
		memory();
		budget();
		advisor();
		System.out.println("Party combat checks passed: " + checks);
	}
}
