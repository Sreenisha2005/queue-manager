package app.queue.shared;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

	private static final Duration FIVE_MINUTES = Duration.ofMinutes(5);

	private final MovableTime time = new MovableTime();

	private final RateLimiter limiter = new RateLimiter(time);

	@Test
	void allowsUpToTheLimitThenRecoversAfterTheWindow() {
		for (int i = 0; i < 10; i++) {
			assertThatCode(() -> limiter.check("sign-in", "client", 10, FIVE_MINUTES)).doesNotThrowAnyException();
		}
		assertRateLimited(() -> limiter.check("sign-in", "client", 10, FIVE_MINUTES));

		time.advance(FIVE_MINUTES.minusSeconds(1));
		assertRateLimited(() -> limiter.check("sign-in", "client", 10, FIVE_MINUTES));

		time.advance(Duration.ofSeconds(1));
		assertThatCode(() -> limiter.check("sign-in", "client", 10, FIVE_MINUTES)).doesNotThrowAnyException();
	}

	@Test
	void countsClientsSeparately() {
		for (int i = 0; i < 3; i++) {
			limiter.check("sign-in", "first", 3, FIVE_MINUTES);
		}
		assertRateLimited(() -> limiter.check("sign-in", "first", 3, FIVE_MINUTES));

		assertThatCode(() -> limiter.check("sign-in", "second", 3, FIVE_MINUTES)).doesNotThrowAnyException();
		assertThatCode(() -> limiter.check("booking", "first", 3, FIVE_MINUTES)).doesNotThrowAnyException();
	}

	@Test
	void forgetsClientsWhoseWindowHasEnded() {
		for (int i = 0; i < 100; i++) {
			limiter.check("sign-in", "client-" + i, 10, FIVE_MINUTES);
		}
		assertThat(limiter.trackedClients()).isEqualTo(100);

		time.advance(FIVE_MINUTES.plusMinutes(1));
		limiter.check("sign-in", "late", 10, FIVE_MINUTES);

		assertThat(limiter.trackedClients()).isEqualTo(1);
	}

	@Test
	void theClientKeyNeverAppearsInTheMessage() {
		limiter.check("sign-in", "203.0.113.9 priya@example.com", 1, FIVE_MINUTES);
		assertThatThrownBy(() -> limiter.check("sign-in", "203.0.113.9 priya@example.com", 1, FIVE_MINUTES))
			.hasMessageNotContaining("priya")
			.hasMessageNotContaining("203.0.113.9");
	}

	private static void assertRateLimited(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.code()).isEqualTo(ErrorCode.RATE_LIMITED));
	}

	private static final class MovableTime implements InstantSource {

		private Instant now = Instant.parse("2027-01-11T10:00:00Z");

		@Override
		public Instant instant() {
			return now;
		}

		void advance(Duration duration) {
			now = now.plus(duration);
		}
	}
}
