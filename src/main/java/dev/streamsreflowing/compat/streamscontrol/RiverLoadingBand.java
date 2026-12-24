package dev.streamsreflowing.compat.streamscontrol;

import java.util.ArrayList;
import java.util.List;

/** 缓存河流卡片的曲线和静态河岸，将最终同色像素段合并为矩形。 */
public final class RiverLoadingBand {
    @FunctionalInterface
    public interface Painter { void fill(int left, int top, int right, int bottom, int color); }
    private record Rectangle(int left, int top, int right, int bottom, int color) {}
    private static final int THEME_DIM = 0xFF2A5A6E;      // 未点亮水面
    private static final int WATER_LIT = 0xFF7ADCF5;
    private static final int WATER_DEEP = 0xFF3E9CC8;     // 浪尖下的深色水面
    private static final int SAND_DIM = 0xFF2E2C24;       // 沙岸（暗）
    private static final int SAND_LIT = 0xFF6A6046;       // 沙岸（亮）
    private static final int BANK_DIM = 0xFF2A3428;       // 河岸（暗）
    private static final int BANK_LIT = 0xFF4A5A3C;       // 河岸（亮）
    private static final int REED_DIM = 0xFF2E3A2C;       // 芦苇（暗）
    private static final int REED_LIT = 0xFF6A8A52;       // 芦苇（亮）
    private static final int STONE = 0xFF5A5A54;          // 卵石
    private final int width, height;
    private final int[] bend;
    private final List<Rectangle> darkBanks, darkWater, brightWater;
    private List<Rectangle> brightBanks = List.of();
    private int brightLimit = -1;

    public RiverLoadingBand(int width, int height) {
        this.width = width;
        this.height = height;
        bend = new int[width];
        for (int i = 0; i < width; i++) {
            double t = i / (double) Math.max(1, width);
            bend[i] = (int) Math.round(9 * Math.sin(t * Math.PI * 2.0) + 4 * Math.sin(t * Math.PI * 5.0));
        }
        darkBanks = banks(width, false);
        darkWater = water(false);
        brightWater = water(true);
    }

    public boolean matches(int width, int height) { return this.width == width && this.height == height; }
    public int bend(int column) { return bend[column]; }

    /** 亮岸只随整数进度变化重建；固定暗岸和曲线在尺寸变化时更新。 */
    public void drawBanks(int limit, boolean lit, Painter painter) {
        if (lit && brightLimit != limit) {
            brightBanks = banks(limit, true);
            brightLimit = limit;
        }
        for (var rectangle : lit ? brightBanks : darkBanks) paint(rectangle, rectangle.right(), painter);
    }

    /** 相邻同高的水面先合并，动画浪尖仍由渲染器逐帧覆盖。 */
    public void drawWater(int limit, boolean lit, Painter painter) {
        for (var rectangle : lit ? brightWater : darkWater) {
            int right = Math.min(limit, rectangle.right());
            if (right > rectangle.left()) paint(rectangle, right, painter);
        }
    }

    private static void paint(Rectangle rectangle, int right, Painter painter) {
        painter.fill(rectangle.left(), rectangle.top(), right, rectangle.bottom(), rectangle.color());
    }

    private List<Rectangle> water(boolean lit) {
        var result = new ArrayList<Rectangle>();
        for (int start = 0; start < width;) {
            int end = start + 1;
            while (end < width && bend[end] == bend[start]) end++;
            int center = height / 2 + bend[start];
            result.add(new Rectangle(start, center - 4, end, lit ? center - 1 : center + 4,
                    lit ? WATER_LIT : THEME_DIM));
            if (lit) result.add(new Rectangle(start, center - 1, end, center + 4, WATER_DEEP));
            start = end;
        }
        return List.copyOf(result);
    }

    private List<Rectangle> banks(int limit, boolean lit) {
        int stride = width + 3;
        int[] pixels = new int[stride * (height + 64)];
        paintOriginalBanks((x1, y1, x2, y2, color) -> {
            for (int y = y1; y < y2; y++) {
                java.util.Arrays.fill(pixels, (y + 32) * stride + x1, (y + 32) * stride + x2, color);
            }
        }, 0, limit, lit);
        var result = new ArrayList<Rectangle>();
        for (int y = 0; y < height + 64; y++) {
            for (int start = 0; start < stride;) {
                int color = pixels[y * stride + start], end = start + 1;
                while (end < stride && pixels[y * stride + end] == color) end++;
                if (color != 0) result.add(new Rectangle(start, y - 32, end, y - 31, color));
                start = end;
            }
        }
        return List.copyOf(result);
    }

    /** 沿既有顺序绘制河岸，保留卵石与后续像素列之间的遮挡关系。 */
    void paintOriginalBanks(Painter graphics, int from, int to, boolean lit) {
        if (to <= from) return;
        int sand = lit ? SAND_LIT : SAND_DIM;
        int bank = lit ? BANK_LIT : BANK_DIM;
        int reed = lit ? REED_LIT : REED_DIM;
        for (int i = Math.max(0, from); i < Math.min(width, to); i++) {
            int centre = height / 2 + bend[i];
            // 沙地、草岸和芦苇沿原曲线排列。
            graphics.fill(i, centre - 7, i + 1, centre - 4, sand);
            graphics.fill(i, centre + 4, i + 1, centre + 7, sand);
            graphics.fill(i, centre - 10, i + 1, centre - 7, bank);
            graphics.fill(i, centre + 7, i + 1, centre + 10, bank);
            // 卵石横跨后续列，合批前先按原顺序完成覆盖。
            if ((i % 13) == 3) {
                graphics.fill(i, centre - 7, i + 3, centre - 4, STONE);
            }
            if ((i % 19) == 9) {
                graphics.fill(i, centre + 4, i + 3, centre + 7, STONE);
            }
            // 两岸的芦苇保留原有错位。
            if ((i % 11) == 0) {
                int h = (3 + (i % 4));
                graphics.fill(i, centre - 10 - h, i + 1, centre - 10, reed);
            }
            if ((i % 17) == 6) {
                int h = (3 + (i % 3));
                graphics.fill(i, centre + 10, i + 1, centre + 10 + h, reed);
            }
        }
    }

}
