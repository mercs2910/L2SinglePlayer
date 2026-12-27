package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiKnightsData.*;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.WorldObject;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;

/** The four tanks: what their skills need beyond the XML, and when a companion uses them. See tools/knights/README.md. */
public final class AiKnights extends AiFamily
{
	/** Shield of Faith does nothing to the same player again before this. */
	private static final long AGAIN_MS = 120_000;
	static final Map<Integer, Long> LAST = new ConcurrentHashMap<>();
	/** However many shields are up, a part of the blow stays with the one who is hit. */
	private static final double MOST = 90;
	/** Below this the tank does not take the wounds of others on himself. */
	private static final int GUARD = 60;
	private static final int DEFENSE = 110, HATE = 18, MASS_SHACKLE = 404;

	// The skills.

	@Override
	boolean bound(int id)
	{
		return id == AURA || id == SACRIFICE || id == FAITH || id == LIFE;
	}

	@Override
	boolean fixed(int id)
	{
		return id == CHALLENGE || id == ANGELIC;
	}

	@Override
	boolean separate(int id)
	{
		return id == AURA || id == SACRIFICE || id == FAITH || id == IRON_ON || id == CHALLENGE_ON || id == READY_ON || id == PATIENCE_ON
			|| id >= ENDURING && id < READY;
	}

	/** Every trigger of Incredible Endurance raises it by one step, up to the rank that is known. */
	public static Skill next(Creature actor, Skill skill)
	{
		int id = skill.getId();
		if (id < ENDURING || id >= READY) return skill;
		BuffInfo on = actor.getEffectList().getBuffInfoBySkillId(id);
		int known = actor.getSkillLevel(id - ENDURING + ENDURANCE);
		return SkillData.getInstance().getSkill(id, Math.max(1, Math.min(known, on == null ? 1 : on.getSkill().getLevel() + 1)));
	}

	/** Asked once for every target at the moment the skill works on it. */
	public static boolean fresh(Skill skill, Creature target)
	{
		if (skill.getId() != FAITH) return true;
		long now = System.currentTimeMillis();
		boolean[] first = {false};
		LAST.compute(target.getObjectId(), (who, at) -> {
			first[0] = at == null || now - at >= AGAIN_MS;
			return first[0] ? now : at;
		});
		return first[0];
	}

	/** The stock Aura handler returns everybody around, whatever the skill says: keep the nearest. */
	public static void nearest(Skill skill, Creature caster, List<WorldObject> found)
	{
		int id = skill.getId();
		if (id != CHALLENGE && id != HATE && id != VENGEANCE && id != MASS_SHACKLE) return;
		int limit = skill.getAffectLimit();
		if (found.size() <= limit) return;
		found.sort(Comparator.comparingDouble(o -> caster.calculateDistance3D(o)));
		found.subList(limit, found.size()).clear();
	}

	/** The new skill takes the place of the old one. @return this skill is not to be learned any more */
	public static boolean outgrown(Player p, Skill skill)
	{
		if (skill == null) return false;
		for (int[] pair : INSTEAD)
		{
			if (skill.getId() == pair[1] && p.getKnownSkill(pair[0]) != null) return true;
			Skill old = skill.getId() == pair[0] ? p.getKnownSkill(pair[1]) : null;
			if (old != null) p.removeSkill(old, true);
		}
		return false;
	}

	public static boolean outgrown(int id, Map<Integer, Skill> known)
	{
		for (int[] pair : INSTEAD) if (id == pair[1] && known.containsKey(pair[0])) return true;
		return false;
	}

	/** Both learned at once by somebody who gains many levels. */
	public static void settle(Map<Integer, Skill> known)
	{
		for (int[] pair : INSTEAD) if (known.containsKey(pair[0])) known.remove(pair[1]);
	}

	/** Who takes a part of the wounds of this player. */
	public static Player bearer(Player victim)
	{
		Player tank = shield(victim);
		if (tank == null) return victim.getTransferingDamageTo();
		// Two tanks under each other's shield would throw one blow back and forth.
		return shield(tank) == victim ? null : tank;
	}

	private static Player shield(Player victim)
	{
		for (int id : new int[]{SACRIFICE, FAITH})
		{
			BuffInfo on = victim.getEffectList().getBuffInfoBySkillId(id);
			if (on != null && on.isInUse() && on.getEffector() instanceof Player tank && tank != victim) return tank;
		}
		return null;
	}

	public static double share(double percent)
	{
		return Math.min(MOST, percent);
	}

	/** The stock effect loses most of the wound among the party; a tank takes all of it. */
	public static int split(Player victim, int damage, int members)
	{
		return shield(victim) == null ? damage / members : damage;
	}

	/** Heavy Armor Mastery softens magic criticals too. */
	public static double magicCrit(Creature target)
	{
		if (!(target instanceof Player p) || !p.isWearingHeavyArmor()) return 1;
		int rank = p.getSkillLevel(HEAVY);
		return rank < 1 ? 1 : 1 - MAGIC_CRIT[Math.min(rank, MAGIC_CRIT.length) - 1] / 100.;
	}

	// The companion. Shield Whirlwind, Eva's Bane, the mirrors, Angelic Icon and both Touches are left to a live tank.
	// Shield Deflect Magic, Fury and Arcane are kept on by AiReflex like every long buff on oneself.

	@Override
	AiBuffs.Cast rescue(AiBattle battle, Player p, long now)
	{
		if (!p.isInParty() || p.getCurrentHpPercent() < GUARD || battle.view.threats().isEmpty()) return null;
		Skill faith = p.getKnownSkill(FAITH);
		if (ready(p, faith) && due(p, now) && hurt(battle, p, faith) >= 2) return new AiBuffs.Cast(faith, p);
		Skill sacrifice = p.getKnownSkill(SACRIFICE);
		if (!ready(p, sacrifice)) return null;
		Player victim = null;
		for (Player m : battle.view.allies())
		{
			if (m == p || m.isAlikeDead() || m.getParty() != p.getParty() || AiGroup.isTank(m) || m.getCurrentHpPercent() > 40 || shield(m) != null) continue;
			boolean hunted = battle.view.attackers(m) > 0 || battle.view.threats().stream().anyMatch(Monster::isRaid);
			if (hunted && (victim == null || m.getCurrentHpPercent() < victim.getCurrentHpPercent()) && AiBattleSkills.canReach(p, m, sacrifice)) victim = m;
		}
		return victim == null ? null : new AiBuffs.Cast(sacrifice, victim);
	}

	@Override
	AiBuffs.Cast choose(AiBattle battle, Player p, long now)
	{
		Monster focus = battle.view.focus();
		if (focus == null || p.getKnownSkill(STRIKE) == null || !AiGroup.isTank(p)) return null;
		int taunt = cost(p, AGGRESSION);
		Skill magic = p.getCurrentHpPercent() <= 50 ? AiSpoiler.affordable(p, ANTI_MAGIC, 0) : null;
		if (magic != null && battle.view.threats().stream().anyMatch(m -> spell(m, p))) return new AiBuffs.Cast(magic, p);
		// The other long defence comes first, in AiBattle.peel.
		Skill vengeance = AiBattleLine.defend(p, battle.view) ? AiSpoiler.affordable(p, VENGEANCE, 0) : null;
		if (vengeance != null && AiTanks.safeArea(battle, p, vengeance, now)) return new AiBuffs.Cast(vengeance, p);

		Skill challenge = AiSpoiler.affordable(p, CHALLENGE, taunt);
		if (challenge != null && AiTanks.safeArea(battle, p, challenge, now)
			&& (loose(battle, p, challenge) >= 2 || p.getCurrentHpPercent() < GUARD && battle.view.attackers(p) >= 3)) return new AiBuffs.Cast(challenge, p);
		Skill strike = AiSpoiler.affordable(p, STRIKE, taunt);
		if (strike != null)
		{
			// The blow lands around the monster in front of the shield.
			Monster at = battle.view.threats().stream().filter(m -> AiBattleSkills.canReach(p, m, strike) && AiTanks.safeArea(battle, m, strike, now))
				.max(Comparator.<Monster>comparingInt(m -> loose(battle, m, strike)).thenComparing(m -> m == focus)).orElse(null);
			// One that got away is reason enough; otherwise only out of mana the taunts will not need.
			boolean spare = p.getCurrentMpPercent() >= 50 && p.getCurrentMp() - AiBattleSkills.cost(strike) >= taunt + cost(p, HATE) + cost(p, DEFENSE);
			if (at != null && (spare || loose(battle, at, strike) >= 1)) return new AiBuffs.Cast(strike, at);
		}
		return missing(p, 0) ? aura(p, taunt) : null;
	}

	@Override
	void rest(Player p)
	{
		if (p.getKnownSkill(AURA) == null || p.isInCombat() || !(p.isAutoPlaying() || p.isInParty()) || p.isInsideZone(ZoneId.PEACE)
			|| AiBattle.coordinated(p) || !AiBattleSkills.ready(p)) return;
		AiBuffs.Cast aura = missing(p, 60) || p.isInParty() && p.getParty().getMembers().stream()
			.anyMatch(m -> !m.isAlikeDead() && p.calculateDistance3D(m) < p.getKnownSkill(AURA).getAffectRange() && missing(m, 60)) ? aura(p, 0) : null;
		if (aura != null) p.useMagic(aura.skill(), false, true);
	}

	private static AiBuffs.Cast aura(Player p, int left)
	{
		Skill aura = AiSpoiler.affordable(p, AURA, left);
		return aura == null ? null : new AiBuffs.Cast(aura, p);
	}

	private static boolean missing(Player p, int seconds)
	{
		BuffInfo on = p.getEffectList().getBuffInfoBySkillId(AURA);
		return on == null || on.getTime() <= seconds;
	}

	private static boolean due(Player p, long now)
	{
		Long at = LAST.get(p.getObjectId());
		return at == null || now - at >= AGAIN_MS;
	}

	private static int hurt(AiBattle battle, Player p, Skill shield)
	{
		return (int) battle.view.allies().stream().filter(m -> m != p && !m.isAlikeDead() && m.getParty() == p.getParty() && m.getCurrentHpPercent() < 50
			&& p.calculateDistance3D(m) <= shield.getAffectRange()).count();
	}

	private static boolean spell(Monster m, Player p)
	{
		return AiBot.onMe(m, p) && m.isCastingNow() && m.getLastSkillCast() != null && m.getLastSkillCast().isMagic();
	}

	/** How many around this place beat somebody who is not a tank. */
	private static int loose(AiBattle battle, Creature center, Skill taunt)
	{
		return (int) battle.view.threats().stream().filter(m -> !AiBattleSkills.held(m) && AiBot.victimOf(m) instanceof Player v && !AiGroup.isTank(v)
			&& center.calculateDistance3D(m) <= taunt.getAffectRange()).count();
	}

	private static int cost(Player p, int id)
	{
		Skill s = p.getKnownSkill(id);
		return s == null ? 0 : AiBattleSkills.cost(s);
	}
}
