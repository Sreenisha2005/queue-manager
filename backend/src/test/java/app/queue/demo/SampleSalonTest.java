package app.queue.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import app.queue.salon.Salon;
import app.queue.salon.SalonDirectory;
import app.queue.salon.ServiceOffering;
import app.queue.salon.StaffMember;
import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import app.queue.shared.TimeRange;
import app.queue.support.IntegrationTest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class SampleSalonTest {

	private static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");

	@Autowired
	SampleSalon sampleSalon;

	@Autowired
	SalonDirectory directory;

	@Autowired
	JdbcClient jdbc;

	@Test
	void isGlowSalonInKolkataPayingInRupees() {
		UUID orgId = sampleSalon.create("glow-details");

		Salon salon = directory.bySlug("glow-details");
		assertThat(salon.orgId()).isEqualTo(orgId);
		assertThat(salon.name()).isEqualTo("Glow Salon");
		assertThat(salon.zone()).isEqualTo(KOLKATA);
		assertThat(salon.currency()).isEqualTo("INR");
	}

	@Test
	void createsFourServicesAndThreeStylists() {
		UUID orgId = sampleSalon.create("glow-four");

		assertThat(directory.services(orgId)).extracting(ServiceOffering::name, ServiceOffering::duration,
				ServiceOffering::buffer, ServiceOffering::priceMinor)
			.containsExactly(
					tuple("Beard trim", minutes(20), minutes(5), 30000L),
					tuple("Facial", minutes(45), minutes(10), 150000L),
					tuple("Hair colour", minutes(60), Duration.ZERO, 250000L),
					tuple("Haircut", minutes(45), Duration.ZERO, 60000L));
		assertThat(directory.services(orgId).stream()
			.flatMap(s -> directory.qualifiedStaff(orgId, s.id()).stream())
			.map(StaffMember::displayName)
			.distinct()
			.sorted()).containsExactly("Priya", "Ravi", "Sana");
	}

	@Test
	void onlyPriyaAndRaviCutHair() {
		UUID orgId = sampleSalon.create("glow-cut");

		assertThat(whoCanDo(orgId, "Haircut")).containsExactly("Priya", "Ravi");
		assertThat(whoCanDo(orgId, "Hair colour")).containsExactly("Priya", "Sana");
		assertThat(whoCanDo(orgId, "Beard trim")).containsExactly("Ravi");
		assertThat(whoCanDo(orgId, "Facial")).containsExactly("Sana");
	}

	@Test
	void everyoneWorksTenToEightEveryDay() {
		UUID orgId = sampleSalon.create("glow-hours");
		LocalDate monday = LocalDate.of(2027, 1, 11);

		for (StaffMember stylist : directory.qualifiedStaff(orgId, serviceNamed(orgId, "Haircut").id())) {
			for (int i = 0; i < 7; i++) {
				LocalDate day = monday.plusDays(i);
				assertThat(directory.workingTimes(orgId, stylist.id(), day)).as("%s on %s", stylist.displayName(), day)
					.containsExactly(new TimeRange(ZonedDateTime.of(day, LocalTime.of(10, 0), KOLKATA).toInstant(),
							ZonedDateTime.of(day, LocalTime.of(20, 0), KOLKATA).toInstant()));
			}
		}
	}

	@Test
	void twoSampleSalonsAreIndependent() {
		UUID a = sampleSalon.create("glow-a");
		UUID b = sampleSalon.create("glow-b");

		assertThat(a).isNotEqualTo(b);
		assertThat(directory.bySlug("glow-a").orgId()).isEqualTo(a);
		assertThat(directory.bySlug("glow-b").orgId()).isEqualTo(b);
		assertThat(directory.services(a)).extracting(ServiceOffering::id)
			.doesNotContainAnyElementsOf(directory.services(b).stream().map(ServiceOffering::id).toList());
		ServiceOffering haircutA = serviceNamed(a, "Haircut");
		assertThat(directory.qualifiedStaff(b, serviceNamed(b, "Haircut").id())).extracting(StaffMember::id)
			.doesNotContainAnyElementsOf(directory.qualifiedStaff(a, haircutA.id()).stream().map(StaffMember::id).toList());
		assertThatThrownBy(() -> directory.service(b, haircutA.id())).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
	}

	@Test
	void withoutASamplePasswordNobodyCanSignIn() {
		UUID orgId = sampleSalon.create("glow-no-logins");

		assertThat(jdbc.sql("SELECT count(*) FROM membership WHERE org_id = ?").param(orgId).query(Long.class).single())
			.isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM staff_member WHERE org_id = ? AND user_id IS NOT NULL")
			.param(orgId).query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM app_user WHERE email LIKE '%@glow-no-logins.example'")
			.query(Long.class).single()).isZero();
	}

	@Test
	void noSampleSalonOutsideTheDevProfile() {
		assertThatThrownBy(() -> directory.bySlug("glow")).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
	}

	private List<String> whoCanDo(UUID orgId, String service) {
		return directory.qualifiedStaff(orgId, serviceNamed(orgId, service).id()).stream().map(StaffMember::displayName).toList();
	}

	private ServiceOffering serviceNamed(UUID orgId, String name) {
		return directory.services(orgId).stream().filter(s -> s.name().equals(name)).findFirst().orElseThrow();
	}

	private static Duration minutes(int minutes) {
		return Duration.ofMinutes(minutes);
	}
}
