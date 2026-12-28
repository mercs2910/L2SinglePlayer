package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.managers.ScriptManager;

/** Dinn trades one egg and 150 tissues for a chosen recipe. His other offer sells all tissues for adena. */
final class AiDinnQuest
{
	static final int QUEST = 642;
	static final int NPC = 32105;
	static final String SCRIPT = "Q00642_APowerfulPrimevalCreature";
	static final int TISSUE = 8774;
	static final int EGG = 8775;
	static final int COST = 150;
	static final int ANCIENT_EGG = 18344;
	private static final List<Integer> REWARDS = List.of(8690, 8692, 8694, 8696, 8698, 8700, 8702, 8704, 8706, 8708, 8710);

	private AiDinnQuest()
	{
	}

	static boolean offers(int scroll)
	{
		return REWARDS.contains(scroll);
	}

	static boolean ready(Player p)
	{
		return (p.getInventory().getInventoryItemCount(TISSUE, -1) >= COST) && (p.getInventory().getInventoryItemCount(EGG, -1) >= 1);
	}

	/** The generic journal associates both drops with every kill. The script rolls the egg only on 18344. */
	static AiQuestPlan.Step hunt(Player p, AiQuestPlan.Step original)
	{
		final var needs = new ArrayList<AiQuestPlan.Need>();
		final var mobs = new LinkedHashSet<Integer>();
		if (p.getInventory().getInventoryItemCount(EGG, -1) == 0)
		{
			mobs.add(ANCIENT_EGG);
			needs.add(new AiQuestPlan.Need(EGG, 1, "Dinosaur Egg", Set.of(ANCIENT_EGG)));
		}
		if (p.getInventory().getInventoryItemCount(TISSUE, -1) < COST)
		{
			final var dinosaurs = new LinkedHashSet<>(original.mobs());
			dinosaurs.remove(ANCIENT_EGG);
			mobs.addAll(dinosaurs);
			needs.add(new AiQuestPlan.Need(TISSUE, COST, "Dinosaur Tissue", Set.copyOf(dinosaurs)));
		}
		final var spots = AiQuest.spotsOf(mobs, original.spots().length == 0 ? null : original.spots()[0]);
		return new AiQuestPlan.Step(original.cond(), "hunt", 0, null, List.copyOf(needs), Set.copyOf(mobs), spots, original.title(), original.mobMax());
	}

	/** Only follow links from Dinn's own live dialog, including an explicit recipe index, never the cash offer. */
	static String link(Player p, Npc npc, String html, int scroll)
	{
		if ((p == null) || !p.isOnline() || !p.isSpawned() || p.isTeleporting() || (p.getLevel() < 75) || !offers(scroll)
			|| (World.getPlayer(p.getObjectId()) != p) || (npc == null) || (npc.getId() != NPC) || !npc.isSpawned() || npc.isAlikeDead()
			|| npc.isInvisible() || (World.findObject(npc.getObjectId()) != npc) || !npc.canInteract(p) || AiSocial.isPrivateNpc(npc) || (html == null))
		{
			return null;
		}
		final var quest = ScriptManager.getInstance().getScript(SCRIPT);
		final var state = p.getQuestState(SCRIPT);
		if ((quest == null) || (state == null))
		{
			return null;
		}
		final String event;
		if (state.isCreated())
		{
			event = html.equals(quest.getHtm(p, "32105-01.htm")) ? "32105-02.htm"
				: html.equals(quest.getHtm(p, "32105-02.htm")) ? "32105-03.htm"
				: html.equals(quest.getHtm(p, "32105-03.htm")) ? "32105-04.htm" : null;
		}
		else if (state.isStarted() && ready(p))
		{
			event = html.equals(quest.getHtm(p, "32105-05.htm")) ? "32105-08.htm"
				: html.equals(quest.getHtm(p, "32105-06.htm")) ? "event_" + REWARDS.indexOf(scroll) : null;
		}
		else
		{
			return null;
		}
		return (event != null) && AiQuest.links(quest, p, html).contains(event) ? event : null;
	}
}
