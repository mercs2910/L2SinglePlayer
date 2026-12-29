package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.check;

import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.instance.Servitor;
import org.l2jmobius.gameserver.mechanics.events.EventDispatcher;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureAttack;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureSkillUse;
import org.l2jmobius.gameserver.mechanics.events.returns.TerminateReturn;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.EffectScope;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.taskmanagers.AutoUseTaskManager;

/** Full game contracts for the callbacks and human handover, with a real player, companion and servitor. */
public final class CombatChecks
{
	private static void partyRewards(List<Player> members, Monster target)
	{
		// The pool already includes the world rate. Only nearby eligible members share it.
		int[] share = {3000, 1650, 1250, 1050, 900, 900, 900, 900, 900};
		Player leader = members.getFirst();
		check(members.size() == share.length && members.stream().allMatch(p -> p.getLevel() == leader.getLevel()),
			"nine equal-level characters for party rewards");
		for (int n = 1; n <= members.size(); n++)
		{
			long[] xp = members.stream().mapToLong(Player::getExp).toArray();
			long[] sp = members.stream().mapToLong(Player::getSp).toArray();
			leader.getParty().distributeXpAndSp(3000, 600, members.subList(0, n), leader.getLevel(), target.getMaxHp(), target);
			long expectedXp = Math.round(share[n - 1] * (n == 1 ? 1.0 : RatesConfig.RATE_PARTY_XP));
			long expectedSp = Math.round(share[n - 1] / 5.0 * (n == 1 ? 1.0 : RatesConfig.RATE_PARTY_SP));
			for (int i = 0; i < members.size(); i++)
			{
				Player p = members.get(i);
				long gainedXp = p.getExp() - xp[i], gainedSp = p.getSp() - sp[i];
				check(gainedXp == (i < n ? expectedXp : 0) && gainedSp == (i < n ? expectedSp : 0),
					"party of " + n + ", member " + i + " gained " + gainedXp + " XP, " + gainedSp + " SP");
			}
			System.out.printf("ARENA REWARD members=%d perPlayerXp=%d perPlayerSp=%d%n", n, expectedXp, expectedSp);
		}
	}

	private static boolean stopped(Creature actor, Monster target)
	{
		TerminateReturn result = EventDispatcher.getInstance().notifyEvent(new OnCreatureAttack(actor, target), actor, TerminateReturn.class);
		return result != null && result.terminate();
	}

	private static boolean areaStopped(Player p, Skill skill, Monster focus, Monster sleeping)
	{
		OnCreatureSkillUse event = new OnCreatureSkillUse();
		event.setCaster(p);
		event.setTarget(focus);
		event.setSkill(skill);
		event.setTargets(List.of(focus, sleeping));
		TerminateReturn result = EventDispatcher.getInstance().notifyEvent(event, p, TerminateReturn.class);
		return result != null && result.terminate();
	}

	@SuppressWarnings("unchecked")
	public static void run(CombatArena arena) throws Exception
	{
		check(Skill.class.getField("AIBOTS_EFFECT").get(null) != null, "H25");
		check(AutoUseTaskManager.class.getField("AIBOTS_SKILL").get(null) != null, "H26");
		var spare = (BiPredicate<Creature, Creature>)Creature.class.getField("AIBOTS_SPARE").get(null);
		check(spare != null && AiBattle.poleGuard, "H27");
		List<Player> members = arena.bots.stream().map(AiBot::getPlayer).toList();
		Player owner = members.getFirst(), caster = members.get(4);
		Monster a = arena.mobs.get(0), b = arena.mobs.get(1);
		for (AiBot bot : arena.bots)
		{
			bot.setHunting(false);
			bot.getPlayer().abortCast();
			bot.getPlayer().abortAttack();
			bot.getPlayer().setTarget(null);
		}
		partyRewards(members, a);
		check(arena.bots.get(4).jumpTo(arena.at(165, 5), "probe"), "position controller");
		caster.setSpawnProtection(false);
		caster.setTeleportProtection(false);
		long now = System.currentTimeMillis();
		var battle = new AiBattle();
		battle.view = new AiBattle.View(members, arena.mobs, a, false, true, true, 100, Map.of(owner, 3),
			AiBattleRules.Tactic.INTERCEPT, now);
		check(battle.avoid(owner, b, now) && !battle.avoid(owner, a, now), "off-focus guard");
		battle.view = new AiBattle.View(members, arena.mobs, a, true, true, true, 100, Map.of(owner, 3),
			AiBattleRules.Tactic.INTERCEPT, now);
		check(!battle.avoid(owner, b, now), "individual-target order");
		var root = caster.getKnownSkill(1201);
		check(root != null && AiBattleSkills.control(root), "learned Dryad Root");
		check(AiBattleSkills.reserve(caster, AiBattleRules.Tactic.CONSERVE) > 0, "reserve");
		caster.setCurrentMp(1);
		check(AiBattleSkills.option(battle, caster, a, root, true, now) == null, "reserve is not spent for control");
		caster.setCurrentMp(caster.getMaxMp());
		var original = AiBattleSkills.option(battle, caster, a, root, true, now);
		check(original != null, "real caster and target: distance=" + caster.calculateDistance3D(a) +
			" range=" + caster.getMagicalAttackRange(root) + " reachable=" + AiBattleSkills.canReach(caster, a, root) +
			" MP=" + caster.getCurrentMp() + " normal=" + AiBattle.normal(a) + " attackable=" + a.isAutoAttackable(caster) +
			" active=" + AiTactics.has(a, root) + " held=" + AiBattleSkills.held(a) + " harmful=" + AiTacticsOdds.harms(root));
		for (int i = 0; i < 5; i++) AiBattleMemory.resolved(original.key(), false, now);
		check(AiBattleSkills.option(battle, caster, a, root, true, now + 1) == null, "species memory");
		check(AiBattleSkills.option(battle, caster, a, root, true, now + 240_000) != null, "probe after cooldown");
		AiBattleMemory.reset();
		check(AiBattleSkills.option(battle, caster, a, root, true, now) != null, "wipe");
		var slot = battle.ledger.slot(a, root);
		var other = members.get(3).getKnownSkill(1069);
		check(other != null && slot == battle.ledger.slot(a, other), "shared sleep/root claim");
		var pending = new AiBattleLedger.Pending(caster.getObjectId(), root.getId(), now + 999, false, original.key());
		check(slot.book(pending, now, 2), "first claim");
		battle.ledger.reconcile(now + 1000);
		check(slot.misses == 0 && slot.pending == null, "an interrupted cast is not a resist");
		check(slot.book(new AiBattleLedger.Pending(caster.getObjectId(), root.getId(), now + 4000, false, original.key()), now + 1800, 2), "retry");
		battle.ledger.feedback(caster, a, root, false, now + 2150);
		battle.ledger.prune(List.of(b), now + 2400);
		check(battle.ledger.slot(a, root).misses == 1, "one missed visibility scan does not refill attempts");
		battle.ledger.outgoing(owner.getObjectId(), b, 0, now + 700, 1000);
		check(battle.ledger.incoming(b, now, now + 500) == 0 && battle.ledger.incoming(b, now, now + 900) == 750,
			"impact time");
		battle.ledger.hit(owner.getObjectId(), b, 0, 700, now + 550);
		check(battle.ledger.incoming(b, now, now + 900) == 0, "no double count");
		System.out.println("ARENA CONTRACT real skills, low MP, species memory, interruption, shared budget, shots passed");

		arena.captain();
		AiCrew.Team team = AiCrew.team(owner);
		owner.setTarget(b);
		AiCrewFight.sleep(owner, caster.getName());
		check(AiCrewFight.slept(b) && team.slept == b, "captain designates sleeper");
		check(stopped(owner, b) && !stopped(owner, a), "captain autoattack protected");
		check(spare.test(owner, b) && !spare.test(owner, a), "polearm excludes only marked target");
		var sorcerer = members.get(2);
		Skill area = sorcerer.getAllSkills().stream().filter(s -> s.isActive() && s.isAOE() && s.isDamage()).findFirst().orElseThrow();
		check(areaStopped(sorcerer, area, a, b), "area damage against marked secondary");
		var template = NpcData.getInstance().getTemplate(14111);
		var pet = new Servitor(template, owner);
		pet.setName(template.getName());
		pet.setLifeTime(60_000);
		pet.setItemConsumeInterval(240_000);
		pet.fullRestore();
		owner.setPet(pet);
		pet.spawnMe(owner.getX(), owner.getY(), owner.getZ());
		Thread.sleep(500);
		check(stopped(pet, b), "servitor stops for captain");
		AiCrewFight.auto(owner, false, null);
		check(!AiCrewFight.driven(owner) && !owner.isAutoPlaying(), "manual handover");
		check(!spare.test(owner, b) && !stopped(owner, b) && !stopped(pet, b), "manual hero and pet are free");
		pet.unSummon(owner);
		AiCrewFight.retreat(owner);
		check(!AiCrewFight.slept(b) && team.slept == null, "retreat cancels outstanding sleep");
		check(AiCrew.crew(owner).stream().allMatch(bot -> bot.getGoals().getMode() == AiGoals.Mode.FOLLOW), "retreat order");
		System.out.println("ARENA CONTRACT captain, pet, single, area, polearm, handover, retreat passed");
		sleepers(members, arena.mobs, other);
	}

	private static void sleepers(List<Player> members, List<Monster> mobs, Skill sleep) throws Exception
	{
		// Prepare two guaranteed sleepers without a random success roll. Combat pulls use the real roll.
		Monster first = mobs.get(0), second = mobs.get(1), awake = mobs.get(2);
		for (Monster m : List.of(first, second))
		{
			BuffInfo held = new BuffInfo(members.get(3), m, sleep);
			sleep.applyEffectScope(EffectScope.GENERAL, held, false, true);
			m.getEffectList().add(held);
			check(m.isSleeping(), "sleep fixture");
		}
		first.setCurrentHp(first.getMaxHp() * .25);
		var choose = AiBattle.class.getDeclaredMethod("primary", List.class, List.class, List.class, Map.class,
			long.class, AiBattleRules.Tactic.class);
		choose.setAccessible(true);
		var group = new AiBattle();
		var tactic = AiBattleRules.Tactic.FOCUS;
		long now = System.currentTimeMillis();
		var three = List.of(first, second, awake);
		check(choose.invoke(group, members, members, three, Map.of(), now, tactic) == awake, "finish awake mob before a low HP sleeper");
		group.view = new AiBattle.View(members, three, awake, false, true, false, 100, Map.of(), tactic, now);
		check(group.avoid(members.getFirst(), first, now) && group.avoid(members.getFirst(), second, now), "protect both sleepers");
		var two = List.of(first, second);
		check(choose.invoke(group, members, members, two, Map.of(), now, tactic) == first, "when all sleep finish weakest first");
		group.view = new AiBattle.View(members, two, first, false, true, false, 100, Map.of(), tactic, now);
		check(!group.avoid(members.getFirst(), first, now) && group.avoid(members.getFirst(), second, now), "never wake both");
		System.out.println("ARENA CONTRACT protect both sleepers, then wake only the weakest passed");
	}
}
