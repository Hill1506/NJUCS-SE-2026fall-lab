# 酒店预订系统实现设计（CR-006）

核对日期：2026-11-25。依据为 requirements.md 顶部 CR-006、当前 Java/React/Electron 源码及 Flyway V1～V3。本文描述已经落地的核心设计；性能、恢复与最终交付验收单独列为待完成。历史设计可从 Git 追溯。

## 1. 本次核对及处理

| 原设计与实现的差异 | 当前设计处理 | 实现依据 |
|---|---|---|
| 文档和图停留 M0，登录、业务和扫描均标记未实现 | 更新为当前核心闭环及共用角色页面 | account、hotel、booking 包与 desktop/src |
| Room/分房仍标记后续建表 | 补 physical_room、stay_detail.room_id、在住唯一索引 | V3__rooms.sql、StayService |
| 订单状态图包含未入住、停售取消和联系人修改 | 删除当前不可达业务转换，明确暂缓；历史枚举/字段保留 | CR-006、BookingState、各业务 Service |
| 下单时序称先占用请求唯一键，缺房返回具体日期 | 改为先锁顾客账户再查请求结果；缺房只返回错误码 | BookingService.create、BookingRepository.lockCustomer |
| 每个命令校验版本号的设计描述 | 改为数据库行锁互斥；version 递增记录，不作客户端乐观锁条件 | 生命周期及入住退房 SQL |
| Controller→Service→Repository 被描述为所有入口的强制分层 | 标明 StayService 和退款列表少量直接 JDBC 调用 | StayService、StayController.refunds |
| 未表示支付/确认重复请求与下单幂等的区别 | 下单重放首次持久化结果；支付/酒店决定依据唯一支付及 hotel_accepted 返回当前订单视图 | request_result、V2、BookingLifecycleService |
| 只描述订单状态，缺少退款和物理房态 | 增加退款失败重试、清洁状态及其独立关系 | refund、physical_room、StayService |
| 没有核心业务类之间的实际依赖图 | 新增 UML实现类图，原类图明确为持久化概念/Java record混合模型 | 五张图对应下节文件映射 |

本轮修改设计文档与图，不通过改变代码来迁就旧图，也未把未完成验收项目改为已完成。

## 2. 组件边界

Electron提供桌面窗口，React/TypeScript由App.tsx按角色切换登录、查询、预订确认、订单列表、订单详情和退款六个页面组件，每次挂载一个页面；登录页隐藏业务导航，顾客登录后提供查询入口，报价后端公开访问规则保持不变。useAppModel.ts持有共享会话、报价草稿和幂等请求，页面切换保留未提交预订；退出和认证失效清理相关状态。api.ts调用受限preload桥，main.cjs检查固定API路径和GET/POST方法后访问回环地址Java服务。独立上下文、sandbox和关闭Node集成保持启用，会话令牌只驻留界面内存。后端维护接口保留，但桌面管理界面暂缓。

后端使用Java 21 / Spring Boot，RoleInterceptor解析会话和角色；部分认证入口自行校验。Controller处理HTTP，Service判断订单/酒店归属、状态、期限和事务；Repository或少量直接JdbcTemplate调用操作PostgreSQL。AuthExceptionHandler统一响应业务错误，并在业务事务结束后记录越权拒绝。UI隐藏按钮仅辅助展示，授权由服务端执行。

BookingExpiryScheduler默认启动后扫描，轮间延迟30秒；每笔过期订单单独调用Service事务，单笔异常记录后继续，下轮仍可重试。DemoSeeder只在显式hotel.demo=true时准备演示数据，已有数据保持不变。开发hotel与测试hotel_test隔离。

## 3. UML与文件映射

Java路径前缀为 `code/server/src/main/java/cn/edu/nju/hotel/`，迁移位于 `code/server/src/main/resources/db/migration/`。

| 模型/职责 | 当前文件或SQL表 | 说明 |
|---|---|---|
| Account / LoginSession / 身份权限 | account/Account.java、AccountService、SessionService、RoleInterceptor、AuthController | BCrypt密码；随机会话令牌只保存SHA256；登录失败计数和锁定；公开注册仅顾客 |
| Hotel / RoomType / RoomTypeDay | hotel包的record、Service、Repository | 基础维护接口、逐夜价格库存与容量查询；对应V1 |
| Booking / 成交快照 | booking/Booking.java、BookingService、BookingRepository；booking.snapshot | 快照为JSONB，未单独建立BookingSnapshot实体 |
| NightAllocation / StayDetail | night_allocation、stay_detail；BookingRepository、StayService | 按住宿晚与每间房分别保存；SQL概念无单独Java实体 |
| PhysicalRoom | physical_room；StayService.Room查询投影 | V3物理房间，room_id可空，入住时关联 |
| Payment / Refund | payment、refund；LifecycleRepository | 每订单最多一条成功支付与一条整单退款；payment存在表示成功支付 |
| 酒店决定 | V2 booking.hotel_accepted | 独立读取可空布尔，未加入Booking record；重试识别原决定 |
| RequestResult | request_result；BookingService、BookingRepository | 账号+UUID唯一；一次读出请求指纹和首次JSON结果 |
| AuditLog | audit_log、AuditLogRepository、AuthExceptionHandler | 成功事件与业务同事务；拒绝记录在回滚后写入 |
| 支付/确认/取消/超时 | BookingLifecycleController、BookingLifecycleService、LifecycleRepository | 复用锁定和库存释放，退款金额来自支付或订单快照 |
| 入住/退房/清洁 | StayController、StayService | 前台本酒店整单操作，身份核验保存确认审计，不保存证件号 |
| 桌面交互 | App.tsx、pages/、useAppModel.ts、api.ts、main.cjs、preload.cjs | 组件导航与独立业务页面，支持相似提示、改价确认与重试。退出和认证失效共用清理逻辑，丢弃订单、房态操作和待重试草稿等会话数据 |

类图中的组合和基数表示业务语义，应用事务保证一单1～3条房间明细及每晚占用；数据库未使用级联删除实现组合。部分唯一索引只限制CHECKED_IN明细，使物理房间可以关联多条历史明细。

## 4. 事务、锁与请求重试

### 下单

1. 检查身份、UUID、日期区间与间数，按字段边界构建指纹；相似确认空值视为false，金额规范化尾零。
2. 锁定顾客account行，读取账号+请求号的首次结果。同参重放，异参409。该锁同时协调同顾客不同请求号的相似检查。
3. 验证房型容量，未明确继续时查询同顾客同房型日期重叠的非终态订单，提示后必须以新号明确继续。
4. 日期递增锁定日历，通过 `StayPricing` 逐晚校验和计算总价，遇首个失败即结束。全部日历可用后比较confirmedAmount。报价使用同一规则检查批量读入的日历。此阶段尚未占库。
5. 成功时更新occupied，写订单、逐晚占用、每间明细、成交快照、首次结果及审计，一起提交。

缺日历、缺房、停售标记、改价和相似提示作为409业务结果持久化重放，专用BusinessRejected异常保留提交；非法参数、越权等拒绝不归入该结果缓存。所有可持久化业务拒绝发生在占库之前。技术故障整体回滚且不保留首次结果，原号可重试。缓存当前没有清理任务。

### 已有订单与实际房间

生命周期先读取订单所有者，再锁顾客账户，通过 `BookingRepository.findForUpdate` 锁定并读取订单。需要释放库存时按住宿日期递增操作。入住与退房复用账户→订单锁，然后按实际房间ID递增锁定或更新。清洁只锁单个实际房间。日历批量维护也按日期排序，避免反向锁序。

支付金额来自订单，退款金额由成功支付/快照计算；唯一订单支付/退款约束与订单锁限制重复资金效果。hotel_accepted记录酒店决定，同一决定重复返回当前视图，相反决定按状态拒绝。重复入住还会核对已分配房间集合；重复退房不再把已清洁的房间改回待清洁。

version目前用于记录转换次数，更新没有`WHERE version = ?`条件，当前并发控制依赖行锁。

## 5. 时间、金额与履约规则

- 日期解释和业务展示使用Asia/Shanghai，期限存Instant。支付和确认在取得账户/订单锁后读服务端时钟，now >= deadline即超时；实时超时先提交取消效果再返回409，后台扫描复用同一规则。
- 订单创建设置15分钟支付期；支付成功设置新的15分钟确认期。模拟支付失败保留审计和原期限，不生成成功支付记录。
- 免费取消截止为入住日上海时间00:00前24小时，创建时保存。待支付取消无退款，待确认取消全退；已确认订单在免费截止点及之前全退，之后按订单金额×保存比例计算扣款，四舍五入到分。
- 退款FAILED/COMPLETED独立于订单CANCELLED。当前模拟失败入口位于顾客取消，拒单和确认超时走模拟退款成功路径；管理员按原金额重试，保留失败历史，不再次释放库存。
- 入住要求前台属于本酒店，已确认，上海日期满足checkIn <= today < checkOut，现场身份核验确认，所选房间数量等于整单间数且全部同房型、无重复、CLEAN。全部通过后统一写CHECKED_IN，不重复扣间夜库存。
- 退房要求today >= checkOut；统一转COMPLETED，实际房间转DIRTY。已使用间夜的历史占用保留，前台清洁将房态改回CLEAN。入住明细从PENDING转CHECKED_IN，再转COMPLETED；取消则转CANCELLED。
- BigDecimal负责金额运算，主要订单/报价DTO以十进制字符串传输。默认订单返回手机号脱敏，当前不提供完整手机号读取接口。

## 6. 图和当前可达状态

- [持久化类图](UML/UML类图.puml)：Java record和SQL概念映射；[PNG](UML/UML类图.png)。
- [实现类图](UML/UML实现类图.puml)：核心Service/Repository依赖；[PNG](UML/UML实现类图.png)。
- [组件图](UML/UML组件图.puml)：桌面IPC、后端鉴权、事务与数据库；[PNG](UML/UML组件图.png)。
- [状态图](UML/UML状态图.puml)：订单、退款及实际房间的已实现转换；[PNG](UML/UML状态图.png)。
- [时序图](UML/UML时序图.puml)：真实下单路径、失败结果提交和同号重放；[PNG](UML/UML时序图.png)。

订单可达状态为PENDING_PAYMENT、PENDING_CONFIRM、CONFIRMED、CHECKED_IN、CANCELLED、COMPLETED。NO_SHOW仅保留在历史约束和枚举，无当前转换；refund.PENDING仍为表默认值，当前写入显式指定FAILED或COMPLETED。stopped检查保留，停售管理和受影响订单处理暂缓。联系人备注修改、未入住/迟到处理、统计及日志检索界面、复杂改订、延住、提前退房按CR-006暂缓。

## 7. 验收和剩余边界

核心实现已经65项测试与Electron交互验证，具体证据见development-log.md。该结果覆盖所执行用例，性能、完整安全评估、人工多角色演示和恢复不能由测试数量推定通过。

CR-004恢复目标仍保留：单机存储完好，日基础备份、五分钟内WAL归档、常规三十分钟恢复及成功操作后重启五分钟内可访问。备份脚本和恢复演练仍待完成。性能与最终实验材料同样待验收；实验报告由学生独立撰写。原UI设计稿继续保留，本次只同步设计文档与UML，不改界面或业务代码。
