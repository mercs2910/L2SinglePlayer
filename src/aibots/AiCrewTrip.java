/*
 * Local (captain's brigade, 24.12): adventures - where to go (three companions argue, the captain clicks), the walk behind a guide or the
 * teleport, and the hunt for a boss.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.spawns.Spawn;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.managers.RaidBossSpawnManager;

final class AiCrewTrip
{
	/** Farther than this nobody walks: the teleport only. */
	private static final int WALK = 25_000;
	private static final int ARRIVE = 500;
	/** A boss so close is the one he means. */
	private static final int NEAR = 1600;
	private static final long TRIP_MS = 20 * 60_000L;
	private static final long BOSS_MS = 15 * 60_000L;
	/** A raid boss this many levels below .. above the captain. */
	private static final int RAID_BELOW = 6;
	private static final int RAID_ABOVE = 1;
	private static final int BOUNTY_ABOVE = 2;

	/** One line of the window: a hunting place, or a target. */
	record Place(String name, String about, int x, int y, int z, String who, Npc boss, boolean bounty)
	{
	}

	static final class Trip
	{
		final Place place;
		final String guide;
		/** Who picks the targets again after the trip. */
		final String chief;
		final long since = System.currentTimeMillis();
		volatile boolean there;
		volatile long thereAt;
		volatile Npc boss;
		volatile boolean fight;
		/** They get ready and wait for his word. */
		volatile boolean hold;
		/** The rest of the buffs is on, or he asked again: the bards may begin. */
		volatile boolean dance;
		volatile boolean told;
		/** He was told that the healers still rest; when he gave his word. */
		volatile boolean rests;
		volatile long goAt;
		/** Somebody still buffs. */
		volatile long castAt;
		volatile int blocked;

		Trip(Place place, String guide, String chief)
		{
			this.place = place;
			this.guide = guide;
			this.chief = chief;
			this.boss = place.boss();
		}
	}

	private AiCrewTrip()
	{
	}

	// ---------------------------------------------------------------- where to

	/** Pure (test): the nearest place, one with stronger monsters and one far away - different names. */
	static List<AiData.Zone> choose(List<AiData.Zone> zones, int level, int x, int y)
	{
		final List<AiData.Zone> fit = new ArrayList<>(zones.stream().filter(z -> AiRoutes.fits(z, level) && !AiSignsRules.inDungeon(z.x(), z.y(), z.z()) && (z.spotDistance(x, y) > 1200)).sorted(Comparator.comparingDouble(z -> z.spotDistance(x, y))).toList());
		if (fit.stream().anyMatch(z -> z.lvlMin() > (level - AiCompanionLevels.WEAK)))
		{
			fit.removeIf(z -> z.lvlMin() <= (level - AiCompanionLevels.WEAK)); // Weak monsters: the crew would ask to leave at once.
		}
		final List<AiData.Zone> out = new ArrayList<>();
		if (!fit.isEmpty())
		{
			out.add(fit.remove(0));
			fit.stream().limit(6).max(Comparator.comparingInt(AiData.Zone::lvlMedian)).ifPresent(out::add);
			fit.removeAll(out);
		}
		if (!fit.isEmpty())
		{
			out.add(fit.get(fit.size() / 2));
		}
		return out;
	}

	static void places(Player owner)
	{
		final List<AiBot> crew = new ArrayList<>(AiCrew.near(owner, 6000));
		final List<AiData.Zone> zones = choose(AiData.getZones(), owner.getLevel(), owner.getX(), owner.getY());
		if (zones.isEmpty() || crew.isEmpty())
		{
			AiCrew.note(owner, crew.isEmpty() ? "Бригади немає поруч." : "Для твого рівня місць не знайшли.");
			return;
		}
		Collections.shuffle(crew);
		final List<Place> places = new ArrayList<>();
		for (int i = 0; i < zones.size(); i++)
		{
			places.add(place(owner, zones.get(i), crew.get(i % crew.size()).getName()));
		}
		AiCrew.team(owner).places = places;
		window(owner, "Куди підемо?");
		for (int i = 0; i < places.size(); i++)
		{
			final Place p = places.get(i);
			final Place before = i == 0 ? null : places.get(i - 1);
			final String side = far(owner, p) ? "далеко, через телепорт" : AiCompanionLevels.side(p.x() - owner.getX(), p.y() - owner.getY());
			final String outcome = "капитан спросил, куда идти качаться. Ты предлагаешь место: " + p.name() + " (" + p.about() + ", " + side + ")" + (before == null ? ". Предложи и скажи, почему туда" : ". Перед тобой " + before.who() + " " + "предлагает " + before.name() + " - поспорь с этим, подколи и уговаривай на своё") + ". Выбирает капитан. Названия мобов и мест не переводи";
			ThreadPool.schedule(() -> AiCrew.say(owner, p.who(), outcome, "Я за " + p.name() + "!"), i * 6000L);
		}
	}

	private static Place place(Player owner, AiData.Zone z, String who)
	{
		int[] spot = z.spots()[0];
		for (int[] s : z.spots())
		{
			if (Math.hypot(s[0] - owner.getX(), s[1] - owner.getY()) < Math.hypot(spot[0] - owner.getX(), spot[1] - owner.getY()))
			{
				spot = s;
			}
		}
		return new Place(z.name(), "мобы " + z.lvlMin() + "-" + z.lvlMax() + " уровня", spot[0], spot[1], spot[2], who, null, false);
	}

	/** The autobattle has nobody to beat here and the captain is away: the picker takes everybody to the nearest place. */
	static void elsewhere(Player owner)
	{
		final List<AiData.Zone> zones = choose(AiData.getZones(), owner.getLevel(), owner.getX(), owner.getY());
		final String chief = AiCompanion.picker(owner.getName());
		if (zones.isEmpty() || (chief == null))
		{
			return;
		}
		AiCrew.team(owner).places = List.of(place(owner, zones.get(0), chief));
		AiCrew.note(owner, "Тут бити нікого, бригада веде на інше місце.");
		go(owner, 0, far(owner, AiCrew.team(owner).places.get(0)));
	}

	private static boolean far(Player owner, Place p)
	{
		return Math.hypot(p.x() - owner.getX(), p.y() - owner.getY()) > WALK;
	}

	static void window(Player owner, String title)
	{
		final List<Place> places = AiCrew.team(owner).places;
		final StringBuilder sb = new StringBuilder();
		for (int i = 0; i < places.size(); i++)
		{
			final Place p = places.get(i);
			sb.append(AiCrew.head(AiCompanion.title(p.who()) + ":")).append(p.name()).append("<br1>").append(p.about().replace("мобы", "моби").replace("уровня", "рівня").replace("уровень", "рівень")).append(far(owner, p) ? ", далеко" : ", " + (((int) Math.hypot(p.x() - owner.getX(), p.y() - owner.getY()) / 100) * 100) + " кроків").append("<br1>");
			sb.append(far(owner, p) ? AiCrew.grid("Телепорт", "place " + i + " tp") : AiCrew.grid("Пішки", "place " + i + " walk", "Телепорт", "place " + i + " tp"));
		}
		sb.append("<br>").append(AiCrew.grid("Інші місця", "places", "Меню", "menu"));
		AiCrew.window(owner, title, sb.toString());
	}

	// ---------------------------------------------------------------- the boss

	/** The live raid bosses for his level, the nearest first. */
	static java.util.stream.Stream<RaidBoss> raids(Player owner)
	{
		final int level = owner.getLevel();
		return RaidBossSpawnManager.getInstance().getBosses().values().stream().filter(b -> (b != null) && b.isSpawned() && !b.isAlikeDead() && (b.getLevel() >= (level - RAID_BELOW)) && (b.getLevel() <= (level + RAID_ABOVE)) && !AiSignsRules.inDungeon(b.getX(), b.getY(), b.getZ())).sorted(Comparator.comparingDouble(b -> b.calculateDistance2D(owner)));
	}

	/** A raid boss for his level right here, {@code null} - none. */
	static RaidBoss raidNear(Player owner)
	{
		return raids(owner).findFirst().filter(b -> b.calculateDistance2D(owner) < NEAR).orElse(null);
	}

	/** The crew stands by a raid boss and has not started yet. */
	static boolean beside(Player owner)
	{
		return (AiCrew.team(owner).trip == null) && !AiCrew.near(owner, 6000).isEmpty() && (raidNear(owner) != null);
	}

	/** They stand ready (or get ready) and wait for his word. */
	static boolean held(Player owner)
	{
		final Trip trip = AiCrew.team(owner).trip;
		return (trip != null) && trip.hold && !trip.fight;
	}

	/** The dances last two minutes: before a boss they come after all the other buffs (AiCrewReady) or at his word. */
	static boolean saves(Player bard)
	{
		final Player owner = captain(bard);
		return (owner != null) && held(owner) && !AiCrew.team(owner).trip.dance;
	}

	static void dance(Player owner)
	{
		final Trip trip = AiCrew.team(owner).trip;
		if (trip != null)
		{
			trip.dance = true;
		}
	}

	/** The word is given, the last dances. */
	static boolean going(Player bard)
	{
		final Player owner = captain(bard);
		final Trip trip = owner == null ? null : AiCrew.team(owner).trip;
		return (trip != null) && (trip.goAt > 0);
	}

	/** Somebody buffs now (or has just finished). */
	static boolean buffing(Player owner)
	{
		final Trip trip = AiCrew.team(owner).trip;
		return trip == null ? AiCrewBuff.running(owner) != null : (System.currentTimeMillis() - Math.max(trip.castAt, trip.thereAt)) < 8000;
	}

	private static Player captain(Player me)
	{
		final AiBot bot = AiBotManager.getInstance().getBot(me.getName());
		return bot == null ? null : AiCrew.captain(bot);
	}

	/** "Let's go". @return {@code false} - nobody to go at */
	static boolean start(Player owner)
	{
		if (!beside(owner) && !held(owner))
		{
			return false;
		}
		boss(owner);
		return true;
	}

	/** "We get ready": the line, the buffs - and nobody starts before his word (on autobattle the tank starts by himself). @return {@code false} - no boss here */
	static boolean prepare(Player owner)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		if (AiCrew.near(owner, 6000).isEmpty() || (raidNear(owner) == null) || (engaged(team) != null) || AiCrewRaid.fight(owner))
		{
			return false;
		}
		final Trip before = team.trip;
		if ((before == null) || !before.there || (before.place.boss() == null))
		{
			boss(owner);
			if ((team.trip == null) || (team.trip == before))
			{
				return true; // Told why.
			}
		}
		team.trip.hold = !team.auto;
		team.trip.dance = false;
		team.trip.told = false;
		team.trip.rests = false;
		team.trip.goAt = 0;
		if (team.trip.there)
		{
			team.trip.thereAt = team.trip.castAt = System.currentTimeMillis(); // The second time at the same boss: all anew.
		}
		AiCrewBuff.order(owner, null);
		return true;
	}

	/** His word, or the autobattle: the tank starts as soon as all are ready. */
	static void release(Player owner)
	{
		if (held(owner))
		{
			final AiCrew.Team team = AiCrew.team(owner);
			AiCompanion.setPack(owner.getName(), ""); // One target for all is of AiCrewRaid.
			if (AiCrewBuff.running(owner) == null)
			{
				AiCrewBuff.order(owner, null); // He waited long: the dances are over, they come back on the way.
			}
			team.trip.hold = false;
			team.trip.goAt = team.trip.castAt = System.currentTimeMillis();
			AiCrew.note(owner, "Танці - і починаємо.");
		}
	}

	static void boss(Player owner)
	{
		if (held(owner))
		{
			release(owner);
			return;
		}
		if (engaged(AiCrew.team(owner)) != null)
		{
			return; // They are at him already.
		}
		final List<AiBot> crew = AiCrew.near(owner, 6000);
		if (crew.isEmpty())
		{
			AiCrew.note(owner, "Без бригади на боса не ходять: поклич її.");
			return;
		}
		final int level = owner.getLevel();
		final List<Place> places = new ArrayList<>();
		final List<RaidBoss> raids = raids(owner).limit(2).toList();
		for (RaidBoss b : raids)
		{
			places.add(new Place(b.getName(), "рейд-босс, " + b.getLevel() + " уровень", b.getX(), b.getY(), b.getZ(), crew.get(places.size() % crew.size()).getName(), b, false));
		}
		final List<AiData.Zone> zones = choose(AiData.getZones(), level, owner.getX(), owner.getY());
		if (!zones.isEmpty())
		{
			final AiData.Zone z = zones.get(0);
			final int[] s = z.spots()[0];
			places.add(new Place("Ватажок: " + z.name(), "главарь мобов, " + (level + BOUNTY_ABOVE) + " уровень", s[0], s[1], s[2], crew.get(places.size() % crew.size()).getName(), null, true));
		}
		if (places.isEmpty())
		{
			AiCrew.note(owner, "Живого боса для твого рівня зараз немає.");
			return;
		}
		AiCrew.team(owner).places = places;
		if (!raids.isEmpty() && (raids.get(0).calculateDistance2D(owner) < NEAR))
		{
			go(owner, 0, false); // They stand by him: nothing to choose, the preparation and the fight.
			return;
		}
		window(owner, "Йдемо на боса");
		final Place p = places.get(0);
		AiCrew.say(owner, p.who(), "капитан хочет на босса. Есть цель: " + p.name() + " (" + p.about() + "). Скажи план боя: кто держит, кто лечит, кто бьёт (сейчас вы " + AiCrewPack.about(owner.getName()) + "). Имя цели не переводи", "Є ціль: " + p.name() + ". Стаємо щільно, лікар позаду!");
	}

	/** The strongest suitable kind around, eight times tougher than usual. */
	private static Npc bounty(Player owner)
	{
		final int max = owner.getLevel() + BOUNTY_ABOVE;
		final Monster like = World.getVisibleObjectsInRange(owner, Monster.class, 3000, m -> !m.isRaid() && !m.isRaidMinion() && (m.getLevel() <= max)).stream().max(Comparator.comparingInt(Monster::getLevel)).orElse(null);
		NpcTemplate template = like == null ? null : like.getTemplate();
		if (template == null)
		{
			final List<NpcTemplate> all = NpcData.getInstance().getTemplates(t -> t.isType("Monster") && (t.getLevel() == max) && (t.getExp() > 0));
			template = all.isEmpty() ? null : all.get(Rnd.get(all.size()));
		}
		if (template == null)
		{
			return null;
		}
		try
		{
			if (!ChampionMonstersConfig.CHAMPION_ENABLE)
			{
				// The core's own "champion": only ours, none by chance.
				ChampionMonstersConfig.CHAMPION_FREQUENCY = 0;
				ChampionMonstersConfig.CHAMPION_REWARD_ITEMS.clear();
				ChampionMonstersConfig.CHAMPION_ADENAS_REWARDS_AMOUNT = 8;
				ChampionMonstersConfig.CHAMPION_ATK = 1.3f;
				ChampionMonstersConfig.CHAMP_TITLE = "Ватажок";
				ChampionMonstersConfig.CHAMPION_ENABLE = true;
			}
			final Spawn spawn = new Spawn(template);
			final int[] at = around(owner, 600);
			spawn.setXYZ(at[0], at[1], at[2]);
			spawn.setAmount(1);
			spawn.init();
			spawn.stopRespawn();
			final Npc npc = spawn.getLastSpawn();
			npc.asAttackable().setChampion(true);
			npc.setCurrentHp(npc.getMaxHp());
			npc.broadcastInfo();
			return npc;
		}
		catch (Exception e)
		{
			AiDebugLog.log("-", "CREW", "no bounty monster: " + e);
			return null;
		}
	}

	/** A point he can walk to straight, about so far away; his own place if there is none. */
	static int[] around(Player owner, int range)
	{
		final double start = Rnd.get(360);
		for (int i = 0; i < 12; i++)
		{
			final double a = Math.toRadians(start + (i * 30));
			final int x = owner.getX() + (int) (Math.cos(a) * range);
			final int y = owner.getY() + (int) (Math.sin(a) * range);
			final int z = AiMove.groundZ(x, y, owner.getZ());
			if ((Math.abs(z - owner.getZ()) < 500) && "direct".equals(AiMove.reach(owner.getX(), owner.getY(), owner.getZ(), x, y, z, owner.getInstanceId())))
			{
				return new int[]
				{
					x,
					y,
					z
				};
			}
		}
		return new int[]
		{
			owner.getX(),
			owner.getY(),
			owner.getZ()
		};
	}

	// ---------------------------------------------------------------- going

	/** The guide leads now (nobody takes new monsters). */
	static boolean leading(AiCrew.Team team)
	{
		final Trip trip = team.trip;
		return (trip != null) && (!trip.there || (trip.place.boss() != null) || trip.place.bounty()) && !trip.fight;
	}

	static Player guide(AiCrew.Team team)
	{
		final Trip trip = team.trip;
		final AiBot bot = (trip == null) || trip.there ? null : AiBotManager.getInstance().getBot(trip.guide);
		return bot == null ? null : bot.getPlayer();
	}

	/** The boss the crew fights now. */
	static Creature engaged(AiCrew.Team team)
	{
		final Trip trip = team.trip;
		return (trip != null) && trip.fight && (trip.boss != null) && !trip.boss.isAlikeDead() ? trip.boss : null;
	}

	static void cancel(Player owner, String why)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		final Trip trip = team.trip;
		team.trip = null;
		if ((trip != null) && trip.fight)
		{
			AiCrew.crew(owner).forEach(b -> b.getCombat().abandon("поход окончен"));
		}
		if ((trip != null) && team.auto)
		{
			AiCompanion.setPack(owner.getName(), trip.chief); // The autobattle goes on here.
		}
		if ((trip != null) && (why != null))
		{
			AiCrew.note(owner, why);
		}
	}

	static void go(Player owner, int index, boolean teleport)
	{
		final AiCrew.Team team = AiCrew.team(owner);
		if ((index < 0) || (index >= team.places.size()))
		{
			return;
		}
		final String busy = AiCrew.busy(owner);
		if (busy != null)
		{
			AiCrew.note(owner, "Зараз не вийде: " + busy + ".");
			return;
		}
		final Place place = team.places.get(index);
		if (teleport && owner.isInCombat())
		{
			AiCrew.note(owner, "У бою телепорт не спрацює, спершу добийте.");
			return;
		}
		AiCrew.gather(owner);
		final String now = AiCompanion.picker(owner.getName());
		final String chief = now != null ? now : team.trip != null ? team.trip.chief : AiCrewPack.lead(owner.getName());
		AiCompanion.setPack(owner.getName(), "");
		final Trip trip = new Trip(place, place.who(), chief);
		team.trip = trip;
		if (!teleport && (place.boss() != null) && (place.boss().calculateDistance2D(owner) < NEAR))
		{
			return; // They stand by him already: nobody leads the way.
		}
		AiCrew.note(owner, "Йдемо: " + place.name() + ".");
		if (!teleport)
		{
			AiCrew.say(owner, trip.guide, "капитан выбрал твоё место: " + place.name() + ". Ты ведёшь всех туда пешком, позови идти за тобой", "За мною, я знаю дорогу!");
			return;
		}
		teleport(owner, place);
	}

	private static void teleport(Player owner, Place place)
	{
		// To a boss - a little aside, not on its head.
		final int off = place.boss() == null ? 0 : 900;
		final double a = Math.toRadians(Rnd.get(360));
		final int x = place.x() + (int) (Math.cos(a) * off);
		final int y = place.y() + (int) (Math.sin(a) * off);
		final boolean aside = (off > 0) && (AiMove.reach(x, y, AiMove.groundZ(x, y, place.z()), place.x(), place.y(), place.z(), 0) != null);
		final Location to = aside ? new Location(x, y, AiMove.groundZ(x, y, place.z())) : new Location(place.x(), place.y(), place.z());
		owner.teleToLocation(to);
		ThreadPool.schedule(() ->
		{
			for (AiBot bot : AiCrew.crew(owner))
			{
				bot.jumpTo(new Location(to.getX() + Rnd.get(-60, 60), to.getY() + Rnd.get(-60, 60), to.getZ()), "вместе с капитаном: " + place.name());
			}
		}, 1500);
	}

	// ---------------------------------------------------------------- the crew on the way and at the boss

	static boolean crewTick(AiBot bot, Player me, Player owner, AiCrew.Team team)
	{
		final Trip trip = team.trip;
		if (trip == null)
		{
			return false;
		}
		if (trip.fight)
		{
			final Npc boss = trip.boss;
			if ((boss == null) || boss.isAlikeDead() || (boss.isRaid() && (AiCrewRaid.fight(me))))
			{
				return false; // A raid boss: one target for all, his servants first (AiCrewRaid).
			}
			if (me.isSitting())
			{
				bot.stand();
			}
			if (AiCrew.fighter(bot))
			{
				bot.getCombat().engage(boss, "бьёт босса " + boss.getName() + " с бригадой");
				return bot.getCombat().isFighting();
			}
			bot.setHunting(false);
			if (me.calculateDistance3D(boss) > 700)
			{
				bot.go(boss.getX(), boss.getY(), boss.getZ(), 550, "держится рядом, лечит бригаду");
			}
			return true; // The reflex of the healer (AiCombat.support) does the rest.
		}
		if (trip.there || !bot.getName().equals(trip.guide) || bot.isUnderAttack() || me.isInCombat() || me.isSitting())
		{
			return false;
		}
		bot.setHunting(false);
		if (me.calculateDistance3D(owner) > 900)
		{
			bot.halt(); // Waits for the captain.
			return true;
		}
		bot.pace(true);
		if (bot.go(trip.place.x(), trip.place.y(), trip.place.z(), trip.place.boss() == null ? ARRIVE - 200 : 1200, "ведёт бригаду: " + trip.place.name()) == AiMove.Result.BLOCKED)
		{
			trip.blocked++;
		}
		return true;
	}

	static void tick(Player owner, AiCrew.Team team, long now)
	{
		final Trip trip = team.trip;
		if (trip == null)
		{
			return;
		}
		final boolean hunt = (trip.place.boss() != null) || trip.place.bounty();
		if (((now - trip.since) > (hunt ? TRIP_MS + BOSS_MS : TRIP_MS)) && !(trip.fight && (trip.boss != null) && trip.boss.isInCombat()))
		{
			cancel(owner, "Похід затягнувся, зупиняємось тут.");
			return;
		}
		if (trip.blocked >= 5)
		{
			cancel(owner, "Дорогу пішки не знайшли. Можна телепортом:");
			window(owner, "Дороги немає");
			return;
		}
		if (!trip.there)
		{
			if (owner.isTeleporting() || (Math.hypot(owner.getX() - trip.place.x(), owner.getY() - trip.place.y()) > (trip.place.boss() == null ? ARRIVE + 200 : NEAR)))
			{
				return;
			}
			trip.there = true;
			trip.thereAt = now;
			if (!hunt)
			{
				team.trip = null;
				team.anchor = new int[]
				{
					owner.getX(),
					owner.getY(),
					owner.getZ()
				};
				AiCompanion.setPack(owner.getName(), trip.chief);
				AiCrew.say(owner, trip.guide, "вы пришли на место, которое ты предложил: " + trip.place.name() + ". Начинаете качаться. Похвастайся местом", "Прийшли! Качаємось.");
				return;
			}
			AiCrew.note(owner, "Стаємо в стрій: танк попереду, за ним ближній бій, далі стрільці дугою, підтримка позаду.");
			if (trip.hold)
			{
				jokes(owner, trip.place.name());
				return;
			}
			AiCrew.say(owner, trip.guide, "вы у цели: " + trip.place.name() + ". Перед боем все лечатся и обновляют усиления, предупреди, что скоро начинаете", "Підлікувались, зараз почнемо.");
			return;
		}
		if (trip.fight)
		{
			if ((trip.boss == null) || trip.boss.isAlikeDead())
			{
				return; // AiCrewLife.onDeath tells the end.
			}
			if (AiCrew.near(owner, 6000).isEmpty() && owner.isDead())
			{
				cancel(owner, "Усі полягли. Ціль вистояла.");
				AiCrewLife.lostBoss(owner, trip.place.name());
			}
			return;
		}
		// The preparation: at least 12 s for the buffs, everybody healthy (a minute at most).
		final long waited = now - trip.thereAt;
		if ((trip.boss == null) && trip.place.bounty() && (waited > 6_000) && !owner.isInsideZone(ZoneId.PEACE))
		{
			trip.boss = bounty(owner);
			if (trip.boss == null)
			{
				cancel(owner, "Ватажка тут не знайшли.");
				return;
			}
			AiCrew.note(owner, "Ось він: " + trip.boss.getName() + "!");
		}
		if (AiCrewBuff.running(owner) != null && AiCrew.near(owner, 2500).stream().anyMatch(b -> b.getPlayer().isCastingNow()))
		{
			trip.castAt = now;
		}
		final boolean buffed = ((now - trip.castAt) > 6_000) || (waited > 120_000);
		final boolean ready = AiCrew.near(owner, 2500).stream().allMatch(b -> AiHunt.partyRested(b.getPlayer())) && AiHunt.partyRested(owner);
		final boolean all = (waited > 12_000) && buffed && (AiCrewRaid.formed(owner) || (waited > 40_000)) && (ready || (waited > 60_000));
		final String tank = AiCrewRaid.tankName(owner);
		final boolean fresh = ((now - Math.max(trip.castAt, trip.thereAt)) > 180_000) || AiCrew.near(owner, 2500).stream().map(AiBot::getPlayer).noneMatch(p -> !p.isDead() && AiGroup.isSupport(p) && (p.getCurrentMpPercent() < 80));
		if (trip.hold && all && !fresh && !trip.rests)
		{
			trip.rests = true;
			AiCrew.note(owner, "Стоїмо в строю, підтримка добирає ману. Скажи «погнали», якщо чекати не хочеш.");
		}
		if (trip.hold && all && fresh && !trip.told && (trip.boss != null) && !trip.boss.isInCombat())
		{
			trip.told = true;
			AiCrew.note(owner, "Усі готові. Скажи «погнали» або ввімкни автобій" + (tank == null ? "." : " - починає " + AiCompanion.title(tank) + "."));
		}
		// It came by itself: no more waiting.
		if ((trip.boss != null) && (trip.boss.isInCombat() || (trip.goAt > 0 ? ((now - trip.castAt) > 6_000) || ((now - trip.goAt) > 40_000) : all && !trip.hold)))
		{
			trip.fight = true;
			AiCrew.note(owner, "До бою! Ціль: " + trip.boss.getName() + ".");
			AiCrew.say(owner, tank, tank == null ? "начинается бой с целью " + trip.boss.getName() + ", крикни боевой клич" : "ты танк и ведёшь бой с боссом " + trip.boss.getName() + ". Скажи, что начинаешь: собираешь всех на себя, а остальные бьют сначала его прислугу", tank == null ? "В атаку!" : "Починаю! Збираю всіх на себе, спершу б'ємо прислугу.");
		}
	}

	/** Two lines before a boss, no more: one is sure, the other is not. */
	private static void jokes(Player owner, String boss)
	{
		final List<AiBot> crew = new ArrayList<>(AiCrew.near(owner, 3000));
		Collections.shuffle(crew);
		if (crew.isEmpty())
		{
			return;
		}
		AiCrew.say(owner, crew.get(0).getName(), "вы строитесь перед рейд-боссом " + boss + ". Пошути уверенно и по-свойски, в духе «щас загасим РБ»", "Зараз загасимо РБ!");
		if (crew.size() > 1)
		{
			ThreadPool.schedule(() -> AiCrew.say(owner, crew.get(1).getName(), "вы строитесь перед рейд-боссом " + boss + ", товарищ только что похвастался, что вы его загасите. Пошути в ответ с сомнением, в духе «или щас сами отхватим»", "Або зараз самі отримаємо."), 7000);
		}
	}

	/** AiCrewLife.onDeath: the monster was the target of the trip. */
	static void won(Player owner, AiCrew.Team team, Npc boss)
	{
		final Trip trip = team.trip;
		team.trip = null;
		final int share = boss.getLevel() * (boss.isRaid() ? 1000 : 100);
		owner.addAdena(ItemProcessType.REWARD, share, null, true);
		for (AiBot bot : AiCrew.near(owner, 3000))
		{
			bot.getPlayer().addAdena(ItemProcessType.REWARD, share, null, false);
			bot.getPersona().adjust(owner.getName(), 2, 2, "вместе завалили босса " + boss.getName());
			AiCrewLife.dance(bot.getPlayer(), 3);
		}
		AiCrewLife.salute(owner);
		AiCrew.note(owner, boss.getName() + " повержений! Винагорода поділена: кожному по " + share + " адени.");
		AiCrew.say(owner, trip == null ? null : trip.guide, "вы победили: " + boss.getName() + ". Награду поделили поровну, по " + share + " адены каждому. Порадуйся", "Є! Перемога!");
		if (team.auto)
		{
			AiCrew.pack(owner, trip == null ? null : trip.chief);
		}
	}
}
