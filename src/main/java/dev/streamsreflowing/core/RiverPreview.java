package dev.streamsreflowing.core;

import java.util.List;
import dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmConfig;
import dev.streamsreflowing.core.river.RiverNetwork;
import dev.streamsreflowing.core.river.RiverSample;
import dev.streamsreflowing.core.river.Lake;

/** 冻结已发布邻板引用，远景查询不会启动建板或等待future。 */
public record RiverPreview(List<RiverNetwork> rivers, List<RiverNetwork> lakes, double radius, int seaLevel,
                           double depth, double inset, int maxRiverPlanY, SanctuaryAreas sanctuaries) {
    public RiverPreview(List<RiverNetwork> rivers, List<RiverNetwork> lakes, double radius, int seaLevel,
                        double depth, double inset, int maxRiverPlanY) {
        this(rivers, lakes, radius, seaLevel, depth, inset, maxRiverPlanY, SanctuaryAreas.EMPTY);
    }
    /** 一次区块预览只读取一次高度上限，避免热更新把同一区块切成两套规则。 */
    public RiverPreview(List<RiverNetwork> rivers, List<RiverNetwork> lakes, double radius, int seaLevel,
                        double depth, double inset) {
        this(rivers, lakes, radius, seaLevel, depth, inset, StreamsPrewarmConfig.current().maxRiverPlanY());
    }
    private static final Column EMPTY = new Column(false, Integer.MIN_VALUE, Integer.MIN_VALUE);
    public RiverPreview {rivers=List.copyOf(rivers);lakes=List.copyOf(lakes);}
    public record Column(boolean present,int bed,int water) {}
    public Column column(int x,int z) {
        if (sanctuaries.contains(x, z)) return EMPTY;
        RiverSample best=null;
        for(var network:rivers) {
            // 最近的窄河可能不覆盖本列；与施工相同，先选真正覆盖的河道。
            var sample=network.sampleChannel(x+.5,z+.5,radius);
            if(sample!=null&&(best==null||sample.distance()<best.distance()))best=sample;
        }
        int localInset=best==null?0:RiverWaterGeometry.inset(best.width(),x+.5,z+.5,best.dirX(),best.dirZ(),best.gradeY(),inset,this::lakeAt);
        int water=best==null?Integer.MIN_VALUE:Math.max(seaLevel-1,(int)Math.floor(best.gradeY())-localInset);
        int bed=best==null?Integer.MIN_VALUE:water-Math.max(1,(int)Math.round(2*best.width()*depth));
        for(var network:lakes) {
            Lake lake=network.lakeAt(x,z);
            if(lake!=null&&(water==Integer.MIN_VALUE||lake.level()<water)) {
                water=lake.level();bed=water-Math.max(1,lake.digDepth());
            }
        }
        // 湖泊与河道可能重叠，按实际采用的水面和河床决定是否发布。
        if (water == Integer.MIN_VALUE || water > maxRiverPlanY || bed > maxRiverPlanY) return EMPTY;
        return new Column(true, bed, water);
    }
    private Lake lakeAt(int x,int z) {
        Lake lowest=null;
        for(var network:lakes){var lake=network.lakeAt(x,z);if(lake!=null&&(lowest==null||lake.level()<lowest.level()))lowest=lake;}
        return lowest;
    }
}
