package app.queue.identity;

import static org.assertj.core.api.Assertions.assertThat;

import app.queue.demo.SampleSalon;
import app.queue.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Staff sign-in over real HTTP, for both kinds of client: apps (token in a header, no cookie)
 * and browsers (HttpOnly session cookie plus CSRF protection).
 *
 * <p>Each test makes its own sample salon, so every test has its own logins and the sign-in
 * limit of one test never affects another.
 */
@IntegrationTest
@Tag("access")
class SignInTest {

	/** Made up for this run only, so no password is ever written down. */
	private static final String PASSWORD = UUID.randomUUID().toString();

	private static final String WEB_ORIGIN = "http://localhost:8081";

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("queue.sample-salon.password", () -> PASSWORD);
		registry.add("queue.web.origins", () -> WEB_ORIGIN);
	}

	@LocalServerPort
	int port;

	@Autowired
	JsonMapper json;

	@Autowired
	SampleSalon sampleSalon;

	@Test
	void ownerSignsInAndSeesTheirSalon() throws Exception {
		String slug = newSalon();

		HttpResponse<String> signIn = appSignIn("owner@" + slug + ".example", PASSWORD);

		assertThat(signIn.statusCode()).isEqualTo(200);
		JsonNode body = json.readTree(signIn.body());
		assertThat(body.path("role").asString()).isEqualTo("OWNER");
		assertThat(body.path("displayName").asString()).isNotBlank();
		assertThat(body.path("salonName").asString()).isEqualTo("Glow Salon");

		HttpResponse<String> me = send(app("GET", "/api/session").header("X-Auth-Token", token(signIn)));
		assertThat(me.statusCode()).isEqualTo(200);
		assertThat(json.readTree(me.body())).isEqualTo(body);
	}

	@Test
	void employeeSeesTheirOwnName() throws Exception {
		String slug = newSalon();

		HttpResponse<String> signIn = appSignIn("priya@" + slug + ".example", PASSWORD);

		assertThat(signIn.statusCode()).isEqualTo(200);
		JsonNode body = json.readTree(signIn.body());
		assertThat(body.path("role").asString()).isEqualTo("EMPLOYEE");
		assertThat(body.path("displayName").asString()).isEqualTo("Priya");
		assertThat(body.path("salonName").asString()).isEqualTo("Glow Salon");
	}

	@Test
	void wrongPasswordAndUnknownEmailLookTheSame() throws Exception {
		String slug = newSalon();

		HttpResponse<String> wrongPassword = appSignIn("owner@" + slug + ".example", "not-the-password");
		HttpResponse<String> unknownEmail = appSignIn("nobody@" + slug + ".example", PASSWORD);

		assertThat(wrongPassword.statusCode()).isEqualTo(401);
		assertThat(unknownEmail.statusCode()).isEqualTo(401);
		assertThat(wrongPassword.body()).isEqualTo(unknownEmail.body());
		assertThat(wrongPassword.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
		assertThat(json.readTree(wrongPassword.body()).path("code").asString()).isEqualTo("SIGN_IN_FAILED");
		assertThat(wrongPassword.body()).doesNotContain(slug);
		assertThat(token(wrongPassword)).isNull();
	}

	@Test
	void emailIsNotCaseSensitive() throws Exception {
		String slug = newSalon();

		assertThat(appSignIn("Owner@" + slug.toUpperCase() + ".EXAMPLE", PASSWORD).statusCode()).isEqualTo(200);
	}

	@Test
	void blankDetailsAreInvalidInput() throws Exception {
		HttpResponse<String> response = send(app("POST", "/api/session")
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"\",\"password\":\"\"}")));

		assertThat(response.statusCode()).isEqualTo(400);
		JsonNode body = json.readTree(response.body());
		assertThat(body.path("code").asString()).isEqualTo("INVALID_INPUT");
		assertThat(body.path("fields").has("email")).isTrue();
		assertThat(body.path("fields").has("password")).isTrue();
	}

	@Test
	void anOverlongPasswordIsJustAFailedSignIn() throws Exception {
		String slug = newSalon();

		HttpResponse<String> response = appSignIn("owner@" + slug + ".example", "ä".repeat(100));

		assertThat(response.statusCode()).isEqualTo(401);
	}

	@Test
	void employeeCannotOpenOwnerApi() throws Exception {
		String slug = newSalon();
		String employee = token(appSignIn("priya@" + slug + ".example", PASSWORD));
		String owner = token(appSignIn("owner@" + slug + ".example", PASSWORD));

		assertThat(send(app("GET", "/api/owner/anything").header("X-Auth-Token", employee)).statusCode()).isEqualTo(403);
		// Allowed through by the rules; there is simply nothing there yet.
		assertThat(send(app("GET", "/api/staff/anything").header("X-Auth-Token", employee)).statusCode()).isEqualTo(404);
		assertThat(send(app("GET", "/api/owner/anything").header("X-Auth-Token", owner)).statusCode()).isEqualTo(404);
		assertThat(send(app("GET", "/api/staff/anything").header("X-Auth-Token", owner)).statusCode()).isEqualTo(404);
	}

	@Test
	void signedOutVisitorsAreAskedToSignIn() throws Exception {
		assertThat(send(app("GET", "/api/staff/anything")).statusCode()).isEqualTo(401);
		assertThat(send(app("GET", "/api/owner/anything")).statusCode()).isEqualTo(401);
		HttpResponse<String> me = send(app("GET", "/api/session"));
		assertThat(me.statusCode()).isEqualTo(401);
		assertThat(json.readTree(me.body()).path("code").asString()).isEqualTo("NOT_SIGNED_IN");
	}

	@Test
	void everythingElseIsDenied() throws Exception {
		String slug = newSalon();
		String owner = token(appSignIn("owner@" + slug + ".example", PASSWORD));

		assertThat(send(app("GET", "/api/elsewhere").header("X-Auth-Token", owner)).statusCode()).isEqualTo(403);
		assertThat(send(app("GET", "/actuator/env").header("X-Auth-Token", owner)).statusCode()).isIn(403, 404);
	}

	@Test
	void signedOutSessionStopsWorking() throws Exception {
		String slug = newSalon();
		Browser browser = new Browser();
		browser.signIn("owner@" + slug + ".example", PASSWORD);
		assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(200);
		Map<String, String> signedInCookies = new LinkedHashMap<>(browser.cookies);

		HttpResponse<String> signOut = browser.send("DELETE", "/api/session", null);

		assertThat(signOut.statusCode()).isEqualTo(204);
		assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
		// Even someone who kept a copy of the old cookie gets nowhere.
		Browser copy = new Browser();
		copy.cookies.putAll(signedInCookies);
		assertThat(copy.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
	}

	@Test
	void browserSignInWithoutCsrfTokenIsRefused() throws Exception {
		String slug = newSalon();

		HttpResponse<String> response = send(request("POST", "/api/session")
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(credentials("owner@" + slug + ".example", PASSWORD))));

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(setCookies(response)).noneMatch(c -> c.startsWith("SESSION="));
	}

	@Test
	void browserSignOutWithoutCsrfTokenIsRefused() throws Exception {
		String slug = newSalon();
		Browser browser = new Browser();
		browser.signIn("owner@" + slug + ".example", PASSWORD);

		HttpResponse<String> response = browser.sendWithoutCsrf("DELETE", "/api/session");

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(200);
	}

	@Test
	void sessionCookieIsHttpOnlyAndSameSiteLax() throws Exception {
		String slug = newSalon();
		Browser browser = new Browser();

		HttpResponse<String> signIn = browser.signIn("owner@" + slug + ".example", PASSWORD);

		String session = setCookies(signIn).stream().filter(c -> c.startsWith("SESSION=")).findFirst().orElseThrow();
		assertThat(session).containsIgnoringCase("HttpOnly").containsIgnoringCase("SameSite=Lax");
		assertThat(signIn.headers().firstValue("X-Auth-Token")).isEmpty();
	}

	@Test
	void sessionIdChangesOnSignIn() throws Exception {
		String slug = newSalon();
		Browser browser = new Browser();
		browser.signIn("owner@" + slug + ".example", PASSWORD);
		String first = browser.cookies.get("SESSION");

		browser.signIn("priya@" + slug + ".example", PASSWORD);

		assertThat(browser.cookies.get("SESSION")).isNotNull().isNotEqualTo(first);
		Browser stale = new Browser();
		stale.cookies.put("SESSION", first);
		assertThat(stale.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
	}

	@Test
	void appSignInReturnsTokenAndSetsNoCookie() throws Exception {
		String slug = newSalon();

		HttpResponse<String> signIn = appSignIn("owner@" + slug + ".example", PASSWORD);

		assertThat(signIn.statusCode()).isEqualTo(200);
		assertThat(token(signIn)).isNotBlank();
		assertThat(signIn.headers().allValues("Set-Cookie")).isEmpty();
	}

	@Test
	void appTokenWorksWithoutCsrf() throws Exception {
		String slug = newSalon();
		String token = token(appSignIn("owner@" + slug + ".example", PASSWORD));

		HttpResponse<String> signOut = send(app("DELETE", "/api/session").header("X-Auth-Token", token).DELETE());

		assertThat(signOut.statusCode()).isEqualTo(204);
		assertThat(signOut.headers().allValues("Set-Cookie")).isEmpty();
	}

	@Test
	void signedOutAppTokenStopsWorking() throws Exception {
		String slug = newSalon();
		String token = token(appSignIn("owner@" + slug + ".example", PASSWORD));
		send(app("DELETE", "/api/session").header("X-Auth-Token", token).DELETE());

		assertThat(send(app("GET", "/api/session").header("X-Auth-Token", token)).statusCode()).isEqualTo(401);
	}

	@Test
	void unknownWebsiteIsRefusedByCors() throws Exception {
		HttpResponse<String> preflight = send(preflight("https://evil.example"));
		HttpResponse<String> get = send(request("GET", "/api/session").header("Origin", "https://evil.example"));

		assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
		assertThat(preflight.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
		assertThat(get.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
	}

	@Test
	void knownWebOriginMaySendCookies() throws Exception {
		HttpResponse<String> preflight = send(preflight(WEB_ORIGIN));

		assertThat(preflight.statusCode()).isEqualTo(200);
		assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).hasValue(WEB_ORIGIN);
		assertThat(preflight.headers().firstValue("Access-Control-Allow-Credentials")).hasValue("true");
	}

	@Test
	void eleventhAttemptInFiveMinutesIsBlocked() throws Exception {
		String slug = newSalon();
		String email = "owner@" + slug + ".example";
		for (int i = 0; i < 10; i++) {
			assertThat(appSignIn(email, "wrong-" + i).statusCode()).as("attempt %d", i + 1).isEqualTo(401);
		}

		HttpResponse<String> eleventh = appSignIn(email, PASSWORD);

		assertThat(eleventh.statusCode()).isEqualTo(429);
		assertThat(json.readTree(eleventh.body()).path("code").asString()).isEqualTo("RATE_LIMITED");
		assertThat(eleventh.body()).doesNotContain(slug);
		assertThat(token(eleventh)).isNull();
		// Another person signing in from the same address is not held up.
		assertThat(appSignIn("priya@" + slug + ".example", PASSWORD).statusCode()).isEqualTo(200);
	}

	// --- helpers ---

	private String newSalon() {
		String slug = "glow-" + UUID.randomUUID().toString().substring(0, 8);
		sampleSalon.create(slug);
		return slug;
	}

	private HttpResponse<String> appSignIn(String email, String password) throws Exception {
		return send(app("POST", "/api/session")
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(credentials(email, password))));
	}

	private String credentials(String email, String password) throws Exception {
		return json.writeValueAsString(Map.of("email", email, "password", password));
	}

	private static String token(HttpResponse<String> response) {
		return response.headers().firstValue("X-Auth-Token").orElse(null);
	}

	private HttpRequest.Builder request(String method, String path) {
		return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
			.method(method, HttpRequest.BodyPublishers.noBody());
	}

	private HttpRequest.Builder app(String method, String path) {
		return request(method, path).header("X-Queue-Client", "app");
	}

	private HttpRequest.Builder preflight(String origin) {
		return request("OPTIONS", "/api/session")
			.header("Origin", origin)
			.header("Access-Control-Request-Method", "POST")
			.header("Access-Control-Request-Headers", "content-type,x-xsrf-token");
	}

	private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
		try (HttpClient client = HttpClient.newHttpClient()) {
			return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
		}
	}

	private static List<String> setCookies(HttpResponse<String> response) {
		return response.headers().allValues("Set-Cookie");
	}

	/** Keeps cookies the way a browser would, and sends the CSRF header the way the web page will. */
	private final class Browser {

		final Map<String, String> cookies = new LinkedHashMap<>();

		HttpResponse<String> signIn(String email, String password) throws Exception {
			HttpResponse<String> response = send("POST", "/api/session", credentials(email, password));
			assertThat(response.statusCode()).as("browser sign-in").isEqualTo(200);
			return response;
		}

		HttpResponse<String> send(String method, String path, String jsonBody) throws Exception {
			if (!cookies.containsKey("XSRF-TOKEN")) {
				keep(SignInTest.send(withCookies(request("GET", "/api/session"))));
			}
			HttpRequest.Builder builder = withCookies(request(method, path));
			if (jsonBody != null) {
				builder.header("Content-Type", "application/json")
					.method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
			}
			Optional.ofNullable(cookies.get("XSRF-TOKEN")).ifPresent(t -> builder.header("X-XSRF-TOKEN", t));
			return keep(SignInTest.send(builder));
		}

		HttpResponse<String> sendWithoutCsrf(String method, String path) throws Exception {
			return keep(SignInTest.send(withCookies(request(method, path))));
		}

		private HttpRequest.Builder withCookies(HttpRequest.Builder builder) {
			if (!cookies.isEmpty()) {
				List<String> pairs = new ArrayList<>();
				cookies.forEach((name, value) -> pairs.add(name + "=" + value));
				builder.header("Cookie", String.join("; ", pairs));
			}
			return builder;
		}

		private HttpResponse<String> keep(HttpResponse<String> response) {
			for (String header : setCookies(response)) {
				String pair = header.split(";", 2)[0];
				String name = pair.substring(0, pair.indexOf('='));
				String value = pair.substring(pair.indexOf('=') + 1);
				boolean expired = header.toLowerCase().contains("max-age=0");
				if (expired || value.isEmpty()) {
					cookies.remove(name);
				}
				else {
					cookies.put(name, value);
				}
			}
			return response;
		}
	}
}
