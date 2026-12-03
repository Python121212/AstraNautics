# Create: Aeronautics との突き合わせ

本家 Create: Aeronautics（＋ Sable）の**公開仕様・ガイド**と、この MOD の実装を**版ごとに**
突き合わせた記録です。「本家はこう書いてある / こちらはこうした」を残すのが目的なので、
実装の説明というより**判断の理由**が中心です。

* 概要・操作は [README](../README.md)、物理の内部仕様は [PHYSICS.md](PHYSICS.md)
* 各節の見出しにある版は、その仕様合わせを入れたリリースです（最新は v3.27.0 = §12）
* 未実装・意図的に違う点は「この MOD」列に明記しています

---

土台の Sable / Create Simulated / Create Offroad も含め、**一次情報から読み直して**突き合わせています。
参照した資料:

- Create Aeronautics Wiki（Miraheze）の各ブロックページ — Propeller bearing / Symmetric Sail /
  Hot Air Burner / Hot Air Envelope / Steam Vent / Levitite / Gyroscopic propeller bearing /
  Torsion Spring / Contraption Diagram
- Sable（CurseForge / Modrinth）と Create Aeronautics の解説記事（質量表・単位 kpg / pN）
- 派生 MOD（Aeronautics Entity Damage、SableImpact、Sable: Destructive、Create Propulsion）が
  公開している**式**は、本家の内部値の裏付けとして使いました

「本家の数字」と「この MOD の数字」を並べ、**合っているもの / あえて変えているもの / 足りないもの**を
はっきりさせるのが目的です。

---

## 1. 全体構造

| | Create: Aeronautics | AstraNautics |
| --- | --- | --- |
| 版 / 前提 | NeoForge 1.21.1、Create + **Sable** 必須 | Forge 1.20.1、**追加依存なし** |
| 物理 | Sable（Rust の **Rapier** エンジンを JNI 越しに） | `physics/` 以下に**自作**の剛体ソルバ（`RigidBody` / `ShipPhysics` / 接触点キャッシュ / 可変サブステップ） |
| 構造物の持ち方 | **sub-level**（ブロック・block entity・エンティティごと別空間で生かしたまま動かす） | **ボクセル構造体**（`ShipStructure`）を 1 体の剛体として保持。block entity は NBT ミラー |
| 組み立て | スーパーグルー / ハニーグルー → **物理アセンブラのレバー** | **物理トグルスイッチ**を右クリック（グルー不要）。スイッチに連結した塊が組み上がる |
| 解除 | 任意のアセンブラで解除 | 船体のスイッチを右クリック（船体に置いたスイッチも可） |
| 単位 | 質量 **kpg**、力 **pN** | 質量 = 相対密度 × `massScale`、力 = 質量 × ブロック/秒² |

> Sable の sub-level 方式は「動いている船の上でチェストを開き、レッドストーンが動き、別の船が載る」
> ことを可能にします。こちらは同じ体験を**ブロックをワールドから抜いて自前で保持する**方向で解いています
> （代償として、船の上のバニラのレッドストーンや block entity の tick は自前で面倒を見る必要がある）。

---

## 2. ブロック仕様の対応表

### 2.1 飛行（Aeronautics 本体）

| Create: Aeronautics | 本家の仕様 | AstraNautics | 状態 |
| --- | --- | --- | --- |
| **Propeller bearing** | 回転力を背面から受けてプロペラを回す。推力は帆の枚数と回転数に比例。**右クリックで推力方向を設定**、回転頭を右クリックで組み立て/解除。**トルクを生まない**例外あり | `propeller` + `shaft` / `cogwheel` / `flywheel` / `steam_engine` の回転網。船上で右クリック ON/OFF、`FACING` が推力方向 | 実装済み（v3.13 で**帆**を追加） |
| **帆（windmill sail / symmetric sail）** | 2 枚以上でプロペラ成立。推力 ∝ 帆^1.5、最高速 ∝ √帆。対称帆は迎角でのみ揚力を生む（＝図では "Drag"） | `sail`（帆布）。プロペラに触れて連なる帆を数え、**推力 n^1.5 / 最高速 √n** | **v3.13 で実装**（下記 3.2） |
| **Andesite / Smart propeller** | 見た目違い・制御付きのプロペラ | — | 未実装（優先度 B） |
| **Hot Air Burner** | レッドストーンで熱気を供給。**設定パネルで 5〜500 m³**、信号強度で線形にスケール。燃料不要。複数台で同じ袋を共同充填 | `balloon` + 圧力式の浮力（燃料式ではない） | **v3.13 で体積モデルへ**（下記 3.3） |
| **Steam Vent** | ボイラーの蒸気で熱気を供給。**50〜5000 m³**、ボイラー 1 段で 625 m³ 相当。重い（最低 7 kpg） | — | 未実装（優先度 B。`steam_engine` の燃料系と接続する余地あり） |
| **Hot Air Envelope（16 色）** | 染料で染色（同色なら周囲へ波及）。**密閉された内部空気だけが浮く**、上から充填、穴があればそこまで。**上に乗ると跳ねて落下ダメージ無効**（スニーク中は無効）。シャフトを包んで気密化 | `balloon`（単色）。v3.13 から**密閉体積**で浮く | 体積モデル実装。**染色・跳ね返り・シャフト気密化は未実装** |
| **Levitite / Pearlescent Levitite** | **反重力 10 kpg** + 低速域だけの特殊 Drag。作成は加熱攪拌 → 火で硬化（ソウルファイアで Pearlescent） | — | 未実装（優先度 A。実装は簡単で見栄えがする） |
| **Gyroscopic propeller bearing** | プロペラを**最大 12° 傾けて**上向きに補正し、復元トルクを生む。**256 RPM で 0.05 rad/tick**（低回転ほど速い）。レッドストーンで固定 | — | 未実装（優先度 A。姿勢安定の要） |

### 2.2 構造・操作（Simulated 本体）

| Create: Simulated | 本家の仕様 | AstraNautics | 状態 |
| --- | --- | --- | --- |
| Physics Assembler | グルーで選んだ塊を構造化。レバーを引く。解体はどのアセンブラでも可 | **物理トグルスイッチ**（v3.2 でアセンブラを削除し一本化） | 実装済み（意図的に別方式） |
| Swivel Bearing | 任意軸の首振り（回転ヘッドに付けた構造物を回す） | `yaw_rotator` / `pitch_rotator`（15° 刻みダイヤル、レッドストーンで駆動） | 実装済み（別方式） |
| Rope Winch / Rope Connector | ロープで離れた構造物を繋ぎ、巻き上げる | `hook`（物理化した船体を吊って持ち運ぶ、v3.12） | **簡易版**。ロープの描画・長さ制限・2 点間の拘束は未実装 |
| Iron Handle | 構造物を手で押す・引く。**ルーウィンチの「動かす」手段** | 左クリックの撃力（叩くと動く/転がる） | 実装済み（別方式） |
| Directional Gearshift / Analog Transmission | レッドストーンで回転の伝達・遮断・反転、アナログ変速 | `RotationalNetwork`（`GEAR` のみ軸を曲げられる、ON/OFF はレバー） | 部分実装。**変速・反転は未実装** |
| Torsion Spring | 回転を**指定角度で止める**。無入力で 0° に戻る。レッドストーンで戻りを止める。コンパレータで角度を読める | `yaw_rotator` / `pitch_rotator`（絶対角へ回る） | 近似。**トルク制限・バネ戻り・コンパレータ出力は未実装** |
| Portable Engine | 燃料で回転を出す（色違い多数） | `steam_engine`（燃料 + スロットル 0–4、coal/charcoal/…） | 実装済み |
| Steering Wheel / Throttle Lever | 操縦入力（回転数・推力） | — | 未実装（優先度 A。**翼とセットで**） |
| Physics sensors（Laser / Velocity / Altitude / Gimbal / Optical） | レッドストーンに計測値を出す。※**レッドストーンで船を操作する**ための入力系 | 船上レッドストーン（v3.11）+ レバー + ロテーター | **計測系が無い**（優先度 A。船内自動化の鍵） |
| Contraption Diagram | **力の可視化**（重力・抗力・浮力・推力・揚力・磁力）、総質量・重心、視点回転 | 素手右クリックで質量/浮力/推力/体積/帆数をチャットに表示（v3.13） | **簡易版**。矢印の 3D 可視化は未実装（優先度 A） |
| Redstone Magnet / Auger / Nameplate / Plunger Launcher / Docking Connector | 磁力・搬送・名板・発射・ドッキング | — | 未実装（優先度 B/C） |

### 2.3 陸上（Offroad）

| Create: Offroad | AstraNautics |
| --- | --- |
| Wheel Mount / Tires / Borehead Bearing / Rockcutting Wheel | 未実装。地面上の船は摩擦で転がるだけ（タイヤ・サスペンションなし） |

---

## 3. 計算式

### 3.1 気圧

本家:

```
bar(y) = e^(-0.004 (y - 63))
```

本 MOD（`Aerodynamics.airPressure`）:

```
p(y) = clamp(e^(-falloff (y - 63)), 0, 4),  falloff = 0.004（[aerodynamics] pressureFalloff）
```

同じ式・同じ基準高さ 63。**上に余裕を持たせている**（海面下で厚くなる分と、`falloff=0` の設定）。
揚力・推力・抗力すべてに掛かるので、「浮力 = 重量」になる高度で自然に止まる = 天井。

### 3.2 プロペラ推力

本家:

```
F      = v · C_T · n^1.5 · (1 − V/airflow) · bar
airflow = √n · v · C_A
C_T = 0.2（config）      C_A = 0.05（config）      n = 帆の枚数
V   = 船の速度の、プロペラ法線方向成分
```

読み解き:

- 推力は**回転数 v に比例**（止まっていれば 0）
- **帆を増やすと推力は n^1.5、最高速は √n** で伸びる → 「帆を増やす = 重い物を持ち上げる」方向に効く
- `1 − V/airflow` が 0 になる速度が実質の最高速。`airflow ∝ v` なので、**回転数を上げると最高速も上がる**

本 MOD（v3.13、`Aerodynamics.applyThrust`）:

```
thrust  = propellerThrust · p · n'^1.5/2^1.5 · power · (1 − V/airflow)
airflow = propellerAirflow · √(n'/2) · power
n'      = max(1, sails)（0〜16 に clamp）
power   = 1 + engineThrustBoost · min(1, rpm/rpmMax)      （蒸気エンジンの回転数）
propellerThrust = 80, propellerAirflow = 24, engineThrustBoost = 2（最大 3 倍）
```

本家との**意図的な違い**:

1. **帆 0 枚でも止まらない**。本家は回転が無ければ推力 0 ですが、こちらは「右クリックで ON」の
   プロペラ単体でも飛ぶ設計なので、帆 0〜1 枚を **0.35 倍の「ファン」**として残しています
   （既存の建築を壊さないため）。2 枚で 1.0 = 定格。
2. `power` が推力と**最高速の両方**に掛かる（本家の v と同じ役割）。エンジンを積むほど速く・強く。
3. 推力の作用点は既定で**重心**（本家の「プロペラはトルクを生まない」例外に相当）。
   `propellerTorque = true` で船上の位置に作用させ、モーターボートのように旋回させられます。

### 3.3 気球（熱気）の浮力

本家（`Hot_Air_Envelope` / `Hot_Air_Burner` / `Steam_Vent` の記事、v3.21.0 で再確認）:

- **袋（envelope）単体は浮かない。** 浮くのは袋に**密閉された空気**が**熱気**になった分だけで、
  その量は**ブロック数**に比例し、浮力は**気圧**に比例する
- 熱気を入れるのは **hot air burner**（または Steam Vent）。バーナーは**レッドストーンで動き、
  燃料は不要**
- 1 台のバーナーの上限は**設定パネルで 5〜500 m³**。実際に充填される量は**信号強度に比例**する。
  「袋の大きさには依存しない」= 500 m³ 設定・信号 1 でも 25 m³ の袋は満杯になる
- **複数台**置くと、同じ袋に対して**充填速度と総量の両方**が増える
- 熱気は**上から下へ**充填される。5 層の袋の 3 層目に穴があれば、上の 2 層しか熱気にならない
- 袋が気密でないと（envelope の欠け）空気が漏れる
- 袋は**染色**でき（16 色）、**上に落ちると跳ね返って落下ダメージなし**（スニーク中は跳ねない）、
  **シャフトを包んで気密を保てる**

本 MOD（v3.21.0）:

```
capacity   = burnerMaxVolume · signal/15            （1 台あたり、5〜500 m³）
target     = min(袋の密閉体積, Σ capacity)
hotAir     += fillRate · activeBurners · dt         （加熱、既定 40 m³/s・台）
hotAir     -= coolRate · dt                         （冷却、既定 10 m³/s）
liftUnits  = min(袋の密閉体積, hotAir) · balloonLiftPerVolume
lift       = liftUnits · g · p(y)
```

| 本家の規則 | この MOD | 備考 |
| --- | --- | --- |
| 袋単体では浮かない | **実装**（`balloonBurner`、既定 true） | `false` で旧挙動（袋＝満杯） |
| バーナーはレッドストーンで動く・燃料不要 | **実装** | 船上レッドストーン（`HullRedstone.strengthAt`）と外部信号の両方を読む |
| 上限 5〜500 m³ を設定 | **config** `burnerMaxVolume`（既定 500） | ブロックごとの設定パネル GUI は無し（config で代用） |
| 信号強度に比例 | **実装**（`HotAir.capacity`） | 信号 1 で 500/15 ≈ 33 m³ → 25 m³ の袋は満杯（本家と同じ） |
| 複数台で速度と総量が増える | **実装** | 台数ぶん充填速度が上がる |
| 加熱は徐々に | **実装**（`hotAirFillRate`） | 冷却（`hotAirCoolRate`）は加熱より遅い＝慣性がある |
| 上から下へ充填・穴の位置で途中まで | **未実装**（気密でなければ 0 のまま） | 均一充填として扱う（近似） |
| 染色 16 色 | 未実装 | 見た目の話なので後回し（ロードマップ A） |
| 落下すると跳ねる・落下ダメージなし | **実装**（`BalloonBlock#updateEntityAfterFallOn`） | スニーク中は跳ねない |
| シャフトを包んで気密 | 未実装 | 袋の壁は balloon のみ |
| Steam Vent でも加熱 | 未実装 | 蒸気エンジン連携はロードマップ B |

検証は `HotAirTest`（8 件: 信号→容量、25 m³ が信号 1 で満杯、加熱/冷却の速度と上限、
袋の体積で頭打ち、満杯なら従来と同じ浮力）。

### 3.4 抗力・水面

本家: 抗力は速度²、気球（envelope）は嵩張るので 1 個あたり `0.33 · p · v` の線形抵抗も加算。

本 MOD（`Aerodynamics.applyAirDrag`）:

```
drag = airDrag · p · A(v方向の断面積) · v²  +  balloonDrag · p · (気球ブロック数) · v
Δv   = min(0.8, drag · tick / mass)                 ← 速度に直接掛ける（サブステップ非依存）
```

- 断面積 `A` は船体の AABB を進行方向へ射影（`crossSection`）
- 水面は**排水体積**（沈んだボクセル + 密閉空気 × 浸水率）× `waterDensity` で浮かせ、浸水率に比例した減衰
- 本家の「Levitite の低速域だけの Drag」に相当する特殊抵抗は未実装

### 3.5 質量

| グループ | Sable（本家, kpg） | AstraNautics（相対密度, ×0.55） |
| --- | --- | --- |
| 超軽量（羊毛・葉・フェンス・ドア・トラップドア） | **0.25** | 羊毛 0.25 / 葉・草花 0.15 |
| 軽量（板材・原木・階段・チェスト） | **0.5** | 板材 0.6 / 原木 0.7 / 階段 0.45 |
| 標準（その他の固体） | **1** | 土砂 1.4 / ガラス 0.8 |
| 重量（石・丸石・玄武岩・黒曜石） | **2** | 石系 2.2（黒曜石は 9） |
| 超重量（鉄ブロック・金床などの貯蔵ブロック） | **4** | 鉄 7 / 銅・ダイヤ 6.5 / ネザライト 9 / 金 12 |

- **方向性は一致**（貯蔵ブロックは普通の 4 倍前後、石は普通の 2 倍）。こちらは材質を細かく見る分だけ粒度が高い
- 質量は `physics.massScale`（既定 0.55）で**比率を保ったまま**一括変更できます
- 単位は本家の kpg / pN ではなく、こちらは「1 ブロックあたりの相対密度」。表示もそのまま

### 3.6 ジャイロ（未実装・仕様のメモ）

```
最大傾斜 12°, 256 RPM で 0.05 rad/tick ≈ 2.9°/tick（低回転ほど速い）
レッドストーンで固定（＝傾けない）+ 通常のプロペラとして動作
```

実装するなら: 上向きのプロペラについて、機体の上方向とワールド上方向の差分だけ推力を傾け、
`applyImpulseAt` を**重心より上/下**に与える（＝復元トルク）。傾斜量に上限 12°、補間速度は RPM の関数。

---

## 4. テクスチャ制作

### 4.1 本家（Create 系）の慣習

- **16×16 PNG**、ブロック 1 種 = 1 ファイル。`blockstates` + `models/block` で面を振り分け、
  ケーシング系は「側面 = ケーシング、上下面 = 機構」の 2〜3 枚で表現
- **パレットは 5〜7 階調**。同系色の明暗だけで立体を作り、色数を増やさない
- **光源は左上**。上面が最も明るく、側面は上端 1px が明るく下端 1px が暗い
- **1px の暗いアウトライン**で、背景に紛れてもブロックとして読める
- ワーキングパーツにだけ**アクセント色**（銅・真鍮・発光色）。動く場所がひと目で分かる
- 状態違いは**別テクスチャ + blockstate のバリアント**（例: `*_on`、`*_lit`、`*_linked`）
- アニメーションは `.png.mcmeta`（縦長フレーム）。エミッシブや CTM は使わない
- 色違い（sail / envelope の 16 色）は**染料で切り替わる別ブロック**（item color ではなくブロック差し替え）

### 4.2 AstraNautics のパイプライン

- すべて 16×16 を **Python（zlib + struct）で直接書き出す**（Pillow 不可の環境）
- **v3.14.0 で全 28 枚を `tools/gen_textures.py` からの生成に統一**した。
  `Canvas`（`rect` / `line` / `disc` / `ring` / `bevel` / `outline` / `speckle`）と
  素材ランプ `PALETTE` の上に、ブロックごとの関数（`shaft_side`, `cogwheel_end`, …）を置く形。
  手描きの画素データは持たず、**意味の分かる部品（ケーシング・歯・リベット・ダイヤル）の
  組み合わせ**として書くので、後から全ブロックの色や陰影を一括で直せる
- すべての機械は**共通のケーシング**（暗い鉄板 +  Speckle + ベベル）に載り、動く部分だけが
  鋼（シャフト / はずみ車 / プロペラ / アンカー / フック）、真鍮（歯車 / ロテーター）、
  銅（蒸気エンジン）で描かれる。だから壁一面に並べても 1 台の機械に見える
- **v3.13 でハウススタイルを明文化**（`tools/gen_textures.py` の docstring と `PALETTE`）:
  素材 1 種 = 明暗 5 階調、左上光源、1px アウトライン、アクセント色 1 つ、傷はノイズ（±4〜9）だけ
- 失敗と分かっているやり方（再挑戦しない）:
  - **距離場だけで形を作る**（葉・羽根が蝶ネクタイになる）
  - 数式の縞だけで木目・布目を出す（板・布に見えない）
  - 1 枚に情報を詰め込む（16px では潰れる）
- 有効だったやり方:
  - **文字グリッドで形を手書き**し、輪郭・ハイライトを自動で付ける（`hook` のフック、`hook_top` のリング + リベット）
  - 布は「2 色の横糸 + 縦の縫い目 1px + 上下の縁」だけ。情報を足すほど布に見えなくなる
  - 金属は「外周ベベル + 4 隅リベット + 中央の機構」で 3 種を使い分ける

### 4.3 新ブロックを足すときの手順（チェックリスト）

1. `block/<Name>.java` — プロパティ（`MapColor` / `SoundType` / `lightLevel` / `noOcclusion`）
2. `ModBlocks` / `ModItems` / `ModCreativeTabs` / `PonderRegistry` に登録
3. `blockstates/<name>.json`（状態ごとのバリアント）、`models/block/<name>.json`、`models/item/<name>.json`
4. `loot_tables/blocks/<name>.json`、`recipes/<name>.json`、必要なら `mineable/*` タグ
5. `textures/block/<name>.png`（+ 状態違い・`.mcmeta`）
6. `lang/en_us.json` / `ja_jp.json`（`block.*`、`message.*`、`ponder.*.<item>.title.N` / `.body.N`）
7. `BlockMasses` に材質ルール（名前 or タグ）。無くても硬度フォールバックで重さは付く
8. `docs/PHYSICS.md` と README に仕様、必要なら JUnit（純粋関数に切り出してから）

---

## 5. 操作方法

| 操作 | 本家 | AstraNautics |
| --- | --- | --- |
| 組み立て | グルー → アセンブラのレバー | スイッチを右クリック |
| 解体 | アセンブラ | 船体のスイッチを右クリック |
| 物を動かす | アイアンハンドルを持って右クリック / ルーウィンチ | 短い左クリック（撃力）、`hook` で吊る |
| ブロック破壊 | バニラ準拠（レンチで瞬間回収も） | バニラ準拠の左長押し（クリエイティブは一瞬）。**レンチ回収は無い** |
| 増築 | グルーで接着 | ブロックを持って右クリック |
| プロペラ | 背面に回転入力、頭を右クリックで組み立て。**側面右クリックで方向設定** | 船上で右クリック ON/OFF、設置時の向きが推力方向、`sail` で強化 |
| 数値の確認 | エンジニアゴーグル / Contraption Diagram | 素手右クリック（質量・速度・浮力・推力・体積・帆）、`/astranautics diag` |
| 設定 | ブロック側面のパネルを長押し | ロテーターのダイヤル画面、コンフィグ |
| 色 | 染料（同色なら周囲へ波及） | 未対応 |

**足りない操作系**: レンチ相当（瞬間回収）、ゴーグル相当（注視で数値）、染色、船内センサー →
レッドストーン、操縦輪 / スロットル。

---

## 6. 差分とロードマップ

### S（次の 1〜2 版でやる）

1. ~~**翼と迎角**~~ — v3.18.0 完了。~~**分割と接着**~~ — v3.22.0 完了（下の 9 章）
2. **ジャイロ式安定**（Gyroscopic propeller bearing 相当、3.6 の式）
3. **力の可視化**（Contraption Diagram 相当）: 矢印 + 総質量 + 重心。データは `Aerodynamics.summarise` で揃いつつある
4. **船内センサー**（速度・高度・傾斜 → 船上レッドストーン）: v3.11 の `HullRedstone` に**出力**を足すだけ

### A

5. ~~**気球の充填過程**~~ — v3.21.0 でバーナー・信号強度・加熱/冷却を実装（上から充填は近似）
6. **Levitite**（反重力 10 kpg）
7. **染色**（sail / balloon / hot air envelope の 16 色）
8. **レンチ相当**（スニーク + 右クリックでブロック化して回収）

### B

9. Steam Vent（ボイラー連携）、Portable Engine の色違い、Torsion Spring の角度制限とコンパレータ出力、
   アナログ変速・反転、ロープ（`hook` の本格版：2 点拘束・描画）、衝突ダメージ
   （`damage = 係数 × (質量/1000) × (速度/10)^2` の形が公開されている）

### C（やらない / 別 MOD の領分）

10. タイヤ・サスペンション（Offroad 相当）、搬送系（Auger）、名板、ドッキング

---

## 7. v3.13.0 で実際に変えたこと

| 変更 | 内容 | 検証 |
| --- | --- | --- |
| 気球 = 熱気バーナー（v3.21.0） | `HotAir` の純粋関数 + `PhysicsShip#tickHotAir`。袋が満杯なら従来と同じ浮力 | `HotAirTest` 8 件 |
| 気球 = 密閉体積 | `HullVolume.enclosedAirCells`（envelope だけを壁とする洪水探索）。浮力 = 体積 × `balloonLiftPerVolume` × 気圧。`balloonAirtight=false` で旧方式 | `HullVolumeTest` に 6 ケース追加（密閉 / 穴 / 木の外殻 / 内部ブロック / 中実 / 殻なし） |
| 帆（`astranautics:sail`） | プロペラに触れて連なる帆を 4 ブロックまで数え、推力 `n^1.5/2^1.5`、最高速 `√(n/2)` | `PropellersTest`（2 枚 = 1.0、0 枚 = 0.35、4 枚 = 2√2、上限 16） |
| 推力の最高速 | `airflow` にエンジン回転数 `power` を掛け、回転数を上げると最高速も上がる（本家の `airflow ∝ v`） | 既存 `AerodynamicsTest`（`thrustFactor` の純粋関数）は不変 |
| 状態表示 | 素手右クリックで「重量 / 浮力 / 推力 / 気球 m³ / 帆の枚数」と、**気球が密閉されていない**警告 | — |
| テクスチャ | `sail.png`（帆布）を追加、`tools/gen_textures.py` に **PALETTE とハウススタイル**を明文化 | 目視 |
| 質量 | 帆布・気球を布（0.25）として扱う | `BlockMassesTest`（既存の比の性質は不変） |

## 8. v3.18.0 で本家仕様に合わせたこと（重さと出力）

ユーザー指示「**Create Aeronautics と同じ仕様にしてください**」に対して、本家の一次資料
（`Propeller_bearing`, `Symmetric_Sail`, `Contraption_Diagram`）と突き合わせた結果です。

### 8.1 結論：本家の式に質量項は無い

本家の推力 `F = v·C_T·n^1.5·(1−V/airflow)·bar` にも、対称帆の揚力にも、**質量の項はありません**。
重さは運動方程式 `a = F/m` の分母にだけ入ります。つまり「重いほど出力が落ちる」のではなく
「同じ出力でも重いほど加速しない・同じ速度では支えきれない」が本家の挙動です。

この MOD の全出力を監査した結果:

| 出力 | 式 | 質量項 | 判定 |
| --- | --- | --- | --- |
| プロペラ推力 | `thrust = 80·p·(n/2)^1.5·power·(1−V/airflow)` | 無し | 本家準拠（変更不要） |
| 気球の浮力 | `lift = m³·2.0·p` | 無し | 本家準拠（変更不要） |
| 空気抗力 | `v *= 1 − drag·p·tick/m` | **分母にのみ** | 本家準拠 |
| 翼（v3.17.0 まで） | `L = liftGain·p·v²·sin(2(δ+6°))`、上限 `mass·1.5` | **上限が質量比例** | ✗ 本家と違う → 修正 |

v3.17.0 の翼は「ダイヤルの角度へ機体を飛ばす」サーボ的なモデルで、上限を質量で切っていたため
**重い機体では翼の出力そのものが小さく**なっていました。これを本家の対称帆モデルへ置き換えました。

### 8.2 対称帆モデル（`physics/Wings.java`）

本家 `Symmetric_Sail` の記述（迎え角 0° では揚力ゼロ、迎え角があるときのみ揚力。図では Drag と表示）
をそのまま式にしています。

```
s    = −(n · v̂)                                  迎え角の sin（機体の姿勢＋ダイヤル）
q    = p(y) · |v|²                                 動圧
F    = q·liftGain·2s√(1−s²)·n_perp − q·dragGain·(0.08+s²)·v̂
```

* **平板は 0° で揚力ゼロ**（本家と同じ。v3.17.0 の「6° の下駄」は撤去）
* **力の式に質量が入らない**。重さは `F/m` だけ
* 力は**ブロック位置**に加わる（本家の「プロペラはトルクを生まない」に対する翼の扱いと同じく、
  重心から離れた翼は機体を回す）。尾翼の垂直板は風見鶏、重心上の板は回さない
* 抗力は本家の図の "Drag" に相当。`0.08`（板を縁で切るとき）+ `sin²α`（真横）

### 8.3 本家との違い（意図的）

| 項目 | 本家 | この MOD | 理由 |
| --- | --- | --- | --- |
| 帆 0〜1 枚 | プロペラ不成立 | 0.354 倍の「ファン」 | 既存の建築を壊さない（v3.13.0 から不変） |
| 推力の `C_T` | 0.2（config） | `propellerThrust = 80`（等価な係数） | 既存バランスを変えない |
| 翼の揚力係数 | 図の読み取り | `sin(2α)`（平板の理論値） | 数値が無いため理論式で代用 |
| サーボ（停船時のスナップ） | 無し | `rotators.snapSpeed` 未満でターンテーブル | 停めた機体の向きを合わせる操作を残す |

### 8.4 検証

`WingsTest` を全面的に書き換え（13 件）: 0° で揚力ゼロ / 板は縁でも抗力を生む / `sin(2α)` の
ピークが 45° / 機首上げだけで揚力が出る / ダイヤル ±15° が蝶番角 / 無風で無力 / 垂直板は
ヨーを戻す（風見鶏）/ 重心上の板は回さない / 速度² / **同じ翼力で質量 10 倍なら加速度 1/10** /
`liftMass` の勘定。

---

## 9. v3.22.0 で本家仕様に合わせたこと（構造の分割と接着）

### 9.1 本家の挙動（一次資料から）

| 本家 | 出典 | この MOD |
| --- | --- | --- |
| `Physics Assembler` は**接着されたブロック**を物理オブジェクト（sublevel）にする | Physics Assembler（Miraheze / Fandom） | 物理トグルスイッチは**連結ブロック**を組み立てる（従来どおり） |
| **contraption が分断されたら、それぞれが別々の contraption になる** | Fandom「Physics Assembler」: "When a Contraption is physically split, each half will split into its own Physics Contraption." | `HullGraph.components` で連結成分を求め、2 つ以上なら**別エンティティに分割** |
| 分かれた 2 つは **Slime Ball で 1 つに戻せる** | Pixly の解説: "a Slime Ball merges any two back into one" | **未実装**（候補。今は接着剤で事前に繋ぐ） |
| 接着は Super Glue / Honey Glue。**2 か所を指定して領域を作る**（Ctrl+スクロールで面ごとに伸縮、Alt で空中に角） | 本家ガイド | クリック 2 点で**ボンド**（面ではなくセル 2 つを結ぶ）。最大 4 ブロックまで離せる |
| 組み立て時は**斜めの接触も取り込む**ことがある | 本家ガイド "Blocks touching on diagonal edges get pulled in too" | 組み立ては面のみ（従来の BFS）。**分割も面のみ**。斜めは糊で補う想定 |

### 9.2 分割の実装

* `physics/HullGraph`: 純粋関数。`components(cells, bonds)` / `retain(bonds, cells)` / `touches` / `Bond`
* `PhysicsShip.breakVoxelAt` → 連結成分が 2 つ以上なら `splitHull`
  * 大きいピースが元のエンティティ（ID・乗員・エンジン状態を維持）
  * 残りのピースは新しい `PhysicsShip`。位置は `position + R·(com_i − com_old)`、速度は `v + ω × r_i`
  * 熱気は袋の体積比、`blockEntities`・`EngineState`・接着はセル単位で移譲
  * 乗員は新しいピースの AABB に入っていれば乗り換え
* 接着は船の NBT（`Glue`）。同期パケットは増やしていない

### 9.3 検証

`HullGraphTest`（9 件）: 5 連の真ん中を壊すと 2 ピース / 大きいピースが先頭 / ギャップ越しの
接着で 1 ピース / 端点の消えたボンドは無視 / Bond の正規化 / 斜めは繋がらない / 斜めも接着なら繋がる /
3×3 のリングは 1 ピース / 到達距離の境界。

---

## 10. v3.23.0 で本家仕様に合わせたこと（スイッチの表裏）

本家の `Physics Assembler` は「**自分自身と、自分の真下のブロック**」を組み立ての起点にし、
そこから Super/Honey Glue の領域へ広がります（Miraheze / Fandom の Physics Assembler の項）。
つまり**接している面が決まっている**＝レバーの向きで「どこから組むか」が決まる、という設計です。

| 本家 | この MOD（v3.23.0） |
| --- | --- |
| アセンブラは**自分と真下**を起点にする | スイッチは**裏面の隣 1 マス**を起点にする（裏＝置いたときに接していた面） |
| レバーは上面、構造は下面（向きが固定） | `facing`（6 方向）で自由。**レバーの面が表**、その逆が裏 |
| 表裏の見分けは形（レバーの有無） | **テクスチャを分けた**（表＝レバー＋ランプ、裏＝ボルト付き座金、側面＝無地） |
| 組み立てた範囲は 1 つの contraption | **つながっていない部分は別々の剛体**（v3.24.0）。スイッチは橋にならない |
| 分断されたら別の contraption | v3.22.0 で実装（連結成分ごとに分割） |
| Slime Ball で 2 つを合体 | 未実装（接着剤で事前に繋ぐ） |

### 10.1 範囲の規則

* **裏半球**: `(pos − switch)·back ≥ 0`。スイッチと同じ層と、その後ろだけ。
  表（レバー側）のブロックはワールドに残る
* **別のスイッチは入らない**: 隣の構造を飲み込まない
* 裏側に何も無ければ `Reason.NO_BACK`（「スイッチの裏側にブロックがありません」）

### 10.2 検証

`ShipAssemblerTest`（12 件）: 裏面だけ取り込む / 表側は入らない（`behind` の境界）/
スイッチを囲む甲板はスイッチの層で切れる / 別のスイッチは飲み込まない / 斜めは繋がらない /
半径 / 上限 / 空のシード / **隙間をあけた 2 つの山は 2 つの船**（`pieces`）/
1 つの山は 1 つの船 / スイッチ単体も 1 つの剛体 / 表は裏の逆。

---

## 11. v3.26.0 で本家仕様を見直したこと（グルーは物理化の**前**に塗る）

### 11.1 見直しの結論（一次資料の再確認）

| 本家 | 出典 | この MOD（v3.26.0） |
| --- | --- | --- |
| 手順は「**ビルドしてグルーで固める → Physics Assembler のレバーを引く**」。グルーは**物理化前の普通のブロック**に塗る | 本家ガイド（Pixly の手順解説）: "Build the vehicle and glue it. Select every block with Create's Super Glue, or with Honey Glue… Pull the assembler's lever." | **グルーはワールドのブロックに塗る**（`GlueStore`）。組み立て時に船へ引き継ぐ |
| グルーで固めたブロックが 1 つの contraption | Fandom「Physics Assembler」 | 組み立ての flood fill が**ボンドの相手も引き込む**ので、隙間越しでも 1 体 |
| グルーは**ブロックに残る**／組み立て後は必須ではない（1 ブロックを物理化してから増築すればグルー不要） | Reddit の実践談（2026-05） | 分解するとブロックは元のセルに戻り、`GlueStore` のボンドもそのまま。物理化後に塗ることも可能（Honey Glue 相当） |
| contraption が分断されたら、それぞれが独立した contraption になる | Fandom「Physics Assembler」 | **構造が変わったら次の tick に必ず連結を確認**（`splitCheckPending`）。採掘経路の特別扱いをやめた |
| 分解は**ブロックグリッドに整列できたときだけ**成功し、できないと物理体のまま失敗する | Fandom「Physics Assembler」 | 未実装（現状は常に分解。次版の候補） |
| 組み立て時に**斜めの接触も取り込む** | 本家ガイド | 面＋グルーのみ（斜めだけでは繋がらない）。26 近傍へ広げるかは未決 |

「分割が起きない」という報告への対応として、**推測で 1 行直すのをやめ**、①分割を不変条件に、
②目に見える形（`hull.splitPush` の小さな押し離し＋チャット＋ログ）、③切り分け用の
`/astranautics pieces`（`pieces=1` なら面で繋がっている＝分割されないのが正しい）を入れました。

### 11.2 変更点

* 新規 `physics/GlueStore`（`SavedData`、ファイル `astranautics_glue.dat`）
  * `add` / `remove` / `removeTouching` / `within` / `partnersOf` / `near`、保存形式は `GlueCodec`
* `item/GlueItem`
  * `useOn` で**ワールドのブロック**に塗る（2 クリック、`GLUE_REACH` まで、スニークで剥がす）
  * 船体セルへの塗布（Honey Glue 相当）は従来どおり `PhysicsShip#interact` から同じ処理へ
* `block/entity/ShipAssembler`
  * `floodFill(..., GlueStore)` が**ボンドの相手を引き込む**（`maxBlocks` と半径は守る）
  * `pieces(found, switch, back, bonds)` でグルー越しの 2 か所を 1 体に
  * ピースごとに `PhysicsShip#adoptGlue`（ローカル座標へ変換）
  * `preview` もグルー込みの数を返す
* `entity/PhysicsShip`
  * `splitCheckPending` / `splitIfDisconnected` / `connectedPieces` / `markSplitCheck`
  * 破壊されたセルのグルーは `GlueStore` からも消す
  * 分割時に `[astranautics] hull <id> split into <n> pieces` をログ、`hull.splitPush` で見た目も分離
* 新規 `network/GlueSync`（S→C、`GlueCodec` 文字列。1 秒ごと＋変更時）と `client/ClientGlueData`
  * `GlueHighlighter` は**物理化前のグルーも同じ薄黄色**で描く
* 新規 `command` の `/astranautics pieces`、`diag` の各行に `pieces= / glue=` を追加

### 11.3 検証

* `ShipAssemblerTest` に `glueAcrossTheGapMakesOneShip`（同じ 2 つの山が、グルー無しなら 2 体、
  ボンド 1 本で 1 体）を追加
* CI（`gradlew build`）でコンパイルと全テスト

---

## 12. v3.27.0 で本家仕様に合わせたこと（斜め接触・分解の整列条件）

### 12.1 本家の記述（再掲）と実装

| 本家 | 出典 | この MOD（v3.27.0） |
| --- | --- | --- |
| グルーで固めたブロックに加えて、**斜め（edges）で接しているブロックも 1 つの contraption** | 本家ガイド: "The glued blocks, plus blocks touching along diagonal edges, become one contraption." | 連結を **26 近傍**（面・辺・角）に。組み立てと分割で同じ `HullGraph.NEIGHBOURS` を使う |
| 分解は**グリッドに整列を試み、できないと失敗して物理体のまま** | Fandom「Physics Assembler」 | `physics/GridAlignment` で判定。90° 単位（±0.02）＋ セル中心 ±0.25 のときだけ成功 |
| 分解は地面から遠すぎても失敗する | 同上 | **未実装**（整列のみ判定） |

### 12.2 実装

* `physics/HullGraph`
  * `NEIGHBOURS`（26 個、public）を追加。`components` と `touches`（`max(|dx|,|dy|,|dz|) == 1`）が使う
  * `ShipAssembler.flood` も同じ配列を回すので、組み立てと分割の近傍が必ず一致する
  * 1 ブロック分の隙間（チェビシェフ距離 2）は今までどおり別ピース
* `block/entity/ShipAssembler`: `flood` の近傍を `Direction.values()`（6）から `NEIGHBOURS`（26）へ
* `physics/GridAlignment`（新規・純粋関数）
  * `rotationIsSquare(Matrix3d)`: 要素が `rint` から `ROTATION_TOLERANCE = 0.02`（約 1.1°）以内
  * `onGridCentre(double)`: 小数部が 0.5 から `CELL_TOLERANCE = 0.25` 以内
* `entity/PhysicsShip`
  * `canRestoreToGrid()`（全セルのワールド中心を回して判定）
  * `enum Restore { RESTORED, NOTHING, MISALIGNED }` と `restore(level, requireAlignment)`
  * 船内スイッチをクリックした分解も `restore(level, true)`
* `block/entity/PhysicsSwitchBlockEntity`
  * `dissolveNow(level, requireAlignment)` と `lastDissolveRefused`
  * プレイヤーの右クリック（`apply(..., player)`）は整列必須。失敗時はレバーを戻してメッセージ
  * スイッチ破壊（`dissolveOnRemoval`）・自動 tick・エラー退避は従来どおり無条件で戻す
  * 失敗はログ `disassembly refused at ...: the hull is not aligned to the grid`
* lang: `message.astranautics.ship.misaligned`（en / ja）
* `command`: `/astranautics pieces` の各行に `aligned=yes|no`

### 12.3 検証

* `HullGraphTest.facesEdgesAndCornersConnect`（面・辺・角は繋がる／チェビシェフ距離 2 は別）
* `ShipAssemblerTest.aDiagonalContactJoinsTheFill` / `aOneBlockGapBreaksTheFill`
* `GridAlignmentTest`（5 件）: 90/180/270° と合成回転は可、45°/10°/30° は不可、0.5° は許容、
  セル中心の境界、許容値の妥当性

---

## 13. v3.28.0 で直したこと（間のブロックが無ければ分離・グルーの跡）

### 13.1 何が起きていたか

* **分離されない**: v3.27.0 の 26 近傍により、**間にブロックが無い**のに角/辺で触れている 2 つの
  構造が 1 体になっていました（2 枚目のスクリーンショットの 2 つの塊）。
* **接着の跡が消えない**: 組み立てでブロックが船へ移っても `GlueStore` のボンドが残るため、
  クライアントが**何も無い場所**に薄黄色の枠と線を描き続けていました。

### 13.2 変更

* `HullGraph`: 26 近傍 → **6 近傍（面のみ）** に戻しました（`HullGraph.FACES`）。
  「間にブロックが無ければ別々、1 つずつが独立した剛体」がプレイヤーの見た目と一致します。
  斜めを止めたい場合は糊で補強する、という本家の使い方に寄せています。
* `ShipAssembler`: 組み立てで船に入ったボンドは **`GlueStore` から取り除き**、船へ引き渡します
  （マーカーは物理中に出ない）。
* `PhysicsShip#dissolve`: 船が持っていたボンドを、ブロックを戻した**実際のセル**へ書き戻します。
* `GlueHighlighter`: **両端がブロックでないボンドは描かない**（古い跡が空中に残らない）。
* `BlockEvent.BreakEvent` で `GlueStore.removeTouching`（壊したブロックの糊を落とす）。
* `PhysicsShip#readAdditionalSaveData` で `splitCheckPending = true`（読み込み直後に必ず再検査）。
* 新コマンド **`/astranautics resplit`**: 近くの剛体をその場で再検査して分割。

### 13.3 検証

* `HullGraphTest.onlyFacesConnect` / `ShipAssemblerTest.aDiagonalContactDoesNotJoinTheFill`
  （斜めだけの接触は別の剛体）と `aOneBlockGapBreaksTheFill`（隙間は当然別）
* `/astranautics pieces` の `pieces=2` と `/astranautics resplit` の分割数で実機確認できます

---

## 14. v3.29.0 で直したこと（グルーは組み立てで溶接しない）

### 14.1 何が起きていたか

* 2 つの構造のあいだに**ブロックが無い**のに、以前に塗った**グルーが橋渡し**して 1 体に組み上がって
  いました（`ShipAssembler` の flood fill がボンドの相手まで引き込み、ピース分けも
  `HullGraph.components(cells, bonds)` でボンドを連結として数えていた）。
* 複数ピースになったときのチャット文言 **`message.astranautics.physics_switch.assembled_pieces`
  が lang に無く、キーがそのまま表示されていた**（＝何体になったか分からなかった）。

### 14.2 変更

* `ShipAssembler`: flood fill と `pieces` から**グルーを外しました**（面のみ）。
  2 つの構造は、グルーの有無にかかわらず**別々の剛体**として組み上がります。
* 同じピースに収まるグルーだけが船へ移動。**ピースをまたぐボンドはワールドに残す**
  （溶接はしないが、分解して置き直したときに消えない）。
* 1 回の組み立てで複数の剛体ができたら、`hull.splitPush` で**少し離す**（1 体に見えない）。
* `/astranautics resplit` は**面のみ**で再分割（グルー越しに繋がっただけの剛体も分かれる）。
  `/astranautics pieces` に `faces=`（面だけの数）を追加。
* lang に `assembled_pieces`（en / ja）を追加。文言は
  「物理演算 ON — N ブロックを M 個の剛体にしました（間にブロックがないので1つずつ別々に計算されます）」。

### 14.3 検証

* `ShipAssemblerTest.glueDoesNotWeldTwoPilesIntoOneShip`（グルーがあっても 2 体）
* `/astranautics pieces` の `faces=2`、`/astranautics resplit` の分割数

---

## 15. v3.30.0 で作り直したこと（接着剤＝グルーのセル集合ブラシ）

### 15.1 何が違っていたか

* v3.29.0 は「組み立ては面だけ・グルーは溶接しない」に振り切りましたが、本家の手順は
  **先にグルーで固める → レバーを引く**。つまり**グルーは組み立てに効く**のが正しく、
  「塗れば複数ブロックが 1 体／塗らなければレバー裏の 1 ブロック」が本来の挙動です。
* 操作も本家と違いました。本家 Create の Super Glue は**エリア塗り**（1 回のクリックで面方向の
  ブロック群を塗る）なのに、こちらは「1 点目 → 2 点目」のペア指定で、**見にくく操作感も違う**
  という指摘のとおりでした。

### 15.2 変更（`HullGraph.Bond` の廃止）

* `HullGraph`: **pair（`Bond`）を削除**し、**セル集合**に統一。
  `GLUE_REACH = 4`、`touches`、`withinReach`、`components(cells, glued)`（面 or 塗り距離で連結）、
  `gluedCluster(seed, glued, allowed, budget)`（種＋塗りの連鎖）、`retainGlue`。
* `GlueCodec`: `encodeCells` / `decodeCells`（`x,y,z;...`、旧 `x,y,z:x,y,z` も両端セルとして読む）。
* `GlueStore`: `SavedData`（`cells`）に `add/addAll/remove/removeAll/all/near`。
  `removeTouching` / `partnersOf` は廃止（セル 1 つ＝糊 1 つ）。
* `GlueBrush`（新規）: 1 クリックの範囲。クリックから**面で繋がる**ブロックを、**半径 3**・
  **最大 96 セル**まで。クライアントのプレビューも**同じ関数**を呼ぶので、見たままが塗られます。
* `ShipAssembler`: 種＝**レバーの裏の 1 ブロック**。`gluedCluster` で塗りの連鎖を集め、
  種は「塗ってある」扱い。集めたセルだけが剛体になり、そのグルーは船へ移ります
  （`adoptGlue`）。塗りが無ければ**1 ブロックだけ**。
* `PhysicsShip`: グルーは `Set<BlockPos>`。NBT は `GlueCells`（文字列）＋ `Glue`（セル list、
  旧 pair list も読める）。`glueBonds()` → `glueCells()`。
* `GlueItem`: **ブラシ**。右クリックで範囲を塗る（1 ストローク＝耐久 1）、Shift＋右クリックで
  同じ範囲を剥がす。物理化後の船体セルにも同じブラシで塗れます（Honey Glue 相当）。
  `ClientGlueHook`（1 点目の控え）は**削除**。
* `GlueHighlighter`: 塗ったセルを薄い黄色で、**これから塗る範囲**をうすい黄色で描きます。

### 15.3 検証

* `GlueBrushTest`（範囲が有界・形に沿う・体積を塗る・上限）
* `HullGraphTest`（塗りで隙間が繋がる／届かない塗りは繋がらない／`gluedCluster` の種・allowed・budget）
* `ShipAssemblerTest.noGlueTakesOnlyTheBlockBehindTheLever` / `glueBringsThePaintedBuild` /
  `unpaintedNeighboursStayInTheWorld` / `paintNearTheLeverJoinsWithoutPaintingTheLeverBlock`
* `GlueCodecTest`（セル形式の往復・旧 pair の読み替え・箱の上限）

## 16. v3.32.0 で本家仕様に合わせ直したこと（接着剤は**範囲指定**、増築と分解）

### 16.1 なぜ作り直したか

v3.30.0 は「本家の Super Glue はエリア塗りブラシ」と解釈して 1 クリックのブラシを実装しましたが、
Create 0.5.x の Super Glue は**範囲指定**です。**始点**と**終点**を右クリックして箱を決め、その箱の
中で**始点か終点につながっている**ブロックが接着されます（参考:
[Create MOD解説 その他](https://hinokumayui.hatenablog.com/entry/create_19/other)、Create 0.5.0 の
超粘着剤）。あわせて、プレイ中に挙がった 2 つの不具合（**増築すると船が動く**、**分解すると草が
消える**）を直しました。

### 16.2 本家との対応

| 本家 Create 0.5.x | 本 MOD v3.32.0 |
| --- | --- |
| 始点を右クリック → 終点を右クリックで範囲 | 同じ（`GlueItem.click`）。耐久 1 消費 |
| 範囲は**箱**（始点と終点の各軸 min..max） | `GlueRange`。体積上限 32,768 |
| **範囲内 + 始点か終点と面でつながる**ブロックが対象 | `GlueRange.resolve` の BFS（面隣接のみ） |
| 空気・あたり判定の無いブロックは対象外 | `isSolid` で弾く |
| 接着範囲の**削除は左クリック**、耐久は減らない | `GlueMaintenance.onLeftClickBlock` → `GlueStore.removeContaining` |
| 持ち替えると範囲指定はキャンセル | `GlueItem.forgetIfNotHolding`（サーバー）＋ クライアントは手に持っている間だけ表示 |
| 設置物（松明・レール）は依存先が対象なら一緒に接着 | **未対応**（設置物は空気扱い＝接着対象外）。次版で検討 |
| 後から置いたブロックも条件を満たせば接着 | **未対応**（グルーは組み立て時にセルへ移るため）。次版で検討 |

### 16.3 実装

* `GlueRange`（新規）: `first` / `second` / `cells`。`resolve` は箱で絞ってから面隣接 BFS。
* `GlueStore`: **範囲のリスト**を持つ `SavedData`（`astranautics_glue`）。`addRange` /
  `removeContaining` / `removeCells` / `isGluedAt` / `near`。旧セーブのセル列は 1 セルの範囲として
  読み込みます。
* `GlueItem`: `pendingStart`（プレイヤーごと、200 tick で失効）＋ 耐久 256。クリックは
  `click(...)` 1 本で、物理化前のブロック（`GlueStore`）と物理化後の船体（`HullGraph` のセル集合）
  の両方を扱います。削除は `scrape(...)`。
* `GlueMaintenance`: 左クリックで範囲を撤去（両側でキャンセル＝掘削もパンチも始めない）。
* `ClientGlueSelection`（新規）: クライアント側の始点ミラー。`GlueHighlighter` は始点を明るい黄色、
  カーソル下までの**箱の 12 本の辺**をうすい黄色で描きます。
* `PhysicsShip`: 左手のグルーでのクリックは**パンチせず剥がす**（`scrapeGlue`、`GLUE_REACH` 以内）。
* `applyVoxels` はそのまま（重心の移動は物理的に正しい）。**描画**側で、`DATA_STRUCTURE` を受け取った
  tick に補間値をスナップさせ、増築時に船が滑って見える現象を解消しました。
* `DissolvePlacement`（新規）: 戻す先が**空気か液体**でなければ、構造**全体**を上へずらす
  （最大 8 ブロック）。草・花・雪などを潰しません。

### 16.4 検証

* `GlueRangeTest`（箱全体・端から届く範囲・箱外は塗らない・空気は塗らない・体積上限）
* `DissolvePlacementTest`（障害物なし・草 1 つ・最小リフト・降参・空）
* `GlueBrushTest` は削除（ブラシ自体が無くなったため）

## 17. v3.32.0 追加: 2 つのモードをスニーク＋右クリックで切り替え

16 節の範囲指定だけだと「毎回 2 点を指定するのが重い」場面が残るため、v3.30.0 のブラシも
**モードとして**残しました。既定は**本家準拠の範囲指定**です。

* `GlueItem`: `MODE_RANGE`（既定）/ `MODE_BRUSH`。モードは**アイテムの NBT**（`GlueMode`）に
  保存されるので、持ち替えても道具と一緒に移動します。`useOn` / `handle` の両方がモードで分岐し、
  ブラシは 1 クリック＝`GlueBrush.patch`、範囲は 2 クリック＝`GlueRange.resolve`。
* `GlueModeScreen`（新規・クライアント）: スニーク＋右クリックで開く 2 択の画面。
  `PhysicsNetwork.SetGlueMode`（C2S）で選んだ値を送り、サーバーが手持ちのスタックへ書き込んで
  `inventoryMenu.broadcastChanges()` で返します。
* `GlueHighlighter`: ブラシモードでは**これから塗るパッチ**（サーバーと同じ `GlueBrush.patch`）、
  範囲モードでは**始点＋箱**を描き分けます。
* 撤去はどちらのモードでも**左クリック**（`GlueMaintenance.onLeftClickBlock`、耐久は消費しない）。
* `GlueBrush` / `GlueBrushTest` は 16 節で削除しましたが、ブラシモードのために復活させています。

## 18. v3.32.1 で直したこと（見えない船・組み立て時の取り残し）

### 18.1 「物理化したら元の場所が通れない」の正体

船のブロックとグルーは `SynchedEntityData`（`DATA_STRUCTURE` / `DATA_GLUE`）の**文字列**で同期して
いました。バニラの同期文字列は **32,767 文字**が上限で、ブロック 1 つあたり Base64 で約 21 文字なので
**約 1,500 ブロック**を超えると書けません。書けないと `ClientboundSetEntityDataPacket` ごと失敗し、
**クライアントには船のブロックが 1 つも届かない**一方で、サーバー側の船は生きていて当たり判定だけが
残ります。これが「ブロックが消えたのに元の場所が通れない（見えない壁）」の正体でした。範囲指定の
グルーでブロック数が増えたり、`maxBlocks` を上げていると踏みやすい条件です。

### 18.2 直し方

* `ShipContent`（S2C、新規）: `shipId` / `structure` / `glue`。各部分 **2 MiB** まで書けるので、
  現実的な船はすべて収まります。`PacketDistributor.TRACKING_ENTITY` で追跡者へ送り、3 tick
  繰り返します（取りこぼし対策）。**追跡開始時**は `writeSpawnData` が同じ内容を渡します。
* `PhysicsShip`: `DATA_STRUCTURE` / `DATA_GLUE` を削除。`applyContent` が構造とグルーを差し替え、
  `indexStale` / `updateBoundingExtents` / 補間値のスナップを行います。`readSpawnData` でも
  補間値をスナップ（初フレームが原点に描かれるのを防ぐ）。
* `updateBoundingExtents`: 構造が無いときに `setBoundingBox` を呼ばずに抜けていたのを修正。
* `PhysicsShip#liftOutOccupants`: 組み立て直後、新しい船の**中**にいるエンティティを甲板の上へ移します
  （内側からはブロックが見えず、サーバーに押し出されるだけで「通れない」と感じるため）。
* `ShipAssembler`: 組み立て後に残ったブロックをもう一度消し、ログに残します。分割したときもログに
  出します。
* `PhysicsSwitchBlockEntity#apply(ON)`: **近くにある無関係な船**を分解してしまう問題を修正
  （`linked` な船だけを OFF にできる）。

## 19. v3.32.3 で直したこと（「物理化したのに元のブロックが消えない」）

`ShipAssembler` は**レバーの裏から半径 `assemblyRadius` 以内**、かつ **`maxBlocks` 個まで**しか
船にしません（本家の physics assembler も範囲指定です）。既定が 10 / 512 だったため、**長い船の端に
レバーを置くと反対側の端が入らず、世界に残っていました**。これは「バグ」ではなく範囲の外なのですが、
どこにも表示されていませんでした。

* 既定を **`assemblyRadius` 24 / `maxBlocks` 1024** に拡大（範囲・上限とも config で 64 / 4096 まで）。
* `ShipAssembler` が**範囲を外した場合の全ブロック数**も数え、`Result.leftBehind` として返します。
  0 でなければチャットに「N ブロックは世界に残りました（半径／上限）」を出し、ログにも WARN を残します。
* v3.32.1 でブロックとグルーを専用パケット（2 MiB）に移したので、このサイズでも同期は破綻しません。

## 20. v3.32.4 で直したこと（物理化しても元のブロックが消えない）

`GlueStore.removeCells` が **イテレート中のセットから削除**していて
`ConcurrentModificationException` を投げていました。呼び出しは `ShipAssembler.assemble` の
**船をスポーンさせたあと・ブロックを消す前**だったため、

* 船はできる（当たり判定もある）
* ワールドのブロックは消えない

という、報告どおりの状態になっていました（「ブロックが増える」「元の場所がおかしい」「見えない壁」）。

* `removeCells`: 残りを新しいセットに作り直す形にして例外をなくしました。
* `ShipAssembler`: グルーの後始末を**ブロック削除のあと**に移し、try/catch で囲みました。後始末が
  失敗しても、ワールドにブロックが残って船と二重になることはありません（`liftOutOccupants` も同様）。
* `GlueStoreTest`（新規）: `removeCells` / `removeContaining` / 保存と読み込み。

## 21. v3.32.5: 傾いていても分解できる／形は必ず保つ

本家 `Physics Assembler` は、ブロックをグリッドに整列できないと**分解に失敗して物理体のまま**
残します。これをそのまま実装していたので、横倒し・逆さまになった船は**永久にブロックへ戻せません**
でした。v3.32.5 で「断る」をやめ、「**一番近い 90° に回してから戻す**」にしました。

* `physics/PoseSnap`（新規）: 24 通りの 90° 回転から最も近いもの（最大 45°）を選び、位置を
  1 ブロック未満ずらしてセル中心をグリッドに合わせる。
* 90° 回転は 1 セルを 1 セルに写すので**形が保たれる**（1 個ずつ四捨五入すると重なって消える）。
* `PhysicsShip.dissolve` は**常に**このスナップを通すので、スイッチ破壊・レッドストーン OFF・
  エラー退避のような自動経路でもブロックが重なったり消えたりしません。
* 置き場所が塞がっているときは**上へずらして空中に置く**（`DissolvePlacement.MAX_LIFT_FAR = 64`）。
  形を崩して地面を潰すより、少し浮かせるほうを選びます。
* `Restore.RESTORED_ROTATED` を追加し、何度回したかをチャットに出す。`MISALIGNED` は互換のため
  残しているが、もう返しません。

## 22. v3.32.6: 海の上で船が安定しない

浮力はバネなので、船は水面で上下に振動します（沈む → 排水体積が増える → 押し戻される）。
v3.32.5 までのモデルはこの振動を止められませんでした。

1. 排水体積を**ボクセル単位（0/1）**で数えていたため、復元力が 1 ブロック分ずつ段階的に変化し、
   水面をまたぐたびに小刻みな震えが出ていた → `WaterModel.submersion` で**水面が切っている
   ブロックを割合（0〜1）**で数える連続モデルに。
2. 水の減衰が**全方向同じ**で、いちばん揺れる**上下**がいちばん弱かった → 上下は 2.5 倍
   （上限 0.75/tick）。ほぼ止まった船はさらに減衰させ、`updateSleepState` で**静止**できるように。

さらに `physics.waterRighting`（既定 1.2/秒）で**水面が船を水平に戻す**力を追加。傾いた船は
片側だけ水を受けるので、実船と同じく水平に戻ります（`0` で無効）。

テスト: `WaterModelTest`（水面の割合、減衰、静止、戻し、1 自由度の振動シミュレーションで
10 秒以内に収束すること）。

## 23. v3.32.7: 沈んだ原因は 0.875、そして空洞で浮く

v3.32.6 の連続浸水モデルで `FluidState#getHeight` をそのまま使っていました。バニラの**満水ブロックは
0.875 を返す**ため、すべての船の排水体積が **1/8 減り、浮いていた船が沈みました**。

* `WaterModel.surfaceY(blockY, source, fluidHeight)`: **満水ブロックは blockY + 1.0** として数える。
  流水だけ実の高さ。これで v3.32.5 までと同じ浮力に戻り、水面で切れるブロックだけが連続になります。
* **空洞で浮く仕組み**（`WaterModel.cavityFraction`）: 密閉空気の排水量を「浸水率」ではなく
  **喫水**で決めるように変更。水面が船体に入って 0.5 ブロック沈めば空洞は満額で働きます。
  大きな空洞を持つ船が、ほとんど沈まないうちに浮き上がる＝「空洞があったら浮く」。
* `physics.cavityBuoyancy`（既定 1.0）で倍率、`0` で無効。
* 状態表示に **密閉空気 N m³**（排水 N ブロック相当）を追加。浮かないときはここを見れば分かります。
* テスト: `WaterModelTest` に「満水ブロックは 1 ブロック」「空洞は 0.5 ブロックで満額」
  「同じ殻でも空洞があれば浮き、詰まっていれば沈む」を追加。

## 24. v3.32.8: 水の浮力を Create: Aeronautics の仕様に合わせる

参照実装の水の浮力は **ブロック単位**です（Sable の物理が 1 ブロックずつ排水体積を持つ。
深海 MOD の解説でも「Sable's own water buoyancy works block by block」と明記されています）。
また本家は**中空部分を浮力に数えません**（「Aeronautics doesn't keep track of hollow portions of
physics objects for the purpose of water buoyancy」）。

v3.32.7 までは `surfaceVoxels()`（外殻だけ）を数えていたため、**中まで詰まった船の排水体積が
実際より小さく**、木の船でも沈みやすい状態でした。

* `measureWater` は **船体の全ボクセル**を走査し、`VoxelShapes.volume(state)`（当たり判定の体積:
  フルブロック 1.0 / スラブ 0.5）を掛けて排水体積にします。
* これで **ブロックの密度で浮き沈みが決まる**：板材 0.6・ガラス 0.8 は浮き、土 1.4・石 2.2 は沈む
  （水 = 1.0）。本家の「ブロックの浮遊」と同じ考え方です。
* `physics.waterRighting` の既定を **1.2 → 0** に。本家は船を勝手に水平へ戻しません
  （深海 MOD が「潜水艦を水平に戻す」機能を**追加**していることからも、本家には無いと分かります）。
* `physics.cavityBuoyancy`（既定 1.0）は本家に無い拡張なので、忠実に合わせたいときは `0`。

## 25. v3.33.0: 設計図アイテム

本家の「Schematicannon / 設計図」に近い位置づけとして、**船の設計を持ち歩く**アイテムを追加しました。

* `item/BlueprintItem`: 記録は `ShipStructureCodec`（船がセーブに使っているのと同じ形式）+ `GlueCodec`
  + ブロックエンティティ（チェスト等）の NBT。**グルーも一緒に写る**ので、分解→再建で構造が崩れません。
* 設置は `PhysicsShip#initialise` をそのまま使い、**物理化した船**として出す（ブロックを並べない）。
  置く前に `DissolvePlacement.liftTo` で「全部のブロックが入る高さ」を探すので、家や壁の中に
  船が刺さることはありません。
* 記録は `PhysicsShip#interact` の**スニーク＋右クリック**（船はエンティティなので、ブロック側では
  クリックを受け取れない）。
* 設計図は消費しません。`physics.maxBlocks` を超える設計は拒否します。

## 26. v3.33.1: 設計図は「完成した船を置く」テスト用に

v3.33.0 は「物理化した船を記録して置く」だけだったので、**空の設計図では何も出ませんでした**。
テスト用に、**空の設計図＝完成した船**（`TestShipDesigns.boat()`：5×9 の木のボート、甲板に
物理スイッチ、床にグルー）を出すようにしました。

* 右クリックするだけでその場に**物理化した船**が出る（ブロックを並べない）。
* 自分の船を型にしたいときは、これまで通り**スニーク＋右クリック**で記録（NBT に構造・グルー・
  ブロックエンティティ）。
* 置く前の空きスペース探し（`DissolvePlacement.liftTo`）は共通。

## 27. v3.33.2: テスト船を大きく、エンジンで動くように

空の設計図が出す船を **7×13 / エンジン付き / 重いブロック**に作り直しました（`TestShipDesigns.engineShip()`）。

* **動く**: 船尾にプロペラ（`FACING=SOUTH`, `POWERED=true`）→ シャフト（`AXIS=Z`）→ 蒸気エンジン
  （`AXIS=Z`）を一直線に並べ、エンジンの状態タグ（`Throttle=4`, `Burn=24000`）を
  ブロックエンティティデータとして一緒に置きます。エンジンの状態は船体が持つので、
  **手で燃料を入れてスロットルを上げなくても、置いた瞬間から回ります**。
* **帆 4 枚**をプロペラに接触させて配置（`Propellers.thrustFactor(4) = 2.83`）。
* **重いブロック**: 床に石、船首に鉄ブロック。質量・浮力・エンジンパワーのテスト用。
* 物理スイッチを船内（バラスト床の上）に置き、`PhysicsShip#dissolve` の経路もそのまま試せます。

## 28. v3.33.3: テスト船が沈みすぎた

v3.33.2 のテスト船は**フロア全体（5×9=40 ブロック）を石で埋めて**いたため、質量が排水可能量に
近づき、水に入れるとほぼ全没しました（水 = 1.0 に対し石 2.2、鉄 6.0）。

* バラストを**中心線 1 列の石（8 個）+ 鉄 1 個**に減らし、質量 ≒ 73 / 排水 178 に。
  甲板が水面より上に出る程度の喫水になります。
* 設計図で船を置いたとき、**質量と排水できる量**をチャットに表示するようにしました
  （`BlueprintItem.displacement`）。質量 < 排水 なら浮く、という基準がその場で分かります。

## 29. v3.34.0（撤回）: 設計図（鉄の船）

2 つ目の設計図として、**すべて鉄の船**を追加しました（`TestShipDesigns.ironShip()`）。

鉄は 7.0、水は 1.0 なので、1 ブロック厚の鉄の箱は**中空でも小さければ沈みます**
（浮く条件は「密閉空気 > 2.85 × 鉄の体積」）。そこで

* **23³ の中空ハル**（鉄 2,906 ブロック / 内部 9,261）。質量 11,184 / 排水 12,167 で
  **喫水 2/3** で釣り合います（`cavityBuoyancy` = 1.0）。
* エンジン・シャフト・プロペラは**屋根の上**に置いて空洞を壊さない（空気ボート式）。
  プロペラ `FACING=NORTH` / `POWERED`、シャフト `AXIS=Z`、エンジン `AXIS=Z` で一直線、`Throttle=4`。
* 物理スイッチは屋根のブロック 1 個と**置き換え**（穴を開けない）。
* `physics.maxBlocks` の既定を **1024 → 3072** に（約 2,900 ブロックの船を置くため）。
  非力な端末では下げてください。

## 30. v3.35.0: 鉄の船の撤回と、描画のベイク化

v3.34.0 の「鉄の船」は**撤回**しました。鉄 2,900 ブロックの船は、置くこと自体はできるものの
**描画と物理の両方が重すぎた**ためです（`blueprint_iron` アイテム・テクスチャ・翻訳キー・
`ironShip()` を削除、`physics.maxBlocks` の既定も 1024 に戻しました）。

代わりに**描画側を根本から軽くしました**（`client/ShipMesh.java` / `client/HullMeshes.java`）。

* 表面ボクセルを 1 個ずつ `renderSingleBlock` すると、1 ブロック ≈ 700 バイトの頂点が毎フレーム
  積まれます（2,000 ブロックで 1.4 MB/フレーム）。モバイルではこれが FPS の主因でした。
* いまは船体を**初回だけ `BufferBuilder` に書き、`RenderType` ごとに `VertexBuffer` へアップロード**し、
  以後は `setupRenderState()` → `drawWithShader()` で数回描くだけです。コストは船の大きさにほぼ依存しません。
* 焼き直しの条件は (1) 構造オブジェクトが変わった（設置・破壊・再同期）、(2) 明るさが変わった
  （最短 20 tick 間隔）。船体は重心基準のローカル座標で焼くので、フレーム側は回転を掛けるだけです。
* 失敗時は `client.meshHulls = false` 相当のフォールバックに落ち、従来のブロック単位描画で描きます
  （例外・空バッチのどちらでも自動で切り替わり、ログに 1 行出ます）。
* あわせて、プロペラ矢印のための**毎フレーム全ボクセル走査**（`hasAnyPropeller`）を
  構造ごとの 1 回のキャッシュに置き換えました。

## 31. v3.35.1: 船が真っ黒だった件

症状: 甲板のある船が**真っ黒**（テクスチャも見えない）。

原因はバニラのエンティティ描画の明るさの取り方でした。`EntityRenderDispatcher` は
`entity.getLightProbePosition()` の位置の光を使いますが、`PhysicsShip` の位置は**重心**で、
甲板のある船ではその点が**船体の内側**になります。密閉された内側のスカイライトは 0 なので、
`lightMapColor` がほぼ 0 になり、テクスチャも色も全部掛け算で潰れて黒になっていました
（浮いている開いたボートでは内側にもスカイライトが入るので気づきにくい）。

修正は `PhysicsShipRenderer.hullLight()`。船の明るさを

* エンティティ本来の光（重心）
* **船体のバウンディングボックスの真上**（プレイヤーが見る外側の面の光）

の成分ごとの max で決めます。屋根のある船は外の光で描かれ、日陰や夜はそのまま暗くなります
（明るさの**レベル**を焼くので、昼夜の変化はライトマップ側で自動的に反映されます）。
メッシュ経路・ブロック単位経路の両方が同じ明るさを使います。

## 32. v3.35.2: VBO ベイク描画を既定 off に

ユーザーの実機（Android / ZalithLauncher）で、`client.meshHulls = true` の船体が**真っ黒**に描かれ、
false にすると正常でした。手元にクライアント実行環境が無いため原因を特定できていません。

* `RenderType.solid()` の `setupRenderState()` → `VertexBuffer.bind()` →
  `drawWithShader(pose, projection, RenderSystem.getShader())` → `clearRenderState()` という
  バニラの即時描画（`RenderType.end()` / `BufferUploader`）と同じ手順を踏んでおり、
  頂点データも同じ `renderSingleBlock` から作っているため、**差分の説明がついていません**。
* 疑わしいのは (1) ブロックシェーダが読む 3 つのテクスチャ（アトラス / オーバーレイ / ライトマップ）の
  うち、`RenderType` が束ねるのはアトラスだけである点、(2) VAO の属性レイアウト。
  そこで v3.35.2 では描画直前にアトラス・オーバーレイ・ライトマップを明示的に束ね、
  `format.setupBufferState()` で属性を貼り直すようにしました。
* ただし**検証できない以上、既定は安全側**に倒し、`client.meshHulls` の既定を `false` にしました。
  失敗時は従来どおり自動でブロック単位描画へ落ちます。
* あわせて**ブロック単位描画**を高速化: 船ごとに `HullDrawList`（`BlockState[]` と
  「重心からの相対座標」の `double[]`）を作り、毎フレームの map 参照・`BlockPos` アクセス・
  `getCenterOfMass()` のアロケーションを無くしました。

## 33. v3.35.3: 重さを測れるようにする

「全体的に重い」という報告に対して、まず**この MOD が原因かどうか**を切り分けられるようにしました。

* `physics/PerfStats.java`: `ShipPhysicsTicker` が船のパス全体（空間インデックス更新・船同士・
  エンティティ衝突・各船の tick）を `nanoTime` で測り、指数移動平均とピーク、船数・起きている数・
  寝ている数・総ブロック数を保持。
* `PhysicsShip` は自分の tick の所要時間も EMA で持ち、`/astranautics perf` が**重い船ベスト 3**を出す。
  「どの船が重いのか」を勘で探さなくて済みます。
* `client/ClientPerfStats.java` + `/astranautics cperf`: `PhysicsShipRenderer.render` の 1 回ぶん
  （＝船体 1 隻・1 フレーム）の所要時間を EMA とピークで表示。クライアント専用コマンドとして
  `RegisterClientCommandsEvent` に登録しているので、専用サーバーでは読み込まれません。
* `client.hullRenderDistance`（既定 96、0 で無制限）: これより遠い船は**描画しない**。
  船の描画コストはブロック数に比例するので、弱い端末ではこれが一番効きます。

## 34. v3.35.4: クライアントコマンドはゲームバスに置く

v3.35.3 は起動しませんでした。`AstraClientEvents` は `bus = MOD` の購読クラスなのに、
`RegisterClientCommandsEvent`（＝**ゲームバス**のイベント）を購読するメソッドを足してしまい、
Forge が「この引数は `IModBusEvent` ではない」として MOD 全体の読み込みを拒否していました
（`/astranautics cperf` は自分で登録したイベントなので気づかず、起動時に落ちる形で出ました）。

修正は購読クラスの分離そのものです: `client/ClientCommands`（`bus = FORGE`, `value = CLIENT`）に
`RegisterClientCommandsEvent` だけを置き、`AstraClientEvents` は
`EntityRenderersEvent.RegisterRenderers` と `FMLClientSetupEvent` だけに戻しました。
**ビルドが通ることと起動することが別**であることの実例なので、MOD バスの購読メソッドを足すときは
引数の型が `IModBusEvent` の子孫かを必ず確認します。

## 35. v3.36.0: 使えない部品を登録ごと削除

ユーザーの評価は「レバーと接着剤以外は使い物にならない、ゴミ」。実際、気球・プロペラ・蒸気エンジン・
駆動系・回転器・アンカー・フック・帆は、置いても期待通りに動かず、UI と設定だけが増えていました。
残す価値が無いので**登録ごと削除**しました（ブロック／アイテム／レシピ／モデル／テクスチャ／
当たり判定タグ／説明文）。残ったのは `physics_switch`・`glue`・`blueprint` の 3 つです。

* `ModBlocks` は 1 エントリ、`ModItems` は 3 エントリ、クリエイティブタブも 3 つだけ。
* `LegacyMappings` に削除 ID の一覧を追加し、古いワールドの該当ブロック／アイテムは
  **空気に remap**（`latest.log` に 1 行）。パレット欠落でチャンクが読めなくなることはありません。
* `PonderRegistry` / `PonderScenes` はレバーと接着剤の 2 つだけに縮小。
* `TestShipDesigns` からエンジン・プロペラ・軸・帆を外し、ただの（重い）ボートに。

**残した判断**: `PhysicsShip` / `ShipStructure` 側のエンジン・回転・気球のコードは削除していません。
ブロックが存在しなくなるので**到達しないコード**ですが、消すと物理コア（質量・浮力・衝突・分割）を
巻き込むリスクが大きく、まずはゲームから消えることを優先しました。次の版で段階的に削ります。
