/*
 * Local 24.12 (owner: "start a new game" from the login screen): a copy of the world, the wipe with the captain's crew, the same number of new bots.
 */
package org.l2jmobius.gameserver.aibots;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.l2jmobius.commons.config.DatabaseConfig;
import org.l2jmobius.gameserver.entity.World;

/** POST /api/newgame (AiMap has checked that it comes from this computer). The heroes of live players are not touched. */
final class AiNewGame
{
	private static final Logger LOGGER = Logger.getLogger(AiNewGame.class.getName());
	private static final String DUMP = "/opt/homebrew/bin/mariadb-dump";
	private static final int BOTS = 100;
	/** AiBotManager.roster: one bot in 2 s. */
	private static final long BOT_MS = 2000;

	/** The bots of the last start are in the world. */
	static volatile boolean _ready;
	private static long _settledAt;

	private AiNewGame()
	{
	}

	/** @return the answer for the login screen, {@code null} - not a POST */
	static synchronized String start(boolean post)
	{
		if (!post)
		{
			return null;
		}
		final AiBotManager manager = AiBotManager.getInstance();
		final String no = refusal(_ready, World.getPlayers().stream().anyMatch(p -> !manager.isBot(p)), _settledAt - System.currentTimeMillis());
		if (no != null)
		{
			return say(false, no);
		}
		try
		{
			LOGGER.info("AiNewGame: the old world is saved to " + copy().toAbsolutePath());
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiNewGame: no copy of the old world - nothing is wiped", e);
			return say(false, "Не вдалося зберегти копію старого світу, тому нічого не змінено.");
		}
		final int before = (int) manager.getBots().stream().filter(b -> !AiCompanion.crew(b.getName())).count();
		final int bots = before > 0 ? before : BOTS;
		final List<String> out = manager.wipe(true);
		out.forEach(line -> LOGGER.info("AiNewGame: " + line));
		if (out.stream().anyMatch(line -> line.startsWith("Wipe stopped")))
		{
			return say(false, "Світ не вдалося очистити. Подробиці в журналі сервера.");
		}
		_settledAt = System.currentTimeMillis() + (bots * BOT_MS);
		manager.roster(bots, null);
		return say(true, "Новий світ готовий! Увійди, створи героя й вибери загін.");
	}

	/** Pure (test): why not now, {@code null} - go. */
	static String refusal(boolean ready, boolean playing, long settlingMs)
	{
		if (!ready)
		{
			return "Світ ще прокидається. Спробуй за хвилину.";
		}
		if (playing)
		{
			return "Спершу вийди з гри всіма героями.";
		}
		return settlingMs > 0 ? "Новий світ ще заселяється. Уже можна входити." : null;
	}

	/** Pure (test): the name of the database in the address. */
	static String database(String url)
	{
		final Matcher m = Pattern.compile("//[^/]+/([A-Za-z0-9_]+)").matcher(url);
		if (!m.find())
		{
			throw new IllegalArgumentException("no database name in the URL of Database.ini");
		}
		return m.group(1);
	}

	private static String say(boolean ok, String text)
	{
		return "{\"ok\":" + ok + ",\"say\":" + AiLlm.jsonString(text) + "}";
	}

	/** The database and the files of the module, before anything is deleted. */
	private static Path copy() throws Exception
	{
		final Path root = AiData.KB_DIR.resolveSibling("archive");
		final Path dir = root.resolve("newgame_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")));
		Files.createDirectories(dir);
		final Process p = new ProcessBuilder(DUMP, "--single-transaction", database(DatabaseConfig.DATABASE_URL)).redirectOutput(dir.resolve("world.sql").toFile()).redirectError(dir.resolve("dump.log").toFile()).start();
		if (p.waitFor() != 0)
		{
			throw new IllegalStateException("mariadb-dump: code " + p.exitValue() + ", see " + dir.resolve("dump.log"));
		}
		try (java.util.stream.Stream<Path> files = Files.list(root.getParent()))
		{
			for (Path f : files.filter(Files::isRegularFile).toList())
			{
				Files.copy(f, dir.resolve(f.getFileName()));
			}
		}
		return dir;
	}
}
