package jp.co.highjunk.equipment.api.role.update.item;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemService;
import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * H-04 の日時（詳細設計 role/H-04_権限を変える.md の4章の8「Clock の今」）のテスト。時計を止めて確かめる。
 */
@SpringBootTest
@Transactional
@DisplayName("H-04 権限を変える：日時")
class RoleUpdateItemClockTest {

	static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 2, 3, 4, 5);

	static final LocalDateTime CREATED = LocalDateTime.of(2026, 11, 10, 10, 0, 0);

	@TestBean
	Clock clock;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RoleUpdateItemService service;

	static Clock clock() {
		ZoneId tokyo = ZoneId.of("Asia/Tokyo");
		return Clock.fixed(NOW.atZone(tokyo).toInstant(), tokyo);
	}

	@Test
	@DisplayName("変えた日時は、Clock の今。作った日時は変わらない")
	void updatedAtFromClock() {
		long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES ('時計の確かめ', FALSE, ?, ?)",
				CREATED, CREATED);
		long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

		service.update(new RoleUpdateItemServiceInDto(id, "時計の確かめ", List.of(PermissionCode.LOAN_SELF), 0, userId));

		Map<String, Object> row = jdbc.queryForMap("SELECT created_at, updated_at FROM roles WHERE id = ?", id);
		assertThat(row.get("created_at")).isEqualTo(CREATED);
		assertThat(row.get("updated_at")).isEqualTo(NOW);
	}
}
