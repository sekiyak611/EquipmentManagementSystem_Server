package jp.co.highjunk.equipment.api.role.entry.item;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.role.entry.item.service.RoleEntryItemService;
import jp.co.highjunk.equipment.api.role.entry.item.service.RoleEntryItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;

/**
 * H-03 の日時（詳細設計 role/H-03_権限を作る.md の4章の7「Clock の今」）のテスト。時計を止めて確かめる。
 */
@SpringBootTest
@Transactional
@DisplayName("H-03 権限を作る：日時")
class RoleEntryItemClockTest {

	static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 2, 3, 4, 5);

	@TestBean
	Clock clock;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RoleEntryItemService service;

	static Clock clock() {
		ZoneId tokyo = ZoneId.of("Asia/Tokyo");
		return Clock.fixed(NOW.atZone(tokyo).toInstant(), tokyo);
	}

	@Test
	@DisplayName("作った日時と変えた日時は、Clock の今")
	void timestampsFromClock() {
		long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);

		long id = service.entry(new RoleEntryItemServiceInDto("時計の確かめ", List.of(PermissionCode.LOAN_SELF), userId))
				.getId();

		Map<String, Object> row = jdbc.queryForMap("SELECT created_at, updated_at FROM roles WHERE id = ?", id);
		assertThat(row.get("created_at")).isEqualTo(NOW);
		assertThat(row.get("updated_at")).isEqualTo(NOW);
	}
}
