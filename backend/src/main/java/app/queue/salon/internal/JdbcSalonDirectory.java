package app.queue.salon.internal;

import app.queue.salon.Salon;
import app.queue.salon.SalonDirectory;
import app.queue.salon.ServiceOffering;
import app.queue.salon.StaffMember;
import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import app.queue.shared.TimeRange;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Salon facts read with plain SQL. Every query names the salon's {@code org_id}, so a row from
 * another salon is never returned, whatever id a caller passes in.
 *
 * <p>The data model allows several branches; the product shows one. A salon's branch is its
 * first by id, so the answer is stable if a second one ever appears.
 */
@Component
@Transactional(readOnly = true)
class JdbcSalonDirectory implements SalonDirectory {

	/** One open-or-working stretch of a day, in local time. */
	private record LocalRange(LocalTime from, LocalTime to) {
	}

	private static final String SALON = """
			SELECT o.id AS org_id, b.id AS branch_id, o.slug, o.name, b.time_zone, o.currency
			FROM organization o
			JOIN LATERAL (SELECT id, time_zone FROM branch WHERE org_id = o.id ORDER BY id LIMIT 1) b ON true
			""";

	private final JdbcClient jdbc;

	JdbcSalonDirectory(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public Salon bySlug(String slug) {
		Objects.requireNonNull(slug);
		return jdbc.sql(SALON + "WHERE o.slug = ?").param(slug).query(JdbcSalonDirectory::salon).optional()
			.orElseThrow(() -> notFound("No such salon"));
	}

	@Override
	public Salon byOrg(UUID orgId) {
		Objects.requireNonNull(orgId);
		return jdbc.sql(SALON + "WHERE o.id = ?").param(orgId).query(JdbcSalonDirectory::salon).optional()
			.orElseThrow(() -> notFound("No such salon"));
	}

	@Override
	public List<ServiceOffering> services(UUID orgId) {
		Objects.requireNonNull(orgId);
		return jdbc.sql("""
				SELECT id, name, duration_min, buffer_min, price_minor FROM service
				WHERE org_id = ? AND active ORDER BY name, id""")
			.param(orgId)
			.query(JdbcSalonDirectory::service)
			.list();
	}

	@Override
	public ServiceOffering service(UUID orgId, UUID serviceId) {
		Objects.requireNonNull(orgId);
		Objects.requireNonNull(serviceId);
		return jdbc.sql("""
				SELECT id, name, duration_min, buffer_min, price_minor FROM service
				WHERE org_id = ? AND id = ? AND active""")
			.params(orgId, serviceId)
			.query(JdbcSalonDirectory::service)
			.optional()
			.orElseThrow(() -> notFound("No such service"));
	}

	@Override
	public List<StaffMember> qualifiedStaff(UUID orgId, UUID serviceId) {
		service(orgId, serviceId);
		return jdbc.sql("""
				SELECT s.id, s.display_name
				FROM staff_member s
				JOIN staff_skill k ON k.org_id = s.org_id AND k.staff_id = s.id
				WHERE s.org_id = ? AND k.service_id = ? AND s.active
				ORDER BY s.display_name, s.id""")
			.params(orgId, serviceId)
			.query((rs, n) -> new StaffMember(rs.getObject("id", UUID.class), rs.getString("display_name")))
			.list();
	}

	@Override
	public List<TimeRange> workingTimes(UUID orgId, UUID staffId, LocalDate day) {
		Objects.requireNonNull(orgId);
		Objects.requireNonNull(staffId);
		Objects.requireNonNull(day);
		record Stylist(UUID branchId, ZoneId zone, boolean active) {
		}
		Stylist stylist = jdbc.sql("""
				SELECT s.branch_id, b.time_zone, s.active
				FROM staff_member s JOIN branch b ON b.org_id = s.org_id AND b.id = s.branch_id
				WHERE s.org_id = ? AND s.id = ?""")
			.params(orgId, staffId)
			.query((rs, n) -> new Stylist(rs.getObject("branch_id", UUID.class), ZoneId.of(rs.getString("time_zone")),
					rs.getBoolean("active")))
			.optional()
			.orElseThrow(() -> notFound("No such stylist"));
		if (!stylist.active()) {
			return List.of();
		}
		int weekday = day.getDayOfWeek().getValue();
		List<LocalRange> shifts = jdbc.sql("SELECT starts, ends FROM shift WHERE org_id = ? AND staff_id = ? AND weekday = ?")
			.params(orgId, staffId, weekday)
			.query((rs, n) -> new LocalRange(rs.getObject("starts", LocalTime.class), rs.getObject("ends", LocalTime.class)))
			.list();
		List<LocalRange> hours = jdbc.sql("""
				SELECT opens, closes FROM opening_hours WHERE org_id = ? AND branch_id = ? AND weekday = ?""")
			.params(orgId, stylist.branchId(), weekday)
			.query((rs, n) -> new LocalRange(rs.getObject("opens", LocalTime.class), rs.getObject("closes", LocalTime.class)))
			.list();

		List<TimeRange> overlaps = new ArrayList<>();
		for (LocalRange shift : shifts) {
			for (LocalRange open : hours) {
				LocalTime from = later(shift.from(), open.from());
				LocalTime to = earlier(shift.to(), open.to());
				if (to.isAfter(from)) {
					// Local times become instants on that day in the salon's zone, so 09:00 stays
					// 09:00 on the wall clock when the clocks change.
					Instant start = ZonedDateTime.of(day, from, stylist.zone()).toInstant();
					Instant end = ZonedDateTime.of(day, to, stylist.zone()).toInstant();
					if (end.isAfter(start)) {
						overlaps.add(new TimeRange(start, end));
					}
				}
			}
		}
		return merged(overlaps);
	}

	/** Earliest first, with ranges that overlap or touch joined into one. */
	private static List<TimeRange> merged(List<TimeRange> ranges) {
		List<TimeRange> sorted = new ArrayList<>(ranges);
		sorted.sort(Comparator.comparing(TimeRange::start));
		List<TimeRange> result = new ArrayList<>();
		for (TimeRange next : sorted) {
			if (!result.isEmpty() && !next.start().isAfter(result.getLast().end())) {
				TimeRange last = result.removeLast();
				Instant end = next.end().isAfter(last.end()) ? next.end() : last.end();
				result.add(new TimeRange(last.start(), end));
			}
			else {
				result.add(next);
			}
		}
		return List.copyOf(result);
	}

	private static LocalTime later(LocalTime a, LocalTime b) {
		return a.isAfter(b) ? a : b;
	}

	private static LocalTime earlier(LocalTime a, LocalTime b) {
		return a.isBefore(b) ? a : b;
	}

	private static Salon salon(ResultSet rs, int row) throws SQLException {
		return new Salon(rs.getObject("org_id", UUID.class), rs.getObject("branch_id", UUID.class), rs.getString("slug"),
				rs.getString("name"), ZoneId.of(rs.getString("time_zone")), rs.getString("currency"));
	}

	private static ServiceOffering service(ResultSet rs, int row) throws SQLException {
		return new ServiceOffering(rs.getObject("id", UUID.class), rs.getString("name"),
				Duration.ofMinutes(rs.getInt("duration_min")), Duration.ofMinutes(rs.getInt("buffer_min")),
				rs.getLong("price_minor"));
	}

	private static BusinessException notFound(String message) {
		return new BusinessException(ErrorCode.NOT_FOUND, message);
	}
}
