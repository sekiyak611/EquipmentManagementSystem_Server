package jp.co.highjunk.equipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * 開発用の備品の SQL（db/devdata-equipment/R__dev_equipment.sql。詳細設計 common.md 4章「開発用の備品」。ZPOP-456）の確かめ。
 * 本物の SQL を、テスト用のデータベース（equipment_test）で流す。SQL の「データベース名が equipment_dev のときだけ」の守りは、
 * このテストのときだけ equipment_test に読み替えて流す（開発用のデータベースには触らない）。書き込みは、テストが終わるたびに元に戻る。
 * 実際の Flyway の置き場所（開発だけに入ること）は、DevDataProfileTest が確かめる。
 */
class DevEquipmentSqlTest extends CriteriaTestBase {

	private static final String SQL_PATH = "db/devdata-equipment/R__dev_equipment.sql";

	@Autowired
	private DataSource dataSource;

	@Test
	@DisplayName("そのままの SQL は、テスト用のデータベース（equipment_test）には、備品を入れない（守り）")
	void doesNotInsertIntoTestDatabase() throws Exception {
		run(sql());

		assertThat(count("SELECT COUNT(*) FROM equipment")).isZero();
	}

	@Test
	@DisplayName("開発用のデータベースの名前に読み替えると、26件（管理中25・廃棄1）入る。管理番号の頭文字は種別の頭文字と同じ")
	void insertsSamples() throws Exception {
		run(asDev(sql()));

		assertThat(count("SELECT COUNT(*) FROM equipment")).isEqualTo(26);
		assertThat(count("SELECT COUNT(*) FROM equipment WHERE status = 'MANAGED' AND disposed_on IS NULL AND deleted_at IS NULL"))
				.isEqualTo(25);
		assertThat(jdbc.queryForList("SELECT management_no, disposed_on FROM equipment WHERE status = 'DISPOSED'"))
				.hasSize(1).first().satisfies(m -> {
					assertThat(m.get("management_no")).isEqualTo("A009");
					assertThat(m.get("disposed_on").toString()).isEqualTo("2026-10-31");
				});
		// 管理番号の頭文字 = 種別の頭文字（種別を別に読んで、Java で突き合わせる）
		Map<Long, String> initials = jdbc.queryForList("SELECT id, initial FROM categories").stream()
				.collect(Collectors.toMap(m -> ((Number) m.get("id")).longValue(), m -> (String) m.get("initial")));
		assertThat(jdbc.queryForList("SELECT management_no, category_id FROM equipment")).allSatisfy(
				m -> assertThat(((String) m.get("management_no")).substring(0, 1))
						.isEqualTo(initials.get(((Number) m.get("category_id")).longValue())));
		// 列：作成日時・更新日時が入り、version は 0、作成者・更新者・最終確認日は空
		assertThat(count("SELECT COUNT(*) FROM equipment WHERE created_at IS NULL OR updated_at IS NULL OR version <> 0"
				+ " OR created_by IS NOT NULL OR updated_by IS NOT NULL OR last_confirmed_on IS NOT NULL")).isZero();
		// モニターには、サイズ・解像度・昇降・ピボット（true と false の両方）が入る。PC は null
		assertThat(count("SELECT COUNT(*) FROM equipment WHERE management_no LIKE 'E%' AND (size IS NULL OR resolution IS NULL"
				+ " OR height_adjustable IS NULL OR pivot IS NULL)")).isZero();
		assertThat(count("SELECT COUNT(*) FROM equipment WHERE management_no LIKE 'E%' AND height_adjustable = FALSE")).isPositive();
		assertThat(count("SELECT COUNT(*) FROM equipment WHERE management_no LIKE 'E%' AND pivot = TRUE")).isPositive();
		assertThat(count("SELECT COUNT(*) FROM equipment WHERE management_no LIKE 'A%' AND (size IS NOT NULL OR height_adjustable IS NOT NULL)"))
				.isZero();
		assertThat(jdbc.queryForObject("SELECT maker FROM equipment WHERE management_no = 'F002'", String.class)).isNull();
		// 入った値そのもの（文字が化けたり、途中で切れたりしていない）
		assertThat(jdbc.queryForMap("SELECT size, resolution, height_adjustable, pivot, maker, model FROM equipment"
				+ " WHERE management_no = 'E001'")).containsEntry("size", "24インチ").containsEntry("resolution", "1920×1200")
						.containsEntry("height_adjustable", true).containsEntry("pivot", true).containsEntry("maker", "EIZO")
						.containsEntry("model", "FlexScan EV2460");
		assertThat(jdbc.queryForMap("SELECT resolution, height_adjustable, pivot FROM equipment WHERE management_no = 'E005'"))
				.containsEntry("resolution", "3840×2160").containsEntry("height_adjustable", false).containsEntry("pivot", false);
		// 貸出は入れない
		assertThat(count("SELECT COUNT(*) FROM loans")).isZero();
		// 全種別に、1件以上入る
		assertThat(count("SELECT COUNT(DISTINCT category_id) FROM equipment")).isEqualTo(6);
	}

	@Test
	@DisplayName("2回流しても増えず、すでにある備品は上書きしない（画面で変えた結果を消さない）")
	void secondRunAddsNothingAndKeepsEdits() throws Exception {
		String dev = asDev(sql());
		run(dev);
		change("UPDATE equipment SET model = '画面で直したモデル', version = version + 1 WHERE management_no = 'A001'");
		run(dev);

		assertThat(count("SELECT COUNT(*) FROM equipment")).isEqualTo(26);
		assertThat(jdbc.queryForObject("SELECT model FROM equipment WHERE management_no = 'A001'", String.class))
				.isEqualTo("画面で直したモデル");
	}

	@Test
	@DisplayName("画面で消した（削除済みの）備品は、当て直すと、同じ管理番号でまた入る。削除済みの行は残る")
	void deletedSampleIsAddedAgain() throws Exception {
		String dev = asDev(sql());
		run(dev);
		change("UPDATE equipment SET deleted_at = NOW() WHERE management_no = 'C001'");
		run(dev);

		assertThat(count("SELECT COUNT(*) FROM equipment WHERE management_no = 'C001'")).isEqualTo(2);
		assertThat(count("SELECT COUNT(*) FROM equipment WHERE management_no = 'C001' AND deleted_at IS NULL")).isEqualTo(1);
	}

	@Test
	@DisplayName("画面で消した（削除済みの）種別には、備品を入れない")
	void skipsDeletedCategory() throws Exception {
		change("UPDATE categories SET deleted_at = NOW() WHERE initial = 'F'");
		run(asDev(sql()));

		assertThat(count("SELECT COUNT(*) FROM equipment")).isEqualTo(24);
		assertThat(count("SELECT COUNT(*) FROM equipment WHERE management_no LIKE 'F%'")).isZero();
	}

	@Test
	@DisplayName("見本の管理番号は、すべて「種別の頭文字（A〜F）＋数字3桁」の形（見本だけの約束。管理番号の形は、本来は自由）")
	void managementNoFormat() throws Exception {
		run(asDev(sql()));

		List<Map<String, Object>> rows = jdbc.queryForList("SELECT management_no FROM equipment");
		assertThat(rows).extracting(m -> (String) m.get("management_no")).doesNotHaveDuplicates()
				.allMatch(no -> no.matches("[A-F][0-9]{3}"));
	}

	private String sql() throws Exception {
		return new String(new ClassPathResource(SQL_PATH).getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	private static String asDev(String sql) {
		assertThat(sql).contains("DATABASE() = 'equipment_dev'");
		return sql.replace("DATABASE() = 'equipment_dev'", "DATABASE() = 'equipment_test'");
	}

	/** SQL を、テストのトランザクションと同じ接続で流す（SET @now の変数も同じ接続に残る） */
	private void run(String sql) throws Exception {
		Connection con = DataSourceUtils.getConnection(dataSource);
		try {
			ScriptUtils.executeSqlScript(con,
					new EncodedResource(new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
		} finally {
			DataSourceUtils.releaseConnection(con, dataSource);
		}
		sqlSession.clearCache();
	}

	private long count(String sql) {
		return jdbc.queryForObject(sql, Long.class);
	}
}
