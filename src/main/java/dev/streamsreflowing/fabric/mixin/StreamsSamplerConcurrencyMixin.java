package dev.streamsreflowing.fabric.mixin;

import dev.streamsreflowing.compat.streamscontrol.StreamsSamplerModeController;
import java.util.concurrent.ThreadPoolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "dev.streamsreflowing.core.grid.LowResGrid", remap = false)
public abstract class StreamsSamplerConcurrencyMixin {
    private static final Logger PLAINCRAFT_LOGGER = LoggerFactory.getLogger("PlainCraft Streams Safety");

    @Shadow(remap = false)
    @Final
    private static ThreadPoolExecutor e;

    @Inject(method = "<clinit>", at = @At("TAIL"), remap = false)
    private static void plaincraft$capInitialSamplerPool(CallbackInfo ci) {
        plaincraft$applyDesiredSamplerLimit();
        PLAINCRAFT_LOGGER.info("Streams Reflowing sampler workers initialized at {}.",
                StreamsSamplerModeController.threadPoolThreadLimit());
    }

    @Inject(method = "a(I)V", at = @At("HEAD"), cancellable = true, remap = false)
    private static void plaincraft$capSamplerResize(int requestedThreads, CallbackInfo ci) {
        plaincraft$applyDesiredSamplerLimit();
        ci.cancel();
    }

    private static void plaincraft$applyDesiredSamplerLimit() {
        // 与基础调节入口共用执行器锁，读取目标和更新容量均处于同一次调节内。
        synchronized (e) {
            int desiredThreads = StreamsSamplerModeController.threadPoolThreadLimit();
            if (e.getCorePoolSize() == desiredThreads && e.getMaximumPoolSize() == desiredThreads) return;
            if (desiredThreads >= e.getMaximumPoolSize()) {
                e.setMaximumPoolSize(desiredThreads);
                e.setCorePoolSize(desiredThreads);
            } else {
                e.setCorePoolSize(desiredThreads);
                e.setMaximumPoolSize(desiredThreads);
            }
            // LowResGrid 的线程工厂为新建和补建线程统一设置最低优先级，池调整只负责容量。
            e.prestartAllCoreThreads();
        }
    }
}
