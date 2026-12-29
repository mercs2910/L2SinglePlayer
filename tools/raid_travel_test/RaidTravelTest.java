package org.l2jmobius.gameserver.aibots;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.regex.Pattern;

import org.l2jmobius.gameserver.config.GeoEngineConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.geoengine.GeoEngine;

/** Real terrain under every stock spawn. Empty temporary datapack, no dynamic doors, fences or zone permissions. */
public class RaidTravelTest
{
	public static void main(String[] args) throws Exception
	{
		if (!RaidTravelTest.class.desiredAssertionStatus())
		{
			throw new IllegalStateException("Run with -ea (tools/raid_travel_test/run.py)");
		}
		ServerConfig.DATAPACK_ROOT = new File(".");
		GeoEngineConfig.load();
		GeoEngineConfig.GEODATA_PATH = Path.of(args[0]);
		final GeoEngine geo = GeoEngine.getInstance();
		// Half a tile outside the world is inside the geo index but always unloaded.
		final int outside = World.WORLD_X_MIN - (World.TILE_SIZE / 2);
		assert !geo.hasGeo(outside, 0);
		assert AiRaidTravel.landing(outside, 0, 0, p -> true) == null : "Missing geodata must reject the teleport";

		final var ids = new HashSet<Integer>();
		final var declined = new ArrayList<Integer>();
		boolean retried = false;
		final var row = Pattern.compile("^\\((\\d+),(-?\\d+),(-?\\d+),(-?\\d+),");
		for (String line : Files.readAllLines(Path.of(args[1])))
		{
			if (!line.startsWith("("))
			{
				continue; // Includes commented-out quest and instance spawns.
			}
			final var fields = row.matcher(line);
			if (!fields.find())
			{
				throw new AssertionError("Unexpected spawn format: " + line);
			}
			final int id = Integer.parseInt(fields.group(1));
			final int x = Integer.parseInt(fields.group(2));
			final int y = Integer.parseInt(fields.group(3));
			final int z = Integer.parseInt(fields.group(4));
			if (!ids.add(id))
			{
				throw new AssertionError("Duplicate spawn " + id);
			}
			final Location to = AiRaidTravel.landing(x, y, z, p -> true);
			if (to == null)
			{
				declined.add(id);
				continue;
			}
			final int tx = to.getX();
			final int ty = to.getY();
			final int tz = to.getZ();
			final double distance = Math.hypot(tx - x, ty - y);
			assert (distance >= 800) && (distance <= 1250) : id + " at distance " + distance;
			assert geo.hasGeo(x, y) && geo.hasGeo(tx, ty) : id + " missing terrain";
			assert geo.getHeight(tx, ty, tz) == tz : id + " off the ground";
			assert AiMove.walkStraight(geo, tx, ty, tz, x, y, z, 0) : id + " cannot reach boss";
			assert AiMove.walkStraight(geo, x, y, z, tx, ty, tz, 0) : id + " cannot return";
			assert AiRaidTravel.landing(x, y, z, p -> false) == null : id + " bypassed occupied ground";
			if (!retried)
			{
				final Location other = AiRaidTravel.landing(x, y, z, p -> p.getX() != tx || p.getY() != ty);
				if (other != null)
				{
					assert (other.getX() != tx) || (other.getY() != ty) : "Ignored a blocked first choice";
					retried = true;
				}
			}
		}
		assert ids.size() == 196 : "Check stock spawn coverage: " + ids.size();
		assert retried : "No alternative landing when the first point is occupied";
		System.out.println("Landing points: " + (ids.size() - declined.size()) + "/" + ids.size() + ", refused: " + declined);
		// The stock terrain includes enclosed rooms. Failing closed there is preferable to spawning on the boss.
		assert declined.size() * 20 <= ids.size() : "Fewer than 95% of stock spawns have a walkable landing";
		System.out.println("RAID TRAVEL TEST ALL OK");
	}
}
