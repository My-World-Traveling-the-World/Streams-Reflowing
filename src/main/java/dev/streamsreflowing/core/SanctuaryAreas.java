package dev.streamsreflowing.core;

/** 主世界的过渡圆与已注入 MCA 的并集。快照按区块中心裁切，程序地形只保护圆内列。 */
public record SanctuaryAreas(Circle tree, Circle city) {
    public static final SanctuaryAreas EMPTY = new SanctuaryAreas(null, null);

    public record Circle(int x, int z, int radius, boolean snapshot) {
        public Circle(int x, int z, int radius) {
            this(x, z, radius, false);
        }

        public static Circle fromBounds(int[] data) {
            boolean snapshot = data.length == 4 && data[3] == 16;
            if (!snapshot && data.length != 3) return null;
            if (data[2] <= 0) return null;
            return new Circle(data[0], data[1], data[2], snapshot);
        }

        public boolean contains(int blockX, int blockZ) {
            long dx = (long) blockX - x, dz = (long) blockZ - z;
            if (Math.abs(dx) > radius + 8L || Math.abs(dz) > radius + 8L) return false;
            if (inside(dx, dz)) return true;
            return snapshot && inside(dx + 8 - (blockX & 15), dz + 8 - (blockZ & 15));
        }

        private boolean inside(long dx, long dz) {
            return Math.abs(dx) <= radius && Math.abs(dz) <= radius
                    && dx * dx + dz * dz <= (long) radius * radius;
        }

        private boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            // 圆心按 Region 对齐，最近列所在区块的中心也是范围内最近的区块中心之一。
            return contains(Math.clamp(x, minX, maxX), Math.clamp(z, minZ, maxZ));
        }
    }

    public boolean contains(int x, int z) {
        return (tree != null && tree.contains(x, z)) || (city != null && city.contains(x, z));
    }

    /** 方块闭区间，用于不可拆分的群系格和地物可写范围。 */
    public boolean intersects(int minX, int minZ, int maxX, int maxZ) {
        return tree != null && tree.intersects(minX, minZ, maxX, maxZ)
                || city != null && city.intersects(minX, minZ, maxX, maxZ);
    }
}
