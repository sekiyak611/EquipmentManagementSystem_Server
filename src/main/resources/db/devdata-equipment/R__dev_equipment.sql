-- 開発用の備品（開発（dev）のときだけ当てる。テスト（test）・本番（prod）には入らない）。
-- 備品を登録する画面がまだなく、借りる画面（S-06）などを本物のサーバーで試せないため（詳細設計 common.md 4章「開発用の備品」。ZPOP-456）。
-- 置き場所は db/devdata-equipment。application-dev.yml の spring.flyway.locations にだけ足している。
-- テストの設定（application-test.yml）には足さない（API のテストは、備品が空のデータベースから始める前提のため）。
-- 管理番号が同じで、削除されていない備品が、まだなければ入れる。あれば何もしない（上書きしない）。
-- 種別は、種別のIDが同じで削除されていない行があるときだけ入れる（画面で種別を消したあとに、消えた種別に備品がつかないため）。
-- R__ で始まるファイルは、Flyway が、初めて当てるときと、中身が変わったときだけ当てる（起動のたびではない）。
-- 当て直すと、足りない行だけ入る（画面で消した備品は、削除されているので、同じ管理番号でまた入る）。
-- 念のための守り：データベースの名前が開発用（equipment_dev）のときだけ入れる（equipment_test でも入れない）。
-- 管理番号の頭文字は、種別の頭文字（V2 の最初のデータ：PC=A、ヘッドセット=B、マウス=C、カメラ=D、モニター=E、アダプタ=F）に合わせる。
-- 種別のID：1 PC、2 ヘッドセット、3 マウス、4 カメラ、5 モニター、6 アダプタ。
-- 管理中25件、廃棄1件（A009。S-06 の一覧に出ないことを確かめる）。最終確認日・購入日・シリアルNo・メモ・作成者・更新者は入れない。
-- 管理番号を比べるときは、文字の比べ方（照合順序）をテーブルの列と同じにする（UNION ALL の表は、接続の照合順序になるため）。

SET @now = CONVERT_TZ(UTC_TIMESTAMP(), '+00:00', '+09:00');

INSERT INTO equipment (management_no, category_id, maker, model, size, resolution, height_adjustable, pivot,
                       status, disposed_on, created_at, updated_at)
SELECT dev.management_no, dev.category_id, dev.maker, dev.model, dev.size, dev.resolution, dev.height_adjustable, dev.pivot,
       dev.status, dev.disposed_on, @now, @now
FROM (
    SELECT 'A001' AS management_no, 1 AS category_id, 'Dell' AS maker, 'Latitude 5440' AS model, NULL AS size, NULL AS resolution, NULL AS height_adjustable, NULL AS pivot, 'MANAGED' AS status, NULL AS disposed_on
    UNION ALL
    SELECT 'A002', 1, 'Dell', 'Latitude 5440', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'A003', 1, 'Lenovo', 'ThinkPad X1 Carbon', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'A004', 1, 'Lenovo', 'ThinkPad X1 Carbon', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'A005', 1, 'HP', 'ProBook 450 G10', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'A006', 1, 'HP', 'ProBook 450 G10', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'A007', 1, 'Apple', 'MacBook Air 13', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'A008', 1, 'Apple', 'MacBook Pro 14', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'E001', 5, 'EIZO', 'FlexScan EV2460', '24インチ', '1920×1200', TRUE, TRUE, 'MANAGED', NULL
    UNION ALL
    SELECT 'E002', 5, 'EIZO', 'FlexScan EV2460', '24インチ', '1920×1200', TRUE, FALSE, 'MANAGED', NULL
    UNION ALL
    SELECT 'E003', 5, 'EIZO', 'FlexScan EV2760', '27インチ', '2560×1440', TRUE, TRUE, 'MANAGED', NULL
    UNION ALL
    SELECT 'E004', 5, 'Dell', 'U2723QE', '27インチ', '3840×2160', TRUE, FALSE, 'MANAGED', NULL
    UNION ALL
    SELECT 'E005', 5, 'Dell', 'U2723QE', '27インチ', '3840×2160', FALSE, FALSE, 'MANAGED', NULL
    UNION ALL
    SELECT 'E006', 5, 'LG', '27UP850N', '27インチ', '3840×2160', TRUE, TRUE, 'MANAGED', NULL
    UNION ALL
    SELECT 'E007', 5, 'BenQ', 'GW2480', '24インチ', '1920×1080', FALSE, FALSE, 'MANAGED', NULL
    UNION ALL
    SELECT 'E008', 5, 'ASUS', 'ProArt PA248QV', '24インチ', '1920×1200', TRUE, TRUE, 'MANAGED', NULL
    UNION ALL
    SELECT 'C001', 3, 'Logicool', 'MX Master 3S', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'C002', 3, 'Logicool', 'MX Master 3S', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'C003', 3, 'Logicool', 'M331 SILENT', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'C004', 3, 'Microsoft', 'Bluetooth Mouse', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'B001', 2, 'Jabra', 'Evolve2 65', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'B002', 2, 'Logicool', 'H390', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'D001', 4, 'Logicool', 'C920n', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'F001', 6, 'Anker', 'PowerExpand 8-in-1', NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'F002', 6, NULL, NULL, NULL, NULL, NULL, NULL, 'MANAGED', NULL
    UNION ALL
    SELECT 'A009', 1, 'Dell', 'Latitude 7420', NULL, NULL, NULL, NULL, 'DISPOSED', '2026-10-31'
) AS dev
WHERE DATABASE() = 'equipment_dev'
  AND EXISTS (
    SELECT 1 FROM categories c WHERE c.id = dev.category_id AND c.deleted_at IS NULL
  )
  AND NOT EXISTS (
    SELECT 1 FROM equipment e
    WHERE e.management_no COLLATE utf8mb4_ja_0900_as_cs_ks = dev.management_no COLLATE utf8mb4_ja_0900_as_cs_ks
      AND e.deleted_at IS NULL
  );
