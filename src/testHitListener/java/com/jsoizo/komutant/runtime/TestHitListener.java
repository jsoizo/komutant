package com.jsoizo.komutant.runtime;

import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

public final class TestHitListener implements TestExecutionListener, Supplier<String> {
    private static final Set<Scope> active = Collections.newSetFromMap(new IdentityHashMap<>());
    private static volatile Scope current;
    private final Map<TestIdentifier, Scope> scopes = new HashMap<>();

    @Override
    public void executionStarted(TestIdentifier test) {
        var segments = test.getUniqueIdObject().getSegments();
        if (segments.size() != 2) {
            return;
        }
        var engine = segments.get(0).getValue();
        var type = segments.get(1).getType();
        var supported = (engine.equals("junit-jupiter") && type.equals("class"))
                || (engine.equals("kotest") && type.equals("spec"));
        var source = test.getSource().orElse(null);
        var scope = new Scope(Thread.currentThread(), supported && source instanceof ClassSource clazz
                ? clazz.getClassName()
                : null);
        synchronized (active) {
            scopes.put(test, scope);
            active.add(scope);
            updateCurrent();
        }
    }

    @Override
    public void executionFinished(TestIdentifier test, TestExecutionResult result) {
        synchronized (active) {
            if (active.remove(scopes.remove(test))) {
                updateCurrent();
            }
        }
    }

    @Override
    public String get() {
        var scope = current;
        return scope != null && scope.thread() == Thread.currentThread() ? scope.className() : null;
    }

    private static void updateCurrent() {
        current = active.size() == 1 ? active.iterator().next() : null;
    }

    private record Scope(Thread thread, String className) {}
}
