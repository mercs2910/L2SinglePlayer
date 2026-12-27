package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiHealersData.*;
import static org.l2jmobius.gameserver.aibots.CombinedChecks.*;
import static org.l2jmobius.gameserver.aibots.SpoilerChecks.await;
import static org.l2jmobius.gameserver.aibots.SpoilerChecks.cast;
import static org.l2jmobius.gameserver.aibots.SpoilerChecks.mob;
import static org.l2jmobius.gameserver.aibots.SpoilerChecks.near;
import static org.l2jmobius.gameserver.aibots.SpoilerChecks.slope;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.enums.ShotType;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.targets.TargetType;
import org.l2jmobius.gameserver.mechanics.stats.Stat;
import org.l2jmobius.gameserver.mechanics.stats.TraitType;
import org.l2jmobius.gameserver.taskmanagers.AttackStanceTaskManager;

/** Only runs from arena.py --family healers: skill trees, what each skill does, and when a companion uses it. */
public final class HealersChecks
{
	/** Hot Springs Atrox (76). */
	private static final int MOB = 21321;
	private static final int BP = 16, EE = 30, SE = 43, ORE = 3031, HOLY_WATER = 8874, SYMBOL = 8876, NOBLESSE = 1323, HEAL = 1015, WEAKNESS = 1164, POISON = 1168, ANCHOR = 1170,
		SLEEP = 1069, RECHARGE = 1013, FIRE = 1191, AQUA = 1182, WIND = 1189, HOLY = 1392, DARK = 1393, WILD = 1303, PRAYER = 1307, ARCANE_WARD = 1354, WATER = 1355, CLARITY = 1397;
	private static final int[] TWICE = {40, 42, 44, 46, 48, 50, 52, 54, 56, 58, 60, 62, 64, 66, 68, 70, 72, 74};
	private static final Map<Integer, Map<Integer, int[]>> RANKS = new HashMap<>();
	static
	{
		int[] light = new int[19], wave = new int[11], late = {58, 62, 68, 74};
		light[0] = 40;
		System.arraycopy(TWICE, 0, light, 1, 18);
		System.arraycopy(TWICE, 7, wave, 0, 11);
		for (int job : new int[]{BP, EE, SE})
		{
			Map<Integer, int[]> own = new HashMap<>();
			own.put(LIGHT, light);
			own.put(ENLIGHT, new int[]{75});
			if (job != SE) own.put(CIRCLET, new int[]{65, 67, 69, 71, 73, 75});
			if (job != SE) own.put(DIVINE_WARD, new int[]{72});
			if (job != BP)
			{
				own.put(GAIN, new int[]{52, 64, 74});
				own.put(WILD, new int[]{52, 64, 75});
				own.put(INVOCATION, new int[]{56, 60, 64, 68, 72});
				own.put(MASS_RECHARGE, new int[]{62, 68, 74});
				own.put(ARCANE_WARD, new int[]{62, 73});
			}
			RANKS.put(job, own);
		}
		var bishop = RANKS.get(BP);
		bishop.put(DIVINE, new int[]{58, 66, 74});
		bishop.put(BALANCE, new int[]{70});
		bishop.put(PRAYER, new int[]{62, 68, 74});
		bishop.put(CLEANSE, new int[]{52, 65, 75});
		bishop.put(SALVATION, new int[]{68});
		bishop.put(MIRACLE, new int[]{62});
		bishop.put(FIELD, new int[]{72});
		bishop.put(CELESTIAL, new int[]{64});
		var elder = RANKS.get(EE);
		elder.put(CLARITY, new int[]{44, 52, 58, 64, 70});
		elder.put(MASS_VITALIZE, new int[]{73});
		elder.put(REPLENISH, new int[]{46, 52, 58, 64, 70});
		elder.put(BLESSING, new int[]{60, 70, 75});
		elder.put(LAPSE, new int[]{40, 50, 60, 70, 75});
		elder.put(WATER, new int[]{70, 75});
		elder.put(REVELATION, new int[]{70, 75});
		elder.put(AQUA, new int[]{58, 62, 66, 70});
		elder.put(DARK, late);
		var dark = RANKS.get(SE);
		dark.put(CLARITY, new int[]{44, 52, 58});
		dark.put(BLOOD, new int[]{40, 46, 52, 58, 64, 70, 74});
		dark.put(VAMPIRE, new int[]{60, 70, 75});
		dark.put(STIGMA, new int[]{40, 44, 48, 52, 58, 64, 70, 74});
		dark.put(SACRIFICE, new int[]{56, 66, 75});
		dark.put(MASS_PURIFY, new int[]{73});
		dark.put(THORN, new int[]{68, 74});
		dark.put(HOLY, late);
	}

	private static int[] levels(int job, int id)
	{
		return SkillTreeData.getInstance().getCompleteClassSkillTree(PlayerClass.getPlayerClass(job)).values().stream().filter(s -> s.getSkillId() == id)
			.sorted((a, b) -> a.getSkillLevel() - b.getSkillLevel()).mapToInt(s -> s.getGetLevel()).toArray();
	}

	private static void trees()
	{
		RANKS.forEach((job, own) -> own.forEach((id, at) -> {
			tree(job, id, at);
			tree(job == BP ? 97 : job == EE ? 105 : 112, id, at);
		}));
		// Of the profession before, or of the stock tree.
		check(levels(BP, FIRE).length >= 1 && levels(SE, WIND).length == 4 && levels(SE, WIND)[3] == 52, "Resist Fire and Resist Wind");
		for (int job : new int[]{16, 97, 30, 105, 43, 112, 15, 29, 42})
			for (int gone : new int[]{1028, BLOOD_HEAL}) tree(job, gone);
		for (PlayerClass job : PlayerClass.values())
			if (!List.of(16, 97, 30, 105, 43, 112).contains(job.getId()))
				check(SkillTreeData.getInstance().getCompleteClassSkillTree(job).values().stream().noneMatch(s -> s.getSkillId() >= LIGHT && s.getSkillId() <= THORN), job + " knows the healers");
		for (int[] kept : new int[][]{{16, 1218}, {97, 1360}, {30, 1013}, {105, 1359}, {43, 1206}, {112, 1358}, {43, 1268}, {30, REST}, {43, REST}})
			check(levels(kept[0], kept[1]).length > 0, "lost " + kept[1] + " of " + kept[0]);
		System.out.println("HEALERS trees passed");
	}

	private static void ranks(Player p)
	{
		int job = p.getPlayerClass().getId();
		for (int level : new int[]{40, 46, 52, 56, 58, 60, 62, 64, 66, 68, 70, 72, 73, 74, 75})
		{
			if (level > p.getLevel()) advance(p, level);
			RANKS.get(job).forEach((id, own) -> {
				int known = 0;
				for (int need : own) if (need <= level) known++;
				check(p.getSkillLevel(id) == known, job + " at " + level + " skill " + id + " rank " + p.getSkillLevel(id) + " of " + known);
			});
		}
		check(p.getKnownSkill(1028) == null && !SkillTreeData.getInstance().isSkillAllowed(p, skill(1028, 1)), "Might of Heaven is gone");
		var auto = AiTactics.autoSkills(p);
		check(auto.contains(LIGHT) && auto.stream().noneMatch(id -> id == WAVE || id == CIRCLET || id == THORN || id == STIGMA), "the rotation " + auto);
		System.out.println("HEALERS ranks of " + job + " passed, rotation " + auto);
	}

	private static double give(Player from, Creature to, int id, int rank)
	{
		skill(id, rank).applyEffects(from, to);
		return to.getEffectList().getBuffInfoBySkillId(id) == null ? 0 : to.getEffectList().getBuffInfoBySkillId(id).getAbnormalTime();
	}

	private static void buffs(Player p, Player m)
	{
		Map<Integer, Stat> own = Map.of(FIRE, Stat.FIRE_RES, AQUA, Stat.WATER_RES, WIND, Stat.WIND_RES, HOLY, Stat.HOLY_RES, DARK, Stat.DARK_RES);
		int[] more = {8, 12, 16, 20}, less = {2, 3, 4, 5};
		clear(m);
		Map<Stat, Double> bare = new HashMap<>();
		List<Stat> four = List.of(Stat.FIRE_RES, Stat.WATER_RES, Stat.WIND_RES, Stat.EARTH_RES);
		for (Stat s : List.of(Stat.FIRE_RES, Stat.WATER_RES, Stat.WIND_RES, Stat.EARTH_RES, Stat.HOLY_RES, Stat.DARK_RES)) bare.put(s, m.calcStat(s, 0));
		own.forEach((id, stat) -> {
			for (int n = 0; n < 4; n++)
			{
				clear(m);
				check(give(p, m, id, n + 1) == 1200, "20 minutes of " + id);
				close(m.calcStat(stat, 0), bare.get(stat) + more[n], "resistance " + id);
				for (Stat other : four)
					if (other != stat) close(m.calcStat(other, 0), bare.get(other) - (four.contains(stat) ? less[n] : 0), id + " and " + other);
			}
		});
		for (int[] pair : new int[][]{{FIRE, AQUA}, {AQUA, FIRE}, {HOLY, DARK}, {DARK, HOLY}})
		{
			clear(m);
			give(p, m, pair[0], 4);
			give(p, m, pair[1], 4);
			check(!m.isAffectedBySkill(pair[0]) && m.isAffectedBySkill(pair[1]), "one of the pair " + pair[0] + "/" + pair[1]);
		}
		clear(m);
		give(p, m, FIRE, 4);
		give(p, m, WIND, 4);
		check(m.isAffectedBySkill(FIRE) && m.isAffectedBySkill(WIND), "fire beside wind");
		check(skill(FIRE, 130).getAbnormalTime() - skill(FIRE, 101).getAbnormalTime() == 1160 && skill(FIRE, 101).getAbnormalTime() > 1200, "the enchant route Time stays");
		check(skill(AQUA, 141).getMpConsume() == 37 && skill(AQUA, 170).getMpConsume() == 18, "the enchant route Cost stays: " + skill(AQUA, 141).getMpConsume());

		clear(m);
		double crit = m.calcStat(Stat.MCRITICAL_RATE, 10), mental = m.calcStat(Stat.DEBUFF_VULN, 0), cancel = m.calcStat(Stat.CANCEL_VULN, 0);
		for (int n = 1; n <= 3; n++)
		{
			check(give(p, m, WILD, n) == 1200, "20 minutes of Wild Magic");
			check(m.calcStat(Stat.MCRITICAL_RATE, 10) > crit, "Wild Magic " + n);
		}
		System.out.printf("HEALERS Wild Magic 3: rate 10 -> %.2f, was %.2f%n", m.calcStat(Stat.MCRITICAL_RATE, 10), crit);
		clear(m);
		double[][] cheap = {{.8, .96, .9}, {.75, .93, .85}, {.7, .9, .8}, {.65, .88, .75}, {.6, .85, .7}};
		double[] rate = {slope(m, Stat.PHYSICAL_MP_CONSUME_RATE), slope(m, Stat.MAGICAL_MP_CONSUME_RATE), slope(m, Stat.DANCE_MP_CONSUME_RATE)};
		for (int n = 0; n < 5; n++)
		{
			give(p, m, CLARITY, n + 1);
			close(slope(m, Stat.PHYSICAL_MP_CONSUME_RATE), rate[0] * cheap[n][0], "Clarity, strikes");
			close(slope(m, Stat.MAGICAL_MP_CONSUME_RATE), rate[1] * cheap[n][1], "Clarity, spells");
			close(slope(m, Stat.DANCE_MP_CONSUME_RATE), rate[2] * cheap[n][2], "Clarity, rhythms");
		}
		clear(m);
		for (int n = 0; n < 2; n++)
		{
			give(p, m, ARCANE_WARD, n + 1);
			close(m.calcStat(Stat.DEBUFF_VULN, 0), mental - new int[]{12, 20}[n], "Arcane Protection, debuffs");
			close(m.calcStat(Stat.CANCEL_VULN, 0), cancel - new int[]{20, 30}[n], "Arcane Protection, cancel");
		}
		give(p, m, DIVINE_WARD, 1);
		close(m.calcStat(Stat.HOLY_RES, 0), bare.get(Stat.HOLY_RES) + 15, "Divine Protection");
		close(m.calcStat(Stat.DARK_RES, 0), bare.get(Stat.DARK_RES) + 15, "Divine Protection");
		clear(m);
		double healed = slope(m, Stat.HEAL_EFFECT);
		for (int n = 0; n < 3; n++)
		{
			give(p, m, PRAYER, n + 1);
			close(slope(m, Stat.HEAL_EFFECT), healed * (1.08 + .02 * n), "Prayer");
		}

		clear(m);
		Map<Stat, double[]> water = new HashMap<>();
		water.put(Stat.REGENERATE_MP_RATE, new double[]{1.12, 1.2});
		for (Stat s : List.of(Stat.PHYSICAL_MP_CONSUME_RATE, Stat.MAGICAL_MP_CONSUME_RATE, Stat.DANCE_MP_CONSUME_RATE)) water.put(s, new double[]{.97, .95});
		for (Stat s : List.of(Stat.PHYSICAL_SKILL_POWER, Stat.POWER_ATTACK)) water.put(s, new double[]{1.03, 1.05});
		for (Stat s : List.of(Stat.POWER_DEFENCE, Stat.MAGIC_ATTACK, Stat.MAGIC_DEFENCE)) water.put(s, new double[]{1.06, 1.1});
		for (Stat s : List.of(Stat.POWER_ATTACK_SPEED, Stat.MAGIC_ATTACK_SPEED)) water.put(s, new double[]{1.05, 1.08});
		water.put(Stat.MOVE_SPEED, new double[]{.9, .9});
		Map<Stat, Double> plain = new HashMap<>();
		water.keySet().forEach(s -> plain.put(s, slope(m, s)));
		for (int id : new int[]{WATER, REVELATION})
			for (int n = 0; n < 2; n++)
			{
				clear(m);
				check(give(p, m, id, n + 1) == 1200, "20 minutes of the prophecy");
				int rank = n;
				water.forEach((s, by) -> close(slope(m, s), plain.get(s) * by[rank], id + " " + s));
				close(m.calcStat(Stat.DEBUFF_VULN, 0), mental - new int[]{8, 10}[n], "the prophecy and debuffs");
			}
		clear(m);
		System.out.println("HEALERS buffs passed");
	}

	/** What a heal of the caster gives to somebody with 1 HP. */
	private static double healed(Player p, Player m, int id)
	{
		m.setCurrentHp(1);
		p.getKnownSkill(id).applyEffects(p, m);
		double by = m.getCurrentHp() - 1;
		m.getEffectList().stopAllBuffs(true);
		return by;
	}

	private static void healing(Player bp, Player ee, Player se, Player m, List<Player> group) throws Exception
	{
		for (Player x : group) clear(x);
		double plain = healed(bp, m, HEAL), attack = slope(bp, Stat.MAGIC_ATTACK), speed = slope(bp, Stat.MAGIC_ATTACK_SPEED), cost = slope(bp, Stat.MAGICAL_MP_CONSUME_RATE),
			defence = slope(bp, Stat.POWER_DEFENCE), magic = slope(bp, Stat.MAGIC_DEFENCE), effect = slope(m, Stat.HEAL_EFFECT) / 100;
		check(m.getMaxHp() > plain * 2, "room for a stronger heal " + plain + " of " + m.getMaxHp());
		cast(bp, bp, ENLIGHT);
		close(slope(bp, Stat.MAGIC_ATTACK), attack * 1.1, "Enlightenment, attack");
		close(slope(bp, Stat.MAGIC_ATTACK_SPEED), speed * 1.3, "Enlightenment, speed");
		close(slope(bp, Stat.MAGICAL_MP_CONSUME_RATE), cost * .1, "Enlightenment, mana");
		double strong = healed(bp, m, HEAL);
		check(strong >= plain * 1.4 - 1 && strong < plain * 1.48, "Enlightenment heals " + plain + " -> " + strong);
		near(healed(ee, m, HEAL), plain, .1, "somebody else's heal");
		check(bp.getSkillRemainingReuseTime(bp.getKnownSkill(ENLIGHT).getReuseHashCode()) > 590_000, "ten minutes, whatever the speed");
		clear(bp);
		cast(bp, bp, DIVINE);
		close(slope(bp, Stat.POWER_DEFENCE), defence * 1.35, "Divine Power, defence");
		close(slope(bp, Stat.MAGIC_DEFENCE), magic * 1.35, "Divine Power, magic defence");
		close(slope(bp, Stat.MAGICAL_MP_CONSUME_RATE), cost * .5, "Divine Power, mana");
		near(healed(bp, m, HEAL), plain + 750 * effect, .01, "Divine Power heals");
		clear(bp);

		bp.getInventory().addItem(ItemProcessType.REWARD, SYMBOL, 20, bp, null);
		ee.getInventory().addItem(ItemProcessType.REWARD, SYMBOL, 20, ee, null);
		for (Player x : group) x.setCurrentHp(x.getMaxHp() * .3);
		long had = bp.getInventory().getInventoryItemCount(SYMBOL, -1);
		cast(bp, bp, MIRACLE);
		check(group.stream().allMatch(x -> x.getCurrentHp() >= x.getMaxHp() - 1), "Miracle");
		check(bp.getInventory().getInventoryItemCount(SYMBOL, -1) == had - 1, "one Magic Symbol");
		for (int n = 0; n < 3; n++)
		{
			m.setCurrentHpMp(m.getMaxHp() * .2, 0);
			skill(BLESSING, n + 1).applyEffects(ee, m);
			near(m.getCurrentHp(), m.getMaxHp(), .001, "Blessing of Eva, HP");
			near(m.getCurrentMp(), m.getMaxMp() * new double[]{.4, .7, 1}[n], .02, "Blessing of Eva, MP");
		}
		int gone = 0;
		for (int i = 0; i < 200; i++)
		{
			clear(m);
			for (int id : new int[]{WEAKNESS, POISON, ANCHOR}) hex(ee, m, id);
			skill(BLESSING, 3).applyEffects(ee, m);
			gone += 3 - m.getEffectList().getDebuffs().size();
		}
		check(gone > 420 && gone < 540, "80% for each of three debuffs: " + gone + " of 600");
		clear(m);
		for (Player x : group) x.setCurrentHp(x.getMaxHp());
		m.setCurrentHp(m.getMaxHp() * .2);
		cast(bp, bp, BALANCE);
		double share = m.getCurrentHpPercent();
		check(share > 50 && group.stream().allMatch(x -> Math.abs(x.getCurrentHpPercent() - share) <= 3), "Balance Life " + share);
		for (Player x : group) x.setCurrentHp(1);
		cast(ee, ee, MASS_VITALIZE);
		check(group.stream().filter(x -> x != ee).allMatch(x -> x.getCurrentHp() >= Math.min(796, x.getMaxHp() - 1)), "Mass Vitalize");

		m.setCurrentHp(1);
		cast(se, m, BLOOD);
		check(m.getCurrentHp() > 480, "Blessed Blood at once " + m.getCurrentHp());
		Monster foe = mob(m, MOB, 40);
		int proc = 0;
		for (int i = 0; i < 300; i++)
		{
			m.setCurrentHp(1000);
			m.removeTimeStamp(skill(BLOOD_HEAL, 7));
			m.enableSkill(skill(BLOOD_HEAL, 7));
			m.notifyDamageReceived(100, foe, null, false, false);
			Thread.sleep(4);
			if (m.getCurrentHp() > 1100) proc++;
		}
		check(proc > 140 && proc < 220, "60% for a hit of 100: " + proc + " of 300");
		m.setCurrentHp(1000);
		for (int i = 0; i < 40; i++) m.notifyDamageReceived(50, foe, null, false, false);
		Thread.sleep(50);
		check(m.getCurrentHp() < 1100, "nothing for a hit below 60");
		foe.deleteMe();
		clear(m);
		System.out.printf("HEALERS healing passed: %.0f, %.0f enlightened, Blessed Blood %d of 300%n", plain, strong, proc);
	}

	private static List<Monster> crowd(Player p, int rows, int columns, int step)
	{
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 1500)) m.deleteMe();
		List<Monster> mobs = new ArrayList<>();
		for (int i = 0; i < rows * columns; i++)
		{
			Monster mob = mob(p, MOB, 40 + i / rows * step);
			mob.setXYZ(mob.getX(), p.getY() + (i % rows - rows / 2) * step, p.getZ());
			mobs.add(mob);
		}
		return mobs;
	}

	private static void atonement(Player bp, Player m, List<Player> group) throws Exception
	{
		bp.getInventory().addItem(ItemProcessType.REWARD, ORE, 500, bp, null);
		for (Player x : group) clear(x);
		for (int id : new int[]{WAVE, CIRCLET})
		{
			Skill s = bp.getKnownSkill(id);
			List<Monster> mobs = crowd(bp, 9, 5, 30);
			bp.setHeading(0);
			int min = 100, max = 0;
			for (int i = 0; i < 300; i++)
			{
				var found = s.getTargetList(bp);
				min = Math.min(min, found.size());
				max = Math.max(max, found.size());
				if (id == WAVE) check(found.stream().allMatch(o -> Math.abs(o.getY() - bp.getY()) <= 101 && o.getX() > bp.getX()), "the strip");
			}
			check(min == 6 && max == 18, id + " strikes " + min + ".." + max);
			double share = id == WAVE ? .05 : .1, plus = 530;
			for (Player x : group) x.setXYZ(bp.getX() + 60, bp.getY(), bp.getZ());
			bp.setXYZ(m.getX() - 60, m.getY(), m.getZ());
			long ore = bp.getInventory().getInventoryItemCount(ORE, -1);
			double[] before = {m.getMaxHp() * .3};
			castWhen(bp, bp, id, () -> {
				for (Player x : group) x.setCurrentHp(x.getMaxHp() * .3);
			});
			long hurt = mobs.stream().filter(x -> x.getCurrentHp() < x.getMaxHp()).count();
			double got = m.getCurrentHp() - before[0], expected = (m.getMaxHp() * share + plus) * slope(m, Stat.HEAL_EFFECT) / 100;
			System.out.printf("HEALERS %d: %d..%d targets, hurt %d, healed %.0f of %.0f, damage %.0f%n", id, min, max, hurt, got, expected,
				mobs.stream().filter(x -> x.getCurrentHp() < x.getMaxHp()).mapToDouble(x -> x.getMaxHp() - x.getCurrentHp()).average().orElse(0));
			check(hurt >= 4, id + " hurts " + hurt);
			check(got >= expected - 2 && got < expected + 60, id + " heals " + got + " of " + expected);
			check(bp.getInventory().getInventoryItemCount(ORE, -1) == ore - (id == WAVE ? 3 : 5), "ore for " + id);
			for (Monster x : mobs) x.deleteMe();
			// Nobody to strike: the healing works all the same.
			castWhen(bp, bp, id, () -> m.setCurrentHp(m.getMaxHp() * .3));
			check(m.getCurrentHp() - before[0] >= expected - 2, id + " heals without enemies");
			if (id == WAVE)
			{
				bp.setHeading(32768);
				castWhen(bp, bp, id, () -> m.setCurrentHp(m.getMaxHp() * .3));
				check(m.getCurrentHp() - before[0] < expected / 2, "nobody behind");
				bp.setHeading(0);
			}
		}
		System.out.println("HEALERS atonements passed");
	}

	private static void castWhen(Player p, Creature target, int id, Runnable before) throws Exception
	{
		Skill s = p.getKnownSkill(id);
		p.removeTimeStamp(s);
		p.enableSkill(s);
		p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
		await(() -> !p.isCastingNow(), "free hands for " + s);
		before.run();
		p.setTarget(target);
		check(p.useMagic(s, false, true), "cast " + s);
		await(() -> !p.isCastingNow() && p.isSkillDisabled(s), "finished " + s);
	}

	/** A debuff may be resisted: again until it holds. */
	private static void hex(Player from, Creature m, int id)
	{
		Skill s = skill(id, SkillData.getInstance().getMaxLevel(id));
		for (int i = 0; i < 400 && !m.isAffectedBySkill(id); i++) s.applyEffects(from, m);
		check(m.isAffectedBySkill(id), "a debuff " + id);
	}

	private static BuffInfo ill(Player from, Player m, int id)
	{
		clear(m);
		hex(from, m, id);
		return m.getEffectList().getBuffInfoBySkillId(id);
	}

	private static void debuffs(Player bp, Player ee, Player se, Player m) throws Exception
	{
		for (int id : new int[]{SLEEP, WEAKNESS})
		{
			BuffInfo on = ill(se, m, id);
			int left = on.getTime();
			skill(LAPSE, 1).activateSkill(ee, List.of(m));
			check(Math.abs(on.getTime() - left / 2.) <= 1.5, "half of " + left + " is " + on.getTime());
		}
		BuffInfo on = ill(se, m, SLEEP);
		skill(LAPSE, 5).activateSkill(ee, List.of(m));
		skill(LAPSE, 5).activateSkill(ee, List.of(m));
		int left = on.getTime();
		check(left >= 5 && left <= 8, "a quarter of 30 s: " + left);
		long at = System.currentTimeMillis();
		for (int i = 0; i < 100 && m.isAffectedBySkill(SLEEP); i++) Thread.sleep(100);
		check(!m.isAffectedBySkill(SLEEP) && Math.abs(System.currentTimeMillis() - at - left * 1000L) < 2500, "it really ends sooner");
		int[] reuse = {20, 18, 16, 14, 12};
		for (int n = 0; n < 5; n++) check(skill(LAPSE, n + 1).getReuseDelay() == reuse[n] * 1000, "reuse of Time Lapse");
		BuffInfo buff = ill(se, m, WEAKNESS);
		give(ee, m, WATER, 1);
		int stays = m.getEffectList().getBuffInfoBySkillId(WATER).getTime();
		skill(LAPSE, 1).activateSkill(ee, List.of(m));
		check(buff.getTime() < 9 && m.getEffectList().getBuffInfoBySkillId(WATER).getTime() >= stays - 1, "buffs are left alone");

		for (int id : new int[]{MASS_PURIFY, MASS_VITALIZE})
		{
			Player p = id == MASS_PURIFY ? se : ee;
			ill(bp, m, SLEEP);
			hex(bp, m, POISON);
			hex(bp, m, ANCHOR);
			check(m.isAffectedBySkill(POISON) && m.isAffectedBySkill(ANCHOR), "poisoned and paralysed");
			p.getKnownSkill(id).activateSkill(p, List.of(m));
			check(!m.isAffectedBySkill(POISON) && m.isAffectedBySkill(ANCHOR) == (id == MASS_VITALIZE), "taken off by " + id);
			check(Math.abs(m.getEffectList().getBuffInfoBySkillId(SLEEP).getTime() - 25.5) <= 2, "15% shorter: " + m.getEffectList().getBuffInfoBySkillId(SLEEP).getTime());
		}
		bp.getInventory().addItem(ItemProcessType.REWARD, HOLY_WATER, 50, bp, null);
		for (int id : new int[]{CLEANSE, FIELD})
		{
			ill(se, m, SLEEP);
			hex(se, m, POISON);
			hex(se, m, WEAKNESS);
			cast(bp, id == CLEANSE ? m : bp, id);
			check(m.getEffectList().getDebuffs().isEmpty(), "everything is taken off by " + id);
		}
		clear(m);
		System.out.println("HEALERS debuffs passed");
	}

	private static void returns(Player se, Player ee, Player m) throws Exception
	{
		Monster foe = mob(m, MOB, 40);
		int[] part = {20, 35, 50};
		for (int n = 0; n < 3; n++)
		{
			clear(m);
			check(give(se, m, VAMPIRE, n + 1) == 15, "15 s of Lord of Vampire");
			for (Skill by : new Skill[]{null, skill(LIGHT, 1), skill(POISON, 1)})
			{
				m.setCurrentHp(500);
				foe.notifyDamageReceived(1000, m, by, false, by != null && by.getId() == POISON);
				near(m.getCurrentHp(), 500 + part[n] * 10, .02, "a share of the damage");
			}
		}
		clear(m);
		m.setCurrentHpMp(500, 10);
		foe.notifyDamageReceived(1000, m, skill(LIGHT, 1), false, false);
		check(m.getCurrentHp() < 520 && m.getCurrentMp() < 20, "nothing without the effects");
		for (int n = 0; n < 5; n++)
		{
			clear(m);
			check(give(ee, m, REPLENISH, n + 1) == 6 + n, "time of the Replenishment");
			m.setCurrentMp(10);
			foe.notifyDamageReceived(1000, m, skill(LIGHT, 1), false, false);
			near(m.getCurrentMp(), 110, .05, "10% as mana");
			m.setCurrentMp(10);
			foe.notifyDamageReceived(1000, m, null, false, false);
			foe.notifyDamageReceived(1000, m, skill(CIRCLET, 1), false, false);
			foe.notifyDamageReceived(1000, m, skill(LIGHT, 1), false, true);
			check(m.getCurrentMp() < 20, "only for a spell at one target");
		}
		clear(m);
		foe.deleteMe();
		System.out.println("HEALERS returned damage passed");
	}

	private static void mana(Player ee, Player se, Player m, List<Player> group) throws Exception
	{
		for (Player x : group) clear(x);
		m.setCurrentMp(0);
		ee.getKnownSkill(RECHARGE).applyEffects(ee, m);
		double plain = m.getCurrentMp();
		for (int n = 0; n < 3; n++)
		{
			clear(m);
			check(give(ee, m, GAIN, n + 1) == 60, "a minute of Mana Gain");
			m.setCurrentMp(0);
			ee.getKnownSkill(RECHARGE).applyEffects(ee, m);
			near(m.getCurrentMp() - plain, new int[]{25, 50, 85}[n], .15, "Mana Gain");
		}
		clear(m);
		for (int n = 0; n < 3; n++)
		{
			check(skill(MASS_RECHARGE, n + 1).getHitTime() == new int[]{7, 6, 5}[n] * 1000, "cast of Mass Recharge");
			m.setCurrentMp(0);
			skill(MASS_RECHARGE, n + 1).applyEffects(ee, m);
			double got = m.getCurrentMp();
			// The mage is 16, 10 and 4 levels above the ranks, and his armour may add a share.
			check(Math.abs(got - m.calcStat(Stat.MANA_CHARGE, new int[]{420, 580, 750}[n]) * new double[]{0, .5, 1}[n]) < 5, "Mass Recharge " + (n + 1) + " gives " + got);
		}
		int[] power = {15, 18, 20, 23, 25};
		cast(ee, ee, INVOCATION);
		check(group.stream().allMatch(x -> x.isAffectedBySkill(INVOCATION)), "Battle Invocation for the party");
		m.setCurrentMp(0);
		Thread.sleep(3300);
		check(m.getCurrentMp() >= power[4] * 3 && m.getCurrentMp() < power[4] * 5 + 40, "25 a second: " + m.getCurrentMp() + " in 3.3 s");
		Skill rest = ee.getKnownSkill(REST);
		check(rest != null && ee.isSkillDisabled(rest) && ee.getSkillRemainingReuseTime(rest.getReuseHashCode()) > 280_000, "one reuse for both Invocations");
		// Battle Invocation would add its own mana to the next count.
		for (Player x : group) clear(x);
		int hp = new int[]{650, 975, 1300}[2], mp = new int[]{260, 390, 520}[2];
		castWhen(se, se, SACRIFICE, () -> se.setCurrentMp(0));
		check(se.getCurrentHp() <= se.getMaxHp() - hp + 60 && se.getCurrentMp() >= Math.min(se.getMaxMp() - 1, mp) && se.getCurrentMp() < mp + 60, "Shillien Sacrifice " + se.getCurrentHp() + "/" + se.getCurrentMp());
		for (Player x : group) clear(x);
		System.out.println("HEALERS mana passed");
	}

	private static void salvation(Player bp, Player m) throws Exception
	{
		clear(m);
		give(bp, m, NOBLESSE, 1);
		give(bp, m, FIRE, 1);
		check(give(bp, m, SALVATION, 1) == 3600, "an hour of Salvation");
		check(!m.isAffectedBySkill(NOBLESSE), "takes Noblesse Blessing off");
		give(bp, m, NOBLESSE, 1);
		check(!m.isAffectedBySkill(NOBLESSE), "and lets no new one on");
		m.setCurrentHp(m.getMaxHp());
		m.doDie(null);
		check(m.isDead(), "died");
		m.reviveAnswer(1);
		await(() -> !m.isDead(), "stands up");
		check(m.getCurrentHp() >= m.getMaxHp() - 1 && m.getCurrentMp() >= m.getMaxMp() - 1 && m.getCurrentCp() >= m.getMaxCp() - 1, "with everything full");
		check(m.isAffectedBySkill(FIRE) && !m.isAffectedBySkill(SALVATION), "and with the buffs");
		m.doDie(null);
		m.reviveRequest(bp, false, 20);
		m.reviveAnswer(1);
		await(() -> !m.isDead(), "stands up again");
		check(m.getCurrentHp() < m.getMaxHp() - 1 || m.getCurrentMp() < m.getMaxMp() - 1, "an ordinary resurrection is as before");
		m.setCurrentHpMp(m.getMaxHp(), m.getMaxMp());

		clear(m);
		check(give(bp, m, CELESTIAL, 1) == 10 && m.isInvul() && m.calcStat(Stat.DEBUFF_IMMUNITY, 0) == 1, "Celestial Shield");
		m.setTarget(m);
		Skill any = m.getAllSkills().stream().filter(s -> s.isActive() && s.getTargetType() == TargetType.SELF && s.getItemConsumeId() <= 0 && s.checkCondition(m, m, false)).findFirst().orElse(null);
		if (any != null)
		{
			m.enableSkill(any);
			m.useMagic(any, false, true);
			await(() -> !m.isAffectedBySkill(CELESTIAL), "ends with the first action");
			m.abortCast();
		}
		clear(m);
		System.out.println("HEALERS Salvation and Celestial Shield passed");
	}

	private static void hexes(Player se) throws Exception
	{
		List<Monster> mobs = crowd(se, 6, 5, 25);
		for (Monster x : mobs) x.setXYZ(se.getX() + (x.getX() - se.getX()) / 2, x.getY(), se.getZ());
		Skill thorns = se.getKnownSkill(THORN);
		int min = 100, max = 0;
		for (int i = 0; i < 300; i++)
		{
			int n = thorns.getTargetList(se).size();
			min = Math.min(min, n);
			max = Math.max(max, n);
		}
		check(min == 8 && max == 20, "Thorn Root catches " + min + ".." + max);
		// The chance of a hex is the core's own; it only has to be that of the stock root.
		Monster trial = mob(se, MOB, 60);
		double[][] lands = new double[2][2];
		for (int shot = 0; shot < 2; shot++)
			for (int i = 0; i < 1200; i++)
			{
				se.setChargedShot(ShotType.BLESSED_SPIRITSHOTS, shot == 1);
				Skill root = i % 2 == 0 ? thorns : skill(1201, 33);
				clear(trial);
				root.applyEffects(se, trial);
				if (trial.isAffectedBySkill(root.getId())) lands[shot][i % 2] += 1 / 600.;
			}
		trial.deleteMe();
		System.out.printf("HEALERS Thorn Root lands %.2f, with shots %.2f; Dryad Root %.2f, %.2f; monster level %d%n", lands[0][0], lands[1][0], lands[0][1], lands[1][1], trial.getLevel());
		for (int shot = 0; shot < 2; shot++) check(Math.abs(lands[shot][0] - lands[shot][1]) < .12, "as often as Dryad Root");
		List<Monster> caught = List.of();
		for (int i = 0; i < 4 && caught.isEmpty(); i++)
		{
			se.setChargedShot(ShotType.BLESSED_SPIRITSHOTS, true);
			cast(se, se, THORN);
			caught = mobs.stream().filter(x -> x.isAffectedBySkill(THORN)).toList();
		}
		check(!caught.isEmpty(), "roots");
		Monster one = caught.getFirst(), free = mobs.stream().filter(x -> !x.isAffectedBySkill(THORN)).findFirst().orElseThrow();
		check(one.isRooted() && one.getEffectList().getBuffInfoBySkillId(THORN).getAbnormalTime() == 10, "rooted for 10 s");
		near(slope(one, Stat.POWER_ATTACK_SPEED), slope(free, Stat.POWER_ATTACK_SPEED) * .85, .001, "slower blows");
		near(slope(one, Stat.MAGIC_ATTACK_SPEED), slope(free, Stat.MAGIC_ATTACK_SPEED) * .85, .001, "slower spells");
		one.setCurrentHpMp(one.getMaxHp(), one.getMaxMp());
		double hp = one.getCurrentHp(), mp = one.getCurrentMp();
		Thread.sleep(3400);
		System.out.printf("HEALERS Thorn Root %d..%d, caught %d, in 3.4 s -%.0f HP -%.0f MP%n", min, max, caught.size(), hp - one.getCurrentHp(), mp - one.getCurrentMp());
		check(hp - one.getCurrentHp() >= 180 && hp - one.getCurrentHp() <= 420, "100 HP a second");
		check(mp - one.getCurrentMp() >= Math.min(mp, 60), "35 MP a second");
		for (Monster x : mobs) x.deleteMe();

		Monster foe = mob(se, MOB, 60);
		for (int n = 0; n < 8; n++)
		{
			clear(foe);
			float[] whole = foe.getStat().getDefenceTraits().clone();
			for (int i = 0; i < 60 && !foe.isAffectedBySkill(STIGMA); i++) skill(STIGMA, n + 1).applyEffects(se, foe);
			check(foe.isAffectedBySkill(STIGMA) && foe.getEffectList().getBuffInfoBySkillId(STIGMA).getAbnormalTime() == 30, "Stigma of Shilien " + (n + 1));
			check(skill(STIGMA, n + 1).getCastRange() == new int[]{600, 645, 690, 735, 775, 815, 855, 900}[n], "its range");
			int weak = 12 + 4 * n;
			for (var trait : new TraitType[]{TraitType.SWORD, TraitType.DAGGER})
				near(foe.getStat().getDefenceTrait(trait), whole[trait.ordinal()] * (1 - weak / 100.), .001, "weaker against " + trait);
			check(foe.getStat().getDefenceTrait(TraitType.BOW) == whole[TraitType.BOW.ordinal()], "not against bows");
		}
		foe.deleteMe();
		System.out.println("HEALERS hexes passed");
	}

	private static void light(Player p) throws Exception
	{
		for (Monster x : World.getVisibleObjectsInRange(p, Monster.class, 1500)) x.deleteMe();
		Monster foe = mob(p, MOB, 200);
		p.setCurrentMp(p.getMaxMp());
		p.setTarget(foe);
		check(p.useMagic(p.getKnownSkill(LIGHT), false, true), "cast Light of Revelation");
		await(() -> foe.getCurrentHp() < foe.getMaxHp(), "it lands");
		await(() -> !p.isCastingNow(), "finished");
		check(foe.getCurrentHp() < foe.getMaxHp(), "Light of Revelation strikes");
		Skill s = p.getKnownSkill(LIGHT);
		check(s.getCastRange() == 700 && s.getReuseDelay() == 1000, "its range and reuse");
		System.out.printf("HEALERS Light of Revelation: %.0f damage%n", foe.getMaxHp() - foe.getCurrentHp());
		foe.deleteMe();
	}

	private static void binding(Player ee, Player m)
	{
		for (int id : new int[]{DIVINE_WARD, INVOCATION, MIRACLE, FIELD, MASS_RECHARGE, BLESSING}) check(AiPartyEffects.bound(id), "bound to the party " + id);
		clear(m);
		give(ee, m, DIVINE_WARD, 1);
		give(ee, m, INVOCATION, 1);
		give(ee, m, WATER, 1);
		check(AiPartyEffects.allowed(BLESSING, ee, m), "inside the party");
		m.leaveParty();
		check(!m.isAffectedBySkill(DIVINE_WARD) && !m.isAffectedBySkill(INVOCATION) && m.isAffectedBySkill(WATER), "lost on leaving");
		check(!AiPartyEffects.allowed(BLESSING, ee, m), "outside the party");
		clear(m);
		System.out.println("HEALERS party bonds passed");
	}

	// The companion.

	private static AiBattle battle(List<Player> group, List<Monster> mobs, Map<Player, Integer> pressure)
	{
		AiBattle battle = new AiBattle();
		int lowest = group.stream().mapToInt(Player::getCurrentHpPercent).min().orElse(100);
		battle.view = new AiBattle.View(group, mobs, mobs.getFirst(), false, false, false, lowest, pressure, AiBattleRules.Tactic.FOCUS, System.currentTimeMillis());
		return battle;
	}

	private static void ready(List<Player> group)
	{
		for (Player x : group)
		{
			clear(x);
			x.abortCast();
			x.setCurrentHpMp(x.getMaxHp(), x.getMaxMp());
			for (Skill s : x.getAllSkills())
			{
				x.removeTimeStamp(s);
				x.enableSkill(s);
			}
		}
	}

	private static void off(Player p, int... ids)
	{
		for (int id : ids) if (p.getKnownSkill(id) != null) p.disableSkill(p.getKnownSkill(id), 60_000);
	}

	private static void expect(int id, AiBattle battle, Player p, boolean rescue, String when)
	{
		long now = System.currentTimeMillis();
		var cast = rescue ? AiHealersPlan.rescue(battle, p, now) : AiHealersPlan.choose(battle, p, now);
		int got = cast == null ? 0 : cast.skill().getId();
		check(got == id, when + ": expected " + id + ", got " + got);
	}

	private static void hp(Player p, double share)
	{
		p.setCurrentHp(p.getMaxHp() * share);
	}

	private static void decisions(Player bp, Player ee, Player se, Player mage, Player wizard, Player tank, Player knife, Player blade) throws Exception
	{
		List<Player> group = List.of(bp, ee, se, mage, wizard, tank, knife, blade);
		for (Player x : List.of(bp, ee)) for (int id : new int[]{SYMBOL, HOLY_WATER}) x.getInventory().addItem(ItemProcessType.REWARD, id, 20, x, null);
		for (Player x : group) x.setXYZ(bp.getX() + group.indexOf(x) * 15, bp.getY() + 20, bp.getZ());
		for (Player x : group) x.getInventory().addItem(ItemProcessType.REWARD, ORE, 200, x, null);
		List<Monster> mobs = crowd(bp, 1, 3, 40);
		for (Monster x : mobs)
		{
			x.addDamageHate(tank, 0, 100);
			x.setCurrentHp(x.getMaxHp());
		}
		ready(group);
		// Everybody is whole: no rescue, and nothing of the reserve goes.
		for (Player p : List.of(bp, ee, se)) expect(0, battle(group, mobs, Map.of(tank, 3)), p, true, "nobody is hurt");
		// The worst first.
		hp(tank, .3);
		hp(knife, .3);
		hp(blade, .3);
		expect(MIRACLE, battle(group, mobs, Map.of(tank, 3)), bp, true, "three are dying");
		ready(group);
		hp(tank, .25);
		expect(BALANCE, battle(group, mobs, Map.of(tank, 3)), bp, true, "one is dying, the others are whole");
		expect(BLESSING, battle(group, mobs, Map.of(tank, 3)), ee, true, "one is dying");
		off(ee, BLESSING);
		hp(ee, .6);
		hp(mage, .6);
		expect(CIRCLET, battle(group, mobs, Map.of(tank, 3)), ee, true, "three are hurt around");
		// A sleeper or a stranger under the circle: another means.
		Monster stranger = mob(bp, MOB, 100);
		AiBattle wary = battle(group, mobs, Map.of(tank, 3));
		var other = AiHealersPlan.rescue(wary, ee, System.currentTimeMillis());
		check(other == null || other.skill().getId() != CIRCLET && other.skill().getId() != WAVE, "wakes nobody");
		stranger.deleteMe();
		ready(group);
		hp(tank, .4);
		hp(knife, .4);
		off(bp, CIRCLET, MIRACLE, BALANCE);
		expect(DIVINE, battle(group, mobs, Map.of(tank, 3)), bp, true, "two need big heals");
		off(bp, DIVINE);
		expect(ENLIGHT, battle(group, mobs, Map.of(tank, 3)), bp, true, "Enlightenment without Divine Power");
		skill(DIVINE, 1).applyEffects(bp, bp);
		off(bp, WAVE);
		expect(0, battle(group, mobs, Map.of(tank, 3)), bp, true, "not both at once, the heals go on");
		off(se, ENLIGHT);
		expect(BLOOD, battle(group, mobs, Map.of(tank, 3)), se, true, "the one under attack");
		// Cures wait until nobody is in danger.
		ready(group);
		hex(se, tank, WEAKNESS);
		check(tank.isAffectedBySkill(WEAKNESS), "a hex on the tank");
		expect(CLEANSE, battle(group, mobs, Map.of(tank, 3)), bp, true, "a hex on the tank");
		hp(knife, .4);
		off(bp, BALANCE, CIRCLET, WAVE, DIVINE, ENLIGHT, MIRACLE);
		expect(0, battle(group, mobs, Map.of(tank, 3)), bp, true, "a cure waits for a heal");
		ready(group);
		hex(bp, tank, SLEEP);
		expect(LAPSE, battle(group, mobs, Map.of(tank, 3)), ee, true, "a long hex");
		expect(0, battle(group, mobs, Map.of(tank, 3)), se, true, "nothing for Mass Purify");
		hex(bp, tank, ANCHOR);
		expect(MASS_PURIFY, battle(group, mobs, Map.of(tank, 3)), se, true, "paralysed");
		bp.getInventory().destroyItemByItemId(ItemProcessType.DESTROY, HOLY_WATER, bp.getInventory().getInventoryItemCount(HOLY_WATER, -1), bp, null);
		expect(0, battle(group, mobs, Map.of(tank, 3)), bp, true, "no Holy Water");
		// Around the healer himself.
		ready(group);
		expect(THORN, battle(group, mobs, Map.of(se, 3)), se, true, "three on the healer");
		expect(0, battle(group, mobs, Map.of(tank, 3)), se, true, "the tank holds them");

		// Nobody needs a heal: mana, then the damage of the party.
		ready(group);
		mage.setCurrentMp(mage.getMaxMp() * .2);
		wizard.setCurrentMp(wizard.getMaxMp() * .2);
		expect(MASS_RECHARGE, battle(group, mobs, Map.of(tank, 3)), ee, false, "two are dry");
		off(ee, MASS_RECHARGE);
		expect(INVOCATION, battle(group, mobs, Map.of(tank, 3)), ee, false, "two are dry, no symbol");
		off(ee, INVOCATION);
		expect(GAIN, battle(group, mobs, Map.of(tank, 3)), ee, false, "before Recharge");
		hp(knife, .5);
		expect(0, battle(group, mobs, Map.of(tank, 3)), ee, false, "somebody is hurt");
		ready(group);
		mage.setCurrentMp(mage.getMaxMp() * .6);
		wizard.setCurrentMp(wizard.getMaxMp() * .6);
		expect(REPLENISH, battle(group, mobs, Map.of(tank, 3)), ee, false, "two cast");
		ee.setCurrentMp(ee.getMaxMp() * .36);
		expect(0, battle(group, mobs, Map.of(tank, 3)), ee, false, "the mana of the heals is kept");
		ready(group);
		se.setCurrentMp(se.getMaxMp() * .5);
		expect(SACRIFICE, battle(group, mobs, Map.of(tank, 3)), se, false, "health for mana");
		expect(STIGMA, battle(group, mobs, Map.of(se, 1)), se, false, "not under attack");
		ready(group);
		skill(STIGMA, 8).applyEffects(se, mobs.getFirst());
		for (int i = 0; i < 60 && !mobs.getFirst().isAffectedBySkill(STIGMA); i++) skill(STIGMA, 8).applyEffects(se, mobs.getFirst());
		expect(0, battle(group, mobs, Map.of(tank, 3)), se, false, "marked already, nobody is scratched");
		hp(blade, .8);
		expect(VAMPIRE, battle(group, mobs, Map.of(tank, 3)), se, false, "a scratched fighter");
		ready(group);
		hp(blade, .8);
		hp(knife, .8);
		for (Player x : List.of(knife, blade)) x.setXYZ(bp.getX() + 60, bp.getY(), bp.getZ());
		off(bp, CIRCLET);
		expect(WAVE, battle(group, mobs, Map.of(tank, 3)), bp, false, "two before him and three monsters");
		stranger = mob(bp, MOB, 300);
		expect(0, battle(group, mobs, Map.of(tank, 3)), bp, false, "a stranger in the strip");
		stranger.deleteMe();
		for (Monster x : mobs) x.deleteMe();

		// Between the fights.
		ready(group);
		bp.getInventory().addItem(ItemProcessType.REWARD, HOLY_WATER, 20, bp, null);
		for (Player x : group)
		{
			x.setTarget(null);
			x.getAI().setIntentionActive();
			AttackStanceTaskManager.getInstance().removeAttackStanceTask(x);
			x.getAI().setAutoAttacking(false);
		}
		await(() -> !bp.isInCombat() && !tank.isInCombat() && !bp.isCastingNow(), "calm");
		AiHealersPlan.rest(bp);
		await(() -> tank.isAffectedBySkill(SALVATION), "Salvation on the tank");
		await(() -> !bp.isCastingNow(), "finished");
		ready(List.of(bp));
		AiHealersPlan.rest(bp);
		check(!bp.isCastingNow(), "not again while it lasts");
		check(tank.getEffectList().getBuffInfoByAbnormalType(AbnormalType.RESURRECTION_SPECIAL) != null, "it lasts");
		System.out.println("HEALERS decisions passed");
	}

	private interface Part
	{
		void run() throws Exception;
	}

	private static int failed;

	/** One run tells about every part that fails. */
	private static void part(String name, Part part)
	{
		long at = System.currentTimeMillis();
		try
		{
			part.run();
		}
		catch (Throwable error)
		{
			failed++;
			System.out.println("HEALERS FAILED " + name);
			error.printStackTrace(System.out);
		}
		System.out.printf("HEALERS %s took %.1f s%n", name, (System.currentTimeMillis() - at) / 1000.);
	}

	public static void main(String[] args)
	{
		try
		{
			if (!Files.isRegularFile(Path.of(".combat-arena"))) throw new IllegalStateException("Use arena.py --family healers");
			new GameServer();
			part("trees", () -> trees());
			for (int job : new int[]{BP, EE, SE}) part("ranks " + job, () -> ranks(party(40, job, job).getFirst()));
			// The third professions, two mages, a tank, a dagger and a gladiator.
			var group = party(78, 50, 97, 105, 112, 12, 27, 5, 8, 2);
			Player bp = group.get(0), ee = group.get(1), se = group.get(2), mage = group.get(3), wizard = group.get(4), tank = group.get(5), knife = group.get(6), blade = group.get(7);
			part("buffs", () -> buffs(ee, mage));
			part("healing", () -> healing(bp, ee, se, tank, group));
			part("light", () -> light(bp));
			part("atonement", () -> atonement(bp, tank, group));
			part("debuffs", () -> debuffs(bp, ee, se, tank));
			part("returns", () -> returns(se, ee, mage));
			part("mana", () -> mana(ee, se, mage, group));
			part("salvation", () -> salvation(bp, tank));
			part("hexes", () -> hexes(se));
			part("decisions", () -> decisions(bp, ee, se, mage, wizard, tank, knife, blade));
			part("binding", () -> binding(ee, mage));
			if (failed > 0) throw new AssertionError(failed + " parts failed");
			System.out.println("HEALERS CHECKS PASSED");
			Runtime.getRuntime().halt(0);
		}
		catch (Throwable error)
		{
			error.printStackTrace();
			Runtime.getRuntime().halt(2);
		}
	}
}
