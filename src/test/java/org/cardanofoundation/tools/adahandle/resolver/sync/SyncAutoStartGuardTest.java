package org.cardanofoundation.tools.adahandle.resolver.sync;

import com.bloxbean.cardano.yaci.store.core.service.AppcationEventListener;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ApplicationListenerMethodAdapter;
import org.springframework.mock.env.MockEnvironment;

import java.lang.reflect.Method;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

/**
 * Under Spring AOT (the native image) Yaci Store's sync starter exists even with {@code store.sync-auto-start=false};
 * the guard keeps it from being registered as a listener then. On the JVM that bean does not exist with the property
 * off, so the Spring context tests never reach the guard: this tests the factory directly.
 */
class SyncAutoStartGuardTest {

    private static final Method START_SYNC = startSync();

    @Test
    void takesOnlyYaciStoresSyncStarter() throws NoSuchMethodException {
        SyncAutoStartGuard guard = guard(new MockEnvironment());

        assertThat(guard.supportsMethod(START_SYNC), is(true));
        assertThat(guard.supportsMethod(Object.class.getMethod("toString")), is(false));
    }

    @Test
    void registersTheSyncStarterWhenTheSyncStartsAutomatically() {
        SyncAutoStartGuard guard = guard(new MockEnvironment());

        ApplicationListener<?> listener = guard.createApplicationListener("appcationEventListener",
                AppcationEventListener.class, START_SYNC);

        assertThat(listener, instanceOf(ApplicationListenerMethodAdapter.class));
    }

    @Test
    void registersNothingThatStartsTheSyncWhenSyncAutoStartIsOff() {
        SyncAutoStartGuard guard = guard(new MockEnvironment().withProperty("store.sync-auto-start", "false"));

        ApplicationListener<?> listener = guard.createApplicationListener("appcationEventListener",
                AppcationEventListener.class, START_SYNC);

        assertThat(listener, not(instanceOf(ApplicationListenerMethodAdapter.class)));
    }

    private static SyncAutoStartGuard guard(MockEnvironment environment) {
        SyncAutoStartGuard guard = new SyncAutoStartGuard();
        guard.setEnvironment(environment);
        return guard;
    }

    private static Method startSync() {
        try {
            return AppcationEventListener.class.getMethod("initialize", ApplicationReadyEvent.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("Yaci Store's sync starter changed: check SyncAutoStartGuard", e);
        }
    }
}
