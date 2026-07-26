package com.orion.core.domain;

import com.orion.core.domain.AggregateRoot;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;

import java.util.Optional;

/**
 * 领域仓储接口
 *
 * <p>这是一个技术无关的领域仓储标记接口，定义了聚合根的基本持久化操作。
 * 业务方的聚合根仓储应继承此接口，框架会根据配置自动适配为具体的技术实现（如 JPA）。
 *
 * <p><b>核心特性：</b>
 * <ul>
 *     <li>技术无关：不依赖任何特定的持久化技术（JPA、MongoDB 等）</li>
 *     <li>类型安全：强制聚合根类型必须继承 {@link AggregateRoot}</li>
 *     <li>自动事件处理：保存聚合根时自动收集和发布领域事件</li>
 *     <li>最小方法集：仅定义领域通用的核心 CRUD 操作</li>
 * </ul>
 *
 * <p><b>使用示例：</b>
 * <pre>{@code
 * // 1. 定义聚合根
 * @Entity
 * public class User extends AggregateRoot<UserId> {
 *     private UserId id;
 *     private String email;
 *     // ...
 * }
 *
 * // 2. 定义仓储接口（技术无关）
 * public interface UserRepository extends DomainRepository<User, UserId> {
 *     // 可以添加自定义查询方法
 *     Optional<User> findByEmail(String email);
 * }
 *
 * // 3. 配置包扫描路径（application.yml）
 * orion:
 *   jpa:
 *     domain-repository-base-packages: com.example.domain
 *
 * // 4. 使用仓储
 * @Service
 * public class UserService {
 *     @Autowired
 *     private UserRepository userRepository;
 *
 *     public void registerUser(String email, String name) {
 *         User user = new User(UserId.generate(), email, name);
 *         userRepository.save(user);  // 自动处理领域事件
 *     }
 * }
 * }</pre>
 *
 * <p><b>技术适配：</b>
 * <ul>
 *     <li>JPA: 自动适配为 {@code BaseRepository}，继承 {@code JpaRepository}</li>
 *     <li>MongoDB: 未来可适配为 {@code MongoRepository}</li>
 *     <li>MyBatis: 未来可提供自定义实现</li>
 * </ul>
 *
 * <p><b>注意事项：</b>
 * <ul>
 *     <li>业务方不需要提供实现类，框架会自动生成</li>
 *     <li>自定义查询方法会自动适配为具体技术的查询实现（如 JPA Query Methods）</li>
 *     <li>此接口是标记接口，不会被持久化框架直接实例化</li>
 * </ul>
 *
 * @param <T>  聚合根类型，必须继承 {@link AggregateRoot}
 * @param <ID> 实体 ID 类型，必须继承 {@link com.orion.api.domain.EntityId}
 * @author Orion Framework Team
 * @since 1.0.0
 * @see AggregateRoot
 * @see com.orion.api.domain.EntityId
 */
@NoRepositoryBean
public interface DomainRepository<T extends AggregateRoot<ID>, ID extends com.orion.api.domain.EntityId>
        extends Repository<T, ID> {

    /**
     * 保存或更新聚合根
     *
     * @param aggregate 要保存的聚合根
     * @return 保存后的聚合根（可能包含自动生成的字段，如版本号）
     */
    T save(T aggregate);

    /**
     * 根据 ID 查找聚合根
     *
     * @param id 聚合根 ID
     * @return 查找结果，如果不存在返回 {@link Optional#empty()}
     */
    Optional<T> findById(ID id);

    /**
     * 根据 ID 删除聚合根
     *
     * <p>如果聚合根不存在，可能会抛出异常（取决于具体实现）。
     *
     * @param id 聚合根 ID
     */
    void deleteById(ID id);

    /**
     * 判断指定 ID 的聚合根是否存在
     *
     * @param id 聚合根 ID
     * @return 如果存在返回 true，否则返回 false
     */
    boolean existsById(ID id);
}
