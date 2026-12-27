package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiHealersData.*;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.entity.WorldObject;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.mechanics.effects.AbstractEffect;
import org.l2jmobius.gameserver.mechanics.effects.EffectType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.targets.TargetType;
import org.l2jmobius.gameserver.mechanics.stats.Stat;
import org.l2jmobius.gameserver.network.SystemMessageId;
import org.l2jmobius.gameserver.network.serverpackets.SkillCoolTime;
import org.l2jmobius.gameserver.network.serverpackets.SystemMessage;

/**
 * The Bishop and both Elders after Lu4: what their skills need beyond their XML. See tools/healers/README.md.
 * When a companion uses them is in {@link AiHealersPlan}.
 */
public final class AiHealers extends AiFamily
{
	private static final Set<Integer> BOUND = Set.of(DIVINE_WARD, INVOCATION, MIRACLE, FIELD, MASS_RECHARGE, BLESSING),
		FIXED = Set.of(ENLIGHT, REPLENISH, INVOCATION, BLOOD, SACRIFICE, SALVATION, CELESTIAL),
		SEPARATE = Set.of(ENLIGHT, DIVINE, REPLENISH, INVOCATION, BLOOD, VAMPIRE, GAIN);
	/** Half of the width of Wave of Atonement. */
	private static final int SIDE = 100;
	/** Whose healing spell works at this moment in this thread. */
	private static final ThreadLocal<Player> HEALER = new ThreadLocal<>();
	/** Died under Salvation. Rewritten by every death. */
	private static final Set<Player> SAVED = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

	@Override
	boolean bound(int id)
	{
		return BOUND.contains(id);
	}

	@Override
	boolean fixed(int id)
	{
		return FIXED.contains(id);
	}

	@Override
	boolean separate(int id)
	{
		return SEPARATE.contains(id);
	}

	@Override
	AiBuffs.Cast rescue(AiBattle battle, Player p, long now)
	{
		return AiGroup.isHealer(p) ? AiHealersPlan.rescue(battle, p, now) : null;
	}

	@Override
	AiBuffs.Cast choose(AiBattle battle, Player p, long now)
	{
		return AiGroup.isHealer(p) ? AiHealersPlan.choose(battle, p, now) : null;
	}

	@Override
	void rest(Player p)
	{
		if (AiGroup.isHealer(p)) AiHealersPlan.rest(p);
	}

	// Called by the core, see tools/healers/hooks.ps1.

	/** An instant effect of a skill begins. A healing spell knows its healer meanwhile; potions and items do not. */
	public static void start(AbstractEffect effect, BuffInfo info)
	{
		boolean spell = effect.getEffectType() == EffectType.HEAL && info.getSkill().isMagic() && info.getEffector() instanceof Player;
		if (spell) HEALER.set((Player) info.getEffector());
		try
		{
			effect.onStart(info.getEffector(), info.getEffected(), info.getSkill());
		}
		finally
		{
			if (spell) HEALER.remove();
		}
	}

	/** The healing goes out stronger under Enlightenment and Divine Power. */
	public static double outgoing(double amount)
	{
		Player healer = HEALER.get();
		if (healer == null) return amount;
		if (healer.isAffectedBySkill(ENLIGHT)) amount *= 1.4;
		BuffInfo divine = healer.getEffectList().getBuffInfoBySkillId(DIVINE);
		return divine == null ? amount : amount + DIVINE_HEAL[divine.getSkill().getLevel() - 1];
	}

	/** A skill has worked on all its targets, and there may be none. */
	public static void landed(Skill skill, Creature caster, Collection<WorldObject> targets)
	{
		if (!(caster instanceof Player p)) return;
		switch (skill.getId())
		{
			case WAVE -> atone(p, skill, 5, WAVE_HEAL[skill.getLevel() - 1]);
			case CIRCLET -> atone(p, skill, 10, CIRCLET_HEAL[skill.getLevel() - 1]);
			case LAPSE -> shorten(targets, 50);
			case MASS_VITALIZE, MASS_PURIFY -> shorten(targets, 15);
			case INVOCATION, REST -> share(p, skill, p.getKnownSkill(skill.getId() == REST ? INVOCATION : REST));
			default -> {}
		}
	}

	/** The stock handlers return everybody around: 6-18 for the light, 8-20 for the thorns, the nearest first. */
	public static void narrow(Skill skill, Creature caster, List<WorldObject> found)
	{
		int id = skill.getId();
		if (id != WAVE && id != CIRCLET && id != THORN || found.isEmpty()) return;
		if (id == WAVE) found.removeIf(o -> !ahead(caster, o));
		int limit = id == THORN ? Rnd.get(8, 20) : Rnd.get(6, 18);
		if (found.size() <= limit) return;
		found.sort(Comparator.comparingDouble(o -> caster.calculateDistance3D(o)));
		found.subList(limit, found.size()).clear();
	}

	/** Lord of Vampire and Eva's Replenishment give a share of the damage back. */
	public static void struck(Creature victim, double damage, Creature attacker, Skill skill, boolean overTime)
	{
		if (!(attacker instanceof Player p) || p == victim || damage <= 0 || p.isAlikeDead()) return;
		BuffInfo blood = p.getEffectList().getBuffInfoBySkillId(VAMPIRE);
		if (blood != null) restore(p, damage * VAMPIRE_PART[blood.getSkill().getLevel() - 1] / 100, false);
		if (!overTime && skill != null && skill.isMagic() && skill.getTargetType() == TargetType.ONE && victim instanceof Monster && p.isAffectedBySkill(REPLENISH))
			p.setCurrentMp(Math.min(p.getMaxMp(), p.getCurrentMp() + damage * .1));
	}

	public static void fallen(Creature dead)
	{
		if (!(dead instanceof Player p)) return;
		if (p.isAffectedBySkill(SALVATION)) SAVED.add(p);
		else SAVED.remove(p);
	}

	/** Salvation gives everything back, not the share of an ordinary resurrection. */
	public static void revived(Player p, double power)
	{
		if (!SAVED.remove(p) || power < 100) return;
		p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
		p.setCurrentCp(p.getMaxCp());
	}

	// What the skills do.

	/** In the strip in front of the caster. */
	static boolean ahead(Creature caster, WorldObject o)
	{
		double angle = Math.toRadians(caster.getHeading() / 65536. * 360), dx = o.getX() - caster.getX(), dy = o.getY() - caster.getY();
		return dx * Math.cos(angle) + dy * Math.sin(angle) >= 0 && Math.abs(dy * Math.cos(angle) - dx * Math.sin(angle)) <= SIDE;
	}

	static boolean covered(Player p, Player member, Skill skill)
	{
		return !member.isAlikeDead() && (member == p || p.calculateDistance3D(member) <= skill.getAffectRange() && (skill.getId() != WAVE || ahead(p, member)));
	}

	private static void atone(Player p, Skill skill, int share, int plus)
	{
		HEALER.set(p);
		try
		{
			for (Player m : p.isInParty() ? List.copyOf(p.getParty().getMembers()) : List.of(p))
				if (covered(p, m, skill)) restore(m, m.calcStat(Stat.HEAL_EFFECT, m.getMaxHp() * share / 100. + plus, null, null), true);
		}
		finally
		{
			HEALER.remove();
		}
	}

	private static void restore(Player m, double amount, boolean tell)
	{
		if (m.isInvul()) return;
		amount = Math.min(amount, m.getMaxRecoverableHp() - m.getCurrentHp());
		if (amount < 1) return;
		m.setCurrentHp(m.getCurrentHp() + amount);
		if (!tell) return;
		SystemMessage sm = new SystemMessage(SystemMessageId.S1_HP_HAS_BEEN_RESTORED);
		sm.addInt((int) amount);
		m.sendPacket(sm);
	}

	/** Everything a cure could take off lasts so much less. The timer of an effect reads its length every second. */
	private static void shorten(Collection<WorldObject> targets, int percent)
	{
		for (WorldObject o : targets)
		{
			if (!(o instanceof Creature c)) continue;
			boolean changed = false;
			for (BuffInfo on : c.getEffectList().getDebuffs())
			{
				if (!removable(on)) continue;
				on.setAbnormalTime(on.getAbnormalTime() - on.getTime() * percent / 100);
				changed = true;
			}
			if (changed) c.getEffectList().updateEffectIcons(false);
		}
	}

	static boolean removable(BuffInfo on)
	{
		return on.getSkill().isDebuff() && on.getSkill().canBeDispeled() && on.getAbnormalTime() > 0;
	}

	private static void share(Player p, Skill used, Skill other)
	{
		if (other == null) return;
		p.addTimeStamp(other, Math.max(p.getSkillRemainingReuseTime(used.getReuseHashCode()), p.getSkillRemainingReuseTime(other.getReuseHashCode())));
		p.sendPacket(new SkillCoolTime(p));
	}
}
