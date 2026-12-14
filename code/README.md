# 当前运行入口（CR-006 核心版）

从仓库根目录运行（已完成首次数据库初始化的环境）：

```powershell
.\code\scripts\verify.ps1
# 终端1：启动后端，显式准备演示酒店、房型、60天日历及5间实际房间
.\code\scripts\start-server.ps1 -Demo
# 终端2：打开桌面客户端
.\code\scripts\start-desktop.ps1
```

登录页仅显示登录注册，登录后通过顶部导航切换独立视图：登录/注册、查询住宿、确认预订、订单列表、订单详情和管理员退款。顾客下单成功后自动进入详情；返回列表后可再次查看订单。预订草稿可通过“待提交预订”返回，切换页面保留输入；连接检查位于底部“连接状态”。

演示密码统一为 `Demo12345`，用户名为 `demo_customer`、`demo_frontdesk`、`demo_manager`、`demo_admin`。演示数据只在 `-Demo` 或 `HOTEL_DEMO=true` 时初始化；已有同名账号、密码、日历和库存保持不变。正常注册仅创建顾客，前台、经理和管理员仍由受控入口创建。

操作顺序：顾客选择“泊居演示酒店”查询并下单、模拟支付 → 经理/前台登录确认 → 前台在入住日期内选足整单房间并勾选已现场核验身份 → 到达退房日期后整单退房 → 标记清洁。日期按上海时区计算；提前退房暂缓，因此当天新订一晚的订单需到次日才能正常退房。自动化测试通过可控时钟验证跨日流程。

顾客取消时显示截止时间和扣款比例；待确认全退，已确认在免费截止之后按订单快照扣费。可勾选模拟退款失败，再由 `demo_admin` 按原金额重试。重复操作保持资金和库存效果唯一。

- `POST /api/bookings/{id}/cancel`：顾客自己的订单，body `{ "simulateRefundFailure": false }`。
- `GET /api/stay/rooms?roomTypeId=...`：本酒店前台查询实际房间。
- `POST /api/bookings/{id}/check-in`：前台提交 `{ "roomIds": [1,2], "identityChecked": true }`，整单分配，不重复扣间夜库存。
- `POST /api/bookings/{id}/check-out`：前台到期退房，房间转待清洁；`POST /api/stay/rooms/{id}/clean` 完成清洁。
- `GET /api/admin/refunds`、`POST /api/admin/refunds/{bookingId}/retry`：管理员退款查看及重试。

V3 新增实际房间及入住明细关联，V1/V2 保持不变。后台和SQL迁移使用本地PostgreSQL；当前开发环境为17.4。Electron仅允许固定API路径及GET/POST，通过隔离的preload桥访问本机后端，会话只保存在内存。

当前已完成核心业务，备份恢复、性能验收和最终实验材料仍待处理；管理、统计及特殊流程见 requirements.md 的 CR-006。下文说明环境、验证及核心接口。

# Lab3 · 酒店预订桌面应用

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

Java 21 / Spring Boot 3.5.16 / Flyway 11.20.3 / Maven 3.9.9；PostgreSQL 17.4；Electron 45.4.1 / React 19.3.1 / TypeScript 5.9.3 / Vite 8.3.8。完整前端版本以锁文件为准。

数据库使用 Flyway 迁移。`V1__booking.sql` 是 M0 基础表结构，M1 起新增迁移扩展；已经应用的迁移保持不变。V2 保存酒店决定，V3 增加实际房间和入住关联。

人工逐行阅读及阶段验证记录见 `development-log.md`。

## 下单接口

`POST /api/bookings` 要求顾客 Bearer 会话及 UUID 格式的 `Idempotency-Key`。请求包含 `roomTypeId`、`checkIn`、`checkOut`、`rooms`、`guests`、`contactName`、`phone`、`guestNames`、`confirmSimilar` 和必填的 `confirmedAmount`（例如字符串 `"700.00"`），金额取自顾客确认的报价。

服务端锁定顾客和逐日日历后校验。成功返回订单；业务拒绝返回 409 和 `error`：`SIMILAR_EXISTS` 附带已脱敏的 `existingBookings`，`PRICE_CHANGED` 附带字符串 `currentAmount`，其他日历/库存结果为 `MISSING_CALENDAR`、`STOP_SELL`、`INSUFFICIENT_STOCK`。

同号同参重放首次成功或业务拒绝结果；同号异参返回 `IDEMPOTENCY_KEY_MISMATCH`。接受新报价、确认继续预订或缺房后重新尝试时换新请求号；网络重试保持原号。技术故障整体回滚，允许原号重试。指纹规范化确认布尔值与金额数值，并保留文本字段边界。手机号在创建、列表、详情、相似提示及成功重放中统一默认脱敏；当前没有提供完整手机号读取接口。

原开发版本的指纹算法已调整，旧开发请求号可能返回参数冲突；请为新的演示操作生成新号，已有订单和数据库保留。

## 日历调整与订单快照

经理通过 `POST /api/manager/room-types/{id}/days` 提交日历数组。修改已有日期的价格或总库存时，每个变更项都要填写非空的 `reason`。首次建档可省略原因。未改变存储值的重复提交不会新增调整日志。

~~~json
[{"stayDate":"2027-01-01","price":320.00,"total":4,"reason":"其他渠道占用"}]
~~~

原因缺失返回 HTTP 400 和 `MISSING_ADJUSTMENT_REASON`。完整审计明细 JSON 超过数据库的 300 字符限制时返回 HTTP 400 和 `ADJUSTMENT_REASON_TOO_LONG`。任一日期失败会回滚整批日历和审计写入。

新订单的 `booking.snapshot` 保留成交时的 `hotelName` 和 `hotelAddress`。旧订单原有快照保持不变。

## 支付、酒店决定与超时

- `POST /api/bookings/{id}/pay`：顾客只能支付自己的订单，请求体 `{"simulateFailure":false}`；可省略请求体，模拟失败用 `true`。失败返回 409 `PAYMENT_FAILED`，原支付截止时间保持不变。
- `POST /api/bookings/{id}/decision`：本酒店前台或经理提交 `{"accept":true}` 确认，`false` 拒单。`accept` 必填；管理员无此操作权限。
- 取得账户和订单锁后读取服务端时间，等于截止时间即超时。支付成功开启新的 15 分钟确认期。支付超时取消且无退款；酒店拒单或确认超时取消并模拟完成全额退款，库存及全部房间明细随整单更新。
- 实时操作发现超时，会提交取消结果后返回 409 `PAYMENT_EXPIRED` 或 `CONFIRMATION_EXPIRED`；已由扫描处理的终态订单返回状态冲突。重复成功支付或同一酒店决定返回订单当前视图，资金、库存及成功审计只执行一次。与原酒店决定相反的操作拒绝。
- 本阶段支付和决定按订单唯一资金记录及持久化决定防止重复效果，不使用下单的 `Idempotency-Key`。顾客取消支持模拟退款失败，管理员通过退款重试接口处理；酒店拒单和超时退款直接模拟成功。
- 扫描启动后运行，默认每轮结束后间隔 30 秒，配置 `hotel.scheduler.fixed-delay-ms` 可调整。`HOTEL_SCHEDULER=false` 可关闭；下次启动会扫描积压的逾期订单。单笔技术故障回滚并记录日志，下轮仍可重试。
- Flyway 新增 V2，为订单保存酒店决定；V1 保持不变。
