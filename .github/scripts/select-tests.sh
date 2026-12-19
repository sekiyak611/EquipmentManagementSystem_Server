#!/usr/bin/env bash
# 変えた機能のテストだけを決める（ZPOP-462。CLAUDE.md 6章）。
# 使い方：bash .github/scripts/select-tests.sh [差分の範囲]
#   差分の範囲の初めの値は origin/release/main...HEAD（プルリクエストの、変えたファイル）。
# 出力（1行）：
#   ALL                    … 全件を動かす（機能の外のものを変えたとき、決められないとき）
#   NONE                   … 動かすテストはない（ドキュメントだけを変えたとき）
#   jp.co.highjunk.equipment.api.auth.login.* ...  … 動かすテストの名前（gradlew test --tests に渡す）
# 決め方（テストのパッケージは、本体と同じ形に分けてある。.claude/rules/java.md 4.1）：
#   src/main/java/…/api/<a>/<b>/<c>/…  → テストの api.<a>.<b>.<c> のパッケージ。テストのフォルダがあるいちばん深い所まで下げる
#                                         （例：api/equipment/management/search/item/controller/… → api.equipment.management.search.item.*。
#                                          本体は、controller・service・model・validator の層より上を、API の単位にする。テストのフォルダがなければ、1つずつ上へ戻る）。どれもなければ全件
#   src/test/java/…/api/<a>/<b>/<c>/…  → 同じ
#   ドキュメントだけ（*.md、.claude/） → 動かすテストを足さない
#   それ以外（common・dao・設定・resources・build.gradle・テストの共通部品 testsupport・.github など） → ALL
# 機能のテストを動かすときは、いちばん上の階層のテスト（ArchitectureTest など。構造・マイグレーションの確かめ）も、毎回動かす。
set -euo pipefail

range="${1:-origin/release/main...HEAD}"
# 名前を変えたファイルは、もとの名前も出す（--no-renames）
files="$(git diff --no-renames --name-only "$range")"

if [ -z "$files" ]; then
  echo ALL
  exit 0
fi

base=jp/co/highjunk/equipment
pkg=jp.co.highjunk.equipment
targets=""
add() {
  case " $targets " in
    *" $1 "*) ;;
    *) targets="$targets $1" ;;
  esac
}

# api/<a>/<b>/… のテストのパッケージを足す。引数は、api の下のフォルダの並び（例：equipment/management/search/item/controller）。
# テストのフォルダがあるいちばん深い所までを使う（API 1つの単位。API のパッケージどうしは使い合わないため、その API のテストだけでよい）。
# api/<a> のフォルダもなければ、全件
add_api() {
  local dir="$1"
  while [ -n "$dir" ] && [ "$dir" != "." ]; do
    if [ -d "src/test/java/$base/api/$dir" ]; then
      add "$pkg.api.${dir//\//.}.*"
      return
    fi
    dir="$(dirname "$dir")"
  done
  echo ALL
  exit 0
}

while IFS= read -r f; do
  case "$f" in
    *.md|.claude/*|.gitignore) ;;
    src/main/java/$base/api/*/*/*|src/test/java/$base/api/*/*/*)
      # ファイルの入っているフォルダ（api の下から）
      rest="${f#*/$base/api/}"
      dir="$(dirname "$rest")"
      case "$f" in
        src/main/*)
          # 本体は、API のパッケージの中の層（controller・service・model・validator）より上を、API の単位にする
          # （ArchitectureTest の API_ROOT と同じ切り方。層のフォルダの中のコードも、その API のテスト（*ApiTest）が通る）
          dir="$(echo "$dir" | sed -E 's#(^|/)(controller|service|model|validator)(/.*)?$##')"
          ;;
      esac
      add_api "$dir"
      ;;
    src/test/java/$base/api/*/*)
      # api/<a>/ の直下のテスト
      rest="${f#*/$base/api/}"
      a="${rest%%/*}"
      add "$pkg.api.$a.*"
      ;;
    src/test/java/$base/testsupport/*) echo ALL; exit 0 ;;
    src/test/java/$base/dao/*|src/test/java/$base/common/*)
      # dao・common のテストだけが変わったとき：そのパッケージのテストを動かす
      rest="${f#src/test/java/$base/}"
      add "$pkg.${rest%%/*}.*"
      ;;
    *)
      # いちばん上の階層のテストのクラス（ArchitectureTest など）だけが変わったとき
      if [[ "$f" =~ ^src/test/java/$base/[A-Za-z]+Test\.java$ ]]; then
        add "$pkg.$(basename "$f" .java)"
      else
        echo ALL; exit 0
      fi
      ;;
  esac
done <<< "$files"

targets="${targets# }"
if [ -z "$targets" ]; then
  echo NONE
  exit 0
fi

# 機能のテストを動かすときは、いちばん上の階層のテスト（構造・マイグレーションの確かめ）も、毎回動かす
for t in src/test/java/$base/*Test.java; do
  add "$pkg.$(basename "$t" .java)"
done
echo "${targets# }"
