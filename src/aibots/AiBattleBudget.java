package org.l2jmobius.gameserver.aibots;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.logging.Logger;

/** One UTC-day allowance for the whole installation. Only the advisor thread accesses the file. */
final class AiBattleBudget
{
	private static final Logger LOG = Logger.getLogger(AiBattleBudget.class.getName());
	static final long DAY = 1_000_000; // integer millionths of a US dollar
	// The bounded, fixed-format state costs well below this. An ambiguous timeout keeps the whole reservation.
	static final long HOLD = 1000;
	private final Path file;
	private volatile boolean failed;

	AiBattleBudget(Path path)
	{
		file = path;
	}

	record Reservation(LocalDate day, long amount) {}

	Reservation reserve() throws IOException
	{
		return reserve(LocalDate.now(ZoneOffset.UTC));
	}

	Reservation reserve(LocalDate today) throws IOException
	{
		return update(today, HOLD, true) ? new Reservation(today, HOLD) : null;
	}

	void settle(Reservation booking, double cost) throws IOException
	{
		if (cost < 0 || !Double.isFinite(cost)) return;
		long charged = (long)Math.ceil(cost * DAY);
		if (charged > booking.amount)
		{
			// A price or billing change: stop paid requests until reviewed, even on restart today.
			failed = true;
			update(booking.day, DAY, false);
			LOG.warning("Jev: unexpected price. Staying local.");
			return;
		}
		update(booking.day, charged - booking.amount, false);
	}

	private boolean update(LocalDate day, long delta, boolean reserve) throws IOException
	{
		if (reserve && failed) return false;
		Path dir = file.toAbsolutePath().getParent();
		Files.createDirectories(dir);
		try (var channel = FileChannel.open(file.resolveSibling(file.getFileName() + ".lock"),
			StandardOpenOption.WRITE, StandardOpenOption.CREATE); var lock = channel.lock())
		{
			long spent = 0;
			if (Files.exists(file))
			{
				if (Files.size(file) > 96) throw new IOException("Budget file too long");
				String[] fields = Files.readString(file).strip().split("\\s+");
				if (fields.length != 2) throw new IOException("Invalid budget");
				LocalDate recorded = LocalDate.parse(fields[0]);
				if (recorded.isAfter(day)) return false;
				if (day.equals(recorded)) spent = Long.parseLong(fields[1]);
			}
			if (spent < 0 || spent > DAY || spent + delta < 0) throw new IOException("Invalid spend");
			if (reserve && spent + delta > DAY) return false;
			long total = Math.min(DAY, spent + delta);
			Path tmp = Files.createTempFile(dir, "jev-", ".tmp");
			try
			{
				try (var out = FileChannel.open(tmp, StandardOpenOption.WRITE))
				{
					var encoded = ByteBuffer.wrap((day + " " + total + "\n").getBytes(StandardCharsets.US_ASCII));
					while (encoded.hasRemaining()) out.write(encoded);
					out.force(true);
				}
				Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			}
			finally { Files.deleteIfExists(tmp); }
			return true;
		}
		catch (RuntimeException e) { throw new IOException("Budget unavailable", e); }
	}
}
