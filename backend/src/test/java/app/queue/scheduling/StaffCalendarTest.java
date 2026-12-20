package app.queue.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import app.queue.shared.TimeRange;
import app.queue.support.Fixtures;
import app.queue.support.Fixtures.SalonIds;
import app.queue.support.IntegrationTest;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class StaffCalendarTest {

	private static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");
	private static final LocalDate DAY = LocalDate.of(2027, 1, 11);

	@Autowired
	StaffCalendar calendar;

	@Autowired
	Fixtures fixtures;

	@Autowired
	JdbcClient jdbc;

	SalonIds salon;

	@BeforeEach
	void newSalon() {
		salon = fixtures.salon();
	}

	@Test
	void backToBackReservationsAreAllowed() {
		reserve(salon.staffA(), range("14:00", "15:00"));
		reserve(salon.staffA(), range("15:00", "15:45"));

		assertThat(reserved(salon.staffA())).containsExactly(range("14:00", "15:00"), range("15:00", "15:45"));
	}

	@Test
	void overlappingReservationIsRefused() {
		reserve(salon.staffA(), range("14:00", "15:00"));

		assertThatThrownBy(() -> reserve(salon.staffA(), range("14:59", "15:45")))
			.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.SLOT_TAKEN));
		assertThat(reserved(salon.staffA())).containsExactly(range("14:00", "15:00"));
	}

	@Test
	void sameTimeDifferentStylistIsAllowed() {
		reserve(salon.staffA(), range("14:00", "15:00"));
		reserve(salon.staffB(), range("14:00", "15:00"));

		assertThat(reserved(salon.staffB())).containsExactly(range("14:00", "15:00"));
	}

	@Test
	void releasedTimeCanBeReservedAgain() {
		UUID block = reserve(salon.staffA(), range("14:00", "15:00"));
		calendar.release(salon.orgId(), block);

		reserve(salon.staffA(), range("14:00", "15:00"));

		assertThat(reserved(salon.staffA())).containsExactly(range("14:00", "15:00"));
	}

	@Test
	void releasingTwiceOrAnotherSalonsBlockIsNotFound() {
		UUID block = reserve(salon.staffA(), range("14:00", "15:00"));
		SalonIds other = fixtures.salon();

		assertNotFound(() -> calendar.release(other.orgId(), block));
		calendar.release(salon.orgId(), block);
		assertNotFound(() -> calendar.release(salon.orgId(), block));
	}

	@Test
	void movingOntoFreeTimeMovesTheBlock() {
		UUID block = reserve(salon.staffA(), range("14:00", "15:00"));

		calendar.move(salon.orgId(), block, salon.staffB(), range("16:00", "17:00"));

		assertThat(reserved(salon.staffA())).isEmpty();
		assertThat(reserved(salon.staffB())).containsExactly(range("16:00", "17:00"));
	}

	@Test
	void movingOntoTakenTimeFailsAndKeepsOriginal() {
		UUID block = reserve(salon.staffA(), range("14:00", "15:00"));
		reserve(salon.staffB(), range("15:00", "16:00"));

		assertThatThrownBy(() -> calendar.move(salon.orgId(), block, salon.staffB(), range("15:05", "16:05")))
			.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.SLOT_TAKEN));

		assertThat(reserved(salon.staffA())).containsExactly(range("14:00", "15:00"));
		assertThat(reserved(salon.staffB())).containsExactly(range("15:00", "16:00"));
	}

	@Test
	void movingToAnotherSalonsStylistIsNotFound() {
		UUID block = reserve(salon.staffA(), range("14:00", "15:00"));
		SalonIds other = fixtures.salon();

		assertNotFound(() -> calendar.move(salon.orgId(), block, other.staffA(), range("14:00", "15:00")));
		assertNotFound(() -> calendar.move(other.orgId(), block, other.staffA(), range("14:00", "15:00")));
		assertThat(reserved(salon.staffA())).containsExactly(range("14:00", "15:00"));
	}

	@Test
	void cannotReserveAnotherSalonsStylist() {
		SalonIds other = fixtures.salon();

		assertNotFound(() -> reserve(other.staffA(), range("14:00", "15:00")));

		assertThat(jdbc.sql("SELECT count(*) FROM time_block WHERE staff_id = ?")
			.param(other.staffA())
			.query(Long.class)
			.single()).isZero();
	}

	@Test
	void anAppointmentBlockNeedsAnAppointmentAndOnlyItHasOne() {
		assertThatThrownBy(() -> calendar.reserve(salon.orgId(), salon.staffA(), range("14:00", "15:00"), BlockKind.APPOINTMENT, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> calendar.reserve(salon.orgId(), salon.staffA(), range("14:00", "15:00"), BlockKind.BREAK, UUID.randomUUID()))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void reservedReturnsOnlyTheWindowSorted() {
		reserve(salon.staffA(), range("16:00", "17:00"));
		reserve(salon.staffA(), range("09:00", "10:00")); // ends where the window starts
		reserve(salon.staffA(), range("12:00", "12:30"));
		reserve(salon.staffA(), range("09:30", "10:30", 1)); // next day
		reserve(salon.staffA(), range("18:00", "19:00")); // starts where the window ends
		UUID released = reserve(salon.staffA(), range("13:00", "13:30"));
		calendar.release(salon.orgId(), released);
		reserve(salon.staffB(), range("12:00", "12:30"));
		UUID unknown = UUID.randomUUID();

		Map<UUID, List<TimeRange>> reserved = calendar.reserved(salon.orgId(), List.of(salon.staffA(), unknown), range("10:00", "18:00"));

		assertThat(reserved).containsOnlyKeys(salon.staffA(), unknown);
		assertThat(reserved.get(salon.staffA())).containsExactly(range("12:00", "12:30"), range("16:00", "17:00"));
		assertThat(reserved.get(unknown)).isEmpty();
	}

	@Test
	void reservedNeverShowsAnotherSalonsTime() {
		reserve(salon.staffA(), range("12:00", "12:30"));
		SalonIds other = fixtures.salon();

		assertThat(calendar.reserved(other.orgId(), List.of(salon.staffA()), range("10:00", "18:00")).get(salon.staffA())).isEmpty();
	}

	// --- helpers

	private UUID reserve(UUID staffId, TimeRange during) {
		return reserve(salon.orgId(), staffId, during);
	}

	private UUID reserve(UUID orgId, UUID staffId, TimeRange during) {
		return calendar.reserve(orgId, staffId, during, BlockKind.BREAK, null);
	}

	private List<TimeRange> reserved(UUID staffId) {
		return calendar.reserved(salon.orgId(), List.of(staffId), range("00:00", "23:59")).get(staffId);
	}

	private static void assertNotFound(Runnable action) {
		assertThatThrownBy(action::run)
			.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
	}

	/** A range on 11 January 2027 in Kolkata, given as local times. */
	static TimeRange range(String from, String to) {
		return range(from, to, 0);
	}

	static TimeRange range(String from, String to, int daysLater) {
		LocalDate day = DAY.plusDays(daysLater);
		return new TimeRange(ZonedDateTime.of(day, LocalTime.parse(from), KOLKATA).toInstant(),
				ZonedDateTime.of(day, LocalTime.parse(to), KOLKATA).toInstant());
	}
}
