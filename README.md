# Reading Pane

A free, open-source plugin that opens the WeRead website in a central IntelliJ IDEA editor tab. It is an independent project and is unaffiliated with WeRead or JetBrains. Reading access follows the website's own account and subscription rules.

## 使用

1. 在 IDEA 的 **Tools → Open Reading Pane** 打开阅读标签，macOS 可用 **Option+W**。
2. 在微信读书原网页扫码登录并选书。
3. 点击工具栏的文档图标切换视图。齿轮里可配置标签名、正文宽度、阅读缩放、背景色和整页不透明度。

文档视图调整原网页样式，由微信读书继续渲染正文和插图。账号登录由站点和 IDEA 内嵌浏览器处理。插件在本地保存外观设置和最近打开的书页路径。

## 构建

需要 JDK 21。构建配置面向 IntelliJ IDEA 2026.2–2026.3，IDE 需带 JCEF。

```sh
./gradlew buildPlugin verifyPluginStructure
```

安装包位于 `build/distributions/`。在 IDEA 的 **Settings → Plugins → Install Plugin from Disk…** 选择 ZIP 试装。

## 签名和许可

`certificates/release.pem` 是维护者的公开签名证书。构建自己的版本无需使用维护者的密钥。需要签名时，请用自己的证书和私钥配置 Gradle 的 `signing`，再运行 `./gradlew signPlugin`。维护者私钥保存在 Git 忽略的 `.signing/` 目录。

项目免费并开放源码，采用 [MIT 许可证](LICENSE)。你可以自由克隆、修改、分享和再发布，保留许可证及版权声明即可。
