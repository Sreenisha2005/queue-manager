package app.queue.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class EmbeddedDatabaseTest {

	@Autowired
	JdbcClient jdbc;

	@Test
	void storesTextAsUtf8LikeSupabase() {
		assertThat(jdbc.sql("SHOW server_encoding").query(String.class).single()).isEqualTo("UTF8");
		assertThat(jdbc.sql("SELECT ?::text").param("Zoë 名前 💇").query(String.class).single()).isEqualTo("Zoë 名前 💇");
	}

	@Test
	void eachTestClassGetsItsOwnDatabaseCopiedFromTheTemplate() {
		assertThat(jdbc.sql("SELECT current_database()").query(String.class).single()).startsWith("queue_test_");
	}

	@Test
	void runsOnTheSameMajorVersionAsSupabase() {
		assertThat(jdbc.sql("SHOW server_version").query(String.class).single()).startsWith("17.");
	}

	@Test
	void connectionsLookInQueueThenExtensions() {
		assertThat(jdbc.sql("SHOW search_path").query(String.class).single()).isEqualTo("queue, extensions");
		// btree_gist lives in extensions, as on Supabase, and is found through the search path.
		assertThat(jdbc.sql("SELECT extnamespace::regnamespace::text FROM pg_extension WHERE extname = 'btree_gist'")
			.query(String.class)
			.single()).isEqualTo("extensions");
	}

	@Test
	void clockStartsAtTheDefaultTime(@Autowired TestClock clock) {
		assertThat(clock.now(null)).isEqualTo(TestClock.DEFAULT);
		clock.set(TestClock.DEFAULT.plusSeconds(3600));
	}

	@Test
	void clockIsResetBeforeEachTest(@Autowired TestClock clock) {
		assertThat(clock.now(null)).isEqualTo(TestClock.DEFAULT);
		clock.set(TestClock.DEFAULT.plusSeconds(7200));
	}
}
