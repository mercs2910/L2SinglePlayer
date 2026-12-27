package org.l2jmobius.gameserver.aibots;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.enums.player.ShortcutType;
import org.l2jmobius.gameserver.entity.actor.holders.player.Shortcut;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.instance.Servitor;
import org.l2jmobius.gameserver.mechanics.effects.EffectFlag;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.mechanics.stats.Formulas;
import org.l2jmobius.gameserver.mechanics.stats.Stat;
import org.l2jmobius.gameserver.mechanics.stats.TraitType;

/** Run only through arena.py with the disposable database and an independent game directory. */
public final class CombinedChecks
{
	private static int checks;

	static void check(boolean ok, String message)
	{
		checks++;
		if (!ok) throw new AssertionError(message);
	}

	static void close(double actual, double expected, String name)
	{
		check(Math.abs(actual - expected) < .001, name + " expected " + expected + ", got " + actual);
	}

	static Skill skill(int id, int rank)
	{
		Skill skill = SkillData.getInstance().getSkill(id, rank);
		check(skill != null && skill.getId() == id && skill.getLevel() == rank, "missing " + id + "/" + rank);
		return skill;
	}

	static void clear(Creature actor)
	{
		var list = actor.getEffectList();
		list.stopAllBuffs(true);
		list.stopAllDances(true);
		list.stopAllDebuffs(true);
	}

	static void tree(int job, int id, int... levels)
	{
		var tree = SkillTreeData.getInstance().getCompleteClassSkillTree(PlayerClass.getPlayerClass(job));
		check(tree.values().stream().filter(s -> s.getSkillId() == id).count() == levels.length, "tree " + job + "/" + id);
		for (int i = 0; i < levels.length; i++)
		{
			var row = tree.get(SkillData.getSkillHashCode(id, i + 1));
			check(row != null && row.getGetLevel() == levels[i], "level " + job + "/" + id + "/" + (i + 1));
		}
	}

	static void trees()
	{
		for (int job : new int[]{21, 34, 100, 107})
		{
			for (int n = 0; n < 5; n++)
			{
				int at = 40 + 2 * n;
				tree(job, 11031 + n, at, at + 4, at + 8, at + 12, at + 16, at + 20, at + 24);
			}
			tree(job, 11036, 50, 58, 66);
			for (int n = 11037; n <= 11039; n++) tree(job, n, 60, 66, 72);
			tree(job, 11040, 62, 66, 70, 74);
			tree(job, 11041, 70, 74);
			tree(job, 11042, 73);
			tree(job, 11043, 75);
			tree(job, 11044, 75);
		}
		tree(17, 11001, 7, 14, 21, 28, 35, 42, 49, 56, 63, 70);
		tree(17, 31001, 7, 14, 21, 28, 35, 42, 49, 56, 63, 70);
		tree(30, 11003);
		tree(30, 11005);
		tree(43, 11006);
		tree(43, 31003, 25, 30, 35, 40, 44, 48, 52, 56, 64, 70);
		tree(52, 11012, 20, 25, 30, 35, 40, 45, 50, 55, 60, 65, 70);
		tree(51, 11012, 20, 25, 30, 35);
		tree(51, 11022, 40, 45, 50, 55, 60, 65, 70);
		tree(51, 11016);
		tree(52, 11026);
		tree(5, 11031);
		tree(9, 11001);
		for (AiCombinedData d : AiCombinedData.SKILLS)
		{
			int max = SkillData.getInstance().getMaxLevel(d.id());
			check(max > 0, "unloaded " + d.name());
			for (int rank = 1; rank <= max; rank++)
			{
				Skill s = skill(d.id(), rank);
				check(s.getName().equals(d.name()) && s.getAbnormalType() == d.types()[0], "identity " + d.id());
				check(s.isDance() == AiRhythms.rhythm(d.id()), "effect row " + d.id());
				check(s.getAbnormalTime() == (d.id() == 11042 ? 60 : AiRhythms.ward(d.id()) ? 120 : s.isDance() ? 600 : 1200), "time " + d.id());
				if (d.id() > 20000)
				{
					Skill one = skill(d.id() - 20000, rank);
					check(s.getMpConsume() == 2 * one.getMpConsume() && s.getMpInitialConsume() == 2 * one.getMpInitialConsume(), "mass cost " + s);
					check(s.getAffectRange() == 1000 && s.getAbnormalLevel() == one.getAbnormalLevel(), "mass reach/rank " + s);
				}
			}
		}
		System.out.println("COMBINED trees and skill data " + checks);
	}

	static List<Player> party(int level, int round, int... jobs) throws Exception
	{
		var site = CombatArena.ROOMS[0];
		var arena = new CombatArena(new CombatArena.Room("Buff", site.x(), site.y(), site.z(), level, new int[0]), "mixed", round);
		for (int job : jobs) arena.create(job);
		arena.openFloor();
		for (int i = 0; i < arena.bots.size(); i++)
		{
			var bot = arena.bots.get(i);
			Player p = bot.getPlayer();
			bot.setHunting(false);
			// Avoid unrelated automatic heals during stat and cast measurements.
			// The separate field scenario leaves the live companion scheduler running.
			bot.getCombat().stop(p);
			p.abortCast();
			check(bot.jumpTo(arena.playerSpot(i), "buff test"), "teleport");
			p.setTarget(null);
			p.setSpawnProtection(false);
			p.setTeleportProtection(false);
			p.setInvul(false);
			clear(p);
			p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
		}
		return arena.bots.stream().map(AiBot::getPlayer).toList();
	}

	static void button(Player p, int from, int to)
	{
		Shortcut saved = new Shortcut(8, 3, ShortcutType.SKILL, from, 1);
		Shortcut mapped = AiCombined.shortcut(p, saved);
		check(saved.getId() == from && mapped.getId() == to && mapped.getLevel() == p.getSkillLevel(to)
			&& mapped.getPage() == 3 && mapped.getSlot() == 8, "shortcut " + from + " -> " + to + " got " + mapped.getId());
		check(AiCombined.current(p, skill(from, 1)) == p.getKnownSkill(to), "cast " + from);
		Shortcut item = new Shortcut(8, 3, ShortcutType.ITEM, from, 1);
		check(AiCombined.shortcut(p, item) == item, "item shares id");
	}

	static void advance(Player p, int level)
	{
		p.addExpAndSp(ExperienceData.getInstance().getExpForLevel(level) - p.getExp(), 0);
		check(p.getLevel() == level, "level change to " + level);
	}

	static void progression() throws Exception
	{
		var group = party(42, 3, 34, 17, 20, 6);
		Player bard = group.get(0), pp = group.get(1), knight = group.get(2), avenger = group.get(3);
		Shortcut fire = new Shortcut(4, 2, ShortcutType.SKILL, 274, 1);
		bard.registerShortcut(fire);
		check(bard.getKnownSkill(274) != null && bard.getKnownSkill(11033) == null && AiCombined.shortcut(bard, fire) == fire, "before rhythm");
		advance(bard, 44);
		check(AiCombined.shortcut(bard, bard.getShortcut(4, 2)).getId() == 11033 && bard.getSkillLevel(11033) == 1, "44 replaces Fire");
		advance(bard, 48);
		check(AiCombined.shortcut(bard, bard.getShortcut(4, 2)).getLevel() == 2 && bard.getKnownSkill(274) != null, "48 promotes the same button");
		advance(knight, 67);
		check(knight.getKnownSkill(11052) == null, "no premature Eva");
		advance(knight, 68);
		Skill eva = knight.getKnownSkill(11052);
		check(eva != null && eva.getLevel() == 1 && knight.isSkillDisabled(eva), "first rank preserves party joining delay");
		knight.addTimeStamp(eva, 120000);
		advance(knight, 75);
		check(knight.getSkillLevel(11052) == 2 && knight.getSkillRemainingReuseTime(skill(11052, 2).getReuseHashCode()) > 115000
			&& knight.getSkillRemainingReuseTime(eva.getReuseHashCode()) < 0, "level 75 preserves active cooldown once");
		advance(avenger, 68);
		check(avenger.getSkillLevel(11054) == 1 && !avenger.isSkillDisabled(avenger.getKnownSkill(11054)), "Crusher has no party restriction");
		Skill one = pp.getKnownSkill(11001);
		check(AiCombined.partyCast(pp, one, group, Set.of(), 0).getId() == 31001, "multi-target fallback");
		check(AiCombined.partyCast(pp, one, group, Set.of(31001), 0) == one, "mass disabled fallback");
		pp.setTarget(bard);
		check(pp.useMagic(pp.getKnownSkill(1040), false, false), "old button cast accepted");
		for (int i = 0; i < 160 && !bard.isAffectedBySkill(11001); i++) Thread.sleep(50);
		check(bard.isAffectedBySkill(11001) && !bard.isAffectedBySkill(1040) && pp.getLastSkillCast() == one, "old Shield casts current Combat");
		System.out.println("COMBINED level changes, rank cooldown and actual legacy cast passed");
	}

	static void pairs(List<Player> party)
	{
		Player pp = party.get(1), target = party.getFirst(), wc = party.get(6), ol = party.get(7);
		button(pp, 1068, 11001);
		button(pp, 1040, 11001);
		button(pp, 21040, 31001);
		button(pp, 21204, 31007);
		button(wc, 1251, 11013);
		if (wc.getKnownSkill(21010) != null) button(wc, 21010, 11011);
		if (ol.getKnownSkill(21010) != null) button(ol, 21010, 11021);
		button(ol, 11012, 11022);
		button(party.get(2), 269, 11033);
		button(party.get(3), 274, 11033);
		check(AiCombined.replacement(target, 1068) == null, "unrelated class alias");
		check(pp.getKnownSkill(1068) != null, "underlying learned skill preserved");
		for (Player p : party)
		{
			System.out.printf("COMBINED %s %s%n", p.getPlayerClass(), p.getAllSkills().stream()
				.filter(s -> s.getId() >= 11000 && (s.getId() <= 11044 || s.getId() >= 31000) && AiCombined.replacement(p, s.getId()) == null)
				.map(s -> s.getName() + "/" + s.getLevel()).sorted().toList());
		}
		clear(target);
		double initial = target.calcStat(Stat.POWER_ATTACK, 100);
		var effects = target.getEffectList();
		skill(1068, 3).applyEffects(pp, target);
		skill(1040, 3).applyEffects(pp, target);
		check(effects.getBuffCount() == 2, "old pair can coexist");
		skill(11001, 10).applyEffects(pp, target);
		check(effects.getBuffCount() == 1 && target.isAffectedBySkill(11001), "pair takes a single place");
		check(effects.getBuffInfoByAbnormalType(AbnormalType.PA_UP) == effects.getBuffInfoByAbnormalType(AbnormalType.PD_UP), "aliases");
		double improved = target.calcStat(Stat.POWER_ATTACK, 100);
		check(improved > initial, "physical bonus");
		for (int id : new int[]{1068, 1040, 21068, 21040, 1003, 1007, 2280, 11001, 31001, 11011, 11021})
		{
			skill(id, 1).applyEffects(pp, target);
			check(effects.getBuffCount() == 1 && target.getEffectList().getBuffInfoBySkillId(11001).getSkill().getLevel() == 10, "weaker " + id);
			close(target.calcStat(Stat.POWER_ATTACK, 100), improved, "no double attack " + id);
		}
		skill(31001, 10).applyEffects(pp, target);
		check(target.isAffectedBySkill(31001) && !target.isAffectedBySkill(11001) && effects.getBuffCount() == 1, "mass replaces single");
		check(AiBuffs.covered(target, skill(1068, 3)) && AiBuffs.covered(target, skill(1040, 3)), "AI sees both halves");
		clear(target);
		skill(11003, 8).applyEffects(pp, target);
		double speed = target.calcStat(Stat.POWER_ATTACK_SPEED, 100);
		close(target.calcStat(Stat.ABSORB_DAMAGE_PERCENT, 0), 7, "vampiric at 56");
		skill(11003, 10).applyEffects(pp, target);
		close(target.calcStat(Stat.POWER_ATTACK_SPEED, 100), speed, "speed plateau");
		close(target.calcStat(Stat.ABSORB_DAMAGE_PERCENT, 0), 9, "vampiric at 70");
		clear(target);
		for (int i = 1; i <= 7; i++)
		{
			Skill single = pp.getKnownSkill(11000 + i);
			Skill mass = pp.getKnownSkill(31000 + i);
			check(single != null && mass != null && mass.getTargetList(pp).containsAll(party), "mass learned and in range " + i);
			single.applyEffects(pp, target);
			mass.applyEffects(pp, target);
			check(target.isAffectedBySkill(mass.getId()) && effects.getBuffCount() == i, "slot " + i);
		}
		clear(target);
		var picks = AiBuffs.sellable(pp, target, true, false, true);
		check(picks.stream().anyMatch(s -> s.getId() == 11003) && picks.stream().noneMatch(s -> AiCombined.replacement(pp, s.getId()) != null), "smart support " + picks);
		check(picks.stream().map(Skill::getAbnormalType).distinct().count() == picks.size(), "bot duplicates");
		// Situational requests can come from a raw list, not an expanded shopping slot.
		int[] magicDefense = { 1036, 1006, 1008 };
		check(AiBuffs.bestOfIds(pp, magicDefense, true, target) == pp.getKnownSkill(11002), "magic defense against casters");
		check(AiBuffs.bestOfIds(wc, magicDefense, true, target) == wc.getKnownSkill(11012), "mage ward chant");
		check(AiBuffs.bestOfIds(ol, magicDefense, true, target) == ol.getKnownSkill(11022), "mage ward clan");
		check(AiBuffs.bestOfIds(wc, magicDefense, false, target) == null, "no chant for an outsider");
		var cast = AiBuffs.nextPartyBuff(pp, false);
		check(cast != null, "bot buff");
		System.out.println("COMBINED first cast " + cast.skill() + " and " + picks.size() + " different buffs");
	}

	static void rhythms(List<Player> party) throws Exception
	{
		Player target = party.getFirst(), singer = party.get(2), dancer = party.get(3);
		for (Player member : party) clear(member);
		for (int id = 11031; id <= 11044; id++)
		{
			Skill s = singer.getKnownSkill(id);
			check(s != null && s == dancer.getKnownSkill(id), "shared " + id);
			check(s.isDance() && s.getTargetList(singer).containsAll(party), "whole party " + id);
		}
		var first = AiBuffs.nextPartyBuff(singer, false);
		check(first != null && first.skill().getId() == 11033, "physical party starts with critical " + first);
		first.skill().activateSkill(singer, first.skill().getTargetList(singer));
		var second = AiBuffs.nextPartyBuff(dancer, false);
		check(second != null && second.skill().getId() == 11034, "partner skips active rhythm " + second);
		clear(target);
		skill(269, 1).applyEffects(singer, target);
		skill(274, 1).applyEffects(dancer, target);
		skill(11033, 7).applyEffects(singer, target);
		skill(11033, 1).applyEffects(dancer, target);
		skill(274, 1).applyEffects(dancer, target);
		check(target.getDanceCount() == 1 && target.getEffectList().getBuffInfoBySkillId(11033).getSkill().getLevel() == 7, "old and weaker dances");
		check(target.getEffectList().getBuffCount() == 0, "separate song places");
		clear(singer);
		singer.removeSkill(428, false); // The plain price: BardsChecks has Inner Rhythm.
		check(singer.getStat().getMpConsume(skill(11031, 1)) == 24, "starting MP");
		for (int i = 1; i <= 4; i++) skill(11030 + i, 2).applyEffects(singer, singer);
		check(singer.getStat().getMpConsume(skill(11035, 2)) == 151, "5th rhythm should be 151 MP");
		clear(target);
		skill(11041, 2).applyEffects(singer, target);
		skill(11043, 1).applyEffects(dancer, target);
		close(target.calcStat(Stat.DANCE_MP_CONSUME_RATE, 100), 76, "cost multipliers");
		close(target.calcStat(Stat.DANCE_REUSE, 100), 90, "rhythm reuse");
		close(target.calcStat(Stat.P_REUSE, 100), 72, "physical reuse");
		clear(target);
		double move = target.calcStat(Stat.MOVE_SPEED, 100);
		skill(11042, 1).applyEffects(dancer, target);
		check(target.getEffectList().isAffected(EffectFlag.SILENT_MOVE), "shadows stealth");
		close(target.calcStat(Stat.MOVE_SPEED, 100), move * .5, "shadows speed");
		clear(target);
		clear(singer);
		skill(11040, 4).applyEffects(dancer, target);
		skill(11040, 4).applyEffects(dancer, singer);
		close(target.calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0), 15, "melee return");
		close(target.calcStat(Stat.ABSORB_DAMAGE_PERCENT, 0), 6, "reflection drain");
		target.setCurrentCp(0);
		singer.setCurrentCp(0);
		double before = singer.getCurrentHp();
		target.reduceCurrentHp(200, singer, skill(1230, 1));
		close(before - singer.getCurrentHp(), 10, "5% incoming magic damage, no recursion");
		clear(target);
		check(singer.isSkillDisabled(singer.getKnownSkill(11037)), "30s on joining");
		var template = NpcData.getInstance().getTemplate(14111);
		var pet = new Servitor(template, target);
		pet.setName(template.getName());
		pet.setLifeTime(60_000);
		pet.setItemConsumeInterval(240_000);
		pet.fullRestore();
		target.setPet(pet);
		pet.spawnMe(target.getX(), target.getY(), target.getZ());
		for (int id : new int[]{11037, 11038, 11039, 11044, 11037})
		{
			Skill s = singer.getKnownSkill(id);
			s.applyEffects(singer, target);
			s.applyEffects(singer, pet);
			check(target.isAffectedBySkill(id) && target.getDanceCount() == 1 && pet.isAffectedBySkill(id), "one ward " + id);
		}
		skill(11037, 1).applyEffects(dancer, target);
		check(target.getEffectList().getBuffInfoBySkillId(11037).getSkill().getLevel() == 3, "no downgrade");
		dancer.leaveParty();
		check(target.isAffectedBySkill(11037), "another bard leaving preserves ward");
		singer.leaveParty();
		check(!target.isAffectedBySkill(11037) && !pet.isAffectedBySkill(11037), "source leaving clears ward on players and summons");
		skill(11037, 3).applyEffects(singer, target);
		check(!target.isAffectedBySkill(11037), "stale cast denied");
		singer.joinParty(target.getParty());
		check(singer.getSkillRemainingReuseTime(skill(11037, 3).getReuseHashCode()) > 29000, "rejoin delay");
		System.out.println("COMBINED songs, MP, stealth, reflection, party binding " + checks);
	}

	private static int landed(Creature from, Creature to, Skill skill)
	{
		int n = 0;
		for (int i = 0; i < 1000; i++) if (Formulas.calcEffectSuccess(from, to, skill)) n++;
		return n;
	}

	/** Effects of players land as often as the formula says, those of monsters not over the limit of the server. */
	static void chances(Player player) throws Exception
	{
		// Lu4 gives Wisdom and Health in three ranks: the stock ones of 76 must be gone from every tree made as on Lu4.
		for (int job : new int[]{90, 91, 97, 98, 99, 100, 105, 106, 107, 112, 115, 116, 117, 118})
		{
			List<Integer> ids = SkillTreeData.getInstance().getCompleteClassSkillTree(PlayerClass.getPlayerClass(job)).values().stream().map(s -> s.getSkillId()).toList();
			check(ids.contains(11152) && ids.contains(11153) && !ids.contains(328) && !ids.contains(329), "Wisdom and Health of " + job);
		}
		final Skill arrest = SkillData.getInstance().getSkill(402, SkillData.getInstance().getMaxLevel(402));
		final Monster mob = new Monster(NpcData.getInstance().getTemplate(21321));
		final double rate = AiTacticsOdds.landChance(player, mob, arrest);
		final int n = landed(player, mob, arrest);
		check((rate > 50) && (Math.abs(n - (rate * 10)) < 70), "Arrest of a player lands " + n + " of 1000, the bots expect " + rate);
		final int back = landed(mob, player, arrest);
		check((back > 180) && (back < 330), "Arrest of a monster lands " + back + " of 1000");
		mob.getStat().getDefenceTraits()[TraitType.HOLD.ordinal()] += 0.6f;
		mob.getStat().getDefenceTraitsCount()[TraitType.HOLD.ordinal()]++;
		final int resisted = landed(player, mob, arrest);
		check((resisted < (n * 0.6)) && (Math.abs(resisted - (AiTacticsOdds.landChance(player, mob, arrest) * 10)) < 70), "with a resistance of 60% it lands " + resisted + " of 1000");
		clear(player);
		final int magic = player.getMCriticalHit(null, null);
		skill(1303, 1).applyEffects(player, player);
		final double wild = player.calcStat(Stat.MCRITICAL_RATE, 1);
		check((player.getMCriticalHit(null, null) > magic) && (player.getMCriticalHit(null, null) == (int) (wild * 10)), "the magic critical rate keeps its fraction");
		clear(player);
		System.out.println("CHANCES player " + n + ", resisted " + resisted + ", monster " + back + " of 1000");
	}

	public static void main(String[] args)
	{
		try
		{
			if (!Files.isRegularFile(Path.of(".combat-arena"))) throw new IllegalStateException("Use arena.py --combined");
			new GameServer();
			trees();
			var players = party(75, 1, 9, 17, 21, 34, 30, 43, 52, 51);
			pairs(players);
			BookChecks.verify(players.get(1), 1068, 1040, 11001);
			BookChecks.verify(players.get(3), 271, 273, 11031);
			rhythms(players);
			chances(players.get(0));
			TankChecks.verify();
			progression();
			System.out.println("COMBINED PASSED " + checks);
			Runtime.getRuntime().halt(0);
		}
		catch (Throwable error)
		{
			error.printStackTrace();
			Runtime.getRuntime().halt(2);
		}
	}
}
