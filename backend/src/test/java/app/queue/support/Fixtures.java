package app.queue.support;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Inserts test data with plain SQL, so tests do not depend on the code they are testing.
 * Available in every {@link IntegrationTest} as a bean.
 */
public class Fixtures {

	/** The ids of a salon with one branch and two stylists. */
	public record SalonIds(UUID orgId, UUID branchId, UUID staffA, UUID staffB) {
	}

	private final JdbcClient jdbc;

	Fixtures(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** A new salon in Kolkata with two active stylists. Each call makes an independent salon. */
	public SalonIds salon() {
		return salon(ZoneId.of("Asia/Kolkata"));
	}

	/** A new salon in the given time zone with two active stylists, and no hours or shifts yet. */
	public SalonIds salon(ZoneId zone) {
		UUID orgId = UUID.randomUUID();
		UUID branchId = UUID.randomUUID();
		jdbc.sql("INSERT INTO organization (id, slug, name, currency) VALUES (?, ?, 'Test Salon', 'INR')")
			.params(orgId, "test-" + orgId)
			.update();
		jdbc.sql("INSERT INTO branch (id, org_id, name, time_zone) VALUES (?, ?, 'Main', ?)")
			.params(branchId, orgId, zone.getId())
			.update();
		return new SalonIds(orgId, branchId, staff(orgId, branchId, "Stylist A"), staff(orgId, branchId, "Stylist B"));
	}

	/** The slug {@link #salon()} gave the salon. */
	public String slug(SalonIds salon) {
		return "test-" + salon.orgId();
	}

	/** Opening hours for one weekday. Several calls for one day make split hours. */
	public void opens(SalonIds salon, DayOfWeek day, String opens, String closes) {
		jdbc.sql("INSERT INTO opening_hours (id, org_id, branch_id, weekday, opens, closes) VALUES (?, ?, ?, ?, ?, ?)")
			.params(UUID.randomUUID(), salon.orgId(), salon.branchId(), day.getValue(), LocalTime.parse(opens),
					LocalTime.parse(closes))
			.update();
	}

	public void opensEveryDay(SalonIds salon, String opens, String closes) {
		for (DayOfWeek day : DayOfWeek.values()) {
			opens(salon, day, opens, closes);
		}
	}

	/** A weekly shift on one weekday. Several calls for one day make a split shift. */
	public void shift(UUID orgId, UUID staffId, DayOfWeek day, String starts, String ends) {
		jdbc.sql("INSERT INTO shift (id, org_id, staff_id, weekday, starts, ends) VALUES (?, ?, ?, ?, ?, ?)")
			.params(UUID.randomUUID(), orgId, staffId, day.getValue(), LocalTime.parse(starts), LocalTime.parse(ends))
			.update();
	}

	public UUID service(UUID orgId, String name, int minutes, int bufferMinutes, long priceMinor) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO service (id, org_id, name, duration_min, buffer_min, price_minor)
				VALUES (?, ?, ?, ?, ?, ?)""")
			.params(id, orgId, name, minutes, bufferMinutes, priceMinor)
			.update();
		return id;
	}

	public void canDo(UUID orgId, UUID staffId, UUID serviceId) {
		jdbc.sql("INSERT INTO staff_skill (org_id, staff_id, service_id) VALUES (?, ?, ?)")
			.params(orgId, staffId, serviceId)
			.update();
	}

	public UUID staff(SalonIds salon, String name) {
		return staff(salon.orgId(), salon.branchId(), name);
	}

	public void deactivateStaff(UUID staffId) {
		jdbc.sql("UPDATE staff_member SET active = false WHERE id = ?").param(staffId).update();
	}

	public void deactivateService(UUID serviceId) {
		jdbc.sql("UPDATE service SET active = false WHERE id = ?").param(serviceId).update();
	}

	private UUID staff(UUID orgId, UUID branchId, String name) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO staff_member (id, org_id, branch_id, display_name) VALUES (?, ?, ?, ?)")
			.params(id, orgId, branchId, name)
			.update();
		return id;
	}
}
