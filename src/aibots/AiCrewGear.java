/*
 * Local (captain's brigade, 24.12): the crew earns its gear. A piece dropped in the field goes to the one it helps most (the captain first),
 * and in a town everybody sells what nobody wears and buys what he lacks with his own adena. Nothing is given for free.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.enums.CategoryType;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.type.WeaponType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

final class AiCrewGear
{
	/** Handed over within this distance. */
	private static final int NEAR = 2000;
	/** A piece the receiver could not take or put on is offered to him again after this. */
	private static final long AGAIN_MS = 5 * 60_000L;
	private static final long TOWN_MS = 30_000L;
	/** One of them comments a find at most this often. */
	private static final long TALK_MS = 3 * 60_000L;
	private static final int ARROWS = 1500;
	private static final int FEW_ARROWS = 200;
	private static final int SHOTS = 600;
	/** Until then an archer fights with a dagger or a sword like everybody, unless a good bow drops. */
	static final int BOW_LEVEL = 20;
	/** B grade and up: no shop sells it, only drops. */
	private static final int SHOP_GRADES = 3;
	/** Lesser Healing Potion. */
	private static final int POTION = 1060;
	private static final int POTIONS = 20;
	static final int ROAD_MONEY = 5000;

	/** The captain's object id -> the pieces that are his own: had before, bought, traded or worn once. */
	private static final Map<Integer, Set<Integer>> OWN = new ConcurrentHashMap<>();
	/** The captain's object id -> the pieces that came to him in the field. */
	private static final Map<Integer, Set<Integer>> FOUND = new ConcurrentHashMap<>();
	/** "piece>receiver" -> when tried. */
	private static final Map<String, Long> TRIED = new ConcurrentHashMap<>();
	private static final Map<Integer, Long> TOWN_AT = new ConcurrentHashMap<>();
	private static final Map<Integer, Long> TALKED_AT = new ConcurrentHashMap<>();
	private static final Map<String, Integer> DREAMS = new ConcurrentHashMap<>();

	/** A piece a shop sells: the slot of {@link AiBrain#SLOTS}, what it is worth to him and its price. */
	record Ware(int id, String slot, long score, long price)
	{
	}

	private record One(AiBot bot, Player player, AiBrain.Profile profile, long[] worn)
	{
		static One of(AiBot bot, Player p)
		{
			final AiBrain.Profile profile = AiSocial.profile(p);
			return new One(bot, p, profile, AiSocial.equippedScores(p, profile));
		}
	}

	private AiCrewGear()
	{
	}

	/** Every few seconds, AiCrewPack.tick. */
	static void tick(Player owner, long now)
	{
		look(owner);
		share(owner, now);
		for (AiBot bot : AiCrew.crew(owner))
		{
			final Player p = bot.getPlayer();
			if (free(p) && !p.isInCombat() && p.isInsideZone(ZoneId.PEACE) && ((now - TOWN_AT.getOrDefault(p.getObjectId(), 0L)) > TOWN_MS))
			{
				TOWN_AT.put(p.getObjectId(), now);
				town(owner, bot, p);
			}
		}
	}

	static boolean free(Player p)
	{
		return !p.isDead() && !AiSocial.handsLocked(p) && !p.isProcessingTransaction() && (p.getActiveTradeList() == null) && !p.isInStoreMode();
	}

	// ---------------------------------------------------------------- the drops

	/** What of the captain's bag is a find: a new piece that came outside of a town. What he bought, traded or wore is his own. */
	private static void look(Player owner)
	{
		final Set<Integer> own = OWN.get(owner.getObjectId());
		final Set<Integer> found = FOUND.computeIfAbsent(owner.getObjectId(), k -> ConcurrentHashMap.newKeySet());
		final Set<Integer> mine = own != null ? own : ConcurrentHashMap.newKeySet();
		for (Item item : owner.getInventory().getItems())
		{
			if (AiData.getGear(item.getId()) == null)
			{
				continue;
			}
			if ((own == null) || item.isEquipped() || (owner.isInsideZone(ZoneId.PEACE) && !found.contains(item.getObjectId())))
			{
				mine.add(item.getObjectId());
				found.remove(item.getObjectId());
			}
			else if (!mine.contains(item.getObjectId()))
			{
				found.add(item.getObjectId());
			}
		}
		OWN.put(owner.getObjectId(), mine);
	}

	/** Taking a piece back is an explicit choice, even in the field. */
	static void claimed(Player owner, int object)
	{
		final Set<Integer> own = OWN.get(owner.getObjectId());
		if (own != null)
		{
			own.add(object);
		}
		final Set<Integer> found = FOUND.get(owner.getObjectId());
		if (found != null)
		{
			found.remove(object);
		}
	}

	private static void share(Player owner, long now)
	{
		TRIED.values().removeIf(at -> (now - at) > AGAIN_MS);
		final Set<Integer> found = FOUND.get(owner.getObjectId());
		final List<One> all = new ArrayList<>();
		all.add(One.of(null, owner));
		AiCrew.near(owner, NEAR).stream().filter(b -> free(b.getPlayer())).forEach(b -> all.add(One.of(b, b.getPlayer())));
		for (One from : all)
		{
			if (!free(from.player()))
			{
				continue;
			}
			for (Item item : from.player().getInventory().getItems())
			{
				final AiData.Gear g = item.isEquipped() ? null : AiData.getGear(item.getId());
				if ((g == null) || (g.temp() > 0) || !item.isTradeable() || AiCrewGearDesk.kept(item) || ((from.bot() == null) && !found.contains(item.getObjectId())))
				{
					continue;
				}
				final long[] gains = all.stream().mapToLong(o -> (o != from) && TRIED.containsKey(item.getObjectId() + ">" + o.player().getObjectId()) ? 0 : gain(o, item, g)).toArray();
				if ((gains[0] < AiWorth.REAL) && (from.bot() != null))
				{
					gains[0] = 0; // The captain is not loaded with things for later.
				}
				final int to = taker(gains);
				if ((to < 0) || ((to == 0) && ((from.bot() == null) || !free(owner))) || TRIED.containsKey(item.getObjectId() + ">" + all.get(to).player().getObjectId()))
				{
					continue; // Nobody needs it, or the captain keeps it.
				}
				final One one = all.get(to);
				if ((gains[to] < AiWorth.REAL) && ((gains[to] <= gains[all.indexOf(from)]) || ((from.bot() == null) && later(from, g, item))))
				{
					continue; // For later: it waits as well where it is.
				}
				if ((one.bot() != null) && (one.player().isCastingNow() || one.player().isAttackingNow()))
				{
					continue; // The next look: he puts it on at once.
				}
				TRIED.put(item.getObjectId() + ">" + one.player().getObjectId(), now);
				if (give(owner, from, one, item, now))
				{
					return; // One piece at a look: what he wears has changed.
				}
			}
		}
	}

	/** Pure (test): who takes the piece - the captain (the first) whenever it helps him, else the one it helps most; -1 - nobody. */
	static int taker(long[] gains)
	{
		int best = -1;
		for (int i = 0; i < gains.length; i++)
		{
			if ((gains[i] > 0) && ((best < 0) || (gains[i] > gains[best])))
			{
				best = i;
			}
			if (best == 0)
			{
				return 0;
			}
		}
		return best;
	}

	/** How much stronger the piece makes him (millionths); below {@link AiWorth#REAL} - no use now, but he will wear it: a part of a better set, or the next grade. */
	private static long gain(One one, Item item, AiData.Gear g)
	{
		final Player p = one.player();
		if (((one.bot() != null) && (AiCrewGearDesk.manual(p.getObjectId(), System.currentTimeMillis()) != null)) || !AiSocial.wearable(p, item))
		{
			return 0;
		}
		if (g.kind().equals("BOW") && archer(one.profile()) && (p.getLevel() < BOW_LEVEL) && (p.getActiveWeaponItem() != null) && !p.getActiveWeaponItem().isBow())
		{
			final AiData.Gear held = AiData.getGear(p.getActiveWeaponItem().getId());
			return (g.grade() == 0) && ((held == null) || (g.price() >= (held.price() * 3L))) ? g.price() : 0; // A good early bow is worth a try.
		}
		// The captain fights with what he likes: a better one of the same kind is his, whatever his class.
		final AiData.Gear mine = (one.bot() != null) || (p.getActiveWeaponInstance() == null) ? null : AiData.getGear(p.getActiveWeaponInstance().getId());
		final long gain = AiWorth.gain(p, one.profile(), g, item, (mine != null) && g.slot().equals("weapon") && mine.kind().equals(g.kind()));
		return (gain > 0) || (one.bot() == null) || !later(one, g, item) ? gain : 1;
	}

	/** The same for a piece nobody has yet ({@link AiCrewWish}); {@code bot} - {@code null} for the captain. */
	static long wants(AiBot bot, Player p, AiData.Gear g)
	{
		if ((g.temp() > 0) || !wearable(p, g.id()) || ((bot != null) && (AiCrewGearDesk.manual(p.getObjectId(), System.currentTimeMillis()) != null)))
		{
			return 0;
		}
		final AiData.Gear mine = (bot != null) || (p.getActiveWeaponInstance() == null) ? null : AiData.getGear(p.getActiveWeaponInstance().getId());
		return AiWorth.gain(p, AiSocial.profile(p), g, null, (mine != null) && g.slot().equals("weapon") && mine.kind().equals(g.kind()));
	}

	/** A piece of the next grade for his class he has nothing like. */
	private static boolean later(One one, AiData.Gear g, Item item)
	{
		if ((g.grade() != (AiBrain.gradeForLevel(one.player().getLevel()) + 1)) || (AiBrain.score(g, one.profile(), 99) <= 0))
		{
			return false;
		}
		return one.player().getInventory().getItems().stream().filter(i -> i != item).map(i -> AiData.getGear(i.getId())).noneMatch(h -> (h != null) && h.slot().equals(g.slot()) && (h.grade() == g.grade()) && (AiBrain.score(h, one.profile(), 99) >= AiBrain.score(g, one.profile(), 99)));
	}

	private static boolean give(Player owner, One from, One to, Item item, long now)
	{
		final String name = item.getTemplate().getName();
		final Player p = to.player();
		if (from != to)
		{
			synchronized (item)
			{
				if (item.isEquipped() || AiCrewGearDesk.kept(item) || ((from.bot() == null) && OWN.getOrDefault(owner.getObjectId(), Set.of()).contains(item.getObjectId())) || !AiBag.roomFor(p, item.getId()) || !p.getInventory().validateWeight(item.getTemplate().getWeight())
					|| (from.player().transferItem(ItemProcessType.TRANSFER, item.getObjectId(), 1, p.getInventory(), p) == null))
				{
					return false;
				}
			}
		}
		if (to.bot() == null)
		{
			AiCrew.note(owner, "Здобич твоя: " + name + " (передає " + AiCompanion.title(from.player().getName()) + "). Краща за те, що на тобі.");
			return true;
		}
		wear(to.bot(), p);
		if (!item.isEquipped())
		{
			if (from != to)
			{
				AiCrew.note(owner, "Здобич: " + name + " поки береже " + AiCompanion.title(p.getName()) + ", знадобиться згодом.");
			}
			return true;
		}
		AiCrew.note(owner, "Здобич: " + name + " дістається тому, кому потрібніше: " + AiCompanion.title(p.getName()) + ".");
		if ((now - TALKED_AT.getOrDefault(owner.getObjectId(), 0L)) > TALK_MS)
		{
			TALKED_AT.put(owner.getObjectId(), now);
			AiCrew.say(owner, p.getName(), "из добычи вещь отдали тебе (не капитану), она лучше твоей: " + name + ". Порадуйся в своём стиле, название не переводи", "О, " + name + "! Саме те, що треба.");
		}
		return true;
	}

	/** Puts on the best of his bag; a new bow gets its arrows first (his own adena), without them it stays in the bag. */
	private static void wear(AiBot bot, Player p)
	{
		final AiBrain.Profile profile = AiSocial.profile(p);
		if (archer(profile))
		{
			for (Item bow : p.getInventory().getItems())
			{
				final AiData.Gear g = bow.isEquipped() || (bow.getItemType() != WeaponType.BOW) ? null : AiData.getGear(bow.getId());
				if ((g != null) && (AiWorth.gain(p, profile, g, bow, false) >= AiWorth.REAL))
				{
					arrows(p, g.grade(), FEW_ARROWS);
				}
			}
		}
		bot.equipBestNow();
	}

	private static boolean archer(AiBrain.Profile profile)
	{
		return profile.weapons().contains("BOW");
	}

	/** Arrows in his bag for that bow. */
	static int quiver(Player p, Item bow)
	{
		final AiData.Gear g = AiData.getGear(bow.getId());
		return g == null ? 0 : p.getInventory().getInventoryItemCount(AiBrain.arrowFor(g.grade()), -1);
	}

	/** Half of the arrows of a fellow who has some to spare. @return got them */
	static boolean borrow(Player owner, Player p, int id)
	{
		for (AiBot b : AiCrew.near(owner, NEAR))
		{
			final Player from = b.getPlayer();
			final Item have = from == p ? null : from.getInventory().getItemByItemId(id);
			if ((have == null) || !free(from) || !AiBag.roomFor(p, id))
			{
				continue;
			}
			final boolean shoots = (from.getActiveWeaponItem() != null) && from.getActiveWeaponItem().isBow();
			final int n = shoots ? have.getCount() / 2 : have.getCount();
			if ((n > 0) && (from.transferItem(ItemProcessType.TRANSFER, have.getObjectId(), n, p.getInventory(), p) != null))
			{
				return true;
			}
		}
		return false;
	}

	/** Fills the quiver up to {@code upTo} for his own adena. */
	private static void arrows(Player p, int grade, int upTo)
	{
		final int id = AiBrain.arrowFor(grade);
		final int price = Math.max(1, AiSupply.price(id));
		final int n = (int) Math.min(upTo - p.getInventory().getInventoryItemCount(id, -1), p.getAdena() / price);
		if (n > 0)
		{
			AiSocial.buyFromNpc(p, id, n, price, null);
		}
	}

	// ---------------------------------------------------------------- the town

	/** The smith makes ammunition from any nearby companion's bag. Leave the ingredients
	 * for the next refill in the crew before offering the rest to the shared store. */
	static Map<Integer, Integer> ammoReserve(Player owner)
	{
		final Player smith = AiCrewSmith.near(owner);
		if (smith == null)
		{
			return Map.of();
		}
		final Map<Integer, Integer> needs = new java.util.HashMap<>();
		for (AiBot bot : AiCrew.near(owner, NEAR))
		{
			final Player to = bot.getPlayer();
			if ((to.getActiveWeaponItem() == null) || !to.isInsideZone(ZoneId.PEACE))
			{
				continue;
			}
			final int grade = AiSocial.weaponGrade(to);
			AiCrewSmith.reserve(needs, smith, to, AiBrain.shotOf(AiSocial.profile(to).mage(), grade), SHOTS);
			if (to.getActiveWeaponItem().isBow())
			{
				AiCrewSmith.reserve(needs, smith, to, AiBrain.arrowFor(grade), ARROWS);
			}
		}
		return needs;
	}

	/** shortcut: any peace zone counts as a town with every shop (no walk to the merchant), a walk when the captain wants to see them shopping. */
	private static void town(Player owner, AiBot bot, Player p)
	{
		p.getInventory().getItems().stream().filter(i -> (i.getItemType() == WeaponType.BOW) && (AiData.getGear(i.getId()) != null)).toList().forEach(bow ->
		{
			if (archer(AiSocial.profile(p)))
			{
				arrows(p, AiData.getGear(bow.getId()).grade(), FEW_ARROWS); // First of all: a bow without arrows would be sold as useless.
			}
		});
		AiBrain.Profile profile = AiSocial.profile(p);
		final Set<Integer> reserved = AiStoreAuto.pack(owner, bot, p);
		final Set<Integer> wish = bot.getGoals().getWish().items();
		final List<Item> junk = new ArrayList<>(AiSocial.junk(p, profile, wish));
		junk.addAll(AiSocial.marketGear(p, profile, wish));
		final Player smith = AiCrewSmith.near(owner);
		if (smith == p)
		{
			AiCrewSmith.collect(bot, AiCrew.near(owner, NEAR));
		}
		for (Item i : junk)
		{
			if (reserved.contains(i.getObjectId()) || AiShotMarket.scroll(i.getId()))
			{
				continue; // Includes refused deposits and partial stacks reserved for crafting.
			}
			if (i.isEquipped() || AiCrewGearDesk.kept(i) || helps(owner, i))
			{
				continue;
			}
			if ((smith == null) || !AiCrewSmith.crystals(p, i))
			{
				AiSocial.sellToNpc(p, i, null);
			}
		}
		final String forged = ammo(owner, smith, p, p, p.getAdena() / 3);
		AiCrewSmith.supplies(p);
		wear(bot, p); // What waited in the bag for its arrows or its level.
		final List<String> bought = outfit(bot, p, AiCrewProf.fund(p));
		profile = AiSocial.profile(p);
		final List<Ware> wares = wares(p, profile);
		if (p == smith)
		{
			final String his = ammo(owner, smith, owner, p, p.getAdena() / 3); // For the captain the smith pays.
			if (!his.isEmpty())
			{
				AiCrew.note(owner, AiCompanion.title(p.getName()) + " викував для тебе: " + his + ".");
			}
		}
		if (!forged.isEmpty())
		{
			AiCrew.note(owner, AiCompanion.title(smith.getName()) + " викував для " + AiCompanion.title(p.getName()) + ": " + forged + ".");
		}
		if (!bought.isEmpty())
		{
			AiCrew.note(owner, AiCompanion.title(p.getName()) + " за свої купує: " + String.join(", ", bought) + ".");
		}
		if (AiCrewProf.fund(p) > 0)
		{
			return; // The profession first, no dreams of gear.
		}
		final String marks = AiCrewGearDesk.manual(p.getObjectId(), System.currentTimeMillis()) != null ? null : AiHenna.draw(p, p.getAdena());
		if (marks != null)
		{
			AiCrew.note(owner, AiCompanion.title(p.getName()) + " робить тату за свої: " + marks + ".");
		}
		final Ware dream = dream(wares, AiSocial.equippedScores(p, profile)[0]);
		final Integer before = dream == null ? DREAMS.remove(p.getName()) : DREAMS.put(p.getName(), dream.id());
		if ((dream != null) && (dream.price() > p.getAdena()) && ((before == null) || (before != dream.id())))
		{
			AiCrew.note(owner, AiCompanion.title(p.getName()) + " збирає на " + ItemData.getInstance().getTemplate(dream.id()).getName() + ": є " + p.getAdena() + " з " + dream.price() + ".");
		}
	}

	/** Somebody of the crew or the captain gets stronger with it: not for sale, {@link #share} hands it over. */
	private static boolean helps(Player owner, Item item)
	{
		final AiData.Gear g = AiData.getGear(item.getId());
		if ((g == null) || (g.temp() > 0) || !item.isTradeable())
		{
			return false;
		}
		return (gain(One.of(null, owner), item, g) > 0) || AiCrew.crew(owner).stream().anyMatch(b -> gain(One.of(b, b.getPlayer()), item, g) > 0);
	}

	/** Buys what he lacks for his own adena, {@code keep} of it stays. @return what was bought */
	static List<String> outfit(AiBot bot, Player p, long keep)
	{
		if (AiCrewGearDesk.manual(p.getObjectId(), System.currentTimeMillis()) != null)
		{
			return List.of(); // No automatic purchases for deliberately empty slots.
		}
		final List<Ware> wares = wares(p, AiSocial.profile(p));
		final List<String> bought = new ArrayList<>();
		for (int i = 0; i < AiBrain.SLOTS.length; i++)
		{
			final AiBrain.Profile profile = AiSocial.profile(p);
			final Ware w = pick(wares, AiSocial.equippedScores(p, profile), prices(p), p.getAdena() - keep);
			if ((w == null) || !AiSocial.buyFromNpc(p, w.id(), 1, (int) w.price(), null))
			{
				break;
			}
			wares.remove(w);
			bought.add(ItemData.getInstance().getTemplate(w.id()).getName());
			wear(bot, p);
		}
		return bought;
	}

	/** The Newbie Guide's buffs of the game: skill, the first and the last level, 1 - fighters, 2 - mystics, 0 - both (SupportMagic). */
	private static final int[][] GUIDE =
	{
		{ 4322, 8, 24, 0 },
		{ 4323, 11, 23, 0 },
		{ 4324, 12, 22, 1 },
		{ 4325, 13, 21, 1 },
		{ 4326, 14, 20, 1 },
		{ 4327, 15, 19, 1 },
		{ 4328, 12, 22, 2 },
		{ 4329, 13, 21, 2 },
		{ 4330, 14, 20, 2 },
		{ 4331, 15, 19, 2 }
	};

	/** shortcut: like the shops, every town has the Newbie Guide (the real ones stand only in the five villages). */
	private static void guide(Player p)
	{
		if (p.isAffectedBySkill(GUIDE[0][0]))
		{
			return;
		}
		final int kind = p.isInCategory(CategoryType.BEGINNER_MAGE) ? 2 : 1;
		for (int[] g : GUIDE)
		{
			if ((p.getLevel() >= g[1]) && (p.getLevel() <= g[2]) && ((g[3] == 0) || (g[3] == kind)))
			{
				SkillData.getInstance().getSkill(g[0], 1).applyEffects(p, p);
			}
		}
	}

	/** He goes alone (AiCrewWolf), in a town: shots, arrows and a few potions for his own adena, the money for the gatekeepers stays. */
	static void provision(Player p)
	{
		guide(p);
		final long money = p.getAdena() - ROAD_MONEY;
		if (money <= 0)
		{
			return;
		}
		ammo(p, null, p, p, money);
		final int price = Math.max(1, AiSupply.price(POTION));
		final int n = (int) Math.min(POTIONS - p.getInventory().getInventoryItemCount(POTION, -1), (p.getAdena() - ROAD_MONEY) / price);
		if (n > 0)
		{
			AiSocial.buyFromNpc(p, POTION, n, price, null);
			AiBot.refreshSupplies(p);
		}
	}

	/** Shots and arrows of the weapon in hand: the smith makes them, what he cannot is bought (the captain buys for himself). @return what was made */
	private static String ammo(Player owner, Player smith, Player to, Player payer, long money)
	{
		final int grade = AiSocial.weaponGrade(to);
		final boolean mage = AiSocial.profile(to).mage();
		final int start = payer.getAdena();
		final List<String> made = new ArrayList<>();
		if ((to.getActiveWeaponItem() != null) && to.getActiveWeaponItem().isBow())
		{
			made(owner, smith, to, payer, AiBrain.arrowFor(grade), ARROWS, money, made);
			if (to == payer)
			{
				arrows(to, grade, ARROWS);
			}
		}
		final int shot = AiBrain.shotOf(mage, grade);
		made(owner, smith, to, payer, shot, SHOTS, remaining(payer, start, money), made);
		final int simple = mage ? AiBrain.plainSpiritshotFor(grade) : shot;
		if (to == payer)
		{
			final int have = to.getInventory().getInventoryItemCount(shot, -1);
			final int need = SHOTS - have - (mage ? to.getInventory().getInventoryItemCount(simple, -1) : 0);
			final long left = remaining(payer, start, money);
			if ((need > 0) && (left > 0))
			{
				if (AiShotTrade.craftOnly(shot))
				{
					final int bought = AiShotMarket.buy(to, shot, need, left);
					if (mage && (bought < need))
					{
						AiShotMarket.buy(to, simple, need - bought, remaining(payer, start, money));
					}
				}
				else
				{
					final int price = AiSupply.price(simple);
					final int n = (int) Math.min(need, left / price);
					if (n > 0)
					{
						AiSocial.buyFromNpc(to, simple, n, price, null);
					}
				}
			}
			AiBot.refreshSupplies(to);
		}
		return String.join(", ", made);
	}

	private static long remaining(Player payer, int start, long budget)
	{
		final int now = payer.getAdena();
		return Math.max(0, Math.min(now, budget - Math.max(0, start - now)));
	}

	private static void made(Player owner, Player smith, Player to, Player payer, int id, int upTo, long money, List<String> out)
	{
		final int n = smith == null ? 0 : AiCrewSmith.make(owner, smith, payer, to, id, upTo, money);
		if (n > 0)
		{
			out.add(ItemData.getInstance().getTemplate(id).getName() + " x" + n);
		}
	}

	/** What the shops sell and he could wear better than now. */
	private static List<Ware> wares(Player p, AiBrain.Profile profile)
	{
		final long[] worn = AiSocial.equippedScores(p, profile);
		final List<Ware> out = new ArrayList<>();
		for (AiData.Gear g : AiData.getAllGear())
		{
			final int slot = (g.grade() >= SHOP_GRADES) || (g.temp() > 0) ? -1 : AiBrain.worstSlot(g.slot(), worn);
			final long score = slot < 0 ? 0 : AiBrain.score(g, profile, p.getLevel());
			if ((score <= 0) || (score <= worn[slot]) || !AiBrain.slotOpen(profile, g) || !wearable(p, g.id()))
			{
				continue;
			}
			if ((worn[slot] > 1) && (AiWorth.gain(p, profile, g, null, false) < AiWorth.REAL) && ((AiBrain.planSet(profile, g, p.getLevel()) <= 0) || waits(p, profile, g, score)))
			{
				continue; // Dearer, not stronger. A part of the set of his class he may buy ahead, once.
			}
			final long price = price(g);
			if ((price > 0) && (price < Integer.MAX_VALUE) && (!g.kind().equals("BOW") || (p.getLevel() >= BOW_LEVEL)))
			{
				out.add(new Ware(g.id(), g.slot(), score, price));
			}
		}
		AiStore.filterShop(p, out);
		return out;
	}

	/** Such a part lies in his bag already, or has no place under a full armor. */
	private static boolean waits(Player p, AiBrain.Profile profile, AiData.Gear g, long score)
	{
		final AiWorth.Piece chest = AiWorth.worn(p)[1];
		return (g.slot().equals("legs") && (chest != null) && AiData.getGear(chest.id()).full()) || p.getInventory().getItems().stream().filter(i -> !i.isEquipped()).map(i -> AiData.getGear(i.getId())).anyMatch(h -> (h != null) && h.slot().equals(g.slot()) && (AiBrain.score(h, profile, p.getLevel()) >= score));
	}

	private static boolean wearable(Player p, int id)
	{
		final ItemTemplate t = ItemData.getInstance().getTemplate(id);
		return (t != null) && !t.isForNpc() && t.checkCondition(p, p, false);
	}

	/** The cheapest shop, {@link AiGearDeal#NO_PRICE} - nobody sells it. */
	private static long price(AiData.Gear g)
	{
		final long gm = AiGearDeal.gmPrice(g);
		final long merchant = AiGearDeal.merchantPrice(g.id());
		return gm < 0 ? merchant : merchant < 0 ? gm : Math.min(gm, merchant);
	}

	/** What the worn pieces cost, by {@link AiBrain#SLOTS}. */
	private static long[] prices(Player p)
	{
		final AiWorth.Piece[] worn = AiWorth.worn(p);
		final long[] out = new long[worn.length];
		for (int i = 0; i < worn.length; i++)
		{
			final AiWorth.Piece w = (i == 2) && (worn[2] == null) ? worn[1] : worn[i]; // A full armor is the legs too.
			out[i] = w == null ? 0 : AiData.getGear(w.id()).price();
		}
		return out;
	}

	/**
	 * Pure (test): the next purchase or {@code null}. The weapon first (all the money), the body for a half, the rest for a quarter. Only a real
	 * step up: an empty slot, a higher grade or three times the price of what he wears. A weapon of the next grade within reach is saved for.
	 */
	static Ware pick(List<Ware> wares, long[] worn, long[] prices, long money)
	{
		final Ware dream = dream(wares, worn[0]);
		final boolean saving = (dream != null) && (dream.price() > money) && (dream.price() <= (money * 4));
		for (int i = 0; i < AiBrain.SLOTS.length; i++)
		{
			final int slot = i;
			if (AiBrain.worstSlot(AiBrain.SLOTS[i], worn) != i)
			{
				continue; // The other ring is worse.
			}
			final long limit = saving ? money / 20 : i == 0 ? money : i <= 2 ? money / 2 : money / 4;
			final Ware best = wares.stream().filter(w -> w.slot().equals(AiBrain.SLOTS[slot]) && (w.price() <= limit) && (w.score() > worn[slot]) && ((worn[slot] <= 1) || (grade(w.score()) > grade(worn[slot])) || (w.price() >= (prices[slot] * 3)))).max(Comparator.comparingLong(Ware::score)).orElse(null);
			if (best != null)
			{
				return best;
			}
		}
		return null;
	}

	/** Pure (test): the cheapest weapon of the best grade he may hold, {@code null} - he holds that grade already. */
	static Ware dream(List<Ware> wares, long weapon)
	{
		return wares.stream().filter(w -> w.slot().equals("weapon") && ((weapon <= 1) || (grade(w.score()) > grade(weapon)))).max(Comparator.comparingLong((Ware w) -> grade(w.score())).thenComparing(Comparator.comparingLong(Ware::price).reversed())).orElse(null);
	}

	private static long grade(long score)
	{
		return score / 1_000_000_000L;
	}
}
