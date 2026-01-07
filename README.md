# Orion

> 轻量级的领域驱动设计（DDD）框架，提供完整的基础设施支持

## 核心特性

- **DDD 模式**：聚合根、实体、值对象、领域事件、仓储等核心抽象
- **CQRS 支持**：命令查询职责分离，读写库分离
- **事件驱动架构**：领域事件，事件处理器，事件补偿器
- **Outbox 模式**：保证事件可靠投递和分布式事务一致性
- **Mediator 模式**：集中式请求处理和管道行为支持

## 模块结构

```
orion/
├── orion-bom/                    # 依赖版本管理
├── orion-core/                   # 核心抽象和接口
├── orion-infrastructure/         # 基础设施实现
├── orion-jpa/                    # JPA 持久化适配
├── orion-redis/                  # Redis 工具集
├── orion-outbox/                 # Outbox 模式实现
│   ├── orion-outbox-core/
│   └── orion-outbox-jpa/
├── orion-spring-boot-starter/    # Spring Boot 自动配置
└── orion-example/                # 完整使用示例
```

## 快速开始

### 1. 添加依赖

```xml
<dependency>
    <groupId>com.orion</groupId>
    <artifactId>orion-spring-boot-starter</artifactId>
    <version>${orion.version}</version>
</dependency>
```

### 2. 定义聚合根

```java
@Entity
public class Order extends AggregateRoot {
    /** 客户ID */
    @Column(name = "customer_id", nullable = false)
    private String customerId;

    /** 订单总金额 */
    @Column(name = "total_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAmount;

    public Order(String customerId, BigDecimal totalAmount) {
        super(new OrderId(IdGenerateService.generateAsString(Ids.SnowFlake)));
        this.customerId = customerId;
        this.totalAmount = totalAmount;
        // 发布订单创建事件
        order.raiseEvent(new OrderCreatedEvent(order.getId().getValue(), customerId, totalAmount));
    }
}
```

### 3. 处理领域事件

```java
@Slf4j
@Component
public class OrderCreatedEventHandler implements DomainEventHandler<OrderCreatedEvent> {
    @Override
    public void handle(OrderCreatedEvent event) {
        // 同步处理逻辑
    }
}
```

### 4.定义命令处理器
```java
@CommandHandler
@RequiredArgsConstructor
public class OrderCreateCmdHandler
        implements RequestHandler<OrderCreateCmdHandler.OrderCreateCmd, OrderId> {

    private final OrderRepository orderRepository;

    public record OrderCreateCmd(
            String customerId,
            BigDecimal totalAmount
    ) implements Command<OrderId> {}

    @Override
    public OrderId exec(OrderCreateCmd request) {
        // 创建订单
        Order order = new Order(request.customerId(), request.totalAmount());

        // 保存订单（自动发布领域事件）
        orderRepository.save(order);

        return order.getId();
    }
}
```

### 4. 使用 Mediator 发送命令

```java
@Controller
public class OrderController {
    @Autowired
    private IMediator mediator;

    public void createOrder(OrderCreateCmdHandler.CreateOrderCommand command) {
        mediator.send(command);
    }
}
```