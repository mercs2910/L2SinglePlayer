package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiProphetData.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.WorldObject;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.type.WeaponType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;

/** The Prophet and the Hierophant: what their skills need beyond the XML, and when a companion uses them. See tools/prophet/README.md. */
public final class AiProphet extends AiFamily
{
	/** The reach of the wave and half of its width. */
	private static final int WAVE = 400, HALF = 75;
	/** Seal of Judgment goes from a monster hit by Sacred Sweep to this many others within this distance. */
	private static final int SPREAD = 3, AROUND = 200;

	// The skills.

	@Override
	boolean bound(int id)
	{
		return id == COUNTER || id == MASS + COUNTER || id == ELEMENTS || id == MASS + ELEMENTS || id == IMMUNITY || id == WARD || id == REBUKE;
	}

	@Override
	boolean fixed(int id)
	{
		return id == SWEEP || id == PULSE || id == EXCOM || id == ANATHEMA || id == WARD || id == REBUKE;
	}

	@Override
	boolean separate(int id)
	{
		return id == COUNTERED || id == WARD || id == REBUKE;
	}

	private static boolean strike(int id)
	{
		return id == CRUSH || id == CONFESS || id == SWEEP || id == PULSE;
	}

	private static boolean sealed(Creature target)
	{
		return target.isAffectedBySkill(SEAL);
	}

	/** What a target was before the skill: a deadly blow takes the Seal away together with the life. */
	public record Before(Creature target, double life, boolean sealed) {}

	private static double life(Creature c)
	{
		return c.isDead() ? 0 : c.getCurrentHp() + c.getCurrentCp();
	}

	public static List<Before> before(Skill skill, Collection<WorldObject> targets)
	{
		int id = skill.getId();
		if (id != SEAL && id != LIGHT && !strike(id)) return List.of();
		List<Before> all = new ArrayList<>();
		for (WorldObject o : targets) if (o instanceof Creature c) all.add(new Before(c, life(c), sealed(c)));
		return all;
	}

	/** The second half of every skill: what it does to those under the Seal, but only when it did not miss. */
	public static void after(Creature caster, Skill skill, List<Before> targets)
	{
		if (targets.isEmpty()) return;
		int id = skill.getId();
		if (id == SEAL)
		{
			for (Before b : targets) bind(caster, b.target);
			return;
		}
		boolean hit = false, spread = false;
		for (Before b : targets)
		{
			double dealt = b.life - life(b.target);
			if (dealt < 1) continue;
			hit = true;
			if (id == CONFESS) caster.setCurrentHp(Math.min(caster.getMaxHp(), caster.getCurrentHp() + dealt * (b.sealed ? .35 : .2)));
			if (!b.sealed) continue;
			switch (id)
			{
				case LIGHT, CRUSH -> apply(caster, b.target, BRANDED, caster.getSkillLevel(BRAND));
				case PULSE -> apply(caster, b.target, SLOWED, 1);
				case SWEEP ->
				{
					if (b.target.isPlayable()) apply(caster, b.target, CRACKED, 1);
					else if (!spread)
					{
						spread = true;
						spread(caster, b.target);
					}
				}
			}
		}
		if (hit && strike(id) && caster.getSkillLevel(STEAL) > 0 && Rnd.get(100) < 20)
			caster.makeTriggerCast(SkillData.getInstance().getSkill(STOLEN, caster.getSkillLevel(STEAL)), caster);
	}

	private static void apply(Creature caster, Creature target, int id, int rank)
	{
		if (rank > 0 && !target.isDead()) SkillData.getInstance().getSkill(id, rank).applyEffects(caster, target);
	}

	private static void spread(Creature caster, Creature from)
	{
		World.getVisibleObjectsInRange(from, Monster.class, AROUND, m -> m != from && !m.isDead() && !sealed(m) && m.isAutoAttackable(caster)).stream()
			.sorted(Comparator.comparingDouble(from::calculateDistance2D)).limit(SPREAD).forEach(m -> apply(caster, m, SEAL, 1));
	}

	private static void bind(Creature caster, Creature target)
	{
		BuffInfo root = target.getEffectList().getBuffInfoBySkillId(ROOT);
		if (root != null && sealed(target) && caster.getSkillLevel(BINDING) > 0)
			SkillData.getInstance().getSkill(BOUND, 1).applyEffects(caster, target, true, Math.max(1, root.getTime()));
	}

	/** The share of the armour that counts: Confessor's Strike leaves out 12%, Binding Judgment gives its Prophet 24% more damage. */
	public static double pierce(Creature attacker, Creature target, Skill skill)
	{
		double share = skill != null && skill.getId() == CONFESS ? .88 : 1;
		BuffInfo bound = target.getEffectList().getBuffInfoBySkillId(BOUND);
		if (bound == null || bound.getEffector() != attacker || !target.isAffectedBySkill(ROOT)) return share;
		WeaponType weapon = attacker.getAttackType();
		return weapon == WeaponType.BLUNT || weapon == WeaponType.SWORD || weapon == WeaponType.DUAL ? share / 1.24 : share;
	}

	public static boolean verdict(int id)
	{
		return id == VERDICT;
	}

	/** Final Verdict finishes the weak. */
	public static double judged(Creature target)
	{
		return target == null ? 1 : target.getCurrentHp() > target.getMaxHp() * .3 ? .7 : sealed(target) ? 1.15 : 1;
	}

	public static boolean wave(int id)
	{
		return id == SWEEP || id == PULSE;
	}

	/** The nearest 6-18: of a strip in front for Sacred Sweep, all around for Sanctuary Pulse, whose stock target knows no limit. */
	public static List<WorldObject> wave(Skill skill, Creature caster)
	{
		boolean arena = caster.isInsideZone(ZoneId.PVP) && !caster.isInsideZone(ZoneId.SIEGE);
		List<Creature> found = skill.getId() == SWEEP ? strip(caster, 0) : World.getVisibleObjectsInRange(caster, Creature.class, skill.getAffectRange(),
			c -> c.isAttackable() || c.isPlayable()).stream().sorted(Comparator.comparingDouble(caster::calculateDistance2D)).toList();
		return new ArrayList<>(found.stream().filter(c -> Skill.checkForAreaOffensiveSkills(caster, c, skill, arena)).limit(skill.getAffectLimit()).toList());
	}

	private static List<Creature> strip(Creature caster, int more)
	{
		double angle = caster.getHeading() * Math.PI / 32768, x = Math.cos(angle), y = Math.sin(angle);
		return World.getVisibleObjectsInRange(caster, Creature.class, WAVE + more, c ->
		{
			double dx = c.getX() - caster.getX(), dy = c.getY() - caster.getY();
			return (c.isAttackable() || c.isPlayable()) && dx * x + dy * y > 0
				&& Math.abs(dy * x - dx * y) <= HALF + more + c.getTemplate().getCollisionRadius();
		}).stream().sorted(Comparator.comparingDouble(caster::calculateDistance2D)).toList();
	}

	/** Guardian's Rebuke answers the first blow in melee. */
	public static void struck(Creature ally, Creature attacker, Skill skill, boolean overTime)
	{
		BuffInfo guard = overTime || attacker == null || attacker == ally ? null : ally.getEffectList().getBuffInfoBySkillId(REBUKE);
		if (guard == null || attacker.getAttackType() == WeaponType.BOW || (skill != null && (!skill.isPhysical() || skill.getCastRange() > 150))) return;
		ally.stopSkillEffects(SkillFinishType.REMOVED, REBUKE);
		Creature prophet = guard.getEffector();
		apply(prophet, attacker, CHECKED, 1);
		if (sealed(attacker)) apply(prophet, attacker, EXPOSED, 1);
		else apply(prophet, attacker, SEAL, 1);
	}

	/** Excommunication: every heal, potion and elixir gives less. */
	public static double recovered(Creature c, double old, double next)
	{
		return next <= old || !c.isAffectedBySkill(EXCOM) ? next : old + (next - old) * (sealed(c) ? .65 : .75);
	}

	/** Anathema lets no buff in. */
	public static boolean refused(BuffInfo info)
	{
		Skill skill = info.getSkill();
		return !skill.isPassive() && !skill.isDebuff() && !skill.isToggle() && !skill.isHealingPotionSkill() && info.getEffected().isAffectedBySkill(ANATHEMA);
	}

	/** Testament Ward: nobody cancels what its Prophet has given. */
	public static boolean warded(Creature target, BuffInfo info)
	{
		BuffInfo ward = target.getEffectList().getBuffInfoBySkillId(WARD);
		return ward != null && ward.getEffector() == info.getEffector();
	}

	// The companion. Burden of Heresy, Excommunication, Anathema and Testament Ward only matter against players: they are left to a live Prophet.

	static boolean is(Player p)
	{
		return p.getKnownSkill(SEAL) != null;
	}

	/**
	 * The buffs keep their mana (the reserve of a buffer is above AiBattleSet.kept) and a wounded party its Prophet. The single strikes and Light of
	 * Revelation go by the ordinary rotation (kb/class_combat.json): it walks up to the target and compares the damage.
	 */
	@Override
	AiBuffs.Cast choose(AiBattle battle, Player p, long now)
	{
		if (!is(p)) return null;
		int left = (int) AiBattleSkills.reserve(p, battle.view.tactic());
		AiBuffs.Cast guard = guard(battle, p, left, now);
		if (guard != null) return guard;
		Monster focus = battle.view.focus();
		if (focus == null || battle.view.danger() || battle.view.lowest() < 73 || !AiTanks.awake(battle, focus, now)) return null;
		if (focus.getCurrentHpPercent() < 30)
		{
			Skill verdict = AiSpoiler.affordable(p, VERDICT, left);
			if (verdict != null && AiBattleSkills.canReach(p, focus, verdict)) return new AiBuffs.Cast(verdict, focus);
		}
		else if (!sealed(focus))
		{
			Skill seal = AiSpoiler.affordable(p, SEAL, left + AiBattleSkills.cost(p.getKnownSkill(CRUSH)));
			if (seal != null && AiBattleSkills.canReach(p, focus, seal)) return new AiBuffs.Cast(seal, focus);
		}
		Skill sweep = AiSpoiler.affordable(p, SWEEP, left);
		if (sweep != null && clear(battle, p, now)) return new AiBuffs.Cast(sweep, p);
		Skill pulse = AiSpoiler.affordable(p, PULSE, left);
		return pulse != null && AiTanks.safeArea(battle, p, pulse, now) ? new AiBuffs.Cast(pulse, p) : null;
	}

	/** The wave finds at least two that fight and nobody who does not. */
	private static boolean clear(AiBattle battle, Player p, long now)
	{
		if (strip(p, 40).stream().anyMatch(c -> c instanceof Monster m && !m.isAlikeDead() && !AiTanks.awake(battle, m, now))) return false;
		return strip(p, 0).stream().filter(c -> c instanceof Monster m && !m.isAlikeDead()).limit(2).count() == 2;
	}

	/** Guardian's Rebuke for a wounded friend a monster beats with its hands. */
	private static AiBuffs.Cast guard(AiBattle battle, Player p, int left, long now)
	{
		Skill rebuke = p.isInParty() ? AiSpoiler.affordable(p, REBUKE, left) : null;
		if (rebuke == null) return null;
		return battle.view.threats().stream().filter(m -> AiTactics.melee(m) && AiTanks.awake(battle, m, now) && !AiBattleSkills.held(m))
			.map(AiBot::victimOf).filter(v -> v instanceof Player a && a != p && !a.isAlikeDead() && a.getCurrentHpPercent() < 70 && AiBattleSkills.canReach(p, a, rebuke))
			.min(Comparator.comparingInt(Creature::getCurrentHpPercent)).map(v -> new AiBuffs.Cast(rebuke, v)).orElse(null);
	}

	/** Between the fights: Counter Critical for the tanks, the only ones critical hits come at. The shared buff sets do not know it. */
	@Override
	void rest(Player p)
	{
		if (!is(p) || !p.isInParty() || p.isInCombat() || p.isInsideZone(ZoneId.PEACE) || AiBattle.coordinated(p) || !AiBattleSkills.ready(p)) return;
		Skill counter = AiSpoiler.affordable(p, COUNTER, p.getMaxMp() / 2);
		if (counter == null) return;
		for (Player tank : p.getParty().getMembers())
		{
			if (!AiGroup.isTank(tank) || tank.isAlikeDead() || !AiBattleSkills.canReach(p, tank, counter)) continue;
			var list = tank.getEffectList();
			BuffInfo on = list.getBuffInfoByAbnormalType(counter.getAbnormalType());
			if (on != null ? on.getTime() > 60 : list.getBuffCount() >= tank.getStat().getMaxBuffCount()) continue;
			WorldObject old = p.getTarget();
			p.setTarget(tank);
			p.useMagic(counter, false, true);
			p.setTarget(old);
			return;
		}
	}
}
