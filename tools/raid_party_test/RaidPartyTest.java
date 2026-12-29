package org.l2jmobius.gameserver.aibots;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.GeoEngineConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.config.custom.CommunityBoardConfig;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.npc.RaidBossStatus;
import org.l2jmobius.gameserver.entity.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.zone.type.NoSummonFriendZone;
import org.l2jmobius.gameserver.handler.CommunityBoardHandler;
import org.l2jmobius.gameserver.handler.IParseBoardHandler;
import org.l2jmobius.gameserver.managers.RaidBossSpawnManager;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.util.StatSet;

/** Exercise the registered board handler, live boss lookup, hired crew and the actual teleport. */
public class RaidPartyTest
{
	private static final String GO = "_bbsraidgoto 25001";

	private static RaidBoss kutus()
	{
		final StatSet s = new StatSet();
		s.set("id", 25001);
		s.set("name", "Greyclaw Kutus");
		s.set("type", "RaidBoss");
		s.set("level", 23);
		s.set("baseHpMax", 95986);
		final var template = new NpcTemplate(s);
		template.setParameters(new StatSet());
		template.setSkills(null);
		final var boss = new RaidBoss(template);
		boss.setRaidStatus(RaidBossStatus.ALIVE);
		boss.getLocation().setXYZ(-54416, 146480, -2887); // raidboss_spawnlist.sql
		boss.setDead(false);
		boss.setInvul(false);
		boss.setSpawned(true);
		return boss;
	}

	private static void test() throws Exception
	{
		ServerConfig.DATAPACK_ROOT = new File(".");
		GeoEngineConfig.load();
		GeoEngineConfig.GEODATA_PATH = Path.of("data/geodata");
		PlayerConfig.load();
		CommunityBoardConfig.COMMUNITYBOARD_ENABLE_TELEPORTS = true;
		ThreadPool.init();
		World.init();

		// Reuse the companion fixture without changing the production constructors.
		final var player = CrewOrdersWorldTest.class.getDeclaredMethod("player", int.class, String.class);
		final var member = CrewOrdersWorldTest.class.getDeclaredMethod("member", int.class, String.class, String.class);
		player.setAccessible(true);
		member.setAccessible(true);
		final var hero = (Player) player.invoke(null, 1, "Captain");
		final var crew = new ArrayList<AiBot>();
		final var party = new ArrayList<Player>();
		party.add(hero);
		for (int n = 2; n <= 9; n++)
		{
			final var bot = (AiBot) member.invoke(null, n, "Guard" + n, hero.getName());
			crew.add(bot);
			party.add(bot.getPlayer());
		}
		final var outsider = (AiBot) member.invoke(null, 10, "Stranger", "Other");
		final var fallen = (AiBot) member.invoke(null, 11, "Fallen", hero.getName());
		fallen.getPlayer().setDead(true);
		assert AiCrew.crew(hero).size() == crew.size() + 1;
		hero.setParty(new Party(hero, hero.getPartyDistributionType()));
		final var homeCommands = new ArrayList<String>();
		final var board = CommunityBoardHandler.getInstance();
		board.registerHandler(new IParseBoardHandler()
		{
			@Override public String[] getCommandList() { return new String[] { "_bbshome" }; }
			@Override public boolean onCommand(String command, Player p) { return homeCommands.add(command); }
		});
		AiPanel.installBoard();
		final var handler = board.getHandler(GO);
		assert handler != null : "No raid travel board route";
		final RaidBoss boss = kutus();
		final var bosses = RaidBossSpawnManager.getInstance().getBosses();
		bosses.put(boss.getId(), boss);
		final var team = AiCrew.team(hero);
		AiCompanion.setPack(hero.getName(), crew.getFirst().getName());
		team.puller = crew.getFirst().getName();
		team.spread = true;
		team.raidFocus = boss;
		team.auto = true;
		team.campUntil = team.retreatUntil = System.currentTimeMillis() + 30000;
		final AiGoals guard = crew.getFirst().getGoals();
		guard.setMode(AiGoals.Mode.FOLLOW, hero.getName());
		guard.setPlan(List.of(new AiGoals.Step(AiGoals.Action.ATTACK, hero.getName()),
			new AiGoals.Step(AiGoals.Action.HUNT_HERE, hero.getName())));
		assert guard.hasStep();
		for (String invalid : List.of(GO + " 111 222 333", "_bbsraidgoto x", "_bbsraidgoto 99999"))
		{
			handler.onCommand(invalid, hero);
			assert party.stream().allMatch(p -> p.getX() == 0 && p.getY() == 0) : invalid;
		}
		CommunityBoardConfig.COMMUNITYBOARD_ENABLE_TELEPORTS = false;
		handler.onCommand(GO, hero);
		CommunityBoardConfig.COMMUNITYBOARD_ENABLE_TELEPORTS = true;
		boss.setDead(true);
		handler.onCommand(GO, hero);
		boss.setDead(false);
		boss.setSpawned(false);
		handler.onCommand(GO, hero);
		boss.setSpawned(true);
		boss.getLocation().setXYZ(-57750, 143250, -2887); // Inside the closed zone in run.py.
		assert ZoneManager.getInstance().getZone(boss, NoSummonFriendZone.class) != null;
		handler.onCommand(GO, hero);
		boss.getLocation().setXYZ(0, 0, 0); // Tile deliberately not loaded.
		handler.onCommand(GO, hero);
		boss.getLocation().setXYZ(-54416, 146480, -2887);
		for (Player fighter : List.of(hero, crew.getLast().getPlayer()))
		{
			fighter.getAI().setAutoAttacking(true);
			handler.onCommand(GO, hero);
			fighter.getAI().setAutoAttacking(false);
		}
		assert party.stream().allMatch(p -> p.getX() == 0 && p.getY() == 0) : "A rejected trip moved someone";
		assert team.puller != null && team.spread && team.raidFocus == boss : "A rejected trip reset orders";

		assert team.auto && guard.hasStep() : "A rejected trip interrupted the old plan";
		assert homeCommands.isEmpty();

		// Another raid creature is now at the first passable point. The whole group must avoid it.
		final var first = AiRaidTravel.landing(boss.getX(), boss.getY(), boss.getZ(), p -> true);
		assert first != null;
		final RaidBoss other = kutus();
		other.getLocation().setXYZ(first.getX(), first.getY(), first.getZ());
		World.getRegion(other).addVisibleObject(other);
		assert handler.onCommand(GO, hero);
		assert hero.calculateDistance2D(other) >= 500 : "Teleported into another encounter";
		assert homeCommands.equals(List.of("_bbspartyassist;0")) : "Active party assist would override follow";
		assert !team.auto && !guard.hasStep() : "Prior hunting orders must not resume after travel";
		assert team.campUntil == 0 && team.retreatUntil == 0 : "A camp or retreat would override follow";
		if (hero.isTeleporting())
		{
			hero.onTeleported();
		}
		for (Player p : party)
		{
			final double distance = p.calculateDistance2D(boss);
			assert distance >= 850 && distance <= 1270 : p.getName() + " at " + distance;
			assert p.calculateDistance3D(hero) < 100 : "Companion separated from the captain";
			assert !p.isInCombat() && !p.isAutoPlaying() && p.getTarget() == null : "Auto-engagement";
		}
		assert party.stream().map(p -> p.getX() + "," + p.getY()).distinct().count() == party.size() : "Overlapping landing points";
		assert team.puller == null && !team.spread && team.raidFocus == null;
		assert AiCompanion.picker(hero.getName()) == null;
		for (AiBot bot : crew)
		{
			assert bot.getGoals().getMode() == AiGoals.Mode.FOLLOW : bot.getGoals().getMode();
			assert hero.getName().equals(bot.getGoals().getModePlayer());
		}
		assert outsider.getPlayer().getX() == 0 && outsider.getPlayer().getY() == 0;
		assert fallen.getPlayer().isDead() && fallen.getPlayer().getX() == 0 && fallen.getPlayer().getY() == 0;
		System.out.println("Captain and " + crew.size() + " companions arrived without fighting at distance " + Math.round(hero.calculateDistance2D(boss)));
	}

	public static void main(String[] args)
	{
		try
		{
			if (!RaidPartyTest.class.desiredAssertionStatus() || !Files.isRegularFile(Path.of("isolated-raid-party")))
			{
				throw new IllegalStateException("Use tools/raid_party_test/run.py");
			}
			test();
			System.out.println("RAID PARTY TEST ALL OK");
			System.exit(0);
		}
		catch (Throwable t)
		{
			t.printStackTrace();
			System.exit(1);
		}
	}
}
