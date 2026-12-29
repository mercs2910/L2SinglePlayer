package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.List;

import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.Summon;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.type.WeaponType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureAttack;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureSkillUse;
import org.l2jmobius.gameserver.mechanics.events.listeners.AbstractEventListener;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.mechanics.events.listeners.FunctionEventListener;
import org.l2jmobius.gameserver.mechanics.events.returns.TerminateReturn;
import org.l2jmobius.gameserver.mechanics.skill.Skill;

/** Last check at attack/cast start, including attacks already queued by the autoplay and by a summon. */
final class AiBattleWatch
{
	final Player player;
	final AiBot bot;
	private final List<AbstractEventListener> listeners = new ArrayList<>();
	private final List<AbstractEventListener> petListeners = new ArrayList<>();
	private Summon summon;
	private boolean closed, hunting;
	private long nextSupplies, pulledAt;
	private int grade = -1;
	private static final TerminateReturn STOP = new TerminateReturn(true, true, true);

	AiBattleWatch(Player player, AiBot bot)
	{
		this.player = player;
		this.bot = bot;
		watch(player, listeners);
	}

	/** Own teleports finish at once, so one still open on the third tick was started by a monster's skill. */
	void pulled(long now)
	{
		if (bot == null || !player.isTeleporting())
		{
			pulledAt = 0;
			hunting = player.isAutoPlaying();
		}
		else if (pulledAt == 0) pulledAt = now;
		else if (now - pulledAt >= 400)
		{
			pulledAt = 0;
			bot.finishPull();
			if (hunting) bot.setHunting(true); // The core stops the autoplay on every teleport.
		}
	}

	boolean participates()
	{
		Player p = player;
		if (!p.isOnline() || p.isAlikeDead() || p.isTeleporting() || p.isSitting() || p.isInsideZone(ZoneId.PEACE) ||
			p.isInsideZone(ZoneId.SIEGE) || p.isInDuel() || p.isInOlympiadMode() || p.isOnEvent() || p.isRegisteredOnEvent() ||
			p.isCursedWeaponEquipped() || AiSocial.isSelling(p)) return false;
		if (p.getTarget() instanceof Creature foe && foe != p && foe.isPlayable() && foe.isAutoAttackable(p)
			&& (p.isAttackingNow() || p.getAI().getAttackTarget() == foe || (p.isCastingNow() && p.getLastSkillCast() != null
			&& AiTacticsOdds.offensive(p.getLastSkillCast())))) return false;
		if (bot == null) return AiCrewFight.driven(p) && p.isAutoPlaying();
		if (bot.getPlayer() != p || bot.isEscaping() || bot.getCombat().isFleeing() || bot.getHunt().isFleeing()
			|| bot.getHunt().isRetreating() || bot.getHunt().sweeping() || AiSiege.busy(bot) || bot.getBuffs().isDealing()) return false;
		if (bot.getCombat().isFighting()) return bot.getCombat().enemy() instanceof Monster m && AiBattle.normal(m);
		return p.isAutoPlaying() || (p.isInParty() && bot.getGoals().getMode() == AiGoals.Mode.ASSIST);
	}

	// A swapped weapon and depleted blessed shots can change the useful actions mid-hunt.
	void supplies(long now)
	{
		if (now < nextSupplies || bot == null) return;
		nextSupplies = now + 8000;
		int current = AiSocial.weaponGrade(player);
		if (current != grade || player.getAutoSoulShot().isEmpty()
			|| player.getAutoSoulShot().stream().noneMatch(id -> player.getInventory().getItemByItemId(id) != null))
		{
			AiBot.refreshSupplies(player);
			grade = current;
		}
	}

	private void watch(Creature c, List<AbstractEventListener> destination)
	{
		destination.add(new FunctionEventListener(c, EventType.ON_CREATURE_ATTACK, (OnCreatureAttack e) -> attack(e), this));
		destination.add(new FunctionEventListener(c, EventType.ON_CREATURE_SKILL_USE, (OnCreatureSkillUse e) -> cast(e), this));
		destination.add(new ConsumerEventListener(c, EventType.ON_CREATURE_DAMAGE_DEALT, (OnCreatureDamageDealt e) -> damage(e), this));
		for (var listener : destination) c.addListener(listener);
	}

	synchronized void pet()
	{
		if (closed || player.getSummon() == summon) return;
		petListeners.forEach(AbstractEventListener::unregisterMe);
		petListeners.clear();
		summon = player.getSummon();
		if (summon != null) watch(summon, petListeners);
	}

	synchronized void close()
	{
		closed = true;
		listeners.forEach(AbstractEventListener::unregisterMe);
		petListeners.forEach(AbstractEventListener::unregisterMe);
		AiBattle battle = AiBattle.current(player);
		if (battle != null) battle.ledger.cancel(player.getObjectId(), System.currentTimeMillis());
	}

	private TerminateReturn attack(OnCreatureAttack event)
	{
		if (!(event.getTarget() instanceof Monster m) || !AiBattle.normal(m) || !participates()) return null;
		if (AiCrewFight.slept(m) || AiBattle.skipped(player, m)) return STOP;
		AiBattle battle = AiBattle.current(player);
		if (battle == null || !battle.live()) return null;
		long now = System.currentTimeMillis();
		if (battle.avoid(player, m, now) && !(event.getAttacker() == player && AiBattleLead.takes(battle, player, m, now))) return STOP;
		if (event.getAttacker() == player && AiBattleLead.waits(player, m, now)) return STOP;
		Creature actor = event.getAttacker();
		if (!AiBattle.poleGuard && actor.getAttackType() == WeaponType.POLE)
		{
			for (Monster other : battle.view.threats())
			{
				if (other != m && (other.isSleeping() || battle.ledger.pendingControl(other, now, true) || AiCrewFight.slept(other))
					&& actor.calculateDistance2D(other) <= actor.getPhysicalAttackRange() + 80) return STOP;
			}
		}
		if (actor == player && actor.getAttackType() == WeaponType.BOW && battle.view.threats().contains(m))
		{
			int hit = actor.calculateTimeBetweenAttacks();
			if (battle.ledger.incoming(m, now, now + hit) >= m.getCurrentHp())
			{
				battle.ledger.saved.incrementAndGet();
				return STOP;
			}
			battle.ledger.outgoing(player.getObjectId(), m, 0, now + hit + 150, AiBattleSkills.damage(player, m, null));
		}
		return null;
	}

	private TerminateReturn cast(OnCreatureSkillUse event)
	{
		Skill skill = event.getSkill();
		if (skill == null || !AiTacticsOdds.offensive(skill)) return null;
		var battle = AiBattle.current(player);
		long now = System.currentTimeMillis();
		boolean ordered = event.getCaster() == player && event.getTarget() instanceof Monster m && battle != null && battle.ledger.isOwner(player, m, skill, now);
		if (!ordered && event.getCaster() == player && event.getTarget() instanceof Monster foe && AiBattle.normal(foe)
			&& AiBattleThrift.wasted(player, skill) && !AiBattleThrift.blows(player, foe, skill)) return STOP;
		if (!ordered && !participates()) return null;
		if (skill.isAOE() && (AiTacticsOdds.harms(skill) || AiTacticsOdds.control(skill)) && event.getTargets() != null)
		{
			for (var target : event.getTargets())
			{
				if (target instanceof Monster m && (m.isSleeping() || AiCrewFight.slept(m)
					|| battle != null && battle.ledger.pendingControl(m, now, true))) return STOP;
			}
		}
		if (!(event.getTarget() instanceof Monster m) || !AiBattle.normal(m)) return null;
		if (AiTacticsOdds.pvpOnly(skill)) return STOP;
		if ((AiBattle.skipped(player, m) || (!ordered && AiCrewFight.slept(m))) && AiTacticsOdds.harms(skill)) return STOP;
		if (battle == null || !battle.live() || ordered) return null;
		if (AiTacticsOdds.harms(skill) && battle.avoid(player, m, now)) return STOP;
		if (AiTacticsOdds.control(skill) && (AiBattleSkills.held(m) || battle.ledger.pendingControl(m, now, false))) return STOP;
		if (!battle.view.threats().contains(m)) return null;
		if (event.getCaster() != player) return null;
		int cast = AiBattleSkills.castMs(player, skill);
		boolean track = !skill.isAOE() && skill.isContinuous() && (AiBattleSkills.control(skill) ||
			(skill.isDebuff() && !skill.isDamage() && AiTacticsOdds.rolls(skill)));
		if (track)
		{
			var choice = AiBattleSkills.option(battle, player, m, skill, false, now);
			if (choice == null) return STOP;
			var shot = new AiBattleLedger.Pending(player.getObjectId(), skill.getId(), now + cast + 1100, AiTacticsOdds.sleepKind(skill), choice.key());
			if (!battle.ledger.slot(m, skill).book(shot, now, choice.limit())) return STOP;
		}
		if (skill.isDamage() && !skill.isAOE())
		{
			if (!track && battle.ledger.incoming(m, now, now + cast) >= m.getCurrentHp())
			{
				battle.ledger.saved.incrementAndGet();
				return STOP;
			}
			battle.ledger.outgoing(player.getObjectId(), m, skill.getId(), now + cast + 100, AiBattleSkills.damage(player, m, skill));
		}
		return null;
	}

	private void damage(OnCreatureDamageDealt event)
	{
		if (!(event.getTarget() instanceof Monster m) || event.isDamageOverTime()) return;
		var battle = AiBattle.current(player);
		if (battle == null || !battle.live() || !battle.view.threats().contains(m)) return;
		battle.ledger.hit(event.getAttacker().getObjectId(), m, event.getSkill() == null ? 0 : event.getSkill().getId(),
			event.getDamage(), System.currentTimeMillis());
	}
}
