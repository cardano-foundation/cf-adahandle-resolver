package org.cardanofoundation.tools.adahandle.resolver.sync;

import com.bloxbean.cardano.yaci.store.core.service.AppcationEventListener;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationListener;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.event.ApplicationListenerMethodAdapter;
import org.springframework.context.event.EventListenerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Method;

/**
 * Keeps Yaci Store from starting the sync when {@code store.sync-auto-start=false} (the {@code disable-indexer}
 * profile) under Spring AOT, as in the native image.
 * <p>
 * Yaci Store's {@link AppcationEventListener} starts the sync on {@code ApplicationReadyEvent} and is left out only by
 * {@code @ConditionalOnProperty(store.sync-auto-start)}. AOT evaluates that condition at build time, where the property
 * is not set, so the listener is always there and an API-only replica would index too. Spring turns
 * {@code @EventListener} methods into listeners at runtime, through the {@link EventListenerFactory} beans: this one
 * takes Yaci Store's listener method before the default factory does, and registers nothing for it while the sync is
 * off. On the JVM the listener bean does not exist with the property off, so this changes nothing there.
 * <p>
 * Spring creates {@code EventListenerFactory} beans while it post-processes the bean factory, before constructor
 * injection is available, hence {@link EnvironmentAware}.
 * <p>
 * Remove once Yaci Store checks the property at runtime itself (bloxbean/yaci-store#1516).
 */
@Slf4j
@Component
public class SyncAutoStartGuard implements EventListenerFactory, EnvironmentAware, Ordered {

    private @Nullable Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public int getOrder() {
        // Before DefaultEventListenerFactory (lowest precedence), which would otherwise take the method.
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public boolean supportsMethod(Method method) {
        return method.getDeclaringClass() == AppcationEventListener.class;
    }

    @Override
    public ApplicationListener<?> createApplicationListener(String beanName, Class<?> type, Method method) {
        if (environment == null || environment.getProperty("store.sync-auto-start", Boolean.class, true)) {
            return new ApplicationListenerMethodAdapter(beanName, type, method);
        }
        log.info("Sync not started: store.sync-auto-start is false");
        return event -> { };
    }
}
