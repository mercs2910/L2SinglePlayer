package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiKnightsData.*;
import static org.l2jmobius.gameserver.aibots.CombinedChecks.*;
import static org.l2jmobius.gameserver.aibots.SpoilerChecks.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.data.xml.CubicData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.tasks.cubics.CubicAction;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.mechanics.events.EventDispatcher;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageReceived;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureSkillUse;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.mechanics.stats.Formulas;
import org.l2jmobius.gameserver.mechanics.stats.Stat;
import org.l2jmobius.gameserver.taskmanagers.AttackStanceTaskManager;

/** Only runs from arena.py --family knights: skill trees, what each skill does, and what the companion does with them. */
public final class KnightsChecks
{
	/** Hot Springs Atrox (76), a sword, a mace, plate, leather and a shield of the grade B. */
	private static final int MOB = 21321, SWORD = 79, MACE = 175, PLATE = 2381, LEATHER = 2392, SHIELD = 633, CUBIC_CRYSTAL = 1458, PANTHER_CRYSTAL = 1459;
	/** The first profession and the dancers who come from it. */
	private static final List<Integer> PALUS = List.of(32, 34, 107);
	private static final int PALADIN = 5, AVENGER = 6, TEMPLE = 20, SHILLIEN = 33;
	private static final int DEATH = 342, PHYSICAL = 350, MAGICAL = 351, BASH = 352, SLAM = 353, FORTITUDE = 335, KNIGHTHOOD = 429, PHOENIX = 438, AEGIS = 318, FORTRESS = 291, HATE = 18,
		DEFENSE = 110, POWER_STRIKE = 3, DIVINE = 49, ARREST = 402, HOLY_BLADE = 196, BANISH = 405, ATTACK = 77, GUARD = 288, PANTHER = 283, VIPER = 278;
	private static final int[] STEPS = {40, 43, 46, 49, 52, 55, 58, 60, 62, 64, 66, 68, 70, 72, 74}, LATE = {55, 58, 60, 62, 64, 66, 68, 70, 72, 74}, MIRROR = {52, 60, 66, 70, 74};
	private static final Map<Integer, int[]> EVERY = new HashMap<>();
	static
	{
		EVERY.put(MASTERY, new int[]{65});
		EVERY.put(DEFLECT_MAGIC, new int[]{69});
		EVERY.put(WISDOM, new int[]{40, 65, 73});
		EVERY.put(HEALTH, new int[]{40, 65, 73});
		EVERY.put(STRIKE, STEPS);
		EVERY.put(AURA, new int[]{40, 50, 60, 70});
		EVERY.put(SACRIFICE, new int[]{49});
		EVERY.put(FAITH, new int[]{58, 66, 74});
		EVERY.put(DEFLECT, new int[]{60});
		EVERY.put(IRON, new int[]{65});
		EVERY.put(CHALLENGE, new int[]{72});
		EVERY.put(ANTI_MAGIC, new int[]{75});
		EVERY.put(READY, new int[]{40});
		EVERY.put(PATIENCE, new int[]{40});
		EVERY.put(FORTRESS, new int[]{40});
		EVERY.put(FORTITUDE, new int[]{70});
		EVERY.put(VENGEANCE, new int[]{74});
	}

	private static void trees()
	{
		int[] second = {PALADIN, AVENGER, TEMPLE, SHILLIEN}, third = {90, 91, 99, 106};
		for (int i = 0; i < 4; i++)
		{
			for (int job : new int[]{second[i], third[i]})
			{
				EVERY.forEach((id, levels) -> tree(job, id, levels));
				for (int n = 0; n < 4; n++) tree(job, ENDURANCE + n, n == i ? new int[]{40, 70, 75} : new int[0]);
				boolean light = i == 0 || i == 2, human = i < 2;
				tree(job, LIFE, light ? new int[]{56, 65, 73} : new int[0]);
				tree(job, DEATH, light ? new int[0] : new int[]{56, 65, 73});
				tree(job, DARK_ARMOR, light ? new int[0] : new int[]{40, 46});
				tree(job, DARK_BLADE, light ? new int[0] : new int[]{43});
				tree(job, PHYSICAL, human ? MIRROR : new int[0]);
				tree(job, MAGICAL, human ? new int[0] : MIRROR);
				tree(job, BASH, human ? new int[0] : MIRROR);
				tree(job, SLAM, human ? new int[]{73} : new int[0]);
				tree(job, WHIRLWIND, human ? new int[0] : new int[]{52, 60, 68, 74});
				tree(job, SMART, human ? new int[0] : new int[]{73});
				tree(job, BANE, i == 2 ? LATE : new int[0]);
				tree(job, FURY, i == 3 ? new int[]{32, 40, 48, 56, 64, 72} : new int[0]);
				tree(job, ARCANE, i == 3 ? new int[]{36, 44, 52, 60, 68, 74} : new int[0]);
				tree(job, PHOENIX, i == 0 ? new int[]{72} : new int[0]);
				for (int old : new int[]{328, 329, 330}) if (old == 330 || job == second[i]) tree(job, old);
				for (int hidden : new int[]{IRON_ON, CHALLENGE_ON, ENDURING, ENDURING + 1, ENDURING + 2, ENDURING + 3, READY_ON, PATIENCE_ON, RELIEF, GLOOM, DARK_CLAW, FATAL_CLAW, CANCEL_CLAW, NATURE})
					tree(job, hidden);
				tree(job, KNIGHTHOOD, job == third[i] ? new int[]{64, 72, 78} : new int[]{64, 72});
				check(row(job, DIVINE) == (light ? 42 : 0), "Divine Strike of " + job + " from " + row(job, DIVINE));
				check(row(job, ARREST) == (human ? 0 : 52), "Arrest of " + job + " from " + row(job, ARREST));
				check(row(job, AEGIS) == (job == AVENGER || job == 91 ? 46 : row(job, AEGIS)), "Aegis Stance of " + job);
			}
		}
		check(row(TEMPLE, HOLY_BLADE) == 43 && row(TEMPLE, BANISH) == 55, "Holy Blade and Banish Undead of the temple knight");
		for (PlayerClass job : PlayerClass.values())
			if (!List.of(5, 6, 20, 33, 90, 91, 99, 106).contains(job.getId()))
				check(SkillTreeData.getInstance().getCompleteClassSkillTree(job).values().stream().allMatch(s -> s.getSkillId() < MASTERY || s.getSkillId() > NATURE
					|| s.getSkillId() <= HEALTH // Shared with other professions, see below.
					|| PALUS.contains(job.getId()) && (s.getSkillId() == FURY || s.getSkillId() == ARCANE)), job + " knows a tank");
		for (int job : new int[]{21, 34, 100, 107, 16, 17, 30, 43, 51, 52, 55, 57, 97, 98, 105, 112, 115, 116, 117, 118})
		{
			boolean bard = List.of(21, 34, 100, 107).contains(job);
			tree(job, WISDOM, 40, 65, 73);
			tree(job, HEALTH, 40, 65, 73);
			tree(job, MASTERY, bard ? new int[]{65} : new int[0]);
			tree(job, DEFLECT_MAGIC, bard ? new int[]{69} : new int[0]);
		}
		System.out.println("KNIGHTS trees passed");
	}

	/** From which level, 0 - never. */
	private static int row(int job, int id)
	{
		return SkillTreeData.getInstance().getCompleteClassSkillTree(PlayerClass.getPlayerClass(job)).values().stream().filter(s -> s.getSkillId() == id).mapToInt(s -> s.getGetLevel()).min().orElse(0);
	}

	private static void ranks(Player young, Player p)
	{
		check(young.getKnownSkill(POWER_STRIKE) != null && young.getKnownSkill(STRIKE) == null, "Power Strike before the second profession");
		Skill power = young.getKnownSkill(POWER_STRIKE);
		for (int level : new int[]{40, 49, 58, 65, 72, 75})
		{
			if (level > p.getLevel()) advance(p, level);
			EVERY.forEach((id, at) -> {
				int known = 0;
				for (int need : at) if (need <= level) known++;
				check(p.getSkillLevel(id) == known, "level " + level + " skill " + id + " rank " + p.getSkillLevel(id));
			});
			check(p.getKnownSkill(POWER_STRIKE) == null && p.getKnownSkill(328) == null && p.getKnownSkill(329) == null, "the old ones are gone at " + level);
		}
		p.addSkill(power, false);
		p.addSkill(p.removeSkill(STRIKE), true);
		check(p.getKnownSkill(POWER_STRIKE) == null, "Shield Strike takes Power Strike away");
		check(p.addSkill(power, true) == null && p.getKnownSkill(POWER_STRIKE) == null, "and it is not learned again");
		check(!SkillTreeData.getInstance().isSkillAllowed(p, skill(328, 1)) && SkillTreeData.getInstance().isSkillAllowed(p, skill(FAITH, 3)), "the check of saved skills");
		System.out.println("KNIGHTS ranks at 40-75 passed");
	}

	/** What Incredible Endurance raises, by profession. */
	private static final Stat[][] ENDURED = {{Stat.POWER_DEFENCE, Stat.HEAL_EFFECT}, {Stat.POWER_ATTACK, Stat.CRITICAL_RATE, Stat.CRITICAL_DAMAGE}, {Stat.MAGIC_DEFENCE, Stat.CRITICAL_RATE}, {Stat.CRITICAL_DAMAGE}};
	private static final Stat[] WATCHED = {Stat.POWER_ATTACK, Stat.MAGIC_ATTACK, Stat.HEAL_EFFECT, Stat.POWER_ATTACK_SPEED, Stat.MAGIC_ATTACK_SPEED, Stat.POWER_DEFENCE, Stat.MAGIC_DEFENCE,
		Stat.SHIELD_DEFENCE, Stat.SHIELD_RATE, Stat.PHYSICAL_SKILL_POWER, Stat.MOVE_SPEED};

	/** How many times each multiplied stat grows under the skill; everything not named stays. */
	private static void times(Player from, Creature on, int id, int rank, Map<Stat, Double> expected)
	{
		clear(on);
		Map<Stat, Double> before = new HashMap<>(), whole = new HashMap<>();
		for (Stat s : WATCHED)
		{
			before.put(s, slope(on, s));
			whole.put(s, on.calcStat(s, 1000));
		}
		skill(id, rank).applyEffects(from, on);
		check(on.isAffectedBySkill(id), "takes " + id);
		for (Stat s : WATCHED)
		{
			double by = expected.getOrDefault(s, 1.);
			// A shield sets the value, and the masteries add to it after the multiplier.
			if (before.get(s) == 0) near(on.calcStat(s, 1000) / whole.get(s), by, by == 1 ? .0001 : .06, id + "/" + rank + " " + s);
			else close(slope(on, s) / before.get(s), by, id + "/" + rank + " " + s);
		}
		clear(on);
	}

	private static void more(Player p, int id, int rank, Stat stat, double by)
	{
		clear(p);
		double before = p.calcStat(stat, 1000);
		double rate = slope(p, stat);
		skill(id, rank).applyEffects(p, p);
		// Something added before a multiplier of the armour or the level grows with it.
		double added = p.calcStat(stat, 1000) - before;
		check(rate == 0 ? added == by : added >= by - .001 && added <= by * Math.max(1, rate) + .001 || Math.abs(added - by) < .001, id + "/" + rank + " " + stat + " +" + by + ", got " + added);
		clear(p);
	}

	private static void effects(Player p, Player friend) throws Exception
	{
		// A weapon sets the attack whatever the character has: without one the multipliers are seen as they are.
		for (Player m : List.of(p, friend)) m.getInventory().unEquipItemInSlot(Inventory.PAPERDOLL_RHAND);
		CombatArena.gear(p, SHIELD);
		double[] main = {1.03, 1.04, 1.05, 1.06}, speed = {1.02, 1.03, 1.04, 1.05};
		for (int n = 0; n < 4; n++)
			times(p, friend, AURA, n + 1, Map.of(Stat.POWER_ATTACK, main[n], Stat.MAGIC_ATTACK, main[n], Stat.HEAL_EFFECT, main[n], Stat.POWER_ATTACK_SPEED, speed[n], Stat.MAGIC_ATTACK_SPEED, speed[n]));
		times(p, friend, SACRIFICE, 1, Map.of(Stat.POWER_DEFENCE, 1.3, Stat.MAGIC_DEFENCE, 1.3));
		times(p, p, CHALLENGE_ON, 1, Map.of(Stat.POWER_DEFENCE, 1.15, Stat.MAGIC_DEFENCE, 1.15));
		times(p, p, ANTI_MAGIC, 1, Map.of(Stat.MAGIC_DEFENCE, 2.5));
		times(p, p, READY_ON, 1, Map.of(Stat.POWER_DEFENCE, 1.05, Stat.MAGIC_DEFENCE, 1.05, Stat.HEAL_EFFECT, 1.05));
		times(p, p, PATIENCE_ON, 1, Map.of(Stat.PHYSICAL_SKILL_POWER, 1.1));
		times(p, p, IRON_ON, 1, Map.of(Stat.SHIELD_DEFENCE, 1.3));
		int[] fury = {10, 15, 20, 25, 29, 33}, arcane = {35, 45, 55, 62, 69, 75}, aura = {8, 12, 13, 14, 15};
		for (int n = 0; n < 6; n++)
		{
			times(p, p, FURY, n + 1, Map.of(Stat.POWER_ATTACK_SPEED, 1 + fury[n] / 100.));
			times(p, p, ARCANE, n + 1, Map.of(Stat.MAGIC_ATTACK, 1 + arcane[n] / 100.));
		}
		for (int n = 0; n < 5; n++)
		{
			times(p, p, ATTACK, n + 1, Map.of(Stat.POWER_ATTACK, 1 + aura[n] / 100.));
			times(p, p, 91, n + 1, Map.of(Stat.POWER_DEFENCE, 1 + aura[n] / 100.));
		}
		double[] step = {1.05, 1.07, 1.1};
		for (int n = 0; n < 3; n++) for (int line = 0; line < 4; line++)
		{
			clear(p);
			Map<Stat, Double> before = new HashMap<>();
			for (Stat s : ENDURED[line]) before.put(s, slope(p, s));
			double blood = p.calcStat(Stat.ABSORB_DAMAGE_PERCENT, 0);
			skill(ENDURING + line, n + 1).applyEffects(p, p);
			for (Stat s : ENDURED[line]) close(slope(p, s), before.get(s) * step[n], "Incredible Endurance " + line + "/" + n + " " + s);
			close(p.calcStat(Stat.ABSORB_DAMAGE_PERCENT, 0) - blood, line == 3 ? 3 + n : 0, "blood of the Shillien Knight");
		}
		for (int n = 1; n <= 2; n++) more(p, DEFENSE, n, Stat.MAGIC_DEFENCE, 1350 * n);
		more(p, DEFENSE, 2, Stat.POWER_DEFENCE, 3600);
		for (int n = 0; n < 5; n++)
		{
			more(p, PHYSICAL, n + 1, Stat.REFLECT_SKILL_PHYSIC, 10 + 5 * n);
			more(p, PHYSICAL, n + 1, Stat.REFLECT_SKILL_MAGIC, 2 + 2 * n);
			more(p, MAGICAL, n + 1, Stat.REFLECT_SKILL_MAGIC, 10 + 5 * n);
			more(p, MAGICAL, n + 1, Stat.REFLECT_SKILL_PHYSIC, 2 + 2 * n);
		}
		more(p, DEFLECT, 1, Stat.VENGEANCE_SKILL_MAGIC_DAMAGE, 40);
		for (int id : new int[]{PHYSICAL, MAGICAL, DEFLECT, FURY, ARCANE, AURA})
			check(skill(id, 1).getAbnormalTime() == 1200, "20 minutes of " + id);
		int[] pdef = {120, 160, 210, 270}, mdef = {90, 120, 160, 210};
		for (int n = 0; n < 4; n++)
		{
			clear(p);
			p.getEffectList().stopAllToggles();
			double before = p.calcStat(Stat.POWER_DEFENCE, 1000), magic = p.calcStat(Stat.MAGIC_DEFENCE, 1000);
			skill(GUARD, n + 1).applyEffects(p, p);
			check(p.calcStat(Stat.POWER_DEFENCE, 1000) - before >= pdef[n] - .001 && p.calcStat(Stat.MAGIC_DEFENCE, 1000) - magic >= mdef[n] - .001, "Guard Stance " + n);
			p.getEffectList().stopAllToggles();
		}
		// Final Fortress: 5, 8, 12 and 20 percent, in heavy armour only.
		Skill fortress = p.getKnownSkill(FORTRESS);
		for (int armour : new int[]{PLATE, LEATHER})
		{
			CombatArena.gear(p, armour);
			for (int[] at : new int[][]{{100, 0}, {75, 5}, {55, 8}, {35, 12}, {15, 20}})
			{
				p.setCurrentHp(p.getMaxHp() * at[0] / 100.);
				p.removeSkill(FORTRESS);
				double none = slope(p, Stat.POWER_DEFENCE), magic = slope(p, Stat.MAGIC_DEFENCE);
				p.addSkill(fortress, false);
				double by = armour == PLATE ? 1 + at[1] / 100. : 1;
				near(slope(p, Stat.POWER_DEFENCE) / none, by, .0005, "Final Fortress at " + at[0]);
				near(slope(p, Stat.MAGIC_DEFENCE) / magic, by, .0005, "Final Fortress, magic, at " + at[0]);
			}
			double crit = p.calcStat(Stat.DEFENCE_CRITICAL_DAMAGE, 1), magic = AiKnights.magicCrit(p);
			check(armour == PLATE ? Math.abs(magic - .8) < .001 : magic == 1, "magic criticals in " + armour + ": " + magic);
			Skill heavy = p.removeSkill(HEAVY);
			close(crit / p.calcStat(Stat.DEFENCE_CRITICAL_DAMAGE, 1), armour == PLATE ? .75 : 1, "criticals in " + armour);
			check(AiKnights.magicCrit(p) == 1, "not without the mastery");
			p.addSkill(heavy, false);
		}
		CombatArena.gear(p, PLATE);
		p.setCurrentHp(p.getMaxHp());
		// The passives nobody sees.
		for (int id : new int[]{MASTERY, DEFLECT_MAGIC})
		{
			Stat stat = id == MASTERY ? Stat.SKILL_CRITICAL : Stat.MAGIC_SUCCESS_RES;
			Skill known = p.getKnownSkill(id);
			double with = p.calcStat(stat, id == MASTERY ? 0 : 1);
			p.removeSkill(id);
			double without = p.calcStat(stat, id == MASTERY ? 0 : 1);
			p.addSkill(known, false);
			check(id == MASTERY ? with == 1 && without == 0 : Math.abs(with / without - 2) < .001, "passive " + id + " " + without + " -> " + with);
		}
		System.out.println("KNIGHTS effects passed");
	}

	/** A living bot soon learns Skill Mastery again, and a cast that needs no reuse looks like one that never ended. */
	private static void cast(Player p, Creature target, int id) throws Exception
	{
		p.removeSkill(MASTERY);
		SpoilerChecks.cast(p, target, id);
	}

	/** How often a strike needs no reuse. */
	private static void mastery(List<Player> group)
	{
		for (Player p : group.subList(0, 4))
		{
			Skill strike = p.getKnownSkill(STRIKE);
			int with = 0, without = 0;
			for (int i = 0; i < 5000; i++) if (Formulas.calcSkillMastery(p, strike)) with++;
			p.removeSkill(MASTERY);
			for (int i = 0; i < 5000; i++) if (Formulas.calcSkillMastery(p, strike)) without++;
			System.out.printf("KNIGHTS %s: Skill Mastery %.1f%%%n", p.getPlayerClass(), with / 50.);
			check(with > 25 && with < 1000 && without == 0, "Skill Mastery " + with + " of 5000, without it " + without);
		}
	}

	private static double hit(Creature mob, Player victim, double damage)
	{
		victim.setCurrentHp(victim.getMaxHp());
		victim.setCurrentCp(0);
		double before = victim.getCurrentHp();
		victim.reduceCurrentHp(damage, mob, null);
		return before - victim.getCurrentHp();
	}

	private static void shields(List<Player> group) throws Exception
	{
		Player p = group.get(0), other = group.get(1), friend = group.get(4);
		Monster mob = mob(p, MOB, 60);
		for (Player m : group)
		{
			clear(m);
			m.setCurrentHp(m.getMaxHp());
		}
		AiKnights.LAST.clear();
		near(hit(mob, friend, 1000), 1000, .01, "no shield");
		cast(p, friend, SACRIFICE);
		check(friend.isAffectedBySkill(SACRIFICE) && !p.isAffectedBySkill(SACRIFICE), "on the friend only");
		p.setCurrentHp(p.getMaxHp());
		double at = p.getCurrentHp();
		near(hit(mob, friend, 1000), 100, .02, "a tenth stays");
		near(at - p.getCurrentHp(), 900, .02, "the tank takes the rest whole");
		// Both at once: still a tenth, still the same tank.
		skill(FAITH, 3).applyEffects(other, friend);
		p.setCurrentHp(p.getMaxHp());
		near(hit(mob, friend, 1000), 100, .02, "never more than nine tenths");
		// Two tanks behind each other's shield.
		clear(other);
		clear(p);
		skill(SACRIFICE, 1).applyEffects(p, other);
		skill(SACRIFICE, 1).applyEffects(other, p);
		p.setCurrentHp(p.getMaxHp());
		near(hit(mob, other, 1000), 1000, .02, "no blow goes back and forth");
		for (Player m : group) clear(m);
		AiKnights.LAST.clear();

		double[] share = {.3, .4, .5};
		int[] pdef = {900, 1200, 1500}, mdef = {600, 900, 1200};
		for (int n = 0; n < 3; n++)
		{
			clear(friend);
			AiKnights.LAST.clear();
			double physical = friend.calcStat(Stat.POWER_DEFENCE, 1000), magic = friend.calcStat(Stat.MAGIC_DEFENCE, 1000);
			skill(FAITH, n + 1).applyEffects(p, friend);
			check(friend.calcStat(Stat.POWER_DEFENCE, 1000) - physical >= pdef[n] - .001 && friend.calcStat(Stat.MAGIC_DEFENCE, 1000) - magic >= mdef[n] - .001, "Shield of Faith " + n);
			p.setCurrentHp(p.getMaxHp());
			at = p.getCurrentHp();
			near(hit(mob, friend, 1000), 1000 * (1 - share[n]), .02, "the share of rank " + n);
			near(at - p.getCurrentHp(), 1000 * share[n], .02, "taken by the tank");
		}
		clear(friend);
		AiKnights.LAST.clear();
		cast(p, p, FAITH);
		check(group.stream().allMatch(m -> m.isAffectedBySkill(FAITH)), "the whole party");
		for (Player m : group) clear(m);
		skill(FAITH, 3).applyEffects(other, friend);
		check(!friend.isAffectedBySkill(FAITH), "not again within two minutes");
		AiKnights.LAST.put(friend.getObjectId(), System.currentTimeMillis() - 121_000);
		skill(FAITH, 3).applyEffects(other, friend);
		check(friend.isAffectedBySkill(FAITH), "and again after them");

		for (Player m : group) clear(m);
		cast(p, p, AURA);
		check(group.stream().allMatch(m -> m.isAffectedBySkill(AURA)), "Combat Aura for the whole party");
		check(friend.getEffectList().getBuffCount() == 0, "takes no place among the buffs");
		cast(p, friend, SACRIFICE);
		friend.setCurrentHp(friend.getMaxHp() * .3);
		cast(p, friend, LIFE);
		check(friend.getCurrentHpPercent() >= 78 && friend.isAffectedBySkill(LIFE), "Touch of Life: " + friend.getCurrentHpPercent());
		var party = p.getParty();
		friend.leaveParty();
		check(!friend.isAffectedBySkill(AURA) && !friend.isAffectedBySkill(SACRIFICE) && !friend.isAffectedBySkill(LIFE) && other.isAffectedBySkill(AURA), "only the one who left loses them");
		friend.joinParty(party);
		for (Player m : group) clear(m);
		mob.deleteMe();
		System.out.println("KNIGHTS shields passed");
	}

	private static int struck(Player p, Monster mob, int effect, double damage, int times)
	{
		int proc = 0;
		for (int i = 0; i < times; i++)
		{
			EventDispatcher.getInstance().notifyEvent(new OnCreatureDamageReceived(mob, p, damage, null, false, false), p);
			if (!p.isAffectedBySkill(effect)) continue;
			proc++;
			Skill s = p.getEffectList().getBuffInfoBySkillId(effect).getSkill();
			p.removeTimeStamp(s);
			p.enableSkill(s);
			p.stopSkillEffects(SkillFinishType.REMOVED, effect);
		}
		return proc;
	}

	private static void triggers(List<Player> group)
	{
		Monster mob = mob(group.getFirst(), MOB, 40);
		mob.setTarget(group.getFirst());
		for (int line = 0; line < 4; line++)
		{
			Player p = group.get(line);
			CombatArena.gear(p, PLATE);
			clear(p);
			p.setCurrentHp(p.getMaxHp());
			int iron = struck(p, mob, IRON_ON, 150, 2000), weak = struck(p, mob, IRON_ON, 90, 300), patience = struck(p, mob, PATIENCE_ON, 50, 2000), endure = struck(p, mob, ENDURING + line, 50, 2000);
			System.out.printf("KNIGHTS %s: Iron Shield %.1f%%, Patience %.1f%%, Incredible Endurance %.1f%%%n", p.getPlayerClass(), iron / 20., patience / 20., endure / 20.);
			check(iron > 520 && iron < 680 && weak == 0, "Iron Shield 30% " + iron + ", weak blows " + weak);
			check(patience > 150 && patience < 250 && endure > 150 && endure < 250, "10%: " + patience + " and " + endure);
			clear(p);
			Stat grown = ENDURED[line][ENDURED[line].length - 1];
			double defence = slope(p, grown);
			for (double by : new double[]{1.05, 1.07, 1.1, 1.1})
			{
				p.makeTriggerCast(skill(ENDURING + line, 1), p);
				close(slope(p, grown), defence * by, "Incredible Endurance grows");
			}
			clear(p);
			p.addSkill(skill(ENDURANCE + line, 1), false);
			for (int i = 0; i < 2; i++) p.makeTriggerCast(skill(ENDURING + line, 1), p);
			close(slope(p, grown), defence * 1.05, "no further than the known rank");
			p.addSkill(skill(ENDURANCE + line, 3), false);
			for (Player m : group) clear(m);
			for (int id : new int[]{HATE, AGGRESSION})
			{
				var use = new OnCreatureSkillUse();
				use.setCaster(p);
				use.setSkill(p.getKnownSkill(id));
				use.setTarget(mob);
				use.setTargets(List.of(mob));
				EventDispatcher.getInstance().notifyEvent(use, p);
				check(group.stream().allMatch(m -> m.isAffectedBySkill(READY_ON)) == (id == AGGRESSION), "Ready to Fight after " + id);
			}
			for (Player m : group) clear(m);
		}
		mob.deleteMe();
		System.out.println("KNIGHTS triggers passed");
	}

	private static List<Monster> crowd(Player p, int count)
	{
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 900)) m.deleteMe();
		List<Monster> mobs = new ArrayList<>();
		for (int i = 0; i < count; i++)
		{
			Monster mob = mob(p, MOB, 30 + (i % 6) * 12);
			mob.setXYZ(mob.getX(), p.getY() + (i / 6) * 12 - 12, p.getZ());
			mobs.add(mob);
		}
		return mobs;
	}

	private static void healed(List<Monster> mobs)
	{
		for (Monster m : mobs)
		{
			clear(m);
			m.setCurrentHp(m.getMaxHp());
			m.clearAggroList();
		}
	}

	private static void strikes(Player p) throws Exception
	{
		CombatArena.gear(p, MACE, SHIELD, PLATE);
		List<Monster> mobs = crowd(p, 22);
		Monster first = mobs.getFirst();
		for (int id : new int[]{STRIKE, CHALLENGE, HATE})
		{
			clear(p);
			healed(mobs);
			Skill s = p.getKnownSkill(id);
			p.setTarget(first);
			int min = 100, max = 0;
			for (int i = 0; i < 256; i++)
			{
				var found = s.getTargetList(p);
				min = Math.min(min, found.size());
				max = Math.max(max, found.size());
				check(new HashSet<>(found).size() == found.size(), "nobody twice");
			}
			int least = id == STRIKE ? 6 : 8, most = id == STRIKE ? 19 : 21;
			check(min >= least && max <= most && max > min + 6, id + " reaches " + min + ".." + max);
			cast(p, first, id);
			Thread.sleep(200);
			// The clan of the struck ones comes along, as after every taunt.
			var hated = mobs.stream().filter(m -> m.getHating(p) > 3000).toList();
			double mean = mobs.stream().filter(m -> m.getCurrentHp() < m.getMaxHp()).mapToDouble(m -> m.getMaxHp() - m.getCurrentHp()).average().orElse(0);
			System.out.printf("KNIGHTS %s: %d..%d targets, %d hate him by %s, mean damage %.0f%n", s, min, max, hated.size(), hated.isEmpty() ? "-" : hated.getFirst().getHating(p), mean);
			check(hated.size() >= least - 2, "holds what it hits");
			check(id == STRIKE ? mean > 100 : mean == 0 && p.isAffectedBySkill(CHALLENGE_ON) == (id == CHALLENGE), "strikes or guards");
		}
		CombatArena.gear(p, 97);
		check(!AiTactics.fitsWeapon(p, p.getKnownSkill(STRIKE)), "nothing to strike with without a shield");
		CombatArena.gear(p, MACE, SHIELD);

		// Vengeance: everybody around, and 30 seconds of standing still.
		healed(mobs);
		clear(p);
		double run = slope(p, Stat.MOVE_SPEED), defence = p.calcStat(Stat.POWER_DEFENCE, 1000), magic = p.calcStat(Stat.MAGIC_DEFENCE, 1000);
		cast(p, p, VENGEANCE);
		check(mobs.stream().filter(m -> m.getHating(p) > 3000).count() >= 8, "Vengeance draws them");
		check(p.calcStat(Stat.POWER_DEFENCE, 1000) - defence >= 5399 && p.calcStat(Stat.MAGIC_DEFENCE, 1000) - magic >= 4049, "Vengeance guards");
		close(slope(p, Stat.MOVE_SPEED), run * .1, "and nearly roots");
		check(!p.isImmobilized(), "but does not root");
		clear(p);
		for (Monster m : mobs) m.deleteMe();
		System.out.println("KNIGHTS strikes passed");
	}

	/** Each on its own monster, by a player who has all of them for the moment. */
	private static void single(List<Player> group) throws Exception
	{
		Player human = group.get(0), temple = group.get(2), dark = group.get(3);
		for (Object[] row : new Object[][]{{temple, WHIRLWIND, 60}, {temple, BANE, 60}, {temple, BASH, 40}, {human, SLAM, 40}, {temple, ARREST, 40}, {dark, 401, 40}, {human, 400, 40}})
		{
			Player p = (Player) row[0];
			int id = (int) row[1];
			for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 900)) m.deleteMe();
			CombatArena.gear(p, MACE, SHIELD);
			clear(p);
			Monster mob = mob(p, MOB, (int) row[2]);
			cast(p, mob, id);
			Thread.sleep(100);
			double damage = mob.getMaxHp() - mob.getCurrentHp();
			clear(mob);
			double heal = slope(mob, Stat.HEAL_EFFECT), run = slope(mob, Stat.MOVE_SPEED);
			int landed = 0, muted = 0, times = 200;
			double lowest = heal, slowest = run;
			for (int i = 0; i < times; i++)
			{
				skill(id, p.getSkillLevel(id)).applyEffects(p, mob);
				mob.setCurrentHp(mob.getMaxHp());
				if (mob.isPhysicalMuted()) muted++;
				if (mob.isAffectedBySkill(id)) landed++;
				lowest = Math.min(lowest, slope(mob, Stat.HEAL_EFFECT));
				slowest = Math.min(slowest, slope(mob, Stat.MOVE_SPEED));
				clear(mob);
			}
			System.out.printf("KNIGHTS %s: damage %.0f, lands %d of %d, muted %d, hate %d%n", p.getKnownSkill(id), damage, landed, times, muted, mob.getHating(p));
			check(landed > 0, "lands " + id);
			check(id == BASH || id == SLAM || id == ARREST ? damage == 0 : damage > 100, "damage of " + id + ": " + damage);
			if (id == BANE) close(lowest, heal * .5, "half of the healing");
			if (id == WHIRLWIND) near(slowest, run * .25, .01, "slowed");
			if (id == SLAM) check(muted > 0, "Shield Slam mutes physical skills");
			if (id == ARREST || id >= 400 && id <= 401) check(mob.getHating(p) > 0, "draws him " + id);
			mob.deleteMe();
		}
		Player victim = group.get(1);
		clear(victim);
		victim.setCurrentCp(victim.getMaxCp());
		double most = victim.getMaxCp(), healing = slope(victim, Stat.HEAL_EFFECT);
		boolean dead = false;
		for (int i = 0; i < 60 && !dead; i++)
		{
			skill(DEATH, 3).applyEffects(dark, victim);
			dead = victim.isAffectedBySkill(DEATH);
		}
		check(dead, "Touch of Death lands");
		check(victim.getCurrentCp() <= most * .11, "Touch of Death takes the CP: " + victim.getCurrentCp() + " of " + most);
		close(slope(victim, Stat.HEAL_EFFECT), healing * .7, "Touch of Death weakens healing");
		clear(victim);
		System.out.println("KNIGHTS single strikes passed");
	}

	/** A cubic takes 6 seconds and a panther 15, both longer for a slow caster. */
	private static void call(Player p, int id, java.util.function.BooleanSupplier came) throws Exception
	{
		p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
		p.setTarget(p);
		check(p.useMagic(p.getKnownSkill(id), false, true), "calls " + id);
		for (int i = 0; i < 300 && !came.getAsBoolean(); i++) Thread.sleep(100);
		check(came.getAsBoolean(), "came " + id);
	}

	private static void servants(Player temple, Player dark, Player avenger) throws Exception
	{
		for (int rank = 11; rank <= 16; rank++)
		{
			var viper = CubicData.getInstance().getCubicTemplate(4, rank);
			check(viper != null && viper.getCubicSkills().size() == 2 && viper.getDuration() == 3600, "Viper Cubic " + rank);
		}
		temple.stopCubics();
		temple.getInventory().addItem(ItemProcessType.REWARD, CUBIC_CRYSTAL, 40, temple, null);
		dark.getInventory().addItem(ItemProcessType.REWARD, CUBIC_CRYSTAL, 40, dark, null);
		call(temple, SMART, () -> temple.getCubicById(8) != null);
		var smart = temple.getCubicById(8);
		check(smart.getTemplate().getLevel() == 11 && smart.getTemplate().getCubicSkills().size() == 2, "the smart cubic, not the spark one");
		clear(temple);
		skill(ARREST, 1).applyEffects(dark, temple);
		for (int i = 0; i < 80 && !temple.isAffectedBySkill(ARREST); i++) skill(ARREST, 1).applyEffects(dark, temple);
		check(temple.isAffectedBySkill(ARREST), "held");
		AttackStanceTaskManager.getInstance().addAttackStanceTask(temple);
		// One beat of the cubic without the 8 seconds between them.
		var beat = new CubicAction(smart, 100);
		for (int i = 0; i < 40 && temple.isAffectedBySkill(ARREST); i++) beat.run();
		check(!temple.isAffectedBySkill(ARREST), "the smart cubic takes a debuff off");
		temple.setCurrentHp(temple.getMaxHp() * .4);
		double hurt = temple.getCurrentHp();
		for (int i = 0; i < 40 && temple.getCurrentHp() < hurt + 200; i++) beat.run();
		check(temple.getCurrentHp() >= hurt + 200, "and heals: " + (temple.getCurrentHp() - hurt));
		temple.stopCubics();
		dark.stopCubics();
		call(dark, VIPER, () -> dark.getCubicById(4) != null);
		check(dark.getCubicById(4).getTemplate().getLevel() == 16, "the viper cubic of rank 6");
		Monster mob = mob(dark, MOB, 60);
		dark.setTarget(mob);
		mob.addDamageHate(dark, 1, 100);
		AttackStanceTaskManager.getInstance().addAttackStanceTask(dark);
		boolean gloom = false, poison = false;
		var bite = new CubicAction(dark.getCubicById(4), 100);
		for (int i = 0; i < 400 && !(gloom && poison); i++)
		{
			bite.run();
			gloom |= mob.isAffectedBySkill(GLOOM);
			poison |= mob.isAffectedBySkill(4052);
		}
		check(gloom && poison, "Gloom " + gloom + ", Poison " + poison);
		mob.deleteMe();
		dark.stopCubics();

		for (int id = 14799; id < 14836; id++)
		{
			var t = NpcData.getInstance().getTemplate(id);
			int rank = Math.min(7, id - 14798);
			check(t.getSkills().get(DARK_CLAW).getLevel() == rank && t.getSkills().containsKey(FATAL_CLAW) == rank > 2 && t.getSkills().containsKey(CANCEL_CLAW) == rank > 4 && t.getSkills().containsKey(NATURE), "skills of the panther " + id);
			check(t.getParameters().getSkillHolder("PhysicalSpecial1").getSkillId() == DARK_CLAW, "its button " + id);
		}
		avenger.getInventory().addItem(ItemProcessType.REWARD, PANTHER_CRYSTAL, 40, avenger, null);
		call(avenger, PANTHER, () -> avenger.getSummon() != null);
		var panther = avenger.getSummon().asServitor();
		check(panther.getExpMultiplier() == 1, "takes no experience");
		Monster prey = mob(avenger, MOB, 60);
		for (int id : new int[]{DARK_CLAW, FATAL_CLAW})
		{
			for (int i = 0; i < 40; i++)
			{
				prey.setCurrentHp(prey.getMaxHp());
				skill(id, panther.getSkillLevel(id)).applyEffects(panther, prey);
				if (prey.getCurrentHp() < prey.getMaxHp()) break;
			}
			System.out.printf("KNIGHTS panther %d: %.0f damage%n", id, prey.getMaxHp() - prey.getCurrentHp());
			check(prey.getCurrentHp() < prey.getMaxHp(), "the panther hits with " + id);
		}
		prey.deleteMe();
		panther.unSummon(avenger);
		System.out.println("KNIGHTS cubics and panther passed");
	}

	private static AiBuffs.Cast choice(AiBattle battle, Player p, boolean rescue)
	{
		return AiFamily.next(battle, p, System.currentTimeMillis(), rescue);
	}

	private static int chosen(AiBattle battle, Player p, boolean rescue)
	{
		var cast = choice(battle, p, rescue);
		return cast == null ? 0 : cast.skill().getId();
	}

	private static void ready(Player p, List<Player> group)
	{
		for (int id : new int[]{STRIKE, AURA, SACRIFICE, FAITH, CHALLENGE, ANTI_MAGIC, VENGEANCE, DEFENSE, AGGRESSION, HATE})
		{
			Skill s = p.getKnownSkill(id);
			p.removeTimeStamp(s);
			p.enableSkill(s);
		}
		for (Player m : group)
		{
			clear(m);
			m.setCurrentHpMp(m.getMaxHp(), m.getMaxMp());
		}
		AiKnights.LAST.clear();
		skill(AURA, 4).applyEffects(p, p);
	}

	private static void on(Monster m, Player victim)
	{
		m.clearAggroList();
		m.addDamageHate(victim, 0, 1000);
		m.setTarget(victim);
		m.getAI().setIntentionAttack(victim);
		m.stopMove(null);
	}

	private static AiBattle battle(List<Player> group, List<Monster> mobs, Player hunted)
	{
		AiBattle battle = SpoilerChecks.battle(group, mobs, mobs.getFirst());
		int lowest = group.stream().mapToInt(Player::getCurrentHpPercent).min().orElse(100);
		battle.view = new AiBattle.View(group, mobs, mobs.getFirst(), false, false, false, lowest, Map.of(hunted, mobs.size()), AiBattleRules.Tactic.FOCUS, System.currentTimeMillis());
		return battle;
	}

	private static void decisions(List<Player> group) throws Exception
	{
		for (int i = 0; i < 4; i++)
		{
			Player p = group.get(i), friend = group.get(4), second = group.get(5);
			CombatArena.gear(p, MACE, SHIELD, PLATE);
			List<Monster> mobs = crowd(p, 6);
			for (Monster m : mobs) on(m, p);
			ready(p, group);
			check(chosen(battle(group, mobs, p), p, false) == STRIKE, "Shield Strike with mana to spare");
			check(chosen(battle(group, mobs.subList(0, 5), p), p, false) == 0, "nothing wakes a monster that does not fight");
			p.setCurrentMp(p.getMaxMp() * .4);
			check(chosen(battle(group, mobs, p), p, false) == 0, "the mana for the taunts is kept while he holds everything");
			on(mobs.get(1), friend);
			var cast = choice(battle(group, mobs, p), p, false);
			check(cast != null && cast.skill().getId() == STRIKE && cast.target() instanceof Monster, "Shield Strike for the one that got away");
			on(mobs.get(2), friend);
			check(chosen(battle(group, mobs, p), p, false) == CHALLENGE, "Challenge for Fate for two");
			p.setCurrentMp(AiBattleSkills.cost(p.getKnownSkill(CHALLENGE)) + 5);
			check(chosen(battle(group, mobs, p), p, false) == 0, "Aggression always has its mana");

			for (Monster m : mobs) on(m, p);
			ready(p, group);
			p.setCurrentHp(p.getMaxHp() * .3);
			check(AiBattleLine.defend(p, battle(group, mobs, p).view), "danger");
			check(chosen(battle(group, mobs, p), p, false) == VENGEANCE, "Vengeance in danger");
			skill(DEFENSE, 2).applyEffects(p, p);
			check(chosen(battle(group, mobs, p), p, false) != VENGEANCE, "not on top of Ultimate Defense");
			check(chosen(battle(group, mobs, p), p, true) == 0, "a wounded tank takes nobody's wounds");

			ready(p, group);
			check(chosen(battle(group, mobs, friend), p, true) == 0, "nobody to rescue");
			friend.setCurrentHp(friend.getMaxHp() * .35);
			cast = choice(battle(group, mobs, friend), p, true);
			check(cast != null && cast.skill().getId() == SACRIFICE && cast.target() == friend, "Royal Sacrifice for the one who is dying");
			check(chosen(battle(group, mobs, p), p, true) == 0, "healing is enough for one nobody beats");
			skill(SACRIFICE, 1).applyEffects(group.get((i + 1) % 4), friend);
			check(chosen(battle(group, mobs, friend), p, true) == 0, "one shield is enough");
			friend.stopSkillEffects(SkillFinishType.REMOVED, SACRIFICE);
			second.setCurrentHp(second.getMaxHp() * .4);
			check(chosen(battle(group, mobs, friend), p, true) == FAITH, "Shield of Faith for two");
			AiKnights.LAST.put(p.getObjectId(), System.currentTimeMillis());
			check(chosen(battle(group, mobs, friend), p, true) == SACRIFICE, "not twice within two minutes");

			ready(p, group);
			clear(p);
			p.disableSkill(p.getKnownSkill(STRIKE), 60_000);
			check(chosen(battle(group, mobs, p), p, false) == AURA, "Combat Aura when he has none");
			for (Monster m : mobs) m.deleteMe();

			// Between the fights: for everybody, once.
			ready(p, group);
			for (Player m : group) clear(m);
			p.abortAttack();
			p.setTarget(null);
			p.getAI().setIntentionActive();
			AttackStanceTaskManager.getInstance().removeAttackStanceTask(p);
			p.getAI().setAutoAttacking(false);
			await(() -> !p.isInCombat() && !p.isCastingNow() && !p.isAttackingNow(), "calm");
			AiFamily.between(p);
			await(() -> group.stream().allMatch(m -> m.isAffectedBySkill(AURA)), "keeps Combat Aura on");
			await(() -> !p.isCastingNow(), "finished");
			ready(p, group);
			for (Player m : group) skill(AURA, 4).applyEffects(p, m);
			AiFamily.between(p);
			check(!p.isCastingNow(), "not again while it lasts");
			var auto = AiTactics.autoSkills(p);
			check(auto.stream().noneMatch(id -> id == STRIKE || id == CHALLENGE || id == VENGEANCE || id == WHIRLWIND || id == BANE || id == POWER_STRIKE), "only by the rules " + auto);
			for (int id : new int[]{FURY, ARCANE, DEFLECT, ANTI_MAGIC, VENGEANCE, ANGELIC, PHYSICAL, MAGICAL})
				check((AiReflex.lastingSelfBuff(skill(id, 1)) && AiBattleKit.keeps(p, skill(id, 1))) == List.of(FURY, ARCANE, DEFLECT).contains(id), "kept on or not: " + id);
			System.out.println("KNIGHTS decisions of " + p.getPlayerClass() + " passed, rotation " + auto);
		}
	}

	public static void main(String[] args)
	{
		try
		{
			if (!Files.isRegularFile(Path.of(".combat-arena"))) throw new IllegalStateException("Use arena.py --family knights");
			new GameServer();
			// The rooms of arena.py name the two halves, to run them at the same time.
			boolean all = args.length == 0 || args[0].equals("all"), first = all || args[0].equals("high"), second = all || args[0].equals("Cruma");
			if (!first && !second) throw new IllegalArgumentException("all, high or Cruma");
			var group = party(78, 2, 90, 91, 99, 106, 9, 17);
			for (int i = 0; i < 4; i++)
			{
				Player p = group.get(i);
				check(p.getSkillLevel(STRIKE) == 15 && p.getSkillLevel(KNIGHTHOOD) == 3 && p.getKnownSkill(POWER_STRIKE) == null && p.getKnownSkill(328) == null, "raised at once: " + p.getPlayerClass());
			}
			if (first)
			{
				trees();
				ranks(party(39, 1, 4).getFirst(), party(40, 3, PALADIN).getFirst());
				effects(group.get(3), group.get(4));
				mastery(group);
				shields(group);
				triggers(group);
			}
			if (second)
			{
				mastery(group);
				strikes(group.get(0));
				strikes(group.get(3));
				single(group);
				servants(group.get(2), group.get(3), group.get(1));
				decisions(group);
			}
			System.out.println("KNIGHTS CHECKS PASSED");
			Runtime.getRuntime().halt(0);
		}
		catch (Throwable error)
		{
			error.printStackTrace();
			Runtime.getRuntime().halt(2);
		}
	}
}
