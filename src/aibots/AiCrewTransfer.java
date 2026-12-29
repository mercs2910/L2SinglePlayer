package org.l2jmobius.gameserver.aibots;

import java.lang.ref.WeakReference;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.Weapon;
import org.l2jmobius.gameserver.entity.item.enums.BodyPart;
import org.l2jmobius.gameserver.entity.item.enums.ItemLocation;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** Right-click handovers. A single-use preview binds the exact object, player session and crew.
 * The client never supplies a destination player ID, item template, grade, slot or comparison. */
final class AiCrewTransfer
{
	private static final Logger LOG = Logger.getLogger(AiCrewTransfer.class.getName());
	private static final String STALE = "Річ або склад загону змінилися. Вибери річ ще раз.";
	private static final String BUSY = "Персонаж зараз не може обмінюватися речами.";
	private static final String DENIED = "Цю річ не можна передати.";
	private static final String NO_ROOM = "Перевір вагу й вільні місця в сумці.";
	private static final String PIN = "AdenCrewPin";
	private static final Map<Integer, Ticket> TICKETS = new ConcurrentHashMap<>();

	private AiCrewTransfer()
	{
	}

	/** The pin travels neither with an item returned to the captain nor with a death drop.
	 * Refer to a player's existing variables instead of querying the database for every item. */
	static boolean pinned(Item item)
	{
		if ((item == null) || !gear(item) || ((item.getItemLocation() != ItemLocation.INVENTORY) && (item.getItemLocation() != ItemLocation.PAPERDOLL)))
		{
			return false;
		}
		final Player p = World.getPlayer(item.getOwnerId());
		return (p != null) && (p.getInventory().getItemByObjectId(item.getObjectId()) == item)
			&& (p.getVariables().getInt(PIN + item.getObjectId(), 0) == item.getId());
	}

	private static void pin(Player p, Item item, boolean set)
	{
		final String key = PIN + item.getObjectId();
		if (set)
		{
			p.getVariables().set(key, item.getId());
		}
		else
		{
			p.getVariables().remove(key);
		}
		if (!p.getVariables().saveNow())
		{
			p.getVariables().storeMe();
		}
	}

	/** An approved SA craft replaces the weapon object. Carry the old choice across that replacement. */
	static void replaced(Player p, Item old, Item result)
	{
		final String key = PIN + old.getObjectId();
		if (p.getVariables().getInt(key, 0) == old.getId())
		{
			p.getVariables().remove(key);
			pin(p, result, true);
		}
	}

	private static boolean gear(Item item)
	{
		return !item.isStackable() && (AiCrewGearDesk.mask(item) != 0);
	}

	record Request(String action, long request, long token, String name, int number, boolean pin)
	{
		static Request parse(String command)
		{
			if (command.length() > 160)
			{
				return null;
			}
			final String[] a = command.split(" ", -1);
			final boolean peek = a[0].equals("peek");
			if (a.length != (peek ? 4 : 6))
			{
				return null;
			}
			try
			{
				final long request = Long.parseLong(a[1]);
				final long token = peek ? 0 : Long.parseLong(a[2]);
				final String name = a[peek ? 2 : 3];
				final int number = Integer.parseInt(a[peek ? 3 : 4]);
				final boolean pin = !peek && a[5].equals("1");
				if ((request < 0) || (number <= 0) || name.isBlank() || (!peek && ((token <= 0) || (!pin && !a[5].equals("0")))))
				{
					return null;
				}
				final boolean valid = switch (a[0])
				{
					case "peek" -> true;
					case "give", "wear" -> !name.equals("0");
					case "put", "take", "unpin", "all" -> name.equals("0") && !pin;
					default -> false;
				};
				return valid ? new Request(a[0], request, token, name, number, pin) : null;
			}
			catch (NumberFormatException e)
			{
				return null;
			}
		}

		boolean allows(boolean mine, boolean gear, boolean stack, int count, int recipients)
		{
			if ((number <= 0) || (recipients <= 0) || ((long) number * recipients > count) || (pin && !gear))
			{
				return false;
			}
			if (!stack && ((number != 1) || (count != 1) || (recipients != 1)))
			{
				return false;
			}
			return switch (action)
			{
				case "all" -> mine && stack;
				case "wear" -> mine && gear && (recipients == 1);
				case "give", "put" -> mine && (recipients == 1);
				case "unpin" -> !mine && gear && (recipients == 1);
				case "take" -> !mine && (recipients == 1);
				default -> false;
			};
		}
	}

	/** A ring goes in an empty slot first. The chosen slot is also the one shown in the comparison. */
	record Slot(int index, int object, int id, int enchant)
	{
		static Slot of(Inventory bag, int mask, AiWorth.Handover estimate)
		{
			Slot best = null;
			for (int i = 0; i < AiCrewDesk.SLOTS.length; i++)
			{
				if ((mask & (1 << i)) == 0)
				{
					continue;
				}
				final Item item = bag.getPaperdollItem(AiCrewDesk.SLOTS[i]);
				if (item == null)
				{
					return new Slot(i, 0, 0, 0);
				}
				if ((best == null) || ((estimate != null) && (estimate.paperdoll() == AiCrewDesk.SLOTS[i])))
				{
					best = new Slot(i, item.getObjectId(), item.getId(), item.getEnchantLevel());
				}
			}
			return best == null ? new Slot(-1, 0, 0, 0) : best;
		}
	}

	/** Some changes also clear another slot. Require explicit confirmation for those even if the model
	 * values the incoming piece higher, then reject any changed loadout or lost supply of arrows. */
	private static String displaced(Player p, Item item)
	{
		final Inventory bag = p.getInventory();
		final Item right = bag.getPaperdollItem(Inventory.PAPERDOLL_RHAND);
		final Item left = bag.getPaperdollItem(Inventory.PAPERDOLL_LHAND);
		final Item chest = bag.getPaperdollItem(Inventory.PAPERDOLL_CHEST);
		final Item hair = bag.getPaperdollItem(Inventory.PAPERDOLL_HAIR);
		final BodyPart part = item.getTemplate().getBodyPart();
		if (p.isWearingFormalWear() && AiSocial.handPiece(item))
		{
			return "Зніме парадне вбрання";
		}
		return switch (part)
		{
			case LR_HAND -> (left != null) && !left.isStackable() ? "Зніме щит" : "";
			case L_HAND -> (right != null) && (right.getTemplate().getBodyPart() == BodyPart.LR_HAND) ? "Зніме зброю" : "";
			case FULL_ARMOR -> bag.getPaperdollItem(Inventory.PAPERDOLL_LEGS) != null ? "Зніме поножі" : "";
			case LEGS -> (chest != null) && (chest.getTemplate().getBodyPart() == BodyPart.FULL_ARMOR) ? "Зніме броню" : "";
			case HAIRALL -> bag.getPaperdollItem(Inventory.PAPERDOLL_HAIR2) != null ? "Зніме прикрасу" : "";
			case HAIR2 -> (hair != null) && (hair.getTemplate().getBodyPart() == BodyPart.HAIRALL) ? "Зніме прикрасу" : "";
			case ALLDRESS -> "Зніме обладунки й зброю";
			default -> "";
		};
	}

	private record Advice(Slot old, List<Slot> worn, String reason, long gain)
	{
		static Advice of(Player p, Item item)
		{
			final List<Slot> worn = new ArrayList<>();
			for (int i = 0; i < AiCrewDesk.SLOTS.length; i++)
			{
				final Item piece = p.getInventory().getPaperdollItem(AiCrewDesk.SLOTS[i]);
				if (piece != null)
				{
					worn.add(new Slot(i, piece.getObjectId(), piece.getId(), piece.getEnchantLevel()));
				}
			}
			final AiWorth.Handover estimate = AiWorth.handover(p, item);
			final Slot old = Slot.of(p.getInventory(), AiCrewGearDesk.mask(item), estimate);
			final boolean known = (estimate != null) && (old.index() >= 0) && (estimate.paperdoll() == AiCrewDesk.SLOTS[old.index()]);
			final String side = displaced(p, item);
			final boolean empty = (item.getTemplate() instanceof Weapon w) && w.isBow() && (AiCrewGear.quiver(p, item) <= 0);
			final long gain = known && side.isEmpty() && !empty ? estimate.gain() : 0;
			final String reason = !side.isEmpty() ? side + (empty ? " · немає стріл" : "") : empty ? "Немає стріл"
				: !known ? "Без оцінки" : gain > 0 ? "Краще" : "Без покращення";
			return new Advice(old, List.copyOf(worn), reason, gain);
		}

		boolean current(Advice actual)
		{
			return old.equals(actual.old()) && worn.equals(actual.worn()) && reason.equals(actual.reason());
		}
	}

	private record Member(WeakReference<Player> session, Advice advice)
	{
	}

	/** Identity comparison also rejects a recycled object ID and a re-login using the same name. */
	record Piece(WeakReference<Item> ref, int object, int id, int enchant, int count, int augmentation)
	{
		private static int augmentation(Item item)
		{
			final var value = item.getAugmentation();
			return value == null ? 0 : value.getAugmentationId();
		}

		static Piece of(Item item)
		{
			return new Piece(new WeakReference<>(item), item.getObjectId(), item.getId(), item.getEnchantLevel(), item.getCount(), augmentation(item));
		}

		boolean current(int owner, Inventory bag, Item item)
		{
			return (item != null) && (ref.get() == item) && (bag.getItemByObjectId(object) == item) && (item.getOwnerId() == owner)
				&& (item.getItemLocation() == ItemLocation.INVENTORY) && (item.getId() == id) && (item.getCount() == count)
				&& (count > 0) && (item.getEnchantLevel() == enchant)
				&& (augmentation == augmentation(item));
		}
	}

	private record Ticket(long token, long request, long until, WeakReference<Player> owner, String source, Piece piece,
		Map<String, Member> members, boolean pinned)
	{
	}

	static Map<String, Object> handle(Player owner, String command)
	{
		final Request req = Request.parse(command);
		if (req == null)
		{
			return answer(0, STALE, true, !command.startsWith("peek "));
		}
		final boolean read = req.action().equals("peek");
		try
		{
			if (!online(owner) || AiBotManager.getInstance().isBot(owner))
			{
				return answer(req.request(), BUSY, true, !read);
			}
			if (read)
			{
				return preview(owner, req);
			}
			final Ticket ticket = TICKETS.get(owner.getObjectId());
			if ((ticket == null) || (ticket.owner().get() != owner) || (ticket.request() != req.request()) || (ticket.token() != req.token())
				|| !TICKETS.remove(owner.getObjectId(), ticket) || (ticket.until() < System.currentTimeMillis()))
			{
				return answer(req.request(), STALE, true, true);
			}
			return apply(owner, req, ticket);
		}
		catch (RuntimeException | SQLException ex)
		{
			LOG.log(Level.WARNING, "Crew item request failed for " + owner.getObjectId(), ex);
			return answer(req.request(), "Перевір обидві сумки перед повтором. Не вдалося підтвердити дію.", true, !read);
		}
	}

	private static Map<String, Object> answer(long request, String message, boolean error, boolean done)
	{
		return Map.of("request", request, "message", message, "error", error, "done", done);
	}

	private static boolean online(Player p)
	{
		return (p != null) && p.isOnline() && (World.getPlayer(p.getObjectId()) == p);
	}

	private static boolean active(Player owner, AiBot bot, Player p)
	{
		return (bot != null) && online(p) && (p != owner) && (bot.getPlayer() == p) && bot.isSpawned()
			&& AiCompanion.serving(bot) && owner.getName().equalsIgnoreCase(AiCompanion.owner(bot));
	}

	private static boolean ready(Player p)
	{
		return online(p) && AiAct.canUseItems(p) && p.getAccessLevel().allowTransaction() && !p.isInOlympiadMode()
			&& (PlayerConfig.ALT_GAME_KARMA_PLAYER_CAN_TRADE || (p.getKarma() == 0)) && !p.isJailed() && !p.isInsideZone(ZoneId.JAIL)
			&& !p.isTeleporting() && !p.isProcessingRequest() && !p.isProcessingTransaction() && (p.getActiveTradeList() == null)
			&& !p.isInStoreMode() && !p.isEnchanting() && !p.isInCrystallize() && (p.getActiveEnchantItemId() == Player.ID_NONE);
	}

	private static String blocked(Player from, Player to, Item item, int count)
	{
		if (!ready(from) || !ready(to))
		{
			return BUSY;
		}
		if ((from.getInstanceId() != to.getInstanceId()) || (to.calculateDistance3D(from) > AiSocial.TRADE_RANGE))
		{
			return "Занадто далеко.";
		}
		if ((AiQuestLab.is(from.getName()) != AiQuestLab.is(to.getName())) || !to.getInventory().canManipulateWithItemId(item.getId()))
		{
			return DENIED;
		}
		if (!to.getInventory().validateCapacity(item) || !to.getInventory().validateWeight((long) item.getTemplate().getWeight() * count))
		{
			return NO_ROOM;
		}
		if (item.isStackable() && !AiStoreBox.fits(to.getInventory().getInventoryItemCount(item.getId(), -1), count,
			item.getId() == Inventory.ADENA_ID ? Inventory.MAX_ADENA : Integer.MAX_VALUE))
		{
			return "Забагато предметів в одній купці.";
		}
		return "";
	}

	private static boolean transferable(Player from, Item item)
	{
		final AiBot bot = AiBotManager.getInstance().getBot(from.getName());
		return ((bot == null) || !AiRaid.reservedLoot(bot, item)) && !AiClanStock.heldForClan(from).contains(item.getObjectId())
			&& !item.isQuestItem() && !item.isTimeLimitedItem() && !item.getTemplate().isPetItem() && item.isAvailable(from, true, false)
			&& from.getInventory().canManipulateWithItemId(item.getId()) && from.validateItemManipulation(item.getObjectId(), ItemProcessType.TRANSFER)
			&& (from.checkItemManipulation(item.getObjectId(), item.getCount(), "crew handover") == item)
			&& !AiCompanionKit.keeps(from, item.getId(), item.getObjectId()) && !AiCrystal.held(item.getObjectId()) && !AiClanBring.carried(item.getObjectId())
			&& !AiBazaar.listedObjects(from.getObjectId()).contains(item.getObjectId());
	}

	private static String wearIssue(Player p, Item item, int slot)
	{
		if (!gear(item))
		{
			return "Не спорядження.";
		}
		if (item.getTemplate().getCrystalType().getLevel() > AiBrain.gradeForLevel(p.getLevel()))
		{
			return "Замалий рівень.";
		}
		final String why = AiCrewGearDesk.problem(p, item, true, slot);
		return why == null ? "" : why;
	}

	private static Map<String, Object> preview(Player owner, Request req)
	{
		TICKETS.remove(owner.getObjectId());
		final Map<String, AiBot> crew = crew(owner);
		final boolean mine = req.name().equals("0");
		final AiBot source = crew.get(req.name());
		final Player from = mine ? owner : source == null ? null : source.getPlayer();
		if (!mine && !active(owner, source, from))
		{
			return answer(req.request(), STALE, true, false);
		}
		final Item item = from.getInventory().getItemByObjectId(req.number());
		if ((item == null) || (item.getItemLocation() != ItemLocation.INVENTORY) || (item.getOwnerId() != from.getObjectId())
			|| (item.getCount() <= 0) || (World.findObject(item.getObjectId()) != item))
		{
			return answer(req.request(), STALE, true, false);
		}
		final Piece piece = Piece.of(item);
		final boolean gear = gear(item);
		final boolean pinned = pinned(item);
		final boolean canMove = transferable(from, item);
		final String put = mine && AiStoreBox.canPut(owner, item) ? "" : "Цю річ не можна покласти на склад.";
		final String take = mine ? "" : !canMove ? DENIED : blocked(from, owner, item, 1);
		if ((!canMove && !put.isEmpty() && !pinned) || (!take.isEmpty() && !pinned))
		{
			return answer(req.request(), !take.isEmpty() ? take : DENIED, true, false);
		}

		final List<Object> people = new ArrayList<>();
		final Map<String, Member> members = new LinkedHashMap<>();
		for (AiBot bot : crew.values())
		{
			final Player p = bot.getPlayer();
			if (!active(owner, bot, p))
			{
				return answer(req.request(), STALE, true, false);
			}
			final Advice advice = mine && gear ? Advice.of(p, item) : null;
			members.put(p.getName(), new Member(new WeakReference<>(p), advice));
			if (!mine)
			{
				continue;
			}
			final String issue = canMove ? blocked(owner, p, item, 1) : DENIED;
			final Slot old = gear ? advice.old() : new Slot(-1, 0, 0, 0);
			final String wear = wearIssue(p, item, old.index());
			final long gain = gear && wear.isEmpty() ? advice.gain() : 0;
			final String reason = gear ? advice.reason() : "";
			people.add(Map.of("name", p.getName(), "title", AiCompanion.title(p.getName()), "level", p.getLevel(),
				"stock", p.getInventory().getInventoryItemCount(item.getId(), -1), "old", List.of(old.id(), old.enchant()),
				"gain", gain, "reason", reason, "blocked", issue, "wear", wear));
		}
		if (!piece.current(from.getObjectId(), from.getInventory(), item))
		{
			return answer(req.request(), STALE, true, false);
		}
		final long token = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
		TICKETS.put(owner.getObjectId(), new Ticket(token, req.request(), System.currentTimeMillis() + 60_000L,
			new WeakReference<>(owner), req.name(), piece, Map.copyOf(members), pinned));
		final Map<String, Object> snap = new LinkedHashMap<>(answer(req.request(), "", false, false));
		snap.put("token", token);
		snap.put("source", req.name());
		snap.put("object", piece.object());
		snap.put("item", piece.id());
		snap.put("enchant", piece.enchant());
		snap.put("count", piece.count());
		snap.put("gear", gear);
		snap.put("stack", item.isStackable());
		snap.put("pinned", pinned);
		snap.put("people", people);
		snap.put("put", put);
		snap.put("take", take);
		return snap;
	}

	private static Map<String, AiBot> crew(Player owner)
	{
		final Map<String, AiBot> crew = new LinkedHashMap<>();
		for (AiBot bot : AiCrew.crew(owner))
		{
			final Player p = bot.getPlayer();
			if (p != null)
			{
				crew.put(p.getName(), bot);
			}
		}
		return crew;
	}

	private static Map<String, Object> apply(Player owner, Request req, Ticket ticket) throws SQLException
	{
		final boolean mine = ticket.source().equals("0");
		final Member source = ticket.members().get(ticket.source());
		final Player from = mine ? owner : source == null ? null : source.session().get();
		final Item item = ticket.piece().ref().get();
		if ((from == null) || (item == null))
		{
			return answer(req.request(), STALE, true, true);
		}
		// Same lock order as the shared store: box, exact item, then inventory.
		final AiStoreBox box = AiStoreBox.of(owner.getObjectId());
		synchronized (box)
		{
			synchronized (item)
			{
				if (!online(owner) || !ticket.piece().current(from.getObjectId(), from.getInventory(), item) || (World.findObject(item.getObjectId()) != item)
					|| (pinned(item) != ticket.pinned()) || (ticket.until() < System.currentTimeMillis()))
				{
					return answer(req.request(), STALE, true, true);
				}
				final boolean put = req.action().equals("put");
				final boolean all = req.action().equals("all");
				final Map<String, AiBot> current = crew(owner);
				if (!req.allows(mine, gear(item), item.isStackable(), item.getCount(), all ? current.size() : 1))
				{
					return answer(req.request(), STALE, true, true);
				}
				if (put)
				{
					return deposit(owner, box, item, req);
				}
				if (!ticket.members().keySet().equals(current.keySet()))
				{
					return answer(req.request(), STALE, true, true);
				}
				final List<Player> targets = new ArrayList<>();
				for (var entry : current.entrySet())
				{
					final Player p = ticket.members().get(entry.getKey()).session().get();
					if (!active(owner, entry.getValue(), p))
					{
						return answer(req.request(), STALE, true, true);
					}
					if (all || (mine && req.name().equals(entry.getKey())))
					{
						targets.add(p);
					}
				}
				if (!mine)
				{
					targets.add(owner);
				}
				if (req.action().equals("unpin") && ticket.pinned())
				{
					pin(from, item, false);
					return answer(req.request(), "Закріплення знято.", false, true);
				}
				if (targets.isEmpty() || req.action().equals("unpin") || !transferable(from, item))
				{
					return answer(req.request(), DENIED, true, true);
				}
				for (Player p : targets)
				{
					final String issue = blocked(from, p, item, req.number());
					if (!issue.isEmpty())
					{
						return answer(req.request(), p.getName() + " · " + issue, true, true);
					}
				}
				final Player to = targets.getFirst();
				if (item.isStackable())
				{
					if (!box.shareStack(from, targets, item, req.number()))
					{
						return answer(req.request(), "Не вдалося передати. Перевір кількість і вільне місце.", true, true);
					}
					final String label = !mine ? "Забрано" : all ? "Роздано кожному" : AiCompanion.title(to.getName()) + " · передано";
					return answer(req.request(), label + " ×" + req.number() + ".", false, true);
				}
				synchronized (to.getInventory())
				{
					return single(from, to, current.get(req.name()), req, ticket, item);
				}
			}
		}
	}

	private static Map<String, Object> deposit(Player owner, AiStoreBox box, Item item, Request req) throws SQLException
	{
		if (!AiStoreAccess.allowed(owner, owner.getObjectId()) || !AiStoreBox.canPut(owner, item))
		{
			return answer(req.request(), "Цю річ не можна покласти на склад.", true, true);
		}
		final AiStoreLedger ledger = new AiStoreLedger(owner.getObjectId());
		final String detail = item.getName() + " ×" + req.number();
		if (!box.put(owner, item.getObjectId(), req.number()))
		{
			return answer(req.request(), "Перевір кількість і вільне місце на складі.", true, true);
		}
		ledger.reconcile(owner);
		ledger.record(owner.getName() + " → склад · " + detail);
		ledger.save();
		return answer(req.request(), "На складі · " + detail, false, true);
	}

	private static Map<String, Object> single(Player from, Player to, AiBot bot, Request req, Ticket ticket, Item item)
	{
		final boolean wear = req.action().equals("wear");
		final boolean take = req.action().equals("take");
		final int object = item.getObjectId();
		int slot = -1;
		if (wear)
		{
			final Advice advice = ticket.members().get(req.name()).advice();
			if ((advice == null) || !advice.current(Advice.of(to, item)))
			{
				return answer(req.request(), STALE, true, true);
			}
			slot = advice.old().index();
			final String issue = wearIssue(to, item, slot);
			if (!issue.isEmpty())
			{
				return answer(req.request(), issue, true, true);
			}
		}
		if (from.transferItem(ItemProcessType.TRANSFER, object, 1, to.getInventory(), to) != item)
		{
			return answer(req.request(), STALE, true, true);
		}
		if (take)
		{
			AiCrewGear.claimed(to, object);
			if (ticket.pinned())
			{
				pin(from, item, false);
			}
			return answer(req.request(), "Річ у твоїй сумці.", false, true);
		}
		final String title = AiCompanion.title(to.getName());
		if (gear(item))
		{
			// "Bag" is also a manual decision. Do not auto-wear, redistribute or sell it on the next tick.
			bot.manualGear();
			AiCrewGearDesk.protect(to.getObjectId(), List.of(item), System.currentTimeMillis());
			if (req.pin() != pinned(item))
			{
				pin(to, item, req.pin());
			}
			if (wear)
			{
				final String issue = AiCrewGearDesk.change(bot, to, new AiCrewGearDesk.Request("equip", to.getName(), object, slot, 0), item);
				if (issue != null)
				{
					// A core veto after a successful handover must never trigger a second transfer.
					return answer(req.request(), title + " · передано в сумку, не вдягнено. " + issue, true, true);
				}
			}
		}
		return answer(req.request(), title + (wear ? " · вдягнено" : " · передано в сумку") + (req.pin() ? " й закріплено." : "."), false, true);
	}
}
