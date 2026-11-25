# PowerShell 脚本

所有脚本都从仓库根目录运行。

| 脚本 | 用途 |
|---|---|
| `setup-db.ps1` | 首次初始化数据库（只跑一次） |
| `start-db.ps1` / `stop-db.ps1` | 启动 / 停止 PostgreSQL |
| `start-server.ps1` | 启动 Spring Boot（终端 1） |
| `start-desktop.ps1` | 启动 Electron（终端 2） |
| `verify.ps1` | 一键验证：后端测试 + checkstyle + 前端 lint + build |
| `count-source.ps1` | 统计源码行数 |
| `common.ps1` | 共享函数（被其他脚本 dot-source） |

环境变量由 `common.ps1` 的 `Import-HotelEnvironment` 从 `.local/connection.json` 注入。
