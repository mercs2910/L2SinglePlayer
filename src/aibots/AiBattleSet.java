package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.l2jmobius.gameserver.aibots.AiBuffs.Cast;
import org.l2jmobius.gameserver.aibots.AiBuffs.Slot;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.Summon;
import org.l2jmobius.gameserver.entity.actor.enums.npc.AIType;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.mechanics.skill.targets.TargetType;
import org.l2jmobius.gameserver.mechanics.stats.Formulas;
import org.l2jmobius.gameserver.mechanics.stats.TraitType;
import org.l2jmobius.gameserver.geoengine.GeoEngine;

/**
 * Who gets which buffs in a party that hunts monsters. A buff a character can cast on himself nobody else casts on him. Then the best buff of
 * everybody goes before the second best of anybody, and what is only nice to have or helps against the monsters of this place is cast when the
 * mana comes back before the next round. There are 24 places for buffs and 12 more for songs and dances.
 */
final class AiBattleSet
{
	/** Places kept for the own buffs of a fighter that come and go (Hawk Eye, Rapid Fire). */
	static final int SPARE = 2;
	/** The twin of a buff for the whole party, at twice the price, has this added to its id (kb/tools/mass_buffs.py). */
	static final int MASS = 20000;
	private static final int HAWK_EYE = 131, PLACES = 12, SIGHT = 2500, NEAR = 900, ROUND_S = 1200;

	/** Against the monsters of this place only. */
	enum Local
	{
		UNDEAD(1043),
		CASTERS(1036, 1006, 1008),
		MIND(1035),
		POISON(1033),
		BLEED(1032),
		STUN(1259);

		final int[] ids;

		Local(int... ids)
		{
			this.ids = ids;
		}
	}

	private static final Set<Local> FRONT = EnumSet.allOf(Local.class), REAR = EnumSet.of(Local.CASTERS);

	/**
	 * {@code must} - the more damage, survival or mana for the mana of the buffer, the earlier. The damage goes by tools/dps (a fighter of 78 loses
	 * without Haste 25%, Death Whisper with Focus 20-29%, Victory 16%, Berserker 13%, Might 11%), its test bot-order compares these lists with it.
	 * {@code nice} - only with mana to spare.
	 */
	enum Role
	{
		ARCHER(EnumSet.of(Local.UNDEAD, Local.CASTERS), List.of(Slot.HASTE, Slot.DEATH_WHISPER, Slot.VICTORY, Slot.BERSERKER, Slot.P_ATK, Slot.FOCUS,
			Slot.GUIDANCE, Slot.WIND_WALK, Slot.SHIELD), List.of(Slot.BLESSED_BODY, Slot.GREATER_MIGHT, Slot.BLESSED_SOUL)),
		DAGGER(FRONT, List.of(Slot.HASTE, Slot.DEATH_WHISPER, Slot.PROPHECY_WIND, Slot.VICTORY, Slot.BERSERKER, Slot.P_ATK, Slot.FOCUS, Slot.WIND_WALK,
			Slot.GUIDANCE, Slot.SHIELD, Slot.VAMPIRIC), List.of(Slot.BLESSED_BODY, Slot.EVASION, Slot.GREATER_MIGHT)),
		MELEE(FRONT, List.of(Slot.HASTE, Slot.DEATH_WHISPER, Slot.VICTORY, Slot.BERSERKER, Slot.P_ATK, Slot.WIND_WALK, Slot.SHIELD, Slot.FOCUS,
			Slot.VAMPIRIC, Slot.GUIDANCE), List.of(Slot.BLESSED_BODY, Slot.GREATER_MIGHT)),
		BARD(FRONT, List.of(Slot.HASTE, Slot.DEATH_WHISPER, Slot.VICTORY, Slot.P_ATK, Slot.SHIELD, Slot.WIND_WALK, Slot.FOCUS, Slot.BLESSED_BODY,
			Slot.GUIDANCE, Slot.BERSERKER), List.of(Slot.VAMPIRIC, Slot.GREATER_MIGHT, Slot.SHIELD_RATE)),
		TANK(FRONT, List.of(Slot.SHIELD, Slot.BLESSED_BODY, Slot.VICTORY, Slot.WIND_WALK, Slot.HASTE, Slot.P_ATK, Slot.VAMPIRIC),
			List.of(Slot.SHIELD_RATE, Slot.GREATER_SHIELD, Slot.BLOCK, Slot.PRAYER, Slot.REGENERATION)),
		NUKER(REAR, List.of(Slot.EMPOWER, Slot.ACUMEN, Slot.MAGNUS, Slot.BERSERKER, Slot.WIND_WALK, Slot.WILD_MAGIC, Slot.SHIELD, Slot.BLESSED_SOUL,
			Slot.CONCENTRATION), List.of(Slot.CLARITY, Slot.BLESSED_BODY, Slot.GREATER_SHIELD)),
		SUMMONER(REAR, List.of(Slot.WIND_WALK, Slot.BLESSED_SOUL, Slot.SHIELD, Slot.BERSERKER), List.of(Slot.ACUMEN, Slot.BLESSED_BODY, Slot.CONCENTRATION)),
		HEALER(EnumSet.of(Local.CASTERS, Local.MIND), List.of(Slot.BLESSED_SOUL, Slot.ACUMEN, Slot.CLARITY, Slot.MAGNUS, Slot.WIND_WALK, Slot.SHIELD,
			Slot.CONCENTRATION, Slot.BERSERKER), List.of(Slot.BLESSED_BODY, Slot.GREATER_SHIELD));

		final Set<Local> local;
		final List<Slot> must, nice;

		Role(Set<Local> local, List<Slot> must, List<Slot> nice)
		{
			this.local = local;
			this.must = must;
			this.nice = nice;
		}

		static Role of(Player p)
		{
			if (AiGroup.isTank(p)) return TANK;
			if (AiBattleLine.bard(p)) return BARD;
			if (AiGroup.isSupport(p)) return HEALER;
			return switch (AiTactics.role(p))
			{
				case ARCHER -> ARCHER;
				case DAGGER -> DAGGER;
				case SUMMONER -> SUMMONER;
				default -> AiBuffs.profileOf(p).mage() ? NUKER : MELEE;
			};
		}
	}

	/** By the damage of a servitor in tools/dps, as {@link Role}. */
	private static final List<Slot> PET = List.of(Slot.HASTE, Slot.BERSERKER, Slot.P_ATK, Slot.DEATH_WHISPER, Slot.GUIDANCE, Slot.WIND_WALK, Slot.SHIELD),
		PET_NICE = List.of(Slot.FOCUS, Slot.BLESSED_BODY, Slot.VAMPIRIC);
	private static final List<Slot> MAGIC_PET = List.of(Slot.EMPOWER, Slot.ACUMEN, Slot.BERSERKER, Slot.WIND_WALK, Slot.SHIELD), MAGIC_PET_NICE = List.of(Slot.BLESSED_SOUL, Slot.BLESSED_BODY);

	private AiBattleSet() {}

	// Songs and dances: one list for the party by its main damage.

	private static final Set<Slot> STEEL = EnumSet.of(Slot.SONG_HUNTER, Slot.SONG_EARTH, Slot.SONG_VITALITY, Slot.DANCE_FIRE, Slot.DANCE_FURY, Slot.DANCE_WARRIOR);
	private static final Set<Slot> MAGIC = EnumSet.of(Slot.DANCE_CONCENTRATION, Slot.DANCE_MYSTIC, Slot.DANCE_SIREN, Slot.SONG_EARTH, Slot.SONG_VITALITY, Slot.SONG_MEDITATION);

	/** {@code songs} - the best first, those outside of {@code must} only with mana to spare; {@code magic} - the damage of the party is magic. */
	record Need(List<Slot> songs, Set<Slot> must, Set<Local> place, boolean magic)
	{
		static Need of(Player me)
		{
			int shooters = 0, melee = 0, mages = 0;
			for (Player p : me.getParty().getMembers())
			{
				switch (Role.of(p))
				{
					case ARCHER -> shooters++;
					case MELEE, DAGGER, SUMMONER -> melee++; // The servitor bites.
					case NUKER -> mages++;
					default -> {} // Healers, buffers, tanks and bards do not vote.
				}
			}
			return of(shooters, melee, mages, around(me));
		}

		static Need of(int shooters, int melee, int mages, Set<Local> place)
		{
			boolean magic = mages > shooters + melee;
			List<Slot> songs = new ArrayList<>(magic
				? List.of(Slot.DANCE_CONCENTRATION, Slot.DANCE_MYSTIC, Slot.SONG_EARTH, Slot.DANCE_SIREN, Slot.SONG_VITALITY, Slot.SONG_MEDITATION)
				: List.of(Slot.SONG_HUNTER, Slot.DANCE_FIRE, Slot.DANCE_FURY, Slot.SONG_EARTH, Slot.DANCE_WARRIOR, Slot.SONG_VITALITY));
			if (place.contains(Local.CASTERS)) songs.add(Slot.SONG_WARDING);
			if (magic) songs.add(Slot.SONG_RENEWAL);
			else
			{
				if (melee > shooters) songs.add(Slot.DANCE_VAMPIRE);
				songs.add(Slot.DANCE_INSPIRATION);
				if (mages > 0) songs.addAll(List.of(Slot.DANCE_CONCENTRATION, Slot.DANCE_MYSTIC));
				if (place.contains(Local.UNDEAD)) songs.add(Slot.DANCE_LIGHT);
			}
			songs.add(Slot.SONG_WIND);
			// One more than there are places would push out the first song.
			return new Need(songs.subList(0, Math.min(songs.size(), PLACES)), magic ? MAGIC : STEEL, place, magic);
		}
	}

	private static final Set<TraitType> MINDS = EnumSet.of(TraitType.HOLD, TraitType.SLEEP, TraitType.DERANGEMENT);

	private static Set<Local> around(Player me)
	{
		Set<Local> out = EnumSet.noneOf(Local.class);
		for (Monster m : World.getVisibleObjectsInRange(me, Monster.class, SIGHT, v -> !v.isAlikeDead()))
		{
			AIType ai = m.getTemplate().getAIType();
			if (m.isUndead()) out.add(Local.UNDEAD);
			if (ai == AIType.MAGE) out.add(Local.CASTERS);
			for (Skill s : m.getTemplate().getSkills().values())
			{
				if (ai == AIType.BALANCED && s.isMagic() && s.isDamage()) out.add(Local.CASTERS);
				if (!s.isDebuff()) continue;
				TraitType trait = s.getTraitType();
				if (MINDS.contains(trait)) out.add(Local.MIND);
				if (trait == TraitType.POISON) out.add(Local.POISON);
				if (trait == TraitType.BLEED) out.add(Local.BLEED);
				if (trait == TraitType.SHOCK) out.add(Local.STUN);
			}
		}
		return out;
	}

	// The own buffs of a character.

	/** The buff he keeps on himself: whoever has one does not get the same kind from another. */
	private static Skill own(Player p, AbnormalType type)
	{
		if (type.isNone() || !AiBotManager.getInstance().isBot(p) && !p.isAutoPlaying()) return null;
		for (int id : p.getAutoUseSettings().getAutoBuffs())
		{
			Skill s = p.getKnownSkill(id);
			if (s != null && s.getAbnormalType() == type && lasting(s) && (p.isAffectedBySkill(id) || p.getCurrentMp() >= cost(p, s))) return s;
		}
		return null;
	}

	private static boolean lasting(Skill s)
	{
		return s.getAbnormalTime() >= 600;
	}

	/** While the buffers buff, everybody casts his own long buffs too instead of the first seconds of the fight. */
	static Skill ownBuff(Player me, Predicate<Skill> usable)
	{
		if (!me.isInParty() || me.isInsideZone(ZoneId.PEACE) || me.isCastingNow() || me.isAttackingNow() || me.isMoving()) return null;
		for (int id : me.getAutoUseSettings().getAutoBuffs())
		{
			Skill s = me.getKnownSkill(id);
			if (s == null || !lasting(s) || me.isSkillDisabled(s) || me.getCurrentMp() < cost(me, s) || !AiBuffs.hasReagents(me, s)) continue;
			var on = s.getAbnormalType().isNone() ? me.getEffectList().getBuffInfoBySkillId(id) : me.getEffectList().getBuffInfoByAbnormalType(s.getAbnormalType());
			if ((on == null || on.getSkill().getAbnormalLevel() < s.getAbnormalLevel() || on.getSkill().getId() == id && on.getTime() < 60) && usable.test(s)) return s;
		}
		return null;
	}

	/** A summoner casts his own Servitor Haste and the like. */
	private static boolean ownPet(Player owner, AbnormalType type)
	{
		return AiBotManager.getInstance().isBot(owner) && owner.getAllSkills().stream().anyMatch(s -> s.getTargetType() == TargetType.SERVITOR
			&& s.getAbnormalType() == type && lasting(s) && owner.getCurrentMp() >= cost(owner, s));
	}

	/** The healer helps to buff between the fights with what he does not need for heals; the buffer spends nearly everything. */
	static double kept(Player me)
	{
		if (!AiGroup.isHealer(me)) return .15;
		for (Player p : me.getParty().getMembers())
			if (p != me && !p.isAlikeDead() && AiGroup.isBuffer(p) && !AiBattleLine.bard(p)) return .6;
		return .35;
	}

	/** The servitor that fights beside this owner; the Queen only comes to give her blessing. */
	private static boolean fighter(Summon pet)
	{
		return pet != null && !pet.isDead() && AiPet.typeOf(pet) != AiPet.Type.BUFFER;
	}

	/** Buffs are for the servitor that stays: not for the Queen, nor for the one about to make room for her. */
	static boolean buffsPet(Player owner, Summon pet)
	{
		return fighter(pet) && (owner.isInCombat() || !queenDue(owner));
	}

	private static boolean queenDue(Player owner)
	{
		Skill call = AiPetBuffs.bufferSkill(owner);
		if (call == null || !AiBotManager.getInstance().isBot(owner) || owner.isInsideZone(ZoneId.PEACE) || !supplied(owner, call)) return false;
		Skill buff = AiPetBuffs.templateBuff(call, call.getId() == AiPetBuffs.FELINE_QUEEN ? AiPetBuffs.BLESSING_OF_QUEEN : AiPetBuffs.BLESSING_OF_SERAPHIM);
		if (buff == null) return false;
		for (Player p : owner.isInParty() ? owner.getParty().getMembers() : List.of(owner))
			if (!p.isDead() && p.calculateDistance3D(owner) <= AiPetBuffs.RANGE && AiPetBuffs.useful(call.getId(), AiBuffs.profileOf(p))
				&& p.getEffectList().getBuffInfoByAbnormalType(buff.getAbnormalType()) == null) return true;
		return false;
	}

	private static boolean supplied(Player p, Skill s)
	{
		return s.getItemConsumeId() <= 0 || p.getInventory().getInventoryItemCount(s.getItemConsumeId(), -1) >= s.getItemConsumeCount();
	}

	/**
	 * A summoner of the party is about to bring the servitor that fights: songs and dances reach it only when it is already here. Not a
	 * necromancer: he needs a fresh corpse, so a fight without the dances would have to come first.
	 */
	static boolean petComing(Player me)
	{
		if (!me.isInParty()) return false;
		for (Player p : me.getParty().getMembers())
			if (!p.isDead() && AiBotManager.getInstance().isBot(p) && !p.isInsideZone(ZoneId.PEACE) && p.calculateDistance3D(me) <= 900
				&& AiPet.servitorSkills(p).stream().anyMatch(s -> supplied(p, s) && !AiPet.info(s).corpse()) && (!fighter(p.getSummon()) || queenDue(p))) return true;
		return false;
	}

	/** What a live player took off himself: nobody casts it on him again until then. */
	private static final Map<String, Long> DROPPED = new ConcurrentHashMap<>();
	private static final long DROPPED_MS = 20 * 60_000;

	/** The player takes a buff off himself, by the rules of the core for this request. */
	static void drop(Player p, int id)
	{
		var info = p.getEffectList().getBuffInfoBySkillId(id);
		if (info == null) return;
		Skill s = info.getSkill();
		if (!s.canBeDispeled() || s.isStayAfterDeath() || s.isDebuff() || s.isDance() && !PlayerConfig.DANCE_CANCEL_BUFF) return;
		p.stopSkillEffects(SkillFinishType.REMOVED, id);
		DROPPED.put(p.getObjectId() + ":" + s.getAbnormalType(), System.currentTimeMillis() + DROPPED_MS);
	}

	/** He asks for these by name: what he took off himself before counts no more. */
	static void wants(Player p, Set<Slot> slots)
	{
		slots.forEach(s -> DROPPED.remove(p.getObjectId() + ":" + AiBuffs.abnormalOf(s.ids[0])));
	}

	private static boolean dropped(Player p, AbnormalType type)
	{
		return DROPPED.getOrDefault(p.getObjectId() + ":" + type, 0L) > System.currentTimeMillis();
	}

	/** One who is buffed: a member or his servitor, and what he takes, the best first. */
	private record Target(Creature who, Player buyer, List<int[]> must, List<int[]> local, List<int[]> nice)
	{
		static Target of(Player m, Need need)
		{
			Role role = Role.of(m);
			var kit = AiBattleKit.of(m);
			List<Slot> must = kit == null ? role.must : kit.must();
			List<Slot> nice = new ArrayList<>(role.must);
			nice.addAll(role.nice);
			nice.removeAll(must);
			List<int[]> local = new ArrayList<>();
			for (Local l : role.local) if (need.place.contains(l)) local.add(l.ids);
			return new Target(m, m, ids(m, must), local.stream().filter(ids -> own(m, AiBuffs.abnormalOf(ids[0])) == null).toList(), ids(m, nice));
		}

		static Target of(Creature who, Player buyer, Set<Slot> only)
		{
			// AiCombat takes Berserker off a tank of the bots.
			boolean calm = buyer != null && AiBotManager.getInstance().isBot(buyer) && AiGroup.isTank(buyer);
			return new Target(who, buyer, only.stream().filter(s -> !(calm && s == Slot.BERSERKER)).filter(s -> buyer == null || !dropped(buyer, AiBuffs.abnormalOf(s.ids[0]))).map(s -> s.ids).toList(), List.of(), List.of());
		}

		static Target of(Player owner, Summon pet)
		{
			boolean magic = AiBuffs.magicPet(pet);
			return new Target(pet, null, petIds(owner, magic ? MAGIC_PET : PET), List.of(), petIds(owner, magic ? MAGIC_PET_NICE : PET_NICE));
		}

		private static List<int[]> ids(Player m, List<Slot> slots)
		{
			// Hawk Eye alone brings him to the 98% of hits, more accuracy does nothing.
			boolean sharp = m.getKnownSkill(HAWK_EYE) != null;
			return slots.stream().filter(s -> !(sharp && s == Slot.GUIDANCE) && !dropped(m, AiBuffs.abnormalOf(s.ids[0])) && own(m, AiBuffs.abnormalOf(s.ids[0])) == null).map(s -> s.ids).toList();
		}

		private static List<int[]> petIds(Player owner, List<Slot> slots)
		{
			return slots.stream().filter(s -> !ownPet(owner, AiBuffs.abnormalOf(s.ids[0]))).map(s -> s.ids).toList();
		}

		boolean takes(int id)
		{
			return Stream.of(must, local, nice).flatMap(List::stream).flatMapToInt(Arrays::stream).anyMatch(i -> i == id);
		}

		/** A buff cast on everybody does him no harm: it neither takes the place of one he needs nor replaces it. */
		boolean bears(Skill s, List<Player> near, Need need)
		{
			if (takes(s.getId())) return true;
			// Of the prophecies the main damage of the party chooses, as with the chants. Greater Might and Greater Shield replace each other too:
			// one by one, Might for the damage, Shield for the tank and the healers (owner 27.12).
			boolean main = AiBuffs.slotOf(s.getId()) == (need.magic ? Slot.MAGNUS : Slot.VICTORY);
			int free = who.getStat().getMaxBuffCount() - who.getEffectList().getBuffCount() - SPARE;
			for (int[] ids : Stream.of(must, local, nice).flatMap(List::stream).toList())
			{
				// Of those he needs only what somebody here can give.
				if (near.stream().noneMatch(p -> Arrays.stream(ids).anyMatch(id -> p.getKnownSkill(id) != null))) continue;
				AbnormalType type = AiBuffs.abnormalOf(ids[0]);
				if (type == s.getAbnormalType() && !main) return false;
				if (who.getEffectList().getBuffInfoByAbnormalType(type) == null) free--;
			}
			if (covered(s)) return true;
			return free > 0;
		}

		boolean covered(Skill s)
		{
			return who instanceof Summon pet ? AiBuffs.petCovered(pet, s, false) : AiBuffs.covered(buyer, s);
		}

		boolean room()
		{
			return who.getStat().getMaxBuffCount() - who.getEffectList().getBuffCount() > SPARE;
		}
	}

	/** The next buff, song or dance of this caster, null - nothing to cast or no mana for it. {@code only} - just these for everybody (the captain's word), null - by the roles. */
	static Cast next(Player me, List<Player> members, Set<Integer> blocked, double keep, Set<Slot> only)
	{
		List<Player> near = members.stream().filter(m -> !m.isDead() && me.calculateDistance3D(m) <= NEAR).toList();
		Need need = Need.of(me);
		if (AiBattleLine.bard(me)) return only != null ? named(me, near, only, blocked) : song(me, near, need, blocked);
		List<Target> targets = new ArrayList<>();
		for (Player m : near)
		{
			targets.add(only != null ? Target.of(m, m, only) : Target.of(m, need));
			Summon pet = AiBuffs.petOf(m);
			if (pet != null && me.calculateDistance3D(pet) <= NEAR && buffsPet(m, pet)) targets.add(only != null ? Target.of(pet, null, only) : Target.of(m, pet));
		}
		double mp = me.getCurrentMp() - keep, round = 0;
		int most = 0;
		for (Target t : targets) most = Math.max(most, Math.max(t.must.size(), t.nice.size()));
		Map<Integer, Integer> casts = new HashMap<>();
		for (int rank = 0; rank < most; rank++)
			for (Target t : targets)
			{
				if (rank >= t.must.size()) continue;
				Skill s = mine(me, t, t.must.get(rank), near, need);
				if (s == null) continue;
				if (free(me, s, blocked) && mp >= cost(me, s) && !t.covered(s) && (!AiBuffs.castOnSelf(s) || lands(me, s, t.who))) return cast(me, s, t, targets, near, need, blocked, mp);
				// A chant is paid for once, a buff with a twin for the party twice at most.
				if (casts.merge(s.getId(), 1, Integer::sum) <= (AiBuffs.castOnSelf(s) ? 1 : me.getKnownSkill(MASS + s.getId()) != null ? 2 : Integer.MAX_VALUE)) round += cost(me, s);
			}
		double back = Formulas.calcMpRegen(me) * ROUND_S * 1000 / Formulas.getRegeneratePeriod(me);
		for (boolean local : new boolean[]{true, false})
			for (int rank = 0; rank < Math.max(most, Local.values().length); rank++)
				for (Target t : targets)
				{
					List<int[]> list = local ? t.local : t.nice;
					if (rank >= list.size()) continue;
					Skill s = mine(me, t, list.get(rank), near, need);
					if (s == null || !free(me, s, blocked) || !t.room() || t.covered(s) || AiBuffs.castOnSelf(s) && !lands(me, s, t.who)) continue;
					Cast c = cast(me, s, t, targets, near, need, blocked, mp);
					if (affords(mp, cost(me, c.skill()), back, round)) return c;
				}
		return null;
	}

	/** On the whole party at once when two or more need it: for them it costs no more and takes one cast. */
	private static Cast cast(Player me, Skill s, Target t, List<Target> targets, List<Player> near, Need need, Set<Integer> blocked, double mp)
	{
		if (AiBuffs.castOnSelf(s)) return new Cast(s, me);
		Skill mass = me.getKnownSkill(MASS + s.getId());
		boolean whole = mass != null && mass.getAbnormalLevel() >= s.getAbnormalLevel() && free(me, mass, blocked) && mp >= cost(me, mass) && AiBuffs.hasReagents(me, mass)
			&& targets.stream().filter(o -> o.takes(s.getId()) && !o.covered(s) && lands(me, mass, o.who)).limit(2).count() == 2 && targets.stream().allMatch(o -> o.bears(s, near, need));
		return whole ? new Cast(mass, me) : new Cast(s, t.who);
	}

	/** The core drops everybody the caster does not see from a buff for the party: one behind a slope gets his own, never the same mass again (Local 28.12). */
	private static boolean lands(Player me, Skill s, Creature who)
	{
		return who == me || me.calculateDistance3D(who) <= s.getAffectRange() && GeoEngine.getInstance().canSeeTarget(me, who);
	}

	/** The buff of this kind the caster gives, null - he has none or a stronger one is cast by another. */
	private static Skill mine(Player me, Target t, int[] ids, List<Player> near, Need need)
	{
		// Berserker Spirit lands on a servitor of the party too; Rage of Pa'agrio is not sung again for him alone.
		boolean party = t.buyer != null || ids == Slot.BERSERKER.ids;
		Skill s = AiBuffs.bestOfIds(me, ids, party, t.buyer);
		if (s == null || !suits(s, need.magic) || t.buyer == null && AiBuffs.castOnSelf(s)) return null;
		for (Player other : near)
		{
			if (other == me || !AiBotManager.getInstance().isBot(other) || !AiGroup.isSupport(other)) continue;
			Skill better = AiBuffs.bestOfIds(other, ids, party, t.buyer);
			if (better != null && (better.getAbnormalLevel() > s.getAbnormalLevel() || better.getId() == s.getId() && better.getLevel() > s.getLevel()) && other.getCurrentMp() >= cost(other, better)) return null;
		}
		return s;
	}

	/** War Chant and Earth Chant, Victory and Magnus replace each other on the whole party: the one its damage needs. */
	static boolean suits(Skill s, boolean magic)
	{
		if (!AiBuffs.castOnSelf(s)) return true;
		return switch (AiBuffs.slotOf(s.getId()))
		{
			case GREATER_MIGHT, VICTORY -> !magic;
			case GREATER_SHIELD, MAGNUS -> magic;
			case null, default -> true;
		};
	}

	private static boolean free(Player me, Skill s, Set<Integer> blocked)
	{
		return !blocked.contains(s.getId()) && !me.isSkillDisabled(s);
	}

	private static double cost(Player p, Skill s)
	{
		return p.getStat().getMpConsume(s) + p.getStat().getMpInitialConsume(s);
	}

	/** The song or dance the captain named. */
	private static Cast named(Player me, List<Player> near, Set<Slot> only, Set<Integer> blocked)
	{
		for (Slot slot : only)
		{
			Skill s = AiBuffs.bestOf(me, slot, true, me);
			if (s != null && free(me, s, blocked) && me.getCurrentMp() >= cost(me, s) && !near.stream().allMatch(m -> AiBuffs.covered(m, s) || !lands(me, s, m))) return new Cast(s, me);
		}
		return null;
	}

	private static Cast song(Player me, List<Player> near, Need need, Set<Integer> blocked)
	{
		if (fading(me)) return null;
		int mine = 0;
		boolean whole = true;
		for (Slot slot : need.songs)
		{
			Skill s = AiBuffs.bestOf(me, slot, true, me);
			if (s == null) continue;
			boolean must = need.must.contains(slot);
			if (near.stream().allMatch(m -> AiBuffs.covered(m, s) || !lands(me, s, m)))
			{
				mine++;
				continue;
			}
			double back = Formulas.calcMpRegen(me) * s.getAbnormalTime() * 1000 / Formulas.getRegeneratePeriod(me);
			if (free(me, s, blocked) && me.getCurrentMp() >= cost(me, s)
				&& (must || whole && affords(me.getCurrentMp(), cost(me, s), back, round(s.getMpConsume(), mine)))) return new Cast(s, me);
			whole = false;
		}
		return null;
	}

	/** Every song or dance already on makes the next one half dearer, and a dance goes between two songs. */
	static double round(double cost, int songs)
	{
		return cost * songs * (songs + 1) / 2;
	}

	/** A fight and running slow the regeneration down: only 70% of it is counted. */
	static boolean affords(double mp, double cost, double back, double next)
	{
		return mp >= cost && mp - cost + .7 * back >= next;
	}

	/** Every active song makes the next one dearer: an ageing one holds the bards back until all have run out, then they start over together. */
	private static boolean fading(Player me)
	{
		for (var info : me.getEffectList().getEffects())
			if (info.getSkill().isDance() && !info.getSkill().isDebuff() && fading(info.getTime(), info.getSkill().getAbnormalTime())) return true;
		return false;
	}

	/** The first half of its time leaves room to finish the round. */
	static boolean fading(int left, int full)
	{
		return left < full / 2;
	}
}
