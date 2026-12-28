# 后端 Java 源码

包名：`cn.edu.nju.hotel`。

| 文件 | 职责 |
|---|---|
| `HotelApplication.java` | Spring Boot 入口，提供 `Clock` Bean |
| `HealthController.java` | `GET /v1/ready` 检查存储就绪和初始化状态 |

当前业务包：`account/` 管理身份权限，`hotel/` 管理酒店房型与报价，`booking/` 管理订单、支付退款及入住退房。`DemoSeeder.java` 按显式配置准备演示数据。

约定：构造器注入、record 做 DTO、注入 `Clock` 而非 `Instant.now()`、Controller 不直接写业务。
