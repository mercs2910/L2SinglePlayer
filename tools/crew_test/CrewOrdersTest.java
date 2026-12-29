package org.l2jmobius.gameserver.aibots;

import java.util.List;

import org.l2jmobius.gameserver.aibots.AiCrewOrders.Request;

/** Wire grammar and per-captain priority rules. No live characters, world or database. */
public class CrewOrdersTest
{
	private static void check(boolean pass, String what)
	{
		if (!pass)
		{
			throw new AssertionError(what);
		}
	}

	private static Request parse(String command)
	{
		return Request.parse(command.split(" ", -1));
	}

	public static void main(String[] args)
	{
		for (String action : List.of("attack", "prefer", "ignore", "clear"))
		{
			check(new Request(action, 0, 481).equals(parse("mark " + action + " 481")), action);
		}
		for (String action : List.of("follow", "stay", "reset"))
		{
			check(new Request(action, 352, 0).equals(parse("mate " + action + " 352")), action);
		}
		check(new Request("attack", 352, 481).equals(parse("mate attack 352 481")), "personal attack");
		for (String cmd : List.of("", "mate", "mark", "mark stay 1", "mate prefer 1", "mark attack 1 2", "mate attack 2",
			"mate attack 0 2", "mate attack 1 0", "mate attack 1 -1", "mate - 2", "mark attack 2147483648", "mark clear -5",
			"mate attack 1 2 extra", "mark ignore not-an-id", "party attack 3", "mate reset 3 0", "mark ignore 2;3", "mate stay  2"))
		{
			check(parse(cmd) == null, cmd);
		}

		final AiCrewOrders one = new AiCrew.Team().orders;
		final AiCrewOrders two = new AiCrew.Team().orders;
		check(!one.hasRules(), "no rules");
		one.mark(14, "prefer");
		one.mark(20, "ignore");
		check(one.prefers(14) && one.ignores(20) && !one.ignores(14) && !two.hasRules(), "independent captains and species");
		one.mark(14, "ignore");
		one.mark(20, "prefer");
		check(!one.prefers(14) && one.ignores(14) && !one.ignores(20) && one.prefers(20), "mutually exclusive rules");
		one.cancel();
		check(one.hasRules(), "changing formation does not discard hunt rules");
		one.mark(14, "clear");
		one.mark(20, "clear");
		check(!one.hasRules(), "clear individual rules");
		System.out.println("CREW CONTEXT ORDERS ALL OK");
	}
}
