package org.l2jmobius.gameserver.aibots;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.GeoEngineConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.config.custom.AutoPlayConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.holders.AccessLevel;
import org.l2jmobius.gameserver.data.xml.DoorData;
import org.l2jmobius.gameserver.data.xml.PlayerTemplateData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.WorldObject;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.appearance.PlayerAppearance;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.stat.PlayerStat;
import org.l2jmobius.gameserver.entity.actor.status.AttackableStatus;
import org.l2jmobius.gameserver.entity.actor.status.PlayerStatus;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.entity.actor.templates.PlayerTemplate;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.handler.TargetHandler;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager;
import org.l2jmobius.gameserver.taskmanagers.CreatureFollowTaskManager;
import org.l2jmobius.gameserver.util.StatSet;

import handlers.EffectMasterHandler;
import handlers.actions.click.NpcClick;
import handlers.skill.targets.One;

/** Real geodata, clicks, movement clock, callbacks, skill, targeting and damage. Run only through navigation.py. */
public class CombatNavigationTest
{
	private static final int X = 12104, Y = 116936, Z = -12080;
	private static int sequence;
	private static Mob hidden, visible;
	private static GeoEngine geo;
	private static final Set<Creature> HITS = ConcurrentHashMap.newKeySet();
	private static volatile String illegal;

	private static Field field(Class<?> type, String name) throws Exception
	{
		var f = type.getDeclaredField(name);
		f.setAccessible(true);
		return f;
	}

	private static Player player(String name, int reach) throws Exception
	{
		var ctor = Player.class.getDeclaredConstructor(int.class, PlayerTemplate.class, String.class, PlayerAppearance.class);
		ctor.setAccessible(true);
		Player p = ctor.newInstance(0x10000000 + ++sequence, PlayerTemplateData.getInstance().getTemplate(0), "demo",
			new PlayerAppearance((byte) 0, (byte) 0, (byte) 0, false));
		field(Player.class, "_accessLevel").set(p, new AccessLevel());
		field(WorldObject.class, "_name").set(p, name);
		field(Player.class, "_isOnline").setBoolean(p, true);
		p.getStatus().stopHpMpRegeneration();
		p.setStatus(new PlayerStatus(p)
		{
			@Override public void startHpMpRegeneration() {}
		});
		// Set only the offensive stats. The core still computes speed, movement, range checks and the hit.
		p.setStat(new PlayerStat(p)
		{
			@Override public int getPhysicalAttackRange() { return reach; }
			@Override public double getPAtk(Creature target) { return 280; }
			@Override public int getMAtkSpd() { return 800; }
		});
		p.getStat().setLevel((byte) 40);
		p.setOfflinePlay(true);
		p.setSpawned(true);
		p.setDead(false);
		p.setRunning();
		p.getLocation().setXYZ(X, Y, Z);
		p.setWorldRegion(World.getRegion(p));
		p.getWorldRegion().incrementActiveNeighbors();
		p.setCurrentHp(p.getMaxHp());
		p.setCurrentMp(p.getMaxMp());
		p.getAutoUseSettings().getAutoActions().add(2);
		p.getAutoPlaySettings().setNextTargetMode(1);
		p.getAutoPlaySettings().setShortRange(true);
		p.getAutoPlaySettings().setRespectfulHunting(true);
		return p;
	}

	@SuppressWarnings("unchecked")
	private static AiBot bot(String name) throws Exception
	{
		var b = new AiBot(name);
		field(AiBot.class, "_player").set(b, player(name, 20));
		var bots = (Map<String, AiBot>) field(AiBotManager.class, "_bots").get(AiBotManager.getInstance());
		bots.put(name.toLowerCase(Locale.ROOT), b);
		return b;
	}

	private static final class Mob extends Monster
	{
		private static NpcTemplate template(boolean ruins)
		{
			var s = new StatSet();
			s.set("id", ruins ? 20117 : 20213);
			s.set("name", ruins ? "Dre Vanul" : "Porta");
			s.set("type", "Monster");
			s.set("level", ruins ? 20 : 40);
			s.set("baseHpMax", 50000);
			s.set("basePDef", 100);
			s.set("baseMDef", 100);
			s.set("collisionHeight", ruins ? 36 : 31);
			s.set("collisionRadius", ruins ? 14 : 20);
			var npc = new NpcTemplate(s);
			npc.setParameters(new StatSet());
			npc.setSkills(null);
			return npc;
		}

		Mob(int x, int y, int z)
		{
			this(x, y, z, false);
		}

		Mob(int x, int y, int z, boolean ruins)
		{
			super(template(ruins));
			getLocation().setXYZ(x, y, ruins ? geo.getHeight(x, y, z) : z);
			setSpawned(true);
			setDead(false);
			setCurrentHp(getMaxHp());
			setWorldRegion(World.getRegion(this));
			getWorldRegion().addVisibleObject(this);
		}

		void remove()
		{
			getWorldRegion().removeVisibleObject(this);
			setSpawned(false);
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

		// A stationary dummy. Stop before retaliation, XP, loot and persistence.
		@Override public void reduceCurrentHp(double amount, Creature attacker, Skill skill)
		{
			if (!geo.canSeeTarget(attacker, this)) illegal = attacker.getName();
			if (amount > 0) HITS.add(attacker);
		}

		@Override public void reduceCurrentHp(double amount, Creature attacker, boolean awake, boolean dot, Skill skill)
		{
			reduceCurrentHp(amount, attacker, skill);
		}
	}

	private static Runnable autoplay(Player p) throws Exception
	{
		var task = Class.forName(AutoPlayTaskManager.class.getName() + "$AutoPlay");
		var ctor = task.getDeclaredConstructor(AutoPlayTaskManager.class, Set.class);
		ctor.setAccessible(true);
		p.setAutoPlaying(true);
		return (Runnable) ctor.newInstance(AutoPlayTaskManager.getInstance(), Set.of(p));
	}

	private static void stop(Player p)
	{
		p.getAI().setIntentionIdle();
		p.setTarget(null);
		p.setAutoPlaying(false);
		AiBattleNavigation.leave(p);
	}

	private static void clicks(Player p, Mob mob)
	{
		var handler = new NpcClick();
		assert handler.onAction(p, mob, true) && p.getTarget() == mob && !p.isMoving();
		assert handler.onAction(p, mob, true);
	}

	private static void turn(Player p)
	{
		assert p.isMoving() : p.getName() + " stopped";
		assert p.getYdestination() < Y - 70 : p.getName() + " ran into the wall";
		assert AiBattleRoute.clear(p.getX(), p.getY(), p.getZ(), p.getXdestination(), p.getYdestination(), p.getZdestination(), p.getInstanceId());
	}

	private static void doorsAndFloors() throws Exception
	{
		Player p = player("Gate", 20);
		var gate = DoorData.getInstance().getDoor(20210001);
		assert !gate.isOpen() && !geo.canSeeTarget(p, visible);
		assert AiBattlePath.nearest(p, List.of(visible)) == null;
		clicks(p, visible);
		assert p.getTarget() == visible && !p.isMoving() && p.getAI().getIntention() != Intention.ATTACK;
		gate.setOpen(true);
		assert geo.canSeeTarget(p, visible) && AiBattlePath.nearest(p, List.of(visible)) == visible;
		p.getAI().setIntentionAttack(visible);
		assert p.isMoving() && p.getXdestination() < X - 350;
		// A gate can shut after the initial unobstructed click.
		gate.setOpen(false);
		var follow = CreatureFollowTaskManager.class.getDeclaredMethod("follow", Creature.class, int.class);
		follow.setAccessible(true);
		follow.invoke(CreatureFollowTaskManager.getInstance(), p, 20);
		assert !p.isMoving() && !p.isAttackingNow() && !p.getAI().isFollowing();
		gate.setOpen(true);
		stop(p);
		var upstairs = new Mob(X, Y, -11168);
		assert geo.getHeight(X, Y, -11168) == -11168 && !geo.canSeeTarget(p, upstairs);
		assert AiBattlePath.nearest(p, List.of(upstairs)) == null;
		clicks(p, upstairs);
		assert !p.isMoving() && !p.isAttackingNow();
		upstairs.remove();
		stop(p);
		System.out.println("PASS closed and reopened door, unreachable upper floor, direct attack");
	}

	@SuppressWarnings("unchecked")
	private static void choices() throws Exception
	{
		Player owner = player("Captain", 20);
		AiBot mate = bot("Picker");
		AiCompanionState.take(mate.getName(), owner.getName(), any -> true);
		AiCompanion.setPack(owner.getName(), mate.getName());
		var team = AiCrew.team(owner);
		team.auto = true;
		team.anchor = new int[]{X, Y, Z};
		assert owner.calculateDistance3D(hidden) < owner.calculateDistance3D(visible);
		assert !geo.canSeeTarget(owner, hidden) && geo.canSeeTarget(owner, visible);
		var crowded = new ArrayList<Mob>();
		for (int i = 1; i < 8; i++) crowded.add(new Mob(hidden.getX() - i, hidden.getY(), hidden.getZ()));
		assert AiCrewFight.around(mate, owner, 600, 1) == visible;
		assert AiCrewFight.fresh(mate, owner, team, 600) == visible;
		assert AiCrewFight.prey(mate, owner) == visible;
		assert mate.idleTarget(owner, 600) == visible;
		assert AiBattlePath.preferred(owner, List.of(hidden, visible), 1, 1).get(0).mob() == hidden;
		var independent = bot("Independent");
		Player solo = independent.getPlayer();
		assert independent.getHunt().nearestFree(solo, 600) == visible;
		var choose = AiHunt.class.getDeclaredMethod("choosePick", Player.class, List.class, ToDoubleFunction.class, Predicate.class);
		choose.setAccessible(true);
		var all = World.getVisibleObjectsInRange(solo, Monster.class, 600);
		assert choose.invoke(independent.getHunt(), solo, all, (ToDoubleFunction<Monster>) m -> 0, (Predicate<Monster>) m -> true) == visible;
		assert AiPull.campTarget(solo, team.anchor, false) == visible;
		assert AiAgentRun.seen(solo, "20213", true) == visible;
		assert AiAgentRun.seen(solo, "Porta", true) == visible;
		hidden.setTarget(solo);
		visible.setTarget(solo);
		assert independent.attackerOf(solo, 600) == visible;
		assert independent.getHunt().pressTarget(solo, List.of(hidden, visible), null) == visible;
		var split = AiCrewFight.class.getDeclaredMethod("pick", Player.class, Player.class, AiCrew.Team.class, Monster.class);
		split.setAccessible(true);
		assert split.invoke(null, solo, owner, team, null) == visible;
		hidden.setTarget(null);
		visible.setTarget(null);
		System.out.println("PASS camp pull, named attack, self-defence and distributed targets");
		Runnable auto = autoplay(owner);
		auto.run();
		assert owner.getTarget() == visible;
		owner.getAI().setIntentionIdle();
		owner.setTarget(null);
		mate.getPlayer().setTarget(visible);
		Set<Integer> driven = (Set<Integer>) field(AiCrewFight.class, "DRIVEN").get(null);
		driven.add(owner.getObjectId());
		for (int i = 0; i < 4; i++)
		{
			auto.run();
			assert owner.getTarget() == visible : "captain lost target on cycle " + i;
		}
		driven.remove(owner.getObjectId());
		stop(owner);
		stop(mate.getPlayer());
		crowded.forEach(Mob::remove);
		System.out.println("PASS eight nearer hidden monsters, solo hunting, crew, captain and four autoplay cycles");
	}

	private static void recovery() throws Exception
	{
		var p = player("Recovery", 20);
		var longer = new Mob(12392, 117128, Z);
		int radius = AiBattlePath.radius(p, hidden, 20);
		assert p.calculateDistance3D(longer) < p.calculateDistance3D(hidden);
		assert AiBattlePath.plan(p, longer, radius).distance() > AiBattlePath.plan(p, hidden, radius).distance();
		assert AiBattlePath.nearest(p, List.of(longer, hidden)) == hidden;
		clicks(p, longer);
		longer.getLocation().setXYZ(visible.getX(), visible.getY(), visible.getZ());
		AiBattleNavigation.tick(System.currentTimeMillis() + 1000);
		assert p.isMoving() && p.getXdestination() < X - 350;
		stop(p);
		longer.remove();
		System.out.println("PASS shorter route to the farther monster and a moving target");
		clicks(p, hidden);
		turn(p);
		p.getAI().setIntentionMoveTo(new Location(X - 100, Y, Z));
		AiBattleNavigation.tick(System.currentTimeMillis() + 3000);
		assert p.getAI().getIntention() == Intention.MOVE_TO && p.getXdestination() == X - 100;
		stop(p);
		p.getLocation().setXYZ(X, Y, Z);
		var auto = autoplay(p);
		clicks(p, hidden);
		p.stopMove(null); // No ARRIVED event. Rebuild once, then release the stuck action.
		auto.run();
		AiBattleNavigation.tick(System.currentTimeMillis() + 3000);
		turn(p);
		p.stopMove(null);
		AiBattleNavigation.tick(System.currentTimeMillis() + 3000);
		assert !p.isMoving() && p.getAI().getIntention() == Intention.IDLE && p.getTarget() == null;
		assert AiBattlePath.nearest(p, List.of(hidden)) == null;
		auto.run();
		assert p.getTarget() == visible;
		AiBattlePath.expire(System.currentTimeMillis() + 10000);
		assert AiBattlePath.nearest(p, List.of(hidden)) == hidden;
		stop(p);
		System.out.println("PASS manual cancellation, one retry on no progress, local cooldown and expiry");
	}

	private static void combat() throws Exception
	{
		visible.remove();
		Player manual = player("Manual", 20), ranged = player("Ranged", 650), mage = player("Mage", 20);
		Player auto = player("Automatic", 20), walker = bot("Fighter").getPlayer();
		Player caster = bot("Caster").getPlayer();
		Skill wind = SkillData.getInstance().getSkill(1177, 1);
		caster.addSkill(wind, false);
		caster.getAutoUseSettings().getAutoActions().remove(2);
		caster.getAutoUseSettings().getAutoSkills().add(wind.getId());
		assert AiBattlePath.range(caster) == caster.getMagicalAttackRange(wind);
		Runnable spells = autoplay(caster);
		spells.run();
		assert caster.getTarget() == hidden;
		turn(caster);
		Runnable tick = autoplay(auto);
		tick.run();
		assert auto.getTarget() == hidden;
		turn(auto);
		for (int i = 0; i < 4; i++)
		{
			tick.run();
			assert auto.getTarget() == hidden;
		}
		walker.getLocation().setXYZ(11912, Y, Z);
		walker.setTarget(hidden);
		walker.getAI().setIntentionAttack(hidden);
		turn(walker);
		clicks(manual, hidden);
		turn(manual);
		clicks(ranged, hidden);
		turn(ranged);
		mage.setTarget(hidden);
		double mp = mage.getCurrentMp();
		assert !mage.useMagic(wind, false, true) && !mage.isMoving();
		mage.setCurrentSkill(wind, false, false);
		mage.doCast(wind);
		assert !mage.isCastingNow() && mage.getCurrentMp() == mp;
		assert mage.useMagic(wind, false, false) && !mage.isCastingNow() && mage.getCurrentMp() == mp;
		turn(mage);
		// Keep a second monster in the same room. The longer approach needs more than one turn.
		var winding = new Mob(12392, 117128, Z);
		var runner = player("SeveralTurns", 20);
		clicks(runner, winding);
		assert runner.isMoving() && !geo.canSeeTarget(runner, winding);
		int nextX = runner.getXdestination(), nextY = runner.getYdestination(), legs = 1;
		long start = System.currentTimeMillis();
		boolean cast = false;
		long last = start;
		var fighters = List.of(manual, ranged, auto, walker);
		while (System.currentTimeMillis() - start < 12000)
		{
			Thread.sleep(40);
			long now = System.currentTimeMillis();
			if (now - last >= 700)
			{
				AiBattleNavigation.tick(now);
				tick.run();
				spells.run();
				last = now;
			}
			assert auto.getTarget() == hidden && illegal == null : "lost target or illegal hit: " + illegal;
			for (Player p : fighters) assert !p.isAttackingNow() || geo.canSeeTarget(p, hidden) : p.getName();
			assert runner.getTarget() == winding && (!runner.isAttackingNow() || geo.canSeeTarget(runner, winding));
			if (runner.isMoving() && (runner.getXdestination() != nextX || runner.getYdestination() != nextY))
			{
				nextX = runner.getXdestination();
				nextY = runner.getYdestination();
				legs++;
			}
			if (mage.isCastingNow() || mage.getCurrentMp() < mp)
			{
				assert geo.canSeeTarget(mage, hidden) && mage.calculateDistance3D(hidden) > 300;
				cast = true;
			}
			if (HITS.contains(runner) && HITS.containsAll(fighters) && cast && !mage.isCastingNow() && mage.getCurrentMp() < mp) break;
		}
		for (Player p : fighters) assert HITS.contains(p) : p.getName() + " never hit the monster";
		assert cast && !mage.isCastingNow() && mage.getCurrentMp() < mp;
		assert caster.getTarget() == hidden && geo.canSeeTarget(caster, hidden) && caster.calculateDistance3D(hidden) > 300;
		assert ranged.calculateDistance3D(hidden) > 300;
		assert HITS.contains(runner) && legs >= 3 : "multi-turn attack stopped after " + legs + " legs";
		System.out.println("PASS manual attack reached the second monster after " + legs + " legs");
		System.out.printf(Locale.ROOT, "PASS melee, bot, autoplay, ranged hit at %.1f, Wind Strike at %.1f, Shift held position%n",
			ranged.calculateDistance3D(hidden), mage.calculateDistance3D(hidden));
	}

	private static Player ruins(Player p, int x, int y)
	{
		assert geo.hasGeo(x, y);
		p.getStat().setLevel((byte) 20);
		p.getLocation().setXYZ(x, y, geo.getHeight(x, y, -6656));
		p.setWorldRegion(World.getRegion(p));
		p.getWorldRegion().incrementActiveNeighbors();
		return p;
	}

	/** Two adjoining rooms, a distant connecting corridor and a second route that exceeds the native search. */
	private static void elvenRuins() throws Exception
	{
		var monsters = new java.util.HashMap<Integer, Mob>();
		for (String row : Files.readAllLines(Path.of("dre-vanul.txt")))
		{
			var pos = row.split(" ");
			int x = Integer.parseInt(pos[0]);
			monsters.put(x, new Mob(x, Integer.parseInt(pos[1]), Integer.parseInt(pos[2]), true));
		}
		assert monsters.size() == 10;
		var behind = monsters.get(46746);
		var open = monsters.get(46786);
		var solo = bot("RuinsHunter");
		var fighter = ruins(solo.getPlayer(), 46728, 247064);
		var owner = ruins(player("RuinsCaptain", 20), 46728, 247064);
		var mate = bot("RuinsHelper");
		ruins(mate.getPlayer(), 46728, 247064);
		AiCompanionState.take(mate.getName(), owner.getName(), any -> true);
		AiCompanion.setPack(owner.getName(), mate.getName());
		var team = AiCrew.team(owner);
		team.auto = true;
		team.anchor = new int[]{owner.getX(), owner.getY(), owner.getZ()};
		assert owner.calculateDistance3D(behind) < 160 && owner.calculateDistance3D(open) > 280;
		assert !geo.canSeeTarget(owner, behind) && geo.canSeeTarget(owner, open);
		assert AiCrewFight.fresh(mate, owner, team, 600) == open;
		assert solo.getHunt().nearestFree(fighter, 600) == open;
		var auto = autoplay(owner);
		auto.run();
		assert owner.getTarget() == open;
		stop(owner);
		System.out.println("PASS Elven Ruins, 10 Dre Vanul Lv20 spawns, captain, crew and solo chose visible 283 over hidden 159");

		var longWay = monsters.get(47228);
		var narrow = monsters.get(47127);
		// The far gallery looks very close across the wall but needs a journey through the rest of the dungeon.
		var gallery = ruins(player("Gallery", 20), 47432, 247112);
		var far = monsters.get(47033);
		assert gallery.calculateDistance3D(far) < 535;
		clicks(gallery, far);
		var runner = ruins(player("Corridor", 20), 47128, 246104);
		var delayed = ruins(player("SideRoom", 20), 47048, 246184);
		var abort = ruins(player("Cancelled", 20), 47048, 246184);
		clicks(abort, narrow);
		assert AiBattlePath.searching(abort, narrow, AiBattlePath.radius(abort, narrow, 20));
		abort.getAI().setIntentionIdle();
		clicks(delayed, narrow);
		clicks(runner, longWay);
		assert runner.isMoving() && runner.getXdestination() == 47240 && runner.getYdestination() == 246168;
		clicks(fighter, behind);
		assert fighter.isMoving() && fighter.getYdestination() < fighter.getY();
		for (var mob : monsters.values()) if (mob != behind && mob != longWay && mob != narrow && mob != far) mob.remove();
		var automatic = ruins(player("RuinsAuto", 20), 46728, 247064);
		var tick = autoplay(automatic);
		tick.run();
		assert automatic.getTarget() == behind;
		var fights = Map.of(runner, longWay, delayed, narrow, fighter, behind, automatic, behind);
		long start = System.currentTimeMillis(), last = start, lastAuto = start;
		while (System.currentTimeMillis() - start < 48000 && !HITS.containsAll(fights.keySet()))
		{
			Thread.sleep(50);
			long now = System.currentTimeMillis();
			if (now - last >= 400)
			{
				AiBattleNavigation.tick(now);
				last = now;
			}
			if (now - lastAuto >= 700)
			{
				tick.run();
				lastAuto = now;
			}
			assert !abort.isMoving() && !abort.isAttackingNow() && !HITS.contains(abort);
			for (var entry : fights.entrySet())
			{
				var p = entry.getKey();
				assert p.getTarget() == entry.getValue() : p.getName() + " dropped its target";
				assert !p.isAttackingNow() || geo.canSeeTarget(p, entry.getValue()) : p.getName();
			}
		}
		for (Player p : fights.keySet())
		{
			assert HITS.contains(p) : p.getName() + " failed at " + p.getX() + "," + p.getY() + " " + p.getAI().getIntention();
			stop(p);
		}
		assert !AiBattlePath.searching(abort, narrow, AiBattlePath.radius(abort, narrow, 20));
		assert !gallery.isMoving() && !HITS.contains(gallery) && gallery.getTarget() == far;
		assert gallery.getAI().getIntention() != Intention.ATTACK;
		assert illegal == null : illegal;
		System.out.println("PASS Elven Ruins, long corridor, background route, cancellation, bot and autoplay hit their monsters");
	}

	private static void test() throws Exception
	{
		if (!CombatNavigationTest.class.desiredAssertionStatus() || !Files.exists(Path.of(".navigation-test"))) throw new AssertionError("Run navigation.py");
		ServerConfig.DATAPACK_ROOT = new File(".");
		GeoEngineConfig.load();
		GeoEngineConfig.GEODATA_PATH = Path.of("data/geodata");
		PlayerConfig.load();
		ClassBalanceConfig.load();
		AutoPlayConfig.load();
		ThreadPool.init();
		World.init();
		geo = GeoEngine.getInstance();
		assert geo.hasGeo(X, Y);
		EffectMasterHandler.main(new String[0]);
		TargetHandler.getInstance().registerHandler(new One());
		AiBattleNavigation.init();
		assert AiBotManager.plugAutoPlayTarget();
		// Two real Porta spawns in data/spawns/Others/20_21.xml, on opposite sides of a corner in Cruma.
		hidden = new Mob(12519, 116858, -12082);
		visible = new Mob(11682, 116808, -12082);
		doorsAndFloors();
		choices();
		recovery();
		elvenRuins();
		combat();
	}

	public static void main(String[] args)
	{
		try
		{
			test();
			System.exit(0);
		}
		catch (Throwable t)
		{
			t.printStackTrace();
			System.exit(1);
		}
	}
}
