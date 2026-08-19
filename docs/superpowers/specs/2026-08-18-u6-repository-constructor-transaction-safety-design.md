# U6 Repository Constructor Transaction Safety Design

> Status: **Approved (2026-08-18, Option A)**
> Finding: `U6S3-TX-P1-01`
> Baseline: `9bdafc6`
> Parent design: [U6 LOCAL_FIRST safe activation](./2026-08-12-u6-local-first-safe-activation-design.md)

## 1. Problem

U6-S3 moved receipt transaction ownership from `ReceivedEventHandlerInvoker.consume` to the shared
`TransactionalReceiptAwareEventExecutor`. This lets LOCAL_FIRST local delivery and broker delivery use one
`REQUIRES_NEW` receipt/handler boundary.

The migration retained the public constructor
`ReceivedEventHandlerInvoker(ReceivedEventRepository, EventHandlerRegistry, String)` for compatibility. That constructor
directly creates `new TransactionalReceiptAwareEventExecutor(repository)`. When an application uses the constructor in a
custom Spring `@Bean`, the invoker is proxied but the internally created executor is not. Its `@Transactional` annotation is
therefore not intercepted. `JpaReceivedEventRepository.saveAndFlush` can commit a receipt in its repository transaction
before handler dispatch; if the handler then fails, redelivery sees the receipt and skips the event.

The starter's canonical assembly is not affected because it injects the Spring-managed `ReceiptAwareEventExecutor` bean.
The defect is the retained public compatibility path and the unenforced assumption that it was used only by isolated,
non-transactional tests.

## 2. Decision

Keep shared transaction ownership on `TransactionalReceiptAwareEventExecutor` and retain both public invoker constructors.
Add the following compatibility safety net to `ReceivedEventHandlerInvoker.consume`:

```java
@Transactional(
        propagation = Propagation.REQUIRES_NEW,
        rollbackFor = Exception.class)
```

For a Spring-managed invoker created with the repository constructor, the outer method transaction becomes the effective
receipt/handler boundary because the internal executor is not proxied. Receipt persistence and same-datasource handler work
join that transaction and roll back together.

For the canonical starter path, the invoker proxy opens a compatibility transaction and the injected executor proxy opens
the authoritative inner `REQUIRES_NEW` transaction. The inner transaction still owns receipt execution and suspends the
outer transaction while it runs. This adds one empty proxy transaction around canonical broker consumption but does not
change receipt identity, ordering, rollback, retry, or ACK semantics.

Objects created manually with `new ReceivedEventHandlerInvoker(...)` remain outside Spring proxy semantics. Callers that
need transactions outside the Spring container must inject or invoke a transaction-aware executor through an appropriate
managed boundary.

## 3. Alternatives Rejected

### Remove or narrow the repository constructor

This would enforce the canonical executor path but breaks a public source/binary compatibility surface outside the approved
U6-S4b retirement scope. The defect can be closed without that break.

### Add `PlatformTransactionManager` or `TransactionTemplate` to construction

This would make manual construction transaction-aware only by widening the constructor contract and duplicating transaction
ownership inside the facade. It is more invasive than a Spring proxy safety net and weakens the shared executor boundary.

### Leave the implementation unchanged and document the restriction

The constructor is public and valid in a custom Spring `@Bean`. Javadoc cannot prevent a durable receipt from committing
before a failing handler, so documentation alone is insufficient.

## 4. Regression Proof

Add one MySQL 8.4 Testcontainers integration test around the public compatibility seam:

1. Register a Spring-managed `ReceivedEventHandlerInvoker` using the repository constructor and the real
   `JpaReceivedEventRepository`.
2. Register an envelope handler that increments an invocation counter, inserts a row through `JdbcTemplate` on the same
   datasource, and throws a distinctive exception on its first invocation.
3. Call `consume` and assert the same exception type and message propagate.
4. Assert the receipt row and handler-effect row are both absent.
5. Deliver the same envelope again; assert the handler runs a second time, then succeeds.
6. Assert one receipt and one handler-effect row commit after the successful retry.

On baseline production code, the test must reach assertion-level RED because the first receipt survives and the retry is
skipped. Compilation, container startup, or setup failures do not qualify as RED. After adding the `consume` annotation, the
identical test must pass without weakening any assertion.

## 5. Scope And Propagation

Production change:

- `orion-spring/.../ReceivedEventHandlerInvoker.java`: restore the `REQUIRES_NEW` compatibility boundary and correct the
  repository-constructor Javadoc.

Test change:

- `orion-integration-test/.../event/RepositoryConstructorReceiptTransactionIT.java`: prove rollback and retry through the
  public constructor, Spring proxy, JPA adapter, JDBC side effect, and MySQL.

Evidence change:

- append a P1 follow-up to the existing U6-S3 acceptance record;
- complete the atomic closure ledger;
- update the acceptance index only if its status or implementation hash must change.

The original U6-S3 TDD table is historical and must not be rewritten. No EventBus API, LOCAL_FIRST gate, schema, receipt
identity, handler ordering, broker adapter, or U6-S4 behavior changes are in scope.

## 6. Acceptance

- The real-MySQL regression shows assertion-level RED on `9bdafc6` production behavior.
- The identical test is GREEN after only the planned invoker transaction/Javadoc production change.
- Existing executor, invoker, MySQL receipt, U6 architecture, and relevant integration regressions pass.
- The code commit is separate from the acceptance-document commit.
- U6-S3 acceptance receives append-only evidence with exact commands, counts, and real commit hashes.
- Standards and Spec re-review report no unresolved P0-P2 finding for `U6S3-TX-P1-01`.
- No merge to `main` occurs without a separate user instruction.

## 7. 2026-08-19 Proxy Strategy Follow-up

The approved transaction-safety Option A above and the later proxy-remediation Option A are two related but distinct
decisions:

1. Transaction-safety Option A keeps the public repository constructor and adds the method-level `REQUIRES_NEW` safety
   boundary to `ReceivedEventHandlerInvoker.consume()`.
2. Proxy-remediation Option A sets `@EnableTransactionManagement(proxyTargetClass = true)` in `OrionAutoConfig`.
   The user explicitly approved and later reconfirmed this choice. It preserves the existing architecture in which
   `ReceivedEventHandlerInvoker` is injected and queried by its concrete class, including minimal Spring contexts that do
   not inherit Spring Boot's default CGLIB setting.

The proxy setting is application-context-wide, not local to `ReceivedEventHandlerInvoker`. Spring's auto-proxy
infrastructure will use class-based proxies for beans requiring proxying in that context, including transaction-advised
beans and beans advised through facilities such as `@Async`. This creates the following compatibility conditions:

- code must not require an advised bean to be a JDK dynamic-proxy implementation;
- classes that require proxying must be subclassable, and advised methods must not be `final` or `private`;
- concrete-class injection remains supported, while interface-based injection continues to work because the subclass
  proxy still implements the target interfaces.

This is an accepted framework-wide trade-off, not a relocation of receipt transaction ownership. The canonical starter
path still uses `TransactionalReceiptAwareEventExecutor.execute()` as the authoritative inner `REQUIRES_NEW` boundary;
the method-level `consume()` transaction remains the compatibility boundary for the repository-constructor path. Commit
`43311e7` implements the proxy decision and the U6 reacceptance ledger records its focused and full-reactor proof.
