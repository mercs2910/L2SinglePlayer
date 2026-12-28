package org.l2jmobius.gameserver.aibots;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.geoengine.GeoEngine;

/** Q211 underground targets are below ordinary hunting grounds. */
final class AiChallengerQuest
{
	static final int QUEST = 211;
	private static final int RALDO = 30646;
	private static final int GORR = 27112;
	private static final int BARAHAM = 27113;
	private static final int QUEEN = 27114;

	// The mine winds back over itself. Its generic entry node at (175066,-176468,2598)
	// is between floors. Use short goals on the traversable spiral from Wirphy's landing
	// to the queen, so each fight or reconnect can resume from the current floor.
	private static final int[][] MINE =
	{
		{171946, -173352, 3445}, {174200, -173208, 3480}, {176168, -173160, 3176},
		{176888, -174312, 3176}, {176600, -176136, 2872}, {175656, -175528, 2880},
		{174568, -175544, 2600}, {174408, -177272, 2320}, {174648, -179320, 2016},
		{176664, -178568, 2024}, {177336, -175768, 1344}, {177560, -178120, 1112},
		{176920, -179144, 1040}, {174344, -178248, 1048}, {174936, -176136, 728},
		{176920, -176136, 432}, {176968, -179032, 128}, {176040, -179880, 152},
		{175688, -182056, -664}, {175224, -181512, -944}, {173304, -181448, -920},
		{173512, -179576, -1312}, {173720, -181560, -1896}, {174200, -184776, -1896},
		{177752, -184664, -1896}, {177848, -180680, -1896}, {177672, -176472, -2280},
		{177848, -175288, -2416}, {180200, -173720, -2800}, {181576, -172600, -2800},
		{185544, -172744, -3608}, {186600, -172792, -3872}, {185896, -175016, -3696},
		{186648, -177992, -3568}, {184984, -180296, -3680}, {185576, -181528, -3200},
		{185048, -182888, -3080}, {181336, -185768, -3504}, {178856, -186024, -3584},
		{176532, -185904, -3752}
	};

	static int mineStage(int x, int y, int z)
	{
		int stage = -1;
		long best = 3000L * 3000;
		for (int i = 0; i < MINE.length; i++)
		{
			final int[] p = MINE[i];
			final long dx = x - p[0];
			final long dy = y - p[1];
			final long dz = z - p[2];
			final long d = (dx * dx) + (dy * dy) + (16 * dz * dz);
			if (d < best)
			{
				best = d;
				stage = i;
			}
		}
		return stage;
	}

	static int[] mineWaypoint(int stage, int furthestStage)
	{
		if ((stage < 0) || (stage >= MINE.length - 1))
		{
			return null;
		}
		// A detour around aggressive monsters can pass back through the previous
		// section. Keep the same goal there, but allow a fresh descent after a town return.
		if ((furthestStage == stage + 1) && (furthestStage < MINE.length - 1))
		{
			return MINE[furthestStage + 1];
		}
		return MINE[stage + 1];
	}

	private AiChallengerQuest()
	{
	}

	/** The script advances before the next combat tick and Raldo vanishes after 100 seconds. */
	static Npc nearbyRaldo(Player player, AiQuestPlan.Plan plan, int range)
	{
		final var state = player.getQuestState(plan.script());
		if ((state == null) || !state.isStarted() || (!state.isCond(7) && !state.isCond(10)))
		{
			return null;
		}
		return World.getNearestVisibleObjectInRange(player, Npc.class, range, n -> (n.getId() == RALDO)
			&& n.isSpawned() && !n.isAlikeDead() && GeoEngine.getInstance().canSeeTarget(player, n));
	}

	/** Continue to the cave before enabling local autoplay. The regular hunt still handles attacks and the journey. */
	static boolean approach(AiBot bot, Player player, AiQuestPlan.Step step, int furthestStage)
	{
		if ((step.spots().length != 1) || (step.mobs().size() != 1))
		{
			return false;
		}
		final int mob = step.mobs().iterator().next();
		if ((mob != GORR) && (mob != BARAHAM) && (mob != QUEEN))
		{
			return false;
		}
		final int[] goal = step.spots()[0];
		final double distance = Math.hypot(goal[0] - player.getX(), goal[1] - player.getY());
		if ((mob == QUEEN) && ((distance > AiRoutes.IN_SPOT) || (Math.abs(player.getZ() - goal[2]) > 180)))
		{
			final int[] next = mineWaypoint(mineStage(player.getX(), player.getY(), player.getZ()), furthestStage);
			if (next != null)
			{
				bot.getHunt().setHunting(false);
				return bot.getMove().go(next[0], next[1], next[2], 100, step.title()) == AiMove.Result.MOVING;
			}
		}
		if ((distance > AiRoutes.IN_SPOT + 600) || (Math.abs(player.getZ() - goal[2]) > AiData.Zone.FLOOR_GAP))
		{
			return false;
		}
		final var geo = GeoEngine.getInstance();
		final Monster boss = World.getNearestVisibleObjectInRange(player, Monster.class, 1000, m -> (m.getId() == mob)
			&& !m.isAlikeDead() && AiBot.freeFor(m, player) && geo.canSeeTarget(player, m));
		if (boss != null)
		{
			player.setTarget(boss);
			return false;
		}
		bot.getHunt().setHunting(false);
		// AiMove's arrival radius is horizontal. Walk to the cave mouth first when
		// standing directly over the monster, then follow the real lower floor.
		final boolean direct = geo.canMoveToTarget(player.getX(), player.getY(), player.getZ(), goal[0], goal[1], goal[2], player.getInstanceId());
		int[] next = waypoint(mob, goal, direct);
		if ((next != goal) && (Math.hypot(next[0] - player.getX(), next[1] - player.getY()) <= 100)
			&& (Math.abs(player.getZ() - next[2]) < 100))
		{
			next = goal;
		}
		if ((next == goal) && (distance <= 100) && (Math.abs(player.getZ() - goal[2]) < 100))
		{
			return true; // Wait for the normal respawn instead of pulling surface wasps.
		}
		return bot.getMove().go(next[0], next[1], next[2], 65, step.title()) == AiMove.Result.MOVING;
	}

	static int[] waypoint(int mob, int[] goal, boolean direct)
	{
		if (!direct)
		{
			// Walkable junctions of both actual approaches, kb/goal_roads 596-599.
			if (mob == BARAHAM)
			{
				return new int[] {19832, 185416, -3352};
			}
			if (mob == GORR)
			{
				return new int[] {5528, 185192, -3160};
			}
		}
		return goal;
	}
}
