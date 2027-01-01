package jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan.validator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import jp.co.highjunk.equipment.common.error.CsvErrorException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import jp.co.highjunk.equipment.dao.entity.Equipment;

/**
 * I-03 の行ごとのチェック（詳細設計 equipment/management/I-03_貸出中のCSV取り込み.md の6.2）の単体テスト。
 * 境目と、調べない場合を確かめる。コードの付いた誤りは、コードのまま返る（文にするのは共通の部品）。
 * E00025 だけは日付を入れた文を Validator が作るので、ErrorMessages を偽物にして、渡す値を確かめる。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("I-03 の行のチェック")
class EquipmentManagementImporterItemOnLoanValidatorTest {

	private static final LocalDate TODAY = LocalDate.of(2031, 1, 1);

	private static final LocalDate PREVIOUS = LocalDate.of(2030, 7, 31);

	private static final String USER = "借用花子";

	@Mock
	private ErrorMessages errorMessages;

	@Test
	@DisplayName("貸出日が今日・前回の返却日と同じ日、返却予定日が貸出日と同じ日・なし：誤りなし")
	void boundariesAreAccepted() {
		assertThatCode(() -> validate(
				row("M1").lentOnText("x").lentOn(TODAY).dueOnText("x").dueOn(TODAY).build(),
				row("M2").lentOnText("x").lentOn(PREVIOUS).build()))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("貸出日が前回の返却日の前の日：E00025 を、前回の返却日を yyyy/MM/dd にして作る")
	void beforePreviousReturn() {
		org.mockito.Mockito.when(errorMessages.get("E00025", "2030/07/31")).thenReturn("E00025(2030/07/31)");

		assertThat(messages(row("M2").lentOnText("x").lentOn(PREVIOUS.minusDays(1)).build()))
				.containsExactly("E00025(2030/07/31)");
	}

	@Test
	@DisplayName("貸出日が明日：E00024 だけ（前回の返却日は比べない）")
	void tomorrow() {
		assertThat(messages(row("M1").lentOnText("x").lentOn(TODAY.plusDays(1)).build())).containsExactly("E00024");
	}

	@Test
	@DisplayName("管理番号が空の行は、重なり・備品・管理状態・貸出中・前回の返却日を調べない")
	void emptyManagementNo() {
		assertThat(messages(row("").build(), row("").build())).containsExactly("E00029", "E00029");
	}

	@Test
	@DisplayName("備品がない番号は、管理状態・貸出中・前回の返却日を調べない。ファイルの中の重なりは出す")
	void unknownManagementNo() {
		EquipmentManagementImporterItemOnLoanValidatorDto.Row row = row("NONE").lentOnText("x")
				.lentOn(LocalDate.of(2000, 1, 1)).build();

		assertThat(messages(row, row)).containsExactly("E00079", "E00049", "E00079", "E00049");
	}

	@Test
	@DisplayName("管理中でない・貸出中・重なりは、当てはまれば全部、表の順に出す")
	void allManagementNoErrors() {
		EquipmentManagementImporterItemOnLoanValidatorDto.Row row = row("LENT").build();

		assertThat(messages(row, row)).containsExactly("E00079", "E00096", "E00021", "E00079", "E00096", "E00021");
	}

	@Test
	@DisplayName("借用者：空は E00116、いなければ E00117、2人以上は E00118")
	void borrower() {
		assertThat(messages(row("M1").borrowerKey("").build())).containsExactly("E00116");
		assertThat(messages(row("M1").borrowerKey("知らない人").build())).containsExactly("E00117");
		assertThat(messages(row("M1").borrowerKey("同名").build())).containsExactly("E00118");
	}

	@Test
	@DisplayName("貸出日は1つの文だけ：空は E00119、形の誤りは E00120")
	void lentOnMissingOrBroken() {
		assertThat(messages(row("M1").lentOnText("").lentOn(null).build())).containsExactly("E00119");
		assertThat(messages(row("M1").lentOnText("bad").lentOn(null).build())).containsExactly("E00120");
	}

	@Test
	@DisplayName("返却予定日：形の誤りは E00121。貸出日の前の日は E00026。貸出日が読めない行は前後を調べない")
	void dueOn() {
		assertThat(messages(row("M1").dueOnText("bad").build())).containsExactly("E00121");
		assertThat(messages(row("M1").dueOnText("x").dueOn(LocalDate.of(2030, 11, 30)).build()))
				.containsExactly("E00026");
		assertThat(messages(row("M1").lentOnText("bad").lentOn(null).dueOnText("x").dueOn(LocalDate.of(2000, 1, 1))
				.build())).containsExactly("E00120");
		assertThat(messages(row("M1").lentOnText("").lentOn(null).dueOnText("x").dueOn(LocalDate.of(2000, 1, 1))
				.build())).containsExactly("E00119");
	}

	@Test
	@DisplayName("貸出日が今日より後でも、返却予定日の前後は調べる（12章の No.9）")
	void futureLentOnAndDueOn() {
		assertThat(messages(row("M1").lentOnText("x").lentOn(TODAY.plusDays(2)).dueOnText("x").dueOn(TODAY.plusDays(1))
				.build())).containsExactly("E00024", "E00026");
	}

	@Test
	@DisplayName("誤りのある行だけを、行番号と管理番号を付けて、渡した順に返す。管理番号が空の行は、管理番号を付けない")
	void rowNumbers() {
		CsvErrorException exception = catchThrowableOfType(CsvErrorException.class, () -> validate(
				row("").rowNumber(2).build(),
				row("M1").rowNumber(3).build(),
				row("NONE").rowNumber(9).build()));

		assertThat(exception.getErrors()).containsExactly(ErrorItem.ofCsvRow(2, null, "E00029"),
				ErrorItem.ofCsvRow(9, "NONE", "E00049"));
	}

	/** 誤りのない行（貸出日 2030/12/01、返却予定日なし、借用者は1人に決まる） */
	private static EquipmentManagementImporterItemOnLoanValidatorDto.Row.RowBuilder row(String managementNo) {
		return EquipmentManagementImporterItemOnLoanValidatorDto.Row.builder()
				.rowNumber(2)
				.managementNo(managementNo)
				.borrowerKey(USER)
				.lentOnText("2030/12/01")
				.lentOn(LocalDate.of(2030, 12, 1))
				.dueOnText("");
	}

	/** M1：管理中で履歴なし。M2：管理中で、前回の返却日が PREVIOUS。LENT：廃棄で貸出中。 */
	private void validate(EquipmentManagementImporterItemOnLoanValidatorDto.Row... rows) {
		new EquipmentManagementImporterItemOnLoanValidator(errorMessages)
				.validateError(new EquipmentManagementImporterItemOnLoanValidatorDto(Arrays.asList(rows),
						Map.of("M1", equipment(1L, "MANAGED"), "M2", equipment(2L, "MANAGED"), "LENT",
								equipment(3L, "DISPOSED")),
						Set.of(3L), Map.of(2L, PREVIOUS),
						Map.of(USER, List.of(10L), "同名", List.of(11L, 12L)), TODAY));
	}

	private List<String> messages(EquipmentManagementImporterItemOnLoanValidatorDto.Row... rows) {
		CsvErrorException exception = catchThrowableOfType(CsvErrorException.class, () -> validate(rows));
		return exception.getErrors().stream().map(ErrorItem::message).toList();
	}

	private static Equipment equipment(long id, String status) {
		Equipment equipment = new Equipment();
		equipment.setId(id);
		equipment.setStatus(status);
		return equipment;
	}
}
