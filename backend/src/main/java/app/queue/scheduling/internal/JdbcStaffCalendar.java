package app.queue.scheduling.internal;

import app.queue.scheduling.BlockKind;
import app.queue.scheduling.StaffCalendar;
import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import app.queue.shared.TimeRange;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reserved time in {@code time_block}, written with plain SQL. The exclusion constraint
 * {@code no_double_booking} decides who gets a slot: there is deliberately no "is it free?" read
 * first, which would only race.
 *
 * <p>Writers for one stylist queue on that stylist's {@code staff_member} row first. Without that,
 * simultaneous inserts into the exclusion constraint wait on each other and PostgreSQL breaks the
 * cycle with a deadlock error, a second later each time. {@code FOR NO KEY UPDATE} does not block
 * other tables' foreign-key checks on the stylist. Lock order, to keep it deadlock-free: the block
 * row first, then stylists in id order. Only {@code move} takes more than one lock.
 */
@Component
@Transactional
class JdbcStaffCalendar implements StaffCalendar {

	private static final String EXCLUSION_VIOLATION = "23P01";
	private static final String FOREIGN_KEY_VIOLATION = "23503";
	private static final String STAFF_KEY = "time_block_staff_fk";

	private final JdbcClient jdbc;

	JdbcStaffCalendar(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public UUID reserve(UUID orgId, UUID staffId, TimeRange during, BlockKind kind, UUID appointmentId) {
		Objects.requireNonNull(orgId);
		Objects.requireNonNull(staffId);
		Objects.requireNonNull(during);
		Objects.requireNonNull(kind);
		if ((kind == BlockKind.APPOINTMENT) != (appointmentId != null)) {
			throw new IllegalArgumentException("Only an appointment block, and every appointment block, has an appointment id");
		}
		lockStaff(orgId, List.of(staffId));
		UUID id = UUID.randomUUID();
		translated(() -> jdbc.sql("""
				INSERT INTO time_block (id, org_id, staff_id, during, kind, appointment_id)
				VALUES (:id, :org, :staff, tstzrange(:start, :end, '[)'), :kind, :appointment)""")
			.param("id", id)
			.param("org", orgId)
			.param("staff", staffId)
			.param("start", utc(during.start()))
			.param("end", utc(during.end()))
			.param("kind", kind.name())
			.param("appointment", appointmentId)
			.update());
		return id;
	}

	@Override
	public void move(UUID orgId, UUID blockId, UUID newStaffId, TimeRange during) {
		Objects.requireNonNull(newStaffId);
		Objects.requireNonNull(during);
		UUID oldStaffId = jdbc.sql("SELECT staff_id FROM time_block WHERE org_id = :org AND id = :id AND active FOR UPDATE")
			.param("org", orgId)
			.param("id", blockId)
			.query(UUID.class)
			.optional()
			.orElseThrow(JdbcStaffCalendar::blockNotFound);
		lockStaff(orgId, List.of(oldStaffId, newStaffId));
		// One statement, so a refused move leaves the block exactly where it was.
		int moved = translated(() -> jdbc.sql("""
				UPDATE time_block SET staff_id = :staff, during = tstzrange(:start, :end, '[)')
				WHERE org_id = :org AND id = :id AND active""")
			.param("staff", newStaffId)
			.param("start", utc(during.start()))
			.param("end", utc(during.end()))
			.param("org", orgId)
			.param("id", blockId)
			.update());
		if (moved == 0) {
			throw blockNotFound();
		}
	}

	@Override
	public void release(UUID orgId, UUID blockId) {
		int released = jdbc.sql("UPDATE time_block SET active = false WHERE org_id = :org AND id = :id AND active")
			.param("org", orgId)
			.param("id", blockId)
			.update();
		if (released == 0) {
			throw blockNotFound();
		}
	}

	@Override
	@Transactional(readOnly = true)
	public Map<UUID, List<TimeRange>> reserved(UUID orgId, Collection<UUID> staffIds, TimeRange window) {
		Map<UUID, List<TimeRange>> byStaff = new LinkedHashMap<>();
		staffIds.forEach(id -> byStaff.put(id, new ArrayList<>()));
		if (byStaff.isEmpty()) {
			return byStaff;
		}
		jdbc.sql("""
				SELECT staff_id, lower(during) AS starts, upper(during) AS ends FROM time_block
				WHERE org_id = :org AND staff_id IN (:staff) AND active
				  AND during && tstzrange(:start, :end, '[)')
				ORDER BY staff_id, lower(during)""")
			.param("org", orgId)
			.param("staff", List.copyOf(byStaff.keySet()))
			.param("start", utc(window.start()))
			.param("end", utc(window.end()))
			.query((rs, row) -> {
				byStaff.get(rs.getObject("staff_id", UUID.class))
					.add(new TimeRange(rs.getObject("starts", OffsetDateTime.class).toInstant(),
							rs.getObject("ends", OffsetDateTime.class).toInstant()));
				return null;
			})
			.list();
		return byStaff;
	}

	/** Queues behind any other writer for these stylists. Every one of them must be in this salon. */
	private void lockStaff(UUID orgId, List<UUID> staffIds) {
		List<UUID> distinct = staffIds.stream().distinct().toList();
		// ORDER BY makes PostgreSQL take the row locks in id order.
		int locked = jdbc.sql("""
				SELECT id FROM staff_member WHERE org_id = :org AND id IN (:ids)
				ORDER BY id FOR NO KEY UPDATE""")
			.param("org", orgId)
			.param("ids", distinct)
			.query(UUID.class)
			.list()
			.size();
		if (locked != distinct.size()) {
			throw new BusinessException(ErrorCode.NOT_FOUND, "No such stylist in this salon");
		}
	}

	/** Turns the database's refusals into business errors. Anything else, deadlocks included, goes through untouched. */
	private static <T> T translated(Supplier<T> write) {
		try {
			return write.get();
		}
		catch (DataAccessException e) {
			PSQLException cause = postgresCause(e);
			if (cause != null && EXCLUSION_VIOLATION.equals(cause.getSQLState())) {
				throw new BusinessException(ErrorCode.SLOT_TAKEN, "That time is already taken");
			}
			if (cause != null && FOREIGN_KEY_VIOLATION.equals(cause.getSQLState()) && STAFF_KEY.equals(constraint(cause))) {
				throw new BusinessException(ErrorCode.NOT_FOUND, "No such stylist in this salon");
			}
			throw e;
		}
	}

	private static PSQLException postgresCause(Throwable e) {
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof PSQLException postgres) {
				return postgres;
			}
			if (cause instanceof SQLException sql && sql.getNextException() instanceof PSQLException next) {
				return next;
			}
		}
		return null;
	}

	private static String constraint(PSQLException e) {
		ServerErrorMessage details = e.getServerErrorMessage();
		return details == null ? null : details.getConstraint();
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	private static BusinessException blockNotFound() {
		return new BusinessException(ErrorCode.NOT_FOUND, "No such reservation in this salon");
	}
}
