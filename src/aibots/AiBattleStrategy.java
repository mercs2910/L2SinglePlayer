package org.l2jmobius.gameserver.aibots;

import org.l2jmobius.gameserver.aibots.AiBattleJev.State;
import org.l2jmobius.gameserver.aibots.AiBattleRules.Tactic;

/** Debounce important changes and discard stale suggestions when the encounter changes. */
final class AiBattleStrategy
{
	private State last, question, worst, review;
	private long nextAsk, expires, reviewUntil;
	private int biggest;
	private Tactic accepted;

	static boolean applicable(State before, State current)
	{
		return before != null && before.size() == current.size() && before.tank() == current.tank()
			&& before.ranged() == current.ranged() && before.enemies() == current.enemies()
			&& before.loose() == current.loose() && before.vulnerable() == current.vulnerable() && before.concentrated() == current.concentrated()
			&& before.onTank() == current.onTank() && Math.abs(before.tankHp() - current.tankHp()) <= 20
			&& Math.abs(before.damageMana() - current.damageMana()) <= 10
			&& before.resisted() == current.resisted() && Math.abs(before.hp() - current.hp()) <= 10
			&& Math.abs(before.mana() - current.mana()) <= 10 && (current.closing() == 0) == (before.closing() == 0);
	}

	static Tactic safe(Tactic hint, State state, Tactic local)
	{
		if (hint == null || state.hp() < 45 || state.mana() < 25) return local;
		if (hint == Tactic.KITE && (state.ranged() == 0 || state.loose() < 2)) return local;
		if (hint == Tactic.FOCUS && state.vulnerable() >= 3) return local;
		if (hint == Tactic.CONSERVE && state.mana() > 60 && state.damageMana() > 50 && state.resisted() < 2) return local;
		return hint;
	}

	Tactic tactic(AiBattleJev model, State state, Tactic local, long now)
	{
		boolean event = last == null || state.enemies() > last.enemies() || state.size() < last.size()
			|| (state.hp() <= 50 && last.hp() > 50) || (state.resisted() >= 2 && last.resisted() < 2)
			|| (state.mana() <= 30 && last.mana() > 30) || (state.damageMana() <= 50 && last.damageMana() > 50);
		if (worst == null || state.hp() + state.mana() - 10 * state.loose() < worst.hp() + worst.mana() - 10 * worst.loose()) worst = state;
		biggest = Math.max(biggest, state.size());
		last = state;
		if (event && state.enemies() >= 2 && now >= nextAsk && AiBattleJev.options(state).size() > 1)
		{
			question = state;
			expires = now + 4500;
			if (model.ask(state, now)) nextAsk = now + 12_000;
		}
		Tactic hint = now < expires && applicable(question, state) ? model.lookup(question, now) : null;
		if (hint == null && review != null && now < reviewUntil && review.size() == state.size() &&
			review.ranged() == state.ranged() && review.tank() == state.tank() && state.enemies() >= 2
			&& Math.abs(review.enemies() - state.enemies()) <= 1) hint = model.lookup(review, now);
		if (hint != null && !AiBattleJev.options(state).contains(hint)) hint = null;
		Tactic decision = safe(hint, state, local);
		if (decision == hint && hint != accepted)
		{
			java.util.logging.Logger.getLogger(AiBattleJev.class.getName()).fine("Jev accepted=" + hint + " local=" + local);
		}
		accepted = decision == hint ? hint : null;
		return decision;
	}

	/** Only a current answer of the model, not the local rule. */
	boolean advised(Tactic tactic)
	{
		return accepted == tactic;
	}

	void finish(AiBattleJev model, AiBattleLedger ledger, long now)
	{
		if (worst != null && (worst.hp() <= 45 || ledger.resisted.get() >= 3 || biggest > last.size()))
		{
			review = new State(biggest, worst.enemies(), worst.loose(), worst.vulnerable(), worst.hp(), worst.mana(),
				worst.ranged(), worst.controllers(), worst.tank(), worst.closing(), ledger.resisted.get(), biggest - last.size(), true, worst.concentrated(),
				worst.onTank(), worst.tankHp(), worst.damageMana());
			reviewUntil = now + 45_000;
			if (AiBattleJev.options(review).size() > 1) model.ask(review, now);
		}
		last = question = worst = null;
		accepted = null;
		biggest = 0;
	}
}
