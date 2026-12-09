# AGENTS.md — AstraNautics 作業ルール

このファイルは、このリポジトリで作業する AI エージェント（および人間の共同作業者）が
必ず守るルールをまとめたものである。**コードを書く前に必ず読むこと。**

---

## 1. 会話ルール

### 1.1 「ask」ルール
ユーザーのメッセージの先頭に **`ask`** と書かれている場合、
**コードは一切書かず、設計・方針・調査結果の"話"だけ**を行う。

- `ask` 付き → ファイルの作成・編集は禁止（ドキュメント `.md` も含めて書かない）
- `ask` 無し → 通常作業。コードもドキュメントも書いてよい
- 判断に迷ったら「書かない」側に倒し、確認する

### 1.2 言語
- 会話・ドキュメントは **日本語** を基本とする
- コード内のコメントは日本語でよいが、識別子（クラス名・メソッド名）は英語

---

## 2. コードを書く前に必ず参照する資料

以下は **必読の参考書**。コードを書くターンでは、着手前にこの3サイトを確認し、
仕様の解釈が最新の実装と食い違っていないかを確かめること。

| # | 資料 | URL | 用途 |
|---|------|-----|------|
| 1 | Create Aeronautics Wiki (Miraheze) | https://createaeronautics.miraheze.org/wiki/Main_Page | ブロック単位の仕様。Simulated / Aeronautics / Offroad の各要素 |
| 2 | Minecraft Guides — Create Aeronautics | https://www.minecraft-guides.com/mod/create-aeronautics/ | 実プレイ検証済みの数値（RPM / SU / kpg / 揚力 / 限界高度）と組み立て手順 |
| 3 | Pixly — How to play Create Aeronautics | https://pixly.gg/blog/how-to-play-create-aeronautics/ | 物理・揚力・推力・操縦の挙動を簡潔にまとめた解説 |
| 4 | YouTube — 【MOD紹介】Create Aeronautics 初心者向け解説（めねず） | https://youtu.be/PHzuKFBk9SA | 物理演算コアの実演（レバー操作 / 建て増し / 分裂 / 持ち上げ / 各機能ブロック） |

補足資料（必要に応じて）:

- Sable（参考実装の物理ライブラリ）: https://modrinth.com/mod/sable
- Create Aeronautics（参考実装）: https://modrinth.com/mod/create-aeronautics

---

## 3. プロジェクトの絶対制約

### 3.1 Create / Create Aeronautics は「使用しない」
本プロジェクトは **完全スタンドアロン** の MOD である。

- ❌ Create を依存にしない（`dependencies` に書かない）
- ❌ Create Aeronautics / Simulated / Offroad / Sable を依存にしない
- ❌ それらの JAR を同梱しない
- ❌ それらのコードをコピー・移植しない
- ❌ それらのテクスチャ・モデル・音声・レシピを流用しない
- ✅ **ゲームデザインの考え方**（グルー→組立→動く構造体、力の可視化など）は参考にしてよい
- ✅ 参考書に書かれた**数値・挙動を仕様として調査**することは自由（著作権の対象ではない）

### 3.2 ライセンス上の理由
- Create Aeronautics 本体のコードは MIT だが **アセットは All Rights Reserved**
- **Sable は PolyForm Shield**（競合製品での利用を禁止）→ コード参照・流用は不可
- Rapier（物理エンジン本体）は Apache-2.0 なので、必要なら利用可能

→ 以上より、**自前実装のみ**がクリーンな唯一の道。設計は「参考書を読んで仕様を書き、
実装は白紙から書く」というクリーンルーム方式で進める。

### 3.3 名前・見た目の独自性
- MOD 名 `AstraNautics`、ブロック名・アイテム名・テクスチャ・レシピはすべて独自
- 参考 MOD の固有名詞（Super Glue, Physics Assembler, Levitite 等）をそのまま使わない

---

## 4. 開発環境（現行）

| 項目 | 値 |
|------|-----|
| ベース | Minecraft **1.20.1** / **Forge** |
| Java | **17** |
| ビルド | Gradle + ForgeGradle 6（公式マッピング） |
| リポジトリ | `Python121212/AstraNautics` |
| ブランチ | `arena/97157212-astranautics`（このブランチのみで作業） |
| マルチプレイ | **最初から対応**（専用サーバー前提・サーバー権威） |
| ワールド高さ | 約 **1,500**（16 の倍数制約 → 1,504 を推奨） |

> 参考 MOD（Create Aeronautics）は NeoForge 1.21.1 専用だが、我々は Create に依存しないため
> **1.20.1 / Forge** を採用する。参考資料は「仕様の参照元」であって「実行環境の制約」ではない。

---

## 5. 作業の進め方

1. ユーザーの `ask` 有無を確認
2. コードを書く場合、上記3サイトを確認
3. 設計に影響する変更は `docs/DESIGN.md` を先に更新
4. 実装 → ビルド確認 → 変更点を日本語で要約
5. 未決事項（`docs/DESIGN.md` の「未決事項」）が絡む場合は、勝手に決めずに確認する

---

## 6. 決定事項（2026-12-08 確定）

- [x] プラットフォーム: **MC 1.20.1 / Forge**（Java 17）
- [x] 依存: **Forge のみ**（Create / Create Aeronautics / Sable 不使用）
- [x] マルチプレイ: **最初から対応**（サーバー権威・専用サーバー）
- [x] 単位系: **SI**（kg / N / m / s）
- [x] 宇宙スケール: **実スケール 1:1**
- [x] 物理エンジン: **完全自前**（逐次インパルス法）
- [x] ワールド高さ: **約 1,500**（16 の倍数制約により 1,504 を推奨）
- [x] 高さの範囲: `-64 〜 1,440`（height 1,504）
- [x] MOD ID: `astranautics` / パッケージ: `com.astranautics`

詳細は [docs/DESIGN.md](docs/DESIGN.md) §6 を参照。

---

## 7. ビルド検証について（重要）

このクラウド作業環境からは **Forge の Maven リポジトリに到達できない**ため、
ここで `gradlew build` を完走させることはできない。

- コードはこの環境で書き、保存する
- コンパイル確認は **GitHub Actions**（ネット接続あり）で行う
- またはユーザーのローカル環境で `./gradlew build` を実行してもらう

→ コードを追加したターンでは、可能なら CI でビルドが通る状態にしておくこと。

