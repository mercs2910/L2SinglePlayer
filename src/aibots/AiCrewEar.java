/*
 * Local 28.12 (the captain: "a neural net should do it, even our fast one, Jev"): an order said in words no script knows.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.aibots.AiCrewWords.Cmd;
import org.l2jmobius.gameserver.aibots.AiCrewWords.Order;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.network.enums.ChatType;

final class AiCrewEar
{
	private static final String ASK = "A captain of a Lineage 2 party said this line to his party in Ukrainian or Russian, often written down from voice with mistakes. RB (РБ) is a raid boss. Which order is it?";
	private static final Map<String, String> ORDERS = new LinkedHashMap<>();
	static
	{
		ORDERS.put("PREPARE", "Get ready for the fight: line up, take positions, check the buffs. Do not attack yet.");
		ORDERS.put("START", "Start the fight or attack now: go, begin, hit the raid boss, kill it.");
		ORDERS.put("RETREAT", "Run away from the fight, retreat.");
		ORDERS.put("STOP", "Stop attacking, wait, stand still, do not hit.");
		ORDERS.put("GATHER", "Come to the captain, follow him, gather around him.");
		ORDERS.put("BUFF", "Cast all buffs, songs and dances on everybody.");
		ORDERS.put("AUTO_ON", "Turn the autobattle on, play for the captain.");
		ORDERS.put("AUTO_OFF", "Turn the autobattle off, the captain plays by himself.");
		ORDERS.put("TALK", "Not an order: a chat, a joke, a question, praise, a complaint, a story, or an order not in this list.");
	}

	/** Lines on their way back to the chat: not asked twice. */
	private static final Set<String> PASSED = ConcurrentHashMap.newKeySet();

	private AiCrewEar()
	{
	}

	/** @return {@code true} - Jev has the line, it is done or goes on to the chat from there */
	static boolean ask(Player captain, ChatType type, Player target, String text)
	{
		final AiBattleJev jev = AiBattle.jev();
		final String key = captain.getName() + "|" + text;
		if ((jev == null) || !jev.ready() || (type == ChatType.WHISPER) || (text.length() > 200) || PASSED.contains(key))
		{
			return false;
		}
		ThreadPool.execute(() ->
		{
			final long started = System.currentTimeMillis();
			final AiBattleJev.Choice said = jev.choose("Line: " + text, ASK, ORDERS);
			AiDebugLog.log("-", "CREW", captain.getName() + " said \"" + text + "\" -> Jev: " + said + " in " + (System.currentTimeMillis() - started) + " ms");
			if (sure(said) && act(captain, said.name()))
			{
				AiBotManager.getInstance().crewHeard(captain, text);
				return;
			}
			if (((said == null) || !sure(said)) && AiCrew.unheard(captain, text))
			{
				return;
			}
			PASSED.add(key);
			try
			{
				AiBotManager.getInstance().heard(captain, type, target, text);
			}
			finally
			{
				PASSED.remove(key);
			}
		});
		return true;
	}

	/** Pure (test). A wrong start is only possible beside a boss, the other orders need more. */
	static boolean sure(AiBattleJev.Choice said)
	{
		return (said != null) && (said.confidence() >= ("START".equals(said.name()) || "TALK".equals(said.name()) ? 0.5 : 0.65));
	}

	private static boolean act(Player captain, String order)
	{
		final AiCrew.Team team = AiCrew.team(captain);
		switch (order)
		{
			case "PREPARE":
			{
				return AiCrewTrip.prepare(captain);
			}
			case "START":
			{
				return AiCrewTrip.start(captain);
			}
			case "STOP":
			{
				if ((team.trip == null) && !team.auto)
				{
					return false;
				}
				if (team.auto)
				{
					AiCrewFight.auto(captain, false, null);
				}
				AiCrewTrip.cancel(captain, "Стоп, не б'ємо.");
				return true;
			}
			case "TALK":
			{
				return false;
			}
			default:
			{
				return AiCrew.run(captain, new Order(Cmd.valueOf(order), null, 0, null));
			}
		}
	}
}
