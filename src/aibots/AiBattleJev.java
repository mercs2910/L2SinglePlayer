package org.l2jmobius.gameserver.aibots;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.aibots.AiBattleRules.Tactic;

/** Jev advises on the shape of a fight. All targets, skills and safety checks stay in the game. */
final class AiBattleJev
{
	private static final Logger LOG = Logger.getLogger(AiBattleJev.class.getName());
	static final String MODEL = "typesafe/jev-1.16";
	private static final URI ENDPOINT = URI.create("https://openrouter.ai/api/v1/decisions");
	private static final long FRESH_MS = 45_000;
	private static final long TIMEOUT_MS = 2500;

	// No names, account IDs, positions, messages, inventory, prompts from chat or logs. (An order of the captain to his crew goes by choose(), by his wish.)
	record State(int size, int enemies, int loose, int vulnerable, int hp, int mana, int ranged, int controllers,
		boolean tank, int closing, int resisted, int losses, boolean review, int concentrated,
		int onTank, int tankHp, int damageMana)
	{
		String text()
		{
			return (review ? "Previous encounter, advise next similar pull. " : "Live encounter. ") +
				"allies=" + size + " mobs=" + enemies + " uncontrolled=" + loose + " attacking_backline=" + vulnerable +
				" lowest_hp_pct=" + hp + " support_mp_pct=" + mana + " ranged_damage_dealers=" + ranged +
				" controllers=" + controllers + " tank=" + tank + " melee_approaching=" + closing +
				" attackers_on_one_non_tank=" + concentrated + " resisted_effects=" + resisted + " allies_lost=" + losses +
				" mobs_held_by_tank=" + onTank + " tank_hp_pct=" + tankHp + " lowest_damage_dealer_mp_pct=" + damageMana;
		}
	}

	record Answer(Tactic tactic, double confidence, int tokens, double cost) {}
	record Advice(Answer answer, long at) {}

	private final Map<State, Advice> cache = new ConcurrentHashMap<>();
	private final ArrayDeque<Long> requests = new ArrayDeque<>();
	private final AtomicBoolean working = new AtomicBoolean();
	private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
		Thread t = new Thread(task, "battle-jev");
		t.setDaemon(true);
		return t;
	});
	private final HttpClient client;
	private final String key;
	private final URI address;
	private final int limit;
	private final AiBattleBudget budget;
	private volatile long nextAt;
	private int failures;
	private double hourlyCost;
	private long costSince;
	private volatile long generation;

	AiBattleJev(String key, URI endpoint, int limit)
	{
		if (!ENDPOINT.equals(endpoint) && !("http".equals(endpoint.getScheme()) && "127.0.0.1".equals(endpoint.getHost())))
			throw new IllegalArgumentException("Unsupported decision endpoint");
		budget = new AiBattleBudget(Path.of(System.getProperty("user.home"), ".config", "echoes-of-aden", "jev-spend.txt"));
		this.key = key;
		address = endpoint;
		this.limit = Math.clamp(limit, 0, 1200);
		client = (key.isBlank() || this.limit == 0) ? null : HttpClient.newBuilder()
			.connectTimeout(Duration.ofMillis(1500)).followRedirects(HttpClient.Redirect.NEVER).build();
	}

	static AiBattleJev configured()
	{
		String key = "";
		int limit = Integer.getInteger("l2.jev.callsPerHour", 240);
		if (!"1".equals(System.getenv("L2_LOCAL_ONLY")) && !"0".equals(System.getenv("L2_JEV")) && limit > 0)
		{
			key = System.getenv().getOrDefault("L2_JEV_API_KEY", "").trim();
			if (key.isEmpty())
			{
				Path file = Path.of(System.getProperty("user.home"), ".config", "echoes-of-aden", "jev.key");
				try
				{
					if (Files.isRegularFile(file) && Files.size(file) < 1024) key = Files.readString(file).trim();
				}
				catch (IOException e) { LOG.warning("Jev: cannot read local credential. Local tactics active."); }
			}
		}
		if (!key.matches("[!-~]{16,1024}")) key = "";
		var advisor = new AiBattleJev(key, ENDPOINT, limit);
		LOG.info(advisor.client == null ? "Battle: local decisions." : "Battle: Jev enabled, up to " + advisor.limit + " requests per hour across all groups.");
		return advisor;
	}

	// Compare feasible priorities only. A full caster party cannot ask for a tank it does not have.
	static java.util.EnumSet<Tactic> options(State s)
	{
		var choices = java.util.EnumSet.noneOf(Tactic.class);
		if (s.loose < 3 || s.vulnerable < 2) choices.add(Tactic.FOCUS);
		if (s.controllers > 0 && s.mana >= 30 && s.loose > s.onTank && (s.closing > 0 || s.loose > 1)) choices.add(Tactic.INTERCEPT);
		if (s.tank && (s.concentrated > 1 || s.vulnerable > 0 || s.hp <= 60)) choices.add(Tactic.PROTECT);
		if (s.mana <= 45 || s.damageMana <= 50 || s.resisted >= 2) choices.add(Tactic.CONSERVE);
		if (s.ranged > 0 && !s.tank && s.loose >= 2) choices.add(Tactic.KITE);
		if (choices.size() < 2) choices.add(Tactic.FOCUS);
		return choices;
	}

	static String request(State state)
	{
		var criteria = new java.util.StringJoiner(",");
		for (Tactic tactic : options(state))
		{
			String text = switch (tactic)
			{
				case FOCUS -> "Tank holds the enemies or the group is safe. Finish one enemy quickly without extra control.";
				case INTERCEPT -> "Tank cannot collect all approaching enemies. Stop the free ones before contact using roots and sleep.";
				case PROTECT -> "Enemies already in contact or an ally is hurt. Favor tank rescue and healing.";
				case CONSERVE -> "Mana is short or control keeps failing, and basic attacks are enough. Save skills for danger.";
				case KITE -> "Ranged party without a tank needs space. Move out of melee reach.";
			};
			criteria.add("\"" + tactic + "\":\"" + text + "\"");
		}
		return "{\"model\":\"" + MODEL + "\",\"state\":\"" + state.text() + "\",\"questions\":{\"tactic\":{" +
			"\"type\":\"choice\",\"instructions\":\"Choose the most useful first action in the next 3 seconds. " +
			"An approaching enemy is still outside attack range. Prioritize survival, then damage.\"," +
			"\"criteria\":{" + criteria + "}}}}";
	}

	static Answer parse(String body)
	{
		if (body == null || body.length() > 16_384) return null;
		try
		{
			var json = AiData.parseJson(body);
			String version = AiData.getString(json, "model", "");
			if (!version.equals(MODEL) && !version.matches(java.util.regex.Pattern.quote(MODEL) + "-[0-9]{8}")) return null;
			Object choice = AiData.get(AiData.get(json, "answers"), "tactic");
			if (!"choice".equals(AiData.getString(choice, "type", ""))) return null;
			var result = Tactic.valueOf(AiData.getString(choice, "choice", ""));
			var confidence = AiData.get(choice, "confidence");
			if (confidence == null) confidence = AiData.get(AiData.get(choice, "probabilities"), result.name());
			double certainty = confidence instanceof Number n ? n.doubleValue() : 0;
			if (!Double.isFinite(certainty) || certainty < 0 || certainty > 1) return null;
			Object usage = AiData.get(json, "usage");
			if (!(AiData.get(usage, "cost") instanceof Number cost) || !Double.isFinite(cost.doubleValue()) || cost.doubleValue() < 0) return null;
			return new Answer(result, certainty, AiData.getInt(usage, "input_tokens"), cost.doubleValue());
		}
		catch (IllegalArgumentException e) { return null; }
	}

	Answer query(State state) throws IOException, InterruptedException
	{
		if (client == null) return null;
		HttpRequest req = HttpRequest.newBuilder(address).timeout(Duration.ofMillis(TIMEOUT_MS))
			.header("Content-Type", "application/json").header("Authorization", "Bearer " + key)
			.POST(HttpRequest.BodyPublishers.ofString(request(state))).build();
		var reservation = budget.reserve();
		if (reservation == null) throw new IOException("Daily limit");
		HttpResponse<String> reply = client.send(req, HttpResponse.BodyHandlers.ofString());
		if (reply.statusCode() != 200) throw new IOException("HTTP " + reply.statusCode());
		var parsed = parse(reply.body());
		if (parsed != null) budget.settle(reservation, parsed.cost);
		return parsed != null && options(state).contains(parsed.tactic) ? parsed : null;
	}

	boolean ready()
	{
		return client != null;
	}

	record Choice(String name, double confidence) {}

	/** One of the given answers, or null: no net, no money left today, no clear answer. Blocks for up to TIMEOUT_MS. */
	Choice choose(String state, String ask, Map<String, String> criteria)
	{
		if (client == null) return null;
		try
		{
			var reservation = budget.reserve();
			if (reservation == null) return null;
			var list = new java.util.StringJoiner(",");
			criteria.forEach((name, about) -> list.add(AiLlm.jsonString(name) + ":" + AiLlm.jsonString(about)));
			String body = "{\"model\":\"" + MODEL + "\",\"state\":" + AiLlm.jsonString(state) + ",\"questions\":{\"order\":{\"type\":\"choice\",\"instructions\":"
				+ AiLlm.jsonString(ask) + ",\"criteria\":{" + list + "}}}}";
			HttpResponse<String> reply = client.send(HttpRequest.newBuilder(address).timeout(Duration.ofMillis(TIMEOUT_MS))
				.header("Content-Type", "application/json").header("Authorization", "Bearer " + key)
				.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
			if (reply.statusCode() != 200 || reply.body().length() > 16_384) throw new IOException("HTTP " + reply.statusCode());
			Object json = AiData.parseJson(reply.body());
			if (AiData.get(AiData.get(json, "usage"), "cost") instanceof Number cost && cost.doubleValue() >= 0) budget.settle(reservation, cost.doubleValue());
			Object answer = AiData.get(AiData.get(json, "answers"), "order");
			String name = AiData.getString(answer, "choice", "");
			Object sure = AiData.get(answer, "confidence");
			if (sure == null) sure = AiData.get(AiData.get(answer, "probabilities"), name);
			return criteria.containsKey(name) && sure instanceof Number n ? new Choice(name, n.doubleValue()) : null;
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			return null;
		}
		catch (Exception e)
		{
			LOG.warning("Jev did not hear the order (" + e.getClass().getSimpleName() + ").");
			return null;
		}
	}

	private synchronized boolean permit(long now)
	{
		while (!requests.isEmpty() && requests.getFirst() <= now - 3600_000) requests.removeFirst();
		if (now - costSince >= 3600_000)
		{
			costSince = now;
			hourlyCost = 0;
		}
		if ((now < nextAt) || (requests.size() >= limit) || (hourlyCost >= .0099)) return false;
		requests.addLast(now);
		nextAt = now + 3500;
		return true;
	}

	// Immediate read only. A reply can only be used on a later tick with matching current conditions.
	Tactic lookup(State state, long now)
	{
		Advice result = cache.get(state);
		if (result == null || now < result.at || now - result.at > FRESH_MS) return null;
		return result.answer.confidence >= .55 ? result.answer.tactic : null;
	}

	boolean ask(State state, long now)
	{
		if ((client == null) || (now < nextAt)) return false;
		Advice previous = cache.get(state);
		if ((previous != null && now - previous.at < FRESH_MS) || !working.compareAndSet(false, true)) return false;
		if (!permit(now))
		{
			working.set(false);
			return false;
		}
		long epoch = generation;
		worker.execute(() -> {
			try
			{
				Answer a = query(state);
				long end = System.currentTimeMillis();
				if (a == null || (end - now > TIMEOUT_MS)) throw new IOException("No valid answer");
				synchronized (this)
				{
					if (generation != epoch) return;
					hourlyCost += Math.max(0, a.cost);
					cache.entrySet().removeIf(e -> end - e.getValue().at > FRESH_MS);
					cache.put(state, new Advice(a, end));
					failures = 0;
				}
				LOG.fine("Jev answer=" + a.tactic + " confidence=" + a.confidence + " ms=" + (end - now)
					+ " tokens=" + a.tokens + " cost=" + a.cost);
			}
			catch (Exception ex)
			{
				failures = Math.min(5, failures + 1);
				nextAt = System.currentTimeMillis() + (5_000L << failures);
				if ((failures == 1) || (failures == 5)) LOG.warning("Jev unavailable. Staying local (" + ex.getClass().getSimpleName() + ").");
			}
			finally { working.set(false); }
		});
		return true;
	}

	synchronized void reset()
	{
		generation++;
		cache.clear();
	}
}
