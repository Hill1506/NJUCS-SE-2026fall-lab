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

`start-db.ps1` 将数据库启动进程的输入输出与当前命令管道隔离，并执行带认证的 SQL 就绪检查；只有检查成功，`verify.ps1` 才会继续运行测试。启动失败时查看 `.local/postgresql.log` 和 `.local/pgctl-start.stderr.log`，停止项目数据库使用 `stop-db.ps1`。
