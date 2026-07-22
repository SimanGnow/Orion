package com.orion.it.projection;

import org.springframework.data.jpa.repository.JpaRepository;

/** C3a invoker 同事务闭合 IT 读模型仓储。 */
public interface CheckCountRepository extends JpaRepository<CheckCountEntity, String> {}
