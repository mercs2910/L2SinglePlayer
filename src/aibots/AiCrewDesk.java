/*
 * Local (captain's brigade, 24.12): the crew's desk of the Lineage V client. The client asks by the bypass "_bbscrew desk ...", the answer is one
 * JSON line in a chat packet of "LVCrew" (the client shows it in its own window, never in the chat). Orders go through AiCrew.click as before.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.network.enums.ChatType;
import org.l2jmobius.gameserver.network.serverpackets.CreatureSay;

final class AiCrewDesk
{
	static final int FEW_SHOTS = 100;
	static final int FEW_ARROWS = 200;
	private static final int WISH_MAX = 200;
	/** The client asks every 15 s at most: silent for longer - it is another client, it gets the usual windows. */
	private static final long ALIVE_MS = 60_000L;
	/** The order of the client's row: weapon, shield, helmet, body, legs, gloves, boots, necklace, earrings, rings, underwear, cloak and head accessories. */
	static final int[] SLOTS =
	{
		Inventory.PAPERDOLL_RHAND,
		Inventory.PAPERDOLL_LHAND,
		Inventory.PAPERDOLL_HEAD,
		Inventory.PAPERDOLL_CHEST,
		Inventory.PAPERDOLL_LEGS,
		Inventory.PAPERDOLL_GLOVES,
		Inventory.PAPERDOLL_FEET,
		Inventory.PAPERDOLL_NECK,
		Inventory.PAPERDOLL_LEAR,
		Inventory.PAPERDOLL_REAR,
		Inventory.PAPERDOLL_LFINGER,
		Inventory.PAPERDOLL_RFINGER,
		Inventory.PAPERDOLL_UNDER,
		Inventory.PAPERDOLL_CLOAK,
		Inventory.PAPERDOLL_HAIR,
		Inventory.PAPERDOLL_HAIR2
	};
	private static final Map<Integer, Long> ASKED = new ConcurrentHashMap<>();
	/** An order from the desk: the old windows it would open stay closed. */
	private static final ThreadLocal<Boolean> QUIET = ThreadLocal.withInitial(() -> false);

	private AiCrewDesk()
	{
	}

	static boolean quiet()
	{
		return QUIET.get();
	}

	/** AiCrew.menu: the captain asks for the menu by a word or a hot key. @return {@code true} - his client has the desk and opens it */
	static boolean open(Player owner)
	{
		if (quiet())
		{
			return true;
		}
		if ((System.currentTimeMillis() - ASKED.getOrDefault(owner.getObjectId(), 0L)) > ALIVE_MS)
		{
			return false;
		}
		send(owner, Map.of("open", true));
		return true;
	}

	/** "" - the state, "packs" - the ready packs, "wish ..." - the words for the tactic, "do ..." - an order of {@link AiCrew#click}. */
	static void click(Player owner, String command)
	{
		ASKED.put(owner.getObjectId(), System.currentTimeMillis());
		if (command.equals("packs"))
		{
			send(owner, Map.of("packs", packs()));
			return;
		}
		if (command.startsWith("notices "))
		{
			send(owner, Map.of("notices", AiNotices.handle(owner, command.substring(8))));
			return;
		}
		if (command.startsWith("store "))
		{
			send(owner, Map.of("store", AiStore.handle(owner, command.substring(6))));
			return;
		}
		if (command.startsWith("fast "))
		{
			send(owner, Map.of("fast", AiCrewTransfer.handle(owner, command.substring(5))));
			return;
		}
		if (command.startsWith("bag ") || command.startsWith("equip ") || command.startsWith("unequip "))
		{
			send(owner, Map.of("bag", AiCrewGearDesk.handle(owner, command)));
			return;
		}
		if (command.startsWith("wish ") && !AiCrew.crew(owner).isEmpty())
		{
			final String wish = command.substring(5).trim();
			if (!wish.isEmpty())
			{
				AiCrewTactics.wish(owner, wish.substring(0, Math.min(WISH_MAX, wish.length())));
			}
		}
		else if (command.startsWith("do ") && !command.startsWith("do desk"))
		{
			QUIET.set(true);
			try
			{
				AiCrew.click(owner, command.substring(3).trim());
			}
			finally
			{
				QUIET.remove();
			}
		}
		send(owner, Map.of("state", state(owner)));
	}

	static void send(Player owner, Map<String, Object> what)
	{
		owner.sendPacket(new CreatureSay(null, ChatType.GENERAL, "LVCrew", AiConsole.json(what)));
	}

	/** Pure (test). */
	static List<Object> packs()
	{
		final List<Object> out = new ArrayList<>();
		Arrays.stream(AiCrewPack.Pack.values()).sorted(Comparator.comparingInt(AiCrewPack.Pack::size)).forEach(p ->
		{
			final Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", p.name());
			m.put("title", p.title);
			m.put("size", p.size());
			m.put("plus", p.plus);
			m.put("minus", p.minus);
			m.put("people", String.join(", ", p.places().stream().map(n -> AiCompanion.title(n) + " (" + AiCrewPack.job(n) + ")").toList()));
			out.add(m);
		});
		return out;
	}

	/** Pure (test): what he runs out of. */
	static List<String> low(int shots, boolean bow, int arrows)
	{
		final List<String> out = new ArrayList<>();
		if (shots < FEW_SHOTS)
		{
			out.add("соски");
		}
		if (bow && (arrows < FEW_ARROWS))
		{
			out.add("стріли");
		}
		return out;
	}

	private static Map<String, Object> state(Player owner)
	{
		final String name = owner.getName();
		final AiCrew.Team team = AiCrew.team(owner);
		final AiCrewLife.Book book = AiCrewLife.book(name);
		final List<AiBot> crew = AiCrew.crew(owner);
		final AiCrewPack.Pack pack = AiCrewPack.of(name);
		final String chief = AiCompanion.picker(name);
		final String goal = AiCrewLife.goalText(owner);
		final AiCrewTrip.Trip trip = team.trip;
		final Map<String, Object> m = new LinkedHashMap<>();
		m.put("pack", crew.isEmpty() ? "" : pack == null ? AiCrewPack.CUSTOM : pack.name());
		m.put("title", crew.isEmpty() ? "" : AiCrewPack.title(name));
		m.put("auto", team.auto);
		m.put("wardrobe", true);
		m.put("spread", team.spread && (chief != null));
		m.put("stance", team.stance.name());
		m.put("chief", chief == null ? "" : chief);
		m.put("pull", team.puller != null);
		m.put("camp", team.campUntil > 0);
		m.put("goal", goal == null ? "" : goal);
		m.put("trip", trip == null ? "" : trip.place.name());
		final TreeSet<String> away = new TreeSet<>(book.profs.keySet());
		book.wolves.keySet().stream().filter(n -> AiCrewWolf.away(name, n)).forEach(away::add);
		AiCrewBuild.all().stream().filter(n -> AiCrewQuest.away(name, n)).forEach(away::add);
		m.put("away", away.stream().map(AiCompanion::title).toList());
		final List<Object> people = new ArrayList<>();
		crew.forEach(b -> people.add(one(owner, b)));
		m.put("crew", people);
		m.put("tactic", crew.isEmpty() ? null : tactic(name, team, book, crew));
		return m;
	}

	private static Map<String, Object> tactic(String owner, AiCrew.Team team, AiCrewLife.Book book, List<AiBot> crew)
	{
		final AiCrewTactics.Tactic t = AiCrewTactics.of(owner);
		final Map<String, Object> m = new LinkedHashMap<>();
		m.put("name", t.name());
		m.put("plan", t.plan());
		m.put("care", t.care());
		m.put("opening", t.opening().title);
		m.put("order", book.opening);
		m.put("ai", t.ai());
		m.put("asking", team.asking);
		m.put("roles", crew.stream().map(b -> List.of(AiCompanion.title(b.getName()), t.roles().getOrDefault(b.getName(), "допомагає паку"))).toList());
		return m;
	}

	static Map<String, Object> one(Player owner, AiBot bot)
	{
		final Player p = bot.getPlayer();
		final Inventory bag = p.getInventory();
		final int grade = AiSocial.weaponGrade(p);
		final boolean mage = AiSocial.profile(p).mage();
		final boolean bow = AiSocial.hasBow(p);
		final int shot = AiBrain.shotOf(mage, grade);
		int shots = count(bag, shot);
		if (mage)
		{
			shots += count(bag, AiBrain.plainSpiritshotFor(grade));
		}
		if (grade == 0)
		{
			shots += count(bag, mage ? AiBrain.BEGINNER_SPIRITSHOT : AiBrain.BEGINNER_SOULSHOT);
		}
		final int arrow = AiBrain.arrowFor(grade);
		final int arrows = bow ? count(bag, arrow) : 0;
		final Map<String, Object> m = new LinkedHashMap<>();
		m.put("name", p.getName());
		m.put("title", AiCompanion.title(p.getName()));
		m.put("job", AiCrewPack.job(p.getName()));
		m.put("class", p.getPlayerClass().getId());
		m.put("level", p.getLevel());
		m.put("cp", List.of((int) p.getCurrentCp(), p.getMaxCp()));
		m.put("hp", List.of((int) p.getCurrentHp(), p.getMaxHp()));
		m.put("mp", List.of((int) p.getCurrentMp(), p.getMaxMp()));
		m.put("state", p.isDead() ? "загинув" : bot.getCombat().isFighting() || p.isInCombat() ? "у бою" : p.isSitting() ? "відпочиває" : p.isMoving() ? "у дорозі" : "поруч");
		m.put("dist", (int) p.calculateDistance3D(owner));
		m.put("adena", p.getAdena());
		m.put("shots", List.of(shot, shots));
		m.put("arrows", bow ? List.of(arrow, arrows) : List.of(0, 0));
		m.put("potions", AiSupply.HP_POTIONS.stream().distinct().mapToInt(id -> count(bag, id)).sum());
		m.put("low", low(shots, bow, arrows));
		final List<Object> gear = new ArrayList<>();
		for (int slot : SLOTS)
		{
			final Item item = bag.getPaperdollItem(slot);
			gear.add(item == null ? List.of(0, 0) : List.of(item.getId(), item.getEnchantLevel()));
		}
		m.put("gear", gear);
		return m;
	}

	private static int count(Inventory bag, int id)
	{
		return bag.getInventoryItemCount(id, -1);
	}
}
