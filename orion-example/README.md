# orion-example — 接入参考示例

演示 Orion 框架的 DDD 分层接入与 **starter 按需引入**。示例以「订单」聚合为例，拆为四个子模块，依赖单向收敛：

```
example-domain        领域层：Order 聚合 / OrderId / OrderStatus / 领域事件   依赖 orion-core
   ▲
example-application   应用层：Command 处理器 + 领域事件处理器               依赖 example-domain + orion-spring-boot-starter-core
   ▲
example-api           接口层：OrderController（REST）                       依赖 example-application + spring-boot-starter-web
   ▲
example-bootstrap     启动层：@SpringBootApplication + 配置                  依赖 example-api + orion-spring-boot-starter-jpa + -redis
```

## starter 按需引入（三档）

业务方按实际需要选择 starter，无需全家桶：

| 引入 | 能力 | 需要的外部依赖 |
| --- | --- | --- |
| `orion-spring-boot-starter-core` | Mediator（CQRS 命令/查询派发）+ **内存事件总线**（领域事件同/异步派发）+ handler 扫描 | 无（无 MySQL / Redis） |
| `+ orion-spring-boot-starter-jpa` | 叠加 Outbox + JPA 持久化事件链（领域事件可靠落库/投递） | MySQL（或 H2） |
| `+ orion-spring-boot-starter-redis` | 叠加 Redis Stream 集成事件总线 + Redisson 分布式锁 | Redis |

> 本示例的 `example-application` 仅依赖 **starter-core** 即可编译运行其 in-memory 部分（Mediator + 内存事件总线）；`example-bootstrap` 叠加 jpa + redis 演示完整链路。等价的「全家桶」可改引 `orion-spring-boot-starter`（聚合 core+jpa+redis）。

## 运行

`example-bootstrap` 启动需要 MySQL 与 Redis。**配置不含明文密码**，通过环境变量注入：

```bash
export ORION_DB_PASSWORD=<your-mysql-password>
export ORION_REDIS_PASSWORD=<your-redis-password>   # 本地无认证 Redis 可设为空串
mvn -pl orion-example/example-bootstrap spring-boot:run
```

- 数据源默认 `jdbc:mysql://localhost:3306/orion`、用户名 `root`（见 `example-bootstrap/src/main/resources/application.yaml`）。请先 `CREATE DATABASE orion;`。
- 表结构：示例随 `schema.sql` 自动初始化（5 张表：`orders` / `outbox_event` / `worker_registry` / `event_record` / `received_event`），由 `spring.sql.init.mode=always` 触发；`spring.jpa.hibernate.ddl-auto=validate` 验证 schema 与 entity 元数据一致。**生产场景**应改为 `spring.sql.init.mode=never`，由 DBA / Flyway 等迁移工具管控建表（schema.sql 仅供 dev/test 与示例参考）。
- 接口示例见 `example-bootstrap/src/main/resources/order.http`。

## 接口

`OrderController`（`/api/orders`）：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/orders` | 创建订单（返回 orderId） |
| POST | `/api/orders/{orderId}/pay` | 支付订单 |
| POST | `/api/orders/{orderId}/complete` | 完成订单 |
| POST | `/api/orders/cancel` | 取消订单 |

端到端启动 + 接口冒烟由 `orion-integration-test` 的 `ExampleBootstrapIT`（Testcontainers 真 MySQL + Redis）守卫。
