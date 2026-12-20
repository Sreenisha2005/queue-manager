package app.queue.history.internal;

import app.queue.history.HistoryLog;
import app.queue.shared.Actor;
import app.queue.shared.SalonClock;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** History entries in {@code history_entry}. The table refuses updates itself (V4's trigger). */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class JdbcHistoryLog implements HistoryLog {

	private final JdbcClient jdbc;
	private final SalonClock clock;
	private final JsonMapper json;

	JdbcHistoryLog(JdbcClient jdbc, SalonClock clock, JsonMapper json) {
		this.jdbc = jdbc;
		this.clock = clock;
		this.json = json;
	}

	@Override
	public void record(UUID orgId, Actor actor, String action, UUID subjectId, Map<String, ?> details) {
		Objects.requireNonNull(orgId);
		Objects.requireNonNull(actor);
		Objects.requireNonNull(action);
		Objects.requireNonNull(subjectId);
		Objects.requireNonNull(details);
		jdbc.sql("""
				INSERT INTO history_entry (id, org_id, occurred_at, actor_kind, actor_user_id, action, subject_id, details)
				VALUES (:id, :org, :at, :kind, :user, :action, :subject, CAST(:details AS jsonb))""")
			.param("id", UUID.randomUUID())
			.param("org", orgId)
			.param("at", clock.now(orgId).atOffset(ZoneOffset.UTC))
			.param("kind", actor.kind().name())
			.param("user", actor.userId())
			.param("action", action)
			.param("subject", subjectId)
			.param("details", json.writeValueAsString(details))
			.update();
	}
}
