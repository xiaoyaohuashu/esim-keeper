# eSIM 管家（eSIM Keeper）

管理可插拔 eSIM 卡（eUICC）的 Android App，基于 [EasyEUICC / OpenEUICC](https://gitea.angry.im/PeterCxy/OpenEUICC) 修改。在原来的 eSIM 管理功能上，加了号码、保号到期日和日历提醒。

这是个人自用的非官方修改版，与 OpenEUICC 项目及任何运营商无关。遇到问题请不要反馈给上游。

## 比原版多了什么

- 列表卡片直接显示运营商图标、国家、手机号码、剩余天数和到期日
- 保号记录：记录号码、周期、到期日和保号方式（充值 / 消费），续期后一键更新
- 到期前 7、3、1 天中午 12 点，由手机日历提醒
- 防误删：开启保护的 eSIM 不显示“删除”
- 防误停：不能直接停用正在使用的 eSIM，避免手机读不出卡
- 记录可以导出、导入（备份文件里有明文号码，请自己保管）

新增界面只有简体中文。

## 使用条件

- Android 9 或更高版本
- 可插拔的 eSIM 卡，并且卡的 ARA-M 里要有**你自己签名证书**的 SHA-1，否则 App 读不到卡。USB 读卡器不受这个限制
- 不能管理手机内置的 eSIM

## 自己编译

本仓库不提供安装包和签名密钥。

1. 连同子模块一起克隆：

   ```bash
   git clone --recurse-submodules https://github.com/xiaoyaohuashu/esim-keeper.git
   ```

2. 准备 JDK 21、Android SDK 37 和 NDK 29.0.14206865。
3. 在根目录创建 `keystore.properties`，格式见 [README-OpenEUICC.md](README-OpenEUICC.md) 的 Building (Gradle) 一节。这个文件和密钥不要提交。
4. 编译：

   ```bash
   ./gradlew :app-unpriv:assembleRelease
   ```

   安装包在 `app-unpriv/build/outputs/apk/release/`。

## 说明

- 主要改动在 `app-unpriv` 的 `keeper` 包和界面资源，从 2026-12-13 开始修改，完整差异见提交记录。
- 新增代码由 AI（Claude）协助编写。
- 删除 eSIM 后可能无法恢复，请谨慎操作。本软件不提供任何担保。

## 许可

与上游相同：GNU GPL v3（不含“或更高版本”），见 [LICENSE](LICENSE)。`libs/lpac-jni` 和 `art/` 的许可见 [README-OpenEUICC.md](README-OpenEUICC.md)。

`app-unpriv/src/main/res/drawable-nodpi/` 里的运营商图标是各自公司的商标，只用来标识对应的运营商，不在 GPL 授权范围内。权利人如需移除，请提 issue。
