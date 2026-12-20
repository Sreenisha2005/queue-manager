package app.queue.support;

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
		UUID orgId = UUID.randomUUID();
		UUID branchId = UUID.randomUUID();
		jdbc.sql("INSERT INTO organization (id, slug, name, currency) VALUES (?, ?, 'Test Salon', 'INR')")
			.params(orgId, "test-" + orgId)
			.update();
		jdbc.sql("INSERT INTO branch (id, org_id, name, time_zone) VALUES (?, ?, 'Main', 'Asia/Kolkata')")
			.params(branchId, orgId)
			.update();
		return new SalonIds(orgId, branchId, staff(orgId, branchId, "Stylist A"), staff(orgId, branchId, "Stylist B"));
	}

	private UUID staff(UUID orgId, UUID branchId, String name) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO staff_member (id, org_id, branch_id, display_name) VALUES (?, ?, ?, ?)")
			.params(id, orgId, branchId, name)
			.update();
		return id;
	}
}
