package app.queue.bookings;

import static app.queue.bookings.Glow.at;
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
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Design section 7: a database deadlock is retried up to 3 times, then the answer is a clear
 * TRY_AGAIN. A real deadlock can't be produced on demand (and the booking flow is built never to
 * cause one), so the calendar here throws PostgreSQL's deadlock error a set number of times.
 */
@IntegrationTest
@Import(BookingRetryTest.Config.class)
class BookingRetryTest {

	@Autowired
	Bookings bookings;

	@Autowired
	SampleSalon sampleSalon;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	MeterRegistry meters;

	@Autowired
	DeadlockingCalendar calendar;

	Glow glow;

	@BeforeEach
	void newSalon() {
		glow = Glow.create(sampleSalon, jdbc);
		calendar.deadlocks.set(0);
	}

	@Test
	void aDeadlockIsRetried() {
		double before = retries();
		calendar.deadlocks.set(3);

		Booking booking = book(glow.priya());

		assertThat(booking.staffName()).isEqualTo("Priya");
		assertThat(retries() - before).isEqualTo(3);
		assertThat(count("appointment")).isEqualTo(1);
		assertThat(count("idempotency_key")).isEqualTo(1);
	}

	@Test
	void afterThreeRetriesTheAnswerIsTryAgain() {
		double before = retries();
		calendar.deadlocks.set(4);

		assertThatThrownBy(() -> book(glow.priya())).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.code()).isEqualTo(ErrorCode.TRY_AGAIN));
		assertThat(retries() - before).isEqualTo(3);
		for (String table : List.of("customer", "appointment", "history_entry", "idempotency_key", "time_block")) {
			assertThat(count(table)).as(table).isZero();
		}
	}

	@Test
	void forAnyoneADeadlockRetriesTheSameStylist() {
		calendar.deadlocks.set(1);

		assertThat(book(null).staffName()).isEqualTo("Priya");
	}

	private Booking book(UUID staffId) {
		return bookings.book(glow.orgId(), new BookingRequest(glow.haircut(), staffId, at("15:00"), "Asha", null, null),
				UUID.randomUUID(), Actor.customer());
	}

	private double retries() {
		return meters.counter("queue.bookings.retries").count();
	}

	private long count(String table) {
		return jdbc.sql("SELECT count(*) FROM " + table + " WHERE org_id = ?").param(glow.orgId()).query(Long.class)
			.single();
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Config {

		@Bean
		@Primary
		DeadlockingCalendar deadlockingCalendar(@Qualifier("jdbcStaffCalendar") StaffCalendar real) {
			return new DeadlockingCalendar(real);
		}
	}

	/** The real calendar, except that the next few reservations fail as if PostgreSQL found a deadlock. */
	static class DeadlockingCalendar implements StaffCalendar {

		final AtomicInteger deadlocks = new AtomicInteger();
		private final StaffCalendar real;

		DeadlockingCalendar(StaffCalendar real) {
			this.real = real;
		}

		@Override
		public UUID reserve(UUID orgId, UUID staffId, TimeRange during, BlockKind kind, UUID appointmentId) {
			if (deadlocks.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
				throw new CannotAcquireLockException("deadlock detected", new SQLException("deadlock detected", "40P01"));
			}
			return real.reserve(orgId, staffId, during, kind, appointmentId);
		}

		@Override
		public void move(UUID orgId, UUID blockId, UUID newStaffId, TimeRange during) {
			real.move(orgId, blockId, newStaffId, during);
		}

		@Override
		public void release(UUID orgId, UUID blockId) {
			real.release(orgId, blockId);
		}

		@Override
		public Map<UUID, List<TimeRange>> reserved(UUID orgId, Collection<UUID> staffIds, TimeRange window) {
			return real.reserved(orgId, staffIds, window);
		}
	}
}
