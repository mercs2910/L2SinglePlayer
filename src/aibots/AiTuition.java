package org.l2jmobius.gameserver.aibots;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** A captain may pay a quoted shortfall directly to the Class Manager. No transfer to a bot or a warehouse. */
final class AiTuition
{
	private static final String STALE = "Заявка вже неактуальна. Перевір професію та суму в сповіщеннях.";

	private AiTuition()
	{
	}

	private static boolean live(Player p)
	{
		return (p != null) && p.isOnline() && (World.getPlayer(p.getObjectId()) == p);
	}

	private static Player captain(AiBot bot)
	{
		if (AiArtisans.worker(bot))
		{
			final Player owner = AiArtisans.owner(bot);
			return (owner != null) && AiArtisans.members(owner).contains(bot) ? owner : null;
		}
		final String name = AiCompanion.owner(bot);
		if ((name == null) || !AiCompanion.serving(bot) || AiCrewLife.out(name, bot.getName()))
		{
			return null;
		}
		final Player owner = World.getPlayer(name);
		return live(owner) && AiCrew.crew(owner).contains(bot) ? owner : null;
	}

	/** Match AiCrewProf for the standing crew and AiReflex's quest-first policy for independent workers. */
	private static int fee(AiBot bot, Player p)
	{
		if (!live(p) || p.isDead() || p.isSubClassActive() || p.isChangingClass() || AiCrewProf.errand(bot))
		{
			return 0;
		}
		final PlayerClass current = p.getPlayerClass();
		if ((p.getLevel() < AiBrain.professionLevel(current.level())) || current.getNextClasses().isEmpty())
		{
			return 0;
		}
		if (AiCompanion.crew(bot.getName()))
		{
			return AiCrewProf.fee(p);
		}
		final int price = AiBrain.professionFee(current.level());
		return (price > p.getAdena()) && !bot.getQuest().prefersQuest() ? price : 0;
	}

	/** A request may arrive in the field. Payment itself is available only in a peace zone. */
	static int need(AiBot bot)
	{
		final Player p = bot == null ? null : bot.getPlayer();
		if ((p == null) || (captain(bot) == null))
		{
			return 0;
		}
		final int price = fee(bot, p);
		return price > 0 ? Math.max(0, price - p.getAdena()) : 0;
	}

	private static boolean ready(Player p)
	{
		return AiCrewGear.free(p) && !p.isInCombat() && !p.isTeleporting() && !p.isChangingClass()
			&& !p.isInOlympiadMode() && p.isInsideZone(ZoneId.PEACE);
	}

	/** expectedClass is the current class in the saved request. Return null only after an actual promotion. */
	static String pay(Player owner, AiBot bot, int expectedClass, int expectedAmount)
	{
		final Player p = bot == null ? null : bot.getPlayer();
		if ((p == null) || (p == owner) || !live(owner) || (expectedAmount <= 0))
		{
			return STALE;
		}
		// Same order as the automatic party collection and the bot's own class purchase.
		synchronized (AiCrew.team(owner))
		{
			synchronized (p)
			{
				if ((p != bot.getPlayer()) || !live(owner) || !live(p) || (captain(bot) != owner))
				{
					return "Персонаж уже не в твоєму загоні або вийшов з гри.";
				}
				if (!ready(owner) || !ready(p))
				{
					return "Для оплати ви обоє маєте бути в мирній зоні, поза боєм і торгівлею.";
				}
				final PlayerClass current = p.getPlayerClass();
				final int price = fee(bot, p);
				if ((current.getId() != expectedClass) || (price <= 0) || ((price - p.getAdena()) != expectedAmount))
				{
					return STALE;
				}
				if (!owner.reduceAdena(ItemProcessType.FEE, expectedAmount, p, false))
				{
					return "У твоєму інвентарі бракує адени для оплати професії.";
				}
				boolean paid = false;
				try
				{
					if ((p != bot.getPlayer()) || (captain(bot) != owner) || !ready(owner) || !ready(p) || (fee(bot, p) != price))
					{
						return STALE;
					}
					paid = new AiReflex(bot).buyProfession(p, current, price, expectedAmount);
					return paid ? null : STALE;
				}
				finally
				{
					if (!paid)
					{
						owner.addAdena(ItemProcessType.REFUND, expectedAmount, p, false);
					}
				}
			}
		}
	}
}
