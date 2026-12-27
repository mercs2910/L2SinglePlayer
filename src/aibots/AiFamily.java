package org.l2jmobius.gameserver.aibots;

import java.util.List;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.mechanics.skill.Skill;

/**
 * The own skills of one group of professions after Lu4 (tools/bards, knights, healers, prophet, orcs): everything the shared code asks about them.
 * check.py and arena.py --family build one group without the others, so shared code never names a group itself.
 */
abstract class AiFamily
{
	static final List<AiFamily> ALL = List.of(new AiBards(), new AiKnights(), new AiHealers(), new AiProphet(), new AiOrcs());

	/** The effect ends when the caster and its bearer are no longer in one party. */
	boolean bound(int id)
	{
		return false;
	}

	/** The reuse is not shortened by anything. */
	boolean fixed(int id)
	{
		return false;
	}

	/** Takes no place among the buffs: triggers and short effects that would push a real buff out in a fight. */
	boolean separate(int id)
	{
		return false;
	}

	/** Before the heals of this moment: what saves a life. {@code null} - nothing. */
	AiBuffs.Cast rescue(AiBattle battle, Player p, long now)
	{
		return null;
	}

	/** After the heals and the taunts, before the ordinary rotation. {@code null} - nothing. */
	AiBuffs.Cast choose(AiBattle battle, Player p, long now)
	{
		return null;
	}

	/** Between the fights, for every tracked bot. */
	void rest(Player p) {}

	static boolean anyBound(int id)
	{
		for (AiFamily f : ALL) if (f.bound(id)) return true;
		return false;
	}

	static boolean anyFixed(int id)
	{
		for (AiFamily f : ALL) if (f.fixed(id)) return true;
		return false;
	}

	static boolean anySeparate(int id)
	{
		for (AiFamily f : ALL) if (f.separate(id)) return true;
		return false;
	}

	static AiBuffs.Cast next(AiBattle battle, Player p, long now, boolean rescue)
	{
		if (!AiBotManager.getInstance().isBot(p)) return null;
		for (AiFamily f : ALL)
		{
			AiBuffs.Cast cast = rescue ? f.rescue(battle, p, now) : f.choose(battle, p, now);
			if (cast != null) return cast;
		}
		return null;
	}

	static void between(Player p)
	{
		if (AiBotManager.getInstance().isBot(p)) for (AiFamily f : ALL) f.rest(p);
	}

	static boolean ready(Player p, Skill s)
	{
		return s != null && !p.isSkillDisabled(s) && p.getCurrentMp() >= AiBattleSkills.cost(s) && p.getCurrentHp() > s.getHpConsume();
	}
}
