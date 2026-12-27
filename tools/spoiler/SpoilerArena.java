package org.l2jmobius.gameserver.aibots;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.DoubleAdder;
import java.util.function.Consumer;

import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.spawns.Spawn;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureSkillUse;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;

/**
 * Only runs from arena.py --spoiler fight. A party of nine with a spoiler holding a dagger clears several pulls in a row (even rounds with a mace): his damage, spoiled and
 * swept monsters, mana and deaths. Uses nothing the installed server lacks, so the same class measures the state before the change.
 */
public final class SpoilerArena
{
	private static final int WAVES = 3;
	private static final int[] VARKA = { 21353, 21354, 21350, 21351, 21353 };

	private static Void run(CombatArena arena) throws Exception
	{
		Player spoiler = arena.bots.get(2).getPlayer();
		var party = new DoubleAdder();
		var own = new DoubleAdder();
		Map<Integer, Integer> casts = new ConcurrentHashMap<>(), dealtBy = new ConcurrentHashMap<>();
		for (AiBot bot : arena.bots)
		{
			Player p = bot.getPlayer();
			Consumer<OnCreatureDamageDealt> dealt = e -> {
				if (!(e.getTarget() instanceof Monster)) return;
				party.add(e.getDamage());
				if (p != spoiler) return;
				own.add(e.getDamage());
				dealtBy.merge(e.getSkill() == null ? 0 : e.getSkill().getId(), (int)e.getDamage(), Integer::sum);
			};
			p.addListener(new ConsumerEventListener(p, EventType.ON_CREATURE_DAMAGE_DEALT, dealt, arena));
		}
		Consumer<OnCreatureSkillUse> used = e -> casts.merge(e.getSkill().getId(), 1, Integer::sum);
		spoiler.addListener(new ConsumerEventListener(spoiler, EventType.ON_CREATURE_SKILL_USE, used, arena));
		Set<Integer> spoiled = new HashSet<>(), ready = new HashSet<>(), swept = new HashSet<>(), dead = new HashSet<>();
		double mana = 0, low = 100;
		int killed = 0;
		long fighting = 0;
		arena.start = System.currentTimeMillis();
		arena.sample();
		arena.captain();
		for (int wave = 0; wave < WAVES; wave++)
		{
			if (wave > 0) spawn(arena);
			long begin = System.currentTimeMillis(), done = 0, tick = 0;
			for (Monster m : arena.mobs)
			{
				Player victim = arena.bots.getFirst().getPlayer();
				m.addDamageHate(victim, 0, 100);
				m.setRunning();
				m.getAI().setIntentionAttack(victim);
			}
			// The bodies stay for a few seconds after the last kill, time for the last sweep.
			while (System.currentTimeMillis() - begin < 90_000 && (done == 0 || System.currentTimeMillis() - done < 5000))
			{
				long now = System.currentTimeMillis();
				if (now >= tick)
				{
					for (AiBot bot : arena.bots.subList(1, arena.bots.size())) bot.getGoals().modeTick();
					tick = now + 1000;
				}
				arena.sample();
				double mp = spoiler.getCurrentMpPercent();
				low = Math.min(low, mp);
				for (Monster m : arena.mobs)
				{
					if (m.isSpoiled() && m.getSpoilerObjectId() == spoiler.getObjectId()) spoiled.add(m.getObjectId());
					if (m.isSweepActive()) ready.add(m.getObjectId());
					else if (ready.contains(m.getObjectId())) swept.add(m.getObjectId());
				}
				for (AiBot bot : arena.bots) if (bot.getPlayer().isDead()) dead.add(bot.getPlayer().getPlayerClass().getId());
				if (done == 0 && arena.mobs.stream().allMatch(Monster::isAlikeDead)) done = now;
				Thread.sleep(50);
			}
			fighting += (done == 0 ? System.currentTimeMillis() : done) - begin;
			killed += arena.mobs.stream().filter(Monster::isAlikeDead).count();
			mana += spoiler.getCurrentMpPercent();
			for (Monster m : arena.mobs) if (m.isSpawned()) m.deleteMe();
		}
		arena.release();
		System.out.printf(Locale.ROOT, "SPOILER RESULT level=%d round=%d weapon=%d waves=%d killed=%d seconds=%.1f damage=%.0f dps=%.0f share=%.1f%% spoiled=%d withLoot=%d swept=%d mpAfterWaves=%.0f%% mpLowest=%.0f%% deaths=%s casts=%s damageBy=%s%n",
			arena.room.level(), arena.round, spoiler.getActiveWeaponItem().getId(), WAVES, killed, fighting / 1000., own.sum(), own.sum() * 1000 / fighting,
			100 * own.sum() / Math.max(1, party.sum()), spoiled.size(), ready.size(), swept.size(), mana / WAVES, low, dead, new TreeMap<>(casts), new TreeMap<>(dealtBy));
		CombatArena.check(killed == WAVES * arena.mobs.size() && dead.isEmpty(), "the party must clear every pull without deaths, dead " + dead);
		// The state before the change is measured without --strict: there the spoiler of a party swept nothing.
		CombatArena.check(!Boolean.getBoolean("test.strict") || swept.size() >= ready.size() * .8 && spoiled.size() >= killed / 5, "swept " + swept.size() + " of " + ready.size() + ", spoiled " + spoiled.size() + " of " + killed);
		for (AiBot bot : arena.bots)
		{
			bot.setHunting(false);
			bot.getPlayer().abortAttack();
			bot.getPlayer().abortCast();
			AiBotManager.getInstance().despawnBot(bot.getName());
		}
		return null;
	}

	private static void spawn(CombatArena arena) throws Exception
	{
		arena.mobs.clear();
		for (int n = 0; n < arena.room.enemies().length; n++)
		{
			Spawn spawn = new Spawn(arena.room.enemies()[n]);
			var pos = arena.mobSpot(n);
			spawn.setXYZ(pos.getX(), pos.getY(), pos.getZ());
			spawn.setAmount(1);
			spawn.setRandomWalking(false);
			spawn.init();
			spawn.stopRespawn();
			arena.mobs.add((Monster)spawn.getLastSpawn());
		}
	}

	public static void main(String[] args)
	{
		try
		{
			if (!Files.isRegularFile(Path.of(".combat-arena"))) throw new IllegalStateException("Use arena.py");
			new GameServer();
			CombatArena.observe();
			var at = CombatArena.ROOMS[1];
			for (int round = 1; round <= Integer.parseInt(args[2]); round++)
			{
				// Both parties fight at the same time, each in its own place.
				var group = List.of(new CombatArena(CombatArena.ROOMS[2], "crewspoil", round),
					new CombatArena(new CombatArena.Room("Varka", at.x(), at.y(), at.z(), 78, VARKA), "crewspoilb", round));
				for (CombatArena arena : group) arena.prepare();
				// Every other round with a mace of the same grade: the blunt play must not suffer.
				for (CombatArena arena : group)
				{
					Player p = arena.bots.get(2).getPlayer();
					if (round % 2 > 0) continue;
					// He would take the dagger back into his hands.
					p.getInventory().destroyItem(ItemProcessType.DESTROY, p.getActiveWeaponInstance(), p, null);
					CombatArena.gear(p, arena.room.level() == 61 ? 2503 : 175);
				}
				try (var pool = Executors.newFixedThreadPool(2))
				{
					List<Future<Void>> fights = new ArrayList<>();
					for (CombatArena arena : group) fights.add(pool.submit(() -> run(arena)));
					for (var fight : fights) fight.get();
				}
			}
			System.out.println("SPOILER FIGHT PASSED");
			Runtime.getRuntime().halt(0);
		}
		catch (Throwable error)
		{
			error.printStackTrace();
			Runtime.getRuntime().halt(2);
		}
	}
}
