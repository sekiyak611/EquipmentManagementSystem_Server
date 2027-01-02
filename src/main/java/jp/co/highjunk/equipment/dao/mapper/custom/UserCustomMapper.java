package jp.co.highjunk.equipment.dao.mapper.custom;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import jp.co.highjunk.equipment.dao.entity.User;
import jp.co.highjunk.equipment.dao.entity.custom.RoleUserCount;
import jp.co.highjunk.equipment.dao.entity.custom.UserOption;
import jp.co.highjunk.equipment.dao.entity.custom.UserSearchCondition;

/**
 * users の、MyBatis Generator では作れない SQL（手で書く Mapper。CLAUDE.md 4.1・5章）。
 * SQL は src/main/resources/jp/co/highjunk/equipment/dao/mapper/custom/UserCustomMapper.xml に書く。
 */
@Mapper
public interface UserCustomMapper {

	/**
	 * 氏名にキーワードを含むユーザのID（削除済みも含める。C-01 の7章）。
	 * 大文字・小文字を区別せずに探すため LOWER を使い、LIKE の特別な文字を ! で打ち消す。Example では書けないので、手で書く。
	 *
	 * @param keywordPattern LIKE の形（%小文字のキーワード%。% _ ! には ! を付けたもの）
	 */
	List<Long> selectIdsByNameContaining(@Param("keywordPattern") String keywordPattern);

	/**
	 * パスワードを間違えた回数を1増やす（A-01 の4.1）。ロックされていない・削除されていない行だけ。
	 * 「読んで足して書く」だと、同時に間違えたときに回数が減ってしまうので、SQL の中で足す。
	 *
	 * @param id  ユーザのID
	 * @param now 更新日時（今。Clock から取ったもの）。updated_by と version は変えない（詳細設計 A-01 の12章）
	 * @return 増やした行の数（ロック済み・削除済みなら 0）
	 */
	int incrementFailedLoginCount(@Param("id") long id, @Param("now") LocalDateTime now);

	/**
	 * ユーザの行をロックして読む（FOR UPDATE。A-04・A-06）。同じ人への依頼が同時に来たとき、1つずつ処理するために使う。
	 * ロックは、呼んだ側の {@code @Transactional} が終わるまで続く。Example では書けないので、手で書く。
	 *
	 * @param id ユーザのID
	 * @return ユーザのID（いなければ null）
	 */
	Long selectIdForUpdate(@Param("id") long id);

	/**
	 * 削除されていないユーザの行を、ID の小さい順に共有ロックで読む（FOR SHARE。B-02・C-07・I-03・D-02。障害 ZPOP-497）。
	 * 貸出を書き終わるまで、そのユーザが削除されないようにする。ロックは、呼んだ側の {@code @Transactional} が終わるまで続く。
	 * Example では FOR SHARE を書けないので、手で書く。
	 *
	 * @param ids ユーザのID（1つ以上）
	 * @return 削除されていないユーザのID（削除済み・いないものは入らない）
	 */
	List<Long> selectIdsByIdsForShare(@Param("ids") Collection<Long> ids);

	/**
	 * パスワードを新しいものにし、ロックを解き、失敗の回数を0に戻し、すべての端末のログインを切る（A-06）。
	 * locked_at を NULL にするので、Example の updateByExampleSelective（null の列は書き換えない）では書けない。
	 * version は増やさない。削除されたユーザは書き換えない。
	 *
	 * @param id                ユーザのID
	 * @param passwordHash      新しいパスワードのハッシュ（bcrypt）
	 * @param sessionValidAfter この日時より前にログインした端末は切る（今。秒までにそろえたもの。詳細設計 A-06 の12章 No.1）
	 * @param now               更新日時（今）
	 * @return 書き換えた行の数（削除されていれば 0）
	 */
	int updatePassword(@Param("id") long id, @Param("passwordHash") String passwordHash,
			@Param("sessionValidAfter") LocalDateTime sessionValidAfter, @Param("now") LocalDateTime now);

	/**
	 * ログインしている本人が、自分のパスワードを変える（A-07）。この端末以外のログインを切る（session_valid_after）。
	 * A-06 の updatePassword と違い、ロック（locked_at）は解除しない。失敗の回数は、ロックされていなければ 0 に戻す。
	 * 読んだあとにパスワードがほかで変わっていたときは書き換えない（条件に、読んだハッシュを入れる）。version は増やさない。
	 *
	 * @param id                ユーザのID（updated_by にも入れる）
	 * @param expectedHash      読んだときのパスワードのハッシュ（これと同じときだけ書き換える）
	 * @param passwordHash      新しいパスワードのハッシュ（bcrypt）
	 * @param sessionValidAfter この日時より前にログインした端末は切る（今。秒までにそろえたもの）
	 * @param now               更新日時（今）
	 * @return 書き換えた行の数（読んだあとに変わっていた・削除されていれば 0）
	 */
	int changePassword(@Param("id") long id, @Param("expectedHash") String expectedHash,
			@Param("passwordHash") String passwordHash, @Param("sessionValidAfter") LocalDateTime sessionValidAfter,
			@Param("now") LocalDateTime now);

	/**
	 * 条件に合う、削除されていないユーザの数（G-01 の7章）。
	 * 氏名とメールアドレスの「どちらか」に、小文字にそろえて LIKE（ESCAPE '!' 付き）で当てる OR の条件は Example では書けないので、手で書く。
	 */
	long countBySearch(UserSearchCondition condition);

	/**
	 * 条件に合う、削除されていないユーザを、氏名の順（同じなら ID の順）で、limit 件まで読む（G-01 の7章）。
	 * 読む列は id・name・email・role_id・locked_at だけ（パスワードのハッシュなどは読まない）。
	 */
	List<User> selectBySearch(UserSearchCondition condition);

	/**
	 * 借用者の候補を、氏名の順（同じなら ID の順）で、limit 件まで読む（G-07 の7章）。削除されていないユーザだけ。
	 * 氏名とメールアドレスの「どちらか」に、小文字にそろえて LIKE（ESCAPE '!' 付き）で当てる OR の条件と LIMIT は Example では書けないので、手で書く。
	 * 読む列は id・name・email だけ（パスワードのハッシュなどは読まない）。
	 *
	 * @param keywordPattern LIKE の形（%小文字のキーワード%。% _ ! には ! を付けたもの）。null なら keyword で絞らない
	 * @param limit          読む最大の件数
	 */
	List<UserOption> selectOptionsByKeyword(@Param("keywordPattern") String keywordPattern, @Param("limit") int limit);

	/**
	 * 氏名かメールアドレスにキーワードを含むユーザのID（削除済みも含める。D-01 の7章 No.2）。
	 * 大文字・小文字を区別せずに探すため LOWER を使い、LIKE の特別な文字を ! で打ち消す。OR の条件は Example では書けないので、手で書く。
	 *
	 * @param keywordPattern LIKE の形（%小文字のキーワード%。% _ ! には ! を付けたもの）
	 */
	List<Long> selectIdsByNameOrEmailContaining(@Param("keywordPattern") String keywordPattern);

	/**
	 * 削除されていないユーザの数を、権限ごとに数える（H-01 の7章 No.4）。人のいない権限は結果に出ない。
	 * 権限ごとに SQL を出さずに1回で数えるため（N+1 を防ぐ）。Example では GROUP BY を書けないので、手で書く。
	 */
	List<RoleUserCount> countGroupByRoleId();
}
