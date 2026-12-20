package app.queue.shared;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Counts attempts per action and client in fixed windows, in memory. Enough for the single
 * server the design runs on; a second server would need a shared counter.
 *
 * <p>Measures real time, not {@link SalonClock}: a demo salon's clock can jump ahead, and that
 * must not reset anyone's limit.
 */
@Component
public class RateLimiter {

	/** How often finished windows are swept out, so the map can't grow without bound. */
	private static final Duration SWEEP_EVERY = Duration.ofMinutes(1);

	private record Window(Instant ends, int attempts) {
	}

	private final InstantSource time;

	private final Map<String, Window> windows = new ConcurrentHashMap<>();

	private volatile Instant nextSweep;

	public RateLimiter() {
		this(InstantSource.system());
	}

	RateLimiter(InstantSource time) {
		this.time = time;
		this.nextSweep = time.instant().plus(SWEEP_EVERY);
	}

	/**
	 * Counts one attempt, and refuses it once the client has made {@code max} attempts in the
	 * current window.
	 *
	 * @param clientKey who is asking, for example an IP address with an email; kept only in memory
	 *        and never put in the error
	 * @throws BusinessException with {@link ErrorCode#RATE_LIMITED}
	 */
	public void check(String action, String clientKey, int max, Duration window) {
		Objects.requireNonNull(action);
		Objects.requireNonNull(clientKey);
		Instant now = time.instant();
		sweepIfDue(now);
		Window counted = windows.compute(action + '\u0000' + clientKey, (key, current) -> {
			if (current == null || !now.isBefore(current.ends())) {
				return new Window(now.plus(window), 1);
			}
			return new Window(current.ends(), current.attempts() + 1);
		});
		if (counted.attempts() > max) {
			throw new BusinessException(ErrorCode.RATE_LIMITED, "Too many attempts. Please wait a few minutes.");
		}
	}

	/** For tests: how many clients are being counted right now. */
	int trackedClients() {
		return windows.size();
	}

	private void sweepIfDue(Instant now) {
		if (now.isBefore(nextSweep)) {
			return;
		}
		nextSweep = now.plus(SWEEP_EVERY);
		windows.values().removeIf(w -> !now.isBefore(w.ends()));
	}
}
