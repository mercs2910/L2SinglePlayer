package org.l2jmobius.gameserver.aibots;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.groups.PartyDistributionType;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.spawns.Spawn;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.mechanics.effects.EffectType;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageReceived;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureSkillUse;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;

/** Only runs from arena.py. Uses the live rules, native mobs, class trees, weapons, party, geodata and AI. */
public final class CombatArena
{
	record Room(String name, int x, int y, int z, int level, int[] enemies) {}
	static final Room[] ROOMS = {
		new Room("Cruma", 12519, 116858, -12082, 42, new int[]{20213, 20214, 20215, 21035, 20216}),
		new Room("ToI", 113424, 14700, -5004, 61, new int[]{20811, 20809, 20814, 20810, 20811}),
		new Room("LoA", 136700, 114440, -3660, 61, new int[]{20621, 20620, 21084, 20620, 20621})
	};
	final List<AiBot> bots = new ArrayList<>();
	final List<Monster> mobs = new ArrayList<>();
	final Map<Integer, Double> mp = new HashMap<>();
	final Set<Integer> close = new HashSet<>(), held = new HashSet<>(), died = new HashSet<>();
	final Map<Player, Integer> shotIds = new HashMap<>();
	final Map<Player, Integer> arrows = new HashMap<>();
	final Room room;
	final String variant;
	final int round;
	long start, nextSplit;
	final Map<Integer, Long> sleepStart = new HashMap<>();
	volatile int attempts;
	volatile int landed, resisted, interceptions, heals;
	final Map<Integer, Integer> failures = new HashMap<>();
	final Map<Integer, Player> initialVictims = new java.util.concurrent.ConcurrentHashMap<>();
	final Set<Integer> reached = java.util.concurrent.ConcurrentHashMap.newKeySet();
	volatile boolean wastedReserve;
	volatile double recovered;
	volatile int initialHP;
	static Field feedback;
	static final Map<Monster, CombatArena> OBSERVED = new java.util.concurrent.ConcurrentHashMap<>();
	volatile double damage;
	volatile int rangedHits, switches;
	Monster previousHit;
	int focusTicks, together, overlap, wake, dangerTicks, nearTicks;
	final Map<Monster, Integer> casts = new HashMap<>();
	final Set<Integer> touched = new HashSet<>();
	int backlineTicks, ownerTicks;
	Map<String, AiBot> roster;
	double spent;
	long usedShots, usedArrows;
	final Map<Player, Long> lastShots = new HashMap<>(), lastArrows = new HashMap<>();
	int dx, dy, ox, oy;

	CombatArena(Room room, String variant, int round)
	{
		this.room = room;
		this.variant = variant;
		this.round = round;
	}

	static void check(boolean valid, String failure)
	{
		if (!valid) throw new AssertionError(failure);
	}

	static void gear(Player player, int... ids)
	{
		for (int id : ids)
		{
			var item = player.getInventory().addItem(ItemProcessType.REWARD, id, 1, player, null);
			player.getInventory().equipItem(item);
			check(item.isEquipped(), "failed to equip " + item);
		}
	}

	void create(int job) throws Exception
	{
		final String name = "Arena" + room.name + round + "x" + bots.size();
		final AiBotManager manager = AiBotManager.getInstance();
		final String result = manager.spawnBot(name, AiCareer.baseOf(job), null, job);
		final AiBot bot = manager.getBot(name);
		check((bot != null) && bot.isSpawned(), result);
		// Disable intercity travel and shopping, keep the actual combat, support and autoplay timers.
		for (String field : List.of("_seekTask", "_pumpTask"))
		{
			Field f = AiBot.class.getDeclaredField(field);
			f.setAccessible(true);
			((Future<?>) f.get(bot)).cancel(false);
		}
		final Player p = bot.getPlayer();
		p.addExpAndSp(ExperienceData.getInstance().getExpForLevel(room.level) - p.getExp(), 0);
		p.setPlayerClass(job);
		p.setBaseClass(job);
		p.rewardSkills();
		p.giveAvailableSkills(false, true, true);
		check(p.getLevel() == room.level && p.getPlayerClass().getId() == job, "level or profession");
		boolean high = room.level >= 52;
		boolean bow = AiTactics.profile(p).role == AiTactics.Role.ARCHER;
		boolean mage = AiGroup.isMystic(p);
		boolean dagger = job == 55 || job == 117;
		if (full() || variant.equals("solo"))
		{
			// Equipment is limited by the party's budget. Never backfill from the level cap.
			boolean budget = variant.equals("fullbudget") && tier() == 2;
			int tier = budget ? 1 : tier();
			if (mage) gear(p, switch (tier)
			{
				case 1 -> new int[]{budget ? 192 : 189, 437, 470, 2450, 2426, 2411};
				case 2 -> new int[]{6313, 439, 471, 2454, 2430, 2414, 2497};
				default -> new int[]{7722, 2406, 2415, 5716, 5732, 110};
			});
			else if (dagger) gear(p, tier == 2 ? new int[]{228, 401, 2414, 2461, 2437} : new int[]{234, 2391, 2416, 5719, 5735});
			else if (bow) gear(p, switch (tier)
			{
				case 1 -> new int[]{budget ? 281 : 280, 395, 417, 2411, 2449, 2424};
				case 2 -> new int[]{4824, 401, 2414, 2461, 2437};
				default -> new int[]{4830, 2391, 2416, 5719, 5735};
			});
			else
			{
				if (job == 34 || job == 107) gear(p, budget ? 2551 : tier == 1 ? 2548 : tier == 2 ? 2582 : 2626);
				else gear(p, budget ? 72 : tier == 1 ? 2499 : tier == 2 ? 4708 : 4717, tier == 1 ? 2493 : tier == 2 ? 2497 : 110);
				gear(p, switch (tier)
				{
					case 1 -> new int[]{352, 2378, 2411, 2449, 2425};
					case 2 -> new int[]{356, 2414, 2462, 2438};
					default -> new int[]{2381, 2417, 5722, 5738};
				});
			}
			gear(p, switch (tier)
			{
				case 1 -> new int[]{913, 850, 850, 881, 881};
				case 2 -> new int[]{119, 854, 854, 886, 886};
				default -> new int[]{926, 864, 864, 895, 895};
			});
			int set = switch (tier)
			{
				case 1 -> mage ? 3507 : bow ? 3505 : 3506;
				case 2 -> mage ? 3510 : bow || dagger ? 3515 : 3516;
				default -> mage ? 3523 : bow || dagger ? 3526 : 3525;
			};
			check(p.getKnownSkill(set) != null, "incomplete armor set " + set);
			check(AiSocial.weaponGrade(p) == tier(), "wrong grade of weapon");
		}
		else if (mage) gear(p, high ? 148 : 84, high ? 2398 : 439, high ? 2403 : 471, 2454, 2423, high ? 2416 : 517);
		else if (bow) gear(p, high ? 287 : 286, high ? 2391 : 401, high ? 2416 : 517, 608, 2437);
		else gear(p, 135, 356, 2414, 608, 2437);
		int grade = AiSocial.weaponGrade(p);
		if (bow)
		{
			arrows.put(p, AiBrain.arrowFor(grade));
			p.getInventory().addItem(ItemProcessType.REWARD, arrows.get(p), 300, p, null);
		}
		shotIds.put(p, mage && variant.equals("fullbudget") ? AiBrain.plainSpiritshotFor(grade) : AiBrain.shotFor(AiSocial.profile(p), grade));
		p.getInventory().addItem(ItemProcessType.REWARD, shotIds.get(p), 800, p, null);
		AiBot.refreshSupplies(p);
		if (bots.isEmpty() && !variant.equals("solo"))
		{
			p.setPartyDistributionType(PartyDistributionType.BY_TURN);
			p.setParty(new Party(p, p.getPartyDistributionType()));
		}
		else if (!bots.isEmpty()) p.joinParty(bots.getFirst().getPlayer().getParty());
		bots.add(bot);
		Consumer<OnCreatureDamageReceived> damageListener = event -> hit(event.getDamage());
		p.addListener(new ConsumerEventListener(p, EventType.ON_CREATURE_DAMAGE_RECEIVED, damageListener, this));
		if (AiTactics.role(p) == AiTactics.Role.ARCHER || AiTactics.role(p) == AiTactics.Role.NUKER)
		{
			Consumer<OnCreatureDamageDealt> dealt = event -> {
				if (event.getTarget() instanceof Monster m && event.getDamage() > 0 && !event.isDamageOverTime()
					&& (event.getSkill() == null || !event.getSkill().isAOE()) && mobs.contains(m)) impact(m);
			};
			p.addListener(new ConsumerEventListener(p, EventType.ON_CREATURE_DAMAGE_DEALT, dealt, this));
		}
		Consumer<OnCreatureSkillUse> skillListener = event -> {
			if (event.getSkill().hasEffectType(EffectType.HEAL) && event.getTarget() == bots.getFirst().getPlayer()) heals++;
			if ((event.getTarget() instanceof Monster m) && AiTacticsOdds.control(event.getSkill()))
			{
				control(p, m, event.getSkill().getId());
			}
		};
		p.addListener(new ConsumerEventListener(p, EventType.ON_CREATURE_SKILL_USE, skillListener, this));
	}

	// Count real arrows and direct spells independently from the 50 ms target samples.
	synchronized void impact(Monster target)
	{
		rangedHits++;
		if (previousHit != null && previousHit != target && !previousHit.isAlikeDead() && previousHit.getCurrentHp() > 0) switches++;
		previousHit = target;
	}

	synchronized void hit(double amount)
	{
		damage += amount;
	}

	synchronized void control(Player p, Monster target, int skill)
	{
		if (variant.equals("crewrescue") && p == bots.get(4).getPlayer() && p.getCurrentMpPercent() < 25) wastedReserve = true;
		attempts++;
		casts.merge(target, 1, Integer::sum);
		if (target.isSleeping() || target.isRooted() || target.isStunned()) overlap++;
		System.out.printf("ARENA CAST %d %s %d -> %d%n", elapsed(), p.getPlayerClass(), skill, mobs.indexOf(target));
	}

	@SuppressWarnings("unchecked")
	static void observe() throws Exception
	{
		// Older baselines have no outcome callback. Never infer a resist from an interrupted cast or a vetoed action.
		try { feedback = Skill.class.getField("AIBOTS_EFFECT"); }
		catch (NoSuchFieldException old) { return; }
		var original = (Consumer<BuffInfo>)feedback.get(null);
		check(original != null, "unregistered outcome callback");
		feedback.set(null, (Consumer<BuffInfo>)info -> {
			original.accept(info);
			if (!(info.getEffected() instanceof Monster target) || !AiTacticsOdds.control(info.getSkill()) || info.getSkill().isAOE()) return;
			CombatArena room = OBSERVED.get(target);
			if (room == null) return;
			boolean effective = !info.isRemoved() && info.isInUse() && target.getEffectList().getBuffInfoBySkillId(info.getSkill().getId()) == info;
			room.resolved(target, info, effective);
		});
	}

	synchronized void resolved(Monster target, BuffInfo info, boolean success)
	{
		if (success)
		{
			landed++;
			Player victim = initialVictims.get(target.getObjectId());
			if (victim != null && info.getSkill().hasEffectType(EffectType.ROOT) && !reached.contains(target.getObjectId())
				&& target.calculateDistance2D(victim) > AiTacticsKite.reach(target)) interceptions++;
		}
		else
		{
			resisted++;
			failures.merge(target.getObjectId(), 1, Integer::sum);
		}
	}

	long elapsed()
	{
		return System.currentTimeMillis() - start;
	}

	Location at(int forward, int sideways)
	{
		int x = ox + dx * forward - dy * sideways;
		int y = oy + dy * forward + dx * sideways;
		return new Location(x, y, GeoEngine.getInstance().getHeight(x, y, room.z));
	}

	Location playerSpot(int i)
	{
		return at(i >= 3 ? -70 : 0, i == 0 ? 0 : ((i % 2 == 1 ? 1 : -1) * (i < 3 ? 60 : 125)));
	}

	Location mobSpot(int i)
	{
		return at(new int[]{520, 580, 630, 545, 660}[i], new int[]{0, 135, -135, -55, 70}[i]);
	}

	void openFloor()
	{
		var geo = GeoEngine.getInstance();
		for (int radius = 0; radius <= 900; radius += 100)
		for (int x = -radius; x <= radius; x += 100)
		for (int y = -radius; y <= radius; y += 100)
		{
			if (Math.max(Math.abs(x), Math.abs(y)) != radius) continue;
			ox = room.x + x;
			oy = room.y + y;
			DIRECTION: for (int d = 0; d < 4; d++)
			{
				dx = new int[]{1, -1, 0, 0}[d];
				dy = new int[]{0, 0, 1, -1}[d];
				for (int i = 0; i < bots.size(); i++)
				{
					Location p = playerSpot(i);
					if (Math.abs(p.getZ() - room.z) > 150) continue DIRECTION;
					for (int n = 0; n < room.enemies.length; n++)
					{
						Location q = mobSpot(n);
						if ((Math.abs(q.getZ() - room.z) > 150) || !geo.canMoveToTarget(p, q)
							|| !geo.canSeeTarget(p.getX(), p.getY(), p.getZ(), q.getX(), q.getY(), q.getZ())) continue DIRECTION;
					}
				}
				return;
			}
		}
		throw new AssertionError("No open floor in " + room);
	}

	int tier()
	{
		return room.level < 52 ? 1 : variant.endsWith("b") ? 3 : 2;
	}

	boolean full()
	{
		return variant.startsWith("full") || variant.startsWith("crew") || variant.equals("field");
	}

	// Positive decreases only. Party loot can add hundreds of arrows to one member mid-fight.
	long consumed(Map<Player, Integer> supplies, Map<Player, Long> last)
	{
		long spent = 0;
		for (var item : supplies.entrySet())
		{
			Player p = item.getKey();
			long current = p.getInventory().getInventoryItemCount(item.getValue(), -1);
			Long previous = last.put(p, current);
			if (previous != null && previous > current) spent += previous - current;
		}
		return spent;
	}

	void prebuff(Player who)
	{
		// Existing pre-pull effects from this party only, at the highest learned rank and with real slot limits.
		for (int id : new int[]{11001, 11002, 11003, 11004, 11005, 11007, 1085, 1240, 1062, 1035,
			11031, 11032, 11033, 11034, 11035, 11036})
		{
			Skill best = null;
			Player caster = null;
			for (AiBot b : bots)
			{
				Player p = b.getPlayer();
				Skill known = p.getKnownSkill(id);
				if (known != null && (best == null || known.getLevel() > best.getLevel()))
				{
					best = known;
					caster = p;
				}
			}
			if (best == null) continue;
			if (!who.isAffectedBySkill(id)) best.applyEffects(caster, who);
			check(who.isAffectedBySkill(id), "missing " + best.getName());
		}
		int buffs = who.getEffectList().getBuffCount();
		check(buffs >= 6 && who.isAffectedBySkill(11031) && who.isAffectedBySkill(11032), "buff setup");
		check(who.getAutoSoulShot().contains(shotIds.get(who)), "shots disabled");
		if (who == bots.getFirst().getPlayer()) System.out.printf("ARENA READY grade=%s buffs=%d rhythms=%d%n", tier() == 1 ? "D" : tier() == 2 ? "C" : "B", buffs, who.getDanceCount());
	}

	void prepare() throws Exception
	{
		for (int job : switch (variant)
		{
			case "solo" -> new int[]{12};
			case "full", "fullb", "fullsplit", "crew", "crewb", "crewrescue", "field", "fullbudget" -> new int[]{9, 24, 12, 16, 17, 5, 21, 34, 43};
			case "fullmagic", "fullmagicb", "crewmagic", "crewmagicb" -> new int[]{12, 27, 40, 16, 17, 5, 21, 34, 43};
			case "magic" -> new int[]{12, 27, 40, 16, 43};
			case "tank" -> new int[]{9, 24, 5, 16, 17};
			case "crewspoil" -> new int[]{9, 24, 55, 16, 17, 5, 21, 34, 43};
			case "crewspoilb" -> new int[]{92, 102, 117, 97, 98, 90, 100, 107, 105};
			case "mixed" -> new int[]{9, 24, 12, 16, 17};
			default -> throw new IllegalArgumentException("Unknown party: " + variant);
		}) create(job);
		openFloor();
		System.out.printf("ARENA ROOM %s %s %d %d %d%n", room.name, variant, ox, oy, playerSpot(0).getZ());
		for (int i = 0; i < bots.size(); i++)
		{
			AiBot b = bots.get(i);
			Player p = b.getPlayer();
			check(b.jumpTo(playerSpot(i), "arena"), "teleport failed");
			p.setSpawnProtection(false);
			p.setTeleportProtection(false);
			p.setRunning();
			if (variant.equals("field")) b.getCombat().freshBuffs();
			else if (full()) prebuff(p);
			else for (int[] buff : new int[][]{{1040, 3}, {1068, 3}, {1204, 2}, {1085, 3}, {1059, 3}, {1086, 2}})
			{
				SkillData.getInstance().getSkill(buff[0], buff[1]).applyEffects(p, p);
			}
			p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
			mp.put(p.getObjectId(), p.getCurrentMp());
			System.out.printf("ARENA PLAYER %s hp=%d mp=%d attack=%.1f magic=%.1f weapon=%d auto=%s%n", p.getPlayerClass(),
				p.getMaxHp(), p.getMaxMp(), p.getPAtk(null), p.getMAtk(null, null), p.getActiveWeaponItem().getId(), AiTactics.autoSkills(p));
		}
		Thread.sleep(500);
		Player leader = bots.getFirst().getPlayer();
		if (variant.equals("field")) prepareInGame(leader);
		for (Monster other : World.getVisibleObjectsInRange(leader, Monster.class, 1450, m -> !m.isDead() && !m.isRaid()))
		{
			System.out.println("ARENA EXTRA " + other + " " + other.calculateDistance3D(leader));
			other.deleteMe();
		}
		for (int n = 0; n < (variant.equals("solo") ? 2 : room.enemies.length); n++)
		{
			Spawn spawn = new Spawn(room.enemies[n]);
			Location pos = mobSpot(n);
			spawn.setXYZ(pos.getX(), pos.getY(), pos.getZ());
			spawn.setAmount(1);
			spawn.setRandomWalking(false);
			spawn.init();
			spawn.stopRespawn();
			Monster mob = (Monster)spawn.getLastSpawn();
			check(!mob.isRaid() && !mob.isDead() && GeoEngine.getInstance().canSeeTarget(leader, mob), "no line of sight");
			mobs.add(mob);
		}
		for (var bot : bots)
		{
			for (int id : new int[]{1069, 1201, 1097, 1011, 92})
			{
				var skill = bot.getPlayer().getKnownSkill(id);
				if (skill != null && AiTacticsOdds.control(skill))
					System.out.printf("ARENA ODDS %s %d level=%d predicted=%.1f%n", bot.getName(), id, skill.getLevel(), AiTacticsOdds.landChance(bot.getPlayer(), mobs.getFirst(), skill));
			}
		}
	}

	void prepareInGame(Player leader) throws Exception
	{
		// No injected effects, MP reset or shortcut: actual party support must prepare the group here.
		long begin = System.currentTimeMillis();
		while (System.currentTimeMillis() - begin < 80_000)
		{
			if (leader.isAffectedBySkill(11031) && leader.isAffectedBySkill(11032) && leader.getEffectList().getBuffCount() >= 4
				&& leader.getEffectList().getBuffs().stream().anyMatch(e -> e.getSkill().getId() >= 31001 && e.getSkill().getId() <= 31007)) break;
			Thread.sleep(500);
		}
		var active = leader.getEffectList();
		System.out.printf("ARENA FIELD buffs=%d rhythms=%d power=%b defense=%b elapsed=%d%n", active.getBuffCount(),
			active.getDanceCount(), leader.isAffectedBySkill(11031), leader.isAffectedBySkill(11032), System.currentTimeMillis() - begin);
		check(leader.isAffectedBySkill(11031) && leader.isAffectedBySkill(11032) && active.getBuffCount() >= 4
			&& active.getBuffs().stream().anyMatch(e -> e.getSkill().getId() >= 31001 && e.getSkill().getId() <= 31007), "missing live party buffs");
		for (AiBot b : bots) mp.put(b.getPlayer().getObjectId(), b.getPlayer().getCurrentMp());
	}

	boolean crew()
	{
		return variant.startsWith("crew");
	}

	@SuppressWarnings("unchecked")
	void captain() throws Exception
	{
		// Keep the real Player and its inventory, detach the spawn helper and all its bot combat/supply tasks.
		AiBot holder = bots.getFirst();
		Player p = holder.getPlayer();
		holder.setHunting(false);
		holder.getCombat().stop(p);
		var manager = AiBotManager.getInstance();
		Field f = AiBotManager.class.getDeclaredField("_bots");
		f.setAccessible(true);
		roster = (Map<String, AiBot>)f.get(manager);
		check(roster.remove(p.getName().toLowerCase(Locale.ROOT)) == holder && !manager.isBot(p), "captain is a bot");
		for (AiBot bot : bots.subList(1, bots.size()))
		{
			check(AiCompanionState.take(bot.getName(), p.getName(), any -> true) == AiCompanionState.Take.OK, "crew owner");
			check(AiCompanion.serving(bot), "companion not serving");
		}
		AiCrew.team(p).seen = p;
		check(AiCrew.crew(p).size() == bots.size() - 1, "incomplete crew");
		AiCrewFight.auto(p, true, bots.get(1).getName());
		check(AiCrewFight.driven(p) && p.isAutoPlaying(), "captain autobattle off");
		for (AiBot bot : bots.subList(1, bots.size()))
			check(bot.getGoals().getMode() == AiGoals.Mode.ASSIST, "not assisting");
		System.out.println("ARENA CREW companions=" + AiCrew.crew(p).size() + " auto=true");
	}

	void release()
	{
		Player p = bots.getFirst().getPlayer();
		AiCrewFight.auto(p, false, null);
		check(!AiCrewFight.driven(p) && !p.isAutoPlaying(), "autobattle did not release captain");
		check(ownerTicks > 0, "captain never joined the fight");
		for (AiBot bot : bots.subList(1, bots.size())) AiCompanionState.release(bot.getName());
		roster.put(p.getName().toLowerCase(Locale.ROOT), bots.getFirst());
		System.out.println("ARENA CREW auto=false engagedSamples=" + ownerTicks);
	}

	void sample()
	{
		usedShots += consumed(shotIds, lastShots);
		usedArrows += consumed(arrows, lastArrows);
		if (initialHP > 0) recovered = Math.max(recovered, bots.getFirst().getPlayer().getCurrentHp() - initialHP);
		int attackers = 0;
		Set<Integer> targets = new HashSet<>();
		for (AiBot b : bots)
		{
			Player p = b.getPlayer();
			if (b == bots.getFirst() && p.isAutoPlaying() && p.getTarget() instanceof Monster && (p.isCastingNow() || p.isAttackingNow())) ownerTicks++;
			if (p.isDead()) died.add(p.getObjectId());
			double now = p.getCurrentMp();
			spent += Math.max(0, mp.put(p.getObjectId(), now) - now);
			if ((p.getTarget() instanceof Monster m) && !m.isAlikeDead() && !AiGroup.isSupport(p) && !p.isDead())
			{
				attackers++;
				targets.add(m.getObjectId());
			}
		}
		if (attackers >= 2)
		{
			focusTicks++;
			if (targets.size() == 1) together++;
			else if (elapsed() >= nextSplit)
			{
				nextSplit = elapsed() + 500;
				var detail = new StringBuilder();
				for (AiBot bot : bots)
				{
					Player p = bot.getPlayer();
					if (p.getTarget() instanceof Monster m && !m.isAlikeDead() && !AiGroup.isSupport(p))
					{
						detail.append(" ").append(p.getPlayerClass()).append("=").append(mobs.indexOf(m))
							.append("/").append(p.getAI().getIntention()).append(p.isAutoPlaying() ? "" : "/manual")
							.append(p.isDisabled() ? "/disabled" : "").append(p.isMoving() ? "/move" : "")
							.append(p.isCastingNow() && p.getLastSkillCast() != null ? "/" + p.getLastSkillCast().getId() : "");
					}
				}
				System.out.println("ARENA SPLIT " + room.name + " " + elapsed() + detail);
			}
		}
		int threats = 0;
		for (Monster mob : mobs)
		{
			if (mob.isAlikeDead()) continue;
			Player initial = initialVictims.get(mob.getObjectId());
			if (initial != null && mob.calculateDistance2D(initial) <= AiTacticsKite.reach(mob)) reached.add(mob.getObjectId());
			if (AiBot.victimOf(mob) instanceof Player victim && !mob.isStunned() && !mob.isSleeping() && !mob.isParalyzed()
				&& (AiTactics.ranged(victim) || AiGroup.isSupport(victim)) && mob.calculateDistance2D(victim) < 110)
			{
				touched.add(mob.getObjectId());
				backlineTicks++;
			}
			if (mob.isSleeping() || mob.isRooted() || mob.isStunned()) held.add(mob.getObjectId());
			if (mob.isSleeping()) sleepStart.putIfAbsent(mob.getObjectId(), elapsed());
			else
			{
				Long since = sleepStart.remove(mob.getObjectId());
				if (since != null && mobs.stream().anyMatch(m -> m != mob && !m.isAlikeDead()))
				{
					wake++;
					long others = mobs.stream().filter(m -> m != mob && !m.isAlikeDead() && !m.isSleeping()).count();
					System.out.printf("ARENA WAKE %s mob=%d elapsedMs=%d otherAwake=%d%n",
						room.name, mobs.indexOf(mob), elapsed() - since, others);
				}
			}
			for (AiBot b : bots)
			{
				if (!b.getPlayer().isDead() && (AiTactics.role(b.getPlayer()) != AiTactics.Role.TANK) && (mob.calculateDistance2D(b.getPlayer()) < 110))
				{
					close.add(mob.getObjectId());
					if (!mob.isStunned() && !mob.isSleeping()) threats++;
					break;
				}
			}
		}
		if (threats > 1) dangerTicks++;
		nearTicks += threats;
	}

	long xp()
	{
		return bots.stream().mapToLong(b -> b.getPlayer().getExp()).sum();
	}

	void fight() throws Exception
	{
		for (Monster m : mobs) OBSERVED.put(m, this);
		if (variant.equals("crewrescue"))
		{
			Player hurt = bots.getFirst().getPlayer();
			hurt.setCurrentHp(hurt.getMaxHp() * .32);
			initialHP = (int)hurt.getCurrentHp();
			Player buffer = bots.get(4).getPlayer();
			buffer.setCurrentMp(buffer.getMaxMp() * .12);
			mp.put(buffer.getObjectId(), buffer.getCurrentMp());
		}
		long initial = xp();
		sample();
		start = System.currentTimeMillis();
		for (int i = 0; i < mobs.size(); i++)
		{
			Monster m = mobs.get(i);
			Player victim = bots.get(i < 3 ? 0 : i % bots.size()).getPlayer();
			initialVictims.put(m.getObjectId(), victim);
			m.addDamageHate(victim, 0, 100);
			m.setRunning();
			m.getAI().setIntentionAttack(victim);
		}
		// Each fighter enters with its own old target. A long sleep or root must not restore it.
		if (variant.equals("fullsplit"))
			for (int i = 0; i < bots.size(); i++) bots.get(i).getPlayer().setTarget(mobs.get((i + 2) % mobs.size()));
		if (crew()) captain();
		else for (AiBot bot : bots) bot.setHunting(true);
		long nextTick = 0;
		while ((elapsed() < (full() ? 90000 : 65000)) && (died.size() < bots.size()) && mobs.stream().anyMatch(m -> !m.isAlikeDead()))
		{
			if (crew() && elapsed() >= nextTick)
			{
				for (AiBot bot : bots.subList(1, bots.size())) bot.getGoals().modeTick();
				nextTick = elapsed() + 1000;
			}
			sample();
			Thread.sleep(50);
		}
		long duration = elapsed();
		sample();
		if (crew()) release();
		for (AiBot b : bots) b.setHunting(false);
		long killed = mobs.stream().filter(Monster::isAlikeDead).count();
		Thread.sleep(200);
		for (Monster m : mobs) OBSERVED.remove(m, this);
		int maxResist = failures.values().stream().mapToInt(i -> i).max().orElse(0);
		System.out.printf(Locale.ROOT, "ARENA RESULT room=%s party=%s round=%d grade=%s time=%d mobs=%d kills=%d xp=%d mp=%.0f deaths=%d hits=%.0f close=%d cast=%d controlled=%d overlap=%d wake=%d focus=%d samples=%d maxCast=%d crowdedMs=%d threatMs=%d shots=%d arrows=%d touches=%d backlineMs=%d landed=%d resisted=%d maxResist=%d intercepted=%d heals=%d recovered=%.0f rangedHits=%d switches=%d%n",
			room.name, variant, round, full() || variant.equals("solo") ? " DCB".charAt(tier()) : "-", duration, mobs.size(), killed, xp() - initial, spent, died.size(), damage, close.size(), attempts, held.size(), overlap, wake, together, focusTicks, casts.values().stream().mapToInt(i -> i).max().orElse(0), dangerTicks * 50, nearTicks * 50, usedShots, usedArrows, touched.size(), backlineTicks * 50,
			feedback == null ? -1 : landed, feedback == null ? -1 : resisted, maxResist, interceptions, heals, recovered, rangedHits, switches);
		if (variant.equals("crewrescue"))
		{
			check(!wastedReserve, "controller burned healing reserve");
			check(heals > 0 && recovered > 200, "critical captain did not receive a heal");
		}
		if (Boolean.getBoolean("test.strict"))
		{
			check(feedback != null, "missing server feedback");
			check(killed == mobs.size() && died.isEmpty() && xp() > initial, "party failed to clear pull");
			check(maxResist <= 2, "too many resolved control failures against one target");
			if (bots.size() > 1) check(focusTicks > 0 && together >= focusTicks * .9, "focus below 90 percent");
			check(rangedHits > 0, "no direct ranged damage");
		}
		if (full())
		{
			check(usedShots > 0, "no shots fired");
			if (!arrows.isEmpty()) check(usedArrows > 0, "no arrows fired");
		}
		for (Monster mob : mobs) if (mob.isSpawned()) mob.deleteMe();
		for (AiBot b : bots)
		{
			b.getPlayer().abortAttack();
			b.getPlayer().abortCast();
			AiBotManager.getInstance().despawnBot(b.getName());
		}
	}

	private static void parallel() throws Exception
	{
		var group = List.of(new CombatArena(ROOMS[0], "full", 1), new CombatArena(ROOMS[1], "crew", 1),
			new CombatArena(ROOMS[2], "fullmagic", 1));
		for (CombatArena test : group) test.prepare();
		try (var pool = java.util.concurrent.Executors.newFixedThreadPool(group.size()))
		{
			List<Future<Void>> fights = new ArrayList<>();
			for (CombatArena test : group) fights.add(pool.submit(() -> { test.fight(); return null; }));
			for (var fight : fights) fight.get();
		}
		check(OBSERVED.isEmpty(), "unfinished simultaneous rooms");
		System.out.println("ARENA PARALLEL parties=3 actors=27 complete");
	}

	public static void main(String[] args)
	{
		try
		{
			if (!Files.isRegularFile(Path.of(".combat-arena"))) throw new IllegalStateException("Use arena.py");
			new GameServer();
			if (Boolean.getBoolean("test.jev"))
			{
				var log = Logger.getLogger(CombatArena.class.getPackageName() + ".AiBattleJev");
				log.setLevel(Level.FINE);
				log.addHandler(new Handler()
				{
					@Override public void publish(LogRecord event) { System.out.println("ARENA " + event.getMessage()); }
					@Override public void flush() {}
					@Override public void close() {}
				});
			}
			System.out.println("ARENA boot");
			observe();
			if (Boolean.getBoolean("test.parallel"))
			{
				parallel();
				System.out.println("ARENA done");
				Runtime.getRuntime().halt(0);
			}
			for (int r = 1; r <= (args.length > 2 ? Integer.parseInt(args[2]) : 1); r++)
			for (Room room : ROOMS)
			{
				if ((args.length != 0) && !args[0].equals("all") && !room.name.equalsIgnoreCase(args[0]) && !(args[0].equals("high") && room.level >= 52)) continue;
				CombatArena arena = new CombatArena(room, args.length > 1 ? args[1] : "full", r);
				arena.prepare();
				if (Boolean.getBoolean("test.contracts"))
				{
					Class.forName(CombatArena.class.getPackageName() + ".CombatChecks").getMethod("run", CombatArena.class).invoke(null, arena);
				}
				else arena.fight();
			}
			System.out.println("ARENA done");
			Runtime.getRuntime().halt(0);
		}
		catch (Throwable error)
		{
			error.printStackTrace();
			Runtime.getRuntime().halt(2);
		}
	}
}
