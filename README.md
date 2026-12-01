# AstraNautics

Minecraft **1.20.1 / Forge 47.x** の MOD です。ブロックで組んだ構造物を**そのまま剛体として
切り離し、物理演算で動かします**（Create: Aeronautics / Valkyrien Skies 系）。

- Mod ID `astranautics` / バージョン `3.30.0`
- Minecraft `1.20.1`（`[1.20.1,1.21)`） / Forge `47.x` / Java 17 / **依存は Forge のみ**

![ブロックテクスチャ](docs/images/block_textures.png)

## できること

| 機能 | 一言で | 詳しく |
| --- | --- | --- |
| **物理化** | スイッチの裏側のブロックを質量・慣性・衝突つきの剛体に | [PHYSICS](docs/PHYSICS.md) |
| **分割** | 分断されたら片ごとに別の剛体（面＋塗った浅黄の接着で連結判定） | [PHYSICS](docs/PHYSICS.md#分割と接着v3220) |
| **接着剤** | 物理化**前**にブラシで塗る。塗った範囲が 1 体になる | [PHYSICS](docs/PHYSICS.md) |
| **分解** | ブロックグリッドに整列できたときだけ成功（本家準拠） | [PHYSICS](docs/PHYSICS.md#分解できる条件v3270--グリッドに整列できないと失敗する) |
| **空気力学** | 気球・プロペラ・帆・翼・浮力・水/空気抵抗 | [GUIDE](docs/GUIDE.md#空気力学v360) |
| **駆動系** | 蒸気エンジン → 回転 → プロペラ／車輪 | [GUIDE](docs/GUIDE.md#駆動系v370--エンジンは自分で組む) |
| **操縦・部品** | 回転ブロック・フック・アンカー・レッドストーン | [GUIDE](docs/GUIDE.md) |
| **Ponder** | アイテムの使い方をその場で再生 | [GUIDE](docs/GUIDE.md#ponderv3200--アイテムの使い方をその場で見る) |

## 導入

- ビルド済み jar を `.minecraft/mods/` に入れて Forge 1.20.1 で起動。
  起動ログに `AstraNautics loaded (Minecraft 1.20.1 / Forge)` が出れば成功です。
- 自分でビルドする場合:

```bash
./gradlew build        # => build/libs/astranautics-3.27.0.jar
./gradlew runClient    # 開発用クライアント
python3 tools/gen_textures.py   # テクスチャを作り直す場合
```

CI は GitHub Actions（`.github/workflows/build.yml` でコンパイル＋テスト、`release.yml` で jar を Release に添付）。

## 基本の流れ（5 ステップ）

1. **スイッチを置く** — レバーの面が**表**（自分が見ている面）、置いた面が**裏**。物理化されるのは
   **裏側とスイッチと同じ層**だけです。
2. **必要なら接着剤で固める** — グルーは**物理化する前**の普通のブロックに、ブラシで**範囲を塗ります**
   （本家の Super Glue と同じ手順）。塗らなければ**レバー裏の 1 ブロックだけ**が物理化され、
   そこに 1 つずつ積み増していけます。
3. **スイッチを右クリック** — `物理演算 ON — N ブロックを剛体にしました`。
4. **動かす／壊す／積む** — 短く叩くと動き、長押しでバニラ速度の採掘、ブロックを持って右クリックで増築。
5. **分解する** — 船体の隣にスイッチを置いて右クリック、または船体のスイッチをクリック。
   グリッドに整列していないと失敗して物理体のまま残ります。

## 操作（早見表）

| 操作 | 対象 | 効果 |
| --- | --- | --- |
| 右クリック | スイッチ（ワールド） | 物理演算 ON／OFF（近くの船体があれば分解） |
| 右クリック | 船体のスイッチ | 分解（整列必須） |
| Shift + 右クリック | スイッチ | 状態表示（対象ブロック数・失敗理由） |
| 素手で右クリック | 船体 | ブロック数・質量・速度を表示 |
| 素手で右クリック | 船上のチェスト等 | そのまま開ける（中身も船と一緒に保存） |
| 短く左クリック | 船体 | 叩いて動かす（`physics.punchSpeed`） |
| 左クリック長押し | 船体 | バニラ準拠の採掘（クリエイティブは一瞬） |
| ブロックを持って右クリック | 船体 | 狙った面の外側に増築 |
| 接着剤で右クリック | ブロック／船体 | クリックした所を中心に**範囲を塗る**（半径 3・最大 96 セル）。Shift で同じ範囲を剥がす |

## 分割・接着・分解のルール（要点）

- **間にブロックが無ければ別々**の剛体。斜め（角・辺）で触れているだけでは繋がりません。
- **レバーを引くと、物理化されるのは「レバーの裏の 1 ブロック」＋「そこから塗り伝いに繋がるグルー」**です。
  **塗っていなければ 1 ブロックだけ**、塗れば塗った範囲がまとめて 1 体になります。
  グルー無しで複数の構造があるときは、**それぞれが別々の剛体**として独立に物理計算されます。
- 塗ったセル同士は **4 ブロック以内**で互いに接着するので、間にブロックが無くなっても 1 体のままです。
- **分断されたら**、大きいピースが元のエンティティ（乗員・エンジン状態・チェストの中身を維持）を
  引き継ぎ、残りが新しい剛体になります。`[hull] splitPush` で少し離れて見た目にも分かります。
- **接着は物理化の前**に塗るのが基本（本家の Honey Glue 相当として物理化後にも塗れます）。
  物理化するとグルーは船に移り（マーカーは出なくなり）、分解するとブロックに戻ります。
- **分解は整列が条件**：姿勢が 90° 単位（±1.1°）＋各ブロック中心がセル中心 ±0.25。
  満たさないとレバーが戻り「物理演算 OFF にできません——…」と出て**物理体のまま**です。
  スイッチ破壊・レッドストーン・エラー退避ではブロックを失わないため無条件で戻します。

## コマンド

| コマンド | 内容 |
| --- | --- |
| `/astranautics diag` | 近くのスイッチ・船の一覧（ブロック数・質量・pieces・glue・aligned） |
| `/astranautics pieces` | 船ごとに `blocks= / pieces= / faces= / glue= / aligned=`。`faces=` は面だけの連結数 |
| `/astranautics resplit` | 近くの船をその場で再検査して、分かれているものを分割 |
| `/astranautics watch` | 揺れの切り分け（プレイヤーY と船Y のどちらが動いているか） |

## 設定（`config/astranautics-common.toml`）

| キー | 既定 | 意味 |
| --- | --- | --- |
| `physics.assemblyRadius` | 10 | 組み立てで探索する半径 |
| `physics.maxBlocks` | 512 | 1 つの剛体に入るブロック上限 |
| `physics.punchSpeed` | 2.5 | 叩いたときの撃力 |
| `physics.substeps` | 2 | サブステップ数（軽くしたいなら 1） |
| `physics.solverIterations` | 4 | ソルバ反復回数 |
| `physics.massScale` | 0.55 | 全ブロックの密度の一括倍率 |
| `hull.splitPush` | 0.05 | 分割時にハーフを押し離す速さ（0 で無音） |
| `collisions.shipVsEntity` | true | プレイヤー／Mob と船の衝突 |
| `aerodynamics.balloonLiftPerVolume` | 2.0 | 気球 1 m³ あたりの浮力 |
| `hook.maxMass` | 120 | フックで吊れる質量の上限 |

ほかにも `[sleeping]`（省電力）、`[aerodynamics]`、`[engines]`、`[rotators]`、`[wings]` があります。

## 軽量化・互換性

- 表面ボクセルのみ（コストは体積ではなく表面積）、空間インデックス、ウォームスタート、スリープ、
  可変サブステップ、アロケーションゼロのソルバ。
- 連結・質量・慣性の再計算は**構造が変わったときだけ**（毎 tick は 0）。
- 組み立て対象は**衝突形状を持つブロックなら何でも**（他 MOD の機械・コンテナも可）。
  ブロックエンティティは NBT ごと船に移し、解除時に戻します。保存に失敗した 1 個だけ諦めて続行。
- バニラのワールドを書き換えないので、他 MOD の当たり判定・レッドストーン・チャンクローダに干渉しません。

## トラブルシューティング

| 症状 | 対処 |
| --- | --- |
| スイッチを押しても何も起きない | Shift + 右クリックで状態確認。**接して**ブロックを置く必要あり。ログの `[astranautics]` 行も見る |
| 分割されない | `/astranautics pieces` で `pieces=1` なら「まだ面で繋がっている」＝正常。2 以上なら次 tick か `/astranautics resplit` |
| 接着の跡が空中に残る | v3.28.0 で修正（物理化したグルーは船へ移り、ブロックが無いセルは描かない） |
| 塗ったのに 1 ブロックしか物理化されない | レバー裏のブロックから**塗りが繋がっている**か確認。`/astranautics diag` の `glue=` が 0 なら塗れていない |
| 分解できない | `/astranautics pieces` の `aligned=no` が理由。水平にしてブロックに合わせる |
| 重い（FPS/TPS） | `physics.substeps` を 1、`collisions.shipVsShip` を切る、`physics.maxBlocks` を下げる |
| 地面ごと巻き込まれる | スイッチを地面から離す。`assemblyRadius` / `maxBlocks` を下げる |
| 船の上でガクガクする／すり抜ける | `collisions.shipVsEntity` を確認、`/astranautics watch` で切り分け |

症状ごとの詳細（過去の修正履歴つき）は [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md)。

## 変更履歴（直近）

| 版 | 内容 |
| --- | --- |
| v3.30.0 | **接着剤をブラシに作り直し**（本家 Super Glue 風の範囲塗り＋塗る前のプレビュー）。**塗れば複数ブロックが 1 体／塗らなければレバー裏の 1 ブロックだけ** |
| v3.28.0 | **間にブロックが無ければ分離**（面のみ）。**グルーの跡**が物理化後に残る問題を修正、`resplit` 追加 |
| v3.27.0 | 分解はグリッド整列時のみ成功（本家準拠） |
| v3.26.0 | **接着剤は物理化の前に塗る**仕様へ（`GlueStore`）。分割を「構造が変わったら必ず確認」に |
| v3.25.0 | 接着済みセルを**薄い黄色**でマーク（Create のグルー表示風） |
| v3.24.0 | スイッチの**表裏を修正**、つながっていない部分は**別々の剛体**に |
| v3.23.0 | スイッチの**表裏テクスチャ**と向き（6 方向） |
| それ以前 | [docs/CHANGELOG_ARCHIVE.md](docs/CHANGELOG_ARCHIVE.md)（全文） |

## ドキュメント

| ファイル | 内容 |
| --- | --- |
| [docs/GUIDE.md](docs/GUIDE.md) | 機能ガイド（気球・エンジン・翼・Ponder などの詳しい説明） |
| [docs/PHYSICS.md](docs/PHYSICS.md) | 物理の内部仕様（剛体・衝突・分割・接着・分解条件） |
| [docs/CREATE_AERONAUTICS_REVIEW.md](docs/CREATE_AERONAUTICS_REVIEW.md) | 本家 Create: Aeronautics との突き合わせ（版ごと） |
| [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) | 症状ごとの詳細 |
| [docs/DESIGN_ENGINES.md](docs/DESIGN_ENGINES.md) | エンジン設計案（Mekanism 風の電力） |
| [docs/ROADMAP_CONQUEST.md](docs/ROADMAP_CONQUEST.md) | 構想（惑星・ワープ・主砲） |
| [docs/CHANGELOG_ARCHIVE.md](docs/CHANGELOG_ARCHIVE.md) | 変更履歴の全文 |

## ライセンス

MIT
