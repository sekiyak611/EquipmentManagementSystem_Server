package jp.co.highjunk.equipment.batch.reminder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.calendar.MonthlyConfirmationRule;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.Category;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 催促の対象の備品と宛先を読む（詳細設計 batch/reminder/reminder.md 1.6。機能一覧 7章の3・4・8）。
 * 対象は、管理中・貸出中で、今月確認済みでない備品（B-01 の一覧と同じ条件。3章の No.6）。
 * テーブルごとにまとめて読み、Java で突き合わせる（JOIN を使わない。N+1 を防ぐ）。読むだけ。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReminderTargetCollector {

	private final LoanCriteria loanCriteria;

	private final EquipmentCriteria equipmentCriteria;

	private final UserCriteria userCriteria;

	private final CategoryCriteria categoryCriteria;

	private final MonthlyConfirmationRule monthlyConfirmationRule;

	/** 宛先のまとまりを、ユーザの内部IDの順に返す。1人の備品は、管理番号の順。対象がなければ空。 */
	public List<ReminderTarget> collect() {
		List<Loan> loans = loanCriteria.listLent();
		if (loans.isEmpty()) {
			return List.of();
		}
		Map<Long, Long> borrowerByEquipment = loans.stream()
				.collect(Collectors.toMap(Loan::getEquipmentId, Loan::getUserId));

		List<Equipment> unconfirmed = equipmentCriteria.listManagedByIds(borrowerByEquipment.keySet()).stream()
				.filter(row -> !monthlyConfirmationRule.isConfirmedThisMonth(row.getLastConfirmedOn())).toList();
		if (unconfirmed.isEmpty()) {
			return List.of();
		}
		Map<Long, List<Equipment>> equipmentByUser = unconfirmed.stream().collect(Collectors
				.groupingBy(row -> borrowerByEquipment.get(row.getId()), TreeMap::new, Collectors.toList()));

		Map<Long, User> users = userCriteria.listByIdsIncludingDeleted(equipmentByUser.keySet()).stream()
				.collect(Collectors.toMap(User::getId, Function.identity()));
		Map<Long, String> categoryNames = categoryCriteria
				.listByIdsIncludingDeleted(unconfirmed.stream().map(Equipment::getCategoryId).distinct().toList())
				.stream().collect(Collectors.toMap(Category::getId, Category::getName));

		List<ReminderTarget> targets = new ArrayList<>();
		equipmentByUser.forEach((userId, rows) -> {
			User user = users.get(userId);
			if (user.getDeletedAt() != null) {
				log.warn("削除されているユーザを、催促の宛先から外しました。ユーザの内部ID：{}", userId);
				return;
			}
			List<ReminderItem> items = rows.stream()
					.map(row -> new ReminderItem(row.getId(), row.getManagementNo(),
							categoryNames.get(row.getCategoryId()), row.getMaker(), row.getModel()))
					.sorted(Comparator.comparing(ReminderItem::getManagementNo, String.CASE_INSENSITIVE_ORDER))
					.toList();
			targets.add(new ReminderTarget(userId, user.getEmail(), items));
		});
		return targets;
	}
}
