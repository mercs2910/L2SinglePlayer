package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.l2jmobius.gameserver.entity.actor.Player;

/** Private hunting goals of one artisan leader. Ordinary hunters and player-led trips keep their own route. */
final class AiArtisanRoute
{
	private record Source(int scroll, int lastLevel, AiData.FarmMob mob) {}

	private Map<Integer, Integer> _wanted = Map.of();
	private AiFarm.Target _target;
	private int _level, _cap;
	private boolean _spoil;
	private long _checkAt, _started, _retryAt;
	private int _pausedZone;

	AiFarm.Target choose(Player lead, int level, int cap, IntSupplier work, Supplier<Set<Integer>> excluded, long adena, long now)
	{
		final var party = lead.getParty();
		if ((level < 6) || (party == null) || !party.isLeader(lead))
		{
			return null;
		}
		final var wanted = AiStoreHunt.items(lead);
		if (wanted.isEmpty())
		{
			_target = null;
			_wanted = Map.of();
			return null;
		}
		final boolean spoil = party.getMembers().stream().anyMatch(p -> p.isOnline() && !p.isAlikeDead()
			&& (p.getInstanceId() == lead.getInstanceId()) && AiSpoiler.is(p)
			&& (p.getKnownSkill(AiFarm.SPOIL_SKILL) != null) && (p.getKnownSkill(42) != null));
		if ((now < _checkAt) && (level == _level) && (cap == _cap) && (spoil == _spoil) && wanted.equals(_wanted)
			&& ((_target == null) || !excluded.get().contains(_target.zone().id())))
		{
			return _target;
		}
		final Set<Integer> blocked = new HashSet<>(excluded.get());
		if ((_target != null) && (now - _started >= 12 * 60_000L))
		{
			// A rare drop or a crowded spawn must not pin the group indefinitely.
			_pausedZone = _target.zone().id();
			_retryAt = now + 4 * 60_000L;
		}
		if (now < _retryAt)
		{
			blocked.add(_pausedZone);
		}
		_level = level;
		_cap = cap;
		_spoil = spoil;
		_wanted = wanted;
		_checkAt = now + 30_000;
		final AiFarm.Target next = select(wanted.keySet(), level, cap, spoil,
			AiFarm.huntCut(work.getAsInt(), lead.getX(), lead.getY(), lead.getZ(), adena, blocked));
		if ((next != null) && (_target != null) && (next.zone().id() == _target.zone().id())
			&& next.mobs().equals(_target.mobs()) && Arrays.deepEquals(next.zone().spots(), _target.zone().spots()))
		{
			return _target;
		}
		if ((next == null) || (_target == null) || (next.zone().id() != _target.zone().id()))
		{
			_started = now;
		}
		_target = next;
		return next;
	}

	/** A scroll whose last source will soon be outgrown goes first. Prefer dense spawns at equal urgency.
	 * Do not limit the search by craft rank. The smith can keep a scroll until the next profession. */
	static AiFarm.Target select(Set<Integer> missing, int level, int cap, boolean spoil, Predicate<AiData.Zone> reachable)
	{
		final var choices = new ArrayList<Source>();
		for (int scroll : missing)
		{
			final var rows = AiData.getFarmMobs(scroll);
			final int last = rows.stream().mapToInt(AiData.FarmMob::level).max().orElse(0);
			for (var mob : rows)
			{
				if ((mob.level() > cap) || !AiFarm.fits(mob.level(), level) || (mob.spoil() && !spoil)
					|| (mob.chance() <= 0) || (mob.count() <= 0))
				{
					continue;
				}
				choices.add(new Source(scroll, last, mob));
			}
		}
		choices.sort(Comparator.comparingInt(Source::lastLevel)
			.thenComparingDouble(row -> -AiFarm.score(row.mob(), level))
			.thenComparingInt(Source::scroll).thenComparingInt(row -> row.mob().zoneId()));
		for (Source source : choices)
		{
			final var zone = AiData.getZone(source.mob().zoneId());
			if ((zone == null) || (zone.lvlMedian() < AiHunt.zoneFloor(level)) || !reachable.test(zone))
			{
				continue;
			}
			final Set<Integer> targets = new HashSet<>();
			for (Source other : choices)
			{
				if (other.mob().zoneId() == zone.id())
				{
					targets.add(other.mob().npcId());
				}
			}
			return new AiFarm.Target(camp(zone, source.mob().npcId()), Set.copyOf(targets));
		}
		return null;
	}

	// A zone may span several camps. Approaching its nearest generic spot can leave the
	// party killing unrelated monsters forever (e.g. Giant Toad instead of Goblin Scout).
	private static AiData.Zone camp(AiData.Zone zone, int npc)
	{
		final int[][] spots = Arrays.stream(AiKb.spawnsOf(npc))
			.filter(s -> zone.near(s[0], s[1], s[2], AiRoutes.IN_SPOT))
			.toArray(int[][]::new);
		if (spots.length == 0)
		{
			return zone; // The KB keeps only the first 24 individual spawns of a species.
		}
		return new AiData.Zone(zone.id(), zone.name(), zone.x(), zone.y(), zone.z(), zone.radius(), zone.lvlMin(),
			zone.lvlMax(), zone.lvlMedian(), zone.aggroShare(), zone.expPerKill(), zone.region(), spots);
	}
}
