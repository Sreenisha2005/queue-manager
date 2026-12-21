package app.queue.bookings;

import static app.queue.bookings.BookingApi.body;
import static app.queue.bookings.BookingApi.with;
import static app.queue.bookings.Glow.at;
import static org.assertj.core.api.Assertions.assertThat;

import app.queue.bookings.BookingApi.Answer;
import app.queue.demo.SampleSalon;
import app.queue.support.IntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The owner books for a customer: the same rules, limited to their own salon, and only for owners. */
@IntegrationTest
@Tag("access")
class OwnerBookingApiTest {

	/** Made up for this run only, so no password is ever written down. */
	private static final String PASSWORD = UUID.randomUUID().toString();

	@DynamicPropertySource
	static void samplePassword(DynamicPropertyRegistry registry) {
		registry.add("queue.sample-salon.password", () -> PASSWORD);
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
	void newSalon() {
		glow = Glow.create(sampleSalon, jdbc);
		slug = jdbc.sql("SELECT slug FROM organization WHERE id = ?").param(glow.orgId()).query(String.class).single();
		api = new BookingApi(port);
	}

	@Test
	void ownerBookingFollowsTheSameRules() throws Exception {
		String owner = signIn("owner");
		Map<String, Object> request = body(glow.haircut(), glow.priya(), at("11:00"), "Asha");

		Answer booked = api.bookAsStaff(owner, request);

		assertThat(booked.status()).isEqualTo(201);
		assertThat(booked.body().propertyNames()).containsExactlyInAnyOrder("id", "serviceName", "staffName", "start",
				"end", "priceMinor", "currency");
		assertThat(booked.body().path("staffName").asString()).isEqualTo("Priya");

		Answer overlap = api.bookAsStaff(owner, with(request, "start", at("11:30").toString()));
		assertThat(overlap.status()).isEqualTo(409);
		assertThat(overlap.code()).isEqualTo("SLOT_TAKEN");
		assertThat(api.bookAsStaff(owner, with(request, "start", at("10:15").toString())).code()).isEqualTo("TOO_SOON");
		Answer blankName = api.bookAsStaff(owner, with(request, "name", " "));
		assertThat(blankName.status()).isEqualTo(400);
		assertThat(blankName.body().path("fields").propertyNames()).containsExactly("name");
	}

	@Test
	void ownerBookingIsRecordedAgainstTheOwner() throws Exception {
		Answer booked = api.bookAsStaff(signIn("owner"), body(glow.haircut(), null, at("11:00"), "Asha"));

		Map<String, Object> history = jdbc
			.sql("SELECT actor_kind, actor_user_id FROM history_entry WHERE org_id = ? AND subject_id = ?")
			.params(glow.orgId(), UUID.fromString(booked.body().path("id").asString()))
			.query()
			.singleRow();
		UUID ownerId = jdbc.sql("SELECT id FROM app_user WHERE email = ?").param("owner@" + slug + ".example")
			.query(UUID.class).single();
		assertThat(history).containsEntry("actor_kind", "OWNER").containsEntry("actor_user_id", ownerId);
	}

	@Test
	void employeeCannotUseOwnerBooking() throws Exception {
		Map<String, Object> request = body(glow.haircut(), glow.priya(), at("11:00"), "Asha");

		Answer employee = api.bookAsStaff(signIn("priya"), request);
		Answer nobody = api.bookAsStaff(null, request);

		assertThat(employee.status()).isEqualTo(403);
		assertThat(employee.code()).isEqualTo("FORBIDDEN");
		// Without a token this is a browser request with no CSRF token.
		assertThat(nobody.status()).isIn(401, 403);
		assertThat(customersOf(glow)).isEmpty();
	}

	@Test
	void ownerCannotBookAnotherSalonsService() throws Exception {
		String owner = signIn("owner");
		Glow other = Glow.create(sampleSalon, jdbc);

		Answer service = api.bookAsStaff(owner, body(other.haircut(), null, at("11:00"), "Asha"));
		Answer stylist = api.bookAsStaff(owner, body(glow.haircut(), other.priya(), at("11:00"), "Asha"));
		Answer claimed = api.bookAsStaff(owner,
				with(body(other.haircut(), null, at("11:00"), "Asha"), "orgId", other.orgId().toString()));

		for (Answer answer : List.of(service, stylist, claimed)) {
			assertThat(answer.status()).isEqualTo(404);
			assertThat(answer.code()).isEqualTo("NOT_FOUND");
		}
		assertThat(service.body().path("detail").asString()).isEqualTo("No such service");
		assertThat(customersOf(glow)).isEmpty();
		assertThat(customersOf(other)).isEmpty();
	}

	private String signIn(String mailbox) throws Exception {
		return api.signIn(mailbox + "@" + slug + ".example", PASSWORD);
	}

	private List<String> customersOf(Glow salon) {
		return jdbc.sql("SELECT name FROM customer WHERE org_id = ?").param(salon.orgId()).query(String.class).list();
	}
}
