# 许可与依赖

极夜科工（Polar-Night Industry）的原创程序代码和说明采用 [MIT](LICENSE)。本仓库中五种书册的模型、图集与四张自绘封面图标由极夜科工制作，随项目提供，可随本模组使用与分发。MIT 不授予其他项目、组织标识或玩家文稿的权利。

## PDF 渲染

构建时从 Maven Central 取得以下组件。JAR 保持上游原始内容，以 `.bin` 后缀存放在 `wenjian/embedded/`，由世界主机的独立类加载器使用。其原始许可与通知同时保存在模组 JAR 的 `third-party/<组件文件名>/META-INF/` 中。校验值见 [SHA-256 清单](gradle/pdf-sha256.json)。

| 组件 | 版本 | 许可 |
| --- | --- | --- |
| [Apache PDFBox、FontBox、PDFBox IO](https://pdfbox.apache.org/) | 3.0.8 | [Apache-2.0](https://www.apache.org/licenses/LICENSE-2.0)，含各包随附的第三方声明 |
| [Apache Commons Logging](https://commons.apache.org/proper/commons-logging/) | 1.4.0 | [Apache-2.0](https://www.apache.org/licenses/LICENSE-2.0) |

`renderer.bin` 由本项目的 `src/renderer` 生成。Gradle Wrapper 按其上游许可保留。Minecraft、NeoForge 和开发依赖由各自的权利人提供，不随本项目改用 MIT。
