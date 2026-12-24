package dev.streamsreflowing.compat.streamscontrol;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.streamsreflowing.fabric.mixin.StreamsServerLifecycleMixin;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 调用正式保存包装体，覆盖原方法正常、异常和嵌套退出，避免只检查深度非负。 */
class StreamsSavingWindowTest {
    @AfterEach void reset() { StreamsPrewarmService.resetSavingSession(); }

    private static boolean save(Operation<Boolean> original) throws Throwable {
        Method method = StreamsServerLifecycleMixin.class.getDeclaredMethod("plaincraft$withSaving",
                boolean.class, boolean.class, boolean.class, Operation.class);
        method.setAccessible(true);
        try {
            return (boolean) method.invoke(new StreamsServerLifecycleMixin() {}, false, true, false, original);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }

    @Test void normalReturnPreservesResultAndReleasesSaving() throws Throwable {
        assertFalse(save(arguments -> {
            assertTrue(StreamsPrewarmService.isSaving());
            assertEquals(0, StreamsPrewarmService.runtimePrefetchThreads());
            assertArrayEquals(new Object[]{false, true, false}, arguments);
            return false;
        }));
        assertFalse(StreamsPrewarmService.isSaving());
    }

    @Test void originalFailureStillReleasesSaving() {
        var expected = new IllegalStateException("原版保存失败");
        assertSame(expected, assertThrows(IllegalStateException.class,
                () -> save(arguments -> { throw expected; })));
        assertFalse(StreamsPrewarmService.isSaving());
    }

    @Test void nestedFailureLeavesTheOuterSaveActiveUntilItReturns() throws Throwable {
        assertTrue(save(arguments -> {
            assertThrows(IllegalStateException.class,
                    () -> save(inner -> { throw new IllegalStateException("内层保存失败"); }));
            assertTrue(StreamsPrewarmService.isSaving());
            return true;
        }));
        assertFalse(StreamsPrewarmService.isSaving());
    }

    @Test void duplicateCloseAndLateOldWorldCloseCannotConsumeNewSave() {
        var old = StreamsPrewarmService.beginSaving();
        StreamsPrewarmService.resetSavingSession();
        try (var current = StreamsPrewarmService.beginSaving()) {
            old.close();
            old.close();
            assertTrue(StreamsPrewarmService.isSaving());
        }
        assertFalse(StreamsPrewarmService.isSaving());
    }
}
