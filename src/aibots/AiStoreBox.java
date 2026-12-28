package org.l2jmobius.gameserver.aibots;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;
import org.l2jmobius.gameserver.entity.item.enums.ItemLocation;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.entity.itemcontainer.ItemContainer;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.managers.ItemManager;
import org.l2jmobius.gameserver.network.serverpackets.StatusUpdate;

/**
 * One physical container per captain, even when access expands from pack to clan.
 * The desk checks rights and approvals under this same monitor. Neither a player's
 * active NPC warehouse nor the clan's automatic distribution ever sees this box.
 */
final class AiStoreBox extends ItemContainer
{
	static final int CAPACITY = 1000;
	private static final Map<Integer, AiStoreBox> BOXES = new ConcurrentHashMap<>();
	private static final String SELECT = "SELECT object_id,item_id,count,enchant_level,loc,loc_data,custom_type1,custom_type2,mana_left,time FROM items WHERE owner_id=? AND loc=?";
	private final int owner;
	private boolean loaded;
	private boolean blocked;

	private AiStoreBox(int ownerId)
	{
		owner = ownerId;
		restore();
	}

	static AiStoreBox of(int ownerId)
	{
		if (ownerId <= 0)
		{
			throw new IllegalArgumentException("Invalid store owner");
		}
		return BOXES.computeIfAbsent(ownerId, AiStoreBox::new);
	}

	@Override
	protected Creature getOwner()
	{
		return null; // Never pin a Player across logouts.
	}

	@Override
	protected ItemLocation getBaseLocation()
	{
		return ItemLocation.SHAREDWH;
	}

	@Override
	public int getOwnerId()
	{
		return owner;
	}

	@Override
	public String getName()
	{
		return "SharedStore";
	}

	@Override
	public boolean validateCapacity(long slots)
	{
		return (slots >= 0) && (slots <= CAPACITY - getSize());
	}

	// ItemContainer.restore swallows errors and merges duplicate stacks. Do not publish
	// or cache a partial restore, and never re-create an item already present in World.
	@Override
	public synchronized void restore()
	{
		if (loaded)
		{
			return;
		}
		final Set<Integer> stacks = new HashSet<>();
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement ps = con.prepareStatement(SELECT))
		{
			ps.setInt(1, owner);
			ps.setString(2, getBaseLocation().name());
			try (ResultSet rs = ps.executeQuery())
			{
				while (rs.next())
				{
					final Item item = read(rs, owner);
					if (item.isStackable() && !stacks.add(item.getId()))
					{
						throw new SQLException("Duplicate shared stack " + item.getId());
					}
					addItem(item);
				}
			}
		}
		catch (SQLException e)
		{
			throw new IllegalStateException("Cannot load shared store " + owner, e);
		}
		getItems().forEach(World::addObject);
		loaded = true;
	}

	private static Item read(ResultSet rs, int owner) throws SQLException
	{
		final Item item = Item.restoreFromDb(owner, rs);
		if ((item == null) || (item.getCount() <= 0) || (item.getCount() != rs.getLong("count"))
			|| (!item.isStackable() && (item.getCount() != 1)) || (World.findObject(item.getObjectId()) != null))
		{
			throw new SQLException("Invalid shared item " + rs.getInt("object_id"));
		}
		return item;
	}

	private static boolean ready(Player p)
	{
		return AiAct.canUseItems(p) && p.isOnline() && (World.getPlayer(p.getObjectId()) == p) && p.getAccessLevel().allowTransaction()
			&& (PlayerConfig.ALT_GAME_KARMA_PLAYER_CAN_USE_WAREHOUSE || (p.getKarma() == 0))
			&& !p.isTeleporting() && !p.isProcessingTransaction() && (p.getActiveTradeList() == null) && !p.isInStoreMode()
			&& !p.isEnchanting() && (p.getActiveEnchantItemId() == Player.ID_NONE) && !p.isInsideZone(ZoneId.JAIL);
	}

	static boolean canPut(Player actor, Item item)
	{
		return (actor != null) && (item != null) && (item.getOwnerId() == actor.getObjectId()) && (item.getItemLocation() == ItemLocation.INVENTORY)
			&& (item.getCount() > 0) && (World.findObject(item.getObjectId()) == item) && !item.isTimeLimitedItem() && !item.getTemplate().isPetItem()
			&& item.isDepositable(false) && item.isAvailable(actor, true, false) && actor.getInventory().canManipulateWithItemId(item.getId())
			&& (actor.checkItemManipulation(item.getObjectId(), item.getCount(), "shared store") == item)
			&& !AiCompanion.keeps(actor, item) && !AiCrystal.held(item.getObjectId()) && !AiClanBring.carried(item.getObjectId())
			&& !AiBazaar.listedObjects(actor.getObjectId()).contains(item.getObjectId());
	}

	private boolean stored(Item item)
	{
		return (item != null) && (item.getOwnerId() == owner) && (item.getItemLocation() == getBaseLocation())
			&& (item.getCount() > 0) && (World.findObject(item.getObjectId()) == item) && (getItemByObjectId(item.getObjectId()) == item);
	}

	static boolean fits(int have, int add, int limit)
	{
		return (have >= 0) && (add > 0) && (add <= limit - have);
	}

	private static int limit(int id)
	{
		return id == Inventory.ADENA_ID ? Inventory.MAX_ADENA : Integer.MAX_VALUE;
	}

	synchronized boolean put(Player actor, int obj, int count)
	{
		if (blocked || (count <= 0) || !ready(actor))
		{
			return false;
		}
		final var bag = actor.getInventory();
		final Item item = bag.getItemByObjectId(obj);
		if (item == null)
		{
			return false;
		}
		synchronized (item)
		{
			synchronized (bag)
			{
				if (!canPut(actor, item) || (count > item.getCount()) || (!item.isStackable() && (count != 1)))
				{
					return false;
				}
				final Item stack = item.isStackable() ? getItemByItemId(item.getId()) : null;
				if (((stack == null) ? !validateCapacity(1) : !stored(stack)) || !fits(stack == null ? 0 : stack.getCount(), count, limit(item.getId())))
				{
					return false;
				}
				if (item.isStackable())
				{
					item.updateDatabase(true);
					final Map<Item, Integer> deltas = new HashMap<>();
					deltas.put(item, -count);
					if (stack != null)
					{
						deltas.put(stack, count);
					}
					final List<Output> fresh = stack == null ? List.of(new Output(item.getTemplate(), count, null)) : List.of();
					if (!commit(ItemProcessType.TRANSFER, actor, deltas, fresh))
					{
						return false;
					}
				}
				else if (bag.transferItem(ItemProcessType.TRANSFER, obj, 1, this, actor, this) != item)
				{
					return false;
				}
			}
		}
		refresh(actor);
		return true;
	}

	synchronized boolean give(Player actor, List<Player> recipients, int obj, int each)
	{
		final Item item = getItemByObjectId(obj);
		if (blocked || !ready(actor) || !stored(item) || (each <= 0) || recipients.isEmpty()
			|| ((long) each * recipients.size() > item.getCount()) || (!item.isStackable() && ((each != 1) || (recipients.size() != 1))))
		{
			return false;
		}
		synchronized (item)
		{
			final List<Player> ordered = recipients.stream().sorted(Comparator.comparingInt(Player::getObjectId)).toList();
			if (!distribute(actor, ordered, item, each, 0))
			{
				return false;
			}
		}
		recipients.forEach(AiStoreBox::refresh);
		return true;
	}

	/** Lock existing destination stacks before their bags, in one order across captains.
	 * New stacks are guarded by the bag itself. A pack has at most nine recipients. */
	private boolean distribute(Player actor, List<Player> players, Item item, int each, int i)
	{
		if (i < players.size())
		{
			final Player to = players.get(i);
			if ((i > 0) && (players.get(i - 1).getObjectId() == to.getObjectId()))
			{
				return false;
			}
			final var bag = to.getInventory();
			final Item stack = item.isStackable() ? bag.getItemByItemId(item.getId()) : null;
			synchronized (stack == null ? bag : stack)
			{
				synchronized (bag)
				{
					return (!item.isStackable() || (bag.getItemByItemId(item.getId()) == stack)) && distribute(actor, players, item, each, i + 1);
				}
			}
		}
		final Map<Item, Integer> deltas = new HashMap<>();
		final List<Output> fresh = new ArrayList<>();
		for (Player to : players)
		{
			final var bag = to.getInventory();
			if (!ready(to) || !bag.canManipulateWithItemId(item.getId()) || !bag.validateCapacity(item)
				|| !bag.validateWeight((long) each * item.getTemplate().getWeight()))
			{
				return false;
			}
			if (!item.isStackable())
			{
				// Keep exact identity, enchantment and attributes. Protect before the crew's next gear tick.
				if (item.isEquipable())
				{
					AiCrewGearDesk.protect(to.getObjectId(), List.of(item), System.currentTimeMillis());
				}
				final Item moved = transferItem(ItemProcessType.TRANSFER, item.getObjectId(), 1, bag, to, this);
				if (moved == null)
				{
					return false;
				}
				moved.updateDatabase(true);
				return true;
			}
			final Item stack = bag.getItemByItemId(item.getId());
			if (!fits(stack == null ? 0 : stack.getCount(), each, limit(item.getId())))
			{
				return false;
			}
			if (stack == null)
			{
				fresh.add(new Output(item.getTemplate(), each, to));
			}
			else
			{
				if ((stack.getOwnerId() != to.getObjectId()) || (World.findObject(stack.getObjectId()) != stack)
					|| ((stack.getItemLocation() != ItemLocation.INVENTORY) && (stack.getItemLocation() != ItemLocation.PAPERDOLL)))
				{
					return false;
				}
				// Flush previous lazy inventory changes before comparing against SQL.
				stack.updateDatabase(true);
				deltas.put(stack, each);
			}
		}
		deltas.put(item, -each * players.size());
		if (!commit(ItemProcessType.TRANSFER, actor, deltas, fresh))
		{
			return false;
		}
		players.forEach(p -> p.getInventory().refreshWeight());
		return true;
	}

	private static void refresh(Player p)
	{
		if (p.getClient() != null)
		{
			p.sendItemList(false);
			final StatusUpdate su = new StatusUpdate(p);
			su.addAttribute(StatusUpdate.CUR_LOAD, p.getCurrentLoad());
			p.sendPacket(su);
		}
	}

	// for_npc permits pet use too, including ordinary Greater Healing Potions.
	static boolean canMake(ItemTemplate t)
	{
		return (t != null) && t.isDepositable() && t.isTradeable() && !t.isQuestItem() && !t.isPetItem()
			&& (!t.isForNpc() || t.isPotion()) && (t.getTime() <= 0) && (t.getDuration() < 0);
	}

	/** Only the explicitly approved object may be crystallized. No other unique
	 * input may be chosen by template, even when it has the same enchant level. */
	synchronized boolean craft(Player smith, int breakObjectId, Map<Integer, Integer> input, Map<Integer, Integer> output)
	{
		if (blocked || !ready(smith) || input.isEmpty() || output.isEmpty())
		{
			return false;
		}
		final Item scrap = getItemByObjectId(breakObjectId);
		if ((breakObjectId != 0) && (!stored(scrap) || scrap.isStackable() || !scrap.getTemplate().isCrystallizable()
			|| scrap.isAugmented() || (input.getOrDefault(scrap.getId(), 0) != 1)))
		{
			return false;
		}

		final Map<Item, Integer> deltas = new HashMap<>();
		final List<Output> fresh = new ArrayList<>();
		int slots = getSize();
		for (var row : input.entrySet())
		{
			final boolean exact = (scrap != null) && (row.getKey() == scrap.getId());
			final Item item = exact ? scrap : getItemByItemId(row.getKey());
			final int n = row.getValue();
			if (!stored(item) || (!exact && !item.isStackable()) || (n <= 0) || (n > item.getCount()))
			{
				return false;
			}
			deltas.put(item, -n);
			if (n == item.getCount())
			{
				slots--;
			}
		}
		for (var row : output.entrySet())
		{
			final ItemTemplate t = ItemData.getInstance().getTemplate(row.getKey());
			final int n = row.getValue();
			if ((n <= 0) || !canMake(t))
			{
				return false;
			}
			final Item stack = t.isStackable() ? getItemByItemId(t.getId()) : null;
			if (stack != null)
			{
				final int have = stack.getCount() + deltas.getOrDefault(stack, 0);
				if (!stored(stack) || !fits(have, n, limit(t.getId())))
				{
					return false;
				}
				if (have == 0)
				{
					slots++;
				}
				deltas.merge(stack, n, Math::addExact);
			}
			else
			{
				final int needed = t.isStackable() ? 1 : n;
				if ((needed > CAPACITY - slots) || (n > limit(t.getId())))
				{
					return false;
				}
				slots += needed;
				for (int i = 0; i < needed; i++)
				{
					fresh.add(new Output(t, t.isStackable() ? n : 1, null));
				}
			}
		}
		return (slots <= CAPACITY) && commit(ItemProcessType.CRAFT, smith, deltas, fresh);
	}

	private record Output(ItemTemplate template, int count, Player to)
	{
	}

	// Item.updateDatabase opens one connection per item and catches its own errors.
	// Use a single transaction for stack movement and crafting, then publish
	// only committed objects into the running world.
	private boolean commit(ItemProcessType process, Player actor, Map<Item, Integer> deltas, List<Output> fresh)
	{
		final List<Integer> ids = new ArrayList<>();
		final List<Item> added = new ArrayList<>();
		boolean committing = false;
		try (Connection con = DatabaseFactory.getConnection())
		{
			con.setAutoCommit(false);
			try
			{
				for (var entry : deltas.entrySet())
				{
					final Item item = entry.getKey();
					final int before = item.getCount();
					final int after = Math.addExact(before, entry.getValue());
					if ((after < 0) || (after > limit(item.getId())))
					{
						throw new SQLException("Shared count out of range " + item.getObjectId());
					}
					if (after != before)
					{
						change(con, item, before, after);
					}
				}
				for (Output out : fresh)
				{
					final int id = IdManager.getInstance().getNextId();
					ids.add(id);
					added.add(create(con, id, out));
				}
				committing = true;
				con.commit();
			}
			catch (SQLException | RuntimeException e)
			{
				con.rollback();
				throw e;
			}
		}
		catch (SQLException | RuntimeException e)
		{
			// If the commit response itself was lost, do not reuse those object IDs
			// or let a second request spend this snapshot. A restart reads the truth.
			if (committing)
			{
				blocked = true;
				// Keep the ledger's interrupted-operation marker instead of
				// reopening a possibly spent approval for a second attempt.
				throw new IllegalStateException("Shared commit outcome unknown for " + owner, e);
			}
			ids.forEach(IdManager.getInstance()::releaseId);
			LOGGER.log(Level.SEVERE, "Shared operation failed for " + owner, e);
			return false;
		}
		// Inventory pickups can arrive during SQL. Apply only the approved
		// difference, never overwrite a bag with a stale absolute count.
		blocked = true;
		for (var entry : deltas.entrySet())
		{
			final Item item = entry.getKey();
			if ((entry.getValue() < 0) && (item.getItemLocation() == ItemLocation.INVENTORY))
			{
				// Let PlayerInventory maintain adena, shortcuts, weight and item skills.
				if (actor.getInventory().destroyItem(process, item, -entry.getValue(), actor, this) != item)
				{
					throw new IllegalStateException("Inventory changed during shared deposit " + item.getObjectId());
				}
			}
			else if (entry.getValue() == -item.getCount())
			{
				removeItem(item);
				ItemManager.destroyItem(process, item, actor, this);
				item.stopAllTasks();
			}
			else
			{
				item.changeCount(process, entry.getValue(), actor, this);
			}
		}
		for (int i = 0; i < added.size(); i++)
		{
			final Item item = added.get(i);
			final Player to = fresh.get(i).to();
			World.addObject(item);
			if (to == null)
			{
				addItem(item);
			}
			else
			{
				item.giveSkillsToOwner();
				to.getInventory().addItem(process, item, to, this);
			}
		}
		blocked = false;
		return true;
	}

	private static void change(Connection con, Item item, int before, int n) throws SQLException
	{
		final String verb = n == 0 ? "DELETE FROM items" : "UPDATE items SET count=?";
		try (PreparedStatement ps = con.prepareStatement(verb + " WHERE owner_id=? AND loc=? AND object_id=? AND item_id=? AND count=? AND enchant_level=?"))
		{
			int i = 1;
			if (n != 0)
			{
				ps.setInt(i++, n);
			}
			ps.setInt(i++, item.getOwnerId());
			ps.setString(i++, item.getItemLocation().name());
			ps.setInt(i++, item.getObjectId());
			ps.setInt(i++, item.getId());
			ps.setInt(i++, before);
			ps.setInt(i, item.getEnchantLevel());
			if (ps.executeUpdate() != 1)
			{
				throw new SQLException("Shared item changed " + item.getObjectId());
			}
		}
		if (n == 0)
		{
			for (String sql : List.of("DELETE FROM item_attributes WHERE itemId=?", "DELETE FROM item_variables WHERE id=?"))
			{
				try (PreparedStatement ps = con.prepareStatement(sql))
				{
					ps.setInt(1, item.getObjectId());
					ps.executeUpdate();
				}
			}
		}
	}

	private Item create(Connection con, int id, Output out) throws SQLException
	{
		final int target = out.to() == null ? owner : out.to().getObjectId();
		final String location = out.to() == null ? getBaseLocation().name() : ItemLocation.INVENTORY.name();
		try (PreparedStatement ps = con.prepareStatement("INSERT INTO items (owner_id,object_id,item_id,count,loc,loc_data,enchant_level,mana_left,time) VALUES (?,?,?,?,?,0,?,-1,-1)"))
		{
			ps.setInt(1, target);
			ps.setInt(2, id);
			ps.setInt(3, out.template().getId());
			ps.setInt(4, out.count());
			ps.setString(5, location);
			ps.setInt(6, out.template().getDefaultEnchantLevel());
			ps.executeUpdate();
		}
		try (PreparedStatement ps = con.prepareStatement(SELECT + " AND object_id=?"))
		{
			ps.setInt(1, target);
			ps.setString(2, location);
			ps.setInt(3, id);
			try (ResultSet rs = ps.executeQuery())
			{
				if (!rs.next())
				{
					throw new SQLException("Missing shared output " + id);
				}
				return read(rs, target);
			}
		}
	}
}
