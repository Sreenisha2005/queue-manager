package app.queue.bookings;

import static app.queue.bookings.BookingApi.body;
import static app.queue.bookings.BookingApi.with;
import static app.queue.bookings.Glow.MONDAY;
import static app.queue.bookings.Glow.at;
import static org.assertj.core.api.Assertions.assertThat;

import app.queue.bookings.BookingApi.Answer;
import app.queue.demo.SampleSalon;
import app.queue.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/** What anyone may do without signing in: see a salon, see its free times, and book one. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PublicBookingApiTest {

	private static final String WEB_ORIGIN = "http://localhost:8081";

	/** With a sample password the stylists have logins, so there are staff emails that could leak. */
	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("queue.sample-salon.password", () -> UUID.randomUUID().toString());
		registry.add("queue.web.origins", () -> WEB_ORIGIN);
	}

	@LocalServerPort
	int port;

	@Autowired
	SampleSalon sampleSalon;

	@Autowired
	JdbcClient jdbc;

	Glow glow;
	String slug;
	BookingApi api;

	@BeforeEach
	void newSalonAndVisitor() {
		glow = Glow.create(sampleSalon, jdbc);
		slug = jdbc.sql("SELECT slug FROM organization WHERE id = ?").param(glow.orgId()).query(String.class).single();
		api = new BookingApi(port);
	}

	// --- The salon and its free times ---

	@Test
	void showsServicesWithTheirStylists() throws Exception {
		Answer answer = api.salon(slug);

		assertThat(answer.status()).isEqualTo(200);
		JsonNode salon = answer.body();
		assertThat(salon.propertyNames()).containsExactlyInAnyOrder("slug", "name", "timeZone", "currency", "services");
		assertThat(salon.path("slug").asString()).isEqualTo(slug);
		assertThat(salon.path("name").asString()).isEqualTo("Glow Salon");
		assertThat(salon.path("timeZone").asString()).isEqualTo("Asia/Kolkata");
		assertThat(salon.path("currency").asString()).isEqualTo("INR");
		assertThat(salon.path("services").valueStream().map(s -> s.path("name").asString()))
			.containsExactly("Beard trim", "Facial", "Hair colour", "Haircut");
		JsonNode haircut = salon.path("services").get(3);
		assertThat(haircut.propertyNames()).containsExactlyInAnyOrder("id", "name", "durationMinutes", "priceMinor",
				"staff");
		assertThat(haircut.path("id").asString()).isEqualTo(glow.haircut().toString());
		assertThat(haircut.path("durationMinutes").asInt()).isEqualTo(45);
		assertThat(haircut.path("priceMinor").asLong()).isEqualTo(60000);
		assertThat(haircut.path("staff").valueStream().map(JsonNode::toString)).containsExactly(
				"{\"id\":\"" + glow.priya() + "\",\"name\":\"Priya\"}",
				"{\"id\":\"" + glow.ravi() + "\",\"name\":\"Ravi\"}");
	}

	@Test
	void bookedTimeDisappearsFromSlots() throws Exception {
		assertThat(starts(api.slots(slug, glow.haircut(), glow.priya(), MONDAY))).contains(at("12:00"));

		assertThat(api.book(slug, body(glow.haircut(), glow.priya(), at("12:00"), "Asha")).status()).isEqualTo(201);

		assertThat(starts(api.slots(slug, glow.haircut(), glow.priya(), MONDAY))).contains(at("11:15"), at("12:45"))
			.doesNotContain(at("11:30"), at("12:00"), at("12:30"));
		// "Anyone" still has Ravi at noon.
		assertThat(starts(api.slots(slug, glow.haircut(), null, MONDAY))).contains(at("12:00"));
	}

	@Test
	void slotsNeedAServiceAndARealDay() throws Exception {
		for (String query : List.of("day=2027-01-11", "serviceId=" + glow.haircut(),
				"serviceId=" + glow.haircut() + "&day=tomorrow", "serviceId=nonsense&day=2027-01-11",
				"serviceId=" + glow.haircut() + "&day=%2B999999999-12-31",
				"serviceId=" + glow.haircut() + "&day=-999999999-01-01", "serviceId=" + glow.haircut() + "&day=1800-01-01")) {
			Answer answer = api.slots(slug, query);
			assertThat(answer.status()).as(query).isEqualTo(400);
			assertThat(answer.code()).as(query).isEqualTo("INVALID_INPUT");
		}
		assertThat(starts(api.slots(slug, glow.haircut(), null, MONDAY.minusYears(1)))).isEmpty();
	}

	// --- Booking ---

	@Test
	void bookingReturns201WithTheSummary() throws Exception {
		Answer answer = api.book(slug, body(glow.beardTrim(), null, at("11:00"), "Asha"));

		assertThat(answer.status()).isEqualTo(201);
		JsonNode booking = answer.body();
		assertThat(booking.propertyNames()).containsExactlyInAnyOrder("id", "serviceName", "staffName", "start", "end",
				"priceMinor", "currency");
		assertThat(booking.path("serviceName").asString()).isEqualTo("Beard trim");
		assertThat(booking.path("staffName").asString()).isEqualTo("Ravi");
		assertThat(booking.path("start").asString()).isEqualTo("2027-01-11T05:30:00Z");
		assertThat(booking.path("end").asString()).isEqualTo("2027-01-11T05:50:00Z");
		assertThat(booking.path("priceMinor").asLong()).isEqualTo(30000);
		assertThat(booking.path("currency").asString()).isEqualTo("INR");
		assertThat(jdbc.sql("SELECT actor_kind FROM history_entry WHERE org_id = ? AND subject_id = ?")
			.params(glow.orgId(), UUID.fromString(booking.path("id").asString()))
			.query(String.class)
			.single()).isEqualTo("CUSTOMER");
	}

	@Test
	void takenSlotReturns409WithCode() throws Exception {
		api.book(slug, body(glow.haircut(), glow.priya(), at("11:00"), "Asha"));

		Answer second = api.book(slug, body(glow.haircut(), glow.priya(), at("11:00"), "Leela"));

		assertThat(second.status()).isEqualTo(409);
		assertThat(second.code()).isEqualTo("SLOT_TAKEN");
	}

	@Test
	void repeatedRequestReturnsTheSameBooking() throws Exception {
		Map<String, Object> request = body(glow.haircut(), glow.priya(), at("11:00"), "Asha");
		String key = UUID.randomUUID().toString();

		Answer first = api.book(slug, request, key, api.address);
		Answer again = api.book(slug, request, key, api.address);

		assertThat(first.status()).isEqualTo(201);
		assertThat(again.status()).isEqualTo(201);
		assertThat(again.body()).isEqualTo(first.body());
	}

	@Test
	void unknownSalonReturns404() throws Exception {
		for (Answer answer : List.of(api.salon("nowhere"), api.slots("nowhere", glow.haircut(), null, MONDAY),
				api.book("nowhere", body(glow.haircut(), null, at("11:00"), "Asha")))) {
			assertThat(answer.status()).isEqualTo(404);
			assertThat(answer.code()).isEqualTo("NOT_FOUND");
			assertThat(answer.body().path("detail").asString()).isEqualTo("No such salon");
		}
	}

	@Test
	void missingIdempotencyKeyReturns400() throws Exception {
		Map<String, Object> request = body(glow.haircut(), null, at("11:00"), "Asha");

		for (Answer answer : List.of(api.book(slug, request, null, api.address),
				api.book(slug, request, "not-a-uuid", api.address))) {
			assertThat(answer.status()).isEqualTo(400);
			assertThat(answer.code()).isEqualTo("INVALID_INPUT");
		}
		assertThat(customers()).isEmpty();
	}

	/** The salon is the one in the address, whatever else the body claims. */
	@Test
	void theSalonNeverComesFromTheBody() throws Exception {
		Glow other = Glow.create(sampleSalon, jdbc);

		Answer answer = api.book(slug,
				with(body(glow.haircut(), null, at("11:00"), "Asha"), "orgId", other.orgId().toString()));
		Answer othersService = api.book(slug,
				with(body(other.haircut(), null, at("11:00"), "Asha"), "orgId", other.orgId().toString()));

		assertThat(answer.status()).isEqualTo(201);
		assertThat(customers()).containsExactly("Asha");
		assertThat(othersService.status()).isEqualTo(404);
	}

	// --- Customer details ---

	@Test
	void namesKeepAccentsEmojiAndOtherScripts() throws Exception {
		assertThat(api.book(slug, body(glow.haircut(), null, at("11:00"), "Zoë 🌸")).status()).isEqualTo(201);
		assertThat(api.book(slug, body(glow.haircut(), null, at("12:00"), "  മീര  ")).status()).isEqualTo(201);

		assertThat(customers()).containsExactlyInAnyOrder("Zoë 🌸", "മീര");
	}

	@Test
	void blankAndOverlongNamesAreRefused() throws Exception {
		for (String name : List.of("   ", "", "x".repeat(101), "x".repeat(500), "A\u0000sha", "A\nsha")) {
			assertRefused(with(body(glow.haircut(), null, at("11:00"), "Asha"), "name", name), "name");
		}
		// Half an emoji, as a JSON escape.
		Answer broken = api.bookRaw(slug, "{\"serviceId\":\"" + glow.haircut() + "\",\"start\":\"" + at("11:00")
				+ "\",\"name\":\"A\\ud83csha\"}");
		assertThat(broken.status()).isEqualTo(400);
		assertThat(broken.code()).isEqualTo("INVALID_INPUT");
		Map<String, Object> noName = body(glow.haircut(), null, at("11:00"), "Asha");
		noName.remove("name");
		assertRefused(noName, "name");
		assertThat(customers()).isEmpty();

		// Trimmed first, so 100 characters and a stray space still fit.
		assertThat(api.book(slug, body(glow.haircut(), null, at("11:00"), "x".repeat(100) + " ")).status())
			.isEqualTo(201);
	}

	@Test
	void badEmailIsRefusedButEmailIsOptional() throws Exception {
		Map<String, Object> request = body(glow.haircut(), null, at("11:00"), "Asha");
		assertRefused(with(request, "email", "not an email"), "email");
		assertRefused(with(request, "email", "a@" + "b.".repeat(200) + "example"), "email");

		assertThat(api.book(slug, request).status()).isEqualTo(201);
		// An empty box on the form is no email, not a bad one.
		assertThat(api.book(slug, with(with(request, "email", " "), "start", at("12:00").toString())).status())
			.isEqualTo(201);
		assertThat(api.book(slug, with(with(request, "email", "asha@example.com"), "start", at("13:00").toString()))
			.status()).isEqualTo(201);
		assertThat(jdbc.sql("SELECT coalesce(email, 'none') FROM customer WHERE org_id = ?")
			.param(glow.orgId())
			.query(String.class)
			.list()).containsExactlyInAnyOrder("none", "none", "asha@example.com");
	}

	@Test
	void phoneIsOptionalAndLimitedTo30Characters() throws Exception {
		Map<String, Object> request = body(glow.haircut(), null, at("11:00"), "Asha");
		assertRefused(with(request, "phone", "1".repeat(31)), "phone");
		assertRefused(with(request, "phone", "12\u000034"), "phone");

		assertThat(api.book(slug, with(request, "phone", "1".repeat(30))).status()).isEqualTo(201);
	}

	@Test
	void serviceAndStartAreRequiredAndMustMakeSense() throws Exception {
		Map<String, Object> request = body(glow.haircut(), null, at("11:00"), "Asha");
		assertRefused(with(request, "serviceId", null), "serviceId");
		assertRefused(with(request, "start", null), "start");
		assertThat(api.book(slug, with(request, "start", Instant.MAX.toString())).code()).isEqualTo("INVALID_INPUT");
		assertThat(api.book(slug, with(request, "start", Instant.MIN.toString())).code()).isEqualTo("INVALID_INPUT");
		assertThat(api.book(slug, with(request, "start", "1800-01-01T00:00:00Z")).code()).isEqualTo("INVALID_INPUT");
		assertThat(api.book(slug, with(request, "start", "2020-01-01T00:00:00Z")).code()).isEqualTo("TOO_SOON");
		assertThat(api.book(slug, with(request, "start", "tomorrow")).code()).isEqualTo("INVALID_INPUT");
		assertThat(api.book(slug, with(request, "start", "9000-01-01T00:00:00Z")).code()).isEqualTo("TOO_FAR");
	}

	// --- Limits and privacy ---

	@Test
	void twentyFirstBookingInAnHourIsBlocked() throws Exception {
		for (int i = 0; i < 20; i++) {
			Answer answer = api.book(slug, body(glow.haircut(), null, at("11:00").plusSeconds(86400L * i), "Asha"));
			assertThat(answer.status()).as("booking %d", i + 1).isEqualTo(201);
		}
		Map<String, Object> oneMore = body(glow.haircut(), null, at("15:00"), "Asha");

		Answer blocked = api.book(slug, oneMore);

		assertThat(blocked.status()).isEqualTo(429);
		assertThat(blocked.code()).isEqualTo("RATE_LIMITED");
		assertThat(blocked.text()).doesNotContain(api.address);
		// Someone else is not held up, and looking is never limited.
		assertThat(api.salon(slug).status()).isEqualTo(200);
		assertThat(new BookingApi(port).book(slug, oneMore).status()).isEqualTo(201);
	}

	/**
	 * A proxy adds the address it saw after whatever the visitor sent, so only the last address
	 * counts. Made-up ones in front of it change nothing.
	 */
	@Test
	void madeUpForwardedAddressesDoNotDodgeTheLimit() throws Exception {
		Map<String, Object> request = body(glow.haircut(), null, at("11:00"), "Asha");
		for (int i = 0; i < 20; i++) {
			assertThat(api.book(slug, request, UUID.randomUUID().toString(), "203.0.113." + i + ", " + api.address).status())
				.as("attempt %d", i + 1)
				.isNotEqualTo(429);
		}

		assertThat(api.book(slug, request, UUID.randomUUID().toString(), "203.0.113.99, " + api.address).status())
			.isEqualTo(429);
	}

	@Test
	void responsesNeverContainStaffEmails() throws Exception {
		assertThat(jdbc.sql("SELECT count(*) FROM app_user WHERE email LIKE ?").param("%@" + slug + ".example")
			.query(Long.class).single()).isEqualTo(4);
		Map<String, Object> request = with(body(glow.haircut(), glow.priya(), at("11:00"), "Asha"), "email",
				"asha@example.com");

		List<Answer> answers = List.of(api.salon(slug), api.slots(slug, glow.haircut(), null, MONDAY),
				api.book(slug, request), api.book(slug, request), api.book(slug, with(request, "email", "asha@")));
		assertThat(answers).extracting(Answer::status).containsExactly(200, 200, 201, 409, 400);
		for (Answer answer : answers) {
			// Nobody's email at all: not the staff's, and the customer's own isn't echoed either.
			assertThat(answer.text()).isNotBlank().doesNotContain("@", ".example", "asha");
		}
	}

	@Test
	void slotsDoNotSayWhoIsFree() throws Exception {
		JsonNode slots = api.slots(slug, glow.haircut(), null, MONDAY).body();

		assertThat(slots.propertyNames()).containsExactly("slots");
		assertThat(slots.path("slots").get(0).propertyNames()).containsExactly("start");
	}

	@Test
	void customerDetailsStayOutOfTheLogs(CapturedOutput output) throws Exception {
		Map<String, Object> request = body(glow.haircut(), glow.priya(), at("11:00"), "Quintessa");
		request.put("email", "quintessa@mail.test");
		request.put("phone", "5550199");

		api.book(slug, request);
		api.book(slug, request);
		api.book(slug, with(request, "name", "Quintessa\u0000"));
		api.book(slug, with(request, "email", "quintessa@@"));
		api.book(slug, with(request, "start", "Quintessa"));

		assertThat(output.getAll()).doesNotContainIgnoringCase("quintessa").doesNotContain("5550199");
	}

	/** The booking page is served from another origin in development, and must send the request key. */
	@Test
	void theBookingPageMaySendItsRequestKey() throws Exception {
		HttpResponse<Void> preflight = HttpClient.newHttpClient()
			.send(HttpRequest
				.newBuilder(URI.create("http://localhost:" + port + "/api/public/salons/" + slug + "/appointments"))
				.method("OPTIONS", HttpRequest.BodyPublishers.noBody())
				.header("Origin", WEB_ORIGIN)
				.header("Access-Control-Request-Method", "POST")
				.header("Access-Control-Request-Headers", "content-type,idempotency-key")
				.build(), HttpResponse.BodyHandlers.discarding());

		assertThat(preflight.statusCode()).isEqualTo(200);
		assertThat(preflight.headers().firstValue("Access-Control-Allow-Headers"))
			.hasValueSatisfying(allowed -> assertThat(allowed).containsIgnoringCase("idempotency-key"));
	}

	// --- helpers ---

	private void assertRefused(Map<String, Object> request, String field) throws Exception {
		Answer answer = api.book(slug, new HashMap<>(request));
		assertThat(answer.status()).as("%s in %s", field, request).isEqualTo(400);
		assertThat(answer.code()).isEqualTo("INVALID_INPUT");
		assertThat(answer.body().path("fields").propertyNames()).as("%s in %s", field, request).containsExactly(field);
	}

	private List<String> customers() {
		return jdbc.sql("SELECT name FROM customer WHERE org_id = ?").param(glow.orgId()).query(String.class).list();
	}

	private static List<Instant> starts(Answer slots) {
		assertThat(slots.status()).isEqualTo(200);
		return slots.body().path("slots").valueStream().map(s -> Instant.parse(s.path("start").asString())).toList();
	}
}
