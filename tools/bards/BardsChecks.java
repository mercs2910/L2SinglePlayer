package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiBardsData.*;
import static org.l2jmobius.gameserver.aibots.CombinedChecks.*;
import static org.l2jmobius.gameserver.aibots.SpoilerChecks.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.mechanics.events.EventDispatcher;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureSkillUse;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.mechanics.stats.Formulas;
import org.l2jmobius.gameserver.mechanics.stats.Stat;

/** Run only through arena.py --family bards, with the disposable database and an independent game directory. */
public final class BardsChecks
{
	private static final int MOB = 21321, DUALS = 6580, MACE = 175, BOW = 284, FISTS = 262, LEATHER = 2392, PLATE = 2381, BURN = 1160, POISONED = 129;
	private static final int[] STEPS = {40, 43, 46, 49, 52, 55, 58, 60, 62, 64, 66, 68, 70, 72, 74}, WIDE = {55, 58, 60, 62, 64, 66, 68, 70, 72, 74}, AREA = {55, 60, 64, 68, 72};
	private static final AiBards BARDS = new AiBards();

	private static void trees()
	{
		for (int job : new int[]{21, 100, 34, 107})
		{
			boolean singer = job == 21 || job == 100, last = job >= 100;
			int[] deadly = java.util.Arrays.copyOf(STEPS, last ? 16 : 15);
			if (last) deadly[15] = 76;
			tree(job, DEADLY, deadly);
			tree(job, LIGHT, STEPS);
			tree(job, ASSAULT, 40);
			tree(job, QUIET, 40);
			tree(job, COUNTER, 40, 50, 60, 70);
			tree(job, CASTING, 40, 48, 55, 61, 66, 70);
			tree(job, INNER, last ? new int[]{64, 72, 78} : new int[]{64, 72});
			int[] none = {}, own = {40, 48, 56, 64, 72}, mass = {60, 68, 75}, late = {72};
			tree(job, PURIFY, singer ? mass : none);
			tree(job, BERSERK, singer ? none : mass);
			tree(job, WHISPER, singer ? own : none);
			tree(job, MOTION, singer ? none : own);
			tree(job, SILENCE, singer ? late : none);
			tree(job, MEDUSA, singer ? none : late);
			tree(job, SWORD, singer ? AREA : none);
			tree(job, POISON, singer ? none : AREA);
			tree(job, PSYCHO, singer ? WIDE : none);
			tree(job, DEMONIC, singer ? none : WIDE);
			tree(job, RUSH);
			tree(job, STONED);
			for (int id = CALM; id <= CALM_LAST; id++) tree(job, id);
			var known = SkillTreeData.getInstance().getCompleteClassSkillTree(PlayerClass.getPlayerClass(job)).values();
			for (int id : new int[]{28, 402, 11031, 11044}) check(known.stream().anyMatch(s -> s.getSkillId() == id), job + " lost " + id);
		}
		for (PlayerClass job : PlayerClass.values())
			if (job.getId() != 21 && job.getId() != 100 && job.getId() != 34 && job.getId() != 107)
				check(SkillTreeData.getInstance().getCompleteClassSkillTree(job).values().stream().noneMatch(s -> s.getSkillId() >= DEADLY && s.getSkillId() <= CALM_LAST
					|| s.getSkillId() == SWORD || s.getSkillId() == MEDUSA), job + " knows the bards");
		for (int n = 101; n <= 130; n++) check(SkillData.getInstance().getSkill(POISON, n).getActivateRate() >= 45, "route of chance " + n);
		for (int n = 141; n <= 170; n++) check(SkillData.getInstance().getSkill(POISON, n).getMpConsume() == 60 - (n - 141) && SkillData.getInstance().getSkill(POISON, n).getAbnormalTime() == 20, "route of cost " + n);
		System.out.println("BARDS trees passed");
	}

	private static int saved(Player p, int id) throws Exception
	{
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM character_skills WHERE charId=? AND skill_id=?"))
		{
			ps.setInt(1, p.getObjectId());
			ps.setInt(2, id);
			try (var rows = ps.executeQuery())
			{
				rows.next();
				return rows.getInt(1);
			}
		}
	}

	private static void ranks(Player p, boolean singer) throws Exception
	{
		check(p.getSkillLevel(POWER_STRIKE) > 0 && p.getKnownSkill(DEADLY) == null, "Power Strike before 40");
		for (int level : new int[]{40, 43, 50, 55, 60, 64, 72, 75})
		{
			advance(p, level);
			for (var row : List.of(new int[][]{{DEADLY}, STEPS}, new int[][]{{LIGHT}, STEPS}, new int[][]{{COUNTER}, {40, 50, 60, 70}}, new int[][]{{CASTING}, {40, 48, 55, 61, 66, 70}},
				new int[][]{{INNER}, {64, 72}}, new int[][]{{singer ? PURIFY : BERSERK}, {60, 68, 75}}, new int[][]{{singer ? WHISPER : MOTION}, {40, 48, 56, 64, 72}},
				new int[][]{{singer ? SILENCE : MEDUSA}, {72}}, new int[][]{{singer ? SWORD : POISON}, AREA}, new int[][]{{singer ? PSYCHO : DEMONIC}, WIDE}))
			{
				int known = 0;
				for (int at : row[1]) if (at <= level) known++;
				check(p.getSkillLevel(row[0][0]) == known, "level " + level + " skill " + row[0][0] + " rank " + p.getSkillLevel(row[0][0]) + " not " + known);
			}
			check(p.getKnownSkill(POWER_STRIKE) == null && saved(p, POWER_STRIKE) == 0, "Power Strike is gone at " + level);
		}
		check(p.addSkill(skill(POWER_STRIKE, 1), true) == null && p.getKnownSkill(POWER_STRIKE) == null, "and is not learned again");
		check(SkillTreeData.getInstance().getAvailableSkills(p, p.getPlayerClass(), false, true).stream().noneMatch(s -> s.getSkillId() == POWER_STRIKE), "nor offered");
		check(p.getSkillLevel(ASSAULT) == 1 && p.getSkillLevel(QUIET) == 1, "Assault and Enjoy the Silence");
		System.out.println("BARDS ranks of " + p.getPlayerClass() + " passed");
	}

	private static double[] stats(Creature p, Stat... stats)
	{
		double[] values = new double[stats.length];
		for (int i = 0; i < stats.length; i++) values[i] = slope(p, stats[i]);
		return values;
	}

	/** The attack of a weapon replaces the base value, so a percentage shows only on empty hands. */
	private static void disarm(Player p)
	{
		p.getInventory().unEquipItemInSlot(Inventory.PAPERDOLL_RHAND);
		clear(p);
	}

	private static void compare(Creature p, double[] before, String what, Object... pairs)
	{
		for (int i = 0; i < before.length; i++) close(slope(p, (Stat) pairs[2 * i]) / before[i], 1 + ((Number) pairs[2 * i + 1]).doubleValue() / 100, what + " " + pairs[2 * i]);
	}

	private static void passives(Player p) throws Exception
	{
		clear(p);
		int[] fast = {10, 11, 12, 13, 14, 15}, reuse = {10, 12, 14, 16, 18, 20};
		p.removeSkill(CASTING);
		double[] bare = stats(p, Stat.MAGIC_ATTACK_SPEED, Stat.MAGIC_REUSE_RATE);
		for (int n = 0; n < 6; n++)
		{
			p.addSkill(skill(CASTING, n + 1), false);
			compare(p, bare, "Expert Casting", Stat.MAGIC_ATTACK_SPEED, fast[n], Stat.MAGIC_REUSE_RATE, -reuse[n]);
		}
		p.removeSkill(INNER);
		bare = stats(p, Stat.DANCE_MP_CONSUME_RATE);
		for (int n = 1; n <= 3; n++)
		{
			p.addSkill(skill(INNER, n), false);
			compare(p, bare, "Inner Rhythm", Stat.DANCE_MP_CONSUME_RATE, -5 * n);
		}
		double[] defence = {24, 27.9, 32.1, 36.5, 41.2, 46.1, 51.3, 54.8, 58.4, 62.1, 65.8, 69.7, 73.5, 77.4, 81.3};
		for (int body : new int[]{LEATHER, PLATE})
		{
			CombatArena.gear(p, body);
			for (int n = 1; n <= 15; n++)
			{
				p.removeSkill(LIGHT);
				double evasion = p.calcStat(Stat.EVASION_RATE, 100), dodge = p.calcStat(Stat.P_SKILL_EVASION, 0), armour = p.calcStat(Stat.POWER_DEFENCE, 1000);
				p.addSkill(skill(LIGHT, n), false);
				boolean light = body == LEATHER;
				close(p.calcStat(Stat.EVASION_RATE, 100) - evasion, light ? 6 + (n - 1) / 5 : 0, "evasion " + body);
				close(p.calcStat(Stat.P_SKILL_EVASION, 0) - dodge, light ? 1 : 0, "dodges skills " + body);
				double more = p.calcStat(Stat.POWER_DEFENCE, 1000) - armour;
				check(light ? more >= defence[n - 1] - .001 : Math.abs(more) < .001, "defence " + body + " " + more);
			}
		}
		System.out.println("BARDS passives of " + p.getPlayerClass() + " passed");
	}

	private static void own(Player singer, Player dancer) throws Exception
	{
		int[] atk = {2, 4, 6, 8, 10}, hot = {2, 3, 4, 5, 7}, def = {3, 7, 11, 15, 20}, mag = {2, 5, 8, 11, 15};
		disarm(singer);
		disarm(dancer);
		double[] s = stats(singer, Stat.POWER_ATTACK, Stat.CRITICAL_DAMAGE, Stat.POWER_ATTACK_SPEED), d = stats(dancer, Stat.POWER_DEFENCE, Stat.MAGIC_DEFENCE);
		double evasion = dancer.calcStat(Stat.EVASION_RATE, 100), vuln = dancer.calcStat(Stat.DEBUFF_VULN, 1);
		for (int n = 0; n < 5; n++)
		{
			skill(WHISPER, n + 1).applyEffects(singer, singer);
			compare(singer, s, "Battle Whisper", Stat.POWER_ATTACK, atk[n], Stat.CRITICAL_DAMAGE, hot[n], Stat.POWER_ATTACK_SPEED, hot[n]);
			skill(MOTION, n + 1).applyEffects(dancer, dancer);
			compare(dancer, d, "Defense Motion", Stat.POWER_DEFENCE, def[n], Stat.MAGIC_DEFENCE, mag[n]);
			close(dancer.calcStat(Stat.EVASION_RATE, 100) - evasion, n + 1, "Defense Motion evasion");
			close(dancer.calcStat(Stat.DEBUFF_VULN, 1) - vuln, -2 * (n + 1), "Defense Motion resistance");
		}
		clear(singer);
		clear(dancer);
		cast(singer, singer, WHISPER);
		cast(dancer, dancer, MOTION);
		check(singer.getEffectList().getBuffInfoBySkillId(WHISPER).getTime() > 1190 && dancer.getEffectList().getBuffInfoBySkillId(MOTION).getTime() > 1190, "20 minutes");
		check(AiReflex.lastingSelfBuff(skill(WHISPER, 5)) && AiReflex.lastingSelfBuff(skill(MOTION, 5)) && !AiReflex.lastingSelfBuff(skill(QUIET, 1)), "a bot keeps its own buff on");
		for (int id : new int[]{WHISPER, MOTION}) check(skill(id, 1).getReuseDelay() == 120_000, "reuse of " + id);
		// Enjoy the Silence.
		for (int id = 11031; id <= 11044; id++) skill(id, 1).applyEffects(singer, singer);
		check(singer.getEffectList().getDanceCount() > 9, "plays " + singer.getEffectList().getDanceCount());
		cast(singer, singer, QUIET);
		check(singer.getEffectList().getDanceCount() == 0 && singer.isAffectedBySkill(WHISPER), "silence, and nothing else is gone");
		System.out.println("BARDS own buffs passed");
	}

	private static void mass(Player singer, Player dancer, List<Player> group) throws Exception
	{
		Player friend = group.get(3);
		double[] bare = null;
		for (Player m : group) clear(m);
		disarm(friend);
		bare = stats(friend, Stat.POWER_ATTACK, Stat.MAGIC_ATTACK, Stat.POWER_ATTACK_SPEED, Stat.MAGIC_ATTACK_SPEED, Stat.POWER_DEFENCE, Stat.MAGIC_DEFENCE);
		double run = friend.calcStat(Stat.MOVE_SPEED, 100), evasion = friend.calcStat(Stat.EVASION_RATE, 100), vuln = friend.calcStat(Stat.DEBUFF_VULN, 1), heal = slope(friend, Stat.HEAL_EFFECT);
		for (int n = 1; n <= 3; n++)
		{
			AiBards.LAST.get(BERSERK).clear();
			skill(BERSERK, n).applyEffects(dancer, friend);
			compare(friend, bare, "Dance of Berserker", Stat.POWER_ATTACK, 6 + 2 * n, Stat.MAGIC_ATTACK, 12 + 4 * n, Stat.POWER_ATTACK_SPEED, 8, Stat.MAGIC_ATTACK_SPEED, 8, Stat.POWER_DEFENCE, -5, Stat.MAGIC_DEFENCE, -10);
			close(friend.calcStat(Stat.EVASION_RATE, 100) - evasion, -4, "evasion");
			check(friend.calcStat(Stat.MOVE_SPEED, 100) - run >= 7.9, "speed");
			check(friend.getEffectList().getBuffInfoBySkillId(BERSERK).getAbnormalTime() == 15 * (n + 1), "lasts");
			check(friend.getEffectList().getBuffCount() == 0, "takes no place among the buffs");
			clear(friend);
		}
		skill(BERSERK, 3).applyEffects(dancer, friend);
		check(!friend.isAffectedBySkill(BERSERK), "not twice in two minutes");
		AiBards.LAST.get(BERSERK).computeIfPresent(friend.getObjectId(), (who, at) -> at - 120_001);
		cast(dancer, dancer, BERSERK);
		check(group.stream().allMatch(m -> m.isAffectedBySkill(BERSERK)), "the whole party");
		check(dancer.getStat().getMpConsume(skill(BERSERK, 3)) == 60, "costs 60");
		// Song of Purification: each debuff goes with 80%, up to one, two or three of them.
		int[] debuffs = {POISONED, 102, 115, 122, 1263};
		for (int n = 1; n <= 3; n++)
		{
			int gone = 0, times = 300;
			double hope = 0;
			for (int i = 0; i < times; i++)
			{
				clear(friend);
				AiBards.LAST.get(PURIFY).clear();
				int had = 0;
				for (int id : debuffs)
					for (int k = 0; k < 400 && !friend.isAffectedBySkill(id); k++) skill(id, 1).applyEffects(singer, friend);
				had = friend.getEffectList().getDebuffs().size();
				check(had >= 3, "debuffs " + had);
				// Each of them goes with 80% until n are gone.
				double none = Math.pow(.2, had), one = had * .8 * Math.pow(.2, had - 1), two = had * (had - 1) / 2. * .64 * Math.pow(.2, had - 2);
				hope += n == 1 ? 1 - none : n == 2 ? 2 - 2 * none - one : 3 - 3 * none - 2 * one - two;
				skill(PURIFY, n).applyEffects(singer, friend);
				int now = had - friend.getEffectList().getDebuffs().size();
				check(now >= 0 && now <= n, "removed " + now + " of at most " + n);
				gone += now;
			}
			System.out.printf("BARDS Song of Purification %d removes %.3f, expected %.3f%n", n, gone / (double) times, hope / times);
			near(gone, hope, .05, "80% for each debuff");
		}
		clear(friend);
		AiBards.LAST.get(PURIFY).clear();
		skill(PURIFY, 3).applyEffects(singer, friend);
		close(friend.calcStat(Stat.DEBUFF_VULN, 1) - vuln, -20, "resistance");
		close(slope(friend, Stat.HEAL_EFFECT) / heal, 1.3, "incoming healing");
		for (int k = 0; k < 200 && !friend.isAffectedBySkill(POISONED); k++) skill(POISONED, 1).applyEffects(singer, friend);
		skill(PURIFY, 3).applyEffects(singer, friend);
		check(friend.isAffectedBySkill(POISONED), "nor cleansed twice in two minutes");
		for (Player m : group) clear(m);
		AiBards.LAST.get(PURIFY).clear();
		cast(singer, singer, PURIFY);
		check(group.stream().allMatch(m -> m.isAffectedBySkill(PURIFY)), "the whole party");
		for (Player m : group) clear(m);
		System.out.println("BARDS Song of Purification, Dance of Berserker passed");
	}

	private static List<Monster> crowd(Player p, int count)
	{
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 1200)) m.deleteMe();
		List<Monster> mobs = new ArrayList<>();
		for (int i = 0; i < count; i++)
		{
			Monster mob = mob(p, MOB, 25 + (i % 5) * 12);
			mob.setXYZ(mob.getX(), p.getY() + (i / 5) * 12, p.getZ());
			mobs.add(mob);
		}
		return mobs;
	}

	private static double damage(Player p, Monster m, Skill s)
	{
		return mean(4000, () -> Formulas.calcPhysDam(p, m, s, (byte) 0, false, false));
	}

	private static void strikes(Player p, int... ids) throws Exception
	{
		CombatArena.gear(p, DUALS);
		clear(p);
		for (int id : ids)
		{
			// A new crowd each time: the last one may have run away in fear.
			List<Monster> mobs = crowd(p, 26);
			Monster first = mobs.getFirst();
			Skill s = p.getKnownSkill(id);
			boolean rest = id == SILENCE || id == MEDUSA;
			p.setTarget(first);
			int min = 100, max = 0;
			for (int i = 0; i < 400; i++)
			{
				var found = s.getTargetList(p);
				min = Math.min(min, found.size());
				max = Math.max(max, found.size());
				check(new HashSet<>(found).size() == found.size(), "nobody twice");
			}
			check(min == (rest ? 8 : 6) && max == (rest ? 20 : 18), id + " takes " + min + ".." + max);
			check(s.getReuseDelay() == (rest ? 30_000 : id == DEADLY ? 5_000 : 12_000), "reuse of " + id);
			if (!rest)
			{
				check(s.getBaseCritRate() == 15 && s.ignoreShield() == (id != DEADLY), "critical rate and shield of " + id);
				Skill deadly = p.getKnownSkill(DEADLY);
				double attack = p.getPAtk(first);
				near(damage(p, first, s) / damage(p, first, deadly), (attack + s.getPower()) / (attack + deadly.getPower()) / (id == DEADLY ? 1 : .88), .03, "the armour under " + id);
			}
			cast(p, first, id);
			Thread.sleep(150);
			long hurt = mobs.stream().filter(m -> m.getCurrentHp() < m.getMaxHp()).count(), on = mobs.stream().filter(m -> m.isAffectedBySkill(id)).count();
			System.out.printf("BARDS %d: %d..%d targets, hurt %d, affected %d, first lost %.0f%n", id, min, max, hurt, on, first.getMaxHp() - first.getCurrentHp());
			check(rest ? hurt == 0 : hurt >= 5, "hurts a group " + hurt);
		}
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 1200)) m.deleteMe();
		System.out.println("BARDS strikes of " + p.getPlayerClass() + " passed");
	}

	private static boolean land(Player p, Creature target, Skill s)
	{
		for (int i = 0; i < 400 && !target.isAffectedBySkill(s.getId()); i++) s.applyEffects(p, target);
		target.setCurrentHp(target.getMaxHp());
		return target.isAffectedBySkill(s.getId());
	}

	private static void effects(Player singer, Player dancer) throws Exception
	{
		Monster mob = mob(singer, MOB, 60);
		int[] weaker = {10, 10, 10, 15, 15, 20, 20, 25, 25, 30}, slow = {7, 9, 11, 13, 15}, heal = {10, 12, 14, 16, 18};
		double[] bare = stats(mob, Stat.MOVE_SPEED, Stat.POWER_ATTACK_SPEED, Stat.MAGIC_ATTACK_SPEED, Stat.POWER_ATTACK, Stat.MAGIC_ATTACK, Stat.HEAL_EFFECT);
		for (int n = 0; n < 10; n++)
		{
			clear(mob);
			check(land(singer, mob, skill(PSYCHO, n + 1)), "Psycho Symphony lands");
			compare(mob, bare, "Psycho Symphony", Stat.MOVE_SPEED, -10, Stat.POWER_ATTACK_SPEED, -weaker[n], Stat.MAGIC_ATTACK_SPEED, -weaker[n], Stat.POWER_ATTACK, 0, Stat.MAGIC_ATTACK, 0, Stat.HEAL_EFFECT, 0);
			clear(mob);
			check(land(dancer, mob, skill(DEMONIC, n + 1)), "Demonic Blade Dance lands");
			compare(mob, bare, "Demonic Blade Dance", Stat.MOVE_SPEED, 0, Stat.POWER_ATTACK_SPEED, 0, Stat.MAGIC_ATTACK_SPEED, 0, Stat.POWER_ATTACK, -weaker[n], Stat.MAGIC_ATTACK, -weaker[n], Stat.HEAL_EFFECT, 0);
		}
		for (int n = 0; n < 5; n++)
		{
			clear(mob);
			check(land(dancer, mob, skill(POISON, n + 1)), "Poison Blade Dance lands");
			compare(mob, bare, "Poison Blade Dance", Stat.MOVE_SPEED, -slow[n], Stat.POWER_ATTACK_SPEED, 0, Stat.MAGIC_ATTACK_SPEED, 0, Stat.POWER_ATTACK, 0, Stat.MAGIC_ATTACK, 0, Stat.HEAL_EFFECT, -heal[n]);
		}
		check(mob.getEffectList().getBuffInfoBySkillId(POISON).getAbnormalTime() == 20, "poisoned for 20 s");
		mob.setCurrentHp(mob.getMaxHp());
		Thread.sleep(7200);
		// Two ticks of 3.33 s, less what the monster regains itself.
		near(mob.getMaxHp() - mob.getCurrentHp(), 96 * 6.66, .12, "96 a second");
		clear(mob);
		check(land(singer, mob, skill(SWORD, 5)) && mob.isControlBlocked(), "Sword Symphony frightens");
		await(() -> !mob.isAffectedBySkill(SWORD), "for two seconds");
		clear(mob);
		check(land(singer, mob, skill(SILENCE, 1)) && mob.isMuted() && mob.isPhysicalMuted(), "Rhythm of Silence");
		check(mob.getEffectList().getBuffInfoBySkillId(SILENCE).getAbnormalTime() == 15, "silent for 15 s");
		clear(mob);

		// Medusa: the resistance only after the whole time.
		check(land(dancer, mob, skill(MEDUSA, 1)) && mob.isParalyzed(), "Rhythm of Medusa");
		mob.stopSkillEffects(SkillFinishType.REMOVED, MEDUSA);
		Thread.sleep(300);
		check(!mob.isAffectedBySkill(STONED), "dispelled: no resistance");
		check(land(dancer, mob, skill(MEDUSA, 1)), "a stone again");
		check(mob.getEffectList().getBuffInfoBySkillId(MEDUSA).getAbnormalTime() == 10, "a stone for 10 s");
		long from = System.currentTimeMillis();
		while (mob.isAffectedBySkill(MEDUSA) && System.currentTimeMillis() - from < 14_000) Thread.sleep(50);
		await(() -> mob.isAffectedBySkill(STONED), "Medusa Resist after the natural end");
		System.out.printf("BARDS stone for %.1f s%n", (System.currentTimeMillis() - from) / 1000.);
		// The server caps every chance at 25% (MaxAbnormalStateSuccessRate), so the multiplier itself is compared.
		close(Formulas.calcGeneralTraitBonus(dancer, mob, skill(MEDUSA, 1).getTraitType(), false), .4, "60% less");
		mob.deleteMe();
		System.out.println("BARDS effects passed");
	}

	private static void use(Player p, Monster mob, int id)
	{
		var use = new OnCreatureSkillUse();
		use.setCaster(p);
		use.setSkill(p.getKnownSkill(id));
		use.setTarget(mob);
		use.setTargets(List.of(mob));
		EventDispatcher.getInstance().notifyEvent(use, p);
	}

	private static boolean calm(Player p)
	{
		return p.getEffectList().getBuffInfoByAbnormalType(AbnormalType.SKILL_IGNORE) != null;
	}

	private static void rested(Player p)
	{
		for (int id = CALM; id <= CALM_LAST; id++)
			for (int n = 1; n <= 4; n++)
			{
				p.removeTimeStamp(skill(id, n));
				p.enableSkill(skill(id, n));
			}
		clear(p);
	}

	private static void counter(Player p, int first, int second) throws Exception
	{
		Monster mob = mob(p, MOB, 60);
		Skill rhythm = skill(11031, 7), strike = p.getKnownSkill(DEADLY), spell = skill(1068, 3);
		rested(p);
		double dear = p.getStat().getMpConsume(rhythm), blow = p.getStat().getMpConsume(strike), magic = p.getStat().getMpConsume(spell);
		for (int n = 1; n <= 4; n++)
		{
			skill(CALM, n).applyEffects(p, p);
			double left = 1 - (30 + 10 * n) / 100.;
			// Whole points: the server drops the fraction.
			check(Math.abs(p.getStat().getMpConsume(rhythm) - dear * left) <= 1, "a rhythm costs " + p.getStat().getMpConsume(rhythm) + " of " + dear);
			check(Math.abs(p.getStat().getMpConsume(strike) - blow * left) <= 1, "a strike costs " + p.getStat().getMpConsume(strike) + " of " + blow);
			check(Math.abs(p.getStat().getMpConsume(spell) - magic * left) <= 1, "a spell costs " + p.getStat().getMpConsume(spell) + " of " + magic);
			clear(p);
		}
		skill(11032, 1).applyEffects(p, p);
		double second2 = p.getStat().getMpConsume(rhythm);
		skill(CALM, 4).applyEffects(p, p);
		check(second2 > dear * 1.4 && Math.abs(p.getStat().getMpConsume(rhythm) - second2 * .3) <= 1, "the dearer second rhythm as well");
		check(p.getEffectList().getBuffCount() == 0, "takes no place among the buffs");
		for (int id : new int[]{0, 28, ASSAULT, DEADLY, 402, first, second})
		{
			int times = 4000, set = 0;
			for (int i = 0; i < times; i++)
			{
				rested(p);
				if (id == 0) EventDispatcher.getInstance().notifyEvent(new OnCreatureDamageDealt(p, mob, 100, null, i % 2 == 0, false), p);
				else use(p, mob, id);
				if (calm(p)) set++;
			}
			double chance = set * 100. / times, want = id == 0 ? 5 : 25;
			System.out.printf("BARDS Counter Rhythm by %d: %.1f%%%n", id, chance);
			check(Math.abs(chance - want) < want * .25, "chance by " + id + " " + chance);
		}
		// Its own reuse for every way.
		rested(p);
		for (int i = 0; i < 400 && !calm(p); i++) use(p, mob, DEADLY);
		check(calm(p), "set off by Deadly Strike");
		clear(p);
		for (int i = 0; i < 400; i++) use(p, mob, DEADLY);
		check(!calm(p), "not again within 15 s");
		for (int i = 0; i < 400 && !calm(p); i++) use(p, mob, 402);
		check(calm(p), "but by Arrest");
		rested(p);
		mob.deleteMe();
		System.out.println("BARDS Counter Rhythm of " + p.getPlayerClass() + " passed");
	}

	private static void assault(Player p) throws Exception
	{
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 1200)) m.deleteMe();
		Monster close = mob(p, MOB, 100), far = mob(p, MOB, 320);
		clear(p);
		Skill s = p.getKnownSkill(ASSAULT);
		check(!s.checkCondition(p, close, false) && s.checkCondition(p, far, false) && s.getCastRange() == 400, "only to somebody 200-400 away");
		check(s.isStaticReuse() && s.getReuseDelay() == 5000, "a fixed reuse");
		double run = p.calcStat(Stat.MOVE_SPEED, 100), slow = slope(far, Stat.MOVE_SPEED);
		cast(p, far, ASSAULT);
		check(p.calculateDistance2D(far) < 80, "at the target " + p.calculateDistance2D(far));
		check(p.isAffectedBySkill(RUSH) && p.calcStat(Stat.MOVE_SPEED, 100) - run > 24.9, "faster: " + p.isAffectedBySkill(RUSH) + " " + (p.calcStat(Stat.MOVE_SPEED, 100) - run));
		check(!far.isAffectedBySkill(RUSH), "the target is not");
		check(!far.isAffectedBySkill(ASSAULT) || Math.abs(slope(far, Stat.MOVE_SPEED) / slow - .5) < .001, "the target is slower");
		await(() -> !p.isAffectedBySkill(RUSH), "for three seconds");
		skill(ASSAULT, 1).applyEffects(p, far);
		close(slope(far, Stat.MOVE_SPEED) / slow, .5, "half the speed");
		close.deleteMe();
		far.deleteMe();
		for (int weapon : new int[]{DUALS, MACE, BOW, FISTS})
		{
			CombatArena.gear(p, weapon);
			check(AiTactics.fitsWeapon(p, p.getKnownSkill(DEADLY)) == (weapon == DUALS || weapon == MACE), "Deadly Strike with " + p.getActiveWeaponItem());
		}
		System.out.println("BARDS Assault passed");
	}

	private static int choice(AiBattle battle, Player p)
	{
		var cast = BARDS.choose(battle, p, System.currentTimeMillis());
		return cast == null ? 0 : cast.skill().getId();
	}

	private static void ready(Player p, boolean plays)
	{
		for (Skill s : p.getAllSkills())
		{
			p.removeTimeStamp(s);
			p.enableSkill(s);
		}
		clear(p);
		AiBards.LAST.values().forEach(java.util.Map::clear);
		if (plays) for (int id = 11031; id <= 11043; id++) if (!AiRhythms.ward(id)) (p.getKnownSkill(id) == null ? skill(id, 1) : p.getKnownSkill(id)).applyEffects(p, p);
		p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
	}

	private static void off(Player p, int... ids)
	{
		for (int id : ids) p.disableSkill(p.getKnownSkill(id), 60_000);
	}

	private static void decisions(Player singer, Player dancer, Player tank, List<Player> group) throws Exception
	{
		for (Player p : List.of(singer, dancer))
		{
			CombatArena.gear(p, DUALS);
			boolean sings = p == singer;
			List<Monster> mobs = crowd(p, 6);
			Monster focus = mobs.getFirst();
			for (Monster m : mobs) { m.addDamageHate(tank, 0, 100); m.setTarget(tank); m.getAI().setIntentionAttack(tank); m.stopMove(null); }
			for (Player m : group) { clear(m); m.setCurrentHpMp(m.getMaxHp(), m.getMaxMp()); }
			AiBattle all = battle(group, mobs, focus);
			ready(p, false);
			check(choice(all, p) == 0, "first the rhythms");
			ready(p, true);
			int round = sings ? PSYCHO : POISON;
			check(choice(all, p) == (sings ? round : BERSERK), "the crowd stands on the tank " + choice(all, p));
			if (!sings)
			{
				skill(BERSERK, 1).applyEffects(p, group.get(3));
				check(choice(all, p) == POISON, "not while somebody has just had it");
				AiBards.LAST.get(BERSERK).clear();
				mobs.get(2).setTarget(group.get(3));
				mobs.get(2).getAI().setIntentionAttack(group.get(3));
				mobs.get(2).stopMove(null);
				check(choice(all, p) == POISON, "not while a monster is loose " + choice(all, p));
				off(p, BERSERK, POISON);
				check(choice(all, p) == DEMONIC, "Demonic Blade Dance next");
				off(p, DEMONIC);
			}
			else
			{
				off(p, PSYCHO);
				check(choice(all, p) == DEADLY, "no fear while the tank holds them");
				var alone = battle(List.of(p), mobs, focus);
				check(choice(alone, p) == SWORD, "Sword Symphony without a tank " + choice(alone, p));
			}
			check(choice(all, p) == DEADLY, "Deadly Strike");
			check(choice(battle(group, mobs.subList(0, 5), focus), p) == 0, "nothing wakes a monster that does not fight");
			p.setCurrentMp(Math.min(AiBattleThrift.songs(p) + 60, p.getMaxMp()));
			check(choice(all, p) == 0, "the mana of the next rhythms is kept");
			p.setCurrentMp(p.getMaxMp());
			p.setCurrentHp(p.getMaxHp() * .4);
			check(choice(all, p) == 0, "a wounded bard keeps out");
			ready(p, true);
			if (sings)
			{
				check(land(p, group.get(3), skill(POISONED, 1)), "poisoned");
				group.get(3).setCurrentHp(group.get(3).getMaxHp());
				check(choice(all, p) == PSYCHO, "one poisoned fighter is not worth the song " + choice(all, p));
				check(land(p, tank, skill(POISONED, 1)), "poisoned");
				check(choice(all, p) == PURIFY, "two are");
				skill(PURIFY, 3).applyEffects(p, tank);
				skill(POISONED, 1).applyEffects(p, tank);
				check(choice(all, p) == PSYCHO, "not again on the same ones " + choice(all, p));
				var family = AiFamily.next(all, p, System.currentTimeMillis(), false);
				check(family != null && family.skill().getId() == PSYCHO, "the shared code asks the bards");
			}
			for (Player m : group) clear(m);
			for (Monster m : mobs) m.deleteMe();
			// One enemy, standing off.
			ready(p, true);
			Monster far = mob(p, MOB, 320);
			far.setTarget(tank);
			far.getAI().setIntentionAttack(tank);
			far.stopMove(null);
			check(choice(battle(group, List.of(far), far), p) == ASSAULT, "Assault to a distant one");
			var auto = AiTactics.autoSkills(p);
			check(auto.stream().noneMatch(id -> id >= DEADLY && id <= CALM_LAST || id == SWORD || id == POWER_STRIKE || id == SILENCE || id == MEDUSA), "only by the rules " + auto);
			far.deleteMe();
			System.out.println("BARDS decisions of " + p.getPlayerClass() + " passed, rotation " + auto);
		}
	}

	public static void main(String[] args)
	{
		try
		{
			if (!Files.isRegularFile(Path.of(".combat-arena"))) throw new IllegalStateException("Use arena.py --family bards");
			new GameServer();
			// The rooms of arena.py name the parts, to run them at the same time.
			boolean all = args.length == 0 || args[0].equals("all"), first = all || args[0].equals("high"), second = all || args[0].equals("Cruma"), third = all || args[0].equals("ToI");
			if (!first && !second && !third) throw new IllegalArgumentException("all, high, Cruma or ToI");
			var group = party(78, 2, 100, 107, 5, 2);
			Player singer = group.get(0), dancer = group.get(1), tank = group.get(2);
			if (first)
			{
				trees();
				var young = party(39, 1, 21, 34);
				ranks(young.get(0), true);
				ranks(young.get(1), false);
				for (Player p : List.of(singer, dancer))
				{
					check(p.getSkillLevel(DEADLY) == 16 && p.getSkillLevel(INNER) == 3 && p.getKnownSkill(POWER_STRIKE) == null && saved(p, POWER_STRIKE) == 0, "raised at once: " + p.getPlayerClass());
					passives(p);
				}
				own(singer, dancer);
				mass(singer, dancer, group);
				effects(singer, dancer);
			}
			if (second)
			{
				strikes(singer, DEADLY, SWORD, PSYCHO, SILENCE);
				strikes(dancer, DEADLY, POISON, DEMONIC, MEDUSA);
				counter(singer, SWORD, PSYCHO);
				counter(dancer, POISON, DEMONIC);
				assault(singer);
			}
			// Assault has taken the singer away from the free ground.
			singer.setXYZ(dancer.getX(), dancer.getY(), dancer.getZ());
			if (third) decisions(singer, dancer, tank, group);
			System.out.println("BARDS CHECKS PASSED");
			Runtime.getRuntime().halt(0);
		}
		catch (Throwable error)
		{
			error.printStackTrace();
			Runtime.getRuntime().halt(2);
		}
	}
}
