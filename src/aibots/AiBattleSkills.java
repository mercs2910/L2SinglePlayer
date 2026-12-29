package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.l2jmobius.gameserver.aibots.AiBattleRules.Tactic;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.enums.ShotType;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.mechanics.effects.EffectType;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.targets.TargetType;
import org.l2jmobius.gameserver.mechanics.stats.Formulas;

/** Enumerate known, affordable actions and compare them against this monster, not a dummy of the caster's level. */
final class AiBattleSkills
{
	private AiBattleSkills() {}

	record Option(Player caster, Monster target, Skill skill, double value, double chance, int limit, AiBattleMemory.Key key) {}

	static int castMs(Player p, Skill s)
	{
		int base = s.getHitTime() + s.getCoolTime();
		int time = s.isStatic() ? base : Formulas.calcAtkSpd(p, s, base);
		if (s.isMagic() && (p.isChargedShot(ShotType.SPIRITSHOTS) || p.isChargedShot(ShotType.BLESSED_SPIRITSHOTS))) time = (int)(time * .7);
		return Math.max(base > 550 ? (s.isMagic() ? 550 : 500) : 0, time);
	}

	static int cost(Skill s)
	{
		return s.getMpConsume() + s.getMpInitialConsume();
	}

	static double reserve(Player p, Tactic tactic)
	{
		double portion = AiGroup.isHealer(p) ? .35 : AiGroup.isBuffer(p) ? .26 : .08;
		// A grouped tank needs mana for hate even after the last target of a pull.
		if (p.isInParty() && AiGroup.isTank(p)) portion = .32;
		else if (p.isInParty() && AiBattleLine.bard(p)) portion = Math.max(.1, AiBattleThrift.songs(p) / p.getMaxMp());
		if (tactic == Tactic.CONSERVE) portion += .12;
		int emergency = AiSpoiler.reserve(p);
		for (int id : AiTacticsPlan.plan(p).heals)
		{
			var heal = p.getKnownSkill(id);
			if (heal != null) emergency = Math.max(emergency, 2 * cost(heal));
		}
		return Math.max(portion * p.getMaxMp(), emergency);
	}

	static boolean ready(Player p)
	{
		return !p.isAlikeDead() && !p.isCastingNow() && !p.isDisabled() && !p.isSitting() && !p.isControlBlocked()
			&& !p.isTeleporting() && (p.getQueuedSkill() == null) && !AiSocial.handsLocked(p);
	}

	static boolean control(Skill skill)
	{
		return (skill != null) && skill.isActive() && !skill.isToggle() && !skill.isAOE() && skill.getTargetType() == TargetType.ONE &&
			!AiTacticsOdds.pvpOnly(skill) && skill.hasEffectType(EffectType.ROOT, EffectType.SLEEP, EffectType.STUN, EffectType.PARALYZE);
	}

	static boolean held(Creature c)
	{
		return c.isSleeping() || c.isStunned() || c.isParalyzed() || c.isRooted();
	}

	static boolean dot(Monster m)
	{
		for (var info : m.getEffectList().getDebuffs())
		{
			if (info.getSkill().hasEffectType(EffectType.DMG_OVER_TIME, EffectType.DMG_OVER_TIME_PERCENT)) return true;
		}
		return false;
	}

	static double arrival(Monster m, Creature victim)
	{
		if (victim == null) return 0;
		return AiBattleRules.arrival(m.calculateDistance2D(victim), AiTacticsKite.reach(m), m.getMoveSpeed());
	}

	/** No RNG calls. Real hit, critical and resist rolls remain entirely in the core. */
	static double damage(Player p, Monster m, Skill s)
	{
		double power = s == null ? 0 : Math.max(0, s.getPower(p, m, false, true));
		double multiplier = Formulas.calcAttributeBonus(p, m, s);
		if ((s != null) && s.isMagic())
		{
			double charges = p.isChargedShot(ShotType.BLESSED_SPIRITSHOTS) ? 4 : p.isChargedShot(ShotType.SPIRITSHOTS) ? 2 : 1;
			return (91 * Math.sqrt(charges * p.getMAtk(m, s)) * power * multiplier / Math.max(1, m.getMDef(p, s)))
				* AiTacticsOdds.hitChance(p, m, s) / 100;
		}
		double attack = p.getPAtk(m) * (p.isChargedShot(ShotType.SOULSHOTS) ? 2 : 1);
		return 76 * (power + attack) * multiplier * Formulas.calcWeaponTraitBonus(p, m) / Math.max(1, m.getPDef(p));
	}

	static boolean canReach(Player p, Creature target, Skill s)
	{
		return (p == target || p.calculateDistance3D(target) <= Math.max(60, p.getMagicalAttackRange(s)) + 20)
			&& GeoEngine.getInstance().canSeeTarget(p, target) && s.checkCondition(p, target, false);
	}

	private static List<Skill> controls(Player p)
	{
		var pr = AiTactics.profile(p);
		Set<Integer> ids = new HashSet<>();
		for (var group : List.of(AiTacticsPlan.plan(p).addControl, pr.list("root"), pr.list("sleep"), pr.list("paralyze"), pr.list("stun")))
		{
			for (int id : group) ids.add(id);
		}
		// Also cover learned early-profession skills absent from a later class plan.
		for (Skill skill : p.getAllSkills()) if (control(skill)) ids.add(skill.getId());
		List<Skill> skills = new ArrayList<>();
		for (int id : ids)
		{
			Skill s = AiTactics.ready(p, pr, id);
			if (control(s)) skills.add(s);
		}
		return skills;
	}

	static Option option(AiBattle battle, Player p, Monster m, Skill s, boolean deliberate, long now)
	{
		var view = battle.view;
		boolean focus = !deliberate && view.focus() == m;
		boolean disable = control(s);
		boolean sleep = AiTacticsOdds.sleepKind(s);
		boolean root = s.hasEffectType(EffectType.ROOT);
		// A boss and his servants resist it all: that mana is for the heals.
		if (!AiBattle.normal(m) || AiCrewRaid.kind(m) || !m.isAutoAttackable(p) || AiTacticsOdds.pvpOnly(s) || AiTactics.has(m, s)
			|| (disable && held(m)) || (deliberate && (!disable || AiTacticsOdds.harms(s)))
			|| (p.getCurrentMp() - cost(s) < reserve(p, view.tactic())) || !canReach(p, m, s)) return null;
		double base = AiTacticsOdds.landChance(p, m, s);
		if (base < 8) return null;
		AiBattleMemory.Key key = AiBattleMemory.Key.of(p, m, s, base);
		double chance = AiBattleMemory.chance(key, base, now);
		var slot = battle.ledger.slot(m, s);
		boolean pressure = deliberate || view.threats().size() > 1 || view.danger();
		boolean exposed = !deliberate && view.attackers(p) > 1;
		int limit = AiBattleRules.budget(chance, pressure, view.tactic() == Tactic.CONSERVE || exposed, p.getCurrentMp() / Math.max(1, p.getMaxMp()));
		if (!slot.available(now, limit)) return null;
		var victim = AiBot.victimOf(m);
		double eta = arrival(m, victim);
		int cast = castMs(p, s);
		double life = battle.remaining(m, now);
		if (disable)
		{
			if (slot.misses > 0 && !deliberate)
			{
				boolean urgent = victim instanceof Player v && (v.getCurrentHpPercent() < 55 ||
					(!AiGroup.isTank(v) && view.attackers(v) >= 2) ||
					(view.danger() && (AiGroup.isSupport(v) || AiTactics.ranged(v)) && (root ? eta > cast : eta < 350)));
				boolean repeat = slot.lastCaster == p.getObjectId() && slot.lastSkill == s.getId();
				if (!AiBattleRules.retryControl(chance, repeat, urgent)) return null;
			}
			if (exposed && !AiBattleRules.safeCast(chance, eta, cast, p.getCurrentHpPercent())) return null;
			if (!deliberate && (victim == null || (focus && !view.ranged() && !view.danger()))) return null;
			if (focus && !deliberate && (sleep || (root && !view.ranged()))) return null;
			boolean busy = sleep && (dot(m) || battle.ledger.incoming(m, now, Long.MAX_VALUE) > 0 || battle.underFire(m));
			if (!AiBattleRules.worthwhile(sleep, root, focus, !AiTactics.melee(m), busy, eta, cast, life, deliberate)) return null;
			if (!deliberate && focus && view.threats().size() > 1 && !root && !view.danger()) return null;
			if (!deliberate && !focus && AiTacticsOdds.harms(s) && view.threats().size() < 3 && !view.danger()) return null;
			if (!deliberate && AiGroup.isHealer(p) && (view.lowest() < 65 || (cast > 2500 && view.lowest() < 85))) return null;
		}
		double threat = (victim instanceof Player v && (AiGroup.isSupport(v) || AiTactics.ranged(v))) ? 1.5 : 1;
		if (victim instanceof Player v && v.getCurrentHpPercent() < 55) threat *= 1.5;
		if (victim instanceof Player v && !AiGroup.isTank(v) && view.attackers(v) > 1)
			threat *= 1 + .35 * Math.min(4, view.attackers(v) - 1);
		if (s.getMagicLevel() > 0 && s.getMagicLevel() < m.getLevel() - 10) threat *= .65;
		if (victim instanceof Player v && AiGroup.isTank(v) && !deliberate) threat *= .50;
		if (root && view.ranged() && (eta > cast)) threat *= view.tactic() == Tactic.INTERCEPT ? 2.4 : 1.8;
		if (sleep && (!AiTactics.melee(m) || (eta < 350))) threat *= 1.8;
		if (focus && (view.threats().size() > 1)) threat *= .45;
		if (focus && view.tactic() == Tactic.FOCUS && !view.danger() && !root) threat *= .5;
		if (AiGroup.isSupport(p)) threat *= 1.6;
		if (slot.lastCaster == p.getObjectId() && slot.lastSkill == s.getId()) threat *= .60;
		if (deliberate && sleep) threat *= 4;
		double value = chance * threat / (1 + cast / 2000.0 + cost(s) / 80.0);
		return new Option(p, m, s, value, chance, limit, key);
	}

	static void assign(AiBattle battle, List<Player> actors, long now)
	{
		var view = battle.view;
		List<Option> choices = new ArrayList<>();
		// Monsters already running at the healers, mages and archers past the tank.
		int loose = 0;
		for (Monster m : view.threats())
			if (!held(m) && AiBot.victimOf(m) instanceof Player v && !AiGroup.isTank(v) && AiBattleLine.rear(v)) loose++;
		for (Player p : actors)
		{
			if (!battle.free(p, now) || !ready(p)) continue;
			var role = AiTactics.role(p);
			if (AiBattleThrift.arrowsOnly(p)) continue;
			if ((role == AiTactics.Role.HEALER) && view.lowest() < 65) continue;
			boolean support = AiGroup.isSupport(p);
			if (!support && view.spread()) continue;
			if (!support && !view.danger() && (view.threats().size() < 2) && (actors.size() > 1)) continue;
			for (Skill s : controls(p))
			{
				for (Monster m : view.threats())
				{
					if (AiCrewFight.slept(m) || held(m) || battle.ledger.pendingControl(m, now, false)) continue;
					if ((view.spread() && battle.underFire(m)) || (s.isDamage() && (m != view.focus()) && !view.danger())) continue;
					// A support roots only what already attacks the group, and only when it is too much for the front.
					if (support && actors.size() > 1 && !(AiBot.victimOf(m) instanceof Player v && view.allies().contains(v) && !AiGroup.isTank(v)
						&& (loose >= 3 || v.getCurrentHpPercent() < 55 || view.attackers(v) >= 2))) continue;
					if (!support && !AiGroup.isTank(p) && m != view.focus() && actors.size() > 1 && !view.danger()) continue;
					if (!s.isDamage() && battle.tankHas(m, now)) continue;
					Option choice = option(battle, p, m, s, false, now);
					if (choice != null) choices.add(choice);
				}
			}
		}
		choices.sort(Comparator.comparingDouble(Option::value).reversed());
		Set<Player> used = new HashSet<>();
		Set<Monster> taken = new HashSet<>();
		int supportLeft = (int)actors.stream().filter(AiGroup::isHealer).count();
		for (Option option : choices)
		{
			Player p = option.caster;
			if (used.contains(p) || taken.contains(option.target)) continue;
			if (AiGroup.isHealer(p) && supportLeft <= 1 && (view.lowest() < 78 || castMs(p, option.skill) > 3200 && view.danger())) continue;
			if (!AiGroup.isSupport(p) && !AiGroup.isTank(p) && AiTacticsOdds.sleepKind(option.skill) && !view.danger() && actors.size() > 1) continue;
			if (battle.issue(option, now))
			{
				used.add(p);
				taken.add(option.target);
				if (AiGroup.isHealer(p)) supportLeft--;
			}
		}
	}

	static Option manual(AiBattle battle, Player p, Monster m, long now)
	{
		Option best = null;
		for (Skill skill : controls(p))
		{
			var option = option(battle, p, m, skill, true, now);
			if (option != null && (best == null || best.value < option.value)) best = option;
		}
		return best;
	}

	/** An opener must pay back its own missed nuke. Match the element of the actual follow-up. */
	static Option weaken(AiBattle battle, Player p, Monster m, Skill nuke, long now)
	{
		if (nuke == null || !nuke.isMagic() || nuke.getElement() < 0 || battle.view.tactic() == Tactic.CONSERVE ||
			battle.view.attackers(p) > 1 || p.getCurrentHpPercent() < 60) return null;
		double life = battle.remaining(m, now);
		if (life < 5000 || p.getCurrentMp() < cost(nuke) * 3 + reserve(p, battle.view.tactic())) return null;
		for (int id : AiTactics.profile(p).list("weaken"))
		{
			Skill skill = AiTactics.ready(p, AiTactics.profile(p), id);
			if (skill == null || skill.getElement() != nuke.getElement() || !skill.isDebuff() || skill.isAOE() ||
				!skill.isContinuous() || AiTacticsOdds.harms(skill) || control(skill)) continue;
			var option = option(battle, p, m, skill, false, now);
			if (option != null && (option.chance >= 35 || (battle.view.ranged() && battle.view.allies().size() >= 3))
				&& (life - castMs(p, skill)) * option.chance * .003 > castMs(p, skill)) return option;
		}
		return null;
	}

	static boolean closeGuard(int level, int enemy, double distance, boolean attacked)
	{
		return attacked && (level - enemy >= 10) && (distance <= 100);
	}

	// A solo cleric cannot save every cast for a party that is not here. Wind Strike
	// caps at magic level 14, so the staff is the only reliable option on living
	// high-level targets. -1 keeps normal tactics, 0 permits a weapon attack.
	static int soloHealerSpell(Player p, Monster target)
	{
		final PlayerClass job = p.getPlayerClass();
		if ((job != PlayerClass.CLERIC) && (job != PlayerClass.SHILLIEN_ORACLE)) return -1;
		final AiBot bot = AiBotManager.getInstance().getBot(p.getName());
		if (!AiArtisans.worker(bot) || (bot.getPlayer() != p)) return -1;
		final int required = bot.getHunt().trialSpell();
		if (required > 0) return required; // Q227 checks the exact skill on hit.
		// A blocking guard in the caves can sit inside melee range while the
		// cleric keeps selecting a spell it cannot land. Do not cancel a heal.
		if (closeGuard(p.getLevel(), target.getLevel(), p.calculateDistance3D(target), AiBot.victimOf(target) == p)) return 0;
		if (p.isInParty() && (!bot.getQuest().isPartyQuest() || (target.getId() != 27116))) return -1;
		final var skills = p.getAutoUseSettings().getAutoSkills();
		if (!skills.contains(1031) && !skills.contains(1177)) return -1;
		if (target.isUndead() && skills.contains(1031)) return 1031;
		final Skill wind = p.getKnownSkill(1177);
		return (wind != null) && skills.contains(1177) && (AiTacticsOdds.hitChance(p, target, wind) >= 70) ? 1177 : 0;
	}

	/** H26, just before the core's ordinary canUseMagic checks. Pet and special rotations stay in the core. */
	static Skill choose(AiBattle battle, Player p, Monster target, Skill fallback, long now)
	{
		if (fallback.getId() == 254 || !AiTacticsOdds.offensive(fallback)) return fallback;
		if (battle.avoid(p, target, now) || !battle.free(p, now) || (p.getQueuedSkill() != null)) return null;
		final int solo = soloHealerSpell(p, target);
		// AutoUse still checks the target, mana and cooldown of each learned spell.
		if (solo >= 0) return solo == fallback.getId() ? fallback : null;
		var stance = battle.view.tactic();
		boolean conserve = stance == Tactic.CONSERVE || p.getCurrentMpPercent() < 32;
		if (AiGroup.isSupport(p) && (battle.view.danger() || battle.view.lowest() < 73)) return null;
		double available = p.getCurrentMp() - reserve(p, stance);
		if (available < 1 && !AiGroup.isSupport(p) && !AiSpoiler.is(p) && !(p.isInParty() && (AiGroup.isTank(p) || AiBattleLine.bard(p))) && (battle.view.threats().size() <= 1)) available = p.getCurrentMp();
		Skill best = null;
		double bestValue = 0;
		var profile = AiTactics.profile(p);
		for (int id : p.getAutoUseSettings().getAutoSkills())
		{
			Skill s = AiTactics.ready(p, profile, id);
			if (s == null || !s.isDamage() || (s.getTargetType() != TargetType.ONE) || AiTacticsOdds.pvpOnly(s)
				|| (AiTacticsOdds.control(s) && (held(target) || option(battle, p, target, s, false, now) == null))
				|| (AiTacticsOdds.hitChance(p, target, s) < 70) || !s.checkCondition(p, target, false)) continue;
			int cast = castMs(p, s);
			double hp = target.getCurrentHp() - battle.ledger.incoming(target, now, now + Math.max(500, cast));
			if (!AiBattleThrift.pays(battle, p, target, s, hp)) continue;
			double score = AiBattleRules.damageScore(damage(p, target, s), hp, cost(s), available, cast, conserve);
			if (score > bestValue)
			{
				bestValue = score;
				best = s;
			}
		}
		// Keep non-damage slows useful for a solo caster. Never rotate them against a stationary or held enemy.
		if (!fallback.isDamage() && !AiTacticsOdds.control(fallback) && !held(target) && AiTactics.melee(target) && (AiBot.victimOf(target) == p)
			&& (arrival(target, p) > castMs(p, fallback)) && !conserve && (battle.remaining(target, now) > 3500))
		{
			var option = option(battle, p, target, fallback, false, now);
			if (option != null) return fallback;
		}
		var opener = weaken(battle, p, target, best, now);
		if (opener != null) return opener.skill;
		return best;
	}
}
