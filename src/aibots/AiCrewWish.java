/*
 * Local 28.12 (the captain: "the pack must want what makes it stronger"): what the live raid bosses of his level drop that is really better than
 * what the crew wears - who needs it and how likely it is. The crew hints by itself now and then, he decides.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.npc.DropType;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropGroupHolder;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropHolder;
import org.l2jmobius.gameserver.entity.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;

final class AiCrewWish
{
	private static final int BOSSES = 4;
	private static final int PRIZES = 4;
	private static final long FIRST_MS = 10 * 60_000L;
	private static final long HINT_MS = 40 * 60_000L;
	/** Nobody goes to a boss for less: percent of the drop. */
	private static final double WORTH_A_WALK = 1;

	/** @param gain how much stronger he gets, percent */
	record Prize(String item, double chance, String who, double gain)
	{
		double value()
		{
			return (chance * gain) / 100;
		}

		String text()
		{
			return item + " " + number(chance) + "% - " + who + " +" + number(gain) + "%";
		}
	}

	private record Boss(RaidBoss npc, List<Prize> prizes)
	{
		double value()
		{
			return prizes.stream().mapToDouble(Prize::value).sum();
		}
	}

	private static final class Hints
	{
		final Player owner;
		long next = System.currentTimeMillis() + FIRST_MS;
		String last = "";

		Hints(Player owner)
		{
			this.owner = owner;
		}
	}

	private static final Map<String, Hints> HINTS = new ConcurrentHashMap<>();

	private AiCrewWish()
	{
	}

	/** Pure (test). */
	static String number(double n)
	{
		return n >= 10 ? String.valueOf(Math.round(n)) : String.valueOf(Math.round(n * 10) / 10.0).replace(".0", "");
	}

	/** Pure (test): the best first, one line for a piece - to whom it helps most. */
	static List<Prize> best(List<Prize> all)
	{
		return all.stream().filter(p -> (p.gain() > 0) && (p.chance() >= WORTH_A_WALK)).collect(Collectors.toMap(Prize::item, p -> p, (a, b) -> a.gain() >= b.gain() ? a : b)).values().stream().sorted(Comparator.comparingDouble(Prize::value).reversed().thenComparing(Prize::item)).limit(PRIZES).toList();
	}

	/** Item -> the chance in percent, as the core rolls it for a raid boss. */
	private static Map<Integer, Double> drops(NpcTemplate t)
	{
		final Map<Integer, Double> out = new HashMap<>();
		if (t.getDropGroups() != null)
		{
			for (DropGroupHolder group : t.getDropGroups())
			{
				group.getDropList().forEach(d -> out.merge(d.getItemId(), (d.getChance() * group.getChance()) / 100, Double::sum));
			}
		}
		if (t.getDropList() != null)
		{
			for (DropHolder d : t.getDropList())
			{
				if (d.getDropType() != DropType.SPOIL)
				{
					out.merge(d.getItemId(), d.getChance(), Double::sum);
				}
			}
		}
		out.replaceAll((id, chance) -> Math.min(100, chance * RatesConfig.RATE_DROP_CHANCE_BY_ID.getOrDefault(id, RatesConfig.RATE_RAID_DROP_CHANCE_MULTIPLIER)));
		return out;
	}

	/** Of {@link AiWorth#gain}; a part of a set is counted in thousandths there. */
	static double percent(long gain)
	{
		return gain < AiWorth.REAL ? gain / 10.0 : gain / 10_000.0;
	}

	private static List<Boss> bosses(Player owner)
	{
		final List<Boss> out = new ArrayList<>();
		for (RaidBoss b : AiCrewTrip.raids(owner).toList())
		{
			final List<Prize> prizes = new ArrayList<>();
			drops(b.getTemplate()).forEach((id, chance) ->
			{
				final AiData.Gear g = AiData.getGear(id);
				if ((g == null) || (chance < WORTH_A_WALK))
				{
					return;
				}
				prizes.add(new Prize(g.name(), chance, "ти", percent(AiCrewGear.wants(null, owner, g))));
				AiCrew.crew(owner).forEach(c -> prizes.add(new Prize(g.name(), chance, AiCompanion.title(c.getName()), percent(AiCrewGear.wants(c, c.getPlayer(), g)))));
			});
			final List<Prize> best = best(prizes);
			if (!best.isEmpty())
			{
				out.add(new Boss(b, best));
			}
		}
		out.sort(Comparator.comparingDouble(Boss::value).reversed());
		return out;
	}

	/** "Кому що треба?" */
	static void show(Player owner)
	{
		ThreadPool.execute(() ->
		{
			final List<Boss> bosses = bosses(owner);
			if (AiCrew.crew(owner).isEmpty() || bosses.isEmpty())
			{
				AiCrew.note(owner, AiCrew.crew(owner).isEmpty() ? "Бригади немає." : "З живих рейд-босів твого рівня нічого кращого за ваше зараз не падає.");
				return;
			}
			final List<AiBot> crew = AiCrew.crew(owner);
			final List<AiCrewTrip.Place> places = new ArrayList<>();
			for (Boss b : bosses.subList(0, Math.min(BOSSES, bosses.size())))
			{
				places.add(new AiCrewTrip.Place(b.npc().getName(), "рейд-босс, " + b.npc().getLevel() + " уровень<br1>" + b.prizes().stream().map(Prize::text).collect(Collectors.joining("<br1>")) + "<br1>", b.npc().getX(), b.npc().getY(), b.npc().getZ(), crew.get(places.size() % crew.size()).getName(), b.npc(), false));
			}
			AiCrew.team(owner).places = places;
			AiCrewTrip.window(owner, "Кому що треба");
		});
	}

	/** AiCrew.tick: when nothing goes on, one of them says where something good may drop. Never twice the same. */
	static void tick(Player owner, AiCrew.Team team, long now)
	{
		final Hints h = HINTS.compute(owner.getName(), (k, v) -> (v == null) || (v.owner != owner) ? new Hints(owner) : v);
		if ((now < h.next) || team.auto || (team.trip != null) || (team.campUntil > 0) || owner.isInCombat() || owner.isDead() || ((now - team.foughtAt) < 20_000) || AiCrew.near(owner, 2500).isEmpty())
		{
			return;
		}
		h.next = now + HINT_MS;
		ThreadPool.execute(() ->
		{
			final Boss b = bosses(owner).stream().findFirst().orElse(null);
			final Prize p = b == null ? null : b.prizes().get(0);
			final String what = p == null ? "" : b.npc().getName() + p.item() + p.who();
			if ((p == null) || what.equals(h.last))
			{
				return;
			}
			h.last = what;
			final String whom = p.who().equals("ти") ? "капитану" : p.who();
			AiCrew.say(owner, null, "предложи капитану сходить на рейд-босса " + b.npc().getName() + " (" + b.npc().getLevel() + " уровень): с него может упасть " + p.item() + " (шанс " + number(p.chance()) + "%), это сильнее того, что сейчас надето, пригодится: " + whom + ". Решает капитан, пусть спросит «кому що треба». Названия не переводи", "З " + b.npc().getName() + " може впасти " + p.item() + ", " + (p.who().equals("ти") ? "тобі" : p.who()) + " пригодиться. Скажи «кому що треба», покажу.");
		});
	}
}
