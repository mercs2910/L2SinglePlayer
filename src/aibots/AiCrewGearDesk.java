package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.EnchantItemGroupsData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.Henna;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;
import org.l2jmobius.gameserver.entity.item.enums.BodyPart;
import org.l2jmobius.gameserver.entity.item.enums.ItemLocation;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** The captain only sees and changes gear belonging to a current companion. */
final class AiCrewGearDesk
{
	static final int PAGE = 24;
	private static final int[] SLOTS = AiCrewDesk.SLOTS;
	private static final List<Integer> EMPTY = List.of(0, 0, 0, 0, 0);
	private static final String STALE = "Спорядження змінилося. Вибери річ ще раз.";
	private static final String GONE = "Цього бійця зараз немає в твоєму загоні.";
	private static final Map<Integer, Manual> MANUAL = new ConcurrentHashMap<>();

	private AiCrewGearDesk()
	{
	}

	/** Keep the exact pieces taken off, including the ones displaced by a swap, for the same 30 minutes as AiBot.manualGear. */
	record Manual(long until, Set<Integer> kept)
	{
	}

	static Manual manual(int ownerId, long now)
	{
		final Manual last = MANUAL.get(ownerId);
		if ((last != null) && (last.until() <= now))
		{
			MANUAL.remove(ownerId, last);
			return null;
		}
		return last;
	}

	static void protect(int ownerId, List<Item> before, long now)
	{
		final Manual last = manual(ownerId, now);
		final Set<Integer> kept = last == null ? new HashSet<>() : new HashSet<>(last.kept());
		for (Item item : before)
		{
			if ((item != null) && !item.isEquipped() && item.isEquipable())
			{
				kept.add(item.getObjectId());
			}
		}
		MANUAL.put(ownerId, new Manual(now + (30 * 60_000L), Set.copyOf(kept)));
	}

	static boolean kept(Item item)
	{
		final Manual manual = manual(item.getOwnerId(), System.currentTimeMillis());
		return ((manual != null) && manual.kept().contains(item.getObjectId())) || AiCrewTransfer.pinned(item);
	}

	record Request(String action, String name, int id, int slot, int page)
	{
		static Request parse(String command)
		{
			final String[] a = command.split(" ", -1);
			final boolean read = a[0].equals("bag");
			if ((a.length != (read ? 3 : 5)) || (!read && !a[0].equals("equip") && !a[0].equals("unequip")) || a[1].isEmpty())
			{
				return null;
			}
			try
			{
				final int id = read ? 0 : Integer.parseInt(a[2]);
				final int slot = read ? -1 : Integer.parseInt(a[3]);
				final int page = Integer.parseInt(a[a.length - 1]);
				if ((!read && (id <= 0)) || (slot < -1) || (slot >= SLOTS.length) || (page < 0))
				{
					return null;
				}
				return new Request(a[0], a[1], id, slot, page);
			}
			catch (NumberFormatException e)
			{
				return null;
			}
		}

		/** An explicit equip/remove must never toggle a different item after a stale or repeated click. */
		boolean current(int ownerId, Inventory bag, Item item)
		{
			if ((item == null) || (item.getObjectId() != id) || (item.getOwnerId() != ownerId) || (item.getCount() <= 0)
				|| (bag.getItemByObjectId(id) != item))
			{
				return false;
			}
			if (action.equals("equip"))
			{
				return item.getItemLocation() == ItemLocation.INVENTORY;
			}
			return action.equals("unequip") && (item.getItemLocation() == ItemLocation.PAPERDOLL)
				&& (bag.getPaperdollItem(slot == -1 ? item.getLocationSlot() : SLOTS[slot]) == item);
		}
	}

	static Map<String, Object> handle(Player owner, String command)
	{
		final Request req = Request.parse(command);
		if (req == null)
		{
			final String[] fields = command.split(" ", 3);
			return page(fields.length > 1 ? fields[1] : "", 0, List.of(), List.of(), "Хибна команда спорядження.", true);
		}
		final AiBot bot = AiCrew.crew(owner).stream().filter(b -> b.getName().equalsIgnoreCase(req.name())).findFirst().orElse(null);
		final Player p = bot == null ? null : bot.getPlayer();
		if (p == null)
		{
			return page(req.name(), 0, List.of(), List.of(), GONE, true);
		}
		final Inventory bag = p.getInventory();
		final Item item = req.id() == 0 ? null : bag.getItemByObjectId(req.id());
		// Match ItemContainer.transferItem/destroyItem lock order: item first, paperdoll second.
		synchronized (item == null ? bag : item)
		{
			synchronized (bag)
			{
				if (!bot.isSpawned() || (p != bot.getPlayer()) || !p.getName().equalsIgnoreCase(req.name())
					|| !AiCompanion.serving(bot) || !owner.getName().equalsIgnoreCase(AiCompanion.owner(bot)))
				{
					return page(req.name(), 0, List.of(), List.of(), GONE, true);
				}
				final String error = req.id() == 0 ? null : change(bot, p, req, item);
				final String message = error != null ? error : req.id() == 0 ? "" : req.action().equals("equip") ? "Річ вдягнено." : "Річ знято.";
				final Map<String, Object> view = snapshot(p.getName(), p.getObjectId(), bag, req.page(), message, error != null);
				return withHenna(view, p.getHennaList(), p.getHennaEmptySlots());
			}
		}
	}

	static int mask(BodyPart part)
	{
		if ((part == BodyPart.LR_EAR) || (part == BodyPart.L_EAR) || (part == BodyPart.R_EAR))
		{
			return (1 << 8) | (1 << 9);
		}
		if ((part == BodyPart.LR_FINGER) || (part == BodyPart.L_FINGER) || (part == BodyPart.R_FINGER))
		{
			return (1 << 10) | (1 << 11);
		}
		final int slot = BodyPart.getPaperdollIndex(part);
		for (int i = 0; i < SLOTS.length; i++)
		{
			if (slot == SLOTS[i])
			{
				return 1 << i;
			}
		}
		return 0;
	}

	static int mask(Item item)
	{
		return !item.isEquipable() || item.getTemplate().isForNpc() || item.isQuestItem() || (item.getTemplate().getType2() == ItemTemplate.TYPE2_QUEST)
			? 0 : mask(item.getTemplate().getBodyPart());
	}

	private static List<Integer> describe(Item item, Map<Integer, Integer> augmentations)
	{
		if (item == null)
		{
			return EMPTY;
		}
		// Keep the five-field row for older clients. Options belong to this exact weapon.
		final var augmentation = item.getAugmentation();
		if (augmentation != null)
		{
			augmentations.put(item.getObjectId(), augmentation.getAugmentationId());
		}
		return List.of(item.getObjectId(), item.getId(), item.getEnchantLevel(), item.getCount(), mask(item));
	}

	private static List<Item> worn(Inventory bag)
	{
		final List<Item> gear = new ArrayList<>(SLOTS.length);
		for (int slot : SLOTS)
		{
			gear.add(bag.getPaperdollItem(slot));
		}
		return gear;
	}

	static Map<String, Object> snapshot(String name, int owner, Inventory bag, int requested, String message, boolean error)
	{
		final List<Item> gear = worn(bag).stream().map(i -> (i != null) && (i.getOwnerId() != owner) ? null : i).toList();
		final List<Item> items = bag.getItems().stream().filter(i -> (i.getOwnerId() == owner) && (i.getItemLocation() == ItemLocation.INVENTORY) && (i.getCount() > 0))
			.sorted(Comparator.comparingInt((Item i) -> mask(i) == 0 ? 1 : 0).thenComparingInt(Item::getId).thenComparingInt(Item::getObjectId)).toList();
		return page(name, requested, gear, items, message, error);
	}

	/** Use HennaInfo's symbol IDs, retaining holes so a removed symbol does not move the other two. */
	static Map<String, Object> withHenna(Map<String, Object> view, Henna[] marks, int free)
	{
		final List<Integer> ids = new ArrayList<>(3);
		int slots = free;
		for (int i = 0; i < 3; i++)
		{
			final Henna mark = marks[i];
			ids.add(mark == null ? 0 : mark.getDyeId());
			if (mark != null)
			{
				slots++;
			}
		}
		final Map<String, Object> result = new HashMap<>(view);
		result.put("henna", ids);
		result.put("hennaSlots", Math.min(3, slots));
		return result;
	}

	private static Map<String, Object> page(String name, int requested, List<Item> gear, List<Item> items, String message, boolean error)
	{
		final int pages = Math.max(1, (items.size() + PAGE - 1) / PAGE);
		final int page = Math.min(requested, pages - 1);
		final Map<Integer, Integer> augmentations = new HashMap<>();
		final List<List<Integer>> equipped = gear.stream().map(i -> describe(i, augmentations)).toList();
		final List<List<Integer>> shown = items.stream().skip((long) page * PAGE).limit(PAGE).map(i -> describe(i, augmentations)).toList();
		final List<Integer> pinned = java.util.stream.Stream.concat(gear.stream(), items.stream().skip((long) page * PAGE).limit(PAGE))
			.filter(AiCrewTransfer::pinned).map(Item::getObjectId).toList();
		return Map.of("name", name, "page", page, "pages", pages, "total", items.size(), "gear", equipped, "items", shown, "augmentations", augmentations, "message", message, "error", error, "pinned", pinned);
	}

	private static boolean excessiveEnchant(Item item)
	{
		if (!PlayerConfig.OVER_ENCHANT_PROTECTION)
		{
			return false;
		}
		final EnchantItemGroupsData rules = EnchantItemGroupsData.getInstance();
		return (item.isWeapon() && (item.getEnchantLevel() > rules.getMaxWeaponEnchant()))
			|| ((item.getTemplate().getType2() == ItemTemplate.TYPE2_ACCESSORY) && (item.getEnchantLevel() > rules.getMaxAccessoryEnchant()))
			|| (item.isArmor() && (item.getTemplate().getType2() != ItemTemplate.TYPE2_ACCESSORY) && (item.getEnchantLevel() > rules.getMaxArmorEnchant()));
	}

	/** Check the same rules for the handover preview and for the actual equip. */
	static String problem(Player p, Item item, boolean equip, int slot)
	{
		final int mask = mask(item);
		if ((mask == 0) || ((slot >= 0) && ((mask & (1 << slot)) == 0)))
		{
			return "Ця річ не підходить до обраного місця.";
		}
		if (!AiAct.canUseItems(p) || p.isAttackingNow() || p.isCastingNow() || p.isCastingSimultaneouslyNow() || p.isTeleporting()
			|| p.isProcessingTransaction() || (p.getActiveTradeList() != null) || p.isInStoreMode() || p.isFishing() || p.isEnchanting() || p.isInsideZone(ZoneId.JAIL))
		{
			return "Боєць зараз не може змінити спорядження.";
		}
		final boolean hand = AiSocial.handPiece(item);
		final boolean dress = item.getTemplate().getBodyPart() == BodyPart.ALLDRESS;
		final var weapon = p.getActiveWeaponItem();
		if (!p.getInventory().canManipulateWithItemId(item.getId()) || AiCrystal.held(item.getObjectId()) || AiClanBring.carried(item.getObjectId())
			|| !AiSocial.mayChange(p, item) || (hand && (p.isDisarmed() || p.isMounted())) || (dress && p.isCursedWeaponEquipped())
			|| ((hand || dress) && (weapon != null) && ((weapon.getId() == 9819) || weapon.isForceEquip())))
		{
			return "Зараз цю річ не можна змінити.";
		}
		if (equip && (!item.getTemplate().checkCondition(p, p, false) || (item.isHeroItem() && !p.isHero()) || excessiveEnchant(item)
			|| ((item.getReuseDelay() > 0) && ((p.getItemRemainingReuseTime(item.getObjectId()) > 0) || (p.getReuseDelayOnGroup(item.getSharedReuseGroup()) > 0)))))
		{
			return "Боєць не відповідає умовам цієї речі.";
		}
		return null;
	}

	static String change(AiBot bot, Player p, Request req, Item item)
	{
		final Inventory bag = p.getInventory();
		final boolean equip = req.action().equals("equip");
		if (!req.current(p.getObjectId(), bag, item))
		{
			return STALE;
		}
		final String problem = problem(p, item, equip, req.slot());
		if (problem != null)
		{
			return problem;
		}
		final int mask = mask(item);
		final List<Item> before = worn(bag);
		p.useEquippableItem(item, true);
		if (item.isEquipped() != equip)
		{
			return "Гра відхилила зміну спорядження.";
		}
		if (equip && selectSide(bag, before, item, req.slot(), mask))
		{
			p.refreshExpertisePenalty();
			p.broadcastUserInfo();
		}
		bot.manualGear();
		protect(p.getObjectId(), before, System.currentTimeMillis());
		if (before.get(0) != p.getActiveWeaponInstance())
		{
			AiBot.refreshSupplies(p);
		}
		return null;
	}

	/** The core chooses the first free ear/finger, or the left one. Only after it accepts the item, honour the captain's choice of side. */
	static boolean selectSide(Inventory bag, List<Item> before, Item item, int slot, int mask)
	{
		if ((slot < 0) || (Integer.bitCount(mask) != 2) || (bag.getPaperdollItem(SLOTS[slot]) == item))
		{
			return false;
		}
		final int other = Integer.numberOfTrailingZeros(mask & ~(1 << slot));
		if (bag.getPaperdollItem(SLOTS[other]) != item)
		{
			return false;
		}
		bag.setPaperdollItem(SLOTS[other], before.get(other));
		bag.setPaperdollItem(SLOTS[slot], item);
		return true;
	}
}
