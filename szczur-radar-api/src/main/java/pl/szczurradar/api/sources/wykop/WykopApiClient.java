package pl.szczurradar.api.sources.wykop;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import pl.szczurradar.api.sources.transport.HttpRetry;
import pl.szczurradar.api.sources.transport.HttpRetryException;

/**
 * Transport to Wykop API v3 (https://doc.wykop.pl/): an app token from {@code POST auth} with the
 * app key and secret, then authorized {@code GET}s returning the JSON answer. The token is kept and
 * fetched again once when a call answers 401 or 403 "Authentication required" ({@code error.key} 2).
 *
 * <p>Retries: every HTTP exchange ({@code POST auth}, a {@code GET}, the {@code GET} after a token
 * refresh) goes through the sources' shared loop {@link HttpRetry}: up to {@value HttpRetry#MAX_ATTEMPTS}
 * attempts on HTTP 429, HTTP 500–599 and transport errors (connection errors and request time-outs),
 * waiting {@code Retry-After} (seconds or an HTTP date, capped at {@link HttpRetry#MAX_RETRY_AFTER}) or,
 * without a readable one, 2 s and then 4 s. Other 4xx answers, malformed answers and interruptions are
 * never retried. Every retry is one WARN line; the last failure is thrown without a log of its own (the
 * caller logs it). Nothing is retried past the caller's deadline: an attempt starts only if its time-out
 * fits before the deadline, a wait only if the wait and the next attempt's time-out fit, otherwise the
 * call fails with {@link WykopFailure#DEADLINE_EXCEEDED}.
 *
 * <p>The key, secret and token are secrets: the key and secret are only sent to {@code auth}, and
 * none of them appears in an exception message, a log line or {@link #toString()} — every message
 * passes through {@link #clean} (each secret → {@code <hidden>}, at most {@value #MAX_MESSAGE}
 * characters), also when Wykop quotes them in an error body, and including the token a request used
 * when another thread has replaced it since. The original transport or parse exception is never
 * attached as the cause: its message (e.g. Jackson quoting the answer) would bypass the masking in a
 * stack trace. One instance per run; it is thread-safe.
 */
public class WykopApiClient {

	public static final URI DEFAULT_BASE_URL = URI.create("https://wykop.pl/api/v3/");

	public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

	private static final int MAX_MESSAGE = 500;

	/** Wykop's {@code error.key} of "Authentication required" (an expired or unknown token). */
	private static final int AUTHENTICATION_REQUIRED_KEY = 2;

	private final URI baseUrl;

	private final String key;

	private final String secret;

	private final Duration timeout;

	private final HttpRetry retry;

	private final InstantSource clock;

	private final HttpClient http;

	private final JsonMapper json = JsonMapper.builder().build();

	private volatile @Nullable String token;

	public WykopApiClient(String key, String secret) {
		this(DEFAULT_BASE_URL, key, secret, DEFAULT_TIMEOUT);
	}

	/** @param baseUrl the API root ending with {@code /}; a local server in tests */
	public WykopApiClient(URI baseUrl, String key, String secret, Duration timeout) {
		this(baseUrl, key, secret, timeout, HttpRetry.Sleeper.REAL, InstantSource.system());
	}

	/**
	 * @param baseUrl the API root ending with {@code /}; a local server in tests
	 * @param sleeper waits between attempts
	 * @param clock the clock of deadlines and of {@code Retry-After} dates
	 */
	public WykopApiClient(URI baseUrl, String key, String secret, Duration timeout, HttpRetry.Sleeper sleeper,
			InstantSource clock) {
		this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl");
		this.key = requireText(key, "key");
		this.secret = requireText(secret, "secret");
		this.timeout = Objects.requireNonNull(timeout, "timeout");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.retry = new HttpRetry("Wykop", HttpRetry::transientStatus, List.of("Retry-After"), sleeper, clock);
		this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
	}

	/** {@code budget} from now on this client's clock: a deadline for {@link #get(String, Map, Instant)}. */
	public Instant deadline(Duration budget) {
		return clock.instant().plus(budget);
	}

	/**
	 * {@link #get(String, Map, Instant)} with a deadline that fits one exchange's attempts and waits —
	 * for a single call outside a repository's fetch.
	 */
	public JsonNode get(String path, Map<String, ?> query) {
		return get(path, query,
				deadline(timeout.multipliedBy(HttpRetry.MAX_ATTEMPTS)
					.plus(HttpRetry.MAX_RETRY_AFTER.multipliedBy(HttpRetry.MAX_ATTEMPTS - 1))));
	}

	/**
	 * {@code GET <path>?<query>} with the app token, retried as described on the class, never past
	 * {@code deadline}.
	 *
	 * @param query parameters in order; a list value is sent as repeated {@code name[]=value}
	 * @param deadline nothing is attempted or waited for that would end after it
	 * @throws WykopApiException on a transport error or a non-2xx answer (after the attempts for a
	 *     retried one), {@link WykopFailure#DEADLINE_EXCEEDED} when the deadline comes first
	 */
	public JsonNode get(String path, Map<String, ?> query, Instant deadline) {
		Objects.requireNonNull(deadline, "deadline");
		URI uri = baseUrl.resolve(path + queryString(query));
		String call = "GET " + path;
		String used = currentToken(deadline);
		HttpResponse<String> response = exchange(authorized(uri, used), call, used, deadline);
		if (tokenRejected(response)) {
			used = refreshToken(used, deadline);
			response = exchange(authorized(uri, used), call, used, deadline);
		}
		return parse(requireSuccess(response, call, used), call, used);
	}

	/**
	 * Whether the answer says the token is no longer valid: HTTP 401, or — as Wykop answered a token
	 * kept for days on 2026-12-20 — HTTP 403 with {@code error.key} {@value #AUTHENTICATION_REQUIRED_KEY}
	 * ("Authentication required"). Any other 403 (a key or scope refused) is a real refusal, not a stale
	 * token: a new token would not change it.
	 */
	private boolean tokenRejected(HttpResponse<String> response) {
		if (response.statusCode() == 401) {
			return true;
		}
		if (response.statusCode() != 403 || response.body() == null) {
			return false;
		}
		try {
			return json.readTree(response.body()).path("error").path("key").asInt(-1) == AUTHENTICATION_REQUIRED_KEY;
		}
		catch (JacksonException ex) {
			return false;
		}
	}

	@Override
	public String toString() {
		return "WykopApiClient[baseUrl=" + baseUrl + ", key=<hidden>, secret=<hidden>]";
	}

	private String currentToken(Instant deadline) {
		String current = token;
		return current != null ? current : refreshToken(null, deadline);
	}

	/**
	 * A fresh token, unless another thread already replaced {@code stale} — then that one is reused,
	 * so concurrent 401s cause one auth call. Retries of {@code auth} wait under this lock.
	 */
	private synchronized String refreshToken(@Nullable String stale, Instant deadline) {
		String current = token;
		if (current != null && !current.equals(stale)) {
			return current;
		}
		ObjectNode credentials = json.createObjectNode().put("key", key).put("secret", secret);
		String body = json.writeValueAsString(json.createObjectNode().set("data", credentials));
		HttpRequest request = HttpRequest.newBuilder(baseUrl.resolve("auth"))
			.timeout(timeout)
			.header("Accept", "application/json")
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body))
			.build();
		JsonNode answer = parse(requireSuccess(exchange(request, "auth", null, deadline), "auth", null), "auth", null);
		String fresh = answer.path("data").path("token").asString("");
		if (fresh.isEmpty()) {
			throw new WykopApiException(WykopFailure.MALFORMED_ANSWER, "Wykop auth answered without data.token");
		}
		token = fresh;
		return fresh;
	}

	private HttpRequest authorized(URI uri, String bearer) {
		return HttpRequest.newBuilder(uri)
			.timeout(timeout)
			.header("Accept", "application/json")
			.header("Authorization", "Bearer " + bearer)
			.GET()
			.build();
	}

	/**
	 * Sends {@code request} through {@link HttpRetry} until it gets an answer that is not retried (2xx,
	 * 401 or another 4xx), which is returned.
	 *
	 * @param bearer the token the request sends, {@code null} for {@code auth}
	 * @throws WykopApiException when the attempts are used up (the last failure's kind), the deadline
	 *     comes first ({@link WykopFailure#DEADLINE_EXCEEDED}) or the thread is interrupted
	 */
	private HttpResponse<String> exchange(HttpRequest request, String call, @Nullable String bearer,
			Instant deadline) {
		try {
			return retry.exchange(http, request, call, timeout, deadline, text -> clean(text, bearer));
		}
		catch (HttpRetryException ex) {
			throw switch (ex.kind()) {
				case HTTP_STATUS -> WykopApiException.httpStatus(ex.status(), ex.getMessage());
				case TRANSPORT -> new WykopApiException(WykopFailure.TRANSPORT, ex.getMessage());
				case DEADLINE_EXCEEDED -> new WykopApiException(WykopFailure.DEADLINE_EXCEEDED, ex.getMessage());
				case INTERRUPTED -> new WykopApiException(WykopFailure.INTERRUPTED, ex.getMessage(), ex.getCause());
			};
		}
	}

	private String requireSuccess(HttpResponse<String> response, String call, @Nullable String bearer) {
		int status = response.statusCode();
		if (status < 200 || status > 299) {
			String body = response.body() == null ? "" : response.body();
			throw WykopApiException.httpStatus(status,
					clean("Wykop " + call + " answered HTTP " + status + ": " + body, bearer));
		}
		return response.body();
	}

	private JsonNode parse(String body, String call, @Nullable String bearer) {
		try {
			return json.readTree(body);
		}
		catch (JacksonException ex) {
			throw new WykopApiException(WykopFailure.MALFORMED_ANSWER,
					clean("Wykop " + call + " answered with invalid JSON: " + ex.getOriginalMessage(), bearer));
		}
	}

	/**
	 * {@code text} with the key, the secret, the current token and {@code bearer} (the token the
	 * request used, which another thread may already have replaced) replaced by {@code <hidden>} — an
	 * error body may quote them — capped at {@value #MAX_MESSAGE} characters after masking.
	 */
	private String clean(String text, @Nullable String bearer) {
		String cleaned = text;
		// Longest first: a value that contains another one is hidden whole, not cut around the shorter one.
		List<String> hidden = Stream.of(key, secret, token, bearer)
			.filter(value -> value != null && !value.isEmpty())
			.sorted(Comparator.comparingInt(String::length).reversed())
			.toList();
		for (String value : hidden) {
			cleaned = cleaned.replace(value, "<hidden>");
		}
		return cleaned.length() > MAX_MESSAGE ? cleaned.substring(0, MAX_MESSAGE) + "…" : cleaned;
	}

	private static String queryString(Map<String, ?> query) {
		if (query.isEmpty()) {
			return "";
		}
		return query.entrySet().stream().flatMap(entry -> {
			if (entry.getValue() instanceof List<?> values) {
				return values.stream().map(value -> encode(entry.getKey() + "[]") + "=" + encode(String.valueOf(value)));
			}
			return Stream.of(encode(entry.getKey()) + "=" + encode(String.valueOf(entry.getValue())));
		}).collect(Collectors.joining("&", "?", ""));
	}

	private static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8);
	}

	private static String requireText(String value, String name) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("Wykop " + name + " is not set");
		}
		return value;
	}

}
