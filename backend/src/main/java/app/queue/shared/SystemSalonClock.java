package app.queue.shared;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Real time, the same for every salon. */
@Component
class SystemSalonClock implements SalonClock {

	private final Clock clock = Clock.systemUTC();

	@Override
	public Instant now(UUID orgId) {
		return clock.instant();
	}
}
