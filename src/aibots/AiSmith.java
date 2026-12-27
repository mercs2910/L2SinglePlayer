package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiSmithData.*;

import java.util.Collection;
import java.util.List;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;

/** The smith and his golem: what his skills need beyond their XML, and when a companion uses them. See tools/smith/README.md. */
public final class AiSmith
{
	/** A share of the mana stays for the golem and the party buffs. */
	private static final double RESERVE = .25;

	/** From the middle of the golem to the middle of the second enemy. */
	public static final int REACH = 120;

	private AiSmith() {}

	// The skills.

	static boolean party(int id)
	{
		return id == WEAPON || id == ARMOR;
	}

	static boolean fixed(int id)
	{
		return party(id) || id == SPIRIT || id == CRUSH || id == QUAKE || id == WRATH || id == BRAVE || id == SECRET;
	}

	/** Every trigger of Forge Guardian raises the critical damage by one step. */
	public static Skill next(Creature actor, Skill skill)
	{
		if (skill == null || skill.getId() != HEAT) return skill;
		BuffInfo on = actor.getEffectList().getBuffInfoByAbnormalType(AbnormalType.T_CRT_DMG_UP);
		return on == null ? skill : SkillData.getInstance().getSkill(HEAT, Math.min(HEATS, on.getSkill().getLevel() + 1));
	}

	/** A golem of rank 5 and above hits two enemies. */
	public static boolean pair(Creature actor)
	{
		return actor.isServitor() && actor.getId() >= PAIR_FROM && actor.getId() <= LAST_GOLEM;
	}

	/** Takes no place among the buffs: the party buff of the smith, and the short triggers that would push a real buff out in a fight. */
	public static boolean separate(Skill skill)
	{
		int id = skill.getId();
		return party(id) || id == HEAT || id == FORCE || id == AiSpoilerData.SWIFT || AiFamily.anySeparate(id);
	}

	public static int separate(Collection<BuffInfo> buffs)
	{
		int n = 0;
		for (BuffInfo on : buffs) if (on.isInUse() && separate(on.getSkill())) n++;
		return n;
	}

	// The companion. Stances, Braveheart and Wrath only matter against players: they are left to a live smith.

	static boolean is(Player p)
	{
		return p.getKnownSkill(WEAPON) != null;
	}

	/** What a companion casts now instead of hitting, {@code null} - nothing. */
	static Skill choose(AiBattle battle, Player p, long now)
	{
		Monster focus = battle.view.focus();
		if (focus == null || !is(p) || !AiBotManager.getInstance().isBot(p)) return null;
		Skill hardened = hardened(p, true);
		if (hardened != null) return hardened;
		int left = (int) (p.getMaxMp() * RESERVE);
		Skill strike = strike(battle, p, focus, left, now);
		if (strike != null)
		{
			Skill secret = focus.isRaid() || battle.view.threats().size() >= 4 ? AiSpoiler.affordable(p, SECRET, left + AiBattleSkills.cost(strike)) : null;
			return secret != null ? secret : strike;
		}
		Skill leap = AiSpoiler.affordable(p, AiSpoilerData.LEAP, left);
		return leap != null && AiSpoiler.safeLeap(battle, p, focus, leap, now) ? leap : null;
	}

	/** Between the fights. */
	static void rest(Player p)
	{
		if (!is(p) || p.isInCombat() || !(p.isAutoPlaying() || p.isInParty()) || p.isInsideZone(ZoneId.PEACE) || !AiBotManager.getInstance().isBot(p)
			|| AiBattle.coordinated(p) || !AiBattleSkills.ready(p)) return;
		Skill hardened = hardened(p, false);
		if (hardened != null) p.useMagic(hardened, false, true);
	}

	private static Skill strike(AiBattle battle, Player p, Monster focus, int left, long now)
	{
		Skill crush = p.getCurrentHpPercent() > 55 ? AiSpoiler.affordable(p, CRUSH, left) : null;
		if (crush != null && AiBattleSkills.canReach(p, focus, crush) && AiTanks.safeArea(battle, focus, crush, now)) return crush;
		for (int id : new int[]{QUAKE, AiSpoilerData.CRUSHING})
		{
			Skill round = AiSpoiler.affordable(p, id, left);
			if (round != null && AiTanks.safeArea(battle, p, round, now)) return round;
		}
		return null;
	}

	/** The weapon for a party that hits, the armour for one that casts. In a fight only when the smith himself has neither. */
	private static Skill hardened(Player p, boolean fight)
	{
		boolean magic = p.isInParty() && AiBattleSet.Need.of(p).magic();
		Skill skill = AiSpoiler.affordable(p, magic ? ARMOR : WEAPON, 0);
		if (skill == null) return null;
		if (fight || !p.isInParty()) return due(p, 0) ? skill : null;
		List<Player> members = p.getParty().getMembers();
		List<Player> near = members.stream().filter(m -> !m.isAlikeDead() && p.calculateDistance3D(m) < skill.getAffectRange()).toList();
		return near.size() * 3 >= members.size() * 2 && near.stream().anyMatch(m -> due(m, 60)) ? skill : null;
	}

	private static boolean due(Player p, int seconds)
	{
		BuffInfo on = p.getEffectList().getBuffInfoByAbnormalType(AbnormalType.DWARF_DEFENCE_BUFF);
		return on == null || on.getTime() <= seconds;
	}
}
