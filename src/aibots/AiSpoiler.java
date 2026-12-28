package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiSpoilerData.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.WorldObject;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;

/** The spoiler as a dagger fighter: what his skills need beyond their XML, and when a companion uses them. See tools/spoiler/README.md. */
public final class AiSpoiler
{
	private static final int SPOIL = 254, SWEEPER = 42;
	/** The first blow out of Hide may take a leap and a whole cast. */
	private static final long AMBUSH_MS = 5000;

	private record Strike(double factor, long until) {}

	private static final Map<Creature, Strike> OUT_OF_HIDE = Collections.synchronizedMap(new WeakHashMap<>());

	private AiSpoiler() {}

	// The skills.

	static boolean fixed(int id)
	{
		return id == COIN || id == LEAP || id == HIDE;
	}

	/** One toss for the whole party: the first half of the ranks is heads, the second tails. */
	public static Skill toss(Skill skill)
	{
		if (skill.getId() != COIN) return skill;
		SkillData data = SkillData.getInstance();
		return data.getSkill(TOSS, skill.getLevel() + (Rnd.nextBoolean() ? data.getMaxLevel(COIN) : 0));
	}

	/** Before an attack or a cast ends Hide. */
	public static void act(Creature actor)
	{
		BuffInfo on = actor.isPlayer() ? actor.getEffectList().getBuffInfoByAbnormalType(AbnormalType.HIDE) : null;
		if (on != null && on.getSkill().getId() == HIDE)
			OUT_OF_HIDE.put(actor, new Strike(1 + AMBUSH[on.getSkill().getLevel() - 1] / 100.0, System.currentTimeMillis() + AMBUSH_MS));
	}

	/** The multiplier of the first blow, spent by the call. */
	public static double ambush(Creature attacker)
	{
		if (OUT_OF_HIDE.isEmpty()) return 1;
		Strike strike = OUT_OF_HIDE.remove(attacker);
		return strike != null && System.currentTimeMillis() < strike.until ? strike.factor : 1;
	}

	public static double castTime(Creature caster)
	{
		BuffInfo on = caster.isPlayer() ? caster.getEffectList().getBuffInfoByAbnormalType(AbnormalType.SUB_TRIGGER_HASTE) : null;
		return on != null && on.getSkill().getId() == SWIFT ? (100 - HASTE[on.getSkill().getLevel() - 1]) / 100.0 : 1;
	}

	/** The stock Aura handler returns everybody around: the nearest 6-18 are struck, by the smith as well. */
	public static List<WorldObject> nearest(Skill skill, Creature caster, boolean onlyFirst, List<WorldObject> found)
	{
		if (skill.getId() != CRUSHING && skill.getId() != AiSmithData.QUAKE || onlyFirst || found == null) return found;
		int limit = skill.getAffectLimit();
		if (found.size() <= limit) return found;
		List<WorldObject> close = new ArrayList<>(found);
		close.sort(Comparator.comparingDouble(o -> caster.calculateDistance3D(o)));
		return new ArrayList<>(close.subList(0, limit));
	}

	// The companion.

	/** Everybody here knows Spoil, only the spoiler tosses the coin; before it he is a Scavenger. */
	static boolean is(Player p)
	{
		if ((p.getKnownSkill(COIN) != null) || (p.getPlayerClass() == PlayerClass.SCAVENGER))
		{
			return true;
		}
		// Both dwarf apprentices learn these at ten. Only the designated spoiler covers the party.
		if ((p.getPlayerClass() != PlayerClass.DWARVEN_FIGHTER) || (p.getKnownSkill(SPOIL) == null) || (p.getKnownSkill(SWEEPER) == null))
		{
			return false;
		}
		final AiBot bot = AiBotManager.getInstance().getBot(p.getName());
		return AiArtisans.worker(bot) && (bot.getPlayer() == p) && (bot.getCareer().targetClass() == PlayerClass.BOUNTY_HUNTER.getId());
	}

	/** The rest of a party leaves a monster that hits somebody else alone, its spoiler does not. */
	static boolean shares(Player p, Creature victim)
	{
		return is(p) && p.isInParty() && victim.isPlayable() && victim.asPlayer().getParty() == p.getParty();
	}

	/** Mana for three more monsters. */
	static int reserve(Player p)
	{
		return is(p) ? 3 * (cost(p, SPOIL) + cost(p, SWEEPER)) : 0;
	}

	private static int cost(Player p, int id)
	{
		Skill s = p.getKnownSkill(id);
		return s == null ? 0 : AiBattleSkills.cost(s);
	}

	/** Lucky Blow spoils with a hit. Without it, a dagger or the mana for both the plain Spoil. */
	static Skill spoil(Player p, Skill plain)
	{
		Skill blow = plain == null ? null : p.getKnownSkill(LUCKY);
		return blow != null && !p.isSkillDisabled(blow) && AiTactics.fitsWeapon(p, blow)
			&& p.getCurrentMp() >= AiBattleSkills.cost(blow) + AiBattleSkills.cost(plain) ? blow : plain;
	}

	/** What a companion casts now instead of hitting, {@code null} - nothing. The leap is for the common target, the rest for himself. */
	static Skill choose(AiBattle battle, Player p, long now)
	{
		Monster focus = battle.view.focus();
		if (focus == null || !companion(p)) return null;
		boolean hidden = p.isAffectedBySkill(HIDE);
		Skill coin = hidden ? null : coin(p);
		if (coin != null) return coin;
		Skill leap = affordable(p, LEAP, reserve(p));
		if (leap != null && !safeLeap(battle, p, focus, leap, now)) leap = null;
		if (leap != null)
		{
			Skill hide = hidden || battle.view.attackers(p) > 0 || focus.getCurrentHpPercent() < 70 || p.getCurrentMpPercent() < 50
				? null : affordable(p, HIDE, reserve(p) + AiBattleSkills.cost(leap));
			return hide != null ? hide : leap;
		}
		Skill crush = hidden ? null : affordable(p, CRUSHING, reserve(p));
		return crush != null && AiTanks.safeArea(battle, p, crush, now) ? crush : null;
	}

	/** Between the fights. */
	static void rest(Player p)
	{
		if (!is(p) || p.isInCombat() || !(p.isAutoPlaying() || p.isInParty()) || p.isInsideZone(ZoneId.PEACE) || !companion(p)
			|| AiBattle.coordinated(p) || !AiBattleSkills.ready(p)) return;
		Skill coin = coin(p);
		if (coin != null) p.useMagic(coin, false, true);
	}

	private static boolean companion(Player p)
	{
		AiBot bot = is(p) ? AiBotManager.getInstance().getBot(p.getName()) : null;
		return bot != null && !bot.getHunt().sweeping();
	}

	/** The next toss, when the last one is over and most of the party stands close. */
	private static Skill coin(Player p)
	{
		Skill coin = affordable(p, COIN, reserve(p));
		BuffInfo on = coin == null ? null : p.getEffectList().getBuffInfoByAbnormalType(AbnormalType.DWARF_ATTACK_BUFF);
		if (coin == null || on != null && on.getTime() > 10) return null;
		if (!p.isInParty()) return coin;
		List<Player> members = p.getParty().getMembers();
		long near = members.stream().filter(m -> !m.isAlikeDead() && p.calculateDistance3D(m) < coin.getAffectRange()).count();
		return near * 3 >= members.size() * 2 ? coin : null;
	}

	static Skill affordable(Player p, int id, int left)
	{
		Skill s = p.getKnownSkill(id);
		return s != null && !p.isSkillDisabled(s) && p.getCurrentMp() - AiBattleSkills.cost(s) >= left && AiTactics.fitsWeapon(p, s) ? s : null;
	}

	/** Only to a monster that already stands and fights the party, with neither sleepers nor strangers around it. */
	static boolean safeLeap(AiBattle battle, Player p, Monster focus, Skill leap, long now)
	{
		if (p.getCurrentHpPercent() < 55 || focus.isMoving() || AiBot.victimOf(focus) == null || !leap.checkCondition(p, focus, false)
			|| p.calculateDistance3D(focus) > leap.getCastRange()) return false;
		List<Monster> around = new ArrayList<>(World.getVisibleObjectsInRange(focus, Monster.class, 250));
		around.add(focus);
		return around.stream().allMatch(m -> m.isAlikeDead() || AiTanks.awake(battle, m, now));
	}
}
