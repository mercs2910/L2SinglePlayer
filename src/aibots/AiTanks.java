package org.l2jmobius.gameserver.aibots;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;

/** The three party effects share a slot. Crusher is a separate offensive skill. */
public final class AiTanks
{
	static final int FLAME = 11051, EVA = 11052, SPIRIT = 11053;
	public static final int CRUSHER = 11054;
	static final int ANGELIC = 406;

	private AiTanks() {}

	static boolean support(int id)
	{
		return id == FLAME || id == EVA || id == SPIRIT;
	}

	public static boolean fixed(int id)
	{
		return support(id) || id == CRUSHER || AiSpoiler.fixed(id) || AiSmith.fixed(id) || AiFamily.anyFixed(id);
	}

	public static double manaDamage(Creature victim, double amount)
	{
		BuffInfo buff = victim.getEffectList().getBuffInfoByAbnormalType(AbnormalType.KNIGHT_AURA);
		if (buff == null || !buff.isInUse() || buff.getSkill().getId() != EVA) return amount;
		return amount * (100 - AiCombinedData.MANA_RESIST[buff.getSkill().getLevel() - 1]) / 100;
	}

	/** Only companions decide automatically when to spend HP or the long party cooldown. */
	static Skill choose(AiBattle battle, Player tank, long now)
	{
		AiBattle.View view = battle.view;
		if (tank.getLevel() < 68 || view.threats().isEmpty() || !AiBotManager.getInstance().isBot(tank)) return null;
		Skill crusher = tank.getKnownSkill(CRUSHER);
		if (crusher != null) return ready(tank, crusher) && safeArea(battle, tank, crusher, now) ? crusher : null;
		if (!tank.isInParty()) return null;
		Skill skill = tank.getKnownSkill(EVA);
		if (skill == null) skill = tank.getKnownSkill(FLAME);
		if (skill == null) skill = tank.getKnownSkill(SPIRIT);
		if (skill == null || !ready(tank, skill)) return null;
		boolean heal = skill.getId() == EVA;
		if (tank.getCurrentHp() - skill.getHpConsume() < tank.getMaxHp() * (heal ? .10 : .45)) return null;
		if (skill.getId() == FLAME && tank.isAffectedBySkill(ANGELIC)) return null;

		int near = 0, injured = 0, lowest = 100;
		for (Player member : view.allies())
		{
			if (member.isAlikeDead() || member.getParty() != tank.getParty() || tank.calculateDistance3D(member) > skill.getAffectRange()) continue;
			if (member.getEffectList().getBuffInfoByAbnormalType(AbnormalType.KNIGHT_AURA) != null) return null;
			if (member != tank && member.isCastingNow() && member.getLastSkillCast() != null && support(member.getLastSkillCast().getId())) return null;
			near++;
			int hp = member.getCurrentHpPercent();
			if (hp < 72) injured++;
			lowest = Math.min(lowest, hp);
		}
		if (near < 2) return null;
		if (heal) return lowest <= 50 || injured >= 2 ? skill : null;
		boolean boss = view.focus() != null && view.focus().isRaid();
		// Don't reduce incoming healing when the party already needs a rescue.
		if (lowest < 55 || (!boss && view.threats().size() < 3)) return null;
		if (skill.getId() == SPIRIT && lowest < 72) return null;
		return skill;
	}

	private static boolean ready(Player tank, Skill s)
	{
		return !tank.isSkillDisabled(s) && tank.getCurrentMp() >= tank.getStat().getMpConsume(s);
	}

	/** Fights the party already, and nobody has put or is putting it to sleep. */
	static boolean awake(AiBattle battle, Monster m, long now)
	{
		return battle.view.threats().contains(m) && !m.isSleeping() && !AiCrewFight.slept(m) && !battle.ledger.pendingControl(m, now, true);
	}

	/** Around the fighter himself or around the monster a strike goes to. */
	static boolean safeArea(AiBattle battle, Creature center, Skill skill, long now)
	{
		int close = 0;
		boolean boss = false;
		if (center instanceof Monster target)
		{
			if (!awake(battle, target, now)) return false;
			close++;
			boss = target.isRaid();
		}
		for (Monster m : World.getVisibleObjectsInRange(center, Monster.class, skill.getAffectRange() + 40))
		{
			if (m.isAlikeDead()) continue;
			if (!awake(battle, m, now)) return false;
			if (center.calculateDistance3D(m) > skill.getAffectRange()) continue;
			close++;
			boss |= m.isRaid();
		}
		return boss || close >= 2;
	}
}
