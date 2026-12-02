# closescreem（工作区入口）

这里的三个 `.cmd` 只是**入口转发**，正本在 `G:\trae\R1\closescreem\`，改逻辑改那份，别改这里。

| 入口 | 等于 |
|---|---|
| `灭屏-静默.cmd` | `G:\trae\R1\closescreem\run-silent.cmd` |
| `灭屏-锁鼠标.cmd` | `G:\trae\R1\closescreem\run-lockmouse.cmd` |
| `恢复屏幕.cmd` | `G:\trae\R1\closescreem\run-restore.cmd` |

- 屏幕黑 + 系统继续跑 + 声音静音；恢复时取消静音并点亮。
- 锁鼠标版下鼠标动不了，用 **Esc×3**、**Ctrl+Alt+Q** 或 **Alt+3** 退出。
- 桌面也有同名快捷方式（Alt+1 / Alt+2 / Alt+3）。
- 说明、原理、日志位置见 `G:\trae\R1\closescreem\README.md`。

> 这是本地小工具，不属于 UniCanta 的构建产物：不要加进提交，也不要指望 CI 跑它。
