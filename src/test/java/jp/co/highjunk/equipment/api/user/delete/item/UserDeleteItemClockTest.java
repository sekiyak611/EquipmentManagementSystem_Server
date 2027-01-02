package jp.co.highjunk.equipment.api.user.delete.item;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;

import jp.co.highjunk.equipment.api.user.delete.item.service.UserDeleteItemService;
import jp.co.highjunk.equipment.api.user.delete.item.service.UserDeleteItemServiceInDto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * G-05 の日時（詳細設計 user/G-05_ユーザを削除する.md の4章の7「deleted_at・updated_at に Clock の今」）のテスト。時計を止めて確かめる。
 */
@SpringBootTest
@Transactional
@DisplayName("G-05 ユーザを削除する：日時")
class UserDeleteItemClockTest {

	static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 2, 3, 4, 5);

	static final LocalDateTime CREATED = LocalDateTime.of(2026, 11, 10, 10, 0, 0);

	@TestBean
	Clock clock;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	UserDeleteItemService service;

	static Clock clock() {
		ZoneId tokyo = ZoneId.of("Asia/Tokyo");
		return Clock.fixed(NOW.atZone(tokyo).toInstant(), tokyo);
	}

	@Test
	@DisplayName("削除した日時と変えた日時は、Clock の今。作った日時は変わらない")
	void deletedAtFromClock() {
		long loginUserId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at) "
				+ "VALUES ('G05-Clock', '時計の確かめ', 'g05-clock@example.com', 2, ?, ?)", CREATED, CREATED);
		long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

		service.delete(new UserDeleteItemServiceInDto(id, loginUserId));

		Map<String, Object> row = jdbc.queryForMap("SELECT created_at, updated_at, deleted_at FROM users WHERE id = ?", id);
		assertThat(row.get("deleted_at")).isEqualTo(NOW);
		assertThat(row.get("updated_at")).isEqualTo(NOW);
		assertThat(row.get("created_at")).isEqualTo(CREATED);
	}
}
