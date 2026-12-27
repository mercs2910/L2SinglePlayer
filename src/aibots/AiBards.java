package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiBardsData.*;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.WorldObject;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;

/** Swordsinger and Bladedancer: what their skills need beyond the XML, and when a companion uses them. See tools/bards/README.md. */
public final class AiBards extends AiFamily
{
	/** Song of Purification and Dance of Berserker do nothing to the same player again before this. */
	private static final long AGAIN_MS = 120_000;
	static final Map<Integer, Map<Integer, Long>> LAST = Map.of(PURIFY, new ConcurrentHashMap<>(), BERSERK, new ConcurrentHashMap<>());
	/** A debuff about to end is not worth the song. */
	private static final int LASTING_S = 5;

	// The skills.

	@Override
	boolean fixed(int id)
	{
		return id == ASSAULT || calm(id);
	}

	@Override
	boolean separate(int id)
	{
		return id == RUSH || id == STONED || id == PURIFY || id == BERSERK || calm(id);
	}

	private static boolean calm(int id)
	{
		return id >= CALM && id <= CALM_LAST;
	}

	/** The share of the physical defence that counts. */
	public static double pierce(Skill skill)
	{
		int id = skill == null ? 0 : skill.getId();
		return id == SWORD || id == PSYCHO || id == POISON || id == DEMONIC ? .88 : 1;
	}

	/** The stock Aura handler returns everybody around, whatever the skill says: keep the nearest. */
	public static void nearest(Skill skill, Creature caster, List<WorldObject> found)
	{
		if (!Set.of(SWORD, PSYCHO, POISON, DEMONIC, SILENCE, MEDUSA).contains(skill.getId())) return;
		int limit = skill.getAffectLimit();
		if (found.size() <= limit) return;
		found.sort(Comparator.comparingDouble(o -> caster.calculateDistance3D(o)));
		found.subList(limit, found.size()).clear();
	}

	/** Asked once for every target at the moment the skill works on it. */
	public static boolean fresh(Skill skill, Creature target)
	{
		Map<Integer, Long> last = LAST.get(skill.getId());
		if (last == null) return true;
		long now = System.currentTimeMillis();
		boolean[] first = {false};
		last.compute(target.getObjectId(), (who, at) -> {
			first[0] = at == null || now - at >= AGAIN_MS;
			return first[0] ? now : at;
		});
		return first[0];
	}

	private static boolean due(int id, Player member, long now)
	{
		Long at = LAST.get(id).get(member.getObjectId());
		return at == null || now - at >= AGAIN_MS;
	}

	/** An effect ran to its end: nobody dispelled or replaced it. */
	public static void ended(BuffInfo info)
	{
		if (info.getSkill().getId() != MEDUSA || info.getEffected().isAlikeDead()) return;
		SkillData.getInstance().getSkill(STONED, 1).applyEffects(info.getEffected(), info.getEffected());
	}

	/** Deadly Strike takes the place of Power Strike. @return this skill is not to be learned any more */
	public static boolean outgrown(Player p, Skill skill)
	{
		if (skill == null) return false;
		if (skill.getId() == DEADLY)
		{
			Skill old = p.getKnownSkill(POWER_STRIKE);
			if (old != null) p.removeSkill(old, true);
			return false;
		}
		return skill.getId() == POWER_STRIKE && p.getKnownSkill(DEADLY) != null;
	}

	public static boolean outgrown(int id, Map<Integer, Skill> known)
	{
		return id == POWER_STRIKE && known.containsKey(DEADLY);
	}

	/** Both learned at once by somebody who gains many levels. */
	public static void settle(Map<Integer, Skill> known)
	{
		if (known.containsKey(DEADLY)) known.remove(POWER_STRIKE);
	}

	// The companion. Rhythm of Silence, Rhythm of Medusa and Enjoy the Silence are left to a live bard: a stone takes no damage from the party.
	// Battle Whisper and Defense Motion are kept on by AiReflex like every long buff on oneself.

	@Override
	AiBuffs.Cast choose(AiBattle battle, Player p, long now)
	{
		Monster focus = battle.view.focus();
		if (focus == null || !AiBattleLine.bard(p)) return null;
		// The mana of the next round of rhythms is never touched, and a missing rhythm comes before everything else.
		int left = p.isInParty() ? (int) AiBattleThrift.songs(p) : p.getMaxMp() / 5;
		Skill purify = AiSpoiler.affordable(p, PURIFY, left);
		if (purify != null && afflicted(battle, p, purify, now)) return new AiBuffs.Cast(purify, p);
		if (p.isInParty() && AiRhythms.due(p)) return null;
		Skill berserk = AiSpoiler.affordable(p, BERSERK, left);
		if (berserk != null && window(battle, p, focus, berserk, now)) return new AiBuffs.Cast(berserk, p);
		if (p.getCurrentHpPercent() < 45) return null;
		boolean tank = battle.view.allies().stream().anyMatch(a -> a != p && AiBattleThrift.solid(a));
		for (int id : new int[]{POISON, SWORD, PSYCHO, DEMONIC})
		{
			// Fear scatters what the tank has collected.
			if (id == SWORD && tank) continue;
			Skill round = AiSpoiler.affordable(p, id, left);
			if (round != null && AiTanks.safeArea(battle, p, round, now)) return new AiBuffs.Cast(round, p);
		}
		Skill deadly = AiSpoiler.affordable(p, DEADLY, left);
		if (deadly != null && AiBattleSkills.canReach(p, focus, deadly)
			&& (p.isInParty() ? AiTanks.safeArea(battle, focus, deadly, now) : awake(battle, focus, deadly, now))) return new AiBuffs.Cast(deadly, focus);
		Skill assault = AiSpoiler.affordable(p, ASSAULT, left);
		return assault != null && AiSpoiler.safeLeap(battle, p, focus, assault, now) ? new AiBuffs.Cast(assault, focus) : null;
	}

	/** Alone, one enemy is enough, but still no sleepers and no strangers under the blade. */
	private static boolean awake(AiBattle battle, Monster focus, Skill strike, long now)
	{
		return AiTanks.awake(battle, focus, now) && World.getVisibleObjectsInRange(focus, Monster.class, strike.getAffectRange() + 40).stream()
			.allMatch(m -> m.isAlikeDead() || AiTanks.awake(battle, m, now));
	}

	/** Two of the party carry something removable, or the one everybody depends on does. */
	private static boolean afflicted(AiBattle battle, Player p, Skill song, long now)
	{
		int hurt = 0;
		for (Player m : near(battle, p, song))
		{
			if (!due(PURIFY, m, now) || m.getEffectList().getDebuffs().stream().noneMatch(AiBards::removable)) continue;
			hurt += AiGroup.isTank(m) || AiGroup.isHealer(m) || !p.isInParty() ? 2 : 1;
		}
		return hurt >= 2;
	}

	private static boolean removable(BuffInfo on)
	{
		return on.getSkill().isDebuff() && on.getSkill().canBeDispeled() && on.getTime() >= LASTING_S;
	}

	/** The front holds everything, nobody is hurt, and there is something to hit for the whole dance: it opens the armour of the party. */
	private static boolean window(AiBattle battle, Player p, Monster focus, Skill dance, long now)
	{
		if (!p.isInParty() || battle.view.lowest() < 75 || (!focus.isRaid() && battle.view.threats().size() < 3)) return false;
		for (Monster m : battle.view.threats())
			if (!AiBattleSkills.held(m) && !(AiBot.victimOf(m) instanceof Player v && AiBattleThrift.solid(v))) return false;
		List<Player> near = near(battle, p, dance);
		return near.size() * 3 >= battle.view.allies().size() * 2 && near.stream().allMatch(m -> due(BERSERK, m, now));
	}

	private static List<Player> near(AiBattle battle, Player p, Skill skill)
	{
		return battle.view.allies().stream().filter(m -> !m.isAlikeDead() && (m == p || p.isInParty() && m.getParty() == p.getParty())
			&& p.calculateDistance3D(m) <= skill.getAffectRange()).toList();
	}
}
