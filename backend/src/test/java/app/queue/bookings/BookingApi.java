package app.queue.bookings;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls the booking API over real HTTP, the way a visitor behind the web server's proxy does.
 * Each instance is a visitor with an address of its own, so tests don't share a booking limit.
 */
final class BookingApi {

	/** An answer with its body already read as JSON. */
	record Answer(int status, JsonNode body, String text) {

		String code() {
			return body.path("code").asString();
		}
	}

	private static final HttpClient CLIENT = HttpClient.newHttpClient();
	private static final JsonMapper JSON = new JsonMapper();

	/** From 198.18.0.0/15, reserved for testing. */
	final String address = "198.18." + ThreadLocalRandom.current().nextInt(256) + "."
			+ ThreadLocalRandom.current().nextInt(256);

	private final int port;

	BookingApi(int port) {
		this.port = port;
	}

	static Map<String, Object> body(UUID serviceId, UUID staffId, Instant start, String name) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("serviceId", serviceId);
		if (staffId != null) {
			body.put("staffId", staffId);
		}
		body.put("start", start.toString());
		body.put("name", name);
		return body;
	}

	static Map<String, Object> with(Map<String, Object> body, String field, Object value) {
		Map<String, Object> changed = new LinkedHashMap<>(body);
		changed.put(field, value);
		return changed;
	}

	Answer salon(String slug) throws Exception {
		return send(request("/api/public/salons/" + slug));
	}

	Answer slots(String slug, UUID serviceId, UUID staffId, LocalDate day) throws Exception {
		return slots(slug, "serviceId=" + serviceId + (staffId == null ? "" : "&staffId=" + staffId) + "&day=" + day);
	}

	Answer slots(String slug, String query) throws Exception {
		return send(request("/api/public/salons/" + slug + "/slots?" + query));
	}

	Answer book(String slug, Map<String, ?> body) throws Exception {
		return book(slug, body, UUID.randomUUID().toString(), address);
	}

	/** @param key the Idempotency-Key header, or null to leave it out */
	Answer book(String slug, Map<String, ?> body, String key, String forwardedFor) throws Exception {
		return post("/api/public/salons/" + slug + "/appointments", body, key, forwardedFor, null);
	}

	/** For JSON a mapper wouldn't write. */
	Answer bookRaw(String slug, String json) throws Exception {
		return postText("/api/public/salons/" + slug + "/appointments", json, UUID.randomUUID().toString(), address, null);
	}

	Answer bookAsStaff(String token, Map<String, ?> body) throws Exception {
		return post("/api/owner/appointments", body, UUID.randomUUID().toString(), address, token);
	}

	/** Signs in as the staff app does and returns the token. */
	String signIn(String email, String password) throws Exception {
		HttpResponse<String> response = CLIENT.send(request("/api/session").header("X-Queue-Client", "app")
			.header("Content-Type", "application/json")
			.POST(BodyPublishers.ofString(JSON.writeValueAsString(Map.of("email", email, "password", password))))
			.build(), HttpResponse.BodyHandlers.ofString());
		return response.headers().firstValue("X-Auth-Token").orElseThrow();
	}

	private Answer post(String path, Map<String, ?> body, String key, String forwardedFor, String token)
			throws Exception {
		return postText(path, JSON.writeValueAsString(body), key, forwardedFor, token);
	}

	private Answer postText(String path, String json, String key, String forwardedFor, String token) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
			.header("X-Forwarded-For", forwardedFor)
			.header("Content-Type", "application/json")
			.POST(BodyPublishers.ofString(json, StandardCharsets.UTF_8));
		if (key != null) {
			request.header("Idempotency-Key", key);
		}
		if (token != null) {
			request.header("X-Queue-Client", "app").header("X-Auth-Token", token);
		}
		return send(request);
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("X-Forwarded-For", address);
	}

	private static Answer send(HttpRequest.Builder request) throws Exception {
		HttpResponse<String> response = CLIENT.send(request.build(),
				HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		return new Answer(response.statusCode(), JSON.readTree(response.body()), response.body());
	}
}
