/*
 * Local (captain's brigade, 24.12): the constructor - the captain puts any pack of up to nine together from all the permanent companions, sees
 * at once what it lacks, and the tactic for it is written by AiCrewTactics.
 */
package org.l2jmobius.gameserver.aibots;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.l2jmobius.gameserver.entity.actor.Player;

final class AiCrewBuild
{
	/** Besides the captain. */
	static final int MAX = 8;
	/** How the players call the professions. */
	private static final Map<Integer, String> SHORT = Map.ofEntries(Map.entry(2, "глад"), Map.entry(3, "варлорд"), Map.entry(5, "паладин"), Map.entry(6, "ДА"), Map.entry(8, "ТХ"), Map.entry(9, "хавк"), Map.entry(12, "сорк"), Map.entry(13, "некр"), Map.entry(14, "варлок, коти"), Map.entry(16, "біш"), Map.entry(17, "ПП"), Map.entry(20, "ТК"), Map.entry(21, "СВС"), Map.entry(23, "ПВ"), Map.entry(24, "СР"), Map.entry(27, "СПС"), Map.entry(28, "ЕС, єдинороги"), Map.entry(30, "ЕЕ"), Map.entry(33, "СК"), Map.entry(34, "БД"), Map.entry(36, "АВ"), Map.entry(37, "ПР"), Map.entry(40, "СХ"), Map.entry(41, "ПС, тіні"), Map.entry(43, "СЕ"), Map.entry(46, "дестр"), Map.entry(48, "тиран"), Map.entry(51, "овер"), Map.entry(52, "варк"), Map.entry(55, "БХ"), Map.entry(57, "варсміт"));

	private AiCrewBuild()
	{
	}

	/** Pure (test): everybody who can be taken. */
	static List<String> all()
	{
		return Stream.concat(AiCrewPack.CORE.stream(), AiCrewPack.bench().stream().map(AiCrewPack.Member::name)).toList();
	}

	static String label(String name)
	{
		return SHORT.getOrDefault(AiCrewPack.calling(name), "");
	}

	static void click(Player owner, AiCrew.Team team, String[] a)
	{
		final List<String> draft = new ArrayList<>(team.draft != null ? team.draft : AiCrew.crew(owner).isEmpty() ? List.of() : AiCrewPack.people(owner.getName()));
		switch (a.length > 1 ? a[1] : "")
		{
			case "add" ->
			{
				if (draft.size() >= MAX)
				{
					AiCrew.note(owner, "Вас уже дев'ятеро, більше група не вміщує. Спершу прибери когось.");
				}
				else if (all().contains(a[2]) && !draft.contains(a[2]))
				{
					draft.add(a[2]);
				}
			}
			case "del" -> draft.remove(a[2]);
			case "clear" -> draft.clear();
			case "base" ->
			{
				draft.clear();
				draft.addAll(AiCrewPack.Pack.valueOf(a[2]).people);
			}
			case "make" ->
			{
				if (draft.isEmpty())
				{
					AiCrew.note(owner, "Обери хоча б одного напарника.");
					break;
				}
				team.draft = null;
				make(owner, draft);
				return;
			}
			default ->
			{
			}
		}
		team.draft = draft;
		window(owner, draft);
	}

	private static void make(Player owner, List<String> draft)
	{
		final AiCrewPack.Pack ready = ready(draft);
		if (ready != null)
		{
			AiCrewPack.choose(owner, ready);
		}
		else
		{
			AiCrewPack.choose(owner, AiCrewPack.CUSTOM, "свій пак, вас " + (draft.size() + 1), draft);
		}
	}

	/** Pure (test): the same people as in a ready pack - that pack, else {@code null}. */
	static AiCrewPack.Pack ready(List<String> people)
	{
		return Arrays.stream(AiCrewPack.Pack.values()).filter(p -> new HashSet<>(p.people).equals(new HashSet<>(people))).findFirst().orElse(null);
	}

	private static void window(Player owner, List<String> draft)
	{
		final List<AiCrewTactics.Fact> facts = new ArrayList<>();
		final int own = owner.getPlayerClass().getId();
		facts.add(new AiCrewTactics.Fact(owner.getName(), own, owner.getLevel(), AiCrewTactics.part(own), false, true));
		draft.forEach(n -> facts.add(AiCrewTactics.fact(n, owner.getLevel())));
		final List<String> lacks = AiCrewTactics.lacks(facts);
		AiCrew.window(owner, "Конструктор пака", html(draft, lacks));
	}

	/** Pure (test: the size a client takes). */
	static String html(List<String> draft, List<String> lacks)
	{
		final StringBuilder sb = new StringBuilder("Вас <font color=\"00FF00\">").append(draft.size() + 1).append("</font> з 9 разом із тобою. Натисни на ім'я, щоб узяти або прибрати.<br1>");
		sb.append(AiCrew.head("У паку"));
		sb.append(draft.isEmpty() ? "поки нікого" : String.join(", ", draft.stream().map(n -> link("del " + n, AiCompanion.title(n), "00FF00")).toList())).append("<br1>");
		sb.append(draft.isEmpty() ? "" : lacks.isEmpty() ? "<font color=\"00FF00\">Склад збалансований.</font><br1>" : "<font color=\"FF9900\">Увага: " + String.join(", ", lacks) + ".</font><br1>");
		sb.append(AiCrew.grid("Створити", "squadb make", "Очистити", "squadb clear", "Назад", "squad"));
		for (AiCrewTactics.Part part : AiCrewTactics.Part.values())
		{
			final List<String> free = all().stream().filter(n -> (AiCrewTactics.part(AiCrewPack.calling(n)) == part) && !draft.contains(n)).toList();
			if (!free.isEmpty())
			{
				sb.append("<font color=\"LEVEL\">").append(part.group).append(":</font> ").append(String.join(", ", free.stream().map(n -> link("add " + n, AiCompanion.title(n), "FFFFFF") + " (" + label(n) + ")").toList())).append("<br1>");
			}
		}
		return sb.append("<br1>Тактику під склад напише ШІ, коли всі зберуться.").toString();
	}

	private static String link(String cmd, String text, String color)
	{
		return "<a action=\"bypass -h " + AiCrew.BYPASS + " squadb " + cmd + "\"><font color=\"" + color + "\">" + text + "</font></a>";
	}
}
