package org.l2jmobius.gameserver.aibots;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.GeoEngineConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.data.holders.AccessLevel;
import org.l2jmobius.gameserver.data.xml.PlayerTemplateData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.WorldObject;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.appearance.PlayerAppearance;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.status.AttackableStatus;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.entity.actor.templates.PlayerTemplate;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.util.StatSet;

/** Run via run_orders.py. Real Mobius actors and goals, no sockets, game server or persistent accounts. */
public class CrewOrdersWorldTest
{
	private static Field field(Class<?> type, String name) throws Exception
	{
		final Field f = type.getDeclaredField(name);
		f.setAccessible(true);
		return f;
	}

	private static Player player(int number, String name) throws Exception
	{
		final var ctor = Player.class.getDeclaredConstructor(int.class, PlayerTemplate.class, String.class, PlayerAppearance.class);
		ctor.setAccessible(true);
		final Player p = ctor.newInstance(0x10000000 + number, PlayerTemplateData.getInstance().getTemplate(0), "demo", new PlayerAppearance((byte) 0, (byte) 0, (byte) 0, false));
		field(Player.class, "_accessLevel").set(p, new AccessLevel());
		field(WorldObject.class, "_name").set(p, name);
		field(Player.class, "_isOnline").setBoolean(p, true);
		p.getLocation().setXYZ(0, 0, 0);
		p.setSpawned(true);
		p.setDead(false);
		return p;
	}

	@SuppressWarnings("unchecked")
	private static AiBot member(int number, String name, String owner) throws Exception
	{
		final AiBot bot = new AiBot(name);
		field(AiBot.class, "_player").set(bot, player(number, name));
		final Map<String, AiBot> bots = (Map<String, AiBot>) field(AiBotManager.class, "_bots").get(AiBotManager.getInstance());
		bots.put(name.toLowerCase(java.util.Locale.ROOT), bot);
		AiCompanionState.take(name, owner, any -> true);
		return bot;
	}

	private static final class Mob extends Monster
	{
		static NpcTemplate template(int id)
		{
			final StatSet s = new StatSet();
			s.set("id", id);
			s.set("name", "Practice");
			s.set("type", "Monster");
			s.set("level", 1);
			s.set("baseHpMax", 500);
			final var npc = new NpcTemplate(s);
			npc.setSkills(null);
			return npc;
		}

		Mob(int id, int x)
		{
			super(template(id));
			getLocation().setXYZ(x, 0, 0); // No zone transitions in the fixture.
			setSpawned(true);
			setDead(false);
			World.getRegion(this).addVisibleObject(this);
		}

		@Override public void initCharStatus()
		{
			setStatus(new AttackableStatus(this)
			{
				@Override public void startHpMpRegeneration() {}
			});
		}

		@Override public void broadcastStatusUpdate() {}
		@Override public void broadcastInfo() {}
	}

	private static void test() throws Exception
	{
		ServerConfig.DATAPACK_ROOT = new File(".");
		GeoEngineConfig.GEODATA_PATH = Path.of("data/geodata");
		PlayerConfig.load();
		ThreadPool.init();
		World.init();
		final Player captain = player(1, "TestCaptain");
		final AiBot mate = member(2, "TestFirst", captain.getName());
		final AiBot peer = member(3, "TestSecond", captain.getName());
		final AiBot outsider = member(4, "NotMate", "Another");
		final int id = mate.getPlayer().getObjectId();
		assert AiCrew.crew(captain).size() == 2;
		AiCrew.click(captain, "desk do mate stay " + id);
		assert mate.getGoals().getMode() == AiGoals.Mode.STAY;
		assert peer.getGoals().getMode() != AiGoals.Mode.STAY;
		AiCrew.click(captain, "desk do mate stay " + outsider.getPlayer().getObjectId());
		assert outsider.getGoals().getMode() != AiGoals.Mode.STAY;
		AiCrew.click(captain, "desk do mate follow " + id);
		assert mate.getGoals().getMode() == AiGoals.Mode.FOLLOW;
		AiCrew.click(captain, "desk do mate reset " + id);
		assert mate.getGoals().getMode() == AiGoals.Mode.ASSIST;

		final AiCrew.Team team = AiCrew.team(captain);
		final AiCrewOrders orders = team.orders;
		final Monster near = new Mob(11, 10);
		for (int x = 15; x < 80; x += 10)
		{
			new Mob(11, x);
		}
		final Monster far = new Mob(12, 200);
		assert AiCrewFight.around(mate, captain, 500, 1) == near;
		AiCrew.click(captain, "desk do mark prefer " + far.getObjectId());
		assert AiCrewFight.around(mate, captain, 500, 1) == far; // Even beyond the initial six.
		AiCrew.click(captain, "desk do mark ignore " + near.getObjectId());
		AiCrew.click(captain, "desk do mark clear " + far.getObjectId());
		assert !orders.prefers(12) && AiCrewFight.around(mate, captain, 500, 1) == far;
		near.setTarget(mate.getPlayer());
		assert !AiCrewFight.ignored(team, near); // Self defence even for ignored species.
		near.setTarget(null);
		assert AiCrewFight.ignored(team, near);
		AiCrew.click(captain, "desk do mark attack " + near.getObjectId());
		assert AiCrewFight.own(mate, captain) == null;
		AiCrew.click(captain, "desk do mark clear " + near.getObjectId());
		assert AiCrewFight.around(mate, captain, 500, 1) == near;
		AiCrew.click(captain, "desk do mate attack " + id + " " + near.getObjectId());
		assert AiCrewFight.own(mate, captain) == near;
		assert AiCrewFight.own(peer, captain) == null;
		assert orders.direct(mate, mate.getPlayer());
		assert mate.getPlayer().getTarget() == near;
		assert peer.getPlayer().getTarget() == null;
		AiCrew.click(captain, "desk do mate reset " + id);
		assert AiCrewFight.own(mate, captain) == null;
		AiCrew.click(captain, "desk do mark attack " + far.getObjectId());
		assert AiCrewFight.own(mate, captain) == far && AiCrewFight.own(peer, captain) == far;
		assert orders.target(outsider, outsider.getPlayer(), System.currentTimeMillis()) == null;
		far.setDead(true);
		assert AiCrewFight.own(mate, captain) == null && AiCrewFight.own(peer, captain) == null;
		final Monster distant = new Mob(12, AiCrewFight.FAR_TARGET + 1);
		final Monster peace = new Mob(13, 120);
		peace.setInsideZone(ZoneId.PEACE, true);
		for (WorldObject bad : java.util.List.of(outsider.getPlayer(), far, distant, peace))
		{
			AiCrew.click(captain, "desk do mark attack " + bad.getObjectId());
			assert AiCrewFight.own(mate, captain) == null && AiCrewFight.own(peer, captain) == null;
		}
		AiCrew.click(captain, "desk do mark attack " + near.getObjectId());
		assert orders.target(mate, mate.getPlayer(), System.currentTimeMillis()) == near;
		assert orders.target(mate, mate.getPlayer(), System.currentTimeMillis() + 61_000) == null;
		AiCrew.click(captain, "desk do mark ignore " + near.getObjectId());
		assert AiCrewFight.own(peer, captain) == null && orders.ignores(near.getId());
		AiCrew.click(captain, "desk do mark clear " + near.getObjectId());
		AiCrew.click(captain, "desk do mate attack " + id + " " + near.getObjectId());
		AiCrew.click(captain, "desk do mate follow " + id);
		assert AiCrewFight.own(mate, captain) == null;
		AiCrew.click(captain, "desk do mark prefer " + near.getObjectId());
		assert orders.hasRules();
		orders.begin(null);
		assert !orders.hasRules();
	}

	public static void main(String[] args)
	{
		try
		{
			if (!CrewOrdersWorldTest.class.desiredAssertionStatus() || !Files.isRegularFile(Path.of("isolated-crew-orders")))
			{
				throw new IllegalStateException("Use tools/crew_test/run_orders.py");
			}
			test();
			System.out.println("CREW ORDERS WORLD ALL OK");
		}
		catch (Throwable t)
		{
			t.printStackTrace();
			System.exit(1);
		}
		System.exit(0);
	}
}
