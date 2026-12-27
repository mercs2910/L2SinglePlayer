package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiProphetData.*;
import static org.l2jmobius.gameserver.aibots.CombinedChecks.*;
import static org.l2jmobius.gameserver.aibots.SpoilerChecks.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.data.xml.EnchantSkillTreeData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.WorldObject;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.enums.BodyPart;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.mechanics.events.EventDispatcher;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageReceived;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.EffectScope;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.mechanics.stats.Formulas;
import org.l2jmobius.gameserver.mechanics.stats.Stat;
import org.l2jmobius.gameserver.taskmanagers.AttackStanceTaskManager;

/** Only runs from arena.py --family prophet. Parts by the party argument: solo - the fighting skills, crew - the buffs and the rules of the companion, tank - a live fight, otherwise all. */
public final class ProphetChecks
{
	/** Hot Springs Atrox (76), a mace, a dagger, a bow, the plate and the robe of the grade B. */
	private static final int MOB = 21321, MACE = 175, KNIFE = 234, BOW = 284, PLATE = 2381, ROBE = 2406, ORE = 3031;
	private static final int ACUMEN = 1085, BERSERKER = 1062, HEAVY = 259, FIRE = 1356, WIND = 1357, TURNING = 1412, RESIST_WIND = 1189;
	private static final int[] STEPS = {40, 43, 46, 49, 52, 55, 58, 60, 62, 64, 66, 68, 70, 72, 74};
	private static final Map<Integer, int[]> RANKS = new HashMap<>();
	private static final AiProphet BOT = new AiProphet();
	static
	{
		RANKS.put(LIGHT, new int[]{40, 40, 42, 44, 46, 48, 50, 52, 54, 56, 58, 60, 62, 64, 66, 68, 70, 72, 74});
		RANKS.put(SEAL, new int[]{40});
		RANKS.put(CRUSH, STEPS);
		RANKS.put(CONFESS, new int[]{49, 52, 55, 58, 60, 62, 64, 66, 68, 70, 72, 74, 75});
		RANKS.put(SWEEP, new int[]{52, 55, 58, 60, 62, 64, 66, 68, 70, 72, 74});
		RANKS.put(PULSE, new int[]{60, 62, 64, 66, 68, 70, 72, 74, 75});
		RANKS.put(VERDICT, RANKS.get(CONFESS));
		RANKS.put(BURDEN, new int[]{50, 54, 58, 62, 66, 70, 74});
		RANKS.put(EXCOM, new int[]{45});
		RANKS.put(ANATHEMA, new int[]{56, 64, 72});
		RANKS.put(WARD, new int[]{45});
		RANKS.put(REBUKE, new int[]{64});
		RANKS.put(BRAND, STEPS);
		RANKS.put(BINDING, new int[]{40});
		RANKS.put(STEAL, new int[]{40, 50, 60, 70});
		RANKS.put(COUNTER, new int[]{58, 66, 74});
		RANKS.put(MASS + COUNTER, new int[]{58, 66, 74});
		RANKS.put(RESIST, new int[]{58, 62, 66, 70});
		RANKS.put(EARTH, new int[]{70, 75});
		RANKS.put(MASS + EARTH, new int[]{70, 75});
		RANKS.put(FIRE, new int[]{70, 75});
		RANKS.put(ELEMENTS, new int[]{72});
		RANKS.put(IMMUNITY, new int[]{60, 68, 75});
		RANKS.put(TURNING, new int[]{69});
	}

	private static void trees()
	{
		for (int job : new int[]{17, 98})
		{
			RANKS.forEach((id, levels) -> tree(job, id, levels));
			for (int id = BRANDED; id <= COUNTERED; id++) tree(job, id);
			var tree = SkillTreeData.getInstance().getCompleteClassSkillTree(PlayerClass.getPlayerClass(job));
			check(tree.values().stream().filter(s -> s.getSkillId() == ACUMEN).count() == 7 && tree.values().stream().filter(s -> s.getSkillId() == BERSERKER).count() == 5, "ranks of Acumen and Berserker " + job);
		}
		for (PlayerClass job : PlayerClass.values())
			if (job.getId() != 17 && job.getId() != 98)
				check(SkillTreeData.getInstance().getCompleteClassSkillTree(job).values().stream().noneMatch(s -> s.getSkillId() >= LIGHT && s.getSkillId() <= COUNTERED
					|| s.getSkillId() == MASS + COUNTER || s.getSkillId() == MASS + EARTH), job + " knows the Prophet");
		System.out.println("PROPHET trees passed");
	}

	private static void ranks(Player p)
	{
		for (int level : new int[]{40, 45, 50, 52, 56, 58, 60, 64, 66, 68, 69, 70, 72, 74, 75})
		{
			if (level > p.getLevel()) advance(p, level);
			RANKS.forEach((id, at) -> {
				int known = 0;
				for (int need : at) if (need <= level) known++;
				check(p.getSkillLevel(id) == known, "level " + level + " skill " + id + " rank " + p.getSkillLevel(id) + " of " + known);
			});
			check(p.getSkillLevel(ACUMEN) == (level < 45 ? 5 : level < 50 ? 6 : 7), "Acumen at " + level + ": " + p.getSkillLevel(ACUMEN));
			check(p.getSkillLevel(BERSERKER) == (level < 46 ? 3 : level < 52 ? 4 : 5), "Berserker at " + level + ": " + p.getSkillLevel(BERSERKER));
		}
		System.out.println("PROPHET ranks at 40-75 passed");
	}

	// The fighting skills.

	private static void hit(Player p, Creature target, int id)
	{
		p.getKnownSkill(id).activateSkill(p, List.<WorldObject>of(target));
	}

	/** The damage of one use against full HP; without a miss. */
	private static double blow(Player p, Creature target, int id)
	{
		for (int i = 0; i < 50; i++)
		{
			target.setCurrentHp(target.getMaxHp());
			target.setCurrentCp(target.getMaxCp());
			double full = target.getCurrentHp() + target.getCurrentCp();
			hit(p, target, id);
			double dealt = full - target.getCurrentHp() - target.getCurrentCp();
			if (dealt > 1) return dealt;
		}
		throw new AssertionError(id + " never hits");
	}

	private static void seal(Player p, Creature target)
	{
		skill(SEAL, 1).applyEffects(p, target);
		check(target.isAffectedBySkill(SEAL), "sealed");
	}

	/** What may be resisted. */
	private static void land(Player p, Creature target, int id)
	{
		for (int i = 0; i < 500 && !target.isAffectedBySkill(id); i++) p.getKnownSkill(id).applyEffects(p, target);
		check(target.isAffectedBySkill(id), id + " lands");
	}

	/** The time of an effect; the stock mastery of skills sometimes doubles it. */
	private static double time(Creature c, int id)
	{
		BuffInfo info = c.getEffectList().getBuffInfoBySkillId(id);
		return info == null ? 0 : info.getAbnormalTime() == 2 * info.getSkill().getAbnormalTime() ? info.getAbnormalTime() / 2. : info.getAbnormalTime();
	}

	private static void sealing(Player p) throws Exception
	{
		CombatArena.gear(p, MACE);
		clear(p);
		Monster mob = mob(p, MOB, 40);
		double holy = mob.calcStat(Stat.HOLY_RES, 100);
		cast(p, mob, SEAL);
		check(time(mob, SEAL) == 20 && mob.calcStat(Stat.HOLY_RES, 100) == holy - 10, "Seal of Judgment 20 s, holy -10");
		check(!mob.isAffectedBySkill(BOUND), "no Binding Judgment without Dryad Root");
		for (int i = 0; i < 200; i++)
		{
			clear(mob);
			hit(p, mob, SEAL);
			check(mob.isAffectedBySkill(SEAL), "Seal of Judgment never fails");
		}

		// Sacred Brand: only under the Seal, 78 a second for 5 seconds, renewed and not added up.
		for (int id : new int[]{LIGHT, CRUSH})
		{
			clear(mob);
			blow(p, mob, id);
			check(!mob.isAffectedBySkill(BRANDED), "no brand without the Seal " + id);
			seal(p, mob);
			blow(p, mob, id);
			blow(p, mob, id);
			check(time(mob, BRANDED) == 5 && mob.getEffectList().getDebuffs().stream().filter(i -> i.getSkill().getId() == BRANDED).count() == 1, "one brand of 5 s " + id);
			mob.setCurrentHp(mob.getMaxHp() * .9);
			double from = mob.getCurrentHp();
			Thread.sleep(2600);
			double burnt = from - mob.getCurrentHp();
			System.out.printf("PROPHET brand of %d burns %.0f in 2.6 s%n", id, burnt);
			check(burnt > 100 && burnt < 300, "78 a second " + burnt);
			await(() -> !mob.isAffectedBySkill(BRANDED), "the brand burns out");
			check(mob.isAffectedBySkill(SEAL), "the Seal stays");
		}
		for (int id : new int[]{CONFESS, SWEEP, PULSE, VERDICT})
		{
			clear(mob);
			seal(p, mob);
			blow(p, mob, id);
			check(!mob.isAffectedBySkill(BRANDED), "only two skills brand, not " + id);
		}

		// Binding Judgment: the Seal over Dryad Root, for its own Prophet and his weapon, while the root holds.
		clear(mob);
		land(p, mob, ROOT);
		hit(p, mob, SEAL);
		check(mob.isAffectedBySkill(BOUND), "Binding Judgment");
		Skill crush = p.getKnownSkill(CRUSH);
		close(AiProphet.pierce(p, mob, crush), 1 / 1.24, "24% more with a mace");
		close(AiProphet.pierce(p, mob, null), 1 / 1.24, "by hand too");
		CombatArena.gear(p, KNIFE);
		close(AiProphet.pierce(p, mob, null), 1, "nothing with a dagger");
		CombatArena.gear(p, MACE);
		double bound = mean(3000, () -> Formulas.calcPhysDam(p, mob, crush, (byte) 0, false, false));
		mob.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, ROOT);
		close(AiProphet.pierce(p, mob, crush), 1, "over with the root");
		near(bound / mean(3000, () -> Formulas.calcPhysDam(p, mob, crush, (byte) 0, false, false)), 1.24, .02, "the damage of Binding Judgment");

		// Confessor's Strike: 12% of the armour, 20% or 35% back.
		Skill confess = p.getKnownSkill(CONFESS);
		close(AiProphet.pierce(p, mob, confess), .88, "12% of the armour left out");
		for (boolean sealed : new boolean[]{false, true})
		{
			clear(mob);
			if (sealed) seal(p, mob);
			p.setCurrentHp(p.getMaxHp() * .2);
			double hp = p.getCurrentHp(), dealt = blow(p, mob, CONFESS);
			near((p.getCurrentHp() - hp) / dealt, sealed ? .35 : .2, .1, "HP back, sealed " + sealed);
		}
		p.setCurrentHp(p.getMaxHp());

		// The weapon.
		for (int id : new int[]{CRUSH, CONFESS, SWEEP, PULSE})
		{
			CombatArena.gear(p, KNIFE);
			check(p.getKnownSkill(id).checkCondition(p, mob, false) == (id == PULSE), "dagger " + id);
			CombatArena.gear(p, MACE);
			check(p.getKnownSkill(id).checkCondition(p, mob, false), "mace " + id);
			check(p.getKnownSkill(id).getBaseCritRate() == (id == PULSE ? 0 : 15) && p.getKnownSkill(id).ignoreShield() == (id != PULSE), "critical and shield " + id);
		}
		mob.deleteMe();
		System.out.println("PROPHET Seal, Brand, Binding and Confessor's Strike passed");
	}

	private static void power(Player p, Player victim)
	{
		Monster mob = mob(p, MOB, 40);
		int[][] of = {{LIGHT, 39, 25, 87, 55}, {CRUSH, 738, 531, 3653, 2630}, {CONFESS, 1380, 993, 3872, 2788}, {SWEEP, 1407, 1082, 3562, 2740}, {PULSE, 2694, 2694, 4000, 4000}};
		for (int[] s : of)
			for (int last = 0; last < 2; last++)
			{
				Skill at = skill(s[0], last == 0 ? 1 : RANKS.get(s[0]).length);
				close(at.getPower(p, mob, false, true), s[1 + 2 * last], "power against monsters " + at);
				close(at.getPower(p, victim, true, false), s[2 + 2 * last], "power against players " + at);
			}
		Skill verdict = p.getKnownSkill(VERDICT);
		double full = verdict.getPower();
		for (boolean sealed : new boolean[]{false, true})
			for (double life : new double[]{.9, .2})
			{
				clear(mob);
				if (sealed) seal(p, mob);
				mob.setCurrentHp(mob.getMaxHp() * life);
				close(verdict.getPower(p, mob, false, true), full * (life > .3 ? .7 : sealed ? 1.15 : 1), "Final Verdict at " + life + ", sealed " + sealed);
			}
		check(blow(p, mob, VERDICT) > 50, "Final Verdict hurts");
		check(p.getKnownSkill(SWEEP).getReuseDelay() == 8000 && p.getKnownSkill(PULSE).getReuseDelay() == 15000 && p.getKnownSkill(REBUKE).getReuseDelay() == 30000
			&& p.getKnownSkill(EXCOM).getReuseDelay() == 18000 && p.getKnownSkill(ANATHEMA).getReuseDelay() == 30000 && p.getKnownSkill(WARD).getReuseDelay() == 150000, "reuse");
		for (int id : new int[]{SWEEP, PULSE, EXCOM, ANATHEMA, WARD, REBUKE}) check(AiFamily.anyFixed(id), "fixed reuse " + id);
		mob.deleteMe();
		System.out.println("PROPHET power passed");
	}

	private static void areas(Player p, Player victim)
	{
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 1200)) m.deleteMe();
		p.setHeading(0);
		var mobs = new java.util.ArrayList<Monster>();
		for (int i = 0; i < 24; i++)
		{
			Monster m = mob(p, MOB, 30 + (i % 8) * 20);
			m.setXYZ(m.getX(), p.getY() + (i / 8 - 1) * 30, p.getZ());
			mobs.add(m);
		}
		Monster behind = mob(p, MOB, -60), wide = mob(p, MOB, 100), far = mob(p, MOB, 460);
		wide.setXYZ(wide.getX(), p.getY() + 160, p.getZ());
		p.setTarget(mobs.getFirst());
		for (int id : new int[]{SWEEP, PULSE})
		{
			int min = 100, max = 0;
			boolean back = false, side = false;
			for (int i = 0; i < 400; i++)
			{
				var found = p.getKnownSkill(id).getTargetList(p);
				check(new HashSet<>(found).size() == found.size() && !found.contains(far) && !found.contains(p), "targets of " + id);
				back |= found.contains(behind);
				side |= found.contains(wide);
				min = Math.min(min, found.size());
				max = Math.max(max, found.size());
			}
			System.out.println("PROPHET area " + id + ": " + min + ".." + max);
			check(min == 6 && max == 18 && back == (id == PULSE), "6-18 targets of " + id + ": " + min + ".." + max + ", behind " + back);
			check(id == PULSE || !side, "a strip of 150");
		}

		// The Seal goes from one monster to three neighbours.
		for (Monster m : mobs) clear(m);
		Monster first = mobs.get(3);
		blow(p, first, SWEEP);
		check(mobs.stream().noneMatch(m -> m.isAffectedBySkill(SEAL)), "nothing to spread");
		seal(p, first);
		blow(p, first, SWEEP);
		check(mobs.stream().filter(m -> m.isAffectedBySkill(SEAL)).count() == 4, "the Seal on three more: " + mobs.stream().filter(m -> m.isAffectedBySkill(SEAL)).count());
		check(!first.isAffectedBySkill(CRACKED), "the armour of a monster stays");
		// Sanctuary Pulse slows only the sealed.
		Monster free = mobs.stream().filter(m -> !m.isAffectedBySkill(SEAL)).findFirst().orElseThrow();
		double speed = slope(first, Stat.POWER_ATTACK_SPEED), cast = slope(first, Stat.MAGIC_ATTACK_SPEED);
		blow(p, first, PULSE);
		blow(p, free, PULSE);
		check(time(first, SLOWED) == 5 && !free.isAffectedBySkill(SLOWED), "slows the sealed");
		close(slope(first, Stat.POWER_ATTACK_SPEED), speed * .92, "attack speed -8%");
		close(slope(first, Stat.MAGIC_ATTACK_SPEED), cast * .92, "casting speed -8%");
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 1200)) m.deleteMe();

		// A player loses armour instead.
		clear(victim);
		double defence = slope(victim, Stat.POWER_DEFENCE);
		blow(p, victim, SWEEP);
		close(slope(victim, Stat.POWER_DEFENCE), defence, "not without the Seal");
		seal(p, victim);
		blow(p, victim, SWEEP);
		close(slope(victim, Stat.POWER_DEFENCE), defence * .9, "armour of a player -10%");
		check(time(victim, CRACKED) == 5, "for 5 s");
		clear(victim);
		System.out.println("PROPHET areas passed");
	}

	private static void curses(Player p, List<Player> group, Player victim) throws Exception
	{
		clear(victim);
		double speed = slope(victim, Stat.MAGIC_ATTACK_SPEED), magic = slope(victim, Stat.MAGIC_ATTACK);
		land(p, victim, BURDEN);
		close(slope(victim, Stat.MAGIC_ATTACK_SPEED), speed * .85, "Burden of Heresy");
		close(slope(victim, Stat.MAGIC_ATTACK), magic, "no magic lost without the Seal");
		seal(p, victim);
		close(slope(victim, Stat.MAGIC_ATTACK), magic * .81, "the root of 0.81 is 10% of the damage");
		check(time(victim, BURDEN) == 30, "Burden lasts 30 s");

		// Excommunication: healing and regeneration.
		clear(victim);
		double regen = slope(victim, Stat.REGENERATE_HP_RATE), cp = slope(victim, Stat.REGENERATE_CP_RATE);
		hit(p, victim, EXCOM);
		check(time(victim, EXCOM) == 6, "Excommunication 6 s");
		for (boolean sealed : new boolean[]{false, true})
		{
			if (sealed) seal(p, victim);
			double share = sealed ? .65 : .75;
			near(slope(victim, Stat.REGENERATE_HP_RATE), regen * share, .001, "regeneration of HP");
			near(slope(victim, Stat.REGENERATE_CP_RATE), cp * share, .001, "regeneration of CP");
			for (boolean life : new boolean[]{true, false})
			{
				double old = (life ? victim.getMaxHp() : victim.getMaxCp()) * .2;
				if (life) { victim.setCurrentHp(1); clearHeal(victim, old, true, share); }
				else { victim.setCurrentCp(0); clearHeal(victim, old, false, share); }
			}
		}
		clear(victim);
		victim.setCurrentHp(100);
		victim.setCurrentHp(1100);
		near(victim.getCurrentHp(), 1100, .001, "healed in full afterwards");

		// Anathema: only on the sealed, and then no buff.
		Skill anathema = p.getKnownSkill(ANATHEMA);
		check(!anathema.checkCondition(p, victim, false), "Anathema asks for the Seal");
		skill(1068, 1).applyEffects(p, victim);
		seal(p, victim);
		check(anathema.checkCondition(p, victim, false), "Anathema on the sealed");
		hit(p, victim, ANATHEMA);
		check(time(victim, ANATHEMA) == 6, "Anathema 6 s");
		skill(1040, 1).applyEffects(p, victim);
		check(!victim.isAffectedBySkill(1040) && victim.isAffectedBySkill(1068), "no new buff, the old ones stay");
		land(p, victim, BURDEN); // A curse still does.
		victim.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, ANATHEMA);
		skill(1040, 1).applyEffects(p, victim);
		check(victim.isAffectedBySkill(1040), "a buff afterwards");
		clear(victim);

		// Testament Ward: what its Prophet gave is not cancelled, what others gave is.
		Player friend = group.get(1), other = group.get(2);
		clear(friend);
		skill(1040, 1).applyEffects(p, friend);
		skill(1068, 1).applyEffects(other, friend);
		int own = 0, foreign = 0, warded = 0;
		for (int i = 0; i < 600; i++)
		{
			if (i == 300) cast(p, friend, WARD);
			for (BuffInfo b : Formulas.calcCancelEffects(victim, friend, skill(1056, 1), "buff", 100, 20))
				if (b.getSkill().getId() == 1068) foreign++;
				else if (b.getSkill().getId() == 1040) { if (i < 300) own++; else warded++; }
		}
		System.out.println("PROPHET cancels: own " + own + ", warded " + warded + ", of others " + foreign);
		check(own > 0 && warded == 0 && foreign > own, "Testament Ward");
		check(time(friend, WARD) == 30 && friend.getEffectList().getBuffCount() == 2, "30 s and no place among the buffs");
		check(!p.getKnownSkill(WARD).getTargetList(p, false, p).contains(p), "not on oneself");
		clear(friend);
		System.out.println("PROPHET curses and Testament Ward passed");
	}

	private static void clearHeal(Player victim, double amount, boolean life, double share)
	{
		double old = life ? victim.getCurrentHp() : victim.getCurrentCp();
		if (life) victim.setCurrentHp(old + amount);
		else victim.setCurrentCp(old + amount);
		near((life ? victim.getCurrentHp() : victim.getCurrentCp()) - old, amount * share, .02, "healed, life " + life);
	}

	private static void rebuke(Player p, Player friend) throws Exception
	{
		Monster mob = mob(p, MOB, 40);
		cast(p, friend, REBUKE);
		check(time(friend, REBUKE) == 5, "Guardian's Rebuke 5 s");
		double speed = slope(mob, Stat.POWER_ATTACK_SPEED), defence = slope(mob, Stat.POWER_DEFENCE);
		friend.notifyDamageReceived(10, mob, skill(1177, 1), false, false);
		friend.notifyDamageReceived(10, mob, skill(BRANDED, 1), false, true);
		check(friend.isAffectedBySkill(REBUKE) && !mob.isAffectedBySkill(SEAL), "neither magic nor burning");
		friend.notifyDamageReceived(10, mob, null, false, false);
		check(!friend.isAffectedBySkill(REBUKE) && mob.isAffectedBySkill(SEAL) && mob.isAffectedBySkill(CHECKED) && !mob.isAffectedBySkill(EXPOSED), "the first blow");
		close(slope(mob, Stat.POWER_ATTACK_SPEED), speed * .77, "attack speed -23%");
		mob.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, CHECKED);
		friend.notifyDamageReceived(10, mob, null, false, false);
		check(!mob.isAffectedBySkill(CHECKED), "only the first");
		skill(REBUKE, 1).applyEffects(p, friend);
		friend.notifyDamageReceived(10, mob, null, false, false);
		check(mob.isAffectedBySkill(EXPOSED) && time(mob, EXPOSED) == 5, "a sealed one is exposed");
		near(slope(mob, Stat.POWER_DEFENCE), defence / 1.12, .001, "12% more damage");
		mob.deleteMe();
		friend.setCurrentHp(friend.getMaxHp());
		System.out.println("PROPHET Guardian's Rebuke passed");
	}

	private static double mana(Player p, Runnable what)
	{
		Skill back = skill(STOLEN, p.getSkillLevel(STEAL));
		p.removeTimeStamp(back);
		p.enableSkill(back);
		p.setCurrentMp(100);
		what.run();
		return p.getCurrentMp() - 100;
	}

	private static void steal(Player p)
	{
		Monster mob = mob(p, MOB, 40);
		int hands = 0, strikes = 0, light = 0, weak = 0, blows = 0;
		Runnable hand = () -> EventDispatcher.getInstance().notifyEvent(new OnCreatureDamageDealt(p, mob, 100, null, false, false), p);
		for (int i = 0; i < 3000; i++)
		{
			double got = mana(p, hand);
			if (got > 1) { hands++; near(got, 80, .02, "80 MP"); }
			if (mana(p, () -> EventDispatcher.getInstance().notifyEvent(new OnCreatureDamageDealt(p, mob, 29, null, false, false), p)) > 1) weak++;
		}
		for (int i = 0; i < 1500; i++)
		{
			mob.setCurrentHp(mob.getMaxHp());
			int id = new int[]{CRUSH, CONFESS, SWEEP, PULSE}[i % 4];
			double got = mana(p, () -> hit(p, mob, id));
			if (mob.getCurrentHp() < mob.getMaxHp()) blows++;
			if (got > 1) strikes++;
			if (i % 5 == 0 && mana(p, () -> hit(p, mob, LIGHT)) > 1) light++;
		}
		System.out.println("PROPHET Steal Mana: by hand " + hands + " of 3000, by strikes " + strikes + " of " + blows);
		check(hands > 290 && hands < 430 && weak == 0 && light == 0, "12% by hand, not under 30 damage " + weak + ", not by Light " + light);
		// A strike is damage too: the 12% of the passive do not come on top of its 20%.
		near(strikes / (double) blows, .2, .2, "20% of the strikes");
		int twice = 0;
		p.setCurrentMp(100);
		for (int i = 0; i < 200; i++) hand.run();
		check(p.getCurrentMp() - 100 < 85, "once in 3 seconds " + (p.getCurrentMp() - 100));
		mob.deleteMe();
		p.setCurrentMp(p.getMaxMp());
		System.out.println("PROPHET Steal Mana passed");
	}

	// The buffs.

	/** A weapon sets the attack outright: only empty hands show the percents. */
	private static void disarm(Player p)
	{
		p.getInventory().unEquipItemInBodySlot(BodyPart.R_HAND);
		p.getInventory().unEquipItemInBodySlot(BodyPart.LR_HAND);
		check(p.getActiveWeaponInstance() == null, "empty hands");
	}

	private static void boosts(Player p)
	{
		CombatArena.gear(p, ROBE);
		disarm(p);
		clear(p);
		double[] acumen = {1.15, 1.18, 1.2, 1.23, 1.25, 1.28, 1.3};
		int[] mp = {20, 25, 30, 35, 40, 45, 50}, less = {30, 35, 40, 45, 50};
		double cast = slope(p, Stat.MAGIC_ATTACK_SPEED);
		for (int n = 0; n < 7; n++)
		{
			Skill s = skill(ACUMEN, n + 1);
			s.applyEffects(p, p);
			close(slope(p, Stat.MAGIC_ATTACK_SPEED), cast * acumen[n], "Acumen " + (n + 1));
			check(s.getMpConsume() + s.getMpInitialConsume() == mp[n] && time(p, ACUMEN) == 1200, "price and time of Acumen " + (n + 1) + ": " + time(p, ACUMEN));
			clear(p);
		}
		Stat[] stats = {Stat.MAGIC_ATTACK, Stat.POWER_ATTACK, Stat.POWER_ATTACK_SPEED, Stat.MAGIC_ATTACK_SPEED, Stat.MAGIC_DEFENCE, Stat.POWER_DEFENCE};
		double[] from = {1.1, 1.05, 1.05, 1.05, .9, .95}, to = {1.16, 1.08, 1.08, 1.08, .84, .92}, old = new double[6];
		for (int i = 0; i < 6; i++) old[i] = slope(p, stats[i]);
		for (int n = 0; n < 5; n++)
		{
			Skill s = skill(BERSERKER, n + 1);
			s.applyEffects(p, p);
			for (int i = 0; i < 6; i++) near(slope(p, stats[i]), old[i] * (from[i] + (to[i] - from[i]) * n / 4), .0011, "Berserker " + (n + 1) + " " + stats[i]);
			check(s.getMpConsume() + s.getMpInitialConsume() == less[n] && time(p, BERSERKER) == 1200, "price and time of Berserker " + (n + 1));
			clear(p);
		}
		// The enchant routes still start from the last rank.
		for (int id : new int[]{ACUMEN, BERSERKER})
			check(EnchantSkillTreeData.getInstance().getAvailableEnchantSkills(p).stream().filter(e -> e.getId() == id && e.getLevel() % 40 == 21 && e.getBaseLevel() == p.getSkillLevel(id)).count() == 2, "both routes of " + id);
		skill(ACUMEN, 101).applyEffects(p, p);
		close(slope(p, Stat.MAGIC_ATTACK_SPEED), cast * 1.3, "enchanted Acumen");
		clear(p);
		skill(BERSERKER, 101).applyEffects(p, p);
		close(slope(p, Stat.POWER_ATTACK), old[1] * 1.08, "enchanted Berserker");
		clear(p);

		CombatArena.gear(p, PLATE);
		Skill heavy = p.removeSkill(HEAVY);
		double speed = slope(p, Stat.MAGIC_ATTACK_SPEED), hit = slope(p, Stat.POWER_ATTACK_SPEED), regen = slope(p, Stat.REGENERATE_MP_RATE);
		p.addSkill(heavy, false);
		near(slope(p, Stat.MAGIC_ATTACK_SPEED), speed * 1.9, .001, "Heavy Armor Mastery, casting");
		near(slope(p, Stat.POWER_ATTACK_SPEED), hit * 1.25, .001, "Heavy Armor Mastery, attack");
		near(slope(p, Stat.REGENERATE_MP_RATE), regen * 1.2, .001, "Heavy Armor Mastery, mana");
		CombatArena.gear(p, ROBE);
		System.out.println("PROPHET Acumen, Berserker and Heavy Armor Mastery passed");
	}

	private static void prophecies(Player p, Player friend, List<Player> group) throws Exception
	{
		p.getInventory().addItem(ItemProcessType.REWARD, ORE, 500, p, null);
		disarm(friend);
		clear(friend);
		Stat[] common = {Stat.PHYSICAL_SKILL_POWER, Stat.POWER_ATTACK, Stat.POWER_DEFENCE, Stat.POWER_ATTACK_SPEED, Stat.MAGIC_ATTACK, Stat.MAGIC_DEFENCE, Stat.MAGIC_ATTACK_SPEED, Stat.MOVE_SPEED};
		double[][] gain = {{1.03, 1.03, 1.06, 1.05, 1.06, 1.06, 1.05, .9}, {1.05, 1.05, 1.1, 1.08, 1.1, 1.1, 1.08, .9}};
		Stat[] own = {Stat.MAX_MP, Stat.MAX_HP, Stat.REGENERATE_HP_RATE, Stat.CRITICAL_DAMAGE, Stat.CRITICAL_RATE, Stat.MAGIC_CRIT_DMG};
		double[] plain = new double[common.length], before = new double[own.length];
		for (int i = 0; i < common.length; i++) plain[i] = slope(friend, common[i]);
		for (int i = 0; i < own.length; i++) before[i] = slope(friend, own[i]);
		double aim = friend.calcStat(Stat.ACCURACY_COMBAT, 100), vampire = friend.calcStat(Stat.ABSORB_DAMAGE_PERCENT, 0), magic = friend.calcStat(Stat.MCRITICAL_RATE, 10), firm = friend.calcStat(Stat.DEBUFF_VULN, 0);
		Map<Integer, double[][]> special = Map.of(
			FIRE, new double[][]{{1.12, 1, 1.12, 1.06, 1, 1}, {1.2, 1, 1.2, 1.1, 1, 1}},
			EARTH, new double[][]{{1, 1.1, 1, 1.06, 1, 1}, {1, 1.15, 1, 1.1, 1, 1}},
			WIND, new double[][]{{1, 1.1, 1, 1, 1.1, 1.06}, {1, 1.15, 1, 1, 1.15, 1.1}},
			MASS + EARTH, new double[][]{{1, 1.1, 1, 1.06, 1, 1}, {1, 1.15, 1, 1.1, 1, 1}});
		for (var one : special.entrySet())
			for (int n = 0; n < 2; n++)
			{
				int id = one.getKey();
				Skill s = skill(id, n + 1);
				clear(friend);
				skill(id == FIRE ? EARTH : FIRE, 2 - n).applyEffects(p, friend);
				s.applyEffects(p, friend);
				check(time(friend, id) == 1200 && friend.getEffectList().getBuffCount() == 1, "one prophecy at a time " + s);
				for (int i = 0; i < common.length; i++) near(slope(friend, common[i]), plain[i] * gain[n][i], .001, s + " " + common[i]);
				for (int i = 0; i < own.length; i++) near(slope(friend, own[i]), before[i] * one.getValue()[n][i], .001, s + " " + own[i]);
				close(friend.calcStat(Stat.DEBUFF_VULN, 0), firm - (n == 0 ? 8 : 10), s + " resistance to curses");
				boolean mass = id > MASS;
				close(friend.calcStat(Stat.ACCURACY_COMBAT, 100), aim + (id == EARTH || mass ? n + 2 : 0), s + " accuracy");
				close(friend.calcStat(Stat.ABSORB_DAMAGE_PERCENT, 0), vampire + (id == WIND ? n + 2 : 0), s + " vampirism");
				check((friend.calcStat(Stat.MCRITICAL_RATE, 10) > magic) == (id != WIND), s + " magic critical");
				check(s.getItemConsumeId() == ORE && s.getItemConsumeCount() == (n + 1) * (mass ? 25 : 5) && s.getMpConsume() + s.getMpInitialConsume() == (mass ? 216 : 72)
					&& s.getReuseDelay() == 300000, s + " price");
			}
		for (Player m : group) clear(m);
		long had = p.getInventory().getInventoryItemCount(ORE, -1);
		cast(p, friend, EARTH);
		check(friend.isAffectedBySkill(EARTH) && !p.isAffectedBySkill(EARTH) && p.getInventory().getInventoryItemCount(ORE, -1) == had - 10, "a real Prophecy of Earth, 10 ore");
		cast(p, p, MASS + EARTH);
		check(group.stream().allMatch(m -> m.isAffectedBySkill(MASS + EARTH)) && p.getInventory().getInventoryItemCount(ORE, -1) == had - 60, "Revelation of Earth for the party, 50 ore");
		for (Player m : group) clear(m);
		System.out.println("PROPHET prophecies passed");
	}

	private static void wards(Player p, Player friend, List<Player> group, Player victim) throws Exception
	{
		clear(friend);
		Stat[] res = {Stat.EARTH_RES, Stat.FIRE_RES, Stat.WATER_RES, Stat.WIND_RES};
		double[] base = new double[4];
		for (int i = 0; i < 4; i++) base[i] = friend.calcStat(res[i], 0);
		for (int n = 0; n < 4; n++)
		{
			skill(RESIST, n + 1).applyEffects(p, friend);
			for (int i = 0; i < 4; i++) close(friend.calcStat(res[i], 0), base[i] + (i == 0 ? 8 + 4 * n : -2 - n), "Resist Earth " + (n + 1) + " " + res[i]);
		}
		skill(RESIST_WIND, 1).applyEffects(p, friend);
		check(friend.isAffectedBySkill(RESIST) != friend.isAffectedBySkill(RESIST_WIND), "Resist Earth or Resist Wind");
		clear(friend);
		cast(p, friend, ELEMENTS);
		for (int i = 0; i < 4; i++) close(friend.calcStat(res[i], 0), base[i] + 15, "Elemental Protection " + res[i]);
		check(time(friend, ELEMENTS) == 1200, "20 minutes");

		// Counter Critical: the armour, the answer in half of the blows and only with a melee weapon.
		Monster mob = mob(p, MOB, 40);
		double guard = slope(friend, Stat.DEFENCE_CRITICAL_DAMAGE);
		for (int n = 1; n <= 3; n++)
		{
			skill(COUNTER, n).applyEffects(p, friend);
			near(slope(friend, Stat.DEFENCE_CRITICAL_DAMAGE), guard * (1 - n * .05), .001, "critical damage taken " + n);
		}
		CombatArena.gear(friend, MACE);
		double crit = slope(friend, Stat.CRITICAL_DAMAGE);
		int answers = 0;
		for (int i = 0; i < 1000; i++)
		{
			EventDispatcher.getInstance().notifyEvent(new OnCreatureDamageReceived(mob, friend, 100, null, false, false), friend);
			if (!friend.isAffectedBySkill(COUNTERED)) continue;
			if (answers++ == 0)
			{
				close(slope(friend, Stat.CRITICAL_DAMAGE), crit * 1.35, "critical damage +35%");
				check(time(friend, COUNTERED) == 15, "15 s");
				CombatArena.gear(friend, BOW);
				near(slope(friend, Stat.CRITICAL_DAMAGE), slopeWithout(friend), .001, "nothing for a bow");
				CombatArena.gear(friend, MACE);
			}
			friend.stopSkillEffects(SkillFinishType.REMOVED, COUNTERED);
		}
		check(answers > 440 && answers < 560, "half of the blows: " + answers);
		mob.deleteMe();
		for (Player m : group) clear(m);
		cast(p, p, MASS + COUNTER);
		check(group.stream().allMatch(m -> m.isAffectedBySkill(MASS + COUNTER)), "Mass Counter Critical");
		check(!AiPartyEffects.allowed(COUNTER, p, victim) && AiPartyEffects.allowed(COUNTER, p, friend), "only the own party");
		cast(p, friend, ELEMENTS);
		cast(p, friend, IMMUNITY);
		check(time(friend, IMMUNITY) == 20, "Mystic Immunity 20 s");
		for (int i = 0; i < 100; i++) hit(p, friend, BURDEN);
		check(!friend.isAffectedBySkill(BURDEN), "no curse through Mystic Immunity");
		check(p.getKnownSkill(IMMUNITY).getReuseDelay() == 150000, "reuse of Mystic Immunity");
		var party = p.getParty();
		friend.leaveParty();
		check(!friend.isAffectedBySkill(MASS + COUNTER) && !friend.isAffectedBySkill(ELEMENTS) && !friend.isAffectedBySkill(IMMUNITY) && group.get(2).isAffectedBySkill(MASS + COUNTER), "who leaves, loses them");
		friend.joinParty(party);
		for (Player m : group) clear(m);
		System.out.println("PROPHET wards passed");
	}

	private static double slopeWithout(Player p)
	{
		BuffInfo info = p.getEffectList().getBuffInfoBySkillId(COUNTERED);
		p.stopSkillEffects(SkillFinishType.REMOVED, COUNTERED);
		double plain = slope(p, Stat.CRITICAL_DAMAGE);
		info.getSkill().applyEffects(p, p);
		return plain;
	}

	private static void turning(Player p, Player victim) throws Exception
	{
		clear(victim);
		victim.setCurrentHpMp(victim.getMaxHp(), victim.getMaxMp());
		Skill slow = victim.getAllSkills().stream().filter(s -> s.isActive() && s.isMagic() && s.getHitTime() >= 2500 && s.getItemConsumeId() == 0).findFirst().orElseThrow();
		for (int i = 0; i < 25; i++)
		{
			victim.setCurrentMp(victim.getMaxMp());
			victim.removeTimeStamp(slow);
			victim.enableSkill(slow);
			victim.setTarget(slow.isDebuff() || slow.isDamage() ? p : victim);
			check(victim.useMagic(slow, false, true), "starts " + slow);
			await(victim::isCastingNow, "casting " + slow);
			hit(p, victim, TURNING);
			check(!victim.isCastingNow(), "Spell Turning always breaks it");
		}
		System.out.println("PROPHET Spell Turning passed");
	}

	// The companion.

	private static int choice(AiBattle battle, Player p)
	{
		AiBuffs.Cast cast = BOT.choose(battle, p, System.currentTimeMillis());
		return cast == null ? 0 : cast.skill().getId();
	}

	private static void ready(Player p)
	{
		for (int id : new int[]{SEAL, SWEEP, PULSE, VERDICT, REBUKE, COUNTER, CRUSH, CONFESS, LIGHT})
		{
			Skill s = p.getKnownSkill(id);
			p.removeTimeStamp(s);
			p.enableSkill(s);
		}
		p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
	}

	private static AiBattle state(List<Player> group, List<Monster> mobs, Monster focus, boolean danger, int lowest)
	{
		AiBattle battle = new AiBattle();
		battle.view = new AiBattle.View(group, mobs, focus, false, false, danger, lowest, Map.of(), AiBattleRules.Tactic.FOCUS, System.currentTimeMillis());
		return battle;
	}

	private static void decisions(Player p, List<Player> group) throws Exception
	{
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 1200)) m.deleteMe();
		Player tank = group.getLast();
		CombatArena.gear(p, MACE);
		p.setHeading(0);
		clear(p);
		Monster focus = mob(p, MOB, 60), second = mob(p, MOB, 90), third = mob(p, MOB, 120);
		var mobs = List.of(focus, second, third);
		ready(p);
		check(choice(battle(group, mobs, focus), p) == SEAL, "the Seal first");
		check(choice(state(group, mobs, focus, true, 100), p) == 0 && choice(state(group, mobs, focus, false, 60), p) == 0, "nothing while somebody may die");
		p.setCurrentMp(p.getMaxMp() * .27);
		check(choice(battle(group, mobs, focus), p) == 0, "the mana of the buffs is kept");
		ready(p);
		seal(p, focus);
		check(choice(battle(group, mobs, focus), p) == SWEEP, "Sacred Sweep at a line");
		check(choice(battle(group, List.of(focus, second), focus), p) == 0, "never at one that does not fight");
		Skill sleep = skill(1069, 1);
		var held = new BuffInfo(tank, third, sleep);
		sleep.applyEffectScope(EffectScope.GENERAL, held, false, true);
		third.getEffectList().add(held);
		check(third.isSleeping() && choice(battle(group, mobs, focus), p) == 0, "never at a sleeper");
		clear(third);
		p.disableSkill(p.getKnownSkill(SWEEP), 60_000);
		check(choice(battle(group, mobs, focus), p) == PULSE, "Sanctuary Pulse in a crowd");
		second.deleteMe();
		third.deleteMe();
		var one = List.of(focus);
		check(choice(battle(group, one, focus), p) == 0, "one alone is left to the single strikes");
		focus.setCurrentHp(focus.getMaxHp() * .25);
		check(choice(battle(group, one, focus), p) == VERDICT, "Final Verdict under 30%");
		p.disableSkill(p.getKnownSkill(VERDICT), 60_000);
		focus.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, SEAL);
		check(choice(battle(group, one, focus), p) == 0, "no Seal for a dying one");

		// Guardian's Rebuke, even in danger.
		ready(p);
		focus.setCurrentHp(focus.getMaxHp());
		focus.setTarget(tank);
		focus.addDamageHate(tank, 0, 100);
		focus.getAI().setIntentionAttack(tank);
		focus.stopMove(null);
		tank.setCurrentHp(tank.getMaxHp() * .5);
		AiBuffs.Cast cast = BOT.choose(state(group, one, focus, true, 50), p, System.currentTimeMillis());
		check(cast != null && cast.skill().getId() == REBUKE && cast.target() == tank, "Guardian's Rebuke for the wounded tank");
		tank.setCurrentHp(tank.getMaxHp());
		check(choice(battle(group, one, focus), p) != REBUKE, "not for a healthy one");

		// The ordinary rotation: the strikes with the mace, only Light with a dagger.
		seal(p, focus);
		var auto = AiTactics.autoSkills(p);
		check(auto.containsAll(List.of(LIGHT, CRUSH, CONFESS)) && !auto.contains(SWEEP) && !auto.contains(PULSE), "the rotation " + auto);
		p.getAutoUseSettings().getAutoSkills().clear();
		p.getAutoUseSettings().getAutoSkills().addAll(auto);
		var battle = battle(group, one, focus);
		Skill best = AiBattleSkills.choose(battle, p, focus, p.getKnownSkill(LIGHT), System.currentTimeMillis());
		check(best != null && (best.getId() == CRUSH || best.getId() == CONFESS), "strikes " + best);
		check(AiBattleSkills.choose(state(group, one, focus, false, 60), p, focus, p.getKnownSkill(LIGHT), System.currentTimeMillis()) == null, "not while somebody is wounded");
		focus.deleteMe();

		// Between the fights.
		ready(p);
		for (Player m : group)
		{
			clear(m);
			AttackStanceTaskManager.getInstance().removeAttackStanceTask(m);
		}
		p.abortAttack();
		p.setTarget(null);
		p.getAI().setIntentionActive();
		p.getAI().setAutoAttacking(false);
		await(() -> !p.isInCombat() && !p.isCastingNow() && !p.isAttackingNow(), "calm");
		BOT.rest(p);
		await(() -> tank.isAffectedBySkill(COUNTER), "Counter Critical for the tank");
		await(() -> !p.isCastingNow(), "finished");
		check(group.stream().filter(m -> m.isAffectedBySkill(COUNTER)).count() == 1, "only for the tank");
		ready(p);
		BOT.rest(p);
		check(!p.isCastingNow(), "not again while it lasts");
		clear(tank);
		p.setCurrentMp(p.getMaxMp() * .45);
		BOT.rest(p);
		check(!p.isCastingNow(), "not below half of the mana");
		System.out.println("PROPHET decisions passed, rotation " + auto);
	}

	/** The live scheduler: he marks the common target, walks up and strikes, and keeps the mana of the buffs. */
	private static void fight(Player p, List<Player> group) throws Exception
	{
		for (Player m : group)
		{
			clear(m);
			m.setCurrentHpMp(m.getMaxHp(), m.getMaxMp());
		}
		ready(p);
		Player tank = group.getLast();
		var used = java.util.Collections.synchronizedSet(new java.util.TreeSet<Integer>());
		Monster mob = mob(tank, MOB, 200);
		mob.disableCoreAI(false);
		mob.addDamageHate(tank, 0, 1000);
		mob.setRunning();
		mob.getAI().setIntentionAttack(tank);
		var bots = group.stream().map(m -> AiBotManager.getInstance().getBot(m.getName())).toList();
		for (AiBot bot : bots)
		{
			bot.getCombat().start(bot.getPlayer()); // party() has taken them out of the common fight.
			bot.setHunting(true);
		}
		boolean light = false;
		for (int i = 0; i < 1200 && !(light && used.contains(SEAL) && (used.contains(CRUSH) || used.contains(CONFESS))); i++)
		{
			// Ready every second and stronger than the hammer, it keeps him behind: he walks up to strike only without it.
			if (!light && used.contains(LIGHT) && !p.isCastingNow())
			{
				light = true;
				p.removeSkill(LIGHT, false);
			}
			Skill last = p.getLastSkillCast();
			if (p.isCastingNow() && last != null) used.add(last.getId());
			// The monster has to outlive the Prophet's first strikes.
			if (!mob.isDead()) mob.setCurrentHp(mob.getMaxHp());
			tank.setCurrentHp(tank.getMaxHp());
			Thread.sleep(50);
		}
		System.out.println("PROPHET live fight used " + used);
		check(light && used.contains(SEAL) && (used.contains(CRUSH) || used.contains(CONFESS)), "marks and strikes in a live fight " + used);
		// With 20% of the mana he only watches: what is left belongs to the buffs.
		await(() -> !p.isCastingNow(), "the last strike");
		used.clear();
		for (int i = 0; i < 160; i++)
		{
			p.setCurrentMp(p.getMaxMp() * .2);
			mob.setCurrentHp(mob.getMaxHp());
			tank.setCurrentHp(tank.getMaxHp());
			if (i >= 10 && p.isCastingNow() && p.getLastSkillCast() != null && p.getLastSkillCast().hasNegativeEffect()) used.add(p.getLastSkillCast().getId());
			Thread.sleep(50);
		}
		for (AiBot bot : bots) bot.setHunting(false);
		check(used.isEmpty(), "spends the mana of the buffs " + used);
		System.out.println("PROPHET keeps the mana in a live fight");
		mob.deleteMe();
	}

	public static void main(String[] args)
	{
		try
		{
			if (!Files.isRegularFile(Path.of(".combat-arena"))) throw new IllegalStateException("Use arena.py --family prophet");
			String part = args.length > 1 ? args[1] : "full";
			new GameServer();
			var group = party(78, 1, 98, 9, 2, 5);
			Player p = group.getFirst(), friend = group.get(1), victim = party(78, 2, 12).getFirst();
			boolean all = !List.of("solo", "crew", "tank").contains(part);
			if (all || part.equals("solo"))
			{
				trees();
				ranks(party(40, 3, 17).getFirst());
				sealing(p);
				power(p, victim);
				areas(p, victim);
				curses(p, group, victim);
				rebuke(p, friend);
				steal(p);
			}
			if (all || part.equals("crew"))
			{
				boosts(p);
				prophecies(p, friend, group);
				wards(p, friend, group, victim);
				turning(p, victim);
				decisions(p, group);
			}
			if (all || part.equals("tank")) fight(p, group);
			System.out.println("PROPHET CHECKS PASSED " + part);
			Runtime.getRuntime().halt(0);
		}
		catch (Throwable error)
		{
			error.printStackTrace();
			Runtime.getRuntime().halt(2);
		}
	}
}
