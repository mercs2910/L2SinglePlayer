package org.l2jmobius.gameserver.aibots;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.item.recipe.RecipeList;

/** Read-only learned recipes. Never infer knowledge from the workshop's available orders. */
final class AiArtisanBooks
{
	private static final Logger LOG = Logger.getLogger(AiArtisanBooks.class.getName());

	// Mirror Player.restoreRecipeBook(true): common recipes are shared, dwarven recipes belong to the active class.
	// Joining from characters preserves the name even for a smith who has not learned anything yet.
	private static final String SAVED = """
		SELECT c.char_name, r.id
		FROM characters c
		LEFT JOIN character_subclasses s ON s.charId=c.charId AND s.class_id=c.classid AND c.classid<>c.base_class
		LEFT JOIN character_recipebook r ON r.charId=c.charId AND (r.type=0 OR (r.type=1 AND r.classIndex=COALESCE(s.class_index,0)))
		WHERE c.charId=? AND c.account_name=CONCAT(?,LOWER(c.char_name)) AND c.base_class IN (53,56,57,118)
		""";

	private AiArtisanBooks()
	{
	}

	static List<Map<String, Object>> show(Player captain, int artisanSmithId)
	{
		final Map<Integer, Map<String, Object>> books = new LinkedHashMap<>();
		// The ID is internal. Check the persistent assignment as well before any offline read.
		if ((artisanSmithId > 0) && (artisanSmithId == captain.getVariables().getInt("Artisan57", 0)))
		{
			final Player p = World.getPlayer(artisanSmithId);
			if ((p == null) || !p.isOnline())
			{
				final var book = saved(artisanSmithId);
				if (book != null)
				{
					books.put(artisanSmithId, book);
				}
			}
			else
			{
				final AiBot bot = AiBotManager.getInstance().getBot(p.getName());
				if ((bot != null) && (AiArtisans.ownerId(bot) == captain.getObjectId()) && (bot.getPlayer() == p))
				{
					books.put(artisanSmithId, online(p));
				}
			}
		}
		for (AiBot bot : AiCrew.crew(captain))
		{
			final Player p = bot.getPlayer();
			if ((p != null) && p.isOnline() && AiCompanion.serving(bot) && captain.getName().equalsIgnoreCase(AiCompanion.owner(bot))
				&& isSmith(bot, p))
			{
				books.putIfAbsent(p.getObjectId(), online(p));
			}
		}
		if (captain.getPlayerClass().equalsOrChildOf(PlayerClass.ARTISAN))
		{
			books.putIfAbsent(captain.getObjectId(), online(captain));
		}
		return List.copyOf(books.values());
	}

	private static boolean isSmith(AiBot bot, Player p)
	{
		if ((p.getPlayerClass() == PlayerClass.DWARVEN_FIGHTER) && !p.isSubClassActive())
		{
			final int calling = AiCrewPack.calling(p.getName());
			return (calling > 0 ? calling : bot.getCareer().targetClass()) == 57;
		}
		return p.getPlayerClass().equalsOrChildOf(PlayerClass.ARTISAN);
	}

	private static Map<String, Object> online(Player p)
	{
		return book(p.getName(), true, Stream.concat(p.getDwarvenRecipeBook().stream(), p.getCommonRecipeBook().stream()));
	}

	private static Map<String, Object> book(String name, boolean active, Stream<RecipeList> known)
	{
		final var rows = known.sorted(Comparator.comparingInt(RecipeList::getLevel).thenComparingInt(RecipeList::getItemId)
			.thenComparingInt(RecipeList::getSuccessRate).thenComparingInt(RecipeList::getCount))
			.map(r -> List.of(r.getItemId(), r.getLevel(), r.getSuccessRate(), r.getCount())).distinct().toList();
		return Map.of("name", name, "active", active, "recipes", rows);
	}

	private static Map<String, Object> saved(int id)
	{
		try (var con = DatabaseFactory.getConnection(); var ps = con.prepareStatement(SAVED))
		{
			ps.setInt(1, id);
			ps.setString(2, AiBot.ACCOUNT_PREFIX);
			try (var rows = ps.executeQuery())
			{
				if (!rows.next())
				{
					return null;
				}
				final String name = rows.getString("char_name");
				final List<RecipeList> recipes = new ArrayList<>();
				do
				{
					final int key = rows.getInt("id");
					if (!rows.wasNull())
					{
						final RecipeList recipe = RecipeData.getInstance().getRecipeList(key);
						if (recipe != null)
						{
							recipes.add(recipe);
						}
					}
				}
				while (rows.next());
				return book(name, false, recipes.stream());
			}
		}
		catch (RuntimeException | SQLException e) // DatabaseFactory wraps failures acquiring a connection.
		{
			LOG.log(Level.WARNING, "Cannot read artisan book " + id, e);
			return Map.of("name", "Коваль", "active", false, "unavailable", true, "recipes", List.of());
		}
	}
}
