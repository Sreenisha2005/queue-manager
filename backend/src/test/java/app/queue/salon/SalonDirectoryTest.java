package app.queue.salon;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.SUNDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import app.queue.shared.TimeRange;
import app.queue.support.Fixtures;
import app.queue.support.Fixtures.SalonIds;
import app.queue.support.IntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class SalonDirectoryTest {

	private static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");
	private static final ZoneId LONDON = ZoneId.of("Europe/London");
	/** A Monday. */
	private static final LocalDate MONDAY_11_JAN = LocalDate.of(2027, 1, 11);

	@Autowired
	SalonDirectory directory;

	@Autowired
	Fixtures fixtures;

	SalonIds salon;

	@BeforeEach
	void newSalon() {
		salon = fixtures.salon();
	}

	// --- Working times ---

	@Test
	void workingTimeIsWhereShiftAndOpeningHoursOverlap() {
		fixtures.opens(salon, MONDAY, "10:00", "20:00");
		fixtures.shift(salon.orgId(), salon.staffA(), MONDAY, "09:00", "17:00");

		assertThat(directory.workingTimes(salon.orgId(), salon.staffA(), MONDAY_11_JAN))
			.containsExactly(kolkata(MONDAY_11_JAN, "10:00", "17:00"));
	}

	@Test
	void dayOffGivesNoWorkingTime() {
		fixtures.opensEveryDay(salon, "10:00", "20:00");
		fixtures.shift(salon.orgId(), salon.staffA(), MONDAY, "10:00", "20:00");

		assertThat(directory.workingTimes(salon.orgId(), salon.staffA(), MONDAY_11_JAN.plusDays(1))).isEmpty();
	}

	@Test
	void closedDayGivesNoWorkingTime() {
		fixtures.opens(salon, SUNDAY, "10:00", "20:00");
		fixtures.shift(salon.orgId(), salon.staffA(), MONDAY, "10:00", "20:00");

		assertThat(directory.workingTimes(salon.orgId(), salon.staffA(), MONDAY_11_JAN)).isEmpty();
	}

	@Test
	void shiftAndHoursThatOnlyTouchGiveNoWorkingTime() {
		fixtures.opens(salon, MONDAY, "14:00", "20:00");
		fixtures.shift(salon.orgId(), salon.staffA(), MONDAY, "09:00", "14:00");

		assertThat(directory.workingTimes(salon.orgId(), salon.staffA(), MONDAY_11_JAN)).isEmpty();
	}

	@Test
	void splitShiftAndSplitHoursGiveEachOverlapEarliestFirst() {
		fixtures.opens(salon, MONDAY, "15:00", "20:00");
		fixtures.opens(salon, MONDAY, "09:00", "13:00");
		fixtures.shift(salon.orgId(), salon.staffA(), MONDAY, "16:00", "21:00");
		fixtures.shift(salon.orgId(), salon.staffA(), MONDAY, "10:00", "14:00");

		assertThat(directory.workingTimes(salon.orgId(), salon.staffA(), MONDAY_11_JAN)).containsExactly(
				kolkata(MONDAY_11_JAN, "10:00", "13:00"), kolkata(MONDAY_11_JAN, "16:00", "20:00"));
	}

	@Test
	void anotherStylistsShiftDoesNotCount() {
		fixtures.opens(salon, MONDAY, "10:00", "20:00");
		fixtures.shift(salon.orgId(), salon.staffB(), MONDAY, "10:00", "20:00");

		assertThat(directory.workingTimes(salon.orgId(), salon.staffA(), MONDAY_11_JAN)).isEmpty();
	}

	@Test
	void londonShiftStaysAtNineLocalOnClockChangeDay() {
		SalonIds london = fixtures.salon(LONDON);
		fixtures.opensEveryDay(london, "09:00", "18:00");
		fixtures.shift(london.orgId(), london.staffA(), SATURDAY, "09:00", "17:00");
		fixtures.shift(london.orgId(), london.staffA(), SUNDAY, "09:00", "17:00");

		// Clocks go forward at 01:00 UTC on Sunday 28 March 2027.
		assertThat(directory.workingTimes(london.orgId(), london.staffA(), LocalDate.of(2027, 3, 27)))
			.containsExactly(new TimeRange(Instant.parse("2027-03-27T09:00:00Z"), Instant.parse("2027-03-27T17:00:00Z")));
		assertThat(directory.workingTimes(london.orgId(), london.staffA(), LocalDate.of(2027, 3, 28)))
			.containsExactly(new TimeRange(Instant.parse("2027-03-28T08:00:00Z"), Instant.parse("2027-03-28T16:00:00Z")));
		// And back at 01:00 UTC on Sunday 31 October 2027.
		assertThat(directory.workingTimes(london.orgId(), london.staffA(), LocalDate.of(2027, 10, 31)))
			.containsExactly(new TimeRange(Instant.parse("2027-10-31T09:00:00Z"), Instant.parse("2027-10-31T17:00:00Z")));
	}

	@Test
	void inactiveStylistHasNoWorkingTime() {
		fixtures.opens(salon, MONDAY, "10:00", "20:00");
		fixtures.shift(salon.orgId(), salon.staffA(), MONDAY, "10:00", "20:00");
		fixtures.deactivateStaff(salon.staffA());

		assertThat(directory.workingTimes(salon.orgId(), salon.staffA(), MONDAY_11_JAN)).isEmpty();
	}

	@Test
	void unknownStylistIsNotFound() {
		assertNotFound(() -> directory.workingTimes(salon.orgId(), UUID.randomUUID(), MONDAY_11_JAN));
	}

	// --- Staff ---

	@Test
	void inactiveStaffAreNotOffered() {
		UUID haircut = fixtures.service(salon.orgId(), "Haircut", 45, 0, 60000);
		fixtures.canDo(salon.orgId(), salon.staffA(), haircut);
		fixtures.canDo(salon.orgId(), salon.staffB(), haircut);
		fixtures.deactivateStaff(salon.staffA());

		assertThat(directory.qualifiedStaff(salon.orgId(), haircut))
			.containsExactly(new StaffMember(salon.staffB(), "Stylist B"));
	}

	@Test
	void qualifiedStaffAreOnlyThoseWithTheSkillByName() {
		UUID haircut = fixtures.service(salon.orgId(), "Haircut", 45, 0, 60000);
		UUID zara = fixtures.staff(salon, "Zara");
		UUID anil = fixtures.staff(salon, "Anil");
		fixtures.canDo(salon.orgId(), zara, haircut);
		fixtures.canDo(salon.orgId(), anil, haircut);

		assertThat(directory.qualifiedStaff(salon.orgId(), haircut))
			.containsExactly(new StaffMember(anil, "Anil"), new StaffMember(zara, "Zara"));
	}

	@Test
	void nobodyQualifiedGivesAnEmptyList() {
		UUID haircut = fixtures.service(salon.orgId(), "Haircut", 45, 0, 60000);

		assertThat(directory.qualifiedStaff(salon.orgId(), haircut)).isEmpty();
	}

	// --- Services ---

	@Test
	void servicesAreListedByNameWithTheirDetails() {
		UUID trim = fixtures.service(salon.orgId(), "Beard trim", 20, 5, 30000);
		UUID cut = fixtures.service(salon.orgId(), "Haircut", 45, 0, 60000);

		assertThat(directory.services(salon.orgId())).containsExactly(
				new ServiceOffering(trim, "Beard trim", Duration.ofMinutes(20), Duration.ofMinutes(5), 30000),
				new ServiceOffering(cut, "Haircut", Duration.ofMinutes(45), Duration.ZERO, 60000));
		assertThat(directory.service(salon.orgId(), trim))
			.isEqualTo(new ServiceOffering(trim, "Beard trim", Duration.ofMinutes(20), Duration.ofMinutes(5), 30000));
	}

	@Test
	void withdrawnServiceIsNeitherListedNorFound() {
		UUID cut = fixtures.service(salon.orgId(), "Haircut", 45, 0, 60000);
		fixtures.deactivateService(cut);

		assertThat(directory.services(salon.orgId())).isEmpty();
		assertNotFound(() -> directory.service(salon.orgId(), cut));
		assertNotFound(() -> directory.qualifiedStaff(salon.orgId(), cut));
	}

	@Test
	void unknownServiceIsNotFound() {
		assertNotFound(() -> directory.service(salon.orgId(), UUID.randomUUID()));
		assertNotFound(() -> directory.qualifiedStaff(salon.orgId(), UUID.randomUUID()));
	}

	// --- The salon itself ---

	@Test
	void salonIsFoundBySlugAndByOrg() {
		Salon expected = new Salon(salon.orgId(), salon.branchId(), fixtures.slug(salon), "Test Salon", KOLKATA, "INR");

		assertThat(directory.bySlug(fixtures.slug(salon))).isEqualTo(expected);
		assertThat(directory.byOrg(salon.orgId())).isEqualTo(expected);
	}

	@Test
	void unknownSalonIsNotFound() {
		assertNotFound(() -> directory.bySlug("no-such-salon"));
		assertNotFound(() -> directory.byOrg(UUID.randomUUID()));
	}

	// --- Another salon's data ---

	@Test
	@Tag("access")
	void anotherSalonsServiceIsNotFound() {
		SalonIds other = fixtures.salon();
		UUID theirs = fixtures.service(other.orgId(), "Haircut", 45, 0, 60000);
		fixtures.canDo(other.orgId(), other.staffA(), theirs);

		assertNotFound(() -> directory.service(salon.orgId(), theirs));
		assertNotFound(() -> directory.qualifiedStaff(salon.orgId(), theirs));
		assertThat(directory.services(salon.orgId())).isEmpty();
	}

	@Test
	@Tag("access")
	void anotherSalonsStylistIsNotFound() {
		SalonIds other = fixtures.salon();
		fixtures.opensEveryDay(other, "10:00", "20:00");
		fixtures.shift(other.orgId(), other.staffA(), MONDAY, "10:00", "20:00");

		assertNotFound(() -> directory.workingTimes(salon.orgId(), other.staffA(), MONDAY_11_JAN));
	}

	@Test
	@Tag("access")
	void anotherSalonsHoursDoNotCount() {
		SalonIds other = fixtures.salon();
		fixtures.opensEveryDay(other, "10:00", "20:00");
		fixtures.shift(salon.orgId(), salon.staffA(), MONDAY, "10:00", "20:00");

		assertThat(directory.workingTimes(salon.orgId(), salon.staffA(), MONDAY_11_JAN)).isEmpty();
	}

	private static TimeRange kolkata(LocalDate day, String from, String to) {
		return new TimeRange(ZonedDateTime.of(day, LocalTime.parse(from), KOLKATA).toInstant(),
				ZonedDateTime.of(day, LocalTime.parse(to), KOLKATA).toInstant());
	}

	private static void assertNotFound(ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
	}
}
