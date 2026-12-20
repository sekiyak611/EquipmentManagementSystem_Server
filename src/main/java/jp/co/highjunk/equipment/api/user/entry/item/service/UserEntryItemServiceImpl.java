package jp.co.highjunk.equipment.api.user.entry.item.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import jp.co.highjunk.equipment.api.user.entry.item.model.UserEntryItemRestOutDto;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * G-03 ユーザを登録するの業務の処理の中身（詳細設計 user/G-03_ユーザを登録する.md の4章）。
 * このメソッドには @Transactional を付けない。Slack の送信を、書き込みが確定したあとにするため
 * （書き込みは UserEntryItemRegistrar が、自分のまとまりで行う）。
 */
@Service
@RequiredArgsConstructor
public class UserEntryItemServiceImpl implements UserEntryItemService {

	private static final Logger log = LoggerFactory.getLogger(UserEntryItemServiceImpl.class);

	private final UserEntryItemRegistrar registrar;

	private final UserEntryItemNotifier notifier;

	@Override
	public UserEntryItemRestOutDto entry(UserEntryItemServiceInDto serviceInDto) {
		UserEntryItemRegistered registered = registrar.register(serviceInDto);
		User user = registered.getUser();

		// 確定したあとで送る（Slack は @Transactional の外。CLAUDE.md 5章）。送れなくても、登録は取り消さない
		boolean dmSent = notifier.notifyRegistered(user, registered.getLink());

		// 氏名・メールアドレスは出さない（API設計 7章）
		log.info("ユーザを登録しました（id={}, userCode={}, roleId={}）", user.getId(), user.getUserCode(), user.getRoleId());
		return new UserEntryItemRestOutDto(user.getId(), user.getUserCode(), user.getName(), dmSent);
	}
}
