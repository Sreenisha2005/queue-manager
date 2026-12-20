package app.queue.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.queue.shared.Actor;
import app.queue.support.Fixtures;
import app.queue.support.Fixtures.SalonIds;
import app.queue.support.IntegrationTest;
import app.queue.support.TestClock;
import java.sql.Timestamp;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class HistoryLogTest {

	@Autowired
	HistoryLog history;

	@Autowired
	Fixtures fixtures;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transactions;

	@Autowired
	TestClock clock;

	SalonIds salon;

	@BeforeEach
	void newSalon() {
		salon = fixtures.salon();
	}

	@Test
	void recordsWhoDidWhatAndWhenInTheCallersTransaction() {
		UUID subject = UUID.randomUUID();

		transactions.executeWithoutResult(tx -> history.record(salon.orgId(), Actor.customer(), "BOOKED", subject,
				Map.of("serviceName", "Zoë's cut 🌸", "minutes", 45)));

		Map<String, Object> row = jdbc.sql("""
				SELECT actor_kind, actor_user_id, action, occurred_at, details->>'serviceName' AS name,
				       (details->>'minutes')::int AS minutes
				FROM history_entry WHERE org_id = ? AND subject_id = ?""").params(salon.orgId(), subject).query().singleRow();
		assertThat(row).containsEntry("actor_kind", "CUSTOMER")
			.containsEntry("action", "BOOKED")
			.containsEntry("name", "Zoë's cut 🌸")
			.containsEntry("minutes", 45);
		assertThat(row.get("actor_user_id")).isNull();
		assertThat(((Timestamp) row.get("occurred_at")).toInstant()).isEqualTo(clock.now(salon.orgId()));
	}

	@Test
	void anEntryRollsBackWithItsCommand() {
		UUID subject = UUID.randomUUID();

		transactions.executeWithoutResult(tx -> {
			history.record(salon.orgId(), Actor.system(), "BOOKED", subject, Map.of());
			tx.setRollbackOnly();
		});

		assertThat(entries(subject)).isZero();
	}

	@Test
	void staffActorsKeepTheirLogin() {
		UUID userId = UUID.randomUUID();
		jdbc.sql("INSERT INTO app_user (id, email, password_hash, display_name) VALUES (?, ?, 'x', 'Meera')")
			.params(userId, userId + "@example.com")
			.update();
		UUID subject = UUID.randomUUID();

		transactions.executeWithoutResult(
				tx -> history.record(salon.orgId(), new Actor(Actor.Kind.OWNER, userId), "BOOKED", subject, Map.of()));

		assertThat(jdbc.sql("SELECT actor_user_id FROM history_entry WHERE subject_id = ?").param(subject)
			.query(UUID.class).single()).isEqualTo(userId);
	}

	@Test
	void refusesToRecordOutsideATransaction() {
		assertThatThrownBy(() -> history.record(salon.orgId(), Actor.customer(), "BOOKED", UUID.randomUUID(), Map.of()))
			.isInstanceOf(IllegalTransactionStateException.class);
	}

	@Test
	void entriesAreNeverChangedButCanBeDeleted() {
		UUID subject = UUID.randomUUID();
		transactions.executeWithoutResult(
				tx -> history.record(salon.orgId(), Actor.customer(), "BOOKED", subject, Map.of()));

		assertThatThrownBy(() -> jdbc.sql("UPDATE history_entry SET action = 'CANCELLED' WHERE subject_id = ?")
			.param(subject)
			.update()).isInstanceOf(DataAccessException.class).hasMessageContaining("never changed");

		jdbc.sql("DELETE FROM history_entry WHERE subject_id = ?").param(subject).update();
		assertThat(entries(subject)).isZero();
	}

	private long entries(UUID subject) {
		return jdbc.sql("SELECT count(*) FROM history_entry WHERE subject_id = ?").param(subject).query(Long.class)
			.single();
	}
}
