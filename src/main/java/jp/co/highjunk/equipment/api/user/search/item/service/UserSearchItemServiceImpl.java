package jp.co.highjunk.equipment.api.user.search.item.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import jp.co.highjunk.equipment.api.user.search.item.model.UserSearchItemRestOutDto;
import jp.co.highjunk.equipment.common.text.LikeEscaper;
import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.dao.entity.LoanExample;
import jp.co.highjunk.equipment.dao.entity.Role;
import jp.co.highjunk.equipment.dao.entity.RoleExample;
import jp.co.highjunk.equipment.dao.entity.User;
import jp.co.highjunk.equipment.dao.entity.custom.UserSearchCondition;
import jp.co.highjunk.equipment.dao.mapper.LoanMapper;
import jp.co.highjunk.equipment.dao.mapper.RoleMapper;
import jp.co.highjunk.equipment.dao.mapper.custom.UserCustomMapper;
import lombok.RequiredArgsConstructor;

/**
 * G-01 ユーザを探すの業務の処理の中身（詳細設計 user/G-01_ユーザを探す.md の4・5・7章）。
 * JOIN とサブクエリを使わず、ユーザを先に読み、ページの権限のID・ユーザのIDを集めて、権限の名前と借りている備品の貸出履歴を
 * それぞれ IN で1回で読み、Java で突き合わせる（CLAUDE.md 5章）。
 * 読むだけなので @Transactional は付けない（8章。C-01 と同じ）。
 */
@Service
@RequiredArgsConstructor
public class UserSearchItemServiceImpl implements UserSearchItemService {

	/** 1ページの件数（画面設計 17章、API設計 2.5。G-01 の12章 No.3-2） */
	static final int PAGE_SIZE = 50;

	private final UserCustomMapper userCustomMapper;

	private final RoleMapper roleMapper;

	private final LoanMapper loanMapper;

	@Override
	public UserSearchItemRestOutDto search(UserSearchItemServiceInDto serviceInDto) {
		UserSearchCondition condition = new UserSearchCondition();
		condition.setRoleId(serviceInDto.getRoleId());
		condition.setLockedOnly(serviceInDto.isLockedOnly());
		if (serviceInDto.getKeyword() != null) {
			// keyword の % _ ! は、ふつうの文字として探す（5章の No.3。打ち消しは common.text の部品）
			condition.setKeywordPattern("%" + LikeEscaper.escape(serviceInDto.getKeyword()) + "%");
		}
		condition.setLimit(PAGE_SIZE);
		// int のまま掛けると桁あふれするので、long で計算する（12章の No.10）
		condition.setOffset((long) (serviceInDto.getPage() - 1) * PAGE_SIZE);

		long totalCount = userCustomMapper.countBySearch(condition);
		int totalPages = (int) ((totalCount + PAGE_SIZE - 1) / PAGE_SIZE);
		List<User> users = totalCount == 0 ? List.of() : userCustomMapper.selectBySearch(condition);
		if (users.isEmpty()) {
			// 0件、または最後のページより後ろ。権限・貸出履歴は読まない（7章）
			return new UserSearchItemRestOutDto(List.of(), serviceInDto.getPage(), PAGE_SIZE, totalCount, totalPages);
		}

		// 権限の名前：ページの権限のIDをまとめて1回で読む（削除済みも読む。7章の No.3）
		RoleExample roleExample = new RoleExample();
		roleExample.createCriteria().andIdIn(users.stream().map(User::getRoleId).distinct().toList());
		Map<Long, String> roleNames = new HashMap<>();
		for (Role role : roleMapper.selectByExample(roleExample)) {
			roleNames.put(role.getId(), role.getName());
		}

		// 借りている備品の数：ページのユーザが借りている貸出履歴を1回で読み、ユーザごとに数える（5章の No.8。12章の No.4）
		LoanExample loanExample = new LoanExample();
		loanExample.createCriteria()
				.andUserIdIn(users.stream().map(User::getId).toList())
				.andReturnedOnIsNull()
				.andDeletedAtIsNull();
		Map<Long, Long> loanCounts = loanMapper.selectByExample(loanExample).stream()
				.collect(Collectors.groupingBy(Loan::getUserId, Collectors.counting()));

		List<UserSearchItemRestOutDto.Item> items = users.stream()
				.map(user -> new UserSearchItemRestOutDto.Item(user.getId(), user.getName(), user.getEmail(),
						roleNames.get(user.getRoleId()), loanCounts.getOrDefault(user.getId(), 0L),
						user.getLockedAt() != null))
				.toList();
		return new UserSearchItemRestOutDto(items, serviceInDto.getPage(), PAGE_SIZE, totalCount, totalPages);
	}
}
