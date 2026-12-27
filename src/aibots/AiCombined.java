package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.ShortcutType;
import org.l2jmobius.gameserver.entity.actor.holders.creature.EffectList;
import org.l2jmobius.gameserver.entity.actor.holders.player.Shortcut;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.network.serverpackets.ShortcutRegister;

/**
 * A pair has one ordinary effect, one timer and one icon. Its other abnormal
 * types are aliases for lookup and exclusion only, never extra effects.
 * Stored skills and shortcuts stay intact, including enchanted originals.
 */
public final class AiCombined
{
	private static final Map<Integer, AiCombinedData> DEFINITIONS = new HashMap<>();
	private static final Map<Integer, List<Integer>> UPGRADES = new HashMap<>();
	private static final Map<AbnormalType, AbnormalType> SECONDARY = new EnumMap<>(AbnormalType.class);
	private static final EnumSet<AbnormalType> SLOTS = EnumSet.of(AbnormalType.KNIGHT_AURA, AbnormalType.MULTI_DEBUFF_G);

	static
	{
		for (AiCombinedData d : AiCombinedData.SKILLS)
		{
			DEFINITIONS.put(d.id(), d);
			SLOTS.addAll(Arrays.asList(d.types()));
			for (int old : d.replaces())
			{
				UPGRADES.computeIfAbsent(old, ignored -> new ArrayList<>()).add(d.id());
			}
			for (int i = 1; i < d.types().length; i++)
			{
				SECONDARY.put(d.types()[i], d.types()[0]);
			}
		}
	}

	private AiCombined() {}

	public static boolean sharedSlot(Skill skill)
	{
		return SLOTS.contains(skill.getAbnormalType()) || skill.getId() == AiTanks.ANGELIC;
	}

	/** Resolve only actual learned replacements, never global aliases for NPCs or potions. */
	public static Skill replacement(Player p, int id)
	{
		List<Integer> ids = UPGRADES.get(id);
		if (ids == null) return null;
		Skill best = null;
		for (int candidate : ids)
		{
			Skill s = p.getKnownSkill(candidate);
			if (s != null && (best == null || s.getAbnormalLevel() > best.getAbnormalLevel())) best = s;
		}
		return best;
	}

	public static Skill current(Player p, Skill skill)
	{
		if (skill == null) return null;
		Skill next = replacement(p, skill.getId());
		return next == null ? skill : next;
	}

	public static Shortcut shortcut(Player p, Shortcut saved)
	{
		if (saved.getType() != ShortcutType.SKILL) return saved;
		Skill next = replacement(p, saved.getId());
		return next == null ? saved : new Shortcut(saved.getSlot(), saved.getPage(), saved.getType(), next.getId(), next.getLevel());
	}

	/** A rank increase can send a SkillList without a new ShortcutInit. */
	public static void refresh(Player p)
	{
		for (Shortcut saved : p.getAllShortcuts())
		{
			Shortcut next = shortcut(p, saved);
			if (next != saved) p.sendPacket(new ShortcutRegister(next));
		}
	}

	/** Use a party cast only when it can cover two or more missing applications. */
	static Skill partyCast(Player caster, Skill single, List<Player> members, java.util.Set<Integer> blocked, double reserve)
	{
		int id = single.getId();
		if (id < 11001 || id > 11007 || !caster.isInParty()) return single;
		Skill mass = caster.getKnownSkill(20000 + id);
		if (mass == null || mass.getLevel() < single.getLevel() || blocked.contains(mass.getId()) || caster.isSkillDisabled(mass)
			|| caster.getCurrentMp() < reserve + caster.getStat().getMpConsume(mass) + caster.getStat().getMpInitialConsume(mass)) return single;
		int count = 0;
		for (Player member : members)
		{
			if (member.isAlikeDead() || member.getParty() != caster.getParty() || caster.calculateDistance3D(member) > mass.getAffectRange()) continue;
			if (!AiBuffs.covered(member, mass) && ++count >= 2) return mass;
		}
		return single;
	}

	/** Keep the first id as the original slot key for role, price and preference lookups. */
	static int[] alternatives(int[] ids)
	{
		return Arrays.stream(ids).flatMap(id ->
		{
			List<Integer> choices = UPGRADES.get(id);
			return choices == null ? java.util.stream.IntStream.of(id) : java.util.stream.IntStream.concat(
				java.util.stream.IntStream.of(id), choices.stream().mapToInt(Integer::intValue));
		}).distinct().toArray();
	}

	static boolean covers(Skill active, AbnormalType type)
	{
		return !type.isNone() && (active.getAbnormalType() == type ||
			(active.getAbnormalType() == SECONDARY.get(type) && DEFINITIONS.containsKey(active.getId())));
	}

	public static BuffInfo lookup(Map<AbnormalType, BuffInfo> effects, AbnormalType type)
	{
		BuffInfo direct = effects.get(type);
		if (direct != null) return direct;
		AbnormalType key = SECONDARY.get(type);
		if (key == null) return null;
		BuffInfo pair = effects.get(key);
		return pair != null && DEFINITIONS.containsKey(pair.getSkill().getId()) ? pair : null;
	}

	/**
	 * Called under the normal EffectList stacking lock, before changing any effects.
	 * Never strip the other half if the incoming skill will be refused.
	 */
	public static boolean accept(EffectList list, Map<AbnormalType, BuffInfo> effects, BuffInfo info)
	{
		Skill skill = info.getSkill();
		AbnormalType type = skill.getAbnormalType();
		AiCombinedData pair = DEFINITIONS.get(skill.getId());
		BuffInfo direct = effects.get(type);
		int id = skill.getId();
		if (!AiPartyEffects.allowed(id, info.getEffector(), info.getEffected())) return false;
		if (AiTanks.support(id))
		{
			if (id == AiTanks.FLAME && list.isAffectedBySkill(AiTanks.ANGELIC)) return false;
			return direct == null || direct.getSkill().getId() != id || direct.getSkill().getLevel() <= skill.getLevel();
		}
		if (id == AiTanks.ANGELIC && (direct == null || direct.getSkill().getAbnormalLevel() <= skill.getAbnormalLevel()))
			list.stopSkillEffects(SkillFinishType.NORMAL, AiTanks.FLAME);
		if (pair == null)
		{
			// Block Shield and Block Wind Walk must still dispel and lock their slots.
			if (direct != null && DEFINITIONS.containsKey(direct.getSkill().getId()))
			{
				if (!skill.isDebuff()) return false;
				list.stopSkillEffects(SkillFinishType.NORMAL, type);
				return true;
			}
			return lookup(effects, type) == direct;
		}

		if (direct != null)
		{
			Skill old = direct.getSkill();
			if (old.isDebuff() || old.getAbnormalLevel() > skill.getAbnormalLevel()
				|| (old.getId() == skill.getId() && old.getLevel() > skill.getLevel())) return false;
		}
		for (AbnormalType other : pair.types())
		{
			BuffInfo existing = effects.get(other);
			if (list.getBlockedAbnormalTypes().contains(other) || (existing != null && existing.getSkill().isDebuff())) return false;
		}
		for (int i = 1; i < pair.types().length; i++)
		{
			AbnormalType other = pair.types()[i];
			// An herb can hide another buff, restored as soon as the herb is removed.
			BuffInfo old = effects.get(other);
			if (old == null) continue;
			list.stopSkillEffects(SkillFinishType.NORMAL, other);
			if (old.getSkill().isAbnormalInstant()) list.stopSkillEffects(SkillFinishType.NORMAL, other);
		}
		return true;
	}
}
