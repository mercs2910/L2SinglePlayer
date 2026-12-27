package org.l2jmobius.gameserver.aibots;

import java.util.List;

import org.l2jmobius.commons.network.buffer.WriteBuffer;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.Summon;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.network.GameClient;
import org.l2jmobius.gameserver.network.serverpackets.PartySmallWindowUpdate;

/** Party-only summon snapshots. The normal 0x52 prefix identifies the owner and remains readable by Interlude. */
public final class AiPartyPets extends PartySmallWindowUpdate
{
	private final Party party;
	private final Player owner;

	private AiPartyPets(Party party, Player owner)
	{
		super(owner);
		this.party = party;
		this.owner = owner;
	}

	/** Both a join and a leader change rebuild the roster before sending the pets. */
	public static void refresh(Party party)
	{
		for (Player member : party.getMembers())
		{
			if (member != null && member.getParty() == party && member.hasSummon()) update(member);
		}
	}

	/** Summon status changes already share Mobius's delayed effect update. Dismissal is immediate. */
	public static void update(Player owner)
	{
		Party party = owner.getParty();
		if (party != null && party.containsPlayer(owner))
			party.broadcastToPartyMembers(owner, new AiPartyPets(party, owner));
	}

	@Override
	public void writeImpl(GameClient client, WriteBuffer buffer)
	{
		// The network queue may outlive a party or a summon. An empty payload is dropped by Client.write.
		Player viewer = client.getPlayer();
		if (viewer == null || viewer == owner || viewer.getParty() != party || owner.getParty() != party
			|| !party.containsPlayer(viewer) || !party.containsPlayer(owner)) return;

		Summon pet = owner.getSummon();
		Snapshot current = pet != null && pet.getOwner() == owner && pet.isSpawned() ? Snapshot.of(pet) : null;
		super.writeImpl(client, buffer);
		writeTail(buffer, current);
	}

	record Effect(int id, int level, int seconds) {}
	record Snapshot(int objectId, int type, int npcId, String name, int level,
		int hp, int maxHp, int mp, int maxMp, List<Effect> effects)
	{
		static Snapshot of(Summon pet)
		{
			String name = pet.getName();
			if (name == null || name.isBlank()) name = pet.getTemplate().getName();
			// Same visible groups and effect identifiers as the owner's PartySpelled.
			var effects = pet.getEffectList().getEffects().stream()
				.filter(info -> info.isInUse() && !info.isRemoved() && !info.getSkill().isHealingPotionSkill())
				.map(info -> new Effect(info.getSkill().getDisplayId(), info.getSkill().getDisplayLevel(), info.getTime()))
				.toList();
			return new Snapshot(pet.getObjectId(), pet.getSummonType(), pet.getId(), name, pet.getLevel(),
				(int) pet.getCurrentHp(), pet.getMaxHp(), (int) pet.getCurrentMp(), pet.getMaxMp(), effects);
		}
	}

	static void writeTail(WriteBuffer buffer, Snapshot pet)
	{
		buffer.writeInt(0x31544550); // PET1, little endian
		buffer.writeInt(pet == null ? 0 : pet.objectId);
		if (pet == null) return;
		buffer.writeInt(pet.type); // PetInfo: 1 servitor, 2 pet
		buffer.writeInt(pet.npcId);
		buffer.writeString(pet.name);
		buffer.writeInt(pet.level);
		buffer.writeInt(pet.hp);
		buffer.writeInt(pet.maxHp);
		buffer.writeInt(pet.mp);
		buffer.writeInt(pet.maxMp);
		buffer.writeInt(pet.effects.size());
		for (Effect effect : pet.effects)
		{
			buffer.writeInt(effect.id);
			buffer.writeShort(effect.level);
			buffer.writeInt(effect.seconds);
		}
	}
}
