package app.queue.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import app.queue.shared.TimeRange;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Pure slot maths: no database, no clock. Times are local to the zone under test. */
class SlotCalculatorTest {

	private static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");
	private static final ZoneId KATHMANDU = ZoneId.of("Asia/Kathmandu");
	private static final ZoneId LONDON = ZoneId.of("Europe/London");
	private static final LocalDate DAY = LocalDate.of(2027, 1, 11);

	private static final Instant WIDE_OPEN_FROM = at("00:00").minus(Duration.ofDays(1));
	private static final Instant WIDE_OPEN_TO = at("00:00").plus(Duration.ofDays(2));

	@Test
	void emptyDayOffersEveryQuarterHour() {
		List<Instant> slots = SlotCalculator.slots(List.of(range("10:00", "12:00")), List.of(), minutes(45), KOLKATA,
				WIDE_OPEN_FROM, WIDE_OPEN_TO);

		assertThat(slots).containsExactly(at("10:00"), at("10:15"), at("10:30"), at("10:45"), at("11:00"), at("11:15"));
	}

	@Test
	void lastSlotMayFinishExactlyAtClosing() {
		List<Instant> slots = SlotCalculator.slots(List.of(range("10:00", "12:00")), List.of(), minutes(45), KOLKATA,
				WIDE_OPEN_FROM, WIDE_OPEN_TO);

		assertThat(slots).last().isEqualTo(at("11:15"));
	}

	@Test
	void bufferMustAlsoFitBeforeClosing() {
		List<Instant> slots = SlotCalculator.slots(List.of(range("10:00", "12:00")), List.of(), minutes(45 + 10),
				KOLKATA, WIDE_OPEN_FROM, WIDE_OPEN_TO);

		assertThat(slots).last().isEqualTo(at("11:00"));
	}

	@Test
	void slotsSkipReservedTime() {
		List<Instant> slots = SlotCalculator.slots(List.of(range("10:00", "12:00")), List.of(range("10:30", "11:00")),
				minutes(30), KOLKATA, WIDE_OPEN_FROM, WIDE_OPEN_TO);

		assertThat(slots).containsExactly(at("10:00"), at("11:00"), at("11:15"), at("11:30"));
	}

	@Test
	void reservationEndingOffGridStartsAtNextQuarter() {
		List<Instant> slots = SlotCalculator.slots(List.of(range("10:00", "12:00")), List.of(range("10:00", "10:50")),
				minutes(30), KOLKATA, WIDE_OPEN_FROM, WIDE_OPEN_TO);

		assertThat(slots).first().isEqualTo(at("11:00"));
	}

	@Test
	void slotsStayInsideTheBookingWindow() {
		// Earliest 10:20 (not on the grid) and latest 11:00: a start may be exactly the latest.
		List<Instant> slots = SlotCalculator.slots(List.of(range("10:00", "12:00")), List.of(), minutes(30), KOLKATA,
				at("10:20"), at("11:00"));

		assertThat(slots).containsExactly(at("10:30"), at("10:45"), at("11:00"));
	}

	@Test
	void workingTimeStartingOffGridStartsAtNextQuarter() {
		List<Instant> slots = SlotCalculator.slots(List.of(range("10:05", "11:00")), List.of(), minutes(30), KOLKATA,
				WIDE_OPEN_FROM, WIDE_OPEN_TO);

		assertThat(slots).containsExactly(at("10:15"), at("10:30"));
	}

	@Test
	void splitWorkingTimesEachOfferTheirOwnSlots() {
		// A service may not run across the gap between two working stretches.
		List<Instant> slots = SlotCalculator.slots(List.of(range("10:00", "11:00"), range("11:30", "12:15")), List.of(),
				minutes(45), KOLKATA, WIDE_OPEN_FROM, WIDE_OPEN_TO);

		assertThat(slots).containsExactly(at("10:00"), at("10:15"), at("11:30"));
	}

	@Test
	void serviceMayStartWhenAReservationEnds() {
		List<Instant> slots = SlotCalculator.slots(List.of(range("10:00", "11:30")), List.of(range("10:00", "10:45")),
				minutes(45), KOLKATA, WIDE_OPEN_FROM, WIDE_OPEN_TO);

		assertThat(slots).containsExactly(at("10:45"));
	}

	@Test
	void gridIsTheSalonsLocalQuarterHour() {
		// Kathmandu is UTC+05:45: local 10:00 is 04:15 UTC. Slots follow the salon's wall clock.
		List<Instant> slots = SlotCalculator.slots(List.of(range(KATHMANDU, "09:50", "10:45")), List.of(), minutes(30),
				KATHMANDU, WIDE_OPEN_FROM, WIDE_OPEN_TO);

		assertThat(slots).containsExactly(local(KATHMANDU, DAY, "10:00"), local(KATHMANDU, DAY, "10:15"));
	}

	@Test
	void clockChangeDayKeepsTheLocalGrid() {
		// London springs forward at 01:00 UTC on 28 March 2027: 01:00 local becomes 02:00.
		LocalDate change = LocalDate.of(2027, 3, 28);
		TimeRange night = new TimeRange(local(LONDON, change, "00:30"), local(LONDON, change, "03:00"));

		List<Instant> slots = SlotCalculator.slots(List.of(night), List.of(), minutes(30), LONDON,
				night.start().minus(Duration.ofDays(1)), night.end());

		assertThat(slots).hasSize(5)
			.startsWith(local(LONDON, change, "00:30"), local(LONDON, change, "00:45"), local(LONDON, change, "02:00"))
			.endsWith(local(LONDON, change, "02:30"))
			.allSatisfy(start -> assertThat(start.atZone(LONDON).getMinute() % 15).isZero());
	}

	@Test
	void noWorkingTimeMeansNoSlots() {
		assertThat(SlotCalculator.slots(List.of(), List.of(), minutes(30), KOLKATA, WIDE_OPEN_FROM, WIDE_OPEN_TO))
			.isEmpty();
	}

	private static Duration minutes(int minutes) {
		return Duration.ofMinutes(minutes);
	}

	private static Instant at(String time) {
		return local(KOLKATA, DAY, time);
	}

	private static TimeRange range(String from, String to) {
		return new TimeRange(at(from), at(to));
	}

	private static TimeRange range(ZoneId zone, String from, String to) {
		return new TimeRange(local(zone, DAY, from), local(zone, DAY, to));
	}

	private static Instant local(ZoneId zone, LocalDate day, String time) {
		return ZonedDateTime.of(LocalDateTime.of(day, LocalTime.parse(time)), zone).toInstant();
	}
}
