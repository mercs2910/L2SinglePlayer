package org.l2jmobius.gameserver.aibots;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;

import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.managers.ScriptManager;

/** Q221 keeps all four proofs, including the five guild collections, under a single journal condition. */
final class AiProsperityQuest
{
	static final int QUEST = 221;
	private static final int PARMAN = 30104;
	private static final int BRIGHT = 30466;
	private static final int LOCKIRIN = 30531;
	private static final int MARYSE = 30553;
	private static final int KEEF = 30534;
	private static final int BOX = 30622;
	private static final int MOZELLA = 30483;
	private static final int PONTI = 30484;
	private static final int LICENSE = 3246;
	private static final int BOOK = 3241;
	private static final int SEED = 3242;
	private static final int EMILY_RECIPE = 3243;
	private static final int WAFER = 3244;
	private static final int MARYSE_REQUEST = 3255;
	private static final int PROCURATION = 3263;
	static final int SKIN = 1867;
	private static final int DUES = 5000;
	private static final int CRYSTAL = 1458;
	private static final int SCROLL = 3023;
	private static final int KEY = 3030;
	private static final int KEY_CRYSTALS = 10;
	private static final int SKINS = 100;
	private static final int WEREWOLF = 22025;
	private static final int LAKIN = 20604;

	private record Guild(int elder, String name, int notice, int receipt, int debtor, String debtorName, int contribution)
	{
	}

	private static final List<Guild> GUILDS = List.of(
		new Guild(30532, "Spiron", 3247, 3258, 30517, "Shari", 3252),
		new Guild(30533, "Balanki", 3248, 3259, 30519, "Mion", 3253),
		new Guild(KEEF, "Keef", 3249, 3260, 30555, "Torocco", PROCURATION),
		new Guild(30535, "Filaur", 3250, 3261, 30554, "Bolter", 3257),
		new Guild(30536, "Arin", 3251, 3262, 30556, "Toma", 3256));

	private AiProsperityQuest()
	{
	}

	static AiQuestPlan.Step step(Player player, AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked)
	{
		if ((first.cond() == 8) && player.isCrafting())
		{
			return first; // An asynchronous craft may already have consumed the crystals.
		}
		if ((first.cond() == 1) && (count(player, MARYSE_REQUEST) > 0))
		{
			// A long hunt can span several supply runs. Look for new listings once per town visit.
			if (!player.isInsideZone(ZoneId.PEACE))
			{
				asked.remove(MARYSE);
			}
			else if (!player.isTeleporting() && (AiBazaar.busy(player) == null) && asked.add(MARYSE))
			{
				final var bot = AiBotManager.getInstance().getBot(player.getName());
				if ((bot != null) && (bot.getPlayer() == player))
				{
					buySkins(bot, player);
				}
			}
		}
		final var next = step(plan, first, asked, id -> id == CRYSTAL ? AiGuildsmanQuest.crystals(player) : count(player, id),
			() -> AiShotMarket.unlisted(player, SKIN), player.getLevel());
		return towerRoute(next, player.getX(), player.getY(), player.getZ(), asked);
	}

	/** The marsh and three tower floors overlap on the map. Only Mozella opens the first floor from outside. */
	private static boolean firstFloor(int x, int y, int z)
	{
		return (z < -10500) && (Math.hypot(x - 17725, y - 113906) < 12000);
	}

	static boolean walkInside(Player player, int npc)
	{
		return ((npc == BOX) || (npc == PONTI)) && firstFloor(player.getX(), player.getY(), player.getZ());
	}

	static AiQuestPlan.Step towerRoute(AiQuestPlan.Step next, int x, int y, int z, Set<Integer> asked)
	{
		final boolean inside = firstFloor(x, y, z);
		final boolean toBox = (next.npc() == BOX) && "talk".equals(next.kind());
		if (inside == toBox)
		{
			return next;
		}
		final int gate = inside ? PONTI : MOZELLA;
		final int[][] spawns = AiKb.spawnsOf(gate);
		if (spawns.length == 0)
		{
			return next;
		}
		asked.remove(gate);
		return new AiQuestPlan.Step(next.cond(), "talk", gate, spawns[0], List.of(), Set.of(), new int[0][], inside ? "Ponti" : "Mozella", 0);
	}

	static AiQuestPlan.Step step(AiQuestPlan.Plan plan, AiQuestPlan.Step first, Set<Integer> asked, IntUnaryOperator bag, IntSupplier freeSkins, int level)
	{
		final int cond = first.cond();
		if (cond == 1)
		{
			final var next = proofs(plan, bag, freeSkins, level);
			if ("talk".equals(next.kind()))
			{
				// Returning to a guild elder, Bright or Maryse does not change the condition.
				asked.remove(next.npc());
			}
			return next;
		}
		if (cond == 7)
		{
			// The generated journal incorrectly lists D crystals as a monster drop.
			for (var need : first.items())
			{
				if ((need.id() != CRYSTAL) && (bag.applyAsInt(need.id()) < need.count()))
				{
					return hunt(plan, cond, BOX, need, first.mobMax());
				}
			}
			// The final kill moves the script to condition 8. Never fall back to a crystal hunt.
			return plan.step(8);
		}
		if (((cond == 4) || (cond == 8)) && (bag.applyAsInt(KEY) == 0) && (bag.applyAsInt(CRYSTAL) < KEY_CRYSTALS))
		{
			// Buy before leaving Giran. A resumed quest may have spent them in the meantime.
			return AiGuildsmanQuest.counter(cond, plan.startXyz(), asked);
		}
		return first;
	}

	private static AiQuestPlan.Step proofs(AiQuestPlan.Plan plan, IntUnaryOperator bag, IntSupplier freeSkins, int level)
	{
		if (bag.applyAsInt(EMILY_RECIPE) == 0)
		{
			if (bag.applyAsInt(3267) > 0)
			{
				return talk(plan, 30620, "Emily");
			}
			if (bag.applyAsInt(3264) > 0)
			{
				if (bag.applyAsInt(3265) < 20)
				{
					return hunt(plan, 1, BRIGHT, new AiQuestPlan.Need(3265, 20, "Mandragora Petal", Set.of(20223, 20154, 20155, 20156)), 25);
				}
				if (bag.applyAsInt(3266) < 10)
				{
					return hunt(plan, 1, BRIGHT, new AiQuestPlan.Need(3266, 10, "Crimson Moss", Set.of(20228)), 28);
				}
			}
			return talk(plan, BRIGHT, "Bright");
		}
		if (bag.applyAsInt(SEED) == 0)
		{
			return talk(plan, 30597, "Piotur");
		}
		if (bag.applyAsInt(WAFER) == 0)
		{
			return bag.applyAsInt(3428) == 0 ? talk(plan, 30005, "Wilford") : talk(plan, 30368, "Lilith");
		}
		if (bag.applyAsInt(BOOK) > 0)
		{
			return talk(plan, PARMAN, "Parman");
		}
		if (bag.applyAsInt(LICENSE) == 0)
		{
			return talk(plan, LOCKIRIN, "Lockirin");
		}
		for (Guild guild : GUILDS)
		{
			if (bag.applyAsInt(guild.receipt()) > 0)
			{
				continue;
			}
			// Each elder must first take the notice, then receive the contributions.
			if (bag.applyAsInt(guild.notice()) == 0)
			{
				if (bag.applyAsInt(guild.contribution()) == 0)
				{
					return talk(plan, guild.debtor(), guild.debtorName());
				}
				if ((guild.elder() == 30533) && (bag.applyAsInt(3254) == 0))
				{
					final int missing = SKINS - freeSkins.getAsInt();
					if ((bag.applyAsInt(MARYSE_REQUEST) > 0) && (missing > 0))
					{
						// The hunt engine checks the raw bag, while free stock includes the warehouse and excludes listings.
						final int goal = bag.applyAsInt(SKIN) + missing;
						final boolean lakin = level >= 43;
						return hunt(plan, 1, MARYSE, new AiQuestPlan.Need(SKIN, goal, "Animal Skin", Set.of(lakin ? LAKIN : WEREWOLF)), lakin ? 44 : 38);
					}
					return talk(plan, MARYSE, "Maryse Redbonnet");
				}
			}
			return talk(plan, guild.elder(), guild.name());
		}
		return talk(plan, LOCKIRIN, "Lockirin");
	}

	private static AiQuestPlan.Step talk(AiQuestPlan.Plan plan, int npc, String name)
	{
		return new AiQuestPlan.Step(1, "talk", npc, AiQuest.npcXyz(plan, npc), List.of(), Set.of(), new int[0][], name, 0);
	}

	private static AiQuestPlan.Step hunt(AiQuestPlan.Plan plan, int cond, int npc, AiQuestPlan.Need need, int level)
	{
		final int[] xyz = AiQuest.npcXyz(plan, npc);
		final int[][] spots = need.id() == SKIN ? hideSpots(need.sources().contains(LAKIN)) : AiQuest.spotsOf(need.sources(), xyz);
		return new AiQuestPlan.Step(cond, "hunt", npc, xyz, List.of(need), need.sources(), spots, need.name(), level);
	}

	private static int[][] hideSpots(boolean lakin)
	{
		// Stay within the passive packs. In adjacent camps a Bandit Captain or
		// Vagabond of the Ruins brings several guards into the fight.
		final int x = lakin ? 110240 : 120577;
		final int y = lakin ? 87242 : -143741;
		return Arrays.stream(AiKb.spawnsOf(lakin ? LAKIN : WEREWOLF))
			.filter(p -> Math.hypot(p[0] - x, p[1] - y) <= 900)
			.toArray(int[][]::new);
	}

	private static int count(Player player, int id)
	{
		return player.getInventory().getInventoryItemCount(id, -1);
	}

	static int reserve(Player player, int id)
	{
		final var plan = AiQuestPlan.get(QUEST);
		final var state = plan == null ? null : player.getQuestState(plan.script());
		return ((state != null) && state.isStarted()) ? reserve(state.getCond(), id, item -> count(player, item)) : 0;
	}

	static int reserve(int cond, int id, IntUnaryOperator bag)
	{
		if ((id == SKIN) && (cond == 1) && (bag.applyAsInt(BOOK) == 0) && (bag.applyAsInt(3259) == 0) && (bag.applyAsInt(3254) == 0))
		{
			return SKINS;
		}
		return ((id == CRYSTAL) && (cond >= 4) && (cond <= 8) && (bag.applyAsInt(KEY) == 0)) ? KEY_CRYSTALS : 0;
	}

	/** Zero continues the NPC's own dialogue, -1 waits for the next tick, positive is the required purse. */
	static int atNpc(AiBot bot, Player player, Npc npc, int cond)
	{
		final int id = npc.getId();
		if ((id == MOZELLA) || (id == PONTI))
		{
			if (player.isTeleporting() || (player.calculateDistance3D(npc) > AiJourney.INTERACT))
			{
				return -1;
			}
			bot.getHunt().setQuestTarget(null, null, false);
			if (id == MOZELLA)
			{
				// The entrance is a script link, not a teleport-list destination. It enforces the level limit.
				final var tower = ScriptManager.getInstance().getScript("CrumaTower");
				if ((tower != null) && ((cond == 5) || (cond == 8)))
				{
					player.setLastQuestNpcObject(npc.getObjectId());
					tower.onEvent("ENTER", npc, player);
					if (player.isTeleporting())
					{
						player.onTeleported();
					}
				}
			}
			else
			{
				for (var gate : AiJourney.teleporters())
				{
					if ((gate.npc() == PONTI) && !gate.dests().isEmpty())
					{
						final var exit = gate.dests().get(0);
						bot.payAndTeleport(exit.fee(), new Location(exit.x(), exit.y(), exit.z()), npc);
						break;
					}
				}
			}
			return -1;
		}
		if ((id == BOX) && !walkInside(player, id))
		{
			return -1;
		}
		if ((cond == 1) && (id == KEEF) && (count(player, PROCURATION) > 0) && (AiTrip.spendable(player) < DUES))
		{
			return DUES;
		}
		if ((cond == 1) && (id == MARYSE))
		{
			if (count(player, MARYSE_REQUEST) == 0)
			{
				buySkins(bot, player);
			}
			else
			{
				synchronized (AiBazaar.LOCK)
				{
					if ((AiShotMarket.unlisted(player, SKIN) < SKINS) || !inBag(player, SKIN, SKINS, npc))
					{
						return -1;
					}
					final var stack = player.getInventory().getItemByItemId(SKIN);
					if ((stack == null) || AiRaid.reservedLoot(bot, stack))
					{
						return -1;
					}
				}
			}
		}
		if (((cond == 4) || (cond == 8)) && ((id == AiTraders.LUXURY_NPC) || (id == AiGmShop.NPC_ID)))
		{
			return ((id == AiTraders.counterNpc()) && !player.isCrafting() && (count(player, KEY) == 0))
				? AiGuildsmanQuest.buyCrystals(bot, player, npc, KEY_CRYSTALS) : -1;
		}
		if ((cond == 8) && (id == BOX) && (count(player, KEY) == 0))
		{
			// Nikola's non-tradeable scroll uses the same item handler and recipe manager as the rings.
			synchronized (AiBazaar.LOCK)
			{
				if (!player.isCrafting() && (AiGuildsmanQuest.crystals(player) >= KEY_CRYSTALS) && inBag(player, CRYSTAL, KEY_CRYSTALS, npc))
				{
					AiGuildsmanQuest.craft(bot, player, SCROLL);
				}
			}
			return -1;
		}
		return 0;
	}

	private static void buySkins(AiBot bot, Player player)
	{
		final int available = AiShotMarket.unlisted(player, SKIN);
		if (available < SKINS)
		{
			final int price = Math.max(AiSupply.price(SKIN), AiBrain.maxBuyPrice(SKIN));
			AiSupplyShare.buyOnMarket(bot, player, SKIN, SKINS - available, price, AiJourney.budget(AiTrip.spendable(player) - DUES));
		}
	}

	private static boolean inBag(Player player, int id, int target, Npc npc)
	{
		final int missing = target - count(player, id);
		return (missing <= 0) || (AiSocial.withdraw(player, id, missing, npc, true) == missing);
	}
}
