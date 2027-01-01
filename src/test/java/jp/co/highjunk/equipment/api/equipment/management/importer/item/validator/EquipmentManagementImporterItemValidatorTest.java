package jp.co.highjunk.equipment.api.equipment.management.importer.item.validator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jakarta.validation.Validation;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.CsvErrorException;
import jp.co.highjunk.equipment.common.error.ErrorItem;

/**
 * I-02 の行ごとのチェック（詳細設計 equipment/management/I-02_備品のCSV取り込み.md の6.2）の単体テスト。
 * 境目と、調べない場合を確かめる。コードの付いた誤りは、コードのまま返る（文にするのは共通の部品）。
 */
@DisplayName("I-02 の行のチェック")
class EquipmentManagementImporterItemValidatorTest {

	private static final LocalDate TODAY = LocalDate.of(2031, 1, 1);

	private final EquipmentManagementImporterItemValidator validator = new EquipmentManagementImporterItemValidator(
			Validation.buildDefaultValidatorFactory().getValidator());

	@Test
	@DisplayName("文字数がどれも上限ちょうど、日付がどれも今日（保証期日・廃棄日は購入日と同じ日）：誤りなし")
	void boundariesAreAccepted() {
		EquipmentManagementImporterItemValidatorDto.Row row = row()
				.managementNo("A" + "1".repeat(29))
				.maker("m".repeat(50))
				.model("m".repeat(100))
				.serialNo("s".repeat(100))
				.size("s".repeat(20))
				.resolution("r".repeat(20))
				.note("n".repeat(500))
				.purchasedOnText("x").purchasedOn(TODAY)
				.warrantyUntilText("x").warrantyUntil(TODAY)
				.disposedOnText("x").disposedOn(TODAY)
				.statusText("廃棄").status(EquipmentStatus.DISPOSED)
				.lastConfirmedOnText("x").lastConfirmedOn(TODAY)
				.build();

		assertThatCode(() -> validate(row)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("管理番号が空の行は、種別・重なり・登録済みを調べない")
	void emptyManagementNo() {
		assertThat(messages(row().managementNo("").build(), row().managementNo("").build()))
				.containsExactly("管理番号を入力してください", "管理番号を入力してください");
	}

	@Test
	@DisplayName("管理番号が30文字を超える行は、種別・重なりを調べない")
	void tooLongManagementNo() {
		String tooLong = "Z" + "1".repeat(30);

		assertThat(messages(row().managementNo(tooLong).build(), row().managementNo(tooLong).build()))
				.containsExactly("管理番号は30文字以内で入力してください", "管理番号は30文字以内で入力してください");
	}

	@Test
	@DisplayName("種別がない・ファイルの中の重なり・登録済みは、当てはまれば全部出す")
	void allManagementNoErrors() {
		EquipmentManagementImporterItemValidatorDto.Row row = row().managementNo("ZUSED").build();

		assertThat(messages(row, row)).containsExactly("E00076", "E00054", "E00077", "E00076", "E00054", "E00077");
	}

	@Test
	@DisplayName("購入日が空か形が違う行は、保証期日・廃棄日を購入日と比べない")
	void noComparisonWithoutPurchasedOn() {
		assertThat(messages(row()
				.warrantyUntilText("x").warrantyUntil(LocalDate.of(2000, 1, 1))
				.disposedOnText("x").disposedOn(LocalDate.of(2000, 1, 1))
				.statusText("廃棄").status(EquipmentStatus.DISPOSED)
				.build())).isEmpty();
		assertThat(messages(row()
				.purchasedOnText("bad")
				.warrantyUntilText("x").warrantyUntil(LocalDate.of(2000, 1, 1))
				.build())).containsExactly("E00109");
	}

	@Test
	@DisplayName("管理中・不明の行で廃棄日が入っている：形が違っても、未来でも、「廃棄でない備品に…」だけ")
	void disposedOnForNotDisposed() {
		for (EquipmentStatus status : List.of(EquipmentStatus.MANAGED, EquipmentStatus.MISSING)) {
			assertThat(messages(row().statusText("x").status(status).disposedOnText("bad").build()))
					.containsExactly("E00113");
			assertThat(messages(row().statusText("x").status(status).disposedOnText("x")
					.disposedOn(TODAY.plusDays(1)).build()))
					.containsExactly("E00113");
		}
	}

	@Test
	@DisplayName("管理状態が空か3つ以外の行は、廃棄日は形だけを調べる")
	void disposedOnForUnknownStatus() {
		assertThat(messages(row().statusText("").status(null).disposedOnText("bad").build()))
				.containsExactly("E00111", "E00107");
		assertThat(messages(row().statusText("?").status(null).disposedOnText("x").disposedOn(TODAY.plusDays(1))
				.build()))
				.containsExactly("E00108");
		assertThat(messages(row().statusText("?").status(null).build())).containsExactly("E00108");
	}

	@Test
	@DisplayName("廃棄の行：廃棄日が未来で、購入日より前なら、両方出す")
	void disposedOnBothErrors() {
		assertThat(messages(row()
				.purchasedOnText("x").purchasedOn(TODAY.plusDays(3))
				.statusText("廃棄").status(EquipmentStatus.DISPOSED)
				.disposedOnText("x").disposedOn(TODAY.plusDays(2))
				.build())).containsExactly("E00034", "E00038", "E00094");
	}

	@Test
	@DisplayName("行は、行番号を付けて、渡した順に返す。誤りのない行は出さない")
	void rowNumbers() {
		CsvErrorException e = catchThrowableOfType(CsvErrorException.class,
				() -> validate(row().rowNumber(2).managementNo("").build(), row().rowNumber(3).build(),
						row().rowNumber(9).managementNo("ZX").build()));

		assertThat(e.getErrors()).extracting(ErrorItem::row, ErrorItem::managementNo)
				.containsExactly(org.assertj.core.groups.Tuple.tuple(2, null),
						org.assertj.core.groups.Tuple.tuple(9, "ZX"));
	}

	/** 誤りのない行（管理中の、管理番号だけの行）。 */
	private static EquipmentManagementImporterItemValidatorDto.Row.RowBuilder row() {
		return EquipmentManagementImporterItemValidatorDto.Row.builder()
				.rowNumber(2).managementNo("AOK").maker("").model("").serialNo("").size("").resolution("")
				.heightAdjustableText("").pivotText("").purchasedOnText("").warrantyUntilText("")
				.disposedOnText("").statusText("管理中").status(EquipmentStatus.MANAGED).lastConfirmedOnText("")
				.note("");
	}

	/** 種別の頭文字は A だけ、登録済みの番号は ZUSED だけとして確かめる。 */
	private void validate(EquipmentManagementImporterItemValidatorDto.Row... rows) {
		validator.validateError(new EquipmentManagementImporterItemValidatorDto(Arrays.asList(rows), Set.of("ZUSED"),
				Set.of("A"), TODAY));
	}

	/** 誤りの文（コード）の並び。誤りがなければ空。 */
	private List<String> messages(EquipmentManagementImporterItemValidatorDto.Row... rows) {
		CsvErrorException e = catchThrowableOfType(CsvErrorException.class, () -> validate(rows));
		return e == null ? List.of() : e.getErrors().stream().map(ErrorItem::message).toList();
	}
}
