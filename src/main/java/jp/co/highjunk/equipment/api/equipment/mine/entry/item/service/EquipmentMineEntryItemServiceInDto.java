package jp.co.highjunk.equipment.api.equipment.mine.entry.item.service;

import java.time.LocalDate;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * B-02 で Service に渡す値（詳細設計 equipment/mine/B-02_備品を借りる.md の2.5章）。
 * Controller が、RestInDto とログインしている人の内部ID から作る（CLAUDE.md 5章）。
 * 管理中か・貸出中でないかは、チェック用アノテーションにしない。ServiceInDtoChecker は備品の行を押さえる前に動き、
 * その中で読むと、備品を押さえる前に最初の普通の SELECT が起きてしまうため（B-02 の4章・8章・12章の No.12）。
 * ServiceImpl が備品を押さえたあとで読み、Validator で確かめる。
 */
@Getter
@AllArgsConstructor
public class EquipmentMineEntryItemServiceInDto {

	/** 借りる備品のID */
	private final long equipmentId;

	/** 返却予定日（なければ null） */
	private final LocalDate dueOn;

	/** ログインしている人の内部ID（借用者・作った人・変えた人に入れる） */
	private final long loginUserId;
}
