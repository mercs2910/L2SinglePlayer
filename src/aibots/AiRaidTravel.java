/*
 * Raid Center travel for the captain and hired companions. The client supplies only a boss id.
 * Body file: live bosses, geodata, protected areas and actor movement.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.config.custom.CommunityBoardConfig;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.entity.zone.type.NoSummonFriendZone;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.handler.IParseBoardHandler;
import org.l2jmobius.gameserver.managers.GrandBossManager;
import org.l2jmobius.gameserver.managers.RaidBossSpawnManager;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager;

final class AiRaidTravel
{
	static final String COMMAND = "_bbsraidgoto";
	private static final int[] RADII = { 1050, 1200, 920 };
	private static final int DIRECTIONS = 32;
	private static final int SPACING = 64;

	private AiRaidTravel()
	{
	}

	static void command(Player owner, String command, IParseBoardHandler home)
	{
		if (!command.matches(COMMAND + " [0-9]{5}") || (owner == null) || AiBotManager.getInstance().isBot(owner))
		{
			return;
		}
		final int id = Integer.parseInt(command.substring(COMMAND.length() + 1));
		if (!CommunityBoardConfig.COMMUNITYBOARD_ENABLE_TELEPORTS || (CommunityBoardConfig.COMMUNITYBOARD_PEACE_ONLY && !owner.isInsideZone(ZoneId.PEACE))
			|| (CommunityBoardConfig.COMMUNITYBOARD_KARMA_DISABLED && (owner.getKarma() > 0)) || busy(owner) || AiSpoilTrip.active(owner))
		{
			owner.sendMessage("Зараз телепорт до РБ недоступний. Заверши бій або поточну дію.");
			return;
		}
		final Monster boss = live(id);
		if (boss == null)
		{
			owner.sendMessage("Цього боса вже немає. Онови список рейдів.");
			return;
		}
		if (restricted(boss.getX(), boss.getY(), boss.getZ()))
		{
			owner.sendMessage("До цього боса треба пройти через вхід у лігво.");
			return;
		}

		// Neither other players in the party nor the captain's independent artisans travel.
		final List<AiBot> crew = AiCrew.crew(owner).stream().filter(b -> !b.getPlayer().isDead()).toList();
		for (AiBot bot : crew)
		{
			if (bot.isEscaping() || busy(bot.getPlayer()))
			{
				owner.sendMessage(bot.getName() + " зараз не може переміститися. Загін залишився на місці.");
				return;
			}
		}
		final List<Monster> danger = World.getVisibleObjectsInRange(boss, Monster.class, 3000,
			m -> !m.isAlikeDead() && (m.isAggressive() || m.isRaid() || m.isRaidMinion()));
		danger.add(boss);
		final List<Location> slots = new ArrayList<>();
		final Location to = landing(boss.getX(), boss.getY(), boss.getZ(), p -> arrange(p, crew.size(), danger, slots));
		if ((to == null) || (live(id) != boss) || (boss.calculateDistance2D(to) < 900) || (boss.calculateDistance2D(to) > 1250)
			|| !AiMove.walkStraight(GeoEngine.getInstance(), to.getX(), to.getY(), to.getZ(), boss.getX(), boss.getY(), boss.getZ(), 0))
		{
			owner.sendMessage("Поруч із босом немає вільного проходу для загону. Спробуй пізніше.");
			return;
		}
		if (busy(owner) || crew.stream().anyMatch(b -> b.isEscaping() || busy(b.getPlayer()) || !owner.getName().equalsIgnoreCase(AiCompanion.owner(b))))
		{
			owner.sendMessage("Стан загону змінився. Телепорт скасовано.");
			return;
		}

		// A trip to the staging point never issues an attack, even after a previous hunt.
		final var party = owner.getParty();
		if (!crew.isEmpty() && (party != null) && party.isLeader(owner))
		{
			// An independent party caller can override FOLLOW on a subsequent tick.
			home.onCommand("_bbspartyassist;0", owner);
		}
		final AiCrew.Team team = AiCrew.team(owner);
		if (team.auto)
		{
			AiCrewFight.auto(owner, false, null);
		}
		else if (owner.isAutoPlaying())
		{
			// Stop the player's own hunt without clearing their configured supplies and skills.
			AutoPlayTaskManager.getInstance().stopAutoPlay(owner);
		}
		AiCrewTrip.cancel(owner, null);
		team.campUntil = 0;
		team.retreatUntil = 0;
		if (owner.isSitting())
		{
			owner.standUp();
		}
		team.orders.cancel();
		team.spread = false;
		team.raidFocus = null;
		AiCompanion.setPack(owner.getName(), "");
		for (AiBot bot : crew)
		{
			bot.getGoals().followAfterTravel(owner.getName());
		}
		owner.setIn7sDungeon(false);
		owner.teleToLocation(to, false);
		for (int i = 0; i < crew.size(); i++)
		{
			final AiBot bot = crew.get(i);
			bot.getPlayer().setIn7sDungeon(false);
			if (!bot.jumpTo(slots.get(i), "raid travel"))
			{
				owner.sendMessage(bot.getName() + " не зміг переміститися.");
			}
		}
	}

	private static boolean busy(Player p)
	{
		return (p == null) || !p.isOnline() || !p.isSpawned() || (AiCrew.busy(p) != null) || p.isAlikeDead() || p.isTeleporting()
			|| p.isInCombat() || p.isAttackingNow() || p.isCastingNow() || p.isCastingSimultaneouslyNow() || p.isProcessingTransaction()
			|| p.isInsideZone(ZoneId.SIEGE) || p.isInsideZone(ZoneId.PVP) || (p.getPvpFlag() > 0);
	}

	private static Monster live(int id)
	{
		Monster boss = RaidBossSpawnManager.getInstance().getBosses().get(id);
		if (boss == null)
		{
			boss = GrandBossManager.getInstance().getBoss(id);
		}
		return (boss != null) && boss.isSpawned() && !boss.isAlikeDead() && (boss.getInstanceId() == 0) ? boss : null;
	}

	private static boolean restricted(int x, int y, int z)
	{
		final var zone = GrandBossManager.getInstance().getZone(x, y, z);
		return ((zone != null) && zone.isEnabled()) || AiSignsRules.inDungeon(x, y, z)
			|| (ZoneManager.getInstance().getZone(x, y, z, NoSummonFriendZone.class) != null);
	}

	/** No fallback to the boss or to unchecked terrain. Try another direction if the whole group does not fit. */
	static Location landing(int x, int y, int z, Predicate<Location> clear)
	{
		final GeoEngine geo = GeoEngine.getInstance();
		if (!geo.hasGeo(x, y))
		{
			return null;
		}
		final int floor = geo.getHeight(x, y, z);
		for (int radius : RADII)
		{
			for (int i = 0; i < DIRECTIONS; i++)
			{
				final double angle = (2 * Math.PI * i) / DIRECTIONS;
				final int px = x + (int) Math.round(radius * Math.cos(angle));
				final int py = y + (int) Math.round(radius * Math.sin(angle));
				if (!geo.hasGeo(px, py))
				{
					continue;
				}
				final int pz = geo.getHeight(px, py, floor);
				if ((Math.abs(pz - floor) > 150) || !AiMove.walkStraight(geo, px, py, pz, x, y, floor, 0)
					|| !AiMove.walkStraight(geo, x, y, floor, px, py, pz, 0))
				{
					continue;
				}
				final Location point = new Location(px, py, pz);
				if (clear.test(point))
				{
					return point;
				}
			}
		}
		return null;
	}

	private static boolean arrange(Location p, int count, List<Monster> danger, List<Location> slots)
	{
		final int x = p.getX();
		final int y = p.getY();
		final int z = p.getZ();
		if (restricted(x, y, z))
		{
			return false;
		}
		for (Monster m : danger)
		{
			if ((Math.abs(m.getZ() - z) < 350) && (m.calculateDistance2D(p) < Math.max(500, m.getAggroRange() + 200)))
			{
				return false;
			}
		}
		slots.clear();
		final GeoEngine geo = GeoEngine.getInstance();
		for (int i = 0; i < count; i++)
		{
			final double angle = (2 * Math.PI * i) / count;
			final int bx = x + (int) Math.round(SPACING * Math.cos(angle));
			final int by = y + (int) Math.round(SPACING * Math.sin(angle));
			if (!geo.hasGeo(bx, by))
			{
				return false;
			}
			final int bz = geo.getHeight(bx, by, z);
			if ((Math.abs(bz - z) > 40) || restricted(bx, by, bz) || !AiMove.walkStraight(geo, bx, by, bz, x, y, z, 0)
				|| !AiMove.walkStraight(geo, x, y, z, bx, by, bz, 0))
			{
				return false;
			}
			slots.add(new Location(bx, by, bz));
		}
		return true;
	}
}
