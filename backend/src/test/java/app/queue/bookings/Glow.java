package app.queue.bookings;

import app.queue.demo.SampleSalon;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * A fresh Glow Salon (the sample salon: open 10:00-20:00 every day in Kolkata) and its ids.
 * Haircut 45 min (Priya, Ravi), Hair colour 60 (Priya, Sana), Beard trim 20 + 5 (Ravi), Facial 45 + 10 (Sana).
 */
record Glow(UUID orgId, UUID haircut, UUID colour, UUID beardTrim, UUID facial, UUID priya, UUID ravi, UUID sana) {

	static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");

	/** The test clock's day: Monday 11 January 2027, where it reads 10:00. */
	static final LocalDate MONDAY = LocalDate.of(2027, 1, 11);

	static Glow create(SampleSalon sampleSalon, JdbcClient jdbc) {
		UUID orgId = sampleSalon.create("glow-" + UUID.randomUUID());
		return new Glow(orgId, service(jdbc, orgId, "Haircut"), service(jdbc, orgId, "Hair colour"),
				service(jdbc, orgId, "Beard trim"), service(jdbc, orgId, "Facial"), staff(jdbc, orgId, "Priya"),
				staff(jdbc, orgId, "Ravi"), staff(jdbc, orgId, "Sana"));
	}

	/** Monday at a local time in Kolkata. */
	static Instant at(String time) {
		return on(MONDAY, time);
	}

	static Instant on(LocalDate day, String time) {
		return ZonedDateTime.of(LocalDateTime.of(day, LocalTime.parse(time)), KOLKATA).toInstant();
	}

	private static UUID service(JdbcClient jdbc, UUID orgId, String name) {
		return jdbc.sql("SELECT id FROM service WHERE org_id = ? AND name = ?").params(orgId, name).query(UUID.class)
			.single();
	}

	private static UUID staff(JdbcClient jdbc, UUID orgId, String name) {
		return jdbc.sql("SELECT id FROM staff_member WHERE org_id = ? AND display_name = ?").params(orgId, name)
			.query(UUID.class)
			.single();
	}
}
