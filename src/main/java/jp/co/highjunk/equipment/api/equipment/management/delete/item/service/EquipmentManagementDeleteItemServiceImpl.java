package jp.co.highjunk.equipment.api.equipment.management.delete.item.service;

import java.time.Clock;
import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.management.delete.item.validator.EquipmentManagementDeleteItemValidator;
import jp.co.highjunk.equipment.api.equipment.management.delete.item.validator.EquipmentManagementDeleteItemValidatorDto;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.EquipmentExample;
import jp.co.highjunk.equipment.dao.mapper.EquipmentMapper;
import lombok.RequiredArgsConstructor;

/**
 * C-05 備品を削除するの業務の処理の中身（詳細設計 equipment/management/C-05_備品を削除する.md の4章）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementDeleteItemServiceImpl implements EquipmentManagementDeleteItemService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentManagementDeleteItemServiceImpl.class);

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final EquipmentManagementDeleteItemValidator validator;

	private final EquipmentMapper equipmentMapper;

	private final Clock clock;

	@Override
	@Transactional
	public void delete(EquipmentManagementDeleteItemServiceInDto serviceInDto) {
		// 備品の行を押さえてから（FOR UPDATE）貸出中かを確かめるので、確かめから削除までの間に、貸出を足されない（C-05 の8章）
		serviceInDtoChecker.check(serviceInDto);

		long id = serviceInDto.getId();
		Equipment equipment = equipmentMapper.selectByPrimaryKey(id);
		// 警告のとき（廃棄・不明で、警告を見ていない）は、ここで WarningException が出て、削除せずに終わる（まだ書き換えていない）
		validator.validateWarning(new EquipmentManagementDeleteItemValidatorDto(
				EquipmentStatus.valueOf(equipment.getStatus()), serviceInDto.isWarningConfirmed()));

		LocalDateTime now = LocalDateTime.now(clock);
		Equipment row = new Equipment();
		row.setDeletedAt(now);
		row.setUpdatedAt(now);
		row.setUpdatedBy(serviceInDto.getLoginUserId());
		// 削除するときも version を1増やす（C-05 の5章 No.7。S-09 で編集中の人が保存したとき、409 になる）
		row.setVersion(equipment.getVersion() + 1);

		EquipmentExample example = new EquipmentExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		// 行を押さえているので、0件にはならない。念のため、0件なら見つからない扱いにする
		if (equipmentMapper.updateByExampleSelective(row, example) == 0) {
			throw new NotFoundException();
		}
		log.info("備品を削除しました（id={}, managementNo={}）", id, equipment.getManagementNo());
	}
}
