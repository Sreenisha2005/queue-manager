package app.queue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.queue.support.Fixtures;
import app.queue.support.IntegrationTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Rules every table in the queue schema must follow, including tables added later.
 *
 * <p>The backend enforces who may see what, but these rules make a mistake in one query, or the
 * Supabase Data API being switched on by accident, unable to leak another salon's data.
 */
@IntegrationTest
@Tag("access")
class SchemaRulesTest {

	/**
	 * Tables that are not owned by one salon. A login may belong to several salons, and its
	 * sign-ins (Spring Session's tables) belong to the login, not to a salon.
	 */
	private static final Set<String> NOT_SALON_OWNED = Set.of("organization", "app_user", "flyway_schema_history",
			"spring_session", "spring_session_attributes");

	private static final String LOCK_SCRIPT = "db/migration/V2_1__lock_supabase_roles.sql";

	@Autowired
	JdbcClient jdbc;

	@Autowired
	DataSource dataSource;

	@Autowired
	Fixtures fixtures;

	@Test
	void everyTableHasRowLevelSecurityOn() {
		assertThat(tables()).contains("organization", "app_user", "time_block", "appointment", "spring_session",
				"spring_session_attributes", "history_entry", "idempotency_key");

		assertThat(jdbc.sql("""
				SELECT c.relname FROM pg_class c
				WHERE c.relnamespace = 'queue'::regnamespace AND c.relkind IN ('r', 'p') AND NOT c.relrowsecurity
				ORDER BY 1""").query(String.class).list()).isEmpty();
	}

	@Test
	void everySalonOwnedTableHasOrgId() {
		List<String> withoutOrgId = tables().stream()
			.filter(table -> !NOT_SALON_OWNED.contains(table))
			.filter(table -> jdbc.sql("""
					SELECT count(*) FROM pg_attribute
					WHERE attrelid = ('queue.' || quote_ident(?))::regclass AND attname = 'org_id'
					  AND attnotnull AND NOT attisdropped""").param(table).query(Long.class).single() == 0)
			.toList();

		assertThat(withoutOrgId).isEmpty();
	}

	@Test
	void referencesBetweenSalonOwnedTablesIncludeOrgId() {
		// Every foreign key that points at a salon-owned table must carry org_id on both sides,
		// so a row can only ever point at a row of its own salon.
		List<String> unscoped = jdbc.sql("""
				SELECT con.conname FROM pg_constraint con
				JOIN pg_class target ON target.oid = con.confrelid
				WHERE con.contype = 'f' AND con.connamespace = 'queue'::regnamespace
				  AND target.relname NOT IN ('organization', 'app_user', 'spring_session')
				  AND NOT EXISTS (
				    SELECT 1 FROM unnest(con.conkey, con.confkey) AS k(own, other)
				    JOIN pg_attribute a ON a.attrelid = con.conrelid AND a.attnum = k.own
				    JOIN pg_attribute b ON b.attrelid = con.confrelid AND b.attnum = k.other
				    WHERE a.attname = 'org_id' AND b.attname = 'org_id')
				ORDER BY 1""").query(String.class).list();
		long scoped = jdbc.sql("""
				SELECT count(*) FROM pg_constraint
				WHERE contype = 'f' AND connamespace = 'queue'::regnamespace""").query(Long.class).single();

		assertThat(scoped).isGreaterThan(10);
		assertThat(unscoped).isEmpty();
	}

	@Test
	void supabasePublicRolesCannotReadAnything() throws Exception {
		try (Connection connection = dataSource.getConnection()) {
			connection.setAutoCommit(false);
			try (Statement sql = connection.createStatement()) {
				// Supabase has these roles; the test database does not. Give them access the way a
				// careless grant would, then run the lock migration as it runs on Supabase.
				sql.execute("CREATE ROLE anon NOLOGIN; CREATE ROLE authenticated NOLOGIN");
				sql.execute("GRANT USAGE ON SCHEMA queue TO anon, authenticated");
				sql.execute("GRANT SELECT ON ALL TABLES IN SCHEMA queue TO anon, authenticated");
				sql.execute(lockScript());

				for (String role : List.of("anon", "authenticated")) {
					sql.execute("SAVEPOINT before_" + role);
					sql.execute("SET ROLE " + role);
					assertThatThrownBy(() -> sql.executeQuery("SELECT * FROM queue.time_block"))
						.isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("42501"));
					sql.execute("ROLLBACK TO SAVEPOINT before_" + role);
					sql.execute("RESET ROLE");
				}
			}
			finally {
				connection.rollback();
			}
		}
	}

	@Test
	void rowLevelSecurityHidesEveryRowEvenWhenAccessIsGrantedByMistake() throws Exception {
		fixtures.salon();

		try (Connection connection = dataSource.getConnection()) {
			connection.setAutoCommit(false);
			try (Statement sql = connection.createStatement()) {
				sql.execute("CREATE ROLE anon NOLOGIN");
				sql.execute("GRANT USAGE ON SCHEMA queue TO anon");
				sql.execute("GRANT SELECT ON ALL TABLES IN SCHEMA queue TO anon");
				sql.execute("SET ROLE anon");

				for (String table : tables()) {
					try (ResultSet rows = sql.executeQuery("SELECT count(*) FROM queue." + table)) {
						rows.next();
						assertThat(rows.getLong(1)).as("rows of %s visible to anon", table).isZero();
					}
				}
			}
			finally {
				connection.rollback();
			}
		}
		assertThat(jdbc.sql("SELECT count(*) FROM staff_member").query(Long.class).single()).isPositive();
	}

	private List<String> tables() {
		return jdbc.sql("""
				SELECT relname FROM pg_class
				WHERE relnamespace = 'queue'::regnamespace AND relkind IN ('r', 'p')
				ORDER BY 1""").query(String.class).list();
	}

	private static String lockScript() throws IOException {
		return new ClassPathResource(LOCK_SCRIPT).getContentAsString(StandardCharsets.UTF_8);
	}
}
