package org.l2jmobius.gameserver.aibots;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;

import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.managers.RecipeManager;

/** Q216 keeps both artisans' errands at condition 5. Their letters and materials survive a relog. */
final class AiGuildsmanQuest
{
	static final int QUEST = 216;
	private static final int VALKON = 30103;
	private static final int NORMAN = 30210;
	private static final int PINTER = 30298;
	private static final int DUNING = 30688;
	private static final int RING_SCROLL = 3024;
	private static final int TITAN_KEY_RECIPE = 314;
	private static final int RING_RECIPE = 315;
	private static final int AMBER_RECIPE = 316;
	private static final int AMBER_SCROLL = 3025;
	private static final int NORMAN_RECEIPT = 3126;
	private static final int DUNING_INSTRUCTIONS = 3127;
	private static final int KEY = 3128;
	private static final int NORMAN_LIST = 3129;
	private static final int GEM = 3134;
	private static final int PINTER_INSTRUCTIONS = 3135;
	private static final int AMBER = 3136;
	private static final int LUMP = 3137;
	private static final int DECO = 3138;
	private static final int RING = 3139;
	private static final int CRYSTAL = 1458;
	private static final int RINGS = 7;
	private static final int CRYSTALS_PER_RING = 10;
	private static final int BEADS_PER_LUMP = 5;
	private static final int MATERIALS = 70;
	private static final AiQuestPlan.Need KEYS = new AiQuestPlan.Need(KEY, 30, "Duning's Key", Set.of(20267, 20268, 20269, 20270, 20271));
	private static final AiQuestPlan.Need BEADS = new AiQuestPlan.Need(AMBER, MATERIALS, "Amber Bead", Set.of(20079, 20080));
	private static final List<AiQuestPlan.Need> LIST = List.of(
		new AiQuestPlan.Need(3133, MATERIALS, "Braided Yarn", Set.of(20168)),
		new AiQuestPlan.Need(3130, MATERIALS, "Gray Bone Powder", Set.of(20200, 20201)),
		new AiQuestPlan.Need(3131, MATERIALS, "Granite Whetstone", Set.of(20083)),
		new AiQuestPlan.Need(3132, MATERIALS, "Red Pigment", Set.of(20202)));

	private AiGuildsmanQuest()
	{
	}

	static AiQuestPlan.Step step(Player player, AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked)
	{
		if ((first.cond() == 6) && player.isCrafting())
		{
			return first;
		}
		// Amber is optional. Preserve book space for both mandatory second-class recipes.
		final int reserved = (player.hasRecipeList(RING_RECIPE) ? 0 : 1) + (player.hasRecipeList(TITAN_KEY_RECIPE) ? 0 : 1);
		final boolean amber = (player.getPlayerClass() == PlayerClass.ARTISAN) && (player.getDwarvenCraft() >= 2)
			&& (player.hasRecipeList(AMBER_RECIPE) || ((count(player, AMBER_SCROLL) > 0)
				&& (player.getDwarvenRecipeBook().size() + reserved < player.getDwarfRecipeLimit())));
		return step(plan, first, asked, player.getLevel(), amber, id -> id == CRYSTAL ? crystals(player) : count(player, id));
	}

	static AiQuestPlan.Step step(AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked, int level, boolean craftAmber, IntUnaryOperator count)
	{
		if (first.cond() == 6)
		{
			final int left = RINGS - count.applyAsInt(RING);
			if ((left > 0) && (count.applyAsInt(CRYSTAL) < left * CRYSTALS_PER_RING))
			{
				return counter(6, plan.startXyz(), asked);
			}
			return talk(plan, asked, 6, VALKON, left > 0 ? "Journeyman Ring" : "Valkon");
		}
		if (first.cond() != 5)
		{
			return first; // The journal covers Altran, Valkon's advice and the Mandragora Berry.
		}
		if (count.applyAsInt(GEM) < RINGS)
		{
			if (count.applyAsInt(NORMAN_RECEIPT) > 0)
			{
				return talk(plan, asked, 5, DUNING, "Duning");
			}
			if (count.applyAsInt(DUNING_INSTRUCTIONS) > 0)
			{
				return count.applyAsInt(KEY) < KEYS.count() ? hunt(plan, DUNING, KEYS) : talk(plan, asked, 5, DUNING, "Duning");
			}
			if (count.applyAsInt(NORMAN_LIST) > 0)
			{
				for (var need : LIST)
				{
					if (count.applyAsInt(need.id()) < need.count())
					{
						return hunt(plan, NORMAN, need);
					}
				}
			}
			// Introduction, the 30 keys after Duning released them, or the finished list.
			return talk(plan, asked, 5, NORMAN, "Norman");
		}
		if (level < 36)
		{
			return new AiQuestPlan.Step(5, "level", PINTER, AiQuest.npcXyz(plan, PINTER), List.of(), Set.of(), new int[0][], "Pinter", 0);
		}
		if ((count.applyAsInt(PINTER_INSTRUCTIONS) > 0) && (count.applyAsInt(DECO) < RINGS))
		{
			// Both dwarves loot beads. Only an Artisan can turn the extra amber lumps into batches of five.
			final int fromLumps = craftAmber ? count.applyAsInt(LUMP) * BEADS_PER_LUMP : 0;
			if (count.applyAsInt(AMBER) + fromLumps < MATERIALS)
			{
				return hunt(plan, PINTER, BEADS);
			}
		}
		return talk(plan, asked, 5, PINTER, "Pinter");
	}

	static AiQuestPlan.Step counter(int cond, int[] anchor, Set<Integer> asked)
	{
		final int seller = AiTraders.counterNpc();
		final List<int[]> places = seller == AiGmShop.NPC_ID ? AiGmShop.places() : List.of(AiKb.spawnsOf(seller));
		final int[] xyz = places.stream().min(Comparator.comparingDouble(p -> Math.hypot(p[0] - anchor[0], p[1] - anchor[1]))).orElse(anchor);
		asked.remove(seller);
		return new AiQuestPlan.Step(cond, "talk", seller, xyz, List.of(), Set.of(), new int[0][], "D-grade crystals", 0);
	}

	private static AiQuestPlan.Step talk(AiQuestPlan.Plan plan, Set<Integer> asked, int cond, int npc, String title)
	{
		asked.remove(npc); // Each of the three NPCs expects return visits without a journal update.
		return new AiQuestPlan.Step(cond, "talk", npc, AiQuest.npcXyz(plan, npc), List.of(), Set.of(), new int[0][], title, 0);
	}

	private static AiQuestPlan.Step hunt(AiQuestPlan.Plan plan, int npc, AiQuestPlan.Need need)
	{
		final int[] anchor = AiQuest.npcXyz(plan, npc);
		final Set<Integer> mobs = need.sources();
		final int[][] spots;
		if (need == BEADS)
		{
			// Ant Nest tunnels overlap the Wasteland surface. Stay above the tunnels.
			spots = AiQuestWork.spots(mobs.stream().map(id -> Arrays.stream(AiKb.spawnsOf(id))
				.filter(p -> p[2] > -4500).toArray(int[][]::new)).toList(), anchor);
		}
		else
		{
			// Keep the three overlapping Execution Grounds hunts together, away from the Wasteland golems.
			spots = AiQuest.spotsOf(mobs, (need == KEYS) || (need.id() == 3133) ? anchor : plan.step(3).spots()[0]);
		}
		final int max = mobs.stream().mapToInt(id -> AiKb.getNpc(id).level()).max().orElse(0);
		return new AiQuestPlan.Step(5, "hunt", npc, anchor, List.of(need), mobs, spots, need.name(), max);
	}

	private static int count(Player player, int id)
	{
		return player.getInventory().getInventoryItemCount(id, -1);
	}

	static int reserve(Player player, int id)
	{
		if (id != CRYSTAL)
		{
			return 0;
		}
		final var plan = AiQuestPlan.get(QUEST);
		final var state = plan == null ? null : player.getQuestState(plan.script());
		return ((state != null) && state.isStarted()) ? ringCrystals(state.getCond(), count(player, RING)) : 0;
	}

	static int ringCrystals(int cond, int made)
	{
		return cond == 6 ? Math.max(0, RINGS - made) * CRYSTALS_PER_RING : 0;
	}

	/** Personal bag and warehouse only. Listed stock and crystals owed to customers must remain intact. */
	static int crystals(Player player)
	{
		return Math.max(0, AiShotMarket.unlisted(player, CRYSTAL) - AiCrystal.owes(player.getName(), CRYSTAL));
	}

	/** Called within talking range. Zero opens the quest dialog, negative waits for work, positive requests the fee. */
	static int atNpc(AiBot bot, Player player, Npc npc, int cond)
	{
		final int id = npc.getId();
		if ((cond <= 0) && (id == VALKON) && (AiTrip.spendable(player) < 2000))
		{
			return 2000;
		}
		if ((cond == 5) && (id == PINTER) && (count(player, PINTER_INSTRUCTIONS) > 0) && (count(player, AMBER) < MATERIALS))
		{
			if ((player.getPlayerClass() == PlayerClass.ARTISAN) && (count(player, LUMP) > 0))
			{
				craft(bot, player, AMBER_SCROLL);
			}
			return -1;
		}
		if (cond != 6)
		{
			return 0;
		}
		if (player.isCrafting())
		{
			return -1;
		}
		final int left = RINGS - count(player, RING);
		if (id != VALKON)
		{
			return id == AiTraders.counterNpc() ? buyCrystals(bot, player, npc, left * CRYSTALS_PER_RING) : -1;
		}
		if (left == 0)
		{
			return 0;
		}
		synchronized (AiBazaar.LOCK)
		{
			if ((crystals(player) >= CRYSTALS_PER_RING) && (left > 0))
			{
				final int missing = left * CRYSTALS_PER_RING - count(player, CRYSTAL);
				if (missing > 0)
				{
					AiSocial.withdraw(player, CRYSTAL, missing, npc, true);
				}
				craft(bot, player, RING_SCROLL);
			}
		}
		return -1;
	}

	static int buyCrystals(AiBot bot, Player player, Npc npc, int required)
	{
		final int price = AiTraders.counterPrice(CRYSTAL);
		final int need = required - crystals(player);
		if ((need <= 0) || (npc.getId() != AiTraders.counterNpc()) || (AiBazaar.busy(player) != null))
		{
			return -1;
		}
		final int limit = price > 0 ? price : AiSupply.price(CRYSTAL);
		AiSupplyShare.buyOnMarket(bot, player, CRYSTAL, need, limit, AiJourney.budget(AiTrip.spendable(player)));
		final int missing = required - crystals(player);
		if ((missing <= 0) || (price <= 0))
		{
			return -1;
		}
		final long cost = (long) missing * price;
		if (cost > AiJourney.budget(AiTrip.spendable(player)))
		{
			return (int) Math.min(Integer.MAX_VALUE, cost);
		}
		if (AiTraders.luxuryAt(npc.getId()))
		{
			AiTraders.buy(player, npc, CRYSTAL, missing);
		}
		else if ((npc.getId() == AiGmShop.NPC_ID) && AiGmShop.open())
		{
			AiSocial.buyFromNpc(player, CRYSTAL, missing, price, npc);
		}
		return -1;
	}

	/** The quest scrolls are untradeable. Use their normal item handler and make one real batch per tick. */
	static void craft(AiBot bot, Player player, int scroll)
	{
		final var recipe = RecipeData.getInstance().getRecipeByItemId(scroll);
		final var bill = AiStoreWorkshop.bill(recipe);
		if ((bill == null) || !AiAct.canUseItems(player) || player.isInCombat() || player.isCrafting() || player.isProcessingTransaction()
			|| (AiBazaar.busy(player) != null) || (player.getCurrentMp() < bill.mp()) || (player.getDwarvenCraft() < recipe.getLevel()))
		{
			return;
		}
		for (var part : bill.cost().entrySet())
		{
			if (count(player, part.getKey()) < part.getValue())
			{
				return;
			}
		}
		if (bill.cost().containsKey(CRYSTAL))
		{
			final var stack = player.getInventory().getItemByItemId(CRYSTAL);
			if ((stack == null) || (crystals(player) < bill.cost().get(CRYSTAL)) || AiRaid.reservedLoot(bot, stack))
			{
				return;
			}
		}
		if (!player.hasRecipeList(recipe.getId()))
		{
			final var item = player.getInventory().getItemByItemId(scroll);
			final var handler = item == null ? null : ItemHandler.getInstance().getHandler(item.getEtcItem());
			if ((handler == null) || !handler.onItemUse(player, item, false))
			{
				return;
			}
		}
		if (player.getDwarvenRecipeBook().contains(recipe))
		{
			RecipeManager.getInstance().requestMakeItem(player, recipe.getId());
		}
	}
}
