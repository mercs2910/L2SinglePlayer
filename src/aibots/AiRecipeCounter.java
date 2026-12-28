package org.l2jmobius.gameserver.aibots;

import java.util.Set;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.managers.ScriptManager;

/** The wandering smith's choice of recipe is a different counter from Vulcan's random reward. */
final class AiRecipeCounter
{
	static final int QUEST = 617;
	static final String SCRIPT = "Q00617_GatherTheFlames";
	static final int ROONEY = 32049;
	static final int TORCH = 7264;
	static final int COST = 1200;
	static final String PAGE = "32049-01.htm";

	// Q617 onEvent accepts any numeric string. Only these ten recipes belong to the choice page.
	private static final Set<Integer> RECIPES = Set.of(6881, 6883, 6885, 6887, 6891, 6893, 6895, 6897, 6899, 7580);
	private static volatile int _objectId;

	private AiRecipeCounter()
	{
	}

	static boolean offers(int scroll)
	{
		return RECIPES.contains(scroll);
	}

	/** Rooney teleports with the same object id. Never cache coordinates or use the quest's start NPC. */
	static Npc find(Player p)
	{
		if (p == null)
		{
			return null;
		}
		Npc npc = World.findObject(_objectId) instanceof Npc n ? n : null;
		if ((npc == null) || (npc.getId() != ROONEY) || !npc.isSpawned())
		{
			npc = World.getNpc(ROONEY);
			_objectId = npc == null ? 0 : npc.getObjectId();
		}
		return available(p, npc) ? npc : null;
	}

	private static boolean available(Player p, Npc npc)
	{
		return (npc != null) && (npc.getId() == ROONEY) && npc.isSpawned() && !npc.isAlikeDead() && !npc.isInvisible()
			&& !npc.isTeleporting() && (npc.getInstanceId() == p.getInstanceId()) && (World.findObject(npc.getObjectId()) == npc)
			&& !AiSocial.isPrivateNpc(npc);
	}

	static boolean inRange(Player p, Npc npc)
	{
		return (p != null) && p.isOnline() && p.isSpawned() && !p.isTeleporting() && (World.getPlayer(p.getObjectId()) == p)
			&& available(p, npc) && npc.canInteract(p);
	}

	/** Use a link from the server's actual choice page, never a numeric event from a request or a different dialog. */
	static String link(String html, int scroll)
	{
		if ((html == null) || !offers(scroll))
		{
			return null;
		}
		final var quest = ScriptManager.getInstance().getScript(SCRIPT);
		if ((quest == null) || !html.equals(quest.getHtm(null, PAGE)))
		{
			return null;
		}
		final String event = Integer.toString(scroll);
		return AiQuest.links(quest, null, html).contains(event) ? event : null;
	}
}
