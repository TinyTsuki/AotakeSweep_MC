# 竹叶清实体清理脚本示例

## 安装并启用

1. 将可信的 `.java` 脚本放入服务端运行目录下的 `config/vanilla.xin/aotake_sweep/scripts/`。文件名必须与实现 `EntityRule` 的公开类名一致，包名为 `xin.vanilla.banira.generated`。
2. 重启服务端，或执行 `/aotake config rules reload`。单文件脚本会自动发现，无需额外配置清单或绑定。
3. 在相应的规则列表中选中脚本 ID。ID 格式为 `script:` 加上去掉 `.java` 后的小写文件名。只把文件放进目录不会启用清理。

## 选择示例

| 示例 | 规则 ID | 适用场景 |
| --- | --- | --- |
| [CobblemonWild.java](CobblemonWild.java) | `script:cobblemonwild` | 用于 `BLACK` 模式的实体清理名单。匹配无主人且未处于对战锁定状态的 Cobblemon 宝可梦。需要匹配的 Cobblemon API，已在 Forge 1.20.1 / Cobblemon 1.5.2 上验证。 |
| [CreateProcessingProtection.java](CreateProcessingProtection.java) | `script:createprocessingprotection` | 用于自定义保护名单。匹配 `CreateData.Processing.Time` 大于 0 的物品实体。要保护这些物品，请在相应的实体或区块检查名单中启用 `WHITE` 模式并加入此规则。内置规则也会检查这个加工进度值。 |

**保护物品时请勿使用红名单。** 已进入清理范围的物品命中红名单后仍会被移除，只会跳过回收。强制清理选项也可能绕过已配置的过滤规则。

## 直接在配置名单中匹配物品

竹叶清 2.1.1 起，定时清理名单、区块清理名单和红名单可直接写 `item:命名空间:物品路径`，无需安装脚本。裸 ID（如 `minecraft:arrow`）仍按实体类型匹配。

例如，在现有的 `[base.sweep]` 段中设置下面这项，沙子若已被选中清理，将跳过回收：

```toml
entityRedlist = ["item:minecraft:sand"]
```

这个写法只决定**匹配谁**：定时和区块的实体名单在 `BLACK` 模式下清理匹配项，在 `WHITE` 模式下保护匹配项。数量超限规则保持独立。不要把红名单当成掉落物保护名单。

## 在 TOML 中编写 AotakeEL

同一个红名单示例也可以用 AotakeEL 表示。箭头右侧比较是否相等使用 `==`；单个 `=` 用在箭头左侧的变量绑定，例如 `createProcessing = [CreateData.Processing.Time]`。

```toml
entityRedlist = ["itemResource -> itemResource == 'minecraft:sand'"]
```

将表达式写入**服务端**的 `config/aotake_sweep-common.toml`。服务端读取配置后，竹叶清会在规则加载时解析、编译并备份原 TOML。成功后表达式会被回写为 `script:legacy_<哈希>`；解析或编译失败时原条目保留，可在日志中查看出错的名单和位置。裸实体 ID、`item:...` 和已加载的 `script:...` 引用不会重新生成脚本。原配置备份位于 `config/vanilla.xin/aotake_sweep/backups/rule-migration/<迁移编号>/original.config`。

## 在定时清理中排除指定掉落物

在 2.1 中，`resource`（别名 `entityResource`）读取实体类型 ID。落在地上的魔力钻石和原版圆石都属于 `minecraft:item`，所以要按物品区分时应使用 `itemResource`。`isItem` 用来判断实体是否为掉落物。

在服务端配置已有的 `[base.sweep]` 段中，按需修改这两个字段。下面保留箭、光灵箭和经验球的清理；普通掉落物照常清理，机械动力正在加工的物品、魔力钻石和星辉水晶不匹配这条掉落物规则。

```toml
entityListMode = "BLACK"
entityList = [
    "minecraft:arrow",
    "minecraft:spectral_arrow",
    "minecraft:experience_orb",
    "tick, isItem, createProcessing = [CreateData.Processing.Time], itemResource -> tick >= 5 && isItem && (createProcessing == null || createProcessing <= 0) && itemResource != 'botania:mana_diamond' && itemResource != 'astralsorcery:rock_crystal'",
]
```

- 每多排除一种物品，就在同一条规则末尾追加 `&& itemResource != '模组:物品'`。如果名单里还有其他会匹配该掉落物的条目（例如 `minecraft:item`），也要一并调整。
- 先判断 `createProcessing == null`，再比较数值。普通掉落物可能没有这个 NBT 键。2.1.1 迁移时也会修正长规则中的旧写法 `createProcessing <= 0 || createProcessing == null`。
- `entityListLimit` 是另一道按实体类型计数的上限。未被名单选中的掉落物仍按 `minecraft:item` 归为同一类，超过上限时仍可能被清理。排除定时名单匹配也不会修改区块清理的 `chunkCheckEntityList` 和 `chunkCheckEntityListMode`。

保存前备份配置；修改后重启服务端，检查日志是否有规则加载错误。用少量普通掉落物和一个要排除的物品测试一轮定时清理，再分别核对区块清理和超限场景。

## 在单文件规则中读取 NBT

| 接口 | 用法 |
| --- | --- |
| `persistentNumber(path...)` | 保留原始数值类型：`Byte`、`Short`、`Integer`、`Long`、`Float` 或 `Double`。 |
| `persistentString(path...)`、`persistentBoolean(path...)`、`persistentValue(MyType.class, path...)` | 路径不存在或类型不匹配时返回 `null`。布尔读取只接受值为 0 或 1 的 NBT 字节。 |
| `persistentList(path...)`、`persistentCompound(path...)` | 返回与原数据分离的只读快照，嵌套容器也只读。容器较大时，建议直接读取更具体的路径。 |
| `hasPersistentValue(path...)` | 只检查路径是否存在，无需复制值。 |

每个路径参数都是独立的键名，不会按点号拆分。例如，机械动力示例用 `persistentNumber("CreateData", "Processing", "Time")` 读取加工进度。遇到列表或数组时，十进制数字参数用于按索引读取。

Forge 和 NeoForge 读取实体的持久 NBT。Fabric 读取当前规则判断期间序列化出的实体 NBT，只能访问模组确实写进实体存档的数据。旧接口 `persistentInt` 保留原有的整数转换行为，且路径仍只支持复合标签的键。

## 兼容旧规则

保留已有的 `rules/manifest.json`、`rules/sources/` 和 `rules/bindings/`，旧版生成的规则仍会从这些位置读取编译所需的绑定。原先放在 `rules/local/` 的单文件脚本可继续使用；移到 `scripts/` 后 ID 不变。同名脚本以 `scripts/` 中的文件为准。
