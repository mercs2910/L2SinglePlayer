package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.aibots.AiBattleRules.Tactic;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.Summon;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.targets.TargetType;
import org.l2jmobius.gameserver.taskmanagers.AutoUseTaskManager;

/**
 * One local decision per party (or solo hunter). The encounter owns the focus, reservations and landing evidence.
 * Only the actor's existing attack, useMagic, movement and supply paths can spend anything or affect the world.
 */
final class AiBattle
{
	private static final Logger LOG = Logger.getLogger(AiBattle.class.getName());
	private static final Map<Player, AiBattleWatch> TRACKED = new ConcurrentHashMap<>();
	private static final Map<Object, AiBattle> GROUPS = new ConcurrentHashMap<>();
	private record BuffTarget(Party party, int target, String effect) {}
	private static final Map<BuffTarget, Long> BUFFS = new ConcurrentHashMap<>();
	private static volatile AiBattleJev jev;

	static AiBattleJev jev()
	{
		return jev;
	}
	private static boolean initialized;
	private static int pulse;
	static boolean poleGuard;
	private static final int TICK_MS = 200;

	record View(List<Player> allies, List<Monster> threats, Monster focus, boolean spread, boolean ranged, boolean danger,
		int lowest, Map<Player, Integer> pressure, Tactic tactic, long at)
	{
		static final View EMPTY = new View(List.of(), List.of(), null, false, false, false, 100, Map.of(), Tactic.FOCUS, 0);

		int attackers(Player p)
		{
			return pressure.getOrDefault(p, 0);
		}
	}

	final AiBattleLedger ledger = new AiBattleLedger();
	volatile View view = View.EMPTY;
	private final Map<Player, Long> busy = new ConcurrentHashMap<>();
	private final Map<Creature, Long> taunted = new HashMap<>();
	private final Map<Player, Long> stepped = new HashMap<>();
	private final Map<Monster, Long> met = new HashMap<>();
	private final AiBattleStrategy strategy = new AiBattleStrategy();
	private long seen, engaged;
	private double dps;
	private AiCrew.Team crew;
	/** Our raid boss and his servants: the same rules, the targets and the places by {@link AiCrewRaid}. */
	private volatile boolean raid;

	static synchronized void init()
	{
		if (initialized) return;
		initialized = true;
		AiBattleNavigation.init();
		AiBattleMemory.init();
		jev = AiBattleJev.configured();
		try
		{
			Skill.class.getField("AIBOTS_EFFECT").set(null, (Consumer<BuffInfo>)AiBattle::result);
			AutoUseTaskManager.class.getField("AIBOTS_SKILL").set(null, (BiFunction<Player, Skill, Skill>)AiBattle::choose);
		}
		catch (ReflectiveOperationException e)
		{
			LOG.warning("Battle: core callbacks H25/H26 are missing. Run setup 09 for outcome learning and skill selection.");
		}
		try
		{
			Creature.class.getField("AIBOTS_SPARE").set(null, (BiPredicate<Creature, Creature>)AiBattle::spare);
			poleGuard = true;
		}
		catch (ReflectiveOperationException e) { LOG.warning("Battle: conservative polearm protection, hook H27 is absent."); }
		ThreadPool.scheduleAtFixedRate(AiBattle::tick, TICK_MS, TICK_MS);
	}

	static void reset()
	{
		GROUPS.clear();
		BUFFS.clear();
		if (jev != null) jev.reset();
		AiBattleMemory.reset();
	}

	static void join(Player p, AiBot bot)
	{
		if (p != null && initialized) TRACKED.computeIfAbsent(p, actor -> new AiBattleWatch(actor, bot));
	}

	static void leave(Player p)
	{
		if (p == null) return;
		var watch = TRACKED.remove(p);
		if (watch != null) watch.close();
		AiBattleNavigation.leave(p);
		AiBattleThrift.forget(p);
		GROUPS.remove(p);
	}

	static boolean normal(Monster m)
	{
		return (m != null) && m.isSpawned() && !m.isAlikeDead() && (!AiCrewRaid.kind(m) || AiCrewRaid.mine(m)) && !m.isFakePlayer()
			&& m.isTargetable() && !m.isInsideZone(ZoneId.PEACE) && !m.isInsideZone(ZoneId.SIEGE);
	}

	private static Object key(Player p)
	{
		Party party = p.getParty();
		return party == null ? p : party;
	}

	static AiBattle current(Player p)
	{
		return p == null ? null : GROUPS.get(key(p));
	}

	static boolean coordinated(Player p)
	{
		var battle = current(p);
		if (battle == null || !battle.live()) return false;
		var w = TRACKED.get(p);
		return w != null && w.participates() && battle.view.allies.contains(p);
	}

	private static boolean spare(Creature actor, Creature target)
	{
		Player player = owner(actor);
		if (!(target instanceof Monster m) || player == null || !normal(m)) return false;
		// The second blow of a golem never pulls a monster that fights nobody.
		if (AiSmith.pair(actor) && AiBot.victimOf(m) == null) return true;
		var watch = TRACKED.get(player);
		if (watch == null || !watch.participates()) return false;
		var battle = current(player);
		return m.isSleeping() || AiCrewFight.slept(m) || (battle != null && battle.ledger.pendingControl(m, System.currentTimeMillis(), true));
	}

	static boolean claimBuff(Player p, AiBuffs.Cast cast, long now)
	{
		var party = p.getParty();
		if (party == null) return true;
		var s = cast.skill();
		int id = AiBuffs.castOnSelf(s) ? 0 : cast.target().getObjectId();
		String kind = s.getAbnormalType().isNone() ? Integer.toString(s.getId()) : s.getAbnormalType().name();
		var key = new BuffTarget(party, id, kind);
		// Somebody is casting it on the whole party already.
		if (id != 0 && BUFFS.getOrDefault(new BuffTarget(party, 0, kind), 0L) > now) return false;
		long until = now + AiBattleSkills.castMs(p, s) + 450;
		Long last = BUFFS.putIfAbsent(key, until);
		return last == null || last <= now && BUFFS.replace(key, last, until);
	}

	static boolean healing(Player caster, Player target)
	{
		var battle = current(caster);
		return battle != null && battle.live() && (battle.ledger.healing(target, System.currentTimeMillis()) || AiBattleThrift.spared(battle.view, caster, target));
	}

	boolean live()
	{
		return !view.threats.isEmpty() && System.currentTimeMillis() - view.at < 1000;
	}

	static Monster focus(Player p)
	{
		var battle = current(p);
		if (battle == null || battle.view.spread || !coordinated(p)) return null;
		Monster m = battle.view.focus;
		return normal(m) && !AiPilgrimQuest.letPilgrimFinish(p, m.getId()) && !AiCrewFight.slept(m) && m.isAutoAttackable(p) && p.calculateDistance3D(m) < 1500
			&& Math.abs(p.getZ() - m.getZ()) < 350 && GeoEngine.getInstance().canSeeTarget(p, m) ? m : null;
	}

	private static AiCrewOrders orders(Player p)
	{
		final AiBattleWatch watch = TRACKED.get(p);
		if (watch == null) return null;
		final String captain = watch.bot == null ? p.getName() : watch.bot.getGoals().getModePlayer();
		final AiCrew.Team team = AiCrew.teamOf(captain);
		if (team == null || (watch.bot != null && !captain.equalsIgnoreCase(AiCompanion.owner(watch.bot)))) return null;
		return team.orders;
	}

	static boolean skipped(Player p, Monster m)
	{
		final AiCrewOrders orders = orders(p);
		return orders != null && orders.skip(m);
	}

	private static Monster assigned(Player p, long now)
	{
		final AiBattleWatch watch = TRACKED.get(p);
		if (watch == null || watch.bot == null) return null;
		final AiCrewOrders orders = orders(p);
		return orders == null ? null : orders.target(watch.bot, p, now);
	}

	static Creature allowed(Player p, Creature choice)
	{
		if (choice instanceof Monster mob && AiBattlePath.unavailable(p, mob)) return null;
		if (choice instanceof Monster chosen && choice == assigned(p, System.currentTimeMillis())) return blocked(p, chosen) ? null : choice;
		if (choice instanceof Monster m && normal(m) && blocked(p, m)) choice = null;
		// The tank does not run to the monster nearest to him when another stands beside the archers.
		Creature led = choice == null || AiGroup.isTank(p) && choice instanceof Monster m && AiBattleLead.quiet(m) ? AiBattleLead.next(p) : null;
		final Creature target = led == null ? choice : led;
		return target instanceof Monster mob && (skipped(p, mob) || AiPilgrimQuest.letPilgrimFinish(p, mob.getId())) ? null : target;
	}

	static boolean groupMoving(Player p)
	{
		var battle = current(p);
		return battle != null && battle.live() && battle.view.allies.size() > 1 && battle.view.threats.size() > 1 && coordinated(p);
	}

	static boolean blocked(Player p, Monster m)
	{
		var battle = current(p);
		long now = System.currentTimeMillis();
		return skipped(p, m) || AiPilgrimQuest.letPilgrimFinish(p, m.getId()) || AiCrewFight.slept(m) || AiBattleLoot.busy(p, now) || AiBattleLead.waits(p, m, now)
			|| (battle != null && coordinated(p) && battle.avoid(p, m, now) && !AiBattleLead.takes(battle, p, m, now));
	}

	boolean avoid(Player p, Monster m, long now)
	{
		// A personal attack overrides party focus, never a reserved sleep or a non-combat restriction.
		if (m != null && m == assigned(p, now)) return m.isSleeping() || AiCrewFight.slept(m) || ledger.pendingControl(m, now, true);
		View state = view;
		if (AiCrewFight.slept(m)) return true;
		if (m == state.focus && !state.spread) return false; // Last remaining sleeper is deliberately woken.
		if (ledger.pendingControl(m, now, true)) return true;
		if (m.isSleeping() && state.threats.stream().anyMatch(other -> other != m && normal(other) && !other.isSleeping())) return true;
		if (state.spread || !normal(state.focus)) return false;
		return state.threats.contains(m) || AiBot.victimOf(m) == null;
	}

	boolean underFire(Monster m)
	{
		for (Player p : view.allies)
		{
			if ((p.isAttackingNow() && p.getAI().getAttackTarget() == m) ||
				(p.isCastingNow() && p.getAI().getCastTarget() == m && p.getLastSkillCast() != null && AiTacticsOdds.harms(p.getLastSkillCast()))) return true;
			var pet = p.getSummon();
			if (pet != null && pet.isAttackingNow() && pet.getAI().getAttackTarget() == m) return true;
		}
		return false;
	}

	boolean advised(Tactic tactic)
	{
		return strategy.advised(tactic);
	}

	boolean tankHas(Monster m, long now)
	{
		return AiBattleThrift.tankHas(view, m, now - met.getOrDefault(m, now), taunted.containsKey(m), advised(Tactic.INTERCEPT));
	}

	boolean free(Player p, long now)
	{
		return now >= busy.getOrDefault(p, 0L);
	}

	double remaining(Monster m, long now)
	{
		double life = ledger.lifeMs(m, now, Math.max(1, dps));
		if (m != view.focus && normal(view.focus)) life += Math.min(12_000, ledger.lifeMs(view.focus, now, Math.max(1, dps)));
		return life;
	}

	private static void result(BuffInfo info)
	{
		if (!(info.getEffector() instanceof Player p) || !(info.getEffected() instanceof Monster m)) return;
		AiBattle battle = current(p);
		if (battle == null || !TRACKED.containsKey(p)) return;
		try
		{
			battle.ledger.feedback(p, m, info.getSkill(), info.isInUse() && !info.isRemoved() && m.getEffectList().getBuffInfoBySkillId(info.getSkill().getId()) == info, System.currentTimeMillis());
		}
		catch (RuntimeException e) { LOG.log(Level.WARNING, "Battle outcome", e); }
	}

	private static Skill choose(Player p, Skill fallback)
	{
		if (!(p.getTarget() instanceof Monster m) || !TRACKED.containsKey(p) || !normal(m)) return fallback;
		if (AiBattleThrift.plain(p) && AiTacticsOdds.offensive(fallback)) return AiBattleThrift.blow(p, m);
		var battle = current(p);
		if (battle == null || !coordinated(p) || !battle.view.threats.contains(m)) return fallback;
		try
		{
			return AiBattleSkills.choose(battle, p, m, fallback, System.currentTimeMillis());
		}
		catch (RuntimeException e)
		{
			LOG.log(Level.WARNING, "Battle skill", e);
			return fallback;
		}
	}

	private static void tick()
	{
		long now = System.currentTimeMillis();
		if (pulse % 2 == 0) AiBattleNavigation.tick(now);
		if (pulse % 25 == 0) AiBattlePath.expire(now);
		Set<Object> visited = new HashSet<>();
		for (var watch : TRACKED.values())
		{
			try
			{
				Player p = watch.player;
				if (!p.isOnline() || (watch.bot == null && !AiCrewFight.driven(p)))
				{
					if (watch.bot == null && !p.isOnline()) AiCrewFight.disconnected(p);
					leave(p);
					continue;
				}
				watch.pulled(now);
				watch.pet();
				if (!watch.participates()) continue;
				watch.supplies(now);
				AiBattleLoot.loot(p, now);
				AiSpoiler.rest(p);
				AiSmith.rest(p);
				AiFamily.between(p);
				Object key = key(p);
				if (!visited.add(key)) continue;
				AiBattle battle = GROUPS.computeIfAbsent(key, id -> new AiBattle());
				battle.seen = now;
				// Idle hunters need less frequent scans. Active groups, including newly assaulted supports, react immediately.
				if (battle.engaged == 0 && !p.isInCombat() && !(p.getTarget() instanceof Monster)
					&& !(key instanceof Party) && ((p.getObjectId() + pulse) & 3) != 0) continue;
				battle.decide(key, p, now);
			}
			catch (RuntimeException e) { LOG.log(Level.WARNING, "Party combat decision", e); }
		}
		if (++pulse % 25 == 0) BUFFS.entrySet().removeIf(e -> e.getValue() <= now);
		GROUPS.entrySet().removeIf(e -> {
			var battle = e.getValue();
			if (!visited.contains(e.getKey()) && (now - battle.seen > 1200))
			{
				battle.end(now);
				return now - battle.seen > 10_000;
			}
			return false;
		});
	}

	private static Player owner(Creature victim)
	{
		return victim instanceof Player p ? p : victim instanceof Summon pet ? pet.getOwner() : null;
	}

	private void decide(Object key, Player anchor, long now)
	{
		ledger.reconcile(now);
		List<Player> party = key instanceof Party group ? List.copyOf(group.getMembers()) : List.of(anchor);
		List<Player> actors = new ArrayList<>(), allies = new ArrayList<>();
		crew = null;
		raid = AiCrewRaid.fight(anchor);
		int height = raid ? 700 : 350;
		for (Player p : party)
		{
			if (p == null || !p.isOnline() || p.isAlikeDead() || p.isTeleporting() || (key(p) != key)
				|| p.calculateDistance3D(anchor) > 1550 || Math.abs(p.getZ() - anchor.getZ()) > height) continue;
			allies.add(p);
			var w = TRACKED.get(p);
			if ((w != null) && w.participates()) actors.add(p);
			if (w == null || w.bot == null)
			{
				var team = AiCrew.teamOf(p.getName());
				if (team != null && (team.auto || team.orders.hasRules() || team.slept != null || AiCompanion.picker(p.getName()) != null || team.retreatUntil > 0)) crew = team;
			}
		}
		if (actors.isEmpty() || (crew != null && (crew.puller != null || crew.retreatUntil > 0 || crew.campUntil > 0 ||
			AiCrewPack.gathering(crew) || (!raid && AiCrewTrip.engaged(crew) != null))))
		{
			end(now);
			return;
		}
		Set<Monster> engagedTargets = new HashSet<>();
		for (Player p : allies)
		{
			if ((p.getTarget() instanceof Monster m) && normal(m) && (p.isAttackingNow() || p.isCastingNow() && p.getLastSkillCast() != null &&
				AiTacticsOdds.offensive(p.getLastSkillCast()) || p.getAI().getIntention() == Intention.ATTACK)) engagedTargets.add(m);
			if (!raid && p.getTarget() instanceof Creature c && c.isRaid()) { end(now); return; }
		}
		List<Monster> threats = new ArrayList<>();
		for (Monster m : World.getVisibleObjectsInRange(anchor, Monster.class, 1500))
		{
			if (!normal(m) || Math.abs(m.getZ() - anchor.getZ()) > height || !m.isAutoAttackable(anchor)
				|| (crew != null && AiCrewFight.ignored(crew, m))) continue;
			Creature v = AiBot.victimOf(m);
			Player victim = owner(v);
			if (victim != null && !allies.contains(victim)) continue;
			if (victim == null && !engagedTargets.contains(m) && !((AiBattleSkills.held(m) || ledger.pendingControl(m, now, false))
				&& view.threats.contains(m))) continue;
			if (!GeoEngine.getInstance().canSeeTarget(anchor, m) && actors.stream().noneMatch(p -> GeoEngine.getInstance().canSeeTarget(p, m))) continue;
			threats.add(m);
		}
		if (threats.isEmpty())
		{
			if (engaged > 0 && now - engaged > 1500) end(now);
			else view = View.EMPTY;
			return;
		}
		engaged = now;
		met.keySet().retainAll(threats);
		for (Monster m : threats) met.putIfAbsent(m, now);
		boolean spread = crew != null && crew.spread;
		int lowest = 100, mana = 100, exposed = 0, loose = 0, closing = 0, ranged = 0, controllers = 0, held = 0, front = 0, damage = 100;
		boolean tank = false;
		for (Player p : allies)
		{
			lowest = Math.min(lowest, p.getCurrentHpPercent());
			if (AiGroup.isTank(p)) { tank = true; front = Math.max(front, p.getCurrentHpPercent()); }
			else if (!AiGroup.isSupport(p) && !AiBattleThrift.arrowsOnly(p)) damage = Math.min(damage, p.getCurrentMpPercent());
			if (AiGroup.isSupport(p)) { mana = Math.min(mana, p.getCurrentMpPercent()); controllers++; }
			else if (AiTactics.ranged(p)) ranged++;
		}
		if (controllers == 0) mana = anchor.getCurrentMpPercent();
		Map<Player, Integer> pressure = new HashMap<>();
		int concentrated = 0;
		for (Monster m : threats)
		{
			if (AiBattleSkills.held(m)) continue;
			loose++;
			Creature victim = AiBot.victimOf(m);
			if (victim instanceof Player p)
			{
				int count = pressure.merge(p, 1, Integer::sum);
				if (AiGroup.isTank(p)) held++;
				if (!AiGroup.isTank(p)) concentrated = Math.max(concentrated, count);
				if (AiGroup.isSupport(p) || AiTactics.ranged(p)) exposed++;
			}
			if (victim != null && AiTactics.melee(m) && AiBattleSkills.arrival(m, victim) > 300) closing++;
		}
		int risk = Math.max(exposed, concentrated >= 2 ? concentrated : 0);
		boolean danger = (lowest < 60) || (risk >= 2) || (loose >= 4);
		Tactic local = AiBattleRules.local(loose, risk, lowest, mana, ranged, tank);
		var state = new AiBattleJev.State(allies.size(), threats.size(), loose, exposed, lowest / 10 * 10, mana / 10 * 10, ranged,
			controllers, tank, closing, Math.min(4, ledger.resisted.get()), 0, false, concentrated,
			held, front / 20 * 20, damage / 10 * 10);
		Tactic tactic = strategy.tactic(jev, state, local, now);
		Monster main = primary(actors, allies, threats, pressure, now, tactic);
		view = new View(List.copyOf(allies), List.copyOf(threats), main, spread, ranged > 0, danger, lowest, Map.copyOf(pressure), tactic, now);
		AiBattleReview.sample(party, view, now);
		AiBattleKit.consider(party, now);
		dps = 0;
		if (main != null)
		{
			for (Player p : allies)
			{
				if (!AiGroup.isSupport(p)) dps += Math.max(20, AiBattleSkills.damage(p, main, null) * 1000 / Math.max(700, p.calculateTimeBetweenAttacks()));
			}
		}
		ledger.prune(threats, now);
		for (Player p : actors) family(p, now, true);
		// Life support comes before a taunt, a disable, an opener or a damage skill.
		for (Player p : actors) if (AiGroup.isHealer(p)) heal(p, allies, now);
		for (Player p : actors) if (AiGroup.isBuffer(p) || (actors.size() == 1 && !AiGroup.isHealer(p))) heal(p, allies, now);
		// Tank first. A claimed target remains reserved through the cast and the hate update.
		AiBattleLine.expire(taunted, now);
		for (Player p : actors) if (AiGroup.isTank(p)) peel(p, now);
		for (Player p : actors)
		{
			if (p.getLevel() < 68 || !AiGroup.isTank(p) || !free(p, now) || !AiBattleSkills.ready(p)) continue;
			Skill skill = AiTanks.choose(this, p, now);
			if (skill != null && (!AiTanks.support(skill.getId()) || claimBuff(p, new AiBuffs.Cast(skill, p), now)))
				cast(p, p, skill, now);
		}
		for (Player p : actors) if (AiBattleLine.bard(p)) peel(p, now);
		for (Player p : actors)
		{
			Skill skill = free(p, now) && AiBattleSkills.ready(p) ? AiSmith.is(p) ? AiSmith.choose(this, p, now) : AiSpoiler.choose(this, p, now) : null;
			if (skill != null) cast(p, skill.getTargetType() == TargetType.ONE || skill.getTargetType() == TargetType.AREA ? main : p, skill, now);
		}
		for (Player p : actors) family(p, now, false);
		AiBattleSkills.assign(this, actors, now);
		for (Player p : actors) AiBattleThrift.hex(this, p, now);
		for (Player p : actors) direct(p, now);
	}

	private void family(Player p, long now, boolean rescue)
	{
		if (!free(p, now) || !AiBattleSkills.ready(p)) return;
		var next = AiFamily.next(this, p, now, rescue);
		if (next != null && (next.skill().isDebuff() || next.skill().isDamage() || claimBuff(p, next, now))) cast(p, next.target(), next.skill(), now);
	}

	private void end(long now)
	{
		if (engaged != 0)
		{
			strategy.finish(jev, ledger, now);
			ledger.clear();
			engaged = 0;
			busy.clear();
			taunted.clear();
			stepped.clear();
			met.clear();
		}
		view = View.EMPTY;
	}

	private Monster primary(List<Player> actors, List<Player> allies, List<Monster> threats, Map<Player, Integer> pressure,
		long now, Tactic stance)
	{
		if (raid) return AiCrewRaid.focus(actors.stream().filter(p -> !AiGroup.isTank(p)).findFirst().orElse(actors.get(0)));
		Player caller = null;
		for (Player p : actors)
		{
			caller = AiAssist.giver(p);
			if (caller != null) break;
		}
		if (caller == null)
		{
			for (Player p : allies)
			{
				if (!TRACKED.containsKey(p) && (p.isAttackingNow() || p.isCastingNow() && p.getLastSkillCast() != null
					&& AiTacticsOdds.harms(p.getLastSkillCast())) && p.getTarget() instanceof Monster)
				{
					caller = p;
					break;
				}
			}
		}
		Monster named = caller != null && caller.getTarget() instanceof Monster m ? m : null;
		if ((named == null || !threats.contains(named)) && AiBattleThrift.finish(view.focus, actors, allies, threats)
			&& !AiCrewFight.slept(view.focus) && !ledger.pendingControl(view.focus, now, true)) return view.focus;
		Monster best = null, sleeping = null;
		double bestScore = Double.NEGATIVE_INFINITY;
		for (Monster m : threats)
		{
			if (AiCrewFight.slept(m) || ledger.pendingControl(m, now, true)) continue;
			if (m.isSleeping())
			{
				if (sleeping == null || m.getCurrentHp() < sleeping.getCurrentHp()) sleeping = m;
				continue;
			}
			if (m == named) return m;
			double hp = m.getCurrentHp() / Math.max(1, m.getMaxHp());
			double score = (1 - hp) * 100;
			if (crew != null && crew.orders.prefers(m.getId())) score += 45;
			if (AiBattleSkills.held(m) && m != view.focus) score -= 75;
			if (ledger.pendingControl(m, now, false) && m != view.focus) score -= 40;
			if (AiBot.victimOf(m) instanceof Player v)
			{
				if (!AiGroup.isTank(v)) score += 12 * Math.min(4, Math.max(0, pressure.getOrDefault(v, 0) - 1));
				if (AiGroup.isHealer(v)) score += stance == Tactic.PROTECT ? 65 : 42;
				else if (AiTactics.ranged(v)) score += 25;
				if (v.getCurrentHpPercent() < 32 && hp > .1) score += 90;
				// The tank taunts first, the party shoots what he holds.
				if (AiGroup.isTank(v)) score += 60;
				score -= Math.min(12, m.calculateDistance2D(v) / 80);
			}
			for (Player p : actors) if (p.getTarget() == m && !AiGroup.isSupport(p)) score += 9;
			if (score > bestScore || (score == bestScore && best != null && best.getObjectId() > m.getObjectId()))
			{
				best = m;
				bestScore = score;
			}
		}
		return best == null ? sleeping : best;
	}

	boolean issue(AiBattleSkills.Option o, long now)
	{
		Player p = o.caster();
		Monster m = o.target();
		if (!free(p, now) || !AiBattleSkills.ready(p) || !normal(m) || !TRACKED.containsKey(p)) return false;
		var slot = ledger.slot(m, o.skill());
		int cast = AiBattleSkills.castMs(p, o.skill());
		var reservation = new AiBattleLedger.Pending(p.getObjectId(), o.skill().getId(), now + cast + 1100,
			AiTacticsOdds.sleepKind(o.skill()), o.key());
		if (!slot.book(reservation, now, o.limit())) return false;
		boolean issued = false;
		try
		{
			issued = cast(p, m, o.skill(), now);
			if (issued && AiDebugLog.on(p.getName()))
				AiDebugLog.log(p.getName(), "COMBAT", "PVE TRY " + o.skill().getName() + " -> " + m.getName() + "#" +
					m.getObjectId() + " chance=" + Math.round(o.chance()) + " limit=" + o.limit() + " cast=" + cast);
			return issued;
		}
		finally { if (!issued) slot.cancel(reservation, now); }
	}

	static boolean manual(Player p, Monster m, long now)
	{
		if (!normal(m) || !TRACKED.containsKey(p) || !AiBattleSkills.ready(p)) return false;
		var watch = TRACKED.get(p);
		if (watch == null || watch.bot == null || watch.bot.isEscaping() || watch.bot.getCombat().isFleeing() ||
			watch.bot.getHunt().isFleeing() || watch.bot.getHunt().isRetreating() || AiSiege.busy(watch.bot)
			|| p.isInDuel() || p.isInOlympiadMode() || p.isOnEvent() || p.isCursedWeaponEquipped()) return false;
		var battle = GROUPS.computeIfAbsent(key(p), k -> new AiBattle());
		battle.seen = now;
		var choice = AiBattleSkills.manual(battle, p, m, now);
		return choice != null && battle.issue(choice, now);
	}

	private boolean cast(Player p, Creature target, Skill s, long now)
	{
		if (!AiBattleSkills.ready(p) || !free(p, now) || !AiBattleSkills.canReach(p, target, s)) return false;
		var old = p.getTarget();
		busy.put(p, now + 300);
		try
		{
			p.setTarget(target);
			if (p.getTarget() != target || !p.useMagic(s, false, true)) return false;
			busy.put(p, now + Math.max(250, AiBattleSkills.castMs(p, s) - 100));
			return true;
		}
		finally
		{
			// The cast owns its own target. Don't leave an autoplay fighter pointing at a
			// previous pull for the entire duration of Sleep, Stun Shot or a rescue cast.
			if (p.getTarget() == target)
			{
				View state = view;
				Monster main = state.focus;
				if (p.isAutoPlaying() && !state.spread && old instanceof Monster && old != main && normal(main) && assigned(p, now) == null
					&& main.isAutoAttackable(p) && p.calculateDistance3D(main) <= 1500 && GeoEngine.getInstance().canSeeTarget(p, main))
					old = main;
				if (target != old) p.setTarget(old);
			}
		}
	}

	private void heal(Player p, List<Player> members, long now)
	{
		if (view.lowest > AiBattleThrift.healAt(view, p) || !free(p, now) || !AiBattleSkills.ready(p)) return;
		Player ally = members.stream().filter(v -> !v.isAlikeDead() && v.getCurrentHpPercent() < (view.attackers(v) >= 2 ? 85 : 73)
			&& v.calculateDistance3D(p) < 900 && !ledger.healing(v, now) && GeoEngine.getInstance().canSeeTarget(p, v))
			.min(Comparator.comparingInt(v -> AiBattleRules.healPriority(v.getCurrentHpPercent(), view.attackers(v)))).orElse(null);
		if (ally == null || AiBattleThrift.spared(view, p, ally) || (raid && AiCrewRaid.enough(p, ally, ally.getCurrentHpPercent()))) return;
		Skill s = AiTacticsPlan.heal(p, ally, ally.getCurrentHpPercent() < 48);
		if (s != null && cast(p, ally, s, now)) ledger.healingUntil(ally, now + AiBattleSkills.castMs(p, s) + 250);
	}

	private void peel(Player p, long now)
	{
		if (!free(p, now) || !AiBattleSkills.ready(p)) return;
		if (AiBattleLine.defend(p, view))
		{
			Skill shield = AiTactics.ready(p, AiTactics.profile(p), 110);
			if (shield != null && cast(p, p, shield, now)) return;
		}
		if (now < taunted.getOrDefault(p, 0L)) return;
		// Aura of Hate is centred on the tank. A neutral pack or a sleeper in the radius vetoes it.
		Skill aura = AiGroup.isTank(p) ? AiTactics.ready(p, AiTactics.profile(p), 18) : null;
		if (aura != null && p.getCurrentMp() >= AiBattleSkills.cost(aura))
		{
			int loose = 0;
			boolean safe = true;
			for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, aura.getAffectRange() + 40))
			{
				if (m.isAlikeDead()) continue;
				if (!view.threats.contains(m) || m.isSleeping() || AiCrewFight.slept(m) || ledger.pendingControl(m, now, true))
				{
					safe = false;
					break;
				}
				if (p.calculateDistance3D(m) <= aura.getAffectRange() && AiBot.victimOf(m) instanceof Player v &&
					!AiGroup.isTank(v) && !taunted.containsKey(m) && GeoEngine.getInstance().canSeeTarget(p, m)) loose++;
			}
			if (safe && loose >= (AiBattleLead.tired(p) ? 3 : 2) && cast(p, p, aura, now))
			{
				long until = now + AiBattleSkills.castMs(p, aura) + 400;
				taunted.put(p, until);
				for (Monster m : view.threats)
					if (p.calculateDistance3D(m) <= aura.getAffectRange()) taunted.put(m, until);
				return;
			}
		}
		Monster need = raid ? AiCrewRaid.taunts(p, m -> taunted.containsKey(m)) : view.threats.stream().filter(m -> !AiBattleSkills.held(m) && !AiCrewFight.slept(m) &&
			!ledger.pendingControl(m, now, false) && AiBot.victimOf(m) instanceof Player v && v != p &&
			!AiGroup.isTank(v) && !taunted.containsKey(m) && p.calculateDistance3D(m) <= 620 &&
			AiBattleThrift.taunt(this, p, v, m, now) && GeoEngine.getInstance().canSeeTarget(p, m))
			.max(Comparator.comparingDouble(m -> {
				if (!(AiBot.victimOf(m) instanceof Player v)) return Double.NEGATIVE_INFINITY;
				return AiBattleLine.priority(v) + 250 * view.attackers(v)
					+ 12 * (100 - v.getCurrentHpPercent()) - p.calculateDistance2D(m);
			})).orElse(null);
		if (need == null) return;
		Skill s = AiTactics.first(p, AiTactics.profile(p), "taunt", need, skill -> !skill.isAOE() &&
			AiBattleSkills.canReach(p, need, skill));
		if (s == null) return;
		if (aura != null && !(raid && !need.isRaidMinion()) && AiBattleLine.gathering(p, view, aura.getAffectRange()) &&
			p.getCurrentMp() >= AiBattleSkills.cost(aura)) return;
		if (cast(p, need, s, now))
		{
			long until = now + AiBattleSkills.castMs(p, s) + 400;
			taunted.put(p, until);
			taunted.put(need, until);
		}
	}

	private void direct(Player p, long now)
	{
		Monster main = view.focus;
		if (!p.isAutoPlaying() || !free(p, now) || !AiBattleSkills.ready(p)) return;
		var w = TRACKED.get(p);
		if (w == null || !w.participates() || AiBattleLoot.busy(p, now)) return;
		final Monster marked = raid ? null : assigned(p, now);
		if (view.spread && marked == null)
		{
			if (p.getTarget() instanceof Monster selected && avoid(p, selected, now)) stop(p, selected);
			return;
		}
		if (raid)
		{
			if (AiCrewRaid.draws(p))
			{
				if (p.getAI().getIntention() == Intention.ATTACK) p.getAI().setIntentionActive();
				p.setTarget(null); // Else the core's autoplay sends him to the boss again.
				return;
			}
			if (AiGroup.isTank(p)) main = AiCrewRaid.focus(p);
		}
		else if (marked != null) main = marked;
		else if (p.isInParty() && (AiGroup.isTank(p) || AiBattleLine.bard(p))) main = AiBattleLead.front(this, p, main, now);
		if (main == null || !normal(main) || !main.isAutoAttackable(p) || skipped(p, main) || p.calculateDistance3D(main) > 1500) return;
		if (AiPilgrimQuest.letPilgrimFinish(p, main.getId()) || AiBattleLead.waits(p, main, now)
			|| (w.bot != null && w.bot.getHunt().recovering(p) && !main.isRaid() && !main.isRaidMinion() && AiBattleLead.quiet(main)))
		{
			stop(p, main);
			AiBattleKnot.gather(p, view, stepped, now);
			return;
		}
		if (p.getTarget() != null && !(p.getTarget() instanceof Monster)) return;
		if (!p.isMoving() && !p.isMovementDisabled() && now >= stepped.getOrDefault(p, 0L) && AiBattleRoute.blocked(p, main))
		{
			stepped.put(p, now + 900);
			var route = AiBattlePath.plan(p, main, AiBattlePath.radius(p, main, AiBattlePath.range(p)));
			if (route != null) p.getAI().setIntentionMoveTo(route.step());
			return;
		}
		if (!GeoEngine.getInstance().canSeeTarget(p, main)) return;
		if (p.getTarget() instanceof Monster other && other != main) stop(p, other);
		if (AiGroup.isSupport(p) && view.allies.size() > 1 && (view.danger || view.lowest < 73))
		{
			if (!p.isMoving() && now >= stepped.getOrDefault(p, 0L)) position(p, now);
			return;
		}
		if (p.getTarget() != main) p.setTarget(main);
		var pet = p.getSummon();
		if (pet != null && (w.bot == null || !w.bot.getPet().holds(p)) && !pet.isAlikeDead() && !pet.isCastingNow() && pet.hasAI() && pet.getAI().getAttackTarget() instanceof Monster other && other != main)
		{
			pet.getAI().setIntentionActive();
			if (GeoEngine.getInstance().canSeeTarget(pet, main)) pet.getAI().setIntentionAttack(main);
		}
		if (now < stepped.getOrDefault(p, 0L) || p.isMoving()) return;
		// PlayerAI queues a move during bow wind-up and executes it after the arrow leaves.
		if ((!raid && (position(p, now) || AiBattleKnot.gather(p, view, stepped, now))) || p.isAttackingNow()) return; // By a boss: AiCrewRaid.step.
		boolean hand = w.bot != null ? w.bot.getHunt().handAllowed(p) : !AiGroup.isMystic(p);
		if (hand && (p.getAI().getIntention() != Intention.ATTACK || p.getAI().getAttackTarget() != main) &&
			p.getAI().getIntention() != Intention.CAST) p.getAI().setIntentionAttack(main);
	}

	private void stop(Player p, Monster mob)
	{
		if (p.getAI().getAttackTarget() == mob && p.getAI().getIntention() == Intention.ATTACK) p.getAI().setIntentionActive();
		if (p.getTarget() == mob) p.setTarget(null);
	}

	private boolean position(Player p, long now)
	{
		if (AiGroup.isTank(p) && !p.isMovementDisabled())
		{
			var pull = AiBattleLine.draw(p, view);
			if (pull == null) return false;
			p.getAI().setIntentionMoveTo(pull);
			stepped.put(p, now + 3500);
			return true;
		}
		boolean bow = AiTactics.role(p) == AiTactics.Role.ARCHER && AiTactics.hasRanged(p);
		if (p.isMovementDisabled() || (!bow && ((!AiGroup.isSupport(p) && !AiTactics.ranged(p)) || view.threats.size() < 2 || p.isAttackingNow()))) return false;
		Monster near = view.threats.stream().filter(m -> AiBattleRoute.keepAway(p, m))
			.min(Comparator.comparingDouble(p::calculateDistance2D)).orElse(null);
		if (near == null || (!bow && ledger.pendingControl(near, now, false))) return false;
		double distance = p.calculateDistance2D(near);
		boolean kite = view.tactic == Tactic.KITE && p.getMoveSpeed() > near.getMoveSpeed() * 1.02;
		if (distance > (bow ? 330 : kite ? 420 : 210)) return false;
		int step = bow ? 320 : kite ? 340 : 220;
		double dx = distance < 1 ? 1 : (p.getX() - near.getX()) / distance;
		double dy = distance < 1 ? 0 : (p.getY() - near.getY()) / distance;
		var geo = GeoEngine.getInstance();
		for (double angle : AiBattleKnot.turns(p, view, dx, dy, step))
		{
			int x = (int)(p.getX() + (dx * Math.cos(angle) - dy * Math.sin(angle)) * step);
			int y = (int)(p.getY() + (dy * Math.cos(angle) + dx * Math.sin(angle)) * step);
			if (view.threats.stream().anyMatch(m -> m != near && AiBattleRoute.keepAway(p, m)
				&& Math.hypot(m.getX() - x, m.getY() - y) < Math.min(175, m.calculateDistance2D(p)))) continue;
			int z = geo.getHeight(x, y, p.getZ());
			if (Math.abs(z - p.getZ()) > 80 || !AiBattleRoute.clear(p.getX(), p.getY(), p.getZ(), x, y, z, p.getInstanceId())
				|| !AiBattleRoute.room(x, y, z, p.getInstanceId())) continue;
			Monster main = view.focus;
			if (Math.hypot(main.getX() - x, main.getY() - y) > 850 ||
				!geo.canSeeTarget(x, y, z, main.getX(), main.getY(), main.getZ(), p.getInstanceId())) continue;
			if (view.allies.size() > 1 && view.allies.stream().noneMatch(v -> p != v && Math.hypot(v.getX() - x, v.getY() - y) < 650)) continue;
			if (World.getFirstVisibleObjectInRange(p, Monster.class, 800, other -> normal(other) && !view.threats.contains(other)
				&& other.isAggressive() && Math.hypot(other.getX() - x, other.getY() - y) < 480) != null) continue;
			p.getAI().setIntentionMoveTo(new org.l2jmobius.gameserver.entity.Location(x, y, z));
			stepped.put(p, now + (bow ? 1700 : 2800));
			return true;
		}
		return false;
	}
}
