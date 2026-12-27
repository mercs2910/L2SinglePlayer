package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Set;

import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;

/** Shared bard skills. Ordinary Interlude songs and debuffs retain their own rules. */
public final class AiRhythms
{
	static final int POWER = 11031, DEFENSE = 11032, CRITICAL = 11033, RAGE = 11034, BODY = 11035, BENEFIT = 11036;
	static final int DIVINE = 11037, CYCLONIC = 11038, MAGMATIC = 11039, REFLECTION = 11040, CLARITY = 11041;
	public static final int SHADOWS = 11042;
	static final int DOMINANCE = 11043, RESISTANCE = 11044;
	private static final int[] PHYSICAL = { CRITICAL, RAGE, POWER, DEFENSE, BODY, CLARITY, REFLECTION, BENEFIT, DOMINANCE };
	private static final int[] MAGIC = { RAGE, POWER, DOMINANCE, DEFENSE, CLARITY, BODY, CRITICAL, BENEFIT, REFLECTION };

	private AiRhythms() {}

	public static boolean rhythm(int id)
	{
		return id >= POWER && id <= RESISTANCE;
	}

	public static boolean ward(int id)
	{
		return (id >= DIVINE && id <= MAGMATIC) || id == RESISTANCE;
	}

	public static double price(Creature actor, double base)
	{
		for (BuffInfo effect : actor.getEffectList().getDances())
		{
			if (effect.isInUse() && rhythm(effect.getSkill().getId())) base *= 1.5;
		}
		return base;
	}

	/** Capture actual HP/CP lost. The five-argument reflected hit bypasses the two incoming damage entry points. */
	public static double beforeDamage(Creature target, Creature attacker)
	{
		if (!target.isPlayable() || target.getDanceCount() == 0 || attacker == null || target == attacker ||
			target.isInvul() || (attacker.isRaid() && target.getLevel() > attacker.getLevel() + 8)) return 0;
		BuffInfo on = target.getEffectList().getBuffInfoByAbnormalType(AbnormalType.SONG_OF_VENGEANCE);
		return on == null || on.getSkill().getId() != REFLECTION ? 0 : target.getCurrentHp() + target.getCurrentCp();
	}

	public static void reflect(Creature target, Creature attacker, double before, double incoming)
	{
		if (before <= 0 || attacker == null || attacker.isDead() || attacker.isInvul()) return;
		BuffInfo on = target.getEffectList().getBuffInfoByAbnormalType(AbnormalType.SONG_OF_VENGEANCE);
		if (on == null || on.getSkill().getId() != REFLECTION) return;
		double lost = Math.min(incoming, before - target.getCurrentHp() - target.getCurrentCp());
		int damage = (int) (lost * AiCombinedData.REFLECTION[on.getSkill().getLevel() - 1] / 100);
		if (damage > 0) attacker.reduceCurrentHp(damage, target, true, false, null);
	}

	/** Pick a pair when the party is fighting a known element, otherwise use the general ward at 75. */
	private static int protection(List<Player> members)
	{
		int pick = 0;
		for (Player p : members)
		{
			if (!(p.getTarget() instanceof Monster monster)) continue;
			for (Skill s : monster.getTemplate().getSkills().values())
			{
				if (!s.isDamage()) continue;
				int pair = switch (s.getElement())
				{
					case 0, 3 -> MAGMATIC;
					case 1, 2 -> CYCLONIC;
					case 4, 5 -> DIVINE;
					default -> 0;
				};
				if (pair == 0) continue;
				if (pick != 0 && pick != pair) return RESISTANCE;
				pick = pair;
			}
		}
		return pick == 0 ? RESISTANCE : pick;
	}

	/** Do not alternate mutually exclusive wards or cast Shadows during a hunt. */
	static AiBuffs.Cast next(Player bard, List<Player> members, Set<Integer> blocked)
	{
		List<Player> near = members.stream().filter(p -> !p.isAlikeDead() && p.getParty() == bard.getParty()
			&& bard.calculateDistance3D(p) <= 900).toList();
		int vote = 0;
		for (Player p : near)
		{
			if (AiGroup.isSupport(p) || AiGroup.isTank(p) || AiBuffs.isDancer(p)) continue;
			vote += AiBuffs.profileOf(p).mage() && AiTactics.role(p) != AiTactics.Role.SUMMONER ? 1 : -1;
		}
		int[] order = vote > 0 ? MAGIC : PHYSICAL;
		for (int i = 0; i <= order.length; i++)
		{
			int id = i == 5 ? protection(near) : order[i > 5 ? i - 1 : i];
			Skill s = bard.getKnownSkill(id);
			if (s == null || blocked.contains(id) || bard.isSkillDisabled(s)) continue;
			double cost = bard.getStat().getMpConsume(s);
			if (bard.getCurrentMp() < cost || (i >= 5 && bard.getCurrentMp() - cost < bard.getMaxMp() * .25)) continue;
			if (ward(id) && near.stream().anyMatch(p -> p.getEffectList().getBuffInfoByAbnormalType(s.getAbnormalType()) != null)) continue;
			// Never renew early at the full, compounded cost. Another bard can still upgrade a lower rank.
			if (near.stream().allMatch(p -> active(p, s))) continue;
			if (near.stream().anyMatch(p -> p != bard && AiBotManager.getInstance().isBot(p) && stronger(p, s))) continue;
			return new AiBuffs.Cast(s, bard);
		}
		return null;
	}

	private static boolean active(Player p, Skill s)
	{
		BuffInfo on = p.getEffectList().getBuffInfoByAbnormalType(s.getAbnormalType());
		return on != null && on.getSkill().getAbnormalLevel() >= s.getAbnormalLevel();
	}

	private static boolean stronger(Player p, Skill s)
	{
		Skill other = p.getKnownSkill(s.getId());
		return other != null && other.getLevel() > s.getLevel() && !p.isSkillDisabled(other)
			&& p.getCurrentMp() >= p.getStat().getMpConsume(other);
	}
}
