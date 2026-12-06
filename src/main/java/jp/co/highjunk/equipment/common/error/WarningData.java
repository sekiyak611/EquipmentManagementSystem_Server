package jp.co.highjunk.equipment.common.error;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 警告のときに返す data の形（API設計 2.4.1）。削除などは、まだしていない。
 * 画面は、warning が true なら、完了と扱わず、messages を確認の窓に出す。
 */
@Getter
@AllArgsConstructor
public class WarningData {

	/** いつも true */
	private final boolean warning;

	/** 警告の文（コードではなく、文。API設計 2.4.2） */
	private final List<String> messages;
}
