# 项目架构

## 顶层结构

```
NJUCS-SE-2026fall-lab/
├── code/                    # 源代码和脚本
├── UI界面/                 # 保留的原 UI 设计稿
├── UML/                    # 当前设计源图及 PNG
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
│       │       └── db/migration/               # V1～V3 迁移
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
│       ├── main.tsx / App.tsx       # 入口、外壳及导航
│       ├── useAppModel.ts           # 共享状态和业务操作
│       ├── pages/                   # 六个独立业务视图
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
                                              Spring Boot Controller → Service → JDBC → PostgreSQL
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

## 核心实现位置

- 预订：BookingController / BookingService / BookingRepository；支付、酒店决定、取消及退款：BookingLifecycleController / BookingLifecycleService / LifecycleRepository。
- 超时：BookingExpiryScheduler 复用服务事务。锁顺序为顾客账户、订单、日期递增的日历行；房间分配按 ID 递增锁定。
- 履约：StayController / StayService；V3 添加实际房间和入住关联，唯一索引保护同一房间的在住分配。
- 前端：desktop/src/App.tsx 负责导航，pages/ 拆分业务视图，useAppModel.ts 保留共享状态；api.ts 封装请求；electron/main.cjs 和 preload.cjs 提供白名单桥接。
- 演示数据：DemoSeeder，显式开启并保留已有数据。
- UML 与详细事务边界见 design.md。原 UI 设计稿按用户要求保留，当前分页面实现以源码为准。

## 本地产物

server/target、desktop/node_modules、desktop/dist 是可重新生成的构建或依赖目录，已忽略。.local 包含本机数据库、凭据和缓存，也已忽略；清理时须保护数据库和备份。
