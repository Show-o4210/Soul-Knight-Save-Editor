# 骑士档案馆

> 骑士档案馆 · 保持好奇。

2026 年 12 月 16 日，骑士档案馆停止维护。这里保留了开发过程中写下的一些界面组件、动画和测试。原应用已停止分发，不再提供安装包、版本适配或使用支持。

## 留下的几段代码

**从桌面端开始。** 早期的界面用 Python 和 PySide6 编写。在[桌面组件](desktop/gui/widgets)里，还能看到当时怎样让一排控件随窗口宽度自动换行，怎样把零散的信息排进卡片和表格。

**后来，界面搬到了手机上。** Android 版使用 Kotlin 和 Jetpack Compose。[背景绘制](android/app/src/main/java/com/example/soul_knight_save_editor/unlock/ArchiveArtwork.kt)保留了几个页面的配色和纹理。[备份目录](android/app/src/main/java/com/example/soul_knight_save_editor/unlock/BackupCatalog.kt)记录了另一处小设计，给备份改名时，只改标签，原件保持不动。

**还有一个彩蛋。** [字母动画](android/app/src/main/java/com/example/soul_knight_save_editor/unlock/CheerPhysics.kt)和[绘制代码](android/app/src/main/java/com/example/soul_knight_save_editor/unlock/ShowcheerEgg.kt)都留在这里。字母聚拢时，第一次发现它的人会看到页首那句话。再来一次，屏幕上写的是「欢迎回来，骑士。」

这些片段沿用原来的目录结构，部分依赖已移除，无法构建成完整应用。[测试目录](android/app/src/test)保留了动画和备份命名的测试。

## 致谢

感谢 @GangPeter、@liuliyu6、@duskdaylight 的贡献，也感谢每一位认真写下反馈、帮忙测试和陪伴项目走到这里的人。

[MIT License](LICENSE) · Show-o4210
