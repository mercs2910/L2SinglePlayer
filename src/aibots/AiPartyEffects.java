package org.l2jmobius.gameserver.aibots;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.network.serverpackets.SkillCoolTime;

/** Effects bound to the actual caster's party, including party members' summons. */
public final class AiPartyEffects
{
	private static final int[] BOUND = { AiRhythms.DIVINE, AiRhythms.CYCLONIC, AiRhythms.MAGMATIC,
		AiRhythms.RESISTANCE, AiTanks.FLAME, AiTanks.EVA, AiTanks.SPIRIT, AiSmithData.WEAPON, AiSmithData.ARMOR };
	private static final List<AbnormalType> TYPES = List.of(AbnormalType.SONG_OF_ELEMENTAL, AbnormalType.KNIGHT_AURA, AbnormalType.DWARF_ATTACK_BUFF,
		AbnormalType.DWARF_DEFENCE_BUFF);
	private static final Map<Player, Long> JOIN_DELAY = Collections.synchronizedMap(new WeakHashMap<>());

	private AiPartyEffects() {}

	public static boolean bound(int id)
	{
		return AiRhythms.ward(id) || AiTanks.support(id) || id == AiSpoilerData.TOSS || AiSmith.party(id);
	}

	/** Checked once on the request and again immediately before instant healing or buffs. */
	public static boolean allowed(int id, Creature source, Creature target)
	{
		if (!bound(id)) return true;
		if (source == null || target == null) return false;
		Party party = source.getParty();
		if (party == null || party.getMemberCount() < 2)
			return !AiTanks.support(id) && (source == target || source == target.asPlayer());
		return party == target.getParty() && party.getMembers().contains(source.asPlayer())
			&& party.getMembers().contains(target.asPlayer());
	}

	public static void joined(Player player)
	{
		remove(player, null);
		JOIN_DELAY.put(player, System.currentTimeMillis() + 30000);
		boolean changed = false;
		for (int id : BOUND)
		{
			Skill s = player.getKnownSkill(id);
			if (s != null && player.getSkillRemainingReuseTime(s.getReuseHashCode()) < 30000)
			{
				player.addTimeStamp(s, 30000);
				changed = true;
			}
		}
		if (changed) player.sendPacket(new SkillCoolTime(player));
	}

	/** Mobius normally keys cooldowns by both skill and rank. Levelling during a
	 * fight must not reset a fixed cooldown or the joining delay. */
	public static void learning(Player player, Skill next)
	{
		if (next == null || (!bound(next.getId()) && !AiTanks.fixed(next.getId()))) return;
		Skill old = player.getKnownSkill(next.getId());
		if (old == next) return;
		long wait = bound(next.getId()) && player.isInParty() ? JOIN_DELAY.getOrDefault(player, 0L) - System.currentTimeMillis() : 0;
		if (old != null)
		{
			wait = Math.max(wait, player.getSkillRemainingReuseTime(old.getReuseHashCode()));
			if (old.getReuseHashCode() != next.getReuseHashCode()) player.removeTimeStamp(old);
		}
		if (wait > 0 && player.getSkillRemainingReuseTime(next.getReuseHashCode()) < wait) player.addTimeStamp(next, wait);
	}

	public static void left(Player player, Party party)
	{
		JOIN_DELAY.remove(player);
		remove(player, null);
		boolean disband = party.getMemberCount() == 1;
		for (Player member : party.getMembers())
		{
			if (disband) JOIN_DELAY.remove(member);
			remove(member, disband ? null : player);
		}
	}

	private static void remove(Creature member, Player source)
	{
		var list = member.getEffectList();
		synchronized (list)
		{
			for (AbnormalType type : TYPES)
			{
				BuffInfo on = list.getBuffInfoByAbnormalType(type);
				if (on != null && bound(on.getSkill().getId()) && (source == null || source == on.getEffector()))
					list.stopSkillEffects(SkillFinishType.REMOVED, on.getSkill().getId());
			}
		}
		if (member instanceof Player p && p.getSummon() != null) remove(p.getSummon(), source);
	}
}
