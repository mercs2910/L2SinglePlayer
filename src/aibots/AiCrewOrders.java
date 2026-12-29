/*
 * Context orders for a captain's own companions. Rules are about a species;
 * a strike binds a single live monster and a single serving player, never a name or the captain's next target.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.geoengine.GeoEngine;

final class AiCrewOrders
{
	private static final long STRIKE_MS = 60_000L;
	private volatile Map<Integer, String> rules = Map.of();
	private final Map<Integer, Strike> strikes = new ConcurrentHashMap<>();
	private volatile Player session;

	private record Strike(Monster monster, int object, long until)
	{
		boolean ended(long now)
		{
			return (now >= until) || (monster.getObjectId() != object) || !AiBattle.normal(monster) || AiCrewFight.slept(monster);
		}
	}

	record Request(String action, int member, int monster)
	{
		/** Both ids are world object ids. Never fall back to a new selection after a stale click. */
		static Request parse(String[] fields)
		{
			if (fields.length < 3)
			{
				return null;
			}
			final boolean mate = fields[0].equals("mate");
			final String action = fields[1];
			final boolean attack = action.equals("attack");
			if ((!mate && !fields[0].equals("mark")) || (fields.length != (mate && attack ? 4 : 3))
				|| (!attack && !(mate ? List.of("stay", "follow", "reset") : List.of("prefer", "ignore", "clear")).contains(action)))
			{
				return null;
			}
			try
			{
				final int first = Integer.parseInt(fields[2]);
				final int last = Integer.parseInt(fields[fields.length - 1]);
				return (first <= 0) || (last <= 0) ? null : new Request(action, mate ? first : 0, !mate || attack ? last : 0);
			}
			catch (NumberFormatException badId)
			{
				return null;
			}
		}
	}

	synchronized void begin(Player owner)
	{
		if (session != owner)
		{
			rules = Map.of();
			cancel();
			session = owner;
		}
	}

	void cancel()
	{
		strikes.clear();
	}

	void tick(Player owner, long now)
	{
		begin(owner);
		if (!strikes.isEmpty())
		{
			strikes.values().removeIf(s -> s.ended(now));
		}
	}

	boolean hasRules()
	{
		return !rules.isEmpty();
	}

	synchronized void mark(int npc, String action)
	{
		final Map<Integer, String> next = new HashMap<>(rules);
		switch (action)
		{
			case "prefer", "ignore" -> next.put(npc, action);
			case "clear" -> next.remove(npc);
		}
		rules = Map.copyOf(next);
	}

	/** A click during a sort may change the next choice, never the comparator mid-sort. */
	Comparator<Monster> priority()
	{
		final Map<Integer, String> snapshot = rules;
		return snapshot.isEmpty() ? null : Comparator.comparing(m -> !"prefer".equals(snapshot.get(m.getId())));
	}

	boolean prefers(int npc)
	{
		return "prefer".equals(rules.get(npc));
	}

	boolean ignores(int npc)
	{
		return "ignore".equals(rules.get(npc));
	}

	/** Never start a fight with an ignored species. A monster already attacking somebody is still a threat. */
	boolean skip(Monster monster)
	{
		return ignores(monster.getId()) && (AiBot.victimOf(monster) == null);
	}

	private static boolean ready(Player p)
	{
		return (p != null) && p.isOnline() && p.isSpawned() && !p.isAlikeDead() && !p.isTeleporting() && !p.isInDuel()
			&& !p.isInOlympiadMode() && !p.isOnEvent() && !p.isCursedWeaponEquipped() && !p.isInsideZone(ZoneId.SIEGE);
	}

	private static boolean canHit(Player p, Monster mob)
	{
		return ready(p) && !p.isInsideZone(ZoneId.PEACE) && (p.getInstanceId() == mob.getInstanceId())
			&& (p.calculateDistance3D(mob) <= AiCrewFight.FAR_TARGET) && (Math.abs(p.getZ() - mob.getZ()) < 400)
			&& mob.isVisibleFor(p) && mob.isAutoAttackable(p) && !AiQuestMates.handsOff(p, mob) && !AiPilgrimQuest.letPilgrimFinish(p, mob.getId());
	}

	private static boolean eligible(AiBot bot, Player owner)
	{
		final Player p = bot.getPlayer();
		return ready(p) && AiCompanion.serving(bot) && owner.getName().equalsIgnoreCase(AiCompanion.owner(bot)) && (owner.getInstanceId() == p.getInstanceId())
			&& (p.calculateDistance3D(owner) <= AiCrewFight.FAR_TARGET) && !bot.isEscaping() && !bot.getCombat().isFighting()
			&& !bot.getCombat().isFleeing() && !bot.getHunt().isFleeing() && !bot.getHunt().isRetreating() && !AiSiege.busy(bot);
	}

	void click(Player owner, String[] fields)
	{
		begin(owner);
		final Request request = Request.parse(fields);
		if ((request == null) || !ready(owner))
		{
			AiCrew.note(owner, "Команда недоступна. Обери ціль ще раз.");
			return;
		}
		final AiCrew.Team team = AiCrew.team(owner);
		final List<AiBot> crew = AiCrew.crew(owner);
		if (crew.isEmpty())
		{
			AiCrew.note(owner, "У загоні немає доступних бійців.");
			return;
		}
		final String action = request.action();
		final boolean all = request.member() == 0;
		final AiBot member = all ? null : crew.stream().filter(b -> (b.getPlayer() != null) && (b.getPlayer().getObjectId() == request.member())).findFirst().orElse(null);
		if (!all && ((member == null) || !eligible(member, owner)))
		{
			AiCrew.note(owner, "Боєць недоступний або далеко від тебе.");
			return;
		}
		if (request.monster() == 0)
		{
			strikes.remove(request.member());
			if (member.getName().equalsIgnoreCase(team.puller))
			{
				AiCrewFight.stopPull(owner.getName());
			}
			final AiGoals.Mode mode = switch (action)
			{
				case "stay" -> AiGoals.Mode.STAY;
				case "follow" -> AiGoals.Mode.FOLLOW;
				default -> AiGoals.Mode.ASSIST;
			};
			mode(owner, member, mode);
			AiCrew.note(owner, AiCompanion.title(member.getName()) + switch (mode)
			{
				case STAY -> " чекає на місці.";
				case FOLLOW -> " йде за тобою.";
				default -> " знову діє разом із загоном.";
			});
			return;
		}

		final Monster mob = World.getFirstVisibleObjectInRange(owner, Monster.class, AiCrewFight.FAR_TARGET, m -> m.getObjectId() == request.monster());
		if (!AiBattle.normal(mob) || AiCrewRaid.kind(mob) || (owner.getInstanceId() != mob.getInstanceId()) || !mob.isVisibleFor(owner) || !mob.isAutoAttackable(owner))
		{
			AiCrew.note(owner, "Обери живого звичайного монстра поблизу.");
			return;
		}
		if (!action.equals("attack"))
		{
			mark(mob.getId(), action);
			if (action.equals("ignore"))
			{
				strikes.values().removeIf(s -> s.monster().getId() == mob.getId());
				for (AiBot b : crew)
				{
					if ((b.getPlayer() != null) && (b.getPlayer().getTarget() instanceof Monster selected) && skip(selected))
					{
						b.clearTarget();
					}
				}
			}
			AiCrew.note(owner, mob.getName() + switch (action)
			{
				case "prefer" -> " — пріоритет для полювання до виходу з гри.";
				case "ignore" -> " — загін не починатиме бій із цим видом до виходу з гри.";
				default -> " — звичайний вибір цілей відновлено.";
			});
			return;
		}
		if (ignores(mob.getId()))
		{
			AiCrew.note(owner, "Цей вид у списку ігнорування. Спочатку зніми позначку.");
			return;
		}
		if (!canHit(owner, mob) || !GeoEngine.getInstance().canSeeTarget(owner, mob) || !AiBot.freeFor(mob, owner) || AiCrewFight.slept(mob) || mob.isSleeping() || (team.retreatUntil > 0)
			|| (team.campUntil > 0) || (team.puller != null) || (team.trip != null) || AiCrewRivals.fight(owner) || AiCrewRaid.fight(owner))
		{
			AiCrew.note(owner, "Атака недоступна. Перевір ціль, відстань і режим загону.");
			return;
		}
		final Strike task = new Strike(mob, mob.getObjectId(), System.currentTimeMillis() + STRIKE_MS);
		int count = 0;
		for (AiBot bot : all ? crew : List.of(member))
		{
			final Player player = bot.getPlayer();
			if ((player == null) || !eligible(bot, owner) || (all && AiGroup.isSupport(player)) || !canHit(player, mob))
			{
				continue;
			}
			mode(owner, bot, AiGoals.Mode.ASSIST);
			strikes.put(player.getObjectId(), task);
			count++;
		}
		final String who = all ? "Загін (" + count + ")" : AiCompanion.title(member.getName());
		AiCrew.note(owner, count == 0 ? "Немає вільних бійців для цієї атаки." : "Наказ атакувати " + mob.getName() + " — " + who + ".");
	}

	/** A personal follow must not be converted to an assist by the party-wide FOLLOW command. */
	private static void mode(Player owner, AiBot bot, AiGoals.Mode mode)
	{
		synchronized (bot.getGoals())
		{
			AiCompanion.onCommand(bot);
			bot.getGoals().setMode(mode, owner.getName());
			if (mode == AiGoals.Mode.STAY)
			{
				AiCompanion.waitHere(bot);
			}
		}
	}

	boolean direct(AiBot bot, Player me)
	{
		final Monster mob = target(bot, me, System.currentTimeMillis());
		return (mob != null) && AiCrewFight.beat(bot, mob);
	}

	/** Drop the order when either actor leaves, an owner changes or control passes to an emergency order. */
	Monster target(AiBot bot, Player me, long now)
	{
		if (strikes.isEmpty())
		{
			return null;
		}
		final Strike strike = strikes.get(me.getObjectId());
		if (strike == null)
		{
			return null;
		}
		final Monster mob = strike.monster();
		final Player owner = session;
		if (strike.ended(now) || ignores(mob.getId()) || (bot.getPlayer() != me) || !ready(owner) || (bot.getGoals().getMode() != AiGoals.Mode.ASSIST) || !eligible(bot, owner)
			|| !canHit(owner, mob) || !canHit(me, mob) || !AiBot.freeFor(mob, owner) || mob.isSleeping())
		{
			strikes.remove(me.getObjectId(), strike);
			return null;
		}
		return mob;
	}
}
