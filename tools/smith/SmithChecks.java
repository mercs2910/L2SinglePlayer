package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiSmithData.*;
import static org.l2jmobius.gameserver.aibots.AiSpoilerData.CRUSHING;
import static org.l2jmobius.gameserver.aibots.AiSpoilerData.LEAP;
import static org.l2jmobius.gameserver.aibots.CombinedChecks.*;
import static org.l2jmobius.gameserver.aibots.SpoilerChecks.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.instance.Servitor;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.type.WeaponType;
import org.l2jmobius.gameserver.mechanics.events.EventDispatcher;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageReceived;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureSkillUse;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.mechanics.stats.Stat;
import org.l2jmobius.gameserver.taskmanagers.AttackStanceTaskManager;

/** Only runs from arena.py --smith: skill trees, what each skill does, the golem, and what the companion does with them. */
public final class SmithChecks
{
	/** Hot Springs Atrox (76), a mace, a dagger, a bow, a pole of the grade B, the plate, the leather and the robe. */
	private static final int MOB = 21321, MACE = 175, KNIFE = 234, BOW = 284, POLE = 97, PLATE = 2381, LEATHER = 2392, ROBE = 2406, ORE = 3031, GOLEM = 25, ROAR = 121;
	private static final Map<Integer, int[]> RANKS = new HashMap<>();
	static
	{
		RANKS.put(WEAPON, new int[]{40, 55, 62, 70});
		RANKS.put(ARMOR, new int[]{40, 55, 62, 70});
		RANKS.put(SPIRIT, new int[]{70});
		RANKS.put(FORGE, new int[]{62, 68, 74});
		RANKS.put(EXPOSE, new int[]{52});
		RANKS.put(CRUSH, new int[]{75});
		RANKS.put(QUAKE, new int[]{68, 70, 72, 74});
		RANKS.put(WRATH, new int[]{62, 64, 66, 68, 70, 72, 74});
		RANKS.put(BRAVE, new int[]{68});
		RANKS.put(PARRY, new int[]{70});
		RANKS.put(RIPOSTE, new int[]{70});
		RANKS.put(SECRET, new int[]{75});
		RANKS.put(REPAIR, new int[]{40});
		RANKS.put(PLATES, new int[]{40, 52, 64});
		RANKS.put(MIGHT, new int[]{43, 55, 67});
	}

	private static void trees()
	{
		RANKS.forEach((id, levels) -> {
			for (int job : new int[]{57, 118}) tree(job, id, levels);
		});
		tree(118, COMBAT, 64, 72, 78);
		tree(57, COMBAT, 64, 72);
		for (int job : new int[]{57, 118})
		{
			tree(job, ROAR, 40, 40, 49, 58, 64, 70);
			tree(job, GOLEM, 28, 36, 43, 49, 55, 60, 64, 68, 72);
			for (int old : new int[]{320, 339, 340, 347, 362, 430, 440}) tree(job, old);
			for (int hidden : new int[]{STUN, FORCE, HEAT, EXPOSED, CANNON, NATURE}) tree(job, hidden);
		}
		for (PlayerClass job : PlayerClass.values())
			if (job.getId() != 57 && job.getId() != 118)
				check(SkillTreeData.getInstance().getCompleteClassSkillTree(job).values().stream().noneMatch(s -> s.getSkillId() >= WEAPON && s.getSkillId() <= MIGHT), job + " knows the smith");
		// The siege golem, the crafting and the armour of the profession are still there.
		for (int id : new int[]{13, 172, 227, 205, 260}) check(SkillTreeData.getInstance().getCompleteClassSkillTree(PlayerClass.MAESTRO).values().stream().anyMatch(s -> s.getSkillId() == id), "lost " + id);
		System.out.println("SMITH trees passed");
	}

	private static void ranks(Player p)
	{
		for (int level : new int[]{40, 52, 55, 62, 68, 70, 74, 75})
		{
			if (level > p.getLevel()) advance(p, level);
			RANKS.forEach((id, at) -> {
				int known = 0;
				for (int need : at) if (need <= level) known++;
				check(p.getSkillLevel(id) == known, "level " + level + " skill " + id + " rank " + p.getSkillLevel(id));
			});
		}
		check(p.getSkillLevel(ROAR) == 6 && p.getSkillLevel(LEAP) == 1 && p.getSkillLevel(CRUSHING) == 15 && p.getSkillLevel(COMBAT) == 2 && p.getSkillLevel(GOLEM) == 9, "the rest at 75");
		check(!SkillTreeData.getInstance().isSkillAllowed(p, skill(320, 1)) && SkillTreeData.getInstance().isSkillAllowed(p, skill(WRATH, 7)), "the check of saved skills");
		System.out.println("SMITH ranks at 40-75 passed");
	}

	private static int hits(Player p, Creature target, int effect, int times)
	{
		int proc = 0;
		for (int i = 0; i < times; i++)
		{
			EventDispatcher.getInstance().notifyEvent(new OnCreatureDamageDealt(p, target, 100, null, i % 2 == 0, false), p);
			Creature on = effect == HEAT ? p : target;
			if (on.isAffectedBySkill(effect))
			{
				proc++;
				clear(on);
			}
		}
		return proc;
	}

	private static void hardened(List<Player> group) throws Exception
	{
		Player p = group.getFirst(), friend = group.get(1);
		int[] attack = {5, 6, 8, 10}, critical = {10, 12, 15, 18}, range = {50, 65, 80, 100}, heavy = {8, 10, 12, 15}, light = {5, 6, 8, 10};
		double[] mana = {2, 2.4, 2.8, 3.2};
		for (int weapon : new int[]{MACE, KNIFE, BOW, POLE})
		{
			CombatArena.gear(friend, weapon);
			clear(friend);
			double atk = slope(friend, Stat.POWER_ATTACK), rate = slope(friend, Stat.CRITICAL_RATE), reach = friend.calcStat(Stat.POWER_ATTACK_RANGE, 500);
			for (int n = 0; n < 4; n++)
			{
				skill(WEAPON, n + 1).applyEffects(p, friend);
				close(slope(friend, Stat.POWER_ATTACK), atk * (1 + attack[n] / 100.), "attack " + weapon);
				close(slope(friend, Stat.CRITICAL_RATE), rate * (1 + (weapon == KNIFE || weapon == POLE ? critical[n] : 0) / 100.), "critical rate " + weapon);
				close(friend.calcStat(Stat.POWER_ATTACK_RANGE, 500), reach + (weapon == BOW ? range[n] : 0), "range " + weapon);
				check(friend.getEffectList().getBuffCount() == 0, "takes no place among the buffs");
			}
		}
		for (int body : new int[]{PLATE, LEATHER, ROBE})
		{
			CombatArena.gear(friend, body);
			clear(friend);
			double defence = slope(friend, Stat.POWER_DEFENCE), evasion = friend.calcStat(Stat.EVASION_RATE, 100), regen = friend.calcStat(Stat.REGENERATE_MP_RATE, 10);
			for (int n = 0; n < 4; n++)
			{
				skill(ARMOR, n + 1).applyEffects(p, friend);
				close(slope(friend, Stat.POWER_DEFENCE), defence * (1 + (body == PLATE ? heavy : light)[n] / 100.), "defence " + body);
				close(friend.calcStat(Stat.EVASION_RATE, 100), evasion + (body == LEATHER ? n + 2 : 0), "evasion " + body);
				double more = friend.calcStat(Stat.REGENERATE_MP_RATE, 10) - regen;
				check(body == ROBE ? more >= mana[n] - .001 : Math.abs(more) < .001, "mana " + body + " " + more);
			}
		}
		Monster mob = mob(p, MOB, 40);
		clear(friend);
		CombatArena.gear(friend, MACE);
		skill(WEAPON, 4).applyEffects(p, friend);
		int blunt = hits(friend, mob, STUN, 3000);
		CombatArena.gear(friend, KNIFE);
		check(hits(friend, mob, STUN, 1000) == 0, "only a blunt weapon stuns");
		System.out.printf("SMITH stuns with %.1f%% of the hits%n", blunt / 30.);
		check(blunt > 200 && blunt < 420, "12% to stun less the resistance " + blunt + " of 3000");
		mob.deleteMe();

		// A full bar of buffs loses nothing to it, nor to the short triggers.
		clear(p);
		int max = p.getStat().getMaxBuffCount();
		List<Integer> full = new ArrayList<>();
		Set<AbnormalType> taken = new HashSet<>();
		for (int id = 1000; id < 1400 && full.size() < max; id++)
		{
			if (SkillData.getInstance().getMaxLevel(id) == 0) continue;
			Skill s = skill(id, 1);
			if (!s.isContinuous() || s.isDebuff() || s.isToggle() || s.isDance() || s.getAbnormalTime() < 600 || !taken.add(s.getAbnormalType()) || s.getAbnormalType().isNone()) continue;
			s.applyEffects(p, p);
			if (p.isAffectedBySkill(id)) full.add(id);
		}
		check(full.size() == max && p.getEffectList().getBuffCount() == max, "a full bar " + full.size() + " of " + max);
		for (int id : new int[]{WEAPON, ARMOR, HEAT, FORCE}) skill(id, 1).applyEffects(p, p);
		check(full.stream().allMatch(p::isAffectedBySkill) && p.getEffectList().getBuffCount() == max, "nothing is pushed out");
		skill(SECRET, 1).applyEffects(p, p);
		check(p.isAffectedBySkill(ARMOR) && !full.stream().allMatch(p::isAffectedBySkill), "an ordinary buff still is, and never at its expense");

		for (Player m : group) clear(m);
		cast(p, p, WEAPON);
		check(group.stream().allMatch(m -> m.isAffectedBySkill(WEAPON)), "the whole party");
		cast(p, p, ARMOR);
		check(group.stream().allMatch(m -> m.isAffectedBySkill(ARMOR) && !m.isAffectedBySkill(WEAPON)), "one of the two");
		var party = p.getParty();
		friend.leaveParty();
		check(!friend.isAffectedBySkill(ARMOR) && group.get(2).isAffectedBySkill(ARMOR), "only the one who left loses it");
		friend.joinParty(party);
		for (Player m : group) clear(m);
		System.out.println("SMITH hardened weapon and armour passed");
	}

	private static void passives(Player p) throws Exception
	{
		Monster mob = mob(p, MOB, 40);
		for (int weapon : new int[]{MACE, POLE})
		{
			CombatArena.gear(p, weapon);
			clear(p);
			for (int n = 1; n <= 3; n++)
			{
				p.addSkill(skill(FORGE, n), false);
				double attack = slope(p, Stat.POWER_ATTACK), rate = p.calcStat(Stat.CRITICAL_RATE, 100);
				p.removeSkill(FORGE);
				boolean blunt = weapon == MACE;
				close(attack, slope(p, Stat.POWER_ATTACK) * (blunt ? 1 + n * .05 : 1), "Forge Guardian attack " + weapon);
				double more = rate - p.calcStat(Stat.CRITICAL_RATE, 100);
				check(blunt ? more >= new int[]{15, 30, 50}[n - 1] - .001 : more == 0, "Forge Guardian critical rate " + weapon + " " + more);
			}
			p.addSkill(skill(FORGE, 3), false);
			int proc = hits(p, mob, HEAT, 4000);
			check(weapon == MACE ? proc > 320 && proc < 480 : proc == 0, "10% of the hits " + weapon + ": " + proc);
		}
		CombatArena.gear(p, MACE);
		double plain = slope(p, Stat.CRITICAL_DAMAGE);
		for (int step : new int[]{7, 9, 11, 13, 15, 15})
		{
			p.makeTriggerCast(skill(HEAT, 1), p);
			close(slope(p, Stat.CRITICAL_DAMAGE), plain * (1 + step / 100.), "a step of the critical damage");
		}
		clear(p);
		double defence = slope(mob, Stat.POWER_DEFENCE), exposed = slope(mob, Stat.DEFENCE_CRITICAL_RATE);
		mob.setTarget(p);
		int proc = 0;
		for (int i = 0; i < 3000; i++)
		{
			EventDispatcher.getInstance().notifyEvent(new OnCreatureDamageReceived(mob, p, 100, null, false, false), p);
			if (!mob.isAffectedBySkill(EXPOSED)) continue;
			proc++;
			close(slope(mob, Stat.POWER_DEFENCE), defence * .8, "exposed defence");
			close(slope(mob, Stat.DEFENCE_CRITICAL_RATE), exposed * 1.3, "exposed to criticals");
			clear(mob);
		}
		check(proc > 150 && proc < 330, "Expose Weak Point " + proc + " of 3000");
		// Mechanist Spirit: a faster hammer, and a chance of power for the very strike.
		double speed = slope(p, Stat.POWER_ATTACK_SPEED), power = slope(p, Stat.PHYSICAL_SKILL_POWER);
		cast(p, p, SPIRIT);
		close(slope(p, Stat.POWER_ATTACK_SPEED), speed * 1.1, "Mechanist Spirit");
		int forced = 0, times = 1200;
		for (int i = 0; i < times; i++)
		{
			int id = new int[]{CRUSHING, 260, CRUSH}[i % 3];
			var use = new OnCreatureSkillUse();
			use.setCaster(p);
			use.setSkill(p.getKnownSkill(id));
			use.setTarget(mob);
			use.setTargets(List.of(mob));
			EventDispatcher.getInstance().notifyEvent(use, p);
			if (!p.isAffectedBySkill(FORCE)) continue;
			forced++;
			close(slope(p, Stat.PHYSICAL_SKILL_POWER), power * 1.25, "power");
			p.stopSkillEffects(SkillFinishType.REMOVED, FORCE);
		}
		check(forced > 130 && forced < 235, "15% of the strikes " + forced + " of " + times);
		clear(p);
		mob.deleteMe();
		System.out.println("SMITH passives passed");
	}

	private static void own(Player p, Player victim) throws Exception
	{
		CombatArena.gear(p, POLE);
		p.setCurrentCp(0);
		double cp = p.getMaxCp();
		cast(p, p, BRAVE);
		double at = p.getCurrentCp();
		check(at >= Math.min(cp, 1000) - 1, "Braveheart at once " + at);
		p.setCurrentCp(0);
		Thread.sleep(6500);
		double after = p.getCurrentCp();
		check(after > 250 && after < 700, "66 CP a second: " + after + " in 6.5 s");
		double defence = slope(p, Stat.POWER_DEFENCE), magic = slope(p, Stat.MAGIC_DEFENCE), speed = slope(p, Stat.POWER_ATTACK_SPEED), run = slope(p, Stat.MOVE_SPEED), aim = p.calcStat(Stat.ACCURACY_COMBAT, 100);
		for (int stance : new int[]{PARRY, RIPOSTE})
		{
			clear(p);
			p.getEffectList().stopAllToggles();
			skill(stance, 1).applyEffects(p, p);
			boolean parry = stance == PARRY;
			close(slope(p, Stat.POWER_DEFENCE), defence * (parry ? 1.15 : 1), "stance defence");
			close(slope(p, Stat.MAGIC_DEFENCE), magic * (parry ? 1.15 : 1), "stance magic defence");
			close(slope(p, Stat.POWER_ATTACK_SPEED), speed * .9, "stance attack speed");
			close(slope(p, Stat.MOVE_SPEED), run * .95, "stance speed");
			close(p.calcStat(Stat.ACCURACY_COMBAT, 100), aim - 3, "stance accuracy");
			close(p.calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0), parry ? 0 : 20, "reflected damage");
			close(p.calcStat(Stat.REFLECT_SKILL_PHYSIC, 0), parry ? 0 : 20, "reflected skills");
		}
		p.getEffectList().stopAllToggles();
		clear(p);
		double power = slope(p, Stat.PHYSICAL_SKILL_POWER), pvp = slope(p, Stat.PVP_PHYSICAL_DMG);
		cast(p, p, SECRET);
		close(slope(p, Stat.PHYSICAL_SKILL_POWER), power * 1.3, "Final Secret");
		close(slope(p, Stat.PVP_PHYSICAL_DMG), pvp * 1.15, "Final Secret against players");
		clear(p);
		Skill combat = p.removeSkill(COMBAT);
		double attack = p.calcStat(Stat.POWER_ATTACK, 1000), most = slope(p, Stat.MAX_CP);
		p.addSkill(combat, false);
		check(p.calcStat(Stat.POWER_ATTACK, 1000) - attack >= 99.9, "Master of Combat " + (p.calcStat(Stat.POWER_ATTACK, 1000) - attack));
		close(slope(p, Stat.MAX_CP), most * 1.05, "Master of Combat CP");
		victim.setCurrentCp(victim.getMaxCp());
		skill(WRATH, 7).applyEffects(p, victim);
		near(victim.getCurrentCp(), victim.getMaxCp() * .7, .02, "Wrath takes 30% of the CP");
		System.out.println("SMITH stances, Braveheart, Final Secret, Wrath passed");
	}

	private static List<Monster> crowd(Player p, int count)
	{
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 900)) m.deleteMe();
		List<Monster> mobs = new ArrayList<>();
		for (int i = 0; i < count; i++)
		{
			Monster mob = mob(p, MOB, 25 + (i % 5) * 12);
			mob.setXYZ(mob.getX(), p.getY() + (i / 5) * 12, p.getZ());
			mobs.add(mob);
		}
		return mobs;
	}

	private static void strikes(Player p) throws Exception
	{
		List<Monster> mobs = crowd(p, 22);
		double plain = slope(mobs.getFirst(), Stat.POWER_DEFENCE), magic = slope(mobs.getFirst(), Stat.MAGIC_DEFENCE);
		for (int id : new int[]{CRUSH, QUAKE})
		{
			CombatArena.gear(p, id == CRUSH ? MACE : POLE);
			clear(p);
			Skill s = p.getKnownSkill(id);
			p.setTarget(mobs.getFirst());
			int min = 100, max = 0;
			for (int i = 0; i < 256; i++)
			{
				var found = s.getTargetList(p);
				min = Math.min(min, found.size());
				max = Math.max(max, found.size());
				check(new HashSet<>(found).size() == found.size(), "nobody twice");
			}
			check(min >= 6 && max <= 19 && max >= 17, id + " strikes " + min + ".." + max);
			for (Monster m : mobs) { clear(m); m.setCurrentHp(m.getMaxHp()); }
			double before = p.getMaxHp();
			cast(p, mobs.getFirst(), id);
			Thread.sleep(200);
			long hurt = mobs.stream().filter(m -> m.getCurrentHp() < m.getMaxHp()).count(), stunned = mobs.stream().filter(Monster::isStunned).count();
			double mean = mobs.stream().filter(m -> m.getCurrentHp() < m.getMaxHp()).mapToDouble(m -> m.getMaxHp() - m.getCurrentHp()).average().orElse(0);
			System.out.printf("SMITH strike %d: %d..%d targets, hurt %d, stunned %d, mean damage %.0f, HP paid %.0f%n", id, min, max, hurt, stunned, mean, before - p.getCurrentHp());
			check(hurt >= 5, "hurts a group " + hurt);
			check(p.getCurrentHp() <= before - s.getHpConsume() + 60, "costs HP");
			check(id == CRUSH || stunned == 0, "Earthquake does not stun");
			for (Monster m : mobs)
				if (m.isStunned())
				{
					near(slope(m, Stat.POWER_DEFENCE), plain * .7, .001, "stunned defence");
					near(slope(m, Stat.MAGIC_DEFENCE), magic * .7, .001, "stunned magic defence");
				}
		}
		CombatArena.gear(p, POLE);
		check(AiTactics.fitsWeapon(p, p.getKnownSkill(QUAKE)) && !AiTactics.fitsWeapon(p, p.getKnownSkill(CRUSH)), "each strike has its weapon");
		for (Monster m : mobs) m.deleteMe();
		System.out.println("SMITH strikes passed");
	}

	private static long ore(Player p)
	{
		return p.getInventory().getInventoryItemCount(ORE, -1);
	}

	private static void golem(Player p, Player tank) throws Exception
	{
		for (int id = 14663; id <= 14701; id++)
		{
			var t = NpcData.getInstance().getTemplate(id);
			int rank = Math.min(9, id - 14662);
			check(t.getSkills().containsKey(CANNON) && !t.getSkills().containsKey(4068) && t.getSkills().containsKey(NATURE) && t.getSkills().containsKey(4121), "skills of the golem " + id);
			check(t.getParameters().getSkillHolder("DDMagic").getSkillId() == CANNON, "its cannon " + id);
			check(rank < 9 || t.getSkills().get(CANNON).getLevel() >= 8, "the cannon of rank 9 " + id);
			check((t.getBaseAttackType() == WeaponType.POLE) == rank >= 5, "two targets from rank 5 " + id);
		}
		for (int level = 1; level <= SkillData.getInstance().getMaxLevel(GOLEM); level++)
			check(skill(GOLEM, level).getItemConsumeId() == ORE && skill(GOLEM, level).getItemConsumeCount() == 20, "called for Spirit Ore " + level);
		CombatArena.gear(p, MACE);
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, 900)) m.deleteMe();
		p.getInventory().addItem(ItemProcessType.REWARD, ORE, 200, p, null);
		check(AiPet.stock(p).containsKey(ORE) && AiPet.stock(p).keySet().stream().noneMatch(AiPet::isPetCrystal), "buys ore and no crystals");
		long had = ore(p);
		p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
		p.setTarget(p);
		check(p.useMagic(p.getKnownSkill(GOLEM), false, true), "calls the golem");
		for (int i = 0; i < 180 && p.getSummon() == null; i++) Thread.sleep(100); // 15 s of the cast.
		check(p.getSummon() != null, "the golem came");
		Servitor golem = p.getSummon().asServitor();
		check(ore(p) == had - 20 && golem.getItemConsume().getId() == ORE && golem.getItemConsume().getCount() == 10 && golem.getItemConsumeInterval() == 240_000, "ore for the call and the upkeep");
		check(golem.getExpMultiplier() == 1 && golem.getId() == 14671 && golem.getSkillLevel(CANNON) == 8, "no share of the experience, the cannon of 8");
		// Its own buffs lie beside the ordinary ones.
		double defence = slope(golem, Stat.POWER_DEFENCE), hp = slope(golem, Stat.MAX_HP), attack = slope(golem, Stat.POWER_ATTACK), speed = slope(golem, Stat.POWER_ATTACK_SPEED);
		cast(p, golem, PLATES);
		cast(p, golem, MIGHT);
		close(slope(golem, Stat.POWER_DEFENCE), defence * 1.05, "golem defence");
		close(slope(golem, Stat.MAX_HP), hp * 1.1, "golem HP");
		close(slope(golem, Stat.POWER_ATTACK), attack * 1.05, "golem attack");
		close(slope(golem, Stat.POWER_ATTACK_SPEED), speed * 1.07, "golem speed");
		skill(1068, 3).applyEffects(p, golem);
		skill(1040, 3).applyEffects(p, golem);
		check(golem.isAffectedBySkill(PLATES) && golem.isAffectedBySkill(MIGHT) && golem.isAffectedBySkill(1068) && golem.isAffectedBySkill(1040), "beside Might and Shield");
		golem.setCurrentHp(golem.getMaxHp() * .5);
		double wounded = golem.getCurrentHp();
		cast(p, golem, REPAIR);
		check(golem.getCurrentHp() >= wounded + golem.getMaxHp() * .075, "repaired by " + (golem.getCurrentHp() - wounded) + " of " + golem.getMaxHp());
		golem.setCurrentHp(golem.getMaxHp());

		// Two at once, and only those that fight.
		Monster main = mob(p, MOB, 60), second = mob(p, MOB, 75), third = mob(p, MOB, 90);
		var mobs = List.of(main, second, third);
		for (Monster m : mobs) m.setXYZ(m.getX(), p.getY() + 10 * mobs.indexOf(m), p.getZ());
		for (boolean fight : new boolean[]{false, true})
		{
			for (Monster m : mobs)
			{
				m.setCurrentHp(m.getMaxHp());
				if (!fight) continue;
				m.addDamageHate(tank, 0, 100);
				m.setTarget(tank);
				m.getAI().setIntentionAttack(tank);
				m.stopMove(null);
			}
			main.addDamageHate(tank, 0, 100);
			golem.setTarget(main);
			golem.doSummonAttack(main);
			// He walks up first and may miss: 5 seconds are too few for a slow golem.
			long from = System.currentTimeMillis();
			for (int i = 0; i < 800 && main.getCurrentHp() >= main.getMaxHp(); i++) Thread.sleep(25);
			System.out.println("SMITH golem's first hit after " + (System.currentTimeMillis() - from) + " ms, distance " + (int) golem.calculateDistance2D(main) + ", " + golem.getAI().getIntention());
			check(main.getCurrentHp() < main.getMaxHp(), "the golem hits");
			Thread.sleep(4000);
			long hurt = mobs.stream().filter(m -> m.getCurrentHp() < m.getMaxHp()).count();
			golem.cancelAction();
			golem.abortAttack();
			golem.getAI().setIntentionFollow(p);
			check(fight ? hurt >= 2 : hurt == 1, "hurt " + hurt + " of three, fighting " + fight);
			Thread.sleep(1500);
		}
		main.setCurrentHp(main.getMaxHp());
		golem.setTarget(main);
		Skill cannon = golem.getKnownSkill(CANNON);
		await(() -> !golem.isCastingNow() && !golem.isAttackingNow() && !golem.isSkillDisabled(cannon), "the cannon is ready");
		check(golem.useMagic(cannon, true, false), "the golem shoots");
		await(() -> golem.isSkillDisabled(cannon) && !golem.isCastingNow(), "shot");
		System.out.printf("SMITH cannon %.0f damage%n", main.getMaxHp() - main.getCurrentHp());
		for (Monster m : mobs) m.deleteMe();
		golem.unSummon(p);
		System.out.println("SMITH golem passed");
	}

	private static int choice(AiBattle battle, Player p)
	{
		Skill s = AiSmith.choose(battle, p, System.currentTimeMillis());
		return s == null ? 0 : s.getId();
	}

	private static void ready(Player p)
	{
		for (int id : new int[]{WEAPON, ARMOR, CRUSH, CRUSHING, QUAKE, LEAP, SECRET})
		{
			Skill s = p.getKnownSkill(id);
			p.removeTimeStamp(s);
			p.enableSkill(s);
		}
		clear(p);
		p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
	}

	private static void decisions(Player p, List<Player> group) throws Exception
	{
		CombatArena.gear(p, MACE);
		List<Monster> mobs = crowd(p, 6);
		Monster focus = mobs.getFirst();
		ready(p);
		check(choice(battle(group, mobs, focus), p) == WEAPON, "the party buff first");
		skill(WEAPON, 4).applyEffects(p, p);
		check(choice(battle(group, mobs, focus), p) == SECRET, "Final Secret before a strike at a crowd");
		p.disableSkill(p.getKnownSkill(SECRET), 60_000);
		check(choice(battle(group, mobs, focus), p) == CRUSH, "Armor Crush");
		check(choice(battle(group, mobs.subList(0, 5), focus), p) == 0, "nothing wakes a monster that does not fight");
		p.setCurrentHp(p.getMaxHp() * .5);
		check(choice(battle(group, mobs, focus), p) == CRUSHING, "no Armor Crush for a wounded one");
		p.setCurrentHp(p.getMaxHp());
		p.disableSkill(p.getKnownSkill(CRUSH), 60_000);
		check(choice(battle(group, mobs, focus), p) == CRUSHING, "Crushing Strike next");
		p.setCurrentMp(p.getMaxMp() * .26);
		check(choice(battle(group, mobs, focus), p) == 0, "a quarter of the mana is kept");
		CombatArena.gear(p, POLE);
		ready(p);
		skill(WEAPON, 4).applyEffects(p, p);
		p.disableSkill(p.getKnownSkill(SECRET), 60_000);
		check(choice(battle(group, mobs, focus), p) == QUAKE, "Earthquake with a pole");
		for (Monster m : mobs) m.deleteMe();
		// Between the fights: for everybody, once.
		CombatArena.gear(p, MACE);
		ready(p);
		for (Player m : group) clear(m);
		p.abortAttack();
		p.setTarget(null);
		p.getAI().setIntentionActive();
		AttackStanceTaskManager.getInstance().removeAttackStanceTask(p);
		p.getAI().setAutoAttacking(false);
		await(() -> !p.isInCombat() && !p.isCastingNow() && !p.isAttackingNow(), "calm");
		AiSmith.rest(p);
		await(() -> group.stream().allMatch(m -> m.isAffectedBySkill(WEAPON)), "keeps the weapons of the party");
		await(() -> !p.isCastingNow(), "finished");
		ready(p);
		skill(WEAPON, 4).applyEffects(p, p);
		AiSmith.rest(p);
		check(!p.isCastingNow(), "not again while it lasts");
		var auto = AiTactics.autoSkills(p);
		check(auto.stream().noneMatch(id -> id == CRUSH || id == QUAKE || id == WRATH), "area strikes only by the rules " + auto);
		check(AiReflex.lastingSelfBuff(p.getKnownSkill(SPIRIT)) && !AiReflex.lastingSelfBuff(p.getKnownSkill(SECRET)), "Mechanist Spirit is kept on, Final Secret is not");
		System.out.println("SMITH decisions passed, rotation " + auto);
	}

	public static void main(String[] args)
	{
		try
		{
			if (!Files.isRegularFile(Path.of(".combat-arena"))) throw new IllegalStateException("Use arena.py --smith");
			new GameServer();
			trees();
			ranks(party(40, 1, 57).getFirst());
			var group = party(78, 2, 118, 9, 17, 5);
			Player p = group.getFirst();
			check(p.getSkillLevel(COMBAT) == 3, "Master of Combat of 78");
			hardened(group);
			passives(p);
			own(p, group.get(1));
			strikes(p);
			golem(p, group.getLast());
			decisions(p, group);
			System.out.println("SMITH CHECKS PASSED");
			Runtime.getRuntime().halt(0);
		}
		catch (Throwable error)
		{
			error.printStackTrace();
			Runtime.getRuntime().halt(2);
		}
	}
}
