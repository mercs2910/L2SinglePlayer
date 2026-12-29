package org.l2jmobius.gameserver.aibots;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** One resource order per captain. Only actual loot advances the counter. A delivery moves existing surplus in town. */
final class AiArtisanMission
{
	private static final String ITEM = "ArtisanGoalItem", QUOTA = "ArtisanGoalQuota", START = "ArtisanGoalStart";
	private static final String STOP = "ArtisanGoalStop", DONE = "ArtisanGoalDone";
	static final List<Integer> MATERIALS = List.of(1869, 1870, 1872, 1864, 1865, 1866, 1867, 1868, 1871, 1873, 1874, 1875, 1876, 1877);
	private static final Map<Integer, Delivery> RETURNS = new ConcurrentHashMap<>();

	private AiArtisanMission()
	{
	}

	// The roster can change during a return. Never keep a bot or a player object alive for a pending delivery.
	private static final class Leg
	{
		volatile boolean arrived;
		long retry;
	}

	private static final class Delivery
	{
		final Map<Integer, Leg> legs = new ConcurrentHashMap<>();
		final boolean hold;

		Delivery(boolean hold, List<AiBot> workers)
		{
			this.hold = hold;
			update(workers, true);
		}

		void update(List<AiBot> workers, boolean includeNew)
		{
			final var active = new HashSet<Integer>();
			for (var bot : workers)
			{
				final Player p = bot.getPlayer();
				if ((p != null) && p.isOnline())
				{
					active.add(p.getObjectId());
					if (includeNew)
					{
						legs.computeIfAbsent(p.getObjectId(), k -> new Leg());
					}
				}
			}
			legs.keySet().retainAll(active);
		}

		boolean pending()
		{
			return legs.values().stream().anyMatch(leg -> !leg.arrived);
		}
	}

	static void clear()
	{
		RETURNS.clear();
	}

	static void departures()
	{
		RETURNS.keySet().removeIf(id ->
		{
			final Player owner = World.getPlayer(id);
			return (owner == null) || !owner.isOnline();
		});
	}

	private static boolean supported(int id)
	{
		return MATERIALS.contains(id) && AiClanStock.pooled(id) && !AiBag.expensive(id) && !AiData.getFarmMobs(id).isEmpty();
	}

	static int cargo(Player captain)
	{
		return captain == null ? 0 : captain.getVariables().getInt(ITEM, 0);
	}

	static int priority(Player captain)
	{
		final int item = cargo(captain);
		return ((item == 0) || AiSpoilTrip.active(captain) || RETURNS.containsKey(captain.getObjectId())) ? 0 : item;
	}

	private static long count(Player captain, int item)
	{
		if (item == 0) return 0;
		final long total = AiArtisanLog.collected(captain, item);
		return total < 0 ? -1 : Math.max(0, total - captain.getVariables().getLong(START, 0));
	}

	static Map<String, Object> describe(Player captain)
	{
		final var vars = captain.getVariables();
		synchronized (vars)
		{
			final int item = cargo(captain);
			final int quota = vars.getInt(QUOTA, 0);
			final long count = count(captain, item);
			final boolean stop = vars.getBoolean(STOP, false);
			final boolean done = (item != 0) && (vars.getBoolean(DONE, false) || (count >= quota));
			final var delivery = RETURNS.get(captain.getObjectId());
			final boolean returning = (delivery != null) && delivery.pending();
			final String note;
			if (count < 0)
				note = "Історія здобичі тимчасово недоступна. Очікуємо на відновлення.";
			else if (AiSpoilTrip.active(captain))
				note = "Під час спільного походу маршрут обирає капітан.";
			else if (returning)
				note = "Повертаються до міста для здачі надлишків.";
			else if (done && stop)
				note = delivery == null ? "Ціль виконано. Очікується повернення." : "Ціль виконано. Чекають у місті на нову ціль або скасування.";
			else if (done)
				note = "Ціль виконано. Збір триває.";
			else if (item == 0)
				note = "Вільне полювання. Обери ресурс для пріоритетного збору.";
			else
				note = "Рахуємо здобич від призначення цілі. Маршрут залежить від рівня й безпеки групи.";
			return Map.of("item", item, "quota", quota, "count", Math.max(0, count), "stop", stop, "done", done, "note", note,
				"options", MATERIALS.stream().filter(AiArtisanMission::supported).toList(), "returning", returning);
		}
	}

	static String set(Player captain, int item, int quota, boolean stop)
	{
		if (AiSpoilTrip.active(captain)) return "Спершу заверши похід на спойл.";
		if ((item != 0) && (!supported(item) || (quota < 1) || (quota > 9999)))
			return "Обери доступний ресурс і кількість від 1 до 9999.";
		final var vars = captain.getVariables();
		synchronized (vars)
		{
			final long baseline = item == 0 ? 0 : AiArtisanLog.collected(captain, item);
			if (baseline < 0) return "Історію здобичі ще не завантажено. Спробуй пізніше.";
			vars.set(START, baseline);
			vars.set(QUOTA, item == 0 ? 0 : quota);
			vars.set(STOP, (item != 0) && stop);
			vars.set(DONE, false);
			vars.set(ITEM, item);
			vars.saveNow();
			RETURNS.remove(captain.getObjectId());
			final String message = item == 0 ? "Ціль скасовано." : "Нова ціль · " + AiData.getGood(item).name() + " × " + quota;
			AiArtisanLog.event(captain, "work", message);
			return message;
		}
	}

	/** Queue the current roster only. Workers perform the actual transfer on their own tick, only after arrival. */
	static String send(Player captain)
	{
		if (AiSpoilTrip.active(captain)) return "Спершу заверши похід на спойл.";
		final var workers = AiArtisans.members(captain);
		if (workers.isEmpty()) return "Немає активних добувачів.";
		final var vars = captain.getVariables();
		synchronized (vars)
		{
			final var old = RETURNS.get(captain.getObjectId());
			if ((old != null) && old.pending()) return "Добувачі вже повертаються до міста.";
			final boolean hold = vars.getBoolean(DONE, false) && vars.getBoolean(STOP, false);
			RETURNS.put(captain.getObjectId(), new Delivery(hold, workers));
			final String message = "Доручено повернутися до міста й здати надлишки матеріалів.";
			AiArtisanLog.event(captain, "work", message);
			return message;
		}
	}

	/** The roster lock is held here. Never open the store or move inventory in this method. */
	static boolean sync(Player captain, List<AiBot> workers)
	{
		final int id = captain.getObjectId();
		final var vars = captain.getVariables();
		synchronized (vars)
		{
			final int item = cargo(captain);
			final boolean stop = vars.getBoolean(STOP, false);
			if ((item != 0) && !vars.getBoolean(DONE, false) && (count(captain, item) >= vars.getInt(QUOTA, 0)))
			{
				vars.set(DONE, true);
				vars.saveNow();
				AiArtisanLog.event(captain, "work", stop ? "Ціль виконано. Повертаємося до міста." : "Ціль виконано. Збір триває.");
			}
			final boolean hold = (item != 0) && stop && vars.getBoolean(DONE, false);
			final var delivery = RETURNS.get(id);
			if (workers.isEmpty())
			{
				RETURNS.remove(id);
				return false;
			}
			if (hold && ((delivery == null) || !delivery.hold))
			{
				RETURNS.put(id, new Delivery(true, workers));
				return true;
			}
			if (delivery == null) return false;
			delivery.update(workers, delivery.hold);
			if (delivery.hold || delivery.pending()) return true;
			RETURNS.remove(id, delivery);
			return false;
		}
	}

	/** Recheck after acquiring the warehouse lock in case the captain cancelled an outstanding return. */
	static boolean pending(Player captain, Player worker)
	{
		final var delivery = RETURNS.get(captain.getObjectId());
		final var leg = delivery == null ? null : delivery.legs.get(worker.getObjectId());
		return (leg != null) && !leg.arrived && !AiSpoilTrip.active(captain);
	}

	static String activity(AiBot bot, Player p)
	{
		final var delivery = RETURNS.get(AiArtisans.ownerId(bot));
		final var leg = delivery == null ? null : delivery.legs.get(p.getObjectId());
		if ((leg == null) || AiSpoilTrip.traveling(bot)) return null;
		if (leg.arrived) return delivery.hold ? "Чекає в місті" : "Чекає на групу";
		return p.isInsideZone(ZoneId.PEACE) ? "Здає надлишки" : "Повертається на склад";
	}

	static boolean tick(AiBot bot, Player p)
	{
		if (RETURNS.isEmpty()) return false;
		final var delivery = RETURNS.get(AiArtisans.ownerId(bot));
		final var leg = delivery == null ? null : delivery.legs.get(p.getObjectId());
		if (leg == null) return false;
		final Player captain = AiArtisans.owner(bot);
		final long now = System.currentTimeMillis();
		if ((captain == null) || AiSpoilTrip.active(captain) || !AiCrewGear.free(p) || p.isTeleporting() || p.isAttackingNow()
			|| p.isCastingNow() || p.isCrafting() || p.isInCrystallize() || p.isFishing() || p.isInDuel()
			|| bot.isEscaping() || bot.getHunt().isFleeing() || bot.getCombat().isGroupBusy() || AiSupplyShare.partyInDanger(bot, p)
			|| AiClanDuty.busy(bot) || AiRaid.busy(bot) || AiSiege.busy(bot) || AiFestival.busy(bot) || (AiMeet.of(bot) != null)
			|| AiBattleLoot.busy(p, now) || bot.getQuest().professionActive() || bot.getQuest().isPartyQuest()
			|| ((bot.getQuest().forced() > 0) && !bot.getQuest().forcedOver()))
		{
			return false;
		}
		// The combat flag stays on after the last hit. Stop auto-targeting during this gap or a busy camp never lets us leave.
		bot.setHunting(false);
		if (p.isInCombat()) return true;
		if (!p.isInsideZone(ZoneId.PEACE))
		{
			leg.arrived = false;
			if (now < leg.retry) return true;
			bot.stand();
			final int town = AiRoutes.nearestTownAnyDistance(p.getX(), p.getY());
			final AiData.Town center = town < 0 ? null : AiData.getTowns().get(town);
			if ((center == null) || (AiClanDuty.travel(bot, p, center.x(), center.y(), center.z(), 100, "склад") != 0))
			{
				leg.retry = now + 60_000;
				AiArtisanLog.event(captain, "alert", p.getName() + " шукає безпечну дорогу до міста.");
			}
			return true;
		}
		if (p.isMoving())
		{
			bot.halt();
			p.stopMove(null);
		}
		if (!leg.arrived)
		{
			if (!AiStoreAuto.deliver(captain, bot, p) && (RETURNS.get(captain.getObjectId()) == delivery))
			{
				AiArtisanLog.event(captain, "alert", p.getName() + " не зміг здати всі надлишки. Перевір склад.");
			}
			leg.arrived = true;
			if (!delivery.hold && !delivery.pending()) RETURNS.remove(captain.getObjectId(), delivery);
		}
		return true;
	}
}
