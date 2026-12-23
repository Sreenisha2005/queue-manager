package app.queue.support;

import static org.assertj.core.api.Assertions.assertThat;

import app.queue.salon.SalonDirectory;
import app.queue.scheduling.StaffCalendar;
import app.queue.shared.SalonClock;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;

/** The server the browser tests run against, started as they start it. */
class E2eServerTest {

	static ConfigurableApplicationContext app;

	@BeforeAll
	static void start() {
		// As if .env or the machine pointed at the real database: the e2e server must not care.
		app = E2eServer.start("--server.port=0", "--spring.datasource.url=jdbc:postgresql://real-database.invalid/postgres",
				"--spring.datasource.username=real");
	}

	@AfterAll
	static void stop() {
		if (app != null) {
			app.close();
		}
	}

	@Test
	void usesOnlyTheEmbeddedDatabaseWhateverTheEnvironmentSays() {
		HikariDataSource database = app.getBean(HikariDataSource.class);

		assertThat(database.getJdbcUrl()).startsWith("jdbc:postgresql://localhost:").contains("/queue_test_");
		assertThat(database.getUsername()).isEqualTo("postgres");
	}

	@Test
	void hasGlowSalonToBookAgainst() {
		assertThat(app.getBean(SalonDirectory.class).bySlug("glow").name()).isEqualTo("Glow Salon");
	}

	@Test
	void runsTheRealAppWithNoneOfTheTestsStandIns() {
		// Test configurations sit on the same classpath, where the app's component scan sees them.
		assertThat(app.getBeanNamesForAnnotation(TestConfiguration.class)).isEmpty();
		assertThat(app.getBeansOfType(SalonClock.class)).hasSize(1);
		assertThat(app.getBeansOfType(StaffCalendar.class)).hasSize(1);
		assertThat(app.getBean(SalonClock.class).now(UUID.randomUUID()))
			.isBetween(Instant.now().minus(Duration.ofMinutes(1)), Instant.now().plus(Duration.ofMinutes(1)));
	}

	/** Gradle kills the server without warning on Windows, so its own shutdown hook can't be trusted. */
	@Test
	void itsDatabaseStopsWhenTheServerIsKilled() throws Exception {
		Process server = sleepingJvm();
		Process database = sleepingJvm();
		List<ProcessHandle> before = jvmsBelowThisOne();
		StopWithServer.watch(server.toHandle(), database.toHandle());

		// Not below us in the process tree: Gradle kills that whole tree.
		assertThat(jvmsBelowThisOne()).isEqualTo(before);
		assertThat(database.waitFor(2, TimeUnit.SECONDS)).isFalse();
		server.destroyForcibly();

		assertThat(database.waitFor(20, TimeUnit.SECONDS)).isTrue();
	}

	@Test
	void findsTheProcessOfItsDatabase() {
		ProcessHandle database = E2eServer.databaseProcess(app);

		assertThat(database.isAlive()).isTrue();
		assertThat(database.info().command().orElseThrow()).contains("postgres");
	}

	private static List<ProcessHandle> jvmsBelowThisOne() {
		return ProcessHandle.current()
			.descendants()
			.filter(process -> process.info().command().map(Path::of).filter(c -> c.getFileName().toString().startsWith("java")).isPresent())
			.sorted()
			.toList();
	}

	private static Process sleepingJvm() throws IOException {
		return new ProcessBuilder(StopWithServer.JAVA, "-cp", System.getProperty("java.class.path"),
				SleepingJvm.class.getName())
			.start();
	}

	static class SleepingJvm {

		public static void main(String[] args) throws InterruptedException {
			Thread.sleep(Duration.ofMinutes(1));
		}
	}

	@Test
	void letsTheLocalWebBuildCallItAndLeavesRoomForRepeatedRuns() {
		assertThat(app.getEnvironment().getActiveProfiles()).containsExactly("e2e");
		assertThat(app.getEnvironment().getProperty("queue.web.origins")).isEqualTo("http://localhost:8081");
		assertThat(app.getEnvironment().getProperty("queue.limits.bookings-per-hour", Integer.class)).isEqualTo(1000);
	}
}
