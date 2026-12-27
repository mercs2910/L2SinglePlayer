package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiSpoilerData.*;
import static org.l2jmobius.gameserver.aibots.CombinedChecks.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;

import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.mechanics.effects.AbstractEffect;
import org.l2jmobius.gameserver.mechanics.events.EventDispatcher;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.EffectScope;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.mechanics.stats.Formulas;
import org.l2jmobius.gameserver.mechanics.stats.Stat;

/** Only runs from arena.py --spoiler checks: skill trees, what each skill does, and what the companion does with them. */
public final class SpoilerChecks
{
	private static final int[] STEPS = { 40, 43, 46, 49, 52, 55, 58, 60, 62, 64, 66, 68, 70, 72, 74 };
	private static final int[] OURS = { COIN, LEAP, HIDE, COUP, LUCKY, POTENTIAL, CRUSHING };
	/** Hot Springs Atrox (76), Demon's Dagger, a mace, the leather and the plate of Doom. */
	private static final int MOB = 21321, KNIFE = 234, MACE = 175, LEATHER = 2392, PLATE = 2381, SPOIL = 254, SWEEPER = 42, DAGGERS = 209, MORTAL = 16,
		OLD_ARMOR = 227, ROGUE_ARMOR = 233;

	private static void trees()
	{
		Map<Integer, int[]> at = Map.of(COIN, new int[]{40, 60, 70, 75}, LEAP, new int[]{40}, HIDE, new int[]{40, 64, 73}, COUP, new int[]{62, 68, 74},
			LUCKY, new int[]{65, 70, 75}, POTENTIAL, new int[]{40, 60, 70}, CRUSHING, STEPS, TOSS, new int[0], SWIFT, new int[0]);
		at.forEach((id, levels) -> {
			// The smith learns the leap and the round strike as well.
			List<Integer> jobs = id == LEAP || id == CRUSHING ? List.of(55, 117, 57, 118) : List.of(55, 117);
			for (int job : jobs) tree(job, id, levels);
			for (PlayerClass job : PlayerClass.values())
				if (!jobs.contains(job.getId()))
					check(SkillTreeData.getInstance().getCompleteClassSkillTree(job).values().stream().noneMatch(s -> s.getSkillId() == id), job + " knows " + id);
		});
		// Before 40 he learns the dagger of a Rogue. Every dwarf starts with Mortal Blow, only the spoiler goes on.
		for (int id : new int[]{DAGGERS, MORTAL})
			check(!learned(7, id).isEmpty() && learned(54, id).equals(learned(7, id)), "Scavenger " + id + " " + learned(54, id) + ", Rogue " + learned(7, id));
		for (int job : new int[]{53, 56, 57, 118})
		{
			tree(job, MORTAL, 3, 5, 5, 10, 10, 10, 15, 15, 15);
			check(learned(job, DAGGERS).isEmpty(), job + " has no Dagger Mastery");
		}
		// The armour of a Rogue in place of the one of a Warrior, which the smith keeps.
		check(learned(54, ARMOR).equals(learned(7, ROGUE_ARMOR)) && learned(55, ARMOR).equals(learned(8, ROGUE_ARMOR)) && learned(117, ARMOR).size() == 47, "armour ranks");
		for (PlayerClass job : PlayerClass.values())
		{
			int id = job.getId();
			if (id == 54 || id == 55 || id == 117) check(learned(id, OLD_ARMOR).isEmpty(), id + " still learns the old armour");
			else check(learned(id, ARMOR).isEmpty(), id + " knows the armour of the spoiler");
		}
		check(learned(57, OLD_ARMOR).size() == 50, "the smith keeps his armour");
		System.out.println("SPOILER trees passed");
	}

	/** The levels of all ranks, the ones of a beginner count from 20. */
	private static List<Integer> learned(int job, int id)
	{
		return SkillTreeData.getInstance().getCompleteClassSkillTree(PlayerClass.getPlayerClass(job)).values().stream().filter(s -> s.getSkillId() == id)
			.map(s -> Math.max(20, s.getGetLevel())).sorted().toList();
	}

	/** The real way to a rank: a level, then the automatic learning. */
	private static void ranks(Player p)
	{
		Map<Integer, int[]> at = new HashMap<>();
		at.put(40, new int[]{1, 1, 1, 0, 0, 1, 1, 11, 3});
		at.put(60, new int[]{2, 1, 1, 0, 0, 2, 8, 31, 23});
		at.put(62, new int[]{2, 1, 1, 1, 0, 2, 9, 33, 25});
		at.put(64, new int[]{2, 1, 2, 1, 0, 2, 10, 35, 27});
		at.put(65, new int[]{2, 1, 2, 1, 1, 2, 10, 35, 27});
		at.put(68, new int[]{2, 1, 2, 2, 1, 2, 12, 39, 31});
		at.put(70, new int[]{3, 1, 2, 2, 2, 3, 13, 41, 33});
		at.put(73, new int[]{3, 1, 3, 2, 2, 3, 14, 43, 35});
		at.put(74, new int[]{3, 1, 3, 3, 2, 3, 15, 45, 37});
		at.put(75, new int[]{4, 1, 3, 3, 3, 3, 15, 45, 37});
		for (int level : new int[]{40, 60, 62, 64, 65, 68, 70, 73, 74, 75})
		{
			if (level > p.getLevel()) advance(p, level);
			for (int n = 0; n < 9; n++)
			{
				int id = n < OURS.length ? OURS[n] : n == 7 ? DAGGERS : 263;
				check(p.getSkillLevel(id) == at.get(level)[n], "level " + level + " skill " + id + " rank " + p.getSkillLevel(id));
			}
		}
		check(p.getSkillLevel(ARMOR) == 47 && p.getKnownSkill(OLD_ARMOR) == null, "only the new armour at 75");
		// A dwarf saved with the old one loses it at the next login.
		check(!SkillTreeData.getInstance().isSkillAllowed(p, skill(OLD_ARMOR, 50)) && SkillTreeData.getInstance().isSkillAllowed(p, skill(ARMOR, 47)), "the check of saved skills");
		CombatArena.gear(p, KNIFE);
		check(AiTactics.autoSkills(p).containsAll(List.of(LUCKY, 263)) && !AiTactics.autoSkills(p).contains(MORTAL), "Deadly Blow replaces Mortal Blow");
		System.out.println("SPOILER ranks at 40-75 passed");
	}

	static void await(BooleanSupplier done, String what) throws Exception
	{
		for (int i = 0; i < 200 && !done.getAsBoolean(); i++) Thread.sleep(25);
		check(done.getAsBoolean(), what);
	}

	static Monster mob(Player near, int id, int distance)
	{
		var mob = new Monster(NpcData.getInstance().getTemplate(id));
		mob.disableCoreAI(true);
		mob.spawnMe(near.getX() + distance, near.getY(), near.getZ());
		mob.setInvul(false);
		mob.setCurrentHp(mob.getMaxHp());
		return mob;
	}

	/** A real cast through the button of the player. */
	static void cast(Player p, Creature target, int id) throws Exception
	{
		Skill s = p.getKnownSkill(id);
		p.removeTimeStamp(s);
		p.enableSkill(s);
		p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
		await(() -> !p.isCastingNow() && !p.isAttackingNow() && !p.isTeleporting(), "free hands for " + s);
		p.setTarget(target);
		check(p.useMagic(s, false, true), "cast " + s);
		await(() -> !p.isCastingNow() && (id == SWEEPER || p.isSkillDisabled(s)), "finished " + s);
	}

	static double mean(int times, DoubleSupplier value)
	{
		double sum = 0;
		for (int i = 0; i < times; i++) sum += value.getAsDouble();
		return sum / times;
	}

	static void near(double actual, double expected, double error, String name)
	{
		check(Math.abs(actual / expected - 1) < error, name + " expected about " + expected + ", got " + actual);
	}

	static double slope(Creature p, Stat stat)
	{
		return p.calcStat(stat, 1100) - p.calcStat(stat, 1000);
	}

	private static void coin(List<Player> group) throws Exception
	{
		Player p = group.getFirst(), friend = group.get(1);
		Stat[] stats = { Stat.POWER_ATTACK, Stat.MAGIC_ATTACK, Stat.POWER_ATTACK_SPEED, Stat.MAGIC_ATTACK_SPEED, Stat.POWER_DEFENCE, Stat.MAGIC_DEFENCE };
		double[] plain = new double[stats.length];
		for (int i = 0; i < stats.length; i++) plain[i] = slope(friend, stats[i]);
		double resist = friend.calcStat(Stat.DEBUFF_VULN, 0), healed = friend.calcStat(Stat.HEAL_EFFECT, 100);
		for (int rank = 1; rank <= 4; rank++)
		{
			int small = 4 + rank, big = 8 + 2 * rank;
			skill(TOSS, rank).applyEffects(p, friend);
			for (int i = 0; i < 4; i++) close(slope(friend, stats[i]), plain[i] * (1 + (i == 1 ? big : small) / 100.), "heads " + stats[i]);
			close(friend.calcStat(Stat.HEAL_EFFECT, 100), healed, "heads leave healing alone");
			skill(TOSS, rank + 4).applyEffects(p, friend);
			check(friend.getEffectList().getBuffCount() == 1, "the coin is one slot");
			close(slope(friend, stats[0]), plain[0], "tails replace heads");
			close(slope(friend, stats[4]), plain[4] * (1 + small / 100.), "tails defence");
			close(slope(friend, stats[5]), plain[5] * (1 + (4 + 2 * rank) / 100.), "tails magic defence");
			close(friend.calcStat(Stat.DEBUFF_VULN, 0), resist - big, "tails resistance");
			close(friend.calcStat(Stat.HEAL_EFFECT, 100), healed + big, "tails healing");
			clear(friend);
		}
		Set<Integer> sides = new HashSet<>();
		for (int i = 0; i < 64; i++) sides.add(AiSpoiler.toss(skill(COIN, 3)).getLevel());
		check(sides.equals(Set.of(3, 7)), "both sides of the coin " + sides);
		cast(p, p, COIN);
		int side = friend.getEffectList().getBuffInfoByAbnormalType(AbnormalType.DWARF_ATTACK_BUFF).getSkill().getLevel();
		check(group.stream().allMatch(m -> m.getEffectList().getBuffInfoByAbnormalType(AbnormalType.DWARF_ATTACK_BUFF) != null
			&& m.getEffectList().getBuffInfoByAbnormalType(AbnormalType.DWARF_ATTACK_BUFF).getSkill().getLevel() == side && m.getEffectList().getBuffCount() == 1), "the same side for the party");
		check(p.getSkillRemainingReuseTime(p.getKnownSkill(COIN).getReuseHashCode()) > 295_000, "fixed five minutes");
		var party = p.getParty();
		friend.leaveParty();
		check(!friend.isAffectedBySkill(TOSS) && group.get(2).isAffectedBySkill(TOSS), "only the one who left loses it");
		p.leaveParty();
		check(group.stream().noneMatch(m -> m.isAffectedBySkill(TOSS)), "ends when the spoiler leaves");
		cast(p, p, COIN);
		check(p.isAffectedBySkill(TOSS) && !group.get(2).isAffectedBySkill(TOSS), "alone he tosses for himself");
		friend.joinParty(party);
		p.joinParty(party);
		for (Player m : group) clear(m);
		System.out.println("SPOILER coin passed");
	}

	private static void leap(Player p) throws Exception
	{
		Skill s = p.getKnownSkill(LEAP);
		Monster close = mob(p, MOB, 120), far = mob(p, MOB, 420);
		check(!s.checkCondition(p, close, false) && s.checkCondition(p, far, false), "200 is the shortest leap");
		double speed = far.getRunSpeed();
		cast(p, far, LEAP);
		check(p.calculateDistance2D(far) < 100, "landed " + p.calculateDistance2D(far) + " away");
		check(far.isAffectedBySkill(LEAP), "slowed");
		near(far.getRunSpeed(), speed / 2, .02, "half the speed");
		long reuse = p.getSkillRemainingReuseTime(s.getReuseHashCode());
		check(reuse > 3500 && reuse <= 5000, "five fixed seconds " + reuse);
		await(() -> !far.isAffectedBySkill(LEAP), "one second");
		close.deleteMe();
		far.deleteMe();
		System.out.println("SPOILER leap passed");
	}

	private static void hide(Player p) throws Exception
	{
		double speed = p.calcStat(Stat.MOVE_SPEED, 100) - p.calcStat(Stat.MOVE_SPEED, 0);
		for (int rank = 1; rank <= 3; rank++)
		{
			skill(HIDE, rank).applyEffects(p, p);
			close(p.calcStat(Stat.MOVE_SPEED, 100) - p.calcStat(Stat.MOVE_SPEED, 0), speed * (.6 + rank / 10.), "slower in Hide " + rank);
			clear(p);
		}
		Monster mob = mob(p, MOB, 60);
		mob.disableCoreAI(false);
		cast(p, p, HIDE);
		check(p.isAffectedBySkill(HIDE) && p.isSilentMovingAffected(), "hidden");
		p.getAI().setIntentionMoveTo(new org.l2jmobius.gameserver.entity.Location(p.getX() - 40, p.getY(), p.getZ()));
		Thread.sleep(3500);
		check(p.isAffectedBySkill(HIDE) && AiBot.victimOf(mob) != p, "walks past a monster unseen");
		p.setTarget(mob);
		p.doAttack(mob);
		check(!p.isAffectedBySkill(HIDE), "the attack ends Hide");
		p.abortAttack();
		AiSpoiler.ambush(p);
		Monster dummy = mob(p, MOB, 30);
		Skill blow = skill(263, 37), stab = skill(30, 37);
		int n = 3000;
		double hit = mean(n, () -> Formulas.calcPhysDam(p, dummy, null, (byte) 0, false, false));
		double fatal = mean(n, () -> Formulas.calcBlowDamage(p, dummy, blow, (byte) 0, false)), back = mean(n, () -> Formulas.calcBackstabDamage(p, dummy, stab, (byte) 0, false));
		for (int rank = 1; rank <= 3; rank++)
		{
			Skill s = skill(HIDE, rank);
			Runnable out = () -> {
				s.applyEffects(p, p);
				p.stopEffectsOnAction();
			};
			double more = 1.10 + rank * .05;
			near(mean(n, () -> { out.run(); return Formulas.calcPhysDam(p, dummy, null, (byte) 0, false, false); }), hit * more, .02, "first hit out of Hide");
			near(mean(n, () -> { out.run(); return Formulas.calcBlowDamage(p, dummy, blow, (byte) 0, false); }), fatal * more, .02, "first blow out of Hide");
			near(mean(n, () -> { out.run(); return Formulas.calcBackstabDamage(p, dummy, stab, (byte) 0, false); }), back * more, .02, "first Backstab out of Hide");
			out.run();
			AiSpoiler.ambush(p);
			close(AiSpoiler.ambush(p), 1, "only the first one");
		}
		mob.deleteMe();
		dummy.deleteMe();
		clear(p);
		System.out.println("SPOILER Hide passed");
	}

	private static void passives(Player p) throws Exception
	{
		Monster mob = mob(p, MOB, 40);
		record State(double critical, double rate, double speed) {}
		var with = new HashMap<String, State>();
		for (int weapon : new int[]{MACE, KNIFE})
			for (int armour : new int[]{PLATE, LEATHER})
			{
				CombatArena.gear(p, weapon, armour);
				var own = new State(slope(p, Stat.CRITICAL_DAMAGE), slope(p, Stat.CRITICAL_RATE), p.calcStat(Stat.MOVE_SPEED, 100));
				Skill coup = p.removeSkill(COUP), potential = p.removeSkill(POTENTIAL);
				var bare = new State(slope(p, Stat.CRITICAL_DAMAGE), slope(p, Stat.CRITICAL_RATE), p.calcStat(Stat.MOVE_SPEED, 100));
				p.addSkill(coup, false);
				p.addSkill(potential, false);
				boolean knife = weapon == KNIFE;
				close(own.critical, bare.critical * (knife ? 1.25 : 1), "critical damage " + weapon);
				close(own.rate, bare.rate * (knife && armour == LEATHER ? 1.25 : 1), "critical rate " + weapon + "/" + armour);
				close(own.speed, bare.speed + (knife ? 12 : 0), "speed " + weapon);
				with.put(weapon + "/" + armour, own);
			}
		Skill armor = p.getKnownSkill(ARMOR);
		for (int body : new int[]{PLATE, LEATHER})
		{
			CombatArena.gear(p, body);
			for (int rank = 1; rank <= 47; rank++)
			{
				p.addSkill(skill(ARMOR, rank), false);
				double defence = p.calcStat(Stat.POWER_DEFENCE, 1000), evasion = p.calcStat(Stat.EVASION_RATE, 100), critical = slope(p, Stat.DEFENCE_CRITICAL_RATE);
				p.removeSkill(ARMOR);
				close(slope(p, Stat.DEFENCE_CRITICAL_RATE), 100, "no other source of fewer criticals");
				p.addSkill(skill(ROGUE_ARMOR, rank), false);
				close(defence, p.calcStat(Stat.POWER_DEFENCE, 1000), "defence of a Rogue " + body + "/" + rank);
				close(evasion, p.calcStat(Stat.EVASION_RATE, 100), "evasion of a Rogue " + body + "/" + rank);
				p.removeSkill(ROGUE_ARMOR);
				close(critical, body == PLATE ? 100 : rank < 11 ? 85 : rank < 32 ? 75 : 65, "criticals received " + body + "/" + rank);
			}
			p.addSkill(armor, false);
		}
		for (int weapon : new int[]{MACE, KNIFE})
		{
			CombatArena.gear(p, weapon);
			int[] proc = new int[1];
			for (int i = 0; i < 4000; i++)
			{
				EventDispatcher.getInstance().notifyEvent(new OnCreatureDamageDealt(p, mob, 100, null, i % 2 == 0, false), p);
				if (p.isAffectedBySkill(SWIFT))
				{
					proc[0]++;
					clear(p);
				}
			}
			check(weapon == MACE ? proc[0] == 0 : proc[0] > 320 && proc[0] < 480, "10% of the hits with a dagger, " + weapon + ": " + proc[0] + " of 4000");
		}
		Skill blow = skill(263, 37);
		int time = Formulas.calcAtkSpd(p, blow, 10_000);
		for (int rank = 1; rank <= 3; rank++)
		{
			skill(SWIFT, rank).applyEffects(p, p);
			near(Formulas.calcAtkSpd(p, blow, 10_000), time * (100 - HASTE[rank - 1]) / 100., .001, "shorter casts");
			clear(p);
		}
		check(Formulas.calcAtkSpd(p, blow, 10_000) == time, "the old cast time");
		mob.deleteMe();
		System.out.println("SPOILER passives passed");
	}

	private static AbstractEffect lethal(Skill s)
	{
		return s.getEffects(EffectScope.GENERAL).stream().filter(e -> e.getClass().getSimpleName().equals("Lethal")).findFirst().orElseThrow();
	}

	private static int halves(Player p, Creature target, Skill s, int times)
	{
		int halves = 0;
		for (int i = 0; i < times; i++)
		{
			target.setCurrentHp(target.getMaxHp());
			lethal(s).onStart(p, target, s);
			if (target.getCurrentHp() < target.getMaxHp())
			{
				near(target.getCurrentHp(), target.getMaxHp() / 2., .01, "half of the HP");
				halves++;
			}
		}
		target.setCurrentHp(target.getMaxHp());
		return halves;
	}

	private static void lucky(Player p) throws Exception
	{
		CombatArena.gear(p, KNIFE, LEATHER);
		Skill s = p.getKnownSkill(LUCKY);
		Monster mob = mob(p, MOB, 35);
		int half = halves(p, mob, s, 6000);
		check(half > 220 && half < 400, "half HP " + half + " of 6000");
		var boss = new RaidBoss(NpcData.getInstance().getTemplate(25325)); // Flame of Splendor Barakiel, 70.
		boss.disableCoreAI(true);
		boss.spawnMe(p.getX() + 60, p.getY(), p.getZ());
		boss.setInvul(false);
		check(boss.isRaid() && halves(p, boss, s, 6000) == 0, "never half of a raid boss");
		boss.deleteMe();
		int spoiled = 0, landed = 0;
		double damage = 0;
		for (int i = 0; i < 400; i++)
		{
			mob.setSpoilerObjectId(0);
			mob.setCurrentHp(mob.getMaxHp());
			s.applyEffects(p, mob);
			double hurt = mob.getMaxHp() - mob.getCurrentHp();
			if (hurt > 0) { landed++; damage += hurt; }
			if (mob.isSpoiled()) spoiled++;
		}
		System.out.printf("SPOILER Lucky Blow from the front: landed %d%%, spoiled %d%%, mean damage %.0f, half HP %.1f%%%n", landed / 4, spoiled / 4, damage / landed, half / 60.);
		check(landed > 60 && spoiled > 240, "lands " + landed + " and spoils " + spoiled + " of 400");
		mob.setSpoilerObjectId(0);
		for (int i = 0; i < 12 && !mob.isSpoiled(); i++)
		{
			mob.setCurrentHp(mob.getMaxHp());
			cast(p, mob, LUCKY);
		}
		check(mob.getSpoilerObjectId() == p.getObjectId(), "a real Lucky Blow spoils");
		CombatArena.gear(p, MACE);
		check(!AiTactics.fitsWeapon(p, s), "needs a dagger");
		CombatArena.gear(p, KNIFE);
		int loot = 0;
		for (int body = 0; body < 12 && loot == 0; body++)
		{
			Monster prey = body == 0 ? mob : mob(p, MOB, 35);
			prey.setSpoilerObjectId(p.getObjectId());
			prey.doDie(p);
			if (!prey.isSweepActive()) { prey.deleteMe(); continue; }
			long before = p.getInventory().getItems().stream().mapToLong(i -> i.getCount()).sum();
			cast(p, prey, SWEEPER);
			await(() -> !prey.isSweepActive(), "swept");
			loot = (int) (p.getInventory().getItems().stream().mapToLong(i -> i.getCount()).sum() - before);
			prey.deleteMe();
		}
		check(loot > 0, "Sweeper takes the loot");
		mob.deleteMe();
		System.out.println("SPOILER Lucky Blow passed, swept " + loot);
	}

	static AiBattle battle(List<Player> group, List<Monster> mobs, Monster focus)
	{
		AiBattle battle = new AiBattle();
		battle.view = new AiBattle.View(group, mobs, focus, false, false, false, 100, Map.of(), AiBattleRules.Tactic.FOCUS, System.currentTimeMillis());
		return battle;
	}

	private static int choice(AiBattle battle, Player p)
	{
		Skill s = AiSpoiler.choose(battle, p, System.currentTimeMillis());
		return s == null ? 0 : s.getId();
	}

	private static void ready(Player p)
	{
		for (int id : OURS)
		{
			Skill s = p.getKnownSkill(id);
			p.removeTimeStamp(s);
			p.enableSkill(s);
		}
		clear(p);
		p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
	}

	private static void crushing(Player p, List<Player> group) throws Exception
	{
		await(() -> !AiBotManager.getInstance().getBot(p.getName()).getHunt().sweeping(), "the bodies of the last check are forgotten");
		// The leap has taken him to the monsters of the place.
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 900)) m.deleteMe();
		CombatArena.gear(p, MACE);
		Skill s = p.getKnownSkill(CRUSHING);
		List<Monster> mobs = new ArrayList<>();
		for (int i = 0; i < 22; i++)
		{
			Monster mob = mob(p, MOB, 25 + (i % 5) * 12);
			mob.setXYZ(mob.getX(), p.getY() + (i / 5) * 12, p.getZ());
			mobs.add(mob);
		}
		int min = 100, max = 0;
		for (int i = 0; i < 256; i++)
		{
			int size = s.getTargetList(p).size();
			min = Math.min(min, size);
			max = Math.max(max, size);
		}
		check(min == 6 && max == 18, "strikes " + min + ".." + max);
		ready(p);
		skill(TOSS, 5).applyEffects(p, p);
		Monster focus = mobs.getFirst();
		check(choice(battle(group, mobs.subList(0, 20), focus), p) == 0, "monsters that do not fight yet veto it");
		check(choice(battle(group, mobs, focus), p) == CRUSHING, "among monsters that fight");
		Skill sleep = skill(1069, 1);
		var held = new BuffInfo(group.getLast(), mobs.getLast(), sleep);
		sleep.applyEffectScope(EffectScope.GENERAL, held, false, true);
		mobs.getLast().getEffectList().add(held);
		check(mobs.getLast().isSleeping() && choice(battle(group, mobs, focus), p) == 0, "nobody is woken");
		clear(mobs.getLast());
		CombatArena.gear(p, KNIFE);
		check(choice(battle(group, mobs, focus), p) == 0, "not with a dagger");
		for (Monster mob : mobs) mob.deleteMe();
		System.out.println("SPOILER Crushing Strike passed, " + min + ".." + max + " targets");
	}

	private static void decisions(Player p, List<Player> group)
	{
		CombatArena.gear(p, KNIFE);
		ready(p);
		Player tank = group.getLast();
		Skill plain = p.getKnownSkill(SPOIL), lucky = p.getKnownSkill(LUCKY);
		check(AiSpoiler.spoil(p, plain) == lucky, "spoils with the blow");
		p.setCurrentMp(lucky.getMpConsume() + 1);
		check(AiSpoiler.spoil(p, plain) == plain, "mana for both");
		p.setCurrentMp(p.getMaxMp());
		p.disableSkill(lucky, 5000);
		check(AiSpoiler.spoil(p, plain) == plain, "plain Spoil meanwhile");
		ready(p);
		CombatArena.gear(p, MACE);
		check(AiSpoiler.spoil(p, plain) == plain && AiTactics.autoSkills(p).stream().noneMatch(id -> id == LUCKY || id == 263), "blunt play as before");
		CombatArena.gear(p, KNIFE);
		check(AiTactics.autoSkills(p).containsAll(List.of(LUCKY, 263)), "both blows in the rotation " + AiTactics.autoSkills(p));
		check(AiSpoiler.shares(p, tank) && !AiSpoiler.shares(tank, p), "only the spoiler touches a monster of the party");

		Monster focus = mob(p, MOB, 60);
		var one = List.of(focus);
		check(choice(battle(group, one, focus), p) == COIN, "the coin comes first");
		skill(TOSS, 5).applyEffects(p, p);
		check(choice(battle(group, one, focus), p) == 0, "not while it lasts");
		clear(p);
		p.setCurrentMp(AiSpoiler.reserve(p) + p.getKnownSkill(COIN).getMpConsume() - 1);
		check(choice(battle(group, one, focus), p) == 0, "mana of three monsters is kept");
		focus.deleteMe();

		// Back towards the place the leap started from: in sight for sure.
		Monster far = mob(p, MOB, -420);
		far.setTarget(tank);
		far.addDamageHate(tank, 0, 100);
		far.getAI().setIntentionAttack(tank);
		far.stopMove(null);
		one = List.of(far);
		ready(p);
		skill(TOSS, 5).applyEffects(p, p);
		check(AiBot.victimOf(far) == tank && choice(battle(group, one, far), p) == HIDE, "hides before the leap at a fresh one");
		skill(HIDE, 3).applyEffects(p, p);
		check(choice(battle(group, one, far), p) == LEAP, "leaps out of Hide");
		p.stopSkillEffects(SkillFinishType.REMOVED, HIDE);
		far.setCurrentHp(far.getMaxHp() * .5);
		check(choice(battle(group, one, far), p) == LEAP, "no Hide for a wounded one");
		p.setCurrentHp(p.getMaxHp() * .5);
		check(choice(battle(group, one, far), p) != LEAP, "a wounded spoiler stays");
		p.setCurrentHp(p.getMaxHp());
		Monster stranger = mob(p, MOB, -520);
		check(choice(battle(group, one, far), p) == 0, "never into an unpulled pack");
		var two = List.of(far, stranger);
		check(choice(battle(group, two, far), p) == LEAP, "to a fight");
		Skill sleep = skill(1069, 1);
		var held = new BuffInfo(tank, stranger, sleep);
		sleep.applyEffectScope(EffectScope.GENERAL, held, false, true);
		stranger.getEffectList().add(held);
		check(stranger.isSleeping() && choice(battle(group, two, far), p) == 0, "never among sleepers");
		far.deleteMe();
		stranger.deleteMe();
		clear(p);
		System.out.println("SPOILER decisions passed");
	}

	private static void weapons()
	{
		var hunter = AiBrain.profile(List.of(55, 54, 53));
		var smith = AiBrain.profile(List.of(57, 56, 53));
		// Of each grade: a listed blunt weapon of the table and a dagger. C, B.
		for (int[] pair : new int[][]{{2503, 228}, {175, 234}})
		{
			var mace = AiData.getGear(pair[0]);
			var knife = AiData.getGear(pair[1]);
			check(mace.grade() == knife.grade() && AiBrain.score(knife, hunter, 61) > AiBrain.score(mace, hunter, 61), "a dagger of the grade " + pair[1]);
			check(AiBrain.score(knife, smith, 61) < AiBrain.score(mace, smith, 61), "the smith keeps his hammer");
		}
		check(AiBrain.score(AiData.getGear(175), hunter, 61) > AiBrain.score(AiData.getGear(228), hunter, 61), "a higher grade wins");
		// His class table, before and after 40: light armour and daggers only.
		for (int grade = 0; grade <= 5; grade++)
		{
			var plan = AiOutfit.gradePlan(55, grade, grade <= 1);
			check(grade == 0 || plan.armor().stream().allMatch(v -> v.type().equals("LIGHT")), "light armour of the grade " + grade);
			for (var weapon : plan.weapons())
				for (int id : weapon.ids()) check(AiData.getGear(id).kind().equals("DAGGER"), "a dagger of the table " + id);
		}
		System.out.println("SPOILER choice of the weapon and the armour passed");
	}

	/** Before the first profession: a cheap dagger and its blow. */
	private static void beginner(Player p)
	{
		check(p.getSkillLevel(MORTAL) == 9, "Mortal Blow at 15 " + p.getSkillLevel(MORTAL));
		CombatArena.gear(p, 216);
		check(AiTactics.autoSkills(p).contains(MORTAL), "a beginner strikes with his dagger");
		System.out.println("SPOILER beginner passed");
	}

	/** Before the second profession: a dagger of the grade D, its blow and the spoil of the party's target. */
	private static void scavenger(Player p)
	{
		check(AiSpoiler.is(p) && AiSpoiler.reserve(p) > 0, "a Scavenger is a spoiler");
		check(p.getSkillLevel(DAGGERS) == 2 && p.getSkillLevel(MORTAL) == 15 && p.getSkillLevel(ARMOR) == 4 && p.getKnownSkill(OLD_ARMOR) == null, "ranks at 24");
		CombatArena.gear(p, 159);
		check(!AiTactics.autoSkills(p).contains(MORTAL), "no Mortal Blow with a mace");
		CombatArena.gear(p, 225);
		check(AiTactics.autoSkills(p).contains(MORTAL), "Mortal Blow with a dagger");
		System.out.println("SPOILER Scavenger passed");
	}

	public static void main(String[] args)
	{
		try
		{
			if (!Files.isRegularFile(Path.of(".combat-arena"))) throw new IllegalStateException("Use arena.py --spoiler checks");
			new GameServer();
			trees();
			weapons();
			beginner(party(15, 4, 53).getFirst());
			scavenger(party(24, 3, 54).getFirst());
			ranks(party(40, 1, 55).getFirst());
			var group = party(78, 2, 117, 9, 17, 5);
			Player p = group.getFirst();
			for (int id : OURS) check(p.getSkillLevel(id) == SkillData.getInstance().getMaxLevel(id), "Fortune Seeker knows all of " + id);
			coin(group);
			leap(p);
			hide(p);
			passives(p);
			lucky(p);
			crushing(p, group);
			decisions(p, group);
			System.out.println("SPOILER CHECKS PASSED");
			Runtime.getRuntime().halt(0);
		}
		catch (Throwable error)
		{
			error.printStackTrace();
			Runtime.getRuntime().halt(2);
		}
	}
}
