# Lab3 · 酒店预订桌面应用

当前阶段：**M0 工程搭建完成，M1 业务开发尚未开始**。

本阶段提供真实 PostgreSQL 初始化、版本化建表、Java 健康接口、React 连接检查界面及 Electron 窗口。界面只检查基础连通性，尚无登录、查询、预订或支付功能。

## 环境与启动

在仓库根目录 `lab/lab3/NJUCS-SE-2026fall-lab` 打开 PowerShell。需要 Java 21、Node.js（本次实测 24.21.0）与 npm；首次运行需要联网下载依赖。数据库采用项目目录下的便携 PostgreSQL，无需安装系统服务。

```powershell
# 首次准备；生成随机本机密码，不会清空已有数据库
.\code\scripts\setup-db.ps1

# 首次安装前端依赖；以后按 package-lock.json 重现
Push-Location code\desktop
npm.cmd ci --cache ../../.local/npm-cache
Pop-Location

# 后端构建、真实数据库测试、风格检查、前端检查与构建
.\code\scripts\verify.ps1

# 终端一：启动 Java 服务，按 Ctrl+C 停止
.\code\scripts\start-server.ps1

# 终端二：启动桌面窗口
.\code\scripts\start-desktop.ps1
```

启动顺序：数据库 → Java 服务 → Electron。Windows 下重新构建前先在服务终端按 Ctrl+C，释放正在运行的 JAR。窗口关闭后服务和数据库仍保持运行；结束开发时在服务终端按 Ctrl+C，再执行 `stop-db.ps1` 停止本项目数据库。

端口：Java `127.0.0.1:8080`；PostgreSQL `127.0.0.1:55432`。`hotel` 是开发库，`hotel_test` 是隔离测试库。`verify.ps1` 仅对测试库运行集成测试。随机数据库密码保存在忽略的 `.local/connection.json`，开发库初始用户用于本机开发；不要上传 `.local`。

可用健康接口为 `GET /api/health`，返回服务、数据库、迁移版本和检查时间。数据库不可用时返回 HTTP 503，不向客户端返回连接串或底层数据库异常。

## 验证入口

```powershell
# 服务已启动时，隐藏窗口完成实际 Electron → Java → PostgreSQL 检查并退出
.\code\scripts\start-desktop.ps1 -Smoke

# 查看分类后的阶段源码规模；输出物理行和非空行，最终代码统计另按规约执行
.\code\scripts\count-source.ps1
```

隐藏窗口检查还验证页面标题、React 标题、两个“已连接”标签及 Node.js 未暴露给界面。当前环境的隐藏窗口截图不稳定，M0 使用实际 API 与 DOM 状态验证，视觉验收待人工打开窗口完成。浏览器开发预览可在 desktop 下使用 `npm.cmd run dev`，业务接口由 Vite 代理到本机服务；交付入口保持为 Electron。

首次 `verify.ps1` 会下载 Maven Wrapper 和依赖，缓存存放 `.local`。Windows 若提示脚本执行策略限制，按你的本机策略允许这些已检查的项目脚本；无需修改系统服务或全局环境变量。

## 当前版本

Java 21 / Spring Boot 3.5.16 / Flyway 11.20.3 / Maven 3.9.9；PostgreSQL 18.6；Electron 45.4.1 / React 19.3.1 / TypeScript 5.9.3 / Vite 8.3.8。完整前端版本以锁文件为准。

数据库使用 Flyway 迁移。`V1__booking.sql` 是 M0 基础表结构，M1 起新增迁移扩展；已经应用的迁移保持不变。实际房号、完整酒店资料维护等在后续切片补齐。

备份归档、性能验收、业务权限和完整预订流程尚待后续阶段实现。M0 的通过范围限于工程连通与基础数据库约束。人工逐行阅读状态见 `development-log.md`。
