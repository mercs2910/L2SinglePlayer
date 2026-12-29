package org.l2jmobius.gameserver.aibots;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.templates.CreatureTemplate;
import org.l2jmobius.gameserver.entity.item.Armor;
import org.l2jmobius.gameserver.entity.item.Henna;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;
import org.l2jmobius.gameserver.entity.item.Weapon;
import org.l2jmobius.gameserver.entity.item.enums.BodyPart;
import org.l2jmobius.gameserver.entity.item.enums.ItemLocation;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.mechanics.options.Augmentation;
import org.l2jmobius.gameserver.util.StatSet;

/** Real Mobius paperdoll and bag, fixed test IDs, no Player creation, database, world or server. */
public class GearDeskTest
{
	private static final int OWNER = 900_000_001;
	private static int sequence = OWNER;

	private static final class Dummy extends Creature
	{
		Dummy() { super(OWNER, new CreatureTemplate(new StatSet())); }
		@Override public void updateAbnormalEffect() {}
		@Override public void sendInfo(Player player) {}
		@Override public boolean isAutoAttackable(Creature attacker) { return false; }
		@Override public int getLevel() { return 46; }
		@Override public Item getActiveWeaponInstance() { return null; }
		@Override public Weapon getActiveWeaponItem() { return null; }
		@Override public Item getSecondaryWeaponInstance() { return null; }
		@Override public ItemTemplate getSecondaryWeaponItem() { return null; }
	}

	private static final class Piece extends Item
	{
		private final int owner;
		private Augmentation augmentation;

		Piece(int id, String part, int owner)
		{
			super(++sequence, template(id, part));
			this.owner = owner;
			setItemLocation(ItemLocation.INVENTORY);
		}

		private static ItemTemplate template(int id, String part)
		{
			final StatSet set = new StatSet();
			set.set("item_id", id);
			set.set("name", "Test");
			set.set("bodypart", part);
			return new Armor(set);
		}

		@Override public int getOwnerId() { return owner; }
		@Override public Augmentation getAugmentation() { return augmentation; }
		@Override public void updateDatabase() {}
		@Override public void updateDatabase(boolean force) {}
		@Override public void setItemLocation(ItemLocation location, int slot, boolean checkSkills)
		{
			super.setItemLocation(location, slot, false);
		}
	}

	private static final class Bag extends Inventory
	{
		private final Dummy dummy = new Dummy();
		@Override protected Creature getOwner() { return dummy; }
		@Override protected ItemLocation getBaseLocation() { return ItemLocation.INVENTORY; }
		@Override protected ItemLocation getEquipLocation() { return ItemLocation.PAPERDOLL; }

		Item piece(int id, String part)
		{
			final Item item = new Piece(id, part, OWNER);
			_items.add(item);
			return item;
		}

		void foreignItem() { _items.add(new Piece(9, "head", OWNER + 1)); }
		Item slot(int slot) { return getPaperdollItem(AiCrewDesk.SLOTS[slot]); }
		List<Item> worn() { return Arrays.stream(AiCrewDesk.SLOTS).mapToObj(this::getPaperdollItem).toList(); }

		void equip(Item item, int slot)
		{
			final List<Item> before = worn();
			equipItemAndRecord(item);
			AiCrewGearDesk.selectSide(this, before, item, slot, AiCrewGearDesk.mask(item.getTemplate().getBodyPart()));
			check(item.isEquipped());
			check(slot == -1 || slot(slot) == item);
		}
	}

	private static void check(boolean pass)
	{
		if (!pass) throw new AssertionError();
	}

	private static void commands()
	{
		check(AiCrewGearDesk.Request.parse("bag Claire 0").page() == 0);
		check(AiCrewGearDesk.Request.parse("equip Claire 301 -1 1").id() == 301);
		check(AiCrewGearDesk.Request.parse("unequip Claire 301 15 1").slot() == 15);
		for (String command : List.of("", " ", "bag", "bag Claire -1", "bag Claire 0 extra", "bag Claire 2147483648", "equip Claire 1 16 0",
			"equip Claire 0 0 0", "equip Claire 42 -2 0", "unequip Claire -42 0 0", "trade Claire 42 0 0", "equip Claire 42 0"))
		{
			check(AiCrewGearDesk.Request.parse(command) == null);
		}
		check(AiCrewGearDesk.mask(BodyPart.NONE) == 0);
		check(AiCrewGearDesk.mask(BodyPart.WOLF) == 0);
		check(AiCrewGearDesk.mask(BodyPart.LR_HAND) == 1);
		check(AiCrewGearDesk.mask(BodyPart.FULL_ARMOR) == 1 << 3);
		check(AiCrewGearDesk.mask(BodyPart.LR_EAR) == 3 << 8);
		check(AiCrewGearDesk.mask(BodyPart.LR_FINGER) == 3 << 10);
		check(AiCrewGearDesk.mask(BodyPart.UNDERWEAR) == 1 << 12);
		check(AiCrewGearDesk.mask(BodyPart.BACK) == 1 << 13);
		check(AiCrewGearDesk.mask(BodyPart.HAIRALL) == 1 << 14);
		check(AiCrewGearDesk.mask(BodyPart.HAIR2) == 1 << 15);
	}

	private static void handovers()
	{
		for (String bad : List.of("", "peek", "peek 5 0 0", "peek -1 Claire 7", "peek 2 Claire 7 go", "peek 1 0 2147483648",
			"give 4 123 0 1 0", "give 4 0 Claire 1 0", "give 5 23 Claire 0 0", "wear 1 2 Claire 1 2",
			"give 1 2  1 0", "take 2 3 Claire 1 0", "unpin 5 4 0 1 1", "all 6 43 0 -2 0", "put 2 25 0 1 0 extra", "drop 1 2 Claire 1 0"))
		{
			check(AiCrewTransfer.Request.parse(bad) == null);
		}
		check(AiCrewTransfer.Request.parse("peek 1 0 111").number() == 111);
		check(AiCrewTransfer.Request.parse("peek 2 Claire 222").name().equals("Claire"));
		final var wear = AiCrewTransfer.Request.parse("wear 4 9223372036854775806 Claire 1 1");
		check(wear.pin() && wear.token() == Long.MAX_VALUE - 1 && wear.allows(true, true, false, 1, 1));
		check(!wear.allows(true, false, true, 1, 1) && !wear.allows(false, true, false, 1, 1));
		final var give = AiCrewTransfer.Request.parse("give 5 999 Claire 10 0");
		check(give.allows(true, false, true, 10, 1));
		check(!give.allows(true, false, true, 9, 1) && !give.allows(false, false, true, 11, 1));
		final var all = AiCrewTransfer.Request.parse("all 6 999 0 10 0");
		check(all.allows(true, false, true, 80, 8));
		check(!all.allows(true, false, true, 79, 8) && !all.allows(true, false, true, 100, 0));
		check(!all.allows(true, true, false, 1, 1) && !all.allows(false, false, true, 100, 1));
		check(!AiCrewTransfer.Request.parse("all 6 999 0 2147483647 0").allows(true, false, true, Integer.MAX_VALUE, 8));
		final var take = AiCrewTransfer.Request.parse("take 7 999 0 1 0");
		check(take.allows(false, false, true, 314, 1) && take.allows(false, true, false, 1, 1));
		check(!take.allows(true, true, false, 1, 1));
		final var unpin = AiCrewTransfer.Request.parse("unpin 8 999 0 1 0");
		check(unpin.allows(false, true, false, 1, 1) && !unpin.allows(false, false, true, 2, 1));
		final var put = AiCrewTransfer.Request.parse("put 9 999 0 1 0");
		check(put.allows(true, true, false, 1, 1) && !put.allows(false, true, false, 1, 1));

		final Bag bag = new Bag();
		final Item sword = bag.piece(10, "rhand");
		final Item duplicate = bag.piece(10, "rhand");
		final var piece = AiCrewTransfer.Piece.of(sword);
		check(piece.current(OWNER, bag, sword) && !piece.current(OWNER + 1, bag, sword));
		check(!piece.current(OWNER, new Bag(), sword) && !piece.current(OWNER, bag, duplicate));
		check(!piece.current(OWNER, bag, null));
		final var forged = new AiCrewTransfer.Piece(piece.ref(), piece.object(), piece.id(), piece.enchant(), piece.count() + 1, 0);
		check(!forged.current(OWNER, bag, sword));
		final var emptyHand = AiCrewTransfer.Slot.of(bag, 1, null);
		check(emptyHand.index() == 0 && emptyHand.id() == 0);
		bag.equip(sword, 0);
		check(!piece.current(OWNER, bag, sword));
		final var hand = AiCrewTransfer.Slot.of(bag, 1, null);
		check(!hand.equals(emptyHand) && hand.object() == sword.getObjectId());
		bag.equip(duplicate, 0);
		check(!hand.equals(AiCrewTransfer.Slot.of(bag, 1, null)));
		check(AiCrewTransfer.Slot.of(bag, 0, null).index() == -1);
		bag.equip(bag.piece(11, "rfinger;lfinger"), 10);
		check(AiCrewTransfer.Slot.of(bag, 3 << 10, null).index() == 11);
		bag.equip(bag.piece(12, "rfinger;lfinger"), 11);
		check(AiCrewTransfer.Slot.of(bag, 3 << 10, new AiWorth.Handover(AiCrewDesk.SLOTS[11], 120)).index() == 11);
		check(AiCrewGearDesk.snapshot("Claire", OWNER, bag, 0, "", false).get("pinned").equals(List.of()));
	}

	private static void jewelry(String part, int left)
	{
		final Bag bag = new Bag();
		final Item a = bag.piece(10, part);
		final Item b = bag.piece(10, part);
		final Item c = bag.piece(11, part);
		final AiCrewGearDesk.Request equip = AiCrewGearDesk.Request.parse("equip Claire " + a.getObjectId() + " -1 0");
		final AiCrewGearDesk.Request remove = AiCrewGearDesk.Request.parse("unequip Claire " + a.getObjectId() + " " + (left + 1) + " 0");
		check(equip.current(OWNER, bag, a));
		check(!remove.current(OWNER, bag, a));
		check(!equip.current(OWNER + 1, bag, a));
		check(!equip.current(OWNER, new Bag(), a));
		check(!equip.current(OWNER, bag, b));
		bag.equip(a, left + 1);
		check(!equip.current(OWNER, bag, a));
		check(remove.current(OWNER, bag, a));
		check(AiCrewGearDesk.Request.parse("unequip Claire " + a.getObjectId() + " -1 0").current(OWNER, bag, a));
		check(!AiCrewGearDesk.Request.parse("unequip Claire " + a.getObjectId() + " " + left + " 0").current(OWNER, bag, a));
		check(bag.slot(left) == null);
		bag.equip(b, -1);
		check(bag.slot(left) == b);
		bag.equip(c, left + 1);
		check(bag.slot(left) == b && !a.isEquipped() && !remove.current(OWNER, bag, a));
		bag.unEquipItemInBodySlotAndRecord(BodyPart.fromItem(c));
		check(bag.slot(left) == b && bag.slot(left + 1) == null);
		bag.equip(a, left);
		check(!b.isEquipped() && bag.slot(left + 1) == null);
		check(bag.getSize() == 3);
	}

	private static void gear()
	{
		final Bag bag = new Bag();
		final Item sword = bag.piece(10, "rhand");
		final Item shield = bag.piece(11, "lhand");
		final Item two = bag.piece(12, "lrhand");
		bag.equip(sword, 0);
		bag.equip(shield, 1);
		final List<Item> before = bag.worn();
		bag.equip(two, 0);
		check(bag.slot(1) == null && !sword.isEquipped() && !shield.isEquipped());
		final long now = System.currentTimeMillis();
		AiCrewGearDesk.protect(OWNER, before, now);
		check(AiCrewGearDesk.kept(shield) && AiCrewGearDesk.kept(sword) && !AiCrewGearDesk.kept(two));
		check(AiCrewGearDesk.manual(OWNER + 1, now) == null);
		check(AiCrewGearDesk.manual(OWNER, now + 1_799_999) != null);
		check(AiCrewGearDesk.manual(OWNER, now + 1_800_000) == null);
		check(!AiCrewGearDesk.kept(sword));
		bag.equip(shield, 1);
		check(!two.isEquipped() && bag.slot(0) == null);
		bag.equip(bag.piece(13, "legs"), 4);
		bag.equip(bag.piece(14, "fullarmor"), 3);
		check(bag.slot(4) == null);
		bag.equip(bag.piece(15, "hair2"), 15);
		bag.equip(bag.piece(16, "hairall"), 14);
		check(bag.slot(15) == null);
	}

	private static Henna symbol(int id, int item)
	{
		final StatSet set = new StatSet();
		set.set("dyeId", id);
		set.set("dyeItemId", item);
		for (String key : List.of("wear_fee", "wear_count", "cancel_fee", "cancel_count")) set.set(key, 1);
		return new Henna(set);
	}

	private static void pages()
	{
		final Bag bag = new Bag();
		check(AiCrewGearDesk.snapshot("Claire", OWNER, bag, 54, "", false).get("page").equals(0));
		final Item worn = bag.piece(2, "head");
		bag.equip(worn, 2);
		for (int i = 0; i < 24; i++) bag.piece(1, "none");
		final Item spare = bag.piece(5, "feet");
		bag.foreignItem();
		final Map<String, Object> first = AiCrewGearDesk.snapshot("Claire", OWNER, bag, 0, "", false);
		check(first.get("augmentations").equals(Map.of()));
		check(first.get("name").equals("Claire") && first.get("pages").equals(2) && first.get("total").equals(25));
		final List<?> gear = (List<?>) first.get("gear");
		check(gear.size() == 16 && gear.get(0).equals(List.of(0,0,0,0,0)));
		check(gear.get(2).equals(List.of(worn.getObjectId(), 2, 0, 1, 4)));
		final List<?> items = (List<?>) first.get("items");
		check(items.size() == 24 && items.get(0).equals(List.of(spare.getObjectId(), 5, 0, 1, 64)));
		final Map<String, Object> last = AiCrewGearDesk.snapshot("Claire", OWNER, bag, Integer.MAX_VALUE, "", false);
		check(last.get("page").equals(1) && ((List<?>) last.get("items")).size() == 1);
		bag.equip(spare, 6);
		check(AiCrewGearDesk.snapshot("Claire", OWNER, bag, 1, "", false).get("page").equals(0));
		final Henna[] marks = {symbol(169, 4613), null, symbol(180, 4624)};
		final Map<String, Object> marked = AiCrewGearDesk.withHenna(first, marks, 1);
		check(marked.get("henna").equals(List.of(169, 0, 180)) && marked.get("hennaSlots").equals(3));
		check(marked.get("gear").equals(gear) && marked.get("items").equals(items));
		marks[2] = null;
		check(AiCrewGearDesk.withHenna(last, marks, 1).get("hennaSlots").equals(2));
		final Map<String, Object> empty = AiCrewGearDesk.withHenna(first, new Henna[3], 0);
		check(empty.get("henna").equals(List.of(0, 0, 0)) && empty.get("hennaSlots").equals(0));
		final String json = AiConsole.json(Map.of("bag", marked));
		check(json.contains("\"henna\":[169,0,180]") && json.contains("\"hennaSlots\":3"));
		check(json.length() < 16000 && AiData.get(AiData.parseJson(json), "bag") instanceof Map);
	}

	/** Run with --augmentation from a datapack with options 1 and 2, using no database writes. */
	private static void augmentations()
	{
		final Bag bag = new Bag();
		final Piece sword = (Piece) bag.piece(129, "rhand");
		bag.equip(sword, 0);
		final Piece spare = (Piece) bag.piece(129, "rhand");
		for (int i = 0; i < 23; i++) bag.piece(129, "rhand");
		final Piece next = (Piece) bag.piece(129, "rhand");
		sword.augmentation = new Augmentation(0x00020001);
		spare.augmentation = new Augmentation(0x00010002);
		next.augmentation = new Augmentation(0x00020002);
		final Map<String, Object> first = AiCrewGearDesk.snapshot("Claire", OWNER, bag, 0, "", false);
		check(first.get("augmentations").equals(Map.of(sword.getObjectId(), 0x00020001, spare.getObjectId(), 0x00010002)));
		check(AiConsole.json(first).contains("\"" + spare.getObjectId() + "\":65538"));
		sword.augmentation = null;
		final Map<String, Object> last = AiCrewGearDesk.snapshot("Claire", OWNER, bag, 1, "", false);
		check(last.get("augmentations").equals(Map.of(next.getObjectId(), 0x00020002)));
	}

	public static void main(String[] args)
	{
		commands();
		handovers();
		jewelry("rfinger;lfinger", 10);
		jewelry("rear;lear", 8);
		gear();
		pages();
		if (Arrays.asList(args).contains("--augmentation")) augmentations();
		System.out.println("GEAR DESK TEST ALL OK");
	}
}
