package jp.co.highjunk.equipment.api.user.search.itemdetails.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;

/**
 * G-02 の ServiceImpl の、HTTP では作れない場面のテスト（詳細設計 user/G-02_ユーザ1人を返す.md の7章・12章の No.4）。
 * 確かめたあとに、読み込みの結果が null になる場面は、同じトランザクションの中では起きないので、Criteria を偽物にして作る。
 * ふつうの動き（成功・404・権限など）は、UserSearchItemDetailsApiTest で確かめている。
 */
@DisplayName("G-02 UserSearchItemDetailsServiceImpl（読み込みが null のとき）")
class UserSearchItemDetailsServiceImplTest {

	@Test
	@DisplayName("確かめたあとに読み込みの結果が null：500 にせず、NotFoundException（404）を投げる")
	void nullAfterCheckIsNotFound() {
		ServiceInDtoChecker checker = mock(ServiceInDtoChecker.class);
		UserCriteria userCriteria = mock(UserCriteria.class);
		when(userCriteria.findById(42L)).thenReturn(null);
		UserSearchItemDetailsServiceImpl service = new UserSearchItemDetailsServiceImpl(checker, userCriteria);
		UserSearchItemDetailsServiceInDto serviceInDto = new UserSearchItemDetailsServiceInDto(42L, 1L);

		assertThatThrownBy(() -> service.searchDetails(serviceInDto)).isInstanceOf(NotFoundException.class);
		verify(checker).check(serviceInDto);
		verify(userCriteria).findById(42L);
	}
}
