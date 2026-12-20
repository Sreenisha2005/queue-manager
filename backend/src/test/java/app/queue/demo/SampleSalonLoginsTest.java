package app.queue.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import app.queue.support.IntegrationTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** With a sample password set, the sample salon gets an owner and three stylists who can sign in. */
@IntegrationTest
@Tag("access")
class SampleSalonLoginsTest {

	private static final String PASSWORD = UUID.randomUUID().toString();

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("queue.sample-salon.password", () -> PASSWORD);
	}

	@Autowired
	SampleSalon sampleSalon;

	@Autowired
	JdbcClient jdbc;

	@Test
	void ownerAndEveryStylistHaveALogin() {
		UUID orgId = sampleSalon.create("glow-logins");

		assertThat(jdbc.sql("""
				SELECT u.email, m.role, s.display_name FROM app_user u
				JOIN membership m ON m.user_id = u.id
				LEFT JOIN staff_member s ON s.org_id = m.org_id AND s.user_id = u.id
				WHERE m.org_id = ? ORDER BY u.email""").param(orgId)
			.query((rs, n) -> tuple(rs.getString(1), rs.getString(2), rs.getString(3))).list())
			.containsExactly(
					tuple("owner@glow-logins.example", "OWNER", null),
					tuple("priya@glow-logins.example", "EMPLOYEE", "Priya"),
					tuple("ravi@glow-logins.example", "EMPLOYEE", "Ravi"),
					tuple("sana@glow-logins.example", "EMPLOYEE", "Sana"));
	}

	@Test
	void passwordsAreStoredOnlyAsHashes() {
		UUID orgId = sampleSalon.create("glow-hashes");

		List<String> hashes = jdbc.sql("""
				SELECT u.password_hash FROM app_user u JOIN membership m ON m.user_id = u.id
				WHERE m.org_id = ?""").param(orgId).query(String.class).list();

		assertThat(hashes).hasSize(4).allSatisfy(hash -> {
			assertThat(hash).startsWith("{bcrypt}");
			assertThat(hash).doesNotContain(PASSWORD);
		});
	}
}
