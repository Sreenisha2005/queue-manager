package app.queue.bookings;

import static app.queue.bookings.Glow.MONDAY;
import static app.queue.bookings.Glow.at;
import static app.queue.bookings.Glow.on;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.queue.demo.SampleSalon;
import app.queue.scheduling.BlockKind;
import app.queue.scheduling.StaffCalendar;
import app.queue.shared.Actor;
import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import app.queue.shared.TimeRange;
import app.queue.support.IntegrationTest;
import app.queue.support.TestClock;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The booking rules of design section 4.2. The clock reads Monday 10:00 in Kolkata unless a test sets it. */
@IntegrationTest
class BookingRulesTest {

	private static final String EMAIL = "asha@example.com";
	private static final String PHONE = "+91 98765 43210";

	@Autowired
	Bookings bookings;

	@Autowired
	SampleSalon sampleSalon;

	@Autowired
	StaffCalendar calendar;

	@Autowired
	TestClock clock;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	PlatformTransactionManager transactionManager;

	Glow glow;

	@BeforeEach
	void newSalon() {
		glow = Glow.create(sampleSalon, jdbc);
	}

	// --- Booking ---

	@Test
	void bookingSavesAppointmentReservationAndHistoryTogether() {
		UUID key = UUID.randomUUID();

		Booking booking = bookings.book(glow.orgId(),
				new BookingRequest(glow.haircut(), glow.priya(), at("11:00"), "Asha", EMAIL, PHONE), key, Actor.customer());

		assertThat(booking).isEqualTo(new Booking(booking.id(), "Haircut", glow.priya(), "Priya", at("11:00"),
				at("11:45"), 60000, "INR"));
		Map<String, Object> appointment = jdbc.sql("""
				SELECT a.requested_staff_id, a.price_minor, a.currency, a.status, a.created_at, c.name, c.email, c.phone
				FROM appointment a JOIN customer c ON c.org_id = a.org_id AND c.id = a.customer_id
				WHERE a.org_id = ? AND a.id = ?""").params(glow.orgId(), booking.id()).query().singleRow();
		assertThat(appointment).containsEntry("requested_staff_id", glow.priya())
			.containsEntry("price_minor", 60000L)
			.containsEntry("currency", "INR")
			.containsEntry("status", "CONFIRMED")
			.containsEntry("name", "Asha")
			.containsEntry("email", EMAIL)
			.containsEntry("phone", PHONE);
		assertThat(blocksOf(booking.id())).containsExactly(new TimeRange(at("11:00"), at("11:45")));
		assertThat(jdbc.sql("SELECT staff_id FROM time_block WHERE appointment_id = ?").param(booking.id())
			.query(UUID.class).single()).isEqualTo(glow.priya());

		Map<String, Object> history = jdbc.sql("""
				SELECT action, actor_kind, actor_user_id, occurred_at, details::text AS details FROM history_entry
				WHERE org_id = ? AND subject_id = ?""").params(glow.orgId(), booking.id()).query().singleRow();
		assertThat(history).containsEntry("action", "BOOKED").containsEntry("actor_kind", "CUSTOMER");
		assertThat(history.get("actor_user_id")).isNull();
		assertThat(((Timestamp) history.get("occurred_at")).toInstant()).isEqualTo(clock.now(glow.orgId()));
		assertThat((String) history.get("details")).contains(glow.priya().toString(), glow.haircut().toString())
			.doesNotContain("Asha", "asha@", "98765");

		assertThat(jdbc.sql("SELECT appointment_id FROM idempotency_key WHERE org_id = ? AND key = ?")
			.params(glow.orgId(), key).query(UUID.class).single()).isEqualTo(booking.id());
	}

	@Test
	void reservationKeepsTheBufferButTheBookingEndsWithTheService() {
		Booking booking = book(glow.beardTrim(), glow.ravi(), at("11:00"));

		assertThat(booking.end()).isEqualTo(at("11:20"));
		assertThat(blocksOf(booking.id())).containsExactly(new TimeRange(at("11:00"), at("11:25")));
	}

	@Test
	void priceIsFixedAtBookingTime() {
		UUID key = UUID.randomUUID();
		BookingRequest request = request(glow.haircut(), glow.priya(), at("11:00"));
		Booking booking = bookings.book(glow.orgId(), request, key, Actor.customer());

		jdbc.sql("UPDATE service SET price_minor = 99900 WHERE id = ?").param(glow.haircut()).update();

		assertThat(jdbc.sql("SELECT price_minor FROM appointment WHERE id = ?").param(booking.id()).query(Long.class)
			.single()).isEqualTo(60000L);
		assertThat(bookings.book(glow.orgId(), request, key, Actor.customer()).priceMinor()).isEqualTo(60000L);
	}

	@Test
	void customerDetailsAreOptionalExceptTheName() {
		Booking booking = bookings.book(glow.orgId(),
				new BookingRequest(glow.haircut(), glow.priya(), at("11:00"), "Asha", null, null), UUID.randomUUID(),
				Actor.customer());

		assertThat(booking.staffName()).isEqualTo("Priya");
	}

	@Test
	void blankNameIsRefused() {
		assertRefused(() -> bookings.book(glow.orgId(),
				new BookingRequest(glow.haircut(), glow.priya(), at("11:00"), "  ", EMAIL, null), UUID.randomUUID(),
				Actor.customer()), ErrorCode.INVALID_INPUT);
		assertNothingSaved();
	}

	// --- The booking window ---

	@Test
	void refuses29MinutesAheadAccepts30() {
		clock.set(at("10:01"));
		assertRefused(() -> book(glow.haircut(), glow.priya(), at("10:30")), ErrorCode.TOO_SOON);

		clock.set(at("10:00"));
		assertThat(book(glow.haircut(), glow.priya(), at("10:30")).start()).isEqualTo(at("10:30"));
	}

	@Test
	void refusesMoreThan30DaysAhead() {
		assertRefused(() -> book(glow.haircut(), glow.priya(), on(MONDAY.plusDays(30), "10:15")), ErrorCode.TOO_FAR);

		assertThat(book(glow.haircut(), glow.priya(), on(MONDAY.plusDays(30), "10:00")).start())
			.isEqualTo(on(MONDAY.plusDays(30), "10:00"));
	}

	@Test
	void refusesTimesInThePast() {
		assertRefused(() -> book(glow.haircut(), glow.priya(), on(MONDAY.minusDays(1), "15:00")), ErrorCode.TOO_SOON);
	}

	@Test
	void refusesStartOffTheQuarterHour() {
		assertRefused(() -> book(glow.haircut(), glow.priya(), at("15:07")), ErrorCode.INVALID_START);
		assertRefused(() -> book(glow.haircut(), glow.priya(), at("15:00").plusSeconds(30)), ErrorCode.INVALID_START);
		assertNothingSaved();
	}

	// --- Who and when ---

	@Test
	void refusesOutsideWorkingTime() {
		// Glow closes at 20:00; a 45-minute haircut at 19:30 would run to 20:15.
		assertRefused(() -> book(glow.haircut(), glow.priya(), at("19:30")), ErrorCode.OUTSIDE_HOURS);
		assertRefused(() -> book(glow.haircut(), null, at("19:30")), ErrorCode.OUTSIDE_HOURS);
		assertRefused(() -> book(glow.haircut(), glow.priya(), on(MONDAY.plusDays(1), "09:45")), ErrorCode.OUTSIDE_HOURS);
		assertThat(book(glow.haircut(), glow.priya(), at("19:15")).end()).isEqualTo(at("20:00"));
	}

	@Test
	void refusesWhenTheBufferRunsPastClosing() {
		// A beard trim is 20 minutes plus 5 of clean-up.
		assertRefused(() -> book(glow.beardTrim(), glow.ravi(), at("19:45")), ErrorCode.OUTSIDE_HOURS);
	}

	@Test
	void refusesOutsideTheStylistsShift() {
		jdbc.sql("UPDATE shift SET starts = '14:00' WHERE staff_id = ?").param(glow.priya()).update();

		assertRefused(() -> book(glow.haircut(), glow.priya(), at("11:00")), ErrorCode.OUTSIDE_HOURS);
		// For "anyone", Ravi still works then.
		assertThat(book(glow.haircut(), null, at("11:00")).staffId()).isEqualTo(glow.ravi());
	}

	@Test
	void refusesUnqualifiedStylist() {
		assertRefused(() -> book(glow.haircut(), glow.sana(), at("11:00")), ErrorCode.STAFF_NOT_QUALIFIED);
	}

	@Test
	void refusesTakenTime() {
		book(glow.haircut(), glow.priya(), at("11:00"));

		assertRefused(() -> book(glow.haircut(), glow.priya(), at("11:30")), ErrorCode.SLOT_TAKEN);
	}

	// --- "Anyone" ---

	@Test
	void anyonePicksTheLeastBookedStylist() {
		book(glow.colour(), glow.priya(), at("12:00")); // Priya: 60 minutes
		book(glow.beardTrim(), glow.ravi(), at("13:00")); // Ravi: 20 minutes (and 5 of clean-up)

		Booking booking = book(glow.haircut(), null, at("15:00"));

		assertThat(booking.staffId()).isEqualTo(glow.ravi());
		assertThat(booking.staffName()).isEqualTo("Ravi");
		assertThat(jdbc.sql("SELECT requested_staff_id FROM appointment WHERE id = ?").param(booking.id())
			.query(UUID.class).optional()).isEmpty();
	}

	@Test
	void anyoneTiesGoByName() {
		assertThat(book(glow.haircut(), null, at("15:00")).staffName()).isEqualTo("Priya");
	}

	@Test
	void anyoneCountsOnlyThatDaysBookings() {
		book(glow.colour(), glow.priya(), on(MONDAY.plusDays(1), "12:00")); // Tuesday
		book(glow.beardTrim(), glow.ravi(), at("13:00")); // Monday

		assertThat(book(glow.haircut(), null, at("15:00")).staffName()).isEqualTo("Priya");
	}

	@Test
	void anyoneCountsBookedTimeNotBreaks() {
		// Design 4.2: "the fewest booked minutes that day". A break is not a booking.
		book(glow.colour(), glow.priya(), at("12:00"));
		calendar.reserve(glow.orgId(), glow.ravi(), new TimeRange(at("16:00"), at("18:00")), BlockKind.BREAK, null);

		assertThat(book(glow.haircut(), null, at("15:00")).staffName()).isEqualTo("Ravi");
	}

	@Test
	void anyoneTriesTheNextStylistWhenTheFirstIsTaken() {
		book(glow.beardTrim(), glow.ravi(), at("11:00"));
		book(glow.beardTrim(), glow.ravi(), at("12:00")); // Ravi: 40 minutes
		book(glow.haircut(), glow.priya(), at("15:00")); // Priya: 45 minutes, but busy at 15:00

		Booking booking = book(glow.haircut(), null, at("15:00"));

		assertThat(booking.staffName()).isEqualTo("Ravi");
	}

	@Test
	void anyoneWithEveryoneTakenIsSlotTaken() {
		book(glow.haircut(), glow.priya(), at("15:00"));
		book(glow.haircut(), glow.ravi(), at("15:00"));

		assertRefused(() -> book(glow.haircut(), null, at("15:00")), ErrorCode.SLOT_TAKEN);
	}

	// --- Request keys ---

	@Test
	void repeatedKeyReturnsTheFirstBooking() {
		UUID key = UUID.randomUUID();
		BookingRequest request = request(glow.haircut(), null, at("11:00"));

		Booking first = bookings.book(glow.orgId(), request, key, Actor.customer());
		Booking again = bookings.book(glow.orgId(), request, key, Actor.customer());

		assertThat(again).isEqualTo(first);
		assertThat(count("appointment")).isEqualTo(1);
		assertThat(count("customer")).isEqualTo(1);
		assertThat(count("history_entry")).isEqualTo(1);
	}

	@Test
	void repeatedKeyWorksEvenOnceTheTimeIsTooClose() {
		UUID key = UUID.randomUUID();
		BookingRequest request = request(glow.haircut(), glow.priya(), at("10:30"));
		Booking first = bookings.book(glow.orgId(), request, key, Actor.customer());

		clock.set(at("10:10"));

		assertThat(bookings.book(glow.orgId(), request, key, Actor.customer())).isEqualTo(first);
	}

	@Test
	void repeatedKeyWithDifferentDetailsIsRefused() {
		UUID key = UUID.randomUUID();
		bookings.book(glow.orgId(), request(glow.haircut(), glow.priya(), at("11:00")), key, Actor.customer());

		assertRefused(() -> bookings.book(glow.orgId(), request(glow.haircut(), glow.priya(), at("12:00")), key,
				Actor.customer()), ErrorCode.KEY_REUSED);
		assertRefused(() -> bookings.book(glow.orgId(),
				new BookingRequest(glow.haircut(), glow.priya(), at("11:00"), "Someone else", EMAIL, PHONE), key,
				Actor.customer()), ErrorCode.KEY_REUSED);
		assertThat(count("appointment")).isEqualTo(1);
	}

	@Test
	void refusedBookingLeavesNothingBehind() {
		book(glow.haircut(), glow.priya(), at("11:00"));
		UUID key = UUID.randomUUID();

		assertRefused(() -> bookings.book(glow.orgId(), request(glow.haircut(), glow.priya(), at("11:15")), key,
				Actor.customer()), ErrorCode.SLOT_TAKEN);

		assertThat(count("customer")).isEqualTo(1);
		assertThat(count("appointment")).isEqualTo(1);
		assertThat(count("history_entry")).isEqualTo(1);
		assertThat(count("idempotency_key")).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM time_block WHERE org_id = ?").param(glow.orgId()).query(Long.class)
			.single()).isEqualTo(1);
		// The key was not used up: it books once the time is free.
		assertThat(bookings.book(glow.orgId(), request(glow.haircut(), glow.priya(), at("12:00")), key,
				Actor.customer()).start()).isEqualTo(at("12:00"));
	}

	@Test
	void bookingInsideATransactionIsRefused() {
		TransactionTemplate transactions = new TransactionTemplate(transactionManager);

		assertThatThrownBy(() -> transactions.executeWithoutResult(
				tx -> book(glow.haircut(), glow.priya(), at("11:00")))).isInstanceOf(IllegalStateException.class);
	}

	// --- Other salons ---

	@Test
	@Tag("access")
	void anotherSalonsServiceIsNotFound() {
		Glow other = Glow.create(sampleSalon, jdbc);

		assertRefused(() -> book(other.haircut(), null, at("11:00")), ErrorCode.NOT_FOUND);
		assertRefused(() -> bookings.availableSlots(glow.orgId(), other.haircut(), null, MONDAY), ErrorCode.NOT_FOUND);
		assertNothingSaved();
	}

	@Test
	@Tag("access")
	void anotherSalonsStylistIsNotFound() {
		Glow other = Glow.create(sampleSalon, jdbc);

		assertRefused(() -> book(glow.haircut(), other.priya(), at("11:00")), ErrorCode.NOT_FOUND);
		assertRefused(() -> bookings.availableSlots(glow.orgId(), glow.haircut(), other.priya(), MONDAY),
				ErrorCode.NOT_FOUND);
		assertNothingSaved();
	}

	@Test
	@Tag("access")
	void aKeyUsedInAnotherSalonNeverReturnsThatSalonsBooking() {
		Glow other = Glow.create(sampleSalon, jdbc);
		UUID key = UUID.randomUUID();
		Booking theirs = bookings.book(other.orgId(), request(other.haircut(), other.priya(), at("11:00")), key,
				Actor.customer());

		Booking ours = bookings.book(glow.orgId(), request(glow.haircut(), glow.priya(), at("11:00")), key,
				Actor.customer());

		assertThat(ours.id()).isNotEqualTo(theirs.id());
		assertThat(ours.staffId()).isEqualTo(glow.priya());
	}

	// --- Available slots ---

	@Test
	void slotsStartHalfAnHourFromNowAndEndAtClosing() {
		List<Slot> slots = bookings.availableSlots(glow.orgId(), glow.haircut(), glow.priya(), MONDAY);

		assertThat(slots).first().isEqualTo(new Slot(at("10:30"), List.of(glow.priya())));
		assertThat(slots).last().isEqualTo(new Slot(at("19:15"), List.of(glow.priya())));
		assertThat(slots).hasSize(36);
	}

	@Test
	void slotsLeaveOutBookedTime() {
		book(glow.haircut(), glow.priya(), at("12:00"));

		List<Instant> starts = bookings.availableSlots(glow.orgId(), glow.haircut(), glow.priya(), MONDAY).stream()
			.map(Slot::start)
			.toList();

		assertThat(starts).contains(at("11:15"), at("12:45")).doesNotContain(at("11:30"), at("12:00"), at("12:30"));
	}

	@Test
	void anyoneMergesEveryQualifiedStylistsSlots() {
		book(glow.haircut(), glow.priya(), at("12:00"));

		List<Slot> slots = bookings.availableSlots(glow.orgId(), glow.haircut(), null, MONDAY);

		assertThat(slots).contains(new Slot(at("11:00"), List.of(glow.priya(), glow.ravi())),
				new Slot(at("12:00"), List.of(glow.ravi())));
		assertThat(slots).extracting(Slot::start).isSorted().doesNotHaveDuplicates();
	}

	@Test
	void daysOutsideTheBookingWindowHaveNoSlots() {
		assertThat(bookings.availableSlots(glow.orgId(), glow.haircut(), null, MONDAY.minusDays(1))).isEmpty();
		assertThat(bookings.availableSlots(glow.orgId(), glow.haircut(), null, MONDAY.plusDays(31))).isEmpty();
		assertThat(bookings.availableSlots(glow.orgId(), glow.haircut(), null, MONDAY.plusDays(30)))
			.containsExactly(new Slot(on(MONDAY.plusDays(30), "10:00"), List.of(glow.priya(), glow.ravi())));
	}

	@Test
	void slotsForAnUnqualifiedStylistAreRefused() {
		assertRefused(() -> bookings.availableSlots(glow.orgId(), glow.haircut(), glow.sana(), MONDAY),
				ErrorCode.STAFF_NOT_QUALIFIED);
	}

	@Test
	void everyOfferedSlotCanBeBooked() {
		book(glow.haircut(), glow.priya(), at("12:00"));
		List<Slot> slots = bookings.availableSlots(glow.orgId(), glow.beardTrim(), null, MONDAY);

		Slot last = slots.getLast();
		assertThat(book(glow.beardTrim(), null, last.start()).start()).isEqualTo(last.start());
		assertThat(last.start()).isEqualTo(at("19:30"));
	}

	// --- Helpers ---

	private Booking book(UUID serviceId, UUID staffId, Instant start) {
		return bookings.book(glow.orgId(), request(serviceId, staffId, start), UUID.randomUUID(), Actor.customer());
	}

	private static BookingRequest request(UUID serviceId, UUID staffId, Instant start) {
		return new BookingRequest(serviceId, staffId, start, "Asha", EMAIL, PHONE);
	}

	private List<TimeRange> blocksOf(UUID appointmentId) {
		return jdbc.sql("SELECT lower(during) AS s, upper(during) AS e FROM time_block WHERE appointment_id = ? AND active")
			.param(appointmentId)
			.query((rs, n) -> new TimeRange(rs.getObject("s", OffsetDateTime.class).toInstant(),
					rs.getObject("e", OffsetDateTime.class).toInstant()))
			.list();
	}

	private long count(String table) {
		return jdbc.sql("SELECT count(*) FROM " + table + " WHERE org_id = ?").param(glow.orgId()).query(Long.class)
			.single();
	}

	private void assertNothingSaved() {
		for (String table : List.of("customer", "appointment", "history_entry", "idempotency_key", "time_block")) {
			assertThat(count(table)).as(table).isZero();
		}
	}

	private static void assertRefused(ThrowingCallable call, ErrorCode code) {
		assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
	}
}
