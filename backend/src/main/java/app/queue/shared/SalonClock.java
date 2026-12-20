package app.queue.shared;

import java.time.Instant;
import java.util.UUID;

/**
 * The only way business code asks what time it is. Each salon may run on its own time
 * (demo salons do), and tests set it by hand.
 */
public interface SalonClock {

	Instant now(UUID orgId);
}
