package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombinedChecks.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.network.Connection;
import org.l2jmobius.commons.network.buffer.WriteBuffer;
import org.l2jmobius.commons.network.pool.ResourcePool;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.ShortcutType;
import org.l2jmobius.gameserver.entity.actor.holders.player.Shortcut;
import org.l2jmobius.gameserver.network.GameClient;
import org.l2jmobius.gameserver.network.serverpackets.ServerPacket;
import org.l2jmobius.gameserver.network.serverpackets.ShortcutInit;
import org.l2jmobius.gameserver.network.serverpackets.ShortcutRegister;
import org.l2jmobius.gameserver.network.serverpackets.SkillList;

/** Capture the real book, login bar and in-session shortcut updates without a live socket. */
final class BookChecks extends GameClient
{
	private final LinkedBlockingQueue<ByteBuffer> queue = new LinkedBlockingQueue<>();
	private final ResourcePool pool = new ResourcePool();

	BookChecks()
	{
		super(new Connection<GameClient>(null, null, null, null)
		{
			@Override public boolean isOpen() { return true; }
			@Override public String getRemoteAddress() { return "127.0.0.1"; }
		});
	}

	@Override public void sendPacket(ServerPacket packet)
	{
		if (!(packet instanceof SkillList || packet instanceof ShortcutInit || packet instanceof ShortcutRegister)) return;
		WriteBuffer out = new WriteBuffer(pool, packet.getClass());
		try
		{
			if (packet instanceof SkillList book) book.writeImpl(this, out);
			if (packet instanceof ShortcutInit init) init.writeImpl(this, out);
			if (packet instanceof ShortcutRegister bar) bar.writeImpl(this, out);
			out.mark();
			queue.add(ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN));
		}
		finally { out.releaseResources(); }
	}

	static void verify(Player player, int from, int other, int to) throws Exception
	{
		var original = player.getClient();
		var client = new BookChecks();
		int level = player.getSkillLevel(to);
		try
		{
			for (Shortcut s : java.util.List.copyOf(player.getAllShortcuts())) player.deleteShortcut(s.getSlot(), s.getPage());
			player.registerShortcut(new Shortcut(3, 0, ShortcutType.SKILL, from, 1));
			player.registerShortcut(new Shortcut(8, 4, ShortcutType.SKILL, other, 1));
			player.setClient(client);
			player.sendSkillList();
			// arena.py --logs preserves these synthetic packets for the native client's replay test.
			Path fixture = Files.createDirectories(Path.of("log", "skills-" + to));
			Map<Integer, Integer> book = new HashMap<>();
			Map<Integer, Integer> bar = new HashMap<>();
			long deadline = System.currentTimeMillis() + 4000;
			while ((book.isEmpty() || bar.size() < 2) && System.currentTimeMillis() < deadline)
			{
				ByteBuffer data = client.queue.poll(1, TimeUnit.SECONDS);
				check(data != null, "missing book or shortcut packet");
				int kind = data.get() & 255;
				if (kind == 0x58)
				{
					Files.write(fixture.resolve("book.bin"), data.array());
					for (int n = data.getInt(); n > 0; n--)
					{
						data.getInt();
						int rank = data.getInt();
						book.put(data.getInt(), rank);
						data.get();
					}
				}
				else
				{
					check(kind == 0x44, "unexpected packet");
					int slot = readSlot(data, bar, level);
					Files.write(fixture.resolve("slot-" + slot + ".bin"), data.array());
				}
			}
			check(book.getOrDefault(to, -1) == level && !book.containsKey(from) && !book.containsKey(other), "skill book " + to);
			check(bar.equals(Map.of(3, to, 56, to)), "rank-up shortcuts " + bar);
			client.sendPacket(new ShortcutInit(player));
			ByteBuffer init = client.queue.poll(1, TimeUnit.SECONDS);
			check(init != null && init.get() == 0x45 && init.getInt() == 2, "login shortcut count");
			Files.write(fixture.resolve("login.bin"), init.array());
			bar.clear();
			for (int i = 0; i < 2; i++) readSlot(init, bar, level);
			check(bar.equals(Map.of(3, to, 56, to)) && !init.hasRemaining(), "login shortcuts " + bar);
			check(player.getShortcut(3, 0).getId() == from && player.getShortcut(8, 4).getId() == other, "stored layout changed");
			System.out.println("COMBINED book and packets " + from + " + " + other + " -> " + to + "/" + level);
		}
		finally { player.setClient(original); }
	}

	private static int readSlot(ByteBuffer in, Map<Integer, Integer> bar, int level)
	{
		check(in.getInt() == ShortcutType.SKILL.ordinal(), "button type");
		int slot = in.getInt();
		bar.put(slot, in.getInt());
		check(in.getInt() == level && in.get() == 0 && in.getInt() == 1, "button rank");
		return slot;
	}
}
