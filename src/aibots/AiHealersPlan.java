package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.AiHealersData.*;

import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.network.serverpackets.StopRotation;
import org.l2jmobius.gameserver.util.LocationUtil;

/**
 * When a companion uses the skills of the healers. The ordinary heals and Light of Revelation belong to AiBattle and AiBattleSkills.
 * Celestial Shield stays with a live healer: the first blow of its bearer ends it.
 */
final class AiHealersPlan
{
	/** Mana that stays for the heals. */
	private static final double RESERVE = .35;
	/** A shorter debuff is not worth a cast. */
	private static final int LASTING_S = 10;

	private AiHealersPlan() {}

	static AiBuffs.Cast rescue(AiBattle battle, Player p, long now)
	{
		AiBuffs.Cast life = life(battle, p, now);
		if (life != null || battle.view.lowest() < 45) return life;
		AiBuffs.Cast cure = cure(battle, p);
		if (cure != null) return cure;
		// The monsters around the healer himself.
		Skill thorns = usable(p, THORN, 0);
		return thorns != null && battle.view.attackers(p) > 0 && count(battle, p, thorns, now) >= 3 ? new AiBuffs.Cast(thorns, p) : null;
	}

	private static AiBuffs.Cast life(AiBattle battle, Player p, long now)
	{
		AiBattle.View view = battle.view;
		if (view.lowest() >= 80) return null;
		Skill miracle = usable(p, MIRACLE, 0);
		if (miracle != null && near(battle, p, miracle, m -> m.getCurrentHpPercent() < 45).size() >= 3) return new AiBuffs.Cast(miracle, p);
		Player worst = worst(battle, p, m -> true);
		if (worst == null) return null;
		int hp = worst.getCurrentHpPercent();
		Skill blessing = usable(p, BLESSING, 0);
		if (blessing != null && hp < 30 && !battle.ledger.healing(worst, now) && AiBattleSkills.canReach(p, worst, blessing)) return new AiBuffs.Cast(blessing, worst);
		Skill balance = usable(p, BALANCE, 0);
		if (balance != null && hp < 35)
		{
			List<Player> others = near(battle, p, balance, m -> m != worst);
			if (others.size() >= 2 && p.calculateDistance3D(worst) <= balance.getAffectRange()
				&& others.stream().mapToInt(Player::getCurrentHpPercent).average().orElse(0) >= 65) return new AiBuffs.Cast(balance, p);
		}
		Skill circlet = usable(p, CIRCLET, 0);
		if (circlet != null)
		{
			int hurt = near(battle, p, circlet, m -> m.getCurrentHpPercent() < 70).size(), foes = count(battle, p, circlet, now);
			if (foes >= 0 && (hurt >= 3 || hurt >= 2 && foes >= 2)) return new AiBuffs.Cast(circlet, p);
		}
		// Many heals are needed, and there is still time to grow stronger first.
		if (hp >= 25 && !p.isAffectedBySkill(ENLIGHT) && !p.isAffectedBySkill(DIVINE) && view.allies().stream().filter(m -> m.getCurrentHpPercent() < 50).count() >= 2)
			for (int id : new int[]{DIVINE, ENLIGHT})
			{
				Skill power = usable(p, id, 0);
				if (power != null) return new AiBuffs.Cast(power, p);
			}
		Skill blood = usable(p, BLOOD, 0);
		if (blood != null)
		{
			Player struck = worst(battle, p, m -> view.attackers(m) > 0 && m.getCurrentHpPercent() < 80 && !m.isAffectedBySkill(BLOOD) && AiBattleSkills.canReach(p, m, blood));
			if (struck != null) return new AiBuffs.Cast(blood, struck);
		}
		if (view.lowest() < 45) return null;
		Skill vitalize = usable(p, MASS_VITALIZE, 0);
		if (vitalize != null && near(battle, p, vitalize, m -> m.getCurrentHpPercent() < 73).size() >= 3) return new AiBuffs.Cast(vitalize, p);
		return wave(battle, p, now, 73, 0);
	}

	private static AiBuffs.Cast cure(AiBattle battle, Player p)
	{
		Skill field = usable(p, FIELD, 0);
		if (field != null)
		{
			List<Player> ill = near(battle, p, field, m -> ill(m, LASTING_S));
			if (ill.size() >= 3 && ill.stream().anyMatch(AiBattleSkills::held)) return new AiBuffs.Cast(field, p);
		}
		Skill purify = usable(p, MASS_PURIFY, 0);
		if (purify != null && near(battle, p, purify, AiHealersPlan::purified).size() >= 1) return new AiBuffs.Cast(purify, p);
		for (int id : new int[]{CLEANSE, LAPSE})
		{
			Skill cure = usable(p, id, 0);
			if (cure == null) continue;
			Player ill = worst(battle, p, m -> ill(m, id == LAPSE ? 2 * LASTING_S : LASTING_S) && AiBattleSkills.canReach(p, m, cure));
			if (ill != null) return new AiBuffs.Cast(cure, ill);
		}
		return null;
	}

	static AiBuffs.Cast choose(AiBattle battle, Player p, long now)
	{
		AiBattle.View view = battle.view;
		Monster focus = view.focus();
		if (view.lowest() < 75) return null;
		AiBuffs.Cast mana = mana(battle, p);
		if (mana != null) return mana;
		int left = (int) (p.getMaxMp() * RESERVE);
		if (focus == null || !AiTanks.awake(battle, focus, now)) return null;
		double life = focus.isRaid() ? Double.MAX_VALUE : battle.remaining(focus, now);
		Skill replenish = usable(p, REPLENISH, left);
		if (replenish != null && life >= 8000 && near(battle, p, replenish, m -> nuker(m) && m.getCurrentMpPercent() < 80).size() >= 2) return new AiBuffs.Cast(replenish, p);
		Skill stigma = usable(p, STIGMA, left);
		if (stigma != null && life >= 8000 && !focus.isAffectedBySkill(STIGMA) && AiBattleSkills.canReach(p, focus, stigma)
			&& view.allies().stream().filter(m -> !AiGroup.isSupport(m) && !AiGroup.isMystic(m) && !AiTactics.ranged(m)).count() >= 2) return new AiBuffs.Cast(stigma, focus);
		Skill vampire = usable(p, VAMPIRE, left);
		if (vampire != null && life >= 12000)
		{
			Player fighter = worst(battle, p, m -> !AiGroup.isSupport(m) && m.getCurrentHpPercent() < 90 && AiBattleSkills.canReach(p, m, vampire));
			if (fighter != null) return new AiBuffs.Cast(vampire, fighter);
		}
		return p.getCurrentMpPercent() >= 60 ? wave(battle, p, now, 90, left) : null;
	}

	/** The mana of the party, by the measures of AiMana. */
	private static AiBuffs.Cast mana(AiBattle battle, Player p)
	{
		int low = (int) (AiMana.RECHARGE_BELOW * 100);
		Predicate<Player> dry = m -> (AiGroup.isMystic(m) || AiBattleLine.bard(m)) && m.getCurrentMpPercent() < low;
		for (int id : new int[]{MASS_RECHARGE, INVOCATION})
		{
			Skill round = usable(p, id, 0);
			if (round != null && near(battle, p, round, dry).size() >= 2) return new AiBuffs.Cast(round, p);
		}
		Skill sacrifice = usable(p, SACRIFICE, 0);
		if (sacrifice != null && p.getCurrentHpPercent() >= 80 && p.getCurrentMpPercent() <= 55 && battle.view.attackers(p) == 0
			&& p.getCurrentHp() - sacrifice.getHpConsume() >= p.getMaxHp() * .5) return new AiBuffs.Cast(sacrifice, p);
		Skill gain = usable(p, GAIN, 0), recharge = usable(p, AiMana.RECHARGE, 0);
		if (gain == null || recharge == null || p.getCurrentMp() - AiBattleSkills.cost(gain) <= p.getMaxMp() * AiMana.RECHARGE_KEEP) return null;
		List<Player> allies = battle.view.allies();
		int whom = AiMana.rechargeTarget(AiMana.share(p.getCurrentMp(), p.getMaxMp()), false, allies.stream().map(m -> AiMana.mate(p, m)).toList());
		return whom >= 0 && !allies.get(whom).isAffectedBySkill(GAIN) && AiBattleSkills.canReach(p, allies.get(whom), gain) ? new AiBuffs.Cast(gain, allies.get(whom)) : null;
	}

	/** Two of the party and two monsters in front, and nothing there that sleeps or fights nobody. */
	private static AiBuffs.Cast wave(AiBattle battle, Player p, long now, int below, int left)
	{
		Skill wave = usable(p, WAVE, left);
		Monster focus = battle.view.focus();
		if (wave == null || focus == null || !AiTanks.awake(battle, focus, now) || p.calculateDistance3D(focus) > wave.getAffectRange()) return null;
		int was = p.getHeading();
		p.setHeading(LocationUtil.calculateHeadingFrom(p, focus));
		int foes = 0;
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, wave.getAffectRange() + 40))
		{
			if (m.isAlikeDead() || !AiHealers.ahead(p, m)) continue;
			if (!AiTanks.awake(battle, m, now)) foes = Integer.MIN_VALUE / 2;
			foes++;
		}
		if (foes >= 2 && near(battle, p, wave, m -> m.getCurrentHpPercent() < below && AiHealers.covered(p, m, wave)).size() >= 2)
		{
			p.broadcastPacket(new StopRotation(p.getObjectId(), p.getHeading(), 0));
			return new AiBuffs.Cast(wave, p);
		}
		p.setHeading(was);
		return null;
	}

	/** Between the fights: Salvation on the tank, while there is Holy Water for a few cures more. */
	static void rest(Player p)
	{
		Skill s = p.getKnownSkill(SALVATION);
		if (s == null || p.isInCombat() || !p.isInParty() || p.isInsideZone(ZoneId.PEACE) || AiBattle.coordinated(p) || !AiBattleSkills.ready(p)
			|| usable(p, SALVATION, (int) (p.getMaxMp() * RESERVE)) == null || p.getInventory().getInventoryItemCount(s.getItemConsumeId(), -1) < s.getItemConsumeCount() + 5) return;
		for (Player m : p.getParty().getMembers())
		{
			if (!AiGroup.isTank(m) || m.isAlikeDead() || m.isInCombat() || !AiBattleSkills.canReach(p, m, s)
				|| m.getEffectList().getBuffInfoByAbnormalType(AbnormalType.RESURRECTION_SPECIAL) != null
				|| m.getEffectList().getBuffInfoByAbnormalType(AbnormalType.PRESERVE_ABNORMAL) != null) continue;
			p.setTarget(m);
			p.useMagic(s, false, true);
			return;
		}
	}

	private static Skill usable(Player p, int id, int left)
	{
		Skill s = AiSpoiler.affordable(p, id, left);
		return s != null && p.getCurrentHp() > s.getHpConsume() && AiBuffs.hasReagents(p, s) ? s : null;
	}

	private static List<Player> near(AiBattle battle, Player p, Skill skill, Predicate<Player> which)
	{
		return battle.view.allies().stream().filter(m -> !m.isAlikeDead() && (m == p || p.isInParty() && m.getParty() == p.getParty())
			&& p.calculateDistance3D(m) <= skill.getAffectRange() && which.test(m)).toList();
	}

	private static Player worst(AiBattle battle, Player p, Predicate<Player> which)
	{
		return battle.view.allies().stream().filter(m -> !m.isAlikeDead() && (m == p || p.isInParty() && m.getParty() == p.getParty()) && which.test(m))
			.min(Comparator.comparingInt(Player::getCurrentHpPercent)).orElse(null);
	}

	/** Monsters under a skill around the healer, below zero when one of them sleeps or fights nobody. */
	private static int count(AiBattle battle, Player p, Skill skill, long now)
	{
		int close = 0;
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, skill.getAffectRange() + 40))
		{
			if (m.isAlikeDead()) continue;
			if (!AiTanks.awake(battle, m, now)) return -1;
			if (p.calculateDistance3D(m) <= skill.getAffectRange()) close++;
		}
		return close;
	}

	private static boolean ill(Player m, int seconds)
	{
		return m.getEffectList().getDebuffs().stream().anyMatch(on -> AiHealers.removable(on) && on.getTime() >= seconds);
	}

	/** What Mass Purify takes off at once. */
	private static boolean purified(Creature m)
	{
		return m.getEffectList().getDebuffs().stream().anyMatch(on -> AiHealers.removable(on) && on.getTime() >= 5 && switch (on.getSkill().getAbnormalType())
		{
			case PARALYZE, TURN_STONE, POISON, BLEEDING -> true;
			default -> false;
		});
	}

	private static boolean nuker(Player m)
	{
		return AiGroup.isMystic(m) && !AiGroup.isSupport(m);
	}
}
