/*
 * Local 28.12 (the captain): when the buffs he ordered are all on, the buffer says so - once per order.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.entity.actor.Player;

final class AiCrewReady
{
	/** Between two buffs there are 3 s and a step at most. */
	private static final long QUIET_MS = 6000;
	/** Before a boss the bards wait for the other buffs no longer than this. */
	private static final long DANCE_MS = 90_000;

	private static final class Watch
	{
		final long until, since;
		long castAt;
		String who;
		boolean over;

		Watch(long until, long now)
		{
			this.until = until;
			since = castAt = now;
		}
	}

	/** By the captain's name. */
	private static final Map<String, Watch> WATCHES = new ConcurrentHashMap<>();

	private AiCrewReady()
	{
	}

	/** AiCrew.tick, every second. */
	static void tick(Player owner, long now)
	{
		final AiCrewBuff.Order order = AiCrewBuff.order(owner.getName());
		if ((order == null) || (order.until() == Long.MAX_VALUE))
		{
			return; // No order, or the autobattle that keeps the buffs up by itself.
		}
		Watch w = WATCHES.get(owner.getName());
		if ((w == null) || (w.until != order.until()))
		{
			w = new Watch(order.until(), now);
			WATCHES.put(owner.getName(), w);
		}
		if (w.over)
		{
			return;
		}
		final List<AiBot> crew = AiCrew.near(owner, 2500).stream().filter(b -> !b.getPlayer().isDead() && b.getGroup().buffsParty()).toList();
		if (owner.isInCombat() || AiCrewRaid.fight(owner) || crew.stream().anyMatch(b -> AiCrewTrip.going(b.getPlayer())))
		{
			w.over = true; // The fight has begun: too late to tell.
			return;
		}
		for (AiBot b : crew)
		{
			if (b.getPlayer().isCastingNow())
			{
				w.castAt = now;
				w.who = AiBattleLine.bard(b.getPlayer()) ? w.who : b.getName();
			}
		}
		final boolean done = !crew.isEmpty() && ((now - w.castAt) > QUIET_MS) && crew.stream().noneMatch(AiCrewReady::busy);
		if ((done || ((now - w.since) > DANCE_MS)) && crew.stream().anyMatch(b -> AiBattleLine.bard(b.getPlayer()) && AiCrewTrip.saves(b.getPlayer())))
		{
			AiCrewTrip.dance(owner);
			w.castAt = now;
			return;
		}
		if (done)
		{
			w.over = true;
			AiCrew.say(owner, w.who == null ? crew.get(0).getName() : w.who, "ты закончил бафать пачку, все бафы на месте. Скажи капитану по-свойски, что всё, баф готов", "Все, баф готовий!");
		}
	}

	/** A buff is still missing, or may be: there is no mana to cast it. */
	private static boolean busy(AiBot bot)
	{
		final Player me = bot.getPlayer();
		final AiBuffs.Cast next = AiBuffs.nextPartyBuff(me, false, bot.getCombat().blockedBuffs());
		if (next != null)
		{
			return !next.skill().isDance() || !AiCrewTrip.saves(me); // Before a boss the dances come last.
		}
		return !AiBattleLine.bard(me) && noMana(me.getCurrentMpPercent(), AiBattleSet.kept(me));
	}

	/** Pure (test). Below what he keeps for heals, and a little more, he casts nothing: silence is not "done". */
	static boolean noMana(double mpPercent, double kept)
	{
		return mpPercent < ((kept * 100) + 5);
	}
}
