import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.StandardProtocolFamily;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import javax.sound.sampled.SourceDataLine;

/** One local subtitle per audible line. The game filters speakers against the current party. */
final class PartySubtitles implements AutoCloseable
{
	private static final InetSocketAddress CLIENT = new InetSocketAddress("127.0.0.1", 48837);
	private static final AtomicLong LAST_ID = new AtomicLong();
	private static final int MAX_BYTES = 4096;

	private final VoiceNet.Line _line;
	private DatagramChannel _channel;
	private boolean _started;
	private long _id;

	PartySubtitles(VoiceNet.Line line)
	{
		_line = line;
	}

	// A whole sentence can block in write() until almost finished. Notify after
	// the first short buffer reaches the device, even on the resampled path.
	void write(SourceDataLine sound, byte[] data, int length, BooleanSupplier live)
	{
		for (int at = 0; (at < length) && live.getAsBoolean();)
		{
			final int written = sound.write(data, at, Math.min(length - at, 960));
			if (written <= 0)
			{
				return;
			}
			if (!_started)
			{
				_started = true;
				start();
			}
			at += written;
		}
	}

	private static String clean(String text)
	{
		return text.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').strip();
	}

	private void start()
	{
		final String name = clean(_line.speaker());
		final String text = clean(_line.text());
		if (name.isEmpty() || text.isEmpty())
		{
			return;
		}
		_id = LAST_ID.updateAndGet(last -> Math.max(last + 1, _line.id()));
		final byte[] prefix = ("ADEN1\tS\t" + _id + "\t" + name + "\t").getBytes(StandardCharsets.UTF_8);
		if (prefix.length > MAX_BYTES - 4)
		{
			return;
		}
		final ByteBuffer packet = ByteBuffer.allocate(MAX_BYTES).put(prefix);
		// Overflow stops on a complete UTF-8 code point.
		StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(text), packet, true);
		try
		{
			_channel = DatagramChannel.open(StandardProtocolFamily.INET);
			_channel.configureBlocking(false);
			if (_channel.send(packet.flip(), CLIENT) == 0)
			{
				_id = 0;
			}
		}
		catch (IOException | SecurityException ignored)
		{
			// Subtitles are optional. Never retry or interrupt the audio thread.
			_id = 0;
		}
	}

	@Override
	public void close()
	{
		if (_channel == null)
		{
			return;
		}
		try (DatagramChannel channel = _channel)
		{
			_channel = null;
			if (_id != 0)
			{
				channel.send(StandardCharsets.UTF_8.encode("ADEN1\tE\t" + _id), CLIENT);
			}
		}
		catch (IOException | SecurityException ignored)
		{
			// The game also expires a subtitle if its end packet is lost.
		}
	}
}
