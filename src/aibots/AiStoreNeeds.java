package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;

/** Suggestions only. The store owns membership checks, pending requests, cooldowns and the owner's decision. */
final class AiStoreNeeds
{
	record Need(int who, int objectId, int n, String reason, int recipe, int breakId, int smith) {}
	private record Low(int who, int id, int fallback, int have, int threshold, int target, String what) {}
	private record Upgrade(int who, Item item, long gain) {}

	private static final int FEW_POTIONS = 3;
	private static final int LIFE_ELIXIR_NG = 8622;

	private AiStoreNeeds()
	{
	}

	static boolean archer(Player p)
	{
		return AiSocial.hasBow(p) || AiSocial.profile(p).weapons().contains("BOW");
	}

	static List<Need> suggest(List<Player> members, Collection<Item> items, List<Map<String, Object>> recipes, Set<Integer> marked)
	{
		if (items.isEmpty())
		{
			return List.of();
		}
		final Map<Integer, Item> stacks = new HashMap<>();
		final Set<Integer> scrap = new HashSet<>();
		final List<Item> gear = new ArrayList<>();
		for (Item item : items)
		{
			if ((item.getCount() <= 0) || item.isEquipped())
			{
				continue;
			}
			if (marked.contains(item.getObjectId()))
			{
				scrap.add(item.getObjectId());
			}
			else if (item.isStackable())
			{
				stacks.merge(item.getId(), item, (a, b) -> a.getCount() >= b.getCount() ? a : b);
			}
			else if (item.isEquipable() && (AiData.getGear(item.getId()) != null))
			{
				gear.add(item);
			}
		}

		final Map<Integer, AiBrain.Profile> bots = new HashMap<>();
		final List<Low> low = new ArrayList<>();
		final Map<Integer, Integer> reserve = new HashMap<>();
		for (Player p : members)
		{
			if (!p.isOnline() || p.isDead() || bots.containsKey(p.getObjectId()) || !AiBotManager.getInstance().isBot(p))
			{
				continue;
			}
			final AiBrain.Profile profile = AiSocial.profile(p);
			bots.put(p.getObjectId(), profile);
			checkBag(p, profile, low, reserve);
		}
		if (bots.isEmpty())
		{
			return List.of();
		}
		final List<Need> out = new ArrayList<>();
		final Set<Integer> urgent = new HashSet<>();
		low.forEach(l -> urgent.add(l.id()));
		final Need craft = workshop(recipes, bots.keySet(), stacks, scrap, reserve, urgent);
		if (craft != null)
		{
			out.add(craft);
		}

		// Empty bags first. Never promise the same last stack to multiple people in this pass.
		final Set<Integer> asked = new HashSet<>();
		final Map<Integer, Integer> left = new HashMap<>();
		stacks.forEach((id, item) -> left.put(id, item.getCount()));
		low.sort(Comparator.comparingDouble(l -> (double) l.have() / l.threshold()));
		for (Low l : low)
		{
			final int id = left.getOrDefault(l.id(), 0) > 0 ? l.id() : l.fallback();
			final int n = Math.min(l.target() - l.have(), left.getOrDefault(id, 0));
			if ((n > 0) && asked.add(l.who()))
			{
				left.put(id, left.get(id) - n);
				out.add(new Need(l.who(), stacks.get(id).getObjectId(), n, "Запас " + l.what() + " на полювання — " + l.have() + ".", 0, 0, 0));
			}
		}
		if (!gear.isEmpty())
		{
			upgrades(members, bots, gear, asked, out);
		}
		return out;
	}

	private static void checkBag(Player p, AiBrain.Profile profile, List<Low> low, Map<Integer, Integer> reserve)
	{
		final Inventory bag = p.getInventory();
		final int who = p.getObjectId();
		if (p.getActiveWeaponInstance() != null)
		{
			final int grade = AiSocial.weaponGrade(p);
			if (AiSocial.hasBow(p))
			{
				final int arrow = AiBrain.arrowFor(grade);
				check(low, reserve, new Low(who, arrow, 0, bag.getInventoryItemCount(arrow, -1), AiCrewDesk.FEW_ARROWS, 500, "стріл"));
			}
			final int shot = AiBrain.shotFor(profile, grade);
			final int plain = profile.mage() ? AiBrain.plainSpiritshotFor(grade) : 0;
			long shots = bag.getInventoryItemCount(shot, -1);
			if (plain != 0)
			{
				shots += bag.getInventoryItemCount(plain, -1);
			}
			if (grade == 0)
			{
				shots += bag.getInventoryItemCount(AiBrain.beginnerShotFor(profile), -1);
			}
			check(low, reserve, new Low(who, shot, plain, (int) Math.min(Integer.MAX_VALUE, shots), AiCrewDesk.FEW_SHOTS, 500, "зарядів"));
		}
		final long hp = AiSupply.HP_POTIONS.stream().distinct().mapToLong(id -> bag.getInventoryItemCount(id, -1)).sum();
		final int potion = AiBrain.potionFor(p.getLevel());
		final int lesser = AiBrain.potionFor(p.getLevel() >= AiBrain.GHP_LEVEL ? 20 : 1);
		check(low, reserve, new Low(who, potion, lesser, (int) Math.min(Integer.MAX_VALUE, hp), FEW_POTIONS, 10, "лікувальних зіль"));
		reserve.putIfAbsent(LIFE_ELIXIR_NG + AiBrain.gradeForLevel(p.getLevel()), 10);
	}

	/** Keep a small reserve for each type in use, plus the actual shortages of today's party. */
	private static void check(List<Low> low, Map<Integer, Integer> reserve, Low line)
	{
		reserve.putIfAbsent(line.id(), line.target());
		if (line.have() < line.threshold())
		{
			low.add(line);
			reserve.merge(line.id(), line.target() - line.have(), Integer::sum);
		}
	}

	private static Need workshop(List<Map<String, Object>> recipes, Set<Integer> bots, Map<Integer, Item> stacks, Set<Integer> scrap, Map<Integer, Integer> reserve, Set<Integer> urgent)
	{
		Need best = null;
		double priority = -1;
		for (Map<String, Object> r : recipes)
		{
			final int smith = (int) r.get("smith");
			final int max = (int) r.get("max");
			final int objectId = (int) r.get("breakId");
			if (!bots.contains(smith) || (max < 1) || !"".equals(r.get("issue")) || ((objectId != 0) && !scrap.contains(objectId)))
			{
				continue;
			}
			final int recipe = (int) r.get("id");
			if (recipe == 0)
			{
				if ((objectId > 0) && (best == null))
				{
					best = new Need(smith, 0, 1, "Розберу позначену річ на кристали для складу.", 0, objectId, smith);
				}
				continue;
			}
			// Workshop presents the finished product first, then any unused crystals.
			final List<?> product = (List<?>) ((List<?>) r.get("gain")).getFirst();
			final int id = (int) product.get(0);
			final int batch = (int) product.get(1);
			final int target = reserve.getOrDefault(id, 0);
			final int have = stacks.containsKey(id) ? stacks.get(id).getCount() : 0;
			if ((batch < 1) || (target <= have) || ((recipe < 0) != (objectId > 0)))
			{
				continue;
			}
			// Current shortages before the reserve. Within each group, use ingredients before breaking gear.
			final double score = (urgent.contains(id) ? 2 : 0) + (objectId == 0 ? 1 : 0) + ((double) (target - have) / target);
			if (score > priority)
			{
				priority = score;
				final int n = objectId > 0 ? 1 : Math.min(max, Math.ceilDiv(target - have, batch));
				final String what = AiBrain.isArrow(id) ? "стріл" : AiBrain.isShot(id) ? "зарядів" : "зілля";
				final String reason = objectId > 0 ? "Розберу позначену річ і поповню запас " + what + "." : "Поповню запас " + what + ". На складі — " + have + ".";
				best = new Need(smith, 0, n, reason, recipe, objectId, smith);
			}
		}
		return best;
	}

	/** Protect even small upgrades from dismantling. Asking for a handout uses the higher clan threshold. */
	static boolean upgrade(Player p, Item item)
	{
		final AiBrain.Profile profile = AiSocial.profile(p);
		return gain(p, profile, owned(p, profile), item, false) > 0;
	}

	private static long gain(Player p, AiBrain.Profile profile, long[] worn, Item item, boolean asking)
	{
		final AiData.Gear g = AiData.getGear(item.getId());
		if ((g == null) || (g.temp() > 0) || !AiBrain.slotOpen(profile, g))
		{
			return 0;
		}
		final int slot = AiBrain.worstSlot(g.slot(), worn);
		final long score = AiBrain.score(g, profile, p.getLevel());
		if ((slot < 0) || (score <= worn[slot]) || (asking && !AiClanNeeds.upgrade(score, worn[slot])) || !AiSocial.wearable(p, item))
		{
			return 0;
		}
		return score - worn[slot];
	}

	/** A spare already in the bag counts too, including the second ring or earring. */
	private static long[] owned(Player p, AiBrain.Profile profile)
	{
		final long[] worn = AiSocial.equippedScores(p, profile);
		for (Item own : p.getInventory().getItems())
		{
			final AiData.Gear g = own.isEquipped() || !own.isEquipable() ? null : AiData.getGear(own.getId());
			final int slot = g == null ? -1 : AiBrain.worstSlot(g.slot(), worn);
			if ((slot >= 0) && AiSocial.countsAsGear(p, own))
			{
				worn[slot] = Math.max(worn[slot], AiBrain.score(g, profile, p.getLevel()));
			}
		}
		return worn;
	}

	static final String GEAR_REASON = "Ця річ краща за моє спорядження. Можна взяти?";

	static boolean replaced(long equipped, long candidate, long gain)
	{
		return (equipped > 0) && (candidate > 0) && (equipped >= candidate) && (gain == 0);
	}

	/** Compare against worn gear only. Counting the candidate itself would return new upgrades. */
	static boolean redundant(Player p, Item item)
	{
		final var g = AiData.getGear(item.getId());
		if ((g == null) || item.isEquipped() || (AiCrewGearDesk.manual(p.getObjectId(), System.currentTimeMillis()) != null))
		{
			return false;
		}
		final var profile = AiSocial.profile(p);
		final long[] worn = AiSocial.equippedScores(p, profile);
		final int slot = AiBrain.worstSlot(g.slot(), worn);
		if (slot < 0)
		{
			return false;
		}
		final Item current = p.getInventory().getPaperdollItem(AiSocial.paperdoll(slot));
		return (current != null) && !current.isShadowItem() && !current.isTimeLimitedItem()
			&& ((current.getId() == item.getId()) || (replaced(worn[slot], AiBrain.score(g, profile, p.getLevel()), AiWorth.gain(p, profile, g, item, false))
				&& (AiBrain.planSet(profile, g, p.getLevel()) <= 0)));
	}

	static boolean useful(Player p, Item item)
	{
		return upgrade(p, item) && (AiWorth.gain(p, AiSocial.profile(p), AiData.getGear(item.getId()), item, false) > 0);
	}

	private static void upgrades(List<Player> members, Map<Integer, AiBrain.Profile> bots, List<Item> gear, Set<Integer> asked, List<Need> out)
	{
		final List<Upgrade> upgrades = new ArrayList<>();
		final long now = System.currentTimeMillis();
		for (Player p : members)
		{
			final int who = p.getObjectId();
			final AiBrain.Profile profile = bots.get(who);
			if ((profile == null) || asked.contains(who) || (AiCrewGearDesk.manual(who, now) != null))
			{
				continue;
			}
			final long[] worn = owned(p, profile);
			for (Item item : gear)
			{
				final long gain = gain(p, profile, worn, item, true);
				if ((gain > 0) && (AiWorth.gain(p, profile, AiData.getGear(item.getId()), item, false) > 0))
				{
					upgrades.add(new Upgrade(who, item, gain));
				}
			}
		}
		upgrades.sort(Comparator.comparingLong(Upgrade::gain).reversed());
		final Set<Integer> chosen = new HashSet<>();
		for (Upgrade u : upgrades)
		{
			if (!asked.contains(u.who()) && chosen.add(u.item().getObjectId()))
			{
				asked.add(u.who());
				out.add(new Need(u.who(), u.item().getObjectId(), 1, GEAR_REASON, 0, 0, 0));
			}
		}
	}
}
