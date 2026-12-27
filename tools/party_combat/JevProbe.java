package org.l2jmobius.gameserver.aibots;

/** Explicit one-request check, separate from the offline test suite. */
public final class JevProbe
{
	public static void main(String[] args) throws Exception
	{
		var model = AiBattleJev.configured();
		long start = System.currentTimeMillis();
		var state = new AiBattleJev.State(9, 5, 4, 3, 70, 80, 3, 3, true, 3, 0, 0, false, 3, 1, 80, 70);
		var answer = model.query(state);
		if (answer == null) throw new AssertionError("Unavailable or invalid decision");
		System.out.println(answer + " elapsedMs=" + (System.currentTimeMillis() - start));
	}
}
