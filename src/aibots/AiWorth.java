/*
 * Local (the captain, 28.12: "the table is a wish, a drop may be better"): how strong a hero really is in this or that gear. The core's own stat
 * functions are run for gear nobody has to put on - enchant, special ability, set bonus, masteries; the class table only settles near ties.
 */
package org.l2jmobius.gameserver.aibots;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.holders.ArmorSet;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.templates.PlayerTemplate;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;
import org.l2jmobius.gameserver.entity.item.Weapon;
import org.l2jmobius.gameserver.entity.item.enums.BodyPart;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.type.ArmorType;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.mechanics.conditions.Condition;
import org.l2jmobius.gameserver.mechanics.conditions.ConditionLogicAnd;
import org.l2jmobius.gameserver.mechanics.conditions.ConditionLogicNot;
import org.l2jmobius.gameserver.mechanics.conditions.ConditionLogicOr;
import org.l2jmobius.gameserver.mechanics.conditions.ConditionUsingItemType;
import org.l2jmobius.gameserver.mechanics.conditions.ConditionUsingSlotType;
import org.l2jmobius.gameserver.mechanics.effects.AbstractEffect;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.EffectScope;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.holders.SkillHolder;
import org.l2jmobius.gameserver.mechanics.stats.BaseStat;
import org.l2jmobius.gameserver.mechanics.stats.Calculator;
import org.l2jmobius.gameserver.mechanics.stats.Stat;
import org.l2jmobius.gameserver.mechanics.stats.functions.AbstractFunction;
import org.l2jmobius.gameserver.mechanics.stats.functions.FuncEnchant;
import org.l2jmobius.gameserver.mechanics.stats.functions.FuncEnchantHp;

final class AiWorth
{
	private static final Logger LOGGER = Logger.getLogger(AiWorth.class.getName());

	/** {@link AiBrain#SLOTS}. */
	private static final int WEAPON = 0, CHEST = 1, LEGS = 2, HEAD = 3, GLOVES = 4, FEET = 5, SHIELD = 6, NECK = 7, SIZE = AiBrain.SLOTS.length;
	private static final int[] BODY =
	{
		CHEST,
		LEGS,
		HEAD,
		GLOVES,
		FEET
	};
	/** Another weapon must hit (cast) this much better, or they change it for nothing; a set is broken only for a real gain. */
	private static final double WEAPON_EDGE = 1.05;
	private static final double SET_EDGE = 1.015;
	private static final double EDGE = 1.0001;
	/** {@link #gain} from here on: stronger at once; below - a part of a set that is not complete yet ({@link #gainSet}). */
	static final long REAL = 100;
	/** What the class table names is worth this much more: its reasons (resists, run speed, abilities on a hit) are not all in the numbers. */
	private static final double TABLE = 1.03;
	private static final double TABLE_SA = 1.01;
	/** Haste of the cast or mana: for a support the numbers cannot tell, the table can. */
	private static final double TABLE_SA_SUPPORT = 1.05;
	/** A fight goes with a buffer: Guidance. The buffs he has at this moment do not count, or he would change clothes with them. */
	private static final double BUFFED_ACCURACY = 4;
	private static final double EPIC = 1.05;
	/** Their skills (dances, blows, sweeps) need the first kind of {@link AiBrain.Profile#weapons}: another kind is only for want of it. */
	private static final Set<String> ONE_KIND = Set.of("DUELIST", "POLEARM", "DAGGER", "FIST", "ARCHER", "DWARF_LIGHT");
	private static final double OTHER_KIND = 0.4;
	private static final double NO_USE = 0.1;
	private static final long KEPT_MS = 5 * 60_000L;

	/** What the hero is for: the powers of damage, magic, casting speed, life and mana in his worth. */
	record Role(double hit, double magic, double cast, double life, double mana)
	{
		double hands()
		{
			return hit + magic + cast;
		}
	}

	/** A piece of gear; {@code item} is {@code null} for one nobody has yet. */
	record Piece(ItemTemplate template, Item item)
	{
		int id()
		{
			return template.getId();
		}

		int enchant()
		{
			return item == null ? 0 : item.getEnchantLevel();
		}
	}

	/** The numbers of a hero in some gear. */
	record Numbers(double pAtk, double pSpd, double crit, double critDmg, double critAdd, double accuracy, double mAtk, double mSpd, double mCrit, double hp, double mp, double mpReg, double pDef, double mDef, double evasion, double shield, double shieldRate, double run, int reuse)
	{
	}

	private record Kept(long at, long key, long value)
	{
	}

	private static final Map<String, Kept> KEPT = new ConcurrentHashMap<>();

	private AiWorth()
	{
	}

	// ---------------------------------------------------------------- pure (test)

	static Role role(String role, boolean mage, boolean shield)
	{
		return switch (role)
		{
			case "TANK" -> new Role(0.3, 0, 0, 1, 0);
			case "ARCHER" -> new Role(1, 0, 0, 0.2, 0);
			case "NUKER" -> new Role(0, 1, 0, 0.2, 0.15);
			case "HEALER" -> new Role(0, 0.1, 0.5, 0.3, 0.9);
			case "BUFFER", "SUMMONER" -> new Role(0, 0.1, 0.4, 0.5, 0.4);
			default -> mage ? new Role(0, 1, 0, 0.2, 0.15) : shield ? new Role(0.3, 0, 0, 1, 0) : new Role(1, 0, 0, 0.35, 0);
		};
	}

	/** Damage a second, a cast, how long he stands and his mana in one number; only the ratio of two of them means something. */
	static double worth(Role r, Numbers n, int level)
	{
		final double speed = Math.max(1, Math.min(n.pSpd(), PlayerConfig.MAX_PATK_SPEED));
		final double crit = Math.min(n.crit(), PlayerConfig.MAX_PCRIT_RATE) / 1000;
		final double hit = Math.max(0.2, Math.min(0.98, 0.8 + (0.02 * ((n.accuracy() + BUFFED_ACCURACY) - level - 35))));
		// 2 - the soulshot; a critical hit doubles it all, the flat bonus is added after.
		final double damage = (hit * ((2 * n.pAtk() * ((1 - crit) + (crit * 2 * n.critDmg()))) + (crit * n.critAdd()))) / ((500_000 + (n.reuse() * 333.0)) / speed);
		final double cast = Math.max(1, Math.min(n.mSpd(), PlayerConfig.MAX_MATK_SPEED));
		final double magic = Math.sqrt(Math.max(1, n.mAtk())) * cast * (1 + (2 * Math.min(n.mCrit(), PlayerConfig.MAX_MCRIT_RATE) / 1000));
		final double taken = Math.max(0.2, Math.min(0.98, 0.8 + (0.02 * ((level + 35) - n.evasion()))));
		final double guard = n.pDef() + (n.shield() * Math.min(1, n.shieldRate() / 100));
		final double life = (n.hp() * Math.pow(guard, 0.7) * Math.pow(Math.max(1, n.mDef()), 0.3)) / Math.pow(taken, 0.7);
		final double mana = Math.sqrt(n.mp() * Math.max(0.1, n.mpReg()));
		return Math.pow(damage, r.hit()) * Math.pow(magic, r.magic()) * Math.pow(cast, r.cast()) * Math.pow(life, r.life()) * Math.pow(mana, r.mana()) * Math.pow(Math.max(1, n.run()), 0.1);
	}

	/** How many times stronger he must become to change a piece. */
	static double edge(Role r, boolean weapon, boolean breaksSet)
	{
		return weapon ? Math.pow(WEAPON_EDGE, r.hands()) : breaksSet ? SET_EDGE : EDGE;
	}

	/** Pure (test): the highest of the {@code beaten} scores under {@code limit} (the lowest score of a stronger piece), below its grade if that is a higher one. */
	static long lift(long score, List<Long> beaten, long limit)
	{
		final long grade = 1_000_000_000L;
		return beaten.stream().filter(s -> (s < limit) && ((limit == Long.MAX_VALUE) || ((limit / grade) == (score / grade)) || ((s / grade) < (limit / grade)))).mapToLong(Long::longValue).reduce(score, Math::max);
	}

	// ---------------------------------------------------------------- the hero in other gear

	/** One look at a hero: his functions without the gear he wears; then any gear is counted on them. */
	private static final class Model
	{
		final Player p;
		final AiBrain.Profile profile;
		final Role role;
		final Piece[] worn;
		/** Of the stats: the functions that are not of the worn gear. */
		final Map<Stat, List<AbstractFunction>> own = new EnumMap<>(Stat.class);
		private final Map<String, List<AbstractFunction>> _gear = new HashMap<>();

		Model(Player p, AiBrain.Profile profile)
		{
			this.p = p;
			this.profile = profile;
			role = role(profile.role(), profile.mage(), profile.shield());
			worn = worn(p);
			final Set<Object> off = Collections.newSetFromMap(new IdentityHashMap<>());
			for (Piece w : worn)
			{
				if (w != null)
				{
					off.add(w.item());
				}
			}
			for (Skill s : skills(worn))
			{
				off.add(s);
				effects(s).forEach(off::add);
			}
			for (BuffInfo buff : p.getEffectList().getEffects())
			{
				if (!buff.getSkill().isPassive())
				{
					off.add(buff.getSkill());
					off.addAll(buff.getEffects());
				}
			}
			for (Stat stat : NEED)
			{
				final Calculator c = p.getCalculators()[stat.ordinal()];
				own.put(stat, c == null ? List.of() : Arrays.stream(c.getFunctions()).filter(f -> (f.getFuncOwner() == null) || !off.contains(f.getFuncOwner())).toList());
			}
		}

		Numbers numbers(Piece[] g)
		{
			final Map<Stat, List<AbstractFunction>> all = new EnumMap<>(Stat.class);
			for (Piece w : g)
			{
				if (w != null)
				{
					_gear.computeIfAbsent(w.id() + ":" + (w.item() == null ? 0 : w.item().getObjectId()), k -> w.template().getStatFuncs(w.item(), p).stream().filter(f -> (w.item() != null) || !((f instanceof FuncEnchant) || (f instanceof FuncEnchantHp))).toList()).forEach(f -> all.computeIfAbsent(f.getStat(), k -> new ArrayList<>()).add(f));
				}
			}
			for (Skill s : skills(g))
			{
				_gear.computeIfAbsent("s" + s.getId() + ":" + s.getLevel(), k ->
				{
					final List<AbstractFunction> out = new ArrayList<>(s.getStatFuncs(null, p));
					effects(s).forEach(e -> out.addAll(e.getStatFuncs(p, p, s)));
					return out;
				}).forEach(f -> all.computeIfAbsent(f.getStat(), k -> new ArrayList<>()).add(f));
			}
			for (Stat stat : NEED)
			{
				final List<AbstractFunction> of = all.computeIfAbsent(stat, k -> new ArrayList<>());
				of.addAll(0, own.get(stat));
				of.sort(Comparator.comparingInt(AbstractFunction::getOrder));
			}
			final PlayerTemplate t = p.getTemplate();
			final Look look = new Look(this, g, all);
			look.str = look.base(Stat.STAT_STR, t.getBaseSTR());
			look.dex = look.base(Stat.STAT_DEX, t.getBaseDEX());
			look.con = look.base(Stat.STAT_CON, t.getBaseCON());
			look.intel = look.base(Stat.STAT_INT, t.getBaseINT());
			look.wit = look.base(Stat.STAT_WIT, t.getBaseWIT());
			look.men = look.base(Stat.STAT_MEN, t.getBaseMEN());
			final int lvl = p.getLevel();
			final int reuse = (g[WEAPON] != null) && (g[WEAPON].template() instanceof Weapon w) ? w.getReuseDelay() : 0;
			return new Numbers(look.calc(Stat.POWER_ATTACK, t.getBasePAtk()), look.calc(Stat.POWER_ATTACK_SPEED, t.getBasePAtkSpd()), look.calc(Stat.CRITICAL_RATE, t.getBaseCritRate()), look.calc(Stat.CRITICAL_DAMAGE, 1), look.calc(Stat.CRITICAL_DAMAGE_ADD, 0), look.calc(Stat.ACCURACY_COMBAT, 0), look.calc(Stat.MAGIC_ATTACK, t.getBaseMAtk()), look.calc(Stat.MAGIC_ATTACK_SPEED, t.getBaseMAtkSpd()), look.calc(Stat.MCRITICAL_RATE, 1) * 10, look.calc(Stat.MAX_HP, t.getBaseHpMax(lvl)), look.calc(Stat.MAX_MP, t.getBaseMpMax(lvl)), look.calc(Stat.REGENERATE_MP_RATE, t.getBaseMpRegen(lvl)), look.calc(Stat.POWER_DEFENCE, t.getBasePDef()), look.calc(Stat.MAGIC_DEFENCE, t.getBaseMDef()), look.calc(Stat.EVASION_RATE, 0), look.calc(Stat.SHIELD_DEFENCE, 0), look.calc(Stat.SHIELD_RATE, 0) * bonus(Core.DEX, look.dex), look.calc(Stat.MOVE_SPEED, 120), reuse);
		}

		double worth(Piece[] g)
		{
			double w = AiWorth.worth(role, numbers(g), p.getLevel());
			if (g[WEAPON] != null)
			{
				final AiData.Bestow sa = AiData.bestowOf(g[WEAPON].id());
				final AiData.Gear gear = AiData.getGear(g[WEAPON].id());
				final long listed = (profile.outfit() == null) || (gear == null) ? -1 : profile.outfit().weaponBonus(gear.grade(), sa != null ? sa.weapon() : gear.id(), sa != null ? sa.sa() : null);
				w *= listed < 0 ? 1 : Math.pow(TABLE * ((listed % AiOutfitFit.LIST_STEP) > 0 ? role.mana() >= 0.4 ? TABLE_SA_SUPPORT : TABLE_SA : 1), role.hands());
				w *= !fits(p, profile, gear) ? NO_USE : ONE_KIND.contains(profile.role()) && !gear.kind().equals(profile.weapons().get(0)) && ((gear.grade() > 0) || (listed < 0)) ? OTHER_KIND : 1;
			}
			if ((set(g) != null) && (AiBrain.planSet(profile, AiData.getGear(g[CHEST].id()), p.getLevel()) > 0))
			{
				w *= SET_EDGE;
			}
			for (int i = NECK; i < SIZE; i++)
			{
				w *= (g[i] != null) && AiGearGift.EPIC.contains(g[i].id()) ? EPIC : 1; // What it resists is not in the numbers.
			}
			return w;
		}
	}

	private static final Stat[] NEED =
	{
		Stat.STAT_STR,
		Stat.STAT_DEX,
		Stat.STAT_CON,
		Stat.STAT_INT,
		Stat.STAT_WIT,
		Stat.STAT_MEN,
		Stat.POWER_ATTACK,
		Stat.POWER_ATTACK_SPEED,
		Stat.CRITICAL_RATE,
		Stat.CRITICAL_DAMAGE,
		Stat.CRITICAL_DAMAGE_ADD,
		Stat.ACCURACY_COMBAT,
		Stat.MAGIC_ATTACK,
		Stat.MAGIC_ATTACK_SPEED,
		Stat.MCRITICAL_RATE,
		Stat.MAX_HP,
		Stat.MAX_MP,
		Stat.REGENERATE_MP_RATE,
		Stat.POWER_DEFENCE,
		Stat.MAGIC_DEFENCE,
		Stat.EVASION_RATE,
		Stat.SHIELD_DEFENCE,
		Stat.SHIELD_RATE,
		Stat.MOVE_SPEED
	};

	/** The core's functions ask the hero what he wears and his STR..MEN; here they are answered for the gear in question. */
	private static final class Look
	{
		final Model m;
		final Piece[] g;
		final Map<Stat, List<AbstractFunction>> funcs;
		int str, dex, con, intel, wit, men;

		Look(Model m, Piece[] g, Map<Stat, List<AbstractFunction>> funcs)
		{
			this.m = m;
			this.g = g;
			this.funcs = funcs;
		}

		int base(Stat stat, int init)
		{
			return (int) Math.max(1, Math.min(BaseStat.MAX_STAT_VALUE - 1, calc(stat, init)));
		}

		double calc(Stat stat, double init)
		{
			double v = init;
			for (AbstractFunction f : funcs.get(stat))
			{
				v = step(f, v);
			}
			return v;
		}

		private double step(AbstractFunction f, double v)
		{
			final Player p = m.p;
			final double lvl = p.getLevelMod();
			switch (f.getClass().getSimpleName())
			{
				case "FuncArmorSet":
				{
					final ArmorSet s = set(g);
					return s == null ? v : v + switch (f.getStat())
					{
						case STAT_STR -> s.getSTR();
						case STAT_DEX -> s.getDEX();
						case STAT_CON -> s.getCON();
						case STAT_INT -> s.getINT();
						case STAT_WIT -> s.getWIT();
						case STAT_MEN -> s.getMEN();
						default -> 0;
					};
				}
				case "FuncPAtkMod":
				{
					return v * bonus(Core.STR, str) * lvl;
				}
				case "FuncMAtkMod":
				{
					final double b = bonus(Core.INT, intel) * lvl;
					return v * b * b;
				}
				case "FuncPAtkSpeed":
				{
					return v * bonus(Core.DEX, dex);
				}
				case "FuncMAtkSpeed":
				{
					return v * bonus(Core.WIT, wit);
				}
				case "FuncAtkCritical":
				{
					return v * bonus(Core.DEX, dex) * 10;
				}
				case "FuncMAtkCritical":
				{
					return g[WEAPON] == null ? v : v * bonus(Core.WIT, wit);
				}
				case "FuncMaxHpMul":
				{
					return v * bonus(Core.CON, con);
				}
				case "FuncMaxMpMul":
				{
					return v * bonus(Core.MEN, men);
				}
				case "FuncAtkAccuracy", "FuncAtkEvasion":
				{
					return f.calc(p, null, null, v) + (6 * (Math.sqrt(dex) - Math.sqrt(p.getDEX())));
				}
				case "FuncPDefMod":
				{
					for (int i : BODY)
					{
						v -= (g[i] != null) || ((i == LEGS) && full(g[CHEST])) ? p.getTemplate().getBaseDefBySlot(AiSocial.paperdoll(i)) : 0;
					}
					for (int doll : new int[]
					{
						Inventory.PAPERDOLL_UNDER,
						Inventory.PAPERDOLL_CLOAK
					})
					{
						v -= p.getInventory().isPaperdollSlotEmpty(doll) ? 0 : p.getTemplate().getBaseDefBySlot(doll);
					}
					return v * lvl;
				}
				case "FuncMDefMod":
				{
					for (int i = NECK; i < SIZE; i++)
					{
						v -= g[i] == null ? 0 : p.getTemplate().getBaseDefBySlot(AiSocial.paperdoll(i));
					}
					return v * bonus(Core.MEN, men) * lvl;
				}
			}
			if (f.getApplyCond() == null)
			{
				return f.calc(p, null, null, v);
			}
			if (!test(f.getApplyCond()))
			{
				return v;
			}
			return switch (f.getClass().getSimpleName())
			{
				case "FuncAdd" -> v + f.getValue();
				case "FuncSub" -> v - f.getValue();
				case "FuncMul" -> v * f.getValue();
				case "FuncDiv" -> v / f.getValue();
				case "FuncSet" -> f.getValue();
				default -> f.calc(p, null, null, v);
			};
		}

		private boolean test(Condition c)
		{
			if (c instanceof ConditionLogicAnd and)
			{
				return Arrays.stream(and.conditions).allMatch(this::test);
			}
			if (c instanceof ConditionLogicOr or)
			{
				return Arrays.stream(or.conditions).anyMatch(this::test);
			}
			if (c instanceof ConditionLogicNot)
			{
				return !test((Condition) field(Core.NOT, c));
			}
			if (c instanceof ConditionUsingSlotType)
			{
				return (g[WEAPON] != null) && ((g[WEAPON].template().getBodyPart().getMask() & (int) field(Core.SLOT_MASK, c)) != 0);
			}
			if (c instanceof ConditionUsingItemType)
			{
				final int mask = (int) field(Core.ITEM_MASK, c);
				if ((mask & (ArmorType.MAGIC.mask() | ArmorType.LIGHT.mask() | ArmorType.HEAVY.mask())) == 0)
				{
					return Arrays.stream(g).anyMatch(w -> (w != null) && ((w.template().getItemMask() & mask) != 0));
				}
				final int chest = g[CHEST] == null ? 0 : g[CHEST].template().getItemMask();
				final int legs = full(g[CHEST]) ? chest : g[LEGS] == null ? 0 : g[LEGS].template().getItemMask();
				return ((chest != 0) && (chest == legs) ? mask & chest : mask & ArmorType.NONE.mask()) != 0;
			}
			try
			{
				return c.test(m.p, null, (ItemTemplate) null);
			}
			catch (Exception e)
			{
				return false; // It is about a target.
			}
		}
	}

	// ---------------------------------------------------------------- the core's secrets

	/** Read at the first hero, not with the class: the table of the core needs its data files. */
	private static final class Core
	{
		static final Field NOT = open(ConditionLogicNot.class, "_condition");
		static final Field ITEM_MASK = open(ConditionUsingItemType.class, "_mask");
		static final Field SLOT_MASK = open(ConditionUsingSlotType.class, "_mask");
		static final double[] STR = (double[]) field(open(BaseStat.class, "STRbonus"), null);
		static final double[] DEX = (double[]) field(open(BaseStat.class, "DEXbonus"), null);
		static final double[] CON = (double[]) field(open(BaseStat.class, "CONbonus"), null);
		static final double[] INT = (double[]) field(open(BaseStat.class, "INTbonus"), null);
		static final double[] WIT = (double[]) field(open(BaseStat.class, "WITbonus"), null);
		static final double[] MEN = (double[]) field(open(BaseStat.class, "MENbonus"), null);
	}

	private static Field open(Class<?> of, String name)
	{
		try
		{
			final Field f = of.getDeclaredField(name);
			f.setAccessible(true);
			return f;
		}
		catch (ReflectiveOperationException e)
		{
			throw new IllegalStateException(e);
		}
	}

	private static Object field(Field f, Object of)
	{
		try
		{
			return f.get(of);
		}
		catch (IllegalAccessException e)
		{
			throw new IllegalStateException(e);
		}
	}

	private static double bonus(double[] table, int value)
	{
		return table[Math.max(0, Math.min(table.length - 1, value))];
	}

	private static boolean full(Piece chest)
	{
		return (chest != null) && (chest.template().getBodyPart() == BodyPart.FULL_ARMOR);
	}

	private static boolean twoHands(Piece weapon)
	{
		return (weapon != null) && (weapon.template().getBodyPart() == BodyPart.LR_HAND);
	}

	private static int grade(Piece w)
	{
		final AiData.Gear g = w == null ? null : AiData.getGear(w.id());
		return g == null ? -1 : g.grade();
	}

	private static int id(Piece w)
	{
		return w == null ? 0 : w.id();
	}

	/** The full set of this gear, {@code null} - none. */
	private static ArmorSet set(Piece[] g)
	{
		final ArmorSet s = g[CHEST] == null ? null : ArmorSetData.getInstance().getSet(g[CHEST].id());
		return (s != null) && s.containAll(id(g[CHEST]), id(g[LEGS]), id(g[HEAD]), id(g[GLOVES]), id(g[FEET])) ? s : null;
	}

	/** The passive skills this gear gives: special abilities, +4, the set with its shield and +6. */
	private static List<Skill> skills(Piece[] g)
	{
		final List<Skill> out = new ArrayList<>();
		for (Piece w : g)
		{
			if (w == null)
			{
				continue;
			}
			if (w.template().getSkills() != null)
			{
				Arrays.stream(w.template().getSkills()).filter(Objects::nonNull).map(AiWorth::skill).forEach(out::add);
			}
			if (w.enchant() >= 4)
			{
				out.add(w.template().getEnchant4Skill());
			}
		}
		final ArmorSet s = set(g);
		if (s != null)
		{
			s.getSkills().stream().map(AiWorth::skill).forEach(out::add);
			if ((g[SHIELD] != null) && s.containShield(g[SHIELD].id()))
			{
				s.getShieldSkillId().stream().map(AiWorth::skill).forEach(out::add);
			}
			if (Arrays.stream(BODY).allMatch(i -> (g[i] == null) || !s.containItem(AiSocial.paperdoll(i), g[i].id()) || (g[i].enchant() >= 6)))
			{
				s.getEnchant6skillId().stream().map(AiWorth::skill).forEach(out::add);
			}
		}
		return out.stream().filter(k -> (k != null) && k.isPassive()).distinct().toList();
	}

	/** "id:level" -> the skill; the core complains in the log on every request for one the datapack lacks. */
	private static final Map<String, Optional<Skill>> SKILLS = new ConcurrentHashMap<>();

	private static Skill skill(SkillHolder h)
	{
		return SKILLS.computeIfAbsent(h.getSkillId() + ":" + h.getSkillLevel(), k -> Optional.ofNullable(h.getSkill())).orElse(null);
	}

	private static List<AbstractEffect> effects(Skill s)
	{
		final List<AbstractEffect> out = new ArrayList<>();
		for (EffectScope scope : new EffectScope[]
		{
			EffectScope.GENERAL,
			EffectScope.PASSIVE
		})
		{
			final List<AbstractEffect> of = s.getEffects(scope);
			if (of != null)
			{
				out.addAll(of);
			}
		}
		return out;
	}

	static Piece[] worn(Player p)
	{
		final Piece[] out = new Piece[SIZE];
		for (int i = 0; i < SIZE; i++)
		{
			final Item item = p.getInventory().getPaperdollItem(AiSocial.paperdoll(i));
			out[i] = (item == null) || (AiData.getGear(item.getId()) == null) ? null : new Piece(item.getTemplate(), item); // Arrows are no gear.
		}
		return out;
	}

	// ---------------------------------------------------------------- the choice

	/** The gear with {@code w} put on instead of the worse piece of its slot, as the core would do it; {@code shields} - for a freed hand. */
	private static List<Piece[]> with(Piece[] g, Piece w, List<Piece> bag)
	{
		final List<Piece[]> out = new ArrayList<>();
		final String slot = AiData.getGear(w.id()).slot();
		for (int i = 0; i < SIZE; i++)
		{
			if (!AiBrain.SLOTS[i].equals(slot))
			{
				continue;
			}
			final Piece[] next = g.clone();
			next[i] = w;
			if ((i == LEGS) && full(g[CHEST]))
			{
				continue; // Only with a chest, below.
			}
			if ((i == SHIELD) && twoHands(g[WEAPON]))
			{
				continue;
			}
			if ((i == WEAPON) && twoHands(w))
			{
				next[SHIELD] = null;
			}
			if ((i == CHEST) && full(w))
			{
				next[LEGS] = null;
			}
			out.add(next);
			if ((i == CHEST) && !full(w))
			{
				bag.stream().filter(b -> "legs".equals(AiData.getGear(b.id()).slot())).forEach(b ->
				{
					final Piece[] both = next.clone();
					both[LEGS] = b;
					out.add(both);
				});
			}
			if ((i == WEAPON) && !twoHands(w) && (g[SHIELD] == null))
			{
				bag.stream().filter(b -> "shield".equals(AiData.getGear(b.id()).slot())).forEach(b ->
				{
					final Piece[] both = next.clone();
					both[SHIELD] = b;
					out.add(both);
				});
			}
		}
		return out;
	}

	private static double edge(Model m, Piece[] from, Piece[] to)
	{
		return edge(m.role, (from[WEAPON] != null) && !Objects.equals(from[WEAPON], to[WEAPON]) && (grade(to[WEAPON]) <= grade(from[WEAPON])), (set(from) != null) && (set(to) == null));
	}

	private static Piece[] climb(Model m, Piece[] from, List<Piece> bag)
	{
		Piece[] now = from;
		double worth = m.worth(now);
		for (int round = 0; round < 15; round++)
		{
			Piece[] best = null;
			double gain = 1;
			for (Piece b : bag)
			{
				if (Arrays.asList(now).contains(b))
				{
					continue;
				}
				for (Piece[] next : with(now, b, bag))
				{
					final double ratio = m.worth(next) / worth / edge(m, now, next);
					if (ratio > gain)
					{
						gain = ratio;
						best = next;
					}
				}
			}
			if (best == null)
			{
				break;
			}
			now = best;
			worth = m.worth(now);
		}
		return now;
	}

	/** The strongest he can put on of what he wears and {@code bag}: piece by piece, and starting from every whole set. */
	private static Piece[] best(Model m, List<Piece> bag)
	{
		Piece[] best = climb(m, m.worn, bag);
		double worth = m.worth(best);
		final List<Piece> chests = new ArrayList<>(bag);
		if (m.worn[CHEST] != null)
		{
			chests.add(m.worn[CHEST]);
		}
		for (Piece chest : chests)
		{
			final ArmorSet s = "chest".equals(AiData.getGear(chest.id()).slot()) ? ArmorSetData.getInstance().getSet(chest.id()) : null;
			if (s == null)
			{
				continue;
			}
			final Piece[] set = m.worn.clone();
			set[CHEST] = chest;
			for (int i : BODY)
			{
				if (i == CHEST)
				{
					continue;
				}
				final int doll = AiSocial.paperdoll(i);
				if ((i == LEGS) && full(chest))
				{
					set[i] = null;
				}
				else if ((set[i] == null) || !s.containItem(doll, set[i].id()))
				{
					set[i] = bag.stream().filter(b -> s.containItem(doll, b.id())).max(Comparator.comparingInt(Piece::enchant)).orElse(set[i]);
				}
			}
			if (set(set) == null)
			{
				continue;
			}
			final Piece[] next = climb(m, set, bag);
			final double w = m.worth(next);
			if (w > (worth * edge(m, m.worn, next)))
			{
				best = next;
				worth = w;
			}
		}
		return best;
	}

	/** He may have use of it at all: his armor type, his kinds of weapons, his grade ({@link AiBrain#score}). */
	private static boolean fits(Player p, AiBrain.Profile profile, AiData.Gear g)
	{
		return (g != null) && (AiBrain.score(g, profile, p.getLevel()) > 0);
	}

	private static List<Piece> bag(Player p, AiBrain.Profile profile, Item but)
	{
		final List<Piece> out = new ArrayList<>();
		for (Item i : p.getInventory().getItems())
		{
			if (!i.isEquipped() && (i != but) && fits(p, profile, AiData.getGear(i.getId())) && AiSocial.countsAsGear(p, i) && AiSocial.mayChange(p, i) && !noArrows(p, i))
			{
				out.add(new Piece(i.getTemplate(), i));
			}
		}
		return out;
	}

	/** A bow of the crew without arrows waits in the bag ({@link AiCrewGear} buys them first); the other bots buy arrows for the bow in hand. */
	private static boolean noArrows(Player p, Item i)
	{
		return AiCompanion.crew(p.getName()) && (i.getTemplate() instanceof Weapon w) && w.isBow() && (AiCrewGear.quiver(p, i) <= 0);
	}

	/** What to put on, by the slots of {@link AiBrain#SLOTS}: an item of the bag, or the worn one, or {@code null} - empty. {@code null} at all - cannot tell. */
	static Item[] dress(Player p, AiBrain.Profile profile)
	{
		try
		{
			final List<Piece> bag = bag(p, profile, null);
			return bag.isEmpty() ? Arrays.stream(worn(p)).map(w -> w == null ? null : w.item()).toArray(Item[]::new) : Arrays.stream(best(new Model(p, profile), bag)).map(w -> w == null ? null : w.item()).toArray(Item[]::new);
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiWorth: " + p.getName(), e);
			return null;
		}
	}

	/** For an explicit handover, compare only the actual change of the current paperdoll.
	 * Automatic shopping also counts other pieces in the bag, which is not what this click does. */
	record Handover(int paperdoll, long gain)
	{
	}

	static Handover handover(Player p, Item item)
	{
		final AiData.Gear g = AiData.getGear(item.getId());
		if ((g == null) || (g.grade() > AiBrain.gradeForLevel(p.getLevel())))
		{
			return null;
		}
		try
		{
			final AiBrain.Profile profile = AiSocial.profile(p);
			final Model model = new Model(p, profile);
			final double before = model.worth(model.worn);
			final Piece offered = new Piece(item.getTemplate(), item);
			final boolean fits = fits(p, profile, g);
			double best = -1;
			Handover choice = null;
			for (Piece[] next : with(model.worn, offered, List.of()))
			{
				final int slot = Arrays.asList(next).indexOf(offered);
				if ((slot < 0) || (before <= 0))
				{
					continue;
				}
				final double ratio = model.worth(next) / before;
				if (Double.isFinite(ratio) && (ratio > best))
				{
					best = ratio;
					final long gain = fits && (ratio > edge(model, model.worn, next)) ? Math.max(REAL, Math.round((ratio - 1) * 1_000_000)) : 0;
					choice = new Handover(AiSocial.paperdoll(slot), gain);
				}
			}
			return choice;
		}
		catch (RuntimeException e)
		{
			LOGGER.log(Level.WARNING, "Cannot compare crew handover for " + p.getName(), e);
			return null;
		}
	}

	/**
	 * @param item the piece itself, {@code null} - a plain one of the shop or of a monster
	 * @param any the captain fights with what he likes: the class does not matter
	 * @return how much stronger he gets with it than with the best he has, in millionths; below {@link #REAL} - only with the rest of its set; 0 - it is no use to him
	 */
	static long gain(Player p, AiBrain.Profile profile, AiData.Gear g, Item item, boolean any)
	{
		if ((g == null) || (g.grade() > AiBrain.gradeForLevel(p.getLevel())) || (!any && !fits(p, profile, g)))
		{
			return 0;
		}
		final Long known = kept("gain " + p.getObjectId() + " " + g.id() + " " + (item == null ? 0 : item.getObjectId()), key(p, item));
		if (known != null)
		{
			return known;
		}
		long out = 0;
		try
		{
			final ItemTemplate t = ItemData.getInstance().getTemplate(g.id());
			if ((t != null) && !t.isForNpc())
			{
				final Model m = new Model(p, profile);
				final List<Piece> bag = bag(p, profile, item);
				if (any)
				{
					bag.removeIf(b -> "weapon".equals(AiData.getGear(b.id()).slot())); // Against the one in his hand.
				}
				final Piece[] now = bag.isEmpty() ? m.worn : best(m, bag);
				final double worth = m.worth(now);
				final Piece piece = new Piece(t, item);
				final List<Piece[]> all = with(now, piece, bag);
				final int at = List.of(AiBrain.SLOTS).indexOf(g.slot());
				if ((at >= CHEST) && (at <= FEET))
				{
					final List<Piece> more = new ArrayList<>(bag);
					more.add(piece);
					final Piece[] whole = best(m, more); // It may complete a set.
					if (Arrays.asList(whole).contains(piece))
					{
						all.add(whole);
					}
				}
				for (Piece[] next : all)
				{
					final double ratio = m.worth(next) / worth;
					if (ratio > edge(m, now, next))
					{
						out = Math.max(out, Math.max(REAL, Math.round((ratio - 1) * 1_000_000)));
					}
				}
				out = out > 0 ? out : Math.min(REAL - 1, gainSet(m, now, g, item) / 1000);
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiWorth: " + p.getName() + " " + g.name(), e);
		}
		keep("gain " + p.getObjectId() + " " + g.id() + " " + (item == null ? 0 : item.getObjectId()), key(p, item), out);
		return out;
	}

	/** Chest -> the parts of its set by {@link #BODY}: every piece that fits the place. */
	private static final Map<Integer, List<List<Integer>>> SETS = new ConcurrentHashMap<>();

	private static List<List<Integer>> parts(int chest)
	{
		return SETS.computeIfAbsent(chest, k ->
		{
			final ArmorSet s = ArmorSetData.getInstance().getSet(chest);
			return s == null ? List.of() : Arrays.stream(BODY).mapToObj(i -> AiData.getAllGear().stream().filter(g -> !g.sealed() && s.containItem(AiSocial.paperdoll(i), g.id())).map(AiData.Gear::id).toList()).toList();
		});
	}

	/** What each missing part of the sets with this piece is worth to him, millionths: the whole set against the best he has, by the parts he lacks. */
	private static long gainSet(Model m, Piece[] now, AiData.Gear g, Item item)
	{
		final int at = List.of(AiBrain.SLOTS).indexOf(g.slot());
		if ((at < CHEST) || (at > FEET))
		{
			return 0;
		}
		final Set<Integer> have = new HashSet<>();
		m.p.getInventory().getItems().stream().filter(i -> i != item).forEach(i -> have.add(i.getId()));
		final double worth = m.worth(now);
		double out = 0;
		for (AiData.Gear chest : AiData.getAllGear())
		{
			if (!chest.slot().equals("chest") || (chest.temp() > 0) || !fits(m.p, m.profile, chest))
			{
				continue;
			}
			final List<List<Integer>> parts = parts(chest.id());
			if (parts.isEmpty() || !parts.get(at - CHEST).contains(g.id()) || parts.get(at - CHEST).stream().anyMatch(have::contains))
			{
				continue; // Not of this set, or he has such a part.
			}
			final Piece[] next = now.clone();
			int lacks = 0;
			for (int i : BODY)
			{
				final List<Integer> of = parts.get(i - CHEST);
				if (of.isEmpty())
				{
					continue;
				}
				final Integer own = of.stream().filter(have::contains).findFirst().orElse(null);
				lacks += own == null ? 1 : 0;
				next[i] = new Piece(ItemData.getInstance().getTemplate(own != null ? own : i == at ? Integer.valueOf(g.id()) : of.get(0)), null);
			}
			next[LEGS] = full(next[CHEST]) ? null : next[LEGS];
			final double ratio = set(next) == null ? 0 : m.worth(next) / worth / edge(m, now, next);
			out = Math.max(out, ratio > 1 ? (ratio - 1) / Math.max(1, lacks) : 0);
		}
		return Math.round(out * 1_000_000);
	}

	/**
	 * The planners (shops, craft, market, the bag) think in the scores of the table. A worn weapon or jewel that is really stronger than some piece of the
	 * table counts as that piece: nobody buys what he would never put on.
	 */
	static long lifted(Player p, AiBrain.Profile profile, int slot, long score)
	{
		final Item w = p.getInventory().getPaperdollItem(AiSocial.paperdoll(slot));
		if ((w == null) || ((slot != WEAPON) && (slot < NECK)) || (AiData.getGear(w.getId()) == null))
		{
			return score;
		}
		final String name = "lift " + p.getObjectId() + " " + slot;
		long key = (((p.getLevel() * 1000L) + p.getPlayerClass().getId()) * 31) + score;
		for (Piece piece : worn(p))
		{
			key = (key * 31) + (piece == null ? 0 : piece.item().getObjectId() + (piece.enchant() * 7919L));
		}
		final Long known = kept(name, key);
		if (known != null)
		{
			return known;
		}
		long out = score;
		try
		{
			final Model m = new Model(p, profile);
			final double worth = m.worth(m.worn);
			// A weapon and its special abilities are one: the plain one is the way to the better.
			final Map<Integer, List<Long>> scores = new HashMap<>();
			final Set<Integer> better = new HashSet<>();
			for (AiData.Gear g : AiData.getAllGear())
			{
				final long s = !g.slot().equals(AiBrain.SLOTS[slot]) || (g.temp() > 0) || (g.coupon() > 0) ? 0 : AiBrain.score(g, profile, p.getLevel());
				final ItemTemplate t = s <= score ? null : ItemData.getInstance().getTemplate(g.id());
				if ((t == null) || !AiOutfit.reachable(g.id()))
				{
					continue;
				}
				final Piece[] next = m.worn.clone();
				next[slot] = new Piece(t, null);
				if ((slot == WEAPON) && twoHands(next[slot]))
				{
					next[SHIELD] = null;
				}
				final AiData.Bestow sa = AiData.bestowOf(g.id());
				final int family = sa == null ? g.id() : sa.weapon();
				scores.computeIfAbsent(family, k -> new ArrayList<>()).add(s);
				if (m.worth(next) > (worth * edge(m, m.worn, next)))
				{
					better.add(family);
				}
			}
			// Only up to the first really better one, and not into its grade: he still has to want that.
			final long limit = better.stream().flatMap(f -> scores.get(f).stream()).mapToLong(Long::longValue).min().orElse(Long.MAX_VALUE);
			scores.keySet().removeAll(better);
			out = lift(score, scores.values().stream().flatMap(List::stream).toList(), limit);
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiWorth: " + p.getName(), e);
		}
		keep(name, key, out);
		return out;
	}

	/** Changes with the level, the class and everything he has on or could put on. */
	private static long key(Player p, Item but)
	{
		long key = (p.getLevel() * 1000L) + p.getPlayerClass().getId();
		for (Item i : p.getInventory().getItems())
		{
			if ((i != but) && (AiData.getGear(i.getId()) != null))
			{
				key += ((i.getObjectId() * 131L) + i.getEnchantLevel()) * (i.isEquipped() ? 7919L : 104729L);
			}
		}
		return but == null ? key : (key * 31) + but.getEnchantLevel();
	}

	private static Long kept(String name, long key)
	{
		final Kept k = KEPT.get(name);
		return (k == null) || (k.key() != key) || ((System.currentTimeMillis() - k.at()) > KEPT_MS) ? null : Long.valueOf(k.value());
	}

	private static void keep(String name, long key, long value)
	{
		if (KEPT.size() > 50_000)
		{
			KEPT.clear();
		}
		KEPT.put(name, new Kept(System.currentTimeMillis(), key, value));
	}
}
