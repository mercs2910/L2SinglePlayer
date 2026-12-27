package org.l2jmobius.gameserver.aibots;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.mechanics.skill.Skill;

/** One encounter's reservations. No game action or network request runs while a reservation is locked. */
final class AiBattleLedger
{
	record Pending(int caster, int skill, long until, boolean sleep, AiBattleMemory.Key key) {}

	static final class Slot
	{
		volatile Pending pending;
		volatile int misses;
		volatile int lastCaster;
		volatile int lastSkill;
		volatile long retryAt;

		boolean available(long now, int budget)
		{
			var active = pending;
			return ((active == null) || (now >= active.until)) && (now >= retryAt) && misses < budget;
		}

		synchronized boolean book(Pending next, long now, int budget)
		{
			if (!available(now, budget)) return false;
			pending = next;
			return true;
		}

		synchronized Pending finish(int caster, int skill, boolean landed, long now)
		{
			var shot = pending;
			if ((shot == null) || (caster != shot.caster) || (skill != shot.skill) || (now > shot.until)) return null;
			lastSkill = skill;
			lastCaster = caster;
			if (!landed) misses++;
			retryAt = now + (landed ? 500 : 750);
			pending = null;
			return shot;
		}

		synchronized void cancel(Pending shot, long now)
		{
			if (pending == shot)
			{
				retryAt = now + 300;
				pending = null;
			}
		}
	}

	// A single slot for ALL disables of one monster. Other debuffs of the same id share their slot.
	private final Map<Long, Slot> slots = new ConcurrentHashMap<>();
	private final Map<Integer, Long> lastSeen = new ConcurrentHashMap<>();
	private final Map<Integer, Flight> flights = new ConcurrentHashMap<>();
	private final Map<Long, Double> damage = new ConcurrentHashMap<>();
	private final Map<Integer, Rate> rates = new ConcurrentHashMap<>();
	private final Map<Integer, Long> healUntil = new ConcurrentHashMap<>();
	final AtomicInteger landed = new AtomicInteger();
	final AtomicInteger resisted = new AtomicInteger();
	final AtomicInteger saved = new AtomicInteger();

	private static long pair(int a, int b)
	{
		return ((long)a << 32) | (b & 0xffffffffL);
	}

	private static long key(Monster target, Skill s)
	{
		return pair(target.getObjectId(), AiTacticsOdds.control(s) ? 0 : s.getId());
	}

	Slot slot(Monster target, Skill s)
	{
		return slots.computeIfAbsent(key(target, s), k -> new Slot());
	}

	boolean pendingControl(Monster target, long now, boolean onlySleep)
	{
		var slot = slots.get(pair(target.getObjectId(), 0));
		var shot = slot == null ? null : slot.pending;
		return (shot != null) && (shot.until > now) && (!onlySleep || shot.sleep);
	}

	boolean isOwner(Player p, Monster m, Skill s, long now)
	{
		var slot = slots.get(key(m, s));
		var cast = slot == null ? null : slot.pending;
		return (cast != null) && (cast.caster == p.getObjectId()) && (cast.skill == s.getId()) && (cast.until > now);
	}

	void feedback(Player p, Monster m, Skill s, boolean success, long now)
	{
		Slot slot = slots.get(key(m, s));
		if (slot == null) return;
		Pending cast = slot.finish(p.getObjectId(), s.getId(), success, now);
		if (cast == null) return;
		if (cast.key != null) AiBattleMemory.resolved(cast.key, success, now);
		(success ? landed : resisted).incrementAndGet();
		if (AiDebugLog.on(p.getName())) AiDebugLog.log(p.getName(), "COMBAT", "PVE " + (success ? "LANDED " : "RESISTED ") +
			s.getName() + " -> " + m.getName() + "#" + m.getObjectId() + " misses=" + slot.misses);
	}

	void reconcile(long now)
	{
		for (var slot : slots.values())
		{
			var cast = slot.pending;
			if (cast != null && cast.until <= now) slot.cancel(cast, now);
		}
		flights.values().removeIf(hit -> now >= hit.until);
	}

	void cancel(int caster, long now)
	{
		for (var slot : slots.values())
		{
			var shot = slot.pending;
			if (shot != null && shot.caster == caster) slot.cancel(shot, now);
		}
		flights.remove(caster);
	}

	record Flight(int target, int skill, long until, double amount) {}
	record Rate(long first, double total) {}

	void outgoing(int actor, Monster target, int skill, long until, double estimate)
	{
		double previous = damage.getOrDefault(pair(actor, skill), estimate);
		flights.put(actor, new Flight(target.getObjectId(), skill, until, Math.max(1, 0.75 * previous)));
	}

	void hit(int actor, Monster target, int skill, double value, long now)
	{
		if (value <= 0) return;
		Flight hit = flights.get(actor);
		if (hit != null && hit.target == target.getObjectId() && hit.skill == skill) flights.remove(actor, hit);
		damage.merge(pair(actor, skill), value, (a, b) -> a * .65 + Math.min(b, a * 1.6) * .35);
		rates.compute(target.getObjectId(), (k, r) -> r == null ? new Rate(now, value) : new Rate(r.first, r.total + value));
	}

	/** Half formula, half real hits: one lucky critical must not decide alone. */
	double measured(int actor, int skill, double estimate)
	{
		return (estimate + damage.getOrDefault(pair(actor, skill), estimate)) / 2;
	}

	double incoming(Monster target, long now, long by)
	{
		double total = 0;
		for (var hit : flights.values())
		{
			if ((hit.target == target.getObjectId()) && (hit.until > now) && (hit.until <= by)) total += hit.amount;
		}
		return total;
	}

	double lifeMs(Monster target, long now, double defaultDps)
	{
		var rate = rates.get(target.getObjectId());
		double dps = rate == null ? defaultDps : (rate.total + 2 * defaultDps) / (2 + (now - rate.first) / 1000.0);
		return 1000 * Math.max(0, target.getCurrentHp() - incoming(target, now, now + 1200)) / Math.max(1, dps);
	}

	boolean healing(Player p, long now)
	{
		return healUntil.getOrDefault(p.getObjectId(), 0L) > now;
	}

	void healingUntil(Player p, long until)
	{
		healUntil.put(p.getObjectId(), until);
	}

	// A momentary loss of sight or a stun must not buy the party two more attempts.
	void prune(java.util.List<Monster> active, long now)
	{
		for (Monster m : active) lastSeen.put(m.getObjectId(), now);
		lastSeen.entrySet().removeIf(e -> now - e.getValue() > 30_000);
		slots.entrySet().removeIf(e -> !lastSeen.containsKey((int)(e.getKey() >> 32)) && e.getValue().pending == null
			&& e.getValue().retryAt < now - 30_000);
		rates.keySet().removeIf(k -> !lastSeen.containsKey(k));
		healUntil.values().removeIf(until -> until < now);
	}

	void clear()
	{
		lastSeen.clear();
		slots.clear();
		rates.clear();
		damage.clear();
		flights.clear();
		healUntil.clear();
		landed.set(0);
		resisted.set(0);
		saved.set(0);
	}
}
