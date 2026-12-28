package org.l2jmobius.gameserver.aibots;

import java.util.Set;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.geoengine.GeoEngine;

/** Trial of the Pilgrim, Essence of Flame. The other side of the temple wall is a different hunting room. */
final class AiPilgrimQuest
{
	static final int ARRIVE = 150;
	// Learned pairs first. Both classes get Rampage and Magic even without the original spells.
	private static final int[] BUFFS = {11001, 11002, 11007, 11003, 1191, 11004, 1040, 1204, 1268, 1068};

	private AiPilgrimQuest()
	{
	}

	static boolean temple(AiData.Zone zone, Set<Integer> mobs)
	{
		return (zone.id() == -1215) && mobs.contains(27116);
	}

	static boolean inRoom(AiData.Zone zone, int x, int y, int z, int instanceId, boolean hunting)
	{
		// Even the last bend, 405 units from the spawn, is behind a wall. All four
		// spawns are within 700. The furthest is behind a pillar once inside.
		return zone.near(x, y, z, ARRIVE) || (zone.near(x, y, z, 850)
			&& (hunting || GeoEngine.getInstance().canSeeTarget(x, y, z, zone.x(), zone.y(), zone.z(), instanceId)));
	}

	static boolean landing(int x, int y, int z)
	{
		return (Math.abs(z + 3576) < 250) && (Math.hypot(x + 53001, y - 191425) < 950);
	}

	/** Q215 only awards the killing player. The helpers still engage the temple guards. */
	static boolean letPilgrimFinish(Player me, int mobId)
	{
		if ((mobId != 27116) || !me.isInParty())
		{
			return false;
		}
		final var group = me.getParty();
		final var bot = AiBotManager.getInstance().getBot(me.getName());
		final Player leader = group == null ? null : group.getLeader();
		if ((leader == null) || (leader == me) || !AiArtisans.worker(bot))
		{
			return false;
		}
		final var guide = AiBotManager.getInstance().getBot(leader.getName());
		return (guide != null) && (AiArtisans.ownerId(bot) == AiArtisans.ownerId(guide))
			&& guide.getQuest().pilgrimRun(leader, System.currentTimeMillis());
	}

	/** These are targeted buffs, so the normal SELF auto-use list does not contain them. */
	static boolean prepare(AiBot bot, Player me)
	{
		if (me.isInParty() || !AiArtisans.worker(bot) || me.isInCombat() || me.isAttackingNow() || me.isSitting())
		{
			return false;
		}
		if (me.isCastingNow())
		{
			return true;
		}
		if (me.isMoving() || me.isTeleporting() || (me.getQueuedSkill() != null))
		{
			return false;
		}
		final AiCombat combat = bot.getCombat();
		for (int id : BUFFS)
		{
			final var skill = AiCombined.current(me, me.getKnownSkill(id));
			if ((skill != null) && !me.isSkillDisabled(skill) && !AiBuffs.covered(me, skill)
				&& ((me.getCurrentMp() - skill.getMpConsume() - skill.getMpInitialConsume()) >= (me.getMaxMp() * 0.5))
				&& AiBuffs.hasReagents(me, skill) && combat.usable(me, me, skill))
			{
				return combat.castBuff(me, me, skill);
			}
		}
		return false;
	}
}
