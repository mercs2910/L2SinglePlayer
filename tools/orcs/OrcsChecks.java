package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiOrcsData.*;
import static org.l2jmobius.gameserver.aibots.CombinedChecks.*;
import static org.l2jmobius.gameserver.aibots.SpoilerChecks.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntSupplier;

import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.entity.WorldObject;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.events.EventDispatcher;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureSkillUse;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.stats.Formulas;
import org.l2jmobius.gameserver.mechanics.stats.Stat;
import org.l2jmobius.gameserver.taskmanagers.AttackStanceTaskManager;

/** Only runs from arena.py --family orcs: skill trees, what each skill does, and what the companion does with them. */
public final class OrcsChecks
{
	private static final int MOB = 21321, PLATE = 2381, ROBE = 2406, SYMBOL = 8876, SUMMON = 8615;
	private static final int FLAME_CHANT = 1002, WISDOM = 1004, RAGE = 1261, EAGLE = 1309, VISION = 1249, WAR_CHANT = 1390, VICTORY = 1363, MAGNUS = 1413, VICTORIES = 1414;
	private static final int SLEEP = 1069, SLOW = 1160, WEAK = 1164, COUNTER = 11305;
	private static final Map<Integer, int[]> WC = new TreeMap<>(), OL = new TreeMap<>();
	static
	{
		int[] preserve = { 44, 48, 52, 56, 60, 64, 68, 72 }, thirds = { 58, 66, 74 };
		WC.put(FLAME_CHANT, new int[]{ 20, 25, 30, 35, 40, 45, 50 });
		WC.put(BERSERK, new int[]{ 44, 44, 44, 48, 52 });
		WC.put(EAGLE, new int[]{ 40, 48, 56 });
		WC.put(WAR_CHANT, thirds);
		WC.put(EARTH_CHANT, thirds);
		WC.put(WAR, thirds);
		WC.put(EARTH, thirds);
		WC.put(MOTIVE, new int[]{ 70, 75 });
		WC.put(VICTORY, new int[]{ 70, 75 });
		WC.put(MAGNUS, new int[]{ 75 });
		WC.put(REVENGE, new int[]{ 56, 64, 70 });
		WC.put(ELEMENTS, new int[]{ 72 });
		WC.put(SPIRIT, thirds);
		WC.put(CLEARANCE, new int[]{ 45, 62, 74 });
		WC.put(SACRIFICE, new int[]{ 45 });
		WC.put(FURY, new int[]{ 40, 56, 68, 74 });
		WC.put(IMPACT, new int[]{ 44, 56, 68 });
		WC.put(PRESERVE, preserve);
		WC.put(GATE, new int[]{ 68, 75 });
		OL.put(WISDOM, new int[]{ 40, 40, 40, 40, 40, 45, 50 });
		OL.put(RAGE, new int[]{ 44, 44, 44, 48, 52 });
		OL.put(VISION, new int[]{ 40, 48, 56 });
		OL.put(LEGACY, new int[]{ 70, 75 });
		OL.put(VICTORIES, new int[]{ 75 });
		OL.put(EMBLEM, new int[]{ 62, 73 });
		OL.put(SHIELD, thirds);
		OL.put(MYSTIC, new int[]{ 40, 56, 68, 74 });
		OL.put(ONSLAUGHT, new int[]{ 65, 70, 75 });
		OL.put(BLOCKADE, new int[]{ 72 });
		OL.put(CURSE, new int[]{ 48, 52, 56, 58, 60, 62, 64, 66, 68, 70, 73, 75 });
		OL.put(UNITY, new int[]{ 40 });
		OL.put(IMPACT, new int[]{ 44, 56, 68 });
		OL.put(PRESERVE, preserve);
		OL.put(DESPAIR, new int[]{ 68, 74 });
		OL.put(DISEASE, new int[]{ 73 });
		OL.put(INVINCIBLE, new int[]{ 68, 75 });
	}

	private static void trees()
	{
		WC.forEach((id, levels) -> { for (int job : new int[]{ 52, 116 }) tree(job, id, levels); });
		OL.forEach((id, levels) -> { for (int job : new int[]{ 51, 115 }) tree(job, id, levels); });
		for (int job : new int[]{ 51, 52, 115, 116 }) for (int hidden : new int[]{ FURIOUS, MYSTICAL, AVENGED, SCORCHED }) tree(job, hidden);
		for (PlayerClass job : PlayerClass.values())
			if (!Set.of(51, 52, 115, 116).contains(job.getId()))
				check(SkillTreeData.getInstance().getCompleteClassSkillTree(job).values().stream().noneMatch(s -> s.getSkillId() >= BERSERK && s.getSkillId() <= SCORCHED), job + " knows an orc");
		// The enchant routes of the skills changed in place still work.
		for (int id : new int[]{ FLAME_CHANT, WISDOM, RAGE, EAGLE, VISION, REVENGE, SCOURGE, SUSPENSION })
			for (int route : new int[]{ 101, 130, 141, 170 }) check(SkillData.getInstance().getSkill(id, route) != null, "enchant " + id + "/" + route);
		System.out.println("ORCS trees passed");
	}

	private static void ranks(Player wc, Player ol)
	{
		for (int level : new int[]{ 40, 44, 45, 48, 50, 52, 56, 58, 62, 66, 68, 70, 72, 74, 75 })
			for (Player p : List.of(wc, ol))
			{
				if (level > p.getLevel()) advance(p, level);
				(p == wc ? WC : OL).forEach((id, at) -> {
					int known = 0;
					for (int need : at) if (need <= level) known++;
					check(p.getSkillLevel(id) == known, p.getPlayerClass() + " " + level + " skill " + id + " rank " + p.getSkillLevel(id) + " for " + known);
				});
			}
		System.out.println("ORCS ranks at 40-75 passed");
	}

	/** One rank on a clean target: percents by the slope of the stat, plain additions by its value. */
	private static void gives(Player from, Player on, int id, int rank, int seconds, int mp, Object... stats)
	{
		clear(on);
		// A weapon would set the attack whatever the base is.
		on.getInventory().unEquipItemInSlot(Inventory.PAPERDOLL_RHAND);
		int n = stats.length / 2;
		double[] slope = new double[n], plain = new double[n];
		for (int i = 0; i < n; i++)
		{
			Stat stat = Stat.valueOfXml((String) stats[2 * i]);
			slope[i] = slope(on, stat);
			plain[i] = on.calcStat(stat, 1000);
		}
		Skill s = skill(id, rank);
		check(s.getAbnormalTime() == seconds, s + " lasts " + s.getAbnormalTime());
		check(s.getMpConsume() + s.getMpInitialConsume() == mp, s + " costs " + (s.getMpConsume() + s.getMpInitialConsume()));
		for (int i = 0; i < (s.isDebuff() ? 400 : 1) && !on.isAffectedBySkill(id); i++) s.applyEffects(from, on);
		check(on.isAffectedBySkill(id), "applied " + s);
		for (int i = 0; i < n; i++)
		{
			Stat stat = Stat.valueOfXml((String) stats[2 * i]);
			if (stats[2 * i + 1] instanceof Integer more) close(on.calcStat(stat, 1000) - plain[i], more, s + " " + stat);
			else close(slope(on, stat) / slope[i], (double) stats[2 * i + 1], s + " " + stat);
		}
		clear(on);
	}

	private static void buffs(Player wc, Player ol, Player on)
	{
		double[] magic = { 1.1, 1.11, 1.13, 1.14, 1.16 }, attack = { 1.05, 1.06, 1.06, 1.07, 1.08 }, ward = { .9, .89, .87, .86, .84 }, armor = { .95, .94, .94, .93, .92 };
		int[] run = { 5, 6, 6, 7, 8 }, evasion = { -2, -2, -3, -3, -4 }, cost = { 90, 105, 120, 135, 150 };
		for (int n = 0; n < 5; n++)
			for (int id : new int[]{ BERSERK, RAGE })
				gives(id == RAGE ? ol : wc, on, id, n + 1, 1200, cost[n], "mAtk", magic[n], "pAtk", attack[n], "mDef", ward[n], "pDef", armor[n], "mAtkSpd", attack[n], "pAtkSpd", attack[n], "runSpd", run[n], "rEvas", evasion[n]);
		int[] third = { 5, 10, 15 };
		for (int n = 0; n < 3; n++)
		{
			gives(wc, on, SPIRIT, n + 1, 1200, new int[]{ 108, 144, 180 }[n], "defCritDamage", 1 - third[n] / 100., "debuffVuln", -5 * (n + 2), "cancelVuln", -10 * (n + 1));
			gives(ol, on, SHIELD, n + 1, 1200, new int[]{ 126, 168, 210 }[n], "defCritDamage", 1 - third[n] / 100., "pDef", 1 + third[n] / 100.);
		}
		gives(wc, on, ELEMENTS, 1, 1200, 180, "fireRes", 15, "waterRes", 15, "windRes", 15);
		// The same place as the stock one of the prophet: the stronger stays.
		skill(BERSERK, 5).applyEffects(wc, on);
		skill(1062, 1).applyEffects(wc, on);
		check(on.isAffectedBySkill(BERSERK) && !on.isAffectedBySkill(1062) && AiBuffs.covered(on, skill(1062, 1)), "one Berserker");
		clear(on);
		// One ultimate buff at a time.
		skill(MAGNUS, 1).applyEffects(wc, on);
		skill(LEGACY, 2).applyEffects(ol, on);
		check(on.isAffectedBySkill(LEGACY) && !on.isAffectedBySkill(MAGNUS), "one ultimate buff");
		clear(on);
		// Protections that exclude each other: the newer stays.
		int[][] pairs = { { SPIRIT, SHIELD }, { SHIELD, SPIRIT }, { EARTH_CHANT, SHIELD }, { SHIELD, EARTH_CHANT }, { SHIELD, EARTH }, { 1389, SHIELD }, { COUNTER, SPIRIT }, { SPIRIT, COUNTER }, { COUNTER, SHIELD } };
		for (int[] pair : pairs)
		{
			// The Prophet is not there when the group is built alone.
			if ((pair[0] == COUNTER || pair[1] == COUNTER) && SkillData.getInstance().getMaxLevel(COUNTER) == 0) continue;
			for (int id : pair) skill(id, 1).applyEffects(wc, on);
			check(on.isAffectedBySkill(pair[1]) && !on.isAffectedBySkill(pair[0]), pair[1] + " replaces " + pair[0]);
			clear(on);
		}
		skill(SPIRIT, 1).applyEffects(wc, on);
		skill(EARTH_CHANT, 1).applyEffects(wc, on);
		check(on.isAffectedBySkill(SPIRIT) && on.isAffectedBySkill(EARTH_CHANT), "Spirit and Earth Chant together");
		clear(on);
		System.out.println("ORCS buffs passed");
	}

	/** The skills changed in place and the ultimate buffs, by the lists of Lu4. */
	private static void numbers(Player wc, Player ol, Player on)
	{
		int[] cast = { 60, 75, 90, 105, 120, 135, 150 };
		double[] faster = { 1.15, 1.18, 1.2, 1.23, 1.25, 1.28, 1.3 };
		for (int n = 0; n < 7; n++)
		{
			gives(wc, on, FLAME_CHANT, n + 1, 1200, cast[n], "mAtkSpd", faster[n]);
			gives(ol, on, WISDOM, n + 1, 1200, cast[n], "mAtkSpd", faster[n]);
		}
		double[] might = { 1.04, 1.07, 1.1 }, shield = { 1.05, 1.1, 1.15 };
		for (int n = 0; n < 3; n++)
		{
			gives(wc, on, EAGLE, n + 1, 1200, new int[]{ 105, 130, 156 }[n], "accCombat", n + 2);
			gives(ol, on, VISION, n + 1, 1200, new int[]{ 123, 153, 183 }[n], "accCombat", n + 2);
			int group = new int[]{ 162, 184, 207 }[n], one = new int[]{ 54, 61, 69 }[n];
			gives(wc, on, WAR_CHANT, n + 1, 1200, group, "pAtk", might[n]);
			gives(wc, on, WAR, n + 1, 1200, one, "pAtk", might[n]);
			gives(wc, on, EARTH_CHANT, n + 1, 1200, group, "pDef", shield[n]);
			gives(wc, on, EARTH, n + 1, 1200, one, "pDef", shield[n]);
			check(skill(WAR, n + 1).getItemConsumeCount() == n + 1 && skill(EARTH, n + 1).getItemConsumeCount() == n + 1, "ore of the Motives");
		}
		for (int n = 0; n < 2; n++)
		{
			double low = n == 0 ? 1.03 : 1.05, speed = n == 0 ? 1.05 : 1.08, high = n == 0 ? 1.06 : 1.1;
			int resist = n == 0 ? -8 : -10;
			for (int id : new int[]{ VICTORY, MOTIVE })
			{
				gives(wc, on, id, n + 1, 1200, id == VICTORY ? 284 : 95, "accCombat", n + 2, "physicalSkillPower", low, "pAtk", low, "pDef", high, "pAtkSpd", speed, "critDmg", high,
					"mAtk", high, "mDef", high, "mAtkSpd", speed, "debuffVuln", resist, "runSpd", .9);
				check(skill(id, n + 1).getItemConsumeCount() == (n + 1) * (id == VICTORY ? 25 : 5), "ore " + id);
				double life = on.getMaxHp(), magic = on.calcStat(Stat.valueOfXml("mCritRate"), 10);
				on.setCurrentHp(life / 2);
				skill(id, n + 1).applyEffects(wc, on);
				near(on.getMaxHp() / life, 1.1 + .05 * n, .005, "life of " + id);
				check(on.getCurrentHp() > life * (.59 + .05 * n), "and heals it");
				close(on.calcStat(Stat.valueOfXml("mCritRate"), 10) - magic, 1 + .5 * n, "magic critical of " + id);
				clear(on);
				on.setCurrentHp(on.getMaxHp());
			}
			gives(ol, on, LEGACY, n + 1, 1200, 284, "maxHp", 1.1 + .05 * n, "physicalSkillPower", low, "pAtk", low, "pDef", high, "pAtkSpd", speed, "critRate", 1.1 + .05 * n, "mAtk", high, "mDef", high,
				"mAtkSpd", speed, "mCritPower", high, "debuffVuln", resist, "absorbDam", n + 2, "runSpd", .9);
			gives(ol, on, EMBLEM, n + 1, 1200, n == 0 ? 210 : 245, "debuffVuln", n == 0 ? -12 : -20, "cancelVuln", n == 0 ? -20 : -30);
			double[] weak = n == 0 ? new double[]{ .95, .9, .85 } : new double[]{ .9, .8, .7 };
			gives(ol, on, DESPAIR, n + 1, 15, n == 0 ? 95 : 107, "accCombat", -3 * (n + 1), "pAtk", weak[0], "mAtkSpd", weak[1], "runSpd", weak[1], "pAtkSpd", weak[2], "critRate", weak[2], "critDmg", weak[2], "mDef", weak[2]);
		}
		gives(ol, on, VICTORIES, 1, 1200, 284, "maxCp", 1.2, "maxMp", 1.2, "regCp", 1.2, "physicalSkillPower", 1.05, "pAtk", 1.05, "pDef", 1.1, "pAtkSpd", 1.08, "critRate", 1.15, "mAtk", 1.1, "mDef", 1.1,
			"mAtkSpd", 1.08, "mCritPower", 1.1, "debuffVuln", -10, "runSpd", .9);
		gives(wc, on, MAGNUS, 1, 1200, 287, "maxMp", 1.2, "mAtk", 1.15, "mDef", 1.15, "mAtkSpd", 1.08, "fireRes", 10, "waterRes", 10, "windRes", 10, "earthRes", 10, "debuffVuln", -20, "cancelVuln", -20);
		for (int body : new int[]{ PLATE, ROBE })
		{
			CombatArena.gear(on, body);
			double mana = on.calcStat(Stat.REGENERATE_MP_RATE, 10);
			skill(MAGNUS, 1).applyEffects(wc, on);
			close(on.calcStat(Stat.REGENERATE_MP_RATE, 10) - mana, body == ROBE ? 4 : 1.5, "mana of Magnus in " + body);
			clear(on);
		}
		check(skill(VICTORY, 2).getReuseDelay() == 300_000 && skill(LEGACY, 2).getReuseDelay() == 180_000 && skill(VICTORIES, 1).getReuseDelay() == 300_000 && skill(MAGNUS, 1).getReuseDelay() == 300_000, "reuse of the ultimate buffs");
		gives(ol, on, DISEASE, 1, 20, 105, "healEffect", .5);
		gives(ol, on, SUSPENSION, 1, 30, 65, "mReuse", 3., "pReuse", 3.);
		gives(ol, on, SCOURGE, 1, 30, 53, "regHp", 0.);
		System.out.println("ORCS numbers passed");
	}

	private static void armor(Player ol)
	{
		int rank = ol.getSkillLevel(253);
		check(rank > 0, "Heavy Armor Mastery");
		Skill mastery = ol.getKnownSkill(253);
		CombatArena.gear(ol, PLATE);
		double speed = slope(ol, Stat.MAGIC_ATTACK_SPEED), regen = slope(ol, Stat.REGENERATE_MP_RATE);
		ol.removeSkill(mastery, false);
		System.out.printf("ORCS heavy armour: casting x%.3f, mana x%.3f%n", speed / slope(ol, Stat.MAGIC_ATTACK_SPEED), regen / slope(ol, Stat.REGENERATE_MP_RATE));
		close(speed / slope(ol, Stat.MAGIC_ATTACK_SPEED), 1.8, "casting in heavy armour");
		close(regen / slope(ol, Stat.REGENERATE_MP_RATE), 1.2, "mana in heavy armour");
		ol.addSkill(mastery, false);
		CombatArena.gear(ol, ROBE);
	}

	/** Not every debuff lands at the first try. */
	private static void ail(Creature from, Creature on, int... ids)
	{
		for (int id : ids)
		{
			Skill s = skill(id, SkillData.getInstance().getMaxLevel(id));
			for (int i = 0; i < 400 && !on.isAffectedBySkill(id); i++) s.applyEffects(from, on);
			check(on.isAffectedBySkill(id), "ailment " + id);
		}
	}

	private static void rituals(Player wc, Player ol, Player ally, Player foe) throws Exception
	{
		// Clearance: the newest for sure, the first rank not more.
		ail(foe, ally, SLOW, WEAK, SLEEP);
		skill(CLEARANCE, 1).activateSkill(wc, List.of(ally));
		check(!ally.isAffectedBySkill(SLEEP) && ally.isAffectedBySkill(SLOW) && ally.isAffectedBySkill(WEAK), "Clearance takes the newest one");
		int removed = 0;
		for (int i = 0; i < 100; i++)
		{
			clear(ally);
			ail(foe, ally, SLOW, WEAK);
			skill(CLEARANCE, 3).activateSkill(wc, List.of(ally));
			check(!ally.isAffectedBySkill(WEAK), "the newest one always");
			if (!ally.isAffectedBySkill(SLOW)) removed++;
		}
		check(removed > 25 && removed < 75, "the second one with a half: " + removed);
		clear(ally);
		ail(foe, ally, SLEEP);
		skill(1062, 1).applyEffects(wc, ally);
		cast(wc, ally, CLEARANCE);
		await(() -> !ally.isAffectedBySkill(SLEEP), "Clearance as a cast");
		check(ally.isAffectedBySkill(1062), "buffs stay");
		clear(ally);
		// Self-Sacrifice: all of them move with the rest of their time.
		clear(wc);
		ail(foe, ally, SLOW, WEAK);
		ally.getEffectList().getBuffInfoBySkillId(SLOW).setAbnormalTime(17);
		double slow = slope(ally, Stat.MOVE_SPEED);
		skill(SACRIFICE, 1).activateSkill(wc, List.of(ally));
		check(ally.getEffectList().getDebuffs().isEmpty() && wc.isAffectedBySkill(SLOW) && wc.isAffectedBySkill(WEAK), "the ailments moved");
		check(Math.abs(wc.getEffectList().getBuffInfoBySkillId(SLOW).getTime() - 17) <= 1, "with the rest of their time " + wc.getEffectList().getBuffInfoBySkillId(SLOW).getTime());
		check(slope(wc, Stat.MOVE_SPEED) < slope(ally, Stat.MOVE_SPEED) && slow < slope(ally, Stat.MOVE_SPEED), "and with their effect");
		skill(SACRIFICE, 1).activateSkill(wc, List.of(wc));
		check(wc.isAffectedBySkill(SLOW), "nothing to take from himself");
		clear(wc);

		// Life Impact only over a heal over time.
		Skill impact = ol.getKnownSkill(IMPACT);
		ally.setCurrentHp(ally.getMaxHp() * .3);
		check(!impact.checkCondition(ol, ally, false), "no heal over time - no Life Impact");
		skill(1229, 1).applyEffects(wc, ally);
		check(impact.checkCondition(ol, ally, false), "over Chant of Life");
		double before = ally.getCurrentHp();
		impact.activateSkill(ol, List.of(ally));
		double healed = (ally.getCurrentHp() - before) / ally.getMaxHp();
		check(healed > .29 && healed < .35, "30% of the life: " + healed);
		clear(ally);
		ally.setCurrentHp(ally.getMaxHp());

		// The barrier takes what it holds, then lets the rest through.
		Skill preserve = wc.getKnownSkill(PRESERVE);
		double life = wc.getMaxHp();
		cast(wc, ally, PRESERVE);
		check(ally.isAffectedBySkill(PRESERVE), "Preserve");
		near(life - wc.getCurrentHp(), 1250, .1, "a quarter of the barrier is paid in HP");
		int left = wc.getSkillRemainingReuseTime(preserve.getReuseHashCode()) > 0 ? (int) wc.getSkillRemainingReuseTime(preserve.getReuseHashCode()) : 0;
		check(left > 17_000 && left <= 20_000, "20 seconds whatever the casting speed: " + left);
		ally.setCurrentHpMp(ally.getMaxHp(), ally.getMaxMp());
		ally.setCurrentCp(0);
		double full = ally.getCurrentHp();
		ally.reduceCurrentHp(4000, foe, null);
		check(ally.getCurrentHp() >= full - 1, "4000 of 5000 held, lost " + (full - ally.getCurrentHp()));
		ally.reduceCurrentHp(1300, foe, null);
		near(full - ally.getCurrentHp(), 300, .1, "the rest gets through");
		close(AiOrcs.manaDamage(ally), .5, "half of the burnt mana");
		int fast = Formulas.calcAtkSpd(ally, skill(1230, 1), 4000);
		clear(ally);
		near(fast / (double) Formulas.calcAtkSpd(ally, skill(1230, 1), 4000), .85, .01, "casts 15% faster");
		skill(PRESERVE, 1).applyEffects(wc, ally);
		full = ally.getCurrentHp();
		ally.reduceCurrentHp(1000, foe, null);
		check(ally.getCurrentHp() >= full - 1, "a new barrier is full");
		clear(ally);
		ally.setCurrentHp(ally.getMaxHp());
		System.out.println("ORCS rituals passed");
	}

	private static void protections(Player wc, Player ol, Player ally, Player foe)
	{
		// Chant of Revenge: 10, 15, 20% of any damage, nothing for the same one for ten minutes.
		foe.setCurrentCp(0);
		for (int rank = 1; rank <= 3; rank++)
		{
			clear(ally);
			skill(REVENGE, rank).activateSkill(wc, List.of(ally));
			check(ally.isAffectedBySkill(REVENGE) && ally.isAffectedBySkill(AVENGED), "Revenge and its block");
			ally.setCurrentHp(ally.getMaxHp());
			ally.setCurrentCp(0);
			foe.setCurrentHp(foe.getMaxHp());
			double before = foe.getCurrentHp();
			ally.reduceCurrentHp(400, foe, skill(1230, 1));
			near(before - foe.getCurrentHp(), 400 * REFLECTED[rank - 1] / 100., .1, "returned at rank " + rank);
		}
		ally.getEffectList().stopSkillEffects(org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType.REMOVED, REVENGE);
		skill(REVENGE, 3).activateSkill(wc, List.of(ally));
		check(!ally.isAffectedBySkill(REVENGE), "not twice in ten minutes");
		check(ally.getEffectList().getBuffInfoBySkillId(AVENGED).getAbnormalTime() == 600, "ten minutes");
		check(skill(REVENGE, 1).getAbnormalTime() == 20 && skill(REVENGE, 1).isStaticReuse() && skill(REVENGE, 1).getReuseDelay() == 600_000, "20 seconds in ten minutes");
		clear(ally);
		for (int rank = 1; rank <= 2; rank++)
		{
			clear(ally);
			skill(INVINCIBLE, rank).activateSkill(ol, List.of(ally));
			check(ally.isInvul() && ally.getEffectList().getBuffInfoBySkillId(SCORCHED).getAbnormalTime() == 605 + 5 * rank, "Flames of Invincibility " + rank);
			System.out.println("ORCS flames " + skill(INVINCIBLE, rank).getAbnormalTime() + " s");
		}
		ally.getEffectList().stopSkillEffects(org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType.REMOVED, INVINCIBLE);
		skill(INVINCIBLE, 2).activateSkill(ol, List.of(ally));
		check(!ally.isInvul(), "not invincible twice in ten minutes");
		clear(ally);
		System.out.println("ORCS protections passed");
	}

	private static void triggers(Player wc, Player ol, List<Player> group)
	{
		Player ally = group.getLast();
		Monster target = mob(wc, MOB, 60);
		int[][] hits = { { FURIOUS, 0, 0 }, { FURIOUS, 1, 0 }, { FURIOUS, 2, 1244 }, { FURIOUS, 2, 1102 }, { MYSTICAL, 2, 1256 }, { MYSTICAL, 2, ONSLAUGHT }, { MYSTICAL, 2, BLOCKADE }, { MYSTICAL, 2, CURSE } };
		for (int[] hit : hits)
		{
			Player p = hit[0] == FURIOUS ? wc : ol;
			int seen = 0;
			for (int i = 0; i < 1000; i++)
			{
				if (hit[1] < 2) EventDispatcher.getInstance().notifyEvent(new OnCreatureDamageDealt(p, target, 100, null, hit[1] == 1, false), p);
				else
				{
					var use = new OnCreatureSkillUse();
					use.setCaster(p);
					use.setSkill(skill(hit[2], 1));
					use.setTarget(target);
					use.setTargets(List.of(target));
					EventDispatcher.getInstance().notifyEvent(use, p);
				}
				if (!p.isAffectedBySkill(hit[0])) continue;
				seen++;
				check(ally.isAffectedBySkill(hit[0]), "the whole party");
				for (Player m : group) clear(m);
			}
			check(seen > 110 && seen < 195, hit[0] + " by " + hit[1] + "/" + hit[2] + ": " + seen + " of 1000");
		}
		double[] speed = { 1.15, 1.2, 1.25, 1.3 }, magic = { 1.08, 1.1, 1.12, 1.15 }, mana = { .94, .92, .9, .88 };
		for (int n = 0; n < 4; n++)
		{
			gives(wc, ally, FURIOUS, n + 1, 10, 0, "pAtkSpd", speed[n]);
			gives(ol, ally, MYSTICAL, n + 1, 10, 0, "mAtk", magic[n], "physicalMpConsumeRate", mana[n], "magicalMpConsumeRate", mana[n], "danceMpConsumeRate", mana[n]);
		}
		target.deleteMe();
		System.out.println("ORCS furies passed");
	}

	private static List<Monster> crowd(Player near, int n, int from, int step)
	{
		List<Monster> mobs = new ArrayList<>();
		for (int i = 0; i < n; i++) mobs.add(mob(near, MOB, from + i * step));
		MOBS.addAll(mobs);
		return mobs;
	}

	private static double drop(Creature c) throws Exception
	{
		c.setCurrentHp(c.getMaxHp() - 1000);
		double[] last = { c.getCurrentHp(), 0 };
		await(() -> {
			if (last[1] > 1) return true;
			double now = c.getCurrentHp();
			last[1] = last[0] - now;
			last[0] = now;
			return last[1] > 1;
		}, "burning");
		return last[1];
	}

	private static void curses(Player ol) throws Exception
	{
		List<Monster> mobs = crowd(ol, 26, 20, 5);
		for (int id : new int[]{ BLOCKADE, DESPAIR, DISEASE, SCOURGE, SUSPENSION })
		{
			Skill s = id == SCOURGE || id == SUSPENSION ? skill(id, 1) : ol.getKnownSkill(id);
			int low = 99, high = 0;
			for (int i = 0; i < 300; i++)
			{
				List<WorldObject> hit = s.getTargetList(ol);
				low = Math.min(low, hit.size());
				high = Math.max(high, hit.size());
				check(hit.stream().allMatch(o -> ol.calculateDistance3D(o) <= 20 + 5 * hit.size() + 30), "the nearest ones");
			}
			System.out.println("ORCS " + s.getName() + " takes " + low + "-" + high);
			check(low >= (id == BLOCKADE ? 6 : 8) && high == (id == BLOCKADE ? 18 : 20), s.getName() + " limit " + low + "-" + high);
		}
		Monster first = mobs.getFirst();
		int muted = 0, tries = 300;
		Skill blockade = ol.getKnownSkill(BLOCKADE);
		for (int i = 0; i < tries; i++)
		{
			clear(first);
			first.setCurrentHp(first.getMaxHp());
			blockade.activateSkill(ol, List.of(first));
			if (first.isPhysicalAttackMuted()) muted++;
		}
		check(first.getCurrentHp() < first.getMaxHp() && muted > tries / 8, "Blockade hits and stops the blows: " + muted);
		System.out.println("ORCS Blockade lands " + muted + " of " + tries);
		clear(first);
		first.setCurrentHp(first.getMaxHp());
		for (Monster m : mobs) m.setCurrentHp(m.getMaxHp());
		// Onslaught: a blow and the burn, 90 a second at the third rank.
		Skill onslaught = ol.getKnownSkill(ONSLAUGHT);
		for (int i = 0; i < 50 && !first.isAffectedBySkill(ONSLAUGHT); i++)
		{
			first.setCurrentHp(first.getMaxHp());
			onslaught.activateSkill(ol, List.of(first));
		}
		check(first.isAffectedBySkill(ONSLAUGHT) && first.getCurrentHp() < first.getMaxHp(), "Onslaught");
		// It ticks every 5 x 666 ms.
		double tick = drop(first);
		drop(first);
		System.out.printf("ORCS burn %.0f at once%n", tick);
		near(tick, 90 * 3.33, .05, "the burn");
		for (Monster m : mobs) m.deleteMe();

		// The chain of the Curse: near ones, not the lone one behind a gap; one of the known seals on each.
		mobs = crowd(ol, 5, 100, 40);
		Monster lone = mob(ol, MOB, 480);
		ol.setTarget(mobs.getFirst());
		Skill curse = ol.getKnownSkill(CURSE);
		List<WorldObject> chain = curse.getTargetList(ol);
		check(chain.size() == 5 && chain.containsAll(mobs) && !chain.contains(lone), "the chain " + chain.size());
		Map<Integer, Integer> seals = new HashMap<>();
		for (int i = 0; i < 60; i++)
		{
			for (Monster m : mobs)
			{
				clear(m);
				m.setCurrentHp(m.getMaxHp());
			}
			curse.activateSkill(ol, chain);
			for (Monster m : mobs)
			{
				check(m.getCurrentHp() < m.getMaxHp() || m.isDead(), "each of them is hit");
				check(m.getEffectList().getDebuffs().size() <= 1, "one seal");
				for (BuffInfo on : m.getEffectList().getDebuffs()) seals.merge(on.getSkill().getId(), 1, Integer::sum);
			}
		}
		System.out.println("ORCS seals of the Curse " + seals);
		check(seals.size() >= 5 && seals.keySet().stream().allMatch(id -> ol.getKnownSkill(id) != null), "random known seals " + seals);
		for (Monster m : mobs) m.deleteMe();
		lone.deleteMe();
		System.out.println("ORCS curses passed");
	}

	private static void peace(Player p)
	{
		p.abortAttack();
		p.setTarget(null);
		p.getAI().setIntentionIdle();
		AttackStanceTaskManager.getInstance().removeAttackStanceTask(p);
		p.getAI().clientStopAutoAttack();
		p.getAI().setAutoAttacking(false);
	}

	private static void bonds(Player wc, Player ol, List<Player> group) throws Exception
	{
		for (Player m : group) clear(m);
		Skill any = skill(1249, 1);
		double with = ol.getStat().getMpConsume(any);
		Skill unity = ol.getKnownSkill(UNITY);
		ol.removeSkill(unity, false);
		near(with, ol.getStat().getMpConsume(any) * (1 - UNITY_CUT[group.size() - 2] / 100.), .02, "Unity of " + group.size());
		ol.addSkill(unity, false);
		check(AiOrcs.unity(wc, any) == 1 && AiOrcs.unity(ol, skill(271, 1)) == 1, "only the Overlord, not the dances");
		skill(SPIRIT, 3).applyEffects(wc, ol);
		skill(ELEMENTS, 1).applyEffects(wc, ol);
		skill(BERSERK, 5).applyEffects(wc, ol);
		Player leader = ol.getParty().getLeader();
		check(leader != wc, "somebody else leads");
		var party = wc.getParty();
		// Gate Chant: a party near the caster, a fight for him, nothing for five minutes after joining.
		Player far = group.getLast();
		far.teleToLocation(far.getX() + 900, far.getY(), far.getZ());
		far.onTeleported();
		check(wc.calculateDistance3D(far) > 600, "far away");
		for (Player m : group) peace(m);
		// The hall of the arena forbids the summons.
		for (Player m : group) while (m.isInsideZone(ZoneId.NO_SUMMON_FRIEND)) m.setInsideZone(ZoneId.NO_SUMMON_FRIEND, false);
		skill(GATE, 2).activateSkill(wc, List.of(wc));
		await(() -> wc.calculateDistance3D(far) < 300, "called");
		for (Player m : group) if (m.isTeleporting()) m.onTeleported();
		check(AttackStanceTaskManager.getInstance().hasAttackStanceTask(wc), "the caster is in a fight");
		peace(wc);
		Skill gate = wc.getKnownSkill(GATE);
		wc.removeTimeStamp(gate);
		wc.enableSkill(gate);
		wc.leaveParty();
		check(!ol.isAffectedBySkill(SPIRIT) && !ol.isAffectedBySkill(ELEMENTS) && ol.isAffectedBySkill(BERSERK), "the party buffs leave with their Warcryer");
		wc.joinParty(party);
		long wait = wc.getSkillRemainingReuseTime(gate.getReuseHashCode());
		check(wait > 295_000 && wait <= 300_000 && wc.isSkillDisabled(gate), "five minutes after joining " + wait);
		skill(SPIRIT, 3).applyEffects(wc, ol);
		for (Player m : group) clear(m);
		System.out.println("ORCS party passed");
	}

	/** With the life of the most wounded one and those under attack, as AiBattle fills it. */
	private static AiBattle battle(List<Player> group, List<Monster> mobs, Monster focus)
	{
		AiBattle battle = SpoilerChecks.battle(group, mobs, focus);
		int lowest = group.stream().mapToInt(Player::getCurrentHpPercent).min().orElse(100);
		Map<Player, Integer> pressure = new HashMap<>();
		for (Monster m : mobs) if (m.getTarget() instanceof Player victim) pressure.merge(victim, 1, Integer::sum);
		battle.view = new AiBattle.View(group, mobs, focus, false, false, false, lowest, pressure, AiBattleRules.Tactic.FOCUS, System.currentTimeMillis());
		return battle;
	}

	private static int id(AiBuffs.Cast cast)
	{
		return cast == null ? 0 : cast.skill().getId();
	}

	private static void ready(Player... all)
	{
		for (Player p : all)
		{
			for (Skill s : p.getAllSkills())
			{
				p.removeTimeStamp(s);
				p.enableSkill(s);
			}
			clear(p);
			p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
		}
	}

	private static void decisions(Player wc, Player ol, List<Player> group)
	{
		AiOrcs orcs = new AiOrcs();
		long now = System.currentTimeMillis();
		Player tank = group.stream().filter(AiGroup::isTank).findFirst().orElseThrow(), ally = group.getLast();
		for (Player p : List.of(wc, ol)) for (int item : new int[]{ SYMBOL, SUMMON }) p.addItem(ItemProcessType.NONE, item, 10, null, false);
		ready(group.toArray(Player[]::new));
		List<Monster> mobs = crowd(ol, 5, 60, 20);
		Monster focus = mobs.getFirst();
		for (Monster m : mobs) m.setTarget(tank);
		IntSupplier wcFirst = () -> id(orcs.choose(battle(group, mobs, focus), wc, now)), olFirst = () -> id(orcs.choose(battle(group, mobs, focus), ol, now));
		var calm = battle(group, mobs.subList(0, 2), focus);
		check(id(orcs.choose(calm, ol, now)) == 0 && id(orcs.choose(calm, wc, now)) == 0, "nothing for a small fight");
		check(id(orcs.choose(battle(group, mobs.subList(0, 3), focus), ol, now)) == 0, "nothing over monsters that do not fight");
		check(olFirst.getAsInt() == DESPAIR, "Seal of Despair at the start: " + olFirst.getAsInt());
		ol.disableSkill(ol.getKnownSkill(DESPAIR), 60_000);
		check(olFirst.getAsInt() == ONSLAUGHT, "then Onslaught: " + olFirst.getAsInt());
		ally.setCurrentHp(ally.getMaxHp() * .5);
		check(olFirst.getAsInt() == BLOCKADE, "Seal of Blockade for a hurt party: " + olFirst.getAsInt());
		ally.setCurrentHp(ally.getMaxHp());
		ol.disableSkill(ol.getKnownSkill(ONSLAUGHT), 60_000);
		check(olFirst.getAsInt() == CURSE, "the Curse between them: " + olFirst.getAsInt());
		ol.setCurrentMp(ol.getMaxMp() * .3);
		check(olFirst.getAsInt() == 0, "the mana for the buffs is kept");
		check(wcFirst.getAsInt() == REVENGE, "Chant of Revenge for a tank among many: " + wcFirst.getAsInt());
		skill(AVENGED, 1).applyEffects(wc, tank);
		check(wcFirst.getAsInt() == 1244, "not for the one who had it lately: " + wcFirst.getAsInt());
		clear(tank);
		wc.disableSkill(wc.getKnownSkill(REVENGE), 60_000);
		check(wcFirst.getAsInt() == 1244, "Freezing Flame for Great Fury: " + wcFirst.getAsInt());
		skill(FURIOUS, 4).applyEffects(wc, wc);
		check(wcFirst.getAsInt() == 0, "Great Fury is already there");

		ready(group.toArray(Player[]::new));
		check(orcs.rescue(battle(group, mobs, focus), wc, now) == null, "nobody to rescue");
		ally.setCurrentHp(ally.getMaxHp() * .4);
		check(id(orcs.rescue(battle(group, mobs, focus), wc, now)) != IMPACT, "no Life Impact without a heal over time");
		skill(1229, 1).applyEffects(wc, ally);
		var saved = orcs.rescue(battle(group, mobs, focus), wc, now);
		check(id(saved) == IMPACT && saved.target() == ally, "Life Impact");
		check(orcs.rescue(battle(group, List.of(), null), wc, now) == null, "nothing without a fight");
		clear(ally);
		ally.setCurrentHp(ally.getMaxHp());
		tank.setCurrentHp(tank.getMaxHp() * .5);
		var hunted = battle(group, mobs, focus);
		check(id(orcs.rescue(hunted, wc, now)) == PRESERVE && id(AiFamily.next(hunted, wc, now, true)) == PRESERVE, "Preserve for the one under attack");
		check(AiBattle.claimBuff(wc, orcs.rescue(hunted, wc, now), now) && !AiBattle.claimBuff(ol, orcs.rescue(hunted, ol, now), now), "only one of the two casts it");
		wc.setCurrentHp(wc.getMaxHp() * .56);
		check(id(orcs.rescue(hunted, wc, now)) != PRESERVE, "not at the price of his own life");
		wc.setCurrentHp(wc.getMaxHp());
		skill(PRESERVE, 8).applyEffects(ol, tank);
		check(orcs.rescue(battle(group, mobs, focus), wc, now) == null, "one barrier is enough");
		// Flames of Invincibility: three of them are dying.
		List<Player> dying = List.of(tank, ally, wc);
		for (int i = 0; i < 3; i++)
		{
			dying.get(i).setCurrentHp(dying.get(i).getMaxHp() * .3);
			mobs.get(i).setTarget(dying.get(i));
		}
		check(id(orcs.rescue(battle(group, mobs, focus), ol, now)) == INVINCIBLE, "Flames of Invincibility for a dying party");
		skill(SCORCHED, 2).applyEffects(ol, ally);
		check(id(orcs.rescue(battle(group, mobs, focus), ol, now)) != INVINCIBLE, "not for those who had it lately");
		for (Player p : dying)
		{
			clear(p);
			p.setCurrentHp(p.getMaxHp());
		}
		for (Monster m : mobs) m.setTarget(tank);
		clear(tank);
		tank.setCurrentHp(tank.getMaxHp());
		ail(ol, ally, WEAK);
		check(orcs.rescue(battle(group, mobs, focus), wc, now) == null, "a single weak ailment stays");
		ail(ol, ally, SLOW);
		check(id(orcs.rescue(battle(group, mobs, focus), wc, now)) == CLEARANCE, "two ailments go");
		wc.disableSkill(wc.getKnownSkill(CLEARANCE), 60_000);
		check(orcs.rescue(battle(group, mobs, focus), wc, now) == null, "no sacrifice for a fighter");
		clear(ally);
		ail(ol, tank, SLEEP);
		check(id(orcs.rescue(battle(group, mobs, focus), wc, now)) == SACRIFICE, "but for the tank");
		ail(ol, wc, SLOW);
		check(orcs.rescue(battle(group, mobs, focus), wc, now) == null, "not when he is ailing himself");
		for (Monster m : mobs) m.deleteMe();

		// Between the fights: once for everybody, not over the protection of another one.
		ready(group.toArray(Player[]::new));
		for (Player m : group) peace(m);
		System.out.println("ORCS decisions passed");
	}

	private static void resting(Player wc, Player ol, List<Player> group) throws Exception
	{
		AiOrcs orcs = new AiOrcs();
		for (Player p : group)
		{
			p.abortAttack();
			p.abortCast();
			p.setTarget(null);
		}
		for (int id : new int[]{ SPIRIT, ELEMENTS })
		{
			await(() -> AiBattleSkills.ready(wc) && !wc.isInCombat(), "at rest");
			orcs.rest(wc);
			await(() -> group.stream().allMatch(m -> m.isAffectedBySkill(id)), "for everybody " + id);
			wc.setCurrentMp(wc.getMaxMp());
		}
		await(() -> AiBattleSkills.ready(wc), "free");
		orcs.rest(wc);
		orcs.rest(ol);
		check(!wc.isCastingNow() && !ol.isCastingNow(), "once is enough, and the Shield does not push the Spirit out");
		for (Player m : group) clear(m);
		orcs.rest(ol);
		await(() -> group.stream().allMatch(m -> m.isAffectedBySkill(SHIELD)), "the Shield of an Overlord");
		System.out.println("ORCS rest passed");
	}

	private interface Part
	{
		void run() throws Exception;
	}

	private static final List<Monster> MOBS = new ArrayList<>();
	private static int failed;

	/** The parts do not depend on each other: one start of the server shows all that is wrong. */
	private static void part(Part part)
	{
		try
		{
			part.run();
		}
		catch (Exception | AssertionError error)
		{
			error.printStackTrace();
			failed++;
		}
		for (Monster m : MOBS) m.deleteMe();
		MOBS.clear();
	}

	public static void main(String[] args)
	{
		try
		{
			if (!Files.isRegularFile(Path.of(".combat-arena"))) throw new IllegalStateException("Use arena.py --family orcs");
			new GameServer();
			if (PlayerConfig.SKILL_DURATION_LIST.remove(REVENGE) != null)
			{
				System.out.println("ORCS WARNING: SkillDurationList of Player.ini still gives Chant of Revenge 20 minutes, see tools/orcs/README.md");
				SkillData.getInstance().reload();
			}
			trees();
			var young = party(40, 1, 52, 51);
			ranks(young.getFirst(), young.getLast());
			var group = party(78, 2, 5, 116, 115, 9);
			Player wc = group.get(1), ol = group.get(2), ally = group.getLast();
			Player foe = young.getFirst();
			part(() -> buffs(wc, ol, ally));
			part(() -> numbers(wc, ol, ally));
			part(() -> armor(ol));
			part(() -> rituals(wc, ol, ally, foe));
			part(() -> protections(wc, ol, ally, foe));
			part(() -> triggers(wc, ol, group));
			part(() -> curses(ol));
			part(() -> bonds(wc, ol, group));
			part(() -> decisions(wc, ol, group));
			part(() -> resting(wc, ol, group));
			if (failed > 0) throw new AssertionError(failed + " parts failed");
			System.out.println("ORCS CHECKS PASSED");
			Runtime.getRuntime().halt(0);
		}
		catch (Throwable error)
		{
			error.printStackTrace();
			Runtime.getRuntime().halt(2);
		}
	}
}
