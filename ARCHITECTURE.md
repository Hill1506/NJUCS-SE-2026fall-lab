# 项目架构

## 顶层结构

```
NJUCS-SE-2026fall-lab/
├── code/                    # 源代码和脚本
├── UI界面/ UML/             # 设计稿
├── .local/                  # 本地运行时（DB、密码、缓存）· 已 gitignore
├── requirements.md          # 完整需求
├── design.md                # 架构设计
├── implementation-plan.md   # 里程碑切片
├── development-rules.md     # 编码规约
└── ARCHITECTURE.md          # 本文件
```

## code/ 结构

```
code/
├── server/                          # Spring Boot 后端（Java 21）
│   ├── pom.xml                      # Maven 配置
│   ├── mvnw / mvnw.cmd              # Maven Wrapper
│   ├── checkstyle.xml               # 代码风格
│   └── src/
│       ├── main/
│       │   ├── java/cn/edu/nju/hotel/    # Java 源码
│       │   └── resources/
│       │       ├── application.properties
│       │       └── db/migration/V1__booking.sql
│       └── test/java/cn/edu/nju/hotel/   # 集成测试
│
├── desktop/                         # Electron + React 桌面端
│   ├── package.json
│   ├── vite.config.ts / tsconfig.json / eslint.config.js
│   ├── index.html                   # 唯一 HTML 入口（含 CSP）
│   ├── electron/
│   │   ├── main.cjs                 # 主进程：窗口、IPC
│   │   └── preload.cjs              # 安全桥
│   └── src/
│       ├── main.tsx                 # React 入口
│       ├── api.ts                   # HTTP 封装
│       └── style.css
│
└── scripts/                         # PowerShell 自动化
    ├── setup-db.ps1 / start-db.ps1 / stop-db.ps1
    ├── start-server.ps1 / start-desktop.ps1
    ├── verify.ps1 / count-source.ps1
    └── common.ps1
```

## 数据流

```
React UI → api.ts → window.hotel.xxx (IPC) → electron/main.cjs → fetch
                                                                  ↓
                                              Spring Boot HealthController → PostgreSQL
```

浏览器 dev 模式跳过 IPC，直接 `fetch('/api/...')` → Vite 代理到 8080。

## 端口

- `127.0.0.1:55432` PostgreSQL（`hotel` / `hotel_test`）
- `127.0.0.1:8080` Spring Boot
- `127.0.0.1:5173` Vite dev（仅 `npm run dev`）

## 安全机制

- DB 随机密码（`.local/connection.json`，已 gitignore）
- 后端异常不返回连接串
- Electron：CSP + contextIsolation + sandbox + IPC 白名单

## M1 加新功能的位置

| 要做什么 | 文件 |
|---|---|
| REST 端点 | `server/.../cn/edu/nju/hotel/XxxController.java` |
| 业务逻辑 | 同包 `XxxService.java` |
| 新表 / 改表 | `server/.../db/migration/V2__xxx.sql` |
| 前端页面 | `desktop/src/pages/XxxPage.tsx` |
| 前端 API | `desktop/src/api.ts` |
| Electron IPC | `desktop/electron/main.cjs` + `preload.cjs` |

## 可删除的目录

`server/target/`、`desktop/node_modules/`、`desktop/dist/`、`.local/` — 全部是构建/运行时产物，已 gitignore。
