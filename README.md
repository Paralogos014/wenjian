# 文件 · Wenjian 0.6.0

在铁砧上把一本普通书改名为值班表的文件名，拿起来就能装订、翻页、转交。管理员也可以把 PDF 发到玩家收件箱。0.6.0 新增观察笔记本和村庄证言，支持 Minecraft Java 版 1.21.1 和 26.1.2。

极夜科工（Polar-Night Industry）开发与发布，联系邮箱 pn_industry@163.com。本模组为非官方 Minecraft 作品，未经 Mojang 或 Microsoft 批准，与两者无关联。

## 安装

从 [0.6.0 发布页](https://github.com/Paralogos014/wenjian/releases/tag/v0.6.0) 选择游戏版本。**单机、局域网房主和加入服务器的玩家装 client，独立专服装 server。** 每个实例的 `mods/` 中只保留一份「文件」。

| 游戏与运行环境 | 客户端、单机 | 独立专服 |
| --- | --- | --- |
| 1.21.1 · NeoForge 21.1.247 · Java 21 | `wenjian-neoforge-1.21.1-0.6.0-client.jar` | `wenjian-neoforge-1.21.1-0.6.0-server.jar` |
| 26.1.2 · NeoForge 26.1.2.130 · Java 25 | `wenjian-neoforge-26.1.2-0.6.0-client.jar` | `wenjian-neoforge-26.1.2-0.6.0-server.jar` |

专服和所有客户端的游戏版本、模组版本、模式都要一致。默认协议 `5`，旧版兼容模式为 `5-activity`，无法和 0.4.0 的协议混用。

**升级前请退出游戏、停服，备份整个世界和原模组。** 含文件簿、竹简、平放书或袖珍手记的旧世界，请在首次加载前给专服和每位玩家的 JVM 参数都添加 `-Dwenjian.legacy=true`，以后也保留这个设置。单机只设置客户端。跨游戏版本迁移另见下文。

## 观察笔记本与村庄证言

两件物品在两种模式下都能无序合成。

| 物品 | 每种材料各一个 | 用法 |
| --- | --- | --- |
| 观察笔记本 | 书、羽毛、墨囊、铜锭 | 放在背包或副手，右键翻阅，潜行右键暂停或恢复记录。 |
| 村庄证言 | 纸、羽毛、墨囊、红色染料 | 右键切换说法，潜行右键指认附近玩家，再潜行对空右键签署。 |

**观察笔记本**显示本人的最近 32 条不同观察。记录由接入 [FieldNotebook.record](src/neo/java/wenjian/gru/FieldNotebook.java) 的服务端模组提供，单独安装时可能一直为空。转交笔记本只交出物品，另一位玩家打开时会看到自己的记录。暂停后仍能查阅旧内容。

**村庄证言**默认指认「袭击村民」，也可切换为「伤害家畜」。靠近另一位看得见的玩家，指认后核对预览。在 1200 游戏刻内移开准星，避开方块与实体，潜行对空使用。签署后，其他人拿到证言可在原世界右键查验署名和说法。署名有效不能证明指控属实。

证言有效期 24000 游戏刻，正常速度下约 20 分钟。同一人至少间隔 100 刻才能再次签署，有效期内不能重复签署对同一人的相同指控。每位作者最多保有 16 份有效证言，整个世界上限 1024 份。

## 第一次装订

1. 准备一份自己有权分发的单页 PDF，命名为 `notice.pdf`。放进测试世界的 `wenjian/`，单机通常为 `saves/<世界名>/wenjian/`，专服通常为 `world/wenjian/`。
2. 用单机房主或权限等级至少为 2 的玩家拿**单独一本原版普通书**，对空气右键，选「单据」。多页稿优先选「档案簿」。
3. 在铁砧上将书改名为 `notice` 或 `notice.pdf`，手持它对空气右键装订。已经命名、还没装订的书可以潜行右键换型。装订失败时核对文件名、权限、书型与页数，等 30 秒后再试。
4. 再次打开成书，或交给另一位有权阅读的玩家。多页稿可按左右方向键、Page Up、Page Down 翻页，也可在页码框内输入数字后回车。

没有同名 JSON 时只能由房主或管理员装订，文稿不参与推送。默认按保密稿处理，标题显示为「保密文件」。书名隐藏不限制读者范围，指定读者需配置 `audience`。

## 向收件箱推送

另取一份可公开的单页 PDF，命名为 `schedule.pdf`。在同一目录创建 UTF-8 文本 `schedule.json`，写入以下内容。

```json
{
  "id": "shift",
  "confidential": false,
  "audience": "all",
  "allowBinding": true,
  "carriers": ["slip", "form"],
  "savePdf": false
}
```

这份样稿允许所有玩家用「单据」或「表单」装订，只分发页图。**铁砧填文件名 `schedule`，命令填配置 ID `shift`。** 管理员依次执行以下命令，每步等到收到反馈再继续。

| 命令 | 用途 |
| --- | --- |
| `/wenjian reload` | 重新读取文库，先处理配置错误 |
| `/wenjian preview shift` | 估算待发份数、在线未签收人次和无缓存传输量 |
| `/wenjian push shift` | 推送给符合条件的玩家，离线玩家可在有效期内登录补收 |
| `/wenjian status` | 查看文库、传输会话和后台队列 |
| `/wenjian withdraw shift` | 演练结束时撤下文稿，停止在线提供 |

玩家用 `/wenjianbox` 打开收件箱。已保存的公开页图、原件副本和截图不随撤下消失。保密稿也无法阻止截图或抄录。

需要按队伍发送时，可将 `audience` 设为 `team:blue`。需要定时分发时设置 `dailyAt` 和 `zone`，例如 `"20:00"` 和 `"Asia/Shanghai"`。默认不定时，未指定时区时采用 UTC。启用 `followLatest` 后，旧实体书可跟随同一策略系列的新版本，仍要检查权限和时限。完整字段及组合约束见 [DocumentPolicy.java](src/shared/java/wenjian/gru/DocumentPolicy.java)。

## 旧书册与联动

- 在兼容模式下，可用 `/give @s wenjian:binder` 取得文件簿，铁砧命名为 `值班表.txt` 后打开同名 UTF-8 文稿。潜行右键坚实方块顶面平放，右键阅读，有建造权限时可潜行空手右键取回。带同名 JSON 的受管 PDF 走原版普通书流程。
- 兼容模式下的空白袖珍手记可书写、转交续写，确认签名后整册只读。
- [思绪](https://github.com/Paralogos014/thoughts) 是可选联动。普通文稿实际显示后，`ReadingTitles` 只向本地监听方提供标题和去重标识，不导入 PDF 正文。
- 观察笔记本另走服务端联动。双方安装兼容的「思绪」时，新观察可把标识、标题和观察摘要传给本人的「思绪」。打开笔记本时还会尝试补发旧观察。
- 「证件」是单页书型。可出示、核验的证件需其他模组接入 `wenjian.api.CardViews`，独立安装没有发证命令。

## 文稿预检和迁移

仅导入可信且有权分发的文稿。PDF 须未加密，最多 32 MiB、512 页。兼容模式的 TXT 须为 UTF-8，最多 512 KiB。用对应版本的 Java 预检文稿目录，下例用 1.21.1 客户端包。

```sh
java -cp wenjian-neoforge-1.21.1-0.6.0-client.jar wenjian.reader.Preflight ./sample-documents
```

- 完整备份世界，保留 `wenjian/`、`wenjian-gru/`、适用的 `wenjian-event/`、玩家数据和世界数据。这些目录可能有原稿、观察、证言、授权索引和签收记录，请勿将它们或个人缓存放入整合包。
- 26.1.2 在新文件不存在时尝试从 `data/wenjian_statements.dat` 导入证言到 `data/wenjian/statements.dat`。兼容模式下还会从 `data/wenjian_library.dat` 导入旧书册到 `data/wenjian/library.dat`。原文件保留。若日志中出现导入警告，先在副本里排查，勿手动删除新文件。
- 以上导入只处理本模组的两类记录。先用备份副本验证整张地图和其他模组，再迁移正式世界。回退时一并还原旧版本和升级前的备份。
- `deleteSource` 默认关闭。显式启用并设定到期停读后会删除匹配版本的服务器原件，请先备份。

## 构建

从同一个仓库选择对应目录运行。首次构建需要下载依赖。Windows 下将 `gradlew` 换成 `gradlew.bat`。

| 目标 | 目录 | 命令 | 产物路径（相对仓库根目录） |
| --- | --- | --- | --- |
| 1.21.1 · JDK 21 | 仓库根目录 | `./gradlew clean build` | `build/libs/` |
| 26.1.2 · JDK 25 | `modern/` | `../gradlew clean build` | `modern/build/libs/` |

26.1.2 优先使用 `modern/src` 下的版本适配文件，其余源码、贴图和阅读器来自根目录。两套构建均校验 PDF 组件、运行单元测试、阅读器检查和分端入口检查。可在仓库根目录执行 `python art/models.py --check` 核对旧书册资源和语言文件。

发现 bug 可以[提 Issue](https://github.com/Paralogos014/wenjian/issues)，附游戏版本、模组版本、安装端、模式和复现步骤。也欢迎提交 PR。

[MIT](LICENSE) · [第三方声明](THIRD_PARTY.md)
