package org.l2jmobius.gameserver.aibots;

import java.util.List;
import java.util.Map;

/** Local 24.12: the crew's desk of the Lineage V client. Runs without a server. */
public class DeskTest
{
	public static void main(String[] args)
	{
		check("[соски, стріли]", AiCrewDesk.low(99, true, 199));
		check("[стріли]", AiCrewDesk.low(100, true, 0));
		check("[]", AiCrewDesk.low(100, true, 200));
		check("[]", AiCrewDesk.low(100, false, 0));
		final String json = AiConsole.json(Map.of("packs", AiCrewDesk.packs()));
		check(AiCrewPack.Pack.values().length, ((List<?>) AiData.get(AiData.parseJson(json), "packs")).size());
		check(true, json.length() < 16000); // One chat packet.
		check(false, AiCrewDesk.quiet());
		if (args.length > 0)
		{
			System.out.println(json);
		}
		System.err.println("DESK TEST ALL OK");
	}

	private static void check(Object want, Object got)
	{
		if (!String.valueOf(want).equals(String.valueOf(got)))
		{
			throw new AssertionError("want " + want + ", got " + got);
		}
	}
}
