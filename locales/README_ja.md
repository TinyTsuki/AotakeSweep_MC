<div align="center">

| [中文](../README.md) | [English](README_en.md) | [日本語](README_ja.md) |
|:------------------:|:-----------------------:|:-------------------:|

<img src="../assets/logo.png" alt="Aotake Sweep" width="320" />

# Aotake Sweep (竹葉清)

**Minecraft Forge、Fabric、NeoForge 向け定期掃除 MOD。**

</div>

---

## 目次

- [Aotake Sweep](#aotake-sweep-竹葉清)
    - [目次](#目次)
    - [意味](#意味)
    - [はじめに](#はじめに)
    - [特徴](#特徴)
    - [設定](#設定)
        - [回収先の登録](#回収先の登録)
    - [コマンド](#コマンド)
    - [エンティティフィルター](#エンティティフィルター)
    - [ビルド](#ビルド)
    - [ライセンス](#ライセンス)

## 意味

- **竹葉 (Aotake)**: 竹の葉には熱を取り除き、イライラを解消する効果があります。青竹は新鮮さ、純粋さ、優雅さを象徴しています。
- **清 (Sweep)**: 片付ける、掃除する、取り除く。
- **竹葉清 (Aotake Sweep)**: 竹の葉のような新鮮な力で、塵や乱雑さを掃き清め、世界を新品のように清潔で、静寂かつ優雅にする。

## はじめに

本プロジェクトは Minecraft Forge、Fabric、NeoForge サーバー向けで、ドロップアイテムと設定対象エンティティの定期掃除、およびチャンク内エンティティ超過時の保護回収を提供します。
この MOD はサーバー側に必須で、クライアント側は任意です。クライアント MOD を導入していないプレイヤーも、サーバーコマンドと主要な掃除機能を利用できます。
クライアント MOD を導入すると、ゴミ箱とチャンク一時保管画面、設定エディター、テーマ通知、インベントリのクイック入口を利用できます。

本プロジェクトは [Banira Codex](https://github.com/VanillaXin/BaniraCodex_MC)
に依存し、設定、通知、画面、言語、権限、ローダー間の差異吸収を共通機能として利用します。

## 特徴

- **回収戦略**: ゴミ回収時のオーバーフロー処理などの戦略を選択可能。
- **定期掃除**: 一定時間ごとにドロップアイテムや矢などを自動的に掃除します。
- **手動掃除**: コマンドを使用して掃除をトリガーでき、ディメンションや範囲を指定可能。
- **自動掃除**: チャンク内のエンティティ（掃除可能なもののみ）が多すぎる場合、自動的に掃除をトリガーします。
- **安全な掃除**: ホワイトリストとブラックリストを設定可能。特定のブロック上のアイテムを無視する設定も可能。
- **複数ページのゴミ箱**: ゴミ箱のページ数をカスタマイズ可能。容量不足に悩む必要はありません。
- **チャンク保管庫**: 過負荷チャンクから回収したアイテムを通常のゴミ箱と分離して保存し、一覧表示、閲覧権限付与が可能。
- **カスタムフィルター**: 必要に応じて [式](#エンティティフィルター) を使用してエンティティフィルターをカスタマイズ可能。
- **拙い翻訳**: テキストの説明が曖昧だったり、表現が不明瞭だったりする可能性があります <del>（英語に限らず）</del>。
- **拙いコード**: 酷いコード + 杜撰なテスト = 臭いバグの山。

## TODO

- [ ] **ヒートマップ**: チャンク、座標、アイテムタイプに基づいてドロップアイテムのドロップ頻度を集計し、ヒートマップを生成する。

---

## 設定

竹葉清の設定エディター、または以下のファイルを直接編集して設定を変更できます。各項目の意味と有効範囲は、ゲーム内ツールチップおよび生成されたファイルのコメントを参照してください。

### 共通ファイル

- カウントダウン通知設定 [`config/aotake_sweep-warning.json`](/config/aotake_sweep-warning.json)
- サーバーゴミ箱データ `world/data/world_trash_data.dat`
- 竹葉清のワールドデータ `world/vanilla.xin/aotake_sweep/`
    - ドロップ統計 `drop_stats/*.json`（日付ごとに保存、例：`2025-02-24.json`）
    - チャンク過負荷一時保管 `chunk_vault/`
    - チャンク一時保管の閲覧権限 `chunk_vault_grants.json`
- Vanilla Xin シリーズ MOD 共通設定 `config/vanilla.xin/common_config.json`（既定言語、ヘルプのページ分割、仮想権限などの共通設定を保存）
- Vanilla Xin シリーズ MOD プレイヤーデータ `world/vanilla.xin/playerdata/*.nbt`（清掃通知、結果表示、警告音などのプレイヤー設定を保存）

### サーバー設定の要点（ゴミ箱関連）

- **dustbinPersistent**：ゴミ箱データを永続化するか
- **dropStatsFileLimit**：ドロップ統計ファイル数の上限（日付ごと）
    - `-1`：無効
    - `0`：制限なし
    - `1`～`3650`：直近 N 日分の統計を保持、超過分は最古のファイルから削除

2.1.2 から永続化が有効な場合は既存の日別 JSON に分割して追記します。`-1` で既存ファイルを削除せずに記録を停止できます。

### 回収先の登録

2.1.2 から、回収品をゴミ箱より先にチェストやストレージネットワークへ送れます。初期状態では登録先が空のため、従来の設定のまま動作します。

1. 設定権限のあるプレイヤーが 5 ブロック以内の容器の**アイテム搬入面**に照準を合わせ、`/aotake config container bind` を実行します。ディメンション、座標、面が保存され、再起動後も有効です。
2. ネットワークを優先する場合は、先にインターフェース、次に予備のチェストを登録します。`/aotake config container list` で順序と番号を確認できます。
3. `/aotake config container unbind 1` で先頭の登録を解除します。番号は 1 から始まり、解除後に振り直されます。面を変更するには解除してから再登録してください。

**搬入順序**：入らなかった分だけを次の登録先に送ります。満杯、搬入不可、チャンク未読み込みの登録先は飛ばし、残りは従来のゴミ箱と容量超過時の設定に従って処理します。削除対象になったレッドリストのアイテムと、チャンク一時保管庫に送られる回収品は搬入しません。

**互換性**：Forge 1.19.2 でバニラのチェスト、AE2 の ME インターフェース、RS のインターフェース、Sophisticated Storage の鉄の樽で確認済みです。他の容器は、指定面がローダーの共通アイテム API による搬入に対応している必要があります。Fabric 1.16.5 はバニラのホッパーの仕様に従います。ネットワークの電源と空き容量を確認し、取り外す前に入力バッファが空になるまで待ってください。

**手動設定（任意）**：サーバーの `config/aotake_sweep-common.toml` の既存の `[base.dustbin]` で `depositTargets` を編集します。以下は 1 個目の上面、次に 2 個目の南面から搬入する例です。

```toml
depositTargets = ["minecraft:overworld,4,-59,1,up", "minecraft:overworld,1,-59,1,south"]
```

`depositTargets` は搬入専用です。中身を消去できるゴミ箱として扱う `dustbinBlockPositions` に同じブロックを登録しないでください。登録は座標に紐づくため、ブロックを交換する前に解除してください。

### モジュールファイル

- 共通およびサーバー動作設定 [`config/aotake_sweep-common.toml`](/config/aotake_sweep-common.toml)
- クライアント設定 [`config/aotake_sweep-client.toml`](/config/aotake_sweep-client.toml)

---

## コマンド

デフォルト設定では、プレフィックス `/aotake` と共に使用します。

- **dustbin**: ゴミ箱を開く。
    - **引数リスト**:
        1. `[<ページ数>]`
- **chunkvault**: チャンク過負荷時に回収したアイテムを管理する。通常のゴミ箱とは別に保存されます。
    - **引数リスト**:
        1. `list [<ページ>]`: 保管庫 ID を一覧表示する。
        2. `open <ID> [<ページ>]`: 指定した保管庫を開く。
        3. `grant <ID> <プレイヤー>`: 指定した保管庫の閲覧権限を付与する。
- **sweep**: 手動で掃除をトリガーする。
    - **引数リスト**:
        1. `[<範囲>]`
        2. `[<ディメンション>]`
- **delay**: 次回の掃除トリガー時間を延期する。
    - **引数リスト**:
        1. `[<秒>]`
- **killitem**: ドロップアイテムを掃除する。
    - **引数リスト**:
        1. `[<範囲>] [<エンティティを含めるか>] [<エンティティリストフィルターを無視するか>]`
        2. `[<ディメンション>] [<エンティティを含めるか>] [<エンティティリストフィルターを無視するか>]`
- **clearcache**: キャッシュエリアのゴミを空にする。
- **dropcache**: キャッシュエリアのゴミをドロップアイテムとして空にする。
- **cleardustbin**: ゴミ箱を空にする。
    - **引数リスト**:
        1. `[<ページ数>]`
- **dropdustbin**: ゴミ箱をドロップアイテムとして空にする。
    - **引数リスト**:
        1. `[<ページ数>]`
- **opv**: プレイヤーに特定のコマンドを使用する権限を与える。
    - **引数リスト**:
        1. `<操作> <プレイヤー> [<コマンドタイプリスト>]`
- **language**: プレイヤーのデフォルト言語を設定する。
    - **引数リスト**:
        1. `<言語>`
- **config**: 設定を変更する。形式が複雑な `server` と `common` 設定の変更にはこのコマンドを使用しないでください。
    - **引数リスト**:
        1. `mode <モード>` 設定ファイルをプリセットモードにリセットする
        2. `disable <MODを無効化するか>` MOD 機能を一時的に無効にする
        3. `player <設定キー> <設定値>` プレイヤー設定を変更する
        4. `server <設定キー> <設定値>` サーバー設定を変更する
        5. `common <設定キー> <設定値>` 共通設定を変更する
        6. `container bind` / `container list` / `container unbind <番号>`: [回収先の登録](#回収先の登録)

---

## エンティティフィルター

説明の便宜上、エンティティフィルター式を **`AotakeEL`** と呼びます。
AotakeEL をサポートする設定項目：`entityList`、`entityRedlist`、`catchEntity`、`chunkCheckEntityList`。

定期掃除の `BLACK` モードで特定のドロップアイテムを除外するには、`itemResource` をアイテム ID と比較します。`resource` はエンティティの種類で、ドロップアイテムでは常に `minecraft:item` です。[設定例と上限の注意点（中国語）](../examples/entity-rules/#在定时清理中排除指定掉落物)には、種類別の上限とチャンク掃除の別リストについても記載しています。

2.1.1 以降は、既存のルールリストに `item:minecraft:sand` と記述してドロップした砂に一致させられます。AotakeEL の等値比較には `==` を使います。サーバーのローカル TOML の式はルールの読み込みに成功すると、元の設定をバックアップしたうえで生成されたスクリプトへの参照に置き換わります。[設定例（中国語）](../examples/entity-rules/#直接在配置名单中匹配物品)を参照してください。

### 例

#### エンティティ ID

1. 特定のエンティティ（例：矢 `minecraft:arrow`）
2. ある MOD 配下のすべて（例：[Diligent Stalker](https://github.com/Mafuyu404/DiligentStalker) `diligentstalker:*`）
3. 任意の MOD 配下のある ID（例：矢 `*:arrow`）

#### AotakeEL

1. [Create](https://github.com/Creators-of-Create/Create) でファン処理中のアイテム
   `isItem, createProcessing = [CreateData.Processing.Time] -> isItem && createProcessing != null && createProcessing > 0`
2. [Ice and Fire](https://github.com/AlexModGuy/Ice_and_Fire) の死亡した氷竜・火竜
   `resource, dead = <com.github.alexthe666.iceandfire.entity.EntityDragonBase:MODEL_DEAD> -> (resource == 'iceandfire:fire_dragon' || resource == 'iceandfire:ice_dragon') && dead == true`
3. エンティティ根からの反射（`<>` とは異なり **`DataParameter` を読まない**）
   `t = {persistentData.someKey}, tick -> t != null && tick > 60`
4. 宣言クラス付き反射（同期器パスと同じクラス判定）。段は **`.`** と **`:`** の混在可
   `v = {com.example.Entity:someField:child}`（`{com.example.Entity.someField.child}` と同趣旨）

### 説明

1. エンティティ ID のみの行も可。[エンティティ ID](#エンティティ-id) を参照。
2. エンティティ ID は設定にそのまま残り、次の AotakeEL と同じ対象に一致します。
    1. `minecraft:arrow` → `resource -> resource == 'minecraft:arrow'` または
       `namespace, path -> namespace == 'minecraft' && path == 'arrow'`
    2. `diligentstalker:*` → `namespace -> namespace == 'diligentstalker'`
    3. `*:arrow` → `path -> path == 'arrow'`
3. **AotakeEL 形式**：`変数宣言1, ..., 変数宣言n -> 論理式`
   カンマ、`->`、`=` は衝突時に `\` でエスケープ可能。

#### 変数宣言の種類

各要素は **`名前 = 右辺`** か、等号なしの **`名前`**（組み込み変数）のいずれか。右辺の形でデータ元が決まります。

| 種類            | 例                                                                     | 役割                                                                                                                                                                                                                                    |
|---------------|-----------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **組み込み**      | `resource`、`tick`、`clazz`                                             | 登録 ID・座標・クラス・手懐け等（下表）。**最も軽い。**                                                                                                                                                                                                       |
| **リテラル**      | `tag = 'foo'`、`tag = "bar"`                                           | 定数文字列。ほぼ無コスト。                                                                                                                                                                                                                         |
| **NBT パス**    | `t = [SomeMod.Data]` または `t = SomeMod.Data`                           | `entity.getPersistentData()`。数値→`Number`、集合→配列、他は文字列。無ければ `null`。**NBT 走査コスト。**                                                                                                                                                       |
| **`<…>` 同期器** | `dead = <pkg.Entity:FLAG>`、`v = <:FLAG>`、`v = <:a:b:0>`、`v = <a:b.c>` | まず `DataParameter`。**先頭が同期器でない**場合は下記ルールで反射にフォールバック。各段は **フィールド名 / Map キー / リスト・配列添字**。**キャッシュヒット時は軽いが、深いほど反射・コンテナ走査が重い。**                                                                                                            |
| **`{…}` 反射**  | `x = {field.sub.0}`、`x = {pkg.Entity:field:child}`                    | **`DataParameter` は使わない**。任意で **宣言クラス FQN**（`<>` と同じ判定）。先頭フィールドはそのクラス文脈で `entity` から読み、その後ネスト。宣言クラスなしは `Entity` 根から。**クラスなし時**は **`.` と `:` を同等の区切り**；字面は `\.`、`\:`。`Optional` / `OptionalInt` / `Atomic*` は式向けに正規化。**深い反射と同程度のコスト。** |

**パス解析（`<>` と `{}` 共通）**

- **宣言クラス**：先頭から、未エスケープの `.` / `:` で切った接頭辞について `Class.forName` が成功する **最長**
  を宣言クラスとし、残りをフィールド連（FQN 内は `.` のみ）。
- **宣言クラスあり**：残り（tail）を未エスケープの **`.`** と **`:`** で分割（混在可）。
- **`<>` かつ宣言クラスなし**（互換）：未エスケープの **`:`** のみで分割。**1 段だけ**のときは **全体を 1 セグメント**（`.`
  は名前の一部。例：`<MODEL_DEAD>`、`<foo.bar>`）。
- **`{}` かつ宣言クラスなし**：内側全体を **`.`** と **`:`** で分割（「宣言クラスありの tail」と同じルール）。`a.b.c` や
  `a:b:c` の記述が容易。

#### 論理式（右辺）

括弧、`!` `&&` `||`、比較・四則、`^`（`Math.pow`）、`:>` / `<:`（クラス関係）、`contains`、許可された `Math` 系関数（`sqrt`、`abs`、
`sin` 等）。変数名は左辺で宣言した名前。

#### 組み込み変数

`namespace`、`path`、`resource` / `location` / `resourceLocation`、`clazz`、`clazzString`、`itemClazz`、`itemClazzString`、
`name`、`displayName`、`customName`、`tick`、`num`、`dim` / `dimension`、`x` / `y` / `z`、`chunkX`、`chunkZ`、`hasOwner`、
`ownerName`。2.1 では `isItem` でドロップアイテムかどうかを判定し、`itemResource` でアイテム ID を取得できます（他のエンティティでは `null`）。

#### 性能・キャッシュ

- **ルール文字列ごとにキャッシュ**：初回だけ変数記述＋式 AST に分解し、同一文字列は再解析しない。
- **1 回の判定で `HashMap` を再利用**：ルール列を順に試すとき `clear` して使い回し、小オブジェクト削減。
- **パスはコンパイル時に分割**：`<>` / `{}` 内をエンティティ毎に毎回 split しない。
- **`DataParameter` キャッシュキー**：**`エンティティの実行時クラス :: 先頭キー`**。別エンティティ型で同名静的フィールドを取り違えないほか、
  **非互換型で失敗した `null` を、本来成功する型へ誤キャッシュしない**。
- **おおよその重さ**：組み込み／リテラル **<** 単一 `DataParameter` **<** NBT **≈** 深い反射。**軽いルールを前に**
  置くと短絡でわずかに有利。

---

## ビルド

Minecraft の各バージョンとローダーは、`forge/*`、`fabric/*`、`neoforge/*` ブランチで個別に管理されます。docs
ブランチには、保守対象の全ブランチを構築する共通バッチ入口があります。

```bat
scripts\build-all.bat
```

デフォルトではローカルの全ローダーブランチを構築し、`dev/*`、`maintenance/*` など他の名前空間は含みません。各ブランチは現在の作業ツリーを切り替えず、detached
一時 worktree で構築されます。

ビルドを実行せず、選択されたブランチと JDK 検出だけを確認します。

```bat
scripts\build-all.bat -ListOnly
```

glob 式でブランチを選択できます。

```bat
scripts\build-all.bat -BranchExpression "forge/*"
scripts\build-all.bat -BranchExpression "*/21.1"
scripts\build-all.bat -BranchExpression "forge/*,!forge/16.5"
scripts\build-all.bat -BranchExpression "fabric/18.2"
```

`!` で始まる式は一致するブランチを除外します。以前のパラメーター名 `-Branches` も別名として利用できます。

単一の対象ブランチへ切り替えた後は、直接ビルドすることもできます。

```bat
gradlew.bat clean test assemble
```

成果物は docs 作業ツリーの `builds/<MOD バージョン>/` に集約されます。通常の成果物では Banira Codex を別途導入する必要があり、ファイル名に
`-all` が付く成果物には対応する Banira Codex が含まれます。

現在は Minecraft 1.16.5、1.18.2、1.19.2、1.20.1、1.21.1 を保守しています。NeoForge は 1.21.1 から対応します。`maintenance/*`
以下の旧バージョンブランチは通常の保守対象外です。

---

## ライセンス

**MIT License**

質問や提案がある場合は、Issues または Pull requests を送信してください。
