package app.queue.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class TimeRangeTest {

	private static TimeRange range(String start, String end) {
		return new TimeRange(Instant.parse("2027-01-11T" + start + ":00Z"), Instant.parse("2027-01-11T" + end + ":00Z"));
	}

	@Test
	void touchingRangesDoNotOverlap() {
		assertThat(range("14:00", "15:00").overlaps(range("15:00", "15:45"))).isFalse();
		assertThat(range("15:00", "15:45").overlaps(range("14:00", "15:00"))).isFalse();
	}

	@Test
	void partlyCoveredRangesOverlap() {
		assertThat(range("14:00", "15:00").overlaps(range("14:59", "15:45"))).isTrue();
		assertThat(range("14:59", "15:45").overlaps(range("14:00", "15:00"))).isTrue();
	}

	@Test
	void emptyOrBackwardsRangeIsRefused() {
		assertThatIllegalArgumentException().isThrownBy(() -> range("14:00", "14:00"));
		assertThatIllegalArgumentException().isThrownBy(() -> range("15:00", "14:00"));
		assertThatIllegalArgumentException().isThrownBy(() -> new TimeRange(null, Instant.EPOCH));
	}

	@Test
	void containsIncludesTheStartAndExcludesTheEnd() {
		TimeRange shift = range("09:00", "17:00");

		assertThat(shift.contains(range("09:00", "10:00"))).isTrue();
		assertThat(shift.contains(range("16:00", "17:00"))).isTrue();
		assertThat(shift.contains(range("16:30", "17:15"))).isFalse();
		assertThat(shift.contains(range("08:45", "09:30"))).isFalse();
	}

	@Test
	void lengthIsTheTimeBetweenStartAndEnd() {
		assertThat(range("14:00", "15:45").length()).isEqualTo(Duration.ofMinutes(105));
	}
}
