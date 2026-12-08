# AstraNautics

ブロックで組んだ船で、大気圏を抜けて、そのまま宇宙へ。
ロード画面なし・実スケールの惑星・軽量な自前物理演算を目指す Minecraft MOD。

> **開発中 / 設計段階**。まだ遊べるビルドはありません。

## 特徴（目標）

- **ブロックで作る乗り物** — グルーで固めて組み立てれば、その上を歩ける構造体になる
- **軽い物理演算** — 物理エンジンは完全自作。ブロック単位ではなく凸包＋スリープ＋別スレッドで戦う
- **シームレス宇宙** — ディメンション切替（ロード画面）なしで大気圏離脱 → 軌道投入
- **現実の宇宙** — 実スケールの惑星、指数大気モデル、軌道力学、真空、再突入
- **宇宙船・宇宙戦艦** — 武装と構造破壊まで

## 依存

**Forge のみ**（Minecraft **1.20.1** / Java **17**）。
Create や Create Aeronautics、Sable は**使用しません**（設計のみ参考）。

**マルチプレイ対応**（専用サーバー前提・物理はサーバー権威）。

## ダウンロード

**v0.5.0（Phase 0 / 組立器 + 当たり判定 + 建て増し）**

https://github.com/Python121212/AstraNautics/releases/latest

## ブロック

### 組立器（Assembler）

金属のパネルにレバーが付いたブロック。専用タブ（AstraNautics）から入手できます。

1. 好きな形にブロックを積む
2. その一部として**組立器**を置く
3. 組立器を**右クリック** → 繋がっているブロック群（上限 512 個）が物理化される

質量はブロック種別から自動計算（木 500kg / 石 2,000kg など）。

### 操作

| 操作 | 動作 |
|---|---|
| 組立器を右クリック | 繋がっているブロックをすべて構造体にする（グルー相当・暫定） |
| **組立器をスニーク＋右クリック** | 仕様どおり「組立器＋真下のブロック」だけを構造体にする |
| **構造体の上の組立器を右クリック** | 構造体を解体してブロックに戻す（元の位置へ復元） |
| **構造体を左クリック（叩く）** | 叩いた点にインパルス。押される／重心から外れると回る |
| `/astranautics unassemble` | 近くの構造体を強制的にブロックへ戻す |
| `/astranautics info` | 質量・高度・速度を表示 |
| 構造体に接してブロックを置く | **建て増し**：置いたブロックが構造体の一部になり、一緒に動く |

構造体には**当たり判定**があり、上に立てる・横から押される・めり込むと押し出されます。

## 現在の状態（Phase 0）

- [x] Forge 1.20.1 プロジェクト構成
- [x] 読み込み確認用 jar（MOD がロードされるだけのスタブ）→ v0.1.0
- [x] MOD アイコン
- [x] 高さ **1,504**（`-64` 〜 `1,440`）のテスト用ディメンション `astranautics:space`
- [x] **専用クリエイティブタブ + 組立器（Assembler）** → v0.3.0
- [x] **当たり判定・打撃インパルス・再クリックで解体** → v0.4.0
- [x] **建て増し**（構造体に接してブロックを置くと、そのまま構造体の一部になる）→ v0.5.0
- [x] **動く構造体（サブレベル）基盤** → v0.2.0
  - 剛体（質量・慣性テンソル・姿勢クォータニオン）
  - 指数大気モデル（SI）と重力の逆二乗則
  - 地形との簡易衝突（接地）
  - サーバー権威の固定ステップ物理 + クライアント同期（生成/更新/消去）
  - 構造体の上に立つプレイヤーの運搬
  - ブロック描画（Phase 0 は 1 ブロックずつ）
- [ ] 自前物理コアの本格化（接触点ソルバ・スリープ・演算LOD）→ Phase 1
- [ ] 接着・組立（グルー / アセンブラ）→ Phase 2

### テスト用コマンド（v0.2.0）

```
/astranautics spawn          # 足元に 7x7 の板（2層）を生成（デバッグ用）
/astranautics unassemble     # 近くの構造体をブロックに戻す
/astranautics spawn 6        # 半径を指定
/astranautics info           # 質量・高度・速度を表示
/astranautics clear          # このディメンションの構造体を全消去
```

生成された構造体の上に乗って、そのまま歩けます（サーバー権威で同期）。


## ビルド

CI（GitHub Actions）でビルドされます。成果物は Actions の Artifacts から取得してください。

ローカルでビルドする場合:

```bash
# Gradle 8.1.1 / JDK 17 が必要
gradle wrapper          # 初回のみ（wrapper はリポジトリに含めていない）
./gradlew build         # => build/libs/astranautics-0.1.0.jar
```

`gradlew` を使わない場合は `gradle build` でも可。

## 動作確認（読み込みテスト）

1. Forge 1.20.1 (47.x) のプロファイルを作成
2. `build/libs/astranautics-0.1.0.jar` を `mods/` に入れて起動
3. ログに `[AstraNautics] 共通初期化: units=SI(kg/N/m/s), ...` が出れば OK

## ドキュメント

| ファイル | 内容 |
|---|---|
| [AGENTS.md](AGENTS.md) | 作業ルール（必読）。参考資料・禁止事項・進め方 |
| [docs/DESIGN.md](docs/DESIGN.md) | 設計書。目標・アーキテクチャ・フェーズ計画・未決事項 |
| [docs/REFERENCES.md](docs/REFERENCES.md) | 参考 MOD の仕様調査メモ（数値・挙動の抽出） |

## 参考資料（仕様の参照元）

- [Create Aeronautics Wiki](https://createaeronautics.miraheze.org/wiki/Main_Page)
- [Minecraft Guides — Create Aeronautics](https://www.minecraft-guides.com/mod/create-aeronautics/)
- [Pixly — How to play Create Aeronautics](https://pixly.gg/blog/how-to-play-create-aeronautics/)

## ライセンス

未定（決定後に追記）。
