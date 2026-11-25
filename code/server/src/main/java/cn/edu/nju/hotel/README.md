# 后端 Java 源码

包名：`cn.edu.nju.hotel`。

| 文件 | 职责 |
|---|---|
| `HotelApplication.java` | Spring Boot 入口，提供 `Clock` Bean |
| `HealthController.java` | `GET /api/health` 健康检查 |

M1 起按业务域分包：`account/`、`booking/`、`payment/` 等。

约定：构造器注入、record 做 DTO、注入 `Clock` 而非 `Instant.now()`、Controller 不直接写业务。
