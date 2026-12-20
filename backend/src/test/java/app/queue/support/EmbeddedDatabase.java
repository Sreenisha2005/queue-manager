package app.queue.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Points each integration-test context at a fresh database on one shared embedded PostgreSQL.
 *
 * <p>The server starts on first use and stops when the JVM exits. Flyway migrates a template
 * database once; every context then gets {@code CREATE DATABASE ... TEMPLATE}, which is a fast
 * file copy, so no test class sees another's rows.
 */
class EmbeddedDatabase implements ApplicationContextInitializer<ConfigurableApplicationContext> {

	private static final String TEMPLATE = "queue_template";
	private static final AtomicInteger COUNTER = new AtomicInteger();

	private static EmbeddedPostgres server;

	@Override
	public void initialize(ConfigurableApplicationContext context) {
		EmbeddedPostgres postgres = server();
		String name = "queue_test_" + COUNTER.incrementAndGet();
		execute(postgres.getPostgresDatabase(), "CREATE DATABASE " + name + " TEMPLATE " + TEMPLATE);
		TestPropertyValues.of(
				"spring.datasource.url=" + postgres.getJdbcUrl("postgres", name),
				"spring.datasource.username=postgres",
				"spring.datasource.password=")
			.applyTo(context);
	}

	private static synchronized EmbeddedPostgres server() {
		if (server == null) {
			try {
				EmbeddedPostgres started = EmbeddedPostgres.builder().start();
				Runtime.getRuntime().addShutdownHook(new Thread(() -> close(started)));
				execute(started.getPostgresDatabase(), "CREATE DATABASE " + TEMPLATE);
				// Supabase keeps extensions in their own schema; the migrations install btree_gist there.
				execute(started.getDatabase("postgres", TEMPLATE), "CREATE SCHEMA extensions");
				migrate(started.getDatabase("postgres", TEMPLATE));
				server = started;
			}
			catch (IOException e) {
				throw new UncheckedIOException("Could not start embedded PostgreSQL", e);
			}
		}
		return server;
	}

	/** The same Flyway settings as application.yml, so the template matches what the app expects. */
	private static void migrate(DataSource template) {
		Flyway.configure()
			.dataSource(template)
			.schemas("queue")
			.initSql("SET search_path TO queue, extensions")
			.locations("classpath:db/migration")
			.load()
			.migrate();
	}

	private static void execute(DataSource dataSource, String sql) {
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
			statement.execute(sql);
		}
		catch (SQLException e) {
			throw new IllegalStateException("Could not run: " + sql, e);
		}
	}

	private static void close(EmbeddedPostgres postgres) {
		try {
			postgres.close();
		}
		catch (IOException e) {
			// The JVM is exiting; nothing more to do.
		}
	}
}
