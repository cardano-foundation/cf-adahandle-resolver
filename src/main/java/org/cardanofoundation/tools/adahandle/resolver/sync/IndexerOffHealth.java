package org.cardanofoundation.tools.adahandle.resolver.sync;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * On an instance that does not sync ({@code store.sync-auto-start=false}, as the {@code disable-indexer} profile sets),
 * Yaci Store's {@code nodeHealth} and {@code nodeSync} indicators report {@code UNKNOWN}: there is no node connection to
 * judge. Yaci Store 3.0.0-beta6 reports {@code DOWN} there, as for a lost connection, which would fail the liveness,
 * readiness and startup probes of every API-only replica. Up to 3.0.0-beta5 they reported {@code UNKNOWN}.
 * <p>
 * Decided from the property at startup, not with {@code @Profile}: a native image fixes profile conditions at build
 * time.
 * <p>
 * Remove once a Yaci Store release reports {@code UNKNOWN} again for a sync that was never started
 * (bloxbean/yaci-store#1517).
 */
@Component
@RequiredArgsConstructor
public class IndexerOffHealth implements SmartInitializingSingleton {

    static final List<String> NODE_INDICATORS = List.of("nodeHealth", "nodeSync");

    private final ObjectProvider<HealthContributorRegistry> registry;
    private final Environment environment;

    @Override
    public void afterSingletonsInstantiated() {
        if (environment.getProperty("store.sync-auto-start", Boolean.class, true)) {
            return;
        }
        registry.ifAvailable(contributors -> NODE_INDICATORS.forEach(name -> {
            if (contributors.unregisterContributor(name) != null) {
                contributors.registerContributor(name, indexerOff());
            }
        }));
    }

    private static HealthIndicator indexerOff() {
        Health health = Health.unknown().withDetail("syncStatus", "Indexer disabled (store.sync-auto-start=false)").build();
        return () -> health;
    }
}
