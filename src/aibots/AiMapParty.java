/*
 * Read-only snapshot of a local player's current party for the Alt+B calculator.
 * No inventory contents, accounts, locations or other parties are exported.
 */
package org.l2jmobius.gameserver.aibots;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import org.l2jmobius.commons.util.IXmlReader;
import org.l2jmobius.gameserver.data.holders.ArmorSet;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.item.EtcItem;
import org.l2jmobius.gameserver.entity.item.enums.ShotType;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.type.ActionType;
import org.l2jmobius.gameserver.entity.item.type.ArmorType;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.network.GameClient;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

final class AiMapParty
{
	private static final String OFFLINE = "{\"self\":0,\"members\":[],\"error\":\"offline\"}";
	private static final String AMBIGUOUS = "{\"self\":0,\"members\":[],\"error\":\"ambiguous\"}";
	// Inventory.PAPERDOLL_* order. Both one- and two-handed weapons use RHAND.
	private static final String[] SLOTS =
	{
		"under", "lear", "rear", "neck", "lfinger", "rfinger", "head", "rhand", "lhand", "gloves", "chest", "legs", "feet", "cloak", "face", "hair", "hair2"
	};

	private AiMapParty()
	{
	}

	private static boolean localPlayer(Player p)
	{
		if ((p == null) || !p.isOnline() || p.isFakePlayer())
		{
			return false;
		}
		final GameClient client = p.getClient();
		if ((client == null) || client.isDetached() || (client.getPlayer() != p) || AiBotManager.getInstance().isBot(p))
		{
			return false;
		}
		final String ip = client.getIp();
		return "127.0.0.1".equals(ip) || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip);
	}

	/** An explicit ID never falls back to whoever is currently online. */
	private static List<Player> locals(String player)
	{
		if (player == null)
		{
			return World.getPlayers().stream().filter(AiMapParty::localPlayer).toList();
		}
		final long id = player.matches("[1-9][0-9]{0,9}") ? Long.parseLong(player) : 0;
		final Player p = (id > 0) && (id <= Integer.MAX_VALUE) ? World.getPlayer((int) id) : null;
		return localPlayer(p) ? List.of(p) : List.of();
	}

	/** The local live player with this ID; without an ID - the only local one. {@code null} - nobody fits. */
	static Player self(String player)
	{
		final List<Player> found = locals(player);
		return found.size() == 1 ? found.get(0) : null;
	}

	static String json(String player)
	{
		final List<Player> found = locals(player);
		if (found.size() != 1)
		{
			return found.isEmpty() ? OFFLINE : AMBIGUOUS;
		}
		final Player self = found.get(0);
		final boolean night = GameTimeTaskManager.getInstance().isNight();
		final Party party = self.getParty();
		final List<Map<String, Object>> members = new ArrayList<>();
		members.add(member(self, night));
		if (party != null)
		{
			for (Player p : party.getMembers())
			{
				if ((p != null) && (p != self) && (p.getParty() == party) && p.isOnline())
				{
					members.add(member(p, night));
				}
			}
		}
		if (!localPlayer(self) || (self.getParty() != party))
		{
			return OFFLINE;
		}
		return AiBehavior.toJson(Map.of("self", self.getObjectId(), "members", members));
	}

	private static Map<String, Object> member(Player p, boolean night)
	{
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", p.getObjectId());
		out.put("name", p.getName());
		out.put("job", p.getPlayerClass().getId());
		out.put("level", p.getLevel());
		out.put("hp", p.getCurrentHpPercent());
		out.put("night", night);
		out.put("tattoos", Map.of("STR", p.getHennaStatSTR(), "DEX", p.getHennaStatDEX(), "INT", p.getHennaStatINT(), "WIT", p.getHennaStatWIT()));

		final Inventory inventory = p.getInventory();
		final List<Map<String, Object>> equipment = new ArrayList<>();
		final Item[] worn = new Item[SLOTS.length];
		for (int slot = 0; slot < SLOTS.length; slot++)
		{
			final Item item = inventory.getPaperdollItem(slot);
			worn[slot] = item;
			if (item != null)
			{
				equipment.add(Map.of("slot", SLOTS[slot], "id", item.getId(), "name", item.getName(), "enchant", item.getEnchantLevel()));
			}
		}
		out.put("equipment", equipment);
		final Item left = worn[Inventory.PAPERDOLL_LHAND];
		final Item right = worn[Inventory.PAPERDOLL_RHAND];
		final Item chest = worn[Inventory.PAPERDOLL_CHEST];
		out.put("shield", (left != null) && (left.getItemType() == ArmorType.SHIELD));
		out.put("weaponType", right != null ? right.getItemType().toString() : "NONE");
		out.put("armorType", chest != null ? chest.getItemType().toString() : "NONE");
		out.put("armor", armor(worn));
		shots(p, right, out);

		// The core includes item, set and augmentation skills in this same map.
		final List<Map<String, Object>> skills = new ArrayList<>();
		for (Skill skill : p.getAllSkills())
		{
			skills.add(Map.of("id", skill.getId(), "name", skill.getName(), "rank", skill.getLevel(), "passive", skill.isPassive()));
		}
		out.put("skills", skills);
		final List<Map<String, Object>> effects = new ArrayList<>();
		for (BuffInfo info : p.getEffectList().getEffects())
		{
			final Skill skill = info.getSkill();
			if ((skill != null) && info.isInUse() && !info.isRemoved())
			{
				effects.add(Map.of("id", skill.getId(), "name", skill.getName(), "rank", skill.getLevel(), "debuff", skill.isDebuff()));
			}
		}
		out.put("effects", effects);
		return out;
	}

	/** Between attacks a shot may be on auto use but not charged yet. Ignore pet shots and other grades. */
	private static void shots(Player p, Item weapon, Map<String, Object> out)
	{
		boolean physical = (weapon != null) && weapon.isChargedShot(ShotType.SOULSHOTS);
		int magic = weapon == null ? 0 : weapon.isChargedShot(ShotType.BLESSED_SPIRITSHOTS) ? 2 : weapon.isChargedShot(ShotType.SPIRITSHOTS) ? 1 : 0;
		if (weapon != null)
		{
			for (int id : p.getAutoSoulShot())
			{
				final Item item = p.getInventory().getItemByItemId(id);
				final EtcItem shot = item == null ? null : item.getEtcItem();
				if ((shot == null) || (shot.getCrystalType() != weapon.getTemplate().getCrystalTypePlus()))
				{
					continue;
				}
				if (shot.getDefaultAction() == ActionType.SOULSHOT)
				{
					physical = true;
				}
				else if (shot.getDefaultAction() == ActionType.SPIRITSHOT)
				{
					magic = Math.max(magic, shot.isBlessed() ? 2 : 1);
				}
			}
		}
		out.put("shots", physical);
		out.put("spellshot", magic);
	}

	private static int itemId(Item item)
	{
		return item == null ? 0 : item.getId();
	}

	private static int armor(Item[] worn)
	{
		final int chest = itemId(worn[Inventory.PAPERDOLL_CHEST]);
		final ArmorSet set = ArmorSetData.getInstance().getSet(chest);
		if ((set == null) || !set.containAll(chest, itemId(worn[Inventory.PAPERDOLL_LEGS]), itemId(worn[Inventory.PAPERDOLL_HEAD]), itemId(worn[Inventory.PAPERDOLL_GLOVES]), itemId(worn[Inventory.PAPERDOLL_FEET])))
		{
			return 0;
		}
		return SetIds.INSTANCE.byChest.getOrDefault(chest, 0);
	}

	/** The core indexes sets only by chest item. The calculator uses the XML set ID from *_grade.xml. */
	private static final class SetIds implements IXmlReader
	{
		static final SetIds INSTANCE = new SetIds();
		final Map<Integer, Integer> byChest = new HashMap<>();

		private SetIds()
		{
			load();
		}

		@Override
		public void load()
		{
			final File[] files = new File("data/stats/armorsets").listFiles((dir, name) -> name.endsWith("_grade.xml"));
			if (files != null)
			{
				for (File file : files)
				{
					parseFile(file);
				}
			}
		}

		@Override
		public void parseDocument(Document document, File file)
		{
			final NodeList sets = document.getElementsByTagName("set");
			for (int i = 0; i < sets.getLength(); i++)
			{
				final Element set = (Element) sets.item(i);
				final Element chest = (Element) set.getElementsByTagName("chest").item(0);
				byChest.put(Integer.parseInt(chest.getAttribute("id")), Integer.parseInt(set.getAttribute("id")));
			}
		}
	}
}
