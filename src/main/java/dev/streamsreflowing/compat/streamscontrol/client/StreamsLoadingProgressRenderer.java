package dev.streamsreflowing.compat.streamscontrol.client;

import dev.streamsreflowing.fabric.StreamsConfigFabric;
import java.util.Locale;
import dev.streamsreflowing.compat.streamscontrol.StreamsStartupProgress;
import dev.streamsreflowing.compat.streamscontrol.LoadingCardLayout;
import dev.streamsreflowing.compat.streamscontrol.RiverLoadingBand;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** 加载卡片持续展示初始化、缓存检查和构建进度，失败后保留阶段、完成量与停止时刻。 */
public final class StreamsLoadingProgressRenderer {
    private static final int PADDING = 10;
    private static final int LINE = 12;
    private static final int CARD_BACKGROUND = 0xFF10131A;
    private static final int CARD_BORDER = 0xFF404B5A;
    private static final int TEXT_PRIMARY = 0xFFFFFFFF;
    private static final int TEXT_SECONDARY = 0xFFB7C0CC;
    private static final int TEXT_MUTED = 0xFF8D97A6;
    private static final int THEME = 0xFF4CC2E8;          // 青色
    private static final int STEP_DONE = 0xFF7FD07F;
    // 使用不透明底色遮住原版居中百分比，避免卡片内同时透出两个进度数字。
    private static final int BAND_BG = 0xFF101622;
    private static final int WATER_SPARK = 0xFFDFF7FF;
    private static final int WEED = 0xFF3E6A50;           // 水草
    private static final int RIPPLE = 0xFF9FE4F8;         // 涟漪
    private static final int FISH = 0xFFDFF7FF;           // 游鱼
    private static final int BIRD = 0xFFCFD8DC;           // 水鸟

    private StreamsLoadingProgressRenderer() {
    }

    public static void render(GuiGraphics graphics) {
        if (!StreamsConfigFabric.loadingNotice()) return;
        StreamsStartupProgress.Snapshot snapshot = StreamsStartupProgress.snapshot();
        if (!snapshot.active() && snapshot.stage() != StreamsStartupProgress.Stage.FAILED) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) return;
        Font font = minecraft.font;

        int screenWidth = minecraft.getWindow().getGuiScaledWidth();
        int screenHeight = minecraft.getWindow().getGuiScaledHeight();
        // 三模组各自拥有布局和测试，避免为显示进度添加运行期互相依赖。
        LoadingCardLayout layout = LoadingCardLayout.fit(screenWidth, screenHeight, 280, 2);
        int width = layout.width();
        int innerWidth = width - PADDING * 2;
        int bandHeight = layout.bandHeight();
        int height = layout.height();
        // 原版百分比使用独立文字批次，先刷出它，再以更高深度绘制不透明卡片。
        graphics.flush();
        graphics.pose().pushPose();
        graphics.pose().translate(layout.x(), layout.y(), 300);
        graphics.pose().scale(layout.scale(), layout.scale(), 1F);
        int left = 0;
        int top = 0;
        int right = left + width;
        int bottom = top + height;
        int x = left + PADDING;
        int y = top + PADDING;

        graphics.fill(left, top, right, bottom, CARD_BACKGROUND);
        graphics.fill(left, top, right, top + 1, CARD_BORDER);
        graphics.fill(left, bottom - 1, right, bottom, CARD_BORDER);
        graphics.fill(left, top, left + 1, bottom, CARD_BORDER);
        graphics.fill(right - 1, top, right, bottom, CARD_BORDER);

        // 已用时间包含初始化和查缓存，河段亮度只对应实际就绪数量。
        drawDot(graphics, x + 3, y + 4, 3, THEME);
        Component title = Component.translatable("plaincraft.streams.loading_progress.title");
        Component elapsed = Component.translatable("plaincraft.streams.loading_progress.elapsed_only",
                formatDuration(snapshot.elapsedMillis()));
        int elapsedX = right - PADDING - font.width(elapsed);
        drawFitted(graphics, font, title, x + 10, y, elapsedX - x - 14, TEXT_PRIMARY);
        graphics.drawString(font, elapsed, elapsedX, y, THEME, false);

        y += LINE;
        drawBand(graphics, x, y, innerWidth, bandHeight, snapshot);

        y += bandHeight + 6;
        drawStepper(graphics, x, y, innerWidth, snapshot);

        y += LINE + 4;
        if (snapshot.totalPlates() > 0) {
            Component ready = Component.translatable("plaincraft.streams.loading_progress.ready_count",
                    snapshot.completedPlates(), snapshot.totalPlates());
            drawFitted(graphics, font, ready, x, y, innerWidth, TEXT_PRIMARY);
            y += LINE;
        }
        Component status = switch (snapshot.stage()) {
            case INITIALIZING -> Component.translatable("plaincraft.streams.loading_progress.initializing");
            case CACHE_CHECK -> Component.translatable("plaincraft.streams.loading_progress.cache_check",
                    snapshot.checkedPlates(), snapshot.totalPlates());
            case FAILED -> Component.translatable("plaincraft.streams.loading_progress.failed_phase",
                    Component.translatable("plaincraft.streams.loading_progress.phase."
                            + snapshot.failureStage().name().toLowerCase(Locale.ROOT)), snapshot.failedPlates());
            default -> Component.translatable("plaincraft.streams.loading_progress.workers",
                    snapshot.activeWorkers(), snapshot.buildWorkers(), snapshot.failedPlates());
        };
        drawFitted(graphics, font, status, x, y, innerWidth, TEXT_SECONDARY);

        if (snapshot.totalPlates() > 0) {
            y += LINE;
            Component detail = Component.translatable("plaincraft.streams.loading_progress.sources",
                    snapshot.restoredPlates(), snapshot.builtPlates(), snapshot.sharedPlates());
            drawFitted(graphics, font, detail, x, y, innerWidth, TEXT_MUTED);
        }
        var plate = snapshot.slowestPlate();
        if (plate != null) {
            y += LINE + 4;
            Component slowest = Component.translatable("plaincraft.streams.loading_progress.slowest",
                    plate.cx(), plate.cz(), formatDuration(snapshot.slowestMillis()));
            drawFitted(graphics, font, slowest, x, y, innerWidth, THEME);
        }
        graphics.flush();
        graphics.pose().popPose();
    }

    // 弯曲河道按进度从左向右点亮，浪尖沿独立时钟移动。

    private static RiverLoadingBand band;

    private static void drawBand(GuiGraphics graphics, int x, int y, int width, int height,
                                 StreamsStartupProgress.Snapshot snapshot) {
        graphics.fill(x, y, x + width, y + height, BAND_BG);
        int litWidth = Math.round(width * snapshot.percent() / 100.0F);
        if (band == null || !band.matches(width, height)) band = new RiverLoadingBand(width, height);
        // 先画完整暗岸和已点亮的亮岸，后续水面覆盖岸边内沿。
        RiverLoadingBand.Painter banks = (left, top, right, bottom, color) ->
                graphics.fill(x + left, y + top, x + right, y + bottom, color);
        band.drawBanks(width, false, banks);
        band.drawBanks(litWidth, true, banks);
        // 水草先于水面绘制，沿用原有遮挡顺序。
        long clock = snapshot.elapsedMillis();
        drawWeeds(graphics, x, y, width, height, 0, litWidth, clock);
        // 先画完整暗水面，再覆盖进度范围内的亮水面。
        drawRiver(graphics, x, y, width, height, width, false, clock);
        drawRiver(graphics, x, y, width, height, litWidth, true, clock);
        // 涟漪、游鱼和水鸟随已点亮河段运动。
        drawRipples(graphics, x, y, width, height, 0, litWidth, clock);
        drawFish(graphics, x, y, width, height, 0, litWidth, clock);
        drawBird(graphics, x, y, width, height, litWidth, clock);
    }

    /** 静态水面按同高列合批，浪尖沿原有时钟移动。 */
    private static void drawRiver(GuiGraphics graphics, int x, int y, int width, int height,
                                  int to, boolean lit, long clock) {
        band.drawWater(Math.min(width, to), lit, (left, top, right, bottom, waterColor) ->
                graphics.fill(x + left, y + top, x + right, y + bottom, waterColor));
        if (!lit) return;
        long phase = clock / 160L;
        for (int i = 0; i < Math.min(width, to); i++) {
            if (((i + (int) (phase % 6L)) % 6) != 0) continue;
            int center = y + height / 2 + band.bend(i);
            graphics.fill(x + i, center - 6, x + i + 1, center - 4, WATER_SPARK);
        }
    }

    /** 水草随时钟摆动，在水面之前绘制。 */
    private static void drawWeeds(GuiGraphics graphics, int x, int y, int width, int height,
                                  int from, int to, long clock) {
        if (to <= from) return;
        long phase = clock / 400L;
        for (int i = Math.max(0, from); i < Math.min(width, to); i++) {
            if ((i % 15) == 5) {
                int centre = y + height / 2 + band.bend(i);
                int sway = (int) (phase % 3L) - 1;
                // 短草茎从河床向上延伸，并随时钟左右摆动。
                graphics.fill(x + i + sway, centre + 1, x + i + sway + 2, centre + 5, WEED);
                graphics.fill(x + i, centre + 4, x + i + 1, centre + 7, WEED);
            }
        }
    }

    /** 点亮水面上的涟漪随时钟扩张并向下游移动。 */
    private static void drawRipples(GuiGraphics graphics, int x, int y, int width, int height,
                                    int from, int to, long clock) {
        if (to <= from) return;
        long phase = clock / 240L;
        for (int i = Math.max(0, from); i < Math.min(width, to); i++) {
            // 按间隔安排涟漪中心，再按时钟改变半径。
            if (((i + (int) (phase % 9L)) % 27) == 0) {
                int centre = y + height / 2 + band.bend(i);
                int r = (2 + (int) (phase % 4L));
                // 只绘制上下两段弧线，保留水波的开口轮廓。
                graphics.fill(x + i - r, centre - r - 2, x + i + r + 1, centre - r, RIPPLE);
                graphics.fill(x + i - r, centre + r + 2, x + i + r + 1, centre + r + 4, RIPPLE);
            }
        }
    }

    /** 游鱼沿点亮河段移动，鱼尾按时钟交替摆动。 */
    private static void drawFish(GuiGraphics graphics, int x, int y, int width, int height,
                                 int from, int to, long clock) {
        if (to <= from) return;
        long phase = clock / 320L;
        // 鱼群按固定间隔排列，并缓慢向下游移动。
        for (int base = 20; base < Math.min(width, to); base += 60) {
            int i = base + (int) (phase % 12L);
            if (i < from || i >= Math.min(width, to)) continue;
            int centre = y + height / 2 + band.bend(i);
            // 鱼身宽三像素，鱼尾按时钟上下摆动。
            graphics.fill(x + i, centre - 1, x + i + 3, centre + 1, FISH);
            boolean tailUp = (phase % 2L) == 0L;
            graphics.fill(x + i - 2, centre + (tailUp ? -2 : 1), x + i, centre + (tailUp ? 0 : 3), FISH);
        }
    }

    /** 水鸟飞过河道上方，翅膀按时钟扇动。 */
    private static void drawBird(GuiGraphics graphics, int x, int y, int width, int height,
                                 int litWidth, long clock) {
        if (litWidth <= 0) return;
        long phase = clock / 500L;
        // 水鸟在河道上方缓慢横穿整条图带。
        int i = (int) ((phase * 2L) % Math.max(1, width));
        int by = y + 10 + (int) (4 * Math.sin(phase % 6L));
        // 绘制鸟身及交替上下扇动的双翼。
        graphics.fill(x + i, by, x + i + 5, by + 2, BIRD);
        boolean wingsUp = (phase % 2L) == 0L;
        if (wingsUp) {
            graphics.fill(x + i, by - 3, x + i + 2, by, BIRD);
            graphics.fill(x + i + 3, by - 3, x + i + 5, by, BIRD);
        } else {
            graphics.fill(x + i, by + 2, x + i + 2, by + 5, BIRD);
            graphics.fill(x + i + 3, by + 2, x + i + 5, by + 5, BIRD);
        }
    }

    // 河流预热使用单个节点，进行时脉动，所有板块完成后打勾。

    private static void drawStepper(GuiGraphics graphics, int x, int y, int width,
                                    StreamsStartupProgress.Snapshot snapshot) {
        int lineY = y + 5;
        graphics.fill(x, lineY, x + width, lineY + 1, 0xFF5A6472);
        int litX = x + Math.round(width * snapshot.percent() / 100.0F);
        graphics.fill(x, lineY, Math.min(x + width, litX), lineY + 1, THEME);
        int cx = x + width / 2;
        if (snapshot.stage() == StreamsStartupProgress.Stage.FAILED) {
            drawRing(graphics, cx, lineY, 4, 0xFFF18B8B);
        } else if (snapshot.stage() == StreamsStartupProgress.Stage.FINISHED) {
            drawCheck(graphics, cx, lineY, STEP_DONE);
        } else {
            drawPulse(graphics, cx, lineY, THEME, snapshot.elapsedMillis());
        }
    }

    // 文本和基础绘图。

    private static void drawCheck(GuiGraphics graphics, int cx, int cy, int color) {
        drawDot(graphics, cx, cy, 4, color);
        graphics.fill(cx - 1, cy, cx, cy + 2, 0xFF0E2A14);
        graphics.fill(cx, cy + 1, cx + 2, cy - 1, 0xFF0E2A14);
    }

    private static void drawPulse(GuiGraphics graphics, int cx, int cy, int color, long clock) {
        long t = clock / 240L;
        int ring = (t % 2L) == 0L ? color : WATER_SPARK;
        drawRing(graphics, cx, cy, 4, ring);
        drawDot(graphics, cx, cy, 2, color);
    }

    private static void drawDot(GuiGraphics graphics, int cx, int cy, int radius, int color) {
        graphics.fill(cx - radius, cy - radius + 1, cx + radius, cy + radius - 1, color);
        graphics.fill(cx - radius + 1, cy - radius, cx + radius - 1, cy + radius, color);
    }

    private static void drawRing(GuiGraphics graphics, int cx, int cy, int radius, int color) {
        graphics.fill(cx - radius, cy - radius + 1, cx - radius + 1, cy + radius - 1, color);
        graphics.fill(cx + radius - 1, cy - radius + 1, cx + radius, cy + radius - 1, color);
        graphics.fill(cx - radius + 1, cy - radius, cx + radius - 1, cy - radius + 1, color);
        graphics.fill(cx - radius + 1, cy + radius - 1, cx + radius - 1, cy + radius, color);
    }

    private static void drawFitted(GuiGraphics graphics, Font font, Component text,
                                   int x, int y, int maxWidth, int color) {
        String raw = text.getString();
        if (font.width(raw) <= maxWidth) {
            graphics.drawString(font, raw, x, y, color, false);
            return;
        }
        String clipped = font.plainSubstrByWidth(raw, Math.max(0, maxWidth - font.width("...")));
        graphics.drawString(font, clipped + "...", x, y, color, false);
    }

    private static String formatDuration(long millis) {
        long seconds = Math.max(0L, millis / 1000L);
        if (seconds >= 60L) {
            return String.format(Locale.ROOT, "%d:%02d", seconds / 60L, seconds % 60L);
        }
        return seconds + "s";
    }
}
