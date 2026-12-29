package org.l2jmobius.gameserver.aibots;

import java.lang.ref.WeakReference;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.aibots.AiStoreLedger.Job;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.type.EtcItemType;

/** Captain's desk. A view may propose work, but cannot move items or spend MP. */
final class AiStore
{
	private static final Logger LOG = Logger.getLogger(AiStore.class.getName());
	private static final String DENIED = "Немає доступу до цієї дії.";
	private static final String STALE = "Дані змінилися. Перевір вибір ще раз.";
	private static final String FULL = "Ця заявка вже є або черга заповнена.";
	private static final String FAILED = "Не вдалося перемістити. Перевір кількість, вагу, вільні місця й стан персонажа.";
	private static final int PAGE = 36;
	private static final int RECIPES = 6;
	private static final Map<Integer, Ticket> TICKETS = new ConcurrentHashMap<>();
	private static final Map<Integer, Long> SCAN = new ConcurrentHashMap<>();
	private static final Map<Integer, Long> PLAN_AT = new ConcurrentHashMap<>();
	private static final Map<Integer, Notice> NOTIFIED = new ConcurrentHashMap<>();
	private record Notice(int job, long at) {}

	// A one-use receipt binds a click to what this player actually saw. A stale
	// quantity, recycled object id, different pack or log-in cannot reuse it.
	private record Ticket(long token, WeakReference<Player> player, int owner, int source, List<List<Number>> rows, List<Integer> team,
		List<Integer> archers, Set<Integer> recipients, List<Integer> jobs, List<String> recipes) {}

	private final AiStoreAccess access;
	private final AiStoreBox box;
	private final AiStoreLedger ledger;
	private final List<Player> workers;
	private final Player actor;
	private final int source;
	private final Player bag;
	private final int filter;
	private final int page;
	private final int craftPage;

	private AiStore(Player player, AiStoreBox storage, int src, int category, int index, int recipePage) throws SQLException
	{
		box = storage;
		actor = player;
		access = new AiStoreAccess(actor, box.getOwnerId());
		workers = access.workers();
		ledger = new AiStoreLedger(access.owner);
		bag = access.bags.get(src);
		source = bag == null ? 0 : src;
		filter = category;
		page = index;
		craftPage = recipePage;
	}

	/** Plan while the desk is closed and dispatch only previously approved work. */
	static void tick(Player owner, long now)
	{
		final int id = owner.getObjectId();
		if (!owner.isOnline() || AiBotManager.getInstance().isBot(owner) || (now < PLAN_AT.getOrDefault(id, 0L)))
		{
			return;
		}
		PLAN_AT.put(id, now + 30_000L);
		try
		{
			final AiStoreBox box = AiStoreBox.of(id);
			final Job offer;
			final Player smith;
			final String proposal;
			final AiForgeOrder approved;
			synchronized (box)
			{
				final AiStore desk = new AiStore(owner, box, 0, 0, 0, 0);
				desk.prune();
				final AiStorePlan plan = desk.plan();
				desk.ledger.save();
				offer = plan.pending();
				smith = plan.smith();
				approved = (offer != null) && (desk.ledger.forge == offer.id()) ? plan.forge(offer) : null;
				proposal = (offer != null) && offer.service() ? (offer.forge() ? "Кузня" : plan.work(offer).action()) + " · " : "";
			}
			if ((approved != null) && !approved.parts.isEmpty())
			{
				AiForgeTrip.request(owner, smith, offer.id());
				return;
			}
			AiForgeTrip.cancel(id);
			if (approved != null)
			{
				atForge(owner, smith, offer.id(), null);
				return;
			}
			final Notice last = NOTIFIED.get(id);
			if ((offer != null) && !smith.isInCombat() && !owner.isInCombat() && owner.isOnline()
				&& ((last == null) || ((last.job != offer.id()) && (now - last.at >= 120_000L))))
			{
				NOTIFIED.put(id, new Notice(offer.id(), now));
				AiSocial.whisperModel(smith, owner, proposal + offer.reason() + " Заявка №" + offer.id() + " у штабі.");
			}
		}
		catch (RuntimeException | SQLException e)
		{
			LOG.log(Level.WARNING, "Cannot plan shared store crafts for " + id, e);
		}
	}

	/** Only the current captain, current smith, original recipe and its exact remaining bill may spend.
	 * Return false while the smith needs to wait or another stage is due. */
	static boolean atForge(Player owner, Player smith, int id, Npc npc)
	{
		if (!AiForgeTrip.assigned(owner, smith) || (World.getPlayer(owner.getObjectId()) != owner)
			|| AiBotManager.getInstance().isBot(owner))
		{
			return true;
		}
		try
		{
			final AiStoreBox box = AiStoreBox.of(owner.getObjectId());
			synchronized (box)
			{
				final AiStore desk = new AiStore(owner, box, 0, 0, 0, 0);
				final Job job = desk.ledger.jobs.get(id);
				if (!desk.access.owns() || (desk.ledger.forge != id) || (job == null) || !job.forge()
					|| (job.smith() != smith.getObjectId()) || !desk.access.belongs(job.smith()))
				{
					return true;
				}
				final AiStorePlan plan = new AiStorePlan(desk.access, box, desk.ledger);
				final AiForgeOrder order = plan.forge(job);
				if ((order == null) || (plan.smith() != smith))
				{
					desk.ledger.retire(job);
					desk.ledger.save();
					return true;
				}
				if (AiStoreWork.busy(smith) || (!order.parts.isEmpty() && !AiForge.verify(smith, npc, order.parts, order.fees)))
				{
					return false;
				}
				final var step = order.step(smith);
				return (step != null) && desk.forgeStep(job, smith, order, step);
			}
		}
		catch (RuntimeException | SQLException e)
		{
			LOG.log(Level.WARNING, "Cannot complete forge order " + id, e);
			return true;
		}
	}

	private boolean forgeStep(Job job, Player smith, AiForgeOrder order, AiForgeOrder.Step step) throws SQLException
	{
		final var bill = step.bill();
		final boolean last = step.after() == null;
		ledger.begin(job);
		final boolean failed = last && (Rnd.get(100) >= order.gear.recipe().getSuccessRate());
		boolean paid = false;
		smith.reduceCurrentMp(bill.mp());
		try
		{
			paid = failed ? box.failedAttempt(smith, order.gear) : box.craft(smith, 0, bill.cost(), bill.gain());
		}
		finally
		{
			if (!paid)
			{
				smith.setCurrentMp(smith.getCurrentMp() + bill.mp());
			}
		}
		if (!paid)
		{
			ledger.record("Кузня №" + job.id() + " · операцію зупинено. Перевір склад.");
			ledger.save();
			return true;
		}
		if (!last)
		{
			ledger.restore(step.after().job(job.id(), smith));
			ledger.forge = job.id();
		}
		final String result = failed ? "Невдача · матеріали витрачено" : step.action() + " · " +
			goods(bill.gain().entrySet().stream().map(e -> List.of(e.getKey(), e.getValue())).toList());
		ledger.record("№" + job.id() + " · " + smith.getName() + " · " + result);
		ledger.save();
		if (!failed)
		{
			bill.gain().forEach((id, n) -> AiItemNotices.crafted(smith, id, n));
		}
		return last;
	}

	private AiStorePlan plan()
	{
		final AiStorePlan plan = new AiStorePlan(access, box, ledger);
		plan.propose(access, box);
		plan.requestGear(access.owner);
		return plan;
	}

	static Map<String, Object> handle(Player actor, String command)
	{
		if ((actor == null) || AiBotManager.getInstance().isBot(actor) || !actor.isOnline())
		{
			return Map.of("note", DENIED);
		}
		try
		{
			final String[] args = command.split(" ", 7);
			if ((args.length != 7) || (command.length() > 240))
			{
				return Map.of("note", STALE);
			}
			final int owner = "0".equals(args[0]) ? actor.getObjectId() : Integer.parseInt(args[0]);
			final long token = Long.parseLong(args[1]);
			final int source = Integer.parseInt(args[2]);
			final int filter = Integer.parseInt(args[3]);
			final int page = Integer.parseInt(args[4]);
			final int craftPage = Integer.parseInt(args[5]);
			if ((filter < 0) || (filter > 3) || (page < 0) || (craftPage < 0) || (source < 0) || !AiStoreAccess.allowed(actor, owner))
			{
				return Map.of("note", DENIED);
			}
			if (args[6].startsWith("desk "))
			{
				if ((owner != actor.getObjectId()) || (source != 0) || (filter != 0) || (page != 0) || (craftPage != 0))
				{
					return Map.of("desk", true, "note", DENIED);
				}
				return AiArtisanDesk.handle(actor, token, args[6].substring(5));
			}
			final AiStoreBox box = AiStoreBox.of(owner);
			synchronized (box)
			{
				if (!AiStoreAccess.allowed(actor, owner))
				{
					return Map.of("note", DENIED);
				}
				final AiStore desk = new AiStore(actor, box, source, filter, page, craftPage);
				desk.prune();
				String note = "";
				int focus = 0;
				if (source != desk.source)
				{
					note = DENIED;
				}
				else if (args[6].startsWith("view "))
				{
					focus = Integer.parseInt(args[6].substring(5));
				}
				else if (!args[6].equals("view"))
				{
					final Ticket ticket = TICKETS.remove(actor.getObjectId());
					note = (ticket == null) || (ticket.player.get() != actor) || (ticket.owner != owner) || (ticket.token != token) || (ticket.source != source)
						? STALE : desk.act(args[6], ticket);
					desk.prune();
					desk.ledger.save();
				}
				if (args[6].startsWith("spoil "))
				{
					return new AiStore(actor, box, source, filter, page, craftPage).view(note, focus);
				}
				return desk.view(note, focus);
			}
		}
		catch (NumberFormatException e)
		{
			return Map.of("note", STALE);
		}
		catch (RuntimeException | SQLException e)
		{
			LOG.log(Level.WARNING, "Shared store unavailable for " + actor.getObjectId(), e);
			return Map.of("note", "Склад недоступний. Онови та перевір журнал перед повтором.");
		}
	}

	static long augmentation(Item item)
	{
		return item.getAugmentation() == null ? 0 : Integer.toUnsignedLong(item.getAugmentation().getAugmentationId());
	}

	private List<Number> row(Item item)
	{
		return List.of(item.getObjectId(), item.getId(), item.getCount(), item.getEnchantLevel(), augmentation(item),
			AiStoreWorkshop.flag(item, ledger.scrap.containsKey(item.getObjectId())));
	}

	private Item requested(Job job)
	{
		final Item item = box.getItemByObjectId(job.object());
		return (item != null) && (item.getId() == job.type()) && (item.getEnchantLevel() == job.enchant())
			&& (augmentation(item) == job.augmentation()) ? item : null;
	}

	/** Reserve a concrete upgrade for captain approval before offering the same slot at a shop. */
	static void filterShop(Player p, List<AiCrewGear.Ware> offers)
	{
		final String name = AiCompanion.owner(p.getName());
		final Player owner = name == null ? null : World.getPlayer(name);
		if ((owner != null) && (AiCrewGearDesk.manual(p.getObjectId(), System.currentTimeMillis()) == null))
		{
			final Set<String> waiting = beforeShop(owner, p, offers);
			offers.removeIf(w -> waiting.contains(w.slot()));
		}
	}

	private static Set<String> beforeShop(Player owner, Player p, List<AiCrewGear.Ware> offers)
	{
		final Set<String> slots = new java.util.HashSet<>();
		offers.forEach(w -> slots.add(w.slot()));
		if (slots.isEmpty())
		{
			return Set.of();
		}
		try
		{
			final AiStoreBox box = AiStoreBox.of(owner.getObjectId());
			synchronized (box)
			{
				if (box.getSize() == 0)
				{
					return Set.of();
				}
				final AiStore desk = new AiStore(owner, box, 0, 0, 0, 0);
				if (desk.access.pack.get(p.getObjectId()) != p)
				{
					return Set.of();
				}
				desk.prune();
				final Set<String> waiting = new java.util.HashSet<>();
				for (Job job : desk.ledger.jobs.values())
				{
					final var gear = AiData.getGear(job.type());
					if ((job.who() == p.getObjectId()) && (job.object() > 0) && (gear != null)
						&& (desk.requested(job) != null) && AiStoreNeeds.useful(p, desk.requested(job)))
					{
						waiting.add(gear.slot());
					}
				}
				AiStorePlan plan = null;
				for (Item item : box.getItems().stream().sorted(Comparator.comparingInt(Item::getObjectId)).toList())
				{
					final var g = AiData.getGear(item.getId());
					if ((g == null) || !item.isEquipable() || !slots.contains(g.slot()) || waiting.contains(g.slot())
						|| desk.ledger.scrap.containsKey(item.getObjectId()) || desk.wanted(item.getObjectId()) || !AiStoreNeeds.useful(p, item))
					{
						continue;
					}
					if (plan == null)
					{
						plan = new AiStorePlan(desk.access, box, desk.ledger);
					}
					if (!plan.assigned(item) && desk.requestGear(p, item))
					{
						waiting.add(g.slot());
					}
				}
				desk.ledger.save();
				return waiting;
			}
		}
		catch (Exception e)
		{
			LOG.log(Level.WARNING, "Cannot check shared equipment for " + p.getName(), e);
			return slots;
		}
	}

	private boolean requestGear(Player p, Item item)
	{
		return ledger.add(new Job(ledger.next(), p.getObjectId(), p.getName(), AiStoreNeeds.GEAR_REASON, 1, item.getObjectId(),
			item.getId(), item.getEnchantLevel(), augmentation(item), 0, 0, 0, "", p.getObjectId(), 0), true);
	}

	private void prune()
	{
		if (ledger.scrap.entrySet().removeIf(e ->
		{
			final Item item = box.getItemByObjectId(e.getKey());
			return (item == null) || (item.getId() != e.getValue()) || (AiStoreWorkshop.flag(item, true) != 2);
		}))
		{
			ledger.record("Оновлено список речей на розбір");
		}
		for (Job job : List.copyOf(ledger.jobs.values()))
		{
			final Player recipient = access.members.get(job.who());
			if ((job.object() > 0) && (job.goal() == 0) && (recipient != null) && recipient.isOnline()
				&& ((job.recipient() == job.who()) || AiStoreNeeds.GEAR_REASON.equals(job.reason()))
				&& (requested(job) != null) && !AiStoreNeeds.useful(recipient, requested(job)))
			{
				ledger.retire(job);
				ledger.record("Закрито №" + job.id() + " · " + job.name() + " · спорядження вже не потрібне");
				continue;
			}
			// An offline captain's pack may not be loaded when a clan member visits.
			// Only the captain may close orders because someone left their roster.
			if ((access.owns() && (!access.belongs(job.who()) || ((job.smith() > 0) && !access.belongs(job.smith()))))
				|| ((job.object() > 0) && (requested(job) == null))
				|| ((job.scrap() > 0) && !ledger.scrap.containsKey(job.scrap())))
			{
				ledger.close(job);
				ledger.record("Закрито №" + job.id() + " · " + job.name() + " · змінився склад або доступ");
			}
		}
	}

	static String title(Item item, int n)
	{
		return item.getTemplate().getName() + (item.getEnchantLevel() > 0 ? " +" + item.getEnchantLevel() : "") + " ×" + n;
	}

	private static String goods(Object rows)
	{
		final List<String> names = new ArrayList<>();
		for (Object value : (List<?>) rows)
		{
			final var row = (List<?>) value;
			final int id = ((Number) row.get(0)).intValue();
			names.add(ItemData.getInstance().getTemplate(id).getName() + " ×" + row.get(1));
		}
		return String.join(", ", names);
	}

	private static List<Integer> ids(List<Player> players)
	{
		return players.stream().map(Player::getObjectId).sorted().toList();
	}

	private String act(String command, Ticket ticket) throws SQLException
	{
		final String[] a = command.split(" ", 4);
		if (a.length < 2)
		{
			return STALE;
		}
		final int id = Integer.parseInt(a[1]);
		final int n = (a.length > 2) ? Integer.parseInt(a[2]) : 1;
		if (n < 1)
		{
			return "Вкажи кількість від 1.";
		}
		if (a[0].equals("spoil") && (a.length == 2))
		{
			if (!access.owns() || (id < -1) || ((id > 0) && !ticket.team.contains(id)))
			{
				return DENIED;
			}
			return AiSpoilTrip.change(actor, id);
		}
		if (a[0].equals("artisans") && (a.length == 2))
		{
			if (!access.owns() || (id < 0) || (id > 2))
			{
				return DENIED;
			}
			final String message = AiArtisans.change(actor, id);
			ledger.record(message);
			return message;
		}
		if (a[0].equals("auto") && (a.length == 2))
		{
			if (!access.owns() || (id < AiStoreLedger.OFF) || (id > AiStoreLedger.ALL))
			{
				return DENIED;
			}
			final String mode = switch (id)
			{
				case AiStoreLedger.ALL -> "ресурси й зайві речі";
				case AiStoreLedger.MATERIALS -> "лише ресурси";
				default -> "вимкнено";
			};
			ledger.auto = id;
			ledger.record("Автовнески · " + mode);
			return "Автовнески · " + mode;
		}
		if (a[0].equals("order") && (a.length == 4))
		{
			final String[] pair = a[3].split(" ");
			if (pair.length != 2)
			{
				return STALE;
			}
			final int scrap = Integer.parseInt(pair[0]);
			final int smith = Integer.parseInt(pair[1]);
			final var quote = quote(id, 1, scrap, smith);
			if (!ticket.recipes.contains(terms(quote)))
			{
				return STALE;
			}
			return order(actor, id, n, scrap, smith, "Замовлення майстерні", false);
		}
		if ((a[0].equals("no") && (a.length == 2)) || ((a[0].equals("yes") || a[0].equals("break") || a[0].equals("improve")) && (a.length == 3)))
		{
			return ticket.jobs.contains(id) ? decide(a[0], ledger.jobs.get(id), n) : STALE;
		}

		final Item item = bag != null ? bag.getInventory().getItemByObjectId(id) : box.getItemByObjectId(id);
		if ((item == null) || (n > item.getCount()) || !ticket.rows.contains(row(item)))
		{
			return STALE;
		}
		final String detail = title(item, n);
		if (bag != null)
		{
			if (!a[0].equals("put") || (a.length != 3))
			{
				return DENIED;
			}
			if (!AiStoreAccess.allowed(actor, access.owner) || !box.put(bag, id, n))
			{
				return FAILED;
			}
			ledger.reconcile(bag);
			ledger.record(bag.getName() + " → склад · " + detail);
			return "Внесено · " + detail;
		}
		if (!access.owns())
		{
			if (a[0].equals("ask") && (a.length >= 3))
			{
				final String reason = a.length == 4 ? a[3].replaceAll("[\\p{Cntrl}<>]", "").strip() : "";
				if (reason.codePointCount(0, reason.length()) > 60)
				{
					return "Причина має містити до 60 символів.";
				}
				return ask(actor, item, n, reason, false);
			}
			return DENIED;
		}
		if (a[0].equals("mark") && (a.length == 2))
		{
			if (ledger.scrap.remove(id) != null)
			{
				ledger.record("Скасовано розбір · " + detail);
				return "Позначку знято";
			}
			if ((AiStoreWorkshop.flag(item, false) != 1) || wanted(id))
			{
				return "Цю річ захищено або на неї є заявка.";
			}
			ledger.scrap.put(id, item.getId());
			ledger.record("На розбір · " + detail);
			SCAN.remove(access.owner);
			return "Позначено. Для розбору потрібна окрема згода.";
		}
		if (a[0].equals("take") && (a.length == 4))
		{
			final int to = Integer.parseInt(a[3]);
			final List<Player> targets = access.targets(to);
			if (targets.isEmpty() || ((to == -1) && !ticket.team.equals(ids(targets)))
				|| ((to == -2) && !ticket.archers.equals(ids(targets))) || ((to > 0) && !ticket.recipients.contains(to)))
			{
				return STALE;
			}
			if (!give(targets, item, n))
			{
				return FAILED;
			}
			final String toWhom = String.join(", ", targets.stream().map(Player::getName).toList());
			ledger.record("Склад → " + toWhom + " · " + (targets.size() > 1 ? "кожному " : "") + detail);
			return targets.size() > 1 ? "Видано кожному по " + n + " · " + targets.size() + " осіб" : "Видано · " + detail;
		}
		return DENIED;
	}

	private boolean give(List<Player> targets, Item item, int count)
	{
		final int type = item.getId();
		final boolean stack = item.isStackable();
		if (!box.give(actor, targets, item.getObjectId(), count))
		{
			return false;
		}
		for (Player p : targets)
		{
			ledger.issued(p, stack ? p.getInventory().getItemByItemId(type) : item, count);
		}
		return true;
	}

	private boolean wanted(int object)
	{
		return ledger.jobs.values().stream().anyMatch(j -> j.object() == object);
	}

	private String ask(Player p, Item item, int n, String reason, boolean automatic)
	{
		final Job job = new Job(ledger.next(), p.getObjectId(), p.getName(), reason, n, item.getObjectId(),
			item.getId(), item.getEnchantLevel(), augmentation(item), 0, 0, 0, "", 0, 0);
		return ledger.add(job, automatic) ? "Заявку надіслано" : FULL;
	}

	private Map<String, Object> quote(int recipe, int n, int scrap, int smith)
	{
		return AiStoreWorkshop.quote(box, workers, ledger.scrap.keySet(), recipe, n, scrap, smith, 0);
	}

	private Map<String, Object> quote(Job job)
	{
		return AiStoreWorkshop.quote(box, workers, ledger.scrap.keySet(), job.recipe(), job.n(), job.scrap(), job.smith(), job.goal());
	}

	/** The available balance and current MP may change. The recipe, exact object,
	 * worker, cost, MP charge and ALL products approved by the owner may not. */
	static String terms(Map<String, Object> recipe)
	{
		final var costs = new ArrayList<>();
		for (Object row : (List<?>) recipe.get("cost"))
		{
			costs.add(((List<?>) row).subList(0, 2));
		}
		return AiConsole.json(List.of(recipe.get("id"), recipe.get("smith"), recipe.get("breakId"),
			recipe.get("mp"), costs, recipe.get("gain")));
	}

	private String order(Player p, int recipe, int n, int scrap, int smith, String reason, boolean automatic)
	{
		if ((scrap > 0) && wanted(scrap))
		{
			return "На цю річ є заявка.";
		}
		final var quote = quote(recipe, n, scrap, smith);
		final String issue = (String) quote.get("issue");
		if (!issue.isEmpty())
		{
			return issue;
		}
		final Job job = new Job(ledger.next(), p.getObjectId(), p.getName(), reason, n, 0, 0, 0, 0, recipe, scrap, smith, terms(quote), 0, 0);
		return ledger.add(job, automatic) ? "Замовлення у заявках. Матеріали ще на складі." : FULL;
	}

	private String problem(Job job, Map<String, Object> quote)
	{
		if ((job.scrap() > 0) && wanted(job.scrap()))
		{
			return "На цю річ є заявка.";
		}
		final String issue = (String) quote.get("issue");
		if (!issue.isEmpty())
		{
			return issue;
		}
		return job.terms().equals(terms(quote)) ? "" : "Умови змінилися. Створи нову заявку.";
	}

	private String decide(String action, Job job, int n) throws SQLException
	{
		if (job == null)
		{
			return STALE;
		}
		if (action.equals("no") && (access.owns() || (actor.getObjectId() == job.who())))
		{
			if (ledger.forge == job.id())
			{
				PLAN_AT.remove(access.owner);
			}
			ledger.close(job);
			ledger.record((access.owns() ? "Відхилено" : "Відкликано") + " №" + job.id() + " · " + job.name());
			return "Заявку закрито";
		}
		if (!access.owns() || (n > job.n()) || ((job.scrap() > 0) != action.equals("break")) || !access.belongs(job.who()))
		{
			return DENIED;
		}
		if (job.service() != action.equals("improve"))
		{
			return DENIED;
		}
		final AiStorePlan current = job.goal() > 0 ? new AiStorePlan(access, box, ledger) : null;
		if ((current != null) && !current.current(job))
		{
			ledger.retire(job);
			return "Потреби загону змінилися. Переглянь оновлений план.";
		}
		if (job.forge())
		{
			if ((n != 1) || (ledger.forge != 0) || (current == null) || (current.forge(job) == null)
				|| !AiForgeTrip.assigned(actor, current.smith()))
			{
				return STALE;
			}
			ledger.forge = job.id();
			ledger.record("Погоджено №" + job.id() + " · " + job.reason());
			PLAN_AT.remove(access.owner);
			return "Погоджено одну спробу. Коваль візьметься за роботу, щойно звільниться.";
		}
		final String detail;
		final boolean done;
		if (job.service())
		{
			final AiStoreWork work = current == null ? null : current.work(job);
			if ((work == null) || (n != 1))
			{
				return STALE;
			}
			final var quote = work.quote(current.smith());
			detail = work.action() + " · " + work.subject() + " · " + goods(quote.get("cost"));
			ledger.begin(job);
			done = box.improve(current.smith(), work);
		}
		else if (job.object() > 0)
		{
			final Player p = access.members.get(job.who());
			final Item item = requested(job);
			if ((item == null) || (p == null) || (item.getCount() < n))
			{
				return STALE;
			}
			detail = "Видано · " + p.getName() + " · " + title(item, n);
			ledger.begin(job);
			done = give(List.of(p), item, n);
		}
		else
		{
			if (n != job.n())
			{
				return STALE;
			}
			final var quote = quote(job);
			final String issue = problem(job, quote);
			if (!issue.isEmpty())
			{
				return issue;
			}
			detail = quote.get("by") + " · " + goods(quote.get("cost")) + " → " + goods(quote.get("gain"));
			ledger.begin(job);
			done = AiStoreWorkshop.execute(box, workers, ledger.scrap.keySet(), job.recipe(), n, job.scrap(), job.smith(), job.goal());
		}
		if (!done)
		{
			ledger.restore(job);
			return job.object() > 0 ? FAILED : "Замовлення не виконано. Перевір майстра, ресурси й місце на складі.";
		}
		if (job.goal() > 0)
		{
			ledger.snoozed.remove(job.key()); // A successful step may be needed again for another member.
		}
		ledger.scrap.remove(job.scrap());
		ledger.record("№" + job.id() + " · " + detail);
		return (job.service() || (job.object() > 0)) ? detail : "Готово. Результат на складі.";
	}

	private Map<String, Object> describe(Job job, AiStorePlan plan)
	{
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", job.id());
		out.put("who", job.name());
		out.put("reason", job.reason());
		out.put("n", job.n());
		if (job.forge())
		{
			final var order = plan == null ? null : plan.forge(job);
			if (order == null)
			{
				out.put("issue", STALE);
			}
			else
			{
				final var quote = order.quote(plan.smith(), box, ledger.forge == job.id());
				out.put("craft", quote);
				out.put("issue", quote.get("issue"));
			}
		}
		else if (job.service())
		{
			final var work = plan == null ? null : plan.work(job);
			if (work == null)
			{
				out.put("issue", STALE);
			}
			else
			{
				final var quote = work.quote(plan.smith());
				out.put("craft", quote);
				out.put("issue", quote.get("issue"));
			}
		}
		else if (job.object() > 0)
		{
			out.put("item", row(requested(job)));
			out.put("issue", access.members.containsKey(job.who()) ? "" : "Персонаж зараз поза грою.");
		}
		else
		{
			final var quote = quote(job);
			out.put("craft", quote);
			out.put("issue", problem(job, quote));
		}
		return out;
	}

	private void suggest(List<Map<String, Object>> recipes, AiStorePlan plan)
	{
		final long now = System.currentTimeMillis();
		if (!access.owns() || (box.getSize() == 0) || (ledger.jobs.size() >= AiStoreLedger.LIMIT - 4)
			|| (now - SCAN.getOrDefault(access.owner, 0L) < 30_000))
		{
			return;
		}
		SCAN.put(access.owner, now);
		for (var need : AiStoreNeeds.suggest(workers, box.getItems().stream().filter(item -> !plan.assigned(item)).toList(), recipes, ledger.scrap.keySet()))
		{
			final Player p = access.members.get(need.who());
			if ((p == null) || (need.n() < 1) || !AiBotManager.getInstance().isBot(p))
			{
				continue;
			}
			if (need.objectId() > 0)
			{
				final Item item = box.getItemByObjectId(need.objectId());
				if ((item != null) && (need.n() <= item.getCount()) && !ledger.scrap.containsKey(need.objectId()))
				{
					if (AiStoreNeeds.GEAR_REASON.equals(need.reason()))
					{
						if (!wanted(item.getObjectId()))
						{
							requestGear(p, item);
						}
					}
					else
					{
						ask(p, item, need.n(), need.reason(), true);
					}
				}
			}
			else if (plan.spare(quote(need.recipe(), need.n(), need.breakId(), need.smith())))
			{
				order(p, need.recipe(), need.n(), need.breakId(), need.smith(), need.reason(), true);
			}
		}
	}

	private static int category(Item item)
	{
		if (item.isEquipable())
		{
			return 2;
		}
		if (item.isPotion() || item.isElixir() || AiBrain.isShot(item.getId()) || AiBrain.isArrow(item.getId()) || (item.getItemType() instanceof EtcItemType type && switch (type)
		{
			case SHOT, ARROW, SCRL_ENCHANT_WP, SCRL_ENCHANT_AM, BLESS_SCRL_ENCHANT_WP, BLESS_SCRL_ENCHANT_AM, SCROLL -> true;
			default -> false;
		}))
		{
			return 1;
		}
		return 3;
	}

	private Map<String, Object> view(String note, int focus) throws SQLException
	{
		final var recipes = AiStoreWorkshop.recipes(box, workers, ledger.scrap.keySet());
		final AiStorePlan plan = access.owns() ? plan() : null;
		if (plan != null)
		{
			suggest(recipes, plan);
		}
		ledger.save();
		final Map<String, Object> out = new LinkedHashMap<>();
		access.describe(out);
		if (access.owns())
		{
			out.put("auto", ledger.auto);
			out.put("artisans", AiArtisans.describe(actor));
			out.put("plan", plan.show(focus, Integer.MAX_VALUE));
		}
		final var inventory = bag == null ? box.getItems() : bag.getInventory().getItems();
		final var items = inventory.stream().filter(i -> ((filter == 0) || (category(i) == filter)) && ((bag == null) || AiStoreBox.canPut(bag, i)))
			.sorted(Comparator.comparingInt(AiStore::category).thenComparingInt(Item::getId).thenComparingInt(Item::getObjectId)).toList();
		final int pages = Math.max(1, (items.size() + PAGE - 1) / PAGE);
		final int current = Math.min(page, pages - 1);
		final List<List<Number>> rows = items.stream().skip(current * PAGE).limit(PAGE).map(this::row).toList();
		final int craftPages = Math.max(1, (recipes.size() + RECIPES - 1) / RECIPES);
		final int craft = Math.min(craftPage, craftPages - 1);
		final var shown = List.copyOf(recipes.subList(craft * RECIPES, Math.min((craft + 1) * RECIPES, recipes.size())));
		final var breaks = recipes.scrapPages(RECIPES);
		final var jobs = ledger.jobs.values().stream().filter(j -> access.owns() || (j.who() == actor.getObjectId())).toList();
		final long token = ThreadLocalRandom.current().nextLong(1, 1L << 52);
		out.put("source", source);
		out.put("filter", filter);
		out.put("token", token);
		out.put("page", current);
		out.put("pages", pages);
		out.put("total", items.size());
		out.put("items", rows);
		out.put("adena", box.getInventoryItemCount(57, -1));
		out.put("index", items.stream().map(Item::getId).toList());
		out.put("craftPage", craft);
		out.put("craftPages", craftPages);
		out.put("recipes", shown);
		out.put("breaks", breaks);
		out.put("craftIndex", recipes.products());
		out.put("jobs", jobs.stream().map(j -> describe(j, plan)).toList());
		out.put("log", ledger.log);
		out.put("note", note);
		// A CreatureSay frame is at most 65535 bytes including UTF-16 text.
		// Keep the full navigation list, plus the selected goal and its neighbors.
		if ((plan != null) && (AiConsole.json(out).length() > 32000))
		{
			out.put("plan", plan.show(focus, 4));
		}
		// Shed optional cross-page links next, never the approval details.
		if (AiConsole.json(out).length() > 32000)
		{
			out.put("breaks", breaks.stream().filter(link -> rows.stream().anyMatch(r -> r.getFirst().equals(link.getFirst()))).toList());
			if (AiConsole.json(out).length() > 32000)
			{
				out.remove("craftIndex");
				out.remove("index");
				if ((plan != null) && (AiConsole.json(out).length() > 32000))
				{
					out.put("plan", plan.show(focus, 0));
					if (AiConsole.json(out).length() > 32000)
					{
						out.put("log", List.of());
						if (AiConsole.json(out).length() > 32000)
						{
							out.put("plan", Map.of("by", "", "rows", List.of(), "note", "Забагато заявок. Спершу переглянь чергу."));
						}
					}
				}
			}
		}
		if (access.owns() && (AiConsole.json(out).length() > 32000))
		{
			final Map<String, Object> small = new LinkedHashMap<>();
			((Map<?, ?>) out.get("artisans")).forEach((k, v) -> small.put(k.toString(), v));
			small.put("books", List.of(Map.of("name", "Коваль", "active", false, "unavailable", true, "recipes", List.of())));
			out.put("artisans", small);
		}
		TICKETS.put(actor.getObjectId(), new Ticket(token, new WeakReference<>(actor), access.owner, source, rows, ids(access.targets(-1)),
			ids(access.targets(-2)), Set.copyOf(access.members.keySet()), jobs.stream().map(Job::id).toList(),
			shown.stream().map(AiStore::terms).toList()));
		return out;
	}
}
