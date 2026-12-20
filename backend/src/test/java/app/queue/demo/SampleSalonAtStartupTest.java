package app.queue.demo;

import static org.assertj.core.api.Assertions.assertThat;

import app.queue.salon.SalonDirectory;
import app.queue.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

@IntegrationTest
@ActiveProfiles("dev")
class SampleSalonAtStartupTest {

	@Autowired
	SalonDirectory directory;

	@Autowired
	SampleSalonAtStartup atStartup;

	@Autowired
	JdbcClient jdbc;

	@Test
	void devProfileStartsWithGlowSalon() {
		assertThat(directory.bySlug("glow").name()).isEqualTo("Glow Salon");
	}

	@Test
	void restartingKeepsTheOneGlowSalon() throws Exception {
		atStartup.run(new DefaultApplicationArguments());

		assertThat(jdbc.sql("SELECT count(*) FROM organization WHERE slug = 'glow'").query(Long.class).single())
			.isEqualTo(1);
	}
}
