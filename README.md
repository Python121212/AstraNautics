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

**v0.1.0（Phase 0 / ロード確認用スタブ）**

https://github.com/Python121212/AstraNautics/releases/latest

## 現在の状態（Phase 0）

- [x] Forge 1.20.1 プロジェクト構成
- [x] **読み込み確認用 jar**（MOD がロードされるだけのスタブ）
- [x] MOD アイコン
- [x] 高さ **1,504**（`-64` 〜 `1,440`）のテスト用ディメンション `astranautics:space`
- [ ] 動く構造体（サブレベル）基盤
- [ ] 自前物理コア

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
