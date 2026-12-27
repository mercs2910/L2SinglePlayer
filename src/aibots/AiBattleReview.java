package org.l2jmobius.gameserver.aibots;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;

/**
 * The debriefing: the game counts ten minutes of fighting itself, and only when something went wrong a language model reads the one
 * short summary and turns a few safe knobs. No names and no chat are sent. Without an answer the party plays on as before.
 */
final class AiBattleReview
{
	private static final Logger LOG = Logger.getLogger(AiBattleReview.class.getName());
	private static final int TICK_MS = 200;
	private static final int WINDOW = 10 * 60_000 / TICK_MS;
	// shortcut: counted since the start of the server, keep in a file if restarts ever become frequent.
	private static final int DAILY = 6, DAILY_DEEP = 2;
	private static final long DAY_MS = 86_400_000;

	/** {@code pullAt} - HP% of the common target at which the tank takes the next one, {@code atOnce} - monsters at him before he stops, {@code rest} - his MP% below which the bards taunt. */
	record Tuning(int pullAt, int atOnce, int rest)
	{
		static final Tuning USUAL = new Tuning(60, 1, 30);

		static Tuning of(int pullAt, int atOnce, int rest)
		{
			return new Tuning(Math.clamp(pullAt, 20, 80), Math.clamp(atOnce, 1, 3), Math.clamp(rest, 20, 50));
		}
	}

	record Report(int deaths, int lowest, int onTank, int onRear, int tankMana, int healerMana, int bardMana, int shooterMana, int crowd)
	{
		boolean bad()
		{
			return deaths > 0 || lowest < 30 || onTank < 50 || Math.min(tankMana, Math.min(healerMana, shooterMana)) < 15;
		}

		String text()
		{
			return "deaths=" + deaths + " lowest_hp_pct=" + lowest + " mobs_on_tank_pct=" + onTank + " mobs_on_healers_and_archers_pct=" + onRear
				+ " avg_mp_pct: tank=" + tankMana + " healers=" + healerMana + " bards=" + bardMana + " poorest_damage_dealer=" + shooterMana
				+ " max_mobs_at_once=" + crowd;
		}
	}

	private static final class Tally
	{
		int ticks, mobs, tank, rear, lowest = 100, deaths, crowd;
		final long[] mana = new long[4], count = new long[4];
		final Set<Player> dead = new HashSet<>();
		String before = "";

		int mana(int i)
		{
			return count[i] == 0 ? 100 : (int)(mana[i] / count[i]);
		}
	}

	private static final Map<String, Tally> TALLIES = new ConcurrentHashMap<>();
	private static final Map<String, Tuning> TUNED = new ConcurrentHashMap<>();
	private static long day;
	private static int asked, deep;

	private AiBattleReview() {}

	static Tuning tuning(Player p)
	{
		return p.isInParty() ? TUNED.getOrDefault(p.getParty().getLeader().getName(), Tuning.USUAL) : Tuning.USUAL;
	}

	/** One tick of a fight. */
	static void sample(List<Player> party, AiBattle.View view, long now)
	{
		if (party.size() < 4 || party.stream().noneMatch(AiGroup::isTank) || !party.get(0).isInParty()) return;
		String leader = party.get(0).getParty().getLeader().getName();
		Tally t = TALLIES.computeIfAbsent(leader, k -> new Tally());
		t.ticks++;
		int poorest = 101; // The average would hide one archer with nothing left.
		for (Player p : party)
		{
			if (p.isDead())
			{
				if (t.dead.add(p)) t.deaths++;
				continue;
			}
			t.dead.remove(p);
			t.lowest = Math.min(t.lowest, p.getCurrentHpPercent());
			int role = AiGroup.isTank(p) ? 0 : AiBattleLine.bard(p) ? 2 : AiGroup.isSupport(p) ? 1 : 3;
			if (role == 3)
			{
				poorest = Math.min(poorest, p.getCurrentMpPercent());
				continue;
			}
			t.mana[role] += p.getCurrentMpPercent();
			t.count[role]++;
		}
		if (poorest <= 100)
		{
			t.mana[3] += poorest;
			t.count[3]++;
		}
		t.crowd = Math.max(t.crowd, view.threats().size());
		for (Monster m : view.threats())
		{
			if (!(AiBot.victimOf(m) instanceof Player v)) continue;
			t.mobs++;
			if (AiGroup.isTank(v)) t.tank++;
			else if (AiBattleLine.rear(v)) t.rear++;
		}
		if (t.ticks < WINDOW) return;
		int mobs = Math.max(1, t.mobs);
		var report = new Report(t.deaths, t.lowest, 100 * t.tank / mobs, 100 * t.rear / mobs, t.mana(0), t.mana(1), t.mana(2), t.mana(3), t.crowd);
		Tally next = new Tally();
		next.before = report.text() + " with " + tuning(party.get(0));
		TALLIES.put(leader, next);
		if (report.bad() && allowed(report.deaths > 0, now)) ask(leader, party, report, t.before);
	}

	/** The daily ceiling of all parties together. */
	static synchronized boolean allowed(boolean death, long now)
	{
		if (now / DAY_MS != day)
		{
			day = now / DAY_MS;
			asked = deep = 0;
		}
		if (death && deep < DAILY_DEEP) deep++;
		else if (asked < DAILY) asked++;
		else return false;
		return true;
	}

	/** The subscription router gives a schema with "tactic" to Sonnet and any other to Haiku; the owner's menu overrides both. */
	static String schema(boolean death)
	{
		return "{\"type\":\"object\",\"properties\":{\"" + (death ? "tactic" : "verdict") + "\":{\"type\":\"string\",\"maxLength\":300},"
			+ "\"pullAt\":{\"type\":\"integer\",\"minimum\":20,\"maximum\":80},\"atOnce\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":3},"
			+ "\"rest\":{\"type\":\"integer\",\"minimum\":20,\"maximum\":50}},\"required\":[\"" + (death ? "tactic" : "verdict")
			+ "\",\"pullAt\",\"atOnce\",\"rest\"]}";
	}

	static String request(int size, Report report, Tuning now, String before)
	{
		return "Lineage 2 Interlude, a party of " + size + " grinds ordinary monsters without breaks. The tank leads and pulls the next monster, "
			+ "archers finish the common target with plain shots, bards can taunt instead of the tank, healers root only in danger.\n"
			+ "Last 10 minutes of fighting: " + report.text() + "\n"
			+ (before.isEmpty() ? "" : "The 10 minutes before: " + before + "\n")
			+ "Settings now: pullAt=" + now.pullAt + " atOnce=" + now.atOnce + " rest=" + now.rest + "\n"
			+ "pullAt: HP% of the common target at which the tank goes for the next monster (higher - faster and riskier).\n"
			+ "atOnce: the tank pulls no more while over this many monsters fight the party (1 is usual).\n"
			+ "rest: below this MP% the tank stops taunting and the bards do it (higher - saves the tank, costs the bards).\n"
			+ "Find the main cause of the trouble and change only what these numbers justify, by small steps. If the settings are not the cause, keep them. "
			+ "Put the cause and the change in one or two short sentences in Ukrainian into the text field.";
	}

	private static int or(int answer, int old)
	{
		return answer > 0 ? answer : old;
	}

	private static void ask(String leader, List<Player> party, Report report, String before)
	{
		var llm = AiBotManager.getInstance().llm();
		Player speaker = party.stream().filter(p -> AiBotManager.getInstance().isBot(p)).findFirst().orElse(null);
		if (llm == null || speaker == null) return;
		Tuning old = tuning(party.get(0));
		boolean death = report.deaths > 0;
		llm.requestJson(speaker.getName(), "BATTLE", "You review party tactics of an online game. Be brief and careful.",
			request(party.size(), report, old, before), schema(death), 0.3, 400, json ->
		{
			if (json == null) return;
			Tuning tuned = Tuning.of(or(AiData.getInt(json, "pullAt"), old.pullAt), or(AiData.getInt(json, "atOnce"), old.atOnce), or(AiData.getInt(json, "rest"), old.rest));
			TUNED.put(leader, tuned);
			LOG.info("Battle review of " + leader + "'s party: " + report.text() + " | " + old + " -> " + tuned + " | "
				+ AiData.getString(json, death ? "tactic" : "verdict", ""));
		});
	}
}
