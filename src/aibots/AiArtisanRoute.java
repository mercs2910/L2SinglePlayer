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
	private static final int URGENT_BOOK = 0, STORE = 1, BOOK = 2;
	private record Source(int item, int priority, int rank, AiData.FarmMob mob) {}

	private Map<Integer, Integer> _wanted = Map.of();
	private Map<Integer, Integer> _materials = Map.of();
	private AiFarm.Target _target;
	private int _level, _cap;
	private boolean _spoil;
	private boolean _earning;
	private long _checkAt, _started, _retryAt;
	private int _pausedZone;

	/** A second teleport can spend the whole remaining purse. Earn a reserve locally first.
	 * Keep the low-level resource window open and do not oscillate on every small drop. */
	static boolean earnFirst(boolean earning, int level, long adena)
	{
		return (level >= 12) && (level < 40) && (adena < (earning ? 2500 : 1100));
	}

	/** Do not keep sending a broke worker across the continent on foot after death. */
	static boolean recoverLocally(boolean earning, int tier, long adena, boolean separated)
	{
		return (tier == 1) && separated && (adena < (earning ? 3500 : 1100));
	}

	// With a severe death penalty a penniless apprentice cannot even earn a fare alone.
	static boolean needsEscort(int tier, int penalty, int cash)
	{
		return (tier == 1) && (penalty >= 3) && (cash < 9000);
	}

	static boolean injured(Player p)
	{
		return (p.getPlayerClass().level() == 1) && ((p.getLevel() < 20) || (p.getDeathPenaltyBuffLevel() >= 3));
	}

	static boolean needsRecovery(Player p)
	{
		final var party = p.getParty();
		final Player leader = party == null ? null : party.getLeader();
		return injured(p) || ((p.getPlayerClass().level() == 1) && (leader != null)
			&& (leader.getLevel() - p.getLevel() > AiGroup.BAND_MYSTIC));
	}

	static boolean needsRest(int tier, int penalty, double hp)
	{
		return (tier == 1) && (penalty >= 3) && (hp < 0.80);
	}

	static boolean canPayClass(int cash, int fee)
	{
		return ((long) cash - fee) >= 4000 + AiJourney.RESERVE;
	}

	static int recoveryLevel(int level, int work, long adena, int penalty, int failures)
	{
		if ((level < 10) || ((penalty < 2) && (failures < 2) && (adena >= 1100)))
		{
			return work;
		}
		final int easier = ((penalty >= 3) || (failures >= 2)) ? 6 : 4;
		return Math.min(work, Math.max(1, level - easier));
	}

	static boolean recoveryCamp(AiData.Zone camp, int level, boolean critical)
	{
		// A penniless apprentice with several death penalties cannot fight groups.
		// Avoid aggressive camps and the high-level outliers, even near a gatekeeper.
		if (critical)
		{
			return (camp.lvlMax() <= level - 4) && (camp.aggroShare() <= 0.2);
		}
		return (camp.lvlMedian() <= level - 2) && (camp.lvlMax() <= level + 1);
	}

	// The party cap starts at the most experienced member plus group bonuses.
	// A level 22 collector with a level 24 companion was sent against level 27
	// suppliers, surrounded by level 30-34 orcs, even with no shots for the new weapon.
	static int recipeCap(int cap, int leader, boolean equipped, boolean recovering)
	{
		if ((leader < 20) || (leader >= 40))
		{
			return cap;
		}
		return Math.min(cap, leader + (recovering ? 0 : equipped ? 3 : 1));
	}

	private static int recipeCap(Player lead, int cap)
	{
		final int level = lead.getLevel();
		if ((level < 20) || (level >= 40))
		{
			return cap;
		}
		final int grade = AiSocial.weaponGrade(lead);
		final boolean equipped = (grade >= AiBrain.gradeForLevel(level)) && (AiHunt.gearLag(lead) == 0)
			&& (lead.getInventory().getInventoryItemCount(AiBrain.shotFor(AiSocial.profile(lead), grade), -1) > 0);
		final AiBot bot = AiBotManager.getInstance().getBot(lead.getName());
		final boolean recovering = (lead.getDeathPenaltyBuffLevel() > 0)
			|| ((bot != null) && (bot.getHunt().recentDeaths() > 0));
		return recipeCap(cap, level, equipped, recovering);
	}

	AiFarm.Target choose(Player lead, int level, int cap, IntSupplier work, Supplier<Set<Integer>> excluded, long adena, long now)
	{
		final var party = lead.getParty();
		if ((level < 6) || (party == null) || !party.isLeader(lead))
		{
			return null;
		}
		final var wanted = AiStoreHunt.items(lead);
		final var worker = AiBotManager.getInstance().getBot(lead.getName());
		final var materials = AiStoreHunt.items(AiArtisans.owner(worker));
		_earning = earnFirst(_earning, level, lead.getAdena());
		if ((wanted.isEmpty() && materials.isEmpty()) || _earning || party.getMembers().stream().anyMatch(AiArtisanRoute::needsRecovery))
		{
			_target = null;
			_wanted = Map.of();
			_materials = Map.of();
			return null;
		}
		cap = recipeCap(lead, cap);
		if ((level >= 20) && (level < 40))
		{
			final int weakest = party.getMembers().stream().filter(p -> p.isOnline() && !p.isAlikeDead())
				.mapToInt(Player::getLevel).min().orElse(level);
			cap = Math.min(cap, weakest + 3);
		}
		final boolean spoil = party.getMembers().stream().anyMatch(p -> p.isOnline() && !p.isAlikeDead()
			&& (p.getInstanceId() == lead.getInstanceId()) && AiSpoiler.is(p)
			&& (p.getKnownSkill(AiFarm.SPOIL_SKILL) != null) && (p.getKnownSkill(42) != null));
		// Travelling changes the route score at every gatekeeper. A party was repeatedly
		// turning around mid-journey. A new scroll, a lower cap or a blocked camp still wins.
		if (keepPlan(_target != null, now - _started, now < _checkAt, level == _level, _cap, cap)
			&& (spoil == _spoil) && wanted.equals(_wanted) && materials.equals(_materials)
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
		_materials = materials;
		_checkAt = now + 30_000;
		final AiFarm.Target next = select(wanted.keySet(), materials, level, cap, spoil,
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

	static boolean keepPlan(boolean travelling, long elapsed, boolean recent, boolean sameLevel, int previousCap, int cap)
	{
		return sameLevel && ((recent && (previousCap == cap)) || (travelling && (elapsed < 240_000L) && (cap >= previousCap)));
	}

	/** A scroll whose last source will soon be outgrown goes first. Prefer dense spawns at equal urgency.
	 * Do not limit the search by craft rank. The smith can keep a scroll until the next profession. */
	static AiFarm.Target select(Set<Integer> missing, int level, int cap, boolean spoil, Predicate<AiData.Zone> reachable)
	{
		return select(missing, Map.of(), level, cap, spoil, reachable);
	}

	/** Before the second profession finish the early recipe book. Later give the captain's queue
	 * priority over scrolls that will still have a usable source in three levels. */
	static AiFarm.Target select(Set<Integer> missing, Map<Integer, Integer> materials, int level, int cap, boolean spoil,
		Predicate<AiData.Zone> reachable)
	{
		final var choices = new ArrayList<Source>();
		final var items = new HashSet<>(missing);
		items.addAll(materials.keySet());
		for (int item : items)
		{
			final boolean book = missing.contains(item);
			if (!book && (!AiClanStock.pooled(item) || AiBag.expensive(item)))
			{
				continue;
			}
			final var rows = AiData.getFarmMobs(item);
			final int last = rows.stream().filter(m -> (!m.spoil() || spoil) && (m.chance() > 0) && (m.count() > 0))
				.mapToInt(AiData.FarmMob::level).max().orElse(0);
			final boolean urgent = book && ((level < 40) || !AiFarm.fits(last, level + 3));
			final int priority = urgent ? URGENT_BOOK : materials.containsKey(item) ? STORE : BOOK;
			final int rank = priority == STORE ? materials.get(item) : last;
			for (var mob : rows)
			{
				if ((mob.level() > cap) || !AiFarm.fits(mob.level(), level) || (mob.spoil() && !spoil)
					|| (mob.chance() <= 0) || (mob.count() <= 0))
				{
					continue;
				}
				choices.add(new Source(item, priority, rank, mob));
			}
		}
		choices.sort(Comparator.comparingInt(Source::priority).thenComparingInt(Source::rank)
			.thenComparingDouble(row -> -AiFarm.score(row.mob(), level))
			.thenComparingInt(Source::item).thenComparingInt(row -> row.mob().zoneId()));
		for (Source source : choices)
		{
			final var zone = AiData.getZone(source.mob().zoneId());
			if ((zone == null) || (zone.lvlMedian() < AiHunt.zoneFloor(level))
				|| ((level >= 20) && (level < 40) && (zone.lvlMax() > cap + 1)) || !reachable.test(zone))
			{
				continue;
			}
			final Set<Integer> targets = new HashSet<>();
			for (Source other : choices)
			{
				if ((other.mob().zoneId() == zone.id()) && (source.priority() == STORE
					? ((other.priority() == STORE) && (other.rank() == source.rank())) : (other.priority() != STORE)))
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
