package app.queue.scheduling;

import static app.queue.scheduling.StaffCalendarTest.range;
import static org.assertj.core.api.Assertions.assertThat;

import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import app.queue.shared.TimeRange;
import app.queue.support.Fixtures;
import app.queue.support.Fixtures.SalonIds;
import app.queue.support.IntegrationTest;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Calls {@link StaffCalendar} directly, so no application-level check is involved: only the
 * database's exclusion constraint stands between simultaneous requests and a double booking.
 *
 * <p>Each race runs several rounds, because a race that goes wrong only sometimes is still wrong.
 */
@IntegrationTest
class DoubleBookingTest {

	private static final int PEOPLE = 100;

	@Autowired
	StaffCalendar calendar;

	@Autowired
	Fixtures fixtures;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transactions;

	enum Outcome { DONE, SLOT_TAKEN, OTHER }

	private final Queue<Throwable> unexpected = new ConcurrentLinkedQueue<>();

	@RepeatedTest(10)
	void oneHundredSimultaneousReservationsLetExactlyOneThrough() throws Exception {
		SalonIds salon = fixtures.salon();
		TimeRange during = range("14:00", "15:00");

		List<Outcome> outcomes = race(PEOPLE,
				person -> calendar.reserve(salon.orgId(), salon.staffA(), during, BlockKind.BREAK, null));

		assertThat(unexpected).as("unexpected failures").isEmpty();
		assertThat(outcomes).filteredOn(o -> o == Outcome.DONE).hasSize(1);
		assertThat(outcomes).filteredOn(o -> o == Outcome.SLOT_TAKEN).hasSize(PEOPLE - 1);
		assertThat(activeBlocks(salon.staffA())).isEqualTo(1);
	}

	@RepeatedTest(10)
	void crossingMovesNeverDeadlockOrOverlap() throws Exception {
		// A's block goes to B while B's block goes to A, at the same time, many times over.
		SalonIds salon = fixtures.salon();
		TimeRange during = range("14:00", "15:00");
		UUID blockOfA = calendar.reserve(salon.orgId(), salon.staffA(), during, BlockKind.BREAK, null);
		UUID blockOfB = calendar.reserve(salon.orgId(), salon.staffB(), during, BlockKind.BREAK, null);

		List<Outcome> outcomes = race(20, person -> {
			if (person % 2 == 0) {
				calendar.move(salon.orgId(), blockOfA, salon.staffB(), during);
			}
			else {
				calendar.move(salon.orgId(), blockOfB, salon.staffA(), during);
			}
		});

		assertThat(unexpected).as("unexpected failures").isEmpty();
		assertThat(outcomes).allMatch(o -> o == Outcome.SLOT_TAKEN);
		assertThat(activeBlocks(salon.staffA())).isEqualTo(1);
		assertThat(activeBlocks(salon.staffB())).isEqualTo(1);
	}

	interface Attempt {
		void run(int person);
	}

	/** Releases everyone at once; each person tries in their own transaction. */
	private List<Outcome> race(int people, Attempt attempt) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Outcome>> results = new ArrayList<>();
		try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
			for (int i = 0; i < people; i++) {
				int person = i;
				results.add(threads.submit(() -> {
					start.await();
					return attempt(() -> transactions.executeWithoutResult(tx -> attempt.run(person)));
				}));
			}
			start.countDown();
		}
		List<Outcome> outcomes = new ArrayList<>();
		for (Future<Outcome> result : results) {
			outcomes.add(result.get(1, TimeUnit.MINUTES));
		}
		return outcomes;
	}

	/**
	 * One person's try. A deadlock counts as a failure: the spec allows retrying one, but writers for
	 * a stylist queue on that stylist, so these races must never deadlock in the first place.
	 */
	private Outcome attempt(Runnable transaction) {
		try {
			transaction.run();
			return Outcome.DONE;
		}
		catch (BusinessException e) {
			if (e.code() == ErrorCode.SLOT_TAKEN) {
				return Outcome.SLOT_TAKEN;
			}
			unexpected.add(e);
			return Outcome.OTHER;
		}
		catch (RuntimeException e) {
			unexpected.add(isDeadlock(e) ? new AssertionError("deadlock", e) : e);
			return Outcome.OTHER;
		}
	}

	private long activeBlocks(UUID staffId) {
		return jdbc.sql("SELECT count(*) FROM time_block WHERE staff_id = ? AND active")
			.param(staffId)
			.query(Long.class)
			.single();
	}

	private static boolean isDeadlock(Throwable e) {
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException sql && "40P01".equals(sql.getSQLState())) {
				return true;
			}
		}
		return false;
	}
}
