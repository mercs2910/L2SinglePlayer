package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.handler.CommunityBoardHandler;

/** run.py --transfers. Real LVCrew packets, temporary players and private MariaDB only. */
final class QuickTransferChecks
{
	private static final Pattern TOKEN = Pattern.compile("\"token\"\\s*:\\s*(\\d+)");
	private static final int POTION = 1539;
	private static final int BOW = 283;
	private static int serial;

	@SuppressWarnings("unchecked")
	private static Map<String, Object> call(Player player, String command, boolean ok)
	{
		final var client = (CombatArena) player.getClient();
		client.response = null;
		final var handler = CommunityBoardHandler.getInstance().getHandler("_bbscrew");
		if (handler == null)
		{
			AiCrew.click(player, "desk fast " + command);
		}
		else
		{
			check(handler.onCommand("_bbscrew desk fast " + command, player), "desk bypass");
		}
		check(client.response != null, "no response for " + command);
		final var response = (Map<String, Object>) AiData.get(AiData.parseJson(client.response), "fast");
		check(response != null && Boolean.valueOf(!ok).equals(response.get("error")), command + " -> " + client.response);
		check(Boolean.valueOf(!command.startsWith("peek ")).equals(response.get("done")), "incorrect phase");
		return response;
	}

	private static String view(Player from, Item item, String action, String to, int n, int pin)
	{
		final String source = from == captain ? "0" : from.getName();
		final Map<String, Object> preview = call(captain, "peek " + (++serial) + " " + source + " " + item.getObjectId(), true);
		check(source.equals(preview.get("source")) && ((Number) preview.get("object")).intValue() == item.getObjectId(), "bound source");
		check(((Number) preview.get("count")).intValue() == item.getCount(), "quantity");
		if (from == captain)
		{
			check(((List<?>) preview.get("people")).size() == 2, "both companions");
		}
		final var token = TOKEN.matcher(((CombatArena) captain.getClient()).response);
		check(token.find(), "missing token");
		return action + " " + serial + " " + token.group(1) + " " + to + " " + n + " " + pin;
	}

	private static void sample(String name) throws Exception
	{
		final String samples = System.getProperty("probe.samples", "");
		if (!samples.isEmpty())
		{
			Files.writeString(Path.of(samples, name + ".json"), ((CombatArena) captain.getClient()).response);
		}
	}

	private static void position()
	{
		smith.setXYZ(captain.getX() + 50, captain.getY(), captain.getZ());
		archer.setXYZ(captain.getX() + 70, captain.getY(), captain.getZ());
	}

	private static void stacks(int a, int b, int c) throws Exception
	{
		check(qty(captain, POTION) == a && qty(smith, POTION) == b && qty(archer, POTION) == c, "wrong distribution");
		try (var db = DatabaseFactory.getConnection(); var st = db.createStatement();
			var rs = st.executeQuery("SELECT SUM(count) FROM items WHERE item_id=" + POTION + " AND loc='INVENTORY' AND owner_id IN ("
				+ id(captain) + "," + id(smith) + "," + id(archer) + ")"))
		{
			check(rs.next() && rs.getInt(1) == a + b + c, "SQL counts");
		}
	}

	static void seed() throws Exception
	{
		position();
		clan();
		final Item supply = give(captain, POTION, 100);
		final String replay = view(captain, supply, "give", smith.getName(), 12, 0);
		sample("fast-supply");
		call(member, replay, false);
		call(captain, replay, true);
		call(captain, replay, false);
		stacks(88, 12, 0);
		call(captain, view(captain, supply, "give", outsider.getName(), 1, 0), false);
		call(outsider, "peek 17 " + smith.getName() + " " + smith.getInventory().getItemByItemId(POTION).getObjectId(), false);
		call(captain, view(captain, supply, "all", "0", 45, 0), false);
		final String gone = view(captain, supply, "all", "0", 8, 0);
		archer.setXYZ(captain.getX() + 1000, captain.getY(), captain.getZ());
		call(captain, gone, false);
		position();
		stacks(88, 12, 0);
		final String once = view(captain, supply, "give", archer.getName(), 2, 0);
		try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2))
		{
			final var gate = new java.util.concurrent.CyclicBarrier(2);
			final java.util.concurrent.Callable<Boolean> click = () ->
			{
				gate.await();
				return Boolean.FALSE.equals(AiCrewTransfer.handle(captain, once).get("error"));
			};
			final var first = pool.submit(click);
			final var second = pool.submit(click);
			check(!first.get().equals(second.get()), "only one concurrent click accepted");
		}
		stacks(86, 12, 2);
		call(captain, view(archer, archer.getInventory().getItemByItemId(POTION), "take", "0", 2, 0), true);
		stacks(88, 12, 0);
		pass("signed-in owner, stale recipients, range, excess, outsider, replay and concurrent dispatch");

		final String order = view(captain, supply, "all", "0", 8, 0);
		try (var db = DatabaseFactory.getConnection(); var st = db.createStatement())
		{
			check("arena".equals(db.getCatalog()), "private fixture only");
			st.execute("CREATE TRIGGER probe_fast BEFORE INSERT ON items FOR EACH ROW IF NEW.loc='INVENTORY' AND NEW.item_id=" + POTION
				+ " AND NEW.owner_id=" + id(archer) + " THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='PROBE EXPECTED TEST FAILURE: last crew recipient'; END IF");
			try
			{
				call(captain, order, false);
			}
			finally
			{
				st.execute("DROP TRIGGER probe_fast");
			}
		}
		stacks(88, 12, 0);
		call(captain, order, false);
		call(captain, view(captain, supply, "all", "0", 8, 0), true);
		stacks(72, 20, 8);
		call(captain, view(smith, smith.getInventory().getItemByItemId(POTION), "take", "0", 4, 0), true);
		stacks(76, 16, 8);
		call(captain, view(captain, supply, "put", "0", 16, 0), true);
		stacks(60, 16, 8);
		check(AiStoreBox.of(id(captain)).getInventoryItemCount(POTION, -1) == 16, "quick deposit");
		pass("SQL rollback for entire group, merged and new stacks, take and shared deposit");

		final Item epic = give(smith, 6658, 1);
		smith.getInventory().equipItem(epic);
		final Item plain = smith.getInventory().getItems().stream().filter(i -> i.getId() == 895 && i.isEquipped()).findFirst().orElseThrow();
		plain.setEnchantLevel(3);
		final Item ring = give(captain, 889, 1);
		final String oldSlot = view(captain, ring, "wear", smith.getName(), 1, 0);
		plain.setEnchantLevel(4);
		call(captain, oldSlot, false);
		check(epic.isEquipped() && plain.isEquipped() && ring.getOwnerId() == id(captain), "changed slot cancelled");
		call(captain, view(captain, ring, "wear", smith.getName(), 1, 1), true);
		check(epic.isEquipped() && !plain.isEquipped() && ring.isEquipped(), "epic +0 kept over ordinary +4");
		pass("paired jewelry compared by actual bonuses, stale slot rejected");

		final Item weapon = give(captain, BOW, 1);
		archer.getStat().setLevel((byte) 19);
		call(captain, view(captain, weapon, "wear", archer.getName(), 1, 0), false);
		check(weapon.getOwnerId() == id(captain), "overgrade rejected before transfer");
		archer.getStat().setLevel((byte) 76);
		final String changed = view(captain, weapon, "give", archer.getName(), 1, 0);
		weapon.setEnchantLevel(4);
		weapon.updateDatabase(true);
		call(captain, changed, false);
		final String send = view(captain, weapon, "give", archer.getName(), 1, 1);
		check(((CombatArena) captain.getClient()).response.contains("Немає стріл"), "missing arrow warning");
		sample("fast-bow");
		call(captain, send, true);
		check(archer.getInventory().getItemByObjectId(weapon.getObjectId()) == weapon && !weapon.isEquipped(), "exact object in bag");
		check(AiCrewTransfer.pinned(weapon) && AiCompanion.keeps(archer, weapon), "pin protects bag");
		check(AiCrewGearDesk.manual(id(archer), System.currentTimeMillis()) != null, "bag is a manual choice");
		call(captain, view(archer, weapon, "unpin", "0", 1, 0), true);
		check(!AiCrewTransfer.pinned(weapon), "unpin");
		call(captain, view(archer, weapon, "take", "0", 1, 0), true);
		check(captain.getInventory().getItemByObjectId(weapon.getObjectId()) == weapon, "exact returned object");
		final String beforeShield = view(captain, weapon, "wear", archer.getName(), 1, 1);
		final Item shield = give(archer, 102, 1);
		archer.getInventory().equipItem(shield);
		call(captain, beforeShield, false);
		check(shield.isEquipped() && weapon.getOwnerId() == id(captain), "secondary slot changed");
		final String wear = view(captain, weapon, "wear", archer.getName(), 1, 1);
		check(((CombatArena) captain.getClient()).response.contains("Зніме щит"), "secondary slot warning");
		call(captain, wear, true);
		check(archer.getInventory().getPaperdollItem(Inventory.PAPERDOLL_RHAND) == weapon && weapon.getEnchantLevel() == 4
			&& AiCrewTransfer.pinned(weapon), "wear correct enchanted item");
		call(captain, "peek 83 " + archer.getName() + " " + weapon.getObjectId(), false);
		save("pinned", weapon.getObjectId());
		props.setProperty("ticket", view(captain, supply, "give", smith.getName(), 2, 0));
		pass("stale enchant, manual bag, pin, unpin, take-back, explicit wear and equipped rejection");
	}

	static void restore() throws Exception
	{
		position();
		call(captain, props.getProperty("ticket"), false);
		stacks(60, 16, 8);
		check(AiStoreBox.of(id(captain)).getInventoryItemCount(POTION, -1) == 16, "withdrawal changed shared stock");
		final Item weapon = archer.getInventory().getItemByObjectId(saved("pinned"));
		check(weapon != null && weapon.isEquipped() && weapon.getEnchantLevel() == 4 && AiCrewTransfer.pinned(weapon)
			&& AiCrewGearDesk.kept(weapon), "pin after reload");
		AiCrew.click(captain, "desk unequip " + archer.getName() + " " + weapon.getObjectId() + " 0 0");
		check(!weapon.isEquipped() && AiCrewTransfer.pinned(weapon), "pin kept when unequipped");
		final String take = view(archer, weapon, "take", "0", 1, 0);
		sample("fast-take");
		call(captain, take, true);
		check(captain.getInventory().getItemByObjectId(saved("pinned")) == weapon && !AiCrewTransfer.pinned(weapon), "pin not transferred to owner");
		final Item prior = smith.getInventory().getItems().stream().filter(AiCrewTransfer::pinned).findFirst().orElseThrow();
		final Item replacement = give(smith, 889, 1);
		AiCrewTransfer.replaced(smith, prior, replacement);
		check(!AiCrewTransfer.pinned(prior) && AiCrewTransfer.pinned(replacement), "pin moved to new object");
		pass("fresh JVM retained exact +4 and pin, stale ticket denied, take clears pin, upgrade carries pin");
	}
}
