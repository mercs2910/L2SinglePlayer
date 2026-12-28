/*
 * L2_Bot_Build - AI bots for L2J Mobius CT_0 Interlude.
 * Core 06.12 - the consumables between the bots (Core 05.12, split out of AiSupply on Core 06.12 - the file limit, CLAUDE.md 3.3):
 * a bot short of a consumable asks its party and its clan (sold at the reference price or given), the spare of a donor, the danger of
 * a party (a supply run waits for it), the lots of the Market cheaper than the town.
 * Logic file: no core calls - getters of Player; the deals go through AiSocial (giveItem, giveAdena, say) and AiBazaar (take).
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.network.enums.ChatType;

/** Core 05.12 (user quiz 05.12): the consumables of the party, the clan and the Market - see {@link AiSupply}. */
final class AiSupplyShare
{
	private static final Logger LOGGER = Logger.getLogger(AiSupplyShare.class.getName());

	private AiSupplyShare()
	{
	}

	// ---------------------------------------------------------------- party and clan

	/** Core 07.12 (user quiz 07.12: "may share once, 10-30 % of its current stock at random"): the share of the donor's stock, percent. */
	static final int SHARE_MIN_PCT = 10;
	static final int SHARE_MAX_PCT = 30;
	/**
	 * Core 07.12 ("once"): ms a donor of an item does not give it again, a bot that got it by a share does not give it on, and a donor
	 * does not ask its own for it (it goes to a merchant) - the 06-07.12 run: Fenka gave Fenis 3 130 Beast Soulshots and asked them back 4 s later.
	 */
	static final long SHARE_PAUSE_MS = 30 * 60_000L;
	/** Core 07.12: "name|item" -> until (ms): the bot gave the item / got the item by a share. In memory only. */
	private static final Map<String, Long> GAVE = new ConcurrentHashMap<>();
	private static final Map<String, Long> GOT = new ConcurrentHashMap<>();

	/**
	 * How much of a consumable a bot of the party / clan gives: Core 07.12 (user quiz 07.12) - a random {@value #SHARE_MIN_PCT}-
	 * {@value #SHARE_MAX_PCT} % of what it holds now (was: all above 3 h of its own use - an empty meter gave the whole stock away).
	 */
	static int spareOf(Player p, int itemId)
	{
		final int bag = p.getInventory().getInventoryItemCount(itemId, -1);
		final int available = (bag > 0) && AiShotMarket.graded(itemId) ? Math.min(bag, AiShotMarket.unlisted(p, itemId)) : bag;
		return share(available, sharePercent());
	}

	/** Core 07.12: a random share, {@value #SHARE_MIN_PCT}..{@value #SHARE_MAX_PCT} % both included. */
	static int sharePercent()
	{
		return SHARE_MIN_PCT + Rnd.get((SHARE_MAX_PCT - SHARE_MIN_PCT) + 1);
	}

	/** Core 07.12: {@code percent} % of {@code have}, rounded down; nothing held - 0. */
	static int share(long have, int percent)
	{
		return have <= 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, (have * Math.max(0, percent)) / 100);
	}

	/** Core 07.12: the bot may give the item now - it has not given it and not got it by a share for {@value #SHARE_PAUSE_MS} ms. */
	static boolean mayGive(String name, int itemId, long now)
	{
		return !paused(GAVE, name, itemId, now) && !paused(GOT, name, itemId, now);
	}

	/** Core 07.12: the bot may ask its party / clan for the item now - it has not given it for {@value #SHARE_PAUSE_MS} ms. */
	static boolean mayAsk(String name, int itemId, long now)
	{
		return !paused(GAVE, name, itemId, now);
	}

	/** Core 07.12: {@code donor} gave {@code asker} the item at {@code now} - both are paused for it ({@link #mayGive}, {@link #mayAsk}). */
	static void noteShare(String donor, String asker, int itemId, long now)
	{
		GAVE.values().removeIf(until -> until <= now);
		GOT.values().removeIf(until -> until <= now);
		GAVE.put(donor + "|" + itemId, now + SHARE_PAUSE_MS);
		GOT.put(asker + "|" + itemId, now + SHARE_PAUSE_MS);
	}

	private static boolean paused(Map<String, Long> map, String name, int itemId, long now)
	{
		final Long until = map.get(name + "|" + itemId);
		return (until != null) && (until > now);
	}

	/**
	 * Core 06.12b: the farthest a donor may stand from the asker (3D distance, game units) - {@code AiSocial.giveItem} and
	 * {@code AiSocial.giveAdena} refuse a hand-over farther than 150, so a donor beyond it is never chosen.
	 */
	static final int HAND_OVER_RANGE = 150;

	/** Core 06.12b: a candidate donor as numbers only - its spare of the item and its 3D distance to the asker. */
	record Offer(int spare, double distance)
	{
	}

	/**
	 * Core 06.12b (user quiz 06.12, "only the ones near"): the order to ask the donors in - only those within {@link #HAND_OVER_RANGE} with
	 * at least {@code minSpare}, the most spare first; an equal spare - the nearer first, then the earlier in the list. @return indices into
	 * {@code offers}, empty when nobody near has enough
	 */
	static int[] donorOrder(List<Offer> offers, int minSpare)
	{
		final List<Integer> idx = new ArrayList<>();
		for (int i = 0; i < offers.size(); i++)
		{
			final Offer o = offers.get(i);
			if ((o.distance() <= HAND_OVER_RANGE) && (o.spare() >= minSpare))
			{
				idx.add(i);
			}
		}
		idx.sort((a, b) ->
		{
			final Offer x = offers.get(a);
			final Offer y = offers.get(b);
			if (x.spare() != y.spare())
			{
				return Integer.compare(y.spare(), x.spare());
			}
			if (Double.compare(x.distance(), y.distance()) != 0)
			{
				return Double.compare(x.distance(), y.distance());
			}
			return Integer.compare(a, b);
		});
		final int[] out = new int[idx.size()];
		for (int i = 0; i < out.length; i++)
		{
			out[i] = idx.get(i);
		}
		return out;
	}

	/**
	 * User 05.12 round 2: a bot short of a consumable asks its party and its clan first - sold at the reference price when the asker can pay
	 * twice that, else as a gift. Core 06.12b (user quiz 06.12): only a bot standing near ({@link #HAND_OVER_RANGE}) gives, the one with the
	 * most to spare first; a hand-over that fails - the next one; nobody near with enough - the asker asks in the chat. Core 07.12 (user
	 * quiz 07.12): a donor gives {@link #spareOf} once - for {@value #SHARE_PAUSE_MS} ms it does not give the item again nor ask for it, and
	 * the receiver does not give it on. @return how many it got
	 */
	static int askShare(AiBot asker, Player me, AiSupply.Line l)
	{
		final int need = Math.max(0, l.target() - l.have());
		final long now = System.currentTimeMillis();
		if ((need <= 0) || !mayAsk(me.getName(), l.itemId(), now))
		{
			return 0; // Core 07.12: it gave this item away lately - a merchant, not the party.
		}
		final Set<Player> people = new HashSet<>();
		if (me.isInParty())
		{
			people.addAll(me.getParty().getMembers());
		}
		if (me.getClan() != null)
		{
			for (AiBot b : AiClan.bots(me.getClan()))
			{
				if (b.getPlayer() != null)
				{
					people.add(b.getPlayer());
				}
			}
		}
		final List<Player> players = new ArrayList<>();
		final List<Offer> offers = new ArrayList<>();
		for (Player p : people)
		{
			final AiBot b = p == me ? null : AiBotManager.getInstance().getBot(p.getName());
			if ((b == null) || p.isDead() || !b.isSpawned() || AiCompanion.serving(b))
			{
				continue; // A live player is asked in words only. Companion (09.12, owner quiz): on service she is no supply donor.
			}
			if (!mayGive(p.getName(), l.itemId(), now))
			{
				continue; // Core 07.12: gave it or got it by a share lately - once.
			}
			final double distance = p.calculateDistance3D(me);
			if (distance > HAND_OVER_RANGE)
			{
				continue; // Too far to hand over (AiSocial.giveItem) - not counted at all.
			}
			players.add(p);
			offers.add(new Offer(spareOf(p, l.itemId()), distance));
		}
		final ChatType where = me.isInParty() ? ChatType.PARTY : ChatType.CLAN;
		for (int i : donorOrder(offers, Math.max(1, l.urgentBelow())))
		{
			final Player donor = players.get(i);
			final int n = Math.min(need, offers.get(i).spare());
			final long sum = (long) n * l.price();
			final boolean pays = me.getAdena() >= (sum * 2);
			final int got = AiSocial.giveItem(donor, me, l.itemId(), n);
			if (got <= 0)
			{
				continue; // Busy in a deal, moved away - the next one.
			}
			noteShare(donor.getName(), me.getName(), l.itemId(), System.currentTimeMillis());
			if (pays)
			{
				AiSocial.giveAdena(me, donor, (int) Math.min(Integer.MAX_VALUE, (long) got * l.price()));
			}
			AiSocial.say(donor, where, pays ? pick("держи " + got + " " + AiSupply.name(l.itemId()) + ", по " + l.price(), "скинул " + got + ", с тебя " + ((long) got * l.price())) : pick("держи " + got + " " + AiSupply.name(l.itemId()) + ", потом сочтёмся", "бери " + got + ", не надо денег"));
			asker.event("supply", "взял" + asker.getPersona().g("", "а") + " у " + donor.getName() + " " + AiSupply.name(l.itemId()) + " x" + got + (pays ? " за " + ((long) got * l.price()) + " адены" : " в подарок"));
			LOGGER.info("AiBot: " + asker.getName() + " got " + AiSupply.name(l.itemId()) + " x" + got + " from " + donor.getName() + (pays ? " for " + ((long) got * l.price()) + " adena" : " as a gift") + ".");
			return got;
		}
		if (me.isInParty() || (me.getClan() != null))
		{
			AiSocial.say(me, where, pick("у кого есть " + AiSupply.name(l.itemId()) + "? куплю по " + l.price(), "кончаются " + AiSupply.name(l.itemId()) + ", продайте кто может", "нужны " + AiSupply.name(l.itemId()) + " - есть у кого лишние?"));
		}
		return 0;
	}

	/** The party is in serious danger: a member (alive, near) below half HP or the bot itself under attack - nobody leaves now. */
	static boolean partyInDanger(AiBot bot, Player me)
	{
		if (bot.isUnderAttack())
		{
			return true;
		}
		if (!me.isInParty())
		{
			return false;
		}
		for (Player m : me.getParty().getMembers())
		{
			if ((m != me) && !m.isDead() && (m.calculateDistance3D(me) < 3000) && (m.getCurrentHp() < (m.getMaxHp() * 0.5)))
			{
				return true;
			}
		}
		return false;
	}

	// ---------------------------------------------------------------- the Market

	/** A lot can contain several lines for the same item with different prices or payment methods. */
	record Listing(AiBazaar.Lot lot, AiBazaar.Line line, long unit)
	{
	}

	static List<Listing> offers(List<AiBazaar.Lot> lots, int buyerId, String name, int itemId, int maxUnit)
	{
		final List<Listing> offers = new ArrayList<>();
		for (AiBazaar.Lot lot : lots)
		{
			if ((lot.kind != AiBazaar.Kind.SELL) || !lot.perUnit || (lot.ownerId == buyerId) || !lot.visibleTo(name))
			{
				continue;
			}
			for (AiBazaar.Line line : lot.lines)
			{
				final long price = line.unitAdena;
				if ((line.itemId == itemId) && (price > 0) && line.unitItems.isEmpty() && (price < maxUnit))
				{
					offers.add(new Listing(lot, line, price));
				}
			}
		}
		offers.sort(java.util.Comparator.comparingLong(Listing::unit));
		return offers;
	}

	/**
	 * User 05.12 round 1 ("they buy on the Market"): per-unit adena lots of the item below {@code maxUnit} each (the GM shop's or the
	 * merchant's price - the Market only when it is cheaper), the cheapest first, from the bag's {@code budget}. @return how many bought
	 */
	static int buyOnMarket(AiBot bot, Player me, int itemId, int count, int maxUnit, long budget)
	{
		if ((count <= 0) || (maxUnit <= 1) || (budget <= 0))
		{
			return 0;
		}
		int bought = 0;
		long money = budget;
		final List<Listing> offers;
		synchronized (AiBazaar.LOCK)
		{
			offers = offers(AiBazaar.lotsFor(bot.getName()), me.getObjectId(), me.getName(), itemId, maxUnit);
		}
		for (Listing offer : offers)
		{
			if ((bought >= count) || (money < offer.unit()))
			{
				break;
			}
			final AiBazaar.Lot lot = offer.lot();
			final int n;
			synchronized (AiBazaar.LOCK)
			{
				// The previous purchase may have removed an earlier line of this same lot.
				final int index = lot.lines.indexOf(offer.line());
				if (index < 0)
				{
					continue;
				}
				n = (int) Math.min(Math.min(count - bought, AiBazaar.available(lot)[index]), money / offer.unit());
				if ((n <= 0) || !AiBazaar.takeExact(me, lot.id, index, itemId, n, offer.unit()).ok())
				{
					continue;
				}
			}
			bought += n;
			money -= n * offer.unit();
			bot.event("market", "купил" + bot.getPersona().g("", "а") + " на рынке у " + lot.owner + ": " + AiSupply.name(itemId) + " x" + n + " по " + offer.unit());
		}
		return bought;
	}

	private static String pick(String... options)
	{
		return options[Rnd.get(options.length)];
	}
}
