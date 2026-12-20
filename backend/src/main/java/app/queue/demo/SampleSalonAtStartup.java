package app.queue.demo;

import app.queue.salon.SalonDirectory;
import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * In the {@code dev} profile only: makes sure the sample salon exists at startup, so a developer
 * always has Glow Salon to book against. Never runs in production.
 */
@Component
@Profile("dev")
class SampleSalonAtStartup implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(SampleSalonAtStartup.class);

	private final SampleSalon sampleSalon;
	private final SalonDirectory directory;
	private final String slug;

	SampleSalonAtStartup(SampleSalon sampleSalon, SalonDirectory directory,
			@Value("${queue.sample-salon.slug}") String slug) {
		this.sampleSalon = sampleSalon;
		this.directory = directory;
		this.slug = slug;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (exists()) {
			return;
		}
		sampleSalon.create(slug);
		log.info("Created the sample salon at /s/{}", slug);
	}

	private boolean exists() {
		try {
			directory.bySlug(slug);
			return true;
		}
		catch (BusinessException e) {
			if (e.code() != ErrorCode.NOT_FOUND) {
				throw e;
			}
			return false;
		}
	}
}
