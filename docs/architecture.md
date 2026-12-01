# Hexagonal Architecture Rules — Java Spring Boot

Dec 1, 2026 · @peter

> **This project (weather-derivatives-pricer).** Adopted by
> [ADR 0006](decisions/0006-hexagonal-architecture.md), which lists the project's
> deviations and the target package map:
> `domain.{index,contract,pricing,backtest,exception}`, `application.port.{in,out}`,
> `application.service`, `adapter.in.web`, `adapter.out.file`, `config`, with
> `PricerApplication` in the root package. The existing code moves there in specs 009a and
> 009b; until then the current `api`/`data` packages may break the rules ADR 0006 lists.

## Purpose and scope

The business core must not know which framework, database, API or UI drives it or serves it. Every rule below exists so that replacing a database, an external API or an entry point (REST, Kafka, scheduler) changes only an adapter, never the core.

These rules apply to every Spring Boot service the team builds with hexagonal architecture (ports and adapters).

How to read them:

- **MUST**: a non-negotiable rule. Breaking it needs an architecture decision record (ADR).
- **SHOULD**: the default. Deviate only with a stated reason in the PR.
- **MAY**: allowed, at the author's discretion.

## Glossary

| Term | Meaning | Lives in | Example |
| --- | --- | --- | --- |
| Core | Domain + application layers. Contains all business logic. | `domain`, `application` | — |
| Domain model | Entities, value objects, domain services and domain events. Plain Java. | `domain` | `Order`, `Money`, `OrderId` |
| Inbound port (driving port) | Interface the outside world calls to use the application. One per use case. | `application.port.in` | `PlaceOrderUseCase` |
| Command / query | Immutable input object of a use case, in domain terms. | `application.port.in` | `PlaceOrderCommand` |
| Application service | Implements an inbound port. Orchestrates domain objects and outbound ports. Part of the core, not an adapter. | `application.service` | `PlaceOrderService` |
| Outbound port (driven port) | Interface the core defines for something it needs from outside. | `application.port.out` | `LoadOrderPort`, `PaymentPort` |
| Inbound adapter (driving adapter) | Translates an external trigger into a use-case call. | `adapter.in.*` | REST controller, Kafka listener, scheduler |
| Outbound adapter (driven adapter) | Implements an outbound port using a concrete technology. | `adapter.out.*` | JPA adapter, REST client, file store |
| Mapper | Converts between an adapter's model and the domain model. | Inside the adapter | `OrderJpaMapper` |

## Package structure

Every service MUST use this top-level layout, packaged by feature inside each layer once the service holds more than one bounded area.

```
com.company.orders
├─ domain/                         # plain Java only
│  ├─ model/                       # Order, OrderLine, OrderId, Money
│  ├─ service/                     # domain services (rules spanning several aggregates)
│  ├─ event/                       # OrderPlaced
│  └─ exception/                   # OrderNotFoundException, InsufficientStockException
├─ application/
│  ├─ port/
│  │  ├─ in/                       # PlaceOrderUseCase, PlaceOrderCommand, GetOrderQuery
│  │  └─ out/                      # LoadOrderPort, SaveOrderPort, PaymentPort, PublishEventPort
│  └─ service/                     # PlaceOrderService implements PlaceOrderUseCase
├─ adapter/
│  ├─ in/
│  │  ├─ web/                      # OrderController, request/response records, WebMapper, ControllerAdvice
│  │  ├─ messaging/                # Kafka/RabbitMQ listeners
│  │  └─ scheduler/                # @Scheduled jobs
│  └─ out/
│     ├─ persistence/              # OrderPersistenceAdapter, OrderJpaEntity, OrderJpaRepository, mapper
│     ├─ payment/                  # PaymentRestClientAdapter, external DTOs
│     └─ messaging/                # event publisher adapter
└─ config/                         # @Configuration bean wiring, properties
```

- The `domain` and `application` packages SHOULD be separate Gradle/Maven modules in larger services, so the build itself stops an illegal import.
- Adapter classes, JPA entities, Spring Data repositories and DTOs SHOULD be package-private where Java allows, so only the port implementation is visible.

## Dependency rules

All source-code dependencies MUST point inward, toward the domain. This is the rule that makes everything else work.

```
  adapter.in (web, messaging, scheduler)        adapter.out (persistence, REST client, files)
            │ calls                                        │ implements
            ▼                                              ▼
   application.port.in  ◄── implements ──  application.service ──► application.port.out
                                                │ uses
                                                ▼
                                             domain

  config wires everything; nothing points outward from domain or application.
```

Arrows are source-code dependencies: adapters on both sides depend on ports the core owns, and the core depends on nothing outside itself.

| From ↓ / may import → | domain | application | adapter | config | Spring / JPA / HTTP libs |
| --- | --- | --- | --- | --- | --- |
| domain | yes | no | no | no | no |
| application | yes | yes | no | no | limited (see Allowed exceptions) |
| adapter.in | yes | port.in only | no other adapter | no | yes |
| adapter.out | yes | port.out only | no other adapter | no | yes |
| config | yes | yes | yes | yes | yes |

- **D1** — The core MUST NOT import anything from `adapter` or `config`.
- **D2** — The core reaches the outside world only through outbound ports it defines. It MUST NOT call `JpaRepository`, `RestClient`, `WebClient`, `KafkaTemplate`, `EntityManager`, files or system clocks directly.
- **D3** — Port interfaces MUST be owned by the core and expressed in domain types. A port signature MUST NOT contain a JPA entity, DTO, `ResponseEntity`, Spring Data `Page<T>` or any other framework type.
- **D4** — Inbound adapters MUST call inbound ports (use-case interfaces), never application service classes directly and never outbound ports.
- **D5** — Adapters MUST NOT depend on each other. A web controller never calls a persistence adapter; a persistence adapter never calls an HTTP client adapter.
- **D6** — Only `config` (and Spring's component scan) knows all concrete classes and wires them together.
- **D7** — Cyclic dependencies between packages MUST NOT exist.

## Domain model rules

The domain holds the business rules and nothing else; it MUST compile and be testable with no framework on the classpath.

- **DM1** — Domain classes MUST NOT carry framework annotations: no `@Entity`, `@Table`, `@Column`, `@Component`, `@Service`, `@Autowired`, `@JsonProperty`, `@Valid`, `@NotNull`.
- **DM2** — Business rules and invariants MUST live in the domain (constructors, factory methods, behaviour methods), not in services, controllers or adapters. Example: `order.addLine(product, qty)` rejects a quantity of 0, not the controller.
- **DM3** — An entity MUST NOT be creatable in an invalid state. Use a constructor or static factory that validates; avoid public no-arg constructors and public setters.
- **DM4** — Domain models SHOULD be rich: behaviour methods (`order.cancel()`, `account.withdraw(amount)`) instead of getters/setters manipulated from outside.
- **DM5** — Use value objects for concepts with rules or units: `OrderId`, `Email`, `Money`, `Quantity`. Value objects MUST be immutable; Java `record`s are preferred.
- **DM6** — Identity SHOULD be a typed ID (`OrderId`), not a raw `Long` or `UUID`, so IDs of different aggregates cannot be mixed up.
- **DM7** — Domain errors MUST be domain exceptions (`InsufficientStockException`) with business meaning, never HTTP status codes or SQL exceptions.
- **DM8** — Time and randomness MUST be injected (`java.time.Clock`, an ID generator port), never `LocalDateTime.now()` or `UUID.randomUUID()` hard-coded inside rules, so tests are deterministic.
- **DM9** — One aggregate SHOULD be changed per transaction. Other aggregates are referenced by ID, not by object reference.
- **DM10** — Domain events (`OrderPlaced`) MAY be raised by aggregates and published by the application service through an outbound port.

## Application layer and use-case rules

The application layer orchestrates a use case: load, call domain behaviour, save, publish. It holds no business rules of its own.

- **AP1** — Each use case MUST be exposed as an inbound port interface, named for the business action: `PlaceOrderUseCase`, `CancelOrderUseCase`, `GetOrderQuery`. Avoid one giant `OrderService` interface.
- **AP2** — Use-case input MUST be a command or query object (a `record`) in domain terms, not the web request record. It MAY validate its own fields in its compact constructor.
- **AP3** — Use-case output MUST be a domain object or a dedicated result record, never an HTTP response type or JPA entity.
- **AP4** — The application service implements the inbound port and is part of the core. It MUST NOT be named or packaged as an adapter.
- **AP5** — A service method SHOULD follow the shape: load via outbound port → call domain behaviour → save via outbound port → publish events. If an `if` encodes a business rule, move it into the domain.
- **AP6** — Services MUST depend on outbound port interfaces, injected through the constructor. No field injection.
- **AP7** — Outbound ports SHOULD be small and role-specific (`LoadOrderPort`, `SaveOrderPort`) rather than one generic repository, so each service depends only on what it uses.
- **AP8** — Queries that only read data MAY use a separate, lighter read port that returns read-model records, bypassing the aggregate (CQRS-lite).
- **AP9** — An application service MUST NOT call another use case's service directly. Shared logic belongs in the domain or a domain service.

## Inbound adapter rules

An inbound adapter only translates: external format in → command → use case → result → external format out.

- **IN1** — Controllers, listeners and schedulers MUST contain no business logic. A controller method is typically 3–5 lines: validate, map, call, map, return.
- **IN2** — Each adapter MUST define its own input/output types (`PlaceOrderRequest`, `OrderResponse`, `OrderCreatedMessage`) and map them to and from commands and domain results.
- **IN3** — Request records MUST carry Bean Validation annotations for format checks, and the controller MUST trigger them with `@Valid` / `@Validated`.
- **IN4** — Domain objects MUST NOT be serialized directly to JSON. Always map to a response record so API changes and domain changes stay independent.
- **IN5** — HTTP concerns (status codes, headers, `ResponseEntity`, paging parameters, authentication principal extraction) stay in the web adapter.
- **IN6** — Message listeners MUST handle idempotency and acknowledgement in the adapter; the use case receives an ordinary command.
- **IN7** — Every inbound adapter for the same action MUST call the same use case, so REST, Kafka and batch behave identically.

```java
@RestController
@RequestMapping("/orders")
class OrderController {
    private final PlaceOrderUseCase placeOrder;
    private final OrderWebMapper mapper;

    @PostMapping
    ResponseEntity<OrderResponse> place(@Valid @RequestBody PlaceOrderRequest request) {
        Order order = placeOrder.place(mapper.toCommand(request));
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toResponse(order));
    }
}
```

## Outbound port and adapter rules

The core states what it needs; an outbound adapter decides how, using any technology it likes.

- **OUT1** — Every external dependency (database, cache, REST/gRPC API, message broker, file system, object storage, email, clock, ID generator) MUST sit behind an outbound port.
- **OUT2** — Port methods MUST use business language, not storage language: `findActiveOrdersFor(CustomerId)`, not `selectByStatusAndCustomerIdNative(...)`.
- **OUT3** — A persistence adapter MUST implement the port using its own JPA entities and Spring Data `JpaRepository`. The `JpaRepository` is an internal detail of the adapter and MUST NOT be injected anywhere else.
- **OUT4** — JPA entities MUST be separate from domain models and MUST NOT leave the adapter. The adapter maps entity ↔ domain in both directions.
- **OUT5** — External API clients MUST map the provider's DTOs to domain types inside the adapter. Provider field names, error codes and pagination never reach the core.
- **OUT6** — Technology exceptions (`DataAccessException`, `HttpClientErrorException`, `IOException`) MUST be caught in the adapter and translated into a domain exception or a port-level result (e.g. `Optional.empty()`, `PaymentDeclined`).
- **OUT7** — Retries, timeouts, circuit breakers and caching are adapter concerns. They SHOULD be configured in the adapter (e.g. Resilience4j annotations on the adapter), not in services.
- **OUT8** — One adapter MAY implement several related ports (`LoadOrderPort` and `SaveOrderPort`) when they share the same technology and entity.
- **OUT9** — Changing the data source MUST require only a new adapter class plus wiring. If a core class changes, a rule above was broken.

```java
// core
public interface LoadOrderPort {
    Optional<Order> findById(OrderId id);
}

// adapter.out.persistence
@Component
class OrderPersistenceAdapter implements LoadOrderPort, SaveOrderPort {
    private final OrderJpaRepository repository;   // extends JpaRepository<OrderJpaEntity, UUID>
    private final OrderJpaMapper mapper;

    @Override
    public Optional<Order> findById(OrderId id) {
        return repository.findById(id.value()).map(mapper::toDomain);
    }

    @Override
    public Order save(Order order) {
        return mapper.toDomain(repository.save(mapper.toEntity(order)));
    }
}
```

## Data models and mapping

Each boundary owns its own model; adapter models never cross into the core, while domain types may be used by adapters.

| Model | Owned by | Example | May be seen by |
| --- | --- | --- | --- |
| Web request / response record | adapter.in.web | `PlaceOrderRequest`, `OrderResponse` | web adapter only |
| Message payload | adapter.in.messaging / adapter.out.messaging | `OrderPlacedMessage` | that messaging adapter only |
| Command / query / result | application.port.in | `PlaceOrderCommand` | core + inbound adapters |
| Domain model | domain | `Order`, `Money` | everyone |
| JPA entity | adapter.out.persistence | `OrderJpaEntity` | persistence adapter only |
| External API DTO | adapter.out.\<provider> | `StripeChargeResponse` | that client adapter only |

- **MAP1** — Mapping MUST happen in the adapter that owns the non-domain model. The core never maps to or from adapter types.
- **MAP2** — Mappers SHOULD be dedicated classes (hand-written or MapStruct), not static methods on domain classes such as `Order.fromEntity(...)`.
- **MAP3** — Mapping an entity to the domain MUST go through the domain's validating constructor or a dedicated reconstitution factory, so persisted data cannot bypass invariants unnoticed.
- **MAP4** — Mappers SHOULD have unit tests for non-trivial conversions (money, enums, nested collections, null handling).

## Validation

Validate format at the edge and business rules in the domain; never rely on the edge alone, because another adapter may call the same use case.

| Kind | Question it answers | Where | How |
| --- | --- | --- | --- |
| Syntactic | Is the input well-formed? (required, length, pattern, range) | Inbound adapter request record | `@NotBlank`, `@Size`, `@Email`, `@Positive` + `@Valid` |
| Command | Can this command exist at all? | Command record constructor | `Objects.requireNonNull`, simple checks in compact constructor |
| Business | Is this allowed by the rules? (stock, status, limits, ownership) | Domain model / domain service | Constructors, behaviour methods, domain exceptions |
| Persistence | Does the stored data stay consistent? | Database | Unique keys, foreign keys, not-null columns |

- **V1** — Business rules MUST NOT be expressed as Bean Validation annotations or custom `ConstraintValidator`s that query the database.
- **V2** — A rule that depends on current state ("email not already registered", "order not shipped") MUST be checked in the core through an outbound port, not in the controller.
- **V3** — Database constraints are the last line of defence, not the primary check. Their violations are translated into domain exceptions by the persistence adapter (OUT6).

## Error handling

Exceptions are translated at every boundary: technology errors become domain errors on the way in, and domain errors become protocol errors on the way out.

- **E1** — The core throws only domain exceptions, extending a common base such as `DomainException`. Exception: the JDK's `IllegalArgumentException` and `NullPointerException` MAY be thrown for a bad argument (a programming or input-format error, not a business outcome); the message names the argument and the value.
- **E2** — Outbound adapters translate technology exceptions into domain exceptions or port results (OUT6). A `SQLException` or `FeignException` MUST NOT reach a service.
- **E3** — The web adapter maps domain exceptions to HTTP in one `@RestControllerAdvice`, returning RFC 9457 `ProblemDetail`. Typical mapping: not found → 404, rule violated → 409 or 422, validation → 400.
- **E4** — Messaging adapters map domain exceptions to retry, dead-letter or discard decisions. That choice lives in the adapter, not the core.
- **E5** — Error responses MUST NOT expose stack traces, SQL or internal class names.
- **E6** — Expected business outcomes (payment declined, item out of stock) MAY be modelled as result types instead of exceptions when the caller is expected to branch on them.

## Transactions, configuration and wiring

The transaction boundary is the use case; wiring lives in `config`.

- **T1** — One use-case call = one transaction. Mark the application service method `@Transactional` (see Allowed exceptions), or wrap the use case in a transactional decorator from `config` if the core must stay annotation-free.
- **T2** — Controllers and adapters MUST NOT open transactions. A persistence adapter joins the caller's transaction.
- **T3** — Calls to external systems (HTTP, broker) SHOULD NOT happen inside a long database transaction. Publish events after commit, using the transactional outbox pattern or `@TransactionalEventListener(phase = AFTER_COMMIT)` in the adapter.
- **T4** — Read-only use cases SHOULD use `@Transactional(readOnly = true)`.
- **C1** — If the core is annotation-free, beans for services are declared in a `@Configuration` class in `config`, passing ports through the constructor.
- **C2** — Configuration values (URLs, timeouts, feature flags) are bound with `@ConfigurationProperties` in the adapter or `config`. The core receives plain values or policy objects, never `Environment` or `@Value`.
- **C3** — Choosing between adapters (e.g. JPA vs in-memory, real vs stub payment) is done in `config` with profiles or `@ConditionalOnProperty`, never with `if` statements in the core.

```java
@Configuration
class OrderConfig {
    @Bean
    PlaceOrderUseCase placeOrderUseCase(LoadOrderPort load, SaveOrderPort save,
                                        PaymentPort payment, Clock clock) {
        return new PlaceOrderService(load, save, payment, clock);
    }
}
```

## Testing

Each ring is tested in isolation with the cheapest test that proves it; the core needs no Spring context.

| What | Test type | Tools | Replaces |
| --- | --- | --- | --- |
| Domain model | Plain unit test | JUnit 5, AssertJ | nothing needed |
| Application service | Unit test | JUnit 5, Mockito or in-memory fakes of ports | outbound ports |
| Web adapter | Slice test | `@WebMvcTest`, MockMvc | inbound port (mocked) |
| Persistence adapter | Slice/integration test | `@DataJpaTest` + Testcontainers (real DB engine) | nothing — real database |
| External API adapter | Integration test | WireMock or MockRestServiceServer | the remote service |
| Messaging adapter | Integration test | Testcontainers (Kafka/RabbitMQ) | nothing — real broker |
| Whole service | End-to-end, few | `@SpringBootTest` + Testcontainers | external third parties only |
| Architecture | Rule test | ArchUnit | — |

- **TS1** — Domain and application tests MUST run without starting Spring.
- **TS2** — In-memory fake adapters (e.g. `InMemoryOrderRepository implements LoadOrderPort, SaveOrderPort`) SHOULD be preferred over deep mocking for service tests.
- **TS3** — Persistence adapters MUST be tested against the same database engine as production, not H2, when native SQL or engine-specific features are used.
- **TS4** — Every outbound port SHOULD have a shared contract test that both the real adapter and the fake pass, so the fake stays honest.

## Enforcement

Rules that are not checked by the build erode; every service MUST include these ArchUnit tests and run them in CI.

```java
@AnalyzeClasses(packages = "com.company.orders", importOptions = ImportOption.DoNotIncludeTests.class)
class HexagonalArchitectureTest {

    // withOptionalLayers(true): a service without, say, messaging must not fail on an empty layer.
    @ArchTest
    static final ArchRule hexagonal = Architectures.onionArchitecture()
            .withOptionalLayers(true)
            .domainModels("..domain.model..", "..domain.event..", "..domain.exception..")
            .domainServices("..domain.service..")
            .applicationServices("..application..")
            .adapter("web", "..adapter.in.web..")
            .adapter("messaging-in", "..adapter.in.messaging..")
            .adapter("persistence", "..adapter.out.persistence..")
            .adapter("payment", "..adapter.out.payment..");

    @ArchTest
    static final ArchRule domainIsFrameworkFree = noClasses()
            .that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..", "jakarta.persistence..",
                    "jakarta.validation..", "com.fasterxml.jackson..",
                    "tools.jackson..");                 // Jackson 3 (Spring Boot 4)

    // Allowed exceptions: @Service/@Component and @Transactional only.
    // Static imports: JavaClass.Predicates.resideInAnyPackage, DescribedPredicate.not.
    @ArchTest
    static final ArchRule applicationIsFrameworkFree = noClasses()
            .that().resideInAPackage("..application..")
            .should().dependOnClassesThat(
                    resideInAnyPackage("org.springframework..", "jakarta.persistence..",
                                       "com.fasterxml.jackson..", "tools.jackson..")
                    .and(not(resideInAnyPackage(
                            "org.springframework.stereotype..",
                            "org.springframework.transaction.annotation.."))));

    // DM8, D2: the no-argument now() and unseeded randomness are banned in the core;
    // now(Clock) and a generator built from an injected seed stay allowed.
    @ArchTest
    static final ArchRule noHiddenClockOrRandomInCore = noClasses()
            .that().resideInAnyPackage("..domain..", "..application..")
            .should().callMethod(java.time.LocalDate.class, "now")
            .orShould().callMethod(java.time.LocalDateTime.class, "now")
            .orShould().callMethod(java.time.Instant.class, "now")
            .orShould().callMethod(java.time.ZonedDateTime.class, "now")
            .orShould().callMethod(java.time.OffsetDateTime.class, "now")
            .orShould().callMethod(java.time.Clock.class, "systemUTC")
            .orShould().callMethod(java.time.Clock.class, "systemDefaultZone")
            .orShould().callMethod(System.class, "currentTimeMillis")
            .orShould().callMethod(java.util.UUID.class, "randomUUID")
            .orShould().callMethod(Math.class, "random")
            .orShould().callConstructor(java.util.Random.class);

    @ArchTest
    static final ArchRule jpaRepositoriesStayInAdapter = classes()
            .that().areAssignableTo(JpaRepository.class)
            .should().resideInAPackage("..adapter.out.persistence..");

    @ArchTest
    static final ArchRule entitiesStayInAdapter = classes()
            .that().areAnnotatedWith(Entity.class)
            .should().resideInAPackage("..adapter.out.persistence..");

    @ArchTest
    static final ArchRule controllersUseInboundPortsOnly = noClasses()
            .that().resideInAPackage("..adapter.in..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..application.service..", "..application.port.out..");

    @ArchTest
    static final ArchRule outboundAdaptersDoNotCallUseCases = noClasses()
            .that().resideInAPackage("..adapter.out..")
            .should().dependOnClassesThat().resideInAPackage("..application.port.in..");

    @ArchTest
    static final ArchRule adaptersDoNotDependOnConfig = noClasses()
            .that().resideInAPackage("..adapter..")
            .should().dependOnClassesThat().resideInAPackage("..config..");   // D6
}
```

- **EN1** — A failing architecture test blocks the merge, like any other failing test.
- **EN2** — Larger services SHOULD also split `domain`, `application` and each adapter group into separate build modules, so an illegal import does not compile.
- **EN3** — Suppressing an architecture rule MUST reference an ADR in a code comment.

## Allowed exceptions

These compromises are accepted by default; anything else needs an ADR.

| Exception | Allowed where | Why it is acceptable | Limit |
| --- | --- | --- | --- |
| `@Service` / `@Component` on application services | application.service | Saves a config class per use case | Never on domain classes |
| `@Transactional` on application services | application.service | Simplest correct transaction boundary | Never in domain or adapters (T2) |
| Domain model returned to inbound adapters | adapter.in | Adapters may depend on the core | Still mapped to a response record before serializing (IN4) |
| Spring Data `Pageable`-like paging | Port uses own `PageRequest` / `PageResult` records | Avoids leaking Spring types | Spring `Page<T>` stays in the adapter |
| Simplified structure for CRUD-only services | Whole service | Mapping overhead outweighs benefit when there are no business rules | Must still keep D1–D3; revisit when rules appear |
| `jakarta.validation` on command records | application.port.in | Reuses one validation mechanism | Format checks only, never business rules (V1) |
| `@SpringBootApplication` class in the root package | root package (e.g. `com.company.orders`) | Component scan covers only its own package and below; in `config` it would miss every adapter | Holds only `main`; no beans or logic |
| Read-only / compute services (no database, no writes) | Whole service | The JPA, aggregate, transaction and messaging rules have nothing to apply to | May skip DM9, T1–T4, OUT3, OUT4, IN6, E4, TS3; D1–D7 and DM1–DM3 always apply |
| JDK `IllegalArgumentException` / `NullPointerException` for bad arguments | domain, application | Standard Java contract for a bad argument | Not for business outcomes (E1, E6) |

## Code review checklist

Copy this list into the PR description for any change that touches more than one layer.

- [ ] No import from `adapter` or `config` inside `domain` or `application` (D1)
- [ ] Domain classes have no Spring, JPA, Jackson or validation annotations (DM1)
- [ ] New business rules live in the domain, not in a service `if`, a controller or a query (DM2, AP5)
- [ ] Each new use case has its own inbound port and command/query record (AP1, AP2)
- [ ] Controllers and listeners call inbound ports only and contain no business logic (D4, IN1)
- [ ] Request/response records are separate from domain objects; no domain object is serialized directly (IN2, IN4)
- [ ] Every new external dependency sits behind an outbound port with domain-typed signatures (OUT1, D3)
- [ ] JPA entities and `JpaRepository` are used only inside the persistence adapter (OUT3, OUT4)
- [ ] Technology exceptions are translated in the adapter (OUT6, E2)
- [ ] Domain exceptions are mapped to HTTP in the `@RestControllerAdvice` (E3)
- [ ] Transaction boundary is the use case; no external call inside a long transaction (T1, T3)
- [ ] `now()` and random IDs are injected, not hard-coded (DM8)
- [ ] Core tests run without Spring; adapter tests use Testcontainers or WireMock (TS1, TS3)
- [ ] ArchUnit tests pass (EN1)
