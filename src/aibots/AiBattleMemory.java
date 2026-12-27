package org.l2jmobius.gameserver.aibots;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.enums.ShotType;
import org.l2jmobius.gameserver.mechanics.skill.Skill;

/** Per-character evidence from resolved effects, independent of the short-lived object ids of monsters. */
final class AiBattleMemory
{
	private static final Logger LOG = Logger.getLogger(AiBattleMemory.class.getName());
	private static final Path FILE = Path.of("data", "aibots", "battle-v1.tsv");
	private static final long EXPIRY = 21L * 24 * 3600_000;
	private static final int LIMIT = 32_768;
	private static final Map<Key, Evidence> HISTORY = new ConcurrentHashMap<>();
	private static final AtomicLong REVISION = new AtomicLong();
	private static long saved;

	private AiBattleMemory() {}

	// Keep upgraded skills, different weapons, Empower, shot charges and meaningful stat changes separate.
	record Key(int actor, int species, int skill, int rank, int level, int weapon, int power, int charges, int odds)
	{
		static Key of(Player p, Monster target, Skill skill, double base)
		{
			var weapon = p.getActiveWeaponItem();
			boolean magic = skill.isMagic();
			int power = (int)(10 * Math.log1p(magic ? p.getMAtk(null, skill) : p.getPAtk(null)));
			int charges = magic ? (p.isChargedShot(ShotType.BLESSED_SPIRITSHOTS) ? 2 :
				p.isChargedShot(ShotType.SPIRITSHOTS) ? 1 : 0) + (p.isAffectedBySkill(1059) ? 4 : 0) :
				p.isChargedShot(ShotType.SOULSHOTS) ? 1 : 0;
			return new Key(p.getObjectId(), target.getId(), skill.getId(), skill.getLevel(), p.getLevel(),
				weapon == null ? 0 : weapon.getId(), power, charges, (int) (base / 4));
		}

		String encode()
		{
			return actor + "\t" + species + "\t" + skill + "\t" + rank + "\t" + level + "\t" + weapon + "\t" + power + "\t" + charges + "\t" + odds;
		}
	}

	record Evidence(int tries, int landed, int misses, long at)
	{
		Evidence next(boolean success, long now)
		{
			// Age out old attempts. A changed target or setup must be able to earn a new estimate.
			int keep = (now - at > 3_600_000) ? 4 : tries >= 32 ? 2 : 1;
			return new Evidence((tries / keep) + 1, (landed / keep) + (success ? 1 : 0),
				success ? 0 : Math.min(32, (now - at > 120_000 ? 0 : misses) + 1), now);
		}

		double estimate(double base, long now)
		{
			if ((base <= 0) || (now - at > EXPIRY)) return base;
			// A few lucky casts must never override the game's cap or an immunity.
			if ((misses >= 5) && ((now - at) < Math.min(180_000L, (misses - 4) * 45_000L))) return 0;
			double weight = (now - at > 3_600_000) ? 0.25 : 1.0;
			return Math.min(base, ((8 * base) + (100 * landed * weight)) / (8 + (tries * weight)));
		}
	}

	static double chance(Key key, double base, long now)
	{
		Evidence e = HISTORY.get(key);
		return e == null ? base : e.estimate(base, now);
	}

	static void resolved(Key key, boolean success, long now)
	{
		if ((HISTORY.size() >= LIMIT) && !HISTORY.containsKey(key)) return;
		HISTORY.compute(key, (k, old) -> (old == null ? new Evidence(0, 0, 0, now) : old).next(success, now));
		REVISION.incrementAndGet();
	}

	static void init()
	{
		load(FILE);
		ThreadPool.scheduleAtFixedRate(AiBattleMemory::flush, 30_000, 30_000);
		Runtime.getRuntime().addShutdownHook(new Thread(AiBattleMemory::flush, "battle-save"));
	}

	static synchronized void load(Path source)
	{
		if (!Files.isRegularFile(source)) return;
		long now = System.currentTimeMillis();
		try (var rows = Files.lines(source))
		{
			rows.limit(LIMIT).forEach(line -> {
				try
				{
					String[] v = line.split("\t");
					if (v.length != 13) return;
					int[] n = new int[12];
					for (int i = 0; i < n.length; i++) n[i] = Integer.parseInt(v[i]);
					long at = Long.parseLong(v[12]);
					if ((at > now) || (now - at > EXPIRY) || (n[9] <= 0) || (n[9] > 32) || (n[10] < 0) ||
						(n[10] > n[9]) || (n[11] < 0) || (n[11] > 32)) return;
					HISTORY.put(new Key(n[0], n[1], n[2], n[3], n[4], n[5], n[6], n[7], n[8]), new Evidence(n[9], n[10], n[11], at));
				}
				catch (NumberFormatException ignored) { /* Ignore one damaged record. */ }
			});
		}
		catch (IOException | java.io.UncheckedIOException ex)
		{
			LOG.warning("Battle history unavailable: " + ex.getMessage());
		}
	}

	static synchronized void reset()
	{
		HISTORY.clear();
		REVISION.incrementAndGet();
		flush();
	}

	static synchronized void flush()
	{
		long revision = REVISION.get();
		if (revision == saved) return;
		long now = System.currentTimeMillis();
		HISTORY.entrySet().removeIf(e -> now - e.getValue().at() > EXPIRY);
		if (HISTORY.size() >= LIMIT)
		{
			HISTORY.entrySet().stream().sorted(Comparator.comparingLong(e -> e.getValue().at())).limit(LIMIT / 8)
				.toList().forEach(e -> HISTORY.remove(e.getKey(), e.getValue()));
		}
		Path tmp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
		try
		{
			try (BufferedWriter out = Files.newBufferedWriter(tmp))
			{
				for (var row : HISTORY.entrySet())
				{
					Evidence e = row.getValue();
					out.write(row.getKey().encode() + "\t" + e.tries + "\t" + e.landed + "\t" + e.misses + "\t" + e.at);
					out.newLine();
				}
			}
			try
			{
				Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			}
			catch (AtomicMoveNotSupportedException e)
			{
				Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
			}
			saved = revision;
		}
		catch (IOException ex)
		{
			LOG.warning("Battle history could not be saved: " + ex.getMessage());
		}
	}
}
