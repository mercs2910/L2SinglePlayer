package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiOrcsData.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.WorldObject;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.skill.EffectScope;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.network.serverpackets.SkillCoolTime;

/** Warcryer and Overlord: what their skills need beyond the XML, and when a companion uses them. See tools/orcs/README.md. */
public final class AiOrcs extends AiFamily
{
	private static final int LIFE = 1229, HEART = 1256, FREEZING = 1244, GREATER_SHIELD = 1389, MASS_GREATER_SHIELD = 21389;
	/** What the Curse may leave: Chaos, Dreaming Spirit, Slow, Winter, Binding, Silence, Scourge, Suspension, Despair, Disease. */
	private static final int[] SEALS = { 1096, 1097, 1099, 1104, 1208, 1246, SCOURGE, SUSPENSION, DESPAIR, DISEASE };
	/** The members this close make the skills cheaper; from one victim of the Curse to the next. */
	private static final int UNITY_RANGE = 1500, HOP = 200;
	private static final int GATE_DELAY = 300_000;

	/** The buffs come first: what is left of the mana after a skill of choice. */
	private static final double RESERVE = .3, RESERVE_RESCUE = .1, RESERVE_REST = .4;

	/** What the barriers still hold. */
	private static final Map<BuffInfo, Double> LEFT = Collections.synchronizedMap(new WeakHashMap<>());

	// The skills.

	@Override
	boolean bound(int id)
	{
		return id == SPIRIT || id == SHIELD || id == ELEMENTS;
	}

	@Override
	boolean fixed(int id)
	{
		return id == PRESERVE || id == REVENGE || id == INVINCIBLE || id == GATE;
	}

	@Override
	boolean separate(int id)
	{
		return id == FURIOUS || id == MYSTICAL || id == AVENGED || id == SCORCHED || id == PRESERVE || id == REVENGE;
	}

	public static boolean picks(Skill skill)
	{
		int id = skill.getId();
		return id == CURSE || id == BLOCKADE || id == DESPAIR || id == DISEASE || id == SCOURGE || id == SUSPENSION;
	}

	/** The stock Aura takes everybody around. */
	public static List<WorldObject> targets(Skill skill, Creature caster, List<WorldObject> found)
	{
		if (skill.getId() == CURSE) return found.isEmpty() ? found : chain(skill, caster, found.getFirst());
		int limit = skill.getAffectLimit();
		return found.size() <= limit ? found : new ArrayList<>(found.stream().sorted(Comparator.comparingDouble(o -> caster.calculateDistance3D(o))).limit(limit).toList());
	}

	/** From one enemy to the nearest next one, never farther from the first than the skill reaches. */
	private static List<WorldObject> chain(Skill skill, Creature caster, WorldObject first)
	{
		boolean arena = caster.isInsideZone(ZoneId.PVP) && !caster.isInsideZone(ZoneId.SIEGE);
		List<WorldObject> chain = new ArrayList<>(List.of(first)), rest = new ArrayList<>();
		for (Creature c : World.getVisibleObjectsInRange(first, Creature.class, skill.getAffectRange()))
			if ((c.isAttackable() || c.isPlayable()) && !c.isAlikeDead() && Skill.checkForAreaOffensiveSkills(caster, c, skill, arena)) rest.add(c);
		for (int limit = skill.getAffectLimit(); chain.size() < limit;)
		{
			WorldObject last = chain.getLast();
			WorldObject next = rest.stream().min(Comparator.comparingDouble(o -> last.calculateDistance3D(o))).orElse(null);
			if (next == null || last.calculateDistance3D(next) > HOP) break;
			chain.add(next);
			rest.remove(next);
		}
		return chain;
	}

	/** Before the effects of a finished cast. Returns those who still get the effects of the skill itself. */
	public static Collection<WorldObject> used(Creature caster, Skill skill, Collection<WorldObject> targets)
	{
		switch (skill.getId())
		{
			case REVENGE:
				return unlocked(caster, targets, AVENGED, 1);
			case INVINCIBLE:
				return unlocked(caster, targets, SCORCHED, skill.getLevel());
			case CLEARANCE:
				for (WorldObject o : targets) cleanse(o.asCreature(), skill.getLevel());
				return List.of();
			case SACRIFICE:
				for (WorldObject o : targets) take(caster, o.asCreature());
				return List.of();
			case CURSE:
				for (WorldObject o : targets) curse(caster, o.asCreature(), skill);
				return List.of();
			case GATE:
				if (caster instanceof Player p)
				{
					p.updatePvPStatus();
					p.getAI().clientStartAutoAttack();
				}
				return targets;
			default:
				return targets;
		}
	}

	/** Whoever had this protection lately does not get it again. */
	private static Collection<WorldObject> unlocked(Creature caster, Collection<WorldObject> targets, int lock, int rank)
	{
		List<WorldObject> free = targets.stream().filter(o -> !o.asCreature().isAffectedBySkill(lock)).toList();
		for (WorldObject o : free) SkillData.getInstance().getSkill(lock, rank).applyEffects(caster, o.asCreature());
		return free;
	}

	private static List<BuffInfo> ailments(Creature c)
	{
		List<BuffInfo> found = new ArrayList<>(c.getEffectList().getDebuffs());
		found.removeIf(on -> !on.getSkill().isDebuff() || !on.getSkill().canBeDispeled());
		return found.reversed();
	}

	/** The newest one for sure, every further one with a chance of a half. */
	private static void cleanse(Creature target, int most)
	{
		int n = 0;
		for (BuffInfo on : ailments(target))
		{
			if (n > 0 && Rnd.nextBoolean()) continue;
			target.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, on.getSkill().getId());
			if (++n >= most) return;
		}
	}

	/** They go on for the rest of their time, without another roll of the resistance. */
	private static void take(Creature caster, Creature target)
	{
		if (caster == target) return;
		for (BuffInfo on : ailments(target))
		{
			Skill skill = on.getSkill();
			int left = on.getTime();
			target.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, skill.getId());
			if (left <= 0) continue;
			BuffInfo moved = new BuffInfo(on.getEffector(), caster, skill);
			moved.setAbnormalTime(left);
			skill.applyEffectScope(EffectScope.GENERAL, moved, false, true);
			caster.getEffectList().add(moved);
		}
	}

	/** The blow first: it would wake the one that falls asleep. */
	private static void curse(Creature caster, Creature target, Skill skill)
	{
		skill.applyEffects(caster, target);
		Skill seal = target.isAlikeDead() ? null : caster.getKnownSkill(SEALS[Rnd.get(SEALS.length)]);
		if (seal != null) seal.applyEffects(caster, target);
	}

	/** Two protections of different kinds that Lu4 does not let work together. */
	private static boolean apart(Skill a, Skill b)
	{
		int id = b.getId();
		boolean counter = b.getAbnormalType() == AbnormalType.COUNTER_CRITICAL;
		return a.getId() == SPIRIT ? counter || id == SHIELD
			: a.getId() == SHIELD && (counter || id == SPIRIT || id == EARTH_CHANT || id == EARTH || id == GREATER_SHIELD || id == MASS_GREATER_SHIELD);
	}

	/** The newer of the two stays. */
	public static void replace(Skill skill, Creature target)
	{
		if (skill.getAbnormalType().isNone() || !skill.isContinuous()) return;
		for (BuffInfo on : new ArrayList<>(target.getEffectList().getBuffs()))
			if (apart(skill, on.getSkill()) || apart(on.getSkill(), skill)) target.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, on.getSkill().getId());
	}

	private static BuffInfo revenge(Creature target)
	{
		BuffInfo on = target.isPlayable() ? target.getEffectList().getBuffInfoByAbnormalType(AbnormalType.WILL) : null;
		return on != null && on.getSkill().getId() == REVENGE ? on : null;
	}

	/** HP and CP before the damage, 0 - nothing is returned. The same rules as for Rhythm of Reflection. */
	public static double beforeDamage(Creature target, Creature attacker)
	{
		return attacker == null || attacker == target || target.isInvul() || revenge(target) == null
			|| (attacker.isRaid() && target.getLevel() > attacker.getLevel() + 8) ? 0 : target.getCurrentHp() + target.getCurrentCp();
	}

	public static void reflect(Creature target, Creature attacker, double before, double incoming)
	{
		BuffInfo on = revenge(target);
		if (on == null || attacker.isDead() || attacker.isInvul()) return;
		double lost = Math.min(incoming, before - target.getCurrentHp() - target.getCurrentCp());
		int damage = (int) (lost * REFLECTED[Math.min(on.getSkill().getLevel(), REFLECTED.length) - 1] / 100); // An enchanted one starts at 101.
		if (damage > 0) attacker.reduceCurrentHp(damage, target, true, false, null);
	}

	private static BuffInfo preserved(Creature c)
	{
		BuffInfo on = c.isPlayer() ? c.getEffectList().getBuffInfoByAbnormalType(AbnormalType.MULTI_BUFF_A) : null;
		return on != null && on.getSkill().getId() == PRESERVE ? on : null;
	}

	/** What the barrier lets through. The price of own skills in HP is no damage. */
	public static double shielded(Player target, Creature attacker, double amount)
	{
		BuffInfo on = attacker == null || attacker == target ? null : preserved(target);
		if (on == null) return amount;
		double[] through = { amount };
		LEFT.compute(on, (_, had) -> {
			double left = had == null ? BARRIER[on.getSkill().getLevel() - 1] : had, taken = Math.min(left, amount);
			through[0] = amount - taken;
			return left - taken;
		});
		return through[0];
	}

	public static double castTime(Creature caster)
	{
		return preserved(caster) == null ? 1 : .85;
	}

	public static double manaDamage(Creature target)
	{
		return preserved(target) == null ? 1 : .5;
	}

	/** Unity of Pa'agrio: the share of the mana that is still paid. */
	public static double unity(Creature actor, Skill skill)
	{
		if (skill.isDance() || !(actor instanceof Player p) || !p.isInParty() || p.getKnownSkill(UNITY) == null) return 1;
		int near = 0;
		for (Player m : p.getParty().getMembers()) if (!m.isAlikeDead() && (m == p || p.calculateDistance3D(m) <= UNITY_RANGE)) near++;
		return near < 2 ? 1 : 1 - UNITY_CUT[Math.min(near - 2, UNITY_CUT.length - 1)] / 100.;
	}

	/** Called before the newcomer is added: the second member makes a party of the first one too. */
	public static void joined(Party party, Player player)
	{
		if (party.getMemberCount() == 1) delay(party.getLeader());
		delay(player);
	}

	private static void delay(Player p)
	{
		Skill gate = p == null ? null : p.getKnownSkill(GATE);
		if (gate == null || p.getSkillRemainingReuseTime(gate.getReuseHashCode()) >= GATE_DELAY) return;
		p.addTimeStamp(gate, GATE_DELAY);
		p.disableSkill(gate, GATE_DELAY);
		p.sendPacket(new SkillCoolTime(p));
	}

	// The companion. The Motives, Gate Chant and Seal of Disease, Scourge and Suspension do little against monsters: they are left to a live player.

	private static boolean is(Player p)
	{
		return p.getKnownSkill(FURY) != null || p.getKnownSkill(UNITY) != null;
	}

	private static Skill able(Player p, int id, double kept)
	{
		Skill s = AiSpoiler.affordable(p, id, (int) (p.getMaxMp() * kept));
		return s != null && ready(p, s) && (s.getItemConsumeId() == 0 || p.getInventory().getInventoryItemCount(s.getItemConsumeId(), -1) >= s.getItemConsumeCount()) ? s : null;
	}

	/** Cannot act at all, or carries several ailments at once. */
	private static boolean suffers(Player ally)
	{
		List<BuffInfo> on = ailments(ally);
		return !on.isEmpty() && (on.size() > 1 || ally.isStunned() || ally.isSleeping() || ally.isParalyzed() || ally.isRooted() || ally.isMuted());
	}

	@Override
	AiBuffs.Cast rescue(AiBattle battle, Player p, long now)
	{
		if (!is(p) || !p.isInParty() || battle.view.threats().isEmpty()) return null;
		List<Player> allies = battle.view.allies().stream().filter(a -> !a.isAlikeDead() && a.getParty() == p.getParty())
			.sorted(Comparator.comparingInt(Player::getCurrentHpPercent)).toList();
		Skill flames = able(p, INVINCIBLE, 0);
		if (flames != null && allies.stream().filter(a -> a.getCurrentHpPercent() < 40 && battle.view.attackers(a) > 0 && !a.isAffectedBySkill(SCORCHED)
			&& p.calculateDistance3D(a) < flames.getAffectRange()).count() >= 3 && AiBattleSkills.canReach(p, p, flames)) return new AiBuffs.Cast(flames, p);
		Skill impact = able(p, IMPACT, 0), preserve = able(p, PRESERVE, 0);
		for (Player a : allies)
		{
			if (a.getCurrentHpPercent() > 55) break;
			if (impact != null && a.getCurrentHpPercent() <= 50 && AiBattleSkills.canReach(p, a, impact)) return new AiBuffs.Cast(impact, a);
			if (preserve != null && battle.view.attackers(a) > 0 && preserved(a) == null && (a == p || p.getCurrentHp() - preserve.getHpConsume() > p.getMaxHp() * .5)
				&& p.getCurrentHp() - preserve.getHpConsume() > p.getMaxHp() * .3 && AiBattleSkills.canReach(p, a, preserve)) return new AiBuffs.Cast(preserve, a);
		}
		Skill clear = able(p, CLEARANCE, RESERVE_RESCUE), take = able(p, SACRIFICE, RESERVE_RESCUE);
		for (Player a : allies)
		{
			if (!suffers(a)) continue;
			if (clear != null && AiBattleSkills.canReach(p, a, clear)) return new AiBuffs.Cast(clear, a);
			// He falls out of the fight himself: only for the two the party cannot do without.
			if (take != null && a != p && (AiGroup.isTank(a) || AiGroup.isHealer(a)) && ailments(p).isEmpty() && AiBattleSkills.canReach(p, a, take))
				return new AiBuffs.Cast(take, a);
		}
		return null;
	}

	@Override
	AiBuffs.Cast choose(AiBattle battle, Player p, long now)
	{
		Monster focus = battle.view.focus();
		if (focus == null || !is(p) || !AiTanks.awake(battle, focus, now)) return null;
		List<Monster> threats = battle.view.threats();
		if (!focus.isRaid() && threats.size() < 3) return null;
		Skill revenge = p.isInParty() ? able(p, REVENGE, RESERVE) : null;
		if (revenge != null && (focus.isRaid() || threats.size() >= 5) && p.getParty().getMembers().stream().anyMatch(m -> battle.view.attackers(m) > 0
			&& !m.isAffectedBySkill(AVENGED) && p.calculateDistance3D(m) < revenge.getAffectRange())) return new AiBuffs.Cast(revenge, p);
		Skill despair = able(p, DESPAIR, RESERVE);
		if (despair != null && !focus.isAffectedBySkill(DESPAIR) && AiTanks.safeArea(battle, p, despair, now)) return new AiBuffs.Cast(despair, p);
		Skill blockade = able(p, BLOCKADE, RESERVE);
		if (blockade != null && battle.view.lowest() < 70 && AiTanks.safeArea(battle, p, blockade, now)) return new AiBuffs.Cast(blockade, p);
		for (int id : new int[]{ONSLAUGHT, CURSE})
		{
			Skill s = able(p, id, RESERVE);
			if (s != null && AiBattleSkills.canReach(p, focus, s) && AiTanks.safeArea(battle, focus, s, now)) return new AiBuffs.Cast(s, focus);
		}
		// Great Fury answers to it: at the start, for a party that hits.
		Skill freezing = p.getKnownSkill(FURY) != null && p.isInParty() && !AiBattleSet.Need.of(p).magic() ? able(p, FREEZING, RESERVE) : null;
		return freezing != null && focus.getCurrentHpPercent() > 60 && !focus.isAffectedBySkill(FREEZING) && !p.isAffectedBySkill(FURIOUS)
			&& AiBattleSkills.canReach(p, focus, freezing) ? new AiBuffs.Cast(freezing, focus) : null;
	}

	/** The long party buffs of their own; the rest of the buffs is chosen by AiBattleSet. */
	@Override
	void rest(Player p)
	{
		if (!is(p) || p.isInCombat() || !p.isInParty() || p.isInsideZone(ZoneId.PEACE) || AiBattle.coordinated(p) || !AiBattleSkills.ready(p)) return;
		List<Player> members = p.getParty().getMembers();
		for (int id : new int[]{SPIRIT, SHIELD, ELEMENTS})
		{
			Skill s = able(p, id, RESERVE_REST);
			if (s == null) continue;
			List<Player> near = members.stream().filter(m -> !m.isAlikeDead() && p.calculateDistance3D(m) < s.getAffectRange()).toList();
			if (near.size() * 3 < members.size() * 2 || near.stream().noneMatch(m -> due(m, s))) continue;
			p.useMagic(s, false, true);
			return;
		}
	}

	/** A protection that this one would push out stays: otherwise two buffers replace each other for ever. */
	private static boolean due(Player m, Skill s)
	{
		if (m.getEffectList().getBuffs().stream().anyMatch(on -> apart(s, on.getSkill()) || apart(on.getSkill(), s))) return false;
		BuffInfo on = m.getEffectList().getBuffInfoByAbnormalType(s.getAbnormalType());
		return on == null || on.getTime() <= 60;
	}
}
