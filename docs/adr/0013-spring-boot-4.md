# 13. Spring Boot 4, with Yaci Store 3.0.0-beta6

- Status: Accepted
- Date: 2026-12-18

## Context

[ADR 7](0007-yaci-store-2-and-resync.md) kept the resolver on Spring Boot 3.5 until Yaci Store supported Spring Boot 4.
Yaci Store 3.0.0-beta6 does, and supports nothing else: it is built against Spring Boot 4.2 (Spring Framework 7,
Hibernate 7, Flyway 12), so staying on Spring Boot 3 also means staying on Yaci Store 3.0.0-beta5. Spring Boot 3.5 is
its last 3.x line; its security fixes already came from version overrides in `pom.xml`.

Yaci Store, yaci and cardano-client-lib still use Jackson 2 for their models (`@JsonNaming`, `@JsonSerialize`). Spring
Boot 4 defaults to Jackson 3, which ignores those annotations.

## Decision

- Use Spring Boot 4.2 with Yaci Store 3.0.0-beta6 (3.0.0-beta6-rc1 first) and cardano-client-lib 0.8.0-pre8, the
  version it is built against.
- Keep the REST output as it was: the resolver's JSON (`/api/v1/**`, error bodies) is written with Jackson 2. Yaci Store
  sets `spring.http.converters.preferred-json-mapper=jackson2`; the resolver's `@EnableWebMvc` turns that setting off,
  so `WebConfig` installs Yaci Store's Jackson 2 converter itself (`Jackson2WebMvc`). Without it `/api/v1/sync/status`
  would lose its snake_case names and the resolver's fields would come out sorted.
- API-only replicas keep reporting `nodeHealth` and `nodeSync` as `UNKNOWN`. Yaci Store 3.0.0-beta6 reports `DOWN`
  when the sync was never started, which would fail every probe of a `disable-indexer` instance; `IndexerOffHealth`
  swaps the two indicators when `store.sync-auto-start=false`.
- API-only replicas don't sync in the native image either. Yaci Store leaves out its sync starter only with a bean
  condition on `store.sync-auto-start`, which Spring AOT evaluates at build time, so a `disable-indexer` native image
  synced anyway (Spring Boot 3.5 and 3.0.0-beta5 too). `SyncAutoStartGuard` checks the property at runtime, and the
  native smoke test checks that the sync doesn't start.
- Drop the version overrides that Spring Boot 3.5 needed (Tomcat, Jackson, Netty, PostgreSQL driver, Mockito, Lombok,
  native build tools): Spring Boot 4.2 manages these versions or newer ones.

## Consequences

- No resync: Yaci Store 3.0.0-beta6 adds two migrations (`store_state`, `address_utxo_unspent`) and changes none.
  `address_utxo_unspent` stays empty: it is only written with `store.utxo.unspent-table-enabled=true`, and the resolver
  stores no UTXOs anyway (`AdaHandleStorage`). An H2 database written by H2 2.3 (Spring Boot 3.5) opens with H2 2.5.
- `/actuator/**` is written by Spring Boot's own Jackson 3 mapper: `/actuator/info` now gives the build and commit time
  as ISO-8601 text instead of epoch seconds.
- Jackson 2 support is deprecated in Spring Boot 4. When Yaci Store moves its models to Jackson 3, remove
  `Jackson2WebMvc` from `WebConfig`.
- When Yaci Store reports `UNKNOWN` again for a sync that was never started
  ([bloxbean/yaci-store#1517](https://github.com/bloxbean/yaci-store/issues/1517)), remove `IndexerOffHealth`.
- When a Yaci Store release checks `store.sync-auto-start` at runtime
  ([bloxbean/yaci-store#1516](https://github.com/bloxbean/yaci-store/pull/1516)), remove `SyncAutoStartGuard`.

## References

- [ADR 7](0007-yaci-store-2-and-resync.md): Yaci Store 2.x, and a full resync for 1.0.0
- [bloxbean/yaci-store#1517](https://github.com/bloxbean/yaci-store/issues/1517): `nodeHealth` and `nodeSync` report
  `DOWN` on an instance that does not sync (3.0.0-beta6 regression)
- [bloxbean/yaci-store#1516](https://github.com/bloxbean/yaci-store/pull/1516): `store.sync-auto-start` and
  `store.read-only-mode` at runtime under Spring AOT
- [Spring Boot 4.0 migration guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide)
