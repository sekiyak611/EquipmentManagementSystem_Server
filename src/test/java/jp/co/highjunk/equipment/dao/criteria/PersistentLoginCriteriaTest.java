package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import jp.co.highjunk.equipment.dao.entity.PersistentLogin;
import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * PersistentLoginCriteria（persistent_logins＝ログインしたままにする、の DB の読み書き）のテスト（詳細設計 criteria.md 4.7）。
 */
@DisplayName("PersistentLoginCriteria")
class PersistentLoginCriteriaTest extends CriteriaTestBase {

	private static final LocalDateTime LAST_USED = LocalDateTime.of(2026, 12, 7, 9, 0, 0);

	@Autowired
	PersistentLoginCriteria persistentLoginCriteria;

	@Test
	@DisplayName("insert・findBySeries：足した行を series で読める。ない series は null。同じ series を足すと DuplicateKeyException が通る")
	void insertAndFind() {
		assertThat(persistentLoginCriteria.insert(login("series-1", "a@example.com", "token-1"))).isEqualTo(1);

		PersistentLogin found = persistentLoginCriteria.findBySeries("series-1");
		assertThat(found.getUsername()).isEqualTo("a@example.com");
		assertThat(found.getToken()).isEqualTo("token-1");
		assertThat(persistentLoginCriteria.findBySeries("none")).isNull();
		assertThatThrownBy(() -> persistentLoginCriteria.insert(login("series-1", "b@example.com", "token-2")))
				.isInstanceOf(DuplicateKeyException.class);
	}

	@Test
	@DisplayName("updateBySeries：渡した列（token・last_used）だけ書き換えて 1 を返す。username は変えない。ない series は 0")
	void updateBySeries() {
		persistentLoginCriteria.insert(login("series-1", "a@example.com", "token-1"));
		PersistentLogin change = new PersistentLogin();
		change.setSeries("series-1");
		change.setToken("token-2");
		change.setLastUsed(LAST_USED.plusHours(1));

		assertThat(persistentLoginCriteria.updateBySeries(change)).isEqualTo(1);

		PersistentLogin saved = persistentLoginCriteria.findBySeries("series-1");
		assertThat(saved.getToken()).isEqualTo("token-2");
		assertThat(saved.getUsername()).isEqualTo("a@example.com");
		assertThat(saved.getLastUsed()).isEqualTo(LAST_USED.plusHours(1));
		change.setSeries("none");
		assertThat(persistentLoginCriteria.updateBySeries(change)).isEqualTo(0);
	}

	@Test
	@DisplayName("deleteByUsername・deleteBySeries：その人の行・その series の行だけを消して、件数を返す")
	void delete() {
		persistentLoginCriteria.insert(login("series-1", "a@example.com", "token-1"));
		persistentLoginCriteria.insert(login("series-2", "a@example.com", "token-2"));
		persistentLoginCriteria.insert(login("series-3", "b@example.com", "token-3"));

		assertThat(persistentLoginCriteria.deleteBySeries("series-1")).isEqualTo(1);
		assertThat(persistentLoginCriteria.deleteBySeries("series-1")).isEqualTo(0);
		assertThat(persistentLoginCriteria.deleteByUsername("a@example.com")).isEqualTo(1);
		assertThat(persistentLoginCriteria.deleteByUsername("a@example.com")).isEqualTo(0);
		assertThat(persistentLoginCriteria.findBySeries("series-3")).isNotNull();
	}

	@Test
	@DisplayName("listByUsername：その人の行だけを読む。なければ空（G-05）")
	void listByUsername() {
		persistentLoginCriteria.insert(login("series-1", "a@example.com", "token-1"));
		persistentLoginCriteria.insert(login("series-2", "a@example.com", "token-2"));
		persistentLoginCriteria.insert(login("series-3", "b@example.com", "token-3"));

		assertThat(persistentLoginCriteria.listByUsername("a@example.com"))
				.extracting(PersistentLogin::getSeries)
				.containsExactlyInAnyOrder("series-1", "series-2");
		assertThat(persistentLoginCriteria.listByUsername("none@example.com")).isEmpty();
	}

	@Test
	@DisplayName("deleteBySeriesIn：渡した series の行だけを消して、件数を返す。空なら 0 で、何も消さない（G-05）")
	void deleteBySeriesIn() {
		persistentLoginCriteria.insert(login("series-1", "a@example.com", "token-1"));
		persistentLoginCriteria.insert(login("series-2", "a@example.com", "token-2"));
		persistentLoginCriteria.insert(login("series-3", "a@example.com", "token-3"));

		assertThat(persistentLoginCriteria.deleteBySeriesIn(List.of())).isEqualTo(0);
		assertThat(persistentLoginCriteria.listByUsername("a@example.com")).hasSize(3);

		assertThat(persistentLoginCriteria.deleteBySeriesIn(List.of("series-1", "series-2", "none"))).isEqualTo(2);
		assertThat(persistentLoginCriteria.listByUsername("a@example.com"))
				.extracting(PersistentLogin::getSeries)
				.containsExactly("series-3");
	}

	PersistentLogin login(String series, String username, String token) {
		PersistentLogin row = new PersistentLogin();
		row.setSeries(series);
		row.setUsername(username);
		row.setToken(token);
		row.setLastUsed(LAST_USED);
		return row;
	}
}
