package jp.co.highjunk.equipment.api.user.update.itempassword.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import jp.co.highjunk.equipment.api.user.update.itempassword.model.UserUpdateItemPasswordRestOutDto;
import lombok.RequiredArgsConstructor;

/**
 * G-06 パスワード設定用のリンクを送り直すの業務の処理の中身（詳細設計の4章）。
 * このメソッドには @Transactional を付けない。Slack の送信を、書き込みが確定したあとにするため
 * （書き込みは UserUpdateItemPasswordLinkRegistrar が、自分のまとまりで行う）。
 */
@Service
@RequiredArgsConstructor
public class UserUpdateItemPasswordServiceImpl implements UserUpdateItemPasswordService {

	private static final Logger log = LoggerFactory.getLogger(UserUpdateItemPasswordServiceImpl.class);

	private final UserUpdateItemPasswordLinkRegistrar registrar;

	private final UserUpdateItemPasswordNotifier notifier;

	@Override
	public UserUpdateItemPasswordRestOutDto update(UserUpdateItemPasswordServiceInDto serviceInDto) {
		UserUpdateItemPasswordIssued issued = registrar.register(serviceInDto);

		// 確定したあとで送る（Slack は @Transactional の外。CLAUDE.md 5章）。送れなくても、リンクは取り消さない
		boolean dmSent = notifier.notifyLink(issued.getUser(), issued.getLink());

		// 氏名・メールアドレス・リンクは出さない（API設計 7章）
		log.info("パスワード設定用のリンクを送り直しました（userId={}、操作した人={}、dmSent={}）",
				issued.getUser().getId(), serviceInDto.getLoginUserId(), dmSent);
		return new UserUpdateItemPasswordRestOutDto(dmSent);
	}
}
