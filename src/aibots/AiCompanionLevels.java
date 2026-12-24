/*
 * Local (captain's brigade, 24.12): which monsters are worth the crew's time, and a rare hint to move on when they are not.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;

final class AiCompanionLevels
{
	/** The crew takes monsters up to this many levels above itself. */
	static final int ABOVE = 5;
	/** From this many levels below, items drop less (Rates.ini DropItemMinLevelDifference). */
	static final int WEAK = 5;
	/** So many different weak monsters in a row - time to say it. */
	static final int WEAK_IN_A_ROW = 4;
	static final long EVERY_MS = 20 * 60_000L;
	private static final int FAR = 40_000;
	private static final String[] SIDES = { "на востоке", "на юго-востоке", "на юге", "на юго-западе", "на западе", "на северо-западе", "на севере", "на северо-востоке" };

	private static final class Run
	{
		final Set<Integer> weak = new HashSet<>();
		long saidAt;
	}

	/** Per owner object id. */
	private static final Map<Integer, Run> RUNS = new ConcurrentHashMap<>();

	private AiCompanionLevels()
	{
	}

	/** Pure (test): the monster fought now is counted. @return {@code true} - time for the hint */
	static boolean fought(int owner, int ownerLevel, int monster, int monsterLevel, long now)
	{
		final Run run = RUNS.computeIfAbsent(owner, k -> new Run());
		synchronized (run)
		{
			if (monsterLevel > (ownerLevel - WEAK))
			{
				run.weak.clear();
				return false;
			}
			run.weak.add(monster);
			if ((run.weak.size() < WEAK_IN_A_ROW) || ((run.saidAt > 0) && ((now - run.saidAt) < EVERY_MS)))
			{
				return false;
			}
			run.weak.clear();
			run.saidAt = now;
			return true;
		}
	}

	/** Pure (test): the side of the world from one point to another; y grows to the south. */
	static String side(int dx, int dy)
	{
		return SIDES[(int) Math.floorMod(Math.round(Math.atan2(dy, dx) / (Math.PI / 4)), 8L)];
	}

	/** Pure (test): the nearest zone whose typical monster is of his level or up to 3 above, no Seven Signs dungeons. */
	static AiData.Zone next(List<AiData.Zone> zones, int level, int x, int y)
	{
		return zones.stream().filter(z -> (z.lvlMedian() >= level) && AiRoutes.fits(z, level) && !AiSignsRules.inDungeon(z.x(), z.y(), z.z())).min(java.util.Comparator.comparingDouble(z -> Math.hypot(z.x() - x, z.y() - y))).orElse(null);
	}

	/** A companion fights {@code target} next to its owner. */
	static void look(AiBot bot, Player owner, Creature target)
	{
		if (!target.isMonster() || !owner.getName().equalsIgnoreCase(AiCompanion.owner(bot)) || !fought(owner.getObjectId(), owner.getLevel(), target.getObjectId(), target.getLevel(), System.currentTimeMillis()))
		{
			return;
		}
		final List<AiBot> crew = AiCompanion.companionsOf(owner.getName()).stream().map(AiBotManager.getInstance()::getBot).filter(b -> (b != null) && (b.getPlayer() != null) && !b.getPlayer().isDead() && b.getPlayer().isInParty() && b.getPlayer().getParty().containsPlayer(owner)).toList();
		if (crew.isEmpty())
		{
			return;
		}
		final AiData.Zone zone = next(AiData.getZones(), owner.getLevel(), owner.getX(), owner.getY());
		String where = "";
		if (zone != null)
		{
			final boolean far = Math.hypot(zone.x() - owner.getX(), zone.y() - owner.getY()) > FAR;
			where = " Подходящее место: " + zone.name() + ", мобы " + zone.lvlMin() + "-" + zone.lvlMax() + " уровня, " + (far ? "далеко отсюда, лучше через телепорт" : side(zone.x() - owner.getX(), zone.y() - owner.getY()) + " отсюда") + ". Названия мобов не переводи.";
		}
		AiBotManager.getInstance().crewSays(crew.get(Rnd.get(crew.size())), owner, "вы группой бьёте мобов " + target.getLevel() + " уровня, а " + owner.getName() + " уже " + owner.getLevel() + "-го: опыта и добычи мало." + where + " Одной короткой фразой, ненавязчиво предложи " + owner.getName() + " перейти туда; решает он, сам никуда не уходи");
	}
}
