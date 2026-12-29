/*
 * Local 28.12 (the captain): the crew sees by itself whether the boss will fall before the mana ends - and says so in time.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;

final class AiCrewOdds
{
	enum Verdict
	{
		WIN,
		CLOSE,
		LOSE
	}

	private static final long WINDOW_MS = 40_000, ENOUGH_MS = 25_000, STEP_MS = 5000, SAY_MS = 60_000;
	/** The boss falls within this: the archers may spend the rest of the mana on skills. */
	private static final int FINISH_S = 25;
	/** Out of mana an archer still shoots, by what comes back - about so many times rarer. */
	private static final double DRY = 2.5;

	/** What is left of the boss and his servants, of the mana of the supports and of the damage dealers. */
	record Sample(long at, double foes, double heal, double hit)
	{
	}

	private static final class Fight
	{
		final ArrayDeque<Sample> samples = new ArrayDeque<>();
		long next;
		long saidAt;
		Verdict said = Verdict.WIN;
		volatile boolean finish;
		volatile boolean asking;
	}

	private static final Map<String, Fight> FIGHTS = new ConcurrentHashMap<>();

	private AiCrewOdds()
	{
	}

	/** AiCrew.tick, every second. */
	static void tick(Player owner, long now)
	{
		if (!AiCrewRaid.fight(owner))
		{
			FIGHTS.remove(owner.getName());
			return;
		}
		final Fight f = FIGHTS.computeIfAbsent(owner.getName(), k -> new Fight());
		if (now < f.next)
		{
			return;
		}
		f.next = now + STEP_MS;
		final List<Player> crew = new java.util.ArrayList<>(AiCrew.near(owner, 2500).stream().map(AiBot::getPlayer).filter(p -> !p.isDead()).toList());
		if (!owner.isDead())
		{
			crew.add(owner);
		}
		final List<Monster> raid = AiCrewRaid.raid(owner);
		final Sample s = new Sample(now, raid.stream().mapToDouble(Monster::getCurrentHp).sum(), crew.stream().filter(p -> AiGroup.isSupport(p) && !AiBattleLine.bard(p)).mapToDouble(Player::getCurrentMp).sum(), crew.stream().filter(p -> AiTactics.role(p) == AiTactics.Role.ARCHER).mapToDouble(Player::getCurrentMp).sum());
		if (!f.samples.isEmpty() && (s.foes() > (f.samples.getLast().foes() * 1.02)))
		{
			f.samples.clear(); // The servants are back: the count begins anew.
		}
		f.samples.add(s);
		while ((now - f.samples.getFirst().at()) > WINDOW_MS)
		{
			f.samples.removeFirst();
		}
		final Sample first = f.samples.getFirst();
		if ((now - first.at()) < ENOUGH_MS)
		{
			f.finish = false;
			return;
		}
		final double need = need(first, s);
		final double have = left(first.heal(), s.heal(), now - first.at());
		final boolean tank = crew.stream().anyMatch(AiGroup::isTank);
		f.finish = tank && (need <= FINISH_S);
		final Verdict v = verdict(need, have, tank);
		AiDebugLog.log("-", "CREW", owner.getName() + " raid odds: " + v + ", to kill " + sec(need) + " s, the supports' mana for " + sec(have) + " s" + (f.finish ? ", finish" : ""));
		if ((v == Verdict.WIN) || f.asking || ((now - f.saidAt) < SAY_MS) || (v.compareTo(f.said) <= 0))
		{
			return;
		}
		if (v == Verdict.LOSE)
		{
			tell(owner, f, v, need, have);
			return;
		}
		// Neither yes nor no by the numbers: the fast net looks at the whole of it.
		f.asking = true;
		final String state = "Raid boss fight. seconds_to_kill=" + sec(need) + " healer_mana_seconds=" + sec(have) + " boss_hp_pct=" + raid.stream().filter(m -> !m.isRaidMinion()).mapToInt(Monster::getCurrentHpPercent).max().orElse(0) + " servants=" + raid.stream().filter(Monster::isRaidMinion).count() + " allies_alive=" + crew.size() + " allies_lost=" + (AiCrew.near(owner, 2500).stream().filter(b -> b.getPlayer().isDead()).count() + (owner.isDead() ? 1 : 0)) + " tank_hp_pct=" + crew.stream().filter(AiGroup::isTank).mapToInt(Player::getCurrentHpPercent).max().orElse(0);
		ThreadPool.execute(() ->
		{
			try
			{
				final AiBattleJev jev = AiBattle.jev();
				final AiBattleJev.Choice c = jev == null ? null : jev.choose(state, "Will this party kill the boss before it falls apart?", Map.of("FIGHT", "They will most likely make it, keep fighting.", "LEAVE", "They will most likely die first, better to leave while everybody is alive."));
				AiDebugLog.log("-", "CREW", owner.getName() + " raid odds: Jev " + c);
				if ((c != null) && c.name().equals("LEAVE") && (c.confidence() >= 0.6))
				{
					tell(owner, f, v, need, have);
				}
			}
			finally
			{
				f.asking = false;
			}
		});
	}

	private static void tell(Player owner, Fight f, Verdict v, double need, double have)
	{
		f.said = v;
		f.saidAt = System.currentTimeMillis();
		final String numbers = "бити ще близько " + sec(need) + " с, а мани хілів лишилось секунд на " + sec(have);
		AiCrew.note(owner, "Можемо не добити: " + numbers + ". Скажи «відступаємо», якщо не хочеш ризикувати.");
		AiCrew.say(owner, AiCrewRaid.tankName(owner), "идёт бой с рейд-боссом, и ты видишь, что вы его не добьёте: мана у лекарей кончится раньше. Скажи это капитану прямо и предложи отступить, пока все живы", "Не доб'ємо, мана скінчиться раніше. Може, відходимо?");
	}

	/** AiBattleThrift.blows: the end is near, no need to save any more. */
	static boolean finish(Player me)
	{
		final AiBot bot = AiBotManager.getInstance().getBot(me.getName());
		final String owner = bot == null ? me.getName() : AiCompanion.serving(bot) ? AiCompanion.owner(bot) : null;
		final Fight f = owner == null ? null : FIGHTS.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(owner)).map(Map.Entry::getValue).findFirst().orElse(null);
		return (f != null) && f.finish;
	}

	/** Pure (test). Seconds till they are all down: slower once the archers are out of mana. */
	static double need(Sample from, Sample to)
	{
		final double s = left(from.foes(), to.foes(), to.at() - from.at());
		final double dry = left(from.hit(), to.hit(), to.at() - from.at());
		return s <= dry ? s : dry + ((s - dry) * DRY);
	}

	/** Pure. Seconds till nothing is left at the pace from {@code was} to {@code is}. */
	static double left(double was, double is, long ms)
	{
		return was <= is ? Double.POSITIVE_INFINITY : ((is * ms) / 1000) / (was - is);
	}

	/** Pure (test). */
	static Verdict verdict(double need, double have, boolean tank)
	{
		return !tank ? Verdict.LOSE : need <= (have * 0.9) ? Verdict.WIN : Double.isInfinite(need) || (need > (have * 1.7)) ? Verdict.LOSE : Verdict.CLOSE;
	}

	private static String sec(double s)
	{
		return s > 999 ? "999+" : Integer.toString((int) s);
	}
}
