package org.l2jmobius.gameserver.aibots;

/** Shared combat policy, in milliseconds, points of damage, MP and percentage points. */
final class AiBattleRules
{
	enum Tactic { FOCUS, INTERCEPT, PROTECT, CONSERVE, KITE }

	private AiBattleRules() {}

	static int budget(double chance, boolean pressure, boolean conserve, double mpFraction)
	{
		if ((chance < 8) || (mpFraction < 0.15)) return 0;
		if (conserve || (mpFraction < 0.35)) return chance >= 18 && pressure ? 1 : 0;
		if (!pressure && (chance < 15)) return 0;
		return pressure && chance >= 18 ? 2 : 1;
	}

	// At the common 25% floor, a second long cast usually costs more than it saves.
	// Switch caster or skill for a rescue. A strong option can still be retried normally.
	static boolean retryControl(double chance, boolean repeat, boolean urgent)
	{
		return chance >= 30 || (!repeat && urgent);
	}

	static double arrival(double distance, double reach, double speed)
	{
		return 1000 * Math.max(0, distance - reach) / Math.max(1, speed);
	}

	static boolean worthwhile(boolean sleep, boolean root, boolean focus, boolean rangedThreat, boolean ongoingDamage,
		double arrival, double cast, double remaining, boolean deliberate)
	{
		if (sleep && (focus || ongoingDamage)) return false;
		if (root && (rangedThreat || (arrival < 280)) && !deliberate) return false;
		if (deliberate) return true;
		if (remaining <= cast + 650) return false;
		if (root && (arrival + 250 < cast)) return false;
		return !focus || (remaining > Math.max(arrival, cast) + 700);
	}

	static double damageScore(double expected, double hp, double mp, double affordable, double time, boolean conserve)
	{
		if ((expected <= 0) || (hp <= 0) || (affordable < mp)) return 0;
		double useful = Math.min(hp, expected);
		double penalty = (conserve ? 5 : 1.3) * mp / Math.max(1, affordable);
		return useful / (Math.max(500, time) + 250) / (1 + penalty);
	}

	/** Compare the same seconds spent on plain attacks. Below half MP only a rescue is worth it. */
	static boolean skillPays(double hit, double swing, double skill, double cast, double hp, int mp, boolean urgent)
	{
		if (hp <= hit) return false;
		double gain = Math.min(hp, skill) / Math.max(500, cast) * Math.max(500, swing) / Math.max(1, hit);
		return gain >= (urgent ? .95 : 1.05) && (urgent || mp >= 50);
	}

	static boolean safeCast(double chance, double arrival, int cast, int hp)
	{
		if (cast < 1100) return true;
		if (hp < 50 && cast > 1800) return false;
		return cast + 300 <= arrival || (chance >= 55 && hp >= 70);
	}

	static int healPriority(int hp, int attackers)
	{
		if (hp <= 33) return hp - 50;
		return hp - Math.min(18, 6 * attackers);
	}

	static Tactic local(int threats, int exposed, int weakest, int mana, int ranged, boolean tank)
	{
		if ((weakest < 45) || (exposed >= 3 && tank)) return Tactic.PROTECT;
		if (mana < 32) return Tactic.CONSERVE;
		if (ranged > 0 && exposed >= 2 && !tank) return Tactic.KITE;
		if (threats >= 2 && exposed > 0) return Tactic.INTERCEPT;
		return Tactic.FOCUS;
	}
}
