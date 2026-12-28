package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.geoengine.GeoEngine;

/** The drop falls where the bards fight, so they take it between two monsters. The healers and the buffers stay with the archers. */
final class AiBattleLoot
{
	/** How far a collector goes while monsters fight the party, and in a pause. */
	private static final int NEAR = 320, FAR = 700;
	private static final long TRIP_MS = 4000;

	private record Claim(Player by, long until) {}
	private static final Map<Item, Claim> CLAIMS = new ConcurrentHashMap<>();

	private AiBattleLoot() {}

	/** On the way to an item: nobody turns him back half-way. */
	static boolean busy(Player p, long now)
	{
		for (var e : CLAIMS.entrySet())
			if (e.getValue().by == p && e.getValue().until > now && e.getKey().isSpawned()) return true;
		return false;
	}

	/** The bards collect; without a living bard - the buffer and the healer. */
	static boolean collects(boolean bard, boolean support, boolean bardAlive)
	{
		return bard || (support && !bardAlive);
	}

	static void loot(Player p, long now)
	{
		CLAIMS.entrySet().removeIf(e -> e.getValue().until <= now || !e.getKey().isSpawned());
		final var group = p.getParty();
		if ((group == null) || !AiBotManager.getInstance().isBot(p) || !AiBattleSkills.ready(p) || p.isAttackingNow() || p.isMovementDisabled()
			|| AiBag.lowRoom(p) || !p.isInventoryUnder90(false)) return;
		List<Player> party = group.getMembers();
		final Player leader = group.getLeader();
		if ((leader == null) || (p.getParty() != group)) return;
		boolean bard = AiBattleLine.bard(p);
		if (!collects(bard, AiGroup.isSupport(p), party.stream().anyMatch(m -> AiBattleLine.bard(m) && !m.isAlikeDead()
			&& AiBotManager.getInstance().isBot(m) && m.calculateDistance3D(p) < 1500))) return;
		var battle = AiBattle.current(p);
		List<Monster> threats = List.of();
		if (battle != null && battle.live())
		{
			if (!battle.free(p, now) || battle.view.danger() || (!bard && (battle.view.attackers(p) > 0 || battle.view.lowest() < 90))) return;
			threats = battle.view.threats();
		}
		for (var e : CLAIMS.entrySet())
		{
			if (e.getValue().by != p) continue;
			if (p.calculateDistance2D(e.getKey()) <= 20) p.doPickupItem(e.getKey());
			else if (!p.isMoving()) p.getAI().setIntentionMoveTo(e.getKey());
			return;
		}
		// Never ahead of the tank and never near a monster that has not joined the fight yet.
		Player front = null;
		for (Player m : party) if (AiGroup.isTank(m) && !m.isAlikeDead() && m.calculateDistance3D(p) < 1500) front = m;
		if (front == null) front = leader;
		List<Monster> quiet = new ArrayList<>();
		for (Monster m : World.getVisibleObjectsInRange(p, Monster.class, FAR + 600))
			if (!m.isAlikeDead() && m.isAggressive() && !threats.contains(m)) quiet.add(m);
		final int reach = threats.isEmpty() ? FAR : NEAR;
		final var drops = World.getVisibleObjectsInRange(p, Item.class, reach);
		if (drops.isEmpty()) return;
		final AiBot bot = AiBotManager.getInstance().getBot(p.getName());
		final var ranks = AiStoreHunt.items(AiSpoilTrip.follows(bot, leader) ? leader : AiCrew.captain(bot));
		int bestRank = Integer.MAX_VALUE;
		int distance = reach;
		Item item = null;
		for (Item i : drops)
		{
			double d = p.calculateDistance2D(i);
			int rank = ranks.getOrDefault(i.getId(), Integer.MAX_VALUE);
			if (rank > bestRank || (rank == bestRank && d >= distance) || d >= reach || !i.isSpawned() || CLAIMS.containsKey(i) || AiPkDrop.of(i) != null || !AiPkDrop.free(i, p)
				|| !AiCursed.mayLoot(p, i) || front.calculateDistance2D(i) > FAR || near(i, p, quiet)
				|| !GeoEngine.getInstance().canMoveToTarget(p.getX(), p.getY(), p.getZ(), i.getX(), i.getY(), i.getZ(), p.getInstanceId())) continue;
			// Two bards share the drop: this one is left to the other when he is nearer and has nothing to fetch yet.
			boolean his = false;
			for (Player m : party)
				his |= bard && m != p && AiBattleLine.bard(m) && !m.isAlikeDead() && !m.isMovementDisabled() && AiBotManager.getInstance().isBot(m)
					&& m.calculateDistance2D(i) < d && !busy(m, now);
			if (his) continue;
			item = i;
			bestRank = rank;
			distance = (int)d;
		}
		if (item == null) return;
		CLAIMS.put(item, new Claim(p, now + TRIP_MS));
		if (distance > 20) p.getAI().setIntentionMoveTo(item);
		else p.doPickupItem(item);
	}

	/** A sleeping dog lies by this item or by the way to it. */
	private static boolean near(Item i, Player p, List<Monster> quiet)
	{
		for (Monster m : quiet)
			if (m.calculateDistance2D(i) < 450 || Math.hypot(m.getX() - (p.getX() + i.getX()) / 2.0, m.getY() - (p.getY() + i.getY()) / 2.0) < 450) return true;
		return false;
	}
}
