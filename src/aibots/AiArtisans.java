package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.sql.CharInfoTable;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.groups.PartyExpType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** One independent hunting party per captain. Character IDs live on the captain across pack changes.
 * The workers are ordinary hunting bots, with no companion service, level matching or gear gifts. */
final class AiArtisans
{
	private static final Logger LOG = Logger.getLogger(AiArtisans.class.getName());
	private static final String MODE = "ArtisanMode";
	private static final int REST = 0, AUTO = 1, FULL = 2;
	private static final Map<Integer, Long> NEXT = new ConcurrentHashMap<>();
	private static final Map<String, Integer> OWNERS = new ConcurrentHashMap<>();

	private enum Role
	{
		SPOILER(53, 55, false, "Спойлер"),
		SMITH(53, 57, false, "Коваль"),
		PROPHET(10, 17, true, "Пророчиця"),
		ELDER(38, 43, true, "Старійшина Шилен"),
		BARD(31, 34, true, "Бард");

		final int base, calling;
		final boolean female;
		final String title, key;

		Role(int base, int calling, boolean female, String title)
		{
			this.base = base;
			this.calling = calling;
			this.female = female;
			this.title = title;
			key = "Artisan" + calling;
		}

		int id(Player captain)
		{
			return captain.getVariables().getInt(key, 0);
		}

		AiBot online(Player captain)
		{
			final int id = id(captain);
			if (id <= 0)
			{
				return null;
			}
			final Player p = World.getPlayer(id);
			final AiBot bot = p == null ? null : AiBotManager.getInstance().getBot(p.getName());
			return (ownerId(bot) == captain.getObjectId()) && (bot.getPlayer() == p) && p.isOnline() ? bot : null;
		}
	}

	private AiArtisans()
	{
	}

	static int ownerId(AiBot bot)
	{
		return bot == null ? 0 : OWNERS.getOrDefault(bot.getName().toLowerCase(Locale.ROOT), 0);
	}

	private static int workerOwner(Player p)
	{
		final AiBot bot = p == null ? null : AiBotManager.getInstance().getBot(p.getName());
		return ((bot != null) && (bot.getPlayer() == p)) ? ownerId(bot) : 0;
	}

	/** Workers leave the party for individual class trials, often in the same camp. */
	static boolean sameWorkshop(Player a, Player b)
	{
		final int owner = workerOwner(a);
		return (owner > 0) && (owner == workerOwner(b));
	}

	static boolean worker(AiBot bot)
	{
		return ownerId(bot) != 0;
	}

	static Player owner(AiBot bot)
	{
		final int id = ownerId(bot);
		final Player p = id > 0 ? World.getPlayer(id) : null;
		return (p != null) && p.isOnline() && ((mode(p) != REST) || AiSpoilTrip.active(p)) ? p : null;
	}

	static void clear()
	{
		AiSpoilTrip.clear();
		NEXT.clear();
		OWNERS.clear();
	}

	private static int mode(Player p)
	{
		return p.getVariables().getInt(MODE, AUTO);
	}

	static String change(Player p, int mode)
	{
		if ((mode < REST) || (mode > FULL))
		{
			throw new IllegalArgumentException("Artisan mode");
		}
		if (AiSpoilTrip.active(p))
		{
			return "Спершу заверши похід на спойл.";
		}
		if (mode != mode(p))
		{
			p.getVariables().set(MODE, mode);
			p.getVariables().saveNow();
		}
		NEXT.remove(p.getObjectId()); // The server tick handles spawning after the store lock is released.
		return switch (mode)
		{
			case REST -> "Гноми · відпочинок";
			case FULL -> "Гноми · повна група";
			default -> "Гноми · автоматичний склад";
		};
	}

	private static void covered(EnumSet<Role> roles, Player p)
	{
		if (p.getPlayerClass().equalsOrChildOf(PlayerClass.ARTISAN))
		{
			roles.remove(Role.SMITH);
		}
		if (p.getPlayerClass().equalsOrChildOf(PlayerClass.SCAVENGER))
		{
			roles.remove(Role.SPOILER);
		}
	}

	private static EnumSet<Role> wanted(Player captain)
	{
		final int mode = mode(captain);
		if ((mode == FULL) || AiSpoilTrip.active(captain))
		{
			return EnumSet.allOf(Role.class);
		}
		if (mode != AUTO)
		{
			return EnumSet.noneOf(Role.class);
		}
		final var people = AiCrewLife.book(captain.getName()).people;
		final var crew = AiCrew.crew(captain);
		if (people.isEmpty() && crew.isEmpty())
		{
			return EnumSet.noneOf(Role.class);
		}
		final var roles = EnumSet.allOf(Role.class);
		covered(roles, captain);
		for (AiBot bot : crew)
		{
			final Player p = bot.getPlayer();
			if (p != null)
			{
				covered(roles, p);
			}
		}
		// A dwarf on a profession quest still occupies a slot in the main party.
		for (String name : people)
		{
			final int calling = AiCrewPack.calling(name);
			roles.removeIf(r -> (r.base == 53) && (r.calling == calling));
		}
		return (roles.contains(Role.SMITH) || roles.contains(Role.SPOILER)) ? roles : EnumSet.noneOf(Role.class);
	}

	static AiBot smith(Player captain)
	{
		return captain == null ? null : Role.SMITH.online(captain);
	}

	static List<AiBot> members(Player captain)
	{
		final List<AiBot> bots = new ArrayList<>();
		if ((mode(captain) != REST) || AiSpoilTrip.active(captain))
		{
			for (Role role : Role.values())
			{
				final AiBot bot = role.online(captain);
				if (bot != null)
				{
					bots.add(bot);
				}
			}
		}
		return bots;
	}

	private static String fresh(Role role)
	{
		for (int i = 0; i < 100; i++)
		{
			final String name = AiNames.make(AiNames.raceOf(role.base), role.female, 1);
			if ((name != null) && (AiBotManager.getInstance().getBot(name) == null)
				&& (CharInfoTable.getInstance().getIdByName(name) <= 0))
			{
				return name;
			}
		}
		throw new IllegalStateException("No free artisan name");
	}

	private static AiBot enter(Player captain, Role role)
	{
		final int id = role.id(captain);
		final String name = (id > 0) ? CharInfoTable.getInstance().getNameById(id) : fresh(role);
		if ((name == null) || ((id > 0) && (CharInfoTable.getInstance().getIdByName(name) != id)))
		{
			return null; // Do not replace a saved body if a database read failed.
		}
		final String key = name.toLowerCase(Locale.ROOT);
		final Integer present = OWNERS.putIfAbsent(key, captain.getObjectId());
		if ((present != null) && (present != captain.getObjectId()))
		{
			return null;
		}
		// A spawn location passed to ensure() is a permanent "hunt here" order. The square is only a meeting point.
		final AiBot bot = AiCompanionBody.ensure(name, role.female, role.base, role.calling, null);
		if ((bot == null) || !bot.isSpawned())
		{
			OWNERS.remove(key, captain.getObjectId());
			return null;
		}
		final Player p = bot.getPlayer();
		if (id <= 0)
		{
			AiBot.teleport(p, new Location(AiCompanion.HOME_X, AiCompanion.HOME_Y, AiCompanion.HOME_Z));
			captain.getVariables().set(role.key, p.getObjectId());
			captain.getVariables().saveNow();
		}
		return bot;
	}

	private static void rest(AiBot bot)
	{
		final String name = bot.getName();
		bot.leaveParty();
		AiBotManager.getInstance().despawnBot(name);
		OWNERS.remove(name.toLowerCase(Locale.ROOT));
	}

	static synchronized void departures()
	{
		AiSpoilTrip.departures();
		if (NEXT.isEmpty() && OWNERS.isEmpty())
		{
			return;
		}
		NEXT.keySet().removeIf(id -> !online(id));
		for (var entry : OWNERS.entrySet())
		{
			if (!online(entry.getValue()))
			{
				final AiBot bot = AiBotManager.getInstance().getBot(entry.getKey());
				if (bot != null)
				{
					rest(bot);
				}
				OWNERS.remove(entry.getKey(), entry.getValue());
			}
		}
	}

	private static boolean online(int id)
	{
		final Player p = World.getPlayer(id);
		return (p != null) && p.isOnline();
	}

	static void tick(Player captain, long now)
	{
		final int id = captain.getObjectId();
		if (captain.isSpawned() && (now >= NEXT.getOrDefault(id, 0L)))
		{
			NEXT.put(id, now + (AiSpoilTrip.active(captain) ? 1500L : 12_000L));
			try
			{
				sync(captain);
			}
			catch (RuntimeException ex)
			{
				LOG.log(Level.WARNING, "Artisan group for " + id, ex);
			}
		}
	}

	static synchronized void sync(Player captain)
	{
		if (!captain.isOnline() || (World.getPlayer(captain.getObjectId()) != captain) || AiBotManager.getInstance().isBot(captain))
		{
			return;
		}
		if (!AiSpoilTrip.maintain(captain))
		{
			final var workers = summon(captain, wanted(captain));
			final var crafter = smith(captain);
			if (crafter != null)
			{
				AiArtisanRecipes.study(crafter, crafter.getPlayer(), false);
			}
			hunt(workers, captain);
		}
	}

	static List<AiBot> forTrip(Player captain)
	{
		NEXT.remove(captain.getObjectId());
		final var roles = EnumSet.allOf(Role.class);
		final var group = summon(captain, roles);
		return group.size() == roles.size() ? List.copyOf(group) : List.of();
	}

	private static List<AiBot> summon(Player captain, EnumSet<Role> wanted)
	{
		final List<AiBot> party = new ArrayList<>();
		for (Role role : Role.values())
		{
			AiBot bot = role.online(captain);
			if (!wanted.contains(role))
			{
				if (bot != null)
				{
					rest(bot);
				}
				continue;
			}
			if (bot == null)
			{
				bot = enter(captain, role);
			}
			if (bot != null)
			{
				party.add(bot);
			}
		}
		return party;
	}

	/** Apprentices were sent back to the same lethal camp every sync, before their solo hunt could catch up. */
	static boolean catchUp(int level, int top, boolean apprentice)
	{
		return top - level > (apprentice ? 3 : AiGroup.BAND_MYSTIC);
	}

	static int recoveryTop(int senior, int injured)
	{
		return Math.min(senior, injured + AiGroup.BAND_MYSTIC);
	}

	/** Extend the normal band only far enough to include a usable escort. The core's LEVEL cutoff is inclusive. */
	static int escortTop(int senior, int low, int cutoff, int woundedTop, List<Integer> escorts)
	{
		final int limit = low + Math.max(0, Math.min(senior - low, cutoff));
		final int normal = Math.min(limit, recoveryTop(senior, low));
		final int nearest = escorts.stream().mapToInt(Integer::intValue).filter(l -> (l >= low) && (l <= limit)).min().orElse(-1);
		// A wounded senior is not an escort. If everyone is hurt, keep the
		// juniors at a camp within their own level band until a helper recovers.
		return nearest < 0 ? normal : Math.min(limit, Math.max(Math.max(normal, nearest), woundedTop));
	}

	static int leadRank(int penalty, boolean mystic)
	{
		// Even a healer with a single penalty can fight better than a melee worker at penalty 15.
		return penalty >= 3 ? 2 + penalty : mystic ? 1 : 0;
	}

	private static void hunt(List<AiBot> party, Player captain)
	{
		final long now = System.currentTimeMillis();
		// A returning level-one reserve cannot gain experience alongside a high-level party.
		// Let the ordinary solo hunt catch up first. Class errands and shopping have priority.
		// During recovery anchor the level band at the injured worker. The senior
		// member can hunt separately, the worker at penalty 15 cannot.
		final int senior = party.stream().mapToInt(b -> b.getPlayer().getLevel()).max().orElse(0);
		final var injured = party.stream().map(AiBot::getPlayer).filter(AiArtisanRoute::injured)
			.mapToInt(Player::getLevel).summaryStatistics();
		// A pair of promoted dwarves can outlevel both healers. Keep a viable
		// catch-up party together rather than stranding its lowest member.
		final int junior = party.stream().map(AiBot::getPlayer)
			.filter(p -> (p.getPlayerClass().level() == 1) && (p.getLevel() >= 35))
			.mapToInt(Player::getLevel).min().orElse(senior);
		final int low = Math.min(injured.getMin(), junior);
		final int cutoff = PlayerConfig.PARTY_XP_CUTOFF_METHOD == PartyExpType.LEVEL
			? PlayerConfig.PARTY_XP_CUTOFF_LEVEL : AiGroup.BAND_MYSTIC;
		// Two badly injured workers are not a viable party by themselves. Two clerics
		// between class trials need the closest available fighter, not a distant senior.
		final var ready = party.stream().filter(b -> !b.getGroup().artisanAway(now)).map(AiBot::getPlayer)
			.filter(p -> !p.isDead() && !AiArtisanRoute.injured(p) && (p.getPlayerClass().level() > 0)
				&& (p.getLevel() >= low) && (p.getLevel() - low <= cutoff)).toList();
		final var fighters = ready.stream().filter(p -> !AiGroup.isMystic(p)).toList();
		final var escorts = fighters.isEmpty() && (injured.getCount() > 0) ? ready : fighters;
		final int band = escortTop(senior, low, cutoff, injured.getMax(), escorts.stream().map(Player::getLevel).toList());
		final int top = ((band < senior) && (party.stream().filter(b -> b.getPlayer().getLevel() <= band).count() >= 2)) ? band : senior;
		final boolean extended = (top == band) && (top > recoveryTop(senior, low));
		// Continue the same attempt while it is active. Only its owner leads, every other member assists.
		final var pilgrim = party.stream().filter(b -> b.getQuest().pilgrimRun(b.getPlayer(), now))
			.min(java.util.Comparator.comparingInt(b -> b.getQuest().isPartyQuest() ? 0 : b.getPlayer().getLevel())).orElse(null);
		for (AiBot b : party)
		{
			if ((b != pilgrim) && b.getQuest().isPartyQuest() && (b.getQuest().recipeScroll() == 0))
			{
				b.getQuest().setPartyQuest(false);
			}
		}
		party.removeIf(b ->
		{
			final Player worker = b.getPlayer();
			final boolean escort = extended && (worker.getLevel() >= low) && (worker.getPlayerClass().level() > 0);
			final boolean outside = pilgrim != null ? worker.getLevel() < 35
				: (worker.getLevel() > top) || (!escort && catchUp(worker.getLevel(), top, worker.getPlayerClass().level() == 0));
			if ((b != pilgrim) && (outside || b.getGroup().artisanAway(now)))
			{
				if (b.getPlayer().isInParty())
				{
					b.getGroup().leave("вернусь позже", false);
				}
				return true;
			}
			return false;
		});
		if (party.size() < 2)
		{
			return;
		}
		if (pilgrim != null)
		{
			party.remove(pilgrim);
			party.addFirst(pilgrim);
		}
		else if (extended || AiArtisanRoute.injured(party.getFirst().getPlayer()))
		{
			party.sort(java.util.Comparator.comparingInt(b -> leadRank(b.getPlayer().getDeathPenaltyBuffLevel(), AiGroup.isMystic(b.getPlayer()))));
		}
		final Player lead = party.getFirst().getPlayer();
		final var previous = lead.getParty();
		if ((previous != null) && (!previous.isLeader(lead) || previous.getMembers().stream()
			.anyMatch(p -> party.stream().noneMatch(b -> b.getPlayer() == p))))
		{
			party.forEach(AiBot::leaveParty);
		}
		for (AiBot bot : party)
		{
			final Player p = bot.getPlayer();
			if ((p != lead) && !p.isDead() && !lead.isDead() && !p.isTeleporting() && !lead.isTeleporting())
			{
				if (p.isInParty() && (p.getParty() != lead.getParty()))
				{
					bot.leaveParty();
				}
				if (!p.isInParty())
				{
					AiSocial.acceptPartyInvite(p, lead);
				}
			}
		}
		// Never include an artisan who has left for a quest, a supply run or a separate hunt.
		party.removeIf(bot -> !lead.isInParty() || (bot.getPlayer().getParty() != lead.getParty()));
		if (party.size() < 2)
		{
			AiStoreHunt.update(lead, Map.of());
			return;
		}
		final var formed = lead.getParty();
		if ((pilgrim != null) && (formed != null) && formed.isLeader(lead))
		{
			pilgrim.getQuest().setPartyQuest(true);
		}
		AiArtisanGear.share(party);
		final AiBot smith = smith(captain);
		if (party.contains(smith))
		{
			AiArtisanRecipes.collect(smith, party);
		}
		AiStoreHunt.update(lead, smith == null ? Map.of() : AiArtisanRecipes.goals(smith, party));
		// One quest holder earns the script's party drops. Followers keep their normal combat jobs.
		if ((pilgrim == null) && (formed != null) && formed.isLeader(lead) && !extended && !AiArtisanRoute.injured(lead))
		{
			party.getFirst().getQuest().orderRecipe(captain, lead, now);
		}
		for (AiBot bot : party)
		{
			final Player p = bot.getPlayer();
			if (p.isInParty() && (p.getParty() == lead.getParty()))
			{
				bot.getGroup().startContract(p, now);
				if (p.hasDwarvenCraft() && p.getPlayerClass().equalsOrChildOf(PlayerClass.ARTISAN))
				{
					AiShotMarket.tick(bot, p);
				}
			}
		}
	}

	private static String activity(AiBot bot, Player p, int lots)
	{
		if (p.isDead()) return "Відродження";
		if (p.isCrafting()) return "Крафт";
		if (AiRecipeQuest.cargo(p) > 0) return "Рецепт на склад";
		final String recipe = bot.getQuest().recipeStatus(p);
		if (recipe != null) return recipe;
		if (p.isInCombat()) return "У бою";
		if (AiSpoilTrip.traveling(bot)) return "У поході";
		if (bot.getQuest().artisanShotsAway(System.currentTimeMillis())) return "Квест на соски";
		if (lots > 0) return "Торгує";
		if (bot.getGoals().isOnTrip()) return "За припасами";
		if (!p.isInParty() && bot.getQuest().profByQuestNow()) return "Квест на професію";
		if (!p.isInParty()) return "Наздоганяє групу";
		return p.isInsideZone(ZoneId.PEACE) ? "У місті" : "На полюванні";
	}

	static Map<String, Object> describe(Player p)
	{
		final List<Object> rows = new ArrayList<>();
		final var wanted = wanted(p);
		int count = 0;
		for (Role role : Role.values())
		{
			final AiBot bot = role.online(p);
			final Player player = bot == null ? null : bot.getPlayer();
			final boolean active = player != null;
			final int lots = active ? AiShotMarket.lots(player) : 0;
			final long shots = active ? player.getInventory().getItems().stream()
				.filter(i -> AiShotMarket.graded(i.getId())).mapToLong(i -> i.getCount()).sum() : 0;
			final String name = active ? player.getName() : CharInfoTable.getInstance().getNameById(role.id(p));
			final String state = active ? activity(bot, player, lots) : wanted.contains(role) ? "Збирається"
				: ((mode(p) == AUTO) && (role.base == 53) && !wanted.isEmpty()) ? (role == Role.SMITH ? "У загоні вже є коваль" : "У загоні вже є спойлер") : "Відпочинок";
			rows.add(Map.of("name", name == null ? "" : name, "role", role.title, "calling", role.calling, "level", active ? player.getLevel() : 0,
				"active", active, "state", state, "adena", active ? player.getAdena() : 0, "shots", shots, "lots", lots));
			if (active) count++;
		}
		final String note = AiSpoilTrip.active(p) ? "Спойл · обери монстра. Завершити похід можна в мирній зоні."
			: (count != wanted.size()) ? "Склад оновлюється. Онови за кілька секунд."
			: mode(p) == REST ? "Рівні, речі й рецепти зберігаються."
			: wanted.isEmpty() ? "Група чекає, доки загону знадобиться коваль або спойлер."
			: "Окрема група · " + count + (count == 5 ? " учасників" : " учасники") + " · власні ресурси й адена";
		return Map.of("mode", mode(p), "note", note, "rows", rows, "outing", AiSpoilTrip.describe(p),
			"books", AiArtisanBooks.show(p, Role.SMITH.id(p)));
	}
}
