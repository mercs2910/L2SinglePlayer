package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.aibots.AiBattleRules.Tactic;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.stats.BaseStat;

/** Non-stop hunting: no MP for what the tank and basic attacks already do. */
final class AiBattleThrift
{
	/** The tank gets this long to collect a new monster before the casters root it. */
	private static final long TANK_FIRST_MS = 2500;

	private static final int HEX = 122;

	private AiBattleThrift() {}

	/** The owner's rule: against ordinary monsters an archer only keeps his self buffs and shoots. Skills are for PvP. */
	static boolean arrowsOnly(Player p)
	{
		return AiTactics.role(p) == AiTactics.Role.ARCHER;
	}

	/** In a party the tank and the bards spend mana on control, taunts and songs, their weapons do the damage. */
	static boolean plain(Player p)
	{
		return arrowsOnly(p) || (p.isInParty() && (AiGroup.isTank(p) || AiBattleLine.bard(p)));
	}

	/** The captain, 28.12, by a raid boss: the archers shoot, a skill is only for the end (AiCrewOdds) and the last blow (overhit). */
	static Skill blow(Player p, Monster m)
	{
		if (!arrowsOnly(p) || !AiCrewRaid.mine(m) || AiCrewRaid.stepping(p)) return null;
		for (int id : p.getAutoUseSettings().getAutoSkills())
		{
			Skill s = AiTactics.ready(p, AiTactics.profile(p), id);
			if (s != null && blows(p, m, s) && s.checkCondition(p, m, false)) return s;
		}
		return null;
	}

	static boolean blows(Player p, Monster m, Skill s)
	{
		return arrowsOnly(p) && AiCrewRaid.mine(m) && s.isOverhit() && !s.isMagic() && !s.isAOE()
			&& (blows(m.getCurrentHp(), AiBattleSkills.damage(p, m, s)) || AiCrewOdds.finish(p));
	}

	/** Pure (test). The mana by a boss goes into the shots; a skill only for the last blow, the over-hit (the captain, 28.12). */
	static boolean blows(double hp, double damage)
	{
		return hp <= damage;
	}

	/** A skill nobody in {@link AiBattle} ordered: stop it at the start of the cast. */
	static boolean wasted(Player p, Skill s)
	{
		// A root or a sleep of a support is only ordered in an emergency, never by the ordinary rotation.
		if (p.isInParty() && AiGroup.isSupport(p) && !AiBattleLine.bard(p) && AiBattleSkills.control(s)) return true;
		return arrowsOnly(p) || (plain(p) && (s.isDamage() || (AiBattleLine.bard(p) && s.isDebuff() && s.getId() != 28 && s.getId() != 18)));
	}

	/** Mana a bard never spends on anything else: the next whole round of songs or dances. */
	static double songs(Player p)
	{
		double need = 0, dearer = 1;
		for (Skill s : p.getAllSkills())
		{
			if (!s.isDance() || !s.isActive()) continue;
			need += AiBattleSkills.cost(s) * dearer;
			dearer += .5;
		}
		return Math.min(need, .6 * p.getMaxMp());
	}

	/** The Bladedancer opens the armour of the monster everybody shoots at, with the mana left over from the dances. */
	static void hex(AiBattle battle, Player p, long now)
	{
		Monster m = battle.view.focus();
		if (m == null || battle.view.danger() || !AiBattleLine.bard(p) || !battle.free(p, now) || !AiBattleSkills.ready(p)) return;
		Skill s = AiTactics.ready(p, AiTactics.profile(p), HEX);
		if (s == null || battle.remaining(m, now) < 3000 + AiBattleSkills.castMs(p, s)) return;
		var option = AiBattleSkills.option(battle, p, m, s, false, now);
		if (option != null) battle.issue(option, now);
	}

	/** The target the party has begun is finished first. Only a healer, mage or archer about to die calls the fire away. */
	static boolean finish(Monster m, List<Player> actors, List<Player> allies, List<Monster> threats)
	{
		if (m == null || !threats.contains(m) || m.isSleeping()) return false;
		if (m.getCurrentHpPercent() > 30)
		{
			for (Monster other : threats)
				if (other != m && AiBot.victimOf(other) instanceof Player v && allies.contains(v) && AiBattleLine.rear(v)
					&& v.getCurrentHpPercent() < 32 && AiBot.victimOf(m) != v) return false;
		}
		for (Player p : actors)
			if (!AiGroup.isSupport(p) && GeoEngine.getInstance().canSeeTarget(p, m)) return true;
		return false;
	}

	/** The buffer heals only when the healer cannot, somebody is about to die or two are badly hurt at once. */
	static boolean spared(AiBattle.View view, Player p, Player ally)
	{
		if (AiGroup.isHealer(p)) return false;
		int hurt = 0;
		boolean healer = false;
		for (Player v : view.allies())
		{
			if (!v.isAlikeDead() && v.getCurrentHpPercent() < 55) hurt++;
			healer |= v != p && AiGroup.isHealer(v) && !v.isAlikeDead() && !v.isDisabled() && v.getCurrentMpPercent() >= 25
				&& v.calculateDistance2D(ally) < 900;
		}
		return spared(ally.getCurrentHpPercent(), hurt, healer);
	}

	static boolean spared(int hp, int hurt, boolean healer)
	{
		return healer && hp >= 40 && hurt < 2;
	}

	static boolean solid(Player tank)
	{
		return AiGroup.isTank(tank) && !tank.isAlikeDead() && !tank.isDisabled() && tank.getCurrentHpPercent() >= 55;
	}

	/** This monster needs no root, sleep or stun: the tank has it, or is about to take it. */
	static boolean tankHas(AiBattle.View view, Monster m, long age, boolean taunting, boolean stopEarly)
	{
		if (!(AiBot.victimOf(m) instanceof Player victim)) return false;
		if (AiGroup.isTank(victim)) return solid(victim);
		if (stopEarly || victim.getCurrentHpPercent() < 60 || view.threats().size() > 6) return false;
		if (taunting) return true;
		if (age > TANK_FIRST_MS) return false;
		for (Player tank : view.allies())
		{
			if (!solid(tank) || tank.calculateDistance2D(m) > 800) continue;
			Skill taunt = tank.getKnownSkill(28);
			if (taunt != null && tank.getCurrentMp() >= AiBattleSkills.cost(taunt)) return true;
		}
		return false;
	}

	/**
	 * The front holds everything and nobody is hurt: the bards may renew a song without leaving the hunt. When the core of the rhythms is
	 * over, it is enough that nobody is badly hurt: blows do not break a rhythm, and without them the party hits half as hard.
	 */
	static boolean calm(Player p)
	{
		var battle = AiBattle.current(p);
		if (battle == null || !battle.live()) return false;
		if (battle.view.lowest() >= 55 && AiRhythms.due(p)) return true;
		if (battle.view.lowest() < 70) return false;
		for (Monster m : battle.view.threats())
			if (!AiBattleSkills.held(m) && !(AiBot.victimOf(m) instanceof Player v && solid(v))) return false;
		return true;
	}

	static boolean urgent(AiBattle.View view, Monster m)
	{
		return view.lowest() < 45 || AiBot.victimOf(m) instanceof Player v && AiBattleLine.rear(v)
			&& (v.getCurrentHpPercent() < 60 || view.attackers(v) >= 2);
	}

	/** One wide Aura is cheaper than many single taunts: let go what dies anyway or what a healthy bard holds. */
	static boolean taunt(AiBattle battle, Player p, Player victim, Monster m, long now)
	{
		boolean relief = AiBattleLine.bard(p) && AiBattleLine.rear(victim) && p.getCurrentHpPercent() >= 45 && AiBattleLead.relieves(battle.view, p);
		if (!AiGroup.isTank(p) && !relief && !AiBattleLine.needsHelp(p, victim, m, battle.view)) return false;
		// A tired tank lets the bards taunt and only saves whoever is in real trouble.
		if (AiGroup.isTank(p) && AiBattleLead.tired(p) && victim.getCurrentHpPercent() >= 50) return false;
		if (AiBattleLine.bard(p) && p.getCurrentMp() - 40 < songs(p) && victim.getCurrentHpPercent() >= 40) return false;
		if (victim.getCurrentHpPercent() < 60 || (AiGroup.isSupport(victim) && !AiBattleLine.bard(victim))) return true;
		if (m == battle.view.focus() && battle.remaining(m, now) < 8000) return false;
		return !AiGroup.isTank(p) || !AiBattleLine.bard(victim) || p.getCurrentMpPercent() >= 50;
	}

	/** Party HP at which this caster starts healing. A buffer is the reserve while the healer has mana. */
	static int healAt(AiBattle.View view, Player p)
	{
		if (!AiGroup.isHealer(p))
			for (Player other : view.allies())
				if (other != p && AiGroup.isHealer(other) && !other.isDisabled() && other.getCurrentMpPercent() >= 25) return 55;
		return 84;
	}

	/** Not urgent: the most HP for the mana instead of the fastest cast. Null keeps the class order. */
	static Skill heal(Player me, Player target, int[] ids)
	{
		var battle = AiBattle.current(me);
		if (battle == null || !battle.live() || target.getCurrentHpPercent() < 50) return null;
		Skill best = null;
		double value = 0;
		for (int id : ids)
		{
			Skill s = AiTactics.ready(me, AiTactics.profile(me), id);
			if (s == null || AiBattleSkills.castMs(me, s) > 4000 || !s.checkCondition(me, target, false)) continue;
			double each = s.getPower() / Math.max(1, AiBattleSkills.cost(s));
			if (each > value)
			{
				value = each;
				best = s;
			}
		}
		return best;
	}

	/** Expected damage with critical hits, corrected by the hits already seen in this encounter. */
	private static double expected(AiBattle battle, Player p, Monster m, Skill s)
	{
		double chance = s == null ? p.getCriticalHit(m, null) / 1000.0
			: s.isMagic() ? 0 : Math.max(0, s.getBaseCritRate()) * 10 * BaseStat.STR.calcBonus(p) / 1000;
		return battle.ledger.measured(p.getObjectId(), s == null ? 0 : s.getId(), AiBattleSkills.damage(p, m, s) * (1 + Math.min(1, chance)));
	}

	/** A fighter of a group: is this skill better than simply attacking for the same time? */
	static boolean pays(AiBattle battle, Player p, Monster m, Skill s, double hp)
	{
		if (AiGroup.isMystic(p) || battle.view.allies().size() < 2) return true;
		int swing = p.calculateTimeBetweenAttacks();
		int mp = battle.advised(Tactic.CONSERVE) ? 0 : p.getCurrentMpPercent();
		return AiBattleRules.skillPays(expected(battle, p, m, null), swing, expected(battle, p, m, s), AiBattleSkills.castMs(p, s),
			hp, mp, urgent(battle.view, m));
	}

	// Every active song or dance makes the performer's next one 50% dearer. The Swordsinger and the Bladedancer therefore take turns: a song,
	// a dance, a song, a dance. The Swordsinger has one more to perform and starts, so neither pays for the whole set of the other.

	/** Without a song or a dance for so long the round is over and the counting starts again. */
	private static final long DUET_MS = 30_000;
	/** A partner that cannot perform now (a fight, a silence) does not hold the other one longer than this. */
	private static final long PATIENCE_MS = 10_000;

	private record Turn(int count, long at) {}
	private static final Map<Player, Turn> TURNS = new ConcurrentHashMap<>();
	private static final Map<Player, Long> WAITING = new ConcurrentHashMap<>(), PET = new ConcurrentHashMap<>();
	/** The Queen comes, blesses and goes, then the fighting servitor is called: under a minute. */
	private static final long PET_MS = 90_000;

	static void forget(Player p)
	{
		TURNS.remove(p);
		WAITING.remove(p);
		PET.remove(p);
	}

	/** @return the song or the dance starts now and is counted */
	static boolean turn(Player me, Skill s, long now)
	{
		if (me.getCurrentMp() < me.getStat().getMpConsume(s) + s.getMpInitialConsume()) return false;
		if (me.getEffectList().getDanceCount() == 0 && !AiCrewTrip.going(me) && !AiCrewRaid.fight(me) && AiBattleSet.petComing(me))
		{
			if (now - PET.computeIfAbsent(me, p -> now) < PET_MS) return false;
		}
		else PET.remove(me);
		int mine = count(me, now);
		if (partnerFirst(me, mine, now))
		{
			if (now - WAITING.computeIfAbsent(me, p -> now) < PATIENCE_MS) return false;
		}
		WAITING.remove(me);
		TURNS.put(me, new Turn(mine + 1, now));
		return true;
	}

	/** The singer goes first at an equal count. */
	static boolean waits(boolean singer, int mine, int partner)
	{
		return singer ? partner < mine : partner <= mine;
	}

	private static boolean partnerFirst(Player me, int mine, long now)
	{
		if (!me.isInParty()) return false;
		for (Player other : me.getParty().getMembers())
		{
			if (other == me || !AiBattleLine.bard(other) || singer(other) == singer(me) || other.isAlikeDead()
				|| !AiBotManager.getInstance().isBot(other) || other.calculateDistance3D(me) > 900) continue;
			if (other.isCastingNow() && now - at(other) < PATIENCE_MS) return true;
			if (!waits(singer(me), mine, count(other, now))) continue;
			var next = AiBuffs.nextPartyBuff(other, false);
			if (next != null && next.skill().isDance() && other.getCurrentMp() >= other.getStat().getMpConsume(next.skill())) return true;
		}
		return false;
	}

	private static boolean singer(Player p)
	{
		return p.getPlayerClass() == PlayerClass.SWORDSINGER || p.getPlayerClass() == PlayerClass.SWORD_MUSE;
	}

	private static long at(Player p)
	{
		Turn t = TURNS.get(p);
		return t == null ? 0 : t.at;
	}

	private static int count(Player p, long now)
	{
		return now - at(p) > DUET_MS ? 0 : TURNS.get(p).count;
	}
}
