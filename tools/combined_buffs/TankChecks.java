package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiTanks.*;
import static org.l2jmobius.gameserver.aibots.CombinedChecks.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.EffectScope;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.stats.BaseStat;
import org.l2jmobius.gameserver.mechanics.stats.Formulas;
import org.l2jmobius.gameserver.mechanics.stats.Stat;

/** Skill trees, server stats, party transitions, real casts and non-player combat decisions. */
final class TankChecks
{
	private static final int[] IDS = { FLAME, EVA, SPIRIT, CRUSHER };
	private static final int[] JOBS = { 5, 20, 33, 6 };
	private static final int[] NEXT = { 90, 99, 106, 91 };

	static void verify() throws Exception
	{
		var group = party(75, 2, 5, 20, 33, 6, 9);
		for (int i = 0; i < IDS.length; i++)
		{
			Player p = group.get(i);
			int id = IDS[i];
			for (int n = 0; n < IDS.length; n++)
			{
				int[] levels = i == n ? new int[]{68, 75} : new int[0];
				tree(JOBS[n], id, levels);
				tree(NEXT[n], id, levels);
				check((group.get(n).getSkillLevel(id) == 2) == (n == i), "tank auto learn " + JOBS[n] + "/" + id);
			}
			for (int rank = 1; rank <= 2; rank++)
			{
				Skill s = skill(id, rank);
				check(s.isPhysical() && s.isStaticReuse() && !s.isDance(), "fixed physical " + s);
				check(s.getMagicLevel() == (rank == 1 ? 68 : 75), "tank levels " + s);
				if (id == CRUSHER)
				{
					check(s.getReuseDelay() == 60000 && s.getAbnormalTime() == 15 && s.isDebuff(), "crusher timing");
					check(s.isOverhit() && s.ignoreShield() && s.getBaseCritRate() == 20 && s.getBasicProperty() == BaseStat.CON
						&& s.getMpConsume() == 60 && s.getActivateRate() == 80 && s.getPower() == (rank == 1 ? 2905 : 4065), "crusher physical parameters");
				}
				else
				{
					check(s.getReuseDelay() == (rank == 1 ? 300000 : 180000) && s.getAbnormalTime() == 30, "party timing");
					check(s.getMpConsume() == 0 && s.getHpConsume() == (rank == 1 ? 650 : 850), "party price");
					check(s.getTargetList(p).containsAll(group) && !s.isDebuff(), "friendly party targets");
					check(p.isSkillDisabled(p.getKnownSkill(id)), "party join 30s " + s);
				}
			}
		}
		System.out.println("TANKS classes, eligibility, costs and timings passed");
		Player pal = group.get(0), eva = group.get(1), sk = group.get(2), da = group.get(3), target = group.get(4);
		stats(pal, eva, sk, target);
		ai(group);
		partyChanges(pal, eva, sk, target);
		attack(da, group);
		System.out.println("TANKS PASSED");
	}

	// Stat multipliers run before flat bonuses from mastery. Measure the difference
	// between two inputs to isolate the multiplier in the real calculation.
	private static double slope(Player target, Stat stat)
	{
		return target.calcStat(stat, 1100) - target.calcStat(stat, 1000);
	}

	private static double mana(Player source, Player target)
	{
		// A resisted magic hit can deal half damage. Take an unresisted sample.
		double full = 0;
		for (int n = 0; n < 12; n++)
			full = Math.max(full, Formulas.calcManaDam(source, target, skill(1398, 10), (byte) 0, false, false, false));
		return full;
	}

	private static void stats(Player pal, Player eva, Player sk, Player target) throws Exception
	{
		for (int rank = 1; rank <= 2; rank++)
		{
			clear(target);
			double def = slope(target, Stat.POWER_DEFENCE);
			double mdef = slope(target, Stat.MAGIC_DEFENCE);
			double atk = slope(target, Stat.POWER_ATTACK);
			double matk = slope(target, Stat.MAGIC_ATTACK);
			double move = target.calcStat(Stat.MOVE_SPEED, 100);
			double speed = slope(target, Stat.POWER_ATTACK_SPEED);
			double dodge = target.calcStat(Stat.EVASION_RATE, 0);
			double mana = mana(pal, target);
			skill(FLAME, rank).applyEffects(pal, target);
			check(target.isAffectedBySkill(FLAME), "flame applied");
			close(slope(target, Stat.POWER_DEFENCE), def * (rank == 1 ? 1.10 : 1.15), "flame defense");
			close(slope(target, Stat.MAGIC_DEFENCE), mdef * (rank == 1 ? 1.10 : 1.15), "flame magic defense");
			close(slope(target, Stat.POWER_ATTACK_SPEED), speed * (rank == 1 ? 1.07 : 1.10), "tank attack speed");
			close(target.calcStat(Stat.MOVE_SPEED, 100), move + (rank == 1 ? 10 : 15), "tank movement");
			close(target.calcStat(Stat.HEAL_EFFECT, 100), 70, "flame incoming heal");
			close(target.calcStat(Stat.DEBUFF_VULN, 0), rank == 1 ? -20 : -30, "flame debuff resistance");
			skill(SPIRIT, rank).applyEffects(sk, target);
			check(!target.isAffectedBySkill(FLAME) && target.isAffectedBySkill(SPIRIT), "spirit replaces flame");
			close(slope(target, Stat.POWER_DEFENCE), def, "cleared flame");
			close(slope(target, Stat.POWER_ATTACK), atk * (rank == 1 ? 1.10 : 1.15), "spirit attack");
			close(slope(target, Stat.MAGIC_ATTACK), matk * (rank == 1 ? 1.20 : 1.30), "spirit magic attack");
			close(target.calcStat(Stat.ABSORB_DAMAGE_PERCENT, 0), rank == 1 ? 15 : 20, "spirit drain");
			close(target.calcStat(Stat.HEAL_EFFECT, 100), 70, "spirit incoming heal");
			target.setCurrentHp(100);
			target.getStatus().stopHpMpRegeneration();
			skill(EVA, rank).applyEffects(eva, target);
			double healed = target.getCurrentHp();
			close(healed, 100 + target.getMaxHp() * .5, "eva instant heal");
			check(!target.isAffectedBySkill(SPIRIT) && target.isAffectedBySkill(EVA) && target.getEffectList().getBuffCount() == 1, "one aura");
			close(target.calcStat(Stat.EVASION_RATE, 0), dodge + (rank == 1 ? 4 : 6), "eva dodge");
			close(target.calcStat(Stat.HEAL_EFFECT, 100), rank == 1 ? 120 : 130, "eva incoming heal");
			close(target.calcStat(Stat.DEBUFF_VULN, 0), rank == 1 ? -20 : -30, "eva resistance");
			close(mana(pal, target), mana * (rank == 1 ? .70 : .60), "mana burn protection");
			for (int i = 0; i < 100 && target.getCurrentHp() <= healed; i++) Thread.sleep(20);
			close(target.getCurrentHp() - healed, (rank == 1 ? 20 : 30) * org.l2jmobius.gameserver.config.PlayerConfig.EFFECT_TICK_RATIO / 1000.0, "eva regeneration");
			clear(target);
			close(mana(pal, target), mana, "no residual mana protection");
		}
		System.out.println("TANKS skill bonuses, instant heal, regeneration and mana burn passed");
		for (int weapon : new int[]{1, 10, 4, 253, 15})
		{
			CombatArena.gear(target, weapon);
			double crit = target.calcStat(Stat.CRITICAL_RATE, 100), power = slope(target, Stat.CRITICAL_DAMAGE);
			for (int id : new int[]{FLAME, SPIRIT})
			{
				skill(id, 2).applyEffects(id == FLAME ? pal : sk, target);
				close(target.calcStat(Stat.CRITICAL_RATE, 100), crit + (weapon == 1 || weapon == 10 ? 30 : 0), "weapon crit " + weapon);
				close(slope(target, Stat.CRITICAL_DAMAGE), power * (weapon == 4 || weapon == 253 ? 1.15 : 1), "weapon damage " + weapon);
				clear(target);
			}
		}
		skill(FLAME, 2).applyEffects(pal, pal);
		skill(ANGELIC, 3).applyEffects(pal, pal);
		check(pal.isAffectedBySkill(ANGELIC) && !pal.isAffectedBySkill(FLAME), "angelic supersedes flame");
		skill(FLAME, 2).applyEffects(pal, pal);
		check(!pal.isAffectedBySkill(FLAME), "flame cannot displace angelic");
		clear(pal);
		System.out.println("TANKS weapon conditions and Angelic Icon passed");
	}

	private static AiBattle battle(List<Player> group, List<Monster> mobs)
	{
		AiBattle battle = new AiBattle();
		battle.view = new AiBattle.View(group, mobs, mobs.getFirst(), false, false, true, 100, Map.of(),
			AiBattleRules.Tactic.FOCUS, System.currentTimeMillis());
		return battle;
	}

	private static Skill choice(AiBattle battle, Player player)
	{
		return AiTanks.choose(battle, player, System.currentTimeMillis());
	}

	private static void ai(List<Player> group)
	{
		Player pal = group.get(0), eva = group.get(1), sk = group.get(2), target = group.getLast();
		for (Player player : group)
		{
			clear(player);
			player.setCurrentHpMp(player.getMaxHp(), player.getMaxMp());
		}
		var mobs = java.util.stream.IntStream.range(0, 3)
			.mapToObj(i -> new Monster(NpcData.getInstance().getTemplate(21321))).toList();
		var b = battle(group, mobs);
		for (int n = 0; n < 3; n++)
		{
			Player p = group.get(n);
			check(choice(b, p) == null, "AI respects cooldown on join");
			p.removeTimeStamp(p.getKnownSkill(IDS[n]));
		}
		check(choice(b, pal) == pal.getKnownSkill(FLAME) && choice(b, sk) == sk.getKnownSkill(SPIRIT), "AI ready for pressure");
		check(choice(b, eva) == null, "save party heal at full HP");
		check(choice(battle(group, mobs.subList(0, 1)), pal) == null, "no flame for one ordinary mob");
		pal.setCurrentHp(851);
		check(choice(b, pal) == null, "tank will not spend last HP");
		pal.setCurrentHp(pal.getMaxHp());
		target.setCurrentHp(target.getMaxHp() * .4);
		check(choice(b, eva) == eva.getKnownSkill(EVA), "AI reacts to injury");
		check(choice(b, pal) == null && choice(b, sk) == null, "AI avoids incoming-heal penalty");
		pal.getKnownSkill(FLAME).applyEffects(pal, sk);
		check(choice(b, eva) == null, "AI never displaces a party member's aura");
		clear(sk);
		target.setCurrentHp(target.getMaxHp());
		System.out.println("TANKS companion decisions passed");
	}

	private static void stand(Player p, Skill skill) throws Exception
	{
		if (p.isSitting()) p.standUp();
		for (int i = 0; i < 120 && (p.isCastingNow() || p.isOutOfControl() || p.isTeleporting() || p.isSitting()); i++)
			Thread.sleep(50);
		check(!p.isOutOfControl() && !p.isSitting() && !p.isCastingNow() && !p.isTeleporting() && !p.isSkillDisabled(skill),
			"caster readiness " + p.getName() + " control=" + p.isOutOfControl() + " sit=" + p.isSitting() + " cast=" + p.isCastingNow()
			+ " teleport=" + p.isTeleporting() + " disabled=" + p.isSkillDisabled(skill) + " last=" + p.getLastSkillCast());
	}

	private static void partyChanges(Player pal, Player eva, Player sk, Player target) throws Exception
	{
		Skill flame = pal.getKnownSkill(FLAME);
		stand(pal, flame);
		pal.setTarget(pal);
		double hp = pal.getCurrentHp();
		check(pal.useMagic(flame, false, true), "real party cast");
		for (int i = 0; i < 120 && !target.isAffectedBySkill(FLAME); i++) Thread.sleep(50);
		check(target.isAffectedBySkill(FLAME) && sk.isAffectedBySkill(FLAME) && pal.isAffectedBySkill(FLAME), "real party received Flame Icon");
		check(hp - pal.getCurrentHp() >= 800 && hp - pal.getCurrentHp() <= 850, "HP actually spent " + (hp - pal.getCurrentHp()));
		check(pal.getSkillRemainingReuseTime(flame.getReuseHashCode()) > 170000, "fixed cooldown in real cast");
		eva.leaveParty();
		check(!eva.isAffectedBySkill(FLAME) && sk.isAffectedBySkill(FLAME), "only recipient left");
		double before = sk.getCurrentHp() * .4;
		sk.setCurrentHp(before);
		sk.getStatus().stopHpMpRegeneration();
		eva.getKnownSkill(EVA).applyEffects(eva, sk);
		close(sk.getCurrentHp(), before, "no out-of-party heal");
		check(!eva.useMagic(eva.getKnownSkill(EVA), false, true), "no solo party aura");
		pal.leaveParty();
		check(!pal.isAffectedBySkill(FLAME) && !sk.isAffectedBySkill(FLAME) && !target.isAffectedBySkill(FLAME), "source left");
		pal.joinParty(target.getParty());
		eva.joinParty(target.getParty());
		check(pal.getSkillRemainingReuseTime(flame.getReuseHashCode()) > 160000, "joining cannot shorten cooldown");
		check(eva.getSkillRemainingReuseTime(eva.getKnownSkill(EVA).getReuseHashCode()) > 28500, "joins with 30s cooldown");
		System.out.println("TANKS HP cost, real party cast, fixed reuse, leave and rejoin passed");
	}

	private static void attack(Player da, List<Player> group) throws Exception
	{
		Skill crusher = da.getKnownSkill(CRUSHER);
		stand(da, crusher);
		da.setTarget(da);
		List<Monster> monsters = new ArrayList<>();
		for (Monster m : World.getVisibleObjectsInRange(da, Monster.class, 300))
			if (!m.isRaid()) m.deleteMe();
		for (int i = 0; i < 22; i++)
		{
			var mob = new Monster(NpcData.getInstance().getTemplate(21321));
			mob.disableCoreAI(true);
			mob.spawnMe(da.getX() + 25 + (i % 5) * 12, da.getY() + (i / 5) * 12, da.getZ());
			mob.setInvul(false);
			mob.setCurrentHp(mob.getMaxHp());
			monsters.add(mob);
		}
		check(choice(battle(group, monsters.subList(0, 20)), da) == null, "neutral creatures in blast area veto Crusher");
		var sleeper = monsters.getFirst();
		Skill sleep = skill(1069, 1);
		var held = new BuffInfo(group.getLast(), sleeper, sleep);
		sleep.applyEffectScope(EffectScope.GENERAL, held, false, true);
		sleeper.getEffectList().add(held);
		check(sleeper.isSleeping() && choice(battle(group, monsters), da) == null, "do not wake sleepers with Crusher");
		clear(sleeper);
		check(choice(battle(group, monsters), da) == crusher, "use Crusher when surrounded");
		int min = 100, max = 0;
		for (int roll = 0; roll < 256; roll++)
		{
			var targets = crusher.getTargetList(da);
			min = Math.min(min, targets.size());
			max = Math.max(max, targets.size());
			check(monsters.containsAll(targets) && targets.size() >= 6 && targets.size() <= 18, "crusher enemy cap " + targets.size());
		}
		check(min == 6 && max == 18, "inclusive size range " + min + ".." + max);
		check(da.useMagic(crusher, false, true), "real circular attack");
		for (int i = 0; i < 120 && !da.isSkillDisabled(crusher); i++) Thread.sleep(50);
		for (int i = 0; i < 120 && da.isCastingNow(); i++) Thread.sleep(50);
		long hit = monsters.stream().filter(m -> m.getCurrentHp() < m.getMaxHp()).count();
		long affected = monsters.stream().filter(m -> m.isAffectedBySkill(CRUSHER)).count();
		check(hit >= 6 && hit <= 18, "real circular hits " + hit);
		check(da.getSkillRemainingReuseTime(crusher.getReuseHashCode()) > 50000, "actual Crusher cooldown");
		check(group.stream().noneMatch(p -> p.isAffectedBySkill(CRUSHER)), "no friendly fire");
		for (int rank = 1; rank <= 2; rank++)
		{
			Monster test = monsters.getLast();
			clear(test);
			double heal = test.calcStat(Stat.HEAL_EFFECT, 100);
			double vuln = test.calcStat(Stat.DEBUFF_VULN, 0);
			for (int roll = 0; roll < 30 && !test.isAffectedBySkill(CRUSHER); roll++)
			{
				test.setCurrentHp(test.getMaxHp());
				skill(CRUSHER, rank).applyEffects(da, test);
			}
			check(test.isAffectedBySkill(CRUSHER), "Crusher debuff applies");
			close(test.calcStat(Stat.HEAL_EFFECT, 100), heal * (rank == 1 ? .85 : .75), "crusher heal penalty");
			close(test.calcStat(Stat.DEBUFF_VULN, 0), vuln + (rank == 1 ? 15 : 25), "crusher vulnerability");
		}
		for (Monster mob : monsters) mob.deleteMe();
		System.out.println("TANKS Crusher target range " + min + ".." + max + ", actual hits " + hit + ", debuffs " + affected);
	}
}
